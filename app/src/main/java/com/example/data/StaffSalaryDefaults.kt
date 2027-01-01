package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

enum class DailySalaryDayStatus(
    val label: String,
    val shortBadge: String,
    val dayFactor: Double
) {
    PRESENT("Present", "P", 1.0),
    HALF_DAY("Half Day", "H", 0.5),
    ABSENT("Absent", "A", 0.0),
    UPCOMING("Upcoming", "", 0.0)
}

data class DailySalaryEntry(
    val dateKey: String,
    val dayOfMonth: Int,
    val status: DailySalaryDayStatus,
    val earnedInr: Double,
    val reasonNote: String = "",
    val isAdminOverride: Boolean = false
)

data class FixedStaffSalaryPlan(
    val displayName: String,
    val matchKey: String,
    val monthlySalaryInr: Double,
    val defaultAdvanceInr: Double = 0.0
) {
    val dailyRate365Inr: Double
        get() = StaffSalaryDefaults.dailyRateFromMonthly365(monthlySalaryInr)
}

data class MonthlyAutoSalaryRow(
    val name: String,
    val employeeId: String,
    val staffProfile: UserProfile?,
    val monthlyBaseSalaryInr: Double,
    val dailyRate365Inr: Double,
    val fullDays: Int,
    val halfDays: Int,
    val absentDays: Int,
    val upcomingDays: Int,
    val workedDays: Double,
    val daysInMonth: Int,
    val earnedMonthlySalaryInr: Double,
    val advancePaidInr: Double = 0.0,
    val advancePendingInr: Double = 0.0,
    val netPayableInr: Double = earnedMonthlySalaryInr,
    val dayEntries: List<DailySalaryEntry> = emptyList(),
    val todayAutoAbsentAfter1Pm: Boolean = false,
    val defaultAdvanceInr: Double = 0.0,
    val effectiveAdvanceInr: Double = advancePaidInr,
    val netAfterEffectiveAdvanceInr: Double = netPayableInr,
    val remainingAdvanceBalanceInr: Double = 0.0,
    val fullMonthNetAfterAdvanceInr: Double = (monthlyBaseSalaryInr - effectiveAdvanceInr).coerceAtLeast(0.0),
    val fullMonthRemainingAdvanceInr: Double = (effectiveAdvanceInr - monthlyBaseSalaryInr).coerceAtLeast(0.0),
    val usingDefaultAdvance: Boolean = false
)

object StaffSalaryDefaults {
    const val WORKING_DAYS_PER_YEAR = 365.0
    const val CHECK_IN_CUTOFF_HOUR = 13 // 13:00 (1:00 PM) local time
    const val ADVANCE_DOC_PREFIX = "adv_"
    const val ADVANCE_NOTE_TAG = "[ADVANCE]"

    val FIXED_STAFF_PLANS: List<FixedStaffSalaryPlan> = listOf(
        FixedStaffSalaryPlan(displayName = "Anil", matchKey = "anil", monthlySalaryInr = 15_000.0, defaultAdvanceInr = 25_000.0),
        FixedStaffSalaryPlan(displayName = "Adil", matchKey = "adil", monthlySalaryInr = 10_500.0, defaultAdvanceInr = 0.0),
        FixedStaffSalaryPlan(displayName = "Venkat", matchKey = "venkat", monthlySalaryInr = 10_500.0, defaultAdvanceInr = 0.0),
        FixedStaffSalaryPlan(displayName = "Srikanth", matchKey = "srikanth", monthlySalaryInr = 10_500.0, defaultAdvanceInr = 0.0)
    )

    fun round2(value: Double): Double = (value * 100.0).roundToLong() / 100.0

