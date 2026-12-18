package com.example.camscanner.vendor

import com.example.camscanner.data.DeviceCategory
import com.example.camscanner.data.NvrChannel
import com.example.camscanner.data.NvrEnumerationResult
import com.example.camscanner.data.VendorMatch
import com.example.camscanner.scanner.OnvifXmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Common adapter contract for manufacturer-specific device info and NVR channel APIs.
 * Never guesses passwords or claims compatibility unless confirmed by an authenticated response.
 */
interface CameraVendorAdapter {
    val adapterKey: String
    val displayName: String
    val apiProtocolLabel: String
    val supportsDocumentedNvrEnumeration: Boolean
    val compatibilityNote: String

    suspend fun fetchDeviceInfo(ip: String, port: Int, username: String, password: String): Result<VendorMatch>
    suspend fun enumerateNvrChannels(ip: String, port: Int, username: String, password: String): NvrEnumerationResult
}

/**
 * Hikvision ISAPI adapter (documented endpoints: /ISAPI/System/deviceInfo and /ISAPI/ContentMgmt/InputProxy/channels).
 */
class HikvisionIsapiAdapter(private val http: HttpDigestClient = HttpDigestClient()) : CameraVendorAdapter {
    override val adapterKey = "HIKVISION"
    override val displayName = "Hikvision / ISAPI"
    override val apiProtocolLabel = "ISAPI XML (HTTP Digest)"
    override val supportsDocumentedNvrEnumeration = true
    override val compatibilityNote =
        "Requires ISAPI enabled and an authorized account. Firmware/model variations may return HTTP 403/404."

    override suspend fun fetchDeviceInfo(ip: String, port: Int, username: String, password: String): Result<VendorMatch> =
        withContext(Dispatchers.IO) {
            val scheme = if (port == 443) "https" else "http"
            http.get("$scheme://$ip:$port/ISAPI/System/deviceInfo", ip, username, password).map { res ->
                if (!res.isSuccess) {
                    throw IllegalStateException("Hikvision ISAPI returned HTTP ${res.code}.")
                }
                val doc = OnvifXmlParser.parseSecureXml(res.body)
                    ?: throw IllegalStateException("Invalid ISAPI XML response.")
                val model = doc.getElementsByTagNameNS("*", "model").item(0)?.textContent?.trim().orEmpty()
                val fw = doc.getElementsByTagNameNS("*", "firmwareVersion").item(0)?.textContent?.trim().orEmpty()
                val devType = doc.getElementsByTagNameNS("*", "deviceType").item(0)?.textContent?.trim().orEmpty()
                val isNvr = devType.contains("NVR", ignoreCase = true) || devType.contains("DVR", ignoreCase = true)
                VendorMatch(
                    manufacturer = "Hikvision",
                    model = model,
                    firmware = fw,
                    deviceType = if (isNvr) DeviceCategory.NVR else DeviceCategory.IP_CAMERA,
                    confirmed = model.isNotBlank(),
                    evidenceSource = "Hikvision ISAPI (authenticated)",
                    adapterKey = adapterKey,
                    compatibilityNote = compatibilityNote
                )
            }
        }

