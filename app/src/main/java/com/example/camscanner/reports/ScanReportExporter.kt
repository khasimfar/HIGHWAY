package com.example.camscanner.reports

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.ScanHistoryEntity
import com.example.camscanner.security.NetworkSafetyValidator
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports scan results and history to UTF-8 BOM CSV without EVER including passwords or tokens.
 */
object ScanReportExporter {

    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun buildCsv(devices: List<DiscoveredDevice>, scanNotes: String = ""): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("Timestamp,IP Address,Device Type,Manufacturer,Model,Firmware,Open Ports,ONVIF URL,RTSP Available,MAC Address,Notes\r\n")
        for (d in devices) {
            val row = listOf(
                timeFmt.format(Date(d.discoveredAtMs)),
                d.ip,
                d.deviceType.label,
                d.manufacturer,
                d.model,
                d.firmware,
                d.openPorts.joinToString(" "),
                NetworkSafetyValidator.stripUrlCredentials(d.onvifXAddr),
                if (d.rtspAvailable) "Yes" else "No",
                d.macAddress.ifBlank { "Not available" },
                NetworkSafetyValidator.redactSecrets(d.notes.ifBlank { scanNotes })
            )
            sb.append(row.joinToString(",") { csvEscape(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun buildHistoryCsv(history: ScanHistoryEntity): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("Timestamp,Scan Type,Network,Target Range,IP Address,Device Type,Manufacturer,Model,Open Ports,Notes\r\n")
        val ts = timeFmt.format(Date(history.timestampMs))
        val lines = history.summaryCsv.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) {
            sb.append(
                listOf(ts, history.scanType, history.networkType, history.targetRange, "", "", "", "", "", NetworkSafetyValidator.redactSecrets(history.notes))
                    .joinToString(",") { csvEscape(it) }
            ).append("\r\n")
        } else {
            for (line in lines) {
                val p = line.split('|')
                sb.append(
                    listOf(
                        ts,
                        history.scanType,
                        history.networkType,
                        history.targetRange,
                        p.getOrNull(0).orEmpty(),
                        p.getOrNull(1).orEmpty(),
                        p.getOrNull(2).orEmpty(),
                        p.getOrNull(3).orEmpty(),
                        p.getOrNull(4).orEmpty(),
                        NetworkSafetyValidator.redactSecrets(p.getOrNull(5).orEmpty())
                    ).joinToString(",") { csvEscape(it) }
                ).append("\r\n")
            }
        }
        return sb.toString()
    }

    fun exportAndShareCsv(context: Context, fileNamePrefix: String, csvContent: String): Result<File> {
        return runCatching {
            val dir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val safeName = fileNamePrefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(40)
            val file = File(dir, "${safeName}_${System.currentTimeMillis()}.csv")
            file.writeText(csvContent, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Highway Eye Network — Camera Scan Report")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Scan Report CSV"))
            file
        }
    }

    private fun csvEscape(raw: String): String {
        val safeFormula = if (raw.firstOrNull() in listOf('=', '+', '-', '@')) "'$raw" else raw
        return if (safeFormula.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"${safeFormula.replace("\"", "\"\"")}\""
        } else {
            safeFormula
        }
    }
}
