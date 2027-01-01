package com.example.ui.modules

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.data.*
import com.example.location.LiveDutyTelemetryUi
import com.example.location.OVERSPEED_THRESHOLD_KMH
import com.example.location.OdometerForegroundService
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class CalendarDayStatus(val label: String) {
    PRESENT("Present"),
    HALF_DAY("Half Day"),
    LEAVE("Leave"),
    ABSENT("Absent"),
    UPCOMING("Upcoming")
}

data class CalendarMonthSummary(
    val presentCount: Int = 0,
    val absentCount: Int = 0,
    val halfDayCount: Int = 0,
    val leaveCount: Int = 0,
    val totalGpsKm: Double = 0.0,
    val workingDaysInMonth: Int = 30,
    val workingDaysInYear: Int = 365
)

fun workingDaysInYear(year: Int): Int =
    Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.DAY_OF_YEAR, 1)
    }.getActualMaximum(Calendar.DAY_OF_YEAR)

fun workingDaysInMonth(year: Int, monthZeroBased: Int): Int =
    Calendar.getInstance().apply {
        set(year, monthZeroBased, 1)
    }.getActualMaximum(Calendar.DAY_OF_MONTH)

fun workingDaysForMonthKey(monthKey: String): Pair<Int, Int> {
    val parts = monthKey.trim().split("-")
    val cal = Calendar.getInstance()
    val year = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
    val monthZero = ((parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1).coerceIn(0, 11)
    return workingDaysInMonth(year, monthZero) to workingDaysInYear(year)
}

fun buildMonthlyCalendarDayStatusMap(
    monthRecords: List<AttendanceRecord>,
    approvedLeaves: List<LeaveRequest>,
    year: Int,
    monthZeroBased: Int,
    daysInMonth: Int,
    todayKey: String,
    currentHourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
): Map<String, Pair<CalendarDayStatus, String>> {
    val map = mutableMapOf<String, Pair<CalendarDayStatus, String>>()
    for (day in 1..daysInMonth) {
        val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, day)
        val dayRecords = monthRecords.filter { it.dateKey == dateKey && !it.mockLocationFlagged }
        val adminOverride = dayRecords
            .filter { it.geofenceStatus == "ADMIN_MARKED" }
            .maxByOrNull { maxOf(it.approvedAtMs, (it.updatedAt?.seconds ?: 0L) * 1000L, it.checkInTimeMs) }
        val hasOnTimePresent = dayRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && !StaffSalaryDefaults.isLateAfterCutoff(it)
        }
        val hasLateCheckIn = dayRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && StaffSalaryDefaults.isLateAfterCutoff(it)
        }
        val hasHalf = dayRecords.any { it.status == "HALF_DAY" }
        val hasMarkedAbsent = dayRecords.any { it.status == "ABSENT" }
        val hasLeave = approvedLeaves.any { dateKey >= it.startDate && dateKey <= it.endDate }

        // All 365 days in a year (366 in leap years) are active working days including Sundays.
        // Staff who do not check in before 13:00 (1:00 PM) are marked ABSENT unless overridden by Admin.
        val status = when {
            adminOverride != null -> when (adminOverride.status) {
                "ABSENT" -> CalendarDayStatus.ABSENT
                "HALF_DAY" -> CalendarDayStatus.HALF_DAY
                "CHECKED_IN", "CHECKED_OUT" -> CalendarDayStatus.PRESENT
                else -> CalendarDayStatus.ABSENT
            }
            hasOnTimePresent -> CalendarDayStatus.PRESENT
            hasHalf -> CalendarDayStatus.HALF_DAY
            hasLeave -> CalendarDayStatus.LEAVE
            hasMarkedAbsent || hasLateCheckIn -> CalendarDayStatus.ABSENT
            dateKey > todayKey -> CalendarDayStatus.UPCOMING
            dateKey < todayKey -> CalendarDayStatus.ABSENT
            currentHourOfDay >= StaffSalaryDefaults.CHECK_IN_CUTOFF_HOUR -> CalendarDayStatus.ABSENT
            else -> CalendarDayStatus.UPCOMING // Today before 13:00 cutoff
        }
        val badge = when {
            adminOverride != null -> when (status) {
                CalendarDayStatus.PRESENT -> "P"
                CalendarDayStatus.HALF_DAY -> "H"
                CalendarDayStatus.ABSENT -> "A"
                else -> ""
            }
            dayRecords.isNotEmpty() -> if (status == CalendarDayStatus.ABSENT && hasLateCheckIn) "L13" else "${dayRecords.size}"
            status == CalendarDayStatus.LEAVE -> "L"
            status == CalendarDayStatus.ABSENT -> "A"
            else -> ""
        }
        map[dateKey] = status to badge
    }
    return map
}

