package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AttendanceRecord
import com.example.data.SpeedAlertPolicy
import com.example.data.TravelMode
import com.example.data.UserProfile
import com.example.ui.theme.distanceMetersBetween
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val OVERSPEED_THRESHOLD_KMH = 60.0
const val GPS_TRACKING_INTERVAL_MS = 15_000L
private const val GPS_STATUS_POLL_INTERVAL_MS = 10_000L
private const val GPS_DISABLED_ALERT_COOLDOWN_MS = 300_000L
private const val OVERSPEED_ALERT_COOLDOWN_MS = 45_000L
private const val TELEMETRY_FLUSH_INTERVAL_MS = 15_000L
private const val TELEMETRY_FLUSH_SPEED_DELTA_KMH = 5.0
private const val TELEMETRY_FLUSH_MIN_SPEED_GAP_MS = 10_000L
private const val TELEMETRY_FLUSH_MIN_DELTA_KM = 0.08

fun isDeviceGpsEnabled(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return runCatching {
        LocationManagerCompat.isLocationEnabled(lm) ||
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }.getOrDefault(false)
}

class GpsDisableAlertTracker(
    private val cooldownMs: Long = GPS_DISABLED_ALERT_COOLDOWN_MS
) {
    private var lastShiftId: String? = null
    private var lastGpsReadyState: Boolean? = null
    private var lastAlertAtMs: Long = 0L

    fun reset() {
        lastShiftId = null
        lastGpsReadyState = null
        lastAlertAtMs = 0L
    }

    fun evaluate(
        shiftId: String,
        gpsEnabled: Boolean,
        hasPermission: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (shiftId.isBlank()) {
            reset()
            return null
        }
        if (lastShiftId != shiftId) {
            lastShiftId = shiftId
            lastGpsReadyState = null
            lastAlertAtMs = 0L
        }
        val gpsReady = gpsEnabled && hasPermission
        if (gpsReady) {
            lastGpsReadyState = true
            return null
        }
        val reason = if (!gpsEnabled) {
            "Device GPS / Location Services turned OFF while checked in."
        } else {
            "Location permission disabled/revoked while checked in."
        }
        val transitionedOff = lastGpsReadyState == true
        val initialOffForShift = lastGpsReadyState == null
        val cooldownElapsed = lastAlertAtMs > 0L && (nowMs - lastAlertAtMs >= cooldownMs)
        lastGpsReadyState = false
        return if (transitionedOff || initialOffForShift || cooldownElapsed) {
            lastAlertAtMs = nowMs
            reason
        } else {
            null
        }
    }
}

@Immutable
data class LiveDutyTelemetryUi(
    val isTracking: Boolean = false,
    val isBackgroundServiceActive: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val isGpsEnabled: Boolean = true,
    val hasGpsFix: Boolean = false,
    val isMockDetected: Boolean = false,
    val liveLatitude: Double = 0.0,
    val liveLongitude: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val gpsTripDistanceKm: Double = 0.0,
    val isOverspeed: Boolean = false,
    val overspeedAlertCount: Int = 0,
    val lastFixTimeMs: Long = 0L,
    val statusNote: String = "Check in to start live GPS odometer & 60 km/h speed monitoring",
    val hasBackgroundLocationPermission: Boolean = true,
    val isStandaloneSpeedGuardActive: Boolean = false
)

object OdometerTelemetryBus {
    private val _state = MutableStateFlow(LiveDutyTelemetryUi())
    val state: StateFlow<LiveDutyTelemetryUi> = _state.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    fun update(ui: LiveDutyTelemetryUi) {
        _state.value = ui
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running && _state.value.isBackgroundServiceActive) {
            _state.value = _state.value.copy(isBackgroundServiceActive = false)
        }
    }

    fun reset() {
        _isServiceRunning.value = false
        _state.value = LiveDutyTelemetryUi()
    }
}

data class ProcessedLocationOutcome(
    val telemetry: LiveDutyTelemetryUi,
    val shouldPersistTelemetry: Boolean = false,
    val shouldTriggerSpeedAlert: Boolean = false,
    val alertTierLabel: String = "",
    val alertThresholdKmh: Int = 60
)

