package com.example.ui.modules

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhoneDisabled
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
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DEFAULT_ADMIN_WHATSAPP_DIGITS = "917897898257"

fun shareTextToAdminWhatsApp(
    context: Context,
    adminPhone: String,
    text: String,
    onError: (String) -> Unit
) {
    val rawDigits = adminPhone.filter { it.isDigit() }
    val normalized = when {
        rawDigits.length == 10 -> "91$rawDigits"
        rawDigits.length >= 11 -> rawDigits
        else -> DEFAULT_ADMIN_WHATSAPP_DIGITS
    }
    try {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$normalized?text=$encoded")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Share Call Log Report"))
        } catch (_: Exception) {
            onError("No WhatsApp or share app available.")
        }
    }
}

@Composable
fun StaffCallLogShareCard(
    profile: UserProfile,
    sharedLogs: List<StaffCallLog>,
    adminWhatsAppPhone: String,
    isBusy: Boolean,
    onShareCallLog: (
        customerName: String,
        customerPhone: String,
        direction: String,
        durationSeconds: Int,
        ticketNumber: String,
        notes: String
    ) -> Unit,
    onMarkReviewed: (logId: String, reviewed: Boolean) -> Unit,
    onDeleteLog: (logId: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val isAdminOrAccounts = isAdmin || profile.userRole == UserRole.ACCOUNTS
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf(CallLogDirection.OUTGOING) }
    var durationMinStr by remember { mutableStateOf("") }
    var durationSecStr by remember { mutableStateOf("") }
    var ticketNumber by remember { mutableStateOf("") }
    var callNotes by remember { mutableStateOf("") }

    var filterStaffName by remember { mutableStateOf("ALL") }
    var filterOnlyToday by remember { mutableStateOf(false) }

    val staffFilterNames = remember(sharedLogs) {
        listOf("ALL") + sharedLogs.map { it.staffName.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filteredLogs = remember(sharedLogs, filterStaffName, filterOnlyToday, todayKey) {
        sharedLogs.filter { log ->
            val staffMatch = filterStaffName == "ALL" || log.staffName.equals(filterStaffName, ignoreCase = true)
            val dateMatch = !filterOnlyToday || log.dateKey == todayKey
            staffMatch && dateMatch
        }
    }

    val totalCount = filteredLogs.size
    val outgoingCount = filteredLogs.count { it.direction == "OUTGOING" }
    val incomingCount = filteredLogs.count { it.direction == "INCOMING" }
    val missedCount = filteredLogs.count { it.direction == "MISSED" || it.direction == "REJECTED" }
    val totalDurationSec = filteredLogs.sumOf { it.durationSeconds.coerceAtLeast(0) }
    val canSubmitLog = profile.userRole == UserRole.STAFF || isAdmin

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Entry card for Staff & Admin to share work call log to Admin
        if (canSubmitLog) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.2.dp, NavyBlue.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("staff_call_log_share_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = IndianGreenContainer
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share call log to Admin",
                                tint = IndianGreen,
                                modifier = Modifier.padding(10.dp).size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Staff Call Log Share to Admin",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            Text(
                                text = "Log customer/field calls & share instantly with Admin (no call-log permission needed).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer / Contact") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("call_log_customer_name_input")
                        )
                        OutlinedTextField(
                            value = ticketNumber,
                            onValueChange = { ticketNumber = it },
                            label = { Text("Ticket #") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.75f)
                                .testTag("call_log_ticket_input")
                        )
                    }

                    OutlinedTextField(
                        value = customerPhone,
                        onValueChange = { customerPhone = it },
                        label = { Text("Phone Number *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("call_log_phone_input")
                    )

                    Text(
                        text = "Call Direction",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CallLogDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = direction == dir,
                                onClick = { direction = dir },
                                label = { Text(dir.label) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("call_log_dir_${dir.value.lowercase(Locale.US)}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = durationMinStr,
                            onValueChange = { durationMinStr = it.filter(Char::isDigit).take(4) },
                            label = { Text("Duration (Min)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("call_log_duration_min_input")
                        )
                        OutlinedTextField(
                            value = durationSecStr,
                            onValueChange = { durationSecStr = it.filter(Char::isDigit).take(2) },
                            label = { Text("Duration (Sec)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("call_log_duration_sec_input")
                        )
                    }

                    OutlinedTextField(
                        value = callNotes,
                        onValueChange = { callNotes = it },
                        label = { Text("Call Summary / Follow-up Notes") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("call_log_notes_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val mins = durationMinStr.toIntOrNull() ?: 0
                                val secs = durationSecStr.toIntOrNull() ?: 0
                                val totalSecs = (mins * 60) + secs
                                onShareCallLog(
                                    customerName,
                                    customerPhone,
                                    direction.value,
                                    totalSecs,
                                    ticketNumber,
                                    callNotes
                                )
                                customerName = ""
                                customerPhone = ""
                                durationMinStr = ""
                                durationSecStr = ""
                                ticketNumber = ""
                                callNotes = ""
                            },
                            enabled = !isBusy && customerPhone.filter { it.isDigit() }.length >= 6,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier
                                .weight(1.2f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("share_staff_call_log_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share to Admin", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                val logsForShare = if (filteredLogs.isNotEmpty()) filteredLogs else sharedLogs
                                val summaryText = if (logsForShare.isNotEmpty()) {
                                    val label = if (isAdminOrAccounts) {
                                        if (filterStaffName == "ALL") "All Staff" else "Staff: $filterStaffName"
                                    } else {
                                        "Staff: ${profile.name} (${profile.employeeId})"
                                    }
                                    buildStaffCallLogSummaryText(label, logsForShare)
                                } else {
                                    buildString {
                                        appendLine("*HIGHWAY EYE NETWORK — Call Log Update*")
                                        appendLine("Staff: ${profile.name}")
                                        appendLine("Direction: ${direction.label}")
                                        if (customerName.isNotBlank()) appendLine("Customer: $customerName")
                                        if (customerPhone.isNotBlank()) appendLine("Phone: $customerPhone")
                                        if (ticketNumber.isNotBlank()) appendLine("Ticket: $ticketNumber")
                                        if (callNotes.isNotBlank()) appendLine("Notes: $callNotes")
                                    }.trim()
                                }
                                shareTextToAdminWhatsApp(context, adminWhatsAppPhone, summaryText, onFeedback)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("share_call_log_whatsapp_button")
                        ) {
                            Text("WhatsApp")
                        }
                    }
                }
            }
        }

        // Admin / Staff Summary & Shared Call Log Inbox
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("shared_staff_call_logs_summary_card")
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
                    Text(
                        text = if (isAdminOrAccounts) {
                            "Shared Staff Call Logs ($totalCount)"
                        } else {
                            "My Shared Call Logs ($totalCount)"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    FilterChip(
                        selected = filterOnlyToday,
                        onClick = { filterOnlyToday = !filterOnlyToday },
                        label = { Text("Today") },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("call_log_filter_today_chip")
                    )
                }

                // KPI row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CallStatPill("Out", "$outgoingCount", IndianGreenContainer, OnIndianGreenContainer, Modifier.weight(1f))
                    CallStatPill("In", "$incomingCount", NavyContainer, OnNavyContainer, Modifier.weight(1f))
                    CallStatPill("Miss", "$missedCount", StatusRedContainer, StatusRed, Modifier.weight(1f))
                    CallStatPill("Talk", formatCallDuration(totalDurationSec), SaffronContainer, OnSaffronContainer, Modifier.weight(1.2f))
                }

                if (isAdminOrAccounts && staffFilterNames.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        staffFilterNames.forEach { staffLabel ->
                            FilterChip(
                                selected = filterStaffName == staffLabel,
                                onClick = { filterStaffName = staffLabel },
                                label = { Text(if (staffLabel == "ALL") "All Staff" else staffLabel) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }

                if (filteredLogs.isEmpty()) {
                    Text(
                        text = if (isAdminOrAccounts) {
                            "No staff call logs shared yet."
                        } else {
                            "Log a call above and tap Share to Admin."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    filteredLogs.forEach { log ->
                        SharedStaffCallLogRow(
                            log = log,
                            isAdmin = isAdmin,
                            isBusy = isBusy,
                            onCallBack = { launchPhoneDialer(context, log.customerPhone, onFeedback) },
                            onMarkReviewed = { onMarkReviewed(log.id, !log.adminReviewed) },
                            onDelete = { onDeleteLog(log.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallStatPill(
    label: String,
    value: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SharedStaffCallLogRow(
    log: StaffCallLog,
    isAdmin: Boolean,
    isBusy: Boolean,
    onCallBack: () -> Unit,
    onMarkReviewed: () -> Unit,
    onDelete: () -> Unit
) {
    val icon = when (log.direction) {
        "OUTGOING" -> Icons.AutoMirrored.Filled.CallMade
        "INCOMING" -> Icons.AutoMirrored.Filled.CallReceived
        "MISSED" -> Icons.AutoMirrored.Filled.CallMissed
        else -> Icons.Default.PhoneDisabled
    }
    val tint = when (log.direction) {
        "OUTGOING" -> IndianGreen
        "INCOMING" -> NavyBlue
        else -> StatusRed
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shared_call_log_row_${log.id}")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = log.direction,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = (log.customerName.ifBlank { "Customer" }) + " (${log.customerPhone})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                }
                StatusBadge(text = if (log.adminReviewed) "REVIEWED" else "SHARED")
            }

            Text(
                text = buildString {
                    append(log.direction)
                    append(" • ${formatCallDuration(log.durationSeconds)}")
                    if (log.ticketNumber.isNotBlank()) append(" • ${log.ticketNumber}")
                },
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                fontWeight = FontWeight.SemiBold
            )
            if (log.notes.isNotBlank()) {
                Text(
                    text = log.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = buildString {
                    append("Staff: ${log.staffName}")
                    if (log.employeeId.isNotBlank()) append(" (${log.employeeId})")
                    if (log.callTimeLabel.isNotBlank()) append(" • ${log.callTimeLabel}")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCallBack,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = "Call back", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Call")
                }
                if (isAdmin) {
                    OutlinedButton(
                        onClick = onMarkReviewed,
                        enabled = !isBusy,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (log.adminReviewed) "Unreview" else "Review")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = onDelete,
                        enabled = !isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete call log",
                            tint = StatusRed
                        )
                    }
                }
            }
        }
    }
}
