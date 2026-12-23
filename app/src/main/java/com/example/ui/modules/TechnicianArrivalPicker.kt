package com.example.ui.modules

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.CustomerServiceTicket
import com.example.data.TicketScheduling
import com.example.data.UserProfile
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.OutlineLight
import com.example.ui.theme.Saffron
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusRedContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val ARRIVAL_FORMAT_PATTERN = "dd MMM yyyy, hh:mm a"

internal fun defaultTechnicianArrivalCalendar(): Calendar {
    return Calendar.getInstance(TicketScheduling.IST_ZONE).apply {
        add(Calendar.HOUR_OF_DAY, 1)
        val minute = get(Calendar.MINUTE)
        val remainder = minute % 15
        if (remainder != 0) {
            add(Calendar.MINUTE, 15 - remainder)
        }
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
}

internal fun formatTechnicianArrivalDateTime(cal: Calendar): String {
    return SimpleDateFormat(ARRIVAL_FORMAT_PATTERN, Locale.US).apply {
        timeZone = TicketScheduling.IST_ZONE
    }.format(cal.time)
}

internal fun formatTechnicianArrivalDateOnly(cal: Calendar): String {
    return SimpleDateFormat("dd MMM yyyy", Locale.US).apply {
        timeZone = TicketScheduling.IST_ZONE
    }.format(cal.time)
}

internal fun formatTechnicianArrivalTimeOnly(cal: Calendar): String {
    return SimpleDateFormat("hh:mm a", Locale.US).apply {
        timeZone = TicketScheduling.IST_ZONE
    }.format(cal.time)
}

internal fun parseTechnicianArrivalCalendar(raw: String): Calendar {
    val trimmed = raw.trim()
    if (trimmed.isNotEmpty()) {
        runCatching {
            val parsed = SimpleDateFormat(ARRIVAL_FORMAT_PATTERN, Locale.US).apply {
                timeZone = TicketScheduling.IST_ZONE
            }.parse(trimmed)
            if (parsed != null) {
                return Calendar.getInstance(TicketScheduling.IST_ZONE).apply { time = parsed }
            }
        }
    }
    return defaultTechnicianArrivalCalendar()
}

@Composable
internal fun PreferredVisitSlotSelector(
    selectedDateCal: Calendar,
    selectedWindowLabel: String,
    onSlotChanged: (dateCal: Calendar, windowLabel: String, preferredSlotText: String, startUtc: String, endUtc: String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Preferred Customer Visit Slot",
    dateButtonTestTag: String = "preferred_slot_date_button"
) {
    val context = LocalContext.current
    val dateDisplay = remember(selectedDateCal.timeInMillis) { formatTechnicianArrivalDateOnly(selectedDateCal) }
    val slotPreview = remember(selectedDateCal.timeInMillis, selectedWindowLabel) {
        TicketScheduling.buildPreferredSlotLabel(
            selectedDateCal.get(Calendar.YEAR),
            selectedDateCal.get(Calendar.MONTH),
            selectedDateCal.get(Calendar.DAY_OF_MONTH),
            selectedWindowLabel
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, OutlineLight),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = NavyBlue
            )
            OutlinedButton(
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            val updatedCal = (selectedDateCal.clone() as Calendar).apply {
                                set(Calendar.YEAR, year)
                                set(Calendar.MONTH, month)
                                set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            }
                            val window = TicketScheduling.VISIT_WINDOWS.firstOrNull { it.label == selectedWindowLabel }
                                ?: TicketScheduling.VISIT_WINDOWS.first()
                            val (startUtc, endUtc) = TicketScheduling.buildIstWindowFromDate(year, month, dayOfMonth, window)
                            val label = TicketScheduling.buildPreferredSlotLabel(year, month, dayOfMonth, window.label)
                            onSlotChanged(updatedCal, window.label, label, startUtc, endUtc)
                        },
                        selectedDateCal.get(Calendar.YEAR),
                        selectedDateCal.get(Calendar.MONTH),
                        selectedDateCal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(dateButtonTestTag)
            ) {
                Icon(Icons.Default.CalendarToday, contentDescription = "Pick preferred visit date", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Date: $dateDisplay")
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TicketScheduling.VISIT_WINDOWS.forEachIndexed { idx, window ->
                    val isSelected = selectedWindowLabel == window.label
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            val y = selectedDateCal.get(Calendar.YEAR)
                            val m = selectedDateCal.get(Calendar.MONTH)
                            val d = selectedDateCal.get(Calendar.DAY_OF_MONTH)
                            val (startUtc, endUtc) = TicketScheduling.buildIstWindowFromDate(y, m, d, window)
                            val label = TicketScheduling.buildPreferredSlotLabel(y, m, d, window.label)
                            onSlotChanged(selectedDateCal, window.label, label, startUtc, endUtc)
                        },
                        label = {
                            Text(
                                text = window.label,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NavyBlue,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("visit_slot_window_$idx")
                    )
                }
            }

            Text(
                text = "Selected Slot: $slotPreview IST",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = IndianGreen
            )
        }
    }
}

