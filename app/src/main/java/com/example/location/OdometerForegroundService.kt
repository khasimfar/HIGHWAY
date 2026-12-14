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
import com.example.data.SpeedAlertPolicy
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

    private var activeShiftId: String = ""
    private var activeUserId: String = ""
    private var activeEmployeeId: String = ""
    private var activeEmployeeName: String = ""
    private var activeUserRole: String = "STAFF"
    private var lastKnownLat: Double = 0.0
    private var lastKnownLng: Double = 0.0
    private var currentPolicy: SpeedAlertPolicy = SpeedAlertPolicy()

    private val gpsAlertTracker = GpsDisableAlertTracker()
    private var processor: DutyOdometerProcessor? = null
    private var repository: HighwayEyeRepository? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.ensureNotificationChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        if (runCatching { FirebaseApp.getApps(this).isNotEmpty() }.getOrDefault(false)) {
            runCatching {
                val dbId = getString(R.string.firestore_database_id)
                repository = HighwayEyeRepository(FirebaseFirestore.getInstance(dbId), Firebase.auth)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_TRACKING -> {
                stopLocationTracking()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val shiftId = intent?.getStringExtra(EXTRA_SHIFT_ID).orEmpty()
        if (shiftId.isBlank()) {
            if (activeShiftId.isBlank()) {
                stopSelf()
                return START_NOT_STICKY
            }
            return START_STICKY
        }

        val shiftChanged = shiftId != activeShiftId
        activeShiftId = shiftId
        activeUserId = intent?.getStringExtra(EXTRA_USER_ID).orEmpty()
        activeEmployeeId = intent?.getStringExtra(EXTRA_EMPLOYEE_ID).orEmpty()
        activeEmployeeName = intent?.getStringExtra(EXTRA_EMPLOYEE_NAME).orEmpty().ifBlank { "Employee" }
        activeUserRole = intent?.getStringExtra(EXTRA_USER_ROLE).orEmpty().ifBlank { "STAFF" }

        val checkInLat = intent?.getDoubleExtra(EXTRA_CHECKIN_LAT, 0.0) ?: 0.0
        val checkInLng = intent?.getDoubleExtra(EXTRA_CHECKIN_LNG, 0.0) ?: 0.0
        val initialDistKm = intent?.getDoubleExtra(EXTRA_INITIAL_DISTANCE_KM, 0.0) ?: 0.0
        val initialMaxSpeed = intent?.getDoubleExtra(EXTRA_INITIAL_MAX_SPEED_KMH, 0.0) ?: 0.0
        val initialLastSpeed = intent?.getDoubleExtra(EXTRA_INITIAL_LAST_SPEED_KMH, 0.0) ?: 0.0
        val initialAlerts = intent?.getIntExtra(EXTRA_INITIAL_OVERSPEED_COUNT, 0) ?: 0

        if (lastKnownLat == 0.0 && lastKnownLng == 0.0) {
            lastKnownLat = checkInLat
            lastKnownLng = checkInLng
        }

        currentPolicy = SpeedAlertPolicy(
            odometerTrackingEnabled = intent?.getBooleanExtra(EXTRA_ODO_ENABLED, true) ?: true,
            speedAlertsEnabled = intent?.getBooleanExtra(EXTRA_SPEED_ALERTS_ENABLED, true) ?: true,
            steppedAlertsEnabled = intent?.getBooleanExtra(EXTRA_STEPPED_ENABLED, true) ?: true,
            step1WarningKmh = intent?.getIntExtra(EXTRA_STEP1_KMH, 40) ?: 40,
            step2AlertKmh = intent?.getIntExtra(EXTRA_STEP2_KMH, 60) ?: 60,
            step3CriticalKmh = intent?.getIntExtra(EXTRA_STEP3_KMH, 80) ?: 80,
            disabledStaffUids = intent?.getStringArrayListExtra(EXTRA_MUTED_UIDS)?.toList().orEmpty()
        )

        if (!currentPolicy.odometerTrackingEnabled || !hasAnyLocationPermission(this)) {
            stopLocationTracking()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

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
                    statusNote = "Background GPS Odometer active"
                )
            )
        }

        val initialNotif = buildNotification(
            distanceKm = processor?.currentDistanceKm ?: initialDistKm,
            speedKmh = initialLastSpeed,
            statusLine = if (isDeviceGpsEnabled(this)) {
                "Background GPS active • Keep moving cleanly"
            } else {
                "GPS disabled — Admin alerted!"
            }
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotif, fgsType)
        OdometerTelemetryBus.setServiceRunning(true)

        if (shiftChanged || locationCallback == null) {
            startLocationUpdates()
            registerGpsStatusMonitors()
        }

        return START_STICKY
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
        val outcome = proc.processLocation(
            location = location,
            policy = currentPolicy
        )
        val ui = outcome.telemetry.copy(
            isBackgroundServiceActive = true,
            isGpsEnabled = isDeviceGpsEnabled(this),
            statusNote = outcome.telemetry.statusNote + " (Background ON)"
        )
        OdometerTelemetryBus.update(ui)
        updateNotification(
            distanceKm = ui.gpsTripDistanceKm,
            speedKmh = ui.currentSpeedKmh,
            statusLine = ui.statusNote
        )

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

        if (reason != null && activeUserRole != "ADMIN") {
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
            repo.updateAttendanceTelemetry(shiftId, distanceKm, lat, lng, speedKmh, maxSpeedKmh)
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
        val title = "Odometer Active: +$distFormatted km • $speedFormatted km/h"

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

    private fun stopLocationTracking() {
        locationCallback?.let { cb ->
            fusedClient?.let { client ->
                runCatching { client.removeLocationUpdates(cb) }
            }
        }
        locationCallback = null
        gpsPollJob?.cancel()
        gpsPollJob = null
        gpsStateReceiver?.let { runCatching { unregisterReceiver(it) } }
        gpsStateReceiver = null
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

        const val BACKGROUND_GPS_INTERVAL_MS = 10_000L
        const val BACKGROUND_GPS_MIN_INTERVAL_MS = 5_000L
        const val BACKGROUND_GPS_MAX_DELAY_MS = 12_000L
        const val BACKGROUND_GPS_POLL_INTERVAL_MS = 10_000L

        const val EXTRA_SHIFT_ID = "extra_shift_id"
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
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stopTracking(context: Context) {
            runCatching {
                context.stopService(Intent(context, OdometerForegroundService::class.java))
            }
            OdometerTelemetryBus.setServiceRunning(false)
        }
    }
}
