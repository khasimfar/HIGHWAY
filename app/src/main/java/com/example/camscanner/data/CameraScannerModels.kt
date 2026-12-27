package com.example.camscanner.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class CameraScannerSubScreen(val title: String) {
    HOME("IP Camera Scanner"),
    NETWORK_SCAN("Network Scan"),
    ONVIF_DISCOVERY("ONVIF Discovery"),
    DEVICE_DETAILS("Device Details"),
    RTSP_LIVE_VIEW("RTSP Live View"),
    NVR_CHANNELS("NVR Channels"),
    SAVED_DEVICES("Saved Devices"),
    SCAN_REPORTS("Scan Reports")
}

object CameraScanPorts {
    val DEFAULT_PORTS = listOf(80, 81, 88, 443, 554, 8000, 8080, 8081, 8443, 8554, 8899, 34567, 37777, 9000)

    /**
     * Common CCTV/NVR factory-default IPv4 /24 prefixes (in addition to the active local subnet).
     */
    val COMMON_CAMERA_SUBNETS = listOf(
        "192.168.0",
        "192.168.1",
        "192.168.2",
        "192.168.10",
        "192.168.100",
        "192.168.254",
        "10.0.0",
        "10.0.1",
        "172.16.0"
    )

    fun describe(port: Int): String = when (port) {
        80 -> "HTTP Web"
        81 -> "Alt HTTP (CCTV)"
        88 -> "Alt HTTP (IP Cam)"
        443 -> "HTTPS Web"
        554 -> "RTSP Stream"
        8000 -> "SDK / Control (e.g. Hikvision)"
        8080 -> "Alt HTTP"
        8081 -> "Alt HTTP / Stream"
        8443 -> "Alt HTTPS Web"
        8554 -> "Alt RTSP Stream"
        8899 -> "ONVIF / Device Service"
        9000 -> "Media / SDK (Uniview/Generic)"
        34567 -> "TCP SDK (Xiongmai / XMeye)"
        37777 -> "TCP SDK (e.g. Dahua/CP Plus)"
        else -> "TCP/$port"
    }
}

enum class DeviceCategory(val label: String) {
    IP_CAMERA("IP Camera"),
    NVR("NVR / DVR"),
    POSSIBLE_CAMERA("Possible Camera / Network Device"),
    UNKNOWN("Unknown Device")
}

data class NetworkInterfaceInfo(
    val transportType: String = "Unknown",
    val localIp: String = "",
    val prefixLength: Int = 24,
    val suggestedStartIp: String = "192.168.1.1",
    val suggestedEndIp: String = "192.168.1.254",
    val macAddressLabel: String = "Not available",
    val isConnected: Boolean = false
)

data class ScanConfig(
    val autoDetectSubnet: Boolean = true,
    val startIp: String = "192.168.1.1",
    val endIp: String = "192.168.1.254",
    val maxAddresses: Int = 1024,
    val ports: List<Int> = CameraScanPorts.DEFAULT_PORTS,
    val timeoutMs: Int = 380,
    val concurrency: Int = 36,
    val scanAllIpSeries: Boolean = false,
    val macLookupQuery: String = ""
)

data class OnvifDeviceInfo(
    val xAddr: String,
    val manufacturer: String = "",
    val model: String = "",
    val firmwareVersion: String = "",
    val serialNumber: String = "",
    val hardwareId: String = "",
    val scopes: List<String> = emptyList(),
    val authRequired: Boolean = false,
    val note: String = ""
)

data class VendorMatch(
    val manufacturer: String = "Unknown",
    val model: String = "",
    val firmware: String = "",
    val deviceType: DeviceCategory = DeviceCategory.POSSIBLE_CAMERA,
    val confirmed: Boolean = false,
    val evidenceSource: String = "Port heuristic (tentative)",
    val adapterKey: String = "GENERIC",
    val compatibilityNote: String = ""
)

