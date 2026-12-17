package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomerPortalQrResult
import com.example.data.CustomerQrDirectoryItem
import com.example.data.CustomerServiceCategory
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.theme.CameraXQrScannerDialog
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.QrCodeImage
import com.example.ui.theme.StatusBadge
import com.example.ui.theme.TricolourAccentBar
import kotlinx.coroutines.launch

@Composable
fun QrAccessScreen(
    profile: UserProfile,
    customers: List<UserProfile>,
    onVerifyCustomerQr: suspend (String) -> Result<UserProfile?>,
    onSignOut: () -> Unit,
    onUpdateWhatsAppPhone: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    companyName: String = "HIGHWAY EYE NETWORK",
    whatsappSupportPhone: String = "",
    onRaiseTicketFromQrPrefill: (ScannedQrTicketData) -> Unit = {},
    onNavigateRoute: (String) -> Unit = {},
    onFeedback: (String) -> Unit = {},
    customerQrDirectory: List<CustomerQrDirectoryItem> = emptyList(),
    generatedCustomerPortalQr: CustomerPortalQrResult? = null,
    isCustomerQrBusy: Boolean = false,
    onRefreshCustomerQrDirectory: () -> Unit = {},
    onGenerateCustomerPortalQr: (name: String, mobile: String, customerId: String, serviceId: String, address: String) -> Unit = { _, _, _, _, _ -> },
    onRegenerateCustomerPortalQr: (customerDocId: String) -> Unit = {},
    onDeactivateCustomerPortalQr: (customerDocId: String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val qrPayload = remember(profile) {
        "HIGHWAY_EYE|${profile.role}|${profile.userId}|${profile.employeeId}|${profile.name}"
    }
    var scanInput by remember { mutableStateOf("") }
    var verifiedProfile by remember { mutableStateOf<UserProfile?>(null) }
    var verifyMessage by remember { mutableStateOf<String?>(null) }
    var showWhatsAppPhoneDialog by remember { mutableStateOf(false) }
    var showWhatsAppTicketQrDialog by remember { mutableStateOf(false) }
    var showLiveQrScanner by remember { mutableStateOf(false) }
    var scannedQrResult by remember { mutableStateOf<ScannedQrTicketData?>(null) }

    if (showWhatsAppTicketQrDialog) {
        WhatsAppTicketQrDialog(
            profile = profile,
            companyName = companyName,
            defaultSupportPhone = whatsappSupportPhone,
            onDismiss = { showWhatsAppTicketQrDialog = false },
            onProceedToInAppTicket = { prefill ->
                showWhatsAppTicketQrDialog = false
                onRaiseTicketFromQrPrefill(prefill)
            },
            onOpenScanner = {
                showWhatsAppTicketQrDialog = false
                showLiveQrScanner = true
            },
            onFeedback = onFeedback
        )
    }

    if (showLiveQrScanner) {
        CameraXQrScannerDialog(
            title = if (profile.userRole == UserRole.CUSTOMER) "Scan App / Ticket QR" else "Scan Domain, Customer or Ticket QR",
            subtitle = "Align any tickets.anamnetworks.com QR, WhatsApp QR, Customer Pass, or ONT/Router QR inside the frame.",
            onDismiss = { showLiveQrScanner = false },
            onScanned = { raw ->
                showLiveQrScanner = false
                scanInput = raw
                val domainRoute = DomainAppLinkRouter.resolveRouteFromRawQr(raw)
                if (domainRoute == "CUSTOMER_QR_PORTAL") {
                    onFeedback("Opening Customer OTP Ticket Portal...")
                    DomainAppLinkRouter.openUrlInBrowser(context, raw)
                    return@CameraXQrScannerDialog
                }
                if (domainRoute != null) {
                    onFeedback("Opening ${raw.trim()}")
                    onNavigateRoute(domainRoute)
                    return@CameraXQrScannerDialog
                }
                scannedQrResult = parseScannedTicketQr(raw)
                if (raw.startsWith("HIGHWAY_EYE|")) {
                    val parts = raw.trim().split("|")
                    if (parts.size >= 5) {
                        verifiedProfile = UserProfile(
                            userId = parts[2],
                            role = parts[1],
                            employeeId = parts[3],
                            name = parts[4],
                            active = true
                        )
                        verifyMessage = null
                    }
                }
            }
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
                showLiveQrScanner = true
            },
            onRaiseTicketInApp = { prefill ->
                scannedQrResult = null
                onRaiseTicketFromQrPrefill(prefill)
            },
            onFeedback = onFeedback
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Digital Access & Identity Pass", style = MaterialTheme.typography.titleLarge)
                StatusBadge(text = profile.role)
                QrCodeImage(content = qrPayload, sizeDp = 196.dp)
                Text(profile.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    profile.email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Pass ID: ${profile.employeeId}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NavyBlue
                )
                TricolourAccentBar(height = 4.dp)
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = NavyBlue)
                    Text(
                        "App Access QR (tickets.anamnetworks.com)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                }
                QrCodeImage(content = DomainAppLinkRouter.APK_PORTAL_URL, sizeDp = 160.dp)
                Text(
                    text = DomainAppLinkRouter.APK_PORTAL_URL,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = IndianGreen,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showLiveQrScanner = true },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("qr_screen_scan_domain_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                    FilledTonalButton(
                        onClick = {
                            DomainAppLinkRouter.exportDomainQrPngToCache(
                                context = context,
                                url = DomainAppLinkRouter.APK_PORTAL_URL
                            ).onSuccess { png ->
                                onFeedback("Saved QR PNG: ${png.name}")
                                DomainAppLinkRouter.shareFileViaChooser(
                                    context = context,
                                    file = png,
                                    mimeType = "image/png",
                                    subject = "Access Highway Eye App: ${DomainAppLinkRouter.APK_PORTAL_URL}"
                                )
                            }.onFailure { onFeedback(it.message ?: "Unable to export QR PNG.") }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("qr_screen_share_domain_qr_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share QR")
                    }
                }
                OutlinedButton(
                    onClick = { onNavigateRoute("DOMAIN_APK_ACCESS") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("qr_screen_open_domain_button")
                ) {
                    Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("All tickets.anamnetworks.com QR Links & PDF Poster")
                }
            }
        }

        var customerWebQrMode by remember { mutableStateOf("raise") }
        val customerWebQrUrl = if (customerWebQrMode == "status") {
            DomainAppLinkRouter.CUSTOMER_TICKET_STATUS_QR_URL
        } else {
            DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL
        }
        val customerWebQrHeading = if (customerWebQrMode == "status") {
            "Customer Ticket Status Check QR Code"
        } else {
            "Customer Web Ticket QR Code"
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("customer_web_ticket_status_qr_card")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.ConfirmationNumber, contentDescription = null, tint = NavyBlue)
                    Text(
                        "Customer Web Ticket & Status QR",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = customerWebQrMode == "raise",
                        onClick = { customerWebQrMode = "raise" },
                        label = { Text("Web Ticket QR") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("qr_chip_customer_web_ticket")
                    )
                    FilterChip(
                        selected = customerWebQrMode == "status",
                        onClick = { customerWebQrMode = "status" },
                        label = { Text("Status Check QR") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("qr_chip_ticket_status_check")
                    )
                }
                QrCodeImage(content = customerWebQrUrl, sizeDp = 176.dp)
                Text(
                    text = customerWebQrHeading,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                Text(
                    text = customerWebQrUrl,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = IndianGreen,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            DomainAppLinkRouter.openUrlInBrowser(context, customerWebQrUrl)
                                .onFailure { onFeedback(it.message ?: "Unable to open portal.") }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("qr_open_web_ticket_portal_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Web")
                    }
                    Button(
                        onClick = { showLiveQrScanner = true },
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            DomainAppLinkRouter.exportDomainQrPngToCache(
                                context = context,
                                url = customerWebQrUrl,
                                title = "HIGHWAY EYE • $customerWebQrHeading"
                            ).onSuccess { png ->
                                DomainAppLinkRouter.shareFileViaChooser(
                                    context = context,
                                    file = png,
                                    mimeType = "image/png",
                                    subject = "$customerWebQrHeading: $customerWebQrUrl"
                                )
                            }.onFailure { onFeedback(it.message ?: "Unable to export PNG.") }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share PNG")
                    }
                    OutlinedButton(
                        onClick = {
                            DomainAppLinkRouter.exportDomainQrPdfPoster(
                                context = context,
                                url = customerWebQrUrl,
                                title = "HIGHWAY EYE • $customerWebQrHeading"
                            ).onSuccess { pdf ->
                                DomainAppLinkRouter.shareFileViaChooser(
                                    context = context,
                                    file = pdf,
                                    mimeType = "application/pdf",
                                    subject = "Print $customerWebQrHeading"
                                )
                            }.onFailure { onFeedback(it.message ?: "Unable to export PDF.") }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Print PDF")
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Linked WhatsApp Number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = profile.phone.ifBlank { "Not linked yet (needed for alerts & updates)" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { showWhatsAppPhoneDialog = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("qr_link_whatsapp_button")
                ) {
                    Text(if (profile.phone.isBlank()) "Link" else "Edit")
                }
            }
        }

        val supportMessage = remember(companyName, profile) {
            buildWhatsAppTicketMessage(
                companyName = companyName,
                customerName = profile.name,
                customerId = profile.employeeId,
                customerMobile = profile.phone,
                category = CustomerServiceCategory.INTERNET_NOT_WORKING.label,
                address = "",
                description = "Need support on my broadband / fiber connection."
            )
        }
        val waQrUrl = remember(whatsappSupportPhone, supportMessage) {
            buildWhatsAppTicketUrl(whatsappSupportPhone, supportMessage).ifBlank {
                "HIGHWAY_EYE_WA_TICKET|${normalizeWhatsAppDigits(whatsappSupportPhone)}|${profile.employeeId}|${profile.name}|${profile.phone}||${CustomerServiceCategory.INTERNET_NOT_WORKING.label}|Support complaint"
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = IndianGreenContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = IndianGreen)
                    Text(
                        "WhatsApp Ticket QR & Scanner",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OnIndianGreenContainer
                    )
                }
                QrCodeImage(content = waQrUrl, sizeDp = 160.dp)
                Text(
                    if (normalizeWhatsAppDigits(whatsappSupportPhone).length >= 8)
                        "Scan with WhatsApp Scanner or tap below to raise a complaint immediately."
                    else
                        "Customize Support WhatsApp No. inside Raise Ticket QR or scan any service QR below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnIndianGreenContainer
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showWhatsAppTicketQrDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("qr_screen_whatsapp_ticket_button")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp Ticket QR")
                    }
                    Button(
                        onClick = { showLiveQrScanner = true },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("qr_screen_scan_ticket_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                }
            }
        }

        if (profile.userRole == UserRole.ADMIN) {
            LaunchedEffect(Unit) {
                onRefreshCustomerQrDirectory()
            }
            var custNameInput by remember { mutableStateOf("") }
            var custMobileInput by remember { mutableStateOf("") }
            var custIdInput by remember { mutableStateOf("") }
            var custServiceIdInput by remember { mutableStateOf("") }
            var custAddressInput by remember { mutableStateOf("") }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().testTag("admin_customer_qr_card")
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Customer Portal QR (OTP Login)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        StatusBadge(text = "${customerQrDirectory.size} Customers")
                    }
                    Text(
                        "Generate a unique hashed QR pass opening tickets.anamnetworks.com/customer.html with Mobile OTP verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = custNameInput,
                        onValueChange = { custNameInput = it },
                        label = { Text("Customer Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_cust_qr_name_input")
                    )
                    OutlinedTextField(
                        value = custMobileInput,
                        onValueChange = { custMobileInput = it },
                        label = { Text("Registered Mobile (for OTP) *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_cust_qr_mobile_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = custIdInput,
                            onValueChange = { custIdInput = it },
                            label = { Text("Customer ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = custServiceIdInput,
                            onValueChange = { custServiceIdInput = it },
                            label = { Text("Service / Broadband ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("admin_cust_qr_service_id_input")
                        )
                    }
                    OutlinedTextField(
                        value = custAddressInput,
                        onValueChange = { custAddressInput = it },
                        label = { Text("Service Address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (custNameInput.trim().length < 2 || custMobileInput.count { it.isDigit() } < 10) {
                                onFeedback("Enter customer name and valid 10-digit mobile number.")
                            } else {
                                onGenerateCustomerPortalQr(
                                    custNameInput,
                                    custMobileInput,
                                    custIdInput,
                                    custServiceIdInput,
                                    custAddressInput
                                )
                            }
                        },
                        enabled = !isCustomerQrBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("admin_cust_qr_generate_button")
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isCustomerQrBusy) "Generating QR..." else "Generate Customer Portal QR")
                    }

                    generatedCustomerPortalQr?.takeIf { it.qrUrl.isNotBlank() }?.let { qr ->
                        var previewMode by remember(qr.qrUrl) { mutableStateOf("raise") }
                        val activePreviewUrl = if (previewMode == "status") {
                            DomainAppLinkRouter.buildCustomerStatusCheckQrUrl(customerQrUrl = qr.qrUrl)
                        } else {
                            qr.qrUrl
                        }
                        val previewTitle = if (previewMode == "status") {
                            "HIGHWAY EYE • ${qr.name} (${qr.customerId}) STATUS QR"
                        } else {
                            "HIGHWAY EYE • ${qr.name} (${qr.customerId})"
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "${qr.name} (${qr.customerId}) • ${qr.maskedMobile}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = IndianGreen
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilterChip(
                                    selected = previewMode == "raise",
                                    onClick = { previewMode = "raise" },
                                    label = { Text("Web Ticket QR") },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                )
                                FilterChip(
                                    selected = previewMode == "status",
                                    onClick = { previewMode = "status" },
                                    label = { Text("Status Check QR") },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                )
                            }
                            QrCodeImage(content = activePreviewUrl, sizeDp = 180.dp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = {
                                        DomainAppLinkRouter.exportDomainQrPngToCache(
                                            context = context,
                                            url = activePreviewUrl,
                                            title = previewTitle
                                        ).onSuccess { png ->
                                            DomainAppLinkRouter.shareFileViaChooser(
                                                context = context,
                                                file = png,
                                                mimeType = "image/png",
                                                subject = "$previewTitle - $activePreviewUrl"
                                            )
                                        }.onFailure { onFeedback(it.message ?: "Unable to export PNG.") }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("admin_cust_qr_share_button")
                                ) {
                                    Text("Share PNG")
                                }
                                OutlinedButton(
                                    onClick = {
                                        DomainAppLinkRouter.exportDomainQrPdfPoster(
                                            context = context,
                                            url = activePreviewUrl,
                                            title = previewTitle
                                        ).onSuccess { pdf ->
                                            DomainAppLinkRouter.shareFileViaChooser(
                                                context = context,
                                                file = pdf,
                                                mimeType = "application/pdf",
                                                subject = "Print Customer QR Poster - ${qr.name}"
                                            )
                                        }.onFailure { onFeedback(it.message ?: "Unable to export PDF.") }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("admin_cust_qr_pdf_button")
                                ) {
                                    Text("Print PDF")
                                }
                            }
                        }
                    }

                    customerQrDirectory.take(10).forEach { cust ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "${cust.name} (${cust.customerId})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Mobile: ${cust.maskedMobile.ifBlank { cust.mobile }} • Service ID: ${cust.serviceId.ifBlank { "N/A" }} • QR: ${cust.qrStatus}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { onRegenerateCustomerPortalQr(cust.docId) },
                                        enabled = !isCustomerQrBusy,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Text(if (cust.qrStatus == "ACTIVE") "Regenerate" else "Activate")
                                    }
                                    if (cust.qrStatus == "ACTIVE") {
                                        OutlinedButton(
                                            onClick = { onDeactivateCustomerPortalQr(cust.docId) },
                                            enabled = !isCustomerQrBusy,
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Text("Deactivate")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.STAFF) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = NavyBlue)
                        Spacer(Modifier.width(8.dp))
                        Text("Customer QR Pass Verification", style = MaterialTheme.typography.titleLarge)
                    }
                    OutlinedTextField(
                        value = scanInput,
                        onValueChange = { scanInput = it; verifyMessage = null },
                        label = { Text("Scan Live or Paste QR Code Payload") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("qr_verify_input")
                    )
                    OutlinedButton(
                        onClick = { showLiveQrScanner = true },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("qr_camera_scan_pass_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR with CameraX")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                if (profile.userRole == UserRole.ADMIN) {
                                    onVerifyCustomerQr(scanInput)
                                        .onSuccess { found ->
                                            verifiedProfile = found
                                            verifyMessage = if (found == null) "No matching customer found." else null
                                        }
                                        .onFailure { verifyMessage = it.localizedMessage }
                                } else {
                                    val parts = scanInput.trim().split("|")
                                    if (parts.size >= 5 && parts[0] == "HIGHWAY_EYE") {
                                        verifiedProfile = UserProfile(
                                            userId = parts[2],
                                            role = parts[1],
                                            employeeId = parts[3],
                                            name = parts[4],
                                            active = true
                                        )
                                        verifyMessage = null
                                    } else {
                                        verifyMessage = "Invalid Highway Eye QR format."
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("verify_qr_button")
                    ) { Text("Verify Customer Pass") }

                    if (customers.isNotEmpty() && profile.userRole == UserRole.ADMIN) {
                        Text(
                            "Registered Customers (${customers.size})",
                            style = MaterialTheme.typography.labelLarge
                        )
                        customers.take(5).forEach { cust ->
                            OutlinedButton(
                                onClick = {
                                    scanInput = "HIGHWAY_EYE|${cust.role}|${cust.userId}|${cust.employeeId}|${cust.name}"
                                    verifiedProfile = cust
                                },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("${cust.name} • ${cust.employeeId}")
                            }
                        }
                    }

                    verifiedProfile?.let { cust ->
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Verified: ${cust.name}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianGreen
                                )
                                Text("Pass ID: ${cust.employeeId} • Role: ${cust.role}")
                                if (cust.email.isNotBlank()) Text(cust.email)
                            }
                        }
                    }

                    verifyMessage?.let { msg ->
                        Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 50.dp)
                .testTag("logout_button")
        ) {
            Icon(Icons.Default.Logout, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.sign_out))
        }
    }

    if (showWhatsAppPhoneDialog) {
        var phoneInput by remember { mutableStateOf(profile.phone) }
        AlertDialog(
            onDismissRequest = { showWhatsAppPhoneDialog = false },
            title = { Text("Link WhatsApp Number") },
            text = {
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("WhatsApp Number (e.g. 919876543210)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (phoneInput.count { it.isDigit() } >= 8) {
                            onUpdateWhatsAppPhone(phoneInput)
                            showWhatsAppPhoneDialog = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showWhatsAppPhoneDialog = false }) { Text("Cancel") }
            }
        )
    }
}
