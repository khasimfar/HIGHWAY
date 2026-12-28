package com.example.data

import java.util.Locale

data class SiteMaterialLine(
    val name: String = "",
    val qty: Double = 1.0,
    val unit: String = "Nos",
    val rate: Double = 0.0
)

data class DailySiteMaterialEntry(
    val dateKey: String = "",
    val usedItems: List<SiteMaterialLine> = emptyList(),
    val pendingItems: List<SiteMaterialLine> = emptyList(),
    val note: String = "",
    val updatedBy: String = ""
)

object DailySiteMaterialHelper {
    private const val TAG_MAT = "[MAT]"

    fun isCctvInstallation(category: String): Boolean {
        val clean = category.trim().lowercase(Locale.US)
        return clean.contains("cctv") && clean.contains("install")
    }

    private fun fmtQty(q: Double): String =
        if (q % 1.0 == 0.0) q.toLong().toString() else String.format(Locale.US, "%.2f", q)

    private fun sanitizeToken(raw: String): String =
        raw.replace("|", "/").replace(";", ",").replace("~", "-").trim()

    private fun encodeLines(items: List<SiteMaterialLine>): String =
        items.filter { it.name.isNotBlank() && it.qty > 0.0 }
            .joinToString("; ") { item ->
                val cleanName = sanitizeToken(item.name)
                val cleanUnit = sanitizeToken(item.unit.ifBlank { "Nos" })
                val ratePart = if (item.rate > 0.0) " @${String.format(Locale.US, "%.2f", item.rate)}" else ""
                "$cleanName x${fmtQty(item.qty)} $cleanUnit$ratePart"
            }

    private fun decodeLines(section: String): List<SiteMaterialLine> {
        val clean = section.trim()
        if (clean.isBlank() || clean.equals("None", ignoreCase = true)) return emptyList()
        val lineRegex = Regex("""^(.+?)\s+x([0-9]+(?:\.[0-9]+)?)\s+([^\s@]+)(?:\s+@([0-9]+(?:\.[0-9]+)?))?$""")
        return clean.split(";").mapNotNull { token ->
            val part = token.trim()
            if (part.isBlank()) return@mapNotNull null
            val match = lineRegex.matchEntire(part)
            if (match != null) {
                SiteMaterialLine(
                    name = match.groupValues[1].trim(),
                    qty = match.groupValues[2].toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0,
                    unit = match.groupValues[3].trim().ifBlank { "Nos" },
                    rate = match.groupValues[4].toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                )
            } else {
                SiteMaterialLine(name = part, qty = 1.0, unit = "Nos", rate = 0.0)
            }
        }
    }

    /**
     * Encodes a daily site material log into a human-readable string safe for
     * `service_tickets.dailyWorkLogs` under existing Firestore rules.
     */
    fun encodeLogEntry(entry: DailySiteMaterialEntry): String {
        val date = entry.dateKey.trim().ifBlank { todayIstDateKey() }
        val usedStr = encodeLines(entry.usedItems).ifBlank { "None" }
        val pendingStr = encodeLines(entry.pendingItems).ifBlank { "None" }
        val noteStr = sanitizeToken(entry.note).take(160)
        val byStr = sanitizeToken(entry.updatedBy.ifBlank { "Staff" }).take(40)
        return buildString {
            append("[$date]$TAG_MAT Used: $usedStr | Pending: $pendingStr")
            if (noteStr.isNotBlank()) append(" | Note: $noteStr")
            append(" | By: $byStr")
        }
    }

    fun parseLogEntry(raw: String): DailySiteMaterialEntry? {
        val idx = raw.indexOf(TAG_MAT)
        if (idx < 0) return null
        val dateKey = raw.substring(0, idx).trim().removePrefix("[").removeSuffix("]").trim()
        val body = raw.substring(idx + TAG_MAT.length).trim()
        val parts = body.split("|").map { it.trim() }
        var used = emptyList<SiteMaterialLine>()
        var pending = emptyList<SiteMaterialLine>()
        var note = ""
        var updatedBy = ""
        for (p in parts) {
            when {
                p.startsWith("Used:", ignoreCase = true) -> {
                    used = decodeLines(p.substringAfter(":"))
                }
                p.startsWith("Pending:", ignoreCase = true) -> {
                    pending = decodeLines(p.substringAfter(":"))
                }
                p.startsWith("Note:", ignoreCase = true) -> {
                    note = p.substringAfter(":").trim()
                }
                p.startsWith("By:", ignoreCase = true) -> {
                    updatedBy = p.substringAfter(":").trim()
                }
            }
        }
        return DailySiteMaterialEntry(
            dateKey = dateKey,
            usedItems = used,
            pendingItems = pending,
            note = note,
            updatedBy = updatedBy
        )
    }

    fun parseTicketMaterialLogs(ticket: CustomerServiceTicket): List<DailySiteMaterialEntry> =
        ticket.dailyWorkLogs.mapNotNull(::parseLogEntry)

    fun latestPendingMaterials(entries: List<DailySiteMaterialEntry>): List<SiteMaterialLine> =
        entries.lastOrNull()?.pendingItems.orEmpty()

    /**
     * Aggregates all daily-wise USED materials across days into invoice line items,
     * merging lines with the same name/unit/rate.
     */
    fun aggregateUsedAsInvoiceLines(
        entries: List<DailySiteMaterialEntry>,
        gstEnabled: Boolean
    ): List<GstLineItem> {
        val grouped = linkedMapOf<String, SiteMaterialLine>()
        for (entry in entries) {
            for (line in entry.usedItems) {
                val key = "${line.name.trim().lowercase(Locale.US)}|${line.unit.trim().lowercase(Locale.US)}|${String.format(Locale.US, "%.2f", line.rate)}"
                val existing = grouped[key]
                grouped[key] = if (existing != null) {
                    existing.copy(qty = existing.qty + line.qty)
                } else {
                    line
                }
            }
        }
        return grouped.values.mapIndexed { idx, line ->
            GstBillingCalculator.computeLine(
                productId = "",
                sku = "SITE-${idx + 1}",
                name = line.name,
                hsnSac = "8525",
                qty = line.qty,
                unit = line.unit.ifBlank { "Nos" },
                rate = line.rate,
                discountPercent = 0.0,
                gstRatePercent = if (gstEnabled) 18.0 else 0.0,
                isInterState = false,
                taxEnabled = gstEnabled,
                barcode = "SITE-${idx + 1}"
            )
        }
    }

    /**
     * Formats daily-wise material used + pending material summary for invoice notes & printed PDFs.
     */
    fun formatInvoiceDailyMaterialSummary(entries: List<DailySiteMaterialEntry>): String {
        if (entries.isEmpty()) return ""
        return buildString {
            appendLine("Daily Site Material Used:")
            entries.forEach { e ->
                val usedTxt = if (e.usedItems.isNotEmpty()) {
                    e.usedItems.joinToString(", ") { "${it.name} x${fmtQty(it.qty)} ${it.unit}" }
                } else "None"
                appendLine("- ${e.dateKey}: $usedTxt")
            }
            val latestPending = latestPendingMaterials(entries)
            if (latestPending.isNotEmpty()) {
                val pendTxt = latestPending.joinToString(", ") { "${it.name} x${fmtQty(it.qty)} ${it.unit}" }
                appendLine("Pending Material on Site: $pendTxt")
            }
        }.trim()
    }
}
