package com.example.ui.modules

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SalaryPayrollScreen(
    profile: UserProfile,
    staffMembers: List<UserProfile>,
    attendance: List<AttendanceRecord>,
    salarySettings: List<SalarySetting>,
    salaryRecords: List<SalaryRecord>,
    paymentRequests: List<SalaryPaymentRequest>,
    currencySymbol: String,
    isBusy: Boolean,
    onSaveSalarySetting: (
        staff: UserProfile,
        dailyWage: Double,
        halfDayFactor: Double,
        overtimeRate: Double,
        paidLeaveAllowance: Int
    ) -> Unit,
    onCalculateMonthlySalary: (
        staff: UserProfile,
        monthKey: String,
        approvedWorkingDays: Double,
        halfDays: Int,
        paidLeaveDays: Int,
        unpaidLeaveDays: Int,
        holidayDays: Int,
        dailyWage: Double,
        overtimeHours: Double,
        overtimeRate: Double,
        deductions: Double,
        adjustments: Double
    ) -> Unit,
    onSubmitSalaryRequest: (
        monthKey: String,
        approvedWorkingDays: Double,
        dailyWage: Double,
        requestedAmount: Double,
        notes: String
    ) -> Unit,
    onReviewSalaryRequest: (SalaryPaymentRequest, String, String) -> Unit,
    onFeedback: (String) -> Unit,
    onAdminMarkAttendanceForDate: (
        staff: UserProfile,
        dateKey: String,
        status: String,
        note: String
    ) -> Unit = { _, _, _, _ -> },
    onRecordAdvancePayment: (
        staff: UserProfile,
        monthKey: String,
        amountInr: Double,
        paymentReference: String,
        notes: String,
        status: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val canViewAllPayroll = isAdmin || profile.userRole == UserRole.ACCOUNTS
    val currentMonthKey = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }
    val todayKey = remember { StaffSalaryDefaults.currentTodayKey() }
    val currentHour = remember { StaffSalaryDefaults.currentHourOfDay() }
    var selectedMonth by remember { mutableStateOf(currentMonthKey) }

    fun shiftMonth(monthKey: String, deltaMonths: Int): String {
        val parts = monthKey.trim().split("-")
        val cal = java.util.Calendar.getInstance()
        val year = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(java.util.Calendar.YEAR)
        val monthZero = ((parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(java.util.Calendar.MONTH) + 1)) - 1).coerceIn(0, 11)
        cal.set(year, monthZero, 1)
        cal.add(java.util.Calendar.MONTH, deltaMonths)
        return SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
    }

    var selectedStaff by remember(staffMembers) { mutableStateOf(staffMembers.firstOrNull()) }
    var staffMenuOpen by remember { mutableStateOf(false) }

    val selectedSetting = remember(selectedStaff, salarySettings) {
        salarySettings.firstOrNull { it.staffUid == selectedStaff?.userId }
    }
    val autoSelectedDailyWage = remember(selectedStaff, selectedSetting) {
        val st = selectedStaff
        if (st != null) {
            StaffSalaryDefaults.resolveDailyWage(st.name, selectedSetting)
                .takeIf { it > 0.0 } ?: 0.0
        } else 0.0
    }

    var dailyWageStr by remember(selectedStaff?.userId, autoSelectedDailyWage) {
        mutableStateOf(if (autoSelectedDailyWage > 0.0) "%.2f".format(Locale.US, autoSelectedDailyWage) else "")
    }
    val inlineWageEdits = remember { mutableStateMapOf<String, String>() }
    var overtimeRateStr by remember(selectedSetting) { mutableStateOf((selectedSetting?.overtimeHourlyRate ?: 120.0).toInt().toString()) }
    var paidLeaveDaysStr by remember { mutableStateOf("0") }
    var holidayDaysStr by remember { mutableStateOf("0") }
    var overtimeHoursStr by remember { mutableStateOf("0") }
    var deductionsStr by remember { mutableStateOf("0") }
    var adjustmentsStr by remember { mutableStateOf("0") }

    // Staff payout request inputs
    var reqNotes by remember { mutableStateOf("Monthly daily-wise payroll settlement") }

    // Admin payment reference dialog
    var payingRequest by remember { mutableStateOf<SalaryPaymentRequest?>(null) }
    var payoutReference by remember { mutableStateOf("") }

    val (monthWorkingDays, yearWorkingDays) = remember(selectedMonth) {
        workingDaysForMonthKey(selectedMonth)
    }

    // Strictly filter records & payment requests to ONLY the selected month
    val monthSalaryRecords = remember(salaryRecords, selectedMonth) {
        salaryRecords.filter { it.monthKey == selectedMonth }
    }
    val monthAllRequests = remember(paymentRequests, selectedMonth) {
        paymentRequests.filter { it.monthKey == selectedMonth }
    }
    val monthAdvanceRequests = remember(monthAllRequests, profile.userId, isAdmin) {
        monthAllRequests.filter {
            StaffSalaryDefaults.isAdvancePayment(it) && (isAdmin || it.staffUid == profile.userId)
        }
    }
    val monthPayoutRequests = remember(monthAllRequests) {
        monthAllRequests.filter { !StaffSalaryDefaults.isAdvancePayment(it) }
    }
    val monthAttendance = remember(attendance, selectedMonth) {
        attendance.filter { it.dateKey.startsWith(selectedMonth) }
    }
    val monthlyAutoRows = remember(
        selectedMonth, monthWorkingDays, staffMembers, monthAttendance, salarySettings, monthAdvanceRequests, todayKey, currentHour
    ) {
        StaffSalaryDefaults.computeMonthlyRows(
            monthKey = selectedMonth,
            daysInMonth = monthWorkingDays,
            staffMembers = staffMembers,
            attendance = monthAttendance,
            salarySettings = salarySettings,
            paymentRequests = monthAdvanceRequests,
            todayKey = todayKey,
            currentHourOfDay = currentHour
        )
    }

    val totalMonthlyEarned = remember(monthlyAutoRows) {
        StaffSalaryDefaults.round2(monthlyAutoRows.sumOf { it.earnedMonthlySalaryInr })
    }
    val totalMonthlyAdvances = remember(monthlyAutoRows) {
        StaffSalaryDefaults.round2(monthlyAutoRows.sumOf { it.effectiveAdvanceInr })
    }
    val totalMonthlyNet = remember(monthlyAutoRows) {
        StaffSalaryDefaults.round2(monthlyAutoRows.sumOf { it.netAfterEffectiveAdvanceInr })
    }

    val selectedCalendarRow = remember(selectedStaff, monthlyAutoRows) {
        val st = selectedStaff
        if (st != null) monthlyAutoRows.firstOrNull { it.staffProfile?.userId == st.userId }
        else monthlyAutoRows.firstOrNull()
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            AttendanceAndPayrollExporter.writeAttendanceSalaryCsv(context, uri, monthAttendance, monthSalaryRecords)
                .onSuccess { onFeedback("Monthly CSV ($selectedMonth) exported.") }
                .onFailure { onFeedback(it.message ?: "Export failed.") }
        }
    }

    payingRequest?.let { req ->
        AlertDialog(
            onDismissRequest = { payingRequest = null },
            title = { Text("Mark Salary Paid (${req.monthKey})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${req.staffName} • $currencySymbol${"%.2f".format(Locale.US, req.requestedAmountInr)}")
                    OutlinedTextField(
                        value = payoutReference,
                        onValueChange = { payoutReference = it },
                        label = { Text("UPI / Bank Payout Reference ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("salary_payout_ref_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReviewSalaryRequest(req, "PAID", payoutReference)
                        payoutReference = ""
                        payingRequest = null
                    },
                    enabled = payoutReference.trim().length >= 3 && !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen)
                ) { Text("Confirm Paid") }
            },
            dismissButton = {
                TextButton(onClick = { payingRequest = null }) { Text("Cancel") }
            }
        )
    }

    // Current user's daily-wise row (for staff view & personal calendar)
    val mySetting = salarySettings.firstOrNull { it.staffUid == profile.userId }
    val myMonthlyBase = remember(profile.name, mySetting) {
        StaffSalaryDefaults.resolveMonthlyBaseSalary(profile.name, mySetting)
    }
    val myDailyWage = remember(profile.name, mySetting) {
        StaffSalaryDefaults.resolveDailyWage(profile.name, mySetting)
    }
    val myDayEntries = remember(selectedMonth, monthWorkingDays, monthAttendance, profile.userId, myDailyWage, mySetting, todayKey, currentHour) {
        StaffSalaryDefaults.buildDailySalaryEntries(
            monthKey = selectedMonth,
            daysInMonth = monthWorkingDays,
            staffAttendance = monthAttendance.filter { it.userId == profile.userId },
            dailyRateInr = myDailyWage,
            halfDayFactor = mySetting?.halfDayFactor ?: 0.5,
            todayKey = todayKey,
            currentHourOfDay = currentHour
        )
    }
    val myFullDays = myDayEntries.count { it.status == DailySalaryDayStatus.PRESENT }
    val myHalfDays = myDayEntries.count { it.status == DailySalaryDayStatus.HALF_DAY }
    val myAbsentDays = myDayEntries.count { it.status == DailySalaryDayStatus.ABSENT }
    val myApprovedDays = StaffSalaryDefaults.round2(myFullDays + (myHalfDays * (mySetting?.halfDayFactor ?: 0.5)))
    val myEarnedSalary = StaffSalaryDefaults.round2(myDayEntries.sumOf { it.earnedInr })
    val myAdvancePaid = remember(monthAdvanceRequests, profile.userId) {
        StaffSalaryDefaults.round2(
            monthAdvanceRequests.filter {
                it.staffUid == profile.userId && (it.status == "APPROVED" || it.status == "PAID")
            }.sumOf { it.requestedAmountInr.coerceAtLeast(0.0) }
        )
    }
    val myNetSalary = StaffSalaryDefaults.round2((myEarnedSalary - myAdvancePaid).coerceAtLeast(0.0))
    val myRowForCalendar = remember(
        profile, myMonthlyBase, myDailyWage, myFullDays, myHalfDays, myAbsentDays,
        myApprovedDays, monthWorkingDays, myEarnedSalary, myAdvancePaid, myNetSalary, myDayEntries
    ) {
        MonthlyAutoSalaryRow(
            name = profile.name,
            employeeId = profile.employeeId,
            staffProfile = profile,
            monthlyBaseSalaryInr = myMonthlyBase,
            dailyRate365Inr = myDailyWage,
            fullDays = myFullDays,
            halfDays = myHalfDays,
            absentDays = myAbsentDays,
            upcomingDays = myDayEntries.count { it.status == DailySalaryDayStatus.UPCOMING },
            workedDays = myApprovedDays,
            daysInMonth = monthWorkingDays,
            earnedMonthlySalaryInr = myEarnedSalary,
            advancePaidInr = myAdvancePaid,
            netPayableInr = myNetSalary,
            dayEntries = myDayEntries
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("salary_payroll_lazy_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily-Wise Salary & Payroll", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "All $yearWorkingDays days working/year • Daily-wise pay • No check-in < 13:00 = Absent",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("payroll_365_policy_subtitle")
                    )
                }
                if (isAdmin) {
                    OutlinedButton(
                        onClick = { csvLauncher.launch("highway_eye_payroll_$selectedMonth.csv") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CSV")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { selectedMonth = shiftMonth(selectedMonth, -1) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("salary_prev_month_button")
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month")
                }
                OutlinedTextField(
                    value = selectedMonth,
                    onValueChange = { selectedMonth = it },
                    label = { Text("Month (YYYY-MM)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("salary_month_input")
                )
                OutlinedButton(
                    onClick = { selectedMonth = shiftMonth(selectedMonth, 1) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("salary_next_month_button")
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Next month")
                }
            }
        }

        if (!canViewAllPayroll) {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = NavyBlue)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "My Daily-Wise Salary ($selectedMonth • $monthWorkingDays Days)",
                            style = MaterialTheme.typography.labelLarge,
                            color = Saffron
                        )
                        Text(
                            "$currencySymbol${"%.2f".format(Locale.US, myNetSalary)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndianWhite
                        )
                        Text(
                            "Earned: $currencySymbol${"%.2f".format(Locale.US, myEarnedSalary)} • Advance Deducted: -$currencySymbol${"%.2f".format(Locale.US, myAdvancePaid)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Saffron
                        )
                        Text(
                            "Daily Rate: $currencySymbol${"%.2f".format(Locale.US, myDailyWage)}/day • $myFullDays Present, $myHalfDays Half, $myAbsentDays Absent",
                            style = MaterialTheme.typography.bodySmall,
                            color = IndianWhite.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            item {
                AdminSalaryCalendarCard(
                    selectedMonth = selectedMonth,
                    onSelectMonth = { selectedMonth = it },
                    staffMembers = listOf(profile),
                    selectedStaff = profile,
                    onSelectStaff = {},
                    monthlyRow = myRowForCalendar,
                    currencySymbol = currencySymbol,
                    isAdmin = false,
                    isBusy = isBusy,
                    onMarkDayStatus = { _, _, _, _ -> }
                )
            }

            item {
                StaffAdvancePaymentsCard(
                    selectedMonth = selectedMonth,
                    isAdmin = false,
                    staffMembers = emptyList(),
                    advanceRequests = monthAdvanceRequests,
                    currencySymbol = currencySymbol,
                    isBusy = isBusy,
                    onRecordAdvance = { _, _, _, _, _, _ -> },
                    onReviewRequest = onReviewSalaryRequest
                )
            }

            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Request Salary Payout ($selectedMonth)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = reqNotes,
                            onValueChange = { reqNotes = it },
                            label = { Text("Notes for Admin") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onSubmitSalaryRequest(
                                    selectedMonth,
                                    myApprovedDays,
                                    myDailyWage.takeIf { it > 0.0 } ?: 1.0,
                                    myNetSalary,
                                    reqNotes
                                )
                            },
                            enabled = !isBusy && myNetSalary > 0.0,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("submit_salary_request_button")
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Submit Payout Request ($currencySymbol${myNetSalary.toInt()})")
                        }
                    }
                }
            }
        } else {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = NavyBlue)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Daily-Wise Payroll Summary ($selectedMonth)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Saffron
                        )
                        Text(
                            "Net Payable: $currencySymbol${"%.2f".format(Locale.US, totalMonthlyNet)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndianWhite
                        )
                        Text(
                            "Gross Earned: $currencySymbol${"%.2f".format(Locale.US, totalMonthlyEarned)}  •  Advances: -$currencySymbol${"%.2f".format(Locale.US, totalMonthlyAdvances)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Saffron
                        )
                        Text(
                            "All $yearWorkingDays days/year • Below 13:00 check-in required else Auto Absent",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianWhite.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            item {
                AutoSalaryCalculatorCard(
                    selectedMonth = selectedMonth,
                    daysInMonth = monthWorkingDays,
                    monthlyAutoRows = monthlyAutoRows,
                    currencySymbol = currencySymbol,
                    isAdmin = isAdmin,
                    isBusy = isBusy,
                    onApplyDefaultAdvance = { staff, amount, note ->
                        onRecordAdvancePayment(staff, selectedMonth, amount, "DEFAULT-ADV", note, "APPROVED")
                    },
                    onSaveDailyWage = { staff, wage ->
                        val existingSetting = salarySettings.firstOrNull { it.staffUid == staff.userId }
                        onSaveSalarySetting(
                            staff,
                            wage,
                            existingSetting?.halfDayFactor ?: 0.5,
                            existingSetting?.overtimeHourlyRate ?: 120.0,
                            existingSetting?.paidLeaveAllowance ?: 0
                        )
                    },
                    onFeedback = onFeedback
                )
            }

            // Admin editable 365-day salary calendar (mark Present / Half Day / Absent on any day)
            item {
                AdminSalaryCalendarCard(
                    selectedMonth = selectedMonth,
                    onSelectMonth = { selectedMonth = it },
                    staffMembers = staffMembers,
                    selectedStaff = selectedStaff,
                    onSelectStaff = { selectedStaff = it },
                    monthlyRow = selectedCalendarRow,
                    currencySymbol = currencySymbol,
                    isAdmin = isAdmin,
                    isBusy = isBusy,
                    onMarkDayStatus = onAdminMarkAttendanceForDate
                )
            }

            // Staff advance payments management & ledger
            item {
                StaffAdvancePaymentsCard(
                    selectedMonth = selectedMonth,
                    isAdmin = isAdmin,
                    staffMembers = staffMembers,
                    advanceRequests = monthAdvanceRequests,
                    currencySymbol = currencySymbol,
                    isBusy = isBusy,
                    onRecordAdvance = onRecordAdvancePayment,
                    onReviewRequest = onReviewSalaryRequest
                )
            }

            item {
                Text(
                    "All Staff Daily-Wise Salary ($selectedMonth • ${monthlyAutoRows.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.testTag("monthly_auto_salary_header")
                )
            }

            items(monthlyAutoRows, key = { "${selectedMonth}_${it.name}_${it.employeeId}" }) { row ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.name + if (row.employeeId.isNotBlank()) " (${row.employeeId})" else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                Text(
                                    text = if (row.dailyRate365Inr > 0.0) {
                                        "Daily Rate: $currencySymbol${"%.2f".format(Locale.US, row.dailyRate365Inr)}/day" +
                                            if (row.monthlyBaseSalaryInr > 0.0) " (Base $currencySymbol${"%.0f".format(Locale.US, row.monthlyBaseSalaryInr)}/mo)" else ""
                                    } else {
                                        "Set daily wage below to calculate"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "$currencySymbol${"%.2f".format(Locale.US, row.netAfterEffectiveAdvanceInr)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianGreen
                                )
                                Text(
                                    text = "Net Payable",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (row.todayAutoAbsentAfter1Pm) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StatusRedContainer
                            ) {
                                Text(
                                    text = "Today: No check-in before 13:00 — Marked ABSENT",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusRed,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = "Present: ${row.fullDays} • Half: ${row.halfDays} • Absent: ${row.absentDays} (${row.workedDays}/${row.daysInMonth}d)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = buildString {
                                append("Earned: $currencySymbol${"%.2f".format(Locale.US, row.earnedMonthlySalaryInr)}")
                                if (row.effectiveAdvanceInr > 0.0) {
                                    append(" • Advance: -$currencySymbol${"%.2f".format(Locale.US, row.effectiveAdvanceInr)}")
                                    if (row.usingDefaultAdvance) append(" (Default)")
                                } else {
                                    append(" • Advance: ${currencySymbol}0.00")
                                }
                                if (row.remainingAdvanceBalanceInr > 0.0) {
                                    append(" • Adv Left: $currencySymbol${"%.2f".format(Locale.US, row.remainingAdvanceBalanceInr)}")
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (row.effectiveAdvanceInr > 0.0) StatusRed else NavyBlue
                        )
                        val st = row.staffProfile
                        if (st != null) {
                            if (isAdmin) {
                                val inlineText = inlineWageEdits[st.userId]
                                    ?: if (row.dailyRate365Inr > 0.0) "%.2f".format(Locale.US, row.dailyRate365Inr) else ""
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = inlineText,
                                        onValueChange = { inlineWageEdits[st.userId] = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                                        label = { Text("Daily Wage ($currencySymbol/day)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("inline_daily_wage_input_${st.userId}")
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            val wageVal = inlineText.toDoubleOrNull() ?: 0.0
                                            if (wageVal in 50.0..50000.0) {
                                                val existingSetting = salarySettings.firstOrNull { it.staffUid == st.userId }
                                                onSaveSalarySetting(
                                                    st,
                                                    wageVal,
                                                    existingSetting?.halfDayFactor ?: 0.5,
                                                    existingSetting?.overtimeHourlyRate ?: 120.0,
                                                    existingSetting?.paidLeaveAllowance ?: 0
                                                )
                                            } else {
                                                onFeedback("Daily wage must be between ${currencySymbol}50 and ${currencySymbol}50,000.")
                                            }
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("inline_save_daily_wage_btn_${st.userId}")
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save Wage")
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { selectedStaff = st },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                ) { Text("Calendar") }
                                Button(
                                    onClick = {
                                        if (row.dailyRate365Inr > 0.0) {
                                            onCalculateMonthlySalary(
                                                st,
                                                selectedMonth,
                                                row.workedDays,
                                                row.halfDays,
                                                0,
                                                row.absentDays,
                                                0,
                                                row.dailyRate365Inr,
                                                0.0,
                                                120.0,
                                                row.effectiveAdvanceInr,
                                                0.0
                                            )
                                        } else {
                                            onFeedback("Set daily wage for ${row.name} first.")
                                        }
                                    },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                ) { Text("Save Month") }
                            }
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Custom Daily Wage & Settlement ($selectedMonth)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
                        if (staffMembers.isEmpty()) {
                            Text("Add staff in Employees & Auth first.", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Box {
                                OutlinedButton(
                                    onClick = { staffMenuOpen = true },
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Staff: ${selectedStaff?.name ?: "Select"} (${selectedStaff?.employeeId ?: ""})")
                                }
                                DropdownMenu(expanded = staffMenuOpen, onDismissRequest = { staffMenuOpen = false }) {
                                    staffMembers.forEach { st ->
                                        DropdownMenuItem(
                                            text = { Text("${st.name} (${st.employeeId})") },
                                            onClick = {
                                                selectedStaff = st
                                                staffMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = dailyWageStr,
                                    onValueChange = { dailyWageStr = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                                    label = { Text("Daily Wage ($currencySymbol)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    supportingText = {
                                        val w = dailyWageStr.toDoubleOrNull() ?: 0.0
                                        if (w in 50.0..50000.0) {
                                            val eqMo = StaffSalaryDefaults.round2((w * StaffSalaryDefaults.WORKING_DAYS_PER_YEAR) / 12.0)
                                            Text("Monthly eq: $currencySymbol${"%.0f".format(Locale.US, eqMo)}")
                                        } else {
                                            Text("Range: ${currencySymbol}50 – ${currencySymbol}50,000")
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("daily_wage_input")
                                )
                                OutlinedTextField(
                                    value = overtimeRateStr,
                                    onValueChange = { overtimeRateStr = it },
                                    label = { Text("OT / Hr ($currencySymbol)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = paidLeaveDaysStr, onValueChange = { paidLeaveDaysStr = it }, label = { Text("Paid Leave") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = holidayDaysStr, onValueChange = { holidayDaysStr = it }, label = { Text("Bonus Off") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = overtimeHoursStr, onValueChange = { overtimeHoursStr = it }, label = { Text("OT Hrs") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = deductionsStr, onValueChange = { deductionsStr = it }, label = { Text("Extra Deduct") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = adjustmentsStr, onValueChange = { adjustmentsStr = it }, label = { Text("Bonus / Adj") }, singleLine = true, modifier = Modifier.weight(1f))
                            }

                            val st = selectedStaff
                            if (st != null) {
                                val stRow = monthlyAutoRows.firstOrNull { it.staffProfile?.userId == st.userId }
                                val stAdvance = stRow?.effectiveAdvanceInr ?: 0.0
                                val stWorkingDays = stRow?.workedDays ?: 0.0
                                val stHalf = stRow?.halfDays ?: 0
                                val stAbsent = stRow?.absentDays ?: 0
                                Text(
                                    "Daily-Wise ($selectedMonth): ${stRow?.fullDays ?: 0}P / ${stHalf}H / ${stAbsent}A = $stWorkingDays d • Advance: -$currencySymbol${"%.2f".format(Locale.US, stAdvance)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IndianGreen
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = {
                                            val wage = dailyWageStr.toDoubleOrNull() ?: autoSelectedDailyWage
                                            val ot = overtimeRateStr.toDoubleOrNull() ?: 120.0
                                            if (wage in 50.0..50000.0) {
                                                onSaveSalarySetting(st, wage, 0.5, ot, 0)
                                            } else {
                                                onFeedback("Daily wage must be between ${currencySymbol}50 and ${currencySymbol}50,000.")
                                            }
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("save_daily_wage_button")
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save Daily Wage")
                                    }
                                    Button(
                                        onClick = {
                                            val wage = dailyWageStr.toDoubleOrNull() ?: autoSelectedDailyWage
                                            val otRate = overtimeRateStr.toDoubleOrNull() ?: 120.0
                                            val extraDeduct = deductionsStr.toDoubleOrNull() ?: 0.0
                                            if (wage > 0.0) {
                                                onCalculateMonthlySalary(
                                                    st,
                                                    selectedMonth,
                                                    stWorkingDays,
                                                    stHalf,
                                                    paidLeaveDaysStr.toIntOrNull() ?: 0,
                                                    stAbsent,
                                                    holidayDaysStr.toIntOrNull() ?: 0,
                                                    wage,
                                                    overtimeHoursStr.toDoubleOrNull() ?: 0.0,
                                                    otRate,
                                                    stAdvance + extraDeduct,
                                                    adjustmentsStr.toDoubleOrNull() ?: 0.0
                                                )
                                            } else {
                                                onFeedback("Enter a valid daily wage amount.")
                                            }
                                        },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("calculate_salary_button")
                                    ) { Text("Calculate Payroll") }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Payout Requests ($selectedMonth • ${monthPayoutRequests.size})", style = MaterialTheme.typography.titleLarge)
        }
        if (monthPayoutRequests.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Payments,
                    title = "No Payout Requests for $selectedMonth",
                    subtitle = "Showing salary settlement requests for $selectedMonth (advances are shown above)."
                )
            }
        } else {
            items(monthPayoutRequests, key = { it.id }) { req ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${req.staffName} • ${req.monthKey}", fontWeight = FontWeight.Bold)
                            StatusBadge(text = req.status)
                        }
                        Text(
                            "Amount: $currencySymbol${"%.2f".format(Locale.US, req.requestedAmountInr)} (${req.approvedWorkingDays}d × $currencySymbol${"%.2f".format(Locale.US, req.dailyWageInr)})",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (req.paymentReference.isNotBlank()) {
                            Text("Payout Ref: ${req.paymentReference}", style = MaterialTheme.typography.labelMedium, color = IndianGreen)
                        }
                        if (isAdmin && req.status in listOf("PENDING", "APPROVED")) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (req.status == "PENDING") {
                                    OutlinedButton(
                                        onClick = { onReviewSalaryRequest(req, "APPROVED", "") },
                                        enabled = !isBusy,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Approve") }
                                }
                                Button(
                                    onClick = { payingRequest = req },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Mark Paid") }
                                OutlinedButton(
                                    onClick = { onReviewSalaryRequest(req, "REJECTED", "Returned by Admin") },
                                    enabled = !isBusy,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Reject") }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Saved Monthly Ledger ($selectedMonth • ${monthSalaryRecords.size})", style = MaterialTheme.typography.titleLarge)
        }
        items(monthSalaryRecords, key = { it.id }) { sal ->
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${sal.staffName} (${sal.monthKey})", fontWeight = FontWeight.Bold)
                        StatusBadge(text = sal.status)
                    }
                    Text(
                        "Net Salary: $currencySymbol${"%.2f".format(Locale.US, sal.netSalaryInr)} • Days: ${sal.approvedWorkingDays} • Deductions/Adv: $currencySymbol${"%.2f".format(Locale.US, sal.deductions)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
