package com.example.data

import androidx.annotation.Keep
import com.google.firebase.firestore.IgnoreExtraProperties
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Audit entry appended whenever a technician is assigned or reassigned.
 * All timestamps are stored in ISO-8601 UTC format and displayed in IST.
 */
@Keep
@IgnoreExtraProperties
data class TicketAssignmentHistoryEntry(
    val technicianId: String = "",
    val technicianName: String = "",
    val assignedAt: String = "",
    val assignedByUid: String = "",
    val reason: String = ""
)

/**
 * Audit entry appended whenever a scheduled visit window is changed/rescheduled.
 * All timestamps are stored in ISO-8601 UTC format and displayed in IST.
 */
@Keep
@IgnoreExtraProperties
data class TicketRescheduleHistoryEntry(
    val previousStart: String = "",
    val previousEnd: String = "",
    val newStart: String = "",
    val newEnd: String = "",
    val changedAt: String = "",
    val changedByUid: String = "",
    val reason: String = ""
)

data class VisitSlotWindow(
    val label: String,
    val startHour: Int,
    val endHour: Int
)

object TicketScheduling {
    val IST_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    val UTC_ZONE: TimeZone = TimeZone.getTimeZone("UTC")

    private const val ISO_UTC_PATTERN = "yyyy-MM-dd'T'HH:mm:ss'Z'"
    private const val IST_DATETIME_PATTERN = "dd MMM yyyy, hh:mm a"
    private const val IST_DATE_PATTERN = "dd MMM yyyy"
    private const val IST_TIME_PATTERN = "hh:mm a"
    private const val ISO_DATE_PATTERN = "yyyy-MM-dd"

    val VISIT_WINDOWS: List<VisitSlotWindow> = listOf(
        VisitSlotWindow("09:00–11:00", 9, 11),
        VisitSlotWindow("11:00–13:00", 11, 13),
        VisitSlotWindow("14:00–16:00", 14, 16),
        VisitSlotWindow("16:00–18:00", 16, 18)
    )

    private val ACTIVE_CONFLICT_STATUSES = setOf(
        "NEW", "AVAILABLE", "OPEN", "ASSIGNED", "TECH_EN_ROUTE",
        "IN_PROGRESS", "PARTIALLY_COMPLETED", "RESCHEDULED", "REOPENED", "URGENT"
    )

    private fun utcFormat(): SimpleDateFormat =
        SimpleDateFormat(ISO_UTC_PATTERN, Locale.US).apply { timeZone = UTC_ZONE }

    private fun istFormat(pattern: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = IST_ZONE }

    fun nowUtcIso(): String = utcFormat().format(Date())

    fun epochMillisToUtcIso(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return utcFormat().format(Date(epochMs))
    }

