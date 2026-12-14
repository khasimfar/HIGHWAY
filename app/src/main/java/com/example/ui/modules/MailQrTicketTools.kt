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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.CustomerServiceCategory
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.theme.*
import java.util.Locale

private val MAIL_REGEX =
    Regex("^[a-zA-Z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+$")

fun isValidSupportMailAddress(raw: String): Boolean {
    val clean = raw.trim().lowercase(Locale.US)
    return clean.length in 5..150 && !clean.contains("..") && MAIL_REGEX.matches(clean)
}

fun buildCustomerTicketMailSubject(companyName: String, category: String): String {
    val brand = companyName.ifBlank { "HIGHWAY EYE NETWORK" }
    val cat = category.ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label }
    return "New Service Ticket – $brand – $cat"
}

fun buildCustomerTicketMailBody(
    companyName: String,
    customerName: String,
    customerId: String,
    customerMobile: String,
    customerEmail: String,
    category: String,
    address: String,
    description: String
): String = buildString {
    appendLine("RAISE SERVICE TICKET - ${companyName.ifBlank { "HIGHWAY EYE NETWORK" }}")
    if (customerName.isNotBlank()) appendLine("Customer: ${customerName.trim()}")
    if (customerId.isNotBlank()) appendLine("Customer ID: ${customerId.trim()}")
    if (customerMobile.isNotBlank()) appendLine("Mobile: ${customerMobile.trim()}")
    if (customerEmail.isNotBlank()) appendLine("Customer Email: ${customerEmail.trim().lowercase(Locale.US)}")
    appendLine("Category: ${category.ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label }}")
    if (address.isNotBlank()) appendLine("Address: ${address.trim()}")
    append("Issue: ${description.trim().ifBlank { "Internet / fiber service issue reported via Mail QR" }}")
}

fun buildCustomerTicketMailtoUri(
    supportEmail: String,
    subject: String,
    body: String
): String {
    val cleanEmail = supportEmail.trim().lowercase(Locale.US).ifBlank { "admin@anamnetworks.com" }
    if (!isValidSupportMailAddress(cleanEmail)) return ""
    return "mailto:$cleanEmail?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
}

fun launchMailTicketIntent(
    context: Context,
    mailtoUri: String,
    onError: (String) -> Unit
) {
    if (mailtoUri.isBlank()) {
        onError("Enter a valid support email address first.")
        return
    }
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(mailtoUri))
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        onError("No email app found on this device. You can still raise a ticket in-app.")
    }
}

