package com.example.ui.modules

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.CustomerServiceCategory
import com.example.data.UserProfile
import com.example.ui.theme.*
import java.util.Locale

data class ScannedQrTicketData(
    val rawPayload: String = "",
    val isWhatsAppUrl: Boolean = false,
    val isMailtoUrl: Boolean = false,
    val whatsappPhone: String = "",
    val supportEmail: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val customerMobile: String = "",
    val customerEmail: String = "",
    val address: String = "",
    val category: CustomerServiceCategory = CustomerServiceCategory.INTERNET_NOT_WORKING,
    val complaintText: String = ""
)

fun normalizeWhatsAppDigits(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return when {
        digits.length == 10 -> "91$digits"
        else -> digits
    }
}

fun buildWhatsAppTicketMessage(
    companyName: String,
    customerName: String,
    customerId: String,
    customerMobile: String,
    category: String,
    address: String,
    description: String
): String = buildString {
    appendLine("RAISE SERVICE TICKET - ${companyName.ifBlank { "HIGHWAY EYE NETWORK" }}")
    if (customerName.isNotBlank()) appendLine("Customer: ${customerName.trim()}")
    if (customerId.isNotBlank()) appendLine("Customer ID: ${customerId.trim()}")
    if (customerMobile.isNotBlank()) appendLine("Mobile: ${customerMobile.trim()}")
    appendLine("Category: ${category.ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label }}")
    if (address.isNotBlank()) appendLine("Address: ${address.trim()}")
    append("Issue: ${description.trim().ifBlank { "Internet / fiber service issue reported via WhatsApp QR" }}")
}

fun buildWhatsAppTicketUrl(supportPhone: String, message: String): String {
    val digits = normalizeWhatsAppDigits(supportPhone)
    if (digits.length < 8) return ""
    return "https://wa.me/$digits?text=${Uri.encode(message)}"
}

fun buildWhatsAppShareUrl(phone: String, message: String): String {
    val digits = normalizeWhatsAppDigits(phone)
    val encoded = Uri.encode(message)
    return if (digits.length >= 8) {
        "https://wa.me/$digits?text=$encoded"
    } else {
        "https://wa.me/?text=$encoded"
    }
}

fun buildWhatsAppTicketStatusUpdateMessage(
    companyName: String,
    ticket: com.example.data.CustomerServiceTicket
): String = buildString {
    val brand = companyName.ifBlank { "HIGHWAY EYE NETWORK" }
    val statusText = ticket.status.replace('_', ' ').ifBlank { "IN PROGRESS" }
    appendLine("*$brand — Service Ticket Update*")
    appendLine("Ticket: ${ticket.ticketNumber.ifBlank { ticket.id }}")
    appendLine("Status: $statusText")
    if (ticket.customerName.isNotBlank()) appendLine("Customer: ${ticket.customerName}")
    if (ticket.category.isNotBlank()) appendLine("Category: ${ticket.category}")
    if (ticket.assignedStaffName.isNotBlank()) appendLine("Technician: ${ticket.assignedStaffName}")
    val dailyCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
    if (dailyCount > 0) appendLine("Daily Work Photos: $dailyCount uploaded")
    val latestNote = ticket.dailyWorkLogs.lastOrNull()
        ?: ticket.dailyWorkNotes.ifBlank { ticket.completionNotes }
    if (latestNote.isNotBlank()) appendLine("Progress: $latestNote")
    append("Track live status: https://www.anamnetworks.com/ticket")
}

fun buildWhatsAppLegacyTicketUpdateMessage(
    companyName: String,
    ticket: com.example.data.ServiceTicket
): String = buildString {
    val brand = companyName.ifBlank { "HIGHWAY EYE NETWORK" }
    val statusText = ticket.status.replace('_', ' ').ifBlank { "IN PROGRESS" }
    appendLine("*$brand — Field Job Update*")
    appendLine("Job: ${ticket.title.ifBlank { ticket.category }}")
    appendLine("Status: $statusText")
    if (ticket.customerName.isNotBlank()) appendLine("Customer: ${ticket.customerName}")
    if (ticket.assigneeName.isNotBlank()) appendLine("Technician: ${ticket.assigneeName}")
    val dailyCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
    if (dailyCount > 0) appendLine("Daily Work Photos: $dailyCount/30 uploaded")
    ticket.dailyWorkLogs.lastOrNull()?.let { appendLine("Latest Log: $it") }
    append("Portal: https://www.anamnetworks.com/ticket")
}