    override suspend fun enumerateNvrChannels(ip: String, port: Int, username: String, password: String): NvrEnumerationResult =
        withContext(Dispatchers.IO) {
            val scheme = if (port == 443) "https" else "http"
            val result = http.get("$scheme://$ip:$port/ISAPI/ContentMgmt/InputProxy/channels", ip, username, password)
            result.fold(
                onSuccess = { res ->
                    if (!res.isSuccess) {
                        return@fold NvrEnumerationResult(
                            adapterName = displayName,
                            supported = false,
                            message = "ISAPI returned HTTP ${res.code}. Ensure NVR supports InputProxy/channels and credentials are authorized.",
                            compatibilityNote = compatibilityNote
                        )
                    }
                    val doc = OnvifXmlParser.parseSecureXml(res.body)
                        ?: return@fold NvrEnumerationResult(
                            adapterName = displayName,
                            supported = false,
                            message = "Could not parse ISAPI channel XML response.",
                            compatibilityNote = compatibilityNote
                        )
                    val nodes = doc.getElementsByTagNameNS("*", "InputProxyChannel")
                    val channels = ArrayList<NvrChannel>(nodes.length)
                    for (i in 0 until nodes.length) {
                        val node = nodes.item(i) as? org.w3c.dom.Element ?: continue
                        val idText = node.getElementsByTagNameNS("*", "id").item(0)?.textContent?.trim()
                        val name = node.getElementsByTagNameNS("*", "name").item(0)?.textContent?.trim().orEmpty()
                        val chNum = idText?.toIntOrNull() ?: (i + 1)
                        channels.add(
                            NvrChannel(
                                channelNumber = chNum,
                                name = name.ifBlank { "Channel $chNum" },
                                online = null,
                                streamUri = "rtsp://$ip:554/Streaming/Channels/${chNum}01",
                                note = "Stream URI is editable Hikvision pattern; online state requires /status check."
                            )
                        )
                    }
                    NvrEnumerationResult(
                        adapterName = displayName,
                        supported = channels.isNotEmpty(),
                        channels = channels,
                        message = if (channels.isNotEmpty()) {
                            "Enumerated ${channels.size} channel(s) via ISAPI."
                        } else {
                            "ISAPI responded but returned 0 InputProxyChannel entries."
                        },
                        compatibilityNote = compatibilityNote
                    )
                },
                onFailure = { err ->
                    NvrEnumerationResult(
                        adapterName = displayName,
                        supported = false,
                        message = err.message ?: "ISAPI channel query failed.",
                        compatibilityNote = compatibilityNote
                    )
                }
            )
        }
}

/**
 * Dahua CGI adapter (documented endpoints: /cgi-bin/magicBox.cgi?action=getSystemInfo
 * and /cgi-bin/configManager.cgi?action=getConfig&name=ChannelTitle).
 */
class DahuaCgiAdapter(
    private val http: HttpDigestClient = HttpDigestClient(),
    override val adapterKey: String = "DAHUA",
    override val displayName: String = "Dahua / CGI"
) : CameraVendorAdapter {
    override val apiProtocolLabel = "Dahua HTTP CGI (Digest)"
    override val supportsDocumentedNvrEnumeration = true
    override val compatibilityNote =
        "Requires HTTP CGI access and authorized credentials. Some firmware disables legacy CGI."

    override suspend fun fetchDeviceInfo(ip: String, port: Int, username: String, password: String): Result<VendorMatch> =
        withContext(Dispatchers.IO) {
            val scheme = if (port == 443) "https" else "http"
            http.get("$scheme://$ip:$port/cgi-bin/magicBox.cgi?action=getSystemInfo", ip, username, password).map { res ->
                if (!res.isSuccess) throw IllegalStateException("$displayName CGI returned HTTP ${res.code}.")
                val kv = parseKeyValues(res.body)
                val model = kv["deviceType"] ?: kv["hardwareVersion"].orEmpty()
                val fw = kv["version"].orEmpty()
                val isNvr = model.contains("NVR", ignoreCase = true) || model.contains("XVR", ignoreCase = true) || model.contains("DVR", ignoreCase = true)
                VendorMatch(
                    manufacturer = if (adapterKey == "CP_PLUS") "CP Plus" else "Dahua",
                    model = model,
                    firmware = fw,
                    deviceType = if (isNvr) DeviceCategory.NVR else DeviceCategory.IP_CAMERA,
                    confirmed = model.isNotBlank(),
                    evidenceSource = "$displayName CGI (authenticated)",
                    adapterKey = adapterKey,
                    compatibilityNote = compatibilityNote
                )
            }
        }

    override suspend fun enumerateNvrChannels(ip: String, port: Int, username: String, password: String): NvrEnumerationResult =
        withContext(Dispatchers.IO) {
            val scheme = if (port == 443) "https" else "http"
            http.get("$scheme://$ip:$port/cgi-bin/configManager.cgi?action=getConfig&name=ChannelTitle", ip, username, password).fold(
                onSuccess = { res ->
                    if (!res.isSuccess) {
                        return@fold NvrEnumerationResult(
                            adapterName = displayName,
                            supported = false,
                            message = "CGI returned HTTP ${res.code}.",
                            compatibilityNote = compatibilityNote
                        )
                    }
                    val kv = parseKeyValues(res.body)
                    val regex = Regex("table\\.ChannelTitle\\[(\\d+)]\\.Name", RegexOption.IGNORE_CASE)
                    val channels = kv.entries.mapNotNull { (k, v) ->
                        val m = regex.find(k) ?: return@mapNotNull null
                        val idx = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                        val chNum = idx + 1
                        NvrChannel(
                            channelNumber = chNum,
                            name = v.ifBlank { "Channel $chNum" },
                            online = null,
                            streamUri = "rtsp://$ip:554/cam/realmonitor?channel=$chNum&subtype=0",
                            note = "Stream URI is editable CGI pattern."
                        )
                    }.sortedBy { it.channelNumber }

                    NvrEnumerationResult(
                        adapterName = displayName,
                        supported = channels.isNotEmpty(),
                        channels = channels,
                        message = if (channels.isNotEmpty()) {
                            "Enumerated ${channels.size} channel(s) via CGI."
                        } else {
                            "CGI responded without ChannelTitle entries."
                        },
                        compatibilityNote = compatibilityNote
                    )
                },
                onFailure = { err ->
                    NvrEnumerationResult(
                        adapterName = displayName,
                        supported = false,
                        message = err.message ?: "CGI channel query failed.",
                        compatibilityNote = compatibilityNote
                    )
                }
            )
        }

    private fun parseKeyValues(body: String): Map<String, String> =
        body.lineSequence()
            .map { it.trim() }
            .filter { '=' in it }
            .associate { line -> line.substringBefore('=').trim() to line.substringAfter('=').trim() }
}

