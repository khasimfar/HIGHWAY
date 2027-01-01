package com.example.ui.modules

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.theme.*
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun openCustomerLocationNavigation(
    context: Context,
    latitude: Double,
    longitude: Double,
    customerLabel: String,
    onError: (String) -> Unit
) {
    if (latitude == 0.0 && longitude == 0.0) {
        onError("Customer GPS coordinates are missing for this ticket.")
        return
    }
    val navUri = Uri.parse("google.navigation:q=$latitude,$longitude")
    val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val geoIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude(${Uri.encode(customerLabel)})")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val webIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$latitude,$longitude")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(navIntent)
    } catch (_: Exception) {
        try {
            context.startActivity(geoIntent)
        } catch (_: Exception) {
            try {
                context.startActivity(webIntent)
            } catch (_: Exception) {
                onError("No Maps or Browser app found to open GPS navigation.")
            }
        }
    }
}

private data class TicketPaymentDueInfo(
    val totalBilled: Double = 0.0,
    val totalPaid: Double = 0.0,
    val totalDue: Double = 0.0,
    val dueDocs: List<GstDocument> = emptyList()
) {
    val hasDue: Boolean get() = totalDue > 0.01 && dueDocs.isNotEmpty()
}

private fun computeTicketPaymentDue(
    ticketId: String,
    invoices: List<GstDocument>
): TicketPaymentDueInfo {
    val billable = invoices.filter {
        it.linkedTicketId == ticketId &&
            it.docType != GstDocumentType.ESTIMATE_QUOTATION.name &&
            it.status != "CANCELLED"
    }
    if (billable.isEmpty()) return TicketPaymentDueInfo()
    return TicketPaymentDueInfo(
        totalBilled = billable.sumOf { it.grandTotal.coerceAtLeast(0.0) },
        totalPaid = billable.sumOf { it.paidAmount.coerceAtLeast(0.0) },
        totalDue = billable.sumOf { it.balanceDue.coerceAtLeast(0.0) },
        dueDocs = billable.filter { it.balanceDue > 0.01 }
    )
}