fun buildWhatsAppInvoiceMessage(
    companyConfig: com.example.data.CompanyConfig,
    doc: com.example.data.GstDocument
): String = buildString {
    val brand = companyConfig.companyName.ifBlank { "HIGHWAY EYE NETWORK" }
    val sym = companyConfig.currencySymbol.ifBlank { "₹" }
    val lines = com.example.data.GstBillingCalculator.decodeItems(doc.itemsJson)
    appendLine("*$brand — ${com.example.data.GstDocumentType.fromRaw(doc.docType).label}*")
    appendLine("Invoice No: ${doc.docNumber}")
    if (doc.partyName.isNotBlank()) appendLine("Customer: ${doc.partyName}")
    if (lines.isNotEmpty()) {
        appendLine("Items:")
        lines.take(6).forEach { line ->
            val code = line.barcode.ifBlank { line.sku }
            val qtyStr = if (line.qty % 1.0 == 0.0) line.qty.toLong().toString() else String.format(Locale.US, "%.2f", line.qty)
            appendLine("• ${line.name} [$code] x$qtyStr = $sym${String.format(Locale.US, "%.2f", line.lineTotal)}")
        }
        if (lines.size > 6) appendLine("+ ${lines.size - 6} more item(s)")
    }
    appendLine("Grand Total: $sym${String.format(Locale.US, "%.2f", doc.grandTotal)}")
    if (doc.balanceDue > 0.0) {
        appendLine("Balance Due: $sym${String.format(Locale.US, "%.2f", doc.balanceDue)}")
    } else {
        appendLine("Payment Status: PAID (${doc.paymentMode})")
    }
    if (companyConfig.upiId.isNotBlank() && doc.balanceDue > 0.0) {
        appendLine("Pay via UPI: ${companyConfig.upiId}")
    }
    append("View bills online: https://www.anamnetworks.com/bill")
}

fun buildWhatsAppDomainShareMessage(
    companyName: String,
    routeTitle: String,
    url: String
): String = buildString {
    val brand = companyName.ifBlank { "HIGHWAY EYE NETWORK" }
    appendLine("*$brand — App & Web Access*")
    appendLine("$routeTitle: $url")
    append("Open in Highway Eye app or browser (APK download & QR access).")
}

fun launchWhatsAppShareText(
    context: Context,
    phone: String,
    message: String,
    onError: (String) -> Unit
) {
    val cleanMsg = message.trim()
    if (cleanMsg.isBlank()) {
        onError("Nothing to share on WhatsApp.")
        return
    }
    val digits = normalizeWhatsAppDigits(phone)
    val pm = context.packageManager
    if (digits.length >= 8) {
        launchWhatsAppUrl(context, buildWhatsAppShareUrl(digits, cleanMsg), onError)
        return
    }
    for (pkg in listOf("com.whatsapp.w4b", "com.whatsapp")) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, cleanMsg)
            setPackage(pkg)
        }
        if (sendIntent.resolveActivity(pm) != null) {
            runCatching {
                context.startActivity(sendIntent)
                return
            }
        }
    }
    launchWhatsAppUrl(context, buildWhatsAppShareUrl("", cleanMsg), onError)
}

fun launchWhatsAppUrl(
    context: Context,
    waUrl: String,
    onError: (String) -> Unit
) {
    if (waUrl.isBlank()) {
        onError("Enter or configure a valid WhatsApp Support phone number first.")
        return
    }
    val uri = Uri.parse(waUrl)
    val pm = context.packageManager
    val candidates = listOf("com.whatsapp.w4b", "com.whatsapp")
    for (pkg in candidates) {
        val targeted = Intent(Intent.ACTION_VIEW, uri).setPackage(pkg)
        if (targeted.resolveActivity(pm) != null) {
            runCatching {
                context.startActivity(targeted)
                return
            }
        }
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }.onFailure {
        onError("WhatsApp Business is not available on this device.")
    }
}

