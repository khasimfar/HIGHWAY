package com.example.ui.dashboard

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class BillingAndIspViewModel(
    private val ispRepo: IspNetworkRepository,
    private val rwSyncRepo: RailwireSyncRepository,
    private val waRepo: WhatsAppRepository,
    private val waAiEngine: WhatsAppAiAssistantEngine = WhatsAppAiAssistantEngine(),
    private val barcodeRepo: BarcodeBillingRepository? = null,
    private val superPhoneRepo: SuperPhoneRepository? = null,
    private val currentUserId: String
) : ViewModel() {

    private val _activeProfile = MutableStateFlow<UserProfile?>(null)
    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _pendingBillBarcodeProduct = MutableStateFlow<BusinessProduct?>(null)
    val pendingBillBarcodeProduct: StateFlow<BusinessProduct?> = _pendingBillBarcodeProduct.asStateFlow()

    fun queueProductForBill(product: BusinessProduct) {
        _pendingBillBarcodeProduct.value = product
    }

    fun clearPendingBillProduct() {
        _pendingBillBarcodeProduct.value = null
    }

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _waBotState = MutableStateFlow<UiState<WhatsAppBotTurnUi>>(UiState.Success(WhatsAppBotTurnUi()))
    val waBotState: StateFlow<UiState<WhatsAppBotTurnUi>> = _waBotState.asStateFlow()

    private val _waApiHealth = MutableStateFlow(WhatsAppApiHealth())
    val waApiHealthState: StateFlow<WhatsAppApiHealth> = _waApiHealth.asStateFlow()

    fun bindProfile(profile: UserProfile?) {
        if (_activeProfile.value != profile) {
            _activeProfile.value = profile
        }
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    val superPhoneConfigState: StateFlow<SuperPhoneConfig> = _activeProfile
        .flatMapLatest { p ->
            val repo = superPhoneRepo
            if (repo == null || p == null || !p.active || p.userRole == UserRole.CUSTOMER) {
                flowOf(SuperPhoneConfig())
            } else {
                repo.observeConfig()
            }
        }
        .catch { emit(SuperPhoneConfig()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SuperPhoneConfig())

    val superPhoneCallsState: StateFlow<UiState<List<SuperPhoneCallJob>>> = _activeProfile
        .flatMapLatest { p ->
            val repo = superPhoneRepo
            if (repo == null || p == null || !p.active || p.userRole == UserRole.CUSTOMER) {
                flowOf(emptyList())
            } else {
                repo.observeCallLogs()
            }
        }
        .toSafeState("SuperPhoneVM", "Unable to load Super Phone API call logs")

    fun saveSuperPhoneConfig(
        enabled: Boolean,
        providerName: String,
        apiBaseUrl: String,
        callerIdNumber: String,
        accountSid: String,
        autoNotifyOnTicketCreate: Boolean,
        autoCallOnUrgentTicket: Boolean
    ) {
        val repo = superPhoneRepo ?: return
        if (_activeProfile.value?.userRole != UserRole.ADMIN) {
            _feedback.value = "Only Admin can change Super Phone API settings."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.saveConfig(
                    enabled = enabled,
                    providerName = providerName,
                    apiBaseUrl = apiBaseUrl,
                    callerIdNumber = callerIdNumber,
                    accountSid = accountSid,
                    autoNotifyOnTicketCreate = autoNotifyOnTicketCreate,
                    autoCallOnUrgentTicket = autoCallOnUrgentTicket
                ).onSuccess {
                    _feedback.value = if (enabled) "Super Phone API ENABLED and saved." else "Super Phone API disabled."
                }.onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Failed to save Super Phone API config.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun dispatchSuperPhoneCall(
        customerName: String,
        customerPhone: String,
        ticketId: String = "",
        ticketNumber: String = "",
        callType: String = "CLICK_TO_CALL",
        messageSummary: String = "",
        sessionApiToken: String = ""
    ) {
        val repo = superPhoneRepo ?: return
        val profile = _activeProfile.value ?: return
        if (profile.userRole == UserRole.CUSTOMER) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.dispatchSuperPhoneCall(
                    config = superPhoneConfigState.value,
                    actor = profile,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    ticketId = ticketId,
                    ticketNumber = ticketNumber,
                    callType = callType,
                    messageSummary = messageSummary,
                    sessionApiToken = sessionApiToken
                ).onSuccess { msg ->
                    _feedback.value = msg
                }.onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Super Phone API call failed.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    val staffCallLogsState: StateFlow<UiState<List<StaffCallLog>>> = _activeProfile
        .flatMapLatest { p ->
            val repo = superPhoneRepo
            if (repo == null || p == null || !p.active || p.userRole == UserRole.CUSTOMER) {
                flowOf(emptyList())
            } else {
                repo.observeStaffCallLogs(p)
            }
        }
        .toSafeState("StaffCallLogVM", "Unable to load shared staff call logs")

    fun shareStaffCallLogToAdmin(
        customerName: String,
        customerPhone: String,
        direction: String,
        durationSeconds: Int,
        ticketNumber: String = "",
        notes: String = ""
    ) {
        val repo = superPhoneRepo ?: return
        val profile = _activeProfile.value ?: return
        if (profile.userRole != UserRole.ADMIN && profile.userRole != UserRole.STAFF) {
            _feedback.value = "Only Staff or Admin can share call logs."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.shareStaffCallLogToAdmin(
                    actor = profile,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    direction = direction,
                    durationSeconds = durationSeconds,
                    ticketNumber = ticketNumber,
                    notes = notes
                ).onSuccess { msg ->
                    _feedback.value = msg
                }.onFailure { err ->
                    _feedback.value = unwrapFirestoreMessage(err, "Failed to share call log to Admin.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markStaffCallLogReviewed(logId: String, reviewed: Boolean) {
        val repo = superPhoneRepo ?: return
        if (_activeProfile.value?.userRole != UserRole.ADMIN) {
            _feedback.value = "Only Admin can mark call logs reviewed."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.markStaffCallLogReviewed(logId, reviewed)
                    .onSuccess {
                        _feedback.value = if (reviewed) "Call log marked reviewed." else "Call log marked pending."
                    }
                    .onFailure { err ->
                        _feedback.value = unwrapFirestoreMessage(err, "Failed to update call log.")
                    }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun deleteStaffCallLog(logId: String) {
        val repo = superPhoneRepo ?: return
        if (_activeProfile.value?.userRole != UserRole.ADMIN) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.deleteStaffCallLog(logId)
                    .onSuccess { _feedback.value = "Call log removed." }
                    .onFailure { err ->
                        _feedback.value = unwrapFirestoreMessage(err, "Failed to delete call log.")
                    }
            } finally {
                _isBusy.value = false
            }
        }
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

    val railwireSubscribersState: StateFlow<UiState<List<RailwireSubscriber>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else ispRepo.observeRailwireSubscribers(p.userRole)
        }.toSafeState("RailwireSubsVM", "Failed to load RailWire subscribers")

    val railwirePlansState: StateFlow<UiState<List<RailwirePlan>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active) flowOf(emptyList())
            else ispRepo.observeRailwirePlans()
        }.toSafeState("RailwirePlansVM", "Failed to load broadband plans")

    val railwireTransactionsState: StateFlow<UiState<List<RailwireTransaction>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else ispRepo.observeRailwireTransactions(isAdmin = p.userRole == UserRole.ADMIN)
        }.toSafeState("RailwireTxnsVM", "Failed to load ANP transactions")

    val railwireSyncStatusState: StateFlow<RailwireSyncStatus> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(RailwireSyncStatus())
            else ispRepo.observeRailwireSyncStatus()
        }.catch { emit(RailwireSyncStatus()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RailwireSyncStatus())

    val networkDevicesState: StateFlow<UiState<List<NetworkDevice>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else ispRepo.observeNetworkDevices()
        }.toSafeState("NetDevicesVM", "Failed to load network devices")

    val networkFaultsState: StateFlow<UiState<List<NetworkFault>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else ispRepo.observeNetworkFaults()
        }.toSafeState("NetFaultsVM", "Failed to load network faults")

    // RailWire Two-Way Sync StateFlows
    val rwSyncConfigState: StateFlow<RailwireSyncConfig> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole != UserRole.ADMIN) flowOf(RailwireSyncConfig())
            else rwSyncRepo.observeConfig()
        }.catch { emit(RailwireSyncConfig()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RailwireSyncConfig())

    val rwTicketMapsState: StateFlow<UiState<List<RailwireTicketMap>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else rwSyncRepo.observeTicketMaps()
        }.toSafeState("RwMapsVM", "Failed to load RailWire ticket mappings")

    val rwSyncQueueState: StateFlow<UiState<List<RailwireSyncQueueItem>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else rwSyncRepo.observeSyncQueue()
        }.toSafeState("RwQueueVM", "Failed to load RailWire sync queue")

    val rwSyncLogsState: StateFlow<UiState<List<RailwireSyncLog>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else rwSyncRepo.observeSyncLogs()
        }.toSafeState("RwLogsVM", "Failed to load RailWire sync logs")

    val rwWebhookEventsState: StateFlow<UiState<List<RailwireWebhookEvent>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole != UserRole.ADMIN) flowOf(emptyList())
            else rwSyncRepo.observeWebhookEvents()
        }.toSafeState("RwWebhooksVM", "Failed to load RailWire webhook events")

    val rwFieldMappingsState: StateFlow<UiState<List<RailwireFieldMapping>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else rwSyncRepo.observeFieldMappings()
        }.toSafeState("RwMappingsVM", "Failed to load field mappings")

    val rwConflictsState: StateFlow<UiState<List<RailwireSyncConflict>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else rwSyncRepo.observeConflicts()
        }.toSafeState("RwConflictsVM", "Failed to load sync conflicts")

    private val _sandboxResults = MutableStateFlow<List<SandboxTestResult>>(emptyList())
    val sandboxResults: StateFlow<List<SandboxTestResult>> = _sandboxResults.asStateFlow()

    // WhatsApp Cloud API StateFlows
    val waConfigState: StateFlow<WhatsAppConfig> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || (p.userRole != UserRole.ADMIN && p.userRole != UserRole.ACCOUNTS)) flowOf(WhatsAppConfig())
            else waRepo.observeConfig()
        }.catch { emit(WhatsAppConfig()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), WhatsAppConfig())

    val waOutboxState: StateFlow<UiState<List<WhatsAppOutboxJob>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else waRepo.observeOutbox()
        }.toSafeState("WaOutboxVM", "Failed to load WhatsApp outbox")

    val waWebhookEventsState: StateFlow<UiState<List<WhatsAppWebhookEvent>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole != UserRole.ADMIN) flowOf(emptyList())
            else waRepo.observeWebhookEvents()
        }.toSafeState("WaWebhooksVM", "Failed to load WhatsApp webhook events")

    val waConversationsState: StateFlow<UiState<List<WhatsAppConversation>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else waRepo.observeConversations()
        }.toSafeState("WaConvVM", "Failed to load WhatsApp conversations")

    val waMessagesState: StateFlow<UiState<List<WhatsAppMessageRecord>>> = _activeProfile
        .flatMapLatest { p ->
            if (p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else waRepo.observeMessages()
        }.toSafeState("WaMsgsVM", "Failed to load WhatsApp messages")

    val businessProductsState: StateFlow<UiState<List<BusinessProduct>>> = _activeProfile
        .flatMapLatest { p ->
            val repo = barcodeRepo
            if (repo == null || p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else repo.observeBusinessProducts()
        }.toSafeState("ProductsVM", "Failed to load barcode catalog")

    val stockMovementsState: StateFlow<UiState<List<StockMovement>>> = _activeProfile
        .flatMapLatest { p ->
            val repo = barcodeRepo
            if (repo == null || p == null || !p.active || p.userRole == UserRole.CUSTOMER) flowOf(emptyList())
            else repo.observeStockMovements()
        }.toSafeState("StockMovesVM", "Failed to load employee material movements")

    val gstDocumentsState: StateFlow<UiState<List<GstDocument>>> = _activeProfile
        .flatMapLatest { p ->
            val repo = barcodeRepo
            if (repo == null || p == null || !p.active) flowOf(emptyList())
            else repo.observeGstDocuments(p.userRole)
        }.toSafeState("GstDocsVM", "Failed to load bills & invoices")

    private fun runOp(successMessage: String? = null, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = block()
                res.onSuccess { if (successMessage != null) _feedback.value = successMessage }
                res.onFailure { _feedback.value = it.message ?: "Operation failed." }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.message ?: "Unexpected error."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun saveRailwirePlan(
        planId: String?,
        planCode: String,
        name: String,
        speedLabel: String,
        validityDays: Int,
        monthlyRental: Double,
        gstRatePercent: Double,
        installationCharge: Double,
        isRailwirePlan: Boolean
    ) = runOp("Broadband plan saved.") {
        ispRepo.saveRailwirePlan(
            planId, planCode, name, speedLabel, validityDays,
            monthlyRental, gstRatePercent, installationCharge, isRailwirePlan
        )
    }

    fun saveRailwireSubscriber(
        subscriberDocId: String?,
        internalCustomerId: String,
        externalSubscriberId: String,
        connectionId: String,
        anpId: String,
        customerName: String,
        mobile: String,
        address: String,
        latitude: Double,
        longitude: Double,
        planName: String,
        monthlyRental: Double,
        gstRatePercent: Double,
        activationDate: String,
        renewalDate: String,
        connectionStatus: String,
        paymentStatus: String,
        assignedStaffUid: String,
        officeId: String
    ) = runOp("Subscriber saved.") {
        ispRepo.saveRailwireSubscriber(
            subscriberDocId, internalCustomerId, externalSubscriberId, connectionId, anpId,
            customerName, mobile, address, latitude, longitude, planName, monthlyRental,
            gstRatePercent, activationDate, renewalDate, connectionStatus, paymentStatus,
            assignedStaffUid, officeId, "MANUAL"
        )
    }

    fun importSubscribersCsv(csvText: String, anpId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                ispRepo.importSubscribersCsv(csvText, anpId)
                    .onSuccess { count -> _feedback.value = "Imported $count RailWire subscribers." }
                    .onFailure { _feedback.value = it.message ?: "CSV import failed." }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun recordRailwireTransaction(
        subscriberId: String,
        subscriberName: String,
        externalTxnId: String,
        txnType: String,
        amountInr: Double,
        commissionInr: Double,
        paymentMode: String,
        notes: String
    ) = runOp("Recorded ANP ledger entry (kept separate from product sales).") {
        ispRepo.recordRailwireTransaction(
            subscriberId, subscriberName, externalTxnId, txnType,
            amountInr, commissionInr, paymentMode, notes
        )
    }

    fun saveNetworkDevice(
        deviceId: String?,
        deviceType: String,
        name: String,
        vendor: String,
        model: String,
        serialNumber: String,
        macAddress: String,
        managementIp: String,
        ponPortCount: Int,
        parentDeviceId: String,
        subscriberId: String,
        officeId: String,
        latitude: Double,
        longitude: Double,
        monitoringMode: String,
        status: String,
        notes: String
    ) = runOp("Network node saved to ISP topology.") {
        ispRepo.saveNetworkDevice(
            deviceId, deviceType, name, vendor, model, serialNumber, macAddress,
            managementIp, ponPortCount, parentDeviceId, subscriberId, officeId,
            latitude, longitude, monitoringMode, status, notes
        )
    }

    fun reportNetworkFault(
        device: NetworkDevice?,
        deviceNameFallback: String,
        faultType: String,
        severity: String,
        affectedCustomerCount: Int,
        description: String,
        latitude: Double,
        longitude: Double,
        beforePhotoPath: String
    ) = runOp("Network outage/fault logged.") {
        ispRepo.reportNetworkFault(
            device, deviceNameFallback, faultType, severity,
            affectedCustomerCount, description, latitude, longitude, beforePhotoPath
        )
    }

    fun updateNetworkFaultStatus(
        faultId: String,
        newStatus: String,
        afterPhotoPath: String,
        resolutionNotes: String
    ) = runOp("Network fault updated to $newStatus.") {
        ispRepo.updateNetworkFaultStatus(faultId, newStatus, afterPhotoPath, resolutionNotes)
    }

    // RailWire Two-Way Sync Actions
    fun saveRailwireSyncConfig(
        enabled: Boolean,
        integrationMode: String,
        apiBaseUrl: String,
        anpPartnerId: String,
        authType: String,
        autoSyncOnCreate: Boolean,
        autoSyncOnApprovedClose: Boolean,
        pollingIntervalMin: Int,
        maxRetries: Int
    ) = runOp("RailWire Two-Way Sync settings saved ($integrationMode).") {
        rwSyncRepo.saveConfig(
            enabled, integrationMode, apiBaseUrl, anpPartnerId, authType,
            autoSyncOnCreate, autoSyncOnApprovedClose, pollingIntervalMin, maxRetries
        )
    }

    fun seedDefaultRailwireMappings() = runOp("Default RailWire field mappings initialized.") {
        rwSyncRepo.saveDefaultFieldMappings()
    }

    fun enqueueRailwireTicketSync(ticket: CustomerServiceTicket, operation: String) =
        runOp("Queued $operation for ${ticket.ticketNumber}.") {
            rwSyncRepo.enqueueOutboundTicketSync(ticket, operation)
        }

    fun retryRailwireQueueItem(item: RailwireSyncQueueItem) =
        runOp("Re-queued ${item.internalTicketNumber} for retry.") {
            rwSyncRepo.retryQueueItem(item)
        }

    fun resolveRailwireConflict(conflict: RailwireSyncConflict, resolutionStatus: String, notes: String) =
        runOp("Conflict ${conflict.internalTicketNumber} marked $resolutionStatus.") {
            rwSyncRepo.resolveConflict(conflict, resolutionStatus, notes)
        }

    fun runRailwireSandboxSuite(tickets: List<CustomerServiceTicket>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                rwSyncRepo.runSandboxVerificationSuite(tickets, rwSyncConfigState.value)
                    .onSuccess { results ->
                        _sandboxResults.value = results
                        _feedback.value = "Completed all ${results.size} RailWire Sandbox two-way tests."
                    }
                    .onFailure { _feedback.value = it.message ?: "Sandbox suite failed." }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    // WhatsApp Cloud API Actions
    fun saveWhatsAppConfig(
        enabled: Boolean,
        sandboxMode: Boolean,
        coexistenceEnabled: Boolean,
        graphVersion: String,
        metaAppId: String,
        embeddedSignupConfigId: String,
        embeddedSignupVersion: Int,
        wabaId: String,
        phoneNumberId: String,
        businessPhoneDisplay: String,
        autoNotifyAllStaffOnTicket: Boolean,
        autoSendInvoices: Boolean,
        autoSendRailwireUpdates: Boolean
    ) = runOp("WhatsApp Cloud API configuration saved (Embedded Signup v$embeddedSignupVersion).") {
        waRepo.saveConfig(
            enabled, sandboxMode, coexistenceEnabled, graphVersion, metaAppId,
            embeddedSignupConfigId, embeddedSignupVersion, wabaId, phoneNumberId,
            businessPhoneDisplay, autoNotifyAllStaffOnTicket, autoSendInvoices, autoSendRailwireUpdates
        )
    }

    fun queueWhatsAppMessage(
        recipientPhone: String,
        recipientName: String,
        recipientRole: String,
        jobType: String,
        referenceId: String,
        ticketNumber: String,
        messageBody: String
    ) = runOp("Queued WhatsApp message to $recipientPhone.") {
        waRepo.queueWhatsAppMessage(
            recipientPhone, recipientName, recipientRole, jobType, referenceId, ticketNumber, messageBody
        )
    }

    fun broadcastTicketToStaffWhatsApp(ticket: CustomerServiceTicket, staffList: List<UserProfile>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.broadcastTicketToAllActiveStaff(ticket, staffList)
                    .onSuccess { count ->
                        _feedback.value = "Queued WhatsApp complaint alerts for $count active staff members."
                    }
                    .onFailure { _feedback.value = it.message ?: "Staff broadcast failed." }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun retryWhatsAppOutboxJob(job: WhatsAppOutboxJob) =
        runOp("Re-queued WhatsApp job for ${job.recipientPhone}.") {
            waRepo.retryOutboxJob(job)
        }

    private val _lastRaisedWhatsAppTicket = MutableStateFlow<WhatsAppRepository.WhatsAppTicketCreatedResult?>(null)
    val lastRaisedWhatsAppTicket: StateFlow<WhatsAppRepository.WhatsAppTicketCreatedResult?> = _lastRaisedWhatsAppTicket.asStateFlow()

    fun clearLastRaisedWhatsAppTicket() {
        _lastRaisedWhatsAppTicket.value = null
    }

    fun raiseServiceTicketByWhatsAppBusiness(
        customerName: String,
        customerPhone: String,
        customerId: String,
        address: String,
        category: String,
        description: String,
        businessSupportPhone: String,
        latitude: Double,
        longitude: Double,
        photoUri1: String,
        photoUri2: String,
        staffList: List<UserProfile>,
        onCreated: (WhatsAppRepository.WhatsAppTicketCreatedResult) -> Unit = {}
    ) {
        val isAdmin = _activeProfile.value?.userRole == UserRole.ADMIN
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.raiseServiceTicketByWhatsAppBusiness(
                    customerName = customerName,
                    customerPhone = customerPhone,
                    customerId = customerId,
                    address = address,
                    category = category,
                    description = description,
                    businessSupportPhone = businessSupportPhone,
                    latitude = latitude,
                    longitude = longitude,
                    photoUri1 = photoUri1,
                    photoUri2 = photoUri2,
                    isAdminUser = isAdmin,
                    staffList = staffList
                ).onSuccess { result ->
                    _lastRaisedWhatsAppTicket.value = result
                    _feedback.value = "Service ticket ${result.ticketNumber} raised via WhatsApp Business!"
                    onCreated(result)
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Failed to raise WhatsApp Business service ticket."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun simulateInboundWhatsAppTicket(senderPhone: String, senderName: String, complaintText: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.simulateInboundWhatsAppTicket(senderPhone, senderName, complaintText)
                    .onSuccess { ticketNo ->
                        _feedback.value = "Inbound WhatsApp complaint received in APK as $ticketNo (staff alerts triggered)."
                    }
                    .onFailure { _feedback.value = it.message ?: "WhatsApp ticket simulation failed." }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateRailwirePortalSession(connected: Boolean, anpId: String, portalUrl: String) =
        runOp(if (connected) "RailWire ANP portal session marked active." else "RailWire ANP portal session cleared.") {
            ispRepo.updateRailwirePortalSession(connected, anpId, portalUrl)
        }

    fun completeWhatsAppEmbeddedSignup(
        oauthCode: String,
        metaAppId: String,
        embeddedSignupConfigId: String,
        wabaId: String,
        phoneNumberId: String,
        businessPhoneDisplay: String,
        coexistenceEnabled: Boolean
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.completeEmbeddedSignupLogin(
                    oauthCode, metaAppId, embeddedSignupConfigId, wabaId, phoneNumberId, businessPhoneDisplay, coexistenceEnabled
                ).onSuccess { status ->
                    _feedback.value = "WhatsApp Business login updated ($status)."
                }.onFailure { _feedback.value = it.message ?: "WhatsApp Business login failed." }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markWhatsAppWebConnected(businessPhoneDisplay: String) =
        runOp("WhatsApp Web / Business Companion session connected.") {
            waRepo.markWhatsAppWebConnected(businessPhoneDisplay)
        }

    fun loginWhatsAppBusinessByPhone(businessPhoneDisplay: String) =
        runOp("WhatsApp Business connected for $businessPhoneDisplay.") {
            waRepo.loginWhatsAppBusinessByPhone(businessPhoneDisplay)
        }

    fun checkWhatsAppApiHealth() {
        if (_activeProfile.value?.userRole != UserRole.ADMIN) {
            _feedback.value = "Only Admin can check WhatsApp Business Cloud API health."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.checkWhatsAppCloudApiHealth()
                    .onSuccess { health ->
                        _waApiHealth.value = health
                        _feedback.value = health.message
                    }
                    .onFailure { err ->
                        _feedback.value = err.message ?: "WhatsApp API health check failed."
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendWhatsAppBusinessApiMessage(
        recipientPhone: String,
        recipientName: String,
        useTemplate: Boolean,
        templateName: String,
        templateLanguage: String,
        messageBody: String,
        phoneNumberId: String,
        graphVersion: String,
        sessionBearerToken: String
    ) {
        val role = _activeProfile.value?.userRole
        if (role != UserRole.ADMIN && role != UserRole.ACCOUNTS) {
            _feedback.value = "Only Admin or Accounts can send WhatsApp Business API messages."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.sendWhatsAppBusinessApiMessage(
                    recipientPhone = recipientPhone,
                    recipientName = recipientName,
                    useTemplate = useTemplate,
                    templateName = templateName,
                    templateLanguage = templateLanguage,
                    messageBody = messageBody,
                    phoneNumberIdOverride = phoneNumberId,
                    graphVersionOverride = graphVersion,
                    sessionBearerToken = sessionBearerToken
                ).onSuccess { msg ->
                    _feedback.value = msg
                }.onFailure { err ->
                    _feedback.value = err.message ?: "WhatsApp Business API dispatch failed."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun runWhatsAppAiAssistantTurn(
        senderPhone: String,
        customerMessage: String,
        attachedPhotoUris: List<String>,
        existingConv: WhatsAppConversation?,
        staffList: List<UserProfile>
    ) {
        if (_activeProfile.value?.userRole != UserRole.ADMIN) {
            _feedback.value = "Only Admin can dispatch WhatsApp AI Assistant replies."
            return
        }
        viewModelScope.launch {
            _waBotState.value = UiState.Loading
            _isBusy.value = true
            try {
                val aiResult = waAiEngine.evaluateTurn(
                    customerMessage = customerMessage,
                    currentStage = existingConv?.botStage.orEmpty().ifBlank { "IDLE" },
                    knownName = existingConv?.botCustomerName.orEmpty(),
                    knownReason = existingConv?.botIssueReason.orEmpty(),
                    attachedPhotoCount = (existingConv?.botPhotoUris.orEmpty() + attachedPhotoUris)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .size
                )
                val decision = aiResult.getOrElse { err ->
                    val msg = err.localizedMessage ?: "WhatsApp AI Assistant error."
                    Log.e("BillingAndIspVM", "WhatsApp AI turn failed", err)
                    _waBotState.value = UiState.Error(msg)
                    _feedback.value = msg
                    return@launch
                }

                waRepo.recordAiBotTurn(
                    senderPhone = senderPhone,
                    customerMessage = customerMessage,
                    attachedPhotoUris = attachedPhotoUris,
                    decision = decision,
                    existingConv = existingConv,
                    staffList = staffList
                ).onSuccess { turn ->
                    _waBotState.value = UiState.Success(
                        WhatsAppBotTurnUi(
                            customerPhone = turn.phone,
                            customerName = turn.customerName,
                            stage = turn.nextStage,
                            mappedCategory = turn.mappedCategory,
                            timeGreeting = turn.timeGreeting,
                            assistantReply = turn.assistantReply,
                            createdTicketNumber = turn.createdTicketNumber,
                            attachedPhotoUris = turn.attachedPhotoUris
                        )
                    )
                    _feedback.value = if (turn.createdTicketNumber.isNotBlank() && decision.shouldCreateTicket) {
                        "Ticket ${turn.createdTicketNumber} created & assigned in app for ALL staff (${turn.staffAlertedCount} WhatsApp alerts queued)!"
                    } else {
                        "WhatsApp AI Assistant (${turn.nextStage}) sent reply."
                    }
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "Failed to save WhatsApp AI reply."
                    _waBotState.value = UiState.Error(msg)
                    _feedback.value = msg
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("BillingAndIspVM", "Unexpected WhatsApp AI turn error", e)
                val msg = e.localizedMessage ?: "WhatsApp AI Assistant failed."
                _waBotState.value = UiState.Error(msg)
                _feedback.value = msg
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun resetWhatsAppAiSession(senderPhone: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                waRepo.resetAiBotConversation(senderPhone)
                    .onSuccess {
                        _waBotState.value = UiState.Success(WhatsAppBotTurnUi(customerPhone = senderPhone))
                        _feedback.value = "WhatsApp AI conversation reset for $senderPhone."
                    }
                    .onFailure { err ->
                        _feedback.value = err.localizedMessage ?: "Failed to reset conversation."
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    // Barcode Item, Employee Material Tracking & Billing Actions
    fun saveBarcodeProduct(
        productId: String?,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        unit: String,
        currentStock: Double,
        minStockThreshold: Double,
        officeId: String,
        allowNegativeStock: Boolean,
        onSavedBarcode: (String) -> Unit = {}
    ) {
        val repo = barcodeRepo ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.saveBusinessProduct(
                    productId = productId,
                    name = name,
                    sku = sku,
                    barcode = barcode,
                    hsnCode = hsnCode,
                    category = category,
                    purchasePrice = purchasePrice,
                    sellingPrice = sellingPrice,
                    wholesalePrice = wholesalePrice,
                    gstRatePercent = gstRatePercent,
                    unit = unit,
                    currentStock = currentStock,
                    minStockThreshold = minStockThreshold,
                    officeId = officeId,
                    allowNegativeStock = allowNegativeStock
                ).onSuccess { savedCode ->
                    _feedback.value = "Saved \"$name\" with barcode $savedCode."
                    onSavedBarcode(savedCode)
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Failed to save item."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun deleteBarcodeProduct(productId: String, productName: String) {
        val repo = barcodeRepo ?: return
        runOp("Removed $productName from barcode catalog.") {
            repo.deleteBusinessProduct(productId)
        }
    }

    fun recordEmployeeMaterialAction(
        product: BusinessProduct,
        action: EmployeeMaterialAction,
        qty: Double,
        staffUid: String,
        staffEmpId: String,
        staffName: String,
        siteNotes: String,
        onDone: () -> Unit = {}
    ) {
        val repo = barcodeRepo ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.recordEmployeeMaterialAction(
                    product = product,
                    action = action,
                    qty = qty,
                    staffUid = staffUid,
                    staffEmpId = staffEmpId,
                    staffName = staffName,
                    siteNotes = siteNotes
                ).onSuccess {
                    _feedback.value = "${action.label}: ${qty.toInt()} ${product.unit} of ${product.name} ($staffName)."
                    onDone()
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Material movement failed."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun saveOrFinalizeGstBill(
        docId: String?,
        docType: GstDocumentType,
        partyUid: String,
        partyName: String,
        partyPhone: String,
        partyGstin: String,
        partyAddress: String,
        placeOfSupply: String,
        isInterState: Boolean,
        items: List<GstLineItem>,
        paidAmount: Double,
        paymentMode: String,
        finalize: Boolean,
        deductStoreStock: Boolean,
        usedFromStaffUid: String = "",
        usedFromStaffEmpId: String = "",
        usedFromStaffName: String = "",
        linkedTicketId: String = "",
        notes: String = "",
        companyPrefix: String = "HEN",
        creatorName: String = "",
        officeId: String = "office_1",
        discountAmount: Double = 0.0,
        onSaved: (GstDocument) -> Unit = {}
    ) {
        val repo = barcodeRepo ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.saveOrFinalizeGstDocument(
                    docId = docId,
                    docType = docType,
                    partyUid = partyUid,
                    partyName = partyName,
                    partyPhone = partyPhone,
                    partyGstin = partyGstin,
                    partyAddress = partyAddress,
                    placeOfSupply = placeOfSupply,
                    isInterState = isInterState,
                    items = items,
                    paidAmount = paidAmount,
                    paymentMode = paymentMode,
                    finalize = finalize,
                    deductStoreStock = deductStoreStock,
                    usedFromStaffUid = usedFromStaffUid,
                    usedFromStaffEmpId = usedFromStaffEmpId,
                    usedFromStaffName = usedFromStaffName,
                    linkedTicketId = linkedTicketId,
                    notes = notes,
                    companyPrefix = companyPrefix,
                    creatorName = creatorName,
                    officeId = officeId,
                    discountAmount = discountAmount
                ).onSuccess { doc ->
                    _feedback.value = if (finalize) {
                        "Finalized ${doc.docNumber} (Total ₹${String.format(java.util.Locale.US, "%.2f", doc.grandTotal)})."
                    } else {
                        "Saved draft ${doc.docNumber}."
                    }
                    onSaved(doc)
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Failed to save bill."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun cancelGstBillAndReverseStock(
        doc: GstDocument,
        officeId: String = "office_1",
        reason: String,
        actorName: String,
        onDone: () -> Unit = {}
    ) {
        val repo = barcodeRepo ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.cancelGstDocumentAndReverseStock(
                    doc = doc,
                    officeId = officeId,
                    reason = reason,
                    actorName = actorName
                ).onSuccess {
                    _feedback.value = "Cancelled ${doc.docNumber} and reversed stock movement."
                    onDone()
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Failed to cancel bill."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun recordGstBillPayment(
        doc: GstDocument,
        additionalPaidAmount: Double,
        paymentMode: String,
        appendNote: String = ""
    ) {
        val repo = barcodeRepo ?: return
        runOp("Recorded payment on ${doc.docNumber}.") {
            repo.recordGstPayment(doc, additionalPaidAmount, paymentMode, appendNote)
        }
    }

    fun autoGenerateBroadbandBills(
        subscribers: List<RailwireSubscriber>,
        cycle: BroadbandBillingCycle,
        existingDocs: List<GstDocument>,
        officeId: String = "office_1",
        placeOfSupply: String = "Telangana",
        companyPrefix: String = "HEN",
        creatorName: String = "",
        onDone: (generatedCount: Int, skippedCount: Int) -> Unit = { _, _ -> }
    ) {
        val repo = barcodeRepo ?: run {
            _feedback.value = "Billing service unavailable."
            return
        }
        val eligible = subscribers.filter {
            it.connectionStatus != "TERMINATED" && it.connectionStatus != "SUSPENDED" && it.monthlyRental > 0.0
        }
        if (eligible.isEmpty()) {
            _feedback.value = "No active broadband subscribers with a monthly rental > ₹0."
            onDone(0, 0)
            return
        }
        val resolvedPlace = placeOfSupply.trim().let {
            if (it.isBlank() || it.equals("Delhi", ignoreCase = true)) "Telangana" else it
        }
        val periodKey = cycle.currentPeriodKey()
        val nextRenewalDate = cycle.computeNextRenewalDate()
        val activeDocs = existingDocs.filter { it.status != "CANCELLED" }

        viewModelScope.launch {
            _isBusy.value = true
            var generated = 0
            var skipped = 0
            var lastError: String? = null
            try {
                eligible.forEach { sub ->
                    val marker = "[BB_CYCLE:${sub.id}:${cycle.shortLabel}:$periodKey]"
                    val alreadyExists = activeDocs.any { it.notes.contains(marker) }
                    if (alreadyExists) {
                        skipped++
                        return@forEach
                    }
                    val item = GstBillingCalculator.computeLine(
                        productId = "",
                        sku = "BB-${cycle.shortLabel}",
                        name = "${sub.planName.ifBlank { "Broadband Plan" }} (${cycle.label})",
                        hsnSac = "998422",
                        qty = cycle.months.toDouble(),
                        unit = "Months",
                        rate = sub.monthlyRental,
                        discountPercent = 0.0,
                        gstRatePercent = sub.gstRatePercent,
                        isInterState = false,
                        taxEnabled = sub.gstRatePercent > 0.0,
                        barcode = sub.connectionId.ifBlank { sub.externalSubscriberId }
                    )
                    val note = "$marker Period: $periodKey | Renewal: $nextRenewalDate" +
                        if (sub.connectionId.isNotBlank()) " | Conn: ${sub.connectionId}" else ""
                    val resolvedOffice = sub.officeId.ifBlank { officeId }
                    val billRes = repo.saveOrFinalizeGstDocument(
                        docId = null,
                        docType = GstDocumentType.BROADBAND_MONTHLY,
                        partyUid = sub.internalCustomerId,
                        partyName = sub.customerName.trim().ifBlank { "Broadband Subscriber" },
                        partyPhone = sub.mobile,
                        partyGstin = "",
                        partyAddress = sub.address,
                        placeOfSupply = resolvedPlace,
                        isInterState = false,
                        items = listOf(item),
                        paidAmount = 0.0,
                        paymentMode = "UPI",
                        finalize = true,
                        deductStoreStock = false,
                        notes = note,
                        companyPrefix = companyPrefix,
                        creatorName = creatorName,
                        officeId = resolvedOffice,
                        discountAmount = 0.0
                    )
                    billRes.onSuccess {
                        generated++
                        ispRepo.saveRailwireSubscriber(
                            subscriberDocId = sub.id,
                            internalCustomerId = sub.internalCustomerId,
                            externalSubscriberId = sub.externalSubscriberId,
                            connectionId = sub.connectionId,
                            anpId = sub.anpId,
                            customerName = sub.customerName,
                            mobile = sub.mobile,
                            address = sub.address,
                            latitude = sub.latitude,
                            longitude = sub.longitude,
                            planName = sub.planName,
                            monthlyRental = sub.monthlyRental,
                            gstRatePercent = sub.gstRatePercent,
                            activationDate = sub.activationDate,
                            renewalDate = nextRenewalDate,
                            connectionStatus = sub.connectionStatus,
                            paymentStatus = "DUE",
                            assignedStaffUid = sub.assignedStaffUid,
                            officeId = resolvedOffice,
                            syncedSource = sub.syncedSource
                        )
                    }.onFailure { err ->
                        lastError = err.message
                    }
                }
                _feedback.value = when {
                    generated > 0 && skipped > 0 ->
                        "Generated $generated ${cycle.shortLabel} broadband bill(s), skipped $skipped duplicate(s)."
                    generated > 0 ->
                        "Generated $generated ${cycle.label} broadband bill(s) for Telangana circle."
                    skipped > 0 && lastError == null ->
                        "All $skipped subscriber(s) already have a ${cycle.shortLabel} bill for $periodKey."
                    else ->
                        lastError ?: "Could not generate broadband bills."
                }
                onDone(generated, skipped)
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun collectBroadbandPayment(
        doc: GstDocument,
        subscriber: RailwireSubscriber?,
        amount: Double,
        paymentMode: String,
        collectorProfile: UserProfile,
        note: String = "",
        onDone: () -> Unit = {}
    ) {
        val repo = barcodeRepo ?: return
        if (amount <= 0.0) {
            _feedback.value = "Enter a valid collection amount."
            return
        }
        val cleanAmt = amount.coerceAtMost(doc.balanceDue)
        val empLabel = collectorProfile.employeeId.ifBlank { collectorProfile.userRole.name }
        val cleanNote = note.trim()
        val collectorMarker = buildString {
            append("[COLLECTED_BY: ${collectorProfile.name} ($empLabel) ")
            append("₹${String.format(java.util.Locale.US, "%.2f", cleanAmt)} $paymentMode")
            if (cleanNote.isNotBlank()) append(" • $cleanNote")
            append("]")
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val payRes = repo.recordGstPayment(
                    doc = doc,
                    additionalPaidAmount = cleanAmt,
                    paymentMode = paymentMode,
                    appendNote = collectorMarker
                )
                payRes.onSuccess {
                    val txnNotes = "Bill ${doc.docNumber} collected by ${collectorProfile.name} ($empLabel)" +
                        if (cleanNote.isNotBlank()) " • $cleanNote" else ""
                    ispRepo.recordRailwireTransaction(
                        subscriberId = subscriber?.id.orEmpty(),
                        subscriberName = subscriber?.customerName?.ifBlank { doc.partyName } ?: doc.partyName,
                        externalTxnId = doc.docNumber,
                        txnType = "CUSTOMER_RECHARGE",
                        amountInr = cleanAmt,
                        commissionInr = 0.0,
                        paymentMode = paymentMode,
                        notes = txnNotes
                    )
                    if (subscriber != null && (doc.balanceDue - cleanAmt) <= 0.01) {
                        ispRepo.saveRailwireSubscriber(
                            subscriberDocId = subscriber.id,
                            internalCustomerId = subscriber.internalCustomerId,
                            externalSubscriberId = subscriber.externalSubscriberId,
                            connectionId = subscriber.connectionId,
                            anpId = subscriber.anpId,
                            customerName = subscriber.customerName,
                            mobile = subscriber.mobile,
                            address = subscriber.address,
                            latitude = subscriber.latitude,
                            longitude = subscriber.longitude,
                            planName = subscriber.planName,
                            monthlyRental = subscriber.monthlyRental,
                            gstRatePercent = subscriber.gstRatePercent,
                            activationDate = subscriber.activationDate,
                            renewalDate = subscriber.renewalDate,
                            connectionStatus = subscriber.connectionStatus,
                            paymentStatus = "PAID",
                            assignedStaffUid = subscriber.assignedStaffUid,
                            officeId = subscriber.officeId,
                            syncedSource = subscriber.syncedSource
                        )
                    }
                    _feedback.value = "Collected ₹${String.format(java.util.Locale.US, "%.2f", cleanAmt)} on ${doc.docNumber} by ${collectorProfile.name}."
                    onDone()
                }.onFailure { err ->
                    _feedback.value = err.message ?: "Payment collection failed."
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isBusy.value = false
            }
        }
    }
}

enum class BroadbandBillingCycle(val months: Int, val label: String, val shortLabel: String) {
    MONTHLY(1, "Monthly (1 Month)", "1M"),
    QUARTERLY(3, "3 Months (Quarterly)", "3M"),
    HALF_YEARLY(6, "6 Months (Half-Yearly)", "6M"),
    YEARLY(12, "12 Months (Yearly)", "12M");

    fun currentPeriodKey(): String {
        val cal = java.util.Calendar.getInstance()
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        return when (this) {
            MONTHLY -> String.format(java.util.Locale.US, "%04d-%02d", year, month)
            QUARTERLY -> String.format(java.util.Locale.US, "%04d-Q%d", year, ((month - 1) / 3) + 1)
            HALF_YEARLY -> String.format(java.util.Locale.US, "%04d-H%d", year, if (month <= 6) 1 else 2)
            YEARLY -> String.format(java.util.Locale.US, "%04d", year)
        }
    }

    fun computeNextRenewalDate(): String {
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.MONTH, months)
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return sdf.format(cal.time)
    }
}