@Composable
fun CustomerServiceDeskScreen(
    profile: UserProfile,
    serviceTickets: List<CustomerServiceTicket>,
    staffMembers: List<UserProfile>,
    companyName: String = "HIGHWAY EYE NETWORK",
    hasActiveCheckIn: Boolean = true,
    aiState: UiState<AiVoiceDecision>,
    serviceTicketsError: String? = null,
    isBusy: Boolean,
    onCreateTicket: (
        customerName: String,
        customerId: String,
        customerMobile: String,
        address: String,
        category: String,
        description: String,
        photoUri1: String,
        photoUri2: String,
        lat: Double,
        lng: Double,
        preferredAppointmentTime: String,
        aiCallConsent: Boolean,
        priority: String
    ) -> Unit,
    onAssignTicket: (CustomerServiceTicket, UserProfile, String) -> Unit,
    onClaimTicket: (CustomerServiceTicket) -> Unit = {},
    onNotifyArrival: (CustomerServiceTicket) -> Unit,
    onStartWorkWithBeforePhotos: (CustomerServiceTicket, String, String) -> Unit = { _, _, _ -> },
    onUploadDailyWork: (CustomerServiceTicket, String, String, List<String>) -> Unit = { _, _, _, _ -> },
    onCompleteTicket: (CustomerServiceTicket, String, List<String>, String, String) -> Unit,
    onAdminReviewCompletion: (CustomerServiceTicket, Boolean, Boolean, String) -> Unit = { _, _, _, _ -> },
    onAdminQuickResolve: (CustomerServiceTicket, String) -> Unit = { _, _ -> },
    onAdminToggleSharePdf: (CustomerServiceTicket, Boolean) -> Unit = { _, _ -> },
    onAdminReopenTicket: (CustomerServiceTicket, String) -> Unit = { _, _ -> },
    onAdminEditTicketWork: (CustomerServiceTicket, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onAdminDeleteTicket: (CustomerServiceTicket) -> Unit = {},
    onStartOpeningVoicePrompt: (CustomerServiceTicket, String) -> String,
    onEvaluateVoice: (CustomerServiceTicket, String, String, Int) -> Unit,
    onDirectDtmf: (CustomerServiceTicket, String, String, String, Boolean, Boolean, String) -> Unit,
    onSubmitSatisfaction: (CustomerServiceTicket, SatisfactionOption, String) -> Unit,
    onStopVoice: () -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    onTrackEmployeeLocation: (String) -> Unit = {},
    whatsappSupportPhone: String = "",
    prefillQrData: ScannedQrTicketData? = null,
    onClearPrefillQr: () -> Unit = {},
    lastCreatedTicketConfirmation: com.example.ui.dashboard.CreatedTicketConfirmation? = null,
    onDismissCreatedTicketConfirmation: () -> Unit = {},
    onCompleteTicketWithMaterials: ((CustomerServiceTicket, String, List<String>, String, String, String) -> Unit)? = null,
    businessProducts: List<BusinessProduct> = emptyList(),
    linkedInvoices: List<GstDocument> = emptyList(),
    companyConfig: CompanyConfig = CompanyConfig(),
    onGenerateTicketInvoice: (
        docType: GstDocumentType,
        ticket: CustomerServiceTicket,
        items: List<GstLineItem>,
        paidAmount: Double,
        paymentMode: String,
        finalize: Boolean,
        deductStoreStock: Boolean,
        notes: String,
        discountAmount: Double,
        onSaved: (GstDocument) -> Unit
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onSaveDailySiteMaterialLog: (CustomerServiceTicket, DailySiteMaterialEntry) -> Unit = { _, _ -> },
    onRecordInvoicePayment: (doc: GstDocument, additionalPaid: Double, mode: String) -> Unit = { _, _, _ -> },
    onShowTicketOnMap: (CustomerServiceTicket) -> Unit = {},
    onCreateTicketWithSchedule: ((
        customerName: String,
        customerId: String,
        customerMobile: String,
        address: String,
        category: String,
        description: String,
        photoUri1: String,
        photoUri2: String,
        lat: Double,
        lng: Double,
        preferredAppointmentTime: String,
        aiCallConsent: Boolean,
        priority: String,
        preferredSlot: String,
        assignedTechnician: UserProfile?,
        scheduledStartUtc: String,
        scheduledEndUtc: String
    ) -> Unit)? = null,
    onAssignTicketWithSchedule: ((
        CustomerServiceTicket,
        UserProfile,
        String,
        String,
        String,
        String,
        String
    ) -> Unit)? = null,
    onTechCheckIn: (CustomerServiceTicket) -> Unit = {},
    onCreateTicketWithScheduleAndWarranty: ((
        customerName: String,
        customerId: String,
        customerMobile: String,
        address: String,
        category: String,
        description: String,
        photoUri1: String,
        photoUri2: String,
        lat: Double,
        lng: Double,
        preferredAppointmentTime: String,
        aiCallConsent: Boolean,
        priority: String,
        preferredSlot: String,
        assignedTechnician: UserProfile?,
        scheduledStartUtc: String,
        scheduledEndUtc: String,
        freeServiceApplied: Boolean,
        freeServiceNumber: Int,
        freeServicesRemainingAfter: Int,
        installationDateIso: String
    ) -> Unit)? = null,
    waConfig: com.example.data.WhatsAppConfig = com.example.data.WhatsAppConfig(),
    onReplyTicket: ((
        ticket: CustomerServiceTicket,
        message: String,
        sendViaWhatsAppApi: Boolean,
        sessionBearerToken: String
    ) -> Unit)? = null,
    superPhoneConfig: com.example.data.SuperPhoneConfig = com.example.data.SuperPhoneConfig(),
    onSuperPhoneCall: ((ticket: CustomerServiceTicket, message: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val role = profile.userRole
    var showCreate by remember { mutableStateOf(false) }

    var customerName by remember { mutableStateOf(if (role == UserRole.CUSTOMER) profile.name else "") }
    var customerId by remember { mutableStateOf(if (role == UserRole.CUSTOMER) profile.employeeId else "") }
    var customerMobile by remember { mutableStateOf(if (role == UserRole.CUSTOMER) profile.phone else "") }
    var address by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(CustomerServiceCategory.INTERNET_NOT_WORKING) }
    var categoryDropdownOpen by remember { mutableStateOf(false) }
    var manualNewInstallChecked by remember { mutableStateOf(false) }
    var manualInstallDateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var description by remember { mutableStateOf("") }
    var photoUri1 by remember { mutableStateOf("") }
    var photoUri2 by remember { mutableStateOf("") }
    var captureComplaintPhotoSlot by remember { mutableStateOf<Int?>(null) }
    var lat by remember { mutableDoubleStateOf(0.0) }
    var lng by remember { mutableDoubleStateOf(0.0) }
    var gpsCaptured by remember { mutableStateOf(false) }
    val initialSlotTriple = remember { TicketScheduling.defaultIstTodayPlusWindow(0) }
    var slotDateCal by remember { mutableStateOf(initialSlotTriple.first) }
    var slotWindowLabel by remember { mutableStateOf(TicketScheduling.VISIT_WINDOWS.first().label) }
    var preferredSlotText by remember {
        mutableStateOf(
            TicketScheduling.buildPreferredSlotLabel(
                initialSlotTriple.first.get(java.util.Calendar.YEAR),
                initialSlotTriple.first.get(java.util.Calendar.MONTH),
                initialSlotTriple.first.get(java.util.Calendar.DAY_OF_MONTH),
                TicketScheduling.VISIT_WINDOWS.first().label
            )
        )
    }
    var scheduledStartUtc by remember { mutableStateOf(initialSlotTriple.second) }
    var scheduledEndUtc by remember { mutableStateOf(initialSlotTriple.third) }
    var createAssignedTech by remember { mutableStateOf<UserProfile?>(null) }
    var createTechDropdownOpen by remember { mutableStateOf(false) }
    var preferredTime by remember {
        mutableStateOf(TicketScheduling.formatScheduledWindowIst(initialSlotTriple.second, initialSlotTriple.third))
    }
    var selectedPriority by remember { mutableStateOf(TicketPriority.MEDIUM) }
    var aiConsent by remember { mutableStateOf(true) }
    var detailHistoryTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var replyTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var selectedTicketBucket by remember { mutableStateOf(TicketBucket.ALL) }
    var showPaymentDueOnly by remember { mutableStateOf(false) }
    val currencySymbol = remember(companyConfig.currencySymbol) {
        companyConfig.currencySymbol.ifBlank { "₹" }
    }
    val baseSortedTickets = remember(serviceTickets, role) {
        if (role == UserRole.STAFF) TicketScheduling.sortTicketsByVisitTime(serviceTickets)
        else serviceTickets
    }
    val paymentDueByTicketId = remember(baseSortedTickets, linkedInvoices) {
        baseSortedTickets.associate { it.id to computeTicketPaymentDue(it.id, linkedInvoices) }
    }
    val paymentDueTicketCount = remember(paymentDueByTicketId) {
        paymentDueByTicketId.values.count { it.hasDue }
    }
    val closedWithDueCount = remember(baseSortedTickets, paymentDueByTicketId) {
        baseSortedTickets.count {
            serviceTicketBucket(it.status, it.assignedStaffUid) == TicketBucket.CLOSED &&
                paymentDueByTicketId[it.id]?.hasDue == true
        }
    }
    val newTicketCount = remember(baseSortedTickets) {
        baseSortedTickets.count { serviceTicketBucket(it.status, it.assignedStaffUid) == TicketBucket.NEW }
    }
    val pendingTicketCount = remember(baseSortedTickets) {
        baseSortedTickets.count { serviceTicketBucket(it.status, it.assignedStaffUid) == TicketBucket.PENDING }
    }
    val closedTicketCount = remember(baseSortedTickets) {
        baseSortedTickets.count { serviceTicketBucket(it.status, it.assignedStaffUid) == TicketBucket.CLOSED }
    }
    val displayedTickets = remember(baseSortedTickets, selectedTicketBucket, showPaymentDueOnly, paymentDueByTicketId) {
        val grouped = groupSortByBucket(baseSortedTickets) {
            serviceTicketBucket(it.status, it.assignedStaffUid)
        }
        val bucketFiltered = if (selectedTicketBucket == TicketBucket.ALL) {
            grouped.map { it.first }
        } else {
            grouped.filter { it.second == selectedTicketBucket }.map { it.first }
        }
        if (showPaymentDueOnly) {
            bucketFiltered.filter { paymentDueByTicketId[it.id]?.hasDue == true }
        } else {
            bucketFiltered
        }
    }
    val firstTicketIdByBucket = remember(displayedTickets) {
        val map = mutableMapOf<String, Pair<TicketBucket, Int>>()
        val seen = mutableSetOf<TicketBucket>()
        val counts = mapOf(
            TicketBucket.NEW to newTicketCount,
            TicketBucket.PENDING to pendingTicketCount,
            TicketBucket.CLOSED to closedTicketCount
        )
        displayedTickets.forEach { t ->
            val b = serviceTicketBucket(t.status, t.assignedStaffUid)
            if (seen.add(b)) map[t.id] = b to (counts[b] ?: 0)
        }
        map
    }

    val closedServiceStatuses = remember { setOf("CLOSED", "COMPLETED", "RESOLVED") }
    val existingOpenTicketForForm = remember(serviceTickets, customerId, customerMobile, role, profile.userId, profile.employeeId) {
        val cleanId = customerId.trim().uppercase(Locale.US)
        val cleanMobileDigits = customerMobile.filter { it.isDigit() }.takeLast(10)
        val ownEmpId = profile.employeeId.trim().uppercase(Locale.US)
        val canMatchId = cleanId.isNotBlank() && !(
            role != UserRole.CUSTOMER && (cleanId == ownEmpId || cleanId == "ONSITE-$ownEmpId")
            )
        serviceTickets.firstOrNull { t ->
            if (t.status.trim().uppercase(Locale.US) in closedServiceStatuses) return@firstOrNull false
            val matchesUid = role == UserRole.CUSTOMER && (
                t.customerUid == profile.userId || t.createdBy == profile.userId
                )
            val matchesId = canMatchId && t.customerId.trim().equals(cleanId, ignoreCase = true)
            val tMobileDigits = t.customerMobile.filter { it.isDigit() }.takeLast(10)
            val matchesMobile = cleanMobileDigits.length == 10 && tMobileDigits == cleanMobileDigits
            matchesUid || matchesId || matchesMobile
        }
    }

    var activeAiDialog by remember { mutableStateOf<Pair<CustomerServiceTicket, String>?>(null) }
    var startingTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var dailyWorkTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var completingTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var adminReviewTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var sharePdfOnApprove by remember { mutableStateOf(true) }
    var reworkNote by remember { mutableStateOf("") }
    var assignTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var exportTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var viewingPdfTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var quickResolveTarget by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var quickResolveNote by remember { mutableStateOf("") }
    var reopenTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var reopenReasonText by remember { mutableStateOf("") }
    var editWorkTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var editWorkDescription by remember { mutableStateOf("") }
    var editWorkDailyNotes by remember { mutableStateOf("") }
    var editWorkCompletionNotes by remember { mutableStateOf("") }
    var editWorkResolutionRemarks by remember { mutableStateOf("") }
    var deleteTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var showWhatsAppQrDialog by remember { mutableStateOf(false) }
    var showQrScannerDialog by remember { mutableStateOf(false) }
    var scannedQrResult by remember { mutableStateOf<ScannedQrTicketData?>(null) }
    var statusQrDialogTicketNumber by remember { mutableStateOf<String?>(null) }
    var invoiceTargetTicket by remember { mutableStateOf<Triple<CustomerServiceTicket, List<GstLineItem>, String>?>(null) }
    var invoiceInitialDocType by remember { mutableStateOf(GstDocumentType.INSTALLATION_INVOICE) }
    var materialLogTargetTicket by remember { mutableStateOf<CustomerServiceTicket?>(null) }
    var activeInvoiceQrDoc by remember { mutableStateOf<GstDocument?>(null) }
    var pendingAdminWhatsAppText by remember { mutableStateOf<String?>(null) }

    fun applyQrPrefill(data: ScannedQrTicketData) {
        if (data.customerName.isNotBlank()) customerName = data.customerName
        if (data.customerId.isNotBlank()) customerId = data.customerId
        if (data.customerMobile.isNotBlank()) customerMobile = data.customerMobile
        if (data.address.isNotBlank()) address = data.address
        selectedCategory = data.category
        if (data.complaintText.isNotBlank()) description = data.complaintText
        showCreate = true
    }

    LaunchedEffect(prefillQrData) {
        if (prefillQrData != null) {
            applyQrPrefill(prefillQrData)
            onClearPrefillQr()
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val ticket = exportTargetTicket
        if (uri != null && ticket != null) {
            ServiceCompletionPdfExporter.writeServiceCompletionPdf(context, uri, ticket, companyName)
                .onSuccess { onFeedback("Service completion PDF saved for ${ticket.ticketNumber}.") }
                .onFailure { onFeedback(it.message ?: "PDF export failed.") }
        }
        exportTargetTicket = null
    }

    pendingAdminWhatsAppText?.let { waBody ->
        AlertDialog(
            onDismissRequest = { pendingAdminWhatsAppText = null },
            title = { Text("Send Ticket to Admin WhatsApp") },
            text = {
                Text(
                    "Ticket submitted and push notifications sent to all Admin & Staff. Tap below to send this ticket to Admin WhatsApp Business (7897898257).",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val waIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://wa.me/917897898257?text=${Uri.encode(waBody)}")
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(waIntent) }
                            .onFailure { onFeedback("WhatsApp is not installed on this device.") }
                        pendingAdminWhatsAppText = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("send_ticket_admin_whatsapp_button")
                ) {
                    Text("Send to 7897898257")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingAdminWhatsAppText = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Done")
                }
            }
        )
    }

    assignTargetTicket?.let { targetTicket ->
        AssignTechnicianArrivalDialog(
            ticket = targetTicket,
            staffMembers = staffMembers,
            allTickets = serviceTickets,
            onDismiss = { assignTargetTicket = null },
            onConfirm = { staff, reachingDateTime ->
                onAssignTicket(targetTicket, staff, reachingDateTime)
                assignTargetTicket = null
            },
            onConfirmWithSchedule = if (onAssignTicketWithSchedule != null) {
                { staff, etaLabel, startUtc, endUtc, prefSlot, reason ->
                    onAssignTicketWithSchedule(targetTicket, staff, etaLabel, startUtc, endUtc, prefSlot, reason)
                    assignTargetTicket = null
                }
            } else null
        )
    }

    detailHistoryTargetTicket?.let { targetTicket ->
        TicketDetailHistoryDialog(
            ticket = targetTicket,
            onDismiss = { detailHistoryTargetTicket = null }
        )
    }

    replyTargetTicket?.let { targetTicket ->
        TicketReplyDialog(
            ticket = targetTicket,
            senderRole = role,
            waConfig = waConfig,
            isBusy = isBusy,
            onFeedback = onFeedback,
            onDismiss = { replyTargetTicket = null },
            onSend = { message, sendViaWhatsAppApi, sessionBearerToken ->
                onReplyTicket?.invoke(targetTicket, message, sendViaWhatsAppApi, sessionBearerToken)
                replyTargetTicket = null
            }
        )
    }

    viewingPdfTicket?.let { targetTicket ->
        CustomerServicePdfPreviewDialog(
            ticket = targetTicket,
            companyName = companyName,
            onSavePdf = {
                exportTargetTicket = targetTicket
                pdfLauncher.launch("${targetTicket.ticketNumber}_Closure_Report.pdf")
            },
            onOpenExternalPdf = {
                ServiceCompletionPdfExporter.openTicketPdfExternally(context, targetTicket, companyName)
                    .onFailure { onFeedback(it.message ?: "No PDF viewer app available.") }
            },
            onSharePdf = {
                ServiceCompletionPdfExporter.shareTicketPdfToCustomer(
                    context = context,
                    ticket = targetTicket,
                    companyName = companyName,
                    preferWhatsApp = true
                ).onFailure { onFeedback(it.message ?: "Unable to share PDF.") }
            },
            onDismiss = { viewingPdfTicket = null }
        )
    }

    if (showWhatsAppQrDialog) {
        WhatsAppTicketQrDialog(
            profile = profile,
            companyName = companyName,
            defaultSupportPhone = whatsappSupportPhone,
            onDismiss = { showWhatsAppQrDialog = false },
            onProceedToInAppTicket = { prefill ->
                showWhatsAppQrDialog = false
                applyQrPrefill(prefill)
            },
            onOpenScanner = {
                showWhatsAppQrDialog = false
                showQrScannerDialog = true
            },
            onFeedback = onFeedback
        )
    }

    if (showQrScannerDialog) {
        CameraXQrScannerDialog(
            title = "Scan Web / WhatsApp / Ticket QR",
            subtitle = "Point camera at a Customer Web Ticket QR, Status Check QR, WhatsApp QR, or Router/ONT QR.",
            onDismiss = { showQrScannerDialog = false },
            onScanned = { raw ->
                showQrScannerDialog = false
                val domainRoute = DomainAppLinkRouter.resolveRouteFromRawQr(raw)
                if (domainRoute == "CUSTOMER_QR_PORTAL") {
                    onFeedback("Opening Customer Web Ticket / Status Portal...")
                    DomainAppLinkRouter.openUrlInBrowser(context, raw)
                } else {
                    scannedQrResult = parseScannedTicketQr(raw)
                }
            }
        )
    }

    statusQrDialogTicketNumber?.let { targetTicketNo ->
        CustomerWebAndStatusQrDialog(
            ticketNumber = targetTicketNo,
            onDismiss = { statusQrDialogTicketNumber = null },
            onFeedback = onFeedback
        )
    }

    scannedQrResult?.let { scanned ->
        ScannedQrTicketResultDialog(
            scanned = scanned,
            defaultSupportPhone = whatsappSupportPhone,
            companyName = companyName,
            profile = profile,
            onDismiss = { scannedQrResult = null },
            onScanAgain = {
                scannedQrResult = null
                showQrScannerDialog = true
            },
            onRaiseTicketInApp = { prefill ->
                scannedQrResult = null
                applyQrPrefill(prefill)
            },
            onFeedback = onFeedback
        )
    }

    captureComplaintPhotoSlot?.let { slot ->
        CameraXPhotoCaptureDialog(
            title = if (slot == 1) "Site Visit & Maintenance Photo (1/2)" else "Camera Problem Photo (2/2)",
            subtitle = if (slot == 1) {
                "Mandatory: Capture 1 live camera photo of the site / maintenance area."
            } else {
                "Mandatory: Capture 1 live camera photo of the camera problem."
            },
            filePrefix = if (slot == 1) "site_visit_p1" else "camera_problem_p2",
            onDismiss = { captureComplaintPhotoSlot = null },
            onCaptured = { path ->
                if (slot == 1) photoUri1 = path else photoUri2 = path
                captureComplaintPhotoSlot = null
            }
        )
    }

    activeAiDialog?.let { (ticket, stage) ->
        AiVoiceCallDialog(
            ticket = ticket,
            stage = stage,
            aiState = aiState,
            onStartOpeningPrompt = { onStartOpeningVoicePrompt(ticket, stage) },
            onEvaluateUtterance = { utt, retry -> onEvaluateVoice(ticket, stage, utt, retry) },
            onDirectDtmf = { d, out, opt, cb, sum -> onDirectDtmf(ticket, stage, d, out, opt, cb, sum) },
            onSatisfactionSubmit = { opt, com -> onSubmitSatisfaction(ticket, opt, com) },
            onStopVoice = onStopVoice,
            onDismiss = { activeAiDialog = null }
        )
    }

    startingTicket?.let { ticket ->
        BeforeWorkPhotoDialog(
            ticket = ticket,
            isBusy = isBusy,
            onDismiss = { startingTicket = null },
            onStartWork = { b1, b2 ->
                onStartWorkWithBeforePhotos(ticket, b1, b2)
                startingTicket = null
            }
        )
    }

    dailyWorkTicket?.let { ticket ->
        DailyWorkProgressDialog(
            ticket = ticket,
            isBusy = isBusy,
            onDismiss = { dailyWorkTicket = null },
            onSubmit = { workStatus, dailyNote, photos, sendWaAfter ->
                onUploadDailyWork(ticket, workStatus, dailyNote, photos)
                if (sendWaAfter) {
                    val previewTicket = ticket.copy(
                        status = workStatus,
                        dailyWorkPhotoUris = ticket.dailyWorkPhotoUris + photos,
                        dailyWorkNotes = dailyNote
                    )
                    val targetPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                    launchWhatsAppShareText(
                        context = context,
                        phone = targetPhone,
                        message = buildWhatsAppTicketStatusUpdateMessage(companyName, previewTicket),
                        onError = onFeedback
                    )
                }
                dailyWorkTicket = null
            },
            onFeedback = onFeedback
        )
    }

    completingTicket?.let { ticket ->
        TicketCompletionDialog(
            ticket = ticket,
            businessProducts = businessProducts,
            companyConfig = companyConfig,
            isBusy = isBusy,
            onDismiss = { completingTicket = null },
            onSubmit = { notes, photoList, sig, sigPhotoUri, materialsSummary, materialItems, openInvoiceAfter ->
                if (onCompleteTicketWithMaterials != null) {
                    onCompleteTicketWithMaterials(ticket, notes, photoList, sig, sigPhotoUri, materialsSummary)
                } else {
                    val combinedNotes = if (materialsSummary.isBlank()) {
                        notes
                    } else {
                        "$notes | Materials: $materialsSummary"
                    }
                    onCompleteTicket(ticket, combinedNotes, photoList, sig, sigPhotoUri)
                }
                completingTicket = null
                if (openInvoiceAfter) {
                    invoiceTargetTicket = Triple(ticket, materialItems, notes)
                }
            },
            onFeedback = onFeedback
        )
    }

    materialLogTargetTicket?.let { ticket ->
        DailySiteMaterialDialog(
            ticket = ticket,
            products = businessProducts,
            isBusy = isBusy,
            onDismiss = { materialLogTargetTicket = null },
            onSave = { entry -> onSaveDailySiteMaterialLog(ticket, entry) },
            onFeedback = onFeedback
        )
    }

    invoiceTargetTicket?.let { (ticket, prefillItems, prefillDoneWork) ->
        TicketInvoiceGeneratorDialog(
            ticket = ticket,
            profile = profile,
            products = businessProducts,
            companyConfig = companyConfig,
            isBusy = isBusy,
            initialItems = prefillItems,
            initialDoneWork = prefillDoneWork,
            initialDocType = invoiceInitialDocType,
            onDismiss = { invoiceTargetTicket = null },
            onGenerateInvoice = onGenerateTicketInvoice,
            onFeedback = onFeedback
        )
    }

    activeInvoiceQrDoc?.let { targetDoc ->
        UpiInvoiceQrDialog(
            doc = targetDoc,
            companyConfig = companyConfig,
            canRecordPayment = role == UserRole.ADMIN || role == UserRole.STAFF,
            isBusy = isBusy,
            onMarkPaid = { amt, mode -> onRecordInvoicePayment(targetDoc, amt, mode) },
            onDismiss = { activeInvoiceQrDoc = null },
            onFeedback = onFeedback
        )
    }

    adminReviewTicket?.let { ticket ->
        val reviewDueInfo = paymentDueByTicketId[ticket.id] ?: TicketPaymentDueInfo()
        AlertDialog(
            onDismissRequest = { adminReviewTicket = null },
            title = { Text("Admin Verification (${ticket.ticketNumber})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Technician: ${ticket.assignedStaffName}")
                    Text("Work Notes: ${ticket.completionNotes.ifBlank { "-" }}")
                    if (reviewDueInfo.hasDue) {
                        Surface(
                            color = StatusRedContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, StatusRed),
                            modifier = Modifier.fillMaxWidth().testTag("admin_review_payment_due_note")
                        ) {
                            Text(
                                text = "Work will close now. Payment Due ($currencySymbol${String.format(Locale.US, "%.2f", reviewDueInfo.totalDue)}) will stay visible on this closed ticket until collected.",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = StatusRed,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sharePdfOnApprove, onCheckedChange = { sharePdfOnApprove = it })
                        Text("Share final PDF (Before/After photos + Signature) with Customer (${ticket.customerName})")
                    }
                    OutlinedTextField(
                        value = reworkNote,
                        onValueChange = { reworkNote = it },
                        label = { Text("Rework note (if rejecting)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                    Button(
                        onClick = {
                            onAdminReviewCompletion(ticket, true, true, "")
                            val closedPreview = ticket.copy(
                                status = "CLOSED",
                                adminApprovalStatus = "APPROVED",
                                pdfSharedWithCustomer = true
                            )
                            ServiceCompletionPdfExporter.shareTicketPdfToCustomer(
                                context = context,
                                ticket = closedPreview,
                                companyName = companyName,
                                preferWhatsApp = true
                            ).onFailure { onFeedback(it.message ?: "Unable to share Closure PDF.") }
                            adminReviewTicket = null
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("admin_approve_share_whatsapp_pdf_button")
                    ) { Text("Close & Share PDF (WA)") }
                    Button(
                        onClick = {
                            onAdminReviewCompletion(ticket, true, sharePdfOnApprove, "")
                            adminReviewTicket = null
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("Approve & Close") }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onAdminReviewCompletion(ticket, false, false, reworkNote)
                        reworkNote = ""
                        adminReviewTicket = null
                    },
                    enabled = !isBusy
                ) { Text("Request Rework") }
            }
        )
    }

    quickResolveTarget?.let { target ->
        val resolveDueInfo = paymentDueByTicketId[target.id] ?: TicketPaymentDueInfo()
        AlertDialog(
            onDismissRequest = { quickResolveTarget = null },
            title = { Text("Close Ticket (${target.customerName.ifBlank { target.ticketNumber }})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mark '${target.category}' issue as RESOLVED?")
                    if (resolveDueInfo.hasDue) {
                        Surface(
                            color = StatusRedContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, StatusRed),
                            modifier = Modifier.fillMaxWidth().testTag("quick_resolve_payment_due_note")
                        ) {
                            Text(
                                text = "Work will close now. Payment Due ($currencySymbol${String.format(Locale.US, "%.2f", resolveDueInfo.totalDue)}) will stay visible on this closed ticket until collected.",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = StatusRed,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = quickResolveNote,
                        onValueChange = { quickResolveNote = it },
                        label = { Text("Resolution note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("quick_resolve_note_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdminQuickResolve(target, quickResolveNote.ifBlank { "Resolved via Admin Live Desk" })
                        quickResolveNote = ""
                        quickResolveTarget = null
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("confirm_quick_resolve_ticket_button")
                ) {
                    Text("Resolve")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { quickResolveTarget = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    reopenTargetTicket?.let { target ->
        AlertDialog(
            onDismissRequest = { reopenTargetTicket = null },
            title = { Text("Reopen Ticket (${target.ticketNumber})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reopen '${target.category}' for editing work changes? This unlocks editing and resets approval status to PENDING.")
                    OutlinedTextField(
                        value = reopenReasonText,
                        onValueChange = { reopenReasonText = it },
                        label = { Text("Reason for reopening (optional)") },
                        modifier = Modifier.fillMaxWidth().testTag("reopen_ticket_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdminReopenTicket(target, reopenReasonText.trim().ifBlank { "Reopened by Admin for editing work changes" })
                        reopenReasonText = ""
                        reopenTargetTicket = null
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Saffron),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("confirm_reopen_ticket_button")
                ) {
                    Text("Reopen")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { reopenTargetTicket = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    editWorkTargetTicket?.let { target ->
        AlertDialog(
            onDismissRequest = { editWorkTargetTicket = null },
            title = { Text("Edit Work Changes (${target.ticketNumber})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editWorkDescription,
                        onValueChange = { editWorkDescription = it },
                        label = { Text("Issue / Work Description") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("edit_work_description_input")
                    )
                    OutlinedTextField(
                        value = editWorkDailyNotes,
                        onValueChange = { editWorkDailyNotes = it },
                        label = { Text("Daily Work Notes") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("edit_work_daily_notes_input")
                    )
                    OutlinedTextField(
                        value = editWorkCompletionNotes,
                        onValueChange = { editWorkCompletionNotes = it },
                        label = { Text("Completion Notes") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("edit_work_completion_notes_input")
                    )
                    OutlinedTextField(
                        value = editWorkResolutionRemarks,
                        onValueChange = { editWorkResolutionRemarks = it },
                        label = { Text("Resolution Remarks") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("edit_work_resolution_remarks_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdminEditTicketWork(
                            target,
                            editWorkDescription,
                            editWorkDailyNotes,
                            editWorkCompletionNotes,
                            editWorkResolutionRemarks
                        )
                        editWorkTargetTicket = null
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("confirm_edit_work_button")
                ) {
                    Text("Save Changes")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editWorkTargetTicket = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteTargetTicket?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTargetTicket = null },
            title = { Text("Delete Ticket (${target.ticketNumber})?") },
            text = {
                Text("Permanently delete '${target.category}' for ${target.customerName.ifBlank { "Customer" }}? This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdminDeleteTicket(target)
                        deleteTargetTicket = null
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("confirm_delete_ticket_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteTargetTicket = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Service Tickets & AI Calls", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "CameraX live photos • Transactional Self-Pickup • Admin Closure & PDF Gate",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (role == UserRole.CUSTOMER || role == UserRole.ADMIN || role == UserRole.STAFF) {
                        Button(
                            onClick = { showCreate = !showCreate },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("toggle_new_service_ticket_button")
                        ) {
                            Icon(Icons.Default.AddTask, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    showCreate -> "Close"
                                    role == UserRole.STAFF -> "Raise On-Site Ticket"
                                    else -> "New Complaint"
                                }
                            )
                        }
                    }
                }
                if (role == UserRole.CUSTOMER || role == UserRole.ADMIN || role == UserRole.STAFF) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { showWhatsAppQrDialog = true },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("service_desk_whatsapp_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("WA Business QR")
                        }
                        FilledTonalButton(
                            onClick = { showQrScannerDialog = true },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("service_desk_scan_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan QR Ticket")
                        }
                    }
                    OutlinedButton(
                        onClick = { statusQrDialogTicketNumber = "" },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("service_desk_web_status_qr_button")
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Customer Web Ticket & Status Check QR")
                    }
                    if (role == UserRole.ADMIN) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    invoiceInitialDocType = GstDocumentType.ESTIMATE_QUOTATION
                                    invoiceTargetTicket = Triple(
                                        CustomerServiceTicket(id = "", ticketNumber = "EST", category = "Estimation"),
                                        emptyList(),
                                        ""
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_direct_generate_estimation_btn")
                            ) {
                                Icon(Icons.Default.Description, contentDescription = "Generate estimation", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Generate Estimation", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = {
                                    invoiceInitialDocType = GstDocumentType.GST_TAX_INVOICE
                                    invoiceTargetTicket = Triple(
                                        CustomerServiceTicket(id = "", ticketNumber = "INV", category = "Invoice"),
                                        emptyList(),
                                        ""
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_direct_generate_invoice_btn")
                            ) {
                                Icon(Icons.Default.ReceiptLong, contentDescription = "Generate invoice", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Generate Invoice", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (role == UserRole.CUSTOMER && serviceTickets.any { it.latestReplyMessage.isNotBlank() }) {
            item(key = "customer_reply_marquee_banner") {
                CustomerRepliesScrollingBanner(
                    tickets = serviceTickets,
                    onOpenTicket = { detailHistoryTargetTicket = it }
                )
            }
        }

        if (lastCreatedTicketConfirmation != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag("created_ticket_confirmation_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Ticket Registered: ${lastCreatedTicketConfirmation.ticketNumber}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndianGreen
                            )
                            IconButton(
                                onClick = onDismissCreatedTicketConfirmation,
                                modifier = Modifier.size(32.dp).testTag("dismiss_created_ticket_confirmation_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss ticket confirmation")
                            }
                        }
                        Text(
                            "Category: ${lastCreatedTicketConfirmation.category}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        lastCreatedTicketConfirmation.chargeEstimate?.let { est ->
                            ServiceChargePolicyCard(
                                estimate = est,
                                compact = false,
                                prominentBigDisplay = true,
                                tagPrefix = "created_ticket_charge"
                            )
                        }
                        Text(
                            "Admin and field engineers have been notified for dispatch.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { statusQrDialogTicketNumber = lastCreatedTicketConfirmation.ticketNumber },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("created_ticket_status_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ticket Status Check QR (${lastCreatedTicketConfirmation.ticketNumber})")
                        }
                    }
                }
            }
        }

        if (role == UserRole.STAFF && !hasActiveCheckIn) {
            item {
                Surface(color = SaffronContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Check in at Office 1, Office 2, or Customer Site first before starting field work.",
                        style = MaterialTheme.typography.labelMedium,
                        color = OnSaffronContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (showCreate && (role == UserRole.CUSTOMER || role == UserRole.ADMIN || role == UserRole.STAFF)) {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (role == UserRole.STAFF) "Raise On-Site Service Ticket" else "Raise Customer Service Ticket",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        existingOpenTicketForForm?.let { openTkt ->
                            Surface(
                                color = StatusRed.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("open_ticket_limit_warning")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = StatusRed,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "1 ID can raise only 1 open ticket at a time. Ticket ${openTkt.ticketNumber} (${openTkt.status}) is still open — close it before raising a new ticket.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusRed,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("service_ticket_customer_name_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customerId,
                                onValueChange = { customerId = it },
                                label = { Text("Customer ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("service_ticket_customer_id_input")
                            )
                            OutlinedTextField(
                                value = customerMobile,
                                onValueChange = { customerMobile = it },
                                label = { Text("Mobile Number") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("service_ticket_customer_mobile_input")
                            )
                        }
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Installation / Site Address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("service_ticket_address_input")
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SaffronContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.5.dp, Saffron),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("highlighted_service_options_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Highlighted Service Options (Tap to Select)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CustomerServiceCategory.HIGHLIGHTED_CATEGORIES.chunked(2).forEach { rowCats ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowCats.forEach { cat ->
                                                val isSelected = selectedCategory == cat
                                                FilterChip(
                                                    selected = isSelected,
                                                    onClick = { selectedCategory = cat },
                                                    label = {
                                                        Text(
                                                            cat.label,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = Saffron,
                                                        selectedLabelColor = NavyBlue
                                                    ),
                                                    border = FilterChipDefaults.filterChipBorder(
                                                        enabled = true,
                                                        selected = isSelected,
                                                        borderColor = Saffron,
                                                        selectedBorderColor = NavyBlue
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("highlighted_category_${cat.name}")
                                                )
                                            }
                                            if (rowCats.size == 1) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Box {
                            OutlinedButton(
                                onClick = { categoryDropdownOpen = true },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Category: ${selectedCategory.label}")
                            }
                            DropdownMenu(expanded = categoryDropdownOpen, onDismissRequest = { categoryDropdownOpen = false }) {
                                CustomerServiceCategory.entries.forEach { cat ->
                                    DropdownMenuItem(
                                        text = { Text(cat.label) },
                                        onClick = {
                                            selectedCategory = cat
                                            categoryDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        val autoWarranty = remember(serviceTickets, profile.userId, customerId, customerMobile) {
                            com.example.data.ServiceChargePolicy.evaluateNewInstallationWarranty(
                                existingTickets = serviceTickets,
                                customerUid = if (role == UserRole.CUSTOMER) profile.userId else "",
                                customerId = customerId,
                                customerMobile = customerMobile
                            )
                        }
                        val activeWarranty = remember(autoWarranty, manualNewInstallChecked, manualInstallDateMs, serviceTickets, profile.userId, customerId, customerMobile) {
                            if (manualNewInstallChecked) {
                                com.example.data.ServiceChargePolicy.evaluateNewInstallationWarranty(
                                    existingTickets = serviceTickets,
                                    customerUid = if (role == UserRole.CUSTOMER) profile.userId else "",
                                    customerId = customerId,
                                    customerMobile = customerMobile,
                                    explicitInstallationDateMs = manualInstallDateMs
                                )
                            } else {
                                autoWarranty
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Checkbox(
                                        checked = manualNewInstallChecked || autoWarranty.isNewInstallationCustomer,
                                        enabled = !autoWarranty.isNewInstallationCustomer,
                                        onCheckedChange = { manualNewInstallChecked = it },
                                        modifier = Modifier.testTag("new_install_warranty_checkbox")
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "New Installation Customer (5 Free Services / 1 Yr)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyBlue
                                        )
                                        Text(
                                            text = if (autoWarranty.isNewInstallationCustomer) {
                                                "Auto-detected • Installed: ${autoWarranty.installationDateIso} • Fuel charges applicable"
                                            } else {
                                                "Tick if installed within last 1 year (Fuel charges still apply)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (manualNewInstallChecked && !autoWarranty.isNewInstallationCustomer) {
                                    OutlinedButton(
                                        onClick = {
                                            val cal = java.util.Calendar.getInstance(com.example.data.TicketScheduling.IST_ZONE).apply {
                                                timeInMillis = manualInstallDateMs
                                            }
                                            android.app.DatePickerDialog(
                                                context,
                                                { _, y, m, d ->
                                                    val picked = java.util.Calendar.getInstance(com.example.data.TicketScheduling.IST_ZONE).apply {
                                                        set(java.util.Calendar.YEAR, y)
                                                        set(java.util.Calendar.MONTH, m)
                                                        set(java.util.Calendar.DAY_OF_MONTH, d)
                                                        set(java.util.Calendar.HOUR_OF_DAY, 0)
                                                        set(java.util.Calendar.MINUTE, 0)
                                                        set(java.util.Calendar.SECOND, 0)
                                                        set(java.util.Calendar.MILLISECOND, 0)
                                                    }
                                                    manualInstallDateMs = picked.timeInMillis
                                                },
                                                cal.get(java.util.Calendar.YEAR),
                                                cal.get(java.util.Calendar.MONTH),
                                                cal.get(java.util.Calendar.DAY_OF_MONTH)
                                            ).show()
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("new_install_date_picker_button")
                                    ) {
                                        Text("Installation Date: ${com.example.data.ServiceChargePolicy.formatDisplayDate(manualInstallDateMs)}")
                                    }
                                }
                            }
                        }

                        val draftChargeEstimate = remember(selectedCategory, lat, lng, activeWarranty) {
                            com.example.data.ServiceChargePolicy.estimateForTicket(
                                category = selectedCategory.label,
                                latitude = lat,
                                longitude = lng,
                                warranty = activeWarranty
                            )
                        }
                        ServiceChargePolicyCard(
                            estimate = draftChargeEstimate,
                            compact = false,
                            prominentBigDisplay = true,
                            tagPrefix = "create_ticket_charge"
                        )

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Problem Description") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth().testTag("service_ticket_description_input")
                        )
                        PreferredVisitSlotSelector(
                            selectedDateCal = slotDateCal,
                            selectedWindowLabel = slotWindowLabel,
                            onSlotChanged = { updatedCal, winLabel, prefLabel, startUtc, endUtc ->
                                slotDateCal = updatedCal
                                slotWindowLabel = winLabel
                                preferredSlotText = prefLabel
                                scheduledStartUtc = startUtc
                                scheduledEndUtc = endUtc
                                preferredTime = TicketScheduling.formatScheduledWindowIst(startUtc, endUtc)
                            }
                        )

                        if (role == UserRole.ADMIN && staffMembers.isNotEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { createTechDropdownOpen = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("create_ticket_assign_tech_dropdown")
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = createAssignedTech?.let { "Assigned Technician: ${it.name} (${it.employeeId})" }
                                            ?: "Assigned Technician: Unassigned (Open Pool)",
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                                DropdownMenu(
                                    expanded = createTechDropdownOpen,
                                    onDismissRequest = { createTechDropdownOpen = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Unassigned (Open Pool)") },
                                        onClick = {
                                            createAssignedTech = null
                                            createTechDropdownOpen = false
                                        }
                                    )
                                    staffMembers.forEach { tech ->
                                        DropdownMenuItem(
                                            text = { Text("${tech.name} (${tech.employeeId})") },
                                            onClick = {
                                                createAssignedTech = tech
                                                createTechDropdownOpen = false
                                            }
                                        )
                                    }
                                }
                            }

                            ScheduledVisitWindowPicker(
                                scheduledStartUtc = scheduledStartUtc,
                                scheduledEndUtc = scheduledEndUtc,
                                onWindowChanged = { newStart, newEnd ->
                                    scheduledStartUtc = newStart
                                    scheduledEndUtc = newEnd
                                    preferredTime = TicketScheduling.formatScheduledWindowIst(newStart, newEnd)
                                }
                            )

                            val createConflicts = remember(serviceTickets, createAssignedTech?.userId, scheduledStartUtc, scheduledEndUtc) {
                                val techId = createAssignedTech?.userId.orEmpty()
                                if (techId.isBlank()) emptyList()
                                else TicketScheduling.findSchedulingConflicts(
                                    tickets = serviceTickets,
                                    technicianId = techId,
                                    candidateStartUtc = scheduledStartUtc,
                                    candidateEndUtc = scheduledEndUtc
                                )
                            }
                            SchedulingConflictWarningBanner(
                                conflicts = createConflicts,
                                technicianName = createAssignedTech?.name.orEmpty()
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Priority *",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = NavyBlue
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TicketPriority.entries.forEach { prio ->
                                    val isSelected = selectedPriority == prio
                                    val selectedBg = when (prio) {
                                        TicketPriority.URGENT -> StatusRed
                                        TicketPriority.HIGH -> Saffron
                                        TicketPriority.MEDIUM -> NavyBlue
                                        TicketPriority.LOW -> IndianGreen
                                    }
                                    val selectedFg = when (prio) {
                                        TicketPriority.HIGH -> NavyBlue
                                        else -> IndianWhite
                                    }
                                    val borderStrokeColor = if (prio == TicketPriority.URGENT) StatusRed else OutlineLight
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { selectedPriority = prio },
                                        leadingIcon = if (prio == TicketPriority.URGENT) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.PriorityHigh,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                    tint = if (isSelected) selectedFg else StatusRed
                                                )
                                            }
                                        } else null,
                                        label = {
                                            Text(
                                                text = prio.label,
                                                fontWeight = if (isSelected || prio == TicketPriority.URGENT) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = selectedBg,
                                            selectedLabelColor = selectedFg,
                                            containerColor = if (prio == TicketPriority.URGENT) StatusRedContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                                            labelColor = if (prio == TicketPriority.URGENT) StatusRed else MaterialTheme.colorScheme.onSurface
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = borderStrokeColor,
                                            selectedBorderColor = selectedBg
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("service_ticket_priority_${prio.value}")
                                    )
                                }
                            }
                        }

                        val photosRequired = selectedCategory.requiresPhotos
                        Text(
                            if (photosRequired) {
                                "Mandatory: Live GPS + Site Visit/Maintenance (1 photo) + Camera Problem (1 photo)."
                            } else {
                                "Mandatory: Live GPS only. Photos are optional for ${selectedCategory.label}."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (photosRequired) NavyBlue else IndianGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { captureComplaintPhotoSlot = 1 },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("complaint_camera_button")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = "Site visit and maintenance photo", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    when {
                                        photoUri1.isNotBlank() -> "Site / Maint. ✓"
                                        photosRequired -> "Site / Maint. *"
                                        else -> "Site / Maint. (Opt)"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { captureComplaintPhotoSlot = 2 },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("complaint_camera_button_2")
                            ) {
                                Icon(Icons.Default.Videocam, contentDescription = "Camera problem photo", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    when {
                                        photoUri2.isNotBlank() -> "Cam Problem ✓"
                                        photosRequired -> "Cam Problem *"
                                        else -> "Cam Problem (Opt)"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LocationCaptureButton(
                                label = if (gpsCaptured) "GPS Captured ✓" else "Capture GPS *",
                                onCaptured = { nLat, nLng, lbl ->
                                    lat = nLat
                                    lng = nLng
                                    gpsCaptured = (nLat != 0.0 || nLng != 0.0)
                                    if (address.isBlank()) address = lbl
                                },
                                onMessage = onFeedback,
                                modifier = Modifier.weight(1f).testTag("complaint_gps_button")
                            )
                            Text(
                                text = if (gpsCaptured) "${"%.4f".format(lat)}, ${"%.4f".format(lng)}" else "GPS Required *",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (gpsCaptured) IndianGreen else StatusRed
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = aiConsent, onCheckedChange = { aiConsent = it })
                            Text(
                                "I consent to $companyName automated AI confirmation & satisfaction calls (opt-out anytime via keypad 9).",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        val missingHints = buildList {
                            if (address.trim().length < 2) add("Address")
                            if (description.trim().length < 3) add("Description (3+ chars)")
                            if (selectedCategory.requiresPhotos) {
                                if (photoUri1.isBlank()) add("Site/Maint. Photo")
                                if (photoUri2.isBlank()) add("Camera Problem Photo")
                            }
                            if (!gpsCaptured || (lat == 0.0 && lng == 0.0)) add("Live GPS")
                        }
                        if (missingHints.isNotEmpty()) {
                            Text(
                                text = "Required to generate ticket: ${missingHints.joinToString(" • ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusRed,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Button(
                            onClick = {
                                when {
                                    existingOpenTicketForForm != null ->
                                        onFeedback("1 ID can raise only 1 open ticket. Close ${existingOpenTicketForForm.ticketNumber} (${existingOpenTicketForForm.status}) first.")
                                    address.trim().length < 2 ->
                                        onFeedback("Enter the service address (at least 2 characters).")
                                    description.trim().length < 3 ->
                                        onFeedback("Enter a problem description (at least 3 characters).")
                                    selectedCategory.requiresPhotos && photoUri1.isBlank() ->
                                        onFeedback("Capture 1 Site Visit & Maintenance photo before raising the ticket.")
                                    selectedCategory.requiresPhotos && photoUri2.isBlank() ->
                                        onFeedback("Capture 1 Camera Problem photo before raising the ticket.")
                                    !gpsCaptured || (lat == 0.0 && lng == 0.0) ->
                                        onFeedback("Tap 'Capture GPS *' to lock live location before raising the ticket.")
                                    !TicketScheduling.isValidWindow(scheduledStartUtc, scheduledEndUtc) ->
                                        onFeedback("Scheduled visit End Time must be after Start Time.")
                                    else -> {
                                        val finalCustomerName = customerName.ifBlank { profile.name }.ifBlank { "Walk-in Customer" }
                                        val finalCustomerId = customerId.ifBlank {
                                            if (role == UserRole.STAFF) "ONSITE-${profile.employeeId}" else profile.employeeId
                                        }
                                        val submittedWarranty = if (manualNewInstallChecked) {
                                            com.example.data.ServiceChargePolicy.evaluateNewInstallationWarranty(
                                                existingTickets = serviceTickets,
                                                customerUid = if (role == UserRole.CUSTOMER) profile.userId else "",
                                                customerId = finalCustomerId,
                                                customerMobile = customerMobile,
                                                explicitInstallationDateMs = manualInstallDateMs
                                            )
                                        } else {
                                            com.example.data.ServiceChargePolicy.evaluateNewInstallationWarranty(
                                                existingTickets = serviceTickets,
                                                customerUid = if (role == UserRole.CUSTOMER) profile.userId else "",
                                                customerId = finalCustomerId,
                                                customerMobile = customerMobile
                                            )
                                        }
                                        val submittedCharge = com.example.data.ServiceChargePolicy.estimateForTicket(
                                            category = selectedCategory.label,
                                            latitude = lat,
                                            longitude = lng,
                                            warranty = submittedWarranty
                                        )
                                        val finalEta = TicketScheduling.formatScheduledWindowIst(scheduledStartUtc, scheduledEndUtc, preferredTime)
                                        if (onCreateTicketWithScheduleAndWarranty != null) {
                                            onCreateTicketWithScheduleAndWarranty(
                                                finalCustomerName,
                                                finalCustomerId,
                                                customerMobile,
                                                address,
                                                selectedCategory.label,
                                                description,
                                                photoUri1,
                                                photoUri2,
                                                lat,
                                                lng,
                                                finalEta,
                                                aiConsent,
                                                selectedPriority.value,
                                                preferredSlotText,
                                                createAssignedTech,
                                                scheduledStartUtc,
                                                scheduledEndUtc,
                                                submittedCharge.freeServiceApplied,
                                                submittedCharge.freeServiceNumber,
                                                submittedCharge.freeServicesRemainingAfter,
                                                submittedCharge.installationDateIso
                                            )
                                        } else if (onCreateTicketWithSchedule != null) {
                                            onCreateTicketWithSchedule(
                                                finalCustomerName,
                                                finalCustomerId,
                                                customerMobile,
                                                address,
                                                selectedCategory.label,
                                                description,
                                                photoUri1,
                                                photoUri2,
                                                lat,
                                                lng,
                                                finalEta,
                                                aiConsent,
                                                selectedPriority.value,
                                                preferredSlotText,
                                                createAssignedTech,
                                                scheduledStartUtc,
                                                scheduledEndUtc
                                            )
                                        } else {
                                            onCreateTicket(
                                                finalCustomerName,
                                                finalCustomerId,
                                                customerMobile,
                                                address,
                                                selectedCategory.label,
                                                description,
                                                photoUri1,
                                                photoUri2,
                                                lat,
                                                lng,
                                                finalEta,
                                                aiConsent,
                                                selectedPriority.value
                                            )
                                        }
                                        val submittedMapUrl = "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng"
                                        pendingAdminWhatsAppText =
                                            "HIGHWAY EYE NETWORK — NEW TICKET\n" +
                                            "Priority: ${selectedPriority.value}\n" +
                                            "Customer: $finalCustomerName${if (customerMobile.isNotBlank()) " ($customerMobile)" else ""}\n" +
                                            "Category: ${selectedCategory.label}\n" +
                                            "Visiting Charge: ${submittedCharge.chargeLabel}\n" +
                                            (if (submittedCharge.freeServiceApplied) "Free Services Left: ${submittedCharge.freeServicesRemainingAfter}/5 (1-Yr New Install)\n" else "") +
                                            "Service Area: ${submittedCharge.serviceAreaLabel}\n" +
                                            "Address: $address\n" +
                                            "Details: $description\n" +
                                            "Preferred Slot: $preferredSlotText IST\n" +
                                            "Scheduled Visit: $finalEta\n" +
                                            (createAssignedTech?.let { "Technician: ${it.name}\n" } ?: "") +
                                            "GPS Map: $submittedMapUrl"
                                        manualNewInstallChecked = false
                                        manualInstallDateMs = System.currentTimeMillis()
                                        description = ""
                                        photoUri1 = ""
                                        photoUri2 = ""
                                        lat = 0.0
                                        lng = 0.0
                                        gpsCaptured = false
                                        createAssignedTech = null
                                        val resetTriple = TicketScheduling.defaultIstTodayPlusWindow(0)
                                        slotDateCal = resetTriple.first
                                        slotWindowLabel = TicketScheduling.VISIT_WINDOWS.first().label
                                        scheduledStartUtc = resetTriple.second
                                        scheduledEndUtc = resetTriple.third
                                        preferredSlotText = TicketScheduling.buildPreferredSlotLabel(
                                            resetTriple.first.get(java.util.Calendar.YEAR),
                                            resetTriple.first.get(java.util.Calendar.MONTH),
                                            resetTriple.first.get(java.util.Calendar.DAY_OF_MONTH),
                                            TicketScheduling.VISIT_WINDOWS.first().label
                                        )
                                        preferredTime = TicketScheduling.formatScheduledWindowIst(resetTriple.second, resetTriple.third)
                                        selectedPriority = TicketPriority.MEDIUM
                                        showCreate = false
                                    }
                                }
                            },
                            enabled = !isBusy && existingOpenTicketForForm == null,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("submit_service_ticket_button")
                        ) {
                            Text(if (isBusy) "Generating Ticket..." else "Generate Ticket & Submit")
                        }
                    }
                }
            }
        }

        if (baseSortedTickets.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TicketBucketFilterBar(
                        selectedBucket = selectedTicketBucket,
                        newCount = newTicketCount,
                        pendingCount = pendingTicketCount,
                        closedCount = closedTicketCount,
                        onSelectBucket = { selectedTicketBucket = it },
                        testTagPrefix = "service_desk_bucket"
                    )
                    if (paymentDueTicketCount > 0 || showPaymentDueOnly) {
                        val chipLabel = if (closedWithDueCount > 0) {
                            "Payment Due ($paymentDueTicketCount • $closedWithDueCount Closed)"
                        } else {
                            "Payment Due ($paymentDueTicketCount)"
                        }
                        FilterChip(
                            selected = showPaymentDueOnly,
                            onClick = { showPaymentDueOnly = !showPaymentDueOnly },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Payments,
                                    contentDescription = "Filter payment due tickets",
                                    tint = if (showPaymentDueOnly) IndianWhite else StatusRed,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = chipLabel,
                                    fontWeight = FontWeight.Bold,
                                    color = if (showPaymentDueOnly) IndianWhite else StatusRed
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = StatusRedContainer,
                                selectedContainerColor = StatusRed,
                                labelColor = StatusRed,
                                selectedLabelColor = IndianWhite
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = showPaymentDueOnly,
                                borderColor = StatusRed.copy(alpha = 0.6f),
                                selectedBorderColor = StatusRed
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("service_desk_filter_payment_due")
                        )
                    }
                }
            }
        }

        if (!serviceTicketsError.isNullOrBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_tickets_error_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Unable to load complaints",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = serviceTicketsError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        if (baseSortedTickets.isEmpty() && serviceTicketsError.isNullOrBlank()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.SupportAgent,
                    title = "No Customer Service Tickets",
                    subtitle = "Raise a complaint to generate a sequential HEN ticket available for staff pickup."
                )
            }
        } else if (displayedTickets.isEmpty() && baseSortedTickets.isNotEmpty()) {
            item {
                if (showPaymentDueOnly) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No tickets with pending payment due in this filter.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { showPaymentDueOnly = false },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Show All Tickets")
                            }
                        }
                    }
                } else {
                    TicketBucketEmptyCard(bucket = selectedTicketBucket)
                }
            }
        } else {
            if (role == UserRole.STAFF) {
                item {
                    Surface(
                        color = NavyContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staff_sorted_by_visit_banner")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, tint = NavyBlue, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Sorted by Scheduled Visit Time (IST)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                        }
                    }
                }
            }
            items(displayedTickets, key = { it.id }) { ticket ->
                firstTicketIdByBucket[ticket.id]?.let { (sectionBucket, sectionCount) ->
                    TicketBucketSectionHeader(bucket = sectionBucket, count = sectionCount)
                    Spacer(Modifier.height(6.dp))
                }
                val isPoolTicket = ticket.assignedStaffUid.isBlank() && ticket.status in listOf("NEW", "AVAILABLE", "OPEN")
                val isUrgent = ticket.isUrgentTicket()
                val ticketDueInfo = paymentDueByTicketId[ticket.id] ?: TicketPaymentDueInfo()
                val isTicketClosed = ticket.status.trim().uppercase() in setOf("CLOSED", "COMPLETED", "RESOLVED")
                val attachedPhotos = remember(ticket) { ServiceCompletionPdfExporter.collectAllTicketPhotos(ticket) }
                val hasPhotosOrSignature = attachedPhotos.isNotEmpty() || ticket.customerSignatureData.isNotBlank()
                val canDownloadPdf = when {
                    !hasPhotosOrSignature -> false
                    role == UserRole.ADMIN || role == UserRole.STAFF || role == UserRole.ACCOUNTS -> true
                    role == UserRole.CUSTOMER -> true
                    else -> false
                }

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUrgent) StatusRedContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface
                    ),
                    border = when {
                        isUrgent -> BorderStroke(2.dp, StatusRed)
                        ticketDueInfo.hasDue && isTicketClosed -> BorderStroke(1.5.dp, StatusRed.copy(alpha = 0.8f))
                        else -> null
                    },
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isUrgent) 4.dp else 1.dp),
                    modifier = Modifier.fillMaxWidth().testTag("service_ticket_card_${ticket.ticketNumber}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isUrgent) {
                            Surface(
                                color = StatusRed,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("urgent_ticket_highlight_${ticket.ticketNumber}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PriorityHigh,
                                        contentDescription = "Urgent priority ticket",
                                        tint = IndianWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "URGENT PRIORITY • IMMEDIATE ACTION",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = IndianWhite
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ticket.ticketNumber,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isUrgent) StatusRed else NavyBlue
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (ticket.sourceChannel != "APK") {
                                    val channelLabel = when (ticket.sourceChannel.uppercase(Locale.US)) {
                                        "WEB_PORTAL" -> "WEB PORTAL"
                                        "CUSTOMER_QR_PORTAL" -> "WEB QR"
                                        "WHATSAPP" -> "WHATSAPP"
                                        "EMAIL" -> "EMAIL"
                                        else -> ticket.sourceChannel
                                    }
                                    StatusBadge(text = "VIA $channelLabel")
                                }
                                StatusBadge(text = ticket.priority)
                                StatusBadge(text = ticket.status)
                            }
                        }
                        if (ticketDueInfo.hasDue) {
                            Surface(
                                color = StatusRedContainer,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, StatusRed),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ticket_payment_due_banner_${ticket.ticketNumber}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Surface(
                                                color = StatusRed,
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier.testTag("ticket_payment_due_badge_${ticket.ticketNumber}")
                                            ) {
                                                Text(
                                                    text = "PAYMENT DUE",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = IndianWhite,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            if (isTicketClosed) {
                                                Text(
                                                    text = "Work Closed",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = IndianGreen
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (isTicketClosed) {
                                                "Closed — Payment Due: $currencySymbol${String.format(Locale.US, "%.2f", ticketDueInfo.totalDue)}"
                                            } else {
                                                "Payment Due: $currencySymbol${String.format(Locale.US, "%.2f", ticketDueInfo.totalDue)}"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = StatusRed
                                        )
                                        Text(
                                            text = "Billed: $currencySymbol${String.format(Locale.US, "%.2f", ticketDueInfo.totalBilled)} • Paid: $currencySymbol${String.format(Locale.US, "%.2f", ticketDueInfo.totalPaid)} • ${ticketDueInfo.dueDocs.size} unpaid invoice(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyBlue
                                        )
                                    }
                                    Button(
                                        onClick = { activeInvoiceQrDoc = ticketDueInfo.dueDocs.first() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = StatusRed,
                                            contentColor = IndianWhite
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("ticket_payment_due_collect_${ticket.ticketNumber}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCode2,
                                            contentDescription = if (role == UserRole.CUSTOMER) "Pay due amount via UPI" else "Collect due payment via UPI",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (role == UserRole.CUSTOMER) "Pay Now" else "Collect",
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        Text("${ticket.category} • ${ticket.customerName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (ticket.serviceId.isNotBlank()) {
                            Text("Service ID: ${ticket.serviceId}", style = MaterialTheme.typography.labelSmall, color = NavyBlue, fontWeight = FontWeight.Medium)
                        }
                        Text(ticket.description, style = MaterialTheme.typography.bodyMedium)
                        Text("Address: ${ticket.address}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ServiceChargePolicyCard(
                            estimate = ticket.resolvedChargeEstimate,
                            compact = role != UserRole.CUSTOMER,
                            prominentBigDisplay = role == UserRole.CUSTOMER,
                            tagPrefix = "ticket_charge_${ticket.ticketNumber}"
                        )
                        val visitWindowText = ticket.formattedScheduledVisitIst
                        if (visitWindowText.isNotBlank()) {
                            Surface(
                                color = IndianGreen.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ticket_reaching_time_${ticket.ticketNumber}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = IndianGreen,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Scheduled Visit: $visitWindowText",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = IndianGreen
                                        )
                                    }
                                    if (ticket.preferredSlot.isNotBlank()) {
                                        Text(
                                            text = "Preferred Slot: ${ticket.preferredSlot} IST",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyBlue
                                        )
                                    }
                                }
                            }
                        }
                        if (ticket.latitude != 0.0 || ticket.longitude != 0.0) {
                            Text(
                                text = "Customer GPS: ${"%.5f".format(Locale.US, ticket.latitude)}, ${"%.5f".format(Locale.US, ticket.longitude)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = IndianGreen
                            )
                            if (role == UserRole.STAFF || role == UserRole.ADMIN) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            openCustomerLocationNavigation(
                                                context = context,
                                                latitude = ticket.latitude,
                                                longitude = ticket.longitude,
                                                customerLabel = "${ticket.ticketNumber} ${ticket.customerName}",
                                                onError = onFeedback
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = IndianGreen,
                                            contentColor = IndianWhite
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("navigate_customer_location_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Navigate Customer")
                                    }
                                    OutlinedButton(
                                        onClick = { onShowTicketOnMap(ticket) },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("show_ticket_map_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Map Pin")
                                    }
                                }
                            }
                        }
                        if (ticket.completionNotes.isNotBlank()) {
                            Text(
                                "Done Work: ${ticket.completionNotes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (ticket.resolutionRemarks.isNotBlank()) {
                            Text(
                                "Required Materials / Closing Notes: ${ticket.resolutionRemarks}",
                                style = MaterialTheme.typography.labelSmall,
                                color = IndianGreen,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (ticket.whatsappSenderPhone.isNotBlank()) {
                            Text("WhatsApp Caller: ${ticket.whatsappSenderPhone}", style = MaterialTheme.typography.labelSmall, color = IndianGreen, fontWeight = FontWeight.SemiBold)
                        }
                        if (ticket.railwireTicketId.isNotBlank() || ticket.railwireSyncStatus != "NOT_CONNECTED") {
                            Text(
                                "RailWire Sync: ${ticket.railwireSyncStatus} ${if (ticket.railwireTicketId.isNotBlank()) "(${ticket.railwireTicketId})" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyBlue
                            )
                        }
                        if (ticket.assignedStaffName.isNotBlank()) {
                            val canTrackTech = role == UserRole.ADMIN && ticket.assignedStaffUid.isNotBlank()
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = if (canTrackTech) {
                                        Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clickable { onTrackEmployeeLocation(ticket.assignedStaffUid) }
                                            .testTag("service_desk_track_tech_${ticket.ticketNumber}")
                                    } else Modifier
                                ) {
                                    Text(
                                        text = "Assigned Technician: ${ticket.assignedStaffName}" + if (canTrackTech) " (Tap to Track)" else "",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (canTrackTech) NavyBlue else IndianGreen
                                    )
                                    if (canTrackTech) {
                                        Icon(
                                            imageVector = Icons.Default.MyLocation,
                                            contentDescription = "Track ${ticket.assignedStaffName} location",
                                            tint = IndianGreen,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                if (ticket.formattedAssignedOnIst.isNotBlank()) {
                                    Text(
                                        text = "Assigned On: ${ticket.formattedAssignedOnIst}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = NavyBlue,
                                        modifier = Modifier.testTag("ticket_assigned_on_${ticket.ticketNumber}")
                                    )
                                }
                                if (ticket.formattedCheckInIst.isNotBlank()) {
                                    Text(
                                        text = "Actual Site Check-In: ${ticket.formattedCheckInIst}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndianGreen,
                                        modifier = Modifier.testTag("ticket_actual_checkin_${ticket.ticketNumber}")
                                    )
                                }
                            }
                        }
                        if (ticket.latestReplyMessage.isNotBlank()) {
                            TicketLatestReplyStrip(ticket = ticket)
                        }
                        OutlinedButton(
                            onClick = { detailHistoryTargetTicket = ticket },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("ticket_details_button_${ticket.ticketNumber}")
                        ) {
                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (ticket.assignmentHistory.isNotEmpty() || ticket.rescheduleHistory.isNotEmpty()) {
                                    "View Visit Details & History (${ticket.assignmentHistory.size + ticket.rescheduleHistory.size})"
                                } else {
                                    "View Visit Details & History"
                                }
                            )
                        }
                        val dailyCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
                        val afterCount = ticket.completionPhotoUris.ifEmpty {
                            listOf(ticket.completionPhotoUri1, ticket.completionPhotoUri2).filter { it.isNotBlank() }
                        }.size
                        if (ticket.photoUri1.isNotBlank() || ticket.beforePhotoUri1.isNotBlank() || dailyCount > 0 || afterCount > 0) {
                            Text(
                                "Service Photos (${attachedPhotos.size}) — Complaint: ${listOf(ticket.photoUri1, ticket.photoUri2).count { it.isNotBlank() }}/2 | Before: ${listOf(ticket.beforePhotoUri1, ticket.beforePhotoUri2).count { it.isNotBlank() }} | Daily: $dailyCount | After: $afterCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyBlue
                            )
                        }
                        val dailyMaterialLogs = remember(ticket.dailyWorkLogs) {
                            DailySiteMaterialHelper.parseTicketMaterialLogs(ticket)
                        }
                        val latestPendingMats = remember(dailyMaterialLogs) {
                            DailySiteMaterialHelper.latestPendingMaterials(dailyMaterialLogs)
                        }
                        if (latestPendingMats.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StatusRedContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pending_material_banner_${ticket.ticketNumber}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Pending Site Material (${latestPendingMats.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StatusRed
                                    )
                                    Text(
                                        text = latestPendingMats.joinToString(", ") {
                                            "${it.name} x${if (it.qty % 1.0 == 0.0) it.qty.toLong() else it.qty} ${it.unit}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusRed
                                    )
                                }
                            }
                        }
                        if (ticket.dailyWorkLogs.isNotEmpty() || ticket.dailyWorkNotes.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SaffronContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("daily_work_logs_card_${ticket.ticketNumber}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Daily Work & Material Progress (${ticket.dailyWorkLogs.size} updates • $dailyCount photo(s))",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OnSaffronContainer
                                    )
                                    ticket.dailyWorkLogs.takeLast(4).forEach { entry ->
                                        Text(
                                            text = "• $entry",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OnSaffronContainer
                                        )
                                    }
                                    if (ticket.dailyWorkLogs.isEmpty() && ticket.dailyWorkNotes.isNotBlank()) {
                                        Text(
                                            text = ticket.dailyWorkNotes,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OnSaffronContainer
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            "AI Call: ${if (ticket.aiCallConsent && !ticket.aiOptOut) ticket.aiConfirmationStatus else "OPTED OUT"} • Admin Approval: ${ticket.adminApprovalStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                if (role == UserRole.STAFF && isPoolTicket) {
                                    Button(
                                        onClick = { onClaimTicket(ticket) },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("claim_ticket_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.PanToolAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Pick Up Ticket")
                                    }
                                }

                                if (role == UserRole.ADMIN && staffMembers.isNotEmpty() && ticket.status != "CLOSED") {
                                    OutlinedButton(
                                        onClick = { assignTargetTicket = ticket },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("assign_tech_button_${ticket.ticketNumber}")
                                    ) { Text("Assign Tech & Time") }
                                }

                                if ((role == UserRole.STAFF || role == UserRole.ADMIN) &&
                                    ticket.assignedStaffUid.isNotBlank() &&
                                    ticket.actualCheckInAt.isBlank() &&
                                    ticket.status != "CLOSED"
                                ) {
                                    Button(
                                        onClick = { onTechCheckIn(ticket) },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("tech_check_in_ticket_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Check-In")
                                    }
                                }

                                if ((role == UserRole.STAFF || role == UserRole.ADMIN) &&
                                    ticket.assignedStaffUid.isNotBlank() &&
                                    ticket.status in listOf("ASSIGNED", "REOPENED", "URGENT", "RESCHEDULED") &&
                                    !ticket.arrivalNotified
                                ) {
                                    OutlinedButton(
                                        onClick = { onNotifyArrival(ticket) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Notify Arrival") }
                                }

                                if ((role == UserRole.STAFF || role == UserRole.ADMIN) &&
                                    ticket.assignedStaffUid.isNotBlank() &&
                                    ticket.status in listOf("ASSIGNED", "TECH_EN_ROUTE", "REOPENED", "URGENT")
                                ) {
                                    Button(
                                        onClick = { startingTicket = ticket },
                                        enabled = !isBusy,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Before Photos & Start")
                                    }
                                }
                            }

                            if ((role == UserRole.STAFF || role == UserRole.ADMIN) &&
                                ticket.assignedStaffUid.isNotBlank() &&
                                ticket.status in listOf("ASSIGNED", "TECH_EN_ROUTE", "IN_PROGRESS", "PARTIALLY_COMPLETED", "REOPENED", "URGENT")
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    FilledTonalButton(
                                        onClick = { dailyWorkTicket = ticket },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("daily_work_upload_button_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Daily Photos / Partial")
                                    }

                                    if (ticket.status in listOf("IN_PROGRESS", "PARTIALLY_COMPLETED")) {
                                        Button(
                                            onClick = { completingTicket = ticket },
                                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("after_photos_sign_button_${ticket.ticketNumber}")
                                        ) { Text("After Photos + Sign") }
                                    }
                                }
                            }

                            if ((role == UserRole.STAFF || role == UserRole.ADMIN) && ticket.status != "CLOSED") {
                                val waPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                                OutlinedButton(
                                    onClick = {
                                        launchWhatsAppShareText(
                                            context = context,
                                            phone = waPhone,
                                            message = buildWhatsAppTicketStatusUpdateMessage(companyName, ticket),
                                            onError = onFeedback
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("send_wa_update_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndianGreen)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (waPhone.isNotBlank()) "Send WhatsApp Update ($waPhone)" else "Send Update on WhatsApp",
                                        color = IndianGreen
                                    )
                                }
                            }

                            if ((role == UserRole.ADMIN || role == UserRole.ACCOUNTS) && onReplyTicket != null) {
                                Button(
                                    onClick = { replyTargetTicket = ticket },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("reply_ticket_button_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (role == UserRole.ACCOUNTS) "Accounts Reply / WhatsApp API"
                                        else "Admin Reply / WhatsApp API"
                                    )
                                }
                            }

                            val ticketCallPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                            if ((role == UserRole.ADMIN || role == UserRole.STAFF || role == UserRole.ACCOUNTS) &&
                                ticketCallPhone.isNotBlank() &&
                                (superPhoneConfig.enabled || onSuperPhoneCall != null)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    if (onSuperPhoneCall != null) {
                                        OutlinedButton(
                                            onClick = {
                                                onSuperPhoneCall(
                                                    ticket,
                                                    "Highway Eye support call for ${ticket.ticketNumber} (${ticket.category})."
                                                )
                                            },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("super_phone_call_ticket_${ticket.ticketNumber}")
                                        ) {
                                            Icon(Icons.Default.PhoneInTalk, contentDescription = null, modifier = Modifier.size(18.dp), tint = NavyBlue)
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                if (superPhoneConfig.enabled) "Super Phone API" else "Log Phone Call",
                                                color = NavyBlue
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            com.example.data.launchPhoneDialer(context, ticketCallPhone, onFeedback)
                                        },
                                        modifier = Modifier
                                            .weight(0.7f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("dial_ticket_customer_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndianGreen)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Dial", color = IndianGreen)
                                    }
                                }
                            }
                        }

                        if (role == UserRole.ADMIN && ticket.status in listOf("COMPLETED_PENDING_APPROVAL", "COMPLETED")) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        sharePdfOnApprove = true
                                        reworkNote = ""
                                        adminReviewTicket = ticket
                                    },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Admin Approve / Rework") }
                            }
                        }

                        if (role == UserRole.ADMIN && ticket.status != "CLOSED") {
                            OutlinedButton(
                                onClick = {
                                    quickResolveNote = ""
                                    quickResolveTarget = ticket
                                },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("quick_resolve_ticket_${ticket.ticketNumber}")
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndianGreen)
                                Spacer(Modifier.width(6.dp))
                                Text("Resolve Ticket")
                            }
                        }

                        if (role == UserRole.ADMIN) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (ticket.status in listOf("CLOSED", "COMPLETED", "COMPLETED_PENDING_APPROVAL", "PARTIALLY_COMPLETED")) {
                                    OutlinedButton(
                                        onClick = {
                                            reopenReasonText = ""
                                            reopenTargetTicket = ticket
                                        },
                                        enabled = !isBusy,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("admin_reopen_ticket_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp), tint = Saffron)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Reopen", color = Saffron, maxLines = 1)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        editWorkDescription = ticket.description
                                        editWorkDailyNotes = ticket.dailyWorkNotes
                                        editWorkCompletionNotes = ticket.completionNotes
                                        editWorkResolutionRemarks = ticket.resolutionRemarks
                                        editWorkTargetTicket = ticket
                                    },
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("admin_edit_work_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp), tint = NavyBlue)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit Work", color = NavyBlue, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { deleteTargetTicket = ticket },
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("admin_delete_ticket_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1)
                                }
                            }
                        }

                        if (ticket.aiCallConsent && !ticket.aiOptOut && ticket.status != "CLOSED") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val nextStage = when {
                                    ticket.status in listOf("COMPLETED", "COMPLETED_PENDING_APPROVAL") -> "SATISFACTION"
                                    ticket.arrivalNotified -> "TECH_ARRIVAL"
                                    else -> "CONFIRMATION"
                                }
                                FilledTonalButton(
                                    onClick = { activeAiDialog = ticket to nextStage },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (nextStage == "SATISFACTION") "AI Satisfaction Call" else "AI Voice Call")
                                }
                            }
                        }
                        if (canDownloadPdf) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                            ) {
                                Button(
                                    onClick = { viewingPdfTicket = ticket },
                                    colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("view_closure_pdf_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("View PDF & Service Photos (${attachedPhotos.size})")
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            exportTargetTicket = ticket
                                            pdfLauncher.launch("${ticket.ticketNumber}_Closure_Report.pdf")
                                        },
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("download_closure_pdf_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Save PDF")
                                    }
                                    Button(
                                        onClick = {
                                            if (role == UserRole.CUSTOMER) {
                                                ServiceCompletionPdfExporter.openTicketPdfExternally(
                                                    context = context,
                                                    ticket = ticket,
                                                    companyName = companyName
                                                ).onFailure { onFeedback(it.message ?: "No PDF viewer app available.") }
                                            } else {
                                                ServiceCompletionPdfExporter.shareTicketPdfToCustomer(
                                                    context = context,
                                                    ticket = ticket,
                                                    companyName = companyName,
                                                    preferWhatsApp = true
                                                ).onFailure { onFeedback(it.message ?: "Unable to share PDF.") }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("share_closure_pdf_${ticket.ticketNumber}")
                                    ) {
                                        Icon(
                                            imageVector = if (role == UserRole.CUSTOMER) Icons.Default.OpenInNew else Icons.Default.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (role == UserRole.CUSTOMER) "Open PDF" else "Share PDF (WA)")
                                    }
                                }
                            }
                        }
                        val ticketInvoices = remember(linkedInvoices, ticket.id) {
                            linkedInvoices.filter { it.linkedTicketId == ticket.id }
                        }
                        val isCctvInstallTicket = remember(ticket.category) {
                            DailySiteMaterialHelper.isCctvInstallation(ticket.category)
                        }
                        val canLogDailyMaterials = role == UserRole.ADMIN ||
                            (role == UserRole.STAFF && ticket.assignedStaffUid == profile.userId)
                        if (canLogDailyMaterials && ticket.status != "CLOSED") {
                            if (isCctvInstallTicket) {
                                Button(
                                    onClick = { materialLogTargetTicket = ticket },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("daily_material_btn_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Inventory2, contentDescription = "Daily material used and pending", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Daily Material Used / Pending (CCTV Site)", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { materialLogTargetTicket = ticket },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("daily_material_btn_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Inventory2, contentDescription = "Daily material used and pending", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Log Daily Site Material (Used / Pending)")
                                }
                            }
                        }
                        if (role == UserRole.ADMIN) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        invoiceInitialDocType = GstDocumentType.ESTIMATE_QUOTATION
                                        val autoItems = DailySiteMaterialHelper.aggregateUsedAsInvoiceLines(
                                            DailySiteMaterialHelper.parseTicketMaterialLogs(ticket),
                                            GstDocumentType.ESTIMATE_QUOTATION.defaultGstEnabled
                                        )
                                        invoiceTargetTicket = Triple(ticket, autoItems, ticket.completionNotes)
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("generate_ticket_estimation_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.Description, contentDescription = "Generate estimation", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Generate Estimation", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = {
                                        invoiceInitialDocType = GstDocumentType.INSTALLATION_INVOICE
                                        val autoItems = DailySiteMaterialHelper.aggregateUsedAsInvoiceLines(
                                            DailySiteMaterialHelper.parseTicketMaterialLogs(ticket),
                                            GstDocumentType.INSTALLATION_INVOICE.defaultGstEnabled
                                        )
                                        invoiceTargetTicket = Triple(ticket, autoItems, ticket.completionNotes)
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("generate_ticket_invoice_${ticket.ticketNumber}")
                                ) {
                                    Icon(Icons.Default.ReceiptLong, contentDescription = "Generate invoice", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Generate Invoice", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else if (role == UserRole.STAFF && ticket.assignedStaffUid == profile.userId) {
                            val effectiveUpi = UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId)
                            FilledTonalButton(
                                onClick = {
                                    invoiceInitialDocType = GstDocumentType.INSTALLATION_INVOICE
                                    val autoItems = DailySiteMaterialHelper.aggregateUsedAsInvoiceLines(
                                        DailySiteMaterialHelper.parseTicketMaterialLogs(ticket),
                                        GstDocumentType.INSTALLATION_INVOICE.defaultGstEnabled
                                    )
                                    invoiceTargetTicket = Triple(ticket, autoItems, ticket.completionNotes)
                                },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("generate_ticket_invoice_${ticket.ticketNumber}")
                            ) {
                                Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Generate Invoice & UPI QR ($effectiveUpi)")
                            }
                        }
                        ticketInvoices.forEach { inv ->
                            TicketLinkedInvoiceCard(
                                doc = inv,
                                companyConfig = companyConfig,
                                canRecordPayment = role == UserRole.ADMIN || role == UserRole.STAFF,
                                isBusy = isBusy,
                                onShowUpiQr = { activeInvoiceQrDoc = it },
                                onMarkPaid = { docToPay -> onRecordInvoicePayment(docToPay, docToPay.balanceDue, "UPI") },
                                onFeedback = onFeedback
                            )
                        }
                        if (role == UserRole.ADMIN && ticket.status == "CLOSED") {
                            OutlinedButton(
                                onClick = { onAdminToggleSharePdf(ticket, !ticket.pdfSharedWithCustomer) },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(if (ticket.pdfSharedWithCustomer) "Revoke Customer App PDF Access" else "Enable Customer PDF Access in App")
                            }
                        }
                    }
                }
            }
        }

        if (role == UserRole.CUSTOMER) {
            val shownIds = serviceTickets.map { it.id }.toSet()
            val standaloneCustomerBills = linkedInvoices.filter {
                it.status == "FINALIZED" && (it.linkedTicketId.isBlank() || it.linkedTicketId !in shownIds)
            }
            if (standaloneCustomerBills.isNotEmpty()) {
                item {
                    Text(
                        text = "Your Invoices & UPI QR Payments",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(standaloneCustomerBills, key = { "cust_inv_${it.id}" }) { inv ->
                    TicketLinkedInvoiceCard(
                        doc = inv,
                        companyConfig = companyConfig,
                        canRecordPayment = false,
                        isBusy = isBusy,
                        onShowUpiQr = { activeInvoiceQrDoc = it },
                        onMarkPaid = {},
                        onFeedback = onFeedback
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomerWebAndStatusQrDialog(
    ticketNumber: String,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    var mode by remember(ticketNumber) { mutableStateOf(if (ticketNumber.isNotBlank()) "status" else "raise") }
    val targetUrl = if (mode == "status") {
        DomainAppLinkRouter.buildCustomerStatusCheckQrUrl(ticketNumber = ticketNumber)
    } else {
        DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL
    }
    val qrTitle = if (mode == "status") {
        if (ticketNumber.isNotBlank()) "Status Check QR ($ticketNumber)" else "Ticket Status Check QR Code"
    } else {
        "Customer Web Ticket QR Code"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Customer Web Ticket & Status QR") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = mode == "raise",
                        onClick = { mode = "raise" },
                        label = { Text("Web Ticket") },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    )
                    FilterChip(
                        selected = mode == "status",
                        onClick = { mode = "status" },
                        label = { Text("Status Check") },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    )
                }
                QrCodeImage(content = targetUrl, sizeDp = 180.dp)
                Text(qrTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = NavyBlue)
                Text(targetUrl, style = MaterialTheme.typography.labelSmall, color = IndianGreen)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            DomainAppLinkRouter.exportDomainQrPngToCache(
                                context = context,
                                url = targetUrl,
                                title = "HIGHWAY EYE • $qrTitle"
                            ).onSuccess { png ->
                                DomainAppLinkRouter.shareFileViaChooser(
                                    context = context,
                                    file = png,
                                    mimeType = "image/png",
                                    subject = "$qrTitle: $targetUrl"
                                )
                            }.onFailure { onFeedback(it.message ?: "Unable to share PNG.") }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Share PNG")
                    }
                    OutlinedButton(
                        onClick = {
                            DomainAppLinkRouter.openUrlInBrowser(context, targetUrl)
                                .onFailure { onFeedback(it.message ?: "Unable to open browser.") }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Open Web")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}


@Composable
private fun BeforeWorkPhotoDialog(
    ticket: CustomerServiceTicket,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onStartWork: (before1: String, before2: String) -> Unit
) {
    var before1 by remember { mutableStateOf(ticket.beforePhotoUri1) }
    var before2 by remember { mutableStateOf(ticket.beforePhotoUri2) }
    var captureSlot by remember { mutableStateOf<Int?>(null) }

    captureSlot?.let { slot ->
        CameraXPhotoCaptureDialog(
            title = "Before-Work CameraX Photo #$slot",
            subtitle = "Capture live site condition before repair starts. Gallery uploads are disabled.",
            filePrefix = "before_${ticket.ticketNumber}_$slot",
            onDismiss = { captureSlot = null },
            onCaptured = { path ->
                if (slot == 1) before1 = path else before2 = path
                captureSlot = null
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start Work: ${ticket.ticketNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Capture live CameraX Before-Work site photo before starting repair.")
                OutlinedButton(
                    onClick = { captureSlot = 1 },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (before1.isBlank()) "Capture Before Photo #1 *" else "Before Photo #1 Captured ✓")
                }
                OutlinedButton(
                    onClick = { captureSlot = 2 },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (before2.isBlank()) "Capture Before Photo #2 (Optional)" else "Before Photo #2 Captured ✓")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onStartWork(before1, before2) },
                enabled = !isBusy && before1.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Start Work") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
private fun DailyWorkProgressDialog(
    ticket: CustomerServiceTicket,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (workStatus: String, dailyNote: String, newPhotoUris: List<String>, sendWaAfter: Boolean) -> Unit,
    onFeedback: (String) -> Unit
) {
    var selectedStatus by remember { mutableStateOf("PARTIALLY_COMPLETED") }
    var dailyNote by remember { mutableStateOf("") }
    var sendWaAfter by remember { mutableStateOf(false) }
    val batchPhotos = remember { mutableStateListOf<String>() }
    var captureDailyPhoto by remember { mutableStateOf(false) }
    val existingCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
    val remainingSlots = (30 - existingCount - batchPhotos.size).coerceAtLeast(0)

    if (captureDailyPhoto) {
        val nextIdx = existingCount + batchPhotos.size + 1
        CameraXPhotoCaptureDialog(
            title = "Daily Work CameraX Photo #$nextIdx",
            subtitle = "Capture live daily progress proof for ongoing or partially completed work. Gallery disabled.",
            filePrefix = "daily_${ticket.ticketNumber}_$nextIdx",
            onDismiss = { captureDailyPhoto = false },
            onCaptured = { path ->
                if (batchPhotos.size < 6 && (existingCount + batchPhotos.size) < 30) {
                    batchPhotos.add(path)
                }
                captureDailyPhoto = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily Work Progress (${ticket.ticketNumber})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Set daily work status & upload live CameraX photos (${existingCount}/30 already saved).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Work Status", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = selectedStatus == "PARTIALLY_COMPLETED",
                        onClick = { selectedStatus = "PARTIALLY_COMPLETED" },
                        label = { Text("Partially Completed") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("daily_work_status_partial_chip")
                    )
                    FilterChip(
                        selected = selectedStatus == "IN_PROGRESS",
                        onClick = { selectedStatus = "IN_PROGRESS" },
                        label = { Text("In Progress") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("daily_work_status_in_progress_chip")
                    )
                }
                OutlinedTextField(
                    value = dailyNote,
                    onValueChange = { dailyNote = it },
                    label = { Text("Today's Work Summary / Pending Tasks") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("daily_work_note_input")
                )
                OutlinedButton(
                    onClick = { captureDailyPhoto = true },
                    enabled = batchPhotos.size < 6 && remainingSlots > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("daily_work_camera_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            remainingSlots <= 0 -> "30 Photo Limit Reached"
                            batchPhotos.isEmpty() -> "Capture Daily Work Photo #1 *"
                            batchPhotos.size < 6 -> "Add Daily Photo #${batchPhotos.size + 1} (${batchPhotos.size}/6 batch)"
                            else -> "6 Batch Photos Ready ✓"
                        }
                    )
                }
                if (batchPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${batchPhotos.size} live photo(s) queued for upload",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = { if (batchPhotos.isNotEmpty()) batchPhotos.removeAt(batchPhotos.lastIndex) }) {
                            Text("Remove Last")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Notify customer on WhatsApp after saving",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = sendWaAfter,
                        onCheckedChange = { sendWaAfter = it },
                        modifier = Modifier.testTag("daily_work_send_wa_toggle")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (batchPhotos.isEmpty()) {
                        onFeedback("Capture at least 1 live CameraX daily work photo (gallery disabled).")
                    } else {
                        onSubmit(selectedStatus, dailyNote.trim(), batchPhotos.toList(), sendWaAfter)
                    }
                },
                enabled = !isBusy && batchPhotos.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("submit_daily_work_button")
            ) { Text("Save Daily Photos (${batchPhotos.size})") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
private fun TicketCompletionDialog(
    ticket: CustomerServiceTicket,
    businessProducts: List<BusinessProduct> = emptyList(),
    companyConfig: CompanyConfig = CompanyConfig(),
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (
        notes: String,
        photoUris: List<String>,
        sig: String,
        sigPhotoUri: String,
        requiredMaterialsSummary: String,
        materialItems: List<GstLineItem>,
        openInvoiceAfter: Boolean
    ) -> Unit,
    onFeedback: (String) -> Unit
) {
    var notes by remember { mutableStateOf(ticket.completionNotes) }
    var materialItems by remember { mutableStateOf<List<GstLineItem>>(emptyList()) }
    var generateInvoiceAfter by remember { mutableStateOf(true) }
    val afterPhotos = remember { mutableStateListOf<String>() }
    var signatureData by remember { mutableStateOf("") }
    var signaturePhotoUri by remember { mutableStateOf("") }
    var showSigPad by remember { mutableStateOf(false) }
    var captureNextPhoto by remember { mutableStateOf(false) }
    var captureSigPhoto by remember { mutableStateOf(false) }

    if (captureNextPhoto) {
        val nextIndex = afterPhotos.size + 1
        CameraXPhotoCaptureDialog(
            title = "After-Work CameraX Photo #$nextIndex (2-10 Required)",
            subtitle = "Capture live repaired installation/device verification photo. Gallery option is disabled.",
            filePrefix = "after_${ticket.ticketNumber}_$nextIndex",
            onDismiss = { captureNextPhoto = false },
            onCaptured = { path ->
                if (afterPhotos.size < 10) {
                    afterPhotos.add(path)
                }
                captureNextPhoto = false
            }
        )
    }

    if (captureSigPhoto) {
        CameraXPhotoCaptureDialog(
            title = "Customer Signature Photo (CameraX)",
            subtitle = "Capture live photo of customer / signed acknowledgement for PDF closure report.",
            filePrefix = "sigphoto_${ticket.ticketNumber}",
            onDismiss = { captureSigPhoto = false },
            onCaptured = { path ->
                signaturePhotoUri = path
                captureSigPhoto = false
            }
        )
    }

    if (showSigPad) {
        SignaturePadDialog(
            customerName = ticket.customerName,
            ticketNumber = ticket.ticketNumber,
            onDismiss = { showSigPad = false },
            onConfirmed = { data ->
                signatureData = data
                showSigPad = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close ${ticket.ticketNumber} • Done Work & Materials") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Done Work / Completion Notes *") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("ticket_completion_done_work_input")
                )

                RequiredMaterialsBuilderSection(
                    products = businessProducts,
                    items = materialItems,
                    gstEnabled = true,
                    currencySymbol = companyConfig.currencySymbol.ifBlank { "₹" },
                    onItemsChange = { materialItems = it }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open Invoice & UPI QR (${UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId)}) next",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = generateInvoiceAfter,
                        onCheckedChange = { generateInvoiceAfter = it },
                        modifier = Modifier.testTag("ticket_completion_generate_invoice_switch")
                    )
                }

                Text(
                    "After-Work CameraX Photos (${afterPhotos.size}/10 captured • min 2, max 10 • Gallery disabled)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (afterPhotos.size in 2..10) IndianGreen else StatusRed
                )
                OutlinedButton(
                    onClick = { captureNextPhoto = true },
                    enabled = afterPhotos.size < 10,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            afterPhotos.isEmpty() -> "Capture After-Work Photo #1 * (2 min)"
                            afterPhotos.size == 1 -> "Capture After-Work Photo #2 * (1/2 min)"
                            afterPhotos.size < 10 -> "Add After-Work Photo #${afterPhotos.size + 1} (${afterPhotos.size}/10)"
                            else -> "Maximum 10 Photos Captured ✓"
                        }
                    )
                }
                if (afterPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (afterPhotos.size >= 2) "${afterPhotos.size} live photo(s) ready"
                            else "${afterPhotos.size}/2 minimum captured — take 1 more photo",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (afterPhotos.size >= 2) IndianGreen else StatusRed
                        )
                        TextButton(onClick = { if (afterPhotos.isNotEmpty()) afterPhotos.removeAt(afterPhotos.lastIndex) }) {
                            Text("Remove Last")
                        }
                    }
                }
                Button(
                    onClick = { showSigPad = true },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(if (signatureData.isBlank()) "Capture Customer Signature *" else "Digital Signature Captured ✓")
                }
                OutlinedButton(
                    onClick = { captureSigPhoto = true },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("capture_signature_photo_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (signaturePhotoUri.isBlank()) "Attach Customer Signature Photo"
                        else "Signature Photo Attached ✓"
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (notes.trim().length < 3 || afterPhotos.size !in 2..10 || signatureData.isBlank()) {
                        onFeedback("Enter done work notes, capture 2-10 After-Work CameraX photos, and obtain customer signature.")
                    } else {
                        val summary = formatRequiredMaterialsSummary(materialItems)
                        onSubmit(
                            notes,
                            afterPhotos.toList(),
                            signatureData,
                            signaturePhotoUri,
                            summary,
                            materialItems,
                            generateInvoiceAfter
                        )
                    }
                },
                enabled = !isBusy && notes.trim().length >= 3 && afterPhotos.size in 2..10 && signatureData.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("submit_ticket_completion_button")
            ) { Text("Submit for Admin Approval") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
private fun CustomerServicePdfPreviewDialog(
    ticket: CustomerServiceTicket,
    companyName: String,
    onSavePdf: () -> Unit,
    onOpenExternalPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val photos = remember(ticket) { ServiceCompletionPdfExporter.collectAllTicketPhotos(ticket) }
    val strokes = remember(ticket.customerSignatureData) {
        ServiceCompletionPdfExporter.deserializeSignatureStrokes(ticket.customerSignatureData)
    }

    var pdfFile by remember(ticket.id) { mutableStateOf<File?>(null) }
    var renderedPages by remember(ticket.id) { mutableStateOf<List<android.graphics.Bitmap>>(emptyList()) }
    var isLoadingPdf by remember(ticket.id) { mutableStateOf(true) }

    LaunchedEffect(ticket.id, companyName) {
        isLoadingPdf = true
        val file = withContext(Dispatchers.IO) {
            ServiceCompletionPdfExporter.exportTicketPdfToCache(context, ticket, companyName).getOrNull()
        }
        val pages = if (file != null) {
            withContext(Dispatchers.IO) {
                ServiceCompletionPdfExporter.renderPdfPagesToBitmaps(file)
            }
        } else {
            emptyList()
        }
        pdfFile = file
        renderedPages = pages
        isLoadingPdf = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .heightIn(max = 760.dp)
                .testTag("customer_pdf_preview_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(color = NavyBlue) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Service Closure PDF & Photos",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianWhite
                                )
                                Text(
                                    text = "${ticket.ticketNumber} • ${ticket.customerName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Saffron
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close PDF viewer", tint = IndianWhite)
                            }
                        }
                        TricolourAccentBar(height = 3.dp)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // PDF generation status & rendered PDF pages (when PdfRenderer is supported on device)
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$companyName — Closure Report PDF",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                StatusBadge(
                                    text = when {
                                        isLoadingPdf -> "BUILDING PDF"
                                        pdfFile != null -> "${maxOf(1, renderedPages.size)} PAGE(S) PDF"
                                        else -> "REPORT READY"
                                    }
                                )
                            }
                            Text(
                                text = "Technician: ${ticket.assignedStaffName.ifBlank { "Assigned Tech" }} • Status: ${ticket.status}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Resolution: ${ticket.completionNotes.ifBlank { ticket.description }}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (pdfFile != null) {
                                Text(
                                    text = "PDF Ready: ${pdfFile?.name} (${((pdfFile?.length() ?: 0L) / 1024L).coerceAtLeast(1L)} KB)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndianGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (renderedPages.isNotEmpty()) {
                                renderedPages.forEachIndexed { idx, bmp ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "PDF Page ${idx + 1} of ${renderedPages.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Service Closure PDF Page ${idx + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Digital signature verification preview
                    if (strokes.isNotEmpty()) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Customer Digital Signature",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp)
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                                        strokes.forEach { stroke ->
                                            for (i in 0 until stroke.size - 1) {
                                                val p1 = stroke[i]
                                                val p2 = stroke[i + 1]
                                                drawLine(
                                                    color = NavyBlue,
                                                    start = Offset(p1.first * size.width, p1.second * size.height),
                                                    end = Offset(p2.first * size.width, p2.second * size.height),
                                                    strokeWidth = 4f
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Service Photos Gallery (Complaint, Before-Work, After-Work, Signature Photo)
                    Text(
                        text = "Service Photos (${photos.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    if (photos.isEmpty()) {
                        Text(
                            text = "No service photos attached to this ticket yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        photos.forEachIndexed { idx, att ->
                            val imageModel: Any = if (att.uriOrPath.startsWith("/")) {
                                File(att.uriOrPath)
                            } else {
                                att.uriOrPath
                            }
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pdf_viewer_service_photo_$idx")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = att.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyBlue
                                        )
                                        StatusBadge(text = att.stage)
                                    }
                                    AsyncImage(
                                        model = imageModel,
                                        contentDescription = att.label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(SurfaceVariantLight)
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSavePdf,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Save PDF")
                    }
                    OutlinedButton(
                        onClick = onOpenExternalPdf,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Open App")
                    }
                    Button(
                        onClick = onSharePdf,
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Share")
                    }
                }
            }
        }
    }
}
