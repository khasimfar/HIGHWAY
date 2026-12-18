package com.example.camscanner.data

import com.example.camscanner.security.NetworkSafetyValidator
import kotlinx.coroutines.flow.Flow

class CameraScannerRepository(private val dao: CameraScannerDao) {

    val savedCameras: Flow<List<SavedCameraEntity>> = dao.observeSavedCameras()
    val scanHistory: Flow<List<ScanHistoryEntity>> = dao.observeScanHistory()

    suspend fun saveDevice(
        device: DiscoveredDevice,
        rtspTemplateUrl: String = "",
        hasStoredCredential: Boolean = false
    ) {
        val cleanRtsp = if (rtspTemplateUrl.isNotBlank()) {
            NetworkSafetyValidator.stripUrlCredentials(rtspTemplateUrl)
        } else {
            ""
        }
        val entity = SavedCameraEntity(
            ip = device.ip.trim(),
            label = device.label.trim().ifBlank { "${device.manufacturer} (${device.ip})" }.take(80),
            openPortsCsv = device.openPorts.distinct().sorted().joinToString(","),
            manufacturer = device.manufacturer.take(60),
            model = device.model.take(80),
            firmware = device.firmware.take(60),
            deviceType = device.deviceType.name,
            vendorConfirmed = device.vendorConfirmed,
            adapterKey = device.adapterKey,
            onvifXAddr = NetworkSafetyValidator.stripUrlCredentials(device.onvifXAddr),
            rtspAvailable = device.rtspAvailable,
            rtspTemplateUrl = cleanRtsp,
            macAddress = device.macAddress.ifBlank { "Not available" },
            hasStoredCredential = hasStoredCredential,
            notes = NetworkSafetyValidator.redactSecrets(device.notes).take(240),
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertSavedCamera(entity)
    }

    suspend fun deleteSavedDevice(ip: String) {
        dao.deleteSavedCamera(ip)
    }

    suspend fun recordScanHistory(
        scanType: String,
        networkType: String,
        targetRange: String,
        devices: List<DiscoveredDevice>,
        notes: String = ""
    ) {
        val safeSummary = devices.joinToString("\n") { d ->
            listOf(
                d.ip,
                d.deviceType.label,
                d.manufacturer,
                d.model,
                d.openPorts.joinToString(" "),
                NetworkSafetyValidator.redactSecrets(d.notes).replace("|", "/")
            ).joinToString("|")
        }
        dao.insertScanHistory(
            ScanHistoryEntity(
                timestampMs = System.currentTimeMillis(),
                scanType = scanType,
                networkType = networkType,
                targetRange = targetRange,
                deviceCount = devices.size,
                summaryCsv = safeSummary.take(8000),
                notes = NetworkSafetyValidator.redactSecrets(notes).take(240)
            )
        )
    }

    suspend fun deleteScanHistory(id: Long) {
        dao.deleteScanHistory(id)
    }
}
