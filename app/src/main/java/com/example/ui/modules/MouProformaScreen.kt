package com.example.ui.modules

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import com.example.data.*
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.StatusRed
import java.util.Locale

private data class MouPackagePreset(
    val label: String,
    val packageType: String,
    val durationMonths: Int,
    val freeVisits: Int,
    val baseAmount: Double,
    val equipment: String,
    val scope: String
)

private val MOU_PRESETS = listOf(
    MouPackagePreset(
        label = "Yearly AMC",
        packageType = "Yearly AMC",
        durationMonths = 12,
        freeVisits = 4,
        baseAmount = 12000.0,
        equipment = "CCTV Cameras, DVR/NVR, PoE Switch & Networking",
        scope = "Preventive maintenance, camera cleaning & angle alignment, DVR/NVR recording health check, HDD check, cable/connector inspection, and network troubleshooting."
    ),
    MouPackagePreset(
        label = "Monthly AMC",
        packageType = "Monthly Maintenance",
        durationMonths = 1,
        freeVisits = 4,
        baseAmount = 1500.0,
        equipment = "CCTV Cameras, DVR/NVR & Wi-Fi/Router",
        scope = "Monthly preventive visit, live view verification, recording playback audit, connector tightening, and urgent breakdown support."
    ),
    MouPackagePreset(
        label = "New CCTV Install",
        packageType = "CCTV Installation & AMC",
        durationMonths = 12,
        freeVisits = 4,
        baseAmount = 35000.0,
        equipment = "IP/HD Cameras, NVR/DVR, HDD, PoE Switch, Rack & Cat6/Coax Cabling",
        scope = "Supply, installation, angle commissioning, mobile app live view setup, user training, and 12-month warranty/AMC service support."
    ),
    MouPackagePreset(
        label = "ISP / Fiber SLA",
        packageType = "Fiber & Networking SLA",
        durationMonths = 12,
        freeVisits = 4,
        baseAmount = 24000.0,
        equipment = "Fiber Drop, ONT/Router, Managed Switch & Access Points",
        scope = "Structured LAN/Fiber upkeep, outage restoration SLA, router/firewall configuration review, speed optimization, and proactive link monitoring."
    )
)