@Composable
fun ActiveGpsOdometerCard(
    activeShift: AttendanceRecord?,
    liveTelemetry: LiveDutyTelemetryUi,
    onRequestLocationPermission: () -> Unit,
    nowMs: Long = System.currentTimeMillis(),
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    showBackgroundGuardToggle: Boolean = false,
    standaloneSpeedGuardEnabled: Boolean = false,
    onToggleStandaloneSpeedGuard: (Boolean) -> Unit = {},
    onChangeTravelMode: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val bgLocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val standaloneActive = activeShift == null &&
        (liveTelemetry.isBackgroundServiceActive || liveTelemetry.isStandaloneSpeedGuardActive)
    val startOdo = activeShift?.startOdometerKm ?: 0L
    val liveTripKm = when {
        activeShift != null && liveTelemetry.hasGpsFix ->
            maxOf(activeShift.gpsDistanceKm, liveTelemetry.gpsTripDistanceKm)
        activeShift != null -> activeShift.gpsDistanceKm
        standaloneActive -> liveTelemetry.gpsTripDistanceKm
        else -> 0.0
    }
    val totalOdoKm = startOdo.toDouble() + liveTripKm
    val currentSpeed = if ((activeShift != null || standaloneActive) && (liveTelemetry.hasGpsFix || standaloneActive)) {
        liveTelemetry.currentSpeedKmh
    } else {
        activeShift?.lastSpeedKmh ?: 0.0
    }
    val maxSpeed = maxOf(activeShift?.maxSpeedKmh ?: 0.0, liveTelemetry.maxSpeedKmh)
    val activeTravelMode = TravelMode.fromRaw(activeShift?.travelMode)
    val policyEnabledForEmp = activeShift?.let { speedAlertPolicy.isAlertEnabledFor(it.userId) } ?: speedAlertPolicy.speedAlertsEnabled
    val modeLimitInt = when (activeTravelMode) {
        TravelMode.BIKE -> speedAlertPolicy.step2AlertKmh
        TravelMode.CAR -> activeTravelMode.speedLimitKmh ?: 80
        TravelMode.BUS, TravelMode.TRAIN -> null
    }
    val activeLimit = modeLimitInt?.toDouble() ?: Double.MAX_VALUE
    val overspeedActive = policyEnabledForEmp && modeLimitInt != null && (currentSpeed > activeLimit || liveTelemetry.isOverspeed)
    val overspeedAlerts = maxOf(activeShift?.overspeedCount ?: 0, liveTelemetry.overspeedAlertCount)

    val gpsDisabledAlert = (activeShift != null || standaloneActive) && !liveTelemetry.isGpsEnabled

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (overspeedActive || gpsDisabledAlert) StatusRedContainer else NavyBlue
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_gps_odometer_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = when {
                            gpsDisabledAlert -> Icons.Default.GpsOff
                            overspeedActive -> Icons.Default.Warning
                            else -> Icons.Default.Speed
                        },
                        contentDescription = "Active GPS Odometer Meter",
                        tint = if (overspeedActive || gpsDisabledAlert) StatusRed else Saffron
                    )
                    Column {
                        Text(
                            text = "ACTIVE GPS ODOMETER METER",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (overspeedActive || gpsDisabledAlert) StatusRed else Saffron
                        )
                        Text(
                            text = when {
                                gpsDisabledAlert -> "GPS DISABLED — Admin Notified! Re-enable location immediately"
                                !speedAlertPolicy.odometerTrackingEnabled -> "GPS Odometer paused by Admin"
                                overspeedActive -> liveTelemetry.statusNote
                                liveTelemetry.isMockDetected -> "Mock GPS blocked"
                                activeShift == null && liveTelemetry.isBackgroundServiceActive ->
                                    "Background >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard Active (Runs even in background)"
                                activeShift == null && standaloneSpeedGuardEnabled && !liveTelemetry.hasLocationPermission ->
                                    "Grant location permission to start Background >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard"
                                activeShift == null -> "Standby — Check in or enable BG >${speedAlertPolicy.step2AlertKmh} km/h Guard"
                                !policyEnabledForEmp -> if (liveTelemetry.isBackgroundServiceActive) {
                                    "Background GPS Odometer Active (Home screen supported)"
                                } else {
                                    "Live GPS Odometer Active (Speed Alerts Disabled by Admin)"
                                }
                                speedAlertPolicy.steppedAlertsEnabled ->
                                    (if (liveTelemetry.isBackgroundServiceActive) "BG GPS Active • " else "") +
                                        "Stepped Alerts: ${speedAlertPolicy.step1WarningKmh}/${speedAlertPolicy.step2AlertKmh}/${speedAlertPolicy.step3CriticalKmh} km/h"
                                liveTelemetry.hasGpsFix -> if (liveTelemetry.isBackgroundServiceActive) {
                                    "Background GPS Odometer Active (Runs on Home screen)"
                                } else {
                                    "Live GPS Odometer Active"
                                }
                                liveTelemetry.isBackgroundServiceActive -> "Background GPS Service Active — acquiring fix..."
                                else -> "Acquiring real GPS satellite fix..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (overspeedActive || gpsDisabledAlert) StatusRed else IndianWhite.copy(alpha = 0.85f)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusBadge(
                        text = when {
                            gpsDisabledAlert -> "GPS OFF"
                            overspeedActive -> "OVERSPEED"
                            !speedAlertPolicy.odometerTrackingEnabled -> "PAUSED"
                            activeShift != null && liveTelemetry.isBackgroundServiceActive -> "BG GPS LIVE"
                            activeShift == null && liveTelemetry.isBackgroundServiceActive -> "BG >${speedAlertPolicy.step2AlertKmh} GUARD"
                            activeShift != null && liveTelemetry.hasLocationPermission -> "LIVE GPS"
                            activeShift != null -> "NO PERM"
                            else -> "STANDBY"
                        }
                    )
                    if (activeShift != null) {
                        StatusBadge(
                            text = when (activeShift.approvalStatus) {
                                "APPROVED" -> if (activeShift.approvedBy == "AUTO_OFFICE_GEOFENCE") "OFFICE APPROVED" else "ADMIN APPROVED"
                                "REJECTED" -> "REJECTED"
                                else -> "SITE PENDING APPROVAL"
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OdometerReadoutTile(
                    label = "Live Speed",
                    value = "${"%.1f".format(Locale.US, currentSpeed)} km/h",
                    sub = when {
                        modeLimitInt == null -> "${activeTravelMode.label}: No Limit"
                        !policyEnabledForEmp -> "Alerts OFF"
                        activeTravelMode == TravelMode.CAR -> "Car Max $modeLimitInt km/h"
                        speedAlertPolicy.steppedAlertsEnabled -> "Bike ${speedAlertPolicy.step1WarningKmh}/${speedAlertPolicy.step2AlertKmh}/${speedAlertPolicy.step3CriticalKmh} km/h"
                        else -> "Limit $modeLimitInt km/h"
                    },
                    highlightAlert = overspeedActive,
                    modifier = Modifier.weight(1f)
                )
                OdometerReadoutTile(
                    label = "GPS Trip",
                    value = "+${"%.2f".format(Locale.US, liveTripKm)} km",
                    sub = "Start $startOdo km",
                    highlightAlert = false,
                    modifier = Modifier.weight(1f)
                )
                OdometerReadoutTile(
                    label = "Odometer",
                    value = "${"%.1f".format(Locale.US, totalOdoKm)} km",
                    sub = "Max ${"%.0f".format(Locale.US, maxSpeed)} km/h",
                    highlightAlert = modeLimitInt != null && maxSpeed > activeLimit && policyEnabledForEmp,
                    modifier = Modifier.weight(1f)
                )
            }

            if (activeShift != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Travel Mode: ${activeTravelMode.label} (${activeTravelMode.limitLabel})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (overspeedActive) StatusRed else Saffron
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TravelMode.entries.forEach { mode ->
                            FilterChip(
                                selected = activeTravelMode == mode,
                                onClick = { onChangeTravelMode(mode.value) },
                                label = {
                                    Text(
                                        text = if (mode.speedLimitKmh != null) "${mode.label} (${mode.speedLimitKmh})" else "${mode.label} (No Limit)",
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("active_travel_mode_chip_${mode.value.lowercase(Locale.US)}")
                            )
                        }
                    }
                }
            }

            if (activeShift != null) {
                if (activeShift.checkInTimeMs > 0L) {
                    val elapsedMs = (nowMs - activeShift.checkInTimeMs).coerceAtLeast(0L)
                    val targetOutMs = nextDailyAutoCheckoutTimeMs(activeShift.checkInTimeMs)
                    val totalShiftSpanMs = (targetOutMs - activeShift.checkInTimeMs).coerceAtLeast(1L)
                    val progress = (elapsedMs.toFloat() / totalShiftSpanMs.toFloat()).coerceIn(0f, 1f)
                    val shiftCompleted = nowMs >= targetOutMs
                    val outTargetFmt = remember {
                        SimpleDateFormat("hh:mm a", Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                        }
                    }
                    val targetOutTime = outTargetFmt.format(Date(targetOutMs))
                    val remainingOrOver = if (shiftCompleted) {
                        "9:00 PM Reached — Auto Check-Out Due"
                    } else {
                        "Auto Out in ${formatShiftDuration(targetOutMs - nowMs)} • $targetOutTime"
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = IndianWhite.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth().testTag("active_shift_10h_progress")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Shift: ${formatShiftDuration(elapsedMs)} (Auto Out 9 PM)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (overspeedActive) StatusRed else IndianWhite
                                )
                                Text(
                                    text = remainingOrOver,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (shiftCompleted) IndianGreen else Saffron
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                color = if (shiftCompleted) IndianGreen else Saffron,
                                trackColor = IndianWhite.copy(alpha = 0.22f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val latShow = if (liveTelemetry.hasGpsFix) liveTelemetry.liveLatitude else activeShift.liveLatitude
                    val lngShow = if (liveTelemetry.hasGpsFix) liveTelemetry.liveLongitude else activeShift.liveLongitude
                    Text(
                        text = if (latShow != 0.0 || lngShow != 0.0) {
                            "GPS: ${"%.5f".format(Locale.US, latShow)}, ${"%.5f".format(Locale.US, lngShow)} • Alerts: $overspeedAlerts"
                        } else {
                            "Alerts (>60 km/h): $overspeedAlerts"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (overspeedActive) StatusRed else IndianWhite.copy(alpha = 0.82f)
                    )
                }
            }

            if (showBackgroundGuardToggle && activeShift == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndianWhite.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Run >${speedAlertPolicy.step2AlertKmh} km/h Guard in Background",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = IndianWhite
                            )
                            Text(
                                text = if (standaloneSpeedGuardEnabled) {
                                    "Alerts you & Admin automatically above ${speedAlertPolicy.step2AlertKmh} km/h"
                                } else {
                                    "Enable continuous >${speedAlertPolicy.step2AlertKmh} km/h background monitoring"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = IndianWhite.copy(alpha = 0.78f)
                            )
                        }
                        Switch(
                            checked = standaloneSpeedGuardEnabled,
                            onCheckedChange = onToggleStandaloneSpeedGuard,
                            modifier = Modifier.testTag("bg_speed_guard_switch")
                        )
                    }
                }
            }

            if (!liveTelemetry.hasLocationPermission) {
                Button(
                    onClick = onRequestLocationPermission,
                    colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("grant_gps_odometer_permission_button")
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Grant GPS Permission for Live Odometer", fontWeight = FontWeight.Bold)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !liveTelemetry.hasBackgroundLocationPermission &&
                (activeShift != null || standaloneSpeedGuardEnabled)
            ) {
                FilledTonalButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            bgLocLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("grant_bg_location_all_time_button")
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Allow Background Location (All the Time)")
                }
            }
        }
    }
}

@Composable
private fun OdometerReadoutTile(
    label: String,
    value: String,
    sub: String,
    highlightAlert: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlightAlert) StatusRed else IndianWhite.copy(alpha = 0.12f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = IndianWhite.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = IndianWhite,
                maxLines = 1
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlightAlert) IndianWhite else Saffron,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EmployeeAttendanceCalendarCard(
    isAdmin: Boolean,
    currentUser: UserProfile,
    staffUsers: List<UserProfile>,
    records: List<AttendanceRecord>,
    leaves: List<LeaveRequest>,
    selectedDateKey: String?,
    onSelectDateKey: (String?) -> Unit,
    selectedEmployeeUid: String?,
    onSelectEmployeeUid: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var monthOffset by remember { mutableIntStateOf(0) }
    var staffMenuExpanded by remember { mutableStateOf(false) }

    val monthCal = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MONTH, monthOffset)
        }
    }
    val year = monthCal.get(Calendar.YEAR)
    val month = monthCal.get(Calendar.MONTH)
    val monthTitle = remember(year, month) {
        SimpleDateFormat("MMMM yyyy", Locale.US).format(monthCal.time)
    }
    val monthKeyPrefix = remember(year, month) {
        String.format(Locale.US, "%04d-%02d-", year, month + 1)
    }
    val firstDayOfWeek = remember(year, month) {
        monthCal.get(Calendar.DAY_OF_WEEK) // 1=Sun .. 7=Sat
    }
    val daysInMonth = remember(year, month) {
        workingDaysInMonth(year, month)
    }
    val daysInYear = remember(year) {
        workingDaysInYear(year)
    }
    val todayKey = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    val effectiveStaffUid = if (isAdmin) selectedEmployeeUid else currentUser.userId
    val selectedStaffLabel = remember(isAdmin, effectiveStaffUid, staffUsers, currentUser) {
        when {
            !isAdmin -> currentUser.name.ifBlank { "My Attendance" }
            effectiveStaffUid.isNullOrBlank() -> "All Staff (Daily Summary)"
            else -> staffUsers.firstOrNull { it.userId == effectiveStaffUid }
                ?.let { "${it.name} (${it.employeeId})" } ?: "Selected Employee"
        }
    }

    val monthRecords = remember(records, effectiveStaffUid, monthKeyPrefix) {
        records.filter { rec ->
            rec.dateKey.startsWith(monthKeyPrefix) &&
                (effectiveStaffUid.isNullOrBlank() || rec.userId == effectiveStaffUid)
        }
    }
    val approvedLeaves = remember(leaves, effectiveStaffUid) {
        leaves.filter { lv ->
            lv.status == "APPROVED" &&
                (effectiveStaffUid.isNullOrBlank() || lv.userId == effectiveStaffUid)
        }
    }

    val dayStatusMap = remember(monthRecords, approvedLeaves, year, month, daysInMonth, todayKey) {
        buildMonthlyCalendarDayStatusMap(
            monthRecords = monthRecords,
            approvedLeaves = approvedLeaves,
            year = year,
            monthZeroBased = month,
            daysInMonth = daysInMonth,
            todayKey = todayKey
        )
    }

    val summary = remember(dayStatusMap, monthRecords, daysInMonth, daysInYear) {
        CalendarMonthSummary(
            presentCount = dayStatusMap.values.count { it.first == CalendarDayStatus.PRESENT },
            absentCount = dayStatusMap.values.count { it.first == CalendarDayStatus.ABSENT },
            halfDayCount = dayStatusMap.values.count { it.first == CalendarDayStatus.HALF_DAY },
            leaveCount = dayStatusMap.values.count { it.first == CalendarDayStatus.LEAVE },
            totalGpsKm = monthRecords.sumOf { it.gpsDistanceKm.coerceAtLeast(0.0) },
            workingDaysInMonth = daysInMonth,
            workingDaysInYear = daysInYear
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("attendance_calendar_card")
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
                        text = "Employee Attendance Calendar",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = "All $daysInYear days working (incl. Sundays) • Tap a day for GPS logs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = IndianGreenContainer,
                        modifier = Modifier.testTag("calendar_365_working_badge")
                    ) {
                        Text(
                            text = "$daysInYear WORKING DAYS/YR",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OnIndianGreenContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (!selectedDateKey.isNullOrBlank()) {
                        TextButton(onClick = { onSelectDateKey(null) }) {
                            Text("Show All")
                        }
                    }
                }
            }

            if (isAdmin) {
                Box {
                    OutlinedButton(
                        onClick = { staffMenuExpanded = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("calendar_staff_filter_button")
                    ) {
                        Icon(Icons.Default.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(selectedStaffLabel, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = staffMenuExpanded,
                        onDismissRequest = { staffMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Staff (Daily Summary)") },
                            onClick = {
                                onSelectEmployeeUid(null)
                                staffMenuExpanded = false
                            }
                        )
                        staffUsers.forEach { emp ->
                            DropdownMenuItem(
                                text = { Text("${emp.name} (${emp.employeeId})") },
                                onClick = {
                                    onSelectEmployeeUid(emp.userId)
                                    staffMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            // Month switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { monthOffset -= 1 },
                    modifier = Modifier.testTag("calendar_prev_month_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                IconButton(
                    onClick = { if (isAdmin || monthOffset < 0) monthOffset += 1 },
                    enabled = isAdmin || monthOffset < 0,
                    modifier = Modifier.testTag("calendar_next_month_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }

            // Monthly KPI summary strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CalendarKpiChip("Present", summary.presentCount.toString(), IndianGreenContainer, OnIndianGreenContainer)
                CalendarKpiChip("Absent", summary.absentCount.toString(), StatusRedContainer, StatusRed)
                CalendarKpiChip("Half-Day", summary.halfDayCount.toString(), SaffronContainer, OnSaffronContainer)
                CalendarKpiChip("Leave", summary.leaveCount.toString(), NavyContainer, OnNavyContainer)
                CalendarKpiChip("Work Days", "${summary.workingDaysInMonth}/${summary.workingDaysInYear}", IndianGreenContainer, OnIndianGreenContainer)
                CalendarKpiChip("GPS km", "${"%.1f".format(Locale.US, summary.totalGpsKm)}", SurfaceVariantLight, NavyBlue)
            }

            // Weekday headers (all 7 days including Sunday are active working days)
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEach { dayName ->
                    Text(
                        text = dayName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Calendar grid
            val leadingBlanks = (firstDayOfWeek - Calendar.SUNDAY).coerceIn(0, 6)
            val totalCells = leadingBlanks + daysInMonth
            val rows = (totalCells + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in 0 until rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (c in 0 until 7) {
                            val cellIndex = r * 7 + c
                            val dayNum = cellIndex - leadingBlanks + 1
                            if (dayNum < 1 || dayNum > daysInMonth) {
                                Spacer(modifier = Modifier.weight(1f).height(46.dp))
                            } else {
                                val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayNum)
                                val (status, badge) = dayStatusMap[dateKey] ?: (CalendarDayStatus.UPCOMING to "")
                                val isSelected = selectedDateKey == dateKey
                                val isToday = dateKey == todayKey
                                val (bgColor, fgColor) = when (status) {
                                    CalendarDayStatus.PRESENT -> IndianGreenContainer to OnIndianGreenContainer
                                    CalendarDayStatus.HALF_DAY -> SaffronContainer to OnSaffronContainer
                                    CalendarDayStatus.LEAVE -> NavyContainer to OnNavyContainer
                                    CalendarDayStatus.ABSENT -> StatusRedContainer to StatusRed
                                    CalendarDayStatus.UPCOMING -> SurfaceVariantLight to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bgColor)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(2.dp, NavyBlue, RoundedCornerShape(10.dp))
                                            } else if (isToday) {
                                                Modifier.border(1.5.dp, Saffron, RoundedCornerShape(10.dp))
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable {
                                            onSelectDateKey(if (isSelected) null else dateKey)
                                        }
                                        .testTag("calendar_day_$dateKey"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.SemiBold,
                                            color = fgColor
                                        )
                                        if (badge.isNotBlank()) {
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = fgColor,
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
                LegendDot("Present", IndianGreen)
                LegendDot("Absent", StatusRed)
                LegendDot("Half-Day", Saffron)
                LegendDot("Leave", NavyBlue)
            }
        }
    }
}

@Composable
private fun CalendarKpiChip(label: String, value: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(10.dp), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = fg)
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AdminGpsDisabledAlertsCard(
    gpsDisabledAlerts: List<CustomerNotification>,
    onMarkAlertRead: (String) -> Unit,
    onTrackEmployeeLocation: (String) -> Unit = {},
    onClearLogs: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (gpsDisabledAlerts.isEmpty()) return
    val unreadCount = gpsDisabledAlerts.count { !it.read }
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear GPS Disabled Logs?") },
            text = { Text("Delete all ${gpsDisabledAlerts.size} GPS disabled alert log(s)? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        onClearLogs?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_clear_gps_logs_button")
                ) { Text("Clear Logs") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClear = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StatusRedContainer),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_gps_disabled_alerts_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Icon(Icons.Default.GpsOff, contentDescription = null, tint = StatusRed)
                    Text(
                        text = "GPS Disabled During Shift Alerts",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StatusRed
                    )
                }
                StatusBadge(text = if (unreadCount > 0) "$unreadCount NEW" else "${gpsDisabledAlerts.size} LOGS")
            }

            if (onClearLogs != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("clear_gps_disabled_logs_button")
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = "Clear GPS disabled logs",
                            tint = StatusRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear Logs", color = StatusRed, fontWeight = FontWeight.Bold)
                    }
                }
            }

            gpsDisabledAlerts.take(5).forEach { alert ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = IndianWhite,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(enabled = alert.createdBy.isNotBlank()) {
                                    onTrackEmployeeLocation(alert.createdBy)
                                }
                                .testTag("gps_alert_track_${alert.id}"),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = alert.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = StatusRed
                            )
                            Text(
                                text = alert.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextBlack
                            )
                        }
                        if (!alert.read) {
                            TextButton(
                                onClick = { onMarkAlertRead(alert.id) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Ack")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminOverspeedAlertsCard(
    speedAlerts: List<CustomerNotification>,
    overspeedShifts: List<AttendanceRecord>,
    onMarkAlertRead: (String) -> Unit,
    onTrackEmployeeLocation: (String) -> Unit = {},
    onClearLogs: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (speedAlerts.isEmpty() && overspeedShifts.isEmpty()) return
    val unreadCount = speedAlerts.count { !it.read }
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Overspeed Logs?") },
            text = { Text("Delete ${speedAlerts.size} overspeed alert(s) and reset overspeed counters on ${overspeedShifts.size} shift(s)? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        onClearLogs?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_clear_overspeed_logs_button")
                ) { Text("Clear Logs") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClear = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StatusRedContainer),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_overspeed_alerts_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Icon(Icons.Default.Speed, contentDescription = null, tint = StatusRed)
                    Text(
                        text = "Overspeed Alerts (> 60 km/h)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StatusRed
                    )
                }
                StatusBadge(text = if (unreadCount > 0) "$unreadCount NEW" else "${speedAlerts.size + overspeedShifts.size} LOGS")
            }

            if (onClearLogs != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("clear_overspeed_logs_button")
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = "Clear overspeed logs",
                            tint = StatusRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear Logs", color = StatusRed, fontWeight = FontWeight.Bold)
                    }
                }
            }

            speedAlerts.take(5).forEach { alert ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = IndianWhite,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = alert.createdBy.isNotBlank()) {
                                    onTrackEmployeeLocation(alert.createdBy)
                                },
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = alert.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = StatusRed
                            )
                            Text(
                                text = alert.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextBlack
                            )
                        }
                        if (!alert.read) {
                            TextButton(
                                onClick = { onMarkAlertRead(alert.id) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Ack")
                            }
                        }
                    }
                }
            }

            if (speedAlerts.isEmpty()) {
                overspeedShifts.take(3).forEach { rec ->
                    Text(
                        text = "• ${rec.employeeName} (${rec.dateKey}): Max ${"%.1f".format(Locale.US, rec.maxSpeedKmh)} km/h • ${rec.overspeedCount} alerts • ${"%.2f".format(Locale.US, rec.gpsDistanceKm)} km GPS",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusRed,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onTrackEmployeeLocation(rec.userId) }
                    )
                }
            }
        }
    }
}

