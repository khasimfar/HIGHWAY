package com.example.ui.modules

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.*
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSoundPlayer
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EmployeeRemindersScreen(
    profile: UserProfile,
    reminders: List<EmployeeReminderRecord>,
    dailyStatuses: List<EmployeeDailyStatus>,
    isBusy: Boolean,
    onToggleReminder: (ReminderType, Boolean) -> Unit,
    onTriggerPreview: (ReminderType) -> Unit,
    onSnoozeWakeUp: () -> Unit,
    onDismissWakeUp: () -> Unit,
    onSubmitOfficeCall: (response: String, notes: String) -> Unit,
    onStartLunch: () -> Unit,
    onEndLunch: () -> Unit,
    onMarkHomeArrival: (Boolean) -> Unit,
    onOpenAttendance: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val todayStatus = remember(dailyStatuses, profile.userId, todayKey) {
        dailyStatuses.firstOrNull { it.userId == profile.userId && it.dateKey == todayKey }
    }
    var officeNotes by remember { mutableStateOf("") }
    var ticketPushEnabled by remember {
        mutableStateOf(ReminderAlarmReceiver.isTicketPushEnabled(context))
    }
    var hasNotifPerm by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        if (granted) ReminderScheduler.scheduleAllEnabledReminders(context)
    }

    LaunchedEffect(hasNotifPerm) {
        if (hasNotifPerm) {
            ReminderScheduler.scheduleAllEnabledReminders(context)
        }
    }

    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.US) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SaffronContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = OnSaffronContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Push Alarm Notifications", fontWeight = FontWeight.Bold, color = OnSaffronContainer)
                            Text("Allow Android push notifications so the 8 AM alarm, 9 AM check-in, lunch, checkout & 9 PM home safety checks appear as system push alerts.", style = MaterialTheme.typography.bodySmall, color = OnSaffronContainer)
                        }
                        Button(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Allow") }
                    }
                }
            }
        }

        // Customer Ticket Push Notifications Toggle (ON by default)
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Customer Ticket Push Notifications",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Instant sound, vibration & heads-up alert whenever a customer raises a ticket.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusBadge(text = if (ticketPushEnabled) "ON" else "OFF")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Switch(
                                checked = ticketPushEnabled,
                                onCheckedChange = { enabled ->
                                    ticketPushEnabled = enabled
                                    ReminderAlarmReceiver.setTicketPushEnabled(context, enabled)
                                    if (enabled && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                modifier = Modifier.testTag("ticket_push_toggle_switch")
                            )
                            Text(
                                text = if (ticketPushEnabled) "Alerts Enabled" else "Alerts Paused",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                ticketPushEnabled = true
                                ReminderAlarmReceiver.setTicketPushEnabled(context, true)
                                ReminderAlarmReceiver.showPushAlertNotification(
                                    context = context,
                                    notifId = 6999,
                                    title = "New Customer Ticket: TEST-101",
                                    message = "Customer ticket push alert is ON with sound, vibration & banner.",
                                    route = "SERVICE_DESK",
                                    isTicketAlert = true
                                )
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("test_ticket_push_button")
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Test Alert")
                        }
                    }
                }
            }
        }

        // 8:00 AM Wake-up & 9:00 AM Check-in Quick Actions
        item {
            val isAlarmRinging by ReminderSoundPlayer.isAlarmPlaying.collectAsState()
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "08:00 AM — WAKE UP ALARM (30s once/day • No repeat)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Saffron
                            )
                            Text(ReminderType.WAKE_UP_8AM.message, color = IndianWhite, style = MaterialTheme.typography.bodyMedium)
                            if (isAlarmRinging) {
                                Text(
                                    "Alarm playing — stops automatically after 30 sec",
                                    color = Saffron,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        StatusBadge(text = if (isAlarmRinging) "RINGING (30s)" else (todayStatus?.wakeUpStatus ?: "PENDING"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDismissWakeUp,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("wakeup_dismiss_button")
                        ) { Text("Dismiss Alarm") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { onTriggerPreview(ReminderType.WAKE_UP_8AM) },
                            modifier = Modifier.weight(1f).testTag("test_alarm_sound_button")
                        ) {
                            Icon(Icons.Default.Alarm, contentDescription = null, tint = Saffron, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test 30s Alarm", color = Saffron)
                        }
                        TextButton(
                            onClick = {
                                ReminderAlarmReceiver.showReminderNotification(
                                    context = context,
                                    type = ReminderType.CHECK_IN_9AM,
                                    playPreviewSound = true
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("test_notification_sound_button")
                        ) {
                            Icon(Icons.Default.Notifications, contentDescription = null, tint = IndianWhite, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test Reminder Push", color = IndianWhite)
                        }
                        TextButton(
                            onClick = { ReminderSoundPlayer.stopAll() },
                            modifier = Modifier.testTag("stop_sound_button")
                        ) {
                            Text("Stop", color = IndianWhite)
                        }
                    }
                }
            }
        }

        // 9:00 AM Office Call Reminder
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("09:00 AM — Office Duty & Call Check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Are you coming to office today?", style = MaterialTheme.typography.bodyMedium)
                        }
                        StatusBadge(text = todayStatus?.officeCallResponse ?: "PENDING")
                    }
                    OutlinedTextField(
                        value = officeNotes,
                        onValueChange = { officeNotes = it },
                        label = { Text("Arrival / Route Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "COMING_TO_OFFICE" to "Coming",
                            "FIELD_DIRECT" to "Field Direct",
                            "ON_LEAVE" to "Leave"
                        ).forEach { (code, lbl) ->
                            OutlinedButton(
                                onClick = { onSubmitOfficeCall(code, officeNotes) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text(lbl, maxLines = 1) }
                        }
                    }
                    Button(
                        onClick = onOpenAttendance,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("reminder_open_checkin_button")
                    ) {
                        Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("9 AM Check-In")
                    }
                }
            }
        }

        // 1:00 PM Lunch Break Tracker
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("01:00 PM — Lunch Break Reminder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(ReminderType.LUNCH_1PM.message, style = MaterialTheme.typography.bodyMedium)
                    val startMs = todayStatus?.lunchStartMs ?: 0L
                    val endMs = todayStatus?.lunchEndMs ?: 0L
                    if (startMs > 0L) {
                        val info = if (endMs > 0L) {
                            "Lunch: ${timeFmt.format(Date(startMs))} – ${timeFmt.format(Date(endMs))} (${todayStatus?.lunchDurationMinutes ?: 0} mins)"
                        } else {
                            "Lunch started at ${timeFmt.format(Date(startMs))} (in progress)"
                        }
                        Text(info, style = MaterialTheme.typography.labelLarge, color = IndianGreen)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStartLunch,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("lunch_start_button")
                        ) { Text("Start Lunch") }
                        Button(
                            onClick = onEndLunch,
                            enabled = !isBusy && startMs > 0L && endMs == 0L,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("lunch_end_button")
                        ) { Text("End Lunch") }
                    }
                }
            }
        }

        // 7:00 PM Check-Out & 9:00 PM Home Arrival (Zero GPS!)
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("07:00 PM Check-Out & 09:00 PM Home Safety", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        StatusBadge(text = todayStatus?.homeArrivalStatus ?: "PENDING")
                    }
                    OutlinedButton(
                        onClick = onOpenAttendance,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.TwoWheeler, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open 7:00 PM Bike Odometer & GPS Check-Out")
                    }
                    HorizontalDivider()
                    Text("09:00 PM — Have you reached your home safely?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = stringResource(R.string.home_arrival_privacy_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = IndianGreen
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onMarkHomeArrival(true) },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("home_reached_yes_button")
                        ) { Text("YES, REACHED HOME") }
                        OutlinedButton(
                            onClick = { onMarkHomeArrival(false) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("home_reached_no_button")
                        ) { Text("NOT YET") }
                    }
                }
            }
        }

        item {
            Text("Recurring Daily Schedule (All 365 Days/Yr)", style = MaterialTheme.typography.titleLarge)
        }

        items(ReminderType.entries, key = { it.name }) { type ->
            val remote = reminders.firstOrNull { it.userId == profile.userId && it.reminderType == type.name }
            var enabled by remember(remote?.enabled) {
                mutableStateOf(remote?.enabled ?: ReminderScheduler.isReminderEnabled(context, type))
            }
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${type.timeLabel} • ${type.title}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Text(type.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (remote != null) {
                            Text("Last state: ${remote.lastAction}", style = MaterialTheme.typography.labelSmall, color = NavyBlue)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Switch(
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                onToggleReminder(type, it)
                            }
                        )
                        TextButton(onClick = { onTriggerPreview(type) }) {
                            Text("Test Alert")
                        }
                    }
                }
            }
        }
    }
}
