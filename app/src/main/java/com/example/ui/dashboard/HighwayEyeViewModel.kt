package com.example.ui.dashboard

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AttendanceRecord
import com.example.data.DashboardMetrics
import com.example.data.ExpenseRecord
import com.example.data.FiberCutReport
import com.example.data.HighwayEyeRepository
import com.example.data.InventoryItem
import com.example.data.LeaveRequest
import com.example.data.MapTileProviderConfig
import com.example.data.MaterialRequest
import com.example.data.PaymentRecord
import com.example.data.ProfileActivationResult
import com.example.data.ServiceTicket
import com.example.data.SpeedAlertPolicy
import com.example.data.StaffLocationRecord
import com.example.data.StaffRegistryEntry
import com.example.data.UiState
import com.example.data.UpiConfig
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.data.unwrapFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class HighwayEyeViewModel(
    private val repository: HighwayEyeRepository,
    private val currentUserId: String,
    initialRoleHint: UserRole
) : ViewModel() {

    private val _preferredRole = MutableStateFlow(initialRoleHint)

    private val _activationState = MutableStateFlow<UiState<ProfileActivationResult>>(UiState.Loading)
    val activationState: StateFlow<UiState<ProfileActivationResult>> = _activationState.asStateFlow()

    private val _actionFeedback = MutableStateFlow<String?>(null)
    val actionFeedback: StateFlow<String?> = _actionFeedback.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private fun <T> Flow<T>.toUiStateFlow(tag: String, fallback: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(tag, fallback, rootError)
                emit(UiState.Error(unwrapFirestoreMessage(rootError, fallback)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val activeProfileFlow: Flow<UserProfile?> = _activationState.flatMapLatest { state ->
        val activated = (state as? UiState.Success)?.data as? ProfileActivationResult.Activated
        if (activated != null) {
            repository.observeUserProfile(currentUserId)
                .map { it ?: activated.profile }
                .catch { emit(activated.profile) }
        } else {
            flowOf(null)
        }
    }

    val userProfile: StateFlow<UserProfile?> = activeProfileFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    val allUsersState: StateFlow<UiState<List<UserProfile>>> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile?.userRole == UserRole.ADMIN && profile.active) repository.observeAllUsers()
            else flowOf(emptyList())
        }
        .toUiStateFlow("UsersVM", "Failed to load employees")

    val staffRegistryState: StateFlow<UiState<List<StaffRegistryEntry>>> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile?.userRole == UserRole.ADMIN && profile.active) repository.observeStaffRegistry()
            else flowOf(emptyList())
        }
        .toUiStateFlow("RegistryVM", "Failed to load staff registry")

    val attendanceState: StateFlow<UiState<List<AttendanceRecord>>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeAttendance(isAdmin = true)
                profile.userRole == UserRole.STAFF || profile.userRole == UserRole.ACCOUNTS -> repository.observeAttendance(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .toUiStateFlow("AttendanceVM", "Failed to load attendance")

    val speedAlertPolicyState: StateFlow<SpeedAlertPolicy> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile == null || !profile.active) flowOf(SpeedAlertPolicy())
            else repository.observeSpeedAlertPolicy()
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SpeedAlertPolicy()
        )

    val staffLocationsState: StateFlow<List<StaffLocationRecord>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeStaffLocations(isAdmin = true)
                profile.userRole == UserRole.STAFF -> repository.observeStaffLocations(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val mapConfigState: StateFlow<MapTileProviderConfig> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile == null || !profile.active) flowOf(MapTileProviderConfig())
            else repository.observeMapConfig()
        }
        .catch { emit(MapTileProviderConfig()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = MapTileProviderConfig()
        )

    val ticketsState: StateFlow<UiState<List<ServiceTicket>>> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile == null || !profile.active) flowOf(emptyList())
            else repository.observeTickets(profile.userRole)
        }
        .toUiStateFlow("TicketsVM", "Failed to load service tickets")

    val fiberCutsState: StateFlow<UiState<List<FiberCutReport>>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeFiberCuts(isAdmin = true)
                profile.userRole == UserRole.STAFF -> repository.observeFiberCuts(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .toUiStateFlow("FiberCutVM", "Failed to load fiber cut reports")

    val inventoryState: StateFlow<UiState<List<InventoryItem>>> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile?.userRole == UserRole.ADMIN && profile.active) repository.observeInventory()
            else flowOf(emptyList())
        }
        .toUiStateFlow("InventoryVM", "Failed to load inventory")

    val materialRequestsState: StateFlow<UiState<List<MaterialRequest>>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeMaterialRequests(isAdmin = true)
                profile.userRole == UserRole.STAFF -> repository.observeMaterialRequests(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .toUiStateFlow("MaterialVM", "Failed to load material requests")

    val upiConfigState: StateFlow<UpiConfig> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile != null && profile.active &&
                (profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.STAFF || profile.userRole == UserRole.ACCOUNTS)
            ) {
                repository.observeUpiConfig()
                    .map { it ?: UpiConfig() }
                    .catch { emit(UpiConfig()) }
            } else {
                flowOf(UpiConfig())
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UpiConfig()
        )

    val expensesState: StateFlow<UiState<List<ExpenseRecord>>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeExpenses(isAdmin = true)
                profile.userRole == UserRole.STAFF || profile.userRole == UserRole.ACCOUNTS -> repository.observeExpenses(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .toUiStateFlow("ExpenseVM", "Failed to load expenses")

    val paymentsState: StateFlow<UiState<List<PaymentRecord>>> = activeProfileFlow
        .flatMapLatest { profile ->
            if (profile == null || !profile.active) flowOf(emptyList())
            else repository.observePayments(profile.userRole)
        }
        .toUiStateFlow("PaymentVM", "Failed to load payment records")

    val leavesState: StateFlow<UiState<List<LeaveRequest>>> = activeProfileFlow
        .flatMapLatest { profile ->
            when {
                profile == null || !profile.active -> flowOf(emptyList())
                profile.userRole == UserRole.ADMIN -> repository.observeLeaves(isAdmin = true)
                profile.userRole == UserRole.STAFF || profile.userRole == UserRole.ACCOUNTS -> repository.observeLeaves(isAdmin = false)
                else -> flowOf(emptyList())
            }
        }
        .toUiStateFlow("LeaveVM", "Failed to load leave requests")

    val dashboardMetrics: StateFlow<DashboardMetrics> = combine(
        allUsersState,
        staffRegistryState,
        ticketsState,
        fiberCutsState,
        paymentsState,
        attendanceState
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val users = (values[0] as? UiState.Success<List<UserProfile>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val registry = (values[1] as? UiState.Success<List<StaffRegistryEntry>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val tickets = (values[2] as? UiState.Success<List<ServiceTicket>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val cuts = (values[3] as? UiState.Success<List<FiberCutReport>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val payments = (values[4] as? UiState.Success<List<PaymentRecord>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val attendance = (values[5] as? UiState.Success<List<AttendanceRecord>>)?.data.orEmpty()

        val staffUsers = users.count { it.role == "STAFF" && it.active }
        val unclaimedStaff = registry.count { it.active && it.claimedUid.isBlank() }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        DashboardMetrics(
            totalEmployees = staffUsers + unclaimedStaff,
            activeTickets = tickets.count { it.status == "PENDING" || it.status == "IN_PROGRESS" },
            pendingTickets = tickets.count { it.status == "PENDING" },
            completedProjects = tickets.count { it.status == "COMPLETED" } + cuts.count { it.status == "RESTORED" },
            pendingPayments = payments.count { it.status == "PENDING" },
            todayAttendance = attendance.count { it.dateKey == today }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = DashboardMetrics()
    )

    init {
        activateProfile(initialRoleHint)
    }

    fun activateProfile(roleHint: UserRole = _preferredRole.value) {
        _preferredRole.value = roleHint
        viewModelScope.launch {
            _activationState.value = UiState.Loading
            repository.resolveOrActivateProfile(roleHint)
                .onSuccess { result -> _activationState.value = UiState.Success(result) }
                .onFailure { err ->
                    _activationState.value = UiState.Error(
                        unwrapFirestoreMessage(err, "Unable to activate profile.")
                    )
                }
        }
    }

    fun clearFeedback() {
        _actionFeedback.value = null
    }

    private fun runMutation(successMessage: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isSubmitting.value = true
            block()
                .onSuccess { _actionFeedback.value = successMessage }
                .onFailure { err ->
                    _actionFeedback.value = unwrapFirestoreMessage(err, "Operation failed.")
                }
            _isSubmitting.value = false
        }
    }

    fun registerStaff(
        email: String,
        name: String,
        phone: String,
        employeeId: String,
        department: String,
        isTemporary: Boolean = false,
        tempDurationHours: Int = 8,
        tempSessionLabel: String = ""
    ) = runMutation(
        if (isTemporary) "Temporary staff login authorized (${tempDurationHours}h)."
        else "Staff member authorized for Google Sign-In."
    ) {
        repository.registerStaffInvite(
            email = email,
            name = name,
            phone = phone,
            employeeId = employeeId,
            department = department,
            isTemporary = isTemporary,
            tempDurationHours = tempDurationHours,
            tempSessionLabel = tempSessionLabel
        )
    }

    fun setTemporaryStaffLoginState(
        email: String,
        claimedUid: String,
        enableLogin: Boolean,
        durationHours: Int = 8,
        sessionLabel: String = ""
    ) = runMutation(
        if (enableLogin) "Temporary staff login enabled (${durationHours}h)."
        else "Temporary staff logged out and access revoked."
    ) {
        repository.setTemporaryStaffLoginState(
            email = email,
            claimedUid = claimedUid,
            enableLogin = enableLogin,
            durationHours = durationHours,
            sessionLabel = sessionLabel
        )
    }

    fun logoutAllTemporaryStaff(
        registry: List<StaffRegistryEntry>,
        users: List<UserProfile>
    ) {
        viewModelScope.launch {
            _isSubmitting.value = true
            repository.logoutAllTemporaryStaff(registry, users)
                .onSuccess { count ->
                    _actionFeedback.value = if (count > 0) {
                        "Logged out $count temporary staff account(s)."
                    } else {
                        "No temporary staff accounts to log out."
                    }
                }
                .onFailure { err ->
                    _actionFeedback.value = unwrapFirestoreMessage(err, "Failed to log out temporary staff.")
                }
            _isSubmitting.value = false
        }
    }

    fun toggleStaffRegistryActive(email: String, active: Boolean) =
        runMutation(if (active) "Staff authorization enabled." else "Staff authorization paused.") {
            repository.toggleStaffRegistryActive(email, active)
        }

    fun toggleUserActive(uid: String, active: Boolean) =
        runMutation(if (active) "Employee account activated." else "Employee account deactivated.") {
            repository.toggleUserActive(uid, active)
        }

    fun assignEmployeeRole(user: UserProfile, targetRoleKey: String, tempDurationHours: Int = 8) {
        val label = when (targetRoleKey.uppercase()) {
            "ACCOUNTS" -> "Accounts"
            "TEMP_STAFF" -> "Temporary Staff (${tempDurationHours}h)"
            else -> "Staff"
        }
        runMutation("${user.name} assigned to $label role.") {
            repository.assignEmployeeRole(
                targetUid = user.userId,
                targetEmail = user.email,
                targetRoleKey = targetRoleKey,
                tempDurationHours = tempDurationHours
            )
        }
    }

    fun updateAttendanceTravelMode(attendanceId: String, travelMode: String) {
        val mode = com.example.data.TravelMode.fromRaw(travelMode)
        runMutation("Travel mode set to ${mode.label} (${mode.limitLabel}).") {
            repository.updateAttendanceTravelMode(attendanceId, mode.value)
        }
    }

    fun removeStaffInvite(email: String, claimedUid: String = "") =
        runMutation("Employee removed from Staff Registry.") {
            repository.removeStaffInvite(email, claimedUid)
        }

    fun removeEmployee(uid: String, email: String = "") =
        runMutation("Employee removed.") {
            repository.removeEmployeeUser(uid, email)
        }

    fun checkIn(
        lat: Double,
        lng: Double,
        address: String,
        selfieNote: String,
        locationType: String = "OFFICE_1",
        targetSiteId: String = "office_1",
        distanceMeters: Double = 0.0,
        geofenceStatus: String = "VERIFIED",
        mockLocationFlagged: Boolean = false,
        startOdometerKm: Long = 0L,
        gpsVerified: Boolean = false,
        travelMode: String = "BIKE",
        onSuccess: () -> Unit = {}
    ) {
        val profile = userProfile.value ?: return
        val isOfficeAuto = profile.userRole == UserRole.ADMIN ||
            (gpsVerified &&
                (locationType == "OFFICE_1" || locationType == "OFFICE_2") &&
                (geofenceStatus == "WITHIN_GEOFENCE" || geofenceStatus == "WITHIN_OFFICE_GEOFENCE"))
        val successMsg = if (isOfficeAuto) {
            "Checked in at Office Location — Accepted (Auto Check-Out at 9:00 PM daily)."
        } else {
            "Checked in at Site — Sent to Admin for Approval (Auto Check-Out at 9:00 PM daily)."
        }
        viewModelScope.launch {
            _isSubmitting.value = true
            repository.checkInAttendance(
                profile = profile,
                lat = lat,
                lng = lng,
                address = address,
                selfieNote = selfieNote,
                locationType = locationType,
                targetSiteId = targetSiteId,
                distanceMeters = distanceMeters,
                geofenceStatus = geofenceStatus,
                mockLocationFlagged = mockLocationFlagged,
                startOdometerKm = startOdometerKm,
                gpsVerified = gpsVerified,
                travelMode = travelMode
            ).onSuccess {
                _actionFeedback.value = successMsg
                onSuccess()
            }.onFailure { err ->
                _actionFeedback.value = unwrapFirestoreMessage(err, "Attendance check-in failed. Please retry.")
            }
            _isSubmitting.value = false
        }
    }

    fun reportGpsDisabledAlert(
        attendanceId: String,
        reason: String,
        lat: Double = 0.0,
        lng: Double = 0.0
    ) {
        val profile = userProfile.value ?: return
        if (profile.userRole == UserRole.ADMIN) return
        viewModelScope.launch {
            repository.reportGpsDisabledToAdmin(
                profile = profile,
                attendanceId = attendanceId,
                reason = reason,
                lat = lat,
                lng = lng
            )
        }
    }

    fun clearOverspeedShiftLogs(records: List<AttendanceRecord>) {
        if (records.isEmpty()) return
        runMutation("Cleared overspeed shift logs.") {
            repository.adminClearOverspeedShiftLogs(records).map { }
        }
    }

    fun adminCorrectAttendance(
        attendanceId: String,
        newStatus: String,
        newGeofenceStatus: String,
        correctionNote: String,
        approvalStatus: String? = null
    ) = runMutation("Attendance record updated by Admin.") {
        repository.adminCorrectAttendance(attendanceId, newStatus, newGeofenceStatus, correctionNote, approvalStatus)
    }

    fun approveAttendance(
        attendanceId: String,
        approvalStatus: String,
        note: String = ""
    ) = runMutation(
        when (approvalStatus) {
            "APPROVED" -> "Attendance approved by Admin."
            "REJECTED" -> "Attendance marked Rejected by Admin."
            else -> "Attendance set to Pending review."
        }
    ) {
        repository.approveOrRejectAttendance(attendanceId, approvalStatus, note)
    }

    fun adminTakeStaffAttendance(
        targetUser: UserProfile,
        actionStatus: String,
        locationType: String,
        targetSiteId: String,
        lat: Double,
        lng: Double,
        address: String,
        startOdometerKm: Long,
        note: String
    ) {
        val adminProfile = userProfile.value ?: return
        runMutation("Attendance marked for ${targetUser.name} ($actionStatus) & Approved.") {
            repository.adminTakeStaffAttendance(
                targetUser = targetUser,
                adminProfile = adminProfile,
                actionStatus = actionStatus,
                locationType = locationType,
                targetSiteId = targetSiteId,
                lat = lat,
                lng = lng,
                address = address,
                startOdometerKm = startOdometerKm,
                note = note
            )
        }
    }

    fun saveSpeedAlertPolicy(policy: SpeedAlertPolicy) {
        val profile = userProfile.value ?: return
        if (profile.userRole != UserRole.ADMIN) {
            _actionFeedback.value = "Only Admin can change odometer & speed alert settings."
            return
        }
        runMutation("Admin odometer & stepped speed alert settings saved.") {
            repository.saveSpeedAlertPolicy(policy)
        }
    }

    fun toggleStaffSpeedAlert(staffUid: String, enabled: Boolean) {
        val profile = userProfile.value ?: return
        if (profile.userRole != UserRole.ADMIN) {
            _actionFeedback.value = "Only Admin can enable/disable employee speed alerts."
            return
        }
        val current = speedAlertPolicyState.value
        val updatedDisabled = if (enabled) {
            current.disabledStaffUids - staffUid
        } else {
            (current.disabledStaffUids + staffUid).distinct()
        }
        runMutation(
            if (enabled) "Stepped speed alert enabled for employee."
            else "Speed alert disabled for employee by Admin."
        ) {
            repository.saveSpeedAlertPolicy(current.copy(disabledStaffUids = updatedDisabled))
        }
    }

    fun saveMapConfig(config: MapTileProviderConfig) {
        val profile = userProfile.value ?: return
        if (profile.userRole != UserRole.ADMIN) {
            _actionFeedback.value = "Only Admin can update shared OSM tile provider settings."
            return
        }
        runMutation("OSM tile provider configuration saved.") {
            repository.saveMapConfig(config)
        }
    }

    fun checkOut(
        attendanceId: String,
        lat: Double,
        lng: Double,
        address: String,
        gpsDistanceKm: Double = 0.0,
        maxSpeedKmh: Double = 0.0
    ) =
        runMutation("Checked out safely. GPS odometer saved & tracking stopped.") {
            repository.checkOutAttendance(attendanceId, lat, lng, address, gpsDistanceKm, maxSpeedKmh)
        }

    fun autoCheckOut(
        attendanceId: String,
        lat: Double,
        lng: Double,
        gpsDistanceKm: Double = 0.0,
        maxSpeedKmh: Double = 0.0
    ) {
        viewModelScope.launch {
            val result = repository.checkOutAttendance(
                attendanceId = attendanceId,
                lat = lat,
                lng = lng,
                address = "Auto Check-Out (9:00 PM IST)",
                gpsDistanceKm = gpsDistanceKm,
                maxSpeedKmh = maxSpeedKmh
            )
            if (result.isSuccess) {
                _actionFeedback.value = "9:00 PM IST reached — Auto Checked Out safely."
            }
        }
    }

    private var lastAutoAbsentRunKey: String = ""

    fun runDailyAttendanceAutomation(
        staffUsers: List<UserProfile>,
        existingAttendance: List<AttendanceRecord>
    ) {
        val profile = userProfile.value ?: return
        if (profile.userRole != UserRole.ADMIN || !profile.active) return
        val nowMs = System.currentTimeMillis()
        val istDate = com.example.data.todayIstDateKey(nowMs)
        val istHour = com.example.data.currentIstHour(nowMs)
        val runKey = "${istDate}_${istHour >= com.example.data.AUTO_ABSENT_HOUR_IST}_${istHour >= com.example.data.AUTO_CHECKOUT_HOUR_IST}"
        val hasStaleOpen = existingAttendance.any {
            it.status == "CHECKED_IN" && com.example.data.isStaleOpenShift(it, istDate, nowMs)
        }
        val missingTodayStaff = com.example.data.isAutoAbsentDueToday(nowMs) &&
            staffUsers.any { s ->
                s.active && s.userRole == UserRole.STAFF && existingAttendance.none { it.userId == s.userId && it.dateKey == istDate }
            }
        if (lastAutoAbsentRunKey == runKey && !hasStaleOpen && !missingTodayStaff) return
        lastAutoAbsentRunKey = runKey
        viewModelScope.launch {
            val checkedOut = repository.autoCheckOutOpenShiftsAt9PmIst(existingAttendance, nowMs)
            val markedAbsent = repository.autoMarkAbsentForUncheckedStaff(profile, staffUsers, existingAttendance, nowMs)
            if (checkedOut > 0 || markedAbsent > 0) {
                val parts = buildList {
                    if (checkedOut > 0) add("$checkedOut auto checked out (9:00 PM)")
                    if (markedAbsent > 0) add("$markedAbsent auto marked Absent (1:00 PM)")
                }
                _actionFeedback.value = "Attendance auto-sync: ${parts.joinToString(" • ")}"
            }
        }
    }

    fun updateShiftTelemetry(
        attendanceId: String,
        gpsDistanceKm: Double,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        maxSpeedKmh: Double
    ) {
        viewModelScope.launch {
            repository.updateAttendanceTelemetry(attendanceId, gpsDistanceKm, lat, lng, speedKmh, maxSpeedKmh)
        }
    }

    fun reportSpeedAlert(
        attendanceId: String,
        speedKmh: Double,
        lat: Double,
        lng: Double,
        gpsDistanceKm: Double,
        stepLabel: String = "OVERSPEED",
        thresholdKmh: Int = 60
    ) {
        val profile = userProfile.value ?: return
        viewModelScope.launch {
            repository.reportSpeedAlertToAdmin(
                profile = profile,
                attendanceId = attendanceId,
                speedKmh = speedKmh,
                lat = lat,
                lng = lng,
                gpsDistanceKm = gpsDistanceKm,
                stepLabel = stepLabel,
                thresholdKmh = thresholdKmh
            )
        }
    }

    fun createTicket(
        customerId: String,
        customerName: String,
        employeeId: String,
        assigneeName: String,
        category: String,
        title: String,
        description: String,
        locationLabel: String,
        latitude: Double,
        longitude: Double,
        priority: String,
        photoUri1: String = "",
        photoUri2: String = ""
    ) = runMutation("Service ticket submitted with 2 live CameraX photos.") {
        repository.createTicket(
            customerId, customerName, employeeId, assigneeName,
            category, title, description, locationLabel, latitude, longitude, priority,
            photoUri1, photoUri2
        )
    }

    fun updateTicketStatus(
        ticketId: String,
        status: String,
        completionPhotoUris: List<String> = emptyList()
    ) =
        runMutation("Ticket updated to $status.") {
            repository.updateTicketStatus(ticketId, status, completionPhotoUris)
        }

    fun uploadDailyTicketProgress(
        ticketId: String,
        workStatus: String,
        dailyNote: String,
        newPhotoUris: List<String>
    ) {
        val profile = userProfile.value ?: return
        val label = if (workStatus == "PARTIALLY_COMPLETED") "PARTIALLY COMPLETED" else "IN PROGRESS"
        runMutation("Daily work photos saved ($label).") {
            repository.uploadDailyLegacyTicketWork(ticketId, profile, workStatus, dailyNote, newPhotoUris)
        }
    }

    fun assignTicket(ticketId: String, staffUid: String, staffName: String) =
        runMutation("Ticket assigned to $staffName.") {
            repository.assignTicket(ticketId, staffUid, staffName, "IN_PROGRESS")
        }

    fun claimTicket(ticketId: String) {
        val profile = userProfile.value ?: return
        runMutation("Ticket self-assigned to you! Work is now IN PROGRESS.") {
            repository.claimTicket(ticketId, profile)
        }
    }

    fun createFiberCut(
        customerName: String,
        routeSection: String,
        cableType: String,
        coreColour: String,
        numberOfCores: Long,
        numberOfJoints: Long,
        latitude: Double,
        longitude: Double,
        beforePhotoNote: String
    ) {
        val profile = userProfile.value ?: return
        runMutation("Fiber cut report logged.") {
            repository.createFiberCut(
                profile, customerName, routeSection, cableType, coreColour,
                numberOfCores, numberOfJoints, latitude, longitude, beforePhotoNote
            )
        }
    }

    fun markFiberCutRestored(reportId: String, joints: Long, afterPhotoNote: String) =
        runMutation("Fiber link marked RESTORED.") {
            repository.markFiberCutRestored(reportId, joints, afterPhotoNote)
        }

    fun addInventoryItem(name: String, sku: String, category: String, quantity: Long, unit: String, threshold: Long) =
        runMutation("Inventory item saved.") {
            repository.addInventoryItem(name, sku, category, quantity, unit, threshold)
        }

    fun adjustInventoryQuantity(itemId: String, newQuantity: Long) =
        runMutation("Inventory stock updated.") {
            repository.adjustInventoryQuantity(itemId, newQuantity)
        }

    fun submitMaterialRequest(itemName: String, quantity: Long, unit: String, notes: String) {
        val profile = userProfile.value ?: return
        runMutation("Material request submitted.") {
            repository.createMaterialRequest(profile, itemName, quantity, unit, notes)
        }
    }

    fun updateMaterialRequestStatus(requestId: String, status: String) =
        runMutation("Material request $status.") {
            repository.updateMaterialRequestStatus(requestId, status)
        }

    fun saveUpiConfig(companyUpiId: String, payeeName: String, defaultNote: String) =
        runMutation("Company UPI payment settings saved.") {
            repository.saveUpiConfig(companyUpiId, payeeName, defaultNote)
        }

    fun submitExpense(
        category: String,
        amount: Double,
        odometerKm: Long,
        description: String,
        paymentMethod: String,
        upiPayeeId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String,
        expenseDate: String
    ) {
        val profile = userProfile.value ?: return
        runMutation("Expense record submitted for Admin verification.") {
            repository.createExpense(
                profile = profile,
                category = category,
                amount = amount,
                odometerKm = odometerKm,
                description = description,
                paymentMethod = paymentMethod,
                upiPayeeId = upiPayeeId,
                transactionReference = transactionReference,
                upiStatus = upiStatus,
                billPhotoPath = billPhotoPath,
                receiptUrl = receiptUrl,
                expenseDate = expenseDate
            ).map { }
        }
    }

    fun attachExpenseEvidence(
        expenseId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String
    ) = runMutation("Expense receipt & transaction details updated.") {
        repository.attachExpenseEvidence(
            expenseId = expenseId,
            transactionReference = transactionReference,
            upiStatus = upiStatus,
            billPhotoPath = billPhotoPath,
            receiptUrl = receiptUrl
        )
    }

    fun reviewExpense(expenseId: String, approved: Boolean, rejectionReason: String = "") {
        val targetStatus = if (approved) "APPROVED" else "REJECTED"
        runMutation("Expense marked $targetStatus.") {
            repository.updateExpenseStatus(expenseId, targetStatus, rejectionReason)
        }
    }

    fun submitPayment(customerId: String, customerName: String, amountInr: Double, mode: String, referenceNo: String) {
        val profile = userProfile.value ?: return
        runMutation("Payment record logged.") {
            repository.createPayment(profile, customerId, customerName, amountInr, mode, referenceNo)
        }
    }

    fun updatePaymentStatus(paymentId: String, status: String) =
        runMutation("Payment marked $status.") {
            repository.updatePaymentStatus(paymentId, status)
        }

    fun submitLeaveRequest(leaveType: String, startDate: String, endDate: String, reason: String) {
        val profile = userProfile.value ?: return
        runMutation("Leave request submitted.") {
            repository.createLeaveRequest(profile, leaveType, startDate, endDate, reason)
        }
    }

    fun updateLeaveStatus(leaveId: String, status: String) =
        runMutation("Leave request $status.") {
            repository.updateLeaveStatus(leaveId, status)
        }

    suspend fun verifyCustomerQr(payload: String): Result<UserProfile?> =
        repository.lookupCustomerByQr(payload)

    fun updateOwnWhatsAppPhone(phone: String) =
        runMutation("WhatsApp number linked to your account.") {
            repository.updateOwnWhatsAppPhone(phone)
        }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
