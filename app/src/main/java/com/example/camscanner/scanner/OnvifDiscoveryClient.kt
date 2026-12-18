package com.example.camscanner.scanner

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Base64
import com.example.camscanner.data.DeviceCategory
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.OnvifDeviceInfo
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.DeviceIdentifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Document
import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Implements ONVIF WS-Discovery (UDP multicast 239.255.255.250:3702) and safe SOAP
 * GetDeviceInformation parsing using a hardened XML DOM parser (DTD/XXE disabled).
 */
object OnvifXmlParser {

    data class ProbeMatchEntry(
        val xAddrs: List<String>,
        val scopes: List<String>,
        val types: String
    )

    fun parseSecureXml(xml: String): Document? {
        if (xml.isBlank() || xml.length > 262_144) return null
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                isXIncludeAware = false
                isExpandEntityReferences = false
            }
            factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        }.getOrNull()
    }

    fun parseWsDiscoveryProbeMatch(xml: String, sourceIp: String): ProbeMatchEntry? {
        val doc = parseSecureXml(xml) ?: return null
        val xAddrText = findFirstLocalTagText(doc, "XAddrs") ?: return null
        val validXAddrs = xAddrText
            .split(Regex("\\s+"))
            .mapNotNull { NetworkSafetyValidator.validateOnvifXAddr(it, expectedHost = sourceIp)?.toString() }
        if (validXAddrs.isEmpty()) return null
        val scopesText = findFirstLocalTagText(doc, "Scopes").orEmpty()
        val scopes = scopesText.split(Regex("\\s+")).filter { it.isNotBlank() }
        val types = findFirstLocalTagText(doc, "Types").orEmpty()
        return ProbeMatchEntry(
            xAddrs = validXAddrs,
            scopes = scopes,
            types = types
        )
    }

    fun parseGetDeviceInformation(xml: String, xAddr: String): OnvifDeviceInfo? {
        val doc = parseSecureXml(xml) ?: return null
        val mfr = findFirstLocalTagText(doc, "Manufacturer").orEmpty()
        val model = findFirstLocalTagText(doc, "Model").orEmpty()
        val fw = findFirstLocalTagText(doc, "FirmwareVersion").orEmpty()
        val serial = findFirstLocalTagText(doc, "SerialNumber").orEmpty()
        val hwId = findFirstLocalTagText(doc, "HardwareId").orEmpty()
        if (mfr.isBlank() && model.isBlank() && fw.isBlank()) return null
        return OnvifDeviceInfo(
            xAddr = NetworkSafetyValidator.stripUrlCredentials(xAddr),
            manufacturer = mfr,
            model = model,
            firmwareVersion = fw,
            serialNumber = serial,
            hardwareId = hwId
        )
    }

    fun extractScopeValue(scopes: List<String>, key: String): String {
        val marker = "/$key/"
        val raw = scopes.firstOrNull { it.contains(marker, ignoreCase = true) } ?: return ""
        return runCatching {
            java.net.URLDecoder.decode(raw.substringAfter(marker).substringBefore('/'), "UTF-8")
        }.getOrDefault(raw.substringAfter(marker))
    }

    private fun findFirstLocalTagText(doc: Document, localName: String): String? {
        val nodes = doc.getElementsByTagNameNS("*", localName)
        if (nodes.length > 0) {
            return nodes.item(0)?.textContent?.trim()?.take(512)
        }
        val fallback = doc.getElementsByTagName(localName)
        if (fallback.length > 0) {
            return fallback.item(0)?.textContent?.trim()?.take(512)
        }
        return null
    }
}