    fun parseIsoUtcToMillis(raw: String?): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm'Z'"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = UTC_ZONE
                    isLenient = false
                }.parse(clean)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(clean)?.time
        }.getOrNull()
    }

    fun buildIsoUtcFromIst(
        year: Int,
        monthZeroBased: Int,
        dayOfMonth: Int,
        hourOfDay24: Int,
        minute: Int
    ): String {
        val cal = Calendar.getInstance(IST_ZONE).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, hourOfDay24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return utcFormat().format(cal.time)
    }

    fun buildIstWindowFromDate(
        year: Int,
        monthZeroBased: Int,
        dayOfMonth: Int,
        window: VisitSlotWindow
    ): Pair<String, String> {
        val start = buildIsoUtcFromIst(year, monthZeroBased, dayOfMonth, window.startHour, 0)
        val end = buildIsoUtcFromIst(year, monthZeroBased, dayOfMonth, window.endHour, 0)
        return start to end
    }

    fun buildPreferredSlotLabel(year: Int, monthZeroBased: Int, dayOfMonth: Int, windowLabel: String): String {
        val cal = Calendar.getInstance(IST_ZONE).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dateStr = istFormat(IST_DATE_PATTERN).format(cal.time)
        return "$dateStr • $windowLabel"
    }

    fun buildPreferredSlotFromDateIso(isoDate: String, windowLabel: String): String {
        val clean = isoDate.trim()
        if (clean.isEmpty()) return windowLabel
        return "$clean • $windowLabel"
    }

    fun formatIstDateTime(isoUtc: String?): String {
        val ms = parseIsoUtcToMillis(isoUtc) ?: return ""
        return "${istFormat(IST_DATETIME_PATTERN).format(Date(ms))} IST"
    }

    fun formatIstDateOnly(isoUtc: String?): String {
        val ms = parseIsoUtcToMillis(isoUtc) ?: return ""
        return istFormat(IST_DATE_PATTERN).format(Date(ms))
    }

    fun formatIstTimeOnly(isoUtc: String?): String {
        val ms = parseIsoUtcToMillis(isoUtc) ?: return ""
        return istFormat(IST_TIME_PATTERN).format(Date(ms))
    }

    fun formatIsoDateOnlyIst(isoUtc: String?): String {
        val ms = parseIsoUtcToMillis(isoUtc) ?: return ""
        return istFormat(ISO_DATE_PATTERN).format(Date(ms))
    }

    fun formatScheduledWindowIst(
        scheduledStartUtc: String?,
        scheduledEndUtc: String?,
        fallback: String = ""
    ): String {
        val startMs = parseIsoUtcToMillis(scheduledStartUtc)
        val endMs = parseIsoUtcToMillis(scheduledEndUtc)
        return when {
            startMs != null && endMs != null -> {
                val startDate = istFormat(IST_DATE_PATTERN).format(Date(startMs))
                val endDate = istFormat(IST_DATE_PATTERN).format(Date(endMs))
                val startTime = istFormat(IST_TIME_PATTERN).format(Date(startMs))
                val endTime = istFormat(IST_TIME_PATTERN).format(Date(endMs))
                if (startDate == endDate) {
                    "$startDate • $startTime – $endTime IST"
                } else {
                    "$startDate $startTime – $endDate $endTime IST"
                }
            }
            startMs != null -> "${istFormat(IST_DATETIME_PATTERN).format(Date(startMs))} IST"
            else -> fallback
        }
    }

    fun defaultIstTodayPlusWindow(windowIndex: Int = 0): Triple<Calendar, String, String> {
        val nowIst = Calendar.getInstance(IST_ZONE)
        val chosen = VISIT_WINDOWS.getOrElse(windowIndex) { VISIT_WINDOWS.first() }
        // If current IST time is already past the chosen window's start hour, shift to tomorrow
        val dateCal = (nowIst.clone() as Calendar).apply {
            if (get(Calendar.HOUR_OF_DAY) >= chosen.startHour) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        val (startUtc, endUtc) = buildIstWindowFromDate(
            dateCal.get(Calendar.YEAR),
            dateCal.get(Calendar.MONTH),
            dateCal.get(Calendar.DAY_OF_MONTH),
            chosen
        )
        return Triple(dateCal, startUtc, endUtc)
    }

    fun isValidWindow(startUtc: String?, endUtc: String?): Boolean {
        val startMs = parseIsoUtcToMillis(startUtc) ?: return false
        val endMs = parseIsoUtcToMillis(endUtc) ?: return false
        return endMs > startMs
    }

    /**
     * Checks whether [technicianId] already has an active ticket whose scheduled visit window
     * overlaps [candidateStartUtc]..[candidateEndUtc]. Uses standard half-open interval overlap:
     * existingStart < candidateEnd && candidateStart < existingEnd.
     */
    fun findSchedulingConflicts(
        tickets: List<CustomerServiceTicket>,
        technicianId: String,
        candidateStartUtc: String?,
        candidateEndUtc: String?,
        excludeTicketId: String = ""
    ): List<CustomerServiceTicket> {
        val techId = technicianId.trim()
        if (techId.isEmpty()) return emptyList()
        val candStartMs = parseIsoUtcToMillis(candidateStartUtc) ?: return emptyList()
        val candEndMs = parseIsoUtcToMillis(candidateEndUtc) ?: return emptyList()
        if (candEndMs <= candStartMs) return emptyList()

        return tickets.filter { ticket ->
            if (excludeTicketId.isNotBlank() && ticket.id == excludeTicketId) return@filter false
            val ticketTechId = ticket.effectiveAssignedTechnicianId
            if (ticketTechId != techId) return@filter false
            if (ticket.status.uppercase(Locale.US) !in ACTIVE_CONFLICT_STATUSES) return@filter false
            val existingStartMs = parseIsoUtcToMillis(ticket.scheduledStart) ?: return@filter false
            val existingEndMs = parseIsoUtcToMillis(ticket.scheduledEnd) ?: return@filter false
            existingStartMs < candEndMs && candStartMs < existingEndMs
        }
    }

    fun sortTicketsByVisitTime(tickets: List<CustomerServiceTicket>): List<CustomerServiceTicket> {
        return tickets.sortedWith(
            compareBy<CustomerServiceTicket>(
                { ticket ->
                    val statusUpper = ticket.status.uppercase(Locale.US)
                    if (statusUpper == "CLOSED" || statusUpper == "COMPLETED") 2 else 0
                },
                { ticket ->
                    val ms = parseIsoUtcToMillis(ticket.scheduledStart)
                    if (ms != null) 0 else 1
                },
                { ticket ->
                    parseIsoUtcToMillis(ticket.scheduledStart) ?: Long.MAX_VALUE
                },
                { ticket ->
                    -(ticket.createdAt?.seconds ?: 0L)
                }
            )
        )
    }

    fun historyListToFirestoreMaps(entries: List<TicketAssignmentHistoryEntry>): List<Map<String, String>> =
        entries.takeLast(50).map { entry ->
            mapOf(
                "technicianId" to entry.technicianId.take(128),
                "technicianName" to entry.technicianName.take(100),
                "assignedAt" to entry.assignedAt.take(40),
                "assignedByUid" to entry.assignedByUid.take(128),
                "reason" to entry.reason.take(200)
            )
        }

    fun rescheduleListToFirestoreMaps(entries: List<TicketRescheduleHistoryEntry>): List<Map<String, String>> =
        entries.takeLast(50).map { entry ->
            mapOf(
                "previousStart" to entry.previousStart.take(40),
                "previousEnd" to entry.previousEnd.take(40),
                "newStart" to entry.newStart.take(40),
                "newEnd" to entry.newEnd.take(40),
                "changedAt" to entry.changedAt.take(40),
                "changedByUid" to entry.changedByUid.take(128),
                "reason" to entry.reason.take(200)
            )
        }

    fun calendarInIstFromUtcIso(isoUtc: String?): Calendar {
        val ms = parseIsoUtcToMillis(isoUtc)
        return Calendar.getInstance(IST_ZONE).apply {
            if (ms != null) timeInMillis = ms
        }
    }
}