@Composable
internal fun ScheduledVisitWindowPicker(
    scheduledStartUtc: String,
    scheduledEndUtc: String,
    onWindowChanged: (startUtc: String, endUtc: String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Scheduled Visit Date & Time Window (IST)",
    dateButtonTestTag: String = "scheduled_visit_date_button",
    startTimeTestTag: String = "scheduled_visit_start_time_button",
    endTimeTestTag: String = "scheduled_visit_end_time_button"
) {
    val context = LocalContext.current
    val startCal = remember(scheduledStartUtc) { TicketScheduling.calendarInIstFromUtcIso(scheduledStartUtc) }
    val endCal = remember(scheduledEndUtc) { TicketScheduling.calendarInIstFromUtcIso(scheduledEndUtc) }
    val dateLabel = remember(startCal.timeInMillis) { formatTechnicianArrivalDateOnly(startCal) }
    val startLabel = remember(startCal.timeInMillis) { formatTechnicianArrivalTimeOnly(startCal) }
    val endLabel = remember(endCal.timeInMillis) { formatTechnicianArrivalTimeOnly(endCal) }
    val windowValid = remember(scheduledStartUtc, scheduledEndUtc) {
        TicketScheduling.isValidWindow(scheduledStartUtc, scheduledEndUtc)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (windowValid) OutlineLight else StatusRed),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = NavyBlue
            )
            OutlinedButton(
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            val newStart = TicketScheduling.buildIsoUtcFromIst(
                                year, month, dayOfMonth,
                                startCal.get(Calendar.HOUR_OF_DAY),
                                startCal.get(Calendar.MINUTE)
                            )
                            val newEnd = TicketScheduling.buildIsoUtcFromIst(
                                year, month, dayOfMonth,
                                endCal.get(Calendar.HOUR_OF_DAY),
                                endCal.get(Calendar.MINUTE)
                            )
                            onWindowChanged(newStart, newEnd)
                        },
                        startCal.get(Calendar.YEAR),
                        startCal.get(Calendar.MONTH),
                        startCal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(dateButtonTestTag)
            ) {
                Icon(Icons.Default.CalendarToday, contentDescription = "Pick scheduled visit date", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Visit Date: $dateLabel", maxLines = 1)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                val newStart = TicketScheduling.buildIsoUtcFromIst(
                                    startCal.get(Calendar.YEAR),
                                    startCal.get(Calendar.MONTH),
                                    startCal.get(Calendar.DAY_OF_MONTH),
                                    hourOfDay,
                                    minute
                                )
                                val newStartMs = TicketScheduling.parseIsoUtcToMillis(newStart) ?: 0L
                                val curEndMs = TicketScheduling.parseIsoUtcToMillis(scheduledEndUtc) ?: 0L
                                val adjustedEnd = if (curEndMs <= newStartMs) {
                                    TicketScheduling.epochMillisToUtcIso(newStartMs + 2 * 60 * 60 * 1000L)
                                } else {
                                    scheduledEndUtc
                                }
                                onWindowChanged(newStart, adjustedEnd)
                            },
                            startCal.get(Calendar.HOUR_OF_DAY),
                            startCal.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(startTimeTestTag)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = "Pick start time", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start: $startLabel", maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                val newEnd = TicketScheduling.buildIsoUtcFromIst(
                                    startCal.get(Calendar.YEAR),
                                    startCal.get(Calendar.MONTH),
                                    startCal.get(Calendar.DAY_OF_MONTH),
                                    hourOfDay,
                                    minute
                                )
                                onWindowChanged(scheduledStartUtc, newEnd)
                            },
                            endCal.get(Calendar.HOUR_OF_DAY),
                            endCal.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(endTimeTestTag)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = "Pick end time", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("End: $endLabel", maxLines = 1)
                }
            }

            if (windowValid) {
                Text(
                    text = TicketScheduling.formatScheduledWindowIst(scheduledStartUtc, scheduledEndUtc),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndianGreen
                )
            } else {
                Text(
                    text = "End time must be after start time.",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = StatusRed
                )
            }
        }
    }
}

