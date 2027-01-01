package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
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
import java.util.Locale

@Composable
fun AutoSalaryCalculatorCard(
    selectedMonth: String,
    daysInMonth: Int,
    monthlyAutoRows: List<MonthlyAutoSalaryRow>,
    currencySymbol: String,
    isAdmin: Boolean,
    isBusy: Boolean,
    onApplyDefaultAdvance: (staff: UserProfile, amountInr: Double, note: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSaveDailyWage: ((staff: UserProfile, dailyWageInr: Double) -> Unit)? = null
) {
    val context = LocalContext.current
    var manualMode by remember { mutableStateOf(false) }
    val expandedDayWise = remember { mutableStateMapOf<String, Boolean>() }

    // Pre-filled quick manual calculator inputs keyed by plan displayName
    val manualDaysMap = remember(daysInMonth) {
        mutableStateMapOf<String, String>().apply {
            StaffSalaryDefaults.FIXED_STAFF_PLANS.forEach { put(it.displayName, "$daysInMonth") }
        }
    }
    val manualAdvanceMap = remember {
        mutableStateMapOf<String, String>().apply {
            StaffSalaryDefaults.FIXED_STAFF_PLANS.forEach {
                put(it.displayName, if (it.defaultAdvanceInr > 0.0) it.defaultAdvanceInr.toInt().toString() else "0")
            }
        }
    }
    val dailyWageEditMap = remember { mutableStateMapOf<String, String>() }

    val coreRows = remember(monthlyAutoRows) {
        monthlyAutoRows.filter { row ->
            val lower = row.name.trim().lowercase(Locale.US)
            StaffSalaryDefaults.FIXED_STAFF_PLANS.any { lower.contains(it.matchKey) }
        }.ifEmpty { monthlyAutoRows }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, IndianGreen.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("auto_salary_calculator_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = IndianGreenContainer
                    ) {
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = "Automatic Salary Calculator",
                            tint = IndianGreen,
                            modifier = Modifier.padding(8.dp).size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Automatic Day-Wise Salary Calculator",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Text(
                            text = "Anil ₹15,000 (Adv ₹25,000) • Adil ₹10,500 • Venkat ₹10,500 • Srikanth ₹10,500",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !manualMode,
                    onClick = { manualMode = false },
                    label = { Text("Auto Attendance") },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("salary_calc_auto_chip")
                )
                FilterChip(
                    selected = manualMode,
                    onClick = { manualMode = true },
                    label = { Text("Quick Days Calc") },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("salary_calc_manual_chip")
                )
            }

            coreRows.forEach { row ->
                val planKey = StaffSalaryDefaults.FIXED_STAFF_PLANS.firstOrNull {
                    row.name.trim().lowercase(Locale.US).contains(it.matchKey)
                }?.displayName ?: row.name

                val daysStr = manualDaysMap[planKey] ?: "$daysInMonth"
                val advStr = manualAdvanceMap[planKey]
                    ?: if (row.effectiveAdvanceInr > 0.0) row.effectiveAdvanceInr.toInt().toString() else "0"

                val manualDays = (daysStr.toDoubleOrNull() ?: 0.0).coerceIn(0.0, daysInMonth.toDouble())
                val manualAdvance = (advStr.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                val manualGross = if (manualDays >= daysInMonth) {
                    row.monthlyBaseSalaryInr
                } else {
                    StaffSalaryDefaults.round2(manualDays * row.dailyRate365Inr)
                }

                val displayGross = if (manualMode) manualGross else row.earnedMonthlySalaryInr
                val displayAdvance = if (manualMode) manualAdvance else row.effectiveAdvanceInr
                val displayNet = StaffSalaryDefaults.round2((displayGross - displayAdvance).coerceAtLeast(0.0))
                val displayAdvBalance = StaffSalaryDefaults.round2((displayAdvance - displayGross).coerceAtLeast(0.0))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_salary_row_${planKey.lowercase(Locale.US)}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                Text(
                                    text = "Base: $currencySymbol${"%.0f".format(Locale.US, row.monthlyBaseSalaryInr)}/mo • $currencySymbol${"%.2f".format(Locale.US, row.dailyRate365Inr)}/day",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "$currencySymbol${"%.0f".format(Locale.US, displayNet)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndianGreen
                                )
                                Text(
                                    text = "Net Payable",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (manualMode) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = daysStr,
                                    onValueChange = { manualDaysMap[planKey] = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                                    label = { Text("Worked Days (/$daysInMonth)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = advStr,
                                    onValueChange = { manualAdvanceMap[planKey] = it.filter { c -> c.isDigit() || c == '.' }.take(7) },
                                    label = { Text("Advance ($currencySymbol)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Earned: $currencySymbol${"%.0f".format(Locale.US, displayGross)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = NavyBlue
                            )
                            Text(
                                text = "Advance: $currencySymbol${"%.0f".format(Locale.US, displayAdvance)}" +
                                    if (!manualMode && row.usingDefaultAdvance) " (Default)" else "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (displayAdvance > 0.0) StatusRed else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (displayAdvBalance > 0.0) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StatusRedContainer
                            ) {
                                Text(
                                    text = "Advance Remaining After Deduction: $currencySymbol${"%.2f".format(Locale.US, displayAdvBalance)}" +
                                        if (!manualMode) " (Full month left: $currencySymbol${"%.0f".format(Locale.US, row.fullMonthRemainingAdvanceInr)})" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusRed,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        } else if (!manualMode && row.usingDefaultAdvance) {
                            Text(
                                text = "Full Month Estimate: $currencySymbol${"%.0f".format(Locale.US, row.monthlyBaseSalaryInr)} - $currencySymbol${"%.0f".format(Locale.US, row.effectiveAdvanceInr)} = $currencySymbol${"%.0f".format(Locale.US, row.fullMonthNetAfterAdvanceInr)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val stRow = row.staffProfile
                        if (isAdmin && stRow != null && onSaveDailyWage != null) {
                            val currentWageText = dailyWageEditMap[planKey]
                                ?: if (row.dailyRate365Inr > 0.0) "%.2f".format(Locale.US, row.dailyRate365Inr) else ""
                            val parsedEditWage = currentWageText.toDoubleOrNull() ?: 0.0
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = currentWageText,
                                    onValueChange = { dailyWageEditMap[planKey] = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                                    label = { Text("Daily Wage ($currencySymbol/day)") },
                                    supportingText = if (parsedEditWage in 50.0..50000.0) {
                                        {
                                            val eqMonthly = StaffSalaryDefaults.round2((parsedEditWage * StaffSalaryDefaults.WORKING_DAYS_PER_YEAR) / 12.0)
                                            Text("Monthly eq: $currencySymbol${"%.0f".format(Locale.US, eqMonthly)}")
                                        }
                                    } else null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("calc_daily_wage_input_${planKey.lowercase(Locale.US)}")
                                )
                                FilledTonalButton(
                                    onClick = {
                                        val wageVal = currentWageText.toDoubleOrNull() ?: 0.0
                                        if (wageVal in 50.0..50000.0) {
                                            onSaveDailyWage(stRow, wageVal)
                                        } else {
                                            onFeedback("Enter a daily wage between ${currencySymbol}50 and ${currencySymbol}50,000.")
                                        }
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("calc_save_daily_wage_btn_${planKey.lowercase(Locale.US)}")
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Save Wage")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val st = row.staffProfile
                            if (isAdmin && st != null && !manualMode && row.usingDefaultAdvance && row.defaultAdvanceInr > 0.0) {
                                Button(
                                    onClick = {
                                        onApplyDefaultAdvance(
                                            st,
                                            row.defaultAdvanceInr,
                                            "Opening Advance (${row.name})"
                                        )
                                    },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("apply_default_advance_${planKey.lowercase(Locale.US)}")
                                ) {
                                    Text("Save $currencySymbol${row.defaultAdvanceInr.toInt()} Adv", fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val slipText = buildString {
                                        appendLine("*HIGHWAY EYE NETWORK — Salary Slip*")
                                        appendLine("Staff: ${row.name}")
                                        appendLine("Month: $selectedMonth")
                                        appendLine("Monthly Salary: $currencySymbol${"%.0f".format(Locale.US, row.monthlyBaseSalaryInr)}")
                                        appendLine("Daily Rate (365d): $currencySymbol${"%.2f".format(Locale.US, row.dailyRate365Inr)}/day")
                                        appendLine("Days Worked: ${if (manualMode) manualDays else row.workedDays}/$daysInMonth")
                                        appendLine("Earned Salary: $currencySymbol${"%.2f".format(Locale.US, displayGross)}")
                                        appendLine("Advance: -$currencySymbol${"%.2f".format(Locale.US, displayAdvance)}")
                                        appendLine("*Net Payable: $currencySymbol${"%.2f".format(Locale.US, displayNet)}*")
                                        if (displayAdvBalance > 0.0) {
                                            appendLine("Advance Balance Remaining: $currencySymbol${"%.2f".format(Locale.US, displayAdvBalance)}")
                                        }
                                    }.trim()
                                    shareTextToAdminWhatsApp(context, "917897898257", slipText, onFeedback)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share Slip")
                            }
                        }

                        if (!manualMode && row.dayEntries.isNotEmpty()) {
                            val isExpanded = expandedDayWise[planKey] == true
                            TextButton(
                                onClick = { expandedDayWise[planKey] = !isExpanded },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("toggle_day_wise_${planKey.lowercase(Locale.US)}")
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (isExpanded) "Hide day-wise breakdown" else "Show day-wise breakdown"
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isExpanded) "Hide Day-Wise Table" else "Show Day-Wise Breakdown (${row.dayEntries.size} days)",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (isExpanded) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Column(
                                        modifier = Modifier.padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text("Date", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.1f))
                                            Text("Status", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.6f))
                                            Text("Day Pay", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                            Text("Running Net / Adv", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f))
                                        }
                                        HorizontalDivider()
                                        var runningEarned = 0.0
                                        row.dayEntries.forEach { entry ->
                                            runningEarned = StaffSalaryDefaults.round2(runningEarned + entry.earnedInr)
                                            val runNet = StaffSalaryDefaults.round2((runningEarned - displayAdvance).coerceAtLeast(0.0))
                                            val runAdvLeft = StaffSalaryDefaults.round2((displayAdvance - runningEarned).coerceAtLeast(0.0))
                                            val statusColor = when (entry.status) {
                                                DailySalaryDayStatus.PRESENT -> IndianGreen
                                                DailySalaryDayStatus.HALF_DAY -> NavyBlue
                                                DailySalaryDayStatus.ABSENT -> StatusRed
                                                DailySalaryDayStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = entry.dateKey.takeLast(5),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.weight(1.1f)
                                                )
                                                Text(
                                                    text = entry.status.shortBadge.ifBlank { "·" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = statusColor,
                                                    modifier = Modifier.weight(0.6f)
                                                )
                                                Text(
                                                    text = "$currencySymbol${"%.0f".format(Locale.US, entry.earnedInr)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = statusColor,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = if (runAdvLeft > 0.0) {
                                                        "Adv -$currencySymbol${"%.0f".format(Locale.US, runAdvLeft)}"
                                                    } else {
                                                        "$currencySymbol${"%.0f".format(Locale.US, runNet)}"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (runAdvLeft > 0.0) StatusRed else IndianGreen,
                                                    modifier = Modifier.weight(1.3f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