class DutyOdometerProcessor(
    val shiftId: String,
    val shiftUserId: String,
    initialDistanceKm: Double = 0.0,
    initialMaxSpeedKmh: Double = 0.0,
    initialLastSpeedKmh: Double = 0.0,
    initialOverspeedCount: Int = 0
) {
    private var lastFixLocation: Location? = null
    private var lastFixElapsedMs = 0L
    private var accumDistanceKm = initialDistanceKm.coerceAtLeast(0.0)
    private var peakSpeedKmh = initialMaxSpeedKmh.coerceAtLeast(0.0)
    private var alertCount = initialOverspeedCount.coerceAtLeast(0)
    private var lastPersistedAtMs = 0L
    private var lastPersistedDistanceKm = accumDistanceKm
    private var lastPersistedSpeedKmh = initialLastSpeedKmh.coerceAtLeast(0.0)
    private var lastOverspeedAlertAtMs = 0L
    private var lastAlertTier = 0

    val currentDistanceKm: Double
        get() = accumDistanceKm

    fun processLocation(
        location: Location,
        policy: SpeedAlertPolicy,
        nowMs: Long = System.currentTimeMillis(),
        travelMode: TravelMode = TravelMode.BIKE
    ): ProcessedLocationOutcome {
        if (LocationCompat.isMock(location)) {
            return ProcessedLocationOutcome(
                telemetry = LiveDutyTelemetryUi(
                    isTracking = true,
                    hasLocationPermission = true,
                    isMockDetected = true,
                    currentSpeedKmh = 0.0,
                    maxSpeedKmh = peakSpeedKmh,
                    gpsTripDistanceKm = accumDistanceKm,
                    isOverspeed = false,
                    overspeedAlertCount = alertCount,
                    lastFixTimeMs = nowMs,
                    statusNote = "Mock GPS blocked — odometer paused"
                )
            )
        }

        val accuracy = if (location.hasAccuracy()) location.accuracy else 999f
        var speedKmh = if (location.hasSpeed() && location.speed >= 0f) {
            (location.speed * 3.6).coerceIn(0.0, 260.0)
        } else {
            0.0
        }

        val prev = lastFixLocation
        if (prev != null) {
            val deltaMeters = distanceMetersBetween(
                prev.latitude,
                prev.longitude,
                location.latitude,
                location.longitude
            )
            val dtMs = nowMs - lastFixElapsedMs
            if (accuracy <= 80f && deltaMeters in 3.0..3000.0 && dtMs in 800L..300_000L) {
                accumDistanceKm += (deltaMeters / 1000.0)
            }
            if (!location.hasSpeed() &&
                accuracy <= 45f &&
                deltaMeters >= maxOf(5.0, accuracy.toDouble()) &&
                dtMs in 1000L..30_000L
            ) {
                speedKmh = ((deltaMeters / (dtMs / 1000.0)) * 3.6).coerceIn(0.0, 260.0)
            }
        }

        lastFixLocation = location
        lastFixElapsedMs = nowMs
        if (speedKmh > peakSpeedKmh) {
            peakSpeedKmh = speedKmh
        }

        val alertsEnabledForEmp = policy.isAlertEnabledFor(shiftUserId)
        val modeLimit = travelMode.speedLimitKmh
        val stepResult: Pair<Int, Pair<String, Int>> = if (!alertsEnabledForEmp || modeLimit == null) {
            0 to ("" to (modeLimit ?: 0))
        } else if (travelMode == TravelMode.CAR) {
            when {
                policy.steppedAlertsEnabled && speedKmh > (modeLimit + 15) -> 3 to ("CAR CRITICAL" to (modeLimit + 15))
                speedKmh > modeLimit -> 2 to ("CAR OVERSPEED" to modeLimit)
                policy.steppedAlertsEnabled && speedKmh > (modeLimit - 10) -> 1 to ("CAR CAUTION" to (modeLimit - 10))
                else -> 0 to ("" to modeLimit)
            }
        } else if (policy.steppedAlertsEnabled) {
            when {
                speedKmh > policy.step3CriticalKmh -> 3 to ("STEP 3 CRITICAL" to policy.step3CriticalKmh)
                speedKmh > policy.step2AlertKmh -> 2 to ("STEP 2 OVERSPEED" to policy.step2AlertKmh)
                speedKmh > policy.step1WarningKmh -> 1 to ("STEP 1 CAUTION" to policy.step1WarningKmh)
                else -> 0 to ("" to policy.step2AlertKmh)
            }
        } else {
            if (speedKmh > policy.step2AlertKmh) 2 to ("OVERSPEED" to policy.step2AlertKmh)
            else 0 to ("" to policy.step2AlertKmh)
        }

        val currentTier = stepResult.first
        val tierLabel = stepResult.second.first
        val tierLimitKmh = stepResult.second.second

        val speedDelta = kotlin.math.abs(speedKmh - lastPersistedSpeedKmh)
        val sinceLastFlush = nowMs - lastPersistedAtMs
        val shouldFlushNormal = lastPersistedAtMs == 0L ||
            sinceLastFlush >= TELEMETRY_FLUSH_INTERVAL_MS ||
            (accumDistanceKm - lastPersistedDistanceKm >= TELEMETRY_FLUSH_MIN_DELTA_KM) ||
            (speedDelta >= TELEMETRY_FLUSH_SPEED_DELTA_KMH && sinceLastFlush >= TELEMETRY_FLUSH_MIN_SPEED_GAP_MS)

        val shouldFireTierAlert = currentTier > 0 && (
            currentTier > lastAlertTier ||
                (nowMs - lastOverspeedAlertAtMs >= OVERSPEED_ALERT_COOLDOWN_MS)
            )

        var triggerAlert = false
        var persistNormal = false
        if (shouldFireTierAlert) {
            lastAlertTier = currentTier
            lastOverspeedAlertAtMs = nowMs
            alertCount += 1
            lastPersistedAtMs = nowMs
            lastPersistedDistanceKm = accumDistanceKm
            lastPersistedSpeedKmh = speedKmh
            triggerAlert = true
        } else if (shouldFlushNormal) {
            if (currentTier == 0) {
                lastAlertTier = 0
            }
            lastPersistedAtMs = nowMs
            lastPersistedDistanceKm = accumDistanceKm
            lastPersistedSpeedKmh = speedKmh
            persistNormal = true
        }

        val ui = LiveDutyTelemetryUi(
            isTracking = true,
            hasLocationPermission = true,
            isGpsEnabled = true,
            hasGpsFix = true,
            isMockDetected = false,
            liveLatitude = location.latitude,
            liveLongitude = location.longitude,
            currentSpeedKmh = speedKmh,
            maxSpeedKmh = peakSpeedKmh,
            gpsTripDistanceKm = accumDistanceKm,
            isOverspeed = currentTier > 0,
            overspeedAlertCount = alertCount,
            lastFixTimeMs = nowMs,
            statusNote = when {
                currentTier > 0 ->
                    "$tierLabel: ${"%.1f".format(speedKmh)} km/h (> $tierLimitKmh km/h) — Admin alerted"
                !alertsEnabledForEmp ->
                    "Live GPS Odometer active (Speed alerts disabled by Admin)"
                else ->
                    "Live GPS Odometer active • Accuracy ${accuracy.toInt()}m"
            }
        )
        return ProcessedLocationOutcome(
            telemetry = ui,
            shouldPersistTelemetry = persistNormal,
            shouldTriggerSpeedAlert = triggerAlert,
            alertTierLabel = tierLabel,
            alertThresholdKmh = tierLimitKmh
        )
    }
}

