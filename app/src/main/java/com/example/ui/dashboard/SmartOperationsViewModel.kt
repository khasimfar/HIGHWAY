package com.example.ui.dashboard

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSoundPlayer
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class CreatedTicketConfirmation(
    val ticketNumber: String,
    val category: String,
    val chargeEstimate: ServiceChargeEstimate? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class SmartOperationsViewModel(
    private val employeeRepo: EmployeeOperationsRepository,
    private val serviceRepo: CustomerServiceRepository,
    private val enterpriseRepo: EnterpriseRepository,
    private val aiEngine: AiVoiceCallEngine,
    private val currentUserId: String
) : ViewModel() {

    private val _activeProfile = MutableStateFlow<UserProfile?>(null)
    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _lastCreatedTicketConfirmation = MutableStateFlow<CreatedTicketConfirmation?>(null)
    val lastCreatedTicketConfirmation: StateFlow<CreatedTicketConfirmation?> =
        _lastCreatedTicketConfirmation.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _customerQrDirectory = MutableStateFlow<List<CustomerQrDirectoryItem>>(emptyList())
    val customerQrDirectory: StateFlow<List<CustomerQrDirectoryItem>> = _customerQrDirectory.asStateFlow()

    private val _generatedCustomerPortalQr = MutableStateFlow<CustomerPortalQrResult?>(null)
    val generatedCustomerPortalQr: StateFlow<CustomerPortalQrResult?> = _generatedCustomerPortalQr.asStateFlow()

    private val _isCustomerQrBusy = MutableStateFlow(false)
    val isCustomerQrBusy: StateFlow<Boolean> = _isCustomerQrBusy.asStateFlow()

    private val _aiAssistantState = MutableStateFlow<UiState<AiVoiceDecision>>(UiState.Success(
        AiVoiceDecision(
            assistantReply = "",
            detectedOutcome = "",
            dtmfEquivalent = "",
            requiresUrgentReopen = false,
            requestsHumanSupport = false,
            optOutRequested = false,
            summary = ""
        )
    ))
    val aiAssistantState: StateFlow<UiState<AiVoiceDecision>> = _aiAssistantState.asStateFlow()

    fun bindProfile(profile: UserProfile?) {
        if (_activeProfile.value != profile) {
            _activeProfile.value = profile
        }
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun dismissCreatedTicketConfirmation() {
        _lastCreatedTicketConfirmation.value = null
    }

    private fun <T> Flow<T>.toSafeState(tag: String, fallback: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { err ->
                val fsErr = generateSequence(err) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && err is CancellationException) throw err
                Log.w(tag, fallback, fsErr ?: err)
                emit(UiState.Error(unwrapFirestoreMessage(fsErr ?: err, fallback)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    val remindersState: StateFlow<UiState<List<EmployeeReminderRecord>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else employeeRepo.observeReminders(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("RemindersVM", "Failed to load reminders")

    val dailyStatusState: StateFlow<UiState<List<EmployeeDailyStatus>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else employeeRepo.observeDailyStatus(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("DailyStatusVM", "Failed to load daily duty status")

    val notificationsState: StateFlow<UiState<List<CustomerNotification>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else employeeRepo.observeNotifications(p.userRole)
        }.toSafeState("NotifVM", "Failed to load notifications")

    val serviceTicketsState: StateFlow<UiState<List<CustomerServiceTicket>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else serviceRepo.observeServiceTickets(p.userRole)
        }.toSafeState("ServiceTicketsVM", "Failed to load customer service tickets")

    val aiCallLogsState: StateFlow<UiState<List<AiCallLog>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else serviceRepo.observeAiCallLogs(p.userRole)
        }.toSafeState("AiCallLogsVM", "Failed to load AI call logs")

    val feedbackListState: StateFlow<UiState<List<CustomerFeedback>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else serviceRepo.observeCustomerFeedback(p.userRole)
        }.toSafeState("FeedbackVM", "Failed to load customer feedback")

    val techPerformanceState: StateFlow<UiState<List<TechnicianPerformance>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else serviceRepo.observeTechnicianPerformance(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("TechPerfVM", "Failed to load technician performance")

    val officesState: StateFlow<List<OfficeLocationConfig>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observeOffices().catch { emit(emptyList()) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val companyConfigState: StateFlow<CompanyConfig> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) {
                flowOf(CompanyConfig())
            } else {
                enterpriseRepo.observeCompanyConfig().catch { emit(CompanyConfig()) }
            }
        }
        .distinctUntilChanged { old, new ->
            old.companyName == new.companyName &&
                old.whatsappSupportPhone == new.whatsappSupportPhone &&
                old.upiId == new.upiId &&
                old.anpId == new.anpId &&
                old.currencyCode == new.currencyCode &&
                old.office1Address == new.office1Address &&
                old.office2Address == new.office2Address
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), CompanyConfig())

    val salarySettingsState: StateFlow<UiState<List<SalarySetting>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observeSalarySettings(isAdmin = p.userRole == UserRole.ADMIN || p.userRole == UserRole.ACCOUNTS)
        }.toSafeState("SalarySettingsVM", "Failed to load daily wage settings")

    val salaryRecordsState: StateFlow<UiState<List<SalaryRecord>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observeSalaryRecords(isAdmin = p.userRole == UserRole.ADMIN || p.userRole == UserRole.ACCOUNTS)
        }.toSafeState("SalaryRecordsVM", "Failed to load salary records")

    val paymentRequestsState: StateFlow<UiState<List<SalaryPaymentRequest>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observePaymentRequests(isAdmin = p.userRole == UserRole.ADMIN || p.userRole == UserRole.ACCOUNTS)
        }.toSafeState("PaymentRequestsVM", "Failed to load salary payout requests")

    val auditLogsState: StateFlow<UiState<List<AuditLogEntry>>> = _activeProfile
        .flatMapLatest { p ->
            if (p?.userRole == UserRole.ADMIN && p.active) enterpriseRepo.observeAuditLogs()
            else flowOf(emptyList())
        }.toSafeState("AuditLogsVM", "Failed to load audit logs")

    val adminAiDashboardMetrics: StateFlow<AdminAiDashboardMetrics> = combine(
        serviceTicketsState,
        aiCallLogsState,
        feedbackListState
    ) { ticketsRes, callsRes, fbRes ->
        val tickets = (ticketsRes as? UiState.Success)?.data.orEmpty()
        val calls = (callsRes as? UiState.Success)?.data.orEmpty()
        val feedbacks = (fbRes as? UiState.Success)?.data.orEmpty()
        val satisfiedOrPartial = feedbacks.count { it.ratingCode <= 2 }
        val satPercent = if (feedbacks.isEmpty()) 100 else ((satisfiedOrPartial * 100f) / feedbacks.size).toInt()
        AdminAiDashboardMetrics(
            totalTickets = tickets.size,
            newTickets = tickets.count { it.status == "NEW" || it.status == "AVAILABLE" || it.status == "OPEN" },
            assignedTickets = tickets.count { it.status == "ASSIGNED" || it.status == "TECH_EN_ROUTE" },
            activeTickets = tickets.count { it.status in listOf("ASSIGNED", "TECH_EN_ROUTE", "IN_PROGRESS", "PARTIALLY_COMPLETED", "REOPENED", "URGENT", "COMPLETED_PENDING_APPROVAL") },
            completedTickets = tickets.count { it.status == "COMPLETED" || it.status == "COMPLETED_PENDING_APPROVAL" },
            closedTickets = tickets.count { it.status == "CLOSED" },
            reopenedTickets = tickets.count { it.status == "REOPENED" || it.reopenCount > 0 },
            urgentTickets = tickets.count { it.priority == "URGENT" || it.status == "URGENT" },
            satisfactionRatePercent = satPercent,
            aiCallsCompleted = calls.count { it.outcome != "NO_ANSWER" },
            missedAiCalls = calls.count { it.outcome == "NO_ANSWER" },
            callbackRequests = calls.count { it.humanCallbackRequested } + feedbacks.count { it.callbackRequested }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AdminAiDashboardMetrics())

    private fun runOp(successMsg: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isBusy.value = true
            block()
                .onSuccess { _feedback.value = successMsg }
                .onFailure { err -> _feedback.value = unwrapFirestoreMessage(err, "Action failed.") }
            _isBusy.value = false
        }
    }

    fun toggleReminder(context: Context, type: ReminderType, enabled: Boolean) {
        val profile = _activeProfile.value ?: return
        ReminderScheduler.setReminderEnabled(context, type, enabled)
        runOp(if (enabled) "${type.timeLabel} alarm enabled." else "${type.timeLabel} alarm paused.") {
            employeeRepo.saveReminderPreference(profile, type, enabled, if (enabled) "SCHEDULED" else "DISMISSED")
        }
    }

    fun triggerReminderPreview(context: Context, type: ReminderType) {
        val profile = _activeProfile.value ?: return
        ReminderAlarmReceiver.showReminderNotification(context, type, playPreviewSound = true)
        runOp("${type.title} push notification & alarm triggered.") {
            employeeRepo.saveReminderPreference(profile, type, true, "TRIGGERED")
            employeeRepo.postNotification(
                targetUid = profile.userId,
                targetRole = profile.role.ifBlank { "STAFF" },
                ticketId = "",
                ticketNumber = "",
                title = "${type.timeLabel} — ${type.title}",
                message = type.message,
                type = if (type == ReminderType.WAKE_UP_8AM) "ALARM_PUSH" else "REMINDER_PUSH"
            )
            Result.success(Unit)
        }
    }

    fun snoozeWakeUp(context: Context) {
        val profile = _activeProfile.value ?: return
        ReminderSoundPlayer.stopAll()
        ReminderScheduler.scheduleSnooze(context, ReminderType.WAKE_UP_8AM, 10)
        ReminderAlarmReceiver.showPushAlertNotification(
            context = context,
            notifId = 4199,
            title = "08:00 AM Alarm Snoozed (10m)",
            message = "Wake-up alarm will ring again as a push notification in 10 minutes.",
            route = "REMINDERS",
            isAlarm = false
        )
        runOp("Wake-up alarm snoozed for 10 minutes.") {
            employeeRepo.saveReminderPreference(profile, ReminderType.WAKE_UP_8AM, true, "SNOOZED")
            employeeRepo.recordWakeUpResponse(profile, "SNOOZED")
        }
    }

    fun dismissWakeUp() {
        val profile = _activeProfile.value ?: return
        ReminderSoundPlayer.stopAll()
        runOp("Good morning! Wake-up alarm dismissed.") {
            employeeRepo.saveReminderPreference(profile, ReminderType.WAKE_UP_8AM, true, "DISMISSED")
            employeeRepo.recordWakeUpResponse(profile, "DISMISSED")
        }
    }

    fun submitOfficeCallResponse(response: String, notes: String) {
        val profile = _activeProfile.value ?: return
        runOp("Office attendance response saved ($response).") {
            employeeRepo.saveReminderPreference(profile, ReminderType.OFFICE_CALL_9AM, true, "COMPLETED", response)
            employeeRepo.recordOfficeCallResponse(profile, response, notes)
        }
    }

    fun startLunch() {
        val profile = _activeProfile.value ?: return
        runOp("Lunch break started.") {
            employeeRepo.saveReminderPreference(profile, ReminderType.LUNCH_1PM, true, "COMPLETED", "Lunch started")
            employeeRepo.recordLunchStart(profile)
        }
    }

    fun endLunch() {
        val profile = _activeProfile.value ?: return
        runOp("Lunch break completed and duration recorded.") {
            employeeRepo.recordLunchEnd(profile)
        }
    }

    fun markHomeArrival(reachedSafely: Boolean) {
        val profile = _activeProfile.value ?: return
        val label = if (reachedSafely) "YES, REACHED HOME" else "NOT REACHED YET"
        runOp("Home status saved ($label). No GPS location collected.") {
            employeeRepo.saveReminderPreference(profile, ReminderType.HOME_ARRIVAL_9PM, true, "COMPLETED", label)
            employeeRepo.recordHomeArrival(profile, reachedSafely)
        }
    }

    fun notifyCheckoutCompleted() {
        val profile = _activeProfile.value ?: return
        runOp("Checkout recorded. Live tracking stopped & Admin notified.") {
            employeeRepo.recordCheckoutAndStopTracking(profile)
        }
    }

    fun notifyCheckInLiveTracking() {
        val profile = _activeProfile.value ?: return
        viewModelScope.launch {
            employeeRepo.recordLiveTrackingCheckIn(profile)
            employeeRepo.postNotification(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = "",
                ticketNumber = "",
                title = "Employee Checked In",
                message = "${profile.name} (${profile.employeeId}) checked in for duty.",
                type = "CHECKIN_ALERT"
            )
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch {
            employeeRepo.markNotificationRead(notificationId)
        }
    }

    fun clearAlertNotifications(notificationIds: List<String>, label: String) {
        if (notificationIds.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            employeeRepo.deleteNotificationsByIds(notificationIds)
                .onSuccess { count ->
                    _feedback.value = "Cleared $count $label."
                }
                .onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Could not clear $label.")
                }
            _isBusy.value = false
        }
    }

    fun createCustomerServiceTicket(
        customerName: String,
        customerId: String,
        customerMobile: String,
        address: String,
        category: String,
        description: String,
        photoUri1: String,
        photoUri2: String,
        latitude: Double,
        longitude: Double,
        preferredAppointmentTime: String,
        aiCallConsent: Boolean,
        priority: String = TicketPriority.MEDIUM.value,
        preferredSlot: String = "",
        assignedTechnician: UserProfile? = null,
        scheduledStartUtc: String = "",
        scheduledEndUtc: String = "",
        freeServiceApplied: Boolean = false,
        freeServiceNumber: Int = 0,
        freeServicesRemainingAfter: Int = 0,
        installationDateIso: String = ""
    ) {
        val profile = _activeProfile.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            serviceRepo.createServiceTicket(
                profile = profile,
                customerName = customerName,
                customerId = customerId,
                customerMobile = customerMobile,
                address = address,
                category = category,
                description = description,
                photoUri1 = photoUri1,
                photoUri2 = photoUri2,
                latitude = latitude,
                longitude = longitude,
                preferredAppointmentTime = preferredAppointmentTime,
                aiCallConsent = aiCallConsent,
                priority = priority,
                preferredSlot = preferredSlot,
                assignedTechnician = assignedTechnician,
                scheduledStartUtc = scheduledStartUtc,
                scheduledEndUtc = scheduledEndUtc,
                freeServiceApplied = freeServiceApplied,
                freeServiceNumber = freeServiceNumber,
                freeServicesRemainingAfter = freeServicesRemainingAfter,
                installationDateIso = installationDateIso
            ).onSuccess { ticketNo ->
                val warranty = if (freeServiceApplied) {
                    NewInstallationWarrantyStatus(
                        isNewInstallationCustomer = true,
                        installationDateIso = installationDateIso,
                        freeServicesRemaining = freeServicesRemainingAfter + 1,
                        isWithinOneYear = true,
                        isEligibleForFreeService = true,
                        serviceNumberIfApplied = freeServiceNumber,
                        statusNote = "New Installation Free Service #$freeServiceNumber/5 • Fuel charges applicable"
                    )
                } else {
                    NewInstallationWarrantyStatus()
                }
                val est = ServiceChargePolicy.estimateForTicket(
                    category = category,
                    latitude = latitude,
                    longitude = longitude,
                    warranty = warranty
                )
                _lastCreatedTicketConfirmation.value = CreatedTicketConfirmation(
                    ticketNumber = ticketNo,
                    category = category,
                    chargeEstimate = est
                )
                _feedback.value = if (assignedTechnician != null) {
                    "Ticket $ticketNo registered & assigned to ${assignedTechnician.name}!"
                } else {
                    "Ticket $ticketNo registered! Admin & staff notified."
                }
            }.onFailure { err ->
                _feedback.value = unwrapFirestoreMessage(err, "Unable to create ticket.")
            }
            _isBusy.value = false
        }
    }

    fun assignServiceTicket(
        ticket: CustomerServiceTicket,
        staff: UserProfile,
        etaLabel: String,
        scheduledStartUtc: String = ticket.scheduledStart,
        scheduledEndUtc: String = ticket.scheduledEnd,
        preferredSlot: String = ticket.preferredSlot,
        reason: String = ""
    ) = runOp("Ticket ${ticket.ticketNumber} assigned to ${staff.name}.") {
        serviceRepo.assignServiceTicket(
            ticket = ticket,
            staff = staff,
            etaLabel = etaLabel,
            scheduledStartUtc = scheduledStartUtc,
            scheduledEndUtc = scheduledEndUtc,
            preferredSlot = preferredSlot,
            reason = reason
        )
    }

    fun checkInOnServiceTicket(ticket: CustomerServiceTicket) {
        viewModelScope.launch {
            _isBusy.value = true
            serviceRepo.recordTechnicianCheckIn(ticket)
                .onSuccess { checkInUtc ->
                    _feedback.value = "Checked in at site (${TicketScheduling.formatIstDateTime(checkInUtc)})."
                }
                .onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Unable to record check-in.")
                }
            _isBusy.value = false
        }
    }

    fun notifyTechnicianArrival(ticket: CustomerServiceTicket) =
        runOp("Arrival alert sent to ${ticket.customerName}.") {
            serviceRepo.markTechnicianArrival(ticket)
        }

    fun claimAvailableTicket(ticket: CustomerServiceTicket) {
        val profile = _activeProfile.value ?: return
        runOp("Ticket ${ticket.ticketNumber} picked up and assigned to you.") {
            serviceRepo.claimAvailableTicket(ticket, profile)
        }
    }

    fun startTicketWorkWithBeforePhotos(
        ticket: CustomerServiceTicket,
        beforePhoto1: String,
        beforePhoto2: String
    ) = runOp("Before-work CameraX photos saved. Work is now IN PROGRESS.") {
        serviceRepo.startTicketWorkWithBeforePhotos(ticket, beforePhoto1, beforePhoto2)
    }

    fun uploadDailyServiceWork(
        ticket: CustomerServiceTicket,
        workStatus: String,
        dailyNote: String,
        newPhotoUris: List<String>
    ) {
        val profile = _activeProfile.value ?: return
        val label = if (workStatus == "PARTIALLY_COMPLETED") "PARTIALLY COMPLETED" else "IN PROGRESS"
        runOp("Daily work photos uploaded ($label).") {
            serviceRepo.uploadDailyTicketWorkProgress(ticket, profile, workStatus, dailyNote, newPhotoUris)
        }
    }

    fun saveDailySiteMaterialLog(
        ticket: CustomerServiceTicket,
        entry: com.example.data.DailySiteMaterialEntry
    ) {
        val profile = _activeProfile.value ?: return
        runOp("Daily site material update saved for ${entry.dateKey}.") {
            serviceRepo.saveDailySiteMaterialLog(ticket, profile, entry)
        }
    }

    fun completeServiceTicket(
        ticket: CustomerServiceTicket,
        completionNotes: String,
        photoUris: List<String>,
        signatureData: String,
        signaturePhotoUri: String = ""
    ) {
        completeServiceTicketWithMaterials(
            ticket = ticket,
            completionNotes = completionNotes,
            photoUris = photoUris,
            signatureData = signatureData,
            signaturePhotoUri = signaturePhotoUri,
            requiredMaterialsSummary = ""
        )
    }

    fun completeServiceTicketWithMaterials(
        ticket: CustomerServiceTicket,
        completionNotes: String,
        photoUris: List<String>,
        signatureData: String,
        signaturePhotoUri: String = "",
        requiredMaterialsSummary: String = ""
    ) {
        val profile = _activeProfile.value ?: return
        runOp("Completion submitted for Admin approval (${ticket.ticketNumber}).") {
            serviceRepo.completeServiceTicket(
                ticket = ticket,
                technicianProfile = profile,
                completionNotes = completionNotes,
                completionPhotoUris = photoUris,
                customerSignatureData = signatureData,
                customerSignaturePhotoUri = signaturePhotoUri,
                requiredMaterialsSummary = requiredMaterialsSummary
            )
        }
    }

    fun adminReviewTicketCompletion(
        ticket: CustomerServiceTicket,
        approved: Boolean,
        sharePdf: Boolean,
        note: String = ""
    ) = runOp(
        if (approved) "Ticket ${ticket.ticketNumber} approved & CLOSED."
        else "Ticket ${ticket.ticketNumber} returned for rework."
    ) {
        serviceRepo.adminReviewTicketCompletion(ticket, approved, sharePdf, note)
    }

    fun adminQuickResolveTicket(
        ticket: CustomerServiceTicket,
        note: String = "Resolved via Admin Live Desk"
    ) = runOp("Ticket ${ticket.ticketNumber} marked RESOLVED.") {
        serviceRepo.adminQuickResolveTicket(ticket, note)
    }

    fun adminToggleShareTicketPdf(ticket: CustomerServiceTicket, share: Boolean) =
        runOp(if (share) "Service PDF shared with customer." else "Customer PDF access revoked.") {
            serviceRepo.adminToggleShareTicketPdf(ticket, share)
        }

    fun adminReopenTicketForEditing(ticket: CustomerServiceTicket, reason: String) {
        val profile = _activeProfile.value ?: return
        runOp("Ticket ${ticket.ticketNumber} reopened for editing work changes.") {
            serviceRepo.adminReopenTicketForEditing(profile, ticket, reason)
        }
    }

    fun adminUpdateTicketWorkChanges(
        ticket: CustomerServiceTicket,
        description: String,
        dailyWorkNotes: String,
        completionNotes: String,
        resolutionRemarks: String
    ) {
        val profile = _activeProfile.value ?: return
        runOp("Work changes saved for ${ticket.ticketNumber}.") {
            serviceRepo.adminUpdateTicketWorkChanges(
                adminProfile = profile,
                ticket = ticket,
                description = description,
                dailyWorkNotes = dailyWorkNotes,
                completionNotes = completionNotes,
                resolutionRemarks = resolutionRemarks
            )
        }
    }

    fun adminDeleteServiceTicket(ticket: CustomerServiceTicket) =
        runOp("Ticket ${ticket.ticketNumber} deleted.") {
            serviceRepo.adminDeleteServiceTicket(ticket)
        }

    fun replyToServiceTicket(
        ticket: CustomerServiceTicket,
        message: String,
        viaWhatsAppApi: Boolean,
        onSaved: () -> Unit = {}
    ) {
        val profile = _activeProfile.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            serviceRepo.addTicketReply(
                ticket = ticket,
                profile = profile,
                replyMessage = message,
                viaWhatsAppApi = viaWhatsAppApi
            ).onSuccess { msg ->
                _feedback.value = msg
                onSaved()
            }.onFailure { err ->
                _feedback.value = unwrapFirestoreMessage(err, "Failed to send ticket reply.")
            }
            _isBusy.value = false
        }
    }

    fun saveOfficeConfig(
        officeKey: String,
        name: String,
        address: String,
        lat: Double,
        lng: Double,
        radiusMeters: Double
    ) = runOp("Office geofence configuration saved.") {
        enterpriseRepo.saveOfficeConfig(officeKey, name, address, lat, lng, radiusMeters)
    }

    fun saveCompanyConfig(
        companyName: String,
        office1Address: String,
        office2Address: String,
        currencyCode: String,
        appLanguage: String,
        defaultTaxRatePercent: Double,
        businessGstin: String = "",
        businessState: String = "Telangana",
        billingMode: String = "GST_AND_NON_GST",
        businessType: String = "TRADING_AND_SERVICE",
        bankDetails: String = "",
        invoicePrefix: String = "HEN",
        authorizedSignatory: String = "Authorised Signatory",
        upiId: String = "7300100108@ptaxis",
        anpId: String = ""
    ) = runOp("Company & office settings saved.") {
        enterpriseRepo.saveCompanyConfig(
            companyName = companyName,
            office1Address = office1Address,
            office2Address = office2Address,
            currencyCode = currencyCode,
            appLanguage = appLanguage,
            defaultTaxRatePercent = defaultTaxRatePercent,
            businessGstin = businessGstin,
            businessState = businessState,
            billingMode = billingMode,
            businessType = businessType,
            bankDetails = bankDetails,
            invoicePrefix = invoicePrefix,
            authorizedSignatory = authorizedSignatory,
            upiId = upiId,
            anpId = anpId
        )
    }

    fun saveSalarySetting(
        staff: UserProfile,
        dailyWageInr: Double,
        halfDayFactor: Double,
        overtimeHourlyRate: Double,
        paidLeaveAllowance: Int
    ) = runOp("Daily wage saved: ₹${"%.2f".format(java.util.Locale.US, dailyWageInr)}/day for ${staff.name}.") {
        enterpriseRepo.saveSalarySetting(staff, dailyWageInr, halfDayFactor, overtimeHourlyRate, paidLeaveAllowance)
    }

    fun generateMonthlySalaryRecord(
        staff: UserProfile,
        monthKey: String,
        approvedWorkingDays: Double,
        halfDays: Int,
        paidLeaveDays: Int,
        unpaidLeaveDays: Int,
        holidayDays: Int,
        dailyWageInr: Double,
        overtimeHours: Double,
        overtimeHourlyRate: Double,
        deductions: Double,
        adjustments: Double
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            enterpriseRepo.generateMonthlySalaryRecord(
                staff, monthKey, approvedWorkingDays, halfDays, paidLeaveDays, unpaidLeaveDays,
                holidayDays, dailyWageInr, overtimeHours, overtimeHourlyRate, deductions, adjustments
            ).onSuccess { net ->
                _feedback.value = "Salary calculated for ${staff.name} ($monthKey): ₹${net.toInt()}"
            }.onFailure { err ->
                _feedback.value = unwrapFirestoreMessage(err, "Salary calculation failed.")
            }
            _isBusy.value = false
        }
    }

    fun submitSalaryPaymentRequest(
        monthKey: String,
        approvedWorkingDays: Double,
        dailyWageInr: Double,
        requestedAmountInr: Double,
        notes: String
    ) {
        val profile = _activeProfile.value ?: return
        runOp("Salary payout request submitted for $monthKey.") {
            enterpriseRepo.submitSalaryPaymentRequest(
                profile, monthKey, approvedWorkingDays, dailyWageInr, requestedAmountInr, notes
            )
        }
    }

    fun reviewSalaryPaymentRequest(
        request: SalaryPaymentRequest,
        newStatus: String,
        paymentReference: String
    ) = runOp("Salary request updated to $newStatus.") {
        enterpriseRepo.reviewSalaryPaymentRequest(request, newStatus, paymentReference)
    }

    fun adminSetAttendanceForDate(
        targetStaff: UserProfile,
        dateKey: String,
        status: String,
        note: String = ""
    ) {
        val admin = _activeProfile.value ?: return
        val label = when (status.uppercase()) {
            "CHECKED_OUT", "PRESENT" -> "PRESENT"
            "HALF_DAY" -> "HALF DAY"
            else -> "ABSENT"
        }
        runOp("${targetStaff.name} marked $label for $dateKey.") {
            enterpriseRepo.adminSetAttendanceForDate(admin, targetStaff, dateKey, status, note)
        }
    }

    fun recordStaffAdvancePayment(
        targetStaff: UserProfile,
        monthKey: String,
        amountInr: Double,
        paymentReference: String,
        notes: String,
        status: String = "PAID"
    ) {
        val admin = _activeProfile.value ?: return
        runOp("Advance ₹${amountInr.toInt()} recorded for ${targetStaff.name} ($monthKey).") {
            enterpriseRepo.recordStaffAdvancePayment(
                adminProfile = admin,
                targetStaff = targetStaff,
                monthKey = monthKey,
                amountInr = amountInr,
                paymentReference = paymentReference,
                notes = notes,
                status = status
            )
        }
    }

    fun startOpeningVoicePrompt(ticket: CustomerServiceTicket, stage: String): String {
        val prompt = aiEngine.buildOpeningPrompt(ticket, stage)
        if (ticket.aiCallConsent && !ticket.aiOptOut) {
            aiEngine.speak(prompt)
        }
        return prompt
    }

    fun runAiVoiceEvaluation(
        ticket: CustomerServiceTicket,
        stage: String,
        utterance: String,
        retryCount: Int
    ) {
        viewModelScope.launch {
            _aiAssistantState.value = UiState.Loading
            aiEngine.evaluateCustomerUtterance(ticket, stage, utterance)
                .onSuccess { decision ->
                    _aiAssistantState.value = UiState.Success(decision)
                    aiEngine.speak(decision.assistantReply)
                    serviceRepo.recordAiCallInteraction(
                        ticket = ticket,
                        stage = stage,
                        consentVerified = ticket.aiCallConsent,
                        optOutRequested = decision.optOutRequested,
                        dtmfChoice = decision.dtmfEquivalent,
                        outcome = decision.detectedOutcome,
                        transcript = "Customer: $utterance\nAI: ${decision.assistantReply}",
                        aiSummary = decision.summary,
                        durationSec = 42,
                        retryCount = retryCount,
                        humanCallbackRequested = decision.requestsHumanSupport || decision.requiresUrgentReopen
                    )
                    if (stage == "SATISFACTION") {
                        val satOption = when {
                            decision.detectedOutcome == "FULLY_SATISFIED" -> SatisfactionOption.FULLY_SATISFIED
                            decision.detectedOutcome == "PARTIALLY_SATISFIED" -> SatisfactionOption.PARTIALLY_SATISFIED
                            decision.requestsHumanSupport -> SatisfactionOption.HUMAN_SUPPORT
                            decision.requiresUrgentReopen -> SatisfactionOption.NOT_SATISFIED
                            else -> null
                        }
                        if (satOption != null) {
                            serviceRepo.submitSatisfactionFeedback(ticket, satOption, utterance)
                        }
                    }
                }
                .onFailure { err ->
                    _aiAssistantState.value = UiState.Error(
                        err.localizedMessage ?: "AI voice call failed."
                    )
                }
        }
    }

    fun submitSatisfactionRating(ticket: CustomerServiceTicket, option: SatisfactionOption, comments: String) =
        runOp(
            if (option.triggersReopen) "Ticket ${ticket.ticketNumber} REOPENED as URGENT & Admin alerted."
            else "Thank you! Feedback recorded (${option.label})."
        ) {
            serviceRepo.submitSatisfactionFeedback(ticket, option, comments)
        }

    fun logDirectDtmfAiCall(
        ticket: CustomerServiceTicket,
        stage: String,
        dtmfDigit: String,
        outcome: String,
        optOut: Boolean,
        callback: Boolean,
        summary: String
    ) = runOp("AI call log saved ($outcome).") {
        serviceRepo.recordAiCallInteraction(
            ticket = ticket,
            stage = stage,
            consentVerified = ticket.aiCallConsent,
            optOutRequested = optOut,
            dtmfChoice = dtmfDigit,
            outcome = outcome,
            transcript = "DTMF input: $dtmfDigit ($outcome)",
            aiSummary = summary,
            durationSec = 30,
            retryCount = 0,
            humanCallbackRequested = callback
        )
    }

    fun speakText(text: String) {
        aiEngine.speak(text)
    }

    fun stopSpeaking() {
        aiEngine.stopSpeaking()
    }

    fun refreshCustomerQrDirectory() {
        val active = _activeProfile.value ?: return
        if (active.userRole != UserRole.ADMIN || !active.active) return
        viewModelScope.launch {
            _isCustomerQrBusy.value = true
            serviceRepo.listCustomerQrDirectory()
                .onSuccess { list -> _customerQrDirectory.value = list }
                .onFailure { err -> _feedback.value = unwrapFirestoreMessage(err, "Unable to load customer QR list.") }
            _isCustomerQrBusy.value = false
        }
    }

    fun generateCustomerPortalQr(
        name: String,
        mobile: String,
        customerId: String,
        serviceId: String,
        address: String
    ) {
        viewModelScope.launch {
            _isCustomerQrBusy.value = true
            serviceRepo.generateCustomerPortalQr(
                name = name,
                mobile = mobile,
                customerId = customerId,
                serviceId = serviceId,
                address = address
            )
                .onSuccess { res ->
                    _generatedCustomerPortalQr.value = res
                    _feedback.value = "Customer QR generated for ${res.name} (${res.customerId})."
                    serviceRepo.listCustomerQrDirectory().onSuccess { _customerQrDirectory.value = it }
                }
                .onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Failed to generate Customer QR.")
                }
            _isCustomerQrBusy.value = false
        }
    }

    fun regenerateCustomerPortalQr(customerDocId: String) {
        viewModelScope.launch {
            _isCustomerQrBusy.value = true
            serviceRepo.regenerateCustomerPortalQr(customerDocId)
                .onSuccess { res ->
                    _generatedCustomerPortalQr.value = res
                    _feedback.value = "Regenerated QR for ${res.name}. Previous QR invalidated."
                    serviceRepo.listCustomerQrDirectory().onSuccess { _customerQrDirectory.value = it }
                }
                .onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Failed to regenerate Customer QR.")
                }
            _isCustomerQrBusy.value = false
        }
    }

    fun deactivateCustomerPortalQr(customerDocId: String) {
        viewModelScope.launch {
            _isCustomerQrBusy.value = true
            serviceRepo.deactivateCustomerPortalQr(customerDocId)
                .onSuccess {
                    _feedback.value = "Customer QR deactivated."
                    serviceRepo.listCustomerQrDirectory().onSuccess { _customerQrDirectory.value = it }
                }
                .onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Failed to deactivate Customer QR.")
                }
            _isCustomerQrBusy.value = false
        }
    }

    override fun onCleared() {
        aiEngine.shutdown()
        super.onCleared()
    }
}
