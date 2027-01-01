package com.example.ui.modules

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.CustomerServiceTicket
import com.example.data.FiberCutReport
import com.example.data.MapTileProviderConfig
import com.example.data.OfficeLocationConfig
import com.example.data.ServiceTicket
import com.example.data.SpeedAlertPolicy
import com.example.data.StaffLocationRecord
import com.example.data.UserProfile
import com.example.location.DrivingRouteReplayBuilder
import com.example.location.DrivingRouteStore
import com.example.location.LiveDutyTelemetryUi
import com.example.location.NearbyPlace
import com.example.location.OVERSPEED_THRESHOLD_KMH
import com.example.location.PlaceLookupHelper
import com.example.location.ResolvedLocationPlaces
import com.example.maps.EffectiveMapMode
import com.example.maps.OfflineMapRepository
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FocusedEmployeeMapTarget(
    val userId: String,
    val name: String,
    val employeeId: String,
    val lat: Double,
    val lng: Double,
    val speedKmh: Double,
    val distanceKm: Double,
    val trackingActive: Boolean,
    val timestampLabel: String
)

@Composable
fun FieldMapScreen(
    fiberCuts: List<FiberCutReport>,
    tickets: List<ServiceTicket>,
    attendance: List<AttendanceRecord>,
    liveTelemetry: LiveDutyTelemetryUi = LiveDutyTelemetryUi(),
    currentUserId: String = "",
    modifier: Modifier = Modifier,
    isAdmin: Boolean = false,
    staffLocations: List<StaffLocationRecord> = emptyList(),
    serviceTickets: List<CustomerServiceTicket> = emptyList(),
    offices: List<OfficeLocationConfig> = emptyList(),
    mapConfig: MapTileProviderConfig = MapTileProviderConfig(),
    offlineMapRepo: OfflineMapRepository? = null,
    focusedStaffUid: String? = null,
    staffUsers: List<UserProfile> = emptyList(),
    onFocusStaff: (String) -> Unit = {},
    onClearFocusedStaff: () -> Unit = {},
    onOpenOfflineMaps: () -> Unit = {},
    onRequestLocationPermission: () -> Unit = {},
    focusedTicketId: String? = null,
    onClearFocusedTicket: () -> Unit = {},
    speedAlerts: List<CustomerNotification> = emptyList(),
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    onSaveSpeedAlertPolicy: (SpeedAlertPolicy) -> Unit = {},
    standaloneSpeedGuardEnabled: Boolean = false,
    onToggleStandaloneSpeedGuard: (Boolean) -> Unit = {},
    onClearOverspeedLogs: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf("ALL") }
    var oneShotLat by remember { mutableStateOf(0.0) }
    var oneShotLng by remember { mutableStateOf(0.0) }
    var gpsStatusNote by remember { mutableStateOf<String?>(null) }
    var zoomRequestNonce by remember { mutableIntStateOf(0) }
    var manualPlaceFocus by remember { mutableStateOf<NearbyPlace?>(null) }
    var resolvedPlaces by remember { mutableStateOf(ResolvedLocationPlaces()) }
    var isLookingUpPlaces by remember { mutableStateOf(false) }

    // Admin Driving Route Replay state
    var replayStaffUid by remember(focusedStaffUid, staffUsers) {
        mutableStateOf(
            focusedStaffUid?.takeIf { it.isNotBlank() }
                ?: staffUsers.firstOrNull()?.userId
                ?: ""
        )
    }
    var replayDateFilter by remember { mutableStateOf<String?>(null) }
    var replayPointIndex by remember { mutableStateOf(0) }
    var isReplaying by remember { mutableStateOf(false) }
    var replaySpeedMultiplier by remember { mutableStateOf(1) }
    var routeVersion by remember { mutableIntStateOf(0) }

    val recordedRoutePoints = remember(context, replayStaffUid, isAdmin, routeVersion) {
        if (isAdmin && replayStaffUid.isNotBlank()) {
            DrivingRouteStore.readPoints(context, replayStaffUid)
        } else {
            emptyList()
        }
    }
    val replayAvailableDates = remember(replayStaffUid, recordedRoutePoints, attendance, speedAlerts, isAdmin) {
        if (isAdmin && replayStaffUid.isNotBlank()) {
            DrivingRouteReplayBuilder.availableDatesForStaff(
                staffUid = replayStaffUid,
                recordedPoints = recordedRoutePoints,
                attendance = attendance,
                speedAlerts = speedAlerts
            )
        } else {
            emptyList()
        }
    }
    val replayRoutePoints = remember(
        replayStaffUid,
        replayDateFilter,
        recordedRoutePoints,
        attendance,
        staffLocations,
        speedAlerts,
        speedAlertPolicy.step2AlertKmh,
        isAdmin
    ) {
        if (isAdmin && replayStaffUid.isNotBlank()) {
            DrivingRouteReplayBuilder.buildRoutePoints(
                staffUid = replayStaffUid,
                dateFilter = replayDateFilter,
                recordedPoints = recordedRoutePoints,
                attendance = attendance,
                staffLocations = staffLocations,
                speedAlerts = speedAlerts,
                overspeedThresholdKmh = speedAlertPolicy.step2AlertKmh
            )
        } else {
            emptyList()
        }
    }

    LaunchedEffect(replayStaffUid, replayDateFilter, replayRoutePoints.size) {
        if (replayPointIndex >= replayRoutePoints.size) {
            replayPointIndex = (replayRoutePoints.size - 1).coerceAtLeast(0)
        }
    }

    LaunchedEffect(isReplaying, replaySpeedMultiplier, replayRoutePoints.size) {
        if (isReplaying && replayRoutePoints.size >= 2) {
            val delayMs = when (replaySpeedMultiplier) {
                4 -> 250L
                2 -> 500L
                else -> 1000L
            }
            while (isReplaying && replayPointIndex < replayRoutePoints.lastIndex) {
                delay(delayMs)
                replayPointIndex += 1
            }
            if (replayPointIndex >= replayRoutePoints.lastIndex) {
                isReplaying = false
            }
        }
    }

    LaunchedEffect(focusedStaffUid) {
        if (!focusedStaffUid.isNullOrBlank() && filter !in listOf("ALL", "STAFF")) {
            filter = "ALL"
        }
    }
    LaunchedEffect(focusedTicketId) {
        if (!focusedTicketId.isNullOrBlank() && filter !in listOf("ALL", "COMPLAINTS")) {
            filter = "ALL"
        }
    }

    val isOnline by (offlineMapRepo?.isOnline?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(true) })
    val packs by (offlineMapRepo?.packs?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyList()) })
    val effectiveMode by (offlineMapRepo?.effectiveMapMode?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(EffectiveMapMode.ONLINE) })

    val hasLocationPermission = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    // When FieldMapScreen opens and live 15s duty telemetry isn't active (e.g., checked out / Admin view),
    // obtain a local on-screen GPS fix for the MY_GPS marker ONLY without writing to Firebase.
    LaunchedEffect(hasLocationPermission, liveTelemetry.hasGpsFix) {
        if (hasLocationPermission && (!liveTelemetry.hasGpsFix || liveTelemetry.liveLatitude == 0.0)) {
            fetchCurrentLocation(
                context = context,
                onResult = { lat, lng, _ ->
                    oneShotLat = lat
                    oneShotLng = lng
                    gpsStatusNote = null
                },
                onError = { err -> gpsStatusNote = err }
            )
        }
    }

    val currentGpsLat = if (liveTelemetry.hasGpsFix && liveTelemetry.liveLatitude != 0.0) {
        liveTelemetry.liveLatitude
    } else oneShotLat
    val currentGpsLng = if (liveTelemetry.hasGpsFix && liveTelemetry.liveLongitude != 0.0) {
        liveTelemetry.liveLongitude
    } else oneShotLng

    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.US) }

    val focusedTarget = remember(focusedStaffUid, staffLocations, attendance, staffUsers, liveTelemetry, currentUserId) {
        val uid = focusedStaffUid?.takeIf { it.isNotBlank() } ?: return@remember null
        val staffLoc = staffLocations.firstOrNull { it.userId == uid }
        val latestAtt = attendance.filter { it.userId == uid }
            .maxByOrNull { maxOf(it.lastTelemetryAtMs, it.checkOutTimeMs, it.checkInTimeMs) }
        val user = staffUsers.firstOrNull { it.userId == uid }
        val isSelf = uid == currentUserId

        val lat = when {
            isSelf && liveTelemetry.hasGpsFix && liveTelemetry.liveLatitude != 0.0 -> liveTelemetry.liveLatitude
            staffLoc != null && staffLoc.latitude != 0.0 -> staffLoc.latitude
            latestAtt != null && latestAtt.liveLatitude != 0.0 -> latestAtt.liveLatitude
            latestAtt != null && latestAtt.checkInLat != 0.0 -> latestAtt.checkInLat
            else -> 0.0
        }
        val lng = when {
            isSelf && liveTelemetry.hasGpsFix && liveTelemetry.liveLongitude != 0.0 -> liveTelemetry.liveLongitude
            staffLoc != null && staffLoc.longitude != 0.0 -> staffLoc.longitude
            latestAtt != null && latestAtt.liveLongitude != 0.0 -> latestAtt.liveLongitude
            latestAtt != null && latestAtt.checkInLng != 0.0 -> latestAtt.checkInLng
            else -> 0.0
        }
        val spd = when {
            isSelf && liveTelemetry.hasGpsFix -> liveTelemetry.currentSpeedKmh
            staffLoc != null -> staffLoc.speedKmh
            latestAtt != null -> latestAtt.lastSpeedKmh
            else -> 0.0
        }
        val dist = staffLoc?.gpsDistanceKm ?: latestAtt?.gpsDistanceKm ?: 0.0
        val tsMs = when {
            isSelf && liveTelemetry.lastFixTimeMs > 0L -> liveTelemetry.lastFixTimeMs
            staffLoc != null && staffLoc.timestampMs > 0L -> staffLoc.timestampMs
            latestAtt != null -> maxOf(latestAtt.lastTelemetryAtMs, latestAtt.checkOutTimeMs, latestAtt.checkInTimeMs)
            else -> 0L
        }
        FocusedEmployeeMapTarget(
            userId = uid,
            name = staffLoc?.employeeName?.ifBlank { null }
                ?: latestAtt?.employeeName?.ifBlank { null }
                ?: user?.name?.ifBlank { null }
                ?: "Employee",
            employeeId = staffLoc?.employeeId?.ifBlank { null }
                ?: latestAtt?.employeeId?.ifBlank { null }
                ?: user?.employeeId?.ifBlank { null }
                ?: uid.take(6).uppercase(),
            lat = lat,
            lng = lng,
            speedKmh = spd,
            distanceKm = dist,
            trackingActive = staffLoc?.trackingActive ?: (latestAtt?.status == "CHECKED_IN"),
            timestampLabel = if (tsMs > 0L) timeFmt.format(Date(tsMs)) else "No GPS timestamp yet"
        )
    }

    val focusedTicket = remember(focusedTicketId, serviceTickets) {
        val tid = focusedTicketId?.takeIf { it.isNotBlank() } ?: return@remember null
        serviceTickets.firstOrNull { it.id == tid || it.ticketNumber == tid }
    }

    val effectiveCenterLat = manualPlaceFocus?.lat?.takeIf { it != 0.0 }
        ?: focusedTicket?.latitude?.takeIf { it != 0.0 }
        ?: focusedTarget?.lat?.takeIf { it != 0.0 }
        ?: currentGpsLat.takeIf { it != 0.0 }
        ?: 18.0453
    val effectiveCenterLng = manualPlaceFocus?.lng?.takeIf { it != 0.0 }
        ?: focusedTicket?.longitude?.takeIf { it != 0.0 }
        ?: focusedTarget?.lng?.takeIf { it != 0.0 }
        ?: currentGpsLng.takeIf { it != 0.0 }
        ?: 78.2608
    val lookupLat = focusedTarget?.lat?.takeIf { it != 0.0 }
        ?: focusedTicket?.latitude?.takeIf { it != 0.0 }
        ?: currentGpsLat.takeIf { it != 0.0 }
        ?: 0.0
    val lookupLng = focusedTarget?.lng?.takeIf { it != 0.0 }
        ?: focusedTicket?.longitude?.takeIf { it != 0.0 }
        ?: currentGpsLng.takeIf { it != 0.0 }
        ?: 0.0

    LaunchedEffect(focusedStaffUid, focusedTicketId) {
        manualPlaceFocus = null
        zoomRequestNonce += 1
    }

    LaunchedEffect(lookupLat, lookupLng) {
        if (lookupLat == 0.0 && lookupLng == 0.0) {
            resolvedPlaces = ResolvedLocationPlaces()
            isLookingUpPlaces = false
            return@LaunchedEffect
        }
        PlaceLookupHelper.getCached(lookupLat, lookupLng)?.let {
            resolvedPlaces = it
            isLookingUpPlaces = false
            return@LaunchedEffect
        }
        isLookingUpPlaces = true
        val fetched = PlaceLookupHelper.resolveLocationAndNearby(
            context = context,
            lat = lookupLat,
            lng = lookupLng,
            radiusMeters = 550
        )
        resolvedPlaces = fetched
        isLookingUpPlaces = false
    }

    val effectiveStyleUrl = remember(isOnline, packs, mapConfig.styleUrl, effectiveCenterLat, effectiveCenterLng) {
        offlineMapRepo?.resolveEffectiveStyleUrl(
            configuredRemoteUrl = mapConfig.styleUrl,
            targetLat = effectiveCenterLat,
            targetLng = effectiveCenterLng
        ) ?: mapConfig.styleUrl.ifBlank { MapTileProviderConfig.DEFAULT_OSM_STYLE_URL }
    }

    val allPins = remember(
        fiberCuts,
        tickets,
        serviceTickets,
        attendance,
        staffLocations,
        offices,
        filter,
        liveTelemetry,
        currentGpsLat,
        currentGpsLng,
        currentUserId,
        isAdmin
    ) {
        buildList {
            // 1. Current device GPS position pin
            if ((filter == "ALL" || filter == "GPS") && (currentGpsLat != 0.0 || currentGpsLng != 0.0)) {
                val ts = if (liveTelemetry.lastFixTimeMs > 0L) timeFmt.format(Date(liveTelemetry.lastFixTimeMs)) else "Current Fix"
                add(
                    NetworkMapPin(
                        id = "my_gps_position",
                        title = "My Current GPS",
                        subtitle = if (liveTelemetry.hasGpsFix) {
                            "15s Active Tracking • ${"%.1f".format(Locale.US, liveTelemetry.currentSpeedKmh)} km/h • $ts"
                        } else {
                            "Local Device GPS • $ts"
                        },
                        lat = currentGpsLat,
                        lng = currentGpsLng,
                        isAlert = false,
                        category = MapPinCategory.MY_GPS,
                        timestampLabel = ts,
                        trackingActive = liveTelemetry.hasGpsFix
                    )
                )
            }

            // 2. Staff locations (Admin sees up to 10+ staff records; Staff sees only their own record)
            if (filter == "ALL" || filter == "STAFF") {
                val permittedLocations = if (isAdmin) {
                    staffLocations.take(10)
                } else {
                    staffLocations.filter { it.userId == currentUserId }
                }
                val coveredUids = mutableSetOf<String>()

                permittedLocations.forEach { loc ->
                    val isSelf = currentUserId.isNotBlank() && loc.userId == currentUserId
                    val pinLat = if (isSelf && liveTelemetry.hasGpsFix && liveTelemetry.liveLatitude != 0.0) {
                        liveTelemetry.liveLatitude
                    } else loc.latitude
                    val pinLng = if (isSelf && liveTelemetry.hasGpsFix && liveTelemetry.liveLongitude != 0.0) {
                        liveTelemetry.liveLongitude
                    } else loc.longitude
                    val speed = if (isSelf && liveTelemetry.hasGpsFix) liveTelemetry.currentSpeedKmh else loc.speedKmh
                    val tsMillis = if (isSelf && liveTelemetry.lastFixTimeMs > 0L) liveTelemetry.lastFixTimeMs else loc.timestampMs
                    val tsLabel = if (tsMillis > 0L) timeFmt.format(Date(tsMillis)) else "No timestamp"
                    val stateLabel = if (loc.trackingActive) "LIVE 15s" else "CHECKED OUT"
                    val coordsDetail = buildString {
                        if (loc.checkInLat != 0.0 || loc.checkInLng != 0.0) {
                            append("In ${"%.4f".format(Locale.US, loc.checkInLat)},${"%.4f".format(Locale.US, loc.checkInLng)}")
                        }
                        if (loc.checkOutLat != 0.0 || loc.checkOutLng != 0.0) {
                            if (isNotEmpty()) append(" • ")
                            append("Out ${"%.4f".format(Locale.US, loc.checkOutLat)},${"%.4f".format(Locale.US, loc.checkOutLng)}")
                        }
                    }
                    coveredUids += loc.userId
                    add(
                        NetworkMapPin(
                            id = "staff_${loc.userId.ifBlank { loc.id }}",
                            title = "${loc.employeeName.ifBlank { "Staff" }} (${loc.employeeId.ifBlank { "EMP" }})",
                            subtitle = "$stateLabel • ${"%.1f".format(Locale.US, speed)} km/h • +${"%.2f".format(Locale.US, loc.gpsDistanceKm)} km • $tsLabel" +
                                if (coordsDetail.isNotBlank()) " • $coordsDetail" else "",
                            lat = pinLat,
                            lng = pinLng,
                            isAlert = speed > OVERSPEED_THRESHOLD_KMH,
                            category = MapPinCategory.STAFF,
                            timestampLabel = tsLabel,
                            trackingActive = loc.trackingActive
                        )
                    )
                }

                // Fallback merge from checked-in (or focused) attendance records not yet in staff_locations
                attendance.filter {
                    (it.status == "CHECKED_IN" || it.userId == focusedStaffUid) &&
                        it.userId !in coveredUids &&
                        (isAdmin || it.userId == currentUserId)
                }.take((10 - coveredUids.size).coerceAtLeast(1)).forEach { att ->
                    val pinLat = att.liveLatitude.takeIf { it != 0.0 } ?: att.checkInLat
                    val pinLng = att.liveLongitude.takeIf { it != 0.0 } ?: att.checkInLng
                    val tsMillis = att.lastTelemetryAtMs.takeIf { it > 0L } ?: att.checkInTimeMs
                    val tsLabel = if (tsMillis > 0L) timeFmt.format(Date(tsMillis)) else "Checked In"
                    val totalOdo = att.startOdometerKm.toDouble() + att.gpsDistanceKm
                    val speedAlert = att.maxSpeedKmh > OVERSPEED_THRESHOLD_KMH || att.lastSpeedKmh > OVERSPEED_THRESHOLD_KMH
                    coveredUids += att.userId
                    add(
                        NetworkMapPin(
                            id = "att_${att.userId}",
                            title = "${att.employeeName} (${att.employeeId})",
                            subtitle = "${if (att.status == "CHECKED_IN") "LIVE 15s" else att.status} • Odo ${"%.1f".format(Locale.US, totalOdo)} km • ${"%.1f".format(Locale.US, att.lastSpeedKmh)} km/h • $tsLabel",
                            lat = pinLat,
                            lng = pinLng,
                            isAlert = speedAlert,
                            category = MapPinCategory.STAFF,
                            timestampLabel = tsLabel,
                            trackingActive = att.status == "CHECKED_IN"
                        )
                    )
                }
            }

            // 3. Customer complaint locations (new service tickets + legacy tickets)
            if (filter == "ALL" || filter == "COMPLAINTS") {
                serviceTickets.forEach { st ->
                    add(
                        NetworkMapPin(
                            id = "svc_${st.id}",
                            title = "Complaint ${st.ticketNumber.ifBlank { st.category }}: ${st.customerName.ifBlank { "Customer" }}",
                            subtitle = "${st.status} • ${st.address.ifBlank { st.category }}" +
                                if (st.assignedStaffName.isNotBlank()) " • Tech: ${st.assignedStaffName}" else "",
                            lat = st.latitude,
                            lng = st.longitude,
                            isAlert = st.status !in listOf("CLOSED", "COMPLETED"),
                            category = MapPinCategory.COMPLAINT
                        )
                    )
                }
                tickets.forEach { t ->
                    add(
                        NetworkMapPin(
                            id = "ticket_${t.id}",
                            title = "Ticket: ${t.title.ifBlank { t.category }}",
                            subtitle = "${t.customerName.ifBlank { "Customer" }} • ${t.status}",
                            lat = t.latitude,
                            lng = t.longitude,
                            isAlert = t.status != "COMPLETED",
                            category = MapPinCategory.COMPLAINT
                        )
                    )
                }
            }

            // 4. Technician service locations (Fiber cuts + dispatch offices)
            if (filter == "ALL" || filter == "TECH") {
                fiberCuts.forEach { cut ->
                    add(
                        NetworkMapPin(
                            id = "cut_${cut.id}",
                            title = "Tech Fiber Site: ${cut.routeSection}",
                            subtitle = "${cut.technicianName.ifBlank { "Technician" }} • ${cut.cableType} • ${cut.coreColour} • ${cut.status}",
                            lat = cut.latitude,
                            lng = cut.longitude,
                            isAlert = cut.status != "RESTORED",
                            category = MapPinCategory.TECH_SERVICE
                        )
                    )
                }
                offices.filter { it.active }.forEach { office ->
                    add(
                        NetworkMapPin(
                            id = "office_${office.officeKey}",
                            title = "Service Hub: ${office.name}",
                            subtitle = "${office.address} • ${office.radiusMeters.toInt()}m geofence",
                            lat = office.latitude,
                            lng = office.longitude,
                            isAlert = false,
                            category = MapPinCategory.OFFICE
                        )
                    )
                }
            }
        }
    }

    val validPins = remember(allPins, resolvedPlaces.nearbyPlaces, focusedTarget, focusedTicket) {
        val base = allPins.filter { it.lat != 0.0 || it.lng != 0.0 }
        val placePins = if (focusedTarget != null || focusedTicket != null) {
            resolvedPlaces.nearbyPlaces.take(8).mapIndexed { idx, np ->
                NetworkMapPin(
                    id = "nearby_${idx}_${np.name.take(12)}",
                    title = np.name,
                    subtitle = "${np.type.replaceFirstChar { it.uppercase() }} • ${np.distanceMeters}m away",
                    lat = np.lat,
                    lng = np.lng,
                    isAlert = false,
                    category = MapPinCategory.NEARBY_PLACE
                )
            }
        } else {
            emptyList()
        }
        base + placePins
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("field_map_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "OpenStreetMap Field Map",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${effectiveMode.label} • ${if (isAdmin) "All Staff (up to 10)" else "My Duty GPS"}, Complaints & Tech Sites",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = onOpenOfflineMaps,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("open_offline_maps_button")
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Offline Maps (${packs.size})")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!hasLocationPermission) {
                    Button(
                        onClick = onRequestLocationPermission,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("map_enable_gps_button")
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Enable GPS")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            onClearFocusedTicket()
                            onClearFocusedStaff()
                            fetchCurrentLocation(
                                context = context,
                                onResult = { lat, lng, _ ->
                                    oneShotLat = lat
                                    oneShotLng = lng
                                    gpsStatusNote = null
                                },
                                onError = { err -> gpsStatusNote = err }
                            )
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("map_refresh_gps_button")
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("My Location")
                    }
                }
                offlineMapRepo?.connectivityObserver?.let { obs ->
                    val manual by obs.manualOfflineOverride.collectAsStateWithLifecycle()
                    FilterChip(
                        selected = manual == true,
                        onClick = { obs.setManualOfflineOverride(if (manual == true) null else true) },
                        label = { Text(if (manual == true) "Offline Mode ON" else "Test Offline") },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("field_map_toggle_offline")
                    )
                }
            }
            gpsStatusNote?.let { note ->
                Spacer(Modifier.height(4.dp))
                Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All",
                    "STAFF" to if (isAdmin) "Staff (${staffLocations.take(10).size})" else "My Status",
                    "COMPLAINTS" to "Complaints",
                    "TECH" to "Tech & Hubs",
                    "GPS" to "My GPS"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("map_filter_${key.lowercase()}")
                    )
                }
            }
        }

        if (isAdmin && staffUsers.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Track:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    staffUsers.forEach { staff ->
                        val isSelected = staff.userId == focusedStaffUid
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                if (isSelected) {
                                    manualPlaceFocus = null
                                    zoomRequestNonce += 1
                                } else {
                                    onFocusStaff(staff.userId)
                                }
                            },
                            label = {
                                Text(
                                    text = staff.name.ifBlank { staff.employeeId },
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.PersonPinCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("track_staff_chip_${staff.userId}")
                        )
                    }
                }
            }
        }

        if (focusedTarget != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = NavyBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("focused_employee_tracking_banner")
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PersonPinCircle, contentDescription = null, tint = Saffron)
                                Column {
                                    Text(
                                        text = "Tracking: ${focusedTarget.name} (${focusedTarget.employeeId})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = IndianWhite
                                    )
                                    Text(
                                        text = if (focusedTarget.lat != 0.0 || focusedTarget.lng != 0.0) {
                                            "${"%.5f".format(Locale.US, focusedTarget.lat)}, ${"%.5f".format(Locale.US, focusedTarget.lng)} • ${"%.1f".format(Locale.US, focusedTarget.speedKmh)} km/h • +${"%.2f".format(Locale.US, focusedTarget.distanceKm)} km"
                                        } else {
                                            "No GPS fix recorded yet — Waiting for employee GPS"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Saffron
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    manualPlaceFocus = null
                                    onClearFocusedStaff()
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("clear_focused_employee_button")
                            ) {
                                Text("Show All", color = IndianWhite)
                            }
                        }

                        if (focusedTarget.lat != 0.0 || focusedTarget.lng != 0.0) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = IndianWhite.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Place,
                                            contentDescription = "Current location area",
                                            tint = Saffron,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = when {
                                                resolvedPlaces.addressLabel.isNotBlank() -> resolvedPlaces.addressLabel
                                                isLookingUpPlaces -> "Finding street & nearby place names..."
                                                else -> "Area name unavailable (showing coordinates)"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = IndianWhite
                                        )
                                    }
                                    if (resolvedPlaces.nearbyPlaces.isNotEmpty()) {
                                        Text(
                                            text = "Nearby Places (tap to zoom):",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IndianWhite.copy(alpha = 0.8f)
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            resolvedPlaces.nearbyPlaces.forEach { np ->
                                                val isFocusedPlace = manualPlaceFocus?.name == np.name
                                                AssistChip(
                                                    onClick = {
                                                        manualPlaceFocus = np
                                                        zoomRequestNonce += 1
                                                    },
                                                    label = {
                                                        Text(
                                                            text = np.labelWithDistance,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (isFocusedPlace) NavyBlue else IndianWhite
                                                        )
                                                    },
                                                    colors = AssistChipDefaults.assistChipColors(
                                                        containerColor = if (isFocusedPlace) Saffron else IndianWhite.copy(alpha = 0.16f)
                                                    ),
                                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        manualPlaceFocus = null
                                        zoomRequestNonce += 1
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("zoom_street_employee_button")
                                ) {
                                    Icon(Icons.Default.ZoomIn, contentDescription = null, tint = Saffron, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Zoom Street", color = IndianWhite)
                                }
                                Button(
                                    onClick = {
                                        val navUri = Uri.parse("google.navigation:q=${focusedTarget.lat},${focusedTarget.lng}")
                                        val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${focusedTarget.lat},${focusedTarget.lng}")).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        try {
                                            context.startActivity(navIntent)
                                        } catch (_: Exception) {
                                            try { context.startActivity(fallback) } catch (_: Exception) {}
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("navigate_employee_button")
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Navigate")
                                }
                            }
                        }

                        Text(
                            text = "${if (focusedTarget.trackingActive) "LIVE ACTIVE SHIFT" else "LAST RECORDED GPS"} • Updated: ${focusedTarget.timestampLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianWhite.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        if (focusedTicket != null && (focusedTicket.latitude != 0.0 || focusedTicket.longitude != 0.0)) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = IndianGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("focused_customer_ticket_banner")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Customer Location: ${focusedTicket.ticketNumber} (${focusedTicket.customerName})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianWhite
                                )
                                Text(
                                    text = "${focusedTicket.category} • ${focusedTicket.address}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndianWhite.copy(alpha = 0.9f)
                                )
                                Text(
                                    text = "${"%.5f".format(Locale.US, focusedTicket.latitude)}, ${"%.5f".format(Locale.US, focusedTicket.longitude)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IndianWhite
                                )
                            }
                            TextButton(onClick = onClearFocusedTicket) {
                                Text("Clear", color = IndianWhite)
                            }
                        }
                        Button(
                            onClick = {
                                val navUri = Uri.parse("google.navigation:q=${focusedTicket.latitude},${focusedTicket.longitude}")
                                val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${focusedTicket.latitude},${focusedTicket.longitude}")).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                try {
                                    context.startActivity(navIntent)
                                } catch (_: Exception) {
                                    try { context.startActivity(fallback) } catch (_: Exception) {}
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start Turn-by-Turn Navigation")
                        }
                    }
                }
            }
        }

        if (isAdmin) {
            item {
                AdminBackgroundOverspeedCard(
                    speedAlertPolicy = speedAlertPolicy,
                    standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                    onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard,
                    onSaveSpeedAlertPolicy = onSaveSpeedAlertPolicy,
                    onClearOverspeedLogs = onClearOverspeedLogs,
                    overspeedLogCount = speedAlerts.size
                )
            }
            item {
                AdminDrivingReplayCard(
                    staffUsers = staffUsers,
                    selectedStaffUid = replayStaffUid,
                    onSelectStaff = { uid ->
                        replayStaffUid = uid
                        replayDateFilter = null
                        replayPointIndex = 0
                        isReplaying = false
                        onFocusStaff(uid)
                    },
                    availableDates = replayAvailableDates,
                    selectedDateFilter = replayDateFilter,
                    onSelectDateFilter = { dateKey ->
                        replayDateFilter = dateKey
                        replayPointIndex = 0
                        isReplaying = false
                    },
                    routePoints = replayRoutePoints,
                    replayPointIndex = replayPointIndex,
                    onReplayIndexChange = { idx ->
                        isReplaying = false
                        replayPointIndex = idx
                    },
                    isReplaying = isReplaying,
                    onToggleReplay = {
                        if (replayRoutePoints.size >= 2) {
                            if (!isReplaying && replayPointIndex >= replayRoutePoints.lastIndex) {
                                replayPointIndex = 0
                            }
                            isReplaying = !isReplaying
                        }
                    },
                    onResetReplay = {
                        isReplaying = false
                        replayPointIndex = 0
                    },
                    replaySpeedMultiplier = replaySpeedMultiplier,
                    onCycleSpeedMultiplier = {
                        replaySpeedMultiplier = when (replaySpeedMultiplier) {
                            1 -> 2
                            2 -> 4
                            else -> 1
                        }
                    },
                    overspeedThresholdKmh = speedAlertPolicy.step2AlertKmh,
                    onClearRouteLogs = {
                        if (replayStaffUid.isNotBlank()) {
                            DrivingRouteStore.clearPoints(context, replayStaffUid)
                            isReplaying = false
                            replayPointIndex = 0
                            routeVersion += 1
                        }
                    }
                )
            }
        }

        item {
            val activeReplayCenter = if (isAdmin && replayPointIndex in replayRoutePoints.indices) {
                replayRoutePoints[replayPointIndex]
            } else null
            CorridorMapCard(
                pins = validPins,
                styleUrl = effectiveStyleUrl,
                isOnline = isOnline,
                hasOfflinePack = packs.any { it.completedResources > 0L },
                attributionText = mapConfig.attributionText.ifBlank { "© OpenStreetMap contributors" },
                centerLat = activeReplayCenter?.lat?.takeIf { it != 0.0 } ?: effectiveCenterLat,
                centerLng = activeReplayCenter?.lng?.takeIf { it != 0.0 } ?: effectiveCenterLng,
                initialZoom = when {
                    manualPlaceFocus != null -> 17.5
                    activeReplayCenter != null -> 16.5
                    focusedTicket != null && (focusedTicket.latitude != 0.0 || focusedTicket.longitude != 0.0) -> 17.0
                    focusedTarget != null && (focusedTarget.lat != 0.0 || focusedTarget.lng != 0.0) -> 17.0
                    currentGpsLat != 0.0 || currentGpsLng != 0.0 -> 15.0
                    else -> 12.0
                },
                zoomRequestNonce = zoomRequestNonce,
                routePoints = if (isAdmin) replayRoutePoints else emptyList(),
                replayPointIndex = if (isAdmin) replayPointIndex else -1
            )
        }

        if (validPins.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.LocationOn,
                    title = "No GPS Telemetry Pins Yet",
                    subtitle = "Enable GPS or capture coordinates while logging Attendance, Fiber Cuts, or Customer Complaints to see live pins."
                )
            }
        } else {
            items(validPins, key = { it.id }) { pin ->
                val staffUidFromPin = when {
                    pin.id.startsWith("staff_") -> pin.id.removePrefix("staff_")
                    pin.id.startsWith("att_") -> pin.id.removePrefix("att_")
                    else -> null
                }
                val isFocusedPin = staffUidFromPin != null && staffUidFromPin == focusedStaffUid
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isFocusedPin) NavyContainer else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .then(
                            if (staffUidFromPin != null && isAdmin) {
                                Modifier.clickable { onFocusStaff(staffUidFromPin) }
                            } else Modifier
                        )
                        .testTag("map_pin_card_${pin.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val icon = when {
                            pin.isAlert -> Icons.Default.Warning
                            pin.category == MapPinCategory.MY_GPS -> Icons.Default.MyLocation
                            pin.category == MapPinCategory.STAFF -> Icons.Default.PersonPinCircle
                            pin.category == MapPinCategory.COMPLAINT -> Icons.Default.SupportAgent
                            else -> Icons.Default.LocationOn
                        }
                        val tint = when {
                            pin.isAlert -> Saffron
                            pin.category == MapPinCategory.MY_GPS -> NavyBlue
                            pin.category == MapPinCategory.STAFF -> IndianGreen
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = pin.category.label,
                            tint = tint
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    pin.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadge(text = if (isFocusedPin) "TRACKING" else pin.category.label)
                            }
                            Text(
                                pin.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${"%.5f".format(Locale.US, pin.lat)}, ${"%.5f".format(Locale.US, pin.lng)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (isFocusedPin && resolvedPlaces.addressLabel.isNotBlank()) {
                                Text(
                                    text = "Near: ${resolvedPlaces.addressLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = IndianGreen
                                )
                            }
                            if (pin.category == MapPinCategory.COMPLAINT) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        val navIntent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("google.navigation:q=${pin.lat},${pin.lng}")
                                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        val fallbackIntent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${pin.lat},${pin.lng}")
                                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        try {
                                            context.startActivity(navIntent)
                                        } catch (_: Exception) {
                                            try { context.startActivity(fallbackIntent) } catch (_: Exception) {}
                                        }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp), tint = IndianGreen)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Navigate Customer", color = IndianGreen)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
