package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*
import java.util.Locale

private enum class WhatsAppBusinessSection(val label: String) {
    RAISE_TICKET("Raise Ticket"),
    TICKET_QUEUE("WA Tickets"),
    BUSINESS_SETUP("Business API")
}

@Composable
fun WhatsAppBusinessTicketScreen(
    profile: UserProfile,
    companyName: String,
    whatsappSupportPhone: String,
    waConfig: WhatsAppConfig,
    serviceTickets: List<CustomerServiceTicket>,
    staffMembers: List<UserProfile>,
    outboxJobs: List<WhatsAppOutboxJob>,
    apiHealth: WhatsAppApiHealth,
    lastCreatedTicket: WhatsAppRepository.WhatsAppTicketCreatedResult?,
    isBusy: Boolean,
    onRaiseTicketByWhatsAppBusiness: (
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
        launchAfterCreate: Boolean
    ) -> Unit,
    onClearLastCreatedTicket: () -> Unit,
    onClaimTicket: (CustomerServiceTicket) -> Unit,
    onBroadcastTicketToStaff: (CustomerServiceTicket, List<UserProfile>) -> Unit,
    onRetryOutboxJob: (WhatsAppOutboxJob) -> Unit,
    onSaveBusinessNumber: (String) -> Unit,
    onSaveBusinessApiConfig: (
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
    ) -> Unit,
    onCheckApiHealth: () -> Unit,
    onSendBusinessApiMessage: (
        recipientPhone: String,
        recipientName: String,
        useTemplate: Boolean,
        templateName: String,
        templateLanguage: String,
        messageBody: String,
        phoneNumberId: String,
        graphVersion: String,
        sessionBearerToken: String
    ) -> Unit,
    onOpenServiceDesk: () -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val role = profile.userRole
    val isAdmin = role == UserRole.ADMIN
    val isStaff = role == UserRole.STAFF

    val resolvedBusinessPhone = remember(whatsappSupportPhone, waConfig.businessPhoneDisplay) {
        whatsappSupportPhone.ifBlank { waConfig.businessPhoneDisplay }
    }

    var activeSection by remember { mutableStateOf(WhatsAppBusinessSection.RAISE_TICKET) }

    var customerName by remember(profile.userId) { mutableStateOf(if (role == UserRole.CUSTOMER) profile.name else "") }
    var customerPhone by remember(profile.userId) { mutableStateOf(profile.phone) }
    var customerId by remember(profile.userId) { mutableStateOf(if (role == UserRole.CUSTOMER) profile.employeeId else "") }
    var address by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(CustomerServiceCategory.INTERNET_NOT_WORKING) }
    var categoryDropdownOpen by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf("") }
    var businessPhoneInput by remember(resolvedBusinessPhone) { mutableStateOf(resolvedBusinessPhone) }
    var latitude by remember { mutableDoubleStateOf(0.0) }
    var longitude by remember { mutableDoubleStateOf(0.0) }
    var gpsCaptured by remember { mutableStateOf(false) }
    var photoUri1 by remember { mutableStateOf("") }
    var photoUri2 by remember { mutableStateOf("") }
    var capturePhotoSlot by remember { mutableStateOf<Int?>(null) }

    var showQrDialog by remember { mutableStateOf(false) }
    var showQrScannerDialog by remember { mutableStateOf(false) }
    var scannedQrResult by remember { mutableStateOf<ScannedQrTicketData?>(null) }

    // Admin Business API configuration state
    var businessApiEnabled by remember(waConfig.enabled) { mutableStateOf(waConfig.enabled) }
    var graphVersion by remember(waConfig.graphVersion) { mutableStateOf(waConfig.graphVersion.ifBlank { "v22.0" }) }
    var wabaId by remember(waConfig.wabaId) { mutableStateOf(waConfig.wabaId) }
    var phoneNumberId by remember(waConfig.phoneNumberId) { mutableStateOf(waConfig.phoneNumberId) }
    var autoNotifyStaff by remember(waConfig.autoNotifyAllStaffOnTicket) { mutableStateOf(waConfig.autoNotifyAllStaffOnTicket) }
    var autoSendInvoices by remember(waConfig.autoSendInvoices) { mutableStateOf(waConfig.autoSendInvoices) }
    var dispatchRecipient by remember { mutableStateOf("") }
    var dispatchMessage by remember { mutableStateOf("") }
    var sessionBearerToken by remember { mutableStateOf("") }

    val waTickets = remember(serviceTickets) {
        serviceTickets.filter {
            it.sourceChannel.equals("WHATSAPP", ignoreCase = true) ||
                it.whatsappSenderPhone.isNotBlank() ||
                it.ticketNumber.contains("-WA")
        }
    }

    val sections = remember(isAdmin) {
        if (isAdmin) {
            listOf(
                WhatsAppBusinessSection.RAISE_TICKET,
                WhatsAppBusinessSection.TICKET_QUEUE,
                WhatsAppBusinessSection.BUSINESS_SETUP
            )
        } else {
            listOf(
                WhatsAppBusinessSection.RAISE_TICKET,
                WhatsAppBusinessSection.TICKET_QUEUE
            )
        }
    }

    if (showQrDialog) {
        WhatsAppTicketQrDialog(
            profile = profile,
            companyName = companyName,
            defaultSupportPhone = businessPhoneInput.ifBlank { resolvedBusinessPhone },
            onDismiss = { showQrDialog = false },
            onProceedToInAppTicket = { prefill ->
                showQrDialog = false
                if (prefill.customerName.isNotBlank()) customerName = prefill.customerName
                if (prefill.customerMobile.isNotBlank()) customerPhone = prefill.customerMobile
                if (prefill.customerId.isNotBlank()) customerId = prefill.customerId
                if (prefill.address.isNotBlank()) address = prefill.address
                selectedCategory = prefill.category
                if (prefill.complaintText.isNotBlank()) description = prefill.complaintText
                activeSection = WhatsAppBusinessSection.RAISE_TICKET
            },
            onOpenScanner = {
                showQrDialog = false
                showQrScannerDialog = true
            },
            onFeedback = onFeedback
        )
    }

    if (showQrScannerDialog) {
        CameraXQrScannerDialog(
            title = "Scan WhatsApp Business Ticket QR",
            subtitle = "Point camera at a WhatsApp Business support QR, Customer Pass QR, or Router/ONT sticker.",
            onDismiss = { showQrScannerDialog = false },
            onScanned = { raw ->
                showQrScannerDialog = false
                scannedQrResult = parseScannedTicketQr(raw)
            }
        )
    }

    scannedQrResult?.let { scanned ->
        ScannedQrTicketResultDialog(
            scanned = scanned,
            defaultSupportPhone = businessPhoneInput.ifBlank { resolvedBusinessPhone },
            companyName = companyName,
            profile = profile,
            onDismiss = { scannedQrResult = null },
            onScanAgain = {
                scannedQrResult = null
                showQrScannerDialog = true
            },
            onRaiseTicketInApp = { prefill ->
                scannedQrResult = null
                if (prefill.customerName.isNotBlank()) customerName = prefill.customerName
                if (prefill.customerMobile.isNotBlank()) customerPhone = prefill.customerMobile
                if (prefill.customerId.isNotBlank()) customerId = prefill.customerId
                if (prefill.address.isNotBlank()) address = prefill.address
                selectedCategory = prefill.category
                if (prefill.complaintText.isNotBlank()) description = prefill.complaintText
                activeSection = WhatsAppBusinessSection.RAISE_TICKET
            },
            onFeedback = onFeedback
        )
    }

    capturePhotoSlot?.let { slot ->
        CameraXPhotoCaptureDialog(
            title = "WhatsApp Business Ticket Photo #$slot",
            subtitle = "Capture live fault photo for service ticket dispatch.",
            filePrefix = "wa_ticket_p$slot",
            onDismiss = { capturePhotoSlot = null },
            onCaptured = { path ->
                if (slot == 1) photoUri1 = path else photoUri2 = path
                capturePhotoSlot = null
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("wa_biz_lazy_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WHATSAPP BUSINESS SERVICE TICKET",
                                style = MaterialTheme.typography.labelMedium,
                                color = Saffron
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Raise & Dispatch Tickets via WhatsApp Business",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = IndianWhite
                            )
                            val activeNo = businessPhoneInput.ifBlank { resolvedBusinessPhone }
                            Text(
                                text = if (activeNo.isNotBlank()) {
                                    "Official WhatsApp Business: +${normalizeWhatsAppDigits(activeNo)} • ${waTickets.size} WA tickets"
                                } else {
                                    "Configure official WhatsApp Business number or raise ticket directly into Service Desk"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = IndianWhite.copy(alpha = 0.85f)
                            )
                        }
                        StatusBadge(text = "${waTickets.size} WA")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { launchWhatsAppAppDirect(context, onFeedback) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("wa_biz_open_app_button")
                        ) {
                            Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open WA Business", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { showQrDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndianWhite),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("wa_biz_show_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ticket QR", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    TricolourAccentBar(height = 4.dp)
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wa_web_tickets_access_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Web Tickets Access via WhatsApp",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Share or open live web ticket portals directly inside WhatsApp.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val targetWaPhone = businessPhoneInput.ifBlank { resolvedBusinessPhone }.ifBlank { "917300100108" }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val msg = "HIGHWAY EYE NETWORK — Raise a Web Service Ticket\nOpen Portal: ${DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL}"
                                launchWhatsAppUrl(context, buildWhatsAppShareUrl(targetWaPhone, msg), onFeedback)
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("wa_share_raise_web_ticket_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Raise Web Ticket")
                        }
                        OutlinedButton(
                            onClick = {
                                val msg = "HIGHWAY EYE NETWORK — Check Your Ticket Status\nOpen Portal: ${DomainAppLinkRouter.CUSTOMER_TICKET_STATUS_QR_URL}"
                                launchWhatsAppUrl(context, buildWhatsAppShareUrl(targetWaPhone, msg), onFeedback)
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("wa_share_status_web_ticket_btn")
                        ) {
                            Text("Status Check")
                        }
                        OutlinedButton(
                            onClick = {
                                val msg = "HIGHWAY EYE NETWORK — CCTV & Networking AMC Portal (4 Free Visits/Mo)\nOpen Portal: ${DomainAppLinkRouter.AMC_PORTAL_URL}"
                                launchWhatsAppUrl(context, buildWhatsAppShareUrl(targetWaPhone, msg), onFeedback)
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("wa_share_amc_portal_btn")
                        ) {
                            Text("AMC Portal")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sections.forEach { section ->
                    val selected = activeSection == section
                    FilterChip(
                        selected = selected,
                        onClick = { activeSection = section },
                        label = { Text(section.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("wa_biz_tab_${section.name.lowercase()}")
                    )
                }
            }
        }

        if (lastCreatedTicket != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = IndianGreenContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wa_biz_created_confirmation_card")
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
                            Text(
                                text = "Ticket Raised: ${lastCreatedTicket.ticketNumber}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = OnIndianGreenContainer
                            )
                            IconButton(
                                onClick = onClearLastCreatedTicket,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss ticket confirmation", tint = OnIndianGreenContainer)
                            }
                        }
                        Text(
                            text = "Saved to Highway Eye Service Desk & broadcasted to all active technicians.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnIndianGreenContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (lastCreatedTicket.whatsappBusinessUrl.isNotBlank()) {
                                Button(
                                    onClick = { launchWhatsAppUrl(context, lastCreatedTicket.whatsappBusinessUrl, onFeedback) },
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_send_in_whatsapp_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Send in WA Business", fontWeight = FontWeight.Bold)
                                }
                            }
                            FilledTonalButton(
                                onClick = onOpenServiceDesk,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("wa_biz_open_service_desk_button")
                            ) {
                                Text("Open Service Desk", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        when (activeSection) {
            WhatsAppBusinessSection.RAISE_TICKET -> {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Raise Service Ticket via WhatsApp Business",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { showQrScannerDialog = true },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_scan_qr_button")
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Scan QR")
                                }
                            }

                            OutlinedTextField(
                                value = businessPhoneInput,
                                onValueChange = { businessPhoneInput = it },
                                label = { Text("Official WhatsApp Business Number (e.g. 919876543210)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wa_biz_support_phone_input")
                            )

                            OutlinedTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = { Text("Customer Name *") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wa_biz_customer_name_input")
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = customerPhone,
                                    onValueChange = { customerPhone = it },
                                    label = { Text("Customer WhatsApp No. *") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("wa_biz_customer_phone_input")
                                )
                                OutlinedTextField(
                                    value = customerId,
                                    onValueChange = { customerId = it },
                                    label = { Text("Customer ID") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("wa_biz_customer_id_input")
                                )
                            }

                            OutlinedTextField(
                                value = address,
                                onValueChange = { address = it },
                                label = { Text("Site / Installation Address *") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wa_biz_address_input")
                            )

                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { categoryDropdownOpen = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_category_dropdown_button")
                                ) {
                                    Text("Issue Category: ${selectedCategory.label}")
                                }
                                DropdownMenu(
                                    expanded = categoryDropdownOpen,
                                    onDismissRequest = { categoryDropdownOpen = false }
                                ) {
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

                            val waChargeEstimate = remember(selectedCategory, latitude, longitude) {
                                com.example.data.ServiceChargePolicy.estimateForTicket(
                                    category = selectedCategory.label,
                                    latitude = latitude,
                                    longitude = longitude
                                )
                            }
                            ServiceChargePolicyCard(
                                estimate = waChargeEstimate,
                                compact = false,
                                tagPrefix = "wa_ticket_charge"
                            )

                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                label = { Text("Complaint / Service Requirement *") },
                                minLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wa_biz_description_input")
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LocationCaptureButton(
                                    label = if (gpsCaptured) "GPS Saved ✓" else "Capture GPS (Optional)",
                                    onCaptured = { nLat, nLng, lbl ->
                                        latitude = nLat
                                        longitude = nLng
                                        gpsCaptured = (nLat != 0.0 || nLng != 0.0)
                                        if (address.isBlank() && lbl.isNotBlank()) address = lbl
                                    },
                                    onMessage = onFeedback,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("wa_biz_gps_button")
                                )
                                Text(
                                    text = if (gpsCaptured) "${"%.4f".format(Locale.US, latitude)}, ${"%.4f".format(Locale.US, longitude)}" else "No GPS lock",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (gpsCaptured) IndianGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { capturePhotoSlot = 1 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_photo1_button")
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (photoUri1.isBlank()) "Photo 1" else "Photo 1 ✓")
                                }
                                OutlinedButton(
                                    onClick = { capturePhotoSlot = 2 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_photo2_button")
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (photoUri2.isBlank()) "Photo 2" else "Photo 2 ✓")
                                }
                            }

                            val formValid = !isBusy &&
                                customerPhone.filter { it.isDigit() }.length >= 6 &&
                                address.trim().length >= 2 &&
                                description.trim().length >= 3

                            Button(
                                onClick = {
                                    onRaiseTicketByWhatsAppBusiness(
                                        customerName.ifBlank { profile.name },
                                        customerPhone,
                                        customerId,
                                        address,
                                        selectedCategory.label,
                                        description,
                                        businessPhoneInput,
                                        latitude,
                                        longitude,
                                        photoUri1,
                                        photoUri2,
                                        true
                                    )
                                },
                                enabled = formValid,
                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("wa_biz_raise_and_open_button")
                            ) {
                                Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Raise Ticket & Send via WhatsApp Business", fontWeight = FontWeight.Bold)
                            }

                            FilledTonalButton(
                                onClick = {
                                    onRaiseTicketByWhatsAppBusiness(
                                        customerName.ifBlank { profile.name },
                                        customerPhone,
                                        customerId,
                                        address,
                                        selectedCategory.label,
                                        description,
                                        businessPhoneInput,
                                        latitude,
                                        longitude,
                                        photoUri1,
                                        photoUri2,
                                        false
                                    )
                                },
                                enabled = formValid,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("wa_biz_raise_in_app_only_button")
                            ) {
                                Icon(Icons.Default.AddTask, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Save WhatsApp Business Ticket in App", fontWeight = FontWeight.SemiBold)
                            }

                            val previewMessage = buildWhatsAppTicketMessage(
                                companyName = companyName,
                                customerName = customerName.ifBlank { profile.name },
                                customerId = customerId,
                                customerMobile = customerPhone,
                                category = selectedCategory.label,
                                address = address,
                                description = description
                            )
                            val directWaUrl = buildWhatsAppTicketUrl(businessPhoneInput, previewMessage)
                            if (directWaUrl.isNotBlank()) {
                                TextButton(
                                    onClick = { launchWhatsAppUrl(context, directWaUrl, onFeedback) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_direct_chat_only_button")
                                ) {
                                    Text("Open WhatsApp Business Chat Only")
                                }
                            }
                        }
                    }
                }
            }

            WhatsAppBusinessSection.TICKET_QUEUE -> {
                if (waTickets.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Default.ConfirmationNumber,
                            title = "No WhatsApp Business Tickets Yet",
                            subtitle = "Tickets raised via WhatsApp Business appear here for technician pickup and dispatch."
                        )
                    }
                } else {
                    items(waTickets, key = { it.id.ifBlank { it.ticketNumber } }) { ticket ->
                        val isPoolTicket = ticket.assignedStaffUid.isBlank() && ticket.status in listOf("NEW", "AVAILABLE")
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wa_biz_ticket_card_${ticket.ticketNumber}")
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
                                            text = "${ticket.ticketNumber.ifBlank { "HEN-WA" }} • ${ticket.category}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${ticket.customerName} (${ticket.customerMobile.ifBlank { ticket.whatsappSenderPhone }})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusBadge(text = ticket.status)
                                }

                                Text(
                                    text = ticket.address.ifBlank { "Address pending confirmation" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NavyBlue
                                )
                                Text(
                                    text = ticket.description,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (ticket.assignedStaffName.isNotBlank()) {
                                    Text(
                                        text = "Assigned Staff: ${ticket.assignedStaffName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndianGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (ticket.dailyWorkPhotoUris.isNotEmpty() || ticket.dailyWorkNotes.isNotBlank()) {
                                    Text(
                                        text = "Daily Work: ${ticket.dailyWorkPhotoUris.size} photo(s) • ${ticket.dailyWorkNotes.ifBlank { ticket.status.replace('_', ' ') }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyBlue
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isStaff && isPoolTicket) {
                                        Button(
                                            onClick = { onClaimTicket(ticket) },
                                            enabled = !isBusy,
                                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("wa_biz_claim_ticket_${ticket.ticketNumber}")
                                        ) {
                                            Icon(Icons.Default.PanToolAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Pick Up Job", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (isAdmin) {
                                        FilledTonalButton(
                                            onClick = { onBroadcastTicketToStaff(ticket, staffMembers) },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("wa_biz_alert_staff_${ticket.ticketNumber}")
                                        ) {
                                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Alert Staff")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val waPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                                            launchWhatsAppShareText(
                                                context = context,
                                                phone = waPhone,
                                                message = buildWhatsAppTicketStatusUpdateMessage(companyName, ticket),
                                                onError = onFeedback
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("wa_biz_send_update_${ticket.ticketNumber}")
                                    ) {
                                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(16.dp), tint = IndianGreen)
                                        Spacer(Modifier.width(4.dp))
                                        Text("WA Update")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onOpenServiceDesk,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Open Service Desk")
                                }
                            }
                        }
                    }
                }
            }

            WhatsAppBusinessSection.BUSINESS_SETUP -> {
                if (isAdmin) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Official WhatsApp Business Setup",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                OutlinedTextField(
                                    value = businessPhoneInput,
                                    onValueChange = { businessPhoneInput = it },
                                    label = { Text("WhatsApp Business Phone Number (with country code)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = { onSaveBusinessNumber(businessPhoneInput) },
                                    enabled = !isBusy && businessPhoneInput.filter { it.isDigit() }.length >= 8,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_save_number_button")
                                ) {
                                    Text("Save WhatsApp Business Number", fontWeight = FontWeight.Bold)
                                }

                                HorizontalDivider()

                                Text(
                                    text = "Meta WhatsApp Business Cloud API (Optional Direct Dispatch)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NavyBlue,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Enable Cloud API Dispatch", style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = businessApiEnabled, onCheckedChange = { businessApiEnabled = it })
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Auto-notify all staff on new WA ticket", style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = autoNotifyStaff, onCheckedChange = { autoNotifyStaff = it })
                                }
                                OutlinedTextField(
                                    value = wabaId,
                                    onValueChange = { wabaId = it },
                                    label = { Text("WABA ID (Optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = phoneNumberId,
                                        onValueChange = { phoneNumberId = it },
                                        label = { Text("Phone Number ID") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = graphVersion,
                                        onValueChange = { graphVersion = it },
                                        label = { Text("Graph Ver.") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.6f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    FilledTonalButton(
                                        onClick = {
                                            onSaveBusinessApiConfig(
                                                businessApiEnabled,
                                                waConfig.sandboxMode,
                                                waConfig.coexistenceEnabled,
                                                graphVersion,
                                                waConfig.metaAppId,
                                                waConfig.embeddedSignupConfigId,
                                                waConfig.embeddedSignupVersion.coerceAtLeast(4),
                                                wabaId,
                                                phoneNumberId,
                                                businessPhoneInput,
                                                autoNotifyStaff,
                                                autoSendInvoices,
                                                waConfig.autoSendRailwireUpdates
                                            )
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("wa_biz_save_api_config_button")
                                    ) {
                                        Text("Save API Settings")
                                    }
                                    OutlinedButton(
                                        onClick = onCheckApiHealth,
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("wa_biz_check_health_button")
                                    ) {
                                        Text("Check Health")
                                    }
                                }
                                if (apiHealth.checked) {
                                    Surface(
                                        color = if (apiHealth.ok) IndianGreenContainer else SaffronContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = apiHealth.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (apiHealth.ok) OnIndianGreenContainer else OnSaffronContainer,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Send WhatsApp Business Update",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                val quickPresets = remember(companyName) {
                                    listOf(
                                        "partial" to ("Partial Work" to "$companyName: Today's field work is PARTIALLY COMPLETED with live progress photos uploaded. Work continues tomorrow. Track: https://tickets.anamnetworks.com/ticket"),
                                        "enroute" to ("Tech En Route" to "$companyName: Our assigned fiber engineer is on the way to your site. Track status: https://tickets.anamnetworks.com/ticket"),
                                        "bill" to ("Invoice Due" to "$companyName: Your broadband/service GST invoice is ready. View & pay online: https://tickets.anamnetworks.com/bill"),
                                        "apk" to ("APK Portal" to "$companyName: Install or open the Highway Eye App & Customer Portal at https://tickets.anamnetworks.com/apk")
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    quickPresets.forEach { (key, pair) ->
                                        val (label, body) = pair
                                        AssistChip(
                                            onClick = { dispatchMessage = body },
                                            label = { Text(label) },
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("wa_biz_preset_chip_$key")
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = dispatchRecipient,
                                    onValueChange = { dispatchRecipient = it },
                                    label = { Text("Recipient Phone (with country code)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = dispatchMessage,
                                    onValueChange = { dispatchMessage = it },
                                    label = { Text("Message Body") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth().testTag("wa_biz_dispatch_message_input")
                                )
                                OutlinedTextField(
                                    value = sessionBearerToken,
                                    onValueChange = { sessionBearerToken = it },
                                    label = { Text("Meta Session Token (Optional, ephemeral)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        onSendBusinessApiMessage(
                                            dispatchRecipient,
                                            dispatchRecipient,
                                            false,
                                            "hello_world",
                                            "en_US",
                                            dispatchMessage,
                                            phoneNumberId,
                                            graphVersion,
                                            sessionBearerToken
                                        )
                                    },
                                    enabled = !isBusy && dispatchRecipient.filter { it.isDigit() }.length >= 6 && dispatchMessage.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("wa_biz_dispatch_api_button")
                                ) {
                                    Text("Send via WhatsApp Business API")
                                }
                            }
                        }
                    }

                    if (outboxJobs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Recent WhatsApp Business Outbox (${outboxJobs.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        items(outboxJobs.take(8), key = { it.id.ifBlank { "${it.recipientPhone}_${it.ticketNumber}_${it.hashCode()}" } }) { job ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${job.recipientName.ifBlank { job.recipientPhone }} • ${job.ticketNumber.ifBlank { job.jobType }}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = job.messageBody,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(horizontalAlignment = Alignment.End) {
                                        StatusBadge(text = job.status)
                                        if (job.status == "FAILED") {
                                            TextButton(
                                                onClick = { onRetryOutboxJob(job) },
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text("Retry")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