/**
 * CP Plus adapter: only Dahua-OEM CGI models support /cgi-bin/ endpoints; others require exact model specs.
 */
class CpPlusAdapter(http: HttpDigestClient = HttpDigestClient()) : CameraVendorAdapter by DahuaCgiAdapter(
    http = http,
    adapterKey = "CP_PLUS",
    displayName = "CP Plus (CGI-compatible models)"
)

/**
 * Honest stub adapter for brands where exact model/firmware API documentation has not been verified.
 */
class UnverifiedVendorAdapter(
    override val adapterKey: String,
    override val displayName: String,
    override val compatibilityNote: String
) : CameraVendorAdapter {
    override val apiProtocolLabel = "Model-specific API not verified"
    override val supportsDocumentedNvrEnumeration = false

    override suspend fun fetchDeviceInfo(ip: String, port: Int, username: String, password: String): Result<VendorMatch> =
        Result.failure(
            UnsupportedOperationException(
                "$displayName requires exact camera/NVR model & API documentation. Use ONVIF Discovery or supply an RTSP URL manually."
            )
        )

    override suspend fun enumerateNvrChannels(ip: String, port: Int, username: String, password: String): NvrEnumerationResult =
        NvrEnumerationResult(
            adapterName = displayName,
            supported = false,
            channels = emptyList(),
            message = "Channel enumeration unavailable: $displayName model-specific API is not yet verified.",
            compatibilityNote = compatibilityNote
        )
}

object VendorAdapterRegistry {
    val ALL: List<CameraVendorAdapter> by lazy {
        val http = HttpDigestClient()
        listOf(
            HikvisionIsapiAdapter(http),
            DahuaCgiAdapter(http),
            CpPlusAdapter(http),
            UnverifiedVendorAdapter(
                adapterKey = "HI_FOCUS",
                displayName = "Hi-Focus",
                compatibilityNote = "Supply exact Hi-Focus model & firmware API guide to enable CGI/SDK enumeration. ONVIF may still work."
            ),
            UnverifiedVendorAdapter(
                adapterKey = "SECURAS",
                displayName = "Securas",
                compatibilityNote = "Supply exact Securas model & firmware API guide to enable vendor enumeration. ONVIF may still work."
            ),
            UnverifiedVendorAdapter(
                adapterKey = "XPIA",
                displayName = "Xpia",
                compatibilityNote = "Supply exact Xpia model & firmware API guide to enable vendor enumeration. ONVIF may still work."
            )
        )
    }

    fun byKey(key: String): CameraVendorAdapter? =
        ALL.firstOrNull { it.adapterKey.equals(key, ignoreCase = true) }
}

