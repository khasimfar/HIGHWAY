package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

@Keep
@IgnoreExtraProperties
data class SuperPhoneConfig(
    @DocumentId val id: String = "primary",
    val enabled: Boolean = false,
    val providerName: String = "Super Phone API",
    val apiBaseUrl: String = "",
    val callerIdNumber: String = "",
    val accountSid: String = "",
    val autoNotifyOnTicketCreate: Boolean = true,
    val autoCallOnUrgentTicket: Boolean = false,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SuperPhoneCallJob(
    @DocumentId val id: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val callType: String = "CLICK_TO_CALL", // CLICK_TO_CALL | TICKET_ALERT | FOLLOW_UP | TEST_CALL
    val providerName: String = "Super Phone API",
    val status: String = "QUEUED", // QUEUED | DISPATCHED | FAILED | DIALED_LOCAL
    val messageSummary: String = "",
    val responseCode: Int = 0,
    val initiatedByUid: String = "",
    val initiatedByName: String = "",
    val createdAtIso: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

fun launchPhoneDialer(
    context: Context,
    phoneNumber: String,
    onError: (String) -> Unit
) {
    val cleanPhone = phoneNumber.filter { it.isDigit() || it == '+' }
    if (cleanPhone.length < 6) {
        onError("Enter a valid phone number to dial.")
        return
    }
    try {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanPhone")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        onError("No dialer app available on this device.")
    }
}

class SuperPhoneRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private fun requireUid(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("Please sign in to continue.")

    fun observeConfig(): Flow<SuperPhoneConfig> = flow {
        requireUid()
        emitAll(
            db.collection("super_phone_config").document("primary")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            SuperPhoneConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: SuperPhoneConfig()
                    } else {
                        SuperPhoneConfig()
                    }
                }
        )
    }

    fun observeCallLogs(): Flow<List<SuperPhoneCallJob>> = flow {
        requireUid()
        emitAll(
            db.collection("super_phone_calls")
                .limit(100)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        SuperPhoneCallJob::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
        )
    }

    suspend fun saveConfig(
        enabled: Boolean,
        providerName: String,
        apiBaseUrl: String,
        callerIdNumber: String,
        accountSid: String,
        autoNotifyOnTicketCreate: Boolean,
        autoCallOnUrgentTicket: Boolean
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            val cleanUrl = apiBaseUrl.trim()
            if (cleanUrl.isNotEmpty() && !cleanUrl.startsWith("https://", ignoreCase = true)) {
                return Result.failure(IllegalArgumentException("Super Phone API URL must start with https://"))
            }
            val ref = db.collection("super_phone_config").document("primary")
            val exists = ref.get().await().exists()
            val payload = mutableMapOf<String, Any>(
                "enabled" to enabled,
                "providerName" to providerName.trim().ifBlank { "Super Phone API" }.take(80),
                "apiBaseUrl" to cleanUrl.take(300),
                "callerIdNumber" to callerIdNumber.trim().take(30),
                "accountSid" to accountSid.trim().take(120),
                "autoNotifyOnTicketCreate" to autoNotifyOnTicketCreate,
                "autoCallOnUrgentTicket" to autoCallOnUrgentTicket,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!exists) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                ref.set(payload).await()
            } else {
                ref.update(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "super_phone_config/primary")
            Result.failure(e)
        }
    }

    suspend fun dispatchSuperPhoneCall(
        config: SuperPhoneConfig,
        actor: UserProfile,
        customerName: String,
        customerPhone: String,
        ticketId: String = "",
        ticketNumber: String = "",
        callType: String = "CLICK_TO_CALL",
        messageSummary: String = "",
        sessionApiToken: String = ""
    ): Result<String> {
        return try {
            val uid = requireUid()
            val cleanPhone = customerPhone.filter { it.isDigit() || it == '+' }.take(30)
            require(cleanPhone.length >= 6) { "Valid customer phone number (6+ digits) is required." }
            val cleanName = customerName.trim().ifBlank { "Customer" }.take(100)
            val cleanMsg = messageSummary.trim()
                .ifBlank { "Highway Eye call for ticket ${ticketNumber.ifBlank { "support" }}" }
                .take(300)
            val nowUtc = TicketScheduling.nowUtcIso()

            var status = if (config.enabled) "QUEUED" else "DIALED_LOCAL"
            var responseCode = 0
            val cleanUrl = config.apiBaseUrl.trim()
            val cleanToken = sessionApiToken.trim()

            if (config.enabled && cleanUrl.startsWith("https://", ignoreCase = true) && cleanToken.isNotEmpty()) {
                val (httpCode, ok) = withContext(Dispatchers.IO) {
                    postJsonToSuperPhoneApi(
                        urlString = cleanUrl,
                        bearerToken = cleanToken,
                        providerName = config.providerName,
                        callerId = config.callerIdNumber,
                        accountSid = config.accountSid,
                        customerPhone = cleanPhone,
                        customerName = cleanName,
                        ticketNumber = ticketNumber,
                        callType = callType,
                        message = cleanMsg
                    )
                }
                responseCode = httpCode
                status = if (ok) "DISPATCHED" else "FAILED"
            }

            val payload = mapOf(
                "customerName" to cleanName,
                "customerPhone" to cleanPhone,
                "ticketId" to ticketId.take(128),
                "ticketNumber" to ticketNumber.take(50),
                "callType" to callType.take(30),
                "providerName" to config.providerName.ifBlank { "Super Phone API" }.take(80),
                "status" to status,
                "messageSummary" to cleanMsg,
                "responseCode" to responseCode,
                "initiatedByUid" to uid,
                "initiatedByName" to actor.name.trim().ifBlank { actor.userRole.label }.take(100),
                "createdAtIso" to nowUtc,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("super_phone_calls").add(payload).await()

            val resultMsg = when (status) {
                "DISPATCHED" -> "Super Phone API call dispatched to $cleanPhone (HTTP $responseCode)."
                "FAILED" -> "Super Phone API returned HTTP $responseCode — logged & ready for retry."
                "QUEUED" -> "Super Phone API call queued for $cleanPhone."
                else -> "Logged local dial for $cleanPhone."
            }
            Result.success(resultMsg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "super_phone_calls")
            Result.failure(e)
        }
    }

    private fun postJsonToSuperPhoneApi(
        urlString: String,
        bearerToken: String,
        providerName: String,
        callerId: String,
        accountSid: String,
        customerPhone: String,
        customerName: String,
        ticketNumber: String,
        callType: String,
        message: String
    ): Pair<Int, Boolean> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            val body = JSONObject().apply {
                put("provider", providerName)
                put("accountSid", accountSid)
                put("from", callerId)
                put("to", customerPhone)
                put("customerName", customerName)
                put("ticketNumber", ticketNumber)
                put("callType", callType)
                put("message", message)
            }.toString()
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            val code = conn.responseCode
            code to (code in 200..299)
        } catch (_: Exception) {
            0 to false
        } finally {
            conn?.disconnect()
        }
    }
}
