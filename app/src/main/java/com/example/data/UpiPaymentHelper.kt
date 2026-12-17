package com.example.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import java.util.Locale
import java.util.UUID

data class UpiLaunchRequest(
    val payeeUpiId: String,
    val payeeName: String,
    val amount: Double,
    val transactionReference: String,
    val description: String,
    val categoryLabel: String,
    val odometerKm: Long,
    val expenseDate: String,
    val billPhotoPath: String,
    val receiptUrl: String,
    val preferGooglePay: Boolean
)

data class UpiPaymentResult(
    val status: UpiPaymentStatus,
    val transactionId: String,
    val responseCode: String,
    val transactionRef: String,
    val approvalRefNo: String,
    val rawResponse: String,
    val message: String
)

object UpiPaymentHelper {
    const val GOOGLE_PAY_PACKAGE = "com.google.android.apps.nbu.paisa.user"
    const val DEFAULT_UPI_ID = "7300100108@ptaxis"
    const val DEFAULT_PAYEE_NAME = "SYED KHASIM"

    fun resolveCompanyUpiId(rawUpiId: String?): String {
        val clean = rawUpiId?.trim().orEmpty()
        return when {
            clean.isBlank() -> DEFAULT_UPI_ID
            clean.equals("highwayeye@okicici", ignoreCase = true) -> DEFAULT_UPI_ID
            clean.equals("anamnetworks@okaxis", ignoreCase = true) -> DEFAULT_UPI_ID
            else -> clean
        }
    }

    fun generateTransactionReference(employeeId: String): String {
        val empClean = employeeId.replace(Regex("[^A-Za-z0-9]"), "").ifBlank { "HEN" }.take(8)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8).uppercase(Locale.US)
        return "HEN$empClean$suffix"
    }

    fun buildUpiUri(
        payeeUpiId: String,
        payeeName: String,
        amount: Double,
        transactionReference: String,
        description: String
    ): Uri {
        val formattedAmount = String.format(Locale.US, "%.2f", amount.coerceAtLeast(0.0))
        val builder = Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", resolveCompanyUpiId(payeeUpiId))
            .appendQueryParameter("pn", payeeName.trim().ifBlank { DEFAULT_PAYEE_NAME })
            .appendQueryParameter("tr", transactionReference.trim())
            .appendQueryParameter("tn", description.trim().ifBlank { "HIGHWAY EYE NETWORK" }.take(80))
            .appendQueryParameter("cu", "INR")
        if (amount > 0.0) {
            builder.appendQueryParameter("am", formattedAmount)
        }
        return builder.build()
    }

    fun isGooglePayInstalled(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        intent.setPackage(GOOGLE_PAY_PACKAGE)
        val matches = context.packageManager.queryIntentActivities(
            intent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        return matches.isNotEmpty()
    }

    fun hasAnyUpiApp(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        val matches = context.packageManager.queryIntentActivities(
            intent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        return matches.isNotEmpty()
    }

    fun buildUpiPaymentIntent(
        context: Context,
        request: UpiLaunchRequest
    ): Intent? {
        val uri = buildUpiUri(
            payeeUpiId = request.payeeUpiId,
            payeeName = request.payeeName,
            amount = request.amount,
            transactionReference = request.transactionReference,
            description = request.description
        )
        val baseIntent = Intent(Intent.ACTION_VIEW, uri)
        if (request.preferGooglePay && isGooglePayInstalled(context)) {
            baseIntent.setPackage(GOOGLE_PAY_PACKAGE)
            return baseIntent
        }
        val chooserCandidates = context.packageManager.queryIntentActivities(
            baseIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        if (chooserCandidates.isEmpty()) return null
        return Intent.createChooser(baseIntent, "Pay with UPI App")
    }

    fun parseUpiActivityResult(
        resultCode: Int,
        data: Intent?,
        fallbackRef: String
    ): UpiPaymentResult {
        val rawResponse = data?.getStringExtra("response").orEmpty()
        if (resultCode == Activity.RESULT_CANCELED && rawResponse.isBlank()) {
            return UpiPaymentResult(
                status = UpiPaymentStatus.CANCELLED,
                transactionId = "",
                responseCode = "",
                transactionRef = fallbackRef,
                approvalRefNo = "",
                rawResponse = "",
                message = "Payment cancelled before completion in UPI app."
            )
        }

        val parsed = parseQueryPairs(rawResponse)
        val rawStatus = (parsed["status"] ?: data?.getStringExtra("Status") ?: "").trim().uppercase(Locale.US)
        val txnId = (parsed["txnid"] ?: data?.getStringExtra("txnId") ?: "").trim()
        val txnRef = (parsed["txnref"] ?: data?.getStringExtra("txnRef") ?: fallbackRef).trim()
        val responseCode = (parsed["responsecode"] ?: "").trim()
        val approvalRef = (parsed["approvalrefno"] ?: "").trim()

        // Never claim verified settlement solely from Android ActivityResult.
        val mappedStatus = when {
            rawStatus == "SUCCESS" || rawStatus == "SUBMITTED" -> UpiPaymentStatus.CLIENT_REPORTED_SUCCESS
            rawStatus == "FAILURE" || rawStatus == "FAILED" -> UpiPaymentStatus.FAILED
            rawStatus == "CANCELLED" || rawStatus == "CANCELED" -> UpiPaymentStatus.CANCELLED
            resultCode == Activity.RESULT_OK && rawResponse.isBlank() -> UpiPaymentStatus.UNKNOWN
            else -> UpiPaymentStatus.UNKNOWN
        }

        val message = when (mappedStatus) {
            UpiPaymentStatus.CLIENT_REPORTED_SUCCESS ->
                "UPI app reported payment completion. Submit with CameraX receipt for Admin verification."
            UpiPaymentStatus.FAILED ->
                "UPI payment failed (${responseCode.ifBlank { "bank declined or error" }})."
            UpiPaymentStatus.CANCELLED ->
                "UPI payment was cancelled."
            else ->
                "UPI app returned without a definitive status. Verify in bank statement and attach receipt."
        }

        return UpiPaymentResult(
            status = mappedStatus,
            transactionId = txnId,
            responseCode = responseCode,
            transactionRef = txnRef.ifBlank { fallbackRef },
            approvalRefNo = approvalRef,
            rawResponse = rawResponse,
            message = message
        )
    }

    private fun parseQueryPairs(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        raw.split("&").forEach { pair ->
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = Uri.decode(pair.substring(0, idx)).trim().lowercase(Locale.US)
                val value = Uri.decode(pair.substring(idx + 1)).trim()
                result[key] = value
            }
        }
        return result
    }
}