/**
 * Pure Kotlin device classifier.
 * Never claims a confirmed manufacturer solely from an open port number.
 */
object DeviceIdentifier {

    fun identifyFromNetworkSignals(
        openPorts: List<Int>,
        httpServerBanner: String = "",
        onvifManufacturer: String = "",
        onvifModel: String = "",
        onvifFirmware: String = "",
        onvifScopes: List<String> = emptyList()
    ): VendorMatch {
        val combinedOnvif = "$onvifManufacturer $onvifModel ${onvifScopes.joinToString(" ")}".lowercase()
        if (onvifManufacturer.isNotBlank()) {
            val adapterKey = when {
                "hikvision" in combinedOnvif -> "HIKVISION"
                "dahua" in combinedOnvif -> "DAHUA"
                "cp plus" in combinedOnvif || "cpplus" in combinedOnvif -> "CP_PLUS"
                "hi-focus" in combinedOnvif || "hifocus" in combinedOnvif -> "HI_FOCUS"
                "securas" in combinedOnvif -> "SECURAS"
                "xpia" in combinedOnvif -> "XPIA"
                else -> "GENERIC"
            }
            val isNvr = "nvr" in combinedOnvif || "dvr" in combinedOnvif || "xvr" in combinedOnvif || "recorder" in combinedOnvif
            return VendorMatch(
                manufacturer = onvifManufacturer.trim(),
                model = onvifModel.trim(),
                firmware = onvifFirmware.trim(),
                deviceType = if (isNvr) DeviceCategory.NVR else DeviceCategory.IP_CAMERA,
                confirmed = true,
                evidenceSource = "ONVIF device response",
                adapterKey = adapterKey,
                compatibilityNote = if (adapterKey in listOf("HI_FOCUS", "SECURAS", "XPIA")) {
                    "Exact model/API docs needed for vendor-specific NVR channel enumeration."
                } else ""
            )
        }

        val banner = httpServerBanner.lowercase()
        if (banner.contains("hikvision") || banner.contains("dnvrs-webs") || banner.contains("app-webs")) {
            return VendorMatch(
                manufacturer = "Hikvision (tentative)",
                deviceType = if (banner.contains("dnvrs")) DeviceCategory.NVR else DeviceCategory.POSSIBLE_CAMERA,
                confirmed = false,
                evidenceSource = "HTTP banner (confirm via ONVIF/ISAPI)",
                adapterKey = "HIKVISION"
            )
        }
        if (banner.contains("dahua") || banner.contains("webserver")) {
            return VendorMatch(
                manufacturer = "Dahua / OEM (tentative)",
                deviceType = DeviceCategory.POSSIBLE_CAMERA,
                confirmed = false,
                evidenceSource = "HTTP banner (confirm via ONVIF/CGI)",
                adapterKey = "DAHUA"
            )
        }

        // Port-only matches are STRICTLY tentative — never identify brand from port alone!
        return when {
            8000 in openPorts -> VendorMatch(
                manufacturer = "Unknown (tentative)",
                deviceType = DeviceCategory.POSSIBLE_CAMERA,
                confirmed = false,
                evidenceSource = "Port 8000 open (tentative; confirm via ONVIF/ISAPI)",
                adapterKey = "GENERIC"
            )
            37777 in openPorts -> VendorMatch(
                manufacturer = "Unknown (tentative)",
                deviceType = DeviceCategory.POSSIBLE_CAMERA,
                confirmed = false,
                evidenceSource = "Port 37777 open (tentative; confirm via ONVIF/CGI)",
                adapterKey = "GENERIC"
            )
            554 in openPorts || 8899 in openPorts -> VendorMatch(
                manufacturer = "Unknown (tentative)",
                deviceType = DeviceCategory.POSSIBLE_CAMERA,
                confirmed = false,
                evidenceSource = "RTSP/ONVIF port open (tentative)",
                adapterKey = "GENERIC"
            )
            else -> VendorMatch(
                manufacturer = "Unknown",
                deviceType = DeviceCategory.UNKNOWN,
                confirmed = false,
                evidenceSource = "HTTP/HTTPS port only",
                adapterKey = "GENERIC"
            )
        }
    }
}