@Composable
fun MailTicketQrDialog(
    profile: UserProfile,
    companyName: String,
    defaultSupportEmail: String,
    mailTicketEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onProceedToInAppTicket: (ScannedQrTicketData) -> Unit,
    onOpenScanner: () -> Unit,
    onSaveAdminSupportEmail: ((String) -> Unit)? = null,
    onSendMailAndSyncTicket: ((
        customerName: String,
        customerMobile: String,
        customerEmail: String,
        address: String,
        category: String,
        description: String,
        emailSubject: String
    ) -> Unit)? = null,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val fallbackEmail = defaultSupportEmail.trim().lowercase(Locale.US).ifBlank { "admin@anamnetworks.com" }
    var supportEmail by remember(fallbackEmail) { mutableStateOf(fallbackEmail) }
    var customerSenderName by remember(profile.name, isAdmin) {
        mutableStateOf(if (isAdmin) "" else profile.name)
    }
    var customerSenderEmail by remember(profile.email, isAdmin) {
        mutableStateOf(if (isAdmin) "" else profile.email)
    }
    var selectedCategory by remember { mutableStateOf(CustomerServiceCategory.INTERNET_NOT_WORKING) }
    var categoryDropdownOpen by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var issueText by remember { mutableStateOf("Internet not working — please inspect my connection.") }

    val activeRecipientEmail = if (isAdmin) supportEmail.trim().lowercase(Locale.US) else fallbackEmail
    val subject = remember(companyName, selectedCategory) {
        buildCustomerTicketMailSubject(companyName, selectedCategory.label)
    }
    val effectiveCustName = customerSenderName.trim().ifBlank { profile.name }
    val effectiveCustEmail = customerSenderEmail.trim().lowercase(Locale.US)
        .ifBlank { if (isAdmin) "" else profile.email.trim().lowercase(Locale.US) }
    val body = remember(companyName, profile, effectiveCustName, effectiveCustEmail, selectedCategory, address, issueText) {
        buildCustomerTicketMailBody(
            companyName = companyName,
            customerName = effectiveCustName,
            customerId = if (isAdmin) "" else profile.employeeId,
            customerMobile = if (isAdmin) "" else profile.phone,
            customerEmail = effectiveCustEmail,
            category = selectedCategory.label,
            address = address,
            description = issueText
        )
    }
    val mailtoUri = remember(activeRecipientEmail, subject, body) {
        buildCustomerTicketMailtoUri(activeRecipientEmail, subject, body)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Email, contentDescription = null, tint = NavyBlue)
                Text("Customer Mail Ticket QR")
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
                if (!mailTicketEnabled) {
                    Surface(
                        color = SaffronContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Mail notifications are currently paused by Admin. Enable Mail Option in Admin Settings to send automated ticket alerts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSaffronContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Text(
                    "Scan this Mail QR or send an email below — synced customer emails automatically show inside Service Tickets.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (mailtoUri.isNotBlank()) {
                    QrCodeImage(
                        content = mailtoUri,
                        sizeDp = 188.dp,
                        modifier = Modifier.testTag("mail_ticket_qr_image")
                    )
                    Text(
                        "Mail To: $activeRecipientEmail • Auto-syncs every 15s",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = IndianGreen,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Surface(
                        color = StatusRedContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Enter a valid support email address (e.g. admin@anamnetworks.com) to generate the Mail QR.",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusRed,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (isAdmin) {
                    OutlinedTextField(
                        value = supportEmail,
                        onValueChange = { supportEmail = it },
                        label = { Text("Admin / Support Mail ID") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mail_qr_admin_email_input")
                    )
                    if (onSaveAdminSupportEmail != null) {
                        FilledTonalButton(
                            onClick = {
                                val clean = supportEmail.trim().lowercase(Locale.US)
                                if (isValidSupportMailAddress(clean)) {
                                    onSaveAdminSupportEmail(clean)
                                } else {
                                    onFeedback("Enter a valid email ID (e.g. admin@anamnetworks.com).")
                                }
                            },
                            enabled = isValidSupportMailAddress(supportEmail),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("mail_qr_save_admin_email_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Mail ID for All Customer QRs")
                        }
                    }
                    OutlinedTextField(
                        value = customerSenderName,
                        onValueChange = { customerSenderName = it },
                        label = { Text("Customer Name (if importing mail)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mail_qr_customer_name_input")
                    )
                    OutlinedTextField(
                        value = customerSenderEmail,
                        onValueChange = { customerSenderEmail = it },
                        label = { Text("Customer Mail ID (to show in their Tickets)") },
                        placeholder = { Text("customer@example.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mail_qr_customer_sender_email_input")
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Official Support Mail: $fallbackEmail",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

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

                if (onSendMailAndSyncTicket != null) {
                    Button(
                        onClick = {
                            onSendMailAndSyncTicket(
                                effectiveCustName,
                                profile.phone,
                                effectiveCustEmail,
                                address,
                                selectedCategory.label,
                                issueText,
                                subject
                            )
                            if (!isAdmin && mailtoUri.isNotBlank()) {
                                launchMailTicketIntent(context, mailtoUri, onFeedback)
                            }
                            onDismiss()
                        },
                        enabled = issueText.trim().length >= 3,
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("mail_qr_send_and_sync_button")
                    ) {
                        Icon(Icons.Default.MarkEmailRead, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isAdmin) "Log Customer Email to Service Tickets"
                            else "Send Mail & Show in Service Tickets",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Button(
                    onClick = { launchMailTicketIntent(context, mailtoUri, onFeedback) },
                    enabled = mailtoUri.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mail_qr_send_email_button")
                ) {
                    Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Email App Only", fontWeight = FontWeight.Bold)
                }

                FilledTonalButton(
                    onClick = {
                        if (mailtoUri.isBlank()) return@FilledTonalButton
                        DomainAppLinkRouter.exportDomainQrPngToCache(
                            context = context,
                            url = mailtoUri,
                            title = "MAIL TICKET QR • $activeRecipientEmail"
                        ).onSuccess { png ->
                            onFeedback("Saved Mail QR PNG: ${png.name}")
                            DomainAppLinkRouter.shareFileViaChooser(
                                context = context,
                                file = png,
                                mimeType = "image/png",
                                subject = "Customer Support Mail QR ($activeRecipientEmail)"
                            )
                        }.onFailure { onFeedback(it.message ?: "Unable to export Mail QR PNG.") }
                    },
                    enabled = mailtoUri.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mail_qr_share_png_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share / Print Mail QR PNG")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            onProceedToInAppTicket(
                                ScannedQrTicketData(
                                    rawPayload = mailtoUri,
                                    isMailtoUrl = true,
                                    supportEmail = activeRecipientEmail,
                                    customerId = profile.employeeId,
                                    customerName = profile.name,
                                    customerMobile = profile.phone,
                                    customerEmail = profile.email,
                                    address = address,
                                    category = selectedCategory,
                                    complaintText = issueText
                                )
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("mail_qr_raise_in_app_button")
                    ) {
                        Text("App Ticket (2 Photos)")
                    }
                    OutlinedButton(
                        onClick = onOpenScanner,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("mail_qr_switch_scanner_button")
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
