package com.example.ui.modules

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val currentMonthKey = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }
    var selectedMonth by remember { mutableStateOf(currentMonthKey) }

    var selectedStaff by remember(staffMembers) { mutableStateOf(staffMembers.firstOrNull()) }
    var staffMenuOpen by remember { mutableStateOf(false) }

    val selectedSetting = remember(selectedStaff, salarySettings) {
        salarySettings.firstOrNull { it.staffUid == selectedStaff?.userId }
    }

    var dailyWageStr by remember(selectedSetting) { mutableStateOf((selectedSetting?.dailyWageInr ?: 700.0).toInt().toString()) }
    var overtimeRateStr by remember(selectedSetting) { mutableStateOf((selectedSetting?.overtimeHourlyRate ?: 120.0).toInt().toString()) }
    var paidLeaveDaysStr by remember { mutableStateOf("0") }
    var holidayDaysStr by remember { mutableStateOf("0") }
    var overtimeHoursStr by remember { mutableStateOf("0") }
    var deductionsStr by remember { mutableStateOf("0") }
    var adjustmentsStr by remember { mutableStateOf("0") }

    // Staff payout request inputs
    var reqNotes by remember { mutableStateOf("Monthly attendance payroll settlement") }

    // Admin payment reference dialog
    var payingRequest by remember { mutableStateOf<SalaryPaymentRequest?>(null) }
    var payoutReference by remember { mutableStateOf("") }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            AttendanceAndPayrollExporter.writeAttendanceSalaryCsv(context, uri, attendance, salaryRecords)
                .onSuccess { onFeedback("Attendance & Salary CSV exported.") }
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

    val mySetting = salarySettings.firstOrNull { it.staffUid == profile.userId }
    val myDailyWage = mySetting?.dailyWageInr ?: 700.0
    val myMonthAttendance = remember(attendance, selectedMonth, profile.userId) {
        attendance.filter {
            it.userId == profile.userId &&
                it.dateKey.startsWith(selectedMonth) &&
                it.status != "ABSENT" &&
                !it.mockLocationFlagged
        }
    }
    val myHalfDays = myMonthAttendance.count { it.status == "HALF_DAY" }
    val myFullDays = (myMonthAttendance.size - myHalfDays).coerceAtLeast(0)
    val myApprovedDays = myFullDays + (myHalfDays * (mySetting?.halfDayFactor ?: 0.5))
    val myProjectedSalary = myApprovedDays * myDailyWage

    val (monthWorkingDays, yearWorkingDays) = remember(selectedMonth) {
        workingDaysForMonthKey(selectedMonth)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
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
                    Text("Daily Wage & Salary Payroll", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "All $yearWorkingDays days working/year • $monthWorkingDays working days in $selectedMonth",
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
            OutlinedTextField(
                value = selectedMonth,
                onValueChange = { selectedMonth = it },
                label = { Text("Payroll Month (YYYY-MM)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!isAdmin) {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = NavyBlue)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("My Estimated Salary ($selectedMonth • $monthWorkingDays Working Days)", style = MaterialTheme.typography.labelLarge, color = Saffron)
                        Text(
                            "$currencySymbol${"%.2f".format(Locale.US, myProjectedSalary)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndianWhite
                        )
                        Text(
                            "Daily Wage: $currencySymbol${myDailyWage.toInt()}/day • Approved: $myApprovedDays / $monthWorkingDays working days ($yearWorkingDays d/yr • ${myFullDays} full, ${myHalfDays} half)",
                            style = MaterialTheme.typography.bodySmall,
                            color = IndianWhite.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Request Monthly Salary Payout", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                                    myDailyWage,
                                    myProjectedSalary,
                                    reqNotes
                                )
                            },
                            enabled = !isBusy && myProjectedSalary > 0.0,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("submit_salary_request_button")
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Submit Payout Request ($currencySymbol${myProjectedSalary.toInt()})")
                        }
                    }
                }
            }
        } else {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Configure Daily Wage & Calculate Payroll", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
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
                                    onValueChange = { dailyWageStr = it },
                                    label = { Text("Daily Wage ($currencySymbol)") },
                                    singleLine = true,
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
                                OutlinedTextField(value = holidayDaysStr, onValueChange = { holidayDaysStr = it }, label = { Text("Bonus Off (0)") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = overtimeHoursStr, onValueChange = { overtimeHoursStr = it }, label = { Text("OT Hrs") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = deductionsStr, onValueChange = { deductionsStr = it }, label = { Text("Deductions") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = adjustmentsStr, onValueChange = { adjustmentsStr = it }, label = { Text("Adjustments") }, singleLine = true, modifier = Modifier.weight(1f))
                            }

                            val st = selectedStaff
                            if (st != null) {
                                val stAtt = attendance.filter {
                                    it.userId == st.userId && it.dateKey.startsWith(selectedMonth) && it.status != "ABSENT" && !it.mockLocationFlagged
                                }
                                val stHalf = stAtt.count { it.status == "HALF_DAY" }
                                val stFull = (stAtt.size - stHalf).coerceAtLeast(0)
                                val stWorkingDays = stFull + (stHalf * 0.5)
                                Text(
                                    "Detected Attendance in $selectedMonth: $stFull full + $stHalf half = $stWorkingDays / $monthWorkingDays working days ($yearWorkingDays d/yr)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IndianGreen
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val wage = dailyWageStr.toDoubleOrNull() ?: 700.0
                                            val ot = overtimeRateStr.toDoubleOrNull() ?: 120.0
                                            onSaveSalarySetting(st, wage, 0.5, ot, 0)
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Save Daily Wage") }
                                    Button(
                                        onClick = {
                                            val wage = dailyWageStr.toDoubleOrNull() ?: 700.0
                                            val otRate = overtimeRateStr.toDoubleOrNull() ?: 120.0
                                            onCalculateMonthlySalary(
                                                st,
                                                selectedMonth,
                                                stWorkingDays,
                                                stHalf,
                                                paidLeaveDaysStr.toIntOrNull() ?: 0,
                                                0,
                                                holidayDaysStr.toIntOrNull() ?: 0,
                                                wage,
                                                overtimeHoursStr.toDoubleOrNull() ?: 0.0,
                                                otRate,
                                                deductionsStr.toDoubleOrNull() ?: 0.0,
                                                adjustmentsStr.toDoubleOrNull() ?: 0.0
                                            )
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
            Text("Salary Payout Requests (${paymentRequests.size})", style = MaterialTheme.typography.titleLarge)
        }
        if (paymentRequests.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Payments,
                    title = "No Salary Payment Requests",
                    subtitle = "Submitted monthly payout requests appear here with duplicate-payment protection."
                )
            }
        } else {
            items(paymentRequests, key = { it.id }) { req ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${req.staffName} • ${req.monthKey}", fontWeight = FontWeight.Bold)
                            StatusBadge(text = req.status)
                        }
                        Text(
                            "Amount: $currencySymbol${"%.2f".format(Locale.US, req.requestedAmountInr)} (${req.approvedWorkingDays}d × $currencySymbol${req.dailyWageInr.toInt()})",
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
            Text("Calculated Salary Ledger (${salaryRecords.size})", style = MaterialTheme.typography.titleLarge)
        }
        items(salaryRecords, key = { it.id }) { sal ->
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${sal.staffName} (${sal.monthKey})", fontWeight = FontWeight.Bold)
                        StatusBadge(text = sal.status)
                    }
                    Text(
                        "Net Salary: $currencySymbol${"%.2f".format(Locale.US, sal.netSalaryInr)} • Days: ${sal.approvedWorkingDays} + Leave ${sal.paidLeaveDays} + Hol ${sal.holidayDays}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