class OnvifDiscoveryClient(private val context: Context) {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun discoverDevices(timeoutMs: Int = 3500): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifiMgr?.createMulticastLock("highway_eye_onvif_lock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val found = LinkedHashMap<String, DiscoveredDevice>()
        try {
            val messageId = "uuid:${UUID.randomUUID()}"
            val probeXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                            xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                            xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                            xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
                  <e:Header>
                    <w:MessageID>$messageId</w:MessageID>
                    <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                    <w:Action a:mustUnderstand="true" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
                  </e:Header>
                  <e:Body>
                    <d:Probe>
                      <d:Types>dn:NetworkVideoTransmitter</d:Types>
                    </d:Probe>
                  </e:Body>
                </e:Envelope>
            """.trimIndent()

            MulticastSocket().use { socket ->
                socket.soTimeout = 700
                socket.timeToLive = 4
                val group = InetAddress.getByName("239.255.255.250")
                val bytes = probeXml.toByteArray(Charsets.UTF_8)
                val packet = DatagramPacket(bytes, bytes.size, group, 3702)
                socket.send(packet)

                val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(1200, 8000)
                val buffer = ByteArray(16_384)
                while (System.currentTimeMillis() < deadline) {
                    ensureActive()
                    try {
                        val recv = DatagramPacket(buffer, buffer.size)
                        socket.receive(recv)
                        val senderIp = recv.address?.hostAddress.orEmpty()
                        if (!NetworkSafetyValidator.isPrivateOrLocalIpv4(senderIp)) continue
                        val responseXml = String(recv.data, recv.offset, recv.length, Charsets.UTF_8)
                        val entry = OnvifXmlParser.parseWsDiscoveryProbeMatch(responseXml, senderIp) ?: continue
                        val xAddr = entry.xAddrs.first()
                        val scopeName = OnvifXmlParser.extractScopeValue(entry.scopes, "name")
                        val scopeHardware = OnvifXmlParser.extractScopeValue(entry.scopes, "hardware")
                        val isNvr = entry.scopes.any { it.contains("nvr", ignoreCase = true) || it.contains("recorder", ignoreCase = true) }
                        val matched = DeviceIdentifier.identifyFromNetworkSignals(
                            openPorts = emptyList(),
                            onvifManufacturer = scopeName,
                            onvifModel = scopeHardware,
                            onvifScopes = entry.scopes
                        )
                        found[senderIp] = DiscoveredDevice(
                            ip = senderIp,
                            label = scopeName.take(60),
                            openPorts = listOfNotNull(
                                runCatching { java.net.URI(xAddr).port }.getOrNull()?.takeIf { it > 0 }
                            ),
                            manufacturer = matched.manufacturer.ifBlank { scopeName.ifBlank { "ONVIF Device" } },
                            model = scopeHardware,
                            deviceType = if (isNvr) DeviceCategory.NVR else DeviceCategory.IP_CAMERA,
                            vendorConfirmed = scopeName.isNotBlank() && matched.confirmed,
                            evidenceSource = "ONVIF WS-Discovery",
                            adapterKey = matched.adapterKey,
                            onvifXAddr = xAddr,
                            notes = "Discovered via WS-Discovery 239.255.255.250:3702"
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue listening until deadline
                    }
                }
            }
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
        found.values.sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
    }

    /**
     * Queries ONVIF GetDeviceInformation with optional WS-Security UsernameToken digest.
     * Validates XAddr against expectedHost before sending credentials.
     */
    suspend fun fetchDeviceInformation(
        xAddr: String,
        expectedHost: String,
        username: String = "",
        password: String = ""
    ): Result<OnvifDeviceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = NetworkSafetyValidator.validateOnvifXAddr(xAddr, expectedHost = expectedHost)
                ?: throw SecurityException("Rejected unsafe or mismatched ONVIF XAddr URL.")

            val securityHeader = if (username.isNotBlank()) {
                buildWsSecurityUsernameToken(username.trim(), password)
            } else {
                ""
            }

            val soapBody = """
                <?xml version="1.0" encoding="UTF-8"?>
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
                            xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                  <s:Header>$securityHeader</s:Header>
                  <s:Body>
                    <tds:GetDeviceInformation/>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            val request = Request.Builder()
                .url(uri.toString())
                .post(soapBody.toRequestBody("application/soap+xml; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@use OnvifDeviceInfo(
                        xAddr = NetworkSafetyValidator.stripUrlCredentials(uri.toString()),
                        authRequired = true,
                        note = "ONVIF device requires valid authorized credentials (HTTP ${resp.code})."
                    )
                }
                val xml = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("ONVIF HTTP ${resp.code} (device may not support GetDeviceInformation or requires HTTPS/Digest).")
                }
                OnvifXmlParser.parseGetDeviceInformation(xml, uri.toString())
                    ?: throw IllegalStateException("ONVIF response did not include device information fields.")
            }
        }
    }

    private fun buildWsSecurityUsernameToken(username: String, password: String): String {
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val created = fmt.format(Date())
        val md = MessageDigest.getInstance("SHA-1")
        md.update(nonce)
        md.update(created.toByteArray(Charsets.UTF_8))
        md.update(password.toByteArray(Charsets.UTF_8))
        val digestB64 = Base64.encodeToString(md.digest(), Base64.NO_WRAP)
        val nonceB64 = Base64.encodeToString(nonce, Base64.NO_WRAP)
        val escapedUser = username
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        return """
            <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
              <UsernameToken>
                <Username>$escapedUser</Username>
                <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</Password>
                <Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</Nonce>
                <Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">$created</Created>
              </UsernameToken>
            </Security>
        """.trimIndent()
    }
}
