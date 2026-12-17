package com.example.ui.modules

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CompanyConfig
import com.example.data.GstDocument
import com.example.data.UpiLaunchRequest
import com.example.data.UpiPaymentHelper
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun UpiQrCollectionCard(
    companyConfig: CompanyConfig,
    amount: Double,
    reference: String,
    description: String,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "UPI QR Payment"
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val effectiveUpiId = remember(companyConfig.upiId) {
        UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId)
    }
    val payeeName = UpiPaymentHelper.DEFAULT_PAYEE_NAME
    val upiUriString = remember(effectiveUpiId, amount, reference, description) {
        UpiPaymentHelper.buildUpiUri(
            payeeUpiId = effectiveUpiId,
            payeeName = payeeName,
            amount = amount,
            transactionReference = reference.ifBlank { "HENBILL" },
            description = description.ifBlank { companyConfig.companyName }
        ).toString()
    }
    var showPaytmMerchantCard by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, NavyBlue.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .testTag("upi_qr_collection_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = "Payee: $payeeName • UPI: $effectiveUpiId",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = IndianGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (amount > 0.0) {
                    Surface(
                        color = IndianGreenContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${companyConfig.currencySymbol}${String.format(Locale.US, "%.2f", amount)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = OnIndianGreenContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = !showPaytmMerchantCard,
                    onClick = { showPaytmMerchantCard = false },
                    label = { Text("Amount UPI QR") },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                )
                FilterChip(
                    selected = showPaytmMerchantCard,
                    onClick = { showPaytmMerchantCard = true },
                    label = { Text("Paytm QR Card") },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                )
            }

            if (showPaytmMerchantCard) {
                Image(
                    painter = painterResource(id = R.drawable.upi_qr_7300100108),
                    contentDescription = "Paytm UPI QR for $payeeName ($effectiveUpiId)",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(IndianWhite)
                )
            } else {
                QrCodeImage(content = upiUriString, sizeDp = 168.dp)
            }

            Text(
                text = "Scan with Paytm, PhonePe, Google Pay, or BHIM • UPI ID: $effectiveUpiId",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(effectiveUpiId))
                        onFeedback("Copied UPI ID: $effectiveUpiId")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("copy_upi_id_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy UPI ID", maxLines = 1)
                }

                Button(
                    onClick = {
                        val intent = UpiPaymentHelper.buildUpiPaymentIntent(
                            context = context,
                            request = UpiLaunchRequest(
                                payeeUpiId = effectiveUpiId,
                                payeeName = payeeName,
                                amount = amount.coerceAtLeast(1.0),
                                transactionReference = reference.ifBlank { UpiPaymentHelper.generateTransactionReference("INV") },
                                description = description.ifBlank { "${companyConfig.companyName} Invoice" },
                                categoryLabel = "Invoice Payment",
                                odometerKm = 0L,
                                expenseDate = "",
                                billPhotoPath = "",
                                receiptUrl = "",
                                preferGooglePay = false
                            )
                        )
                        if (intent != null) {
                            runCatching {
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }.onFailure {
                                clipboardManager.setText(AnnotatedString(effectiveUpiId))
                                onFeedback("Could not open UPI app; copied UPI ID $effectiveUpiId.")
                            }
                        } else {
                            clipboardManager.setText(AnnotatedString(effectiveUpiId))
                            onFeedback("No UPI app detected. Copied UPI ID $effectiveUpiId — scan the QR above.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("open_upi_pay_app_button")
                ) {
                    Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pay UPI App", maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun UpiInvoiceQrDialog(
    doc: GstDocument,
    companyConfig: CompanyConfig,
    canRecordPayment: Boolean,
    isBusy: Boolean,
    onMarkPaid: (amount: Double, mode: String) -> Unit,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val payAmt = if (doc.balanceDue > 0.0) doc.balanceDue else doc.grandTotal
    val sym = companyConfig.currencySymbol.ifBlank { "₹" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("UPI Payment QR • ${doc.docNumber}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Customer: ${doc.partyName} • Total: $sym${String.format(Locale.US, "%.2f", doc.grandTotal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                UpiQrCollectionCard(
                    companyConfig = companyConfig,
                    amount = payAmt,
                    reference = doc.docNumber,
                    description = "Invoice ${doc.docNumber} - ${doc.partyName}",
                    onFeedback = onFeedback,
                    title = if (doc.balanceDue > 0.0) "Pay Balance Due" else "Invoice UPI QR"
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRecordPayment && doc.status == "FINALIZED" && doc.balanceDue > 0.0) {
                    Button(
                        onClick = {
                            onMarkPaid(doc.balanceDue, "UPI")
                            onDismiss()
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("dialog_mark_upi_paid_button")
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mark Paid (UPI)")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Close") }
            }
        }
    )
}
