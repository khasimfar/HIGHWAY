package com.example.ui.modules

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ExpenseSubScreen(val title: String) {
    DASHBOARD("Dashboard"),
    NEW_EXPENSE("New Expense"),
    UPI_LAUNCHER("Google Pay / UPI"),
    PAYMENT_RESULT("Payment Result"),
    RECEIPT_UPLOAD("Receipt Upload"),
    HISTORY("History"),
    ADMIN_APPROVAL("Admin Approval"),
    REPORTS("Reports")
}

@Composable
fun ExpenseWorkspaceScreen(
    profile: UserProfile,
    expenses: List<ExpenseRecord>,
    upiConfig: UpiConfig,
    isSubmitting: Boolean,
    onSubmitExpense: (
        category: String,
        amount: Double,
        odometerKm: Long,
        description: String,
        paymentMethod: String,
        upiPayeeId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String,
        expenseDate: String
    ) -> Unit,
    onAttachEvidence: (
        expenseId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String
    ) -> Unit,
    onReviewExpense: (expenseId: String, approved: Boolean, rejectionReason: String) -> Unit,
    onSaveUpiConfig: (upiId: String, payeeName: String, defaultNote: String) -> Unit,
    onFeedback: (String) -> Unit,
    startInUpiLauncher: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    var activeSubScreen by remember(startInUpiLauncher) {
        mutableStateOf(if (startInUpiLauncher) ExpenseSubScreen.UPI_LAUNCHER else ExpenseSubScreen.DASHBOARD)
    }
    var pendingUpiRequest by remember { mutableStateOf<UpiLaunchRequest?>(null) }
    var latestPaymentResult by remember { mutableStateOf<UpiPaymentResult?>(null) }
    var activeReceiptTargetId by remember { mutableStateOf<String?>(null) }

    // Draft form state shared between New Expense, UPI Launcher, Payment Result, and Receipt Upload
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var draftCategory by remember { mutableStateOf(ExpenseCategory.PETROL) }
    var draftAmountText by remember { mutableStateOf("") }
    var draftDate by remember { mutableStateOf(today) }
    var draftOdometer by remember { mutableStateOf("0") }
    var draftDescription by remember { mutableStateOf("") }
    var draftMethod by remember { mutableStateOf(ExpensePaymentMethod.GOOGLE_PAY) }
    var draftTxnRef by remember { mutableStateOf("") }
    var draftUpiStatus by remember { mutableStateOf(UpiPaymentStatus.INITIATED) }
    var draftBillPhotoPath by remember { mutableStateOf("") }
    var draftReceiptPhotoPath by remember { mutableStateOf("") }

    BackHandler(enabled = activeSubScreen != ExpenseSubScreen.DASHBOARD) {
        activeSubScreen = ExpenseSubScreen.DASHBOARD
    }

    val upiLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val ref = pendingUpiRequest?.transactionReference ?: draftTxnRef
        val parsed = UpiPaymentHelper.parseUpiActivityResult(
            resultCode = activityResult.resultCode,
            data = activityResult.data,
            fallbackRef = ref
        )
        latestPaymentResult = parsed
        draftUpiStatus = parsed.status
        draftTxnRef = parsed.transactionId.ifBlank { parsed.transactionRef }
        activeSubScreen = ExpenseSubScreen.PAYMENT_RESULT
    }

    val availableTabs = remember(isAdmin) {
        buildList {
            add(ExpenseSubScreen.DASHBOARD)
            add(ExpenseSubScreen.NEW_EXPENSE)
            add(ExpenseSubScreen.UPI_LAUNCHER)
            add(ExpenseSubScreen.RECEIPT_UPLOAD)
            add(ExpenseSubScreen.HISTORY)
            if (isAdmin) {
                add(ExpenseSubScreen.ADMIN_APPROVAL)
                add(ExpenseSubScreen.REPORTS)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            availableTabs.forEach { tab ->
                FilterChip(
                    selected = activeSubScreen == tab,
                    onClick = { activeSubScreen = tab },
                    label = { Text(tab.title) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("expense_tab_${tab.name.lowercase()}")
                )
            }
        }
        TricolourAccentBar(height = 3.dp)

        when (activeSubScreen) {
            ExpenseSubScreen.DASHBOARD -> StaffExpenseDashboardView(
                todayKey = today,
                expenses = expenses,
                isAdmin = isAdmin,
                onOpenNewExpense = { cat ->
                    if (cat != null) draftCategory = cat
                    activeSubScreen = ExpenseSubScreen.NEW_EXPENSE
                },
                onOpenUpiLauncher = { activeSubScreen = ExpenseSubScreen.UPI_LAUNCHER },
                onOpenReceiptUpload = { activeSubScreen = ExpenseSubScreen.RECEIPT_UPLOAD },
                onOpenHistory = { activeSubScreen = ExpenseSubScreen.HISTORY },
                onOpenAdminApproval = { activeSubScreen = ExpenseSubScreen.ADMIN_APPROVAL },
                onOpenReports = { activeSubScreen = ExpenseSubScreen.REPORTS }
            )

            ExpenseSubScreen.NEW_EXPENSE -> NewExpenseFormView(
                category = draftCategory,
                onCategoryChange = { draftCategory = it },
                amountText = draftAmountText,
                onAmountChange = { draftAmountText = it },
                expenseDate = draftDate,
                onDateChange = { draftDate = it },
                odometerText = draftOdometer,
                onOdometerChange = { draftOdometer = it },
                description = draftDescription,
                onDescriptionChange = { draftDescription = it },
                paymentMethod = draftMethod,
                onMethodChange = { draftMethod = it },
                transactionRef = draftTxnRef,
                onTransactionRefChange = { draftTxnRef = it },
                billPhotoPath = draftBillPhotoPath,
                onBillPhotoCaptured = { draftBillPhotoPath = it },
                receiptPhotoPath = draftReceiptPhotoPath,
                onReceiptPhotoCaptured = { draftReceiptPhotoPath = it },
                isSubmitting = isSubmitting,
                onProceedToUpi = {
                    val amt = draftAmountText.toDoubleOrNull() ?: 0.0
                    if (amt <= 0.0) {
                        onFeedback("Enter an INR amount greater than 0 before launching UPI.")
                    } else {
                        if (draftTxnRef.isBlank()) {
                            draftTxnRef = UpiPaymentHelper.generateTransactionReference(profile.employeeId)
                        }
                        if (draftDescription.isBlank()) {
                            draftDescription = "${draftCategory.label} - ${profile.employeeId}"
                        }
                        activeSubScreen = ExpenseSubScreen.UPI_LAUNCHER
                    }
                },
                onSubmit = {
                    val amt = draftAmountText.toDoubleOrNull() ?: 0.0
                    if (amt <= 0.0 || draftDescription.trim().length < 2) {
                        onFeedback("Enter valid INR amount and expense description.")
                    } else if (draftDate.trim().length != 10) {
                        onFeedback("Enter date in YYYY-MM-DD format.")
                    } else if (draftBillPhotoPath.isBlank()) {
                        onFeedback("Capture a live CameraX bill photograph before submitting.")
                    } else {
                        val upiStatus = if (draftMethod == ExpensePaymentMethod.GOOGLE_PAY || draftMethod == ExpensePaymentMethod.UPI) {
                            draftUpiStatus.name
                        } else UpiPaymentStatus.NOT_APPLICABLE.name
                        onSubmitExpense(
                            draftCategory.name,
                            amt,
                            draftOdometer.toLongOrNull() ?: 0L,
                            draftDescription,
                            draftMethod.name,
                            if (draftMethod == ExpensePaymentMethod.GOOGLE_PAY || draftMethod == ExpensePaymentMethod.UPI) upiConfig.companyUpiId else "",
                            draftTxnRef,
                            upiStatus,
                            draftBillPhotoPath,
                            draftReceiptPhotoPath,
                            draftDate
                        )
                        draftAmountText = ""
                        draftDescription = ""
                        draftTxnRef = ""
                        draftBillPhotoPath = ""
                        draftReceiptPhotoPath = ""
                        activeSubScreen = ExpenseSubScreen.HISTORY
                    }
                }
            )

            ExpenseSubScreen.UPI_LAUNCHER -> UpiPaymentLauncherView(
                profile = profile,
                upiConfig = upiConfig,
                amountText = draftAmountText,
                onAmountChange = { draftAmountText = it },
                description = draftDescription,
                onDescriptionChange = { draftDescription = it },
                paymentRef = draftTxnRef.ifBlank {
                    UpiPaymentHelper.generateTransactionReference(profile.employeeId).also { draftTxnRef = it }
                },
                onLaunchUpi = { preferGpay, payeeUpi, amount, ref, note ->
                    val req = UpiLaunchRequest(
                        payeeUpiId = payeeUpi,
                        payeeName = upiConfig.payeeName,
                        amount = amount,
                        transactionReference = ref,
                        description = note,
                        categoryLabel = draftCategory.label,
                        odometerKm = draftOdometer.toLongOrNull() ?: 0L,
                        expenseDate = draftDate,
                        billPhotoPath = draftBillPhotoPath,
                        receiptUrl = draftReceiptPhotoPath,
                        preferGooglePay = preferGpay
                    )
                    pendingUpiRequest = req
                    draftTxnRef = ref
                    draftAmountText = "%.2f".format(Locale.US, amount)
                    draftDescription = note
                    draftMethod = if (preferGpay) ExpensePaymentMethod.GOOGLE_PAY else ExpensePaymentMethod.UPI
                    val intent = UpiPaymentHelper.buildUpiPaymentIntent(context, req)
                    if (intent == null) {
                        latestPaymentResult = UpiPaymentResult(
                            status = UpiPaymentStatus.UNKNOWN,
                            transactionId = "",
                            responseCode = "NO_UPI_APP",
                            transactionRef = ref,
                            approvalRefNo = "",
                            rawResponse = "",
                            message = "No UPI payment app (Google Pay / PhonePe / BHIM) detected on this device."
                        )
                        draftUpiStatus = UpiPaymentStatus.UNKNOWN
                        activeSubScreen = ExpenseSubScreen.PAYMENT_RESULT
                    } else {
                        upiLauncher.launch(intent)
                    }
                },
                onFeedback = onFeedback
            )

            ExpenseSubScreen.PAYMENT_RESULT -> UpiPaymentResultView(
                result = latestPaymentResult,
                amountText = draftAmountText,
                payeeUpi = upiConfig.companyUpiId,
                onAttachReceiptAndSubmit = { activeSubScreen = ExpenseSubScreen.NEW_EXPENSE },
                onRetryUpi = { activeSubScreen = ExpenseSubScreen.UPI_LAUNCHER }
            )

            ExpenseSubScreen.RECEIPT_UPLOAD -> ReceiptUploadView(
                expenses = expenses.filter { it.userId == profile.userId && it.approvalStatus == "PENDING" },
                selectedExpenseId = activeReceiptTargetId,
                onSelectExpense = { activeReceiptTargetId = it },
                isSubmitting = isSubmitting,
                onSaveReceipt = { expenseId, txnRef, billPath, receiptPath ->
                    val existing = expenses.firstOrNull { it.id == expenseId }
                    onAttachEvidence(
                        expenseId,
                        txnRef,
                        existing?.upiStatus ?: UpiPaymentStatus.UNKNOWN.name,
                        billPath,
                        receiptPath
                    )
                    activeSubScreen = ExpenseSubScreen.HISTORY
                },
                onFeedback = onFeedback
            )

            ExpenseSubScreen.HISTORY -> StaffExpenseHistoryView(
                expenses = expenses.filter { it.userId == profile.userId },
                onUploadReceiptFor = { expId ->
                    activeReceiptTargetId = expId
                    activeSubScreen = ExpenseSubScreen.RECEIPT_UPLOAD
                }
            )

            ExpenseSubScreen.ADMIN_APPROVAL -> if (isAdmin) {
                AdminExpenseApprovalView(
                    profile = profile,
                    expenses = expenses,
                    upiConfig = upiConfig,
                    isSubmitting = isSubmitting,
                    onReviewExpense = onReviewExpense,
                    onSaveUpiConfig = onSaveUpiConfig,
                    onFeedback = onFeedback
                )
            }

            ExpenseSubScreen.REPORTS -> if (isAdmin) {
                ExpenseReportsView(
                    expenses = expenses,
                    onFeedback = onFeedback
                )
            }
        }
    }
}

@Composable
private fun StaffExpenseDashboardView(
    todayKey: String,
    expenses: List<ExpenseRecord>,
    isAdmin: Boolean,
    onOpenNewExpense: (ExpenseCategory?) -> Unit,
    onOpenUpiLauncher: () -> Unit,
    onOpenReceiptUpload: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAdminApproval: () -> Unit,
    onOpenReports: () -> Unit
) {
    val todayTotal = remember(expenses, todayKey) {
        expenses.filter { it.expenseDate == todayKey }.sumOf { it.amount }
    }
    val pendingTotal = remember(expenses) {
        expenses.filter { it.approvalStatus == "PENDING" }.sumOf { it.amount }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Staff Expenses & UPI", style = MaterialTheme.typography.titleLarge, color = IndianWhite)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Today's expenses", style = MaterialTheme.typography.labelMedium, color = IndianWhite.copy(alpha = 0.78f))
                            Text("₹${"%.2f".format(todayTotal)}", style = MaterialTheme.typography.headlineSmall, color = Saffron, fontWeight = FontWeight.Bold)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pending approval", style = MaterialTheme.typography.labelMedium, color = IndianWhite.copy(alpha = 0.78f))
                            Text("₹${"%.2f".format(pendingTotal)}", style = MaterialTheme.typography.headlineSmall, color = IndianWhite, fontWeight = FontWeight.Bold)
                        }
                    }
                    TricolourAccentBar()
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenUpiLauncher,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("launch_gpay_quick_button")
                ) {
                    Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pay via GPay/UPI")
                }
                OutlinedButton(
                    onClick = { onOpenNewExpense(null) },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("new_expense_quick_button")
                ) {
                    Icon(Icons.Default.AddCard, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Expense")
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Expense Functions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onOpenNewExpense(ExpenseCategory.PETROL) },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Petrol") }
                        OutlinedButton(
                            onClick = { onOpenNewExpense(ExpenseCategory.FOOD) },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Food & Travel") }
                        OutlinedButton(
                            onClick = { onOpenNewExpense(ExpenseCategory.FIBER_CABLE_MATERIALS) },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Materials") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenReceiptUpload,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Upload Receipt") }
                        OutlinedButton(
                            onClick = onOpenHistory,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Expense History") }
                    }
                    if (isAdmin) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onOpenAdminApproval,
                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text("Admin Approval") }
                            OutlinedButton(
                                onClick = onOpenReports,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text("Export Reports") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewExpenseFormView(
    category: ExpenseCategory,
    onCategoryChange: (ExpenseCategory) -> Unit,
    amountText: String,
    onAmountChange: (String) -> Unit,
    expenseDate: String,
    onDateChange: (String) -> Unit,
    odometerText: String,
    onOdometerChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    paymentMethod: ExpensePaymentMethod,
    onMethodChange: (ExpensePaymentMethod) -> Unit,
    transactionRef: String,
    onTransactionRefChange: (String) -> Unit,
    billPhotoPath: String,
    onBillPhotoCaptured: (String) -> Unit,
    receiptPhotoPath: String,
    onReceiptPhotoCaptured: (String) -> Unit,
    isSubmitting: Boolean,
    onProceedToUpi: () -> Unit,
    onSubmit: () -> Unit
) {
    var captureTarget by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("New Staff Expense Form", style = MaterialTheme.typography.titleLarge)
                    Text("Category", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExpenseCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { onCategoryChange(cat) },
                                label = { Text(cat.label) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = onAmountChange,
                            label = { Text("Amount (INR)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("expense_amount_input")
                        )
                        OutlinedTextField(
                            value = expenseDate,
                            onValueChange = onDateChange,
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("expense_date_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = odometerText,
                            onValueChange = { onOdometerChange(it.filter(Char::isDigit)) },
                            label = { Text("Odometer (km)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                        OutlinedTextField(
                            value = transactionRef,
                            onValueChange = onTransactionRefChange,
                            label = { Text("UPI Transaction Ref") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f).testTag("expense_txn_ref_input")
                        )
                    }

                    OutlinedTextField(
                        value = description,
                        onValueChange = onDescriptionChange,
                        label = { Text("Expense Description / Site") },
                        modifier = Modifier.fillMaxWidth().testTag("expense_desc_input")
                    )

                    Text("Payment Method", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExpensePaymentMethod.entries.forEach { m ->
                            FilterChip(
                                selected = paymentMethod == m,
                                onClick = { onMethodChange(m) },
                                label = { Text(m.label) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    Text("Live CameraX Verification Photos (No Gallery)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { captureTarget = "BILL" },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("capture_bill_photo_button")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (billPhotoPath.isBlank()) "Capture Bill*" else "Retake Bill")
                        }
                        OutlinedButton(
                            onClick = { captureTarget = "RECEIPT" },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("capture_receipt_photo_button")
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (receiptPhotoPath.isBlank()) "Capture Receipt" else "Retake Receipt")
                        }
                    }

                    ExpensePhotoStrip(billPhotoPath = billPhotoPath, receiptUrl = receiptPhotoPath)

                    if (paymentMethod == ExpensePaymentMethod.GOOGLE_PAY || paymentMethod == ExpensePaymentMethod.UPI) {
                        OutlinedButton(
                            onClick = onProceedToUpi,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("pay_with_upi_form_button")
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Launch Google Pay / UPI Before Submitting")
                        }
                    }

                    Button(
                        onClick = onSubmit,
                        enabled = !isSubmitting,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("submit_expense_button")
                    ) { Text("Submit Expense for Admin Approval") }
                }
            }
        }
    }

    if (captureTarget != null) {
        val isBill = captureTarget == "BILL"
        CameraXPhotoCaptureDialog(
            title = if (isBill) "Capture Live Bill Photo" else "Capture Payment Receipt",
            subtitle = "Use CameraX to photograph the physical vendor bill or UPI receipt screen.",
            filePrefix = if (isBill) "bill" else "receipt",
            onDismiss = { captureTarget = null },
            onCaptured = { path ->
                if (isBill) onBillPhotoCaptured(path) else onReceiptPhotoCaptured(path)
                captureTarget = null
            }
        )
    }
}

@Composable
private fun UpiPaymentLauncherView(
    profile: UserProfile,
    upiConfig: UpiConfig,
    amountText: String,
    onAmountChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    paymentRef: String,
    onLaunchUpi: (preferGpay: Boolean, payeeUpi: String, amount: Double, ref: String, note: String) -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    var payeeUpi by remember(upiConfig.companyUpiId) { mutableStateOf(upiConfig.companyUpiId) }
    val gpayInstalled = remember { UpiPaymentHelper.isGooglePayInstalled(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Google Pay / UPI Payment Launcher", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        StatusBadge(text = if (gpayInstalled) "GOOGLE PAY READY" else "UPI CHOOSER")
                    }
                    Text(
                        "Payee: ${upiConfig.payeeName} • Staff: ${profile.name} (${profile.employeeId})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = payeeUpi,
                        onValueChange = { payeeUpi = it },
                        label = { Text("Payee UPI ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("upi_payee_input")
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = onAmountChange,
                        label = { Text("Payment Amount (INR)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("upi_amount_input")
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = onDescriptionChange,
                        label = { Text("Company Payment Description") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("upi_note_input")
                    )
                    Text("Reference ID: $paymentRef", style = MaterialTheme.typography.labelLarge, color = NavyBlue)

                    val previewAmt = amountText.toDoubleOrNull() ?: 0.0
                    if (payeeUpi.contains("@") && previewAmt > 0.0) {
                        val upiQrUri = remember(payeeUpi, previewAmt, paymentRef, description, upiConfig) {
                            UpiPaymentHelper.buildUpiUri(
                                payeeUpiId = payeeUpi,
                                payeeName = upiConfig.payeeName,
                                amount = previewAmt,
                                transactionReference = paymentRef,
                                description = description.ifBlank { upiConfig.defaultNote }
                            ).toString()
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QrCodeImage(content = upiQrUri, sizeDp = 156.dp)
                            Text(
                                "Scan with Google Pay or any UPI app (₹${"%.2f".format(previewAmt)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        "Security Notice: Highway Eye never requests or stores UPI PINs, banking passwords, or card credentials.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            if (!payeeUpi.contains("@") || amt <= 0.0) {
                                onFeedback("Enter a valid Payee UPI ID and INR amount > 0.")
                            } else {
                                onLaunchUpi(
                                    true,
                                    payeeUpi,
                                    amt,
                                    paymentRef,
                                    description.ifBlank { upiConfig.defaultNote }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("launch_google_pay_button")
                    ) {
                        Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (gpayInstalled) "Pay with Google Pay" else "Launch Google Pay / UPI")
                    }

                    OutlinedButton(
                        onClick = {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            if (!payeeUpi.contains("@") || amt <= 0.0) {
                                onFeedback("Enter a valid Payee UPI ID and INR amount > 0.")
                            } else {
                                onLaunchUpi(
                                    false,
                                    payeeUpi,
                                    amt,
                                    paymentRef,
                                    description.ifBlank { upiConfig.defaultNote }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("launch_any_upi_button")
                    ) { Text("Choose Any Installed UPI App") }
                }
            }
        }
    }
}

@Composable
private fun UpiPaymentResultView(
    result: UpiPaymentResult?,
    amountText: String,
    payeeUpi: String,
    onAttachReceiptAndSubmit: () -> Unit,
    onRetryUpi: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("UPI Payment Result", style = MaterialTheme.typography.titleLarge)
                    if (result == null) {
                        Text("No UPI payment launched yet in this session.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        StatusBadge(text = result.status.name)
                        Text(result.message, style = MaterialTheme.typography.bodyMedium)
                        HorizontalDivider()
                        Text("Payee UPI: $payeeUpi", style = MaterialTheme.typography.bodySmall)
                        Text("Amount: ₹${amountText.ifBlank { "0.00" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Payment Ref (tr): ${result.transactionRef}", style = MaterialTheme.typography.bodySmall)
                        Text("UPI Txn ID: ${result.transactionId.ifBlank { "Not returned by UPI app" }}", style = MaterialTheme.typography.bodySmall)
                        if (result.responseCode.isNotBlank()) {
                            Text("Response Code: ${result.responseCode}", style = MaterialTheme.typography.bodySmall)
                        }
                        Surface(
                            color = SaffronContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Important: Returning from a UPI app is treated as client-reported only. Capture your bill/receipt via CameraX and submit for Admin verification.",
                                style = MaterialTheme.typography.labelMedium,
                                color = OnSaffronContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onAttachReceiptAndSubmit,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("proceed_to_expense_form_button")
                            ) { Text("Attach Bill & Submit") }
                            OutlinedButton(
                                onClick = onRetryUpi,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text("Retry UPI") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptUploadView(
    expenses: List<ExpenseRecord>,
    selectedExpenseId: String?,
    onSelectExpense: (String) -> Unit,
    isSubmitting: Boolean,
    onSaveReceipt: (expenseId: String, txnRef: String, billPhotoPath: String, receiptPhotoPath: String) -> Unit,
    onFeedback: (String) -> Unit
) {
    val activeId = selectedExpenseId ?: expenses.firstOrNull()?.id
    val selected = expenses.firstOrNull { it.id == activeId }
    var txnRef by remember(selected?.id) { mutableStateOf(selected?.transactionReference.orEmpty()) }
    var billPath by remember(selected?.id) { mutableStateOf(selected?.billPhotoPath.orEmpty()) }
    var receiptPath by remember(selected?.id) { mutableStateOf(selected?.receiptUrl.orEmpty()) }
    var captureMode by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Live CameraX Receipt Upload", style = MaterialTheme.typography.titleLarge)
                    if (expenses.isEmpty()) {
                        Text(
                            "No pending expenses require receipt updates. Approved expenses are locked.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text("Select Pending Expense", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            expenses.forEach { exp ->
                                FilterChip(
                                    selected = exp.id == activeId,
                                    onClick = { onSelectExpense(exp.id) },
                                    label = { Text("₹${"%.0f".format(exp.amount)} • ${ExpenseCategory.fromRaw(exp.category).label}") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = txnRef,
                            onValueChange = { txnRef = it },
                            label = { Text("UPI Transaction Reference") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { captureMode = "BILL" },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text(if (billPath.isBlank()) "Capture Bill" else "Retake Bill") }
                            OutlinedButton(
                                onClick = { captureMode = "RECEIPT" },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text(if (receiptPath.isBlank()) "Capture Receipt" else "Retake Receipt") }
                        }
                        ExpensePhotoStrip(billPhotoPath = billPath, receiptUrl = receiptPath)
                        Button(
                            onClick = {
                                val targetId = activeId
                                if (targetId.isNullOrBlank()) {
                                    onFeedback("Select a pending expense first.")
                                } else if (billPath.isBlank() && receiptPath.isBlank()) {
                                    onFeedback("Capture a live CameraX bill or receipt photo first.")
                                } else {
                                    onSaveReceipt(targetId, txnRef, billPath, receiptPath)
                                }
                            },
                            enabled = !isSubmitting && activeId != null,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("save_receipt_upload_button")
                        ) { Text("Save Receipt Evidence") }
                    }
                }
            }
        }
    }

    if (captureMode != null) {
        val isBill = captureMode == "BILL"
        CameraXPhotoCaptureDialog(
            title = if (isBill) "Capture Vendor Bill" else "Capture Payment Receipt",
            subtitle = "Live CameraX verification only. Gallery selection is disabled.",
            filePrefix = if (isBill) "bill" else "receipt",
            onDismiss = { captureMode = null },
            onCaptured = { path ->
                if (isBill) billPath = path else receiptPath = path
                captureMode = null
            }
        )
    }
}

@Composable
private fun StaffExpenseHistoryView(
    expenses: List<ExpenseRecord>,
    onUploadReceiptFor: (String) -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    val filtered = remember(expenses, filter) {
        if (filter == "ALL") expenses else expenses.filter { it.approvalStatus == filter }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "PENDING", "APPROVED", "REJECTED").forEach { st ->
                    FilterChip(
                        selected = filter == st,
                        onClick = { filter = st },
                        label = { Text(st) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.TwoWheeler,
                    title = "No Expense Records",
                    subtitle = "Your submitted petrol, food, travel, and material claims appear here."
                )
            }
        } else {
            items(filtered, key = { it.id }) { exp ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "₹${"%.2f".format(exp.amount)} • ${ExpenseCategory.fromRaw(exp.category).label}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            StatusBadge(text = exp.approvalStatus)
                        }
                        Text("${exp.expenseDate} • ${exp.description}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Method: ${ExpensePaymentMethod.fromRaw(exp.paymentMethod).label} | Ref: ${exp.transactionReference.ifBlank { "N/A" }}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        ExpensePhotoStrip(billPhotoPath = exp.billPhotoPath, receiptUrl = exp.receiptUrl)
                        if (exp.rejectionReason.isNotBlank()) {
                            Text(
                                "Rejected: ${exp.rejectionReason}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (exp.approvalStatus == "PENDING") {
                            OutlinedButton(
                                onClick = { onUploadReceiptFor(exp.id) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) { Text("Update Receipt / UPI Ref") }
                        }
                    }
                }
            }
        }
    }
}