fun launchWhatsAppAppDirect(
    context: Context,
    onError: (String) -> Unit
) {
    val pm = context.packageManager
    val intent = pm.getLaunchIntentForPackage("com.whatsapp.w4b")
        ?: pm.getLaunchIntentForPackage("com.whatsapp")
    if (intent != null) {
        runCatching { context.startActivity(intent) }
            .onFailure { onError("Unable to open WhatsApp Business.") }
    } else {
        onError("WhatsApp Business app is not installed on this device.")
    }
}

fun parseScannedTicketQr(raw: String): ScannedQrTicketData {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase(Locale.US)

    if (lower.startsWith("mailto:")) {
        val afterScheme = trimmed.substring(7)
        val recipient = afterScheme.substringBefore("?").trim().lowercase(Locale.US)
        val queryString = afterScheme.substringAfter("?", "")
        val queryParams = buildMap<String, String> {
            if (queryString.isNotBlank()) {
                queryString.split("&").forEach { pair ->
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val k = Uri.decode(pair.substring(0, eqIdx)).lowercase(Locale.US)
                        val v = Uri.decode(pair.substring(eqIdx + 1))
                        put(k, v)
                    }
                }
            }
        }
        val bodyText = queryParams["body"].orEmpty().trim()
        val subjectText = queryParams["subject"].orEmpty().trim()
        val lines = bodyText.lines()
        fun extractMailField(prefix: String): String = lines
            .firstOrNull { it.trim().startsWith(prefix, ignoreCase = true) }
            ?.substringAfter(":", "")
            ?.trim()
            .orEmpty()

        val catHint = extractMailField("Category").ifBlank { subjectText }
        val matchedCategory = CustomerServiceCategory.entries.firstOrNull {
            it.label.equals(catHint, ignoreCase = true) ||
                catHint.contains(it.label, ignoreCase = true)
        } ?: CustomerServiceCategory.INTERNET_NOT_WORKING

        return ScannedQrTicketData(
            rawPayload = trimmed,
            isMailtoUrl = true,
            supportEmail = recipient,
            customerId = extractMailField("Customer ID"),
            customerName = extractMailField("Customer"),
            customerMobile = extractMailField("Mobile"),
            customerEmail = extractMailField("Customer Email"),
            address = extractMailField("Address"),
            category = matchedCategory,
            complaintText = extractMailField("Issue").ifBlank {
                bodyText.ifBlank { subjectText.ifBlank { "Service ticket via Mail QR ($recipient)" } }
            }
        )
    }

    if (lower.startsWith("https://wa.me/") ||
        lower.startsWith("http://wa.me/") ||
        lower.startsWith("https://api.whatsapp.com/") ||
        lower.startsWith("whatsapp://")
    ) {
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val phoneFromQuery = uri?.getQueryParameter("phone").orEmpty()
        val phoneFromPath = uri?.lastPathSegment.orEmpty()
        val waDigits = normalizeWhatsAppDigits(phoneFromQuery.ifBlank { phoneFromPath })
        val textParam = uri?.getQueryParameter("text").orEmpty().trim()
        val lines = textParam.lines()
        fun extractField(prefix: String): String = lines
            .firstOrNull { it.trim().startsWith(prefix, ignoreCase = true) }
            ?.substringAfter(":", "")
            ?.trim()
            .orEmpty()

        val parsedCategoryLabel = extractField("Category")
        val matchedCategory = CustomerServiceCategory.entries.firstOrNull {
            it.label.equals(parsedCategoryLabel, ignoreCase = true) ||
                parsedCategoryLabel.contains(it.label, ignoreCase = true)
        } ?: CustomerServiceCategory.INTERNET_NOT_WORKING

        return ScannedQrTicketData(
            rawPayload = trimmed,
            isWhatsAppUrl = true,
            whatsappPhone = waDigits,
            customerId = extractField("Customer ID"),
            customerName = extractField("Customer"),
            customerMobile = extractField("Mobile").ifBlank { waDigits },
            address = extractField("Address"),
            category = matchedCategory,
            complaintText = extractField("Issue").ifBlank { textParam.ifBlank { "Ticket requested via WhatsApp QR ($waDigits)" } }
        )
    }

    if (trimmed.startsWith("HIGHWAY_EYE_WA_TICKET|")) {
        val parts = trimmed.split("|")
        val catLabel = parts.getOrNull(6).orEmpty()
        val matchedCategory = CustomerServiceCategory.entries.firstOrNull {
            it.label.equals(catLabel, ignoreCase = true)
        } ?: CustomerServiceCategory.INTERNET_NOT_WORKING
        return ScannedQrTicketData(
            rawPayload = trimmed,
            isWhatsAppUrl = false,
            whatsappPhone = normalizeWhatsAppDigits(parts.getOrNull(1).orEmpty()),
            customerId = parts.getOrNull(2).orEmpty(),
            customerName = parts.getOrNull(3).orEmpty(),
            customerMobile = parts.getOrNull(4).orEmpty(),
            address = parts.getOrNull(5).orEmpty(),
            category = matchedCategory,
            complaintText = parts.getOrNull(7).orEmpty().ifBlank { "Complaint scanned via Highway Eye Ticket QR" }
        )
    }

    if (trimmed.startsWith("HIGHWAY_EYE|")) {
        val parts = trimmed.split("|")
        return ScannedQrTicketData(
            rawPayload = trimmed,
            isWhatsAppUrl = false,
            customerId = parts.getOrNull(3).orEmpty(),
            customerName = parts.getOrNull(4).orEmpty(),
            complaintText = "Service request scanned from Customer Pass (${parts.getOrNull(3).orEmpty()})"
        )
    }

    return ScannedQrTicketData(
        rawPayload = trimmed,
        isWhatsAppUrl = false,
        complaintText = "Scanned QR Ticket Reference: ${trimmed.take(240)}"
    )
}