@SuppressLint("MissingPermission")
@Composable
fun rememberLiveDutyGpsTelemetry(
    activeShift: AttendanceRecord?,
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    userRole: String = "STAFF",
    currentUserProfile: UserProfile? = null,
    standaloneSpeedGuardEnabled: Boolean = false,
    onPersistTelemetry: (
        shiftId: String,
        gpsDistanceKm: Double,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        maxSpeedKmh: Double
    ) -> Unit,
    onOverspeedExceeded: (
        shift: AttendanceRecord,
        speedKmh: Double,
        lat: Double,
        lng: Double,
        gpsDistanceKm: Double,
        stepLabel: String,
        thresholdKmh: Int
    ) -> Unit,
    onGpsDisabledWhileCheckedIn: (
        shift: AttendanceRecord,
        reason: String
    ) -> Unit = { _, _ -> }
): Pair<LiveDutyTelemetryUi, () -> Unit> {
    val context = LocalContext.current
    val latestPersist by rememberUpdatedState(onPersistTelemetry)
    val latestOverspeed by rememberUpdatedState(onOverspeedExceeded)
    val latestGpsDisabled by rememberUpdatedState(onGpsDisabledWhileCheckedIn)
    val latestPolicy by rememberUpdatedState(speedAlertPolicy)
    val gpsAlertTracker = remember { GpsDisableAlertTracker() }

    val serviceRunning by OdometerTelemetryBus.isServiceRunning.collectAsStateWithLifecycle()
    val serviceTelemetry by OdometerTelemetryBus.state.collectAsStateWithLifecycle()

    fun checkPermission(): Boolean {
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

    var hasPermission by remember { mutableStateOf(checkPermission()) }
    var hasBgPermission by remember { mutableStateOf(OdometerForegroundService.hasBackgroundLocationPermission(context)) }
    var gpsEnabledState by remember { mutableStateOf(isDeviceGpsEnabled(context)) }
    var telemetry by remember(activeShift?.id) {
        mutableStateOf(
            LiveDutyTelemetryUi(
                isTracking = activeShift != null && hasPermission && gpsEnabledState,
                isBackgroundServiceActive = serviceRunning,
                hasLocationPermission = hasPermission,
                hasBackgroundLocationPermission = hasBgPermission,
                isGpsEnabled = gpsEnabledState,
                hasGpsFix = (activeShift?.liveLatitude ?: 0.0) != 0.0 || (activeShift?.liveLongitude ?: 0.0) != 0.0,
                isMockDetected = activeShift?.mockLocationFlagged == true,
                liveLatitude = activeShift?.liveLatitude?.takeIf { it != 0.0 } ?: (activeShift?.checkInLat ?: 0.0),
                liveLongitude = activeShift?.liveLongitude?.takeIf { it != 0.0 } ?: (activeShift?.checkInLng ?: 0.0),
                currentSpeedKmh = activeShift?.lastSpeedKmh ?: 0.0,
                maxSpeedKmh = activeShift?.maxSpeedKmh ?: 0.0,
                gpsTripDistanceKm = activeShift?.gpsDistanceKm ?: 0.0,
                isOverspeed = (activeShift?.lastSpeedKmh ?: 0.0) > OVERSPEED_THRESHOLD_KMH,
                overspeedAlertCount = activeShift?.overspeedCount ?: 0,
                lastFixTimeMs = activeShift?.lastTelemetryAtMs ?: 0L,
                statusNote = when {
                    activeShift == null && standaloneSpeedGuardEnabled -> "Background >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard ready"
                    activeShift == null -> "Check in to start active GPS odometer & speed monitoring"
                    !gpsEnabledState -> "GPS disabled during Check-In! Admin alerted — enable GPS now"
                    !hasPermission -> "Grant GPS location permission for live odometer & speed alerts"
                    else -> "Active GPS odometer live"
                }
            )
        )
    }

    fun evaluateGpsStatus(shift: AttendanceRecord?) {
        val enabledNow = isDeviceGpsEnabled(context)
        val permNow = checkPermission()
        val bgPermNow = OdometerForegroundService.hasBackgroundLocationPermission(context)
        gpsEnabledState = enabledNow
        if (permNow != hasPermission) {
            hasPermission = permNow
        }
        if (bgPermNow != hasBgPermission) {
            hasBgPermission = bgPermNow
        }
        if (shift == null) {
            gpsAlertTracker.reset()
            return
        }
        val reason = gpsAlertTracker.evaluate(
            shiftId = shift.id,
            gpsEnabled = enabledNow,
            hasPermission = permNow
        )
        if (!enabledNow || !permNow) {
            telemetry = telemetry.copy(
                isTracking = false,
                hasLocationPermission = permNow,
                isGpsEnabled = enabledNow,
                currentSpeedKmh = 0.0,
                isOverspeed = false,
                statusNote = if (!enabledNow) {
                    "GPS disabled during Check-In / Shift! Admin alerted"
                } else {
                    "GPS permission disabled during Shift! Admin alerted"
                }
            )
        } else if (!telemetry.isGpsEnabled) {
            telemetry = telemetry.copy(
                isGpsEnabled = true,
                hasLocationPermission = true,
                isTracking = true,
                statusNote = "GPS re-enabled — live odometer resuming"
            )
        }
        if (reason != null && !serviceRunning) {
            latestGpsDisabled(shift, reason)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasPermission = granted
        val enabledNow = isDeviceGpsEnabled(context)
        gpsEnabledState = enabledNow
        telemetry = telemetry.copy(
            hasLocationPermission = granted,
            isGpsEnabled = enabledNow,
            isTracking = activeShift != null && granted && enabledNow,
            statusNote = when {
                !enabledNow -> "Device GPS is OFF — turn on GPS location"
                granted -> if (activeShift != null) "Waiting for high-accuracy GPS fix..." else "Location permission ready"
                else -> "GPS permission denied — odometer & speed tracking paused"
            }
        )
        if (activeShift != null) {
            evaluateGpsStatus(activeShift)
        }
    }

    val requestPermission = remember(permissionLauncher) {
        {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(
        activeShift?.id,
        activeShift?.travelMode,
        hasPermission,
        gpsEnabledState,
        userRole,
        currentUserProfile?.userId,
        standaloneSpeedGuardEnabled,
        speedAlertPolicy.odometerTrackingEnabled,
        speedAlertPolicy.speedAlertsEnabled,
        speedAlertPolicy.steppedAlertsEnabled,
        speedAlertPolicy.step1WarningKmh,
        speedAlertPolicy.step2AlertKmh,
        speedAlertPolicy.step3CriticalKmh,
        speedAlertPolicy.disabledStaffUids
    ) {
        val shift = activeShift
        val canStandaloneGuard = shift == null &&
            standaloneSpeedGuardEnabled &&
            currentUserProfile != null &&
            currentUserProfile.role in setOf("STAFF", "ADMIN") &&
            speedAlertPolicy.odometerTrackingEnabled &&
            speedAlertPolicy.speedAlertsEnabled &&
            hasPermission &&
            gpsEnabledState
        if (shift != null && speedAlertPolicy.odometerTrackingEnabled && hasPermission && gpsEnabledState) {
            OdometerForegroundService.startTracking(context, shift, speedAlertPolicy, userRole)
        } else if (canStandaloneGuard) {
            OdometerForegroundService.startStandaloneSpeedGuard(context, currentUserProfile!!, speedAlertPolicy)
        } else {
            OdometerForegroundService.stopTracking(context)
        }
    }

    DisposableEffect(activeShift?.id) {
        val shift = activeShift
        if (shift == null) {
            gpsAlertTracker.reset()
            onDispose { }
        } else {
            evaluateGpsStatus(shift)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    evaluateGpsStatus(shift)
                }
            }
            val filter = IntentFilter().apply {
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    addAction(LocationManager.MODE_CHANGED_ACTION)
                }
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    LaunchedEffect(activeShift?.id) {
        val shift = activeShift ?: return@LaunchedEffect
        while (true) {
            delay(GPS_STATUS_POLL_INTERVAL_MS)
            evaluateGpsStatus(shift)
        }
    }

    DisposableEffect(
        activeShift?.id,
        hasPermission,
        gpsEnabledState,
        speedAlertPolicy.odometerTrackingEnabled,
        serviceRunning
    ) {
        val shift = activeShift
        val permNow = checkPermission()
        val gpsNow = isDeviceGpsEnabled(context)
        if (permNow != hasPermission) {
            hasPermission = permNow
        }
        if (gpsNow != gpsEnabledState) {
            gpsEnabledState = gpsNow
        }

        if (shift == null && !(serviceRunning && standaloneSpeedGuardEnabled)) {
            if (!serviceRunning) {
                OdometerTelemetryBus.reset()
            }
            telemetry = LiveDutyTelemetryUi(
                isTracking = false,
                isBackgroundServiceActive = false,
                hasLocationPermission = permNow,
                hasBackgroundLocationPermission = hasBgPermission,
                isGpsEnabled = gpsNow,
                statusNote = if (standaloneSpeedGuardEnabled && !permNow) {
                    "Grant location permission for background >${speedAlertPolicy.step2AlertKmh} km/h Speed Guard"
                } else {
                    "Check in to start active GPS odometer & speed monitoring"
                }
            )
            onDispose { }
        } else if (serviceRunning) {
            // OdometerForegroundService is running and handles GPS signal continuously even on Home screen.
            onDispose { }
        } else if (!gpsNow) {
            telemetry = telemetry.copy(
                isTracking = false,
                hasLocationPermission = permNow,
                isGpsEnabled = false,
                currentSpeedKmh = 0.0,
                isOverspeed = false,
                statusNote = "GPS disabled during Check-In / Shift! Admin alerted"
            )
            onDispose { }
        } else if (!speedAlertPolicy.odometerTrackingEnabled) {
            telemetry = telemetry.copy(
                isTracking = false,
                hasLocationPermission = permNow,
                isGpsEnabled = true,
                currentSpeedKmh = 0.0,
                isOverspeed = false,
                statusNote = "Live GPS odometer & speed alerts disabled by Admin"
            )
            onDispose { }
        } else if (!permNow) {
            telemetry = telemetry.copy(
                isTracking = false,
                hasLocationPermission = false,
                isGpsEnabled = gpsNow,
                statusNote = "Location permission required for live GPS odometer & speed alerts"
            )
            onDispose { }
        } else if (shift == null) {
            onDispose { }
        } else {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, GPS_TRACKING_INTERVAL_MS)
                .setMinUpdateIntervalMillis(5_000L)
                .setMinUpdateDistanceMeters(2f)
                .setWaitForAccurateLocation(false)
                .build()

            val processor = DutyOdometerProcessor(
                shiftId = shift.id,
                shiftUserId = shift.userId,
                initialDistanceKm = shift.gpsDistanceKm,
                initialMaxSpeedKmh = shift.maxSpeedKmh,
                initialLastSpeedKmh = shift.lastSpeedKmh,
                initialOverspeedCount = shift.overspeedCount
            )

            val callback = object : LocationCallback() {
                override fun onLocationAvailability(availability: LocationAvailability) {
                    if (!availability.isLocationAvailable) {
                        evaluateGpsStatus(shift)
                    }
                }

                override fun onLocationResult(result: LocationResult) {
                    val loc = result.lastLocation ?: return
                    val outcome = processor.processLocation(loc, latestPolicy)
                    telemetry = outcome.telemetry
                    if (outcome.shouldTriggerSpeedAlert) {
                        latestOverspeed(
                            shift,
                            outcome.telemetry.currentSpeedKmh,
                            loc.latitude,
                            loc.longitude,
                            outcome.telemetry.gpsTripDistanceKm,
                            outcome.alertTierLabel,
                            outcome.alertThresholdKmh
                        )
                    } else if (outcome.shouldPersistTelemetry) {
                        latestPersist(
                            shift.id,
                            outcome.telemetry.gpsTripDistanceKm,
                            loc.latitude,
                            loc.longitude,
                            outcome.telemetry.currentSpeedKmh,
                            outcome.telemetry.maxSpeedKmh
                        )
                    }
                }
            }

            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            onDispose {
                client.removeLocationUpdates(callback)
            }
        }
    }

    val effectiveTelemetry = if (serviceRunning && (activeShift != null || standaloneSpeedGuardEnabled)) {
        serviceTelemetry.copy(
            isBackgroundServiceActive = true,
            hasLocationPermission = hasPermission,
            hasBackgroundLocationPermission = hasBgPermission,
            isGpsEnabled = gpsEnabledState,
            isStandaloneSpeedGuardActive = activeShift == null && standaloneSpeedGuardEnabled
        )
    } else {
        telemetry.copy(
            hasLocationPermission = hasPermission,
            hasBackgroundLocationPermission = hasBgPermission,
            isGpsEnabled = gpsEnabledState
        )
    }

    return effectiveTelemetry to requestPermission
}
