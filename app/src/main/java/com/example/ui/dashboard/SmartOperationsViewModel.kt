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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CreatedTicketConfirmation(
    val ticketNumber: String,
    val customerEmail: String,
    val category: String
)

data class MailSyncStatus(
    val supportEmail: String = "admin@anamnetworks.com",
    val mailTicketEnabled: Boolean = true,
    val customerConfirmationMailEnabled: Boolean = true,
    val lastSyncedAtMs: Long = 0L,
    val intervalSeconds: Int = (MAIL_ID_SYNC_INTERVAL_MS / 1000L).toInt(),
    val isSyncing: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class SmartOperationsViewModel(
    private val employeeRepo: EmployeeOperationsRepository,
    private val serviceRepo: CustomerServiceRepository,
    private val enterpriseRepo: EnterpriseRepository,
    private val aiEngine: AiVoiceCallEngine,
    private val currentUserId: String,
    private val mailSyncIntervalMs: Long = MAIL_ID_SYNC_INTERVAL_MS
) : ViewModel() {

    private val _activeProfile = MutableStateFlow<UserProfile?>(null)
    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _lastCreatedTicketConfirmation = MutableStateFlow<CreatedTicketConfirmation?>(null)
    val lastCreatedTicketConfirmation: StateFlow<CreatedTicketConfirmation?> =
        _lastCreatedTicketConfirmation.asStateFlow()

    private val _mailSyncStatus = MutableStateFlow(MailSyncStatus())
    val mailSyncStatus: StateFlow<MailSyncStatus> = _mailSyncStatus.asStateFlow()

    private val _polledCompanyConfig = MutableStateFlow<CompanyConfig?>(null)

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

    init {
        viewModelScope.launch {
            _activeProfile.collectLatest { p ->
                if (p == null || !p.active) return@collectLatest
                runPeriodicMailIdSyncLoop(
                    intervalMs = mailSyncIntervalMs,
                    fetchConfig = {
                        _mailSyncStatus.update { it.copy(isSyncing = true) }
                        enterpriseRepo.fetchLatestCompanyConfig(preferServer = true).also { res ->
                            if (res.isFailure) _mailSyncStatus.update { it.copy(isSyncing = false) }
                        }
                    },
                    onSynced = { cfg -> applySyncedCompanyConfig(cfg, showFeedback = false) }
                )
            }
        }
    }

    fun bindProfile(profile: UserProfile?) {
        if (_activeProfile.value != profile) {
            _activeProfile.value = profile
        }
    }

    fun syncMailIdNow() {
        val active = _activeProfile.value
        if (active == null || !active.active) {
            _feedback.value = "Sign in first to sync support Mail ID."
            return
        }
        viewModelScope.launch {
            syncMailIdFromServer(showFeedback = true)
        }
    }

    private suspend fun syncMailIdFromServer(showFeedback: Boolean) {
        _mailSyncStatus.update { it.copy(isSyncing = true) }
        enterpriseRepo.fetchLatestCompanyConfig(preferServer = true)
            .onSuccess { cfg -> applySyncedCompanyConfig(cfg, showFeedback = showFeedback) }
            .onFailure { err ->
                _mailSyncStatus.update { it.copy(isSyncing = false) }
                if (showFeedback) {
                    _feedback.value = unwrapFirestoreMessage(err, "Unable to sync Mail ID.")
                }
            }
    }

    private fun applySyncedCompanyConfig(cfg: CompanyConfig, showFeedback: Boolean) {
        val cleanMail = cfg.supportEmail.trim().lowercase().ifBlank { "admin@anamnetworks.com" }
        val normalized = cfg.copy(supportEmail = cleanMail)
        _polledCompanyConfig.value = normalized
        _mailSyncStatus.value = MailSyncStatus(
            supportEmail = cleanMail,
            mailTicketEnabled = normalized.mailTicketEnabled,
            customerConfirmationMailEnabled = normalized.customerConfirmationMailEnabled,
            lastSyncedAtMs = System.currentTimeMillis(),
            intervalSeconds = (MAIL_ID_SYNC_INTERVAL_MS / 1000L).toInt(),
            isSyncing = false
        )
        if (showFeedback) {
            _feedback.value = "Synced Mail ID: $cleanMail"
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
                merge(
                    enterpriseRepo.observeCompanyConfig(mailSyncIntervalMs).catch { },
                    _polledCompanyConfig.filterNotNull()
                )
                    .onEach { cfg ->
                        val cleanMail = cfg.supportEmail.trim().lowercase().ifBlank { "admin@anamnetworks.com" }
                        _mailSyncStatus.update {
                            it.copy(
                                supportEmail = cleanMail,
                                mailTicketEnabled = cfg.mailTicketEnabled,
                                customerConfirmationMailEnabled = cfg.customerConfirmationMailEnabled,
                                lastSyncedAtMs = if (it.lastSyncedAtMs == 0L) System.currentTimeMillis() else it.lastSyncedAtMs
                            )
                        }
                    }
            }
        }
        .distinctUntilChanged { old, new ->
            old.companyName == new.companyName &&
                old.supportEmail == new.supportEmail &&
                old.mailTicketEnabled == new.mailTicketEnabled &&
                old.customerConfirmationMailEnabled == new.customerConfirmationMailEnabled &&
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
            else enterpriseRepo.observeSalarySettings(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("SalarySettingsVM", "Failed to load daily wage settings")

    val salaryRecordsState: StateFlow<UiState<List<SalaryRecord>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observeSalaryRecords(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("SalaryRecordsVM", "Failed to load salary records")

    val paymentRequestsState: StateFlow<UiState<List<SalaryPaymentRequest>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else enterpriseRepo.observePaymentRequests(isAdmin = p.userRole == UserRole.ADMIN)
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
        customerEmail: String = _activeProfile.value?.email.orEmpty()
    ) {
        val profile = _activeProfile.value ?: return
        val resolvedEmail = customerEmail.trim().ifBlank {
            if (profile.userRole == UserRole.CUSTOMER) profile.email else ""
        }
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
                customerEmail = resolvedEmail
            ).onSuccess { ticketNo ->
                _lastCreatedTicketConfirmation.value = CreatedTicketConfirmation(
                    ticketNumber = ticketNo,
                    customerEmail = resolvedEmail,
                    category = category
                )
                _feedback.value = if (resolvedEmail.isNotBlank()) {
                    "Ticket $ticketNo registered! Email alerts queued for Admin & $resolvedEmail."
                } else {
                    "Ticket $ticketNo registered! Admin email notification queued."
                }
            }.onFailure { err ->
                _feedback.value = unwrapFirestoreMessage(err, "Unable to create ticket.")
            }
            _isBusy.value = false
        }
    }

    fun createEmailSyncedServiceTicket(
        customerName: String,
        customerMobile: String,
        customerEmail: String,
        address: String,
        category: String,
        description: String,
        emailSubject: String
    ) {
        val profile = _activeProfile.value ?: return
        val resolvedEmail = customerEmail.trim().ifBlank {
            if (profile.userRole == UserRole.CUSTOMER) profile.email else ""
        }
        viewModelScope.launch {
            _isBusy.value = true
            serviceRepo.createEmailSyncedServiceTicket(
                profile = profile,
                customerName = customerName,
                customerMobile = customerMobile,
                customerEmail = resolvedEmail,
                address = address,
                category = category,
                description = description,
                emailSubject = emailSubject
            ).onSuccess { ticketNo ->
                _lastCreatedTicketConfirmation.value = CreatedTicketConfirmation(
                    ticketNumber = ticketNo,
                    customerEmail = resolvedEmail,
                    category = category
                )
                _feedback.value = "Email Ticket $ticketNo synced into Service Tickets."
            }.onFailure { err ->
                _feedback.value = unwrapFirestoreMessage(err, "Unable to sync email ticket.")
            }
            _isBusy.value = false
        }
    }

    fun assignServiceTicket(ticket: CustomerServiceTicket, staff: UserProfile, etaLabel: String) =
        runOp("Ticket ${ticket.ticketNumber} assigned to ${staff.name}.") {
            serviceRepo.assignServiceTicket(ticket, staff, etaLabel)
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

    fun completeServiceTicket(
        ticket: CustomerServiceTicket,
        completionNotes: String,
        photoUris: List<String>,
        signatureData: String,
        signaturePhotoUri: String = ""
    ) {
        val profile = _activeProfile.value ?: return
        runOp("Completion submitted for Admin approval (${ticket.ticketNumber}).") {
            serviceRepo.completeServiceTicket(
                ticket, profile, completionNotes, photoUris, signatureData, signaturePhotoUri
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
        businessState: String = "Delhi",
        billingMode: String = "GST_AND_NON_GST",
        businessType: String = "TRADING_AND_SERVICE",
        bankDetails: String = "",
        invoicePrefix: String = "HEN",
        authorizedSignatory: String = "Authorised Signatory",
        upiId: String = "highwayeye@okicici",
        anpId: String = "",
        supportEmail: String? = null,
        mailTicketEnabled: Boolean? = null,
        customerConfirmationMailEnabled: Boolean? = null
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
            anpId = anpId,
            supportEmail = supportEmail,
            mailTicketEnabled = mailTicketEnabled,
            customerConfirmationMailEnabled = customerConfirmationMailEnabled
        )
    }

    fun saveMailNotificationSettings(
        supportEmail: String,
        mailTicketEnabled: Boolean,
        customerConfirmationMailEnabled: Boolean
    ) = runOp(
        if (mailTicketEnabled)
            "Mail option enabled ($supportEmail)."
        else
            "Ticket mail notifications paused."
    ) {
        enterpriseRepo.saveMailNotificationConfig(
            supportEmail = supportEmail,
            mailTicketEnabled = mailTicketEnabled,
            customerConfirmationMailEnabled = customerConfirmationMailEnabled
        ).also { result ->
            if (result.isSuccess) {
                syncMailIdFromServer(showFeedback = false)
            }
        }
    }

    fun saveSalarySetting(
        staff: UserProfile,
        dailyWageInr: Double,
        halfDayFactor: Double,
        overtimeHourlyRate: Double,
        paidLeaveAllowance: Int
    ) = runOp("Daily wage updated for ${staff.name}.") {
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
        address: String,
        email: String
    ) {
        viewModelScope.launch {
            _isCustomerQrBusy.value = true
            serviceRepo.generateCustomerPortalQr(
                name = name,
                mobile = mobile,
                customerId = customerId,
                serviceId = serviceId,
                address = address,
                email = email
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

internal suspend fun runPeriodicMailIdSyncLoop(
    intervalMs: Long,
    fetchConfig: suspend () -> Result<CompanyConfig>,
    onSynced: (CompanyConfig) -> Unit
) {
    while (currentCoroutineContext().isActive) {
        fetchConfig().onSuccess(onSynced)
        delay(intervalMs.coerceAtLeast(10L))
    }
}
