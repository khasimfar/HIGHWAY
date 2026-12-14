package com.example.ui.modules

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.QrCodeImage
import com.example.ui.theme.StatusBadge

@Composable
fun InventoryModuleScreen(
    items: List<InventoryItem>,
    isSubmitting: Boolean,
    onAddItem: (name: String, sku: String, category: String, qty: Long, unit: String, threshold: Long) -> Unit,
    onAdjustQty: (itemId: String, newQty: Long) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var name by remember { mutableStateOf("") }
    var sku by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("CABLE") }
    var qtyText by remember { mutableStateOf("100") }
    var unit by remember { mutableStateOf("meters") }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Add Inventory Stock", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Item Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f).testTag("inventory_name_input")
                        )
                        OutlinedTextField(
                            value = sku,
                            onValueChange = { sku = it },
                            label = { Text("SKU") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f).testTag("inventory_sku_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                            label = { Text("Qty") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("Unit") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CABLE", "SPLICE_CLOSURE", "ROUTER", "PATCH_CORD").forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.replace('_', ' ')) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (name.trim().length < 2 || sku.trim().length < 2) {
                                onFeedback("Enter item name and SKU.")
                            } else {
                                onAddItem(name, sku, category, qtyText.toLongOrNull() ?: 0L, unit, 10L)
                                name = ""
                                sku = ""
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("add_inventory_button")
                    ) { Text("Save Inventory Item") }
                }
            }
        }
        if (items.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Inventory2,
                    title = "Inventory Empty",
                    subtitle = "Add fiber drums, splice closures, and routers above."
                )
            }
        } else {
            items(items, key = { it.id }) { item ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${item.sku} • ${item.category}", style = MaterialTheme.typography.labelMedium)
                            Text(
                                "${item.quantity} ${item.unit}",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (item.quantity <= item.minThreshold) MaterialTheme.colorScheme.error else IndianGreen
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onAdjustQty(item.id, (item.quantity - 1).coerceAtLeast(0L)) },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("-1") }
                            Button(
                                onClick = { onAdjustQty(item.id, item.quantity + 10) },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("+10") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MaterialRequestsModuleScreen(
    role: UserRole,
    requests: List<MaterialRequest>,
    isSubmitting: Boolean,
    onCreate: (itemName: String, qty: Long, unit: String, notes: String) -> Unit,
    onUpdateStatus: (requestId: String, status: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var itemName by remember { mutableStateOf("24-Core Fiber Cable") }
    var qtyText by remember { mutableStateOf("50") }
    var unit by remember { mutableStateOf("meters") }
    var notes by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (role == UserRole.STAFF || role == UserRole.ADMIN) {
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Request Field Materials", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(
                            value = itemName,
                            onValueChange = { itemName = it },
                            label = { Text("Material / Equipment") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = qtyText,
                                onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                                label = { Text("Qty") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = unit,
                                onValueChange = { unit = it },
                                label = { Text("Unit") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Site / Purpose Notes") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (itemName.trim().length < 2) onFeedback("Enter material name.")
                                else {
                                    onCreate(itemName, qtyText.toLongOrNull() ?: 1L, unit, notes)
                                    notes = ""
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) { Text("Submit Material Request") }
                    }
                }
            }
        }
        if (requests.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.BuildCircle,
                    title = "No Material Requests",
                    subtitle = "Submit requests for fiber drums, joint closures, or ONT devices."
                )
            }
        } else {
            items(requests, key = { it.id }) { req ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${req.itemName} (${req.quantity} ${req.unit})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            StatusBadge(text = req.status)
                        }
                        Text("By: ${req.staffName} • ${req.notes}", style = MaterialTheme.typography.bodyMedium)
                        if (role == UserRole.ADMIN && req.status == "PENDING") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onUpdateStatus(req.id, "APPROVED") },
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Approve") }
                                OutlinedButton(
                                    onClick = { onUpdateStatus(req.id, "REJECTED") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Reject") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PaymentsModuleScreen(
    role: UserRole,
    payments: List<PaymentRecord>,
    upiConfig: UpiConfig,
    isSubmitting: Boolean,
    onCreatePayment: (customerId: String, customerName: String, amountInr: Double, mode: String, ref: String) -> Unit,
    onUpdateStatus: (paymentId: String, status: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var customerName by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("UPI") }
    var referenceNo by remember { mutableStateOf("") }
    var lastGpayStatus by remember { mutableStateOf<String?>(null) }

    val gpayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val parsed = UpiPaymentHelper.parseUpiActivityResult(
            resultCode = result.resultCode,
            data = result.data,
            fallbackRef = referenceNo.ifBlank { UpiPaymentHelper.generateTransactionReference("PAY") }
        )
        if (parsed.transactionId.isNotBlank()) {
            referenceNo = parsed.transactionId
        } else if (referenceNo.isBlank()) {
            referenceNo = parsed.transactionRef
        }
        lastGpayStatus = parsed.message
        onFeedback(parsed.message)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (role == UserRole.ADMIN || role == UserRole.STAFF) {
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Log Payment & Google Pay Collection", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("payment_customer_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { amountText = it },
                                label = { Text("Amount (INR)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("payment_amount_input")
                            )
                            OutlinedTextField(
                                value = referenceNo,
                                onValueChange = { referenceNo = it },
                                label = { Text("UPI / Receipt Ref") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("payment_ref_input")
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("UPI", "CASH", "BANK_TRANSFER", "CARD").forEach { m ->
                                FilterChip(
                                    selected = mode == m,
                                    onClick = { mode = m },
                                    label = { Text(m.replace('_', ' ')) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                        if (mode == "UPI") {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            val generatedRef = remember(customerName, amountText) {
                                referenceNo.ifBlank { UpiPaymentHelper.generateTransactionReference("PAY") }
                            }
                            if (amt > 0.0) {
                                val upiQr = remember(upiConfig.companyUpiId, amt, customerName, generatedRef) {
                                    UpiPaymentHelper.buildUpiUri(
                                        payeeUpiId = upiConfig.companyUpiId,
                                        payeeName = upiConfig.payeeName,
                                        amount = amt,
                                        transactionReference = generatedRef,
                                        description = "Highway Eye - ${customerName.ifBlank { "Customer" }}"
                                    ).toString()
                                }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    QrCodeImage(content = upiQr, sizeDp = 148.dp)
                                    Text(
                                        "Scan with Google Pay (${upiConfig.companyUpiId})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (amt <= 0.0) {
                                        onFeedback("Enter an INR amount greater than 0 to launch Google Pay.")
                                    } else {
                                        val ref = referenceNo.ifBlank {
                                            UpiPaymentHelper.generateTransactionReference("PAY").also { referenceNo = it }
                                        }
                                        val req = UpiLaunchRequest(
                                            payeeUpiId = upiConfig.companyUpiId,
                                            payeeName = upiConfig.payeeName,
                                            amount = amt,
                                            transactionReference = ref,
                                            description = "Highway Eye - ${customerName.ifBlank { "Payment" }}",
                                            categoryLabel = "Customer Collection",
                                            odometerKm = 0L,
                                            expenseDate = "",
                                            billPhotoPath = "",
                                            receiptUrl = "",
                                            preferGooglePay = true
                                        )
                                        val intent = UpiPaymentHelper.buildUpiPaymentIntent(context, req)
                                        if (intent == null) {
                                            onFeedback("No UPI app detected on device. Customer can scan the QR above or enter UTR.")
                                        } else {
                                            gpayLauncher.launch(intent)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("payment_launch_gpay_button")
                            ) {
                                Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pay / Collect via Google Pay")
                            }
                            lastGpayStatus?.let { msg ->
                                Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Button(
                            onClick = {
                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                if (customerName.isBlank() || amt <= 0.0 || referenceNo.isBlank()) {
                                    onFeedback("Enter customer name, amount, and receipt reference.")
                                } else {
                                    onCreatePayment("", customerName, amt, mode, referenceNo)
                                    customerName = ""
                                    amountText = ""
                                    referenceNo = ""
                                    lastGpayStatus = null
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("record_payment_button")
                        ) { Text("Record Payment (Pending Verification)") }
                    }
                }
            }
        }
        if (payments.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.AccountBalanceWallet,
                    title = "No Payment Records",
                    subtitle = "Collected customer payments and verification statuses appear here."
                )
            }
        } else {
            items(payments, key = { it.id }) { pay ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("₹${"%.2f".format(pay.amountInr)} • ${pay.customerName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            StatusBadge(text = pay.status)
                        }
                        Text("${pay.mode} • Ref: ${pay.referenceNo} • By ${pay.collectedByName}", style = MaterialTheme.typography.bodyMedium)
                        if (role == UserRole.ADMIN && pay.status == "PENDING") {
                            Button(
                                onClick = { onUpdateStatus(pay.id, "VERIFIED") },
                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) { Text("Verify Payment") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LeavesModuleScreen(
    role: UserRole,
    leaves: List<LeaveRequest>,
    isSubmitting: Boolean,
    onCreateLeave: (type: String, start: String, end: String, reason: String) -> Unit,
    onUpdateStatus: (leaveId: String, status: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var leaveType by remember { mutableStateOf("CASUAL") }
    var startDate by remember { mutableStateOf("2026-12-01") }
    var endDate by remember { mutableStateOf("2026-12-02") }
    var reason by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Leave Request", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "All 365 days/year (including Sundays) are working days. Request leave for any non-working day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("CASUAL", "SICK", "EMERGENCY").forEach { t ->
                            FilterChip(
                                selected = leaveType == t,
                                onClick = { leaveType = t },
                                label = { Text(t) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startDate,
                            onValueChange = { startDate = it },
                            label = { Text("From (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endDate,
                            onValueChange = { endDate = it },
                            label = { Text("To (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (startDate.length != 10 || endDate.length != 10 || reason.trim().length < 3) {
                                onFeedback("Enter YYYY-MM-DD dates and reason (3+ chars).")
                            } else {
                                onCreateLeave(leaveType, startDate, endDate, reason)
                                reason = ""
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) { Text("Submit Leave Request") }
                }
            }
        }
        if (leaves.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.EventBusy,
                    title = "No Leave Requests",
                    subtitle = "Submitted leave requests and approvals appear here."
                )
            }
        } else {
            items(leaves, key = { it.id }) { leave ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${leave.staffName} • ${leave.leaveType}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            StatusBadge(text = leave.status)
                        }
                        Text("${leave.startDate} to ${leave.endDate} • ${leave.reason}", style = MaterialTheme.typography.bodyMedium)
                        if (role == UserRole.ADMIN && leave.status == "PENDING") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onUpdateStatus(leave.id, "APPROVED") },
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Approve") }
                                OutlinedButton(
                                    onClick = { onUpdateStatus(leave.id, "REJECTED") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Reject") }
                            }
                        }
                    }
                }
            }
        }
    }
}
