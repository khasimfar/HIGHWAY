package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.CustomerServiceTicket
import com.example.data.TicketScheduling
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.NavyContainer
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusBadge

@Composable
internal fun TicketDetailHistoryDialog(
    ticket: CustomerServiceTicket,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ticket.ticketNumber,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                StatusBadge(text = ticket.status)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("ticket_detail_history_content"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${ticket.category} • ${ticket.customerName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = ticket.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ServiceChargePolicyCard(
                    estimate = ticket.resolvedChargeEstimate,
                    compact = false,
                    prominentBigDisplay = true,
                    tagPrefix = "detail_service_charge"
                )

                // Prominent Scheduled Visit Time
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndianGreenContainer,
                    border = BorderStroke(1.dp, IndianGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_scheduled_visit_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, contentDescription = null, tint = IndianGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Scheduled Visit Time",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = OnIndianGreenContainer
                            )
                        }
                        Text(
                            text = ticket.formattedScheduledVisitIst.ifBlank { "Not scheduled yet" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndianGreen
                        )
                        if (ticket.preferredSlot.isNotBlank()) {
                            Text(
                                text = "Preferred Customer Slot: ${ticket.preferredSlot} IST",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnIndianGreenContainer
                            )
                        }
                    }
                }

                // Assigned Technician & Assigned On (exact IST timestamp)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NavyContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_assigned_info_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = NavyBlue, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Assigned Technician: ${ticket.assignedStaffName.ifBlank { "Not assigned yet" }}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccessTime, contentDescription = null, tint = NavyBlue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Assigned On: ${ticket.formattedAssignedOnIst.ifBlank { "Pending assignment" }}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = NavyBlue,
                                modifier = Modifier.testTag("detail_assigned_on_text")
                            )
                        }
                        if (ticket.formattedCheckInIst.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = IndianGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Actual Site Check-In: ${ticket.formattedCheckInIst}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianGreen,
                                    modifier = Modifier.testTag("detail_actual_checkin_text")
                                )
                            }
                        }
                        if (ticket.formattedCreatedAtIst.isNotBlank()) {
                            Text(
                                text = "Created On: ${ticket.formattedCreatedAtIst}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Assignment History Timeline
                if (ticket.assignmentHistory.isNotEmpty()) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.History, contentDescription = null, tint = NavyBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Assignment History (${ticket.assignmentHistory.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                    }
                    ticket.assignmentHistory.asReversed().forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.technicianName.ifBlank { entry.technicianId },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Assigned On: ${TicketScheduling.formatIstDateTime(entry.assignedAt).ifBlank { entry.assignedAt }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NavyBlue
                                )
                                if (entry.reason.isNotBlank()) {
                                    Text(
                                        text = entry.reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Reschedule History Timeline
                if (ticket.rescheduleHistory.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "Reschedule History (${ticket.rescheduleHistory.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OnSaffronContainer
                    )
                    ticket.rescheduleHistory.asReversed().forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SaffronContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "From: ${TicketScheduling.formatScheduledWindowIst(entry.previousStart, entry.previousEnd)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnSaffronContainer
                                )
                                Text(
                                    text = "To: ${TicketScheduling.formatScheduledWindowIst(entry.newStart, entry.newEnd)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnSaffronContainer
                                )
                                Text(
                                    text = "Changed On: ${TicketScheduling.formatIstDateTime(entry.changedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnSaffronContainer
                                )
                                if (entry.reason.isNotBlank()) {
                                    Text(
                                        text = entry.reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OnSaffronContainer
                                    )
                                }
                            }
                        }
                    }
                }
                // Admin / Accounts Reply History Timeline
                TicketReplyHistoryTimeline(replyHistory = ticket.replyHistory)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("close_ticket_detail_button")
            ) {
                Text("Close")
            }
        }
    )
}
