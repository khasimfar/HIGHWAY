package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val SHORT_MONTH_LABELS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)

@Composable
fun AdminSalaryCalendarCard(
    selectedMonth: String,
    onSelectMonth: (String) -> Unit,
    staffMembers: List<UserProfile>,
    selectedStaff: UserProfile?,
    onSelectStaff: (UserProfile) -> Unit,
    monthlyRow: MonthlyAutoSalaryRow?,
    currencySymbol: String,
    isAdmin: Boolean,
    isBusy: Boolean,
    onMarkDayStatus: (staff: UserProfile, dateKey: String, status: String, note: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val parts = remember(selectedMonth) { selectedMonth.trim().split("-") }
    val year = parts.getOrNull(0)?.toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR)
    val monthZero = ((parts.getOrNull(1)?.toIntOrNull() ?: (Calendar.getInstance().get(Calendar.MONTH) + 1)) - 1).coerceIn(0, 11)
    val daysInMonth = remember(year, monthZero) { workingDaysInMonth(year, monthZero) }
    val daysInYear = remember(year) { workingDaysInYear(year) }
    val firstDayOfWeek = remember(year, monthZero) {
        Calendar.getInstance().apply { set(year, monthZero, 1) }.get(Calendar.DAY_OF_WEEK)
    }
    val monthLabel = remember(year, monthZero) {
        val cal = Calendar.getInstance().apply { set(year, monthZero, 1) }
        SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time)
    }
    val todayKey = remember { StaffSalaryDefaults.currentTodayKey() }

    var staffDropdownOpen by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<DailySalaryEntry?>(null) }

    val entryByDate = remember(monthlyRow) {
        monthlyRow?.dayEntries?.associateBy { it.dateKey }.orEmpty()
    }

    editingEntry?.let { entry ->
        val target = selectedStaff
        if (target != null && isAdmin) {
            MarkDayAttendanceDialog(
                staff = target,
                entry = entry,
                dailyRateInr = monthlyRow?.dailyRate365Inr ?: 0.0,
                currencySymbol = currencySymbol,
                isBusy = isBusy,
                onDismiss = { editingEntry = null },
                onConfirm = { newStatus, note ->
                    onMarkDayStatus(target, entry.dateKey, newStatus, note)
                    editingEntry = null
                }
            )
        } else {
            editingEntry = null
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("salary_365_calendar_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$daysInYear-Day Salary Calendar",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = if (isAdmin) {
                            "Tap any day to mark Present, Half Day, or Absent"
                        } else {
                            "Daily-wise salary status • All $daysInYear days active"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SaffronContainer,
                    modifier = Modifier.testTag("salary_cutoff_13_badge")
                ) {
                    Text(
                        text = "< 13:00 Cutoff",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = OnSaffronContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // 13:00 check-in rule notice
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = StatusRedContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = StatusRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Staff not checked in before 13:00 (1:00 PM) are automatically marked ABSENT (₹0/day).",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (isAdmin && staffMembers.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { staffDropdownOpen = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("salary_calendar_staff_selector")
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = selectedStaff?.let { "${it.name}" + if (it.employeeId.isNotBlank()) " (${it.employeeId})" else "" }
                                ?: "Select Staff Member",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = staffDropdownOpen,
                        onDismissRequest = { staffDropdownOpen = false }
                    ) {
                        staffMembers.forEach { st ->
                            DropdownMenuItem(
                                text = { Text("${st.name}" + if (st.employeeId.isNotBlank()) " (${st.employeeId})" else "") },
                                onClick = {
                                    onSelectStaff(st)
                                    staffDropdownOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // Year switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        onSelectMonth(String.format(Locale.US, "%04d-%02d", year - 1, monthZero + 1))
                    },
                    modifier = Modifier.testTag("salary_calendar_prev_year")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous year")
                }
                Text(
                    text = "$monthLabel ($daysInMonth / $daysInYear days)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                IconButton(
                    onClick = {
                        onSelectMonth(String.format(Locale.US, "%04d-%02d", year + 1, monthZero + 1))
                    },
                    modifier = Modifier.testTag("salary_calendar_next_year")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next year")
                }
            }

            // All 12 months selector for instant 365-day access
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SHORT_MONTH_LABELS.forEachIndexed { idx, label ->
                    val isActive = idx == monthZero
                    FilterChip(
                        selected = isActive,
                        onClick = {
                            onSelectMonth(String.format(Locale.US, "%04d-%02d", year, idx + 1))
                        },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("salary_month_chip_${idx + 1}")
                    )
                }
            }

            if (monthlyRow != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SalaryCalendarChip("Present", "${monthlyRow.fullDays}", IndianGreenContainer, OnIndianGreenContainer)
                    SalaryCalendarChip("Half", "${monthlyRow.halfDays}", SaffronContainer, OnSaffronContainer)
                    SalaryCalendarChip("Absent", "${monthlyRow.absentDays}", StatusRedContainer, StatusRed)
                    SalaryCalendarChip(
                        "Earned",
                        "$currencySymbol${"%.0f".format(Locale.US, monthlyRow.earnedMonthlySalaryInr)}",
                        IndianGreenContainer,
                        OnIndianGreenContainer
                    )
                    SalaryCalendarChip(
                        "Advance",
                        "$currencySymbol${"%.0f".format(Locale.US, monthlyRow.advancePaidInr)}",
                        StatusRedContainer,
                        StatusRed
                    )
                    SalaryCalendarChip(
                        "Net",
                        "$currencySymbol${"%.0f".format(Locale.US, monthlyRow.netPayableInr)}",
                        NavyContainer,
                        OnNavyContainer
                    )
                }
            }

            // Weekday header
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEach { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 7-column calendar grid for the month
            val leadingBlanks = (firstDayOfWeek - Calendar.SUNDAY).coerceIn(0, 6)
            val totalCells = leadingBlanks + daysInMonth
            val totalRows = (totalCells + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (r in 0 until totalRows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (c in 0 until 7) {
                            val dayNum = (r * 7 + c) - leadingBlanks + 1
                            if (dayNum < 1 || dayNum > daysInMonth) {
                                Spacer(modifier = Modifier.weight(1f).height(52.dp))
                            } else {
                                val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, monthZero + 1, dayNum)
                                val entry = entryByDate[dateKey] ?: DailySalaryEntry(
                                    dateKey = dateKey,
                                    dayOfMonth = dayNum,
                                    status = if (dateKey > todayKey) DailySalaryDayStatus.UPCOMING else DailySalaryDayStatus.ABSENT,
                                    earnedInr = 0.0
                                )
                                val isToday = dateKey == todayKey
                                val (bg, fg) = when (entry.status) {
                                    DailySalaryDayStatus.PRESENT -> IndianGreenContainer to OnIndianGreenContainer
                                    DailySalaryDayStatus.HALF_DAY -> SaffronContainer to OnSaffronContainer
                                    DailySalaryDayStatus.ABSENT -> StatusRedContainer to StatusRed
                                    DailySalaryDayStatus.UPCOMING -> SurfaceVariantLight to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 52.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .then(
                                            if (isToday) Modifier.border(2.dp, NavyBlue, RoundedCornerShape(10.dp))
                                            else if (entry.isAdminOverride) Modifier.border(1.dp, Saffron, RoundedCornerShape(10.dp))
                                            else Modifier
                                        )
                                        .clickable(enabled = isAdmin && selectedStaff != null) {
                                            editingEntry = entry
                                        }
                                        .padding(vertical = 3.dp, horizontal = 2.dp)
                                        .testTag("salary_cal_day_$dateKey"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "$dayNum",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.Bold,
                                            color = fg,
                                            maxLines = 1
                                        )
                                        val badgeText = entry.status.shortBadge.ifBlank { "·" } + if (entry.isAdminOverride) "*" else ""
                                        Text(
                                            text = badgeText,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = fg,
                                            maxLines = 1
                                        )
                                        if (entry.status != DailySalaryDayStatus.UPCOMING && (monthlyRow?.dailyRate365Inr ?: 0.0) > 0.0) {
                                            Text(
                                                text = "$currencySymbol${entry.earnedInr.toInt()}",
                                                fontSize = 9.sp,
                                                color = fg,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Legend
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SalaryLegendDot("P = Present (Full)", IndianGreen)
                SalaryLegendDot("H = Half Day", Saffron)
                SalaryLegendDot("A = Absent (₹0)", StatusRed)
                SalaryLegendDot("* = Admin Edited", NavyBlue)
            }
        }
    }
}

@Composable
private fun MarkDayAttendanceDialog(
    staff: UserProfile,
    entry: DailySalaryEntry,
    dailyRateInr: Double,
    currencySymbol: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (status: String, note: String) -> Unit
) {
    var note by remember(entry.dateKey) { mutableStateOf("") }
    val halfAmt = StaffSalaryDefaults.round2(dailyRateInr * 0.5)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark Attendance • ${entry.dateKey}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${staff.name}" + if (staff.employeeId.isNotBlank()) " (${staff.employeeId})" else "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                Text(
                    text = "Current: ${entry.status.label} • ${entry.reasonNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Admin note (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mark_day_note_input")
                )
                Button(
                    onClick = { onConfirm("PRESENT", note) },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mark_day_present_button")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mark PRESENT (+$currencySymbol${"%.2f".format(Locale.US, dailyRateInr)})")
                }
                Button(
                    onClick = { onConfirm("HALF_DAY", note) },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mark_day_half_button")
                ) {
                    Icon(Icons.Default.Contrast, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mark HALF DAY (+$currencySymbol${"%.2f".format(Locale.US, halfAmt)})", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onConfirm("ABSENT", note) },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mark_day_absent_button")
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mark ABSENT (${currencySymbol}0.00)")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Close") }
        }
    )
}

@Composable
fun StaffAdvancePaymentsCard(
    selectedMonth: String,
    isAdmin: Boolean,
    staffMembers: List<UserProfile>,
    advanceRequests: List<SalaryPaymentRequest>,
    currencySymbol: String,
    isBusy: Boolean,
    onRecordAdvance: (
        staff: UserProfile,
        monthKey: String,
        amountInr: Double,
        paymentReference: String,
        notes: String,
        status: String
    ) -> Unit,
    onReviewRequest: (SalaryPaymentRequest, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val totalDeducted = remember(advanceRequests) {
        StaffSalaryDefaults.round2(
            advanceRequests.filter { it.status == "APPROVED" || it.status == "PAID" }
                .sumOf { it.requestedAmountInr.coerceAtLeast(0.0) }
        )
    }
    val totalPending = remember(advanceRequests) {
        StaffSalaryDefaults.round2(
            advanceRequests.filter { it.status == "PENDING" }
                .sumOf { it.requestedAmountInr.coerceAtLeast(0.0) }
        )
    }

    if (showAddDialog && isAdmin) {
        RecordAdvancePaymentDialog(
            selectedMonth = selectedMonth,
            staffMembers = staffMembers,
            currencySymbol = currencySymbol,
            isBusy = isBusy,
            onDismiss = { showAddDialog = false },
            onSave = { staff, amount, ref, note, status ->
                onRecordAdvance(staff, selectedMonth, amount, ref, note, status)
                showAddDialog = false
            }
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("staff_advance_payments_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAdmin) "Staff Advance Payments ($selectedMonth)" else "My Advance Payments ($selectedMonth)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = "Deducted: $currencySymbol${"%.2f".format(Locale.US, totalDeducted)}" +
                            if (totalPending > 0.0) " • Pending: $currencySymbol${"%.2f".format(Locale.US, totalPending)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (isAdmin && staffMembers.isNotEmpty()) {
                    Button(
                        onClick = { showAddDialog = true },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("open_record_advance_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Advance", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (advanceRequests.isEmpty()) {
                Text(
                    text = "No advance payments recorded for $selectedMonth.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                advanceRequests.forEach { adv ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("advance_row_${adv.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${adv.staffName} • -$currencySymbol${"%.2f".format(Locale.US, adv.requestedAmountInr)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusRed
                                )
                                StatusBadge(text = adv.status)
                            }
                            Text(
                                text = StaffSalaryDefaults.advanceCleanNote(adv) +
                                    if (adv.paymentReference.isNotBlank()) " • Ref: ${adv.paymentReference}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (isAdmin && adv.status == "PENDING") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onReviewRequest(adv, "PAID", adv.paymentReference.ifBlank { "ADV-${adv.monthKey}" }) },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Mark Paid") }
                                    OutlinedButton(
                                        onClick = { onReviewRequest(adv, "REJECTED", "Rejected by Admin") },
                                        enabled = !isBusy,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Reject") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordAdvancePaymentDialog(
    selectedMonth: String,
    staffMembers: List<UserProfile>,
    currencySymbol: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (UserProfile, Double, String, String, String) -> Unit
) {
    var chosenStaff by remember(staffMembers) { mutableStateOf(staffMembers.firstOrNull()) }
    var menuOpen by remember { mutableStateOf(false) }
    var amountStr by remember { mutableStateOf("") }
    var refStr by remember { mutableStateOf("") }
    var noteStr by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("PAID") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Staff Advance ($selectedMonth)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("advance_staff_dropdown")
                    ) {
                        Text(
                            text = chosenStaff?.let { "Staff: ${it.name}" + if (it.employeeId.isNotBlank()) " (${it.employeeId})" else "" }
                                ?: "Select Staff",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        staffMembers.forEach { st ->
                            DropdownMenuItem(
                                text = { Text("${st.name}" + if (st.employeeId.isNotBlank()) " (${st.employeeId})" else "") },
                                onClick = {
                                    chosenStaff = st
                                    menuOpen = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Advance Amount ($currencySymbol)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("advance_amount_input")
                )
                OutlinedTextField(
                    value = refStr,
                    onValueChange = { refStr = it },
                    label = { Text("Cash / UPI Reference (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteStr,
                    onValueChange = { noteStr = it },
                    label = { Text("Reason / Remarks (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = status == "PAID",
                        onClick = { status = "PAID" },
                        label = { Text("Paid") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                    FilterChip(
                        selected = status == "APPROVED",
                        onClick = { status = "APPROVED" },
                        label = { Text("Approved") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val staff = chosenStaff ?: return@Button
                    val amt = amountStr.toDoubleOrNull() ?: return@Button
                    onSave(staff, amt, refStr, noteStr, status)
                },
                enabled = !isBusy && chosenStaff != null && (amountStr.toDoubleOrNull() ?: 0.0) > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("confirm_record_advance_button")
            ) { Text("Save Advance") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Cancel") }
        }
    )
}

@Composable
private fun SalaryCalendarChip(label: String, value: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(10.dp), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = fg)
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}

@Composable
private fun SalaryLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