    fun currentTodayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun currentHourOfDay(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /**
     * Auto-calculates daily wage based on all 365 working days in a year:
     * Daily Rate = (Monthly Salary * 12) / 365
     */
    fun dailyRateFromMonthly365(monthlySalaryInr: Double): Double {
        if (monthlySalaryInr <= 0.0) return 0.0
        return round2((monthlySalaryInr * 12.0) / WORKING_DAYS_PER_YEAR)
    }

    fun monthlySalaryForName(staffName: String): Double? {
        val normalized = staffName.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return null
        return FIXED_STAFF_PLANS.firstOrNull { normalized.contains(it.matchKey) }?.monthlySalaryInr
    }

    fun defaultAdvanceForName(staffName: String): Double {
        val normalized = staffName.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return 0.0
        return FIXED_STAFF_PLANS.firstOrNull { normalized.contains(it.matchKey) }?.defaultAdvanceInr ?: 0.0
    }

    fun resolveDailyWage(
        staffName: String,
        savedSetting: SalarySetting?
    ): Double {
        val fixedMonthly = monthlySalaryForName(staffName)
        if (fixedMonthly != null) {
            return savedSetting?.dailyWageInr?.takeIf { it > 0.0 && !isLegacyUnset(it) }
                ?: dailyRateFromMonthly365(fixedMonthly)
        }
        return savedSetting?.dailyWageInr?.takeIf { it > 0.0 } ?: 0.0
    }

    private fun isLegacyUnset(wage: Double): Boolean = wage <= 0.0

    fun resolveMonthlyBaseSalary(
        staffName: String,
        savedSetting: SalarySetting?
    ): Double {
        val savedDaily = savedSetting?.dailyWageInr ?: 0.0
        if (savedDaily > 0.0 && monthlySalaryForName(staffName) == null) {
            return round2((savedDaily * WORKING_DAYS_PER_YEAR) / 12.0)
        }
        val fixedMonthly = monthlySalaryForName(staffName)
        if (fixedMonthly != null) {
            return if (savedDaily > 0.0) round2((savedDaily * WORKING_DAYS_PER_YEAR) / 12.0) else fixedMonthly
        }
        return 0.0
    }

    fun isAdvancePayment(req: SalaryPaymentRequest): Boolean =
        req.id.startsWith(ADVANCE_DOC_PREFIX) ||
            req.notes.trim().startsWith(ADVANCE_NOTE_TAG, ignoreCase = true)

    fun advanceCleanNote(req: SalaryPaymentRequest): String =
        req.notes.trim().removePrefix(ADVANCE_NOTE_TAG).removePrefix("[advance]").trim()
            .ifBlank { "Staff Advance" }

    fun checkInHourOfDay(checkInTimeMs: Long): Int? {
        if (checkInTimeMs <= 0L) return null
        return Calendar.getInstance().apply { timeInMillis = checkInTimeMs }.get(Calendar.HOUR_OF_DAY)
    }

    fun isLateAfterCutoff(rec: AttendanceRecord): Boolean {
        if (rec.geofenceStatus == "ADMIN_MARKED") return false
        val hour = checkInHourOfDay(rec.checkInTimeMs) ?: return false
        return hour >= CHECK_IN_CUTOFF_HOUR
    }

    /**
     * Evaluates a single calendar day for one staff member.
     * Rules:
     * 1. Admin calendar overrides (`ADMIN_MARKED`) always take priority.
     * 2. Staff check-in below 13:00 (1:00 PM) counts as Present; check-in at/after 13:00 counts as Absent unless Admin overrides.
     * 3. No check-in on past days or today at/after 13:00 counts as Absent.
     */
    fun evaluateDayAttendance(
        dateKey: String,
        dayOfMonth: Int,
        dayRecords: List<AttendanceRecord>,
        dailyRateInr: Double,
        halfDayFactor: Double = 0.5,
        todayKey: String = currentTodayKey(),
        currentHourOfDay: Int = currentHourOfDay()
    ): DailySalaryEntry {
        val validRecords = dayRecords.filter { !it.mockLocationFlagged }

        val adminOverride = validRecords
            .filter { it.geofenceStatus == "ADMIN_MARKED" }
            .maxByOrNull { maxOf(it.approvedAtMs, (it.updatedAt?.seconds ?: 0L) * 1000L, it.checkInTimeMs) }

        if (adminOverride != null) {
            val status = when (adminOverride.status) {
                "ABSENT" -> DailySalaryDayStatus.ABSENT
                "HALF_DAY" -> DailySalaryDayStatus.HALF_DAY
                "CHECKED_IN", "CHECKED_OUT" -> DailySalaryDayStatus.PRESENT
                else -> DailySalaryDayStatus.ABSENT
            }
            val factor = when (status) {
                DailySalaryDayStatus.PRESENT -> 1.0
                DailySalaryDayStatus.HALF_DAY -> halfDayFactor
                else -> 0.0
            }
            val note = adminOverride.adminCorrectionNote.ifBlank { "Marked ${status.label} by Admin" }
            return DailySalaryEntry(
                dateKey = dateKey,
                dayOfMonth = dayOfMonth,
                status = status,
                earnedInr = round2(dailyRateInr * factor),
                reasonNote = note,
                isAdminOverride = true
            )
        }

        val hasExplicitHalfDay = validRecords.any { it.status == "HALF_DAY" }
        val hasOnTimePresent = validRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && !isLateAfterCutoff(it)
        }
        val hasLateCheckIn = validRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && isLateAfterCutoff(it)
        }
        val hasExplicitAbsent = validRecords.any { it.status == "ABSENT" }