data class DiscoveredDevice(
    val ip: String,
    val label: String = "",
    val openPorts: List<Int> = emptyList(),
    val manufacturer: String = "Unknown",
    val model: String = "",
    val firmware: String = "",
    val deviceType: DeviceCategory = DeviceCategory.POSSIBLE_CAMERA,
    val vendorConfirmed: Boolean = false,
    val evidenceSource: String = "Port heuristic (tentative)",
    val adapterKey: String = "GENERIC",
    val onvifXAddr: String = "",
    val rtspAvailable: Boolean = false,
    val macAddress: String = "Not available",
    val httpServerBanner: String = "",
    val notes: String = "",
    val discoveredAtMs: Long = System.currentTimeMillis()
)

data class NvrChannel(
    val channelNumber: Int,
    val name: String,
    val online: Boolean?,
    val streamUri: String = "",
    val note: String = ""
)

data class NvrEnumerationResult(
    val adapterName: String,
    val supported: Boolean,
    val channels: List<NvrChannel> = emptyList(),
    val message: String,
    val compatibilityNote: String = ""
)

@Entity(tableName = "saved_cameras")
data class SavedCameraEntity(
    @PrimaryKey val ip: String,
    val label: String,
    val openPortsCsv: String,
    val manufacturer: String,
    val model: String,
    val firmware: String,
    val deviceType: String,
    val vendorConfirmed: Boolean,
    val adapterKey: String,
    val onvifXAddr: String,
    val rtspAvailable: Boolean,
    val rtspTemplateUrl: String, // strictly credential-free!
    val macAddress: String,
    val hasStoredCredential: Boolean,
    val notes: String,
    val updatedAtMs: Long
) {
    fun toDiscoveredDevice(): DiscoveredDevice = DiscoveredDevice(
        ip = ip,
        label = label,
        openPorts = openPortsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.sorted(),
        manufacturer = manufacturer,
        model = model,
        firmware = firmware,
        deviceType = DeviceCategory.entries.firstOrNull { it.name == deviceType } ?: DeviceCategory.POSSIBLE_CAMERA,
        vendorConfirmed = vendorConfirmed,
        evidenceSource = if (vendorConfirmed) "Saved (API/ONVIF confirmed)" else "Saved (tentative)",
        adapterKey = adapterKey,
        onvifXAddr = onvifXAddr,
        rtspAvailable = rtspAvailable,
        macAddress = macAddress.ifBlank { "Not available" },
        notes = notes,
        discoveredAtMs = updatedAtMs
    )
}

@Entity(tableName = "scan_history")
data class ScanHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val scanType: String, // SUBNET_SCAN or ONVIF_DISCOVERY
    val networkType: String,
    val targetRange: String,
    val deviceCount: Int,
    val summaryCsv: String, // IP|type|vendor|model|ports|notes lines (zero secrets!)
    val notes: String
)

object RtspSuggestions {
    /**
     * Editable stream path suggestions only — never guesses passwords or guarantees compatibility.
     */
    fun suggestionsFor(ip: String, adapterKey: String): List<Pair<String, String>> {
        val host = ip.trim().ifBlank { "192.168.1.10" }
        return buildList {
            when (adapterKey.uppercase()) {
                "HIKVISION" -> {
                    add("Hikvision Main (Ch1)" to "rtsp://$host:554/Streaming/Channels/101")
                    add("Hikvision Sub (Ch1)" to "rtsp://$host:554/Streaming/Channels/102")
                }
                "DAHUA", "CP_PLUS" -> {
                    add("Dahua / CP Plus Main" to "rtsp://$host:554/cam/realmonitor?channel=1&subtype=0")
                    add("Dahua / CP Plus Sub" to "rtsp://$host:554/cam/realmonitor?channel=1&subtype=1")
                }
                else -> {
                    add("Generic Stream 1" to "rtsp://$host:554/stream1")
                    add("Generic H.264" to "rtsp://$host:554/h264/ch1/main/av_stream")
                    add("Hikvision Pattern" to "rtsp://$host:554/Streaming/Channels/101")
                    add("Dahua/CP Plus Pattern" to "rtsp://$host:554/cam/realmonitor?channel=1&subtype=0")
                }
            }
            add("Generic Main Path" to "rtsp://$host:554/live/ch00_0")
        }.distinctBy { it.second }
    }
}
