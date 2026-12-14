package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AuditLogEntry
import com.example.data.CompanyConfig
import com.example.data.OfficeLocationConfig
import com.example.data.UserProfile
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun OfficeGeofenceSettingsScreen(
    companyConfig: CompanyConfig,
    offices: List<OfficeLocationConfig>,
    auditLogs: List<AuditLogEntry>,
    isBusy: Boolean,
    onSaveCompanyConfig: (
        companyName: String,
        office1Address: String,
        office2Address: String,
        currencyCode: String,
        appLanguage: String,
        defaultTaxRatePercent: Double,
        businessGstin: String,
        businessState: String,
        billingMode: String,
        businessType: String,
        bankDetails: String,
        invoicePrefix: String,
        authorizedSignatory: String,
        upiId: String,
        anpId: String
    ) -> Unit,
    onSaveOfficeConfig: (
        officeKey: String,
        name: String,
        address: String,
        lat: Double,
        lng: Double,
        radiusMeters: Double
    ) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSaveMailSettings: (
        supportEmail: String,
        mailTicketEnabled: Boolean,
        customerConfirmationMailEnabled: Boolean
    ) -> Unit = { _, _, _ -> },
    onOpenMailQrDialog: () -> Unit = {},
    lastMailSyncAtMs: Long = 0L,
    onSyncMailNow: () -> Unit = {}
) {
    var compName by remember(companyConfig) { mutableStateOf(companyConfig.companyName) }
    var off1Addr by remember(companyConfig) { mutableStateOf(companyConfig.office1Address) }
    var off2Addr by remember(companyConfig) { mutableStateOf(companyConfig.office2Address) }
    var currency by remember(companyConfig) { mutableStateOf(companyConfig.currencyCode) }
    var language by remember(companyConfig) { mutableStateOf(companyConfig.appLanguage) }
    var stateName by remember(companyConfig) { mutableStateOf(companyConfig.businessState) }
    var bankDetails by remember(companyConfig) { mutableStateOf(companyConfig.bankDetails) }
    var signatory by remember(companyConfig) { mutableStateOf(companyConfig.authorizedSignatory) }
    var upiId by remember(companyConfig) { mutableStateOf(companyConfig.upiId) }
    var anpId by remember(companyConfig) { mutableStateOf(companyConfig.anpId) }
    var supportEmail by remember(companyConfig.supportEmail) {
        mutableStateOf(companyConfig.supportEmail.ifBlank { "admin@anamnetworks.com" })
    }
    var mailTicketEnabled by remember(companyConfig.mailTicketEnabled) {
        mutableStateOf(companyConfig.mailTicketEnabled)
    }
    var customerConfirmationMailEnabled by remember(companyConfig.customerConfirmationMailEnabled) {
        mutableStateOf(companyConfig.customerConfirmationMailEnabled)
    }
    var showAdminMailQrDialog by remember { mutableStateOf(false) }

    val office1 = offices.firstOrNull { it.officeKey == "office_1" } ?: OfficeLocationConfig(officeKey = "office_1")
    val office2 = offices.firstOrNull { it.officeKey == "office_2" } ?: OfficeLocationConfig(
        officeKey = "office_2",
        name = "Office 2 - Fiber Depot",
        address = "Regional Splicing & Dispatch Branch",
        latitude = 28.5355,
        longitude = 77.3910
    )

    var o1Name by remember(office1) { mutableStateOf(office1.name) }
    var o1Addr by remember(office1) { mutableStateOf(office1.address) }
    var o1Lat by remember(office1) { mutableStateOf(office1.latitude.toString()) }
    var o1Lng by remember(office1) { mutableStateOf(office1.longitude.toString()) }
    var o1Radius by remember(office1) { mutableStateOf(office1.radiusMeters.toInt().toString()) }

    var o2Name by remember(office2) { mutableStateOf(office2.name) }
    var o2Addr by remember(office2) { mutableStateOf(office2.address) }
    var o2Lat by remember(office2) { mutableStateOf(office2.latitude.toString()) }
    var o2Lng by remember(office2) { mutableStateOf(office2.longitude.toString()) }
    var o2Radius by remember(office2) { mutableStateOf(office2.radiusMeters.toInt().toString()) }

    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }

    if (showAdminMailQrDialog) {
        val cleanMail = supportEmail.trim().lowercase(Locale.US).ifBlank { "admin@anamnetworks.com" }
        MailTicketQrDialog(
            profile = UserProfile(
                name = compName.ifBlank { companyConfig.companyName },
                email = cleanMail,
                role = "ADMIN",
                employeeId = "ADM-01",
                active = true
            ),
            companyName = compName.ifBlank { companyConfig.companyName },
            defaultSupportEmail = cleanMail,
            mailTicketEnabled = mailTicketEnabled,
            onDismiss = { showAdminMailQrDialog = false },
            onProceedToInAppTicket = {
                showAdminMailQrDialog = false
                onOpenMailQrDialog()
            },
            onOpenScanner = {
                showAdminMailQrDialog = false
                onFeedback("Open Service Desk or Overview Scan QR to scan Customer Mail QRs.")
            },
            onSaveAdminSupportEmail = { savedEmail ->
                supportEmail = savedEmail
                onSaveMailSettings(savedEmail, mailTicketEnabled, customerConfirmationMailEnabled)
            },
            onFeedback = onFeedback
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().testTag("admin_mail_settings_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, tint = NavyBlue)
                            Text("Ticket Mail Option & Customer Mail QR", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        StatusBadge(text = if (mailTicketEnabled) "MAIL ON" else "MAIL PAUSED")
                    }
                    TricolourAccentBar()
                    Text(
                        "Configure the Admin ticket Mail ID (default admin@anamnetworks.com), enable/disable mail alerts, and generate Customer Mail QRs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val syncTimeLabel = remember(lastMailSyncAtMs) {
                        if (lastMailSyncAtMs > 0L) {
                            "Last synced ${SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date(lastMailSyncAtMs))}"
                        } else {
                            "Auto-sync active"
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "APK Mail ID Sync: Every 15s • $syncTimeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianGreen,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).testTag("admin_mail_sync_status_text")
                        )
                        TextButton(
                            onClick = onSyncMailNow,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("admin_sync_mail_now_button")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = "Sync Mail ID now", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sync Now")
                        }
                    }
                    OutlinedTextField(
                        value = supportEmail,
                        onValueChange = { supportEmail = it },
                        label = { Text("Admin / Support Ticket Mail ID") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_support_email_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Ticket Mail Option", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text("Send Admin alert email & enable Customer Mail QR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = mailTicketEnabled,
                            onCheckedChange = { mailTicketEnabled = it },
                            modifier = Modifier.testTag("admin_mail_option_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Customer Confirmation Email", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text("Email ticket ID confirmation to customer when raised", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = customerConfirmationMailEnabled,
                            onCheckedChange = { customerConfirmationMailEnabled = it },
                            enabled = mailTicketEnabled,
                            modifier = Modifier.testTag("admin_customer_mail_switch")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val clean = supportEmail.trim().lowercase(Locale.US)
                                if (!isValidSupportMailAddress(clean)) {
                                    onFeedback("Enter a valid support email address (e.g. admin@anamnetworks.com).")
                                } else {
                                    supportEmail = clean
                                    onSaveMailSettings(clean, mailTicketEnabled, customerConfirmationMailEnabled)
                                }
                            },
                            enabled = !isBusy && isValidSupportMailAddress(supportEmail),
                            colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_save_mail_settings_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Mail Option")
                        }
                        FilledTonalButton(
                            onClick = {
                                showAdminMailQrDialog = true
                                onOpenMailQrDialog()
                            },
                            enabled = isValidSupportMailAddress(supportEmail),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_generate_mail_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate Mail QR")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Company Profile & ANP Settings", style = MaterialTheme.typography.titleLarge)
                    TricolourAccentBar()
                    OutlinedTextField(
                        value = compName,
                        onValueChange = { compName = it },
                        label = { Text("Company Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("company_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = stateName, onValueChange = { stateName = it }, label = { Text("Operating State") }, singleLine = true, modifier = Modifier.weight(0.9f))
                        OutlinedTextField(value = anpId, onValueChange = { anpId = it }, label = { Text("RailWire ANP ID") }, singleLine = true, modifier = Modifier.weight(1.1f))
                    }
                    OutlinedTextField(value = upiId, onValueChange = { upiId = it }, label = { Text("Collection UPI ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bankDetails, onValueChange = { bankDetails = it }, label = { Text("Bank Name, A/C No & IFSC") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = signatory, onValueChange = { signatory = it }, label = { Text("Authorized Signatory Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = off1Addr,
                        onValueChange = { off1Addr = it },
                        label = { Text("Office 1 Address Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = off2Addr,
                        onValueChange = { off2Addr = it },
                        label = { Text("Office 2 Address Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("INR", "USD").forEach { code ->
                            FilterChip(
                                selected = currency == code,
                                onClick = { currency = code },
                                label = { Text(if (code == "INR") "INR (₹)" else "USD ($)") },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("English", "Hindi", "Bilingual").forEach { lang ->
                            FilterChip(
                                selected = language == lang,
                                onClick = { language = lang },
                                label = { Text(lang) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onSaveCompanyConfig(
                                compName,
                                off1Addr,
                                off2Addr,
                                currency,
                                language,
                                companyConfig.defaultTaxRatePercent,
                                companyConfig.businessGstin,
                                stateName,
                                companyConfig.billingMode,
                                companyConfig.businessType,
                                bankDetails,
                                companyConfig.invoicePrefix,
                                signatory,
                                upiId,
                                anpId
                            )
                        },
                        enabled = !isBusy && compName.trim().length >= 2,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("save_company_config_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Company Settings")
                    }
                }
            }
        }

        item {
            OfficeConfigEditorCard(
                title = "Office 1 GPS Geofence",
                name = o1Name,
                onName = { o1Name = it },
                address = o1Addr,
                onAddress = { o1Addr = it },
                lat = o1Lat,
                onLat = { o1Lat = it },
                lng = o1Lng,
                onLng = { o1Lng = it },
                radius = o1Radius,
                onRadius = { o1Radius = it },
                isBusy = isBusy,
                onSave = {
                    val latD = o1Lat.toDoubleOrNull()
                    val lngD = o1Lng.toDoubleOrNull()
                    val radD = o1Radius.toDoubleOrNull()
                    if (latD == null || lngD == null || radD == null) {
                        onFeedback("Enter valid Office 1 GPS coordinates and radius (20–5000m).")
                    } else {
                        onSaveOfficeConfig("office_1", o1Name, o1Addr, latD, lngD, radD)
                    }
                },
                onFeedback = onFeedback,
                buttonTag = "save_office_1_button"
            )
        }

        item {
            OfficeConfigEditorCard(
                title = "Office 2 GPS Geofence",
                name = o2Name,
                onName = { o2Name = it },
                address = o2Addr,
                onAddress = { o2Addr = it },
                lat = o2Lat,
                onLat = { o2Lat = it },
                lng = o2Lng,
                onLng = { o2Lng = it },
                radius = o2Radius,
                onRadius = { o2Radius = it },
                isBusy = isBusy,
                onSave = {
                    val latD = o2Lat.toDoubleOrNull()
                    val lngD = o2Lng.toDoubleOrNull()
                    val radD = o2Radius.toDoubleOrNull()
                    if (latD == null || lngD == null || radD == null) {
                        onFeedback("Enter valid Office 2 GPS coordinates and radius (20–5000m).")
                    } else {
                        onSaveOfficeConfig("office_2", o2Name, o2Addr, latD, lngD, radD)
                    }
                },
                onFeedback = onFeedback,
                buttonTag = "save_office_2_button"
            )
        }

        item {
            Text("Immutable Security & Audit Trail (${auditLogs.size})", style = MaterialTheme.typography.titleLarge)
        }

        if (auditLogs.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.History,
                    title = "No Audit Entries Yet",
                    subtitle = "Attendance, salary, billing, and office changes are recorded automatically."
                )
            }
        } else {
            items(auditLogs, key = { it.id }) { log ->
                Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(log.action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = NavyBlue)
                            StatusBadge(text = log.actorRole)
                        }
                        Text(log.summary, style = MaterialTheme.typography.bodySmall)
                        val ts = log.createdAt?.toDate()?.let { timeFmt.format(it) } ?: "Pending timestamp"
                        Text("${log.targetCollection}/${log.recordId} • $ts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficeConfigEditorCard(
    title: String,
    name: String,
    onName: (String) -> Unit,
    address: String,
    onAddress: (String) -> Unit,
    lat: String,
    onLat: (String) -> Unit,
    lng: String,
    onLng: (String) -> Unit,
    radius: String,
    onRadius: (String) -> Unit,
    isBusy: Boolean,
    onSave: () -> Unit,
    onFeedback: (String) -> Unit,
    buttonTag: String
) {
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
            OutlinedTextField(value = name, onValueChange = onName, label = { Text("Office Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = address, onValueChange = onAddress, label = { Text("Full Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = lat, onValueChange = onLat, label = { Text("Latitude") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = lng, onValueChange = onLng, label = { Text("Longitude") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = radius, onValueChange = onRadius, label = { Text("Radius (m)") }, singleLine = true, modifier = Modifier.weight(0.9f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocationCaptureButton(
                    label = "Set Current GPS",
                    onCaptured = { nLat, nLng, _ ->
                        onLat("%.6f".format(Locale.US, nLat))
                        onLng("%.6f".format(Locale.US, nLng))
                    },
                    onMessage = onFeedback,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onSave,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag(buttonTag)
                ) {
                    Text("Save Office")
                }
            }
        }
    }
}
