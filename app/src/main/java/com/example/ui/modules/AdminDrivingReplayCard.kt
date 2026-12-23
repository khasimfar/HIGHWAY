package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.example.data.SpeedAlertPolicy
import com.example.data.UserProfile
import com.example.location.DrivingRoutePoint
import com.example.location.openBatteryOptimizationSettings
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminBackgroundOverspeedCard(
    speedAlertPolicy: SpeedAlertPolicy,
    standaloneSpeedGuardEnabled: Boolean,
    onToggleStandaloneSpeedGuard: (Boolean) -> Unit,
    onSaveSpeedAlertPolicy: (SpeedAlertPolicy) -> Unit,
    onClearOverspeedLogs: (() -> Unit)? = null,
    overspeedLogCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var batteryFeedback by remember { mutableStateOf<String?>(null) }
    var confirmClearOverspeed by remember { mutableStateOf(false) }

    if (confirmClearOverspeed) {
        AlertDialog(
            onDismissRequest = { confirmClearOverspeed = false },
            title = { Text("Clear Overspeed Logs?") },
            text = { Text("Delete all overspeed alert logs and reset shift overspeed counters? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearOverspeed = false
                        onClearOverspeedLogs?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_clear_map_overspeed_button")
                ) { Text("Clear Logs") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClearOverspeed = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_background_overspeed_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = NavyBlue)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Admin Background Monitor & Overspeed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = "Keep monitoring active in background and alert on staff overspeed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Run App Totally in Background",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Keeps persistent foreground service running when app is minimized",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = standaloneSpeedGuardEnabled,
                    onCheckedChange = onToggleStandaloneSpeedGuard,
                    modifier = Modifier.testTag("admin_background_mode_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Staff Driving Overspeed Alerts",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Warn ${speedAlertPolicy.step1WarningKmh} • Alert ${speedAlertPolicy.step2AlertKmh} • Critical ${speedAlertPolicy.step3CriticalKmh} km/h",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (speedAlertPolicy.speedAlertsEnabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = speedAlertPolicy.speedAlertsEnabled,
                    onCheckedChange = { enabled ->
                        onSaveSpeedAlertPolicy(
                            speedAlertPolicy.copy(
                                speedAlertsEnabled = enabled,
                                odometerTrackingEnabled = if (enabled) true else speedAlertPolicy.odometerTrackingEnabled
                            )
                        )
                    },
                    modifier = Modifier.testTag("admin_overspeed_enable_switch")
                )
            }

            Text(
                text = "Quick Overspeed Limit Preset",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("City 30/50/70", Triple(30, 50, 70), "preset_city"),
                    Triple("Highway 40/60/80", Triple(40, 60, 80), "preset_highway"),
                    Triple("Express 50/70/90", Triple(50, 70, 90), "preset_express")
                ).forEach { (label, limits, tag) ->
                    val selected = speedAlertPolicy.step1WarningKmh == limits.first &&
                        speedAlertPolicy.step2AlertKmh == limits.second &&
                        speedAlertPolicy.step3CriticalKmh == limits.third
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onSaveSpeedAlertPolicy(
                                speedAlertPolicy.copy(
                                    speedAlertsEnabled = true,
                                    odometerTrackingEnabled = true,
                                    steppedAlertsEnabled = true,
                                    step1WarningKmh = limits.first,
                                    step2AlertKmh = limits.second,
                                    step3CriticalKmh = limits.third
                                )
                            )
                        },
                        label = { Text(label) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(tag)
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    val opened = openBatteryOptimizationSettings(context)
                    batteryFeedback = if (opened) {
                        "Set Highway Eye to 'Unrestricted' so background monitoring stays active."
                    } else {
                        "Unable to open Battery Optimization settings on this device."
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("open_battery_settings_button")
            ) {
                Icon(Icons.Default.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Battery Optimization Settings")
            }

            if (onClearOverspeedLogs != null) {
                OutlinedButton(
                    onClick = { confirmClearOverspeed = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("clear_map_overspeed_logs_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (overspeedLogCount > 0) "Clear Overspeed Logs ($overspeedLogCount)"
                        else "Clear Overspeed Logs"
                    )
                }
            }

            batteryFeedback?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AdminDrivingReplayCard(
    staffUsers: List<UserProfile>,
    selectedStaffUid: String,
    onSelectStaff: (String) -> Unit,
    availableDates: List<String>,
    selectedDateFilter: String?,
    onSelectDateFilter: (String?) -> Unit,
    routePoints: List<DrivingRoutePoint>,
    replayPointIndex: Int,
    onReplayIndexChange: (Int) -> Unit,
    isReplaying: Boolean,
    onToggleReplay: () -> Unit,
    onResetReplay: () -> Unit,
    replaySpeedMultiplier: Int,
    onCycleSpeedMultiplier: () -> Unit,
    overspeedThresholdKmh: Int,
    onClearRouteLogs: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var staffMenuExpanded by remember { mutableStateOf(false) }
    var confirmClearRoute by remember { mutableStateOf(false) }
    val selectedStaff = staffUsers.firstOrNull { it.userId == selectedStaffUid }
    val activePoint = if (replayPointIndex in routePoints.indices) routePoints[replayPointIndex] else routePoints.lastOrNull()
    val overspeedCount = remember(routePoints) { routePoints.count { it.isOverspeed } }
    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.US) }

    if (confirmClearRoute) {
        AlertDialog(
            onDismissRequest = { confirmClearRoute = false },
            title = { Text("Clear GPS Route Logs?") },
            text = {
                Text(
                    selectedStaff?.let { "Clear all locally recorded GPS driving points for ${it.name}?" }
                        ?: "Clear all locally recorded GPS driving route points?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearRoute = false
                        onClearRouteLogs?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_clear_route_logs_button")
                ) { Text("Clear Route Logs") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClearRoute = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_driving_replay_card")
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
                    Icon(Icons.Default.Route, contentDescription = null, tint = IndianGreen)
                    Column {
                        Text(
                            text = "Admin Driving Location Replay",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Text(
                            text = "${routePoints.size} points • $overspeedCount overspeed (>${overspeedThresholdKmh} km/h)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (overspeedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (overspeedCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "$overspeedCount OVER",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Staff selector dropdown
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { staffMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("replay_staff_selector_button")
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = selectedStaff?.let { "${it.name} (${it.employeeId.ifBlank { "EMP" }})" }
                            ?: if (staffUsers.isEmpty()) "No Staff Members Available" else "Select Staff to Replay",
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(
                    expanded = staffMenuExpanded,
                    onDismissRequest = { staffMenuExpanded = false }
                ) {
                    staffUsers.forEach { staff ->
                        DropdownMenuItem(
                            text = { Text("${staff.name} (${staff.employeeId.ifBlank { "EMP" }})") },
                            onClick = {
                                onSelectStaff(staff.userId)
                                staffMenuExpanded = false
                            }
                        )
                    }
                }
            }

            // Date filter chips
            if (availableDates.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedDateFilter == null,
                        onClick = { onSelectDateFilter(null) },
                        label = { Text("All Dates") },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("replay_date_all")
                    )
                    availableDates.take(7).forEach { dateKey ->
                        FilterChip(
                            selected = selectedDateFilter == dateKey,
                            onClick = { onSelectDateFilter(dateKey) },
                            label = { Text(dateKey) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("replay_date_$dateKey")
                        )
                    }
                }
            }

            if (routePoints.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = if (selectedStaffUid.isBlank()) {
                            "Choose a staff member above to replay their recorded GPS driving path and overspeed alerts."
                        } else {
                            "No GPS route points recorded yet for the selected staff/date."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Live telemetry readout
                activePoint?.let { pt ->
                    Surface(
                        color = if (pt.isOverspeed) MaterialTheme.colorScheme.errorContainer else NavyContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${if (pt.label.isNotBlank()) pt.label else "GPS Point"} • ${if (pt.timestampMs > 0L) timeFmt.format(Date(pt.timestampMs)) else "No time"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pt.isOverspeed) MaterialTheme.colorScheme.onErrorContainer else NavyBlue
                                )
                                Text(
                                    text = "${"%.1f".format(Locale.US, pt.speedKmh)} km/h",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pt.isOverspeed) MaterialTheme.colorScheme.error else IndianGreen
                                )
                            }
                            Text(
                                text = "GPS: ${"%.5f".format(Locale.US, pt.lat)}, ${"%.5f".format(Locale.US, pt.lng)} • Trip: ${"%.2f".format(Locale.US, pt.distanceKm)} km • Step ${replayPointIndex.coerceIn(0, routePoints.lastIndex) + 1}/${routePoints.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (pt.isOverspeed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Timeline slider
                if (routePoints.size > 1) {
                    Slider(
                        value = replayPointIndex.coerceIn(0, routePoints.lastIndex).toFloat(),
                        onValueChange = { onReplayIndexChange(it.toInt().coerceIn(0, routePoints.lastIndex)) },
                        valueRange = 0f..routePoints.lastIndex.toFloat(),
                        steps = (routePoints.size - 2).coerceAtLeast(0),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("replay_slider")
                    )
                }

                // Playback controls (two clean rows so buttons never squeeze on narrow phones)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onToggleReplay,
                        enabled = routePoints.size >= 2,
                        colors = ButtonDefaults.buttonColors(containerColor = if (isReplaying) Saffron else IndianGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("replay_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isReplaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isReplaying) "Pause Replay" else "Replay Driving Route")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (replayPointIndex > 0) onReplayIndexChange(replayPointIndex - 1)
                            },
                            enabled = replayPointIndex > 0,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("replay_prev_button")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous point")
                        }
                        OutlinedButton(
                            onClick = {
                                if (replayPointIndex < routePoints.lastIndex) onReplayIndexChange(replayPointIndex + 1)
                            },
                            enabled = replayPointIndex < routePoints.lastIndex,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("replay_next_button")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next point")
                        }
                        OutlinedButton(
                            onClick = onCycleSpeedMultiplier,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("replay_speed_button")
                        ) {
                            Text("${replaySpeedMultiplier}x", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onResetReplay,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("replay_reset_button")
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = "Reset replay")
                        }
                    }
                }
            }

            if (onClearRouteLogs != null && selectedStaffUid.isNotBlank()) {
                OutlinedButton(
                    onClick = { confirmClearRoute = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("clear_route_logs_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear GPS Route Logs")
                }
            }
        }
    }
}
