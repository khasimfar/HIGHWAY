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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.*
import com.example.ui.dashboard.BroadbandBillingCycle
import com.example.ui.theme.*
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun generateOfficeLoginId(officeId: String): String {
    val prefix = if (officeId == "office_2") "off2" else "off1"
    val suffix = 1000 + SecureRandom().nextInt(9000)
    return "${prefix}_$suffix"
}

private val BILL_DOC_TYPES = listOf(
    GstDocumentType.GST_TAX_INVOICE,
    GstDocumentType.NON_GST_INVOICE,
    GstDocumentType.RETAIL_INVOICE,
    GstDocumentType.INSTALLATION_INVOICE,
    GstDocumentType.EQUIPMENT_SALE,
    GstDocumentType.ESTIMATE_QUOTATION
)

private val PAYMENT_MODES = listOf("UPI", "CASH", "CARD", "BANK")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeBillingScreen(
    profile: UserProfile,
    products: List<BusinessProduct>,
    documents: List<GstDocument>,
    customerUsers: List<UserProfile>,
    staffUsers: List<UserProfile>,
    companyConfig: CompanyConfig,
    pendingProduct: BusinessProduct?,
    onConsumePendingProduct: () -> Unit,
    isBusy: Boolean,
    onSaveOrFinalizeBill: (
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
        usedFromStaffUid: String,
        usedFromStaffEmpId: String,
        usedFromStaffName: String,
        linkedTicketId: String,
        notes: String,
        companyPrefix: String,
        creatorName: String,
        onSaved: (GstDocument) -> Unit
    ) -> Unit,
    onRecordPayment: (doc: GstDocument, additionalPaid: Double, mode: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    stockProducts: List<StockProduct> = emptyList(),
    onCancelAndReverseBill: ((doc: GstDocument, officeId: String, reason: String) -> Unit)? = null,
    onSaveOrFinalizeBillAtOffice: ((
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
        usedFromStaffUid: String,
        usedFromStaffEmpId: String,
        usedFromStaffName: String,
        linkedTicketId: String,
        notes: String,
        companyPrefix: String,
        creatorName: String,
        officeId: String,
        discountAmount: Double,
        onSaved: (GstDocument) -> Unit
    ) -> Unit)? = null,
    broadbandSubscribers: List<RailwireSubscriber> = emptyList(),
    onSaveBroadbandSubscriber: ((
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
    ) -> Unit)? = null,
    onAutoGenerateBroadbandBills: ((
        targetSubscribers: List<RailwireSubscriber>,
        cycle: BroadbandBillingCycle,
        existingDocs: List<GstDocument>,
        officeId: String,
        placeOfSupply: String,
        companyPrefix: String,
        creatorName: String
    ) -> Unit)? = null,
    onCollectBroadbandPayment: ((
        doc: GstDocument,
        subscriber: RailwireSubscriber?,
        amount: Double,
        paymentMode: String,
        collectorProfile: UserProfile,
        note: String
    ) -> Unit)? = null,
    initialDocType: GstDocumentType? = null,
    onConsumeInitialDocType: () -> Unit = {}
) {
    val context = LocalContext.current
    val sym = companyConfig.currencySymbol

    if (profile.userRole == UserRole.CUSTOMER) {
        CustomerBillsOnlyList(
            documents = documents,
            companyConfig = companyConfig,
            onFeedback = onFeedback,
            modifier = modifier
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var docFilter by remember { mutableStateOf("ALL") }

    // Draft/Cart state
    var editingDocId by remember { mutableStateOf<String?>(null) }
    var docType by remember { mutableStateOf(GstDocumentType.GST_TAX_INVOICE) }
    var partyUid by remember { mutableStateOf("") }
    var partyName by remember { mutableStateOf("Walk-in Customer") }
    var partyPhone by remember { mutableStateOf("") }
    var partyGstin by remember { mutableStateOf("") }
    var partyAddress by remember { mutableStateOf("") }
    var placeOfSupply by remember(companyConfig.businessState) {
        val raw = companyConfig.businessState.trim()
        mutableStateOf(if (raw.isBlank() || raw.equals("Delhi", ignoreCase = true)) "Telangana" else raw)
    }
    var isInterState by remember { mutableStateOf(false) }

    var deductStoreStock by remember { mutableStateOf(true) }
    var stockStaffUid by remember(staffUsers, profile.userId) {
        mutableStateOf(profile.userId)
    }

    var barcodeInput by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var cartItems by remember { mutableStateOf<List<GstLineItem>>(emptyList()) }
    var discountMode by remember { mutableStateOf("FLAT") } // FLAT | PERCENT
    var discountInputText by remember { mutableStateOf("") }
    var paidAmountText by remember { mutableStateOf("") }
    var paymentMode by remember { mutableStateOf("UPI") }
    var notes by remember { mutableStateOf("") }
    var activeUpiQrDoc by remember { mutableStateOf<GstDocument?>(null) }
    var selectedOfficeId by remember { mutableStateOf("office_1") }
    var cancelTargetDoc by remember { mutableStateOf<GstDocument?>(null) }
    var cancelReason by remember { mutableStateOf("") }

    // CCTV Material Purchase — Customer Portal Login generation
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var generateCustomerLogin by remember { mutableStateOf(false) }
    var portalLoginId by remember { mutableStateOf(generateOfficeLoginId("office_1")) }
    var portalPassword by remember { mutableStateOf(generateAmcPassword()) }
    var isCreatingPortalLogin by remember { mutableStateOf(false) }
    var createdBillLoginInfo by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var createdBillLoginPhone by remember { mutableStateOf("") }
    var createdBillLoginDocNumber by remember { mutableStateOf("") }
    var createdBillLoginDoc by remember { mutableStateOf<GstDocument?>(null) }

    LaunchedEffect(selectedOfficeId) {
        val wantedPrefix = if (selectedOfficeId == "office_2") "off2_" else "off1_"
        if (portalLoginId.startsWith("off1_") || portalLoginId.startsWith("off2_")) {
            val digits = portalLoginId.substringAfter("_")
            portalLoginId = wantedPrefix + digits
        }
    }

    createdBillLoginInfo?.let { (officeLabel, loginId, pass) ->
        val shareText = """
            ${companyConfig.companyName} — CCTV Material Purchase Login
            Bill No: $createdBillLoginDocNumber
            Purchase Office: $officeLabel
            Login ID: $loginId
            Password: $pass
            Portal: ${DomainAppLinkRouter.CUSTOMER_PORTAL_URL}
            Log in using this ID & Password to raise your New CCTV Installation ticket.
        """.trimIndent()
        AlertDialog(
            onDismissRequest = { createdBillLoginInfo = null },
            title = { Text("Customer Portal Login Ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Credentials have been printed on Bill PDF ($createdBillLoginDocNumber). Share them with the customer so they can log in and raise a New CCTV Installation ticket.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Office: $officeLabel", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text("Login ID: $loginId", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            Text("Password: $pass", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    createdBillLoginDoc?.let { printableDoc ->
                        OutlinedButton(
                            onClick = {
                                BarcodeToolkit.exportGstDocumentPdf(context, printableDoc, companyConfig)
                                    .onSuccess { file ->
                                        BarcodeToolkit.printPdfFile(context, file, "Invoice ${printableDoc.docNumber}")
                                            .onFailure { onFeedback(it.message ?: "Print failed.") }
                                    }
                                    .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("bill_login_print_btn")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = "Print invoice", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Print")
                        }
                    }
                    Button(
                        onClick = {
                            launchWhatsAppShareText(
                                context = context,
                                phone = createdBillLoginPhone,
                                message = shareText,
                                onError = onFeedback
                            )
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("bill_login_wa_share_btn")
                    ) { Text("WhatsApp") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(shareText))
                            onFeedback("Login ID & Password copied!")
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("bill_login_copy_btn")
                    ) { Text("Copy") }
                    TextButton(
                        onClick = { createdBillLoginInfo = null },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("Done") }
                }
            }
        )
    }

    val liveStockById = remember(stockProducts) { stockProducts.associateBy { it.id } }
    val legacyStockById = remember(products) { products.associateBy { it.id } }
    fun availableStockFor(productId: String): Pair<Double, Double> {
        val sp = liveStockById[productId]
        if (sp != null) return sp.balanceAt(selectedOfficeId) to sp.minStockAlert
        val bp = legacyStockById[productId]
        return (bp?.currentStock ?: 0.0) to (bp?.minStockThreshold ?: 0.0)
    }

    cancelTargetDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { cancelTargetDoc = null },
            title = { Text("Cancel ${target.docNumber} & Reverse Stock?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This marks the bill as CANCELLED and atomically reverses its stock movement at ${StockDefaultShops.labelFor(selectedOfficeId)}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = cancelReason,
                        onValueChange = { cancelReason = it },
                        label = { Text("Cancellation Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("billing_cancel_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val r = cancelReason.trim().ifBlank { "Admin cancellation" }
                        onCancelAndReverseBill?.invoke(target, selectedOfficeId, r)
                        cancelTargetDoc = null
                        cancelReason = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("billing_confirm_cancel_button")
                ) { Text("Cancel & Reverse") }
            },
            dismissButton = {
                TextButton(
                    onClick = { cancelTargetDoc = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Keep Bill") }
            }
        )
    }

    activeUpiQrDoc?.let { targetDoc ->
        UpiInvoiceQrDialog(
            doc = targetDoc,
            companyConfig = companyConfig,
            canRecordPayment = true,
            isBusy = isBusy,
            onMarkPaid = { amt, mode -> onRecordPayment(targetDoc, amt, mode) },
            onDismiss = { activeUpiQrDoc = null },
            onFeedback = onFeedback
        )
    }

    fun recomputeCartItem(prod: BusinessProduct, newQty: Double, currentType: GstDocumentType, interState: Boolean): GstLineItem {
        return GstBillingCalculator.computeLine(
            productId = prod.id,
            sku = prod.sku,
            name = prod.name,
            hsnSac = prod.hsnCode,
            qty = newQty,
            unit = prod.unit,
            rate = prod.sellingPrice,
            discountPercent = 0.0,
            gstRatePercent = prod.gstRatePercent,
            isInterState = interState,
            taxEnabled = currentType.defaultGstEnabled,
            barcode = prod.barcode.ifBlank { prod.sku }
        )
    }

    fun addOrIncrementProduct(prod: BusinessProduct) {
        val bc = prod.barcode.ifBlank { prod.sku }
        val existingIdx = cartItems.indexOfFirst {
            (it.productId.isNotBlank() && it.productId == prod.id) ||
                (bc.isNotBlank() && it.barcode.equals(bc, ignoreCase = true))
        }
        cartItems = if (existingIdx >= 0) {
            cartItems.mapIndexed { idx, line ->
                if (idx == existingIdx) {
                    GstBillingCalculator.computeLine(
                        productId = line.productId,
                        sku = line.sku,
                        name = line.name,
                        hsnSac = line.hsnSac,
                        qty = line.qty + 1.0,
                        unit = line.unit,
                        rate = line.rate,
                        discountPercent = line.discountPercent,
                        gstRatePercent = prod.gstRatePercent,
                        isInterState = isInterState,
                        taxEnabled = docType.defaultGstEnabled,
                        barcode = line.barcode
                    )
                } else line
            }
        } else {
            cartItems + recomputeCartItem(prod, 1.0, docType, isInterState)
        }
    }

    fun recomputeAllLines(newType: GstDocumentType, interState: Boolean) {
        val prodById = products.associateBy { it.id }
        cartItems = cartItems.map { line ->
            val gst = prodById[line.productId]?.gstRatePercent
                ?: if (line.gstRatePercent > 0.0) line.gstRatePercent else companyConfig.defaultTaxRatePercent
            GstBillingCalculator.computeLine(
                productId = line.productId,
                sku = line.sku,
                name = line.name,
                hsnSac = line.hsnSac,
                qty = line.qty,
                unit = line.unit,
                rate = line.rate,
                discountPercent = line.discountPercent,
                gstRatePercent = gst,
                isInterState = interState,
                taxEnabled = newType.defaultGstEnabled,
                barcode = line.barcode
            )
        }
    }

    LaunchedEffect(pendingProduct?.id) {
        if (pendingProduct != null) {
            selectedTab = 0
            addOrIncrementProduct(pendingProduct)
            onFeedback("Added ${pendingProduct.name} (${pendingProduct.barcode.ifBlank { pendingProduct.sku }}) to bill.")
            onConsumePendingProduct()
        }
    }

    LaunchedEffect(initialDocType) {
        if (initialDocType != null) {
            selectedTab = 0
            editingDocId = null
            docType = initialDocType
            onConsumeInitialDocType()
        }
    }

    if (showScanner) {
        CameraXQrScannerDialog(
            title = "Scan Item Barcode to Add to Bill",
            enableAllBarcodes = true,
            allowGalleryPick = true,
            onDismiss = { showScanner = false },
            onScanned = { raw ->
                showScanner = false
                val code = raw.trim()
                val match = BarcodeToolkit.lookupProductByBarcode(products, code)
                if (match != null) {
                    addOrIncrementProduct(match)
                    onFeedback("Added ${match.name} ($code) to bill.")
                } else {
                    barcodeInput = code
                    onFeedback("No catalog item found for barcode \"$code\".")
                }
            }
        )
    }

    val taxableTotal = remember(cartItems) { GstBillingCalculator.round2(cartItems.sumOf { it.taxableAmount }) }
    val cgstTotal = remember(cartItems) { GstBillingCalculator.round2(cartItems.sumOf { it.cgst }) }
    val sgstTotal = remember(cartItems) { GstBillingCalculator.round2(cartItems.sumOf { it.sgst }) }
    val igstTotal = remember(cartItems) { GstBillingCalculator.round2(cartItems.sumOf { it.igst }) }
    val subTotalBeforeDiscount = GstBillingCalculator.round2(taxableTotal + cgstTotal + sgstTotal + igstTotal)
    val parsedDiscountRaw = discountInputText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val discountAmount = GstBillingCalculator.round2(
        when (discountMode) {
            "PERCENT" -> (subTotalBeforeDiscount * (parsedDiscountRaw.coerceIn(0.0, 100.0) / 100.0))
            else -> parsedDiscountRaw.coerceAtMost(subTotalBeforeDiscount)
        }
    )
    val rawGrand = GstBillingCalculator.round2((subTotalBeforeDiscount - discountAmount).coerceAtLeast(0.0))
    val roundOff = GstBillingCalculator.computeRoundOff(rawGrand)
    val grandTotal = GstBillingCalculator.round2((rawGrand + roundOff).coerceAtLeast(0.0))
    val livePaidAmount = GstBillingCalculator.round2((paidAmountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, grandTotal))
    val liveBalanceAmount = GstBillingCalculator.round2((grandTotal - livePaidAmount).coerceAtLeast(0.0))

    val filteredDocs = remember(documents, docFilter) {
        when (docFilter) {
            "FINALIZED" -> documents.filter { it.status == "FINALIZED" }
            "DRAFT" -> documents.filter { it.status == "DRAFT" }
            "CANCELLED" -> documents.filter { it.status == "CANCELLED" }
            else -> documents
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("New Bill (${cartItems.size})") },
                modifier = Modifier.testTag("tab_new_barcode_bill")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Invoices (${documents.size})") },
                modifier = Modifier.testTag("tab_saved_invoices")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Broadband") },
                modifier = Modifier.testTag("tab_broadband_billing")
            )
        }

        when (selectedTab) {
            0 -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("barcode_billing_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Scan or Enter Item Barcode",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Button(
                                    onClick = { showScanner = true },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("billing_scan_barcode_button")
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan")
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = barcodeInput,
                                    onValueChange = { barcodeInput = it },
                                    label = { Text("Barcode or SKU") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("billing_barcode_input")
                                )
                                FilledTonalButton(
                                    onClick = {
                                        val match = BarcodeToolkit.lookupProductByBarcode(products, barcodeInput)
                                        if (match != null) {
                                            addOrIncrementProduct(match)
                                            barcodeInput = ""
                                            onFeedback("Added ${match.name} to bill.")
                                        } else {
                                            onFeedback("No catalog product matched \"$barcodeInput\".")
                                        }
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 52.dp)
                                        .testTag("billing_add_barcode_button")
                                ) {
                                    Text("Add")
                                }
                            }

                            if (products.isNotEmpty()) {
                                Text("Quick Catalog Add (Live Stock)", style = MaterialTheme.typography.labelLarge)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    products.forEach { prod ->
                                        val (availQty, _) = availableStockFor(prod.id)
                                        AssistChip(
                                            onClick = { addOrIncrementProduct(prod) },
                                            label = {
                                                Text("${prod.name} • ${StockCalculator.formatQty(availQty)} ${prod.unit} ($sym${fmt2(prod.sellingPrice)})")
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Bill Type & Customer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BILL_DOC_TYPES.forEach { dt ->
                                    FilterChip(
                                        selected = docType == dt,
                                        onClick = {
                                            docType = dt
                                            recomputeAllLines(dt, isInterState)
                                        },
                                        label = { Text(dt.label) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            if (customerUsers.isNotEmpty()) {
                                Text("Select Registered Customer (Optional)", style = MaterialTheme.typography.labelMedium)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = partyUid.isBlank(),
                                        onClick = {
                                            partyUid = ""
                                            partyName = "Walk-in Customer"
                                        },
                                        label = { Text("Walk-in") },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                    customerUsers.forEach { cust ->
                                        FilterChip(
                                            selected = partyUid == cust.userId,
                                            onClick = {
                                                partyUid = cust.userId
                                                partyName = cust.name
                                                if (cust.phone.isNotBlank()) partyPhone = cust.phone
                                            },
                                            label = { Text(cust.name) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = partyName,
                                    onValueChange = { partyName = it },
                                    label = { Text("Customer Name *") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .testTag("billing_customer_name_input")
                                )
                                OutlinedTextField(
                                    value = partyPhone,
                                    onValueChange = { partyPhone = it },
                                    label = { Text("Phone") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.weight(0.9f)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = partyGstin,
                                    onValueChange = { partyGstin = it.uppercase(Locale.US) },
                                    label = { Text("Customer GSTIN") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = placeOfSupply,
                                    onValueChange = { placeOfSupply = it },
                                    label = { Text("Place of Supply") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Inter-state IGST", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = isInterState,
                                    onCheckedChange = {
                                        isInterState = it
                                        recomputeAllLines(docType, it)
                                    }
                                )
                            }

                            Text("Shop Location", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StockDefaultShops.SHOPS.forEach { (id, label) ->
                                    FilterChip(
                                        selected = selectedOfficeId == id,
                                        onClick = { selectedOfficeId = id },
                                        label = { Text(label) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = deductStoreStock,
                                    onClick = { deductStoreStock = true },
                                    label = { Text("From Central Store") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                )
                                FilterChip(
                                    selected = !deductStoreStock,
                                    onClick = { deductStoreStock = false },
                                    label = { Text("From Staff Held Kit") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                )
                            }

                            if (!deductStoreStock) {
                                val staffChoices = if (profile.userRole == UserRole.ADMIN) {
                                    staffUsers.ifEmpty { listOf(profile) }
                                } else {
                                    listOf(profile)
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    staffChoices.forEach { st ->
                                        FilterChip(
                                            selected = stockStaffUid == st.userId,
                                            onClick = { stockStaffUid = st.userId },
                                            label = { Text("${st.name} (${st.employeeId})") },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (cartItems.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Default.ShoppingCart,
                            title = "Bill Cart is Empty",
                            subtitle = "Scan an item barcode or enter its barcode / SKU above to auto-fill price & GST."
                        )
                    }
                } else {
                    items(cartItems, key = { "${it.productId}_${it.barcode}_${it.name}" }) { line ->
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(line.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "BC: ${line.barcode.ifBlank { line.sku }} • HSN ${line.hsnSac} • $sym${fmt2(line.rate)} + ${line.gstRatePercent.toInt()}% GST",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        if (line.productId.isNotBlank()) {
                                            val (availQty, minQty) = availableStockFor(line.productId)
                                            val badgeBg = when {
                                                availQty <= 0.0 -> MaterialTheme.colorScheme.errorContainer
                                                minQty > 0.0 && availQty <= minQty -> MaterialTheme.colorScheme.tertiaryContainer
                                                else -> MaterialTheme.colorScheme.secondaryContainer
                                            }
                                            val badgeFg = when {
                                                availQty <= 0.0 -> MaterialTheme.colorScheme.onErrorContainer
                                                minQty > 0.0 && availQty <= minQty -> MaterialTheme.colorScheme.onTertiaryContainer
                                                else -> MaterialTheme.colorScheme.onSecondaryContainer
                                            }
                                            val stockLabel = when {
                                                availQty <= 0.0 -> "Out of Stock (0 ${line.unit})"
                                                minQty > 0.0 && availQty <= minQty -> "Low Stock: ${StockCalculator.formatQty(availQty)} ${line.unit}"
                                                else -> "Available: ${StockCalculator.formatQty(availQty)} ${line.unit}"
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = stockLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeFg,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        "$sym${fmt2(line.lineTotal)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = NavyBlue
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val nextQty = line.qty - 1.0
                                                cartItems = if (nextQty <= 0.0) {
                                                    cartItems.filterNot { it == line }
                                                } else {
                                                    cartItems.map {
                                                        if (it == line) GstBillingCalculator.computeLine(
                                                            it.productId, it.sku, it.name, it.hsnSac,
                                                            nextQty, it.unit, it.rate, it.discountPercent,
                                                            it.gstRatePercent, isInterState, docType.defaultGstEnabled, it.barcode
                                                        ) else it
                                                    }
                                                }
                                            },
                                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        ) { Text("-") }

                                        Text(
                                            "${trimQty(line.qty)} ${line.unit}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )

                                        OutlinedButton(
                                            onClick = {
                                                cartItems = cartItems.map {
                                                    if (it == line) GstBillingCalculator.computeLine(
                                                        it.productId, it.sku, it.name, it.hsnSac,
                                                        it.qty + 1.0, it.unit, it.rate, it.discountPercent,
                                                        it.gstRatePercent, isInterState, docType.defaultGstEnabled, it.barcode
                                                    ) else it
                                                }
                                            },
                                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        ) { Text("+") }
                                    }

                                    IconButton(
                                        onClick = { cartItems = cartItems.filterNot { it == line } },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Remove ${line.name}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Bill Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                SummaryRow("Taxable Value", "$sym${fmt2(taxableTotal)}")
                                if (docType.defaultGstEnabled) {
                                    if (isInterState) {
                                        SummaryRow("IGST", "$sym${fmt2(igstTotal)}")
                                    } else {
                                        SummaryRow("CGST + SGST", "$sym${fmt2(cgstTotal)} + $sym${fmt2(sgstTotal)}")
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = discountInputText,
                                        onValueChange = { discountInputText = it.filter { c -> c.isDigit() || c == '.' } },
                                        label = { Text(if (discountMode == "PERCENT") "Discount (%)" else "Discount ($sym)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("billing_discount_input")
                                    )
                                    FilterChip(
                                        selected = discountMode == "FLAT",
                                        onClick = { discountMode = "FLAT" },
                                        label = { Text(sym) },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("billing_discount_flat_chip")
                                    )
                                    FilterChip(
                                        selected = discountMode == "PERCENT",
                                        onClick = { discountMode = "PERCENT" },
                                        label = { Text("%") },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("billing_discount_percent_chip")
                                    )
                                }
                                if (discountAmount > 0.0) {
                                    SummaryRow("Subtotal (Before Discount)", "$sym${fmt2(subTotalBeforeDiscount)}")
                                    SummaryRow("Discount", "-$sym${fmt2(discountAmount)}")
                                }
                                if (roundOff != 0.0) {
                                    SummaryRow("Round Off", "$sym${fmt2(roundOff)}")
                                }
                                HorizontalDivider()
                                SummaryRow("Grand Total", "$sym${fmt2(grandTotal)}", bold = true)

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = paidAmountText,
                                        onValueChange = { paidAmountText = it.filter { c -> c.isDigit() || c == '.' } },
                                        label = { Text("Paid Amount ($sym)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("billing_paid_amount_input")
                                    )
                                    OutlinedButton(
                                        onClick = { paidAmountText = fmt2(grandTotal) },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("billing_full_paid_btn")
                                    ) { Text("Full Paid") }
                                    OutlinedButton(
                                        onClick = { paidAmountText = "0" },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("billing_unpaid_btn")
                                    ) { Text("0") }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (liveBalanceAmount > 0.0) {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                    } else {
                                        IndianGreenContainer.copy(alpha = 0.65f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        SummaryRow("Paid Amount", "$sym${fmt2(livePaidAmount)}")
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "Balance Amount",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "$sym${fmt2(liveBalanceAmount)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (liveBalanceAmount > 0.0) MaterialTheme.colorScheme.error else IndianGreen,
                                                modifier = Modifier.testTag("billing_balance_amount_text")
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PAYMENT_MODES.forEach { mode ->
                                        FilterChip(
                                            selected = paymentMode == mode,
                                            onClick = { paymentMode = mode },
                                            label = { Text(mode) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = notes,
                                    onValueChange = { notes = it },
                                    label = { Text("Bill Notes / Installation Ref") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (generateCustomerLogin) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("billing_gen_login_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "CCTV Material Purchase Login",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    "Generate ID & password on Bill PDF for installation ticket",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = generateCustomerLogin,
                                                onCheckedChange = { checked ->
                                                    generateCustomerLogin = checked
                                                    if (checked && portalLoginId.isBlank()) {
                                                        portalLoginId = generateOfficeLoginId(selectedOfficeId)
                                                        portalPassword = generateAmcPassword()
                                                    }
                                                },
                                                modifier = Modifier.testTag("billing_gen_login_switch")
                                            )
                                        }
                                        if (generateCustomerLogin) {
                                            val officeLabel = StockDefaultShops.labelFor(selectedOfficeId)
                                            Text(
                                                "Purchase Office: $officeLabel",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                OutlinedTextField(
                                                    value = portalLoginId,
                                                    onValueChange = { portalLoginId = normalizeAmcLoginId(it) },
                                                    label = { Text("Login ID") },
                                                    singleLine = true,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("billing_portal_login_id_input")
                                                )
                                                OutlinedTextField(
                                                    value = portalPassword,
                                                    onValueChange = { portalPassword = it.take(24) },
                                                    label = { Text("Password") },
                                                    singleLine = true,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("billing_portal_password_input")
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "Customer signs in & raises New CCTV Installation ticket.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(
                                                    onClick = {
                                                        portalLoginId = generateOfficeLoginId(selectedOfficeId)
                                                        portalPassword = generateAmcPassword()
                                                    },
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("billing_regen_login_btn")
                                                ) {
                                                    Icon(Icons.Default.Refresh, contentDescription = "Regenerate login credentials", modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Regenerate")
                                                }
                                            }
                                        }
                                    }
                                }

                                UpiQrCollectionCard(
                                    companyConfig = companyConfig,
                                    amount = grandTotal,
                                    reference = editingDocId ?: "NEWBILL",
                                    description = "Invoice for $partyName",
                                    onFeedback = onFeedback,
                                    title = "UPI QR Payment (7300100108@ptaxis)"
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val chosenStaff = staffUsers.firstOrNull { it.userId == stockStaffUid } ?: profile
                                    OutlinedButton(
                                        onClick = {
                                            val paid = paidAmountText.toDoubleOrNull() ?: 0.0
                                            val afterSave: (GstDocument) -> Unit = {
                                                editingDocId = null
                                                cartItems = emptyList()
                                                discountInputText = ""
                                                paidAmountText = ""
                                                notes = ""
                                                selectedTab = 1
                                            }
                                            if (onSaveOrFinalizeBillAtOffice != null) {
                                                onSaveOrFinalizeBillAtOffice(
                                                    editingDocId, docType, partyUid, partyName, partyPhone, partyGstin,
                                                    partyAddress, placeOfSupply, isInterState, cartItems, paid, paymentMode,
                                                    false, deductStoreStock, chosenStaff.userId, chosenStaff.employeeId, chosenStaff.name,
                                                    "", notes, companyConfig.invoicePrefix, profile.name, selectedOfficeId, discountAmount, afterSave
                                                )
                                            } else {
                                                onSaveOrFinalizeBill(
                                                    editingDocId, docType, partyUid, partyName, partyPhone, partyGstin,
                                                    partyAddress, placeOfSupply, isInterState, cartItems, paid, paymentMode,
                                                    false, deductStoreStock, chosenStaff.userId, chosenStaff.employeeId, chosenStaff.name,
                                                    "", notes, companyConfig.invoicePrefix, profile.name, afterSave
                                                )
                                            }
                                        },
                                        enabled = !isBusy && !isCreatingPortalLogin,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("save_draft_bill_button")
                                    ) { Text("Save Draft") }

                                    Button(
                                        onClick = {
                                            val paid = paidAmountText.toDoubleOrNull() ?: grandTotal
                                            val officeLabel = StockDefaultShops.labelFor(selectedOfficeId)
                                            val captureLoginId = normalizeAmcLoginId(portalLoginId)
                                            val capturePass = portalPassword.trim()
                                            val capturePhone = partyPhone.trim()
                                            val capturePartyName = partyName.trim().ifBlank { "Walk-in Customer" }
                                            val captureAddress = partyAddress.trim()

                                            fun commitFinalizeBill(finalNotes: String, createdCreds: Triple<String, String, String>?) {
                                                val afterSave: (GstDocument) -> Unit = { savedDoc ->
                                                    editingDocId = null
                                                    cartItems = emptyList()
                                                    discountInputText = ""
                                                    paidAmountText = ""
                                                    notes = ""
                                                    selectedTab = 1
                                                    BarcodeToolkit.exportGstDocumentPdf(context, savedDoc, companyConfig)
                                                    if (createdCreds != null) {
                                                        createdBillLoginDoc = savedDoc
                                                        createdBillLoginDocNumber = savedDoc.docNumber
                                                        createdBillLoginPhone = capturePhone
                                                        createdBillLoginInfo = createdCreds
                                                        generateCustomerLogin = false
                                                        portalLoginId = generateOfficeLoginId(selectedOfficeId)
                                                        portalPassword = generateAmcPassword()
                                                    }
                                                }
                                                if (onSaveOrFinalizeBillAtOffice != null) {
                                                    onSaveOrFinalizeBillAtOffice(
                                                        editingDocId, docType, partyUid, partyName, partyPhone, partyGstin,
                                                        partyAddress, placeOfSupply, isInterState, cartItems, paid, paymentMode,
                                                        true, deductStoreStock, chosenStaff.userId, chosenStaff.employeeId, chosenStaff.name,
                                                        "", finalNotes, companyConfig.invoicePrefix, profile.name, selectedOfficeId, discountAmount, afterSave
                                                    )
                                                } else {
                                                    onSaveOrFinalizeBill(
                                                        editingDocId, docType, partyUid, partyName, partyPhone, partyGstin,
                                                        partyAddress, placeOfSupply, isInterState, cartItems, paid, paymentMode,
                                                        true, deductStoreStock, chosenStaff.userId, chosenStaff.employeeId, chosenStaff.name,
                                                        "", finalNotes, companyConfig.invoicePrefix, profile.name, afterSave
                                                    )
                                                }
                                            }

                                            if (!generateCustomerLogin) {
                                                commitFinalizeBill(notes, null)
                                            } else {
                                                if (captureLoginId.length < 3) {
                                                    onFeedback("Customer Login ID must be at least 3 letters/numbers.")
                                                    return@Button
                                                }
                                                if (capturePass.length < 6) {
                                                    onFeedback("Customer Password must be at least 6 characters.")
                                                    return@Button
                                                }
                                                scope.launch {
                                                    isCreatingPortalLogin = true
                                                    val authEmail = "$captureLoginId@$AMC_AUTH_DOMAIN"
                                                    val createResult = runCatching {
                                                        val secondaryAuth = getOrCreateSecondaryAuth(context)
                                                        val cred = secondaryAuth.createUserWithEmailAndPassword(authEmail, capturePass).await()
                                                        val newUid = cred.user?.uid.orEmpty()
                                                        secondaryAuth.signOut()

                                                        if (profile.userRole == UserRole.ADMIN && capturePhone.length >= 6) {
                                                            val db = FirebaseFirestore.getInstance(
                                                                context.applicationContext.getString(R.string.firestore_database_id)
                                                            )
                                                            val payload = hashMapOf(
                                                                "loginId" to captureLoginId,
                                                                "authEmail" to authEmail,
                                                                "authUid" to newUid,
                                                                "customerName" to capturePartyName.take(100),
                                                                "phone" to capturePhone.take(30),
                                                                "plan" to "Monthly Maintenance",
                                                                "address" to "$officeLabel • $captureAddress".trim().take(200),
                                                                "active" to true,
                                                                "createdBy" to profile.userId.ifBlank { profile.id },
                                                                "createdAt" to FieldValue.serverTimestamp(),
                                                                "updatedAt" to FieldValue.serverTimestamp()
                                                            )
                                                            runCatching {
                                                                db.collection("amc_customers").document(captureLoginId).set(payload).await()
                                                            }
                                                        }
                                                    }
                                                    isCreatingPortalLogin = false
                                                    createResult.onSuccess {
                                                        val marker = BarcodeToolkit.formatPortalLoginMarker(officeLabel, captureLoginId, capturePass)
                                                        val combinedNotes = if (notes.isBlank()) marker else "${notes.trim()}\n$marker"
                                                        commitFinalizeBill(combinedNotes, Triple(officeLabel, captureLoginId, capturePass))
                                                    }.onFailure { err ->
                                                        val msg = err.message ?: "Could not create customer login account."
                                                        onFeedback(
                                                            if (msg.contains("already in use", ignoreCase = true)) {
                                                                "Login ID \"$captureLoginId\" already exists. Tap Regenerate and try again."
                                                            } else {
                                                                msg
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !isBusy && !isCreatingPortalLogin,
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("finalize_bill_button")
                                    ) {
                                        if (isCreatingPortalLogin) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Creating ID...")
                                        } else {
                                            Text(if (generateCustomerLogin) "Finalize & Print ID" else "Finalize Bill")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("ALL", "FINALIZED", "DRAFT", "CANCELLED").forEach { filter ->
                            FilterChip(
                                selected = docFilter == filter,
                                onClick = { docFilter = filter },
                                label = { Text(filter) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }
                if (filteredDocs.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "No Bills Yet",
                            subtitle = "Create and finalize a barcode bill to view, print, or share GST/Non-GST PDFs."
                        )
                    }
                } else {
                    items(filteredDocs, key = { it.id }) { doc ->
                        InvoiceCard(
                            doc = doc,
                            companyConfig = companyConfig,
                            canRecordPayment = true,
                            isBusy = isBusy,
                            onMarkPaid = {
                                onRecordPayment(doc, doc.balanceDue, "UPI")
                            },
                            onOpenUpiQr = { activeUpiQrDoc = doc },
                            onOpenPdf = {
                                BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                                    .onSuccess { file ->
                                        BarcodeToolkit.openPdfFile(context, file, "Invoice ${doc.docNumber}")
                                            .onFailure { onFeedback("Saved PDF: ${file.name}") }
                                    }
                                    .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                            },
                            onPrintPdf = {
                                BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                                    .onSuccess { file ->
                                        BarcodeToolkit.printPdfFile(context, file, "Invoice ${doc.docNumber}")
                                            .onFailure { onFeedback(it.message ?: "Print failed.") }
                                    }
                                    .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                            },
                            onSharePdf = {
                                BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                                    .onSuccess { file ->
                                        BarcodeToolkit.sharePdfFile(
                                            context,
                                            file,
                                            "${companyConfig.companyName} Invoice ${doc.docNumber} • Total $sym${fmt2(doc.grandTotal)}"
                                        ).onFailure { onFeedback(it.message ?: "Share failed.") }
                                    }
                                    .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                            },
                            onSendWhatsApp = {
                                launchWhatsAppShareText(
                                    context = context,
                                    phone = doc.partyPhone,
                                    message = buildWhatsAppInvoiceMessage(companyConfig, doc),
                                    onError = onFeedback
                                )
                            },
                            canCancelBill = profile.userRole == UserRole.ADMIN && onCancelAndReverseBill != null && doc.status == "FINALIZED",
                            onCancelBill = {
                                cancelReason = ""
                                cancelTargetDoc = doc
                            }
                        )
                    }
                }
            }
            2 -> BroadbandBillingPanel(
                profile = profile,
                subscribers = broadbandSubscribers,
                documents = documents,
                staffUsers = staffUsers,
                companyConfig = companyConfig,
                isBusy = isBusy,
                onSaveSubscriber = { subId, intId, extId, connId, anpId, cName, mob, addr, lat, lng, plan, rental, gst, act, ren, cStatus, pStatus, staffUid, offId ->
                    onSaveBroadbandSubscriber?.invoke(
                        subId, intId, extId, connId, anpId, cName, mob, addr, lat, lng,
                        plan, rental, gst, act, ren, cStatus, pStatus, staffUid, offId
                    ) ?: onFeedback("Broadband subscriber save unavailable.")
                },
                onAutoGenerateBills = { subs, cycle, docs, offId, place, prefix, creator ->
                    onAutoGenerateBroadbandBills?.invoke(subs, cycle, docs, offId, place, prefix, creator)
                        ?: onFeedback("Broadband auto-billing unavailable.")
                },
                onCollectPayment = { doc, sub, amt, mode, collector, note ->
                    onCollectBroadbandPayment?.invoke(doc, sub, amt, mode, collector, note)
                        ?: onRecordPayment(doc, amt, mode)
                },
                onFeedback = onFeedback,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun CustomerBillsOnlyList(
    documents: List<GstDocument>,
    companyConfig: CompanyConfig,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sym = companyConfig.currencySymbol
    var activeUpiQrDoc by remember { mutableStateOf<GstDocument?>(null) }

    activeUpiQrDoc?.let { targetDoc ->
        UpiInvoiceQrDialog(
            doc = targetDoc,
            companyConfig = companyConfig,
            canRecordPayment = false,
            isBusy = false,
            onMarkPaid = { _, _ -> },
            onDismiss = { activeUpiQrDoc = null },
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
        if (documents.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    title = "No Finalized Invoices",
                    subtitle = "Finalized bills generated for your account appear here with PDF download & UPI QR payment."
                )
            }
        } else {
            items(documents, key = { it.id }) { doc ->
                InvoiceCard(
                    doc = doc,
                    companyConfig = companyConfig,
                    canRecordPayment = false,
                    isBusy = false,
                    onMarkPaid = {},
                    onOpenUpiQr = { activeUpiQrDoc = doc },
                    onOpenPdf = {
                        BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                            .onSuccess { file ->
                                BarcodeToolkit.openPdfFile(context, file, "Invoice ${doc.docNumber}")
                                    .onFailure { onFeedback("Saved PDF: ${file.name}") }
                            }
                            .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                    },
                    onPrintPdf = {
                        BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                            .onSuccess { file ->
                                BarcodeToolkit.printPdfFile(context, file, "Invoice ${doc.docNumber}")
                                    .onFailure { onFeedback(it.message ?: "Print failed.") }
                            }
                            .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                    },
                    onSharePdf = {
                        BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                            .onSuccess { file ->
                                BarcodeToolkit.sharePdfFile(
                                    context,
                                    file,
                                    "Invoice ${doc.docNumber} • Total $sym${fmt2(doc.grandTotal)}"
                                ).onFailure { onFeedback(it.message ?: "Share failed.") }
                            }
                            .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                    },
                    onSendWhatsApp = {
                        launchWhatsAppShareText(
                            context = context,
                            phone = doc.partyPhone,
                            message = buildWhatsAppInvoiceMessage(companyConfig, doc),
                            onError = onFeedback
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun InvoiceCard(
    doc: GstDocument,
    companyConfig: CompanyConfig,
    canRecordPayment: Boolean,
    isBusy: Boolean,
    onMarkPaid: () -> Unit,
    onOpenUpiQr: () -> Unit,
    onOpenPdf: () -> Unit,
    onPrintPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onSendWhatsApp: () -> Unit,
    canCancelBill: Boolean = false,
    onCancelBill: () -> Unit = {}
) {
    val sym = companyConfig.currencySymbol
    val effectiveUpi = remember(companyConfig.upiId) { UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId) }
    val lines = remember(doc.itemsJson) { GstBillingCalculator.decodeItems(doc.itemsJson) }
    val dateLabel = doc.createdAt?.seconds?.let { sec ->
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(sec * 1000L))
    } ?: "Just now"

    Card(shape = RoundedCornerShape(16.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(doc.docNumber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${doc.partyName} • ${GstDocumentType.fromRaw(doc.docType).label}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(dateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusBadge(text = doc.status)
            }

            lines.take(4).forEach { line ->
                Text(
                    "• ${line.name} [${line.barcode.ifBlank { line.sku }}] x${trimQty(line.qty)} = $sym${fmt2(line.lineTotal)}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (lines.size > 4) {
                Text("+ ${lines.size - 4} more item(s)", style = MaterialTheme.typography.labelSmall)
            }

            if (doc.discountAmount > 0.0) {
                Text(
                    "Discount: -$sym${fmt2(doc.discountAmount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = IndianGreen,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Grand Total: $sym${fmt2(doc.grandTotal)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NavyBlue
                )
                Text(
                    "Paid: $sym${fmt2(doc.paidAmount)} (${doc.paymentMode})",
                    style = MaterialTheme.typography.labelMedium,
                    color = IndianGreen,
                    fontWeight = FontWeight.Medium
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Balance Amount",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    if (doc.balanceDue > 0.0) "$sym${fmt2(doc.balanceDue)}" else "${sym}0.00 (Paid)",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (doc.balanceDue > 0.0) MaterialTheme.colorScheme.error else IndianGreen,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "UPI QR: $effectiveUpi (${UpiPaymentHelper.DEFAULT_PAYEE_NAME})",
                style = MaterialTheme.typography.labelSmall,
                color = NavyBlue,
                fontFamily = FontFamily.Monospace
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onPrintPdf,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("invoice_print_button_${doc.docNumber}")
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Print invoice", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Print", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenPdf,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Open PDF", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("PDF", maxLines = 1)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onSharePdf,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share PDF", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onSendWhatsApp,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = IndianGreenContainer,
                        contentColor = OnIndianGreenContainer
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("invoice_wa_send_button_${doc.docNumber}")
                ) {
                    Icon(Icons.Default.Forum, contentDescription = "Send bill on WhatsApp", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("WA Bill", maxLines = 1)
                }
            }
            Button(
                onClick = onOpenUpiQr,
                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("invoice_upi_qr_button_${doc.docNumber}")
            ) {
                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pay via UPI QR ($effectiveUpi)")
            }
            if (canRecordPayment && doc.status == "FINALIZED" && doc.balanceDue > 0.0) {
                Button(
                    onClick = onMarkPaid,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) { Text("Mark Paid") }
            }
            if (canCancelBill) {
                OutlinedButton(
                    onClick = onCancelBill,
                    enabled = !isBusy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("invoice_cancel_reverse_button_${doc.docNumber}")
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cancel Bill & Reverse Stock")
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            value,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold
        )
    }
}

private fun trimQty(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.2f", v)

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
