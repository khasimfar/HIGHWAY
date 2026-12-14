package com.example.ui.modules

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.theme.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminExpenseApprovalView(
    profile: UserProfile,
    expenses: List<ExpenseRecord>,
    upiConfig: UpiConfig,
    isSubmitting: Boolean,
    onReviewExpense: (expenseId: String, approved: Boolean, rejectionReason: String) -> Unit,
    onSaveUpiConfig: (upiId: String, payeeName: String, defaultNote: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var statusFilter by remember { mutableStateOf("PENDING") }
    var rejectTarget by remember { mutableStateOf<ExpenseRecord?>(null) }
    var rejectReason by remember { mutableStateOf("") }
    var showUpiSettings by remember { mutableStateOf(false) }

    var editUpiId by remember(upiConfig.companyUpiId) { mutableStateOf(upiConfig.companyUpiId) }
    var editPayeeName by remember(upiConfig.payeeName) { mutableStateOf(upiConfig.payeeName) }
    var editDefaultNote by remember(upiConfig.defaultNote) { mutableStateOf(upiConfig.defaultNote) }

    val filtered = remember(expenses, statusFilter) {
        if (statusFilter == "ALL") expenses else expenses.filter { it.approvalStatus == statusFilter }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Admin Expense Verification", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Verify UPI transaction references and live CameraX bills before approval.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { showUpiSettings = !showUpiSettings },
                            modifier = Modifier.testTag("toggle_upi_settings_button")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = "Configure Company UPI ID")
                        }
                    }

                    if (showUpiSettings) {
                        HorizontalDivider()
                        Text("Company Official UPI Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = editUpiId,
                            onValueChange = { editUpiId = it },
                            label = { Text("Company Payee UPI ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_upi_id_input")
                        )
                        OutlinedTextField(
                            value = editPayeeName,
                            onValueChange = { editPayeeName = it },
                            label = { Text("Payee Display Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_payee_name_input")
                        )
                        OutlinedTextField(
                            value = editDefaultNote,
                            onValueChange = { editDefaultNote = it },
                            label = { Text("Default Payment Note") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_upi_note_input")
                        )
                        Button(
                            onClick = {
                                if (!editUpiId.contains("@") || editPayeeName.trim().length < 2) {
                                    onFeedback("Enter a valid UPI ID and Payee name.")
                                } else {
                                    onSaveUpiConfig(editUpiId, editPayeeName, editDefaultNote)
                                    showUpiSettings = false
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("save_upi_config_button")
                        ) { Text("Save UPI Configuration") }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("PENDING", "APPROVED", "REJECTED", "ALL").forEach { st ->
                            FilterChip(
                                selected = statusFilter == st,
                                onClick = { statusFilter = st },
                                label = { Text(st) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.VerifiedUser,
                    title = "No $statusFilter Expenses",
                    subtitle = "Staff expense claims and UPI payment verifications appear here."
                )
            }
        } else {
            items(filtered, key = { it.id }) { exp ->
                AdminExpenseReviewCard(
                    expense = exp,
                    currentUid = profile.userId,
                    isBootstrappedAdmin = profile.email.equals(HighwayEyeRepository.PRIMARY_ADMIN_EMAIL, ignoreCase = true),
                    isSubmitting = isSubmitting,
                    onApprove = { onReviewExpense(exp.id, true, "") },
                    onOpenReject = {
                        rejectTarget = exp
                        rejectReason = ""
                    }
                )
            }
        }
    }

    rejectTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("Reject Expense Claim") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${target.employeeName} • ₹${"%.2f".format(target.amount)} (${ExpenseCategory.fromRaw(target.category).label})",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = rejectReason,
                        onValueChange = { rejectReason = it },
                        label = { Text("Rejection Reason (required)") },
                        modifier = Modifier.fillMaxWidth().testTag("reject_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (rejectReason.trim().length < 2) {
                            onFeedback("Enter a rejection reason (at least 2 characters).")
                        } else {
                            onReviewExpense(target.id, false, rejectReason)
                            rejectTarget = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("confirm_reject_expense_button")
                ) { Text("Confirm Reject") }
            },
            dismissButton = {
                TextButton(
                    onClick = { rejectTarget = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AdminExpenseReviewCard(
    expense: ExpenseRecord,
    currentUid: String,
    isBootstrappedAdmin: Boolean,
    isSubmitting: Boolean,
    onApprove: () -> Unit,
    onOpenReject: () -> Unit
) {
    val canReviewOwnOrOther = expense.userId != currentUid || isBootstrappedAdmin
    Card(shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "₹${"%.2f".format(expense.amount)} • ${ExpenseCategory.fromRaw(expense.category).label}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${expense.employeeName} (${expense.employeeId}) • ${expense.expenseDate}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(text = expense.approvalStatus)
            }
            Text(expense.description, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Method: ${ExpensePaymentMethod.fromRaw(expense.paymentMethod).label} | Ref: ${expense.transactionReference.ifBlank { "None" }}",
                style = MaterialTheme.typography.labelMedium
            )
            if (expense.paymentMethod == "GOOGLE_PAY" || expense.paymentMethod == "UPI") {
                Text(
                    "UPI Status: ${UpiPaymentStatus.fromRaw(expense.upiStatus).label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber
                )
            }
            ExpensePhotoStrip(billPhotoPath = expense.billPhotoPath, receiptUrl = expense.receiptUrl)

            if (expense.rejectionReason.isNotBlank()) {
                Text(
                    "Rejection Reason: ${expense.rejectionReason}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (expense.approvalStatus == "PENDING" && canReviewOwnOrOther) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onApprove,
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("approve_expense_${expense.id}")
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Approve")
                    }
                    OutlinedButton(
                        onClick = onOpenReject,
                        enabled = !isSubmitting,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("reject_expense_${expense.id}")
                    ) { Text("Reject") }
                }
            }
        }
    }
}

@Composable
fun ExpenseReportsView(
    expenses: List<ExpenseRecord>,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val employeeSummaries = remember(expenses) { ExpenseReportExporter.summarizeByEmployee(expenses) }
    val stamp = remember { SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            ExpenseReportExporter.writeExpensePdfToUri(context, uri, expenses)
                .onSuccess { onFeedback("Expense PDF report exported.") }
                .onFailure { onFeedback(it.message ?: "PDF export failed.") }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            ExpenseReportExporter.writeExpenseCsvToUri(context, uri, expenses)
                .onSuccess { onFeedback("Expense Excel CSV report exported.") }
                .onFailure { onFeedback(it.message ?: "CSV export failed.") }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Employee Expense Reports", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Export verified PDF statements or Excel-compatible CSV ledgers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { pdfLauncher.launch("HighwayEye_Expenses_$stamp.pdf") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("export_pdf_button")
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export PDF")
                        }
                        OutlinedButton(
                            onClick = { csvLauncher.launch("HighwayEye_Expenses_$stamp.csv") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("export_excel_csv_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export Excel")
                        }
                    }
                }
            }
        }

        if (employeeSummaries.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Description,
                    title = "No Report Data",
                    subtitle = "Submitted staff expenses will populate employee totals here."
                )
            }
        } else {
            items(employeeSummaries, key = { it.employeeId + it.employeeName }) { sum ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${sum.employeeName} (${sum.employeeId})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("₹${"%.2f".format(sum.totalAmount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${sum.count} claims", style = MaterialTheme.typography.labelMedium)
                            Text("Approved: ₹${"%.2f".format(sum.approvedAmount)}", style = MaterialTheme.typography.labelMedium, color = IndianGreen)
                            Text("Pending: ₹${"%.2f".format(sum.pendingAmount)}", style = MaterialTheme.typography.labelMedium, color = StatusAmber)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExpensePhotoStrip(
    billPhotoPath: String,
    receiptUrl: String,
    modifier: Modifier = Modifier
) {
    val billFile = remember(billPhotoPath) { billPhotoPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() } }
    val receiptFile = remember(receiptUrl) { receiptUrl.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() } }

    if (billFile == null && receiptFile == null && billPhotoPath.isBlank() && receiptUrl.isBlank()) return

    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (billFile != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    model = billFile,
                    contentDescription = "Captured bill photograph",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                )
                Text("Bill Photo", style = MaterialTheme.typography.labelSmall)
            }
        } else if (billPhotoPath.isNotBlank()) {
            Text("Bill attached", style = MaterialTheme.typography.labelSmall, color = IndianGreen)
        }
        if (receiptFile != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    model = receiptFile,
                    contentDescription = "Captured payment receipt photograph",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                )
                Text("Receipt", style = MaterialTheme.typography.labelSmall)
            }
        } else if (receiptUrl.isNotBlank()) {
            Text("Receipt attached", style = MaterialTheme.typography.labelSmall, color = IndianGreen)
        }
    }
}
