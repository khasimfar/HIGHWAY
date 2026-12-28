package com.example.ui.modules

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.*
import com.example.ui.theme.*
import java.util.Locale

private val TICKET_BILL_DOC_TYPES = listOf(
    GstDocumentType.ESTIMATE_QUOTATION,
    GstDocumentType.INSTALLATION_INVOICE,
    GstDocumentType.GST_TAX_INVOICE,
    GstDocumentType.NON_GST_INVOICE,
    GstDocumentType.RETAIL_INVOICE
)

private val TICKET_PAYMENT_MODES = listOf("UPI", "CASH", "BANK_TRANSFER", "CREDIT")

fun formatRequiredMaterialsSummary(items: List<GstLineItem>): String {
    if (items.isEmpty()) return ""
    return items.joinToString("; ") { item ->
        val qtyStr = if (item.qty % 1.0 == 0.0) item.qty.toLong().toString() else String.format(Locale.US, "%.2f", item.qty)
        "${item.name} x$qtyStr ${item.unit} (₹${String.format(Locale.US, "%.2f", item.lineTotal)})"
    }.take(950)
}

@Composable
fun RequiredMaterialsBuilderSection(
    products: List<BusinessProduct>,
    items: List<GstLineItem>,
    gstEnabled: Boolean,
    currencySymbol: String = "₹",
    onItemsChange: (List<GstLineItem>) -> Unit
) {
    var customName by remember { mutableStateOf("") }
    var customQty by remember { mutableStateOf("1") }
    var customRate by remember { mutableStateOf("") }
    var customGst by remember { mutableStateOf(if (gstEnabled) "18" else "0") }

    fun addProductItem(prod: BusinessProduct) {
        val existing = items.firstOrNull { it.productId.isNotBlank() && it.productId == prod.id }
        val updated = if (existing != null) {
            items.map {
                if (it == existing) GstBillingCalculator.computeLine(
                    it.productId, it.sku, it.name, it.hsnSac,
                    it.qty + 1.0, it.unit, it.rate, it.discountPercent,
                    it.gstRatePercent, false, gstEnabled, it.barcode
                ) else it
            }
        } else {
            items + GstBillingCalculator.computeLine(
                productId = prod.id,
                sku = prod.sku,
                name = prod.name,
                hsnSac = prod.hsnCode.ifBlank { "8517" },
                qty = 1.0,
                unit = prod.unit.ifBlank { "Nos" },
                rate = prod.sellingPrice,
                discountPercent = 0.0,
                gstRatePercent = prod.gstRatePercent,
                isInterState = false,
                taxEnabled = gstEnabled,
                barcode = prod.barcode.ifBlank { prod.sku }
            )
        }
        onItemsChange(updated)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Required Materials & Service Charges",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = NavyBlue
        )
        if (products.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                products.take(12).chunked(2).forEach { pair ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        pair.forEach { prod ->
                            AssistChip(
                                onClick = { addProductItem(prod) },
                                label = {
                                    Text(
                                        text = "+ ${prod.name} ($currencySymbol${String.format(Locale.US, "%.0f", prod.sellingPrice)})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("ticket_quick_product_${prod.sku}")
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = customName,
                onValueChange = { customName = it },
                label = { Text("Material / Done Work Item") },
                singleLine = true,
                modifier = Modifier.weight(1.4f).testTag("ticket_material_name_input")
            )
            OutlinedTextField(
                value = customQty,
                onValueChange = { customQty = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text("Qty") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(0.6f).testTag("ticket_material_qty_input")
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = customRate,
                onValueChange = { customRate = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text("Rate ($currencySymbol)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("ticket_material_rate_input")
            )
            OutlinedTextField(
                value = customGst,
                onValueChange = { customGst = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text("GST %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(0.7f)
            )
            Button(
                onClick = {
                    val name = customName.trim()
                    val qty = customQty.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                    val rate = customRate.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val gst = customGst.toDoubleOrNull()?.coerceIn(0.0, 28.0) ?: 0.0
                    if (name.length >= 2) {
                        val nextItem = GstBillingCalculator.computeLine(
                            productId = "",
                            sku = "SVC-${items.size + 1}",
                            name = name,
                            hsnSac = "9987",
                            qty = qty,
                            unit = "Nos",
                            rate = rate,
                            discountPercent = 0.0,
                            gstRatePercent = gst,
                            isInterState = false,
                            taxEnabled = gstEnabled,
                            barcode = "SVC-${items.size + 1}"
                        )
                        onItemsChange(items + nextItem)
                        customName = ""
                        customQty = "1"
                        customRate = ""
                    }
                },
                enabled = customName.trim().length >= 2,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("ticket_add_material_item_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        if (items.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { idx, line ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(line.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${String.format(Locale.US, "%.1f", line.qty)} ${line.unit} x $currencySymbol${String.format(Locale.US, "%.2f", line.rate)} = $currencySymbol${String.format(Locale.US, "%.2f", line.lineTotal)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            IconButton(
                                onClick = { onItemsChange(items.filterIndexed { i, _ -> i != idx }) },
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
        }
    }
}

@Composable
fun TicketInvoiceGeneratorDialog(
    ticket: CustomerServiceTicket,
    profile: UserProfile,
    products: List<BusinessProduct>,
    companyConfig: CompanyConfig,
    isBusy: Boolean,
    initialItems: List<GstLineItem> = emptyList(),
    initialDoneWork: String = ticket.completionNotes,
    initialDocType: GstDocumentType = GstDocumentType.INSTALLATION_INVOICE,
    onDismiss: () -> Unit,
    onGenerateInvoice: (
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
    ) -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val sym = companyConfig.currencySymbol.ifBlank { "₹" }
    val isStandalone = ticket.id.isBlank()
    var docType by remember(ticket.id, initialDocType) { mutableStateOf(initialDocType) }
    val isEstimate = docType == GstDocumentType.ESTIMATE_QUOTATION
    var partyNameInput by remember(ticket.id) { mutableStateOf(ticket.customerName) }
    var partyPhoneInput by remember(ticket.id) { mutableStateOf(ticket.customerMobile) }
    var partyAddrInput by remember(ticket.id) { mutableStateOf(ticket.address) }
    var items by remember(ticket.id) { mutableStateOf(initialItems) }
    var doneWorkNote by remember(ticket.id) {
        mutableStateOf(
            initialDoneWork.ifBlank {
                if (isStandalone) "" else ticket.dailyWorkNotes.ifBlank { "${ticket.category} resolved at ${ticket.address}" }
            }
        )
    }
    var paidAmountText by remember { mutableStateOf("") }
    var discountMode by remember { mutableStateOf("FLAT") } // FLAT | PERCENT
    var discountInputText by remember { mutableStateOf("") }
    var paymentMode by remember { mutableStateOf("UPI") }
    var deductStoreStock by remember { mutableStateOf(false) }

    val dailyMaterialEntries = remember(ticket.dailyWorkLogs) {
        DailySiteMaterialHelper.parseTicketMaterialLogs(ticket)
    }
    val dailyMaterialSummary = remember(dailyMaterialEntries) {
        DailySiteMaterialHelper.formatInvoiceDailyMaterialSummary(dailyMaterialEntries)
    }

    val recomputedItems = remember(items, docType) {
        items.map {
            GstBillingCalculator.computeLine(
                it.productId, it.sku, it.name, it.hsnSac,
                it.qty, it.unit, it.rate, it.discountPercent,
                it.gstRatePercent, false, docType.defaultGstEnabled, it.barcode
            )
        }
    }
    val subTotalBeforeDiscount = remember(recomputedItems) {
        kotlin.math.round(recomputedItems.sumOf { it.lineTotal } * 100.0) / 100.0
    }
    val discountAmount = remember(subTotalBeforeDiscount, discountMode, discountInputText) {
        val rawVal = discountInputText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val computed = if (discountMode == "PERCENT") {
            subTotalBeforeDiscount * (rawVal.coerceIn(0.0, 100.0) / 100.0)
        } else {
            rawVal
        }
        kotlin.math.round(computed.coerceIn(0.0, subTotalBeforeDiscount) * 100.0) / 100.0
    }
    val grandTotal = remember(subTotalBeforeDiscount, discountAmount) {
        val afterDisc = (subTotalBeforeDiscount - discountAmount).coerceAtLeast(0.0)
        val roundOff = GstBillingCalculator.computeRoundOff(afterDisc)
        kotlin.math.round((afterDisc + roundOff) * 100.0) / 100.0
    }
    val previewPaid = (paidAmountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, grandTotal)
    val previewBalance = kotlin.math.round((grandTotal - previewPaid).coerceAtLeast(0.0) * 100.0) / 100.0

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
                .heightIn(max = 780.dp)
                .testTag("ticket_invoice_generator_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(color = NavyBlue) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = when {
                                isEstimate && isStandalone -> "Generate New Estimation / Quotation"
                                isEstimate -> "Generate Estimation • ${ticket.ticketNumber}"
                                isStandalone -> "Generate New Customer Invoice"
                                else -> "Generate Customer Invoice • ${ticket.ticketNumber}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndianWhite
                        )
                        Text(
                            text = if (isStandalone) "Admin Direct Billing & Estimation"
                            else "${ticket.customerName} • ${ticket.customerMobile.ifBlank { ticket.address }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Saffron
                        )
                    }
                }
                TricolourAccentBar(height = 3.dp)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TICKET_BILL_DOC_TYPES.forEach { dt ->
                            FilterChip(
                                selected = docType == dt,
                                onClick = { docType = dt },
                                label = { Text(dt.label) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    if (isStandalone) {
                        OutlinedTextField(
                            value = partyNameInput,
                            onValueChange = { partyNameInput = it },
                            label = { Text("Customer Name *") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("standalone_bill_customer_name")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = partyPhoneInput,
                                onValueChange = { partyPhoneInput = it.filter { c -> c.isDigit() || c == '+' } },
                                label = { Text("Mobile") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = partyAddrInput,
                                onValueChange = { partyAddrInput = it },
                                label = { Text("Address / Site") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = doneWorkNote,
                        onValueChange = { doneWorkNote = it },
                        label = { Text(if (isEstimate) "Scope of Work / Estimate Terms" else "Done Work Summary / Invoice Notes") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("ticket_invoice_done_work_input")
                    )

                    RequiredMaterialsBuilderSection(
                        products = products,
                        items = recomputedItems,
                        gstEnabled = docType.defaultGstEnabled,
                        currencySymbol = sym,
                        onItemsChange = { items = it }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !deductStoreStock,
                            onClick = { deductStoreStock = false },
                            label = { Text("Staff Kit / Service") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        )
                        FilterChip(
                            selected = deductStoreStock,
                            onClick = { deductStoreStock = true },
                            label = { Text("Central Store Stock") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        )
                    }

                    if (dailyMaterialSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SaffronContainer,
                            modifier = Modifier.fillMaxWidth().testTag("invoice_daily_material_summary")
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Included Daily Site Material (Used & Pending)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OnSaffronContainer
                                )
                                Text(
                                    text = dailyMaterialSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnSaffronContainer
                                )
                            }
                        }
                    }

                    // Discount Option (Flat ₹ or %)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = discountMode == "FLAT",
                            onClick = { discountMode = "FLAT" },
                            label = { Text("Flat $sym") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ticket_invoice_discount_flat")
                        )
                        FilterChip(
                            selected = discountMode == "PERCENT",
                            onClick = { discountMode = "PERCENT" },
                            label = { Text("Discount %") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ticket_invoice_discount_percent")
                        )
                        OutlinedTextField(
                            value = discountInputText,
                            onValueChange = { discountInputText = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text(if (discountMode == "PERCENT") "Disc %" else "Disc ($sym)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("ticket_invoice_discount_input")
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Subtotal", style = MaterialTheme.typography.bodySmall)
                                Text("$sym${String.format(Locale.US, "%.2f", subTotalBeforeDiscount)}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (discountAmount > 0.0) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Discount", style = MaterialTheme.typography.bodySmall, color = IndianGreen)
                                    Text("-$sym${String.format(Locale.US, "%.2f", discountAmount)}", style = MaterialTheme.typography.bodySmall, color = IndianGreen, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (isEstimate) "Estimate Total" else "Invoice Total", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "$sym${String.format(Locale.US, "%.2f", grandTotal)}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Paid: $sym${String.format(Locale.US, "%.2f", previewPaid)}", style = MaterialTheme.typography.labelSmall, color = IndianGreen)
                                Text(
                                    "Balance Due: $sym${String.format(Locale.US, "%.2f", previewBalance)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (previewBalance > 0.0) StatusRed else IndianGreen,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = paidAmountText,
                            onValueChange = { paidAmountText = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text(if (isEstimate) "Advance ($sym) • optional" else "Paid Now ($sym) • blank = Due") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { paidAmountText = String.format(Locale.US, "%.2f", grandTotal) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Full Paid") }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TICKET_PAYMENT_MODES.forEach { mode ->
                            FilterChip(
                                selected = paymentMode == mode,
                                onClick = { paymentMode = mode },
                                label = { Text(mode) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    if (!isEstimate) {
                        UpiQrCollectionCard(
                            companyConfig = companyConfig,
                            amount = grandTotal,
                            reference = ticket.ticketNumber.ifBlank { "BILL" },
                            description = if (isStandalone) partyNameInput.ifBlank { "Customer Invoice" } else "${ticket.ticketNumber} ${ticket.category}",
                            onFeedback = onFeedback,
                            title = "Customer Pay UPI QR"
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Cancel") }

                    Button(
                        onClick = {
                            if (recomputedItems.isEmpty()) {
                                onFeedback("Add at least one item or service line.")
                            } else if (isStandalone && partyNameInput.trim().length < 2) {
                                onFeedback("Enter customer name (at least 2 characters).")
                            } else {
                                val resolvedTicket = if (isStandalone) {
                                    ticket.copy(
                                        customerName = partyNameInput.trim(),
                                        customerMobile = partyPhoneInput.trim(),
                                        address = partyAddrInput.trim().ifBlank { "Medak, Telangana" }
                                    )
                                } else ticket
                                val paidVal = paidAmountText.toDoubleOrNull() ?: 0.0
                                val combinedNotes = buildString {
                                    if (!isStandalone) append("Ticket: ${ticket.ticketNumber}")
                                    else append(if (isEstimate) "Direct Estimation" else "Direct Invoice")
                                    if (doneWorkNote.isNotBlank()) append(" | ${if (isEstimate) "Scope" else "Done Work"}: ${doneWorkNote.trim()}")
                                    append(" | By: ${profile.name}")
                                    if (dailyMaterialSummary.isNotBlank()) {
                                        append("\n")
                                        append(dailyMaterialSummary)
                                    }
                                }
                                onGenerateInvoice(
                                    docType,
                                    resolvedTicket,
                                    recomputedItems,
                                    paidVal.coerceIn(0.0, grandTotal),
                                    paymentMode,
                                    true,
                                    if (isEstimate) false else deductStoreStock,
                                    combinedNotes,
                                    discountAmount
                                ) { savedDoc ->
                                    BarcodeToolkit.exportGstDocumentPdf(context, savedDoc, companyConfig)
                                    onDismiss()
                                }
                            }
                        },
                        enabled = !isBusy && recomputedItems.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isEstimate) NavyBlue else IndianGreen,
                            contentColor = IndianWhite
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("confirm_generate_ticket_invoice_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEstimate) "Generate Estimation" else "Generate Invoice")
                    }
                }
            }
        }
    }
}

@Composable
fun TicketLinkedInvoiceCard(
    doc: GstDocument,
    companyConfig: CompanyConfig,
    canRecordPayment: Boolean,
    isBusy: Boolean,
    onShowUpiQr: (GstDocument) -> Unit,
    onMarkPaid: (GstDocument) -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val sym = companyConfig.currencySymbol.ifBlank { "₹" }
    val effectiveUpi = remember(companyConfig.upiId) { UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId) }
    val lines = remember(doc.itemsJson) { GstBillingCalculator.decodeItems(doc.itemsJson) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, NavyBlue.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .testTag("ticket_linked_invoice_${doc.docNumber}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Invoice ${doc.docNumber}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    if (doc.discountAmount > 0.0) {
                        Text(
                            text = "Discount: -$sym${String.format(Locale.US, "%.2f", doc.discountAmount)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianGreen,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = "Total: $sym${String.format(Locale.US, "%.2f", doc.grandTotal)} • Paid: $sym${String.format(Locale.US, "%.2f", doc.paidAmount)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NavyBlue,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Balance Amount: ${if (doc.balanceDue > 0.0) "$sym${String.format(Locale.US, "%.2f", doc.balanceDue)}" else "${sym}0.00 (PAID)"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (doc.balanceDue > 0.0) StatusRed else IndianGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                StatusBadge(text = doc.status)
            }

            lines.take(3).forEach { line ->
                Text(
                    text = "• ${line.name} x${if (line.qty % 1.0 == 0.0) line.qty.toLong() else line.qty} = $sym${String.format(Locale.US, "%.2f", line.lineTotal)}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = "UPI QR Pay: $effectiveUpi (${UpiPaymentHelper.DEFAULT_PAYEE_NAME})",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = NavyBlue
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onShowUpiQr(doc) },
                    colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ticket_invoice_upi_qr_button_${doc.docNumber}")
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("UPI QR", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = {
                        BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                            .onSuccess { file ->
                                BarcodeToolkit.printPdfFile(context, file, "Invoice ${doc.docNumber}")
                                    .onFailure { onFeedback(it.message ?: "Print failed.") }
                            }
                            .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ticket_invoice_print_button_${doc.docNumber}")
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Print invoice", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Print", maxLines = 1)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        BarcodeToolkit.exportGstDocumentPdf(context, doc, companyConfig)
                            .onSuccess { file ->
                                BarcodeToolkit.openPdfFile(context, file, "Invoice ${doc.docNumber}")
                                    .onFailure { onFeedback("Saved PDF: ${file.name}") }
                            }
                            .onFailure { onFeedback(it.message ?: "PDF export failed.") }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Open PDF", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("PDF", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = {
                        launchWhatsAppShareText(
                            context = context,
                            phone = doc.partyPhone,
                            message = buildWhatsAppInvoiceMessage(companyConfig, doc),
                            onError = onFeedback
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Forum, contentDescription = "Send on WhatsApp", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("WA", maxLines = 1)
                }
            }

            if (canRecordPayment && doc.status == "FINALIZED" && doc.balanceDue > 0.0) {
                OutlinedButton(
                    onClick = { onMarkPaid(doc) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Mark Invoice Paid (UPI)")
                }
            }
        }
    }
}