@Composable
fun MouProformaScreen(
    profile: UserProfile,
    companyName: String = "HIGHWAY EYE NETWORK",
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    var drafts by remember { mutableStateOf(MouProformaStorage.loadDrafts(context)) }

    var referenceNo by remember { mutableStateOf(generateMouReference()) }
    var agreementDate by remember { mutableStateOf(todayMouDate()) }
    var durationText by remember { mutableStateOf("12") }
    var jurisdiction by remember { mutableStateOf("Medak, Telangana") }

    var providerName by remember { mutableStateOf(companyName.ifBlank { "HIGHWAY EYE NETWORK" }) }
    var providerPhone by remember { mutableStateOf("+91 7300100108") }
    var providerEmail by remember { mutableStateOf("admin@anamnetworks.com") }
    var providerGstin by remember { mutableStateOf("") }

    var customerName by remember { mutableStateOf("") }
    var businessName by remember { mutableStateOf("") }
    var customerMobile by remember { mutableStateOf("") }
    var customerEmail by remember { mutableStateOf("") }
    var customerAddress by remember { mutableStateOf("") }
    var customerGstin by remember { mutableStateOf("") }

    var packageType by remember { mutableStateOf(MOU_PRESETS.first().packageType) }
    var equipmentDetails by remember { mutableStateOf(MOU_PRESETS.first().equipment) }
    var freeVisitsText by remember { mutableStateOf("4") }
    var radiusKmText by remember { mutableStateOf("10") }
    var scopeOfWork by remember { mutableStateOf(MOU_PRESETS.first().scope) }

    var baseAmountText by remember { mutableStateOf("12000") }
    var gstPercentText by remember { mutableStateOf("18") }
    var advancePaidText by remember { mutableStateOf("0") }
    var paymentTerms by remember { mutableStateOf("100% advance or 50% on signing and 50% upon handover/commissioning.") }
    var customClauses by remember { mutableStateOf("") }
    var providerSignatory by remember { mutableStateOf(profile.name.ifBlank { "Authorized Signatory" }) }
    var customerSignatory by remember { mutableStateOf("") }

    fun buildCurrentData(): MouProformaData = MouProformaData(
        referenceNo = referenceNo.trim().ifBlank { generateMouReference() },
        agreementDate = agreementDate.trim().ifBlank { todayMouDate() },
        effectiveDurationMonths = durationText.toIntOrNull()?.coerceIn(1, 120) ?: 12,
        jurisdiction = jurisdiction.trim().ifBlank { "Medak, Telangana" },
        providerName = providerName.trim().ifBlank { "HIGHWAY EYE NETWORK" },
        providerPhone = providerPhone.trim(),
        providerEmail = providerEmail.trim(),
        providerGstin = providerGstin.trim(),
        customerName = customerName.trim(),
        businessName = businessName.trim(),
        customerMobile = customerMobile.trim(),
        customerEmail = customerEmail.trim(),
        customerAddress = customerAddress.trim(),
        customerGstin = customerGstin.trim(),
        packageType = packageType.trim().ifBlank { "Yearly AMC" },
        equipmentDetails = equipmentDetails.trim(),
        freeVisitsPerMonth = freeVisitsText.toIntOrNull()?.coerceIn(0, 31) ?: 4,
        serviceRadiusKm = radiusKmText.toIntOrNull()?.coerceIn(1, 200) ?: 10,
        scopeOfWork = scopeOfWork.trim(),
        baseAmount = baseAmountText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
        gstPercent = gstPercentText.toDoubleOrNull()?.coerceIn(0.0, 28.0) ?: 18.0,
        advancePaid = advancePaidText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
        paymentTerms = paymentTerms.trim(),
        customClauses = customClauses.trim(),
        providerSignatory = providerSignatory.trim().ifBlank { "Authorized Signatory" },
        customerSignatory = customerSignatory.trim()
    )

    fun loadIntoForm(d: MouProformaData) {
        referenceNo = d.referenceNo
        agreementDate = d.agreementDate
        durationText = d.effectiveDurationMonths.toString()
        jurisdiction = d.jurisdiction
        providerName = d.providerName
        providerPhone = d.providerPhone
        providerEmail = d.providerEmail
        providerGstin = d.providerGstin
        customerName = d.customerName
        businessName = d.businessName
        customerMobile = d.customerMobile
        customerEmail = d.customerEmail
        customerAddress = d.customerAddress
        customerGstin = d.customerGstin
        packageType = d.packageType
        equipmentDetails = d.equipmentDetails
        freeVisitsText = d.freeVisitsPerMonth.toString()
        radiusKmText = d.serviceRadiusKm.toString()
        scopeOfWork = d.scopeOfWork
        baseAmountText = if (d.baseAmount % 1.0 == 0.0) d.baseAmount.toInt().toString() else d.baseAmount.toString()
        gstPercentText = if (d.gstPercent % 1.0 == 0.0) d.gstPercent.toInt().toString() else d.gstPercent.toString()
        advancePaidText = if (d.advancePaid % 1.0 == 0.0) d.advancePaid.toInt().toString() else d.advancePaid.toString()
        paymentTerms = d.paymentTerms
        customClauses = d.customClauses
        providerSignatory = d.providerSignatory
        customerSignatory = d.customerSignatory
    }

    val previewData = buildCurrentData()
    fun fmtInr(v: Double) = "₹${"%,.2f".format(Locale.US, v)}"

    fun validateCustomer(d: MouProformaData): Boolean {
        if (d.customerName.isBlank() && d.businessName.isBlank()) {
            onFeedback("Enter New Customer Name or Business Name before generating the MOU PDF.")
            return false
        }
        return true
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Hero card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = "MOU Agreement Proforma",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                        Text(
                            text = "MOU Agreement Proforma (PDF)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Text(
                        text = "Prepare a professional Memorandum of Understanding for new CCTV, Networking, or AMC customers and export or share as a ready-to-sign PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ref: $referenceNo",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        TextButton(
                            onClick = {
                                referenceNo = generateMouReference()
                                agreementDate = todayMouDate()
                                onFeedback("New MOU reference generated: $referenceNo")
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("mou_new_ref_btn")
                        ) {
                            Text("New Ref", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }

        // Package Presets
        item {
            Text("Quick Package Template", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MOU_PRESETS.forEach { preset ->
                    FilterChip(
                        selected = packageType == preset.packageType,
                        onClick = {
                            packageType = preset.packageType
                            durationText = preset.durationMonths.toString()
                            freeVisitsText = preset.freeVisits.toString()
                            baseAmountText = preset.baseAmount.toInt().toString()
                            equipmentDetails = preset.equipment
                            scopeOfWork = preset.scope
                        },
                        label = { Text(preset.label) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("mou_preset_${preset.label.lowercase().replace(" ", "_")}")
                    )
                }
            }
        }

        // New Customer Details
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("New Customer / Client Details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Customer / Contact Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mou_customer_name_input")
                    )
                    OutlinedTextField(
                        value = businessName,
                        onValueChange = { businessName = it },
                        label = { Text("Company / Shop / Site Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mou_business_name_input")
                    )
                    OutlinedTextField(
                        value = customerMobile,
                        onValueChange = { customerMobile = it },
                        label = { Text("Mobile Number") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth().testTag("mou_customer_mobile_input")
                    )
                    OutlinedTextField(
                        value = customerEmail,
                        onValueChange = { customerEmail = it },
                        label = { Text("Email Address") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth().testTag("mou_customer_email_input")
                    )
                    OutlinedTextField(
                        value = customerAddress,
                        onValueChange = { customerAddress = it },
                        label = { Text("Installation / Site Address") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("mou_customer_address_input")
                    )
                    OutlinedTextField(
                        value = customerGstin,
                        onValueChange = { customerGstin = it },
                        label = { Text("Customer GSTIN (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Agreement & Scope
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Agreement Terms & Scope", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = agreementDate,
                            onValueChange = { agreementDate = it },
                            label = { Text("Date") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = durationText,
                            onValueChange = { durationText = it.filter(Char::isDigit) },
                            label = { Text("Term (Mo)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.7f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = freeVisitsText,
                            onValueChange = { freeVisitsText = it.filter(Char::isDigit) },
                            label = { Text("Free Visits/Mo") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = radiusKmText,
                            onValueChange = { radiusKmText = it.filter(Char::isDigit) },
                            label = { Text("Radius (km)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = equipmentDetails,
                        onValueChange = { equipmentDetails = it },
                        label = { Text("Equipment / Cameras Covered") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = scopeOfWork,
                        onValueChange = { scopeOfWork = it },
                        label = { Text("Scope of Work") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customClauses,
                        onValueChange = { customClauses = it },
                        label = { Text("Custom Clauses / Special Notes (Optional)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Commercials & Live Calculation
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Commercial Proforma & GST", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = baseAmountText,
                            onValueChange = { baseAmountText = it },
                            label = { Text("Base Amount (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("mou_base_amount_input")
                        )
                        OutlinedTextField(
                            value = gstPercentText,
                            onValueChange = { gstPercentText = it },
                            label = { Text("GST %") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    OutlinedTextField(
                        value = advancePaidText,
                        onValueChange = { advancePaidText = it },
                        label = { Text("Advance Paid (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = paymentTerms,
                        onValueChange = { paymentTerms = it },
                        label = { Text("Payment Terms") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Subtotal", style = MaterialTheme.typography.bodySmall)
                                Text(fmtInr(previewData.baseAmount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("GST (${previewData.gstPercent}%)", style = MaterialTheme.typography.bodySmall)
                                Text(fmtInr(previewData.gstAmount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Grand Total", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(fmtInr(previewData.grandTotal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            if (previewData.advancePaid > 0.0) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Balance Due", style = MaterialTheme.typography.bodySmall)
                                    Text(fmtInr(previewData.balanceDue), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = IndianGreen)
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = providerSignatory,
                            onValueChange = { providerSignatory = it },
                            label = { Text("Provider Signatory") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customerSignatory,
                            onValueChange = { customerSignatory = it },
                            label = { Text("Client Signatory") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = providerGstin,
                        onValueChange = { providerGstin = it },
                        label = { Text("Provider GSTIN (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = jurisdiction,
                        onValueChange = { jurisdiction = it },
                        label = { Text("City / Jurisdiction") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val d = buildCurrentData()
                        if (!validateCustomer(d)) return@Button
                        drafts = MouProformaStorage.saveDraft(context, d)
                        MouProformaPdfExporter.openMouPdf(context, d)
                            .onSuccess { onFeedback("MOU PDF generated: ${d.referenceNo}") }
                            .onFailure { onFeedback(it.localizedMessage ?: "Unable to open MOU PDF.") }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("mou_generate_pdf_btn")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Generate PDF")
                    Spacer(Modifier.width(8.dp))
                    Text("Generate & View MOU PDF")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            val d = buildCurrentData()
                            if (!validateCustomer(d)) return@FilledTonalButton
                            drafts = MouProformaStorage.saveDraft(context, d)
                            MouProformaPdfExporter.shareMouPdf(context, d)
                                .onSuccess { onFeedback("Sharing MOU PDF ${d.referenceNo}...") }
                                .onFailure { onFeedback(it.localizedMessage ?: "Unable to share MOU PDF.") }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mou_share_pdf_btn")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share PDF", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share PDF")
                    }
                    OutlinedButton(
                        onClick = {
                            val d = buildCurrentData()
                            if (!validateCustomer(d)) return@OutlinedButton
                            drafts = MouProformaStorage.saveDraft(context, d)
                            MouProformaPdfExporter.shareMouPdf(context, d, targetPackage = "com.whatsapp")
                                .onFailure {
                                    MouProformaPdfExporter.shareMouPdf(context, d)
                                        .onFailure { err -> onFeedback(err.localizedMessage ?: "Unable to share on WhatsApp.") }
                                }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mou_whatsapp_pdf_btn")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = "WhatsApp PDF", modifier = Modifier.size(18.dp), tint = IndianGreen)
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp", color = IndianGreen)
                    }
                }

                OutlinedButton(
                    onClick = {
                        val d = buildCurrentData()
                        if (!validateCustomer(d)) return@OutlinedButton
                        drafts = MouProformaStorage.saveDraft(context, d)
                        onFeedback("Draft ${d.referenceNo} saved.")
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("mou_save_draft_btn")
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Save Draft", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Draft")
                }
            }
        }

        // Saved Drafts
        if (drafts.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text("Saved MOU Proformas (${drafts.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            items(drafts, key = { it.referenceNo }) { draft ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = draft.referenceNo,
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(draft.agreementDate, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(
                            text = draft.businessName.ifBlank { draft.customerName },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${draft.packageType} • ${draft.effectiveDurationMonths} mo • ${fmtInr(draft.grandTotal)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    loadIntoForm(draft)
                                    onFeedback("Loaded ${draft.referenceNo} into form.")
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Load") }
                            FilledTonalButton(
                                onClick = {
                                    MouProformaPdfExporter.openMouPdf(context, draft)
                                        .onFailure { onFeedback(it.localizedMessage ?: "Unable to open PDF.") }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Open PDF") }
                            TextButton(
                                onClick = {
                                    drafts = MouProformaStorage.deleteDraft(context, draft.referenceNo)
                                    onFeedback("Deleted ${draft.referenceNo}.")
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = StatusRed),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}
