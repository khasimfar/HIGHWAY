package com.example.camscanner.scanner

import com.example.camscanner.data.DeviceCategory
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.ScanConfig
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.DeviceIdentifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Resolves MAC address OUIs (first 3 octets) to common CCTV, NVR, and networking vendors.
 */
object CameraMacVendorLookup {

    data class OuiMatch(
        val vendor: String,
        val adapterKey: String,
        val likelyCamera: Boolean
    )

    private val OUI_MAP: Map<String, OuiMatch> = mapOf(
        // Hikvision
        "18:68:CB" to OuiMatch("Hikvision", "HIKVISION", true),
        "28:57:BE" to OuiMatch("Hikvision", "HIKVISION", true),
        "44:19:B6" to OuiMatch("Hikvision", "HIKVISION", true),
        "4C:BD:8F" to OuiMatch("Hikvision", "HIKVISION", true),
        "54:C4:15" to OuiMatch("Hikvision", "HIKVISION", true),
        "68:6D:BC" to OuiMatch("Hikvision", "HIKVISION", true),
        "A4:14:37" to OuiMatch("Hikvision", "HIKVISION", true),
        "BC:AD:28" to OuiMatch("Hikvision", "HIKVISION", true),
        "C0:56:E3" to OuiMatch("Hikvision", "HIKVISION", true),
        "C4:2F:90" to OuiMatch("Hikvision", "HIKVISION", true),
        "E0:50:8B" to OuiMatch("Hikvision", "HIKVISION", true),
        "F8:4D:FC" to OuiMatch("Hikvision", "HIKVISION", true),
        // Dahua / Imou / Lorex / Amcrest
        "14:A7:8B" to OuiMatch("Dahua", "DAHUA", true),
        "38:AF:29" to OuiMatch("Dahua", "DAHUA", true),
        "3C:EF:8C" to OuiMatch("Dahua", "DAHUA", true),
        "4C:11:BF" to OuiMatch("Dahua", "DAHUA", true),
        "90:02:A9" to OuiMatch("Dahua", "DAHUA", true),
        "A0:BD:1D" to OuiMatch("Dahua", "DAHUA", true),
        "E4:24:6C" to OuiMatch("Dahua", "DAHUA", true),
        "B4:A3:82" to OuiMatch("Dahua / Amcrest / Lorex", "DAHUA", true),
        "9C:8E:CD" to OuiMatch("Amcrest", "DAHUA", true),
        "64:16:66" to OuiMatch("Imou / Dahua", "DAHUA", true),
        // CP Plus (Aditya Infotech)
        "00:1A:3F" to OuiMatch("CP Plus", "CP_PLUS", true),
        "24:52:6A" to OuiMatch("CP Plus", "CP_PLUS", true),
        "E0:62:90" to OuiMatch("CP Plus", "CP_PLUS", true),
        // Uniview (UNV)
        "48:EA:63" to OuiMatch("Uniview (UNV)", "GENERIC", true),
        "6C:F1:7E" to OuiMatch("Uniview (UNV)", "GENERIC", true),
        "B4:4C:3B" to OuiMatch("Uniview (UNV)", "GENERIC", true),
        // Ezviz
        "60:F4:94" to OuiMatch("Ezviz", "HIKVISION", true),
        "D4:E8:53" to OuiMatch("Ezviz", "HIKVISION", true),
        "E8:AB:FA" to OuiMatch("Ezviz", "HIKVISION", true),
        // Axis
        "00:40:8C" to OuiMatch("Axis Communications", "GENERIC", true),
        "AC:CC:8E" to OuiMatch("Axis Communications", "GENERIC", true),
        "B8:A4:4F" to OuiMatch("Axis Communications", "GENERIC", true),
        // Reolink
        "EC:71:DB" to OuiMatch("Reolink", "GENERIC", true),
        // Xiongmai / XMeye / HiSilicon OEM
        "00:12:12" to OuiMatch("Xiongmai (XMeye)", "GENERIC", true),
        "00:12:16" to OuiMatch("Xiongmai (XMeye)", "GENERIC", true),
        "68:9E:19" to OuiMatch("HiSilicon CCTV OEM", "GENERIC", true),
        // Provision-ISR / Tiandy
        "00:02:D1" to OuiMatch("Tiandy / Vivotek OEM", "GENERIC", true),
        "7C:2A:31" to OuiMatch("Provision-ISR", "GENERIC", true),
        // Hanwha (Samsung Techwin) / Bosch / Honeywell / Sony / Panasonic
        "00:09:18" to OuiMatch("Hanwha / Samsung", "GENERIC", true),
        "00:16:6C" to OuiMatch("Hanwha / Samsung", "GENERIC", true),
        "00:07:5F" to OuiMatch("Bosch Security", "GENERIC", true),
        "00:10:BE" to OuiMatch("Honeywell Security", "GENERIC", true),
        "00:04:4B" to OuiMatch("Sony / Nvidia OEM", "GENERIC", true),
        "00:80:F0" to OuiMatch("Panasonic Security", "GENERIC", true),
        // TP-Link / Tapo / Vigi
        "14:EB:B6" to OuiMatch("TP-Link / Tapo / Vigi", "GENERIC", true),
        "50:C7:BF" to OuiMatch("TP-Link / Tapo / Vigi", "GENERIC", true),
        "60:32:B1" to OuiMatch("TP-Link / Tapo / Vigi", "GENERIC", true),
        "B0:A7:B9" to OuiMatch("TP-Link / Tapo / Vigi", "GENERIC", true),
        "C0:06:C3" to OuiMatch("TP-Link / Tapo / Vigi", "GENERIC", true),
        // Networking / NVR infrastructure
        "00:27:22" to OuiMatch("Ubiquiti", "GENERIC", false),
        "78:8A:20" to OuiMatch("Ubiquiti", "GENERIC", false),
        "F0:9F:C2" to OuiMatch("Ubiquiti", "GENERIC", false),
        "1C:7E:E5" to OuiMatch("D-Link", "GENERIC", false),
        "B8:A3:86" to OuiMatch("D-Link", "GENERIC", false),
        "C8:3A:35" to OuiMatch("Tenda", "GENERIC", false),
        "50:2B:73" to OuiMatch("Tenda", "GENERIC", false),
        "E8:65:D4" to OuiMatch("Mercusys", "GENERIC", false),
        "28:C6:8E" to OuiMatch("Netgear", "GENERIC", false),
        "4C:5E:0C" to OuiMatch("MikroTik", "GENERIC", false),
        "B8:69:F4" to OuiMatch("MikroTik", "GENERIC", false)
    )

