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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.dashboard.BroadbandBillingCycle
import com.example.ui.theme.*
import java.util.Locale

private val BB_PAYMENT_MODES = listOf("UPI", "CASH", "CARD", "BANK")

@Composable
fun BroadbandBillingPanel(
    profile: UserProfile,
    subscribers: List<RailwireSubscriber>,
    documents: List<GstDocument>,
    staffUsers: List<UserProfile>,
    companyConfig: CompanyConfig,
    isBusy: Boolean,
    onSaveSubscriber: (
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
    ) -> Unit,
    onAutoGenerateBills: (
        targetSubscribers: List<RailwireSubscriber>,
        cycle: BroadbandBillingCycle,
        existingDocs: List<GstDocument>,
        officeId: String,
        placeOfSupply: String,
        companyPrefix: String,
        creatorName: String
    ) -> Unit,
    onCollectPayment: (
        doc: GstDocument,
        subscriber: RailwireSubscriber?,
        amount: Double,
        paymentMode: String,
        collectorProfile: UserProfile,
        note: String
    ) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sym = companyConfig.currencySymbol.ifBlank { "₹" }
    val resolvedCircle = companyConfig.businessState.trim().let {
        if (it.isBlank() || it.equals("Delhi", ignoreCase = true)) "Telangana" else it
    }

    var selectedCycle by remember { mutableStateOf(BroadbandBillingCycle.MONTHLY) }
    var billFilter by remember { mutableStateOf("ALL") } // ALL | DUE | PAID
    var showAddSubDialog by remember { mutableStateOf(false) }
    var collectingDoc by remember { mutableStateOf<GstDocument?>(null) }
    var qrDoc by remember { mutableStateOf<GstDocument?>(null) }

    val broadbandDocs = remember(documents) {
        documents.filter {
            it.docType == GstDocumentType.BROADBAND_MONTHLY.name ||
                it.sourceCategory == "BROADBAND_SERVICE"
        }
    }
    val filteredDocs = remember(broadbandDocs, billFilter) {
        when (billFilter) {
            "DUE" -> broadbandDocs.filter { it.status != "CANCELLED" && it.balanceDue > 0.01 }
            "PAID" -> broadbandDocs.filter { it.status != "CANCELLED" && it.balanceDue <= 0.01 }
            else -> broadbandDocs
        }
    }

    val activeSubscribers = remember(subscribers) {
        subscribers.filter { it.connectionStatus != "TERMINATED" && it.connectionStatus != "SUSPENDED" }
    }
    val unpaidBills = remember(broadbandDocs) {
        broadbandDocs.filter { it.status != "CANCELLED" && it.balanceDue > 0.01 }
    }
    val pendingBalance = remember(unpaidBills) {
        unpaidBills.sumOf { it.balanceDue }
    }
    val staffNameByUid = remember(staffUsers) {
        staffUsers.associateBy({ it.userId }, { it.name })
    }

    fun matchSubscriberForDoc(doc: GstDocument): RailwireSubscriber? {
        val markerRegex = Regex("""\[BB_CYCLE:([^:\]]+):""")
        val subId = markerRegex.find(doc.notes)?.groupValues?.getOrNull(1)
        if (!subId.isNullOrBlank()) {
            subscribers.firstOrNull { it.id == subId }?.let { return it }
        }
        return subscribers.firstOrNull { sub ->
            (doc.partyPhone.isNotBlank() && sub.mobile == doc.partyPhone) ||
                sub.customerName.equals(doc.partyName, ignoreCase = true)
        }
    }

    val canGenerateBills = profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.ACCOUNTS

    qrDoc?.let { target ->
        UpiInvoiceQrDialog(
            doc = target,
            companyConfig = companyConfig,
            canRecordPayment = target.balanceDue > 0.01,
            isBusy = isBusy,
            onMarkPaid = { amt, mode ->
                onCollectPayment(target, matchSubscriberForDoc(target), amt, mode, profile, "UPI QR")
            },
            onDismiss = { qrDoc = null },
            onFeedback = onFeedback
        )
    }

    collectingDoc?.let { target ->
        val matchedSub = matchSubscriberForDoc(target)
        var amountText by remember(target.id) { mutableStateOf(String.format(Locale.US, "%.2f", target.balanceDue)) }
        var payMode by remember(target.id) { mutableStateOf("CASH") }
        var refNote by remember(target.id) { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { collectingDoc = null },
            title = { Text("Collect Broadband Payment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${target.partyName} • ${target.docNumber}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Total: $sym${bbFmt2(target.grandTotal)} | Paid: $sym${bbFmt2(target.paidAmount)} | Balance: $sym${bbFmt2(target.balanceDue)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Collector: ${profile.name} (${profile.employeeId.ifBlank { profile.userRole.name }})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Collection Amount ($sym)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bb_collect_amount_input")
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BB_PAYMENT_MODES.forEach { mode ->
                            FilterChip(
                                selected = payMode == mode,
                                onClick = { payMode = mode },
                                label = { Text(mode) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = refNote,
                        onValueChange = { refNote = it },
                        label = { Text("Receipt / UTR / Remarks (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bb_collect_note_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = amountText.toDoubleOrNull() ?: 0.0
                        if (amt <= 0.0) {
                            onFeedback("Enter a valid collection amount.")
                        } else {
                            onCollectPayment(target, matchedSub, amt, payMode, profile, refNote)
                            collectingDoc = null
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("bb_collect_confirm_btn")
                ) {
                    Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Collection")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { collectingDoc = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    if (showAddSubDialog) {
        var name by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var connId by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("Medak, Telangana") }
        var planName by remember { mutableStateOf("Fiber 50 Mbps") }
        var rentalText by remember { mutableStateOf("499") }
        var gstText by remember { mutableStateOf("18") }
        var officeId by remember { mutableStateOf("office_1") }
        var assignedUid by remember(staffUsers, profile.userId) {
            mutableStateOf(staffUsers.firstOrNull()?.userId ?: profile.userId)
        }

        AlertDialog(
            onDismissRequest = { showAddSubDialog = false },
            title = { Text("Add Broadband Subscriber") },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Customer Name *") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("bb_sub_name_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = mobile,
                                onValueChange = { mobile = it.filter { c -> c.isDigit() || c == '+' } },
                                label = { Text("Mobile") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = connId,
                                onValueChange = { connId = it },
                                label = { Text("Subscriber / Conn ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = planName,
                            onValueChange = { planName = it },
                            label = { Text("Plan Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = rentalText,
                                onValueChange = { rentalText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Monthly Rental ($sym) *") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("bb_sub_rental_input")
                            )
                            OutlinedTextField(
                                value = gstText,
                                onValueChange = { gstText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("GST %") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Installation Address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Office / Hub", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = officeId == "office_1",
                                onClick = { officeId = "office_1" },
                                label = { Text("Office 1 - Medak") },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                            FilterChip(
                                selected = officeId == "office_2",
                                onClick = { officeId = "office_2" },
                                label = { Text("Office 2 - Chegunta") },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                        if (staffUsers.isNotEmpty()) {
                            Text("Assigned Collecting Employee", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                staffUsers.forEach { st ->
                                    FilterChip(
                                        selected = assignedUid == st.userId,
                                        onClick = { assignedUid = st.userId },
                                        label = { Text(st.name) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val rental = rentalText.toDoubleOrNull() ?: 0.0
                        val gst = gstText.toDoubleOrNull() ?: 18.0
                        if (name.trim().length < 2) {
                            onFeedback("Enter subscriber name.")
                        } else if (rental <= 0.0) {
                            onFeedback("Enter monthly rental greater than 0.")
                        } else {
                            val lat = if (officeId == "office_2") ServiceChargePolicy.CHEGUNTA_HUB_LAT else ServiceChargePolicy.MEDAK_HUB_LAT
                            val lng = if (officeId == "office_2") ServiceChargePolicy.CHEGUNTA_HUB_LNG else ServiceChargePolicy.MEDAK_HUB_LNG
                            onSaveSubscriber(
                                null,
                                "",
                                connId.trim(),
                                connId.trim(),
                                "",
                                name.trim(),
                                mobile.trim(),
                                address.trim().ifBlank { "Medak, Telangana" },
                                lat,
                                lng,
                                planName.trim().ifBlank { "Broadband Plan" },
                                rental,
                                gst.coerceIn(0.0, 28.0),
                                "",
                                "",
                                "ACTIVE",
                                "DUE",
                                assignedUid,
                                officeId
                            )
                            showAddSubDialog = false
                        }
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("bb_sub_save_btn")
                ) { Text("Save Subscriber") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddSubDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "BROADBAND AUTO-BILLING • $resolvedCircle".uppercase(Locale.US),
                        style = MaterialTheme.typography.labelMedium,
                        color = Saffron
                    )
                    Text(
                        "1M / 3M / 6M / 12M Plans & Collection",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndianWhite
                    )
                    Text(
                        "Medak & Chegunta Hubs • Employees can collect & print receipts",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndianWhite.copy(alpha = 0.82f)
                    )
                    TricolourAccentBar()
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricCard("Active Subs", activeSubscribers.size.toString(), Icons.Default.Wifi, NavyBlue, Modifier.weight(1f))
                MetricCard("Unpaid Bills", unpaidBills.size.toString(), Icons.Default.Receipt, if (unpaidBills.isNotEmpty()) StatusRed else IndianGreen, Modifier.weight(1f))
                MetricCard("Pending", "$sym${bbFmt0(pendingBalance)}", Icons.Default.AccountBalanceWallet, Saffron, Modifier.weight(1f))
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Billing Cycle (${selectedCycle.currentPeriodKey()})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(
                            onClick = { showAddSubDialog = true },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("bb_add_subscriber_btn")
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Sub")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BroadbandBillingCycle.entries.forEach { cycle ->
                            FilterChip(
                                selected = selectedCycle == cycle,
                                onClick = { selectedCycle = cycle },
                                label = { Text("${cycle.shortLabel} (${cycle.months} Mo)") },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("bb_cycle_chip_${cycle.shortLabel}")
                            )
                        }
                    }
                    Text(
                        "Selected: ${selectedCycle.label} • Circle: $resolvedCircle • Next Renewal: ${selectedCycle.computeNextRenewalDate()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            onAutoGenerateBills(
                                activeSubscribers,
                                selectedCycle,
                                documents,
                                "office_1",
                                resolvedCircle,
                                companyConfig.invoicePrefix.ifBlank { "HEN" },
                                profile.name
                            )
                        },
                        enabled = !isBusy && canGenerateBills && activeSubscribers.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 50.dp)
                            .testTag("bb_auto_generate_bills_btn")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (canGenerateBills) "Auto-Generate ${selectedCycle.shortLabel} Bills (${activeSubscribers.size} Subs)"
                            else "Admin/Accounts Generates Bills"
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Broadband Bills (${filteredDocs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL" to "All", "DUE" to "Due (${unpaidBills.size})", "PAID" to "Paid").forEach { (k, label) ->
                    FilterChip(
                        selected = billFilter == k,
                        onClick = { billFilter = k },
                        label = { Text(label) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        if (filteredDocs.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Wifi,
                    title = "No Broadband Bills Yet",
                    subtitle = "Add active subscribers and tap Auto-Generate to create 1M, 3M, 6M, or 12M GST bills."
                )
            }
        } else {
            items(filteredDocs, key = { it.id }) { doc ->
                val isPaid = doc.balanceDue <= 0.01
                val collectorBadge = remember(doc.notes) {
                    Regex("""\[COLLECTED_BY:\s*([^\]]+)\]""").findAll(doc.notes).lastOrNull()?.groupValues?.getOrNull(1)
                }
                val cycleBadge = remember(doc.notes) {
                    Regex("""\[BB_CYCLE:[^:]+:([^:]+):([^\]]+)\]""").find(doc.notes)?.let {
                        "${it.groupValues[1]} • ${it.groupValues[2]}"
                    }
                }
                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    doc.partyName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${doc.docNumber}${cycleBadge?.let { " • $it" }.orEmpty()} • ${doc.placeOfSupply}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusBadge(text = if (isPaid) "PAID" else if (doc.paidAmount > 0.0) "PARTIAL" else "DUE")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Total: $sym${bbFmt2(doc.grandTotal)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text("Paid: $sym${bbFmt2(doc.paidAmount)}", style = MaterialTheme.typography.bodySmall, color = IndianGreen)
                            Text(
                                "Due: $sym${bbFmt2(doc.balanceDue)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isPaid) IndianGreen else StatusRed
                            )
                        }
                        if (!collectorBadge.isNullOrBlank()) {
                            Text(
                                "Collected: $collectorBadge",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (!isPaid && doc.status != "CANCELLED") {
                                Button(
                                    onClick = { collectingDoc = doc },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("bb_collect_payment_btn_${doc.docNumber}")
                                ) {
                                    Icon(Icons.Default.Payments, contentDescription = "Collect payment", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Collect Payment")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                                        .onSuccess { file ->
                                            BarcodeToolkit.printPdfFile(context, file, "Broadband Bill ${doc.docNumber}")
                                                .onFailure { onFeedback(it.message ?: "Print failed.") }
                                        }
                                        .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.Print, contentDescription = "Print bill", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Print")
                            }
                            OutlinedButton(
                                onClick = {
                                    BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                                        .onSuccess { file ->
                                            BarcodeToolkit.openPdfFile(context, file, "Bill ${doc.docNumber}")
                                                .onFailure { onFeedback("Saved PDF: ${file.name}") }
                                        }
                                        .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Open PDF", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF")
                            }
                            OutlinedButton(
                                onClick = {
                                    launchWhatsAppShareText(
                                        context = context,
                                        phone = doc.partyPhone,
                                        message = buildWhatsAppInvoiceMessage(companyConfig, doc),
                                        onError = onFeedback
                                    )
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share via WhatsApp", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("WA Bill")
                            }
                            OutlinedButton(
                                onClick = { qrDoc = doc },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = "Show UPI QR", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("UPI QR")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Subscribers (${subscribers.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        if (subscribers.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Text(
                        "No subscribers added yet. Tap 'Add Sub' above to register broadband customers for Medak & Chegunta.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(subscribers, key = { it.id }) { sub ->
                val assignedName = staffNameByUid[sub.assignedStaffUid].orEmpty()
                val officeLabel = if (sub.officeId == "office_2") "Chegunta" else "Medak"
                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(sub.customerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${sub.planName.ifBlank { "Broadband" }} • $sym${bbFmt0(sub.monthlyRental)}/mo (+${sub.gstRatePercent.toInt()}% GST)",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "$officeLabel${if (sub.renewalDate.isNotBlank()) " • Renew: ${sub.renewalDate}" else ""}${if (assignedName.isNotBlank()) " • Collector: $assignedName" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusBadge(text = sub.paymentStatus)
                            if (canGenerateBills && sub.monthlyRental > 0.0) {
                                TextButton(
                                    onClick = {
                                        onAutoGenerateBills(
                                            listOf(sub),
                                            selectedCycle,
                                            documents,
                                            sub.officeId.ifBlank { "office_1" },
                                            resolvedCircle,
                                            companyConfig.invoicePrefix.ifBlank { "HEN" },
                                            profile.name
                                        )
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("bb_gen_sub_bill_${sub.id}")
                                ) {
                                    Text("Gen ${selectedCycle.shortLabel}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun bbFmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
private fun bbFmt0(value: Double): String = String.format(Locale.US, "%.0f", value)