@Composable
fun WhatsAppTicketQrDialog(
    profile: UserProfile,
    companyName: String,
    defaultSupportPhone: String,
    onDismiss: () -> Unit,
    onProceedToInAppTicket: (ScannedQrTicketData) -> Unit,
    onOpenScanner: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    var supportPhone by remember(defaultSupportPhone) { mutableStateOf(defaultSupportPhone) }
    var selectedCategory by remember { mutableStateOf(CustomerServiceCategory.INTERNET_NOT_WORKING) }
    var categoryDropdownOpen by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var issueText by remember { mutableStateOf("Internet not working — please inspect my connection.") }

    val message = remember(companyName, profile, selectedCategory, address, issueText) {
        buildWhatsAppTicketMessage(
            companyName = companyName,
            customerName = profile.name,
            customerId = profile.employeeId,
            customerMobile = profile.phone,
            category = selectedCategory.label,
            address = address,
            description = issueText
        )
    }

    val waUrl = remember(supportPhone, message) {
        buildWhatsAppTicketUrl(supportPhone, message)
    }

    val qrContent = remember(waUrl, supportPhone, profile, selectedCategory, address, issueText) {
        waUrl.ifBlank {
            "HIGHWAY_EYE_WA_TICKET|${normalizeWhatsAppDigits(supportPhone)}|${profile.employeeId}|${profile.name}|${profile.phone}|$address|${selectedCategory.label}|$issueText"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCode2, contentDescription = null, tint = IndianGreen)
                Text("Raise Ticket by WhatsApp Business")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Scan this QR in WhatsApp Business Scanner (or tap Open WhatsApp Business) to raise a complaint directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                QrCodeImage(content = qrContent, sizeDp = 188.dp)

                if (waUrl.isBlank()) {
                    Surface(
                        color = SaffronContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Enter the official WhatsApp Business number below to turn this QR into a live WhatsApp Business chat link.",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSaffronContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    Text(
                        "WhatsApp Business QR Ready • +${normalizeWhatsAppDigits(supportPhone)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = IndianGreen,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = supportPhone,
                    onValueChange = { supportPhone = it },
                    label = { Text("WhatsApp Business No. (e.g. 919876543210)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_qr_support_phone_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "Internet" to CustomerServiceCategory.INTERNET_NOT_WORKING,
                        "CCTV" to CustomerServiceCategory.CCTV_CAMERA_PROBLEM,
                        "Networking" to CustomerServiceCategory.NETWORKING_PROBLEM
                    ).forEach { (shortLabel, cat) ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = cat
                                issueText = "${cat.label} — please assign technician."
                            },
                            label = { Text(shortLabel) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { categoryDropdownOpen = true },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Issue: ${selectedCategory.label}")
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

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Site Address / Landmark (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = issueText,
                    onValueChange = { issueText = it },
                    label = { Text("Complaint Summary") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { launchWhatsAppUrl(context, waUrl, onFeedback) },
                    enabled = waUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("whatsapp_qr_send_button")
                ) {
                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open WhatsApp Business & Send", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        val hiUrl = buildWhatsAppTicketUrl(supportPhone, "Hi")
                        launchWhatsAppUrl(context, hiUrl, onFeedback)
                    },
                    enabled = normalizeWhatsAppDigits(supportPhone).length >= 8,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("whatsapp_qr_say_hi_button")
                ) {
                    Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Start WhatsApp AI Assistant ('Hi')")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            onProceedToInAppTicket(
                                ScannedQrTicketData(
                                    rawPayload = qrContent,
                                    isWhatsAppUrl = waUrl.isNotBlank(),
                                    whatsappPhone = normalizeWhatsAppDigits(supportPhone),
                                    customerId = profile.employeeId,
                                    customerName = profile.name,
                                    customerMobile = profile.phone,
                                    address = address,
                                    category = selectedCategory,
                                    complaintText = issueText
                                )
                            )
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("whatsapp_qr_raise_in_app_button")
                    ) {
                        Text("App Ticket (2 Photos)")
                    }
                    OutlinedButton(
                        onClick = onOpenScanner,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("whatsapp_qr_switch_scanner_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scan QR")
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
fun ScannedQrTicketResultDialog(
    scanned: ScannedQrTicketData,
    defaultSupportPhone: String,
    companyName: String,
    profile: UserProfile,
    onDismiss: () -> Unit,
    onScanAgain: () -> Unit,
    onRaiseTicketInApp: (ScannedQrTicketData) -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val resolvedWaPhone = normalizeWhatsAppDigits(scanned.whatsappPhone.ifBlank { defaultSupportPhone })
    val waMessage = buildWhatsAppTicketMessage(
        companyName = companyName,
        customerName = scanned.customerName.ifBlank { profile.name },
        customerId = scanned.customerId.ifBlank { profile.employeeId },
        customerMobile = scanned.customerMobile.ifBlank { profile.phone },
        category = scanned.category.label,
        address = scanned.address,
        description = scanned.complaintText
    )
    val waUrl = if (scanned.isWhatsAppUrl && scanned.rawPayload.lowercase(Locale.US).startsWith("http")) {
        scanned.rawPayload
    } else {
        buildWhatsAppTicketUrl(resolvedWaPhone, waMessage)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = IndianGreen)
                Text("QR Scanned — Raise Ticket")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(
                    text = when {
                        scanned.isMailtoUrl -> "MAIL TICKET QR"
                        scanned.isWhatsAppUrl -> "WHATSAPP QR"
                        else -> "SERVICE QR"
                    }
                )
                if (scanned.isMailtoUrl && scanned.supportEmail.isNotBlank()) {
                    Text(
                        "Mail To: ${scanned.supportEmail}",
                        style = MaterialTheme.typography.labelMedium,
                        color = IndianGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (scanned.customerName.isNotBlank() || scanned.customerId.isNotBlank()) {
                    Text(
                        "Customer: ${scanned.customerName.ifBlank { profile.name }} (${scanned.customerId.ifBlank { profile.employeeId }})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    "Category: ${scanned.category.label}",
                    style = MaterialTheme.typography.labelLarge,
                    color = NavyBlue
                )
                if (scanned.address.isNotBlank()) {
                    Text("Address: ${scanned.address}", style = MaterialTheme.typography.bodySmall)
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = scanned.complaintText.ifBlank { scanned.rawPayload },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Button(
                    onClick = { onRaiseTicketInApp(scanned) },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("scanned_qr_raise_ticket_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Raise Ticket in App (2 Photos)", fontWeight = FontWeight.Bold)
                }
                if (scanned.isMailtoUrl && scanned.rawPayload.lowercase(Locale.US).startsWith("mailto:")) {
                    Button(
                        onClick = { launchMailTicketIntent(context, scanned.rawPayload, onFeedback) },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("scanned_qr_open_mail_button")
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Email App & Send", fontWeight = FontWeight.Bold)
                    }
                }
                if (waUrl.isNotBlank()) {
                    Button(
                        onClick = { launchWhatsAppUrl(context, waUrl, onFeedback) },
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("scanned_qr_open_whatsapp_button")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open WhatsApp Business & Send", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onScanAgain) { Text("Scan Again") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
