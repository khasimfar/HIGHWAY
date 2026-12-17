package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminTicketAiDashboardScreen(
    metrics: AdminAiDashboardMetrics,
    tickets: List<CustomerServiceTicket>,
    aiCallLogs: List<AiCallLog>,
    techPerformance: List<TechnicianPerformance>,
    notifications: List<CustomerNotification>,
    onMarkNotificationRead: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterCustomer by remember { mutableStateOf("") }
    var filterTech by remember { mutableStateOf("") }
    var filterDate by remember { mutableStateOf("") }
    var filterStatus by remember { mutableStateOf("ALL") }
    var filterCategory by remember { mutableStateOf("ALL") }
    var activeSection by remember { mutableIntStateOf(0) }

    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

    val filteredTickets = remember(tickets, filterCustomer, filterTech, filterDate, filterStatus, filterCategory) {
        tickets.filter { t ->
            val matchesCustomer = filterCustomer.isBlank() ||
                t.customerName.contains(filterCustomer, ignoreCase = true) ||
                t.ticketNumber.contains(filterCustomer, ignoreCase = true)
            val matchesTech = filterTech.isBlank() ||
                t.assignedStaffName.contains(filterTech, ignoreCase = true)
            val matchesStatus = filterStatus == "ALL" || t.status == filterStatus ||
                (filterStatus == "URGENT" && t.priority == "URGENT")
            val matchesCategory = filterCategory == "ALL" || t.category == filterCategory
            val ticketDate = t.createdAt?.toDate()?.let { dateFmt.format(it) } ?: ""
            val matchesDate = filterDate.isBlank() || ticketDate.contains(filterDate.trim())
            matchesCustomer && matchesTech && matchesStatus && matchesCategory && matchesDate
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Admin Ticket & AI Call Dashboard", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Portals: anamnetwork.online (Admin) • anamnetworks.com (Customer)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCard("Total Tickets", metrics.totalTickets.toString(), Icons.Default.ConfirmationNumber, NavyBlue, Modifier.weight(1f))
                    MetricCard("New / Assigned", "${metrics.newTickets}/${metrics.assignedTickets}", Icons.Default.AssignmentInd, Saffron, Modifier.weight(1f))
                    MetricCard("Active Jobs", metrics.activeTickets.toString(), Icons.Default.Engineering, StatusAmber, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCard("Completed", (metrics.completedTickets + metrics.closedTickets).toString(), Icons.Default.TaskAlt, IndianGreen, Modifier.weight(1f))
                    MetricCard("Reopened / Urgent", "${metrics.reopenedTickets}/${metrics.urgentTickets}", Icons.Default.PriorityHigh, StatusRed, Modifier.weight(1f))
                    MetricCard("Satisfaction", "${metrics.satisfactionRatePercent}%", Icons.Default.ThumbUp, IndianGreen, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCard("AI Calls Done", metrics.aiCallsCompleted.toString(), Icons.Default.RecordVoiceOver, NavyBlue, Modifier.weight(1f))
                    MetricCard("Missed AI Calls", metrics.missedAiCalls.toString(), Icons.Default.PhoneMissed, StatusAmber, Modifier.weight(1f))
                    MetricCard("Callbacks", metrics.callbackRequests.toString(), Icons.Default.SupportAgent, StatusRed, Modifier.weight(1f))
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Tickets (${filteredTickets.size})", "AI Calls (${aiCallLogs.size})", "Tech KPI (${techPerformance.size})", "Alerts (${notifications.size})").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = activeSection == idx,
                        onClick = { activeSection = idx },
                        label = { Text(label) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        when (activeSection) {
            0 -> {
                item {
                    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Filters (Customer, Technician, Date, Status, Category)", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = filterCustomer,
                                    onValueChange = { filterCustomer = it },
                                    label = { Text("Customer / HEN#") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("filter_customer_input")
                                )
                                OutlinedTextField(
                                    value = filterTech,
                                    onValueChange = { filterTech = it },
                                    label = { Text("Technician") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = filterDate,
                                onValueChange = { filterDate = it },
                                label = { Text("Date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("ALL", "AVAILABLE", "NEW", "ASSIGNED", "IN_PROGRESS", "COMPLETED_PENDING_APPROVAL", "COMPLETED", "CLOSED", "REOPENED", "URGENT").forEach { st ->
                                    FilterChip(
                                        selected = filterStatus == st,
                                        onClick = { filterStatus = st },
                                        label = { Text(st) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = filterCategory == "ALL",
                                    onClick = { filterCategory = "ALL" },
                                    label = { Text("All Categories") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                                CustomerServiceCategory.entries.forEach { cat ->
                                    FilterChip(
                                        selected = filterCategory == cat.label,
                                        onClick = { filterCategory = cat.label },
                                        label = { Text(cat.label) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                items(filteredTickets, key = { it.id }) { t ->
                    val isUrgent = t.isUrgentTicket()
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isUrgent) StatusRedContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface
                        ),
                        border = if (isUrgent) androidx.compose.foundation.BorderStroke(2.dp, StatusRed) else null
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${t.ticketNumber} • ${t.customerName}",
                                    fontWeight = FontWeight.Bold,
                                    color = if (isUrgent) StatusRed else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (t.sourceChannel != "APK") {
                                        StatusBadge(text = t.sourceChannel)
                                    }
                                    StatusBadge(text = t.priority)
                                    StatusBadge(text = t.status)
                                }
                            }
                            Text(
                                text = "${t.category} • Priority: ${t.priority}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isUrgent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isUrgent) StatusRed else NavyBlue
                            )
                            Text("Tech: ${t.assignedStaffName.ifBlank { "Unassigned" }} | AI: ${t.aiConfirmationStatus} | RW: ${t.railwireSyncStatus}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            1 -> {
                items(aiCallLogs, key = { it.id }) { call ->
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${call.ticketNumber} • ${call.customerName}", fontWeight = FontWeight.Bold)
                                StatusBadge(text = call.outcome)
                            }
                            Text("Stage: ${call.callStage} | Keypad: ${call.dtmfChoice.ifBlank { "-" }} | Consent: ${call.consentVerified}", style = MaterialTheme.typography.labelSmall)
                            Text(call.aiSummary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            2 -> {
                items(techPerformance, key = { it.id }) { perf ->
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(perf.staffName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                StatusBadge(text = "${"%.1f".format(perf.avgSatisfactionScore)}/5")
                            }
                            Text(
                                "Completed: ${perf.completedTickets} • Satisfied: ${perf.satisfiedCount} • Partial: ${perf.partialCount} • Reopened: ${perf.reopenCount}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
            else -> {
                items(notifications, key = { it.id }) { notif ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (notif.read) MaterialTheme.colorScheme.surface else SaffronContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(notif.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Text(notif.message, style = MaterialTheme.typography.bodySmall)
                            }
                            if (!notif.read) {
                                TextButton(onClick = { onMarkNotificationRead(notif.id) }) {
                                    Text("Ack")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