@Composable
internal fun SchedulingConflictWarningBanner(
    conflicts: List<CustomerServiceTicket>,
    technicianName: String,
    modifier: Modifier = Modifier
) {
    if (conflicts.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StatusRedContainer,
        border = BorderStroke(1.5.dp, StatusRed),
        modifier = modifier
            .fillMaxWidth()
            .testTag("scheduling_conflict_warning_banner")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = "Double booking warning", tint = StatusRed, modifier = Modifier.size(18.dp))
                Text(
                    text = "Schedule Conflict Warning (${conflicts.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = StatusRed
                )
            }
            Text(
                text = "${technicianName.ifBlank { "Selected technician" }} already has overlapping active ticket(s):",
                style = MaterialTheme.typography.bodySmall,
                color = StatusRed
            )
            conflicts.take(3).forEach { c ->
                Text(
                    text = "• ${c.ticketNumber} (${c.customerName}) — ${c.formattedScheduledVisitIst}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusRed
                )
            }
        }
    }
}

@Composable
internal fun TechnicianArrivalDateTimePicker(
    selectedDateTime: String,
    onDateTimeSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Technician Reaching Date & Time *",
    helperText: String = "Select when the technician should reach the customer location.",
    dateButtonTestTag: String = "service_ticket_reach_date_button",
    timeButtonTestTag: String = "service_ticket_reach_time_button"
) {
    val context = LocalContext.current
    val cal = remember(selectedDateTime) { parseTechnicianArrivalCalendar(selectedDateTime) }
    val displayDate = remember(cal) { formatTechnicianArrivalDateOnly(cal) }
    val displayTime = remember(cal) { formatTechnicianArrivalTimeOnly(cal) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, OutlineLight),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = NavyBlue
            )
            Text(
                text = helperText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Reaching: ${selectedDateTime.ifBlank { formatTechnicianArrivalDateTime(cal) }}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = IndianGreen
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val current = parseTechnicianArrivalCalendar(selectedDateTime)
                        DatePickerDialog(
                            context,
                            { _, year, month, dayOfMonth ->
                                val updated = (current.clone() as Calendar).apply {
                                    set(Calendar.YEAR, year)
                                    set(Calendar.MONTH, month)
                                    set(Calendar.DAY_OF_MONTH, dayOfMonth)
                                }
                                onDateTimeSelected(formatTechnicianArrivalDateTime(updated))
                            },
                            current.get(Calendar.YEAR),
                            current.get(Calendar.MONTH),
                            current.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(dateButtonTestTag)
                ) {
                    Icon(Icons.Default.CalendarToday, contentDescription = "Pick technician reaching date", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(displayDate, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val current = parseTechnicianArrivalCalendar(selectedDateTime)
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                val updated = (current.clone() as Calendar).apply {
                                    set(Calendar.HOUR_OF_DAY, hourOfDay)
                                    set(Calendar.MINUTE, minute)
                                    set(Calendar.SECOND, 0)
                                }
                                onDateTimeSelected(formatTechnicianArrivalDateTime(updated))
                            },
                            current.get(Calendar.HOUR_OF_DAY),
                            current.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(timeButtonTestTag)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = "Pick technician reaching time", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(displayTime, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun AssignTechnicianArrivalDialog(
    ticket: CustomerServiceTicket,
    staffMembers: List<UserProfile>,
    allTickets: List<CustomerServiceTicket> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (staff: UserProfile, reachingDateTime: String) -> Unit = { _, _ -> },
    onConfirmWithSchedule: ((
        staff: UserProfile,
        etaLabel: String,
        scheduledStartUtc: String,
        scheduledEndUtc: String,
        preferredSlot: String,
        reason: String
    ) -> Unit)? = null
) {
    val defaultTriple = remember(ticket.id) { TicketScheduling.defaultIstTodayPlusWindow(0) }
    var selectedStaff by remember(ticket.id, staffMembers) {
        mutableStateOf(
            staffMembers.firstOrNull { it.userId == ticket.effectiveAssignedTechnicianId }
                ?: staffMembers.firstOrNull()
        )
    }
    var staffDropdownExpanded by remember { mutableStateOf(false) }
    var scheduledStartUtc by remember(ticket.id) {
        mutableStateOf(ticket.scheduledStart.ifBlank { defaultTriple.second })
    }
    var scheduledEndUtc by remember(ticket.id) {
        mutableStateOf(ticket.scheduledEnd.ifBlank { defaultTriple.third })
    }
    var selectedWindowIndex by remember(ticket.id) { mutableIntStateOf(0) }
    var preferredSlot by remember(ticket.id) {
        mutableStateOf(
            ticket.preferredSlot.ifBlank {
                TicketScheduling.buildPreferredSlotLabel(
                    defaultTriple.first.get(Calendar.YEAR),
                    defaultTriple.first.get(Calendar.MONTH),
                    defaultTriple.first.get(Calendar.DAY_OF_MONTH),
                    TicketScheduling.VISIT_WINDOWS[selectedWindowIndex].label
                )
            }
        )
    }
    var reason by remember(ticket.id) { mutableStateOf("") }

    val conflicts = remember(allTickets, selectedStaff?.userId, scheduledStartUtc, scheduledEndUtc, ticket.id) {
        val techId = selectedStaff?.userId.orEmpty()
        if (techId.isBlank()) emptyList()
        else TicketScheduling.findSchedulingConflicts(
            tickets = allTickets,
            technicianId = techId,
            candidateStartUtc = scheduledStartUtc,
            candidateEndUtc = scheduledEndUtc,
            excludeTicketId = ticket.id
        )
    }
    val windowValid = remember(scheduledStartUtc, scheduledEndUtc) {
        TicketScheduling.isValidWindow(scheduledStartUtc, scheduledEndUtc)
    }
    val isReassign = ticket.effectiveAssignedTechnicianId.isNotBlank() &&
        selectedStaff != null &&
        selectedStaff?.userId != ticket.effectiveAssignedTechnicianId
    val isReschedule = ticket.scheduledStart.isNotBlank() &&
        (ticket.scheduledStart != scheduledStartUtc || ticket.scheduledEnd != scheduledEndUtc)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isReassign) "Reassign Tech • ${ticket.ticketNumber}"
                else if (isReschedule) "Reschedule Visit • ${ticket.ticketNumber}"
                else "Assign Tech • ${ticket.ticketNumber}"
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Assign technician & schedule the visit window (IST) for ${ticket.customerName}. Exact assigned timestamp is locked automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (ticket.preferredSlot.isNotBlank()) {
                    Surface(
                        color = SaffronContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Customer Preferred Slot: ${ticket.preferredSlot} IST",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = OnSaffronContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Assigned Technician Dropdown
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { staffDropdownExpanded = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("assign_tech_dropdown_button")
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = selectedStaff?.let { "Technician: ${it.name} (${it.employeeId})" }
                                ?: "Select Technician",
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = staffDropdownExpanded,
                        onDismissRequest = { staffDropdownExpanded = false }
                    ) {
                        staffMembers.forEach { staff ->
                            DropdownMenuItem(
                                text = { Text("${staff.name} (${staff.employeeId})") },
                                onClick = {
                                    selectedStaff = staff
                                    staffDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Quick 2-hour window selector chips
                Text(
                    text = "Quick 2-Hour Slot",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = NavyBlue
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TicketScheduling.VISIT_WINDOWS.forEachIndexed { idx, w ->
                        val active = preferredSlot.contains(w.label)
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedWindowIndex = idx
                                val cal = TicketScheduling.calendarInIstFromUtcIso(scheduledStartUtc)
                                val (s, e) = TicketScheduling.buildIstWindowFromDate(
                                    cal.get(Calendar.YEAR),
                                    cal.get(Calendar.MONTH),
                                    cal.get(Calendar.DAY_OF_MONTH),
                                    w
                                )
                                scheduledStartUtc = s
                                scheduledEndUtc = e
                                preferredSlot = TicketScheduling.buildPreferredSlotLabel(
                                    cal.get(Calendar.YEAR),
                                    cal.get(Calendar.MONTH),
                                    cal.get(Calendar.DAY_OF_MONTH),
                                    w.label
                                )
                            },
                            label = { Text(w.label, maxLines = 1) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }

                ScheduledVisitWindowPicker(
                    scheduledStartUtc = scheduledStartUtc,
                    scheduledEndUtc = scheduledEndUtc,
                    onWindowChanged = { newStart, newEnd ->
                        scheduledStartUtc = newStart
                        scheduledEndUtc = newEnd
                    },
                    dateButtonTestTag = "assign_tech_reach_date_button",
                    startTimeTestTag = "assign_tech_reach_time_button",
                    endTimeTestTag = "assign_tech_end_time_button"
                )

                SchedulingConflictWarningBanner(
                    conflicts = conflicts,
                    technicianName = selectedStaff?.name.orEmpty()
                )

                if (isReassign || isReschedule) {
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason for change (saved in history)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assign_change_reason_input")
                    )
                }

                if (ticket.formattedAssignedOnIst.isNotBlank()) {
                    Text(
                        text = "Currently Assigned On: ${ticket.formattedAssignedOnIst}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val staff = selectedStaff ?: return@Button
                    val displayWindow = TicketScheduling.formatScheduledWindowIst(scheduledStartUtc, scheduledEndUtc)
                    if (onConfirmWithSchedule != null) {
                        onConfirmWithSchedule(
                            staff,
                            displayWindow,
                            scheduledStartUtc,
                            scheduledEndUtc,
                            preferredSlot,
                            reason
                        )
                    } else {
                        onConfirm(staff, displayWindow)
                    }
                },
                enabled = selectedStaff != null && windowValid,
                colors = if (conflicts.isNotEmpty()) {
                    ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("confirm_assign_tech_button")
            ) {
                Text(if (conflicts.isNotEmpty()) "Assign Anyway" else "Assign & Notify")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}