        val (status, reason) = when {
            hasOnTimePresent -> DailySalaryDayStatus.PRESENT to "Checked in before 13:00"
            hasExplicitHalfDay -> DailySalaryDayStatus.HALF_DAY to "Half day attendance"
            hasExplicitAbsent -> DailySalaryDayStatus.ABSENT to "Marked Absent"
            hasLateCheckIn -> DailySalaryDayStatus.ABSENT to "Check-in after 13:00 — Absent"
            dateKey > todayKey -> DailySalaryDayStatus.UPCOMING to "Upcoming day"
            dateKey < todayKey -> DailySalaryDayStatus.ABSENT to "No check-in — Absent"
            currentHourOfDay >= CHECK_IN_CUTOFF_HOUR -> DailySalaryDayStatus.ABSENT to "No check-in before 13:00 — Absent"
            else -> DailySalaryDayStatus.UPCOMING to "Check-in open until 13:00"
        }

        val factor = when (status) {
            DailySalaryDayStatus.PRESENT -> 1.0
            DailySalaryDayStatus.HALF_DAY -> halfDayFactor
            else -> 0.0
        }
        return DailySalaryEntry(
            dateKey = dateKey,
            dayOfMonth = dayOfMonth,
            status = status,
            earnedInr = round2(dailyRateInr * factor),
            reasonNote = reason,
            isAdminOverride = false
        )
    }

    /**
     * Computes daily-wise salary entries across every single day of the given YYYY-MM month.
     */
    fun buildDailySalaryEntries(
        monthKey: String,
        daysInMonth: Int,
        staffAttendance: List<AttendanceRecord>,
        dailyRateInr: Double,
        halfDayFactor: Double = 0.5,
        todayKey: String = currentTodayKey(),
        currentHourOfDay: Int = currentHourOfDay()
    ): List<DailySalaryEntry> {
        val byDate = staffAttendance
            .filter { it.dateKey.startsWith(monthKey) }
            .groupBy { it.dateKey }
        return (1..daysInMonth).map { day ->
            val dateKey = String.format(Locale.US, "%s-%02d", monthKey, day)
            evaluateDayAttendance(
                dateKey = dateKey,
                dayOfMonth = day,
                dayRecords = byDate[dateKey].orEmpty(),
                dailyRateInr = dailyRateInr,
                halfDayFactor = halfDayFactor,
                todayKey = todayKey,
                currentHourOfDay = currentHourOfDay
            )
        }
    }

    /**
     * Computes strictly monthly, daily-wise auto-calculated salary rows for ALL staff members.
     * Always includes Anil (15000), Adil (10500), Venkat (10500), Srikanth (10500), plus every other staff member.
     */
    fun computeMonthlyRows(
        monthKey: String,
        daysInMonth: Int,
        staffMembers: List<UserProfile>,
        attendance: List<AttendanceRecord>,
        salarySettings: List<SalarySetting>,
        paymentRequests: List<SalaryPaymentRequest> = emptyList(),
        todayKey: String = currentTodayKey(),
        currentHourOfDay: Int = currentHourOfDay()
    ): List<MonthlyAutoSalaryRow> {
        val matchedProfileIds = mutableSetOf<String>()
        val rows = mutableListOf<MonthlyAutoSalaryRow>()

        fun buildRow(
            displayName: String,
            employeeId: String,
            matchedStaff: UserProfile?,
            monthlyBase: Double,
            dailyRate: Double,
            halfDayFactor: Double,
            defaultAdvance: Double = 0.0
        ): MonthlyAutoSalaryRow {
            val staffUid = matchedStaff?.userId.orEmpty()
            val staffAtt = if (staffUid.isNotBlank()) {
                attendance.filter { it.userId == staffUid && it.dateKey.startsWith(monthKey) }
            } else {
                emptyList()
            }
            val entries = buildDailySalaryEntries(
                monthKey = monthKey,
                daysInMonth = daysInMonth,
                staffAttendance = staffAtt,
                dailyRateInr = dailyRate,
                halfDayFactor = halfDayFactor,
                todayKey = todayKey,
                currentHourOfDay = currentHourOfDay
            )
            val fullDays = entries.count { it.status == DailySalaryDayStatus.PRESENT }
            val halfDays = entries.count { it.status == DailySalaryDayStatus.HALF_DAY }
            val absentDays = entries.count { it.status == DailySalaryDayStatus.ABSENT }
            val upcomingDays = entries.count { it.status == DailySalaryDayStatus.UPCOMING }
            val workedDays = round2(fullDays + (halfDays * halfDayFactor))
            val earnedTotal = round2(entries.sumOf { it.earnedInr })

            val staffAdvances = if (staffUid.isNotBlank()) {
                paymentRequests.filter {
                    it.staffUid == staffUid && it.monthKey == monthKey && isAdvancePayment(it)
                }
            } else {
                emptyList()
            }
            val advancePaid = round2(
                staffAdvances.filter { it.status == "APPROVED" || it.status == "PAID" }
                    .sumOf { it.requestedAmountInr.coerceAtLeast(0.0) }
            )
            val advancePending = round2(
                staffAdvances.filter { it.status == "PENDING" }
                    .sumOf { it.requestedAmountInr.coerceAtLeast(0.0) }
            )
            val netPayable = round2((earnedTotal - advancePaid).coerceAtLeast(0.0))
            val usingDefaultAdv = advancePaid <= 0.0 && defaultAdvance > 0.0
            val effectiveAdvance = if (usingDefaultAdv) round2(defaultAdvance) else advancePaid
            val netAfterEffective = round2((earnedTotal - effectiveAdvance).coerceAtLeast(0.0))
            val remainingAdvance = round2((effectiveAdvance - earnedTotal).coerceAtLeast(0.0))
            val fullMonthNet = round2((monthlyBase - effectiveAdvance).coerceAtLeast(0.0))
            val fullMonthRemaining = round2((effectiveAdvance - monthlyBase).coerceAtLeast(0.0))
            val todayEntry = entries.firstOrNull { it.dateKey == todayKey }
            val todayAutoAbsent = todayEntry != null &&
                todayEntry.status == DailySalaryDayStatus.ABSENT &&
                !todayEntry.isAdminOverride &&
                currentHourOfDay >= CHECK_IN_CUTOFF_HOUR

            return MonthlyAutoSalaryRow(
                name = displayName,
                employeeId = employeeId,
                staffProfile = matchedStaff,
                monthlyBaseSalaryInr = monthlyBase,
                dailyRate365Inr = dailyRate,
                fullDays = fullDays,
                halfDays = halfDays,
                absentDays = absentDays,
                upcomingDays = upcomingDays,
                workedDays = workedDays,
                daysInMonth = daysInMonth,
                earnedMonthlySalaryInr = earnedTotal,
                advancePaidInr = advancePaid,
                advancePendingInr = advancePending,
                netPayableInr = netPayable,
                dayEntries = entries,
                todayAutoAbsentAfter1Pm = todayAutoAbsent,
                defaultAdvanceInr = round2(defaultAdvance),
                effectiveAdvanceInr = effectiveAdvance,
                netAfterEffectiveAdvanceInr = netAfterEffective,
                remainingAdvanceBalanceInr = remainingAdvance,
                fullMonthNetAfterAdvanceInr = fullMonthNet,
                fullMonthRemainingAdvanceInr = fullMonthRemaining,
                usingDefaultAdvance = usingDefaultAdv
            )
        }

        FIXED_STAFF_PLANS.forEach { plan ->
            val matchedStaff = staffMembers.firstOrNull {
                it.name.trim().lowercase(Locale.US).contains(plan.matchKey)
            }
            if (matchedStaff != null) matchedProfileIds.add(matchedStaff.userId)
            val savedSetting = matchedStaff?.let { st ->
                salarySettings.firstOrNull { it.staffUid == st.userId }
            }
            val dailyRate = savedSetting?.dailyWageInr?.takeIf { it > 0.0 }
                ?: dailyRateFromMonthly365(plan.monthlySalaryInr)
            val monthlyBase = if (savedSetting?.dailyWageInr ?: 0.0 > 0.0) {
                round2((dailyRate * WORKING_DAYS_PER_YEAR) / 12.0)
            } else {
                plan.monthlySalaryInr
            }
            rows.add(
                buildRow(
                    displayName = matchedStaff?.name?.ifBlank { plan.displayName } ?: plan.displayName,
                    employeeId = matchedStaff?.employeeId.orEmpty(),
                    matchedStaff = matchedStaff,
                    monthlyBase = monthlyBase,
                    dailyRate = dailyRate,
                    halfDayFactor = savedSetting?.halfDayFactor ?: 0.5,
                    defaultAdvance = plan.defaultAdvanceInr
                )
            )
        }

        // Include ALL other registered staff members so daily-wise salary covers every member
        staffMembers.filter { it.userId !in matchedProfileIds }.forEach { staff ->
            val savedSetting = salarySettings.firstOrNull { it.staffUid == staff.userId }
            val dailyRate = savedSetting?.dailyWageInr?.takeIf { it > 0.0 } ?: 0.0
            val monthlyBase = if (dailyRate > 0.0) round2((dailyRate * WORKING_DAYS_PER_YEAR) / 12.0) else 0.0
            rows.add(
                buildRow(
                    displayName = staff.name.ifBlank { "Staff Member" },
                    employeeId = staff.employeeId,
                    matchedStaff = staff,
                    monthlyBase = monthlyBase,
                    dailyRate = dailyRate,
                    halfDayFactor = savedSetting?.halfDayFactor ?: 0.5
                )
            )
        }

        return rows
    }
}
