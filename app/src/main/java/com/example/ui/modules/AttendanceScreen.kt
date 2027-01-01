package com.example.ui.modules

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import java.io.File
import com.example.data.*
import com.example.location.LiveDutyTelemetryUi
import com.example.location.OVERSPEED_THRESHOLD_KMH
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AttendanceScreen(
    profile: UserProfile,
    records: List<AttendanceRecord>,
    offices: List<OfficeLocationConfig> = emptyList(),
    assignedTickets: List<CustomerServiceTicket> = emptyList(),
    staffUsers: List<UserProfile> = emptyList(),
    leaves: List<LeaveRequest> = emptyList(),
    speedAlerts: List<CustomerNotification> = emptyList(),
    gpsDisabledAlerts: List<CustomerNotification> = emptyList(),
    liveTelemetry: LiveDutyTelemetryUi = LiveDutyTelemetryUi(),
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    isSubmitting: Boolean,
    onCheckIn: (
        lat: Double,
        lng: Double,
        address: String,
        selfieNote: String,
        locationType: String,
        targetSiteId: String,
        distanceMeters: Double,
        geofenceStatus: String,
        mockLocationFlagged: Boolean,
        startOdometerKm: Long,
        gpsVerified: Boolean
    ) -> Unit,
    onCheckOut: (
        attendanceId: String,
        lat: Double,
        lng: Double,
        address: String,
        gpsDistanceKm: Double,
        maxSpeedKmh: Double
    ) -> Unit,
    onAdminCorrectAttendance: (
        attendanceId: String,
        newStatus: String,
        newGeofenceStatus: String,
        note: String,
        approvalStatus: String?
    ) -> Unit = { _, _, _, _, _ -> },
    onApproveAttendance: (attendanceId: String, approvalStatus: String, note: String) -> Unit = { _, _, _ -> },
    onAdminTakeStaffAttendance: (
        targetUser: UserProfile,
        actionStatus: String,
        locationType: String,
        targetSiteId: String,
        lat: Double,
        lng: Double,
        address: String,
        startOdometerKm: Long,
        note: String
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onSaveSpeedAlertPolicy: (SpeedAlertPolicy) -> Unit = {},
    onToggleStaffSpeedAlert: (String, Boolean) -> Unit = { _, _ -> },
    onRequestLocationPermission: () -> Unit = {},
    onMarkAlertRead: (String) -> Unit = {},
    onTrackEmployeeLocation: (String) -> Unit = {},
    standaloneSpeedGuardEnabled: Boolean = false,
    onToggleStandaloneSpeedGuard: (Boolean) -> Unit = {},
    onAdminMarkAttendanceForDate: (UserProfile, String, String, String) -> Unit = { _, _, _, _ -> },
    onClearGpsDisabledLogs: (() -> Unit)? = null,
    onClearOverspeedLogs: ((List<AttendanceRecord>) -> Unit)? = null,
    onCheckInWithMode: ((
        lat: Double,
        lng: Double,
        address: String,
        selfieNote: String,
        locationType: String,
        targetSiteId: String,
        distanceMeters: Double,
        geofenceStatus: String,
        mockLocationFlagged: Boolean,
        startOdometerKm: Long,
        gpsVerified: Boolean,
        travelMode: String
    ) -> Unit)? = null,
    onUpdateTravelMode: (attendanceId: String, travelMode: String) -> Unit = { _, _ -> },
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isAdmin = profile.userRole == UserRole.ADMIN
    val office1 = offices.firstOrNull { it.officeKey == "office_1" } ?: OfficeLocationConfig(officeKey = "office_1")
    val office2 = offices.firstOrNull { it.officeKey == "office_2" } ?: OfficeLocationConfig(
        officeKey = "office_2",
        name = "Office 2 - Chegunta Depot",
        latitude = 17.9713,
        longitude = 78.4618
    )

    var selectedType by remember { mutableStateOf(AttendanceLocationType.OFFICE_1) }
    var selectedTicket by remember(assignedTickets) { mutableStateOf(assignedTickets.firstOrNull()) }
    var ticketPickerOpen by remember { mutableStateOf(false) }

    var locationLabel by remember { mutableStateOf(office1.name) }
    var lat by remember { mutableStateOf(0.0) }
    var lng by remember { mutableStateOf(0.0) }
    var gpsCaptured by remember { mutableStateOf(false) }
    var mockFlagged by remember { mutableStateOf(false) }
    var selfieNote by remember { mutableStateOf("") }
    var startOdometerInput by remember { mutableStateOf("") }
    var selectedTravelMode by remember { mutableStateOf(TravelMode.BIKE) }
    var showSelfieDialog by remember { mutableStateOf(false) }
    var showAutoCaptureDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val todayDateKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var editorDateKey by remember { mutableStateOf(todayDateKey) }
    var biometricEnabled by remember(profile.userId) {
        mutableStateOf(StaffPhotoStore.isBiometricEnabled(context, profile.userId))
    }
    var lastAttPhotoPath by remember(profile.userId) {
        mutableStateOf(StaffPhotoStore.getLastAttendancePhotoPath(context, profile.userId))
    }
    val myRefPhotoPath = remember(profile.userId) {
        StaffPhotoStore.getStaffPhotoPath(context, profile.userId)
    }
    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            fetchCurrentLocationWithMockCheck(
                context = context,
                onResult = { newLat, newLng, _, isMock ->
                    mockFlagged = isMock
                    lat = newLat
                    lng = newLng
                    gpsCaptured = true
                },
                onError = { }
            )
        }
    }
    LaunchedEffect(
        liveTelemetry.hasGpsFix,
        liveTelemetry.liveLatitude,
        liveTelemetry.liveLongitude,
        liveTelemetry.isMockDetected
    ) {
        if (liveTelemetry.isMockDetected) {
            mockFlagged = true
        }
        if (liveTelemetry.hasGpsFix && (liveTelemetry.liveLatitude != 0.0 || liveTelemetry.liveLongitude != 0.0)) {
            lat = liveTelemetry.liveLatitude
            lng = liveTelemetry.liveLongitude
            gpsCaptured = true
        }
    }

    var selectedCalendarDate by remember { mutableStateOf<String?>(null) }
    var selectedCalendarStaffUid by remember { mutableStateOf<String?>(null) }

    var correctingRecord by remember { mutableStateOf<AttendanceRecord?>(null) }
    var correctionStatus by remember { mutableStateOf("HALF_DAY") }
    var correctionApprovalStatus by remember { mutableStateOf("APPROVED") }
    var correctionNote by remember { mutableStateOf("") }

    // Admin self / take-staff attendance state
    var adminSelectedStaff by remember(staffUsers) { mutableStateOf<UserProfile?>(null) }
    var adminTargetMenuOpen by remember { mutableStateOf(false) }
    var adminMarkActionStatus by remember { mutableStateOf("CHECKED_IN") }
    var adminMarkNote by remember { mutableStateOf("") }

    val myRecords = remember(records, profile.userId) {
        records.filter { it.userId == profile.userId }
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val activeShift = remember(myRecords, todayDateKey, nowMs) {
        myRecords
            .filter { !isStaleOpenShift(it, todayKey = todayDateKey, nowMs = nowMs) }
            .maxByOrNull { it.checkInTimeMs }
    }
    LaunchedEffect(activeShift?.id) {
        nowMs = System.currentTimeMillis()
        while (activeShift != null) {
            kotlinx.coroutines.delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val timeFormatter = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    val (targetId, targetLat, targetLng, targetRadius) = remember(selectedType, office1, office2, selectedTicket) {
        when (selectedType) {
            AttendanceLocationType.OFFICE_1 -> listOf("office_1", office1.latitude, office1.longitude, office1.radiusMeters)
            AttendanceLocationType.OFFICE_2 -> listOf("office_2", office2.latitude, office2.longitude, office2.radiusMeters)
            AttendanceLocationType.CUSTOMER_SITE -> {
                val tk = selectedTicket
                if (tk != null && (tk.latitude != 0.0 || tk.longitude != 0.0)) {
                    listOf(tk.id, tk.latitude, tk.longitude, 200.0)
                } else {
                    listOf(tk?.id ?: "customer_site", lat, lng, 200.0)
                }
            }
        }
    }
    val targetLatD = targetLat as Double
    val targetLngD = targetLng as Double
    val targetRadiusD = targetRadius as Double
    val targetIdStr = targetId as String

    val distanceMeters = remember(lat, lng, gpsCaptured, targetLatD, targetLngD) {
        if (!gpsCaptured && lat == 0.0 && lng == 0.0) 0.0
        else distanceMetersBetween(lat, lng, targetLatD, targetLngD)
    }
    val isOfficeSelected = selectedType == AttendanceLocationType.OFFICE_1 ||
        selectedType == AttendanceLocationType.OFFICE_2
    val selectedOfficeActive = when (selectedType) {
        AttendanceLocationType.OFFICE_1 -> office1.active
        AttendanceLocationType.OFFICE_2 -> office2.active
        AttendanceLocationType.CUSTOMER_SITE -> false
    }
    val withinOfficeGeofence = isOfficeSelected &&
        selectedOfficeActive &&
        gpsCaptured &&
        !mockFlagged &&
        (lat != 0.0 || lng != 0.0) &&
        distanceMeters <= targetRadiusD
    val computedGeofenceStatus = when {
        mockFlagged -> "MOCK_FLAGGED"
        withinOfficeGeofence -> "WITHIN_OFFICE_GEOFENCE"
        selectedType == AttendanceLocationType.CUSTOMER_SITE -> "SITE_APPROVAL_REQUIRED"
        !gpsCaptured -> "GPS_UNVERIFIED_PENDING"
        else -> "OUTSIDE_EXCEPTION"
    }

    val filteredLogs = remember(records, selectedCalendarDate, selectedCalendarStaffUid, isAdmin) {
        records.filter { rec ->
            val matchesDate = selectedCalendarDate.isNullOrBlank() || rec.dateKey == selectedCalendarDate
            val matchesEmp = !isAdmin || selectedCalendarStaffUid.isNullOrBlank() || rec.userId == selectedCalendarStaffUid
            matchesDate && matchesEmp
        }
    }
    val pendingApprovalRecords = remember(records) {
        records.filter { it.approvalStatus == "PENDING" }
    }
    val overspeedShifts = remember(records, speedAlertPolicy) {
        records.filter {
            it.maxSpeedKmh > speedAlertPolicy.step2AlertKmh || it.overspeedCount > 0
        }
    }

    if (showSelfieDialog) {
        CameraSelfieDialog(
            title = "Attendance Selfie Verification",
            onDismiss = { showSelfieDialog = false },
            onVerified = { note ->
                selfieNote = note
                showSelfieDialog = false
            }
        )
    }

    if (showAutoCaptureDialog) {
        AutoCaptureAttendanceDialog(
            title = "Auto-Capture Photo Attendance",
            referencePhotoPath = myRefPhotoPath,
            staffName = profile.name.ifBlank { "Staff Member" },
            onDismiss = { showAutoCaptureDialog = false },
            onCapturedAndMark = { photoPath, verificationNote ->
                showAutoCaptureDialog = false
                if (!photoPath.isNullOrBlank()) {
                    StaffPhotoStore.saveLastAttendancePhotoPath(context, profile.userId, photoPath)
                    lastAttPhotoPath = photoPath
                }
                selfieNote = verificationNote
                if (!mockFlagged) {
                    val odoVal = startOdometerInput.toLongOrNull() ?: 0L
                    if (onCheckInWithMode != null) {
                        onCheckInWithMode(
                            lat,
                            lng,
                            locationLabel.ifBlank { selectedType.label },
                            verificationNote,
                            selectedType.name,
                            targetIdStr,
                            distanceMeters,
                            computedGeofenceStatus,
                            mockFlagged,
                            odoVal,
                            gpsCaptured,
                            selectedTravelMode.value
                        )
                    } else {
                        onCheckIn(
                            lat,
                            lng,
                            locationLabel.ifBlank { selectedType.label },
                            verificationNote,
                            selectedType.name,
                            targetIdStr,
                            distanceMeters,
                            computedGeofenceStatus,
                            mockFlagged,
                            odoVal,
                            gpsCaptured
                        )
                    }
                } else {
                    onFeedback("Mock GPS detected — attendance blocked.")
                }
            }
        )
    }

    correctingRecord?.let { rec ->
        AlertDialog(
            onDismissRequest = { correctingRecord = null },
            title = { Text("Admin Attendance Correction & Approval") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${rec.employeeName} (${rec.dateKey})")
                    Text("Shift Status:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("CHECKED_IN", "CHECKED_OUT", "HALF_DAY", "ABSENT").forEach { st ->
                            FilterChip(
                                selected = correctionStatus == st,
                                onClick = { correctionStatus = st },
                                label = { Text(st.replace('_', ' ')) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Text("Admin Approval:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("APPROVED", "PENDING", "REJECTED").forEach { ap ->
                            FilterChip(
                                selected = correctionApprovalStatus == ap,
                                onClick = { correctionApprovalStatus = ap },
                                label = { Text(ap) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = correctionNote,
                        onValueChange = { correctionNote = it },
                        label = { Text("Correction Reason / Note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdminCorrectAttendance(
                            rec.id,
                            correctionStatus,
                            "ADMIN_VERIFIED",
                            correctionNote,
                            correctionApprovalStatus
                        )
                        correctionNote = ""
                        correctingRecord = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen)
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { correctingRecord = null }) { Text("Cancel") } }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("attendance_lazy_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isAdmin) {
            item {
                AdminLiveFleetOdometerCard(
                    records = records,
                    staffUsers = staffUsers,
                    nowMs = nowMs,
                    selectedStaffUid = selectedCalendarStaffUid,
                    onSelectStaff = { selectedCalendarStaffUid = it },
                    speedAlertPolicy = speedAlertPolicy,
                    onSaveSpeedAlertPolicy = onSaveSpeedAlertPolicy,
                    onToggleStaffSpeedAlert = onToggleStaffSpeedAlert,
                    onApproveAttendance = { attId, status -> onApproveAttendance(attId, status, "") },
                    onTrackEmployeeLocation = onTrackEmployeeLocation
                )
            }

            if (gpsDisabledAlerts.isNotEmpty()) {
                item {
                    AdminGpsDisabledAlertsCard(
                        gpsDisabledAlerts = gpsDisabledAlerts,
                        onMarkAlertRead = onMarkAlertRead,
                        onTrackEmployeeLocation = onTrackEmployeeLocation,
                        onClearLogs = onClearGpsDisabledLogs
                    )
                }
            }

            if (pendingApprovalRecords.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = SaffronContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_pending_attendance_approvals_card")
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
                                Text(
                                    text = "Pending Attendance Approvals (${pendingApprovalRecords.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OnSaffronContainer
                                )
                                StatusBadge(text = "ACTION NEEDED")
                            }
                            pendingApprovalRecords.take(6).forEach { rec ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = IndianWhite,
                                    modifier = Modifier.fillMaxWidth()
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
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .clickable { onTrackEmployeeLocation(rec.userId) }
                                                    .testTag("pending_track_employee_${rec.id}"),
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "${rec.employeeName} (${rec.employeeId})",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = NavyBlue
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Default.MyLocation,
                                                        contentDescription = "Track ${rec.employeeName}",
                                                        tint = IndianGreen,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                Text(
                                                    text = "${timeFormatter.format(Date(rec.checkInTimeMs))} • ${rec.locationType.replace('_', ' ')}: ${rec.checkInAddress} (${rec.geofenceStatus.replace('_', ' ')})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                StatusBadge(
                                                    text = if (rec.locationType == "CUSTOMER_SITE") "SITE CHECK-IN" else "OUTSIDE OFFICE"
                                                )
                                                StatusBadge(text = rec.status)
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { onApproveAttendance(rec.id, "APPROVED", "Approved by Admin") },
                                                enabled = !isSubmitting,
                                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("pending_approve_btn_${rec.id}")
                                            ) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Approve")
                                            }
                                            OutlinedButton(
                                                onClick = { onApproveAttendance(rec.id, "REJECTED", "Rejected by Admin") },
                                                enabled = !isSubmitting,
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("pending_reject_btn_${rec.id}")
                                            ) {
                                                Icon(Icons.Default.Close, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Reject", color = StatusRed)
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

        if (!isAdmin || activeShift != null || standaloneSpeedGuardEnabled) {
            item {
                ActiveGpsOdometerCard(
                    activeShift = activeShift,
                    liveTelemetry = liveTelemetry,
                    onRequestLocationPermission = onRequestLocationPermission,
                    nowMs = nowMs,
                    speedAlertPolicy = speedAlertPolicy,
                    showBackgroundGuardToggle = true,
                    standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                    onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard,
                    onChangeTravelMode = { mode ->
                        val shift = activeShift
                        if (shift != null && shift.id.isNotBlank()) {
                            onUpdateTravelMode(shift.id, mode)
                        }
                    }
                )
            }
        }

        if (isAdmin && (speedAlerts.isNotEmpty() || overspeedShifts.isNotEmpty())) {
            item {
                AdminOverspeedAlertsCard(
                    speedAlerts = speedAlerts,
                    overspeedShifts = overspeedShifts,
                    onMarkAlertRead = onMarkAlertRead,
                    onTrackEmployeeLocation = onTrackEmployeeLocation,
                    onClearLogs = onClearOverspeedLogs?.let { cb -> { cb(overspeedShifts) } }
                )
            }
        }

        item {
            EmployeeAttendanceCalendarCard(
                isAdmin = isAdmin,
                currentUser = profile,
                staffUsers = staffUsers,
                records = records,
                leaves = leaves,
                selectedDateKey = selectedCalendarDate,
                onSelectDateKey = { picked ->
                    selectedCalendarDate = picked
                    if (!picked.isNullOrBlank()) {
                        editorDateKey = picked
                    }
                },
                selectedEmployeeUid = selectedCalendarStaffUid,
                onSelectEmployeeUid = { selectedCalendarStaffUid = it }
            )
        }

        if (isAdmin) {
            item {
                AdminAllStaffAttendanceEditorCard(
                    staffUsers = staffUsers,
                    records = records,
                    leaves = leaves,
                    selectedDateKey = editorDateKey,
                    onChangeDateKey = { newDate ->
                        editorDateKey = newDate
                        selectedCalendarDate = newDate
                    },
                    isSubmitting = isSubmitting,
                    onAdminMarkAttendanceForDate = onAdminMarkAttendanceForDate,
                    onPhotoUpdated = onFeedback
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isAdmin) {
                        Text(
                            text = "Admin: Take Staff or Self Attendance",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Box {
                            OutlinedButton(
                                onClick = { adminTargetMenuOpen = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_take_attendance_target_picker")
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = adminSelectedStaff?.let { "Take Staff Attendance: ${it.name} (${it.employeeId})" }
                                        ?: "My Self (Admin: ${profile.name.ifBlank { "Admin" }})",
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = adminTargetMenuOpen,
                                onDismissRequest = { adminTargetMenuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("My Self (Admin: ${profile.name.ifBlank { "Admin" }})") },
                                    onClick = {
                                        adminSelectedStaff = null
                                        adminTargetMenuOpen = false
                                    }
                                )
                                staffUsers.forEach { emp ->
                                    DropdownMenuItem(
                                        text = { Text("${emp.name} (${emp.employeeId})") },
                                        onClick = {
                                            adminSelectedStaff = emp
                                            val hasOpen = records.any { it.userId == emp.userId && it.status == "CHECKED_IN" }
                                            adminMarkActionStatus = if (hasOpen) "CHECKED_OUT" else "CHECKED_IN"
                                            adminTargetMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = if (activeShift != null) "Active Shift Check-Out" else "Geofenced GPS & Selfie Check-In",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    val takingForOtherStaff = isAdmin && adminSelectedStaff != null
                    Text(
                        text = if (takingForOtherStaff) {
                            "Admin direct attendance entry for ${adminSelectedStaff?.name}. Auto-approved immediately."
                        } else {
                            "Office 1 & Office 2 (${office1.radiusMeters.toInt()}m / ${office2.radiusMeters.toInt()}m geofence) accept check-in automatically. No check-in by 1:00 PM (13:00 IST) marks Absent. Active shifts auto check-out daily at 9:00 PM IST."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (activeShift == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AttendanceLocationType.entries.forEach { locType ->
                                FilterChip(
                                    selected = selectedType == locType,
                                    onClick = {
                                        selectedType = locType
                                        locationLabel = when (locType) {
                                            AttendanceLocationType.OFFICE_1 -> office1.name
                                            AttendanceLocationType.OFFICE_2 -> office2.name
                                            AttendanceLocationType.CUSTOMER_SITE -> selectedTicket?.address ?: "Customer Field Site"
                                        }
                                    },
                                    label = { Text(locType.label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        if (selectedType == AttendanceLocationType.CUSTOMER_SITE && assignedTickets.isNotEmpty()) {
                            Box {
                                OutlinedButton(
                                    onClick = { ticketPickerOpen = true },
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(selectedTicket?.let { "${it.ticketNumber} • ${it.customerName}" } ?: "Select Customer Ticket")
                                }
                                DropdownMenu(expanded = ticketPickerOpen, onDismissRequest = { ticketPickerOpen = false }) {
                                    assignedTickets.forEach { t ->
                                        DropdownMenuItem(
                                            text = { Text("${t.ticketNumber} • ${t.address}") },
                                            onClick = {
                                                selectedTicket = t
                                                locationLabel = t.address
                                                ticketPickerOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            color = when {
                                mockFlagged -> StatusRedContainer
                                withinOfficeGeofence -> IndianGreenContainer
                                else -> SaffronContainer
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("attendance_geofence_rule_banner")
                        ) {
                            Text(
                                text = when {
                                    mockFlagged -> "Mock/Fake GPS detected! Disable mock apps before check-in."
                                    withinOfficeGeofence -> "Inside ${selectedType.label} Office Location (${distanceMeters.toInt()}m / ${targetRadiusD.toInt()}m) — Attendance Allowed & Auto-Approved!"
                                    selectedType == AttendanceLocationType.CUSTOMER_SITE -> "Site Check-In (${selectedTicket?.customerName ?: "Field Site"}) — Admin Approval required after Check-In."
                                    !gpsCaptured -> "Tap 'Capture GPS' to verify Office location (required for automatic Office allowance), or use Site check-in for Admin approval."
                                    else -> "Outside ${selectedType.label} (${distanceMeters.toInt()}m away > ${targetRadiusD.toInt()}m limit) — Will be submitted as Site Check-In for Admin Approval."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    mockFlagged -> StatusRed
                                    withinOfficeGeofence -> OnIndianGreenContainer
                                    else -> OnSaffronContainer
                                },
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        Text(
                            text = "Travelling By? (Odometer Speed Limit)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TravelMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedTravelMode == mode,
                                    onClick = { selectedTravelMode = mode },
                                    label = {
                                        Text(
                                            text = if (mode.speedLimitKmh != null) "${mode.label} (${mode.speedLimitKmh})" else "${mode.label} (No Limit)",
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("travel_mode_chip_${mode.value.lowercase(Locale.US)}")
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selectedTravelMode.hasSpeedLimit) SaffronContainer else IndianGreenContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = when (selectedTravelMode) {
                                    TravelMode.BIKE -> "Bike selected — Speed limit: 60 km/h (overspeed alert above 60 km/h)"
                                    TravelMode.CAR -> "Car selected — Speed limit: 80 km/h (overspeed alert above 80 km/h)"
                                    TravelMode.BUS -> "Bus selected — No speed limit"
                                    TravelMode.TRAIN -> "Train selected — No speed limit"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedTravelMode.hasSpeedLimit) OnSaffronContainer else OnIndianGreenContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        OutlinedTextField(
                            value = startOdometerInput,
                            onValueChange = { input -> startOdometerInput = input.filter { it.isDigit() }.take(7) },
                            label = { Text("${selectedTravelMode.label} Start Odometer (km, optional)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("attendance_start_odometer_input")
                        )
                    }

                    OutlinedTextField(
                        value = locationLabel,
                        onValueChange = { locationLabel = it },
                        label = { Text("Site / Office Location Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("attendance_location_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LocationCaptureButton(
                            label = if (gpsCaptured) "GPS Ready" else "Capture GPS",
                            onCaptured = { newLat, newLng, label ->
                                lat = newLat
                                lng = newLng
                                gpsCaptured = true
                                if (locationLabel.isBlank()) locationLabel = label
                            },
                            onMockDetected = { isMock ->
                                mockFlagged = isMock
                                if (isMock) onFeedback("Mock GPS app detected and blocked.")
                            },
                            onMessage = onFeedback,
                            modifier = Modifier.weight(1f)
                        )
                        if (activeShift == null) {
                            OutlinedButton(
                                onClick = { showSelfieDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("attendance_selfie_button")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (selfieNote.isBlank()) "Selfie Check" else "Verified")
                            }
                        }
                    }

                    if (selfieNote.isNotBlank() && activeShift == null) {
                        Text(
                            text = selfieNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = IndianGreen
                        )
                    }

                    if (activeShift == null && !(isAdmin && adminSelectedStaff != null)) {
                        if (!lastAttPhotoPath.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                AsyncImage(
                                    model = File(lastAttPhotoPath!!),
                                    contentDescription = "Latest auto-captured attendance photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Text(
                                    text = "Last auto-captured attendance photo saved",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndianGreen
                                )
                            }
                        }

                        // Biometric option toggle & fast actions
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = NavyContainer.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("attendance_biometric_photo_panel")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = "Biometric Attendance Option",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyBlue
                                        )
                                        Text(
                                            text = if (biometricEnabled) "Fingerprint / Face / Device Lock enabled" else "Biometric option turned off",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = biometricEnabled,
                                        onCheckedChange = { enabled ->
                                            biometricEnabled = enabled
                                            StaffPhotoStore.setBiometricEnabled(context, profile.userId, enabled)
                                        },
                                        modifier = Modifier.testTag("attendance_biometric_toggle")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (biometricEnabled) {
                                        Button(
                                            onClick = {
                                                BiometricAttendanceHelper.authenticateForAttendance(
                                                    context = context,
                                                    onSuccess = { note ->
                                                        selfieNote = note
                                                        val odoVal = startOdometerInput.toLongOrNull() ?: 0L
                                                        if (onCheckInWithMode != null) {
                                                            onCheckInWithMode(
                                                                lat,
                                                                lng,
                                                                locationLabel.ifBlank { selectedType.label },
                                                                note,
                                                                selectedType.name,
                                                                targetIdStr,
                                                                distanceMeters,
                                                                computedGeofenceStatus,
                                                                mockFlagged,
                                                                odoVal,
                                                                gpsCaptured,
                                                                selectedTravelMode.value
                                                            )
                                                        } else {
                                                            onCheckIn(
                                                                lat,
                                                                lng,
                                                                locationLabel.ifBlank { selectedType.label },
                                                                note,
                                                                selectedType.name,
                                                                targetIdStr,
                                                                distanceMeters,
                                                                computedGeofenceStatus,
                                                                mockFlagged,
                                                                odoVal,
                                                                gpsCaptured
                                                            )
                                                        }
                                                    },
                                                    onError = { err -> onFeedback(err) }
                                                )
                                            },
                                            enabled = !isSubmitting && !mockFlagged,
                                            colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("attendance_biometric_checkin_button")
                                        ) {
                                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Biometric", maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = { showAutoCaptureDialog = true },
                                        enabled = !isSubmitting && !mockFlagged,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("attendance_auto_photo_checkin_button")
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Auto Photo", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    val targetStaff = if (isAdmin) adminSelectedStaff else null
                    if (targetStaff != null) {
                        Text(
                            text = "Select Attendance Status for ${targetStaff.name}:",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "CHECKED_IN" to "Check In (10h)",
                                "CHECKED_OUT" to "Check Out",
                                "HALF_DAY" to "Half Day",
                                "ABSENT" to "Absent"
                            ).forEach { (st, lbl) ->
                                FilterChip(
                                    selected = adminMarkActionStatus == st,
                                    onClick = { adminMarkActionStatus = st },
                                    label = { Text(lbl) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = adminMarkNote,
                            onValueChange = { adminMarkNote = it },
                            label = { Text("Admin Remark / Attendance Note (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_take_attendance_note_input")
                        )
                        Button(
                            onClick = {
                                onAdminTakeStaffAttendance(
                                    targetStaff,
                                    adminMarkActionStatus,
                                    selectedType.name,
                                    targetIdStr,
                                    lat,
                                    lng,
                                    locationLabel,
                                    startOdometerInput.toLongOrNull() ?: 0L,
                                    adminMarkNote
                                )
                                adminMarkNote = ""
                            },
                            enabled = !isSubmitting,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_take_staff_attendance_button")
                        ) {
                            Icon(Icons.Default.HowToReg, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Mark ${targetStaff.name}: ${adminMarkActionStatus.replace('_', ' ')} (Approved)")
                        }
                    } else if (activeShift != null) {
                        val finalTripDist = maxOf(activeShift.gpsDistanceKm, liveTelemetry.gpsTripDistanceKm)
                        val finalMaxSpd = maxOf(activeShift.maxSpeedKmh, liveTelemetry.maxSpeedKmh)
                        Button(
                            onClick = {
                                val outLat = if (liveTelemetry.hasGpsFix && liveTelemetry.liveLatitude != 0.0) liveTelemetry.liveLatitude else lat
                                val outLng = if (liveTelemetry.hasGpsFix && liveTelemetry.liveLongitude != 0.0) liveTelemetry.liveLongitude else lng
                                onCheckOut(activeShift.id, outLat, outLng, locationLabel, finalTripDist, finalMaxSpd)
                            },
                            enabled = !isSubmitting,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("attendance_checkout_button")
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Check Out & Save ${"%.2f".format(Locale.US, finalTripDist)} km GPS (Auto Out 9:00 PM)")
                        }
                    } else {
                        Button(
                            onClick = {
                                val odoVal = startOdometerInput.toLongOrNull() ?: 0L
                                if (onCheckInWithMode != null) {
                                    onCheckInWithMode(
                                        lat,
                                        lng,
                                        locationLabel.ifBlank { selectedType.label },
                                        selfieNote.ifBlank { "Shift check-in verified" },
                                        selectedType.name,
                                        targetIdStr,
                                        distanceMeters,
                                        computedGeofenceStatus,
                                        mockFlagged,
                                        odoVal,
                                        gpsCaptured,
                                        selectedTravelMode.value
                                    )
                                } else {
                                    onCheckIn(
                                        lat,
                                        lng,
                                        locationLabel.ifBlank { selectedType.label },
                                        selfieNote.ifBlank { "Shift check-in verified" },
                                        selectedType.name,
                                        targetIdStr,
                                        distanceMeters,
                                        computedGeofenceStatus,
                                        mockFlagged,
                                        odoVal,
                                        gpsCaptured
                                    )
                                }
                            },
                            enabled = !isSubmitting && !mockFlagged,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (withinOfficeGeofence) IndianGreen else MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("attendance_checkin_button")
                        ) {
                            Icon(Icons.Default.FactCheck, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    withinOfficeGeofence -> "Check In at Office (Accepted • Auto Out 10h)"
                                    selectedType == AttendanceLocationType.CUSTOMER_SITE -> "Check In at Site (Admin Approval • Auto Out 10h)"
                                    !gpsCaptured -> "Check In (Capture GPS or Admin Approval)"
                                    else -> "Check In at Site / Outside Office (Admin Approval)"
                                }
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedCalendarDate != null) {
                        "Attendance Logs • $selectedCalendarDate (${filteredLogs.size})"
                    } else {
                        "Attendance Logs (${filteredLogs.size})"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
                if (selectedCalendarDate != null) {
                    TextButton(onClick = { selectedCalendarDate = null }) {
                        Text("Clear Filter")
                    }
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.FactCheck,
                    title = if (selectedCalendarDate != null) "No Check-In on $selectedCalendarDate" else "No Attendance Records",
                    subtitle = if (selectedCalendarDate != null) {
                        "This working day is marked Absent unless Checked In or on Approved Leave (365 working days/year)."
                    } else {
                        "Check in at Office 1, Office 2, or a Customer Site to start your shift (all 365 days working)."
                    }
                )
            }
        } else {
            items(filteredLogs, key = { it.id }) { item ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (isAdmin) {
                                            Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clickable { onTrackEmployeeLocation(item.userId) }
                                                .testTag("log_track_employee_${item.id}")
                                        } else Modifier
                                    )
                            ) {
                                Text(
                                    "${item.employeeName} (${item.employeeId})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isAdmin) NavyBlue else MaterialTheme.colorScheme.onSurface
                                )
                                if (isAdmin) {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = "Track ${item.employeeName} location",
                                        tint = IndianGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (item.maxSpeedKmh > speedAlertPolicy.step2AlertKmh || item.overspeedCount > 0) {
                                    StatusBadge(text = "${item.maxSpeedKmh.toInt()} KM/H")
                                }
                                StatusBadge(
                                    text = when {
                                        item.approvalStatus == "APPROVED" && item.approvedBy == "AUTO_OFFICE_GEOFENCE" -> "OFFICE APPROVED"
                                        item.approvalStatus == "PENDING" -> "SITE PENDING"
                                        else -> item.approvalStatus
                                    }
                                )
                                StatusBadge(text = item.status)
                            }
                        }
                        Text(
                            "In: ${timeFormatter.format(Date(item.checkInTimeMs))} • ${item.locationType.replace('_', ' ')}: ${item.checkInAddress} (${item.distanceMeters.toInt()}m) • ${item.geofenceStatus.replace('_', ' ')}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (item.startOdometerKm > 0L || item.gpsDistanceKm > 0.0 || item.maxSpeedKmh > 0.0 || item.lastSpeedKmh > 0.0) {
                            val totalOdo = item.startOdometerKm.toDouble() + item.gpsDistanceKm
                            val mode = TravelMode.fromRaw(item.travelMode)
                            val modeLimit = when (mode) {
                                TravelMode.BIKE -> speedAlertPolicy.step2AlertKmh.toDouble()
                                TravelMode.CAR -> (mode.speedLimitKmh ?: 80).toDouble()
                                TravelMode.BUS, TravelMode.TRAIN -> null
                            }
                            val isOver = modeLimit != null && (item.maxSpeedKmh > modeLimit || item.lastSpeedKmh > modeLimit)
                            Text(
                                text = "Mode: ${mode.label} (${mode.limitLabel}) • Odometer: ${"%.1f".format(Locale.US, totalOdo)} km (+${"%.2f".format(Locale.US, item.gpsDistanceKm)} km GPS • Start ${item.startOdometerKm}) • Live ${"%.0f".format(Locale.US, item.lastSpeedKmh)} / Max ${"%.1f".format(Locale.US, item.maxSpeedKmh)} km/h" +
                                    if (modeLimit != null) " • Alerts: ${item.overspeedCount}" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isOver) StatusRed else NavyBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (item.checkInTimeMs > 0L) {
                            val durMs = if (item.checkOutTimeMs > item.checkInTimeMs) {
                                item.checkOutTimeMs - item.checkInTimeMs
                            } else {
                                (nowMs - item.checkInTimeMs).coerceAtLeast(0L)
                            }
                            Text(
                                text = if (item.checkOutTimeMs > 0L) {
                                    "Shift Duration: ${formatShiftDuration(durMs)} / 10h shift"
                                } else {
                                    "Active Shift Elapsed: ${formatShiftDuration(durMs)} / 10h shift"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (durMs >= SHIFT_DURATION_MS) IndianGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (item.checkOutTimeMs > 0L) {
                            Text(
                                "Out: ${timeFormatter.format(Date(item.checkOutTimeMs))} • ${item.checkOutAddress}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = IndianGreen
                            )
                        }
                        if (item.adminCorrectionNote.isNotBlank()) {
                            Text("Admin Note: ${item.adminCorrectionNote}", style = MaterialTheme.typography.labelSmall, color = NavyBlue)
                        }
                        if (isAdmin) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (item.approvalStatus != "APPROVED") {
                                    FilledTonalButton(
                                        onClick = { onApproveAttendance(item.id, "APPROVED", "") },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("log_approve_${item.id}")
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = IndianGreen, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Approve", color = IndianGreen)
                                    }
                                }
                                if (item.approvalStatus == "PENDING") {
                                    OutlinedButton(
                                        onClick = { onApproveAttendance(item.id, "REJECTED", "") },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("log_reject_${item.id}")
                                    ) {
                                        Text("Reject", color = StatusRed)
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        correctionStatus = item.status
                                        correctionApprovalStatus = item.approvalStatus
                                        correctionNote = item.adminCorrectionNote
                                        correctingRecord = item
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.EditLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Review / Correct")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