@Composable
fun AdminLiveFleetOdometerCard(
    records: List<AttendanceRecord>,
    staffUsers: List<UserProfile>,
    nowMs: Long,
    selectedStaffUid: String?,
    onSelectStaff: (String?) -> Unit,
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    onSaveSpeedAlertPolicy: (SpeedAlertPolicy) -> Unit = {},
    onToggleStaffSpeedAlert: (String, Boolean) -> Unit = { _, _ -> },
    onApproveAttendance: (String, String) -> Unit = { _, _ -> },
    onTrackEmployeeLocation: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showPolicyControls by remember { mutableStateOf(false) }
    var draftOdoEnabled by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.odometerTrackingEnabled) }
    var draftSpeedEnabled by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.speedAlertsEnabled) }
    var draftSteppedEnabled by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.steppedAlertsEnabled) }
    var draftStep1 by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.step1WarningKmh.toString()) }
    var draftStep2 by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.step2AlertKmh.toString()) }
    var draftStep3 by remember(speedAlertPolicy) { mutableStateOf(speedAlertPolicy.step3CriticalKmh.toString()) }

    val activeFleet = remember(records) {
        records
            .filter { it.status == "CHECKED_IN" }
            .sortedWith(
                compareByDescending<AttendanceRecord> { it.lastSpeedKmh > speedAlertPolicy.step2AlertKmh }
                    .thenByDescending { it.lastSpeedKmh }
                    .thenByDescending { it.lastTelemetryAtMs }
            )
    }
    val todayKey = remember(nowMs) { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs)) }
    val completedToday = remember(records, todayKey) {
        records
            .filter { it.status == "CHECKED_OUT" && it.dateKey == todayKey }
            .sortedByDescending { it.checkOutTimeMs }
    }
    val maxLiveSpeed = activeFleet.maxOfOrNull { it.lastSpeedKmh } ?: 0.0
    val hasLiveOverspeed = speedAlertPolicy.speedAlertsEnabled && maxLiveSpeed > speedAlertPolicy.step2AlertKmh

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (hasLiveOverspeed) StatusRedContainer else MaterialTheme.colorScheme.surface
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_live_fleet_odometer_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (hasLiveOverspeed) Icons.Default.Warning else Icons.Default.Speed,
                        contentDescription = "Live Employee Odometer and Speed",
                        tint = if (hasLiveOverspeed) StatusRed else NavyBlue
                    )
                    Column {
                        Text(
                            text = "LIVE EMPLOYEE ODOMETER & SPEED",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (hasLiveOverspeed) StatusRed else NavyBlue
                        )
                        Text(
                            text = "${activeFleet.size} on active 10h shift • ${staffUsers.size} total staff",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusBadge(text = if (activeFleet.isNotEmpty()) "${activeFleet.size} LIVE" else "IDLE")
            }

            // Admin-only Odometer & Stepped Speed Alert Controls Bar
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = NavyContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_only_speed_policy_panel")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Admin Speed & Odometer Alert Control",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = OnNavyContainer
                            )
                            Text(
                                text = when {
                                    !speedAlertPolicy.odometerTrackingEnabled -> "Odometer Tracking: DISABLED by Admin"
                                    !speedAlertPolicy.speedAlertsEnabled -> "Odometer ON • Speed Alerts: DISABLED by Admin"
                                    speedAlertPolicy.steppedAlertsEnabled ->
                                        "Stepped Alerts ON: ${speedAlertPolicy.step1WarningKmh} / ${speedAlertPolicy.step2AlertKmh} / ${speedAlertPolicy.step3CriticalKmh} km/h"
                                    else -> "Single Speed Alert ON: > ${speedAlertPolicy.step2AlertKmh} km/h"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = OnNavyContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(
                            onClick = { showPolicyControls = !showPolicyControls },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_toggle_speed_controls_button")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (showPolicyControls) "Hide" else "Configure")
                        }
                    }

                    if (showPolicyControls) {
                        HorizontalDivider(color = NavyBlue.copy(alpha = 0.15f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Live Employee GPS Odometer", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("Track live distance & speed for checked-in staff", style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = draftOdoEnabled,
                                onCheckedChange = { enabled ->
                                    draftOdoEnabled = enabled
                                    onSaveSpeedAlertPolicy(
                                        speedAlertPolicy.copy(
                                            odometerTrackingEnabled = enabled,
                                            speedAlertsEnabled = if (!enabled) false else draftSpeedEnabled
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("admin_switch_odometer_tracking")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Employee Speed Alerts", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("Admin receives overspeed notifications", style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = draftSpeedEnabled,
                                onCheckedChange = { enabled ->
                                    draftSpeedEnabled = enabled
                                    onSaveSpeedAlertPolicy(
                                        speedAlertPolicy.copy(
                                            odometerTrackingEnabled = draftOdoEnabled,
                                            speedAlertsEnabled = enabled
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("admin_switch_speed_alerts")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Stepped Speed Alerts (3 Tiers)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("Caution (Step 1) -> Overspeed (Step 2) -> Critical (Step 3)", style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = draftSteppedEnabled,
                                onCheckedChange = { enabled ->
                                    draftSteppedEnabled = enabled
                                    onSaveSpeedAlertPolicy(
                                        speedAlertPolicy.copy(
                                            odometerTrackingEnabled = draftOdoEnabled,
                                            speedAlertsEnabled = draftSpeedEnabled,
                                            steppedAlertsEnabled = enabled
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("admin_switch_stepped_alerts")
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple(30, 50, 70) to "City 30/50/70",
                                Triple(40, 60, 80) to "Highway 40/60/80",
                                Triple(50, 70, 90) to "Express 50/70/90"
                            ).forEach { (preset, label) ->
                                FilterChip(
                                    selected = draftStep1 == preset.first.toString() &&
                                        draftStep2 == preset.second.toString() &&
                                        draftStep3 == preset.third.toString(),
                                    onClick = {
                                        draftStep1 = preset.first.toString()
                                        draftStep2 = preset.second.toString()
                                        draftStep3 = preset.third.toString()
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftStep1,
                                onValueChange = { s -> draftStep1 = s.filter { it.isDigit() }.take(3) },
                                label = { Text("Step 1") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = draftStep2,
                                onValueChange = { s -> draftStep2 = s.filter { it.isDigit() }.take(3) },
                                label = { Text("Step 2") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = draftStep3,
                                onValueChange = { s -> draftStep3 = s.filter { it.isDigit() }.take(3) },
                                label = { Text("Step 3") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = {
                                val s1 = (draftStep1.toIntOrNull() ?: 40).coerceIn(20, 120)
                                val s2 = (draftStep2.toIntOrNull() ?: 60).coerceIn(s1, 160)
                                val s3 = (draftStep3.toIntOrNull() ?: 80).coerceIn(s2, 220)
                                onSaveSpeedAlertPolicy(
                                    speedAlertPolicy.copy(
                                        odometerTrackingEnabled = draftOdoEnabled,
                                        speedAlertsEnabled = draftSpeedEnabled,
                                        steppedAlertsEnabled = draftSteppedEnabled,
                                        step1WarningKmh = s1,
                                        step2AlertKmh = s2,
                                        step3CriticalKmh = s3
                                    )
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_save_speed_policy_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Speed Alert Policy (Admin Only)")
                        }
                    }
                }
            }

            if (activeFleet.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceVariantLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No staff currently checked in. As soon as an employee checks in, their real-time GPS speed (km/h), total odometer, and 10-hour shift progress stream here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                activeFleet.forEach { rec ->
                    val empAlertsEnabled = speedAlertPolicy.isAlertEnabledFor(rec.userId)
                    val isOverspeed = empAlertsEnabled && rec.lastSpeedKmh > speedAlertPolicy.step2AlertKmh
                    val isSelected = selectedStaffUid == rec.userId
                    val totalOdoKm = rec.startOdometerKm.toDouble() + rec.gpsDistanceKm
                    val elapsedMs = if (rec.checkInTimeMs > 0L) (nowMs - rec.checkInTimeMs).coerceAtLeast(0L) else 0L
                    val shiftDone = isShiftAutoCheckoutDue(rec.checkInTimeMs, nowMs)
                    val freshnessSec = if (rec.lastTelemetryAtMs > 0L) {
                        ((nowMs - rec.lastTelemetryAtMs).coerceAtLeast(0L) / 1000L)
                    } else -1L
                    val freshnessText = when {
                        freshnessSec < 0L -> "Waiting GPS"
                        freshnessSec < 60L -> "Updated ${freshnessSec}s ago"
                        freshnessSec < 3600L -> "Updated ${freshnessSec / 60}m ago"
                        else -> "Updated ${freshnessSec / 3600}h ago"
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isOverspeed -> IndianWhite
                            isSelected -> NavyContainer
                            else -> SurfaceVariantLight
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isSelected || isOverspeed) 1.5.dp else 0.dp,
                                color = when {
                                    isOverspeed -> StatusRed
                                    isSelected -> NavyBlue
                                    else -> Color.Transparent
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                onSelectStaff(if (isSelected) null else rec.userId)
                            }
                            .testTag("admin_live_staff_odo_${rec.employeeId}")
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
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable { onTrackEmployeeLocation(rec.userId) }
                                        .testTag("track_employee_name_${rec.employeeId}"),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${rec.employeeName} (${rec.employeeId})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isOverspeed) StatusRed else NavyBlue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            imageVector = Icons.Default.MyLocation,
                                            contentDescription = "Track ${rec.employeeName} on map",
                                            tint = IndianGreen,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = "${rec.checkInAddress} • $freshnessText • Tap name to track",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    StatusBadge(
                                        text = when {
                                            isOverspeed -> "OVERSPEED"
                                            shiftDone -> "10H DONE"
                                            else -> "ON DUTY"
                                        }
                                    )
                                    StatusBadge(text = rec.approvalStatus)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AdminSpeedTile(
                                    label = "Live Speed",
                                    value = "${"%.1f".format(Locale.US, rec.lastSpeedKmh)} km/h",
                                    sub = "Max ${"%.0f".format(Locale.US, rec.maxSpeedKmh)} km/h",
                                    alert = isOverspeed,
                                    modifier = Modifier.weight(1f)
                                )
                                AdminSpeedTile(
                                    label = "GPS Trip",
                                    value = "+${"%.2f".format(Locale.US, rec.gpsDistanceKm)} km",
                                    sub = "Start ${rec.startOdometerKm} km",
                                    alert = false,
                                    modifier = Modifier.weight(1f)
                                )
                                AdminSpeedTile(
                                    label = "Total Odo",
                                    value = "${"%.1f".format(Locale.US, totalOdoKm)} km",
                                    sub = "Alerts: ${rec.overspeedCount}",
                                    alert = rec.overspeedCount > 0,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Shift: ${formatShiftDuration(elapsedMs)} / 10h 00m",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (shiftDone) IndianGreen else NavyBlue
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (rec.userId !in speedAlertPolicy.disabledStaffUids) "Alert ON" else "Alert OFF",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (rec.userId !in speedAlertPolicy.disabledStaffUids) IndianGreen else StatusRed
                                    )
                                    Switch(
                                        checked = rec.userId !in speedAlertPolicy.disabledStaffUids,
                                        onCheckedChange = { checked ->
                                            onToggleStaffSpeedAlert(rec.userId, checked)
                                        },
                                        modifier = Modifier.testTag("admin_staff_speed_switch_${rec.employeeId}")
                                    )
                                }
                            }

                            if (rec.approvalStatus == "PENDING") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onApproveAttendance(rec.id, "APPROVED") },
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("admin_live_approve_${rec.employeeId}")
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Approve Attendance")
                                    }
                                    OutlinedButton(
                                        onClick = { onApproveAttendance(rec.id, "REJECTED") },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("admin_live_reject_${rec.employeeId}")
                                    ) {
                                        Text("Reject", color = StatusRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (completedToday.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Today's Checked-Out Shift Odometers (${completedToday.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                completedToday.take(5).forEach { rec ->
                    val durMs = (rec.checkOutTimeMs - rec.checkInTimeMs).coerceAtLeast(0L)
                    val totalOdo = rec.startOdometerKm.toDouble() + rec.gpsDistanceKm
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onTrackEmployeeLocation(rec.userId) }
                            .testTag("completed_track_employee_${rec.employeeId}"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${rec.employeeName} (${formatShiftDuration(durMs)} / 10h)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = NavyBlue,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Odo ${"%.1f".format(Locale.US, totalOdo)} km (+${"%.2f".format(Locale.US, rec.gpsDistanceKm)}) • Max ${"%.0f".format(Locale.US, rec.maxSpeedKmh)} km/h",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (rec.maxSpeedKmh > OVERSPEED_THRESHOLD_KMH) StatusRed else IndianGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSpeedTile(
    label: String,
    value: String,
    sub: String,
    alert: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (alert) StatusRedContainer else IndianWhite,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (alert) StatusRed else NavyBlue,
                maxLines = 1
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = if (alert) StatusRed else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
