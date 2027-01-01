package com.example.ui.modules

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.camscanner.ui.CameraScannerScreen
import com.example.camscanner.ui.CameraScannerViewModel
import com.example.data.*
import com.example.ui.dashboard.BillingAndIspViewModel
import com.example.ui.dashboard.SmartOperationsViewModel
import com.example.ui.dashboard.StockViewModel

@Composable
fun SmartModuleRouter(
    module: AppModule,
    profile: UserProfile,
    users: List<UserProfile>,
    attendance: List<AttendanceRecord>,
    expenses: List<ExpenseRecord>,
    smartViewModel: SmartOperationsViewModel,
    billingIspViewModel: BillingAndIspViewModel,
    onOpenModule: (AppModule) -> Unit,
    onUpdateOwnWhatsAppPhone: (String) -> Unit,
    onFeedback: (String) -> Unit,
    onTrackEmployeeLocation: (String) -> Unit = {},
    prefillQrData: ScannedQrTicketData? = null,
    onClearPrefillQr: () -> Unit = {},
    onShowTicketOnMap: (CustomerServiceTicket) -> Unit = {},
    stockViewModel: StockViewModel? = null,
    onCloseModule: () -> Unit = {},
    initialBillingDocType: GstDocumentType? = null,
    onClearInitialBillingDocType: () -> Unit = {}
) {
    val context = LocalContext.current
    val remindersState by smartViewModel.remindersState.collectAsStateWithLifecycle()
    val dailyStatusState by smartViewModel.dailyStatusState.collectAsStateWithLifecycle()
    val notificationsState by smartViewModel.notificationsState.collectAsStateWithLifecycle()
    val serviceTicketsState by smartViewModel.serviceTicketsState.collectAsStateWithLifecycle()
    val aiCallLogsState by smartViewModel.aiCallLogsState.collectAsStateWithLifecycle()
    val techPerfState by smartViewModel.techPerformanceState.collectAsStateWithLifecycle()
    val adminAiMetrics by smartViewModel.adminAiDashboardMetrics.collectAsStateWithLifecycle()
    val aiAssistantState by smartViewModel.aiAssistantState.collectAsStateWithLifecycle()
    val offices by smartViewModel.officesState.collectAsStateWithLifecycle()
    val companyConfig by smartViewModel.companyConfigState.collectAsStateWithLifecycle()
    val salarySettingsState by smartViewModel.salarySettingsState.collectAsStateWithLifecycle()
    val salaryRecordsState by smartViewModel.salaryRecordsState.collectAsStateWithLifecycle()
    val paymentRequestsState by smartViewModel.paymentRequestsState.collectAsStateWithLifecycle()
    val auditLogsState by smartViewModel.auditLogsState.collectAsStateWithLifecycle()
    val lastCreatedTicketConfirmation by smartViewModel.lastCreatedTicketConfirmation.collectAsStateWithLifecycle()
    val isBusy by smartViewModel.isBusy.collectAsStateWithLifecycle()

    val rwSubscribersState by billingIspViewModel.railwireSubscribersState.collectAsStateWithLifecycle()
    val netDevicesState by billingIspViewModel.networkDevicesState.collectAsStateWithLifecycle()
    val netFaultsState by billingIspViewModel.networkFaultsState.collectAsStateWithLifecycle()
    val isBillingBusy by billingIspViewModel.isBusy.collectAsStateWithLifecycle()

    val reminders = (remindersState as? UiState.Success)?.data.orEmpty()
    val dailyStatuses = (dailyStatusState as? UiState.Success)?.data.orEmpty()
    val notifications = (notificationsState as? UiState.Success)?.data.orEmpty()
    val serviceTickets = (serviceTicketsState as? UiState.Success)?.data.orEmpty()
    val serviceTicketsError = (serviceTicketsState as? UiState.Error)?.message
    val aiCallLogs = (aiCallLogsState as? UiState.Success)?.data.orEmpty()
    val techPerf = (techPerfState as? UiState.Success)?.data.orEmpty()
    val salarySettings = (salarySettingsState as? UiState.Success)?.data.orEmpty()
    val salaryRecords = (salaryRecordsState as? UiState.Success)?.data.orEmpty()
    val paymentRequests = (paymentRequestsState as? UiState.Success)?.data.orEmpty()
    val auditLogs = (auditLogsState as? UiState.Success)?.data.orEmpty()

    val rwSubscribers = (rwSubscribersState as? UiState.Success)?.data.orEmpty()
    val netDevices = (netDevicesState as? UiState.Success)?.data.orEmpty()
    val netFaults = (netFaultsState as? UiState.Success)?.data.orEmpty()

    val waConfig by billingIspViewModel.waConfigState.collectAsStateWithLifecycle()
    val waOutboxState by billingIspViewModel.waOutboxState.collectAsStateWithLifecycle()
    val waApiHealth by billingIspViewModel.waApiHealthState.collectAsStateWithLifecycle()
    val lastRaisedWaTicket by billingIspViewModel.lastRaisedWhatsAppTicket.collectAsStateWithLifecycle()
    val superPhoneConfig by billingIspViewModel.superPhoneConfigState.collectAsStateWithLifecycle()
    val superPhoneCallsState by billingIspViewModel.superPhoneCallsState.collectAsStateWithLifecycle()
    val superPhoneCalls = (superPhoneCallsState as? UiState.Success)?.data.orEmpty()
    val staffCallLogsState by billingIspViewModel.staffCallLogsState.collectAsStateWithLifecycle()
    val staffCallLogs = (staffCallLogsState as? UiState.Success)?.data.orEmpty()

    val productsState by billingIspViewModel.businessProductsState.collectAsStateWithLifecycle()
    val stockMovementsState by billingIspViewModel.stockMovementsState.collectAsStateWithLifecycle()
    val gstDocsState by billingIspViewModel.gstDocumentsState.collectAsStateWithLifecycle()
    val pendingBillProduct by billingIspViewModel.pendingBillBarcodeProduct.collectAsStateWithLifecycle()

    val waOutbox = (waOutboxState as? UiState.Success)?.data.orEmpty()
    val businessProducts = (productsState as? UiState.Success)?.data.orEmpty()
    val stockMovements = (stockMovementsState as? UiState.Success)?.data.orEmpty()
    val gstDocuments = (gstDocsState as? UiState.Success)?.data.orEmpty()
    val liveStockProducts = stockViewModel?.products?.collectAsStateWithLifecycle()?.value.orEmpty()

    val activeStaff = users.filter { it.role == "STAFF" && it.active }
    val activeCustomers = users.filter { it.role == "CUSTOMER" && it.active }
    val hasActiveCheckIn = attendance.any { it.userId == profile.userId && it.status == "CHECKED_IN" }

    when (module) {
        AppModule.CAMERA_SCANNER -> {
            val app = context.applicationContext as Application
            val camVm: CameraScannerViewModel = viewModel(
                factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
            )
            CameraScannerScreen(
                viewModel = camVm,
                onExitModule = onCloseModule,
                onFeedback = onFeedback
            )
        }
        AppModule.REMOTE_SUPPORT -> {
            ChromeRemoteSupportScreen(
                profile = profile,
                whatsappSupportPhone = companyConfig.whatsappSupportPhone,
                onFeedback = onFeedback
            )
        }
        AppModule.STOCK_MANAGEMENT -> {
            if (stockViewModel != null) {
                StockManagementScreen(
                    stockViewModel = stockViewModel,
                    profile = profile,
                    onBack = onCloseModule
                )
            }
        }
        AppModule.BARCODE_MATERIALS -> BarcodeMaterialScreen(
            profile = profile,
            products = businessProducts,
            movements = stockMovements,
            staffUsers = activeStaff,
            companyConfig = companyConfig,
            isBusy = isBillingBusy || isBusy,
            onSaveProduct = billingIspViewModel::saveBarcodeProduct,
            onDeleteProduct = billingIspViewModel::deleteBarcodeProduct,
            onRecordEmployeeMaterial = billingIspViewModel::recordEmployeeMaterialAction,
            onAddToBill = { prod ->
                billingIspViewModel.queueProductForBill(prod)
                onOpenModule(AppModule.BARCODE_BILLING)
            },
            onOpenBilling = { onOpenModule(AppModule.BARCODE_BILLING) },
            onFeedback = onFeedback
        )
        AppModule.BARCODE_BILLING -> BarcodeBillingScreen(
            profile = profile,
            products = businessProducts,
            documents = gstDocuments,
            customerUsers = activeCustomers,
            staffUsers = activeStaff,
            companyConfig = companyConfig,
            pendingProduct = pendingBillProduct,
            onConsumePendingProduct = billingIspViewModel::clearPendingBillProduct,
            isBusy = isBillingBusy || isBusy,
            onSaveOrFinalizeBill = { docId, docType, partyUid, partyName, partyPhone, partyGstin,
                partyAddress, placeOfSupply, isInterState, items, paidAmount, paymentMode, finalize,
                deductStoreStock, usedFromStaffUid, usedFromStaffEmpId, usedFromStaffName,
                linkedTicketId, notes, companyPrefix, creatorName, onSaved ->
                billingIspViewModel.saveOrFinalizeGstBill(
                    docId, docType, partyUid, partyName, partyPhone, partyGstin,
                    partyAddress, placeOfSupply, isInterState, items, paidAmount, paymentMode, finalize,
                    deductStoreStock, usedFromStaffUid, usedFromStaffEmpId, usedFromStaffName,
                    linkedTicketId, notes, companyPrefix, creatorName, "office_1", 0.0, onSaved
                )
            },
            onSaveOrFinalizeBillAtOffice = billingIspViewModel::saveOrFinalizeGstBill,
            onRecordPayment = billingIspViewModel::recordGstBillPayment,
            onFeedback = onFeedback,
            stockProducts = liveStockProducts,
            onCancelAndReverseBill = { doc, officeId, reason ->
                billingIspViewModel.cancelGstBillAndReverseStock(
                    doc = doc,
                    officeId = officeId,
                    reason = reason,
                    actorName = profile.name
                )
            },
            broadbandSubscribers = rwSubscribers,
            onSaveBroadbandSubscriber = billingIspViewModel::saveRailwireSubscriber,
            onAutoGenerateBroadbandBills = { subs, cycle, docs, offId, place, prefix, creator ->
                billingIspViewModel.autoGenerateBroadbandBills(
                    subscribers = subs,
                    cycle = cycle,
                    existingDocs = docs,
                    officeId = offId,
                    placeOfSupply = place,
                    companyPrefix = prefix,
                    creatorName = creator
                )
            },
            onCollectBroadbandPayment = { doc, sub, amt, mode, collector, note ->
                billingIspViewModel.collectBroadbandPayment(
                    doc = doc,
                    subscriber = sub,
                    amount = amt,
                    paymentMode = mode,
                    collectorProfile = collector,
                    note = note
                )
            },
            initialDocType = initialBillingDocType,
            onConsumeInitialDocType = onClearInitialBillingDocType
        )
        AppModule.WHATSAPP_BUSINESS_TICKET -> WhatsAppBusinessTicketScreen(
            profile = profile,
            companyName = companyConfig.companyName,
            whatsappSupportPhone = companyConfig.whatsappSupportPhone,
            waConfig = waConfig,
            serviceTickets = serviceTickets,
            staffMembers = activeStaff,
            outboxJobs = waOutbox,
            apiHealth = waApiHealth,
            lastCreatedTicket = lastRaisedWaTicket,
            isBusy = isBillingBusy || isBusy,
            onRaiseTicketByWhatsAppBusiness = { cName, cPhone, cId, addr, cat, desc, bizPhone, lat, lng, p1, p2, launchAfter ->
                billingIspViewModel.raiseServiceTicketByWhatsAppBusiness(
                    customerName = cName,
                    customerPhone = cPhone,
                    customerId = cId,
                    address = addr,
                    category = cat,
                    description = desc,
                    businessSupportPhone = bizPhone,
                    latitude = lat,
                    longitude = lng,
                    photoUri1 = p1,
                    photoUri2 = p2,
                    staffList = activeStaff,
                    onCreated = { created ->
                        if (launchAfter && created.whatsappBusinessUrl.isNotBlank()) {
                            launchWhatsAppUrl(context, created.whatsappBusinessUrl, onFeedback)
                        }
                    }
                )
            },
            onClearLastCreatedTicket = billingIspViewModel::clearLastRaisedWhatsAppTicket,
            onClaimTicket = smartViewModel::claimAvailableTicket,
            onBroadcastTicketToStaff = billingIspViewModel::broadcastTicketToStaffWhatsApp,
            onRetryOutboxJob = billingIspViewModel::retryWhatsAppOutboxJob,
            onSaveBusinessNumber = billingIspViewModel::loginWhatsAppBusinessByPhone,
            onSaveBusinessApiConfig = billingIspViewModel::saveWhatsAppConfig,
            onCheckApiHealth = billingIspViewModel::checkWhatsAppApiHealth,
            onSendBusinessApiMessage = billingIspViewModel::sendWhatsAppBusinessApiMessage,
            onOpenServiceDesk = { onOpenModule(AppModule.SERVICE_DESK) },
            onFeedback = onFeedback
        )
        AppModule.SUPER_PHONE_API -> SuperPhoneApiScreen(
            profile = profile,
            config = superPhoneConfig,
            callLogs = superPhoneCalls,
            isBusy = isBillingBusy || isBusy,
            onSaveConfig = billingIspViewModel::saveSuperPhoneConfig,
            onDispatchCall = billingIspViewModel::dispatchSuperPhoneCall,
            onFeedback = onFeedback,
            sharedStaffCallLogs = staffCallLogs,
            adminWhatsAppPhone = companyConfig.whatsappSupportPhone.ifBlank { "917897898257" },
            onShareStaffCallLog = billingIspViewModel::shareStaffCallLogToAdmin,
            onMarkStaffCallLogReviewed = billingIspViewModel::markStaffCallLogReviewed,
            onDeleteStaffCallLog = billingIspViewModel::deleteStaffCallLog
        )
        AppModule.LOCAL_NETWORK -> LocalNetworkIspScreen(
            devices = netDevices,
            faults = netFaults,
            subscribers = rwSubscribers,
            isBusy = isBillingBusy,
            onSaveDevice = billingIspViewModel::saveNetworkDevice,
            onReportFault = billingIspViewModel::reportNetworkFault,
            onUpdateFaultStatus = billingIspViewModel::updateNetworkFaultStatus,
            onFeedback = onFeedback,
            broadbandBillingContent = {
                BroadbandBillingPanel(
                    profile = profile,
                    subscribers = rwSubscribers,
                    documents = gstDocuments,
                    staffUsers = activeStaff,
                    companyConfig = companyConfig,
                    isBusy = isBillingBusy || isBusy,
                    onSaveSubscriber = billingIspViewModel::saveRailwireSubscriber,
                    onAutoGenerateBills = { subs, cycle, docs, offId, place, prefix, creator ->
                        billingIspViewModel.autoGenerateBroadbandBills(
                            subscribers = subs,
                            cycle = cycle,
                            existingDocs = docs,
                            officeId = offId,
                            placeOfSupply = place,
                            companyPrefix = prefix,
                            creatorName = creator
                        )
                    },
                    onCollectPayment = { doc, sub, amt, mode, collector, note ->
                        billingIspViewModel.collectBroadbandPayment(
                            doc = doc,
                            subscriber = sub,
                            amount = amt,
                            paymentMode = mode,
                            collectorProfile = collector,
                            note = note
                        )
                    },
                    onFeedback = onFeedback
                )
            }
        )
        AppModule.REMINDERS -> EmployeeRemindersScreen(
            profile = profile,
            reminders = reminders,
            dailyStatuses = dailyStatuses,
            isBusy = isBusy,
            onToggleReminder = { type, enabled -> smartViewModel.toggleReminder(context, type, enabled) },
            onTriggerPreview = { type -> smartViewModel.triggerReminderPreview(context, type) },
            onSnoozeWakeUp = { smartViewModel.snoozeWakeUp(context) },
            onDismissWakeUp = smartViewModel::dismissWakeUp,
            onSubmitOfficeCall = smartViewModel::submitOfficeCallResponse,
            onStartLunch = smartViewModel::startLunch,
            onEndLunch = smartViewModel::endLunch,
            onMarkHomeArrival = smartViewModel::markHomeArrival,
            onOpenAttendance = { onOpenModule(AppModule.ATTENDANCE) }
        )
        AppModule.SERVICE_DESK -> CustomerServiceDeskScreen(
            profile = profile,
            serviceTickets = serviceTickets,
            serviceTicketsError = serviceTicketsError,
            staffMembers = activeStaff,
            companyName = companyConfig.companyName,
            hasActiveCheckIn = hasActiveCheckIn,
            aiState = aiAssistantState,
            isBusy = isBusy || isBillingBusy,
            onCreateTicket = { cName, cId, cMob, addr, cat, desc, p1, p2, lt, lg, pref, consent, prio ->
                smartViewModel.createCustomerServiceTicket(
                    cName, cId, cMob, addr, cat, desc, p1, p2, lt, lg, pref, consent, prio
                )
            },
            onCreateTicketWithSchedule = { cName, cId, cMob, addr, cat, desc, p1, p2, lt, lg, pref, consent, prio, prefSlot, assignedTech, startUtc, endUtc ->
                smartViewModel.createCustomerServiceTicket(
                    customerName = cName,
                    customerId = cId,
                    customerMobile = cMob,
                    address = addr,
                    category = cat,
                    description = desc,
                    photoUri1 = p1,
                    photoUri2 = p2,
                    latitude = lt,
                    longitude = lg,
                    preferredAppointmentTime = pref,
                    aiCallConsent = consent,
                    priority = prio,
                    preferredSlot = prefSlot,
                    assignedTechnician = assignedTech,
                    scheduledStartUtc = startUtc,
                    scheduledEndUtc = endUtc
                )
            },
            onCreateTicketWithScheduleAndWarranty = { cName, cId, cMob, addr, cat, desc, p1, p2, lt, lg, pref, consent, prio, prefSlot, assignedTech, startUtc, endUtc, freeApplied, freeNum, freeRem, installDateIso ->
                smartViewModel.createCustomerServiceTicket(
                    customerName = cName,
                    customerId = cId,
                    customerMobile = cMob,
                    address = addr,
                    category = cat,
                    description = desc,
                    photoUri1 = p1,
                    photoUri2 = p2,
                    latitude = lt,
                    longitude = lg,
                    preferredAppointmentTime = pref,
                    aiCallConsent = consent,
                    priority = prio,
                    preferredSlot = prefSlot,
                    assignedTechnician = assignedTech,
                    scheduledStartUtc = startUtc,
                    scheduledEndUtc = endUtc,
                    freeServiceApplied = freeApplied,
                    freeServiceNumber = freeNum,
                    freeServicesRemainingAfter = freeRem,
                    installationDateIso = installDateIso
                )
            },
            lastCreatedTicketConfirmation = lastCreatedTicketConfirmation,
            onDismissCreatedTicketConfirmation = smartViewModel::dismissCreatedTicketConfirmation,
            onAssignTicket = smartViewModel::assignServiceTicket,
            onAssignTicketWithSchedule = { ticket, staff, etaLabel, startUtc, endUtc, prefSlot, reason ->
                smartViewModel.assignServiceTicket(ticket, staff, etaLabel, startUtc, endUtc, prefSlot, reason)
            },
            onTechCheckIn = smartViewModel::checkInOnServiceTicket,
            onClaimTicket = smartViewModel::claimAvailableTicket,
            onNotifyArrival = smartViewModel::notifyTechnicianArrival,
            onStartWorkWithBeforePhotos = smartViewModel::startTicketWorkWithBeforePhotos,
            onUploadDailyWork = smartViewModel::uploadDailyServiceWork,
            onCompleteTicket = smartViewModel::completeServiceTicket,
            onCompleteTicketWithMaterials = smartViewModel::completeServiceTicketWithMaterials,
            onAdminReviewCompletion = smartViewModel::adminReviewTicketCompletion,
            onAdminQuickResolve = smartViewModel::adminQuickResolveTicket,
            onAdminToggleSharePdf = smartViewModel::adminToggleShareTicketPdf,
            onAdminReopenTicket = smartViewModel::adminReopenTicketForEditing,
            onAdminEditTicketWork = smartViewModel::adminUpdateTicketWorkChanges,
            onAdminDeleteTicket = smartViewModel::adminDeleteServiceTicket,
            onStartOpeningVoicePrompt = smartViewModel::startOpeningVoicePrompt,
            onEvaluateVoice = smartViewModel::runAiVoiceEvaluation,
            onDirectDtmf = smartViewModel::logDirectDtmfAiCall,
            onSubmitSatisfaction = smartViewModel::submitSatisfactionRating,
            onStopVoice = smartViewModel::stopSpeaking,
            onTrackEmployeeLocation = onTrackEmployeeLocation,
            onFeedback = onFeedback,
            whatsappSupportPhone = companyConfig.whatsappSupportPhone,
            prefillQrData = prefillQrData,
            onClearPrefillQr = onClearPrefillQr,
            businessProducts = businessProducts,
            linkedInvoices = gstDocuments,
            companyConfig = companyConfig,
            onGenerateTicketInvoice = { docType, ticket, items, paidAmt, payMode, finalize, deductStock, billNotes, discountAmt, onSaved ->
                val resolvedPartyName = ticket.customerName.trim().ifBlank { "Customer" }.let {
                    if (it.length < 2) "Customer" else it
                }
                billingIspViewModel.saveOrFinalizeGstBill(
                    docId = null,
                    docType = docType,
                    partyUid = ticket.customerUid,
                    partyName = resolvedPartyName,
                    partyPhone = ticket.customerMobile,
                    partyGstin = "",
                    partyAddress = ticket.address,
                    placeOfSupply = companyConfig.businessState.trim().let { if (it.isBlank() || it.equals("Delhi", true)) "Telangana" else it },
                    isInterState = false,
                    items = items,
                    paidAmount = paidAmt,
                    paymentMode = payMode,
                    finalize = finalize,
                    deductStoreStock = deductStock,
                    usedFromStaffUid = profile.userId,
                    usedFromStaffEmpId = profile.employeeId,
                    usedFromStaffName = profile.name,
                    linkedTicketId = ticket.id,
                    notes = billNotes,
                    companyPrefix = companyConfig.invoicePrefix,
                    creatorName = profile.name,
                    officeId = "office_1",
                    discountAmount = discountAmt,
                    onSaved = onSaved
                )
            },
            onSaveDailySiteMaterialLog = smartViewModel::saveDailySiteMaterialLog,
            onRecordInvoicePayment = billingIspViewModel::recordGstBillPayment,
            onShowTicketOnMap = onShowTicketOnMap,
            waConfig = waConfig,
            onReplyTicket = { ticket, message, sendViaWhatsAppApi, sessionBearerToken ->
                val cleanMsg = message.trim()
                val roleLabel = if (profile.userRole == UserRole.ACCOUNTS) "Accounts" else "Admin"
                val targetPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                smartViewModel.replyToServiceTicket(
                    ticket = ticket,
                    message = cleanMsg,
                    viaWhatsAppApi = sendViaWhatsAppApi && targetPhone.isNotBlank(),
                    onSaved = {
                        if (sendViaWhatsAppApi && targetPhone.isNotBlank()) {
                            billingIspViewModel.sendWhatsAppBusinessApiMessage(
                                recipientPhone = targetPhone,
                                recipientName = ticket.customerName,
                                useTemplate = false,
                                templateName = "",
                                templateLanguage = waConfig.defaultLanguage.ifBlank { "en" },
                                messageBody = "$roleLabel Reply [${ticket.ticketNumber}]: $cleanMsg",
                                phoneNumberId = waConfig.phoneNumberId,
                                graphVersion = waConfig.graphVersion.ifBlank { "v22.0" },
                                sessionBearerToken = sessionBearerToken
                            )
                        }
                    }
                )
            },
            superPhoneConfig = superPhoneConfig,
            onSuperPhoneCall = { ticket, message ->
                val targetPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                billingIspViewModel.dispatchSuperPhoneCall(
                    customerName = ticket.customerName,
                    customerPhone = targetPhone,
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    callType = "CLICK_TO_CALL",
                    messageSummary = message
                )
            }
        )
        AppModule.AI_DASHBOARD -> AdminTicketAiDashboardScreen(
            metrics = adminAiMetrics,
            tickets = serviceTickets,
            aiCallLogs = aiCallLogs,
            techPerformance = techPerf,
            notifications = notifications,
            onMarkNotificationRead = smartViewModel::markNotificationRead
        )
        AppModule.SALARY_PAYROLL -> SalaryPayrollScreen(
            profile = profile,
            staffMembers = activeStaff,
            attendance = attendance,
            salarySettings = salarySettings,
            salaryRecords = salaryRecords,
            paymentRequests = paymentRequests,
            currencySymbol = companyConfig.currencySymbol,
            isBusy = isBusy,
            onSaveSalarySetting = smartViewModel::saveSalarySetting,
            onCalculateMonthlySalary = smartViewModel::generateMonthlySalaryRecord,
            onSubmitSalaryRequest = smartViewModel::submitSalaryPaymentRequest,
            onReviewSalaryRequest = smartViewModel::reviewSalaryPaymentRequest,
            onAdminMarkAttendanceForDate = smartViewModel::adminSetAttendanceForDate,
            onRecordAdvancePayment = smartViewModel::recordStaffAdvancePayment,
            onFeedback = onFeedback
        )
        AppModule.COMPANY_OFFICES -> OfficeGeofenceSettingsScreen(
            companyConfig = companyConfig,
            offices = offices,
            auditLogs = auditLogs,
            isBusy = isBusy,
            onSaveCompanyConfig = { cName, o1, o2, cur, lang, tax, gst, st, bm, bt, bk, inv, sig, upi, anp ->
                smartViewModel.saveCompanyConfig(
                    companyName = cName,
                    office1Address = o1,
                    office2Address = o2,
                    currencyCode = cur,
                    appLanguage = lang,
                    defaultTaxRatePercent = tax,
                    businessGstin = gst,
                    businessState = st,
                    billingMode = bm,
                    businessType = bt,
                    bankDetails = bk,
                    invoicePrefix = inv,
                    authorizedSignatory = sig,
                    upiId = upi,
                    anpId = anp
                )
            },
            onSaveOfficeConfig = smartViewModel::saveOfficeConfig,
            onFeedback = onFeedback
        )
        AppModule.AMC_SUPPORT_PORTAL -> AmcSupportPortalScreen(
            profile = profile,
            onFeedback = onFeedback
        )
        AppModule.MOU_PROFORMA -> MouProformaScreen(
            profile = profile,
            companyName = companyConfig.companyName,
            onFeedback = onFeedback
        )
        else -> Unit
    }
}
