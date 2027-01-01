package com.example.ui.dashboard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.*
import com.example.location.OdometerBackgroundStateStore
import com.example.location.OdometerForegroundService
import com.example.location.rememberLiveDutyGpsTelemetry
import com.example.maps.NetworkConnectivityObserver
import com.example.maps.OfflineMapRepository
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSoundPlayer
import com.example.ui.modules.*
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.Saffron
import com.example.ui.theme.TricolourAccentBar
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private enum class MainTab(val label: String) {
    OVERVIEW("Overview"),
    MAP("Field Map"),
    TICKETS("Tickets"),
    ACCOUNT("Pass & Auth")
}

internal fun isCustomerServiceDeskOnly(role: UserRole): Boolean = role == UserRole.CUSTOMER

internal fun resolveEffectiveModuleForRole(role: UserRole, activeModule: AppModule?): AppModule? =
    if (isCustomerServiceDeskOnly(role)) AppModule.SERVICE_DESK else activeModule

internal fun shouldShowMainNavChrome(role: UserRole, activeModule: AppModule?): Boolean =
    !isCustomerServiceDeskOnly(role) && activeModule == null

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScaffold(
    viewModel: HighwayEyeViewModel,
    smartViewModel: SmartOperationsViewModel,
    billingIspViewModel: BillingAndIspViewModel,
    initialDeepLinkRoute: String? = null,
    stockViewModel: StockViewModel? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val activationState by viewModel.activationState.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val metrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val usersState by viewModel.allUsersState.collectAsStateWithLifecycle()
    val registryState by viewModel.staffRegistryState.collectAsStateWithLifecycle()
    val attendanceState by viewModel.attendanceState.collectAsStateWithLifecycle()
    val ticketsState by viewModel.ticketsState.collectAsStateWithLifecycle()
    val fiberCutsState by viewModel.fiberCutsState.collectAsStateWithLifecycle()
    val inventoryState by viewModel.inventoryState.collectAsStateWithLifecycle()
    val materialsState by viewModel.materialRequestsState.collectAsStateWithLifecycle()
    val upiConfig by viewModel.upiConfigState.collectAsStateWithLifecycle()
    val expensesState by viewModel.expensesState.collectAsStateWithLifecycle()
    val paymentsState by viewModel.paymentsState.collectAsStateWithLifecycle()
    val leavesState by viewModel.leavesState.collectAsStateWithLifecycle()
    val feedback by viewModel.actionFeedback.collectAsStateWithLifecycle()
    val smartFeedback by smartViewModel.feedback.collectAsStateWithLifecycle()
    val billingFeedback by billingIspViewModel.feedback.collectAsStateWithLifecycle()
    val notificationsState by smartViewModel.notificationsState.collectAsStateWithLifecycle()
    val serviceTicketsState by smartViewModel.serviceTicketsState.collectAsStateWithLifecycle()
    val smartBusy by smartViewModel.isBusy.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            ReminderScheduler.scheduleAllEnabledReminders(context)
        }
    }

    LaunchedEffect(profile) {
        smartViewModel.bindProfile(profile)
        billingIspViewModel.bindProfile(profile)
        val active = profile
        if (active != null && active.active && (active.userRole == UserRole.ADMIN || active.userRole == UserRole.STAFF)) {
            ReminderScheduler.scheduleAllEnabledReminders(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val currentSessionUid = profile?.userId.orEmpty()
    val sessionLoginSec = remember(currentSessionUid) { System.currentTimeMillis() / 1000L }
    var notificationsPrimed by remember(currentSessionUid) { mutableStateOf(false) }
    val seenUnreadIds = remember(currentSessionUid) { mutableStateListOf<String>() }
    LaunchedEffect(notificationsState, currentSessionUid) {
        if (currentSessionUid.isBlank()) return@LaunchedEffect
        val list = (notificationsState as? UiState.Success)?.data ?: return@LaunchedEffect
        val unread = list.filter { !it.read }
        val unreadIds = unread.map { it.id }.filter { it.isNotBlank() }
        val candidateAlerts = if (!notificationsPrimed) {
            // Never replay old/existing notifications when logging in: mark all current IDs seen once.
            seenUnreadIds.addAll(unreadIds)
            ReminderAlarmReceiver.markPushedAlertKeys(context, unreadIds.map { "NOTIF_$it" })
            notificationsPrimed = true
            emptyList()
        } else {
            val newAlerts = unread.filter { alert ->
                val createdSec = alert.createdAt?.seconds ?: 0L
                val isAfterLogin = createdSec == 0L || createdSec >= (sessionLoginSec - 120L)
                alert.id.isNotBlank() &&
                    isAfterLogin &&
                    alert.id !in seenUnreadIds &&
                    !ReminderAlarmReceiver.hasPushedAlertKey(context, "NOTIF_${alert.id}")
            }
            seenUnreadIds.addAll(newAlerts.map { it.id })
            newAlerts
        }
        if (candidateAlerts.isNotEmpty()) {
            val pushedKeys = mutableListOf<String>()
            candidateAlerts.take(5).forEachIndexed { idx, alert ->
                val isSpeedAlert = alert.type == "SPEED_ALERT"
                val isGpsDisabledAlert = alert.type == "GPS_DISABLED_ALERT"
                val isAttendanceAlert = isSpeedAlert || isGpsDisabledAlert || alert.type == "ATTENDANCE_SITE_APPROVAL"
                val isWakeAlarmPush = alert.type == "ALARM_PUSH" ||
                    alert.title.contains("8:00 AM", ignoreCase = true) ||
                    alert.title.contains("08:00 AM", ignoreCase = true)
                val isAlarm = isSpeedAlert || isGpsDisabledAlert ||
                    isWakeAlarmPush ||
                    alert.type.contains("ALARM", ignoreCase = true)
                val isTicketAlert = ReminderAlarmReceiver.isCustomerTicketPushType(
                    type = alert.type,
                    ticketId = alert.ticketId,
                    ticketNumber = alert.ticketNumber
                )
                val isAmcTicketAlert = alert.type.startsWith("AMC_TICKET", ignoreCase = true)
                val ticketPoolDedupKey = when {
                    alert.ticketId.isNotBlank() &&
                        (alert.type == "AMC_TICKET_NEW" || alert.type == "AMC_TICKET_AVAILABLE") -> "AMC_${alert.ticketId}"
                    alert.ticketId.isNotBlank() &&
                        (alert.type == "TICKET_NEW" || alert.type == "TICKET_AVAILABLE") -> "SVC_${alert.ticketId}"
                    else -> ""
                }
                val alreadyPushedFromPool = ticketPoolDedupKey.isNotBlank() &&
                    ReminderAlarmReceiver.hasPushedAlertKey(context, ticketPoolDedupKey)

                pushedKeys.add("NOTIF_${alert.id}")
                if (ticketPoolDedupKey.isNotBlank()) {
                    pushedKeys.add(ticketPoolDedupKey)
                }

                // Prevent duplicate 8:00 AM alarm push if local alarm already fired today
                val skipDuplicateWakeAlarm = isWakeAlarmPush && ReminderAlarmReceiver.hasWakeAlarmFiredToday(context)
                if (isWakeAlarmPush && !skipDuplicateWakeAlarm) {
                    ReminderAlarmReceiver.markWakeAlarmFiredToday(context)
                }

                val skipDisabledTicketPush = isTicketAlert && !ReminderAlarmReceiver.isTicketPushEnabled(context)
                if (!alreadyPushedFromPool && !skipDuplicateWakeAlarm && !skipDisabledTicketPush) {
                    val route = when {
                        isAttendanceAlert -> "ATTENDANCE"
                        alert.type.contains("REMINDER", ignoreCase = true) || isAlarm -> "REMINDERS"
                        isAmcTicketAlert -> "AMC_SUPPORT_PORTAL"
                        isTicketAlert -> "SERVICE_DESK"
                        else -> "REMINDERS"
                    }
                    ReminderAlarmReceiver.showPushAlertNotification(
                        context = context,
                        notifId = 5100 + ((alert.id.hashCode() and 0x0FFF) + idx),
                        title = alert.title.ifBlank { "Highway Eye Alert" },
                        message = alert.message.ifBlank { "Check your Highway Eye workspace." },
                        route = route,
                        isAlarm = isAlarm,
                        isTicketAlert = isTicketAlert,
                        isSpeedAlert = isSpeedAlert
                    )
                }
            }
            ReminderAlarmReceiver.markPushedAlertKeys(context, pushedKeys)
        }
    }

    var ticketPoolPrimed by remember(currentSessionUid) { mutableStateOf(false) }
    val seenOpenPoolKeys = remember(currentSessionUid) { mutableStateListOf<String>() }
    LaunchedEffect(serviceTicketsState, ticketsState, profile) {
        val active = profile ?: return@LaunchedEffect
        if (!active.active || (active.userRole != UserRole.ADMIN && active.userRole != UserRole.STAFF)) {
            return@LaunchedEffect
        }
        val svcList = (serviceTicketsState as? UiState.Success)?.data
        val legList = (ticketsState as? UiState.Success)?.data
        if (svcList == null && legList == null) return@LaunchedEffect

        data class TicketPushCandidate(
            val key: String,
            val title: String,
            val message: String,
            val createdSec: Long,
            val lat: Double = 0.0,
            val lng: Double = 0.0
        )
        val currentPool = buildList {
            svcList.orEmpty()
                .filter { it.assignedStaffUid.isBlank() && it.status in listOf("NEW", "AVAILABLE", "OPEN") }
                .forEach { t ->
                    val hasGps = t.latitude != 0.0 || t.longitude != 0.0
                    val gpsInfo = if (hasGps) " • GPS: ${"%.5f".format(t.latitude)}, ${"%.5f".format(t.longitude)}" else ""
                    val reachInfo = if (t.preferredAppointmentTime.isNotBlank()) " • Reach: ${t.preferredAppointmentTime}" else ""
                    add(
                        TicketPushCandidate(
                            key = "SVC_${t.id}",
                            title = "New Customer Ticket: ${t.ticketNumber.ifBlank { t.category }}",
                            message = "${t.customerName.ifBlank { "Customer" }} • ${t.address.ifBlank { t.category }}$reachInfo$gpsInfo — Tap to Navigate / Assign",
                            createdSec = t.createdAt?.seconds ?: 0L,
                            lat = t.latitude,
                            lng = t.longitude
                        )
                    )
                }
            legList.orEmpty()
                .filter { it.employeeId.isBlank() && it.status == "PENDING" }
                .forEach { t ->
                    add(
                        TicketPushCandidate(
                            key = "LEG_${t.id}",
                            title = "New Customer Ticket: ${t.title.ifBlank { t.category }}",
                            message = "${t.customerName.ifBlank { "Customer" }} • ${t.locationLabel.ifBlank { t.category }} — Tap to View / Assign",
                            createdSec = t.createdAt?.seconds ?: 0L,
                            lat = t.latitude,
                            lng = t.longitude
                        )
                    )
                }
        }

        val ticketsToPush = if (!ticketPoolPrimed) {
            // Never replay old open tickets on login: mark all existing pool items seen silently.
            val existingKeys = currentPool.map { it.key }
            seenOpenPoolKeys.addAll(existingKeys)
            ReminderAlarmReceiver.markPushedAlertKeys(context, existingKeys)
            ticketPoolPrimed = true
            emptyList()
        } else {
            val brandNew = currentPool.filter { cand ->
                val isAfterLogin = cand.createdSec == 0L || cand.createdSec >= (sessionLoginSec - 120L)
                isAfterLogin &&
                    cand.key !in seenOpenPoolKeys &&
                    !ReminderAlarmReceiver.hasPushedAlertKey(context, cand.key)
            }
            seenOpenPoolKeys.addAll(brandNew.map { it.key })
            brandNew
        }

        if (ticketsToPush.isNotEmpty() && ReminderAlarmReceiver.isTicketPushEnabled(context)) {
            val pushedPoolKeys = mutableListOf<String>()
            ticketsToPush.take(5).forEachIndexed { idx, item ->
                pushedPoolKeys.add(item.key)
                ReminderAlarmReceiver.showPushAlertNotification(
                    context = context,
                    notifId = 6100 + ((item.key.hashCode() and 0x0FFF) + idx),
                    title = item.title,
                    message = item.message,
                    route = if (item.key.startsWith("SVC_")) "SERVICE_DESK" else "TICKETS",
                    isAlarm = false,
                    isTicketAlert = true,
                    navLat = item.lat.takeIf { it != 0.0 || item.lng != 0.0 },
                    navLng = item.lng.takeIf { it != 0.0 || item.lat != 0.0 }
                )
            }
            ReminderAlarmReceiver.markPushedAlertKeys(context, pushedPoolKeys)
        } else if (ticketsToPush.isNotEmpty()) {
            ReminderAlarmReceiver.markPushedAlertKeys(context, ticketsToPush.map { it.key })
        }
    }

    var openAmcTicketCount by remember(currentSessionUid) { mutableIntStateOf(0) }
    var pendingAmcTicketCount by remember(currentSessionUid) { mutableIntStateOf(0) }
    var amcPoolPrimed by remember(currentSessionUid) { mutableStateOf(false) }
    val seenAmcKeys = remember(currentSessionUid) { mutableStateListOf<String>() }
    val isStaffOrAdminActive = profile?.let {
        it.active && (it.userRole == UserRole.ADMIN || it.userRole == UserRole.STAFF)
    } == true
    DisposableEffect(currentSessionUid, isStaffOrAdminActive) {
        if (currentSessionUid.isBlank() || !isStaffOrAdminActive) {
            return@DisposableEffect onDispose { }
        }
        val amcDb = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
        val reg = amcDb.collection("amc_tickets").addSnapshotListener { snap, err ->
            if (err != null || snap == null) return@addSnapshotListener
            val docs = snap.documents
            openAmcTicketCount = docs.count { (it.getString("status") ?: "Open") == "Open" }
            pendingAmcTicketCount = docs.count { (it.getString("status") ?: "") == "In Progress" }
            val openDocs = docs.filter { (it.getString("status") ?: "Open") == "Open" }
            val currentKeys = openDocs.map { "AMC_${it.id}" }
            if (!amcPoolPrimed) {
                // Prime existing AMC tickets silently on login so old alerts never replay
                seenAmcKeys.addAll(currentKeys)
                ReminderAlarmReceiver.markPushedAlertKeys(context, currentKeys)
                amcPoolPrimed = true
            } else {
                val brandNew = openDocs.filter { d ->
                    val key = "AMC_${d.id}"
                    val createdSec = d.getTimestamp("createdAt")?.seconds
                        ?: ((d.getLong("createdAtMs") ?: 0L) / 1000L)
                    val isAfterLogin = createdSec == 0L || createdSec >= (sessionLoginSec - 120L)
                    isAfterLogin && key !in seenAmcKeys && !ReminderAlarmReceiver.hasPushedAlertKey(context, key)
                }
                if (brandNew.isNotEmpty()) {
                    val pushedKeys = mutableListOf<String>()
                    brandNew.take(5).forEachIndexed { idx, d ->
                        val key = "AMC_${d.id}"
                        seenAmcKeys.add(key)
                        pushedKeys.add(key)
                        if (ReminderAlarmReceiver.isTicketPushEnabled(context)) {
                            val lat = d.getDouble("latitude") ?: 0.0
                            val lng = d.getDouble("longitude") ?: 0.0
                            val hasGps = lat != 0.0 || lng != 0.0
                            val gpsInfo = if (hasGps) " • GPS: ${"%.5f".format(lat)}, ${"%.5f".format(lng)}" else ""
                            val custName = d.getString("customerName").orEmpty().ifBlank { "AMC Customer" }
                            val category = d.getString("category").orEmpty().ifBlank { "AMC Support" }
                            ReminderAlarmReceiver.showPushAlertNotification(
                                context = context,
                                notifId = 7100 + ((key.hashCode() and 0x0FFF) + idx),
                                title = "New AMC Ticket: ${d.getString("ticketId").orEmpty().ifBlank { d.id }}",
                                message = "$custName • $category$gpsInfo — Tap to open AMC Tickets",
                                route = "AMC_SUPPORT_PORTAL",
                                isAlarm = false,
                                isTicketAlert = true,
                                navLat = lat.takeIf { hasGps },
                                navLng = lng.takeIf { hasGps }
                            )
                        }
                    }
                    ReminderAlarmReceiver.markPushedAlertKeys(context, pushedKeys)
                }
            }
        }
        onDispose { reg.remove() }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(profile?.isTemporary, profile?.active, profile?.tempAccessEnabled, profile?.tempExpiresAtMs) {
        val active = profile ?: return@LaunchedEffect
        if (!active.isTemporary) return@LaunchedEffect
        if (!active.isTempAccessCurrentlyValid()) {
            snackbarHostState.showSnackbar("Temporary staff session ended by Admin or expired. Signing out...")
            signOutUser(credentialManager = credentialManager, scope = scope)
            return@LaunchedEffect
        }
        val remainingMs = active.tempExpiresAtMs - System.currentTimeMillis()
        if (active.tempExpiresAtMs > 0L && remainingMs > 0L) {
            kotlinx.coroutines.delay(remainingMs)
            snackbarHostState.showSnackbar("Temporary staff session expired. Signing out...")
            signOutUser(credentialManager = credentialManager, scope = scope)
        }
    }
    LaunchedEffect(feedback) {
        val msg = feedback
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }
    LaunchedEffect(smartFeedback) {
        val msg = smartFeedback
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            smartViewModel.clearFeedback()
        }
    }
    LaunchedEffect(billingFeedback) {
        val msg = billingFeedback
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            billingIspViewModel.clearFeedback()
        }
    }

    // Live mobile APK presence heartbeat & real-time Admin online device count
    val presenceDb = remember(context) {
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppInForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, profile?.userId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    isAppInForeground = true
                    profile?.let { activeProfile ->
                        if (activeProfile.userId.isNotBlank()) {
                            scope.launch {
                                OnlineDevicePresenceTracker.sendHeartbeat(presenceDb, context, activeProfile, online = true)
                            }
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    profile?.let { activeProfile ->
                        if (activeProfile.userId.isNotBlank()) {
                            scope.launch {
                                OnlineDevicePresenceTracker.sendHeartbeat(presenceDb, context, activeProfile, online = false)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(profile?.userId, profile?.role, profile?.name, isAppInForeground) {
        val activeProfile = profile ?: return@LaunchedEffect
        if (activeProfile.userId.isBlank() || !isAppInForeground) return@LaunchedEffect
        while (isAppInForeground) {
            OnlineDevicePresenceTracker.sendHeartbeat(presenceDb, context, activeProfile, online = true)
            kotlinx.coroutines.delay(ONLINE_DEVICE_HEARTBEAT_MS)
        }
    }

    var onlineDevices by remember(currentSessionUid) { mutableStateOf<List<OnlineDevice>>(emptyList()) }
    var presenceError by remember(currentSessionUid) { mutableStateOf<String?>(null) }
    val isAdminActive = profile?.let { it.active && it.userRole == UserRole.ADMIN } == true
    DisposableEffect(currentSessionUid, isAdminActive) {
        if (currentSessionUid.isBlank() || !isAdminActive) {
            onlineDevices = emptyList()
            presenceError = null
            return@DisposableEffect onDispose { }
        }
        val reg = presenceDb.collection("online_devices").addSnapshotListener { snap, err ->
            if (err != null) {
                android.util.Log.w("OnlineDevicePresence", "Listener failed: ${err.message}", err)
                presenceError = err.message ?: "Unable to sync online devices"
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener
            presenceError = null
            onlineDevices = snap.documents.mapNotNull { OnlineDevicePresenceTracker.fromDocument(it) }
        }
        onDispose { reg.remove() }
    }

    val performSignOut: () -> Unit = {
        val activeProfile = profile
        if (activeProfile != null && activeProfile.userId.isNotBlank()) {
            scope.launch {
                OnlineDevicePresenceTracker.sendHeartbeat(presenceDb, context, activeProfile, online = false)
                signOutUser(credentialManager = credentialManager, scope = scope)
            }
        } else {
            signOutUser(credentialManager = credentialManager, scope = scope)
        }
    }

    when (val state = activationState) {
        is UiState.Loading -> {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Activating Highway Eye session...", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        is UiState.Error -> {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Account Activation Error", style = MaterialTheme.typography.titleLarge)
                            Text(state.message, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { viewModel.activateProfile() }) { Text("Retry") }
                                OutlinedButton(onClick = performSignOut) { Text("Logout") }
                            }
                        }
                    }
                }
            }
        }
        is UiState.Success -> {
            when (val result = state.data) {
                is ProfileActivationResult.StaffAuthorizationRequired -> {
                    val isGmail = result.email.endsWith("@gmail.com", ignoreCase = true)
                    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
                        Box(
                            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.widthIn(max = 480.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Staff / Accounts Authorization Required", style = MaterialTheme.typography.headlineSmall)
                                    TricolourAccentBar()
                                    Text(
                                        text = stringResource(R.string.error_staff_not_authorized),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (!isGmail) {
                                        Text(
                                            text = "Only Admin-authorized @gmail.com IDs can log in as Staff or Accounts.",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        text = "Signed in email: ${result.email}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Button(
                                        onClick = { viewModel.activateProfile(UserRole.STAFF) },
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Check Staff Authorization Again") }
                                    FilledTonalButton(
                                        onClick = { viewModel.activateProfile(UserRole.ACCOUNTS) },
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Check Accounts Authorization Again") }
                                    OutlinedButton(
                                        onClick = { viewModel.activateProfile(UserRole.CUSTOMER) },
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Continue as Customer Instead") }
                                    TextButton(
                                        onClick = performSignOut,
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Sign Out & Switch Account") }
                                }
                            }
                        }
                    }
                }
                is ProfileActivationResult.Deactivated -> {
                    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
                        Box(
                            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Card(shape = RoundedCornerShape(20.dp)) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Account Deactivated", style = MaterialTheme.typography.headlineSmall)
                                    Text(
                                        "Your ${result.role} account is currently inactive. Please contact your Administrator.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Button(onClick = performSignOut) { Text("Logout") }
                                }
                            }
                        }
                    }
                }
                is ProfileActivationResult.Activated -> {
                    val activeProfile = profile ?: result.profile
                    AuthenticatedWorkspace(
                        profile = activeProfile,
                        metrics = metrics,
                        users = (usersState as? UiState.Success)?.data.orEmpty(),
                        staffRegistry = (registryState as? UiState.Success)?.data.orEmpty(),
                        attendance = (attendanceState as? UiState.Success)?.data.orEmpty(),
                        tickets = (ticketsState as? UiState.Success)?.data.orEmpty(),
                        fiberCuts = (fiberCutsState as? UiState.Success)?.data.orEmpty(),
                        inventory = (inventoryState as? UiState.Success)?.data.orEmpty(),
                        materials = (materialsState as? UiState.Success)?.data.orEmpty(),
                        upiConfig = upiConfig,
                        expenses = (expensesState as? UiState.Success)?.data.orEmpty(),
                        payments = (paymentsState as? UiState.Success)?.data.orEmpty(),
                        leaves = (leavesState as? UiState.Success)?.data.orEmpty(),
                        isSubmitting = isSubmitting || smartBusy,
                        snackbarHostState = snackbarHostState,
                        viewModel = viewModel,
                        smartViewModel = smartViewModel,
                        billingIspViewModel = billingIspViewModel,
                        stockViewModel = stockViewModel,
                        initialDeepLinkRoute = initialDeepLinkRoute,
                        openAmcTicketCount = openAmcTicketCount,
                        pendingAmcTicketCount = pendingAmcTicketCount,
                        onlineDevices = onlineDevices,
                        presenceError = presenceError,
                        onSignOut = performSignOut,
                        onLocalFeedback = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedWorkspace(
    profile: UserProfile,
    metrics: DashboardMetrics,
    users: List<UserProfile>,
    staffRegistry: List<StaffRegistryEntry>,
    attendance: List<AttendanceRecord>,
    tickets: List<ServiceTicket>,
    fiberCuts: List<FiberCutReport>,
    inventory: List<InventoryItem>,
    materials: List<MaterialRequest>,
    upiConfig: UpiConfig,
    expenses: List<ExpenseRecord>,
    payments: List<PaymentRecord>,
    leaves: List<LeaveRequest>,
    isSubmitting: Boolean,
    snackbarHostState: SnackbarHostState,
    viewModel: HighwayEyeViewModel,
    smartViewModel: SmartOperationsViewModel,
    billingIspViewModel: BillingAndIspViewModel,
    initialDeepLinkRoute: String?,
    onSignOut: () -> Unit,
    onLocalFeedback: (String) -> Unit,
    stockViewModel: StockViewModel? = null,
    openAmcTicketCount: Int = 0,
    pendingAmcTicketCount: Int = 0,
    onlineDevices: List<OnlineDevice> = emptyList(),
    presenceError: String? = null
) {
    val context = LocalContext.current
    val isCustomerOnly = isCustomerServiceDeskOnly(profile.userRole)
    val isStaffOrAdminActive = profile.active &&
        (profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.STAFF)
    var currentTab by remember(profile.userId, profile.role) { mutableStateOf(MainTab.OVERVIEW) }
    var activeModule by remember(profile.userId, profile.role) {
        mutableStateOf<AppModule?>(if (isCustomerOnly) AppModule.SERVICE_DESK else null)
    }
    var focusedStaffUid by remember { mutableStateOf<String?>(null) }
    var focusedTicketId by remember { mutableStateOf<String?>(null) }
    var pendingQrTicketPrefill by remember { mutableStateOf<ScannedQrTicketData?>(null) }
    var pendingBillingDocType by remember { mutableStateOf<GstDocumentType?>(null) }
    val companyConfig by smartViewModel.companyConfigState.collectAsStateWithLifecycle()
    val speedAlertPolicy by viewModel.speedAlertPolicyState.collectAsStateWithLifecycle()

    val onTrackEmployeeLocation: (String) -> Unit = { uid ->
        if (!isCustomerOnly && uid.isNotBlank()) {
            focusedTicketId = null
            focusedStaffUid = uid
            activeModule = null
            currentTab = MainTab.MAP
        }
    }
    val onShowTicketOnMap: (CustomerServiceTicket) -> Unit = { ticket ->
        if (!isCustomerOnly && (ticket.latitude != 0.0 || ticket.longitude != 0.0)) {
            focusedStaffUid = null
            focusedTicketId = ticket.id.ifBlank { ticket.ticketNumber }
            activeModule = null
            currentTab = MainTab.MAP
        }
    }

    val navigateByRoute: (String) -> Unit = { routeKey ->
        if (isCustomerOnly) {
            activeModule = AppModule.SERVICE_DESK
        } else {
            when (routeKey) {
                "REMINDERS" -> activeModule = AppModule.REMINDERS
                "ATTENDANCE" -> activeModule = AppModule.ATTENDANCE
                "SERVICE_DESK" -> activeModule = AppModule.SERVICE_DESK
                "AMC_SUPPORT_PORTAL" -> activeModule = AppModule.AMC_SUPPORT_PORTAL
                "MOU_PROFORMA" -> activeModule = AppModule.MOU_PROFORMA
                "TICKETS" -> activeModule = AppModule.TICKETS
                "WHATSAPP_BUSINESS_TICKET" -> activeModule = AppModule.WHATSAPP_BUSINESS_TICKET
                "BARCODE_MATERIALS" -> activeModule = AppModule.BARCODE_MATERIALS
                "BARCODE_BILLING" -> activeModule = AppModule.BARCODE_BILLING
                "STOCK_MANAGEMENT" -> activeModule = AppModule.STOCK_MANAGEMENT
                "CAMERA_SCANNER" -> activeModule = AppModule.CAMERA_SCANNER
                "REMOTE_SUPPORT" -> activeModule = AppModule.REMOTE_SUPPORT
                "LOCAL_NETWORK" -> activeModule = AppModule.LOCAL_NETWORK
                "DOMAIN_APK_ACCESS" -> activeModule = AppModule.DOMAIN_APK_ACCESS
                "CUSTOMER_QR_PORTAL" -> activeModule = AppModule.QR_ACCESS
                "QR_ACCESS" -> activeModule = AppModule.QR_ACCESS
                "OFFLINE_MAPS" -> activeModule = AppModule.OFFLINE_MAPS
                "MAP" -> {
                    activeModule = null
                    currentTab = MainTab.MAP
                }
            }
        }
    }

    LaunchedEffect(initialDeepLinkRoute, isCustomerOnly) {
        if (isCustomerOnly) {
            activeModule = AppModule.SERVICE_DESK
        } else if (!initialDeepLinkRoute.isNullOrBlank()) {
            navigateByRoute(initialDeepLinkRoute)
        }
    }

    BackHandler(enabled = !isCustomerOnly && activeModule != null) {
        activeModule = null
    }

    val staffUsers = remember(users) { users.filter { it.role == "STAFF" && it.active } }
    val customerUsers = remember(users) { users.filter { it.role == "CUSTOMER" } }

    val activeMyShift = remember(attendance, profile.userId) {
        attendance.firstOrNull { it.userId == profile.userId && it.status == "CHECKED_IN" }
    }
    var standaloneSpeedGuardEnabled by remember(profile.userId, profile.role) {
        mutableStateOf(OdometerBackgroundStateStore.isStandaloneSpeedGuardEnabled(context, profile.role))
    }
    val onToggleStandaloneSpeedGuard: (Boolean) -> Unit = { enabled ->
        standaloneSpeedGuardEnabled = enabled
        OdometerBackgroundStateStore.setStandaloneSpeedGuardEnabled(context, enabled)
        if (enabled) {
            val started = com.example.location.OdometerForegroundService.startStandaloneSpeedGuard(
                context = context,
                profile = profile,
                policy = speedAlertPolicy
            )
            if (started) {
                onLocalFeedback("Background Monitor & >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard active")
            } else {
                onLocalFeedback("Background mode enabled — grant location permission to start GPS monitoring")
            }
        } else {
            if (activeMyShift == null) {
                com.example.location.OdometerForegroundService.stopTracking(context)
            }
            onLocalFeedback("Background >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard paused")
        }
    }
    val (liveTelemetry, requestLocationPerm) = rememberLiveDutyGpsTelemetry(
        activeShift = activeMyShift,
        speedAlertPolicy = speedAlertPolicy,
        userRole = profile.role,
        currentUserProfile = profile,
        standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
        onPersistTelemetry = { shiftId, distKm, liveLat, liveLng, spd, maxSpd ->
            viewModel.updateShiftTelemetry(shiftId, distKm, liveLat, liveLng, spd, maxSpd)
        },
        onOverspeedExceeded = { shift, spd, liveLat, liveLng, distKm, stepLabel, thresholdKmh ->
            ReminderAlarmReceiver.showPushAlertNotification(
                context = context,
                notifId = 7300 + thresholdKmh,
                title = "$stepLabel Overspeed: ${spd.toInt()} km/h",
                message = "Speed ${spd.toInt()} km/h exceeded $thresholdKmh km/h limit! Slow down — Admin alerted.",
                route = "ATTENDANCE",
                isAlarm = true,
                isSpeedAlert = true
            )
            viewModel.reportSpeedAlert(shift.id, spd, liveLat, liveLng, distKm, stepLabel, thresholdKmh)
            onLocalFeedback("$stepLabel: ${spd.toInt()} km/h (> $thresholdKmh km/h). Admin alerted!")
        },
        onGpsDisabledWhileCheckedIn = { shift, reason ->
            val lastLat = shift.liveLatitude.takeIf { it != 0.0 } ?: shift.checkInLat
            val lastLng = shift.liveLongitude.takeIf { it != 0.0 } ?: shift.checkInLng
            viewModel.reportGpsDisabledAlert(shift.id, reason, lastLat, lastLng)
            onLocalFeedback("GPS Disabled! Admin has been notified.")
        }
    )
    val staffLocations by viewModel.staffLocationsState.collectAsStateWithLifecycle()
    val mapConfig by viewModel.mapConfigState.collectAsStateWithLifecycle()
    val connectivityObserver = remember(context) { NetworkConnectivityObserver(context) }
    val offlineMapRepo = remember(context, connectivityObserver) {
        OfflineMapRepository(context = context, connectivityObserver = connectivityObserver)
    }
    DisposableEffect(connectivityObserver) {
        onDispose { connectivityObserver.unregister() }
    }
    var autoCheckedOutShiftId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeMyShift?.id, activeMyShift?.checkInTimeMs) {
        val shift = activeMyShift ?: return@LaunchedEffect
        if (shift.checkInTimeMs <= 0L || autoCheckedOutShiftId == shift.id) return@LaunchedEffect
        val targetOutMs = nextDailyAutoCheckoutTimeMs(shift.checkInTimeMs)
        val remainingMs = targetOutMs - System.currentTimeMillis()
        if (remainingMs > 0L) {
            kotlinx.coroutines.delay(remainingMs)
        }
        if (autoCheckedOutShiftId != shift.id && isShiftAutoCheckoutDue(shift.checkInTimeMs)) {
            autoCheckedOutShiftId = shift.id
            val outLat = liveTelemetry.liveLatitude.takeIf { it != 0.0 }
                ?: shift.liveLatitude.takeIf { it != 0.0 }
                ?: shift.checkInLat
            val outLng = liveTelemetry.liveLongitude.takeIf { it != 0.0 }
                ?: shift.liveLongitude.takeIf { it != 0.0 }
                ?: shift.checkInLng
            val finalDistKm = maxOf(shift.gpsDistanceKm, liveTelemetry.gpsTripDistanceKm)
            val finalMaxSpeedKmh = maxOf(shift.maxSpeedKmh, liveTelemetry.maxSpeedKmh)
            viewModel.autoCheckOut(
                attendanceId = shift.id,
                lat = outLat,
                lng = outLng,
                gpsDistanceKm = finalDistKm,
                maxSpeedKmh = finalMaxSpeedKmh
            )
            smartViewModel.notifyCheckoutCompleted()
            if (!standaloneSpeedGuardEnabled) {
                OdometerForegroundService.stopTracking(context)
            }
            ReminderAlarmReceiver.showPushAlertNotification(
                context = context,
                notifId = 8100 + (shift.id.hashCode() and 0x0FFF),
                title = "9:00 PM Daily Auto Check-Out",
                message = "${profile.name}, your shift was automatically checked out at 9:00 PM IST.",
                route = "ATTENDANCE",
                isAlarm = false
            )
            onLocalFeedback("9:00 PM IST reached — Auto Checked Out safely.")
        }
    }
    LaunchedEffect(profile?.userId, profile?.userRole, staffUsers.size, attendance.size) {
        if (profile?.userRole == UserRole.ADMIN && staffUsers.isNotEmpty()) {
            viewModel.runDailyAttendanceAutomation(staffUsers, attendance)
        }
    }
    val notificationsState by smartViewModel.notificationsState.collectAsStateWithLifecycle()
    val allNotifications = remember(notificationsState) {
        (notificationsState as? UiState.Success)?.data.orEmpty()
    }
    val speedAlerts = remember(allNotifications) {
        allNotifications.filter { it.type == "SPEED_ALERT" }
    }
    val gpsDisabledAlerts = remember(allNotifications) {
        allNotifications.filter { it.type == "GPS_DISABLED_ALERT" }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = NavyBlue,
                        titleContentColor = IndianWhite,
                        navigationIconContentColor = IndianWhite,
                        actionIconContentColor = Saffron
                    ),
                    navigationIcon = {
                        if (!isCustomerOnly && activeModule != null) {
                            IconButton(
                                onClick = { activeModule = null },
                                modifier = Modifier.testTag("back_from_module_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to overview"
                                )
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = resolveEffectiveModuleForRole(profile.userRole, activeModule)?.title
                                    ?: stringResource(R.string.brand_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = buildString {
                                    append(profile.userRole.label)
                                    if (profile.isTemporary) append(" (TEMP)")
                                    append(" • ")
                                    append(profile.employeeId)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Saffron
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("topbar_logout_button")
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = "Logout")
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail && shouldShowMainNavChrome(profile.userRole, activeModule)) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val icon = when (tab) {
                                MainTab.OVERVIEW -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
                                MainTab.MAP -> if (selected) Icons.Filled.Map else Icons.Outlined.Map
                                MainTab.TICKETS -> if (selected) Icons.Filled.ConfirmationNumber else Icons.Outlined.ConfirmationNumber
                                MainTab.ACCOUNT -> if (selected) Icons.Filled.QrCode2 else Icons.Outlined.QrCode2
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (useRail && shouldShowMainNavChrome(profile.userRole, activeModule)) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val icon = when (tab) {
                                MainTab.OVERVIEW -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
                                MainTab.MAP -> if (selected) Icons.Filled.Map else Icons.Outlined.Map
                                MainTab.TICKETS -> if (selected) Icons.Filled.ConfirmationNumber else Icons.Outlined.ConfirmationNumber
                                MainTab.ACCOUNT -> if (selected) Icons.Filled.QrCode2 else Icons.Outlined.QrCode2
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.fillMaxSize().widthIn(max = 840.dp)) {
                        val module = resolveEffectiveModuleForRole(profile.userRole, activeModule)
                        val offices by smartViewModel.officesState.collectAsStateWithLifecycle()
                        val serviceTicketsState by smartViewModel.serviceTicketsState.collectAsStateWithLifecycle()
                        val serviceTickets = (serviceTicketsState as? UiState.Success)?.data.orEmpty()
                        if (module != null) {
                            when (module) {
                                AppModule.CAMERA_SCANNER,
                                AppModule.REMOTE_SUPPORT,
                                AppModule.STOCK_MANAGEMENT,
                                AppModule.BARCODE_MATERIALS,
                                AppModule.BARCODE_BILLING,
                                AppModule.WHATSAPP_BUSINESS_TICKET,
                                AppModule.SUPER_PHONE_API,
                                AppModule.LOCAL_NETWORK,
                                AppModule.REMINDERS,
                                AppModule.SERVICE_DESK,
                                AppModule.AMC_SUPPORT_PORTAL,
                                AppModule.MOU_PROFORMA,
                                AppModule.AI_DASHBOARD,
                                AppModule.SALARY_PAYROLL,
                                AppModule.COMPANY_OFFICES -> {
                                    if (module == AppModule.SERVICE_DESK && isStaffOrAdminActive) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            AmcTicketsShortcutBanner(
                                                newCount = openAmcTicketCount,
                                                pendingCount = pendingAmcTicketCount,
                                                onOpen = { activeModule = AppModule.AMC_SUPPORT_PORTAL },
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                                SmartModuleRouter(
                                                    module = module,
                                                    profile = profile,
                                                    users = users,
                                                    attendance = attendance,
                                                    expenses = expenses,
                                                    smartViewModel = smartViewModel,
                                                    billingIspViewModel = billingIspViewModel,
                                                    onOpenModule = { activeModule = it },
                                                    onUpdateOwnWhatsAppPhone = viewModel::updateOwnWhatsAppPhone,
                                                    onTrackEmployeeLocation = onTrackEmployeeLocation,
                                                    onFeedback = onLocalFeedback,
                                                    prefillQrData = pendingQrTicketPrefill,
                                                    onClearPrefillQr = { pendingQrTicketPrefill = null },
                                                    onShowTicketOnMap = onShowTicketOnMap,
                                                    stockViewModel = stockViewModel,
                                                    onCloseModule = { activeModule = null },
                                                    initialBillingDocType = pendingBillingDocType,
                                                    onClearInitialBillingDocType = { pendingBillingDocType = null }
                                                )
                                            }
                                        }
                                    } else {
                                        SmartModuleRouter(
                                            module = module,
                                            profile = profile,
                                            users = users,
                                            attendance = attendance,
                                            expenses = expenses,
                                            smartViewModel = smartViewModel,
                                            billingIspViewModel = billingIspViewModel,
                                            onOpenModule = { activeModule = it },
                                            onUpdateOwnWhatsAppPhone = viewModel::updateOwnWhatsAppPhone,
                                            onTrackEmployeeLocation = onTrackEmployeeLocation,
                                            onFeedback = onLocalFeedback,
                                            prefillQrData = pendingQrTicketPrefill,
                                            onClearPrefillQr = { pendingQrTicketPrefill = null },
                                            onShowTicketOnMap = onShowTicketOnMap,
                                            stockViewModel = stockViewModel,
                                            onCloseModule = { activeModule = null },
                                            initialBillingDocType = pendingBillingDocType,
                                            onClearInitialBillingDocType = { pendingBillingDocType = null }
                                        )
                                    }
                                }
                                AppModule.EMPLOYEES -> StaffManagementScreen(
                                    staffRegistry = staffRegistry,
                                    users = users,
                                    isSubmitting = isSubmitting,
                                    onRegisterStaff = viewModel::registerStaff,
                                    onToggleRegistryActive = viewModel::toggleStaffRegistryActive,
                                    onToggleUserActive = viewModel::toggleUserActive,
                                    onRemoveStaffInvite = viewModel::removeStaffInvite,
                                    onRemoveUser = viewModel::removeEmployee,
                                    onTrackEmployeeLocation = onTrackEmployeeLocation,
                                    onRegisterStaffWithTemp = { email, name, phone, empId, dept, isTemp, hrs, label ->
                                        viewModel.registerStaff(
                                            email = email,
                                            name = name,
                                            phone = phone,
                                            employeeId = empId,
                                            department = dept,
                                            isTemporary = isTemp,
                                            tempDurationHours = hrs,
                                            tempSessionLabel = label
                                        )
                                    },
                                    onSetTempLoginState = viewModel::setTemporaryStaffLoginState,
                                    onLogoutAllTempStaff = {
                                        viewModel.logoutAllTemporaryStaff(staffRegistry, users)
                                    },
                                    attendance = attendance,
                                    onAssignEmployeeRole = viewModel::assignEmployeeRole
                                )
                                AppModule.ATTENDANCE -> AttendanceScreen(
                                    profile = profile,
                                    records = attendance,
                                    offices = offices,
                                    assignedTickets = serviceTickets.filter {
                                        profile.userRole == UserRole.ADMIN || it.assignedStaffUid == profile.userId
                                    },
                                    staffUsers = staffUsers,
                                    leaves = leaves,
                                    speedAlerts = speedAlerts,
                                    gpsDisabledAlerts = gpsDisabledAlerts,
                                    liveTelemetry = liveTelemetry,
                                    speedAlertPolicy = speedAlertPolicy,
                                    isSubmitting = isSubmitting,
                                    onCheckIn = { lat, lng, addr, note, locType, siteId, dist, geoStatus, isMock, startOdo, gpsVerified ->
                                        viewModel.checkIn(
                                            lat = lat,
                                            lng = lng,
                                            address = addr,
                                            selfieNote = note,
                                            locationType = locType,
                                            targetSiteId = siteId,
                                            distanceMeters = dist,
                                            geofenceStatus = geoStatus,
                                            mockLocationFlagged = isMock,
                                            startOdometerKm = startOdo,
                                            gpsVerified = gpsVerified,
                                            onSuccess = { smartViewModel.notifyCheckInLiveTracking() }
                                        )
                                    },
                                    onCheckOut = { attId, lat, lng, addr, gpsKm, maxSpd ->
                                        viewModel.checkOut(attId, lat, lng, addr, gpsKm, maxSpd)
                                        smartViewModel.notifyCheckoutCompleted()
                                    },
                                    onAdminCorrectAttendance = viewModel::adminCorrectAttendance,
                                    onApproveAttendance = viewModel::approveAttendance,
                                    onAdminTakeStaffAttendance = viewModel::adminTakeStaffAttendance,
                                    onSaveSpeedAlertPolicy = viewModel::saveSpeedAlertPolicy,
                                    onToggleStaffSpeedAlert = viewModel::toggleStaffSpeedAlert,
                                    onRequestLocationPermission = requestLocationPerm,
                                    onMarkAlertRead = smartViewModel::markNotificationRead,
                                    onTrackEmployeeLocation = onTrackEmployeeLocation,
                                    standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                                    onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard,
                                    onAdminMarkAttendanceForDate = smartViewModel::adminSetAttendanceForDate,
                                    onClearGpsDisabledLogs = if (profile.userRole == UserRole.ADMIN) {
                                        {
                                            smartViewModel.clearAlertNotifications(
                                                gpsDisabledAlerts.map { it.id },
                                                "GPS disabled logs"
                                            )
                                        }
                                    } else null,
                                    onClearOverspeedLogs = if (profile.userRole == UserRole.ADMIN) {
                                        { shifts ->
                                            smartViewModel.clearAlertNotifications(
                                                speedAlerts.map { it.id },
                                                "overspeed alerts"
                                            )
                                            viewModel.clearOverspeedShiftLogs(shifts)
                                        }
                                    } else null,
                                    onCheckInWithMode = { lat, lng, addr, note, locType, siteId, dist, geoStatus, isMock, startOdo, gpsVerified, travelMode ->
                                        viewModel.checkIn(
                                            lat = lat,
                                            lng = lng,
                                            address = addr,
                                            selfieNote = note,
                                            locationType = locType,
                                            targetSiteId = siteId,
                                            distanceMeters = dist,
                                            geofenceStatus = geoStatus,
                                            mockLocationFlagged = isMock,
                                            startOdometerKm = startOdo,
                                            gpsVerified = gpsVerified,
                                            travelMode = travelMode,
                                            onSuccess = { smartViewModel.notifyCheckInLiveTracking() }
                                        )
                                    },
                                    onUpdateTravelMode = viewModel::updateAttendanceTravelMode,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.TICKETS -> TicketsScreen(
                                    profile = profile,
                                    tickets = tickets,
                                    staffMembers = staffUsers,
                                    isSubmitting = isSubmitting,
                                    onCreateTicket = viewModel::createTicket,
                                    onUpdateStatus = viewModel::updateTicketStatus,
                                    onUploadDailyWork = viewModel::uploadDailyTicketProgress,
                                    onAssignTicket = viewModel::assignTicket,
                                    onClaimTicket = viewModel::claimTicket,
                                    onFeedback = onLocalFeedback,
                                    companyName = companyConfig.companyName
                                )
                                AppModule.FIBER_CUTS -> FiberCutScreen(
                                    reports = fiberCuts,
                                    isSubmitting = isSubmitting,
                                    onCreateFiberCut = viewModel::createFiberCut,
                                    onMarkRestored = viewModel::markFiberCutRestored,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.INVENTORY -> InventoryModuleScreen(
                                    items = inventory,
                                    isSubmitting = isSubmitting,
                                    onAddItem = viewModel::addInventoryItem,
                                    onAdjustQty = viewModel::adjustInventoryQuantity,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.MATERIALS -> MaterialRequestsModuleScreen(
                                    role = profile.userRole,
                                    requests = materials,
                                    isSubmitting = isSubmitting,
                                    onCreate = viewModel::submitMaterialRequest,
                                    onUpdateStatus = viewModel::updateMaterialRequestStatus,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.EXPENSES, AppModule.GOOGLE_PAY -> ExpenseWorkspaceScreen(
                                    profile = profile,
                                    expenses = expenses,
                                    upiConfig = upiConfig,
                                    isSubmitting = isSubmitting,
                                    onSubmitExpense = viewModel::submitExpense,
                                    onAttachEvidence = viewModel::attachExpenseEvidence,
                                    onReviewExpense = viewModel::reviewExpense,
                                    onSaveUpiConfig = viewModel::saveUpiConfig,
                                    onFeedback = onLocalFeedback,
                                    startInUpiLauncher = module == AppModule.GOOGLE_PAY
                                )
                                AppModule.PAYMENTS -> PaymentsModuleScreen(
                                    role = profile.userRole,
                                    payments = payments,
                                    upiConfig = upiConfig,
                                    isSubmitting = isSubmitting,
                                    onCreatePayment = viewModel::submitPayment,
                                    onUpdateStatus = viewModel::updatePaymentStatus,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.LEAVES -> LeavesModuleScreen(
                                    role = profile.userRole,
                                    leaves = leaves,
                                    isSubmitting = isSubmitting,
                                    onCreateLeave = viewModel::submitLeaveRequest,
                                    onUpdateStatus = viewModel::updateLeaveStatus,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.QR_ACCESS -> {
                                    val custQrDir by smartViewModel.customerQrDirectory.collectAsStateWithLifecycle()
                                    val genCustQr by smartViewModel.generatedCustomerPortalQr.collectAsStateWithLifecycle()
                                    val custQrBusy by smartViewModel.isCustomerQrBusy.collectAsStateWithLifecycle()
                                    QrAccessScreen(
                                        profile = profile,
                                        customers = customerUsers,
                                        onVerifyCustomerQr = viewModel::verifyCustomerQr,
                                        onSignOut = onSignOut,
                                        onUpdateWhatsAppPhone = viewModel::updateOwnWhatsAppPhone,
                                        companyName = companyConfig.companyName,
                                        whatsappSupportPhone = companyConfig.whatsappSupportPhone,
                                        onRaiseTicketFromQrPrefill = { data ->
                                            pendingQrTicketPrefill = data
                                            activeModule = AppModule.SERVICE_DESK
                                        },
                                        onNavigateRoute = navigateByRoute,
                                        onFeedback = onLocalFeedback,
                                        customerQrDirectory = custQrDir,
                                        generatedCustomerPortalQr = genCustQr,
                                        isCustomerQrBusy = custQrBusy,
                                        onRefreshCustomerQrDirectory = smartViewModel::refreshCustomerQrDirectory,
                                        onGenerateCustomerPortalQr = smartViewModel::generateCustomerPortalQr,
                                        onRegenerateCustomerPortalQr = smartViewModel::regenerateCustomerPortalQr,
                                        onDeactivateCustomerPortalQr = smartViewModel::deactivateCustomerPortalQr
                                    )
                                }
                                AppModule.OFFLINE_MAPS -> OfflineMapsScreen(
                                    isAdmin = profile.userRole == UserRole.ADMIN,
                                    mapConfig = mapConfig,
                                    offlineMapRepo = offlineMapRepo,
                                    liveTelemetry = liveTelemetry,
                                    onSaveMapConfig = viewModel::saveMapConfig,
                                    onFeedback = onLocalFeedback
                                )
                                AppModule.DOMAIN_APK_ACCESS -> DomainAccessScreen(
                                    profile = profile,
                                    onNavigateRoute = navigateByRoute,
                                    onFeedback = onLocalFeedback
                                )
                            }
                        } else {
                            when (currentTab) {
                                MainTab.OVERVIEW -> {
                                    val liveStockAlerts = stockViewModel?.activeAlerts?.collectAsStateWithLifecycle()?.value.orEmpty()
                                    val liveGstDocsState by billingIspViewModel.gstDocumentsState.collectAsStateWithLifecycle()
                                    val liveGstDocs = remember(liveGstDocsState) {
                                        (liveGstDocsState as? UiState.Success)?.data.orEmpty()
                                    }
                                    OverviewScreen(
                                        profile = profile,
                                        metrics = metrics,
                                        attendance = attendance,
                                        tickets = tickets,
                                        onOpenModule = { activeModule = it },
                                        onOpenMap = { currentTab = MainTab.MAP },
                                        serviceTickets = serviceTickets,
                                        onClaimServiceTicket = smartViewModel::claimAvailableTicket,
                                        onClaimLegacyTicket = viewModel::claimTicket,
                                        isSubmitting = isSubmitting,
                                        companyName = companyConfig.companyName,
                                        whatsappSupportPhone = companyConfig.whatsappSupportPhone,
                                        onRaiseTicketFromQrPrefill = { data ->
                                            pendingQrTicketPrefill = data
                                            activeModule = AppModule.SERVICE_DESK
                                        },
                                        liveTelemetry = liveTelemetry,
                                        speedAlertPolicy = speedAlertPolicy,
                                        gpsDisabledAlerts = gpsDisabledAlerts,
                                        speedAlerts = speedAlerts,
                                        onRequestLocationPermission = requestLocationPerm,
                                        onMarkAlertRead = smartViewModel::markNotificationRead,
                                        onTrackEmployeeLocation = onTrackEmployeeLocation,
                                        onNavigateRoute = navigateByRoute,
                                        standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                                        onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard,
                                        onFeedback = onLocalFeedback,
                                        stockAlerts = liveStockAlerts,
                                        staffRegistry = staffRegistry,
                                        users = users,
                                        onSignOutTempSession = onSignOut,
                                        onGenerateEstimation = {
                                            pendingBillingDocType = GstDocumentType.ESTIMATE_QUOTATION
                                            activeModule = AppModule.BARCODE_BILLING
                                        },
                                        onGenerateInvoice = {
                                            pendingBillingDocType = GstDocumentType.GST_TAX_INVOICE
                                            activeModule = AppModule.BARCODE_BILLING
                                        },
                                        gstDocuments = liveGstDocs,
                                        payments = payments,
                                        onlineDevices = onlineDevices,
                                        presenceError = presenceError,
                                        serviceTicketsError = (serviceTicketsState as? UiState.Error)?.message,
                                        onClearGpsDisabledLogs = if (profile.userRole == UserRole.ADMIN) {
                                            {
                                                smartViewModel.clearAlertNotifications(
                                                    gpsDisabledAlerts.map { it.id },
                                                    "GPS disabled logs"
                                                )
                                            }
                                        } else null,
                                        onClearOverspeedLogs = if (profile.userRole == UserRole.ADMIN) {
                                            {
                                                val overspeedShifts = attendance.filter {
                                                    it.maxSpeedKmh > speedAlertPolicy.step2AlertKmh || it.overspeedCount > 0
                                                }
                                                smartViewModel.clearAlertNotifications(
                                                    speedAlerts.map { it.id },
                                                    "overspeed alerts"
                                                )
                                                viewModel.clearOverspeedShiftLogs(overspeedShifts)
                                            }
                                        } else null
                                    )
                                }
                                MainTab.MAP -> FieldMapScreen(
                                    fiberCuts = fiberCuts,
                                    tickets = tickets,
                                    attendance = attendance,
                                    liveTelemetry = liveTelemetry,
                                    currentUserId = profile.userId,
                                    isAdmin = profile.userRole == UserRole.ADMIN,
                                    staffLocations = staffLocations,
                                    serviceTickets = serviceTickets,
                                    offices = offices,
                                    mapConfig = mapConfig,
                                    offlineMapRepo = offlineMapRepo,
                                    focusedStaffUid = focusedStaffUid,
                                    staffUsers = staffUsers,
                                    onFocusStaff = { focusedStaffUid = it },
                                    onClearFocusedStaff = { focusedStaffUid = null },
                                    onOpenOfflineMaps = { activeModule = AppModule.OFFLINE_MAPS },
                                    onRequestLocationPermission = requestLocationPerm,
                                    focusedTicketId = focusedTicketId,
                                    onClearFocusedTicket = { focusedTicketId = null },
                                    speedAlerts = speedAlerts,
                                    speedAlertPolicy = speedAlertPolicy,
                                    onSaveSpeedAlertPolicy = { newPolicy ->
                                        viewModel.saveSpeedAlertPolicy(newPolicy)
                                        onLocalFeedback(
                                            if (newPolicy.speedAlertsEnabled) {
                                                "Overspeed alerts enabled (${newPolicy.step1WarningKmh}/${newPolicy.step2AlertKmh}/${newPolicy.step3CriticalKmh} km/h)"
                                            } else {
                                                "Overspeed alerts paused"
                                            }
                                        )
                                    },
                                    standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                                    onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard,
                                    onClearOverspeedLogs = if (profile.userRole == UserRole.ADMIN) {
                                        {
                                            val overspeedShifts = attendance.filter {
                                                it.maxSpeedKmh > speedAlertPolicy.step2AlertKmh || it.overspeedCount > 0
                                            }
                                            smartViewModel.clearAlertNotifications(
                                                speedAlerts.map { it.id },
                                                "overspeed alerts"
                                            )
                                            viewModel.clearOverspeedShiftLogs(overspeedShifts)
                                            onLocalFeedback("Overspeed logs cleared.")
                                        }
                                    } else null
                                )
                                MainTab.TICKETS -> Column(modifier = Modifier.fillMaxSize()) {
                                    if (isStaffOrAdminActive) {
                                        AmcTicketsShortcutBanner(
                                            newCount = openAmcTicketCount,
                                            pendingCount = pendingAmcTicketCount,
                                            onOpen = { activeModule = AppModule.AMC_SUPPORT_PORTAL },
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        TicketsScreen(
                                            profile = profile,
                                            tickets = tickets,
                                            staffMembers = staffUsers,
                                            isSubmitting = isSubmitting,
                                            onCreateTicket = viewModel::createTicket,
                                            onUpdateStatus = viewModel::updateTicketStatus,
                                            onUploadDailyWork = viewModel::uploadDailyTicketProgress,
                                            onAssignTicket = viewModel::assignTicket,
                                            onClaimTicket = viewModel::claimTicket,
                                            onFeedback = onLocalFeedback,
                                            companyName = companyConfig.companyName
                                        )
                                    }
                                }
                                MainTab.ACCOUNT -> {
                                    val custQrDir by smartViewModel.customerQrDirectory.collectAsStateWithLifecycle()
                                    val genCustQr by smartViewModel.generatedCustomerPortalQr.collectAsStateWithLifecycle()
                                    val custQrBusy by smartViewModel.isCustomerQrBusy.collectAsStateWithLifecycle()
                                    QrAccessScreen(
                                        profile = profile,
                                        customers = customerUsers,
                                        onVerifyCustomerQr = viewModel::verifyCustomerQr,
                                        onSignOut = onSignOut,
                                        onUpdateWhatsAppPhone = viewModel::updateOwnWhatsAppPhone,
                                        companyName = companyConfig.companyName,
                                        whatsappSupportPhone = companyConfig.whatsappSupportPhone,
                                        onRaiseTicketFromQrPrefill = { data ->
                                            pendingQrTicketPrefill = data
                                            activeModule = AppModule.SERVICE_DESK
                                        },
                                        onNavigateRoute = navigateByRoute,
                                        onFeedback = onLocalFeedback,
                                        customerQrDirectory = custQrDir,
                                        generatedCustomerPortalQr = genCustQr,
                                        isCustomerQrBusy = custQrBusy,
                                        onRefreshCustomerQrDirectory = smartViewModel::refreshCustomerQrDirectory,
                                        onGenerateCustomerPortalQr = smartViewModel::generateCustomerPortalQr,
                                        onRegenerateCustomerPortalQr = smartViewModel::regenerateCustomerPortalQr,
                                        onDeactivateCustomerPortalQr = smartViewModel::deactivateCustomerPortalQr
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

@Composable
private fun AmcTicketsShortcutBanner(
    newCount: Int,
    pendingCount: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("open_amc_tickets_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.VerifiedUser,
                    contentDescription = "AMC Tickets",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Column {
                    Text(
                        text = "AMC Tickets (Separate)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "New: $newCount • Pending: $pendingCount • GPS & Photo verified",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
            FilledTonalButton(
                onClick = onOpen,
                modifier = Modifier.heightIn(min = 48.dp).testTag("open_amc_tickets_btn")
            ) {
                Text("Open")
            }
        }
    }
}
