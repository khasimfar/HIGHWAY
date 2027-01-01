package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AttendanceRecord
import com.example.data.HighwayEyeRepository
import com.example.data.nextDailyAutoCheckoutTimeMs
import com.example.data.SpeedAlertPolicy
import com.example.data.TravelMode
import com.example.data.UserProfile
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderScheduler
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class OdometerForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var fusedClient: FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var gpsStateReceiver: BroadcastReceiver? = null
    private var gpsPollJob: Job? = null
    private var autoCheckOutJob: Job? = null

    private var activeShiftId: String = ""
    private var activeCheckInTimeMs: Long = 0L
    private var activeUserId: String = ""
    private var activeEmployeeId: String = ""
    private var activeEmployeeName: String = ""
    private var activeUserRole: String = "STAFF"
    private var activeTravelMode: String = "BIKE"
    private var isStandaloneGuard: Boolean = false
    private var lastKnownLat: Double = 0.0
    private var lastKnownLng: Double = 0.0
    private var currentPolicy: SpeedAlertPolicy = SpeedAlertPolicy()

    private val gpsAlertTracker = GpsDisableAlertTracker()
    private var processor: DutyOdometerProcessor? = null
    private var repository: HighwayEyeRepository? = null
    private var firestore: FirebaseFirestore? = null
    private var ticketAlertListener: ListenerRegistration? = null
    private var ticketPoolPrimed: Boolean = false
    private val seenTicketIds = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.ensureNotificationChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        if (runCatching { FirebaseApp.getApps(this).isNotEmpty() }.getOrDefault(false)) {
            runCatching {
                val dbId = getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                firestore = db
                repository = HighwayEyeRepository(db, Firebase.auth)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_TRACKING -> {
                val wasStandalone = isStandaloneGuard || OdometerBackgroundStateStore.isSavedStandalone(this)
                OdometerBackgroundStateStore.clearActiveSession(this)
                if (wasStandalone) {
                    OdometerBackgroundStateStore.setStandaloneSpeedGuardEnabled(this, false)
                }
                stopLocationTracking()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val savedSession = if (intent?.getStringExtra(EXTRA_SHIFT_ID).isNullOrBlank()) {
            OdometerBackgroundStateStore.loadActiveSession(this)
        } else {
            null
        }

        val shiftId = intent?.getStringExtra(EXTRA_SHIFT_ID)?.takeIf { it.isNotBlank() }
            ?: savedSession?.shiftId.orEmpty()
        if (shiftId.isBlank()) {
            if (activeShiftId.isBlank()) {
                stopSelf()
                return START_NOT_STICKY
            }
            return START_STICKY
        }

        val shiftChanged = shiftId != activeShiftId
        activeShiftId = shiftId
        isStandaloneGuard = (intent?.getBooleanExtra(EXTRA_STANDALONE_GUARD, false) ?: savedSession?.standaloneGuard ?: false) ||
            shiftId.startsWith(STANDALONE_GUARD_PREFIX)
        activeCheckInTimeMs = intent?.getLongExtra(EXTRA_CHECKIN_TIME_MS, 0L)?.takeIf { it > 0L }
            ?: savedSession?.checkInTimeMs
            ?: 0L
        activeUserId = intent?.getStringExtra(EXTRA_USER_ID)?.takeIf { it.isNotBlank() }
            ?: savedSession?.userId.orEmpty()
        activeEmployeeId = intent?.getStringExtra(EXTRA_EMPLOYEE_ID)?.takeIf { it.isNotBlank() }
            ?: savedSession?.employeeId.orEmpty()
        activeEmployeeName = (intent?.getStringExtra(EXTRA_EMPLOYEE_NAME)?.takeIf { it.isNotBlank() }
            ?: savedSession?.employeeName.orEmpty()).ifBlank { "Employee" }
        activeUserRole = (intent?.getStringExtra(EXTRA_USER_ROLE)?.takeIf { it.isNotBlank() }
            ?: savedSession?.userRole.orEmpty()).ifBlank { "STAFF" }
        activeTravelMode = TravelMode.fromRaw(
            intent?.getStringExtra(EXTRA_TRAVEL_MODE)?.takeIf { it.isNotBlank() }
                ?: savedSession?.travelMode
        ).value

        val checkInLat = intent?.getDoubleExtra(EXTRA_CHECKIN_LAT, 0.0) ?: savedSession?.lastLat ?: 0.0
        val checkInLng = intent?.getDoubleExtra(EXTRA_CHECKIN_LNG, 0.0) ?: savedSession?.lastLng ?: 0.0
        val initialDistKm = intent?.getDoubleExtra(EXTRA_INITIAL_DISTANCE_KM, 0.0) ?: savedSession?.distanceKm ?: 0.0
        val initialMaxSpeed = intent?.getDoubleExtra(EXTRA_INITIAL_MAX_SPEED_KMH, 0.0) ?: savedSession?.maxSpeedKmh ?: 0.0
        val initialLastSpeed = intent?.getDoubleExtra(EXTRA_INITIAL_LAST_SPEED_KMH, 0.0) ?: 0.0
        val initialAlerts = intent?.getIntExtra(EXTRA_INITIAL_OVERSPEED_COUNT, 0) ?: savedSession?.overspeedCount ?: 0

        if (lastKnownLat == 0.0 && lastKnownLng == 0.0) {
            lastKnownLat = checkInLat
            lastKnownLng = checkInLng
        }

        currentPolicy = if (intent?.hasExtra(EXTRA_STEP2_KMH) == true || intent?.hasExtra(EXTRA_ODO_ENABLED) == true) {
            SpeedAlertPolicy(
                odometerTrackingEnabled = intent.getBooleanExtra(EXTRA_ODO_ENABLED, true),
                speedAlertsEnabled = intent.getBooleanExtra(EXTRA_SPEED_ALERTS_ENABLED, true),
                steppedAlertsEnabled = intent.getBooleanExtra(EXTRA_STEPPED_ENABLED, true),
                step1WarningKmh = intent.getIntExtra(EXTRA_STEP1_KMH, 40),
                step2AlertKmh = intent.getIntExtra(EXTRA_STEP2_KMH, 60),
                step3CriticalKmh = intent.getIntExtra(EXTRA_STEP3_KMH, 80),
                disabledStaffUids = intent.getStringArrayListExtra(EXTRA_MUTED_UIDS)?.toList().orEmpty()
            )
        } else {
            savedSession?.policy ?: SpeedAlertPolicy()
        }

        val trackingAllowed = if (isStandaloneGuard) {
            val isAdminGuard = activeUserRole.equals("ADMIN", ignoreCase = true)
            if (isAdminGuard) {
                hasAnyLocationPermission(this)
            } else {
                currentPolicy.odometerTrackingEnabled && currentPolicy.speedAlertsEnabled && hasAnyLocationPermission(this)
            }
        } else {
            currentPolicy.odometerTrackingEnabled && hasAnyLocationPermission(this)
        }

        if (!trackingAllowed) {
            OdometerBackgroundStateStore.clearActiveSession(this)
            stopLocationTracking()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        OdometerBackgroundStateStore.saveActiveSession(
            context = this,
            session = SavedOdometerSession(
                active = true,
                shiftId = activeShiftId,
                checkInTimeMs = activeCheckInTimeMs,
                standaloneGuard = isStandaloneGuard,
                userId = activeUserId,
                employeeId = activeEmployeeId,
                employeeName = activeEmployeeName,
                userRole = activeUserRole,
                lastLat = lastKnownLat,
                lastLng = lastKnownLng,
                distanceKm = processor?.currentDistanceKm ?: initialDistKm,
                maxSpeedKmh = initialMaxSpeed,
                overspeedCount = initialAlerts,
                policy = currentPolicy,
                travelMode = activeTravelMode
            )
        )

        if (shiftChanged || processor == null) {
            processor = DutyOdometerProcessor(
                shiftId = activeShiftId,
                shiftUserId = activeUserId,
                initialDistanceKm = initialDistKm,
                initialMaxSpeedKmh = initialMaxSpeed,
                initialLastSpeedKmh = initialLastSpeed,
                initialOverspeedCount = initialAlerts
            )
            OdometerTelemetryBus.update(
                LiveDutyTelemetryUi(
                    isTracking = true,
                    isBackgroundServiceActive = true,
                    hasLocationPermission = true,
                    isGpsEnabled = isDeviceGpsEnabled(this),
                    hasGpsFix = checkInLat != 0.0 || checkInLng != 0.0,
                    liveLatitude = checkInLat,
                    liveLongitude = checkInLng,
                    currentSpeedKmh = initialLastSpeed,
                    maxSpeedKmh = initialMaxSpeed,
                    gpsTripDistanceKm = initialDistKm,
                    overspeedAlertCount = initialAlerts,
                    statusNote = if (isStandaloneGuard) {
                        "Background >${currentPolicy.step2AlertKmh} km/h Speed Guard active"
                    } else {
                        "Background GPS Odometer active"
                    }
                )
            )
        }

        val initialNotif = buildNotification(
            distanceKm = processor?.currentDistanceKm ?: initialDistKm,
            speedKmh = initialLastSpeed,
            statusLine = when {
                !isDeviceGpsEnabled(this) -> "GPS disabled — Admin alerted!"
                isStandaloneGuard -> "Monitoring speed in background • Alert limit > ${currentPolicy.step2AlertKmh} km/h"
                else -> "Background GPS active • Keep moving cleanly"
            }
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        val startedFgs = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotif, fgsType)
            true
        }.getOrDefault(false)
        if (!startedFgs) {
            stopLocationTracking()
            stopSelf()
            return START_NOT_STICKY
        }
        OdometerTelemetryBus.setServiceRunning(true)

        if (shiftChanged || locationCallback == null) {
            startLocationUpdates()
            registerGpsStatusMonitors()
        }
        scheduleAutoCheckOutMonitor()
        startBackgroundTicketAlertListener()

        return START_STICKY
    }

    private fun startBackgroundTicketAlertListener() {
        val isStaffOrAdmin = activeUserRole.equals("ADMIN", ignoreCase = true) ||
            activeUserRole.equals("STAFF", ignoreCase = true)
        if (!isStaffOrAdmin) return
        if (ticketAlertListener != null) return
        val db = firestore ?: return
        if (runCatching { Firebase.auth.currentUser == null }.getOrDefault(true)) return

        ticketAlertListener = runCatching {
            db.collection("service_tickets")
                .whereEqualTo("assignedStaffUid", "")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val openDocs = snapshot.documents.filter { doc ->
                        val status = doc.getString("status").orEmpty().uppercase(Locale.US)
                        status == "NEW" || status == "AVAILABLE" || status == "OPEN"
                    }
                    if (!ticketPoolPrimed) {
                        val existingIds = openDocs.map { it.id }.filter { it.isNotBlank() }
                        seenTicketIds.addAll(existingIds)
                        ReminderAlarmReceiver.markPushedAlertKeys(
                            this,
                            existingIds.map { "SVC_$it" }
                        )
                        ticketPoolPrimed = true
                        return@addSnapshotListener
                    }

                    val newDocs = openDocs.filter { doc ->
                        doc.id.isNotBlank() &&
                            doc.id !in seenTicketIds &&
                            !ReminderAlarmReceiver.hasPushedAlertKey(this, "SVC_${doc.id}")
                    }
                    if (newDocs.isEmpty()) return@addSnapshotListener

                    val pushedKeys = newDocs.map { "SVC_${it.id}" }
                    seenTicketIds.addAll(newDocs.map { it.id })
                    ReminderAlarmReceiver.markPushedAlertKeys(this, pushedKeys)

                    if (!ReminderAlarmReceiver.isTicketPushEnabled(this)) return@addSnapshotListener

                    newDocs.take(5).forEachIndexed { idx, doc ->
                        val ticketNum = doc.getString("ticketNumber").orEmpty()
                        val category = doc.getString("category").orEmpty()
                        val customerName = doc.getString("customerName").orEmpty().ifBlank { "Customer" }
                        val address = doc.getString("address").orEmpty().ifBlank { category }
                        val reachTime = doc.getString("preferredAppointmentTime").orEmpty()
                        val lat = doc.getDouble("latitude") ?: 0.0
                        val lng = doc.getDouble("longitude") ?: 0.0
                        val hasGps = lat != 0.0 || lng != 0.0
                        val reachInfo = if (reachTime.isNotBlank()) " • Reach: $reachTime" else ""
                        val gpsInfo = if (hasGps) {
                            " • GPS: ${String.format(Locale.US, "%.5f, %.5f", lat, lng)}"
                        } else {
                            ""
                        }
                        ReminderAlarmReceiver.showPushAlertNotification(
                            context = this,
                            notifId = 6300 + ((doc.id.hashCode() and 0x0FFF) + idx),
                            title = "New Customer Ticket: ${ticketNum.ifBlank { category.ifBlank { "Service Alert" } }}",
                            message = "$customerName • $address$reachInfo$gpsInfo — Tap to Navigate / Assign",
                            route = "SERVICE_DESK",
                            isAlarm = false,
                            isTicketAlert = true,
                            navLat = lat.takeIf { hasGps },
                            navLng = lng.takeIf { hasGps }
                        )
                    }
                }
        }.getOrNull()
    }

    private fun scheduleAutoCheckOutMonitor() {
        autoCheckOutJob?.cancel()
        if (isStandaloneGuard || activeShiftId.isBlank() || activeCheckInTimeMs <= 0L) return
        val shiftIdAtSchedule = activeShiftId
        val checkInAtSchedule = activeCheckInTimeMs
        autoCheckOutJob = serviceScope.launch {
            val targetMs = nextDailyAutoCheckoutTimeMs(checkInAtSchedule)
            val remainingMs = targetMs - System.currentTimeMillis()
            if (remainingMs > 0L) {
                delay(remainingMs)
            }
            if (!isActive || activeShiftId != shiftIdAtSchedule || isStandaloneGuard) return@launch
            performBackgroundAutoCheckOut(shiftIdAtSchedule)
        }
    }

    private suspend fun performBackgroundAutoCheckOut(shiftId: String) {
        val repo = repository
        val finalDist = processor?.currentDistanceKm ?: OdometerTelemetryBus.state.value.gpsTripDistanceKm
        val finalMaxSpd = OdometerTelemetryBus.state.value.maxSpeedKmh
        val result = repo?.checkOutAttendance(
            attendanceId = shiftId,
            lat = lastKnownLat,
            lng = lastKnownLng,
            address = "Auto Check-Out (9:00 PM IST)",
            gpsDistanceKm = finalDist,
            maxSpeedKmh = finalMaxSpd
        )
        if (result == null || result.isSuccess) {
            ReminderAlarmReceiver.showPushAlertNotification(
                context = this@OdometerForegroundService,
                notifId = 8100 + (shiftId.hashCode() and 0x0FFF),
                title = "9:00 PM Daily Auto Check-Out",
                message = "$activeEmployeeName ($activeEmployeeId) was automatically checked out at 9:00 PM IST.",
                route = "ATTENDANCE",
                isAlarm = false
            )
            OdometerBackgroundStateStore.clearActiveSession(this@OdometerForegroundService)
            stopLocationTracking()
            ServiceCompat.stopForeground(this@OdometerForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val client = fusedClient ?: return
        locationCallback?.let { runCatching { client.removeLocationUpdates(it) } }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, BACKGROUND_GPS_INTERVAL_MS)
            .setMinUpdateIntervalMillis(BACKGROUND_GPS_MIN_INTERVAL_MS)
            .setMinUpdateDistanceMeters(2f)
            .setWaitForAccurateLocation(false)
            .setMaxUpdateDelayMillis(BACKGROUND_GPS_MAX_DELAY_MS)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable) {
                    evaluateBackgroundGpsStatus()
                }
            }

            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                handleLocationUpdate(loc)
            }
        }
        locationCallback = callback
        runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }
    }

    internal fun handleLocationUpdate(location: Location) {
        val proc = processor ?: return
        if (location.latitude != 0.0 || location.longitude != 0.0) {
            lastKnownLat = location.latitude
            lastKnownLng = location.longitude
        }
        val modeObj = TravelMode.fromRaw(activeTravelMode)
        val outcome = proc.processLocation(
            location = location,
            policy = currentPolicy,
            travelMode = modeObj
        )
        val ui = outcome.telemetry.copy(
            isBackgroundServiceActive = true,
            isGpsEnabled = isDeviceGpsEnabled(this),
            statusNote = if (!modeObj.hasSpeedLimit) {
                "${modeObj.label} Mode — No Speed Limit (Background ON)"
            } else {
                "${modeObj.label} (${modeObj.limitLabel}) • " + outcome.telemetry.statusNote + " (Background ON)"
            }
        )
        OdometerTelemetryBus.update(ui)
        updateNotification(
            distanceKm = ui.gpsTripDistanceKm,
            speedKmh = ui.currentSpeedKmh,
            statusLine = ui.statusNote
        )

        if (outcome.shouldTriggerSpeedAlert || outcome.shouldPersistTelemetry) {
            OdometerBackgroundStateStore.updateProgress(
                context = this,
                lat = location.latitude,
                lng = location.longitude,
                distanceKm = ui.gpsTripDistanceKm,
                maxSpeedKmh = ui.maxSpeedKmh,
                overspeedCount = ui.overspeedAlertCount
            )
            DrivingRouteStore.appendPoint(
                context = this,
                userId = activeUserId,
                lat = location.latitude,
                lng = location.longitude,
                speedKmh = ui.currentSpeedKmh,
                timestampMs = System.currentTimeMillis(),
                distanceKm = ui.gpsTripDistanceKm,
                overspeedThresholdKmh = modeObj.speedLimitKmh ?: 999,
                label = if (outcome.shouldTriggerSpeedAlert) outcome.alertTierLabel else "GPS"
            )
        }

        if (outcome.shouldTriggerSpeedAlert) {
            ReminderAlarmReceiver.showPushAlertNotification(
                context = this,
                notifId = 7300 + outcome.alertThresholdKmh,
                title = "${outcome.alertTierLabel} Overspeed: ${ui.currentSpeedKmh.toInt()} km/h",
                message = "Speed ${"%.0f".format(Locale.US, ui.currentSpeedKmh)} km/h exceeded ${outcome.alertThresholdKmh} km/h limit! Slow down — Admin has been notified.",
                route = "ATTENDANCE",
                isAlarm = true,
                isSpeedAlert = true
            )
            persistSpeedAlert(
                speedKmh = ui.currentSpeedKmh,
                lat = location.latitude,
                lng = location.longitude,
                distanceKm = ui.gpsTripDistanceKm,
                stepLabel = outcome.alertTierLabel,
                thresholdKmh = outcome.alertThresholdKmh
            )
        } else if (outcome.shouldPersistTelemetry) {
            persistTelemetry(
                distanceKm = ui.gpsTripDistanceKm,
                lat = location.latitude,
                lng = location.longitude,
                speedKmh = ui.currentSpeedKmh,
                maxSpeedKmh = ui.maxSpeedKmh
            )
        }
    }

    private fun registerGpsStatusMonitors() {
        gpsStateReceiver?.let { runCatching { unregisterReceiver(it) } }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                evaluateBackgroundGpsStatus()
            }
        }
        gpsStateReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        gpsPollJob?.cancel()
        gpsPollJob = serviceScope.launch {
            while (isActive) {
                delay(BACKGROUND_GPS_POLL_INTERVAL_MS)
                evaluateBackgroundGpsStatus()
            }
        }
    }

    private fun evaluateBackgroundGpsStatus() {
        if (activeShiftId.isBlank()) return
        val enabledNow = isDeviceGpsEnabled(this)
        val permNow = hasAnyLocationPermission(this)
        val reason = gpsAlertTracker.evaluate(
            shiftId = activeShiftId,
            gpsEnabled = enabledNow,
            hasPermission = permNow
        )
        val cur = OdometerTelemetryBus.state.value
        if (!enabledNow || !permNow) {
            val statusText = if (!enabledNow) {
                "GPS disabled during Shift! Admin alerted"
            } else {
                "GPS permission disabled during Shift! Admin alerted"
            }
            OdometerTelemetryBus.update(
                cur.copy(
                    isTracking = false,
                    isBackgroundServiceActive = true,
                    hasLocationPermission = permNow,
                    isGpsEnabled = enabledNow,
                    currentSpeedKmh = 0.0,
                    isOverspeed = false,
                    statusNote = statusText
                )
            )
            updateNotification(cur.gpsTripDistanceKm, 0.0, statusText)
        } else if (!cur.isGpsEnabled) {
            OdometerTelemetryBus.update(
                cur.copy(
                    isTracking = true,
                    isBackgroundServiceActive = true,
                    isGpsEnabled = true,
                    hasLocationPermission = true,
                    statusNote = "GPS restored — Background odometer active"
                )
            )
            updateNotification(cur.gpsTripDistanceKm, cur.currentSpeedKmh, "GPS restored • Background active")
        }

        if (reason != null && activeUserRole != "ADMIN" && !isStandaloneGuard) {
            persistGpsDisabledAlert(reason)
        }
    }

    private fun persistTelemetry(
        distanceKm: Double,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        maxSpeedKmh: Double
    ) {
        val repo = repository ?: return
        val shiftId = activeShiftId.ifBlank { return }
        serviceScope.launch {
            if (isStandaloneGuard) {
                repo.updateStandaloneSpeedLocationTelemetry(
                    userId = activeUserId,
                    employeeId = activeEmployeeId,
                    employeeName = activeEmployeeName,
                    gpsDistanceKm = distanceKm,
                    lat = lat,
                    lng = lng,
                    speedKmh = speedKmh
                )
            } else {
                repo.updateAttendanceTelemetry(shiftId, distanceKm, lat, lng, speedKmh, maxSpeedKmh)
            }
        }
    }

    private fun persistSpeedAlert(
        speedKmh: Double,
        lat: Double,
        lng: Double,
        distanceKm: Double,
        stepLabel: String,
        thresholdKmh: Int
    ) {
        val repo = repository ?: return
        val shiftId = activeShiftId.ifBlank { return }
        val profile = UserProfile(
            id = activeUserId,
            userId = activeUserId,
            name = activeEmployeeName,
            employeeId = activeEmployeeId,
            role = activeUserRole,
            active = true
        )
        serviceScope.launch {
            repo.reportSpeedAlertToAdmin(
                profile = profile,
                attendanceId = shiftId,
                speedKmh = speedKmh,
                lat = lat,
                lng = lng,
                gpsDistanceKm = distanceKm,
                stepLabel = stepLabel,
                thresholdKmh = thresholdKmh
            )
        }
    }

    private fun persistGpsDisabledAlert(reason: String) {
        val repo = repository ?: return
        val shiftId = activeShiftId.ifBlank { return }
        val profile = UserProfile(
            id = activeUserId,
            userId = activeUserId,
            name = activeEmployeeName,
            employeeId = activeEmployeeId,
            role = activeUserRole,
            active = true
        )
        serviceScope.launch {
            repo.reportGpsDisabledToAdmin(
                profile = profile,
                attendanceId = shiftId,
                reason = reason,
                lat = lastKnownLat,
                lng = lastKnownLng
            )
        }
    }

    private fun updateNotification(distanceKm: Double, speedKmh: Double, statusLine: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(distanceKm, speedKmh, statusLine))
        }
    }

    private fun buildNotification(distanceKm: Double, speedKmh: Double, statusLine: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ReminderScheduler.EXTRA_REMINDER_ROUTE, "ATTENDANCE")
        }
        val openPending = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OdometerForegroundService::class.java).apply {
            action = ACTION_STOP_TRACKING
        }
        val stopPending = PendingIntent.getService(
            this,
            NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val distFormatted = String.format(Locale.US, "%.2f", distanceKm)
        val speedFormatted = String.format(Locale.US, "%.0f", speedKmh)
        val modeObj = TravelMode.fromRaw(activeTravelMode)
        val effectiveLimitKmh = when (modeObj) {
            TravelMode.BIKE -> currentPolicy.step2AlertKmh
            TravelMode.CAR -> modeObj.speedLimitKmh
            TravelMode.BUS, TravelMode.TRAIN -> null
        }
        val isOverLimit = effectiveLimitKmh != null && speedKmh > effectiveLimitKmh
        val title = when {
            activeUserRole == "ADMIN" && isStandaloneGuard ->
                "Admin Background Monitor Active • Overspeed >${currentPolicy.step2AlertKmh} km/h"
            isOverLimit -> "OVERSPEED (${modeObj.label} >${effectiveLimitKmh} km/h): $speedFormatted km/h • +$distFormatted km"
            isStandaloneGuard -> "BG Speed Guard (>${currentPolicy.step2AlertKmh} km/h): $speedFormatted km/h • +$distFormatted km"
            else -> "Odometer (${modeObj.label}): +$distFormatted km • $speedFormatted km/h"
        }

        return NotificationCompat.Builder(this, ReminderScheduler.CHANNEL_LIVE_ODOMETER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(statusLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$activeEmployeeName ($activeEmployeeId)\n$statusLine"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .addAction(0, "Stop GPS", stopPending)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep foreground speed guard & odometer alive in background when user swipes away Recents.
        super.onTaskRemoved(rootIntent)
    }

    private fun stopLocationTracking() {
        locationCallback?.let { cb ->
            fusedClient?.let { client ->
                runCatching { client.removeLocationUpdates(cb) }
            }
        }
        locationCallback = null
        gpsPollJob?.cancel()
        gpsPollJob = null
        autoCheckOutJob?.cancel()
        autoCheckOutJob = null
        gpsStateReceiver?.let { runCatching { unregisterReceiver(it) } }
        gpsStateReceiver = null
        ticketAlertListener?.remove()
        ticketAlertListener = null
        ticketPoolPrimed = false
        seenTicketIds.clear()
        OdometerTelemetryBus.setServiceRunning(false)
    }

    override fun onDestroy() {
        stopLocationTracking()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 7201
        const val ACTION_START_OR_UPDATE = "com.example.action.START_ODOMETER_FGS"
        const val ACTION_STOP_TRACKING = "com.example.action.STOP_ODOMETER_FGS"
        const val STANDALONE_GUARD_PREFIX = "BG_SPEED_GUARD_"

        const val BACKGROUND_GPS_INTERVAL_MS = 5_000L
        const val BACKGROUND_GPS_MIN_INTERVAL_MS = 2_500L
        const val BACKGROUND_GPS_MAX_DELAY_MS = 6_000L
        const val BACKGROUND_GPS_POLL_INTERVAL_MS = 10_000L

        const val EXTRA_SHIFT_ID = "extra_shift_id"
        const val EXTRA_CHECKIN_TIME_MS = "extra_checkin_time_ms"
        const val EXTRA_STANDALONE_GUARD = "extra_standalone_guard"
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_EMPLOYEE_ID = "extra_emp_id"
        const val EXTRA_EMPLOYEE_NAME = "extra_emp_name"
        const val EXTRA_USER_ROLE = "extra_user_role"
        const val EXTRA_CHECKIN_LAT = "extra_checkin_lat"
        const val EXTRA_CHECKIN_LNG = "extra_checkin_lng"
        const val EXTRA_INITIAL_DISTANCE_KM = "extra_initial_distance_km"
        const val EXTRA_INITIAL_MAX_SPEED_KMH = "extra_initial_max_speed_kmh"
        const val EXTRA_INITIAL_LAST_SPEED_KMH = "extra_initial_last_speed_kmh"
        const val EXTRA_INITIAL_OVERSPEED_COUNT = "extra_initial_overspeed_count"
        const val EXTRA_ODO_ENABLED = "extra_odo_enabled"
        const val EXTRA_SPEED_ALERTS_ENABLED = "extra_speed_alerts_enabled"
        const val EXTRA_STEPPED_ENABLED = "extra_stepped_enabled"
        const val EXTRA_STEP1_KMH = "extra_step1_kmh"
        const val EXTRA_STEP2_KMH = "extra_step2_kmh"
        const val EXTRA_STEP3_KMH = "extra_step3_kmh"
        const val EXTRA_MUTED_UIDS = "extra_muted_uids"
        const val EXTRA_TRAVEL_MODE = "extra_travel_mode"

        fun hasAnyLocationPermission(context: Context): Boolean {
            val fine = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            return fine || coarse
        }

        fun hasBackgroundLocationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun startTracking(
            context: Context,
            shift: AttendanceRecord,
            policy: SpeedAlertPolicy,
            userRole: String = "STAFF"
        ): Boolean {
            if (shift.id.isBlank() || !policy.odometerTrackingEnabled || !hasAnyLocationPermission(context)) {
                return false
            }
            val intent = Intent(context, OdometerForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SHIFT_ID, shift.id)
                putExtra(EXTRA_CHECKIN_TIME_MS, shift.checkInTimeMs)
                putExtra(EXTRA_STANDALONE_GUARD, false)
                putExtra(EXTRA_USER_ID, shift.userId)
                putExtra(EXTRA_EMPLOYEE_ID, shift.employeeId)
                putExtra(EXTRA_EMPLOYEE_NAME, shift.employeeName)
                putExtra(EXTRA_USER_ROLE, userRole)
                putExtra(EXTRA_CHECKIN_LAT, shift.liveLatitude.takeIf { it != 0.0 } ?: shift.checkInLat)
                putExtra(EXTRA_CHECKIN_LNG, shift.liveLongitude.takeIf { it != 0.0 } ?: shift.checkInLng)
                putExtra(EXTRA_INITIAL_DISTANCE_KM, shift.gpsDistanceKm)
                putExtra(EXTRA_INITIAL_MAX_SPEED_KMH, shift.maxSpeedKmh)
                putExtra(EXTRA_INITIAL_LAST_SPEED_KMH, shift.lastSpeedKmh)
                putExtra(EXTRA_INITIAL_OVERSPEED_COUNT, shift.overspeedCount)
                putExtra(EXTRA_ODO_ENABLED, policy.odometerTrackingEnabled)
                putExtra(EXTRA_SPEED_ALERTS_ENABLED, policy.speedAlertsEnabled)
                putExtra(EXTRA_STEPPED_ENABLED, policy.steppedAlertsEnabled)
                putExtra(EXTRA_STEP1_KMH, policy.step1WarningKmh)
                putExtra(EXTRA_STEP2_KMH, policy.step2AlertKmh)
                putExtra(EXTRA_STEP3_KMH, policy.step3CriticalKmh)
                putStringArrayListExtra(EXTRA_MUTED_UIDS, ArrayList(policy.disabledStaffUids))
                putExtra(EXTRA_TRAVEL_MODE, TravelMode.fromRaw(shift.travelMode).value)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun startStandaloneSpeedGuard(
            context: Context,
            profile: UserProfile,
            policy: SpeedAlertPolicy
        ): Boolean {
            val uid = profile.userId.ifBlank { profile.id }
            val isAdmin = profile.role.equals("ADMIN", ignoreCase = true)
            if (uid.isBlank() || !hasAnyLocationPermission(context)) {
                return false
            }
            if (!isAdmin && (!policy.odometerTrackingEnabled || !policy.speedAlertsEnabled)) {
                return false
            }
            val saved = OdometerBackgroundStateStore.loadActiveSession(context)
            val guardShiftId = "$STANDALONE_GUARD_PREFIX$uid"
            val initialDist = if (saved?.shiftId == guardShiftId) saved.distanceKm else 0.0
            val initialMaxSpeed = if (saved?.shiftId == guardShiftId) saved.maxSpeedKmh else 0.0
            val initialAlerts = if (saved?.shiftId == guardShiftId) saved.overspeedCount else 0
            val intent = Intent(context, OdometerForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SHIFT_ID, guardShiftId)
                putExtra(EXTRA_STANDALONE_GUARD, true)
                putExtra(EXTRA_USER_ID, uid)
                putExtra(EXTRA_EMPLOYEE_ID, profile.employeeId)
                putExtra(EXTRA_EMPLOYEE_NAME, profile.name)
                putExtra(EXTRA_USER_ROLE, profile.role)
                putExtra(EXTRA_CHECKIN_LAT, saved?.lastLat ?: 0.0)
                putExtra(EXTRA_CHECKIN_LNG, saved?.lastLng ?: 0.0)
                putExtra(EXTRA_INITIAL_DISTANCE_KM, initialDist)
                putExtra(EXTRA_INITIAL_MAX_SPEED_KMH, initialMaxSpeed)
                putExtra(EXTRA_INITIAL_LAST_SPEED_KMH, 0.0)
                putExtra(EXTRA_INITIAL_OVERSPEED_COUNT, initialAlerts)
                putExtra(EXTRA_ODO_ENABLED, policy.odometerTrackingEnabled)
                putExtra(EXTRA_SPEED_ALERTS_ENABLED, policy.speedAlertsEnabled)
                putExtra(EXTRA_STEPPED_ENABLED, policy.steppedAlertsEnabled)
                putExtra(EXTRA_STEP1_KMH, policy.step1WarningKmh)
                putExtra(EXTRA_STEP2_KMH, policy.step2AlertKmh)
                putExtra(EXTRA_STEP3_KMH, policy.step3CriticalKmh)
                putStringArrayListExtra(EXTRA_MUTED_UIDS, ArrayList(policy.disabledStaffUids))
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun resumeSavedSessionIfPermitted(context: Context): Boolean {
            val saved = OdometerBackgroundStateStore.loadActiveSession(context) ?: return false
            if (!saved.active || !hasAnyLocationPermission(context)) return false
            val intent = Intent(context, OdometerForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SHIFT_ID, saved.shiftId)
                putExtra(EXTRA_CHECKIN_TIME_MS, saved.checkInTimeMs)
                putExtra(EXTRA_STANDALONE_GUARD, saved.standaloneGuard)
                putExtra(EXTRA_USER_ID, saved.userId)
                putExtra(EXTRA_EMPLOYEE_ID, saved.employeeId)
                putExtra(EXTRA_EMPLOYEE_NAME, saved.employeeName)
                putExtra(EXTRA_USER_ROLE, saved.userRole)
                putExtra(EXTRA_CHECKIN_LAT, saved.lastLat)
                putExtra(EXTRA_CHECKIN_LNG, saved.lastLng)
                putExtra(EXTRA_INITIAL_DISTANCE_KM, saved.distanceKm)
                putExtra(EXTRA_INITIAL_MAX_SPEED_KMH, saved.maxSpeedKmh)
                putExtra(EXTRA_INITIAL_OVERSPEED_COUNT, saved.overspeedCount)
                putExtra(EXTRA_ODO_ENABLED, saved.policy.odometerTrackingEnabled)
                putExtra(EXTRA_SPEED_ALERTS_ENABLED, saved.policy.speedAlertsEnabled)
                putExtra(EXTRA_STEPPED_ENABLED, saved.policy.steppedAlertsEnabled)
                putExtra(EXTRA_STEP1_KMH, saved.policy.step1WarningKmh)
                putExtra(EXTRA_STEP2_KMH, saved.policy.step2AlertKmh)
                putExtra(EXTRA_STEP3_KMH, saved.policy.step3CriticalKmh)
                putStringArrayListExtra(EXTRA_MUTED_UIDS, ArrayList(saved.policy.disabledStaffUids))
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stopTracking(context: Context) {
            OdometerBackgroundStateStore.clearActiveSession(context)
            runCatching {
                context.stopService(Intent(context, OdometerForegroundService::class.java))
            }
            OdometerTelemetryBus.setServiceRunning(false)
        }
    }
}

internal data class SavedOdometerSession(
    val active: Boolean = false,
    val shiftId: String = "",
    val checkInTimeMs: Long = 0L,
    val standaloneGuard: Boolean = false,
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val userRole: String = "STAFF",
    val lastLat: Double = 0.0,
    val lastLng: Double = 0.0,
    val distanceKm: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val overspeedCount: Int = 0,
    val policy: SpeedAlertPolicy = SpeedAlertPolicy(),
    val travelMode: String = "BIKE"
)

object OdometerBackgroundStateStore {
    private const val PREFS_NAME = "highway_eye_bg_speed_guard"
    private const val KEY_GUARD_ENABLED = "standalone_guard_enabled"
    private const val KEY_ACTIVE = "session_active"
    private const val KEY_SHIFT_ID = "shift_id"
    private const val KEY_CHECKIN_TIME_MS = "checkin_time_ms"
    private const val KEY_STANDALONE = "standalone_guard"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_EMP_ID = "employee_id"
    private const val KEY_EMP_NAME = "employee_name"
    private const val KEY_ROLE = "user_role"
    private const val KEY_LAT = "last_lat"
    private const val KEY_LNG = "last_lng"
    private const val KEY_DIST = "distance_km"
    private const val KEY_MAX_SPD = "max_speed_kmh"
    private const val KEY_ALERTS = "overspeed_count"
    private const val KEY_ODO_ENABLED = "policy_odo_enabled"
    private const val KEY_SPD_ENABLED = "policy_speed_enabled"
    private const val KEY_STEPPED_ENABLED = "policy_stepped_enabled"
    private const val KEY_STEP1 = "policy_step1"
    private const val KEY_STEP2 = "policy_step2"
    private const val KEY_STEP3 = "policy_step3"
    private const val KEY_MUTED = "policy_muted_uids"
    private const val KEY_TRAVEL_MODE = "travel_mode"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isStandaloneSpeedGuardEnabled(context: Context, userRole: String): Boolean {
        val p = prefs(context)
        return if (p.contains(KEY_GUARD_ENABLED)) {
            p.getBoolean(KEY_GUARD_ENABLED, userRole == "STAFF")
        } else {
            userRole == "STAFF"
        }
    }

    fun setStandaloneSpeedGuardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GUARD_ENABLED, enabled).apply()
    }

    internal fun isSavedStandalone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STANDALONE, false)

    internal fun saveActiveSession(context: Context, session: SavedOdometerSession) {
        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, session.active)
            .putString(KEY_SHIFT_ID, session.shiftId)
            .putLong(KEY_CHECKIN_TIME_MS, session.checkInTimeMs)
            .putBoolean(KEY_STANDALONE, session.standaloneGuard)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_EMP_ID, session.employeeId)
            .putString(KEY_EMP_NAME, session.employeeName)
            .putString(KEY_ROLE, session.userRole)
            .putString(KEY_LAT, session.lastLat.toString())
            .putString(KEY_LNG, session.lastLng.toString())
            .putString(KEY_DIST, session.distanceKm.toString())
            .putString(KEY_MAX_SPD, session.maxSpeedKmh.toString())
            .putInt(KEY_ALERTS, session.overspeedCount)
            .putBoolean(KEY_ODO_ENABLED, session.policy.odometerTrackingEnabled)
            .putBoolean(KEY_SPD_ENABLED, session.policy.speedAlertsEnabled)
            .putBoolean(KEY_STEPPED_ENABLED, session.policy.steppedAlertsEnabled)
            .putInt(KEY_STEP1, session.policy.step1WarningKmh)
            .putInt(KEY_STEP2, session.policy.step2AlertKmh)
            .putInt(KEY_STEP3, session.policy.step3CriticalKmh)
            .putString(KEY_MUTED, session.policy.disabledStaffUids.joinToString(","))
            .putString(KEY_TRAVEL_MODE, session.travelMode)
            .apply()
    }

    internal fun updateProgress(
        context: Context,
        lat: Double,
        lng: Double,
        distanceKm: Double,
        maxSpeedKmh: Double,
        overspeedCount: Int
    ) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return
        p.edit()
            .putString(KEY_LAT, lat.toString())
            .putString(KEY_LNG, lng.toString())
            .putString(KEY_DIST, distanceKm.toString())
            .putString(KEY_MAX_SPD, maxSpeedKmh.toString())
            .putInt(KEY_ALERTS, overspeedCount)
            .apply()
    }

    internal fun loadActiveSession(context: Context): SavedOdometerSession? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return null
        val shiftId = p.getString(KEY_SHIFT_ID, "").orEmpty()
        if (shiftId.isBlank()) return null
        val mutedRaw = p.getString(KEY_MUTED, "").orEmpty()
        val mutedList = mutedRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return SavedOdometerSession(
            active = true,
            shiftId = shiftId,
            checkInTimeMs = p.getLong(KEY_CHECKIN_TIME_MS, 0L),
            standaloneGuard = p.getBoolean(KEY_STANDALONE, shiftId.startsWith(OdometerForegroundService.STANDALONE_GUARD_PREFIX)),
            userId = p.getString(KEY_USER_ID, "").orEmpty(),
            employeeId = p.getString(KEY_EMP_ID, "").orEmpty(),
            employeeName = p.getString(KEY_EMP_NAME, "").orEmpty(),
            userRole = p.getString(KEY_ROLE, "STAFF").orEmpty(),
            lastLat = p.getString(KEY_LAT, "0.0")?.toDoubleOrNull() ?: 0.0,
            lastLng = p.getString(KEY_LNG, "0.0")?.toDoubleOrNull() ?: 0.0,
            distanceKm = p.getString(KEY_DIST, "0.0")?.toDoubleOrNull() ?: 0.0,
            maxSpeedKmh = p.getString(KEY_MAX_SPD, "0.0")?.toDoubleOrNull() ?: 0.0,
            overspeedCount = p.getInt(KEY_ALERTS, 0),
            policy = SpeedAlertPolicy(
                odometerTrackingEnabled = p.getBoolean(KEY_ODO_ENABLED, true),
                speedAlertsEnabled = p.getBoolean(KEY_SPD_ENABLED, true),
                steppedAlertsEnabled = p.getBoolean(KEY_STEPPED_ENABLED, true),
                step1WarningKmh = p.getInt(KEY_STEP1, 40),
                step2AlertKmh = p.getInt(KEY_STEP2, 60),
                step3CriticalKmh = p.getInt(KEY_STEP3, 80),
                disabledStaffUids = mutedList
            ),
            travelMode = p.getString(KEY_TRAVEL_MODE, "BIKE").orEmpty().ifBlank { "BIKE" }
        )
    }

    internal fun clearActiveSession(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, false)
            .remove(KEY_SHIFT_ID)
            .remove(KEY_CHECKIN_TIME_MS)
            .apply()
    }
}