    fun normalizeHex(raw: String): String =
        raw.uppercase(Locale.US).filter { it in '0'..'9' || it in 'A'..'F' }

    fun formatMac(raw: String): String {
        val hex = normalizeHex(raw)
        if (hex.length != 12) return raw.trim().uppercase(Locale.US)
        return hex.chunked(2).joinToString(":")
    }

    fun matchesQuery(mac: String, rawQuery: String): Boolean {
        val q = normalizeHex(rawQuery)
        if (q.isEmpty()) return true
        val target = normalizeHex(mac)
        return target.isNotEmpty() && target.contains(q)
    }

    fun lookup(mac: String): OuiMatch? {
        val hex = normalizeHex(mac)
        if (hex.length < 6) return null
        val oui = "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}"
        return OUI_MAP[oui]
    }
}

/**
 * Authorized local IPv4 TCP port scanner running entirely off the main thread on Dispatchers.IO.
 * Uses bounded concurrency, supports ARP MAC resolution across OUI vendors, and multi-subnet scans.
 */
class SubnetScanner {

    data class ProgressUpdate(
        val scannedHosts: Int,
        val totalHosts: Int,
        val currentHost: String,
        val foundDevices: Int
    )

    /**
     * Reads `/proc/net/arp` to map discovered IPv4 addresses to uppercase colon-formatted MAC addresses.
     * Gracefully returns an empty map on devices/SELinux policies where `/proc/net/arp` is restricted.
     */
    fun readArpTable(): Map<String, String> = runCatching {
        val arpFile = File("/proc/net/arp")
        if (!arpFile.exists() || !arpFile.canRead()) return@runCatching emptyMap()
        val map = LinkedHashMap<String, String>()
        arpFile.bufferedReader().useLines { lines ->
            lines.drop(1).forEach { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 4) {
                    val ip = parts[0]
                    val mac = CameraMacVendorLookup.formatMac(parts[3])
                    if (ip.contains('.') && mac.length == 17 && mac != "00:00:00:00:00:00") {
                        map[ip] = mac
                    }
                }
            }
        }
        map
    }.getOrDefault(emptyMap())

    suspend fun scanMultipleSubnets(
        config: ScanConfig,
        subnetPrefixes: List<String>,
        onProgress: (ProgressUpdate) -> Unit,
        onDeviceFound: (DiscoveredDevice) -> Unit
    ): List<DiscoveredDevice> {
        val distinctPrefixes = subnetPrefixes
            .map { it.trim().trimEnd('.') }
            .filter { it.count { ch -> ch == '.' } == 2 }
            .distinct()
        val hosts = distinctPrefixes.flatMap { prefix ->
            (1..254).map { host -> "$prefix.$host" }
        }.distinct()
        val tunedConfig = config.copy(
            timeoutMs = config.timeoutMs.coerceAtMost(240),
            concurrency = config.concurrency.coerceIn(32, 64)
        )
        return scanRange(
            config = tunedConfig,
            hosts = hosts,
            onProgress = onProgress,
            onDeviceFound = onDeviceFound
        )
    }

    suspend fun scanRange(
        config: ScanConfig,
        hosts: List<String>,
        onProgress: (ProgressUpdate) -> Unit,
        onDeviceFound: (DiscoveredDevice) -> Unit
    ): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val semaphore = Semaphore(config.concurrency.coerceIn(4, 64))
        val completed = AtomicInteger(0)
        val foundCount = AtomicInteger(0)
        val total = hosts.size
        val resultsByIp = LinkedHashMap<String, DiscoveredDevice>()
        val resultsLock = Any()

        val initialArp = readArpTable()

        coroutineScope {
            hosts.map { ip ->
                async {
                    ensureActive()
                    semaphore.withPermit {
                        ensureActive()
                        val openPorts = probeHostPorts(ip, config.ports, config.timeoutMs)
                        val done = completed.incrementAndGet()
                        if (openPorts.isNotEmpty()) {
                            val banner = if (80 in openPorts || 8080 in openPorts) {
                                grabSafeHttpServerHeader(ip, if (80 in openPorts) 80 else 8080, config.timeoutMs + 150)
                            } else {
                                ""
                            }
                            val mac = initialArp[ip] ?: readArpTable()[ip] ?: "Not available"
                            val ouiMatch = if (mac != "Not available") CameraMacVendorLookup.lookup(mac) else null
                            val match = DeviceIdentifier.identifyFromNetworkSignals(
                                openPorts = openPorts,
                                httpServerBanner = banner
                            )
                            val manufacturer = when {
                                match.confirmed && match.manufacturer != "Unknown" -> match.manufacturer
                                ouiMatch != null -> ouiMatch.vendor
                                else -> match.manufacturer
                            }
                            val deviceType = when {
                                match.deviceType == DeviceCategory.NVR -> DeviceCategory.NVR
                                ouiMatch?.likelyCamera == true -> DeviceCategory.IP_CAMERA
                                else -> match.deviceType
                            }
                            val evidenceSource = if (ouiMatch != null && !match.confirmed) {
                                "${match.evidenceSource} + MAC OUI"
                            } else {
                                match.evidenceSource
                            }
                            val adapterKey = if (match.adapterKey != "GENERIC") {
                                match.adapterKey
                            } else {
                                ouiMatch?.adapterKey ?: "GENERIC"
                            }
                            val device = DiscoveredDevice(
                                ip = ip,
                                label = "",
                                openPorts = openPorts,
                                manufacturer = manufacturer,
                                model = match.model,
                                firmware = match.firmware,
                                deviceType = deviceType,
                                vendorConfirmed = match.confirmed,
                                evidenceSource = evidenceSource,
                                adapterKey = adapterKey,
                                rtspAvailable = 554 in openPorts || 8554 in openPorts,
                                macAddress = mac,
                                httpServerBanner = banner,
                                notes = match.compatibilityNote
                            )
                            synchronized(resultsLock) { resultsByIp[ip] = device }
                            foundCount.incrementAndGet()
                            onDeviceFound(device)
                        }
                        if (done == 1 || done % 8 == 0 || done == total) {
                            onProgress(ProgressUpdate(done, total, ip, foundCount.get()))
                        }
                    }
                }
            }.awaitAll()
        }

        // Refresh ARP after probing to pick up newly resolved MACs and CCTV OUI hosts with closed ports
        val finalArp = readArpTable()
        val extraDevices = ArrayList<DiscoveredDevice>()
        synchronized(resultsLock) {
            val updatedEntries = resultsByIp.mapValues { (ip, dev) ->
                val freshMac = finalArp[ip]
                if (dev.macAddress == "Not available" && !freshMac.isNullOrBlank()) {
                    val oui = CameraMacVendorLookup.lookup(freshMac)
                    dev.copy(
                        macAddress = freshMac,
                        manufacturer = if (dev.manufacturer == "Unknown" && oui != null) oui.vendor else dev.manufacturer,
                        deviceType = if (dev.deviceType != DeviceCategory.NVR && oui?.likelyCamera == true) DeviceCategory.IP_CAMERA else dev.deviceType,
                        adapterKey = if (dev.adapterKey == "GENERIC" && oui != null) oui.adapterKey else dev.adapterKey,
                        evidenceSource = if (oui != null && !dev.vendorConfirmed) "${dev.evidenceSource} + MAC OUI" else dev.evidenceSource
                    )
                } else {
                    dev
                }
            }
            resultsByIp.clear()
            resultsByIp.putAll(updatedEntries)

            finalArp.forEach { (ip, mac) ->
                if (!resultsByIp.containsKey(ip)) {
                    val oui = CameraMacVendorLookup.lookup(mac)
                    if (oui != null && oui.likelyCamera) {
                        val arpDevice = DiscoveredDevice(
                            ip = ip,
                            openPorts = emptyList(),
                            manufacturer = oui.vendor,
                            deviceType = DeviceCategory.IP_CAMERA,
                            vendorConfirmed = false,
                            evidenceSource = "ARP table MAC OUI match (ports closed/custom)",
                            adapterKey = oui.adapterKey,
                            macAddress = mac,
                            notes = "Found via MAC address OUI in ARP cache. Camera may use a custom port or firewall."
                        )
                        resultsByIp[ip] = arpDevice
                        extraDevices.add(arpDevice)
                    }
                }
            }
        }
        extraDevices.forEach(onDeviceFound)

        synchronized(resultsLock) {
            resultsByIp.values.sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
        }
    }

    private fun probeHostPorts(ip: String, ports: List<Int>, timeoutMs: Int): List<Int> {
        val open = ArrayList<Int>(4)
        for (port in ports) {
            if (isTcpPortOpen(ip, port, timeoutMs)) {
                open.add(port)
            }
        }
        return open
    }

    private fun isTcpPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceIn(150, 2000))
                true
            }
        }.getOrDefault(false)
    }

    /**
     * Reads only the HTTP Server header from an unauthenticated HEAD request on the local LAN.
     * Never sends credentials and never follows redirects.
     */
    private fun grabSafeHttpServerHeader(ip: String, port: Int, timeoutMs: Int): String {
        if (!NetworkSafetyValidator.isPrivateOrLocalIpv4(ip)) return ""
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceIn(200, 1500))
                socket.soTimeout = timeoutMs.coerceIn(200, 1500)
                val req = "HEAD / HTTP/1.1\r\nHost: $ip\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                var lines = 0
                while (lines < 20) {
                    val line = reader.readLine() ?: break
                    lines++
                    if (line.isBlank()) break
                    if (line.startsWith("Server:", ignoreCase = true)) {
                        return@runCatching line.substringAfter(':').trim().take(80)
                    }
                }
                ""
            }
        }.getOrDefault("")
    }
}
