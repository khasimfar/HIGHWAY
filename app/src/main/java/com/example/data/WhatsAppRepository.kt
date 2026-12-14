package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val WHATSAPP_API_FUNCTION_URL =
    "https://us-central1-gen-lang-client-0087227699.cloudfunctions.net/whatsappApi"
private const val WHATSAPP_WEBHOOK_CALLBACK_URL =
    "https://us-central1-gen-lang-client-0087227699.cloudfunctions.net/whatsappWebhook"

class WhatsAppRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUid(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in.")

    private fun <T> Flow<T>.guardErrors(uid: String, op: OperationType, path: String): Flow<T> =
        catch { err ->
            val fsErr = generateSequence(err) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && err is CancellationException) throw err
            if (auth.currentUser?.uid == uid) {
                (fsErr ?: err as? Exception)?.let { handleFirestoreError(it, op, path) }
            }
            throw err
        }

    private fun normalizePhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length == 10) "91$digits" else digits.ifBlank { raw.trim() }
    }

    private suspend fun syncCompanyWhatsAppPhone(uid: String, rawPhone: String) {
        val cleaned = rawPhone.trim().take(30)
        if (cleaned.isBlank()) return
        runCatching {
            val cfgRef = db.collection("app_settings").document("company_config")
            val snap = cfgRef.get().await()
            if (snap.exists()) {
                cfgRef.update(
                    mapOf(
                        "whatsappSupportPhone" to cleaned,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                cfgRef.set(
                    mapOf(
                        "companyName" to "HIGHWAY EYE NETWORK",
                        "office1Address" to "Office 1 - Highway Operations Hub",
                        "office2Address" to "Office 2 - Regional Fiber Depot",
                        "currencyCode" to "INR",
                        "currencySymbol" to "₹",
                        "appLanguage" to "English",
                        "defaultTaxRatePercent" to 18.0,
                        "whatsappSupportPhone" to cleaned,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    fun observeConfig(): Flow<WhatsAppConfig> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("whatsapp_config").document("primary").snapshots().map { snap ->
                if (snap.exists()) {
                    snap.toObject(WhatsAppConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: WhatsAppConfig()
                } else WhatsAppConfig()
            }.guardErrors(uid, OperationType.GET, "whatsapp_config/primary")
        )
    }

    fun observeOutbox(): Flow<List<WhatsAppOutboxJob>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("whatsapp_outbox").snapshots().map { snap ->
                snap.toObjects(WhatsAppOutboxJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "whatsapp_outbox")
        )
    }

    fun observeWebhookEvents(): Flow<List<WhatsAppWebhookEvent>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("whatsapp_webhook_events").snapshots().map { snap ->
                snap.toObjects(WhatsAppWebhookEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.receivedAtMs }
            }.guardErrors(uid, OperationType.LIST, "whatsapp_webhook_events")
        )
    }

    fun observeConversations(): Flow<List<WhatsAppConversation>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("whatsapp_conversations").snapshots().map { snap ->
                snap.toObjects(WhatsAppConversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.lastMessageAtMs }
            }.guardErrors(uid, OperationType.LIST, "whatsapp_conversations")
        )
    }

    fun observeMessages(): Flow<List<WhatsAppMessageRecord>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("whatsapp_messages").snapshots().map { snap ->
                snap.toObjects(WhatsAppMessageRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "whatsapp_messages")
        )
    }

    suspend fun saveConfig(
        enabled: Boolean,
        sandboxMode: Boolean,
        coexistenceEnabled: Boolean,
        graphVersion: String,
        metaAppId: String,
        embeddedSignupConfigId: String,
        embeddedSignupVersion: Int,
        wabaId: String,
        phoneNumberId: String,
        businessPhoneDisplay: String,
        autoNotifyAllStaffOnTicket: Boolean,
        autoSendInvoices: Boolean,
        autoSendRailwireUpdates: Boolean
    ): Result<Unit> {
        val path = "whatsapp_config/primary"
        return try {
            val uid = requireUid()
            require(embeddedSignupVersion >= 4) {
                "Meta Embedded Signup v2/v3 retired Oct 15, 2026. Configure Embedded Signup v4 or higher."
            }
            val ref = db.collection("whatsapp_config").document("primary")
            val existing = ref.get().await()
            val current = existing.toObject(WhatsAppConfig::class.java) ?: WhatsAppConfig()
            val createdAtValue = if (existing.exists()) existing.get("createdAt") ?: FieldValue.serverTimestamp()
            else FieldValue.serverTimestamp()

            val onboardingStatus = when {
                sandboxMode -> "SANDBOX_ACTIVE"
                wabaId.isNotBlank() && phoneNumberId.isNotBlank() -> "WABA_SUBSCRIBED"
                embeddedSignupConfigId.isNotBlank() -> "AWAITING_SIGNUP"
                else -> "AWAITING_SIGNUP"
            }

            ref.set(
                mapOf(
                    "enabled" to enabled,
                    "sandboxMode" to sandboxMode,
                    "coexistenceEnabled" to coexistenceEnabled,
                    "graphVersion" to graphVersion.ifBlank { "v22.0" }.take(20),
                    "metaAppId" to metaAppId.trim().take(60),
                    "embeddedSignupConfigId" to embeddedSignupConfigId.trim().take(80),
                    "embeddedSignupVersion" to embeddedSignupVersion.coerceIn(4, 10),
                    "wabaId" to wabaId.trim().take(60),
                    "phoneNumberId" to phoneNumberId.trim().take(60),
                    "businessPhoneDisplay" to businessPhoneDisplay.trim().take(30),
                    "defaultLanguage" to "en",
                    "autoNotifyAllStaffOnTicket" to autoNotifyAllStaffOnTicket,
                    "autoSendInvoices" to autoSendInvoices,
                    "autoSendRailwireUpdates" to autoSendRailwireUpdates,
                    "onboardingStatus" to onboardingStatus,
                    "updatedBy" to uid,
                    "createdAt" to createdAtValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            syncCompanyWhatsAppPhone(uid, businessPhoneDisplay)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun queueWhatsAppMessage(
        recipientPhone: String,
        recipientName: String,
        recipientRole: String,
        jobType: String,
        referenceId: String,
        ticketNumber: String,
        messageBody: String,
        templateName: String = "",
        templateLanguage: String = "en_US"
    ): Result<Unit> {
        val path = "whatsapp_outbox"
        return try {
            val uid = requireUid()
            val normalized = normalizePhone(recipientPhone)
            require(normalized.length >= 4) { "Valid recipient phone number required." }
            require(messageBody.trim().isNotEmpty()) { "WhatsApp message body is required." }

            val trimmedBody = messageBody.trim().take(2000)
            val nowMs = System.currentTimeMillis()
            val convId = normalized.take(30)

            db.collection("whatsapp_outbox").document().set(
                mapOf(
                    "recipientPhone" to convId,
                    "recipientName" to recipientName.trim().take(100),
                    "recipientRole" to recipientRole,
                    "jobType" to jobType,
                    "referenceId" to referenceId.take(128),
                    "ticketNumber" to ticketNumber.take(40),
                    "messageBody" to trimmedBody,
                    "templateName" to templateName.trim().take(80),
                    "templateLanguage" to templateLanguage.trim().ifBlank { "en_US" }.take(20),
                    "status" to "PENDING",
                    "retryCount" to 0,
                    "maxRetries" to 5,
                    "nextRetryAtMs" to 0L,
                    "metaMessageId" to "",
                    "lastError" to "",
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_conversations").document(convId).set(
                mapOf(
                    "phone" to convId,
                    "displayName" to recipientName.trim().ifBlank { convId }.take(100),
                    "lastMessage" to trimmedBody.take(1000),
                    "lastTicketNumber" to ticketNumber.take(40),
                    "unreadCount" to 0,
                    "coexistenceEchoSynced" to false,
                    "lastMessageAtMs" to nowMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_messages").document().set(
                mapOf(
                    "conversationId" to convId,
                    "direction" to "OUTBOUND",
                    "phone" to convId,
                    "body" to trimmedBody,
                    "metaMessageId" to "",
                    "deliveryStatus" to "QUEUED",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun broadcastTicketToAllActiveStaff(
        ticket: CustomerServiceTicket,
        staffList: List<UserProfile>
    ): Result<Int> {
        return try {
            val uid = requireUid()
            val staffWithPhones = staffList.filter { it.role == "STAFF" && it.active && normalizePhone(it.phone).length >= 4 }
            if (staffWithPhones.isEmpty()) {
                return Result.failure(IllegalStateException("No active staff members have a phone number saved."))
            }
            val batch = db.batch()
            val msg = "HIGHWAY EYE NETWORK [${ticket.sourceChannel} Alert]\nTicket: ${ticket.ticketNumber} (${ticket.category})\nCustomer: ${ticket.customerName} (${ticket.address})\nOpen APK to Pick Up this job."
            staffWithPhones.forEach { staff ->
                val phone = normalizePhone(staff.phone)
                val jobId = "manual_alert_${ticket.id}_${phone}".replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128)
                batch.set(
                    db.collection("whatsapp_outbox").document(jobId),
                    mapOf(
                        "recipientPhone" to phone.take(30),
                        "recipientName" to staff.name.take(100),
                        "recipientRole" to "STAFF",
                        "jobType" to "STAFF_TICKET_ALERT",
                        "referenceId" to ticket.id.take(128),
                        "ticketNumber" to ticket.ticketNumber.take(40),
                        "messageBody" to msg.take(2000),
                        "status" to "PENDING",
                        "retryCount" to 0,
                        "maxRetries" to 5,
                        "nextRetryAtMs" to 0L,
                        "metaMessageId" to "",
                        "lastError" to "",
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(staffWithPhones.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "whatsapp_outbox")
            Result.failure(e)
        }
    }

    suspend fun retryOutboxJob(job: WhatsAppOutboxJob): Result<Unit> {
        val path = "whatsapp_outbox/${job.id}"
        return try {
            requireUid()
            db.collection("whatsapp_outbox").document(job.id).update(
                mapOf(
                    "status" to "PENDING",
                    "nextRetryAtMs" to 0L,
                    "lastError" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Simulates an inbound WhatsApp customer complaint arriving directly into the APK
     * (and logs webhook/conversation/message records). Triggers Cloud Function staff alerts automatically.
     */
    suspend fun simulateInboundWhatsAppTicket(
        senderPhone: String,
        senderName: String,
        complaintText: String
    ): Result<String> {
        return try {
            val uid = requireUid()
            val phone = normalizePhone(senderPhone)
            require(phone.length >= 4) { "Enter valid customer WhatsApp phone number." }
            require(complaintText.trim().length >= 3) { "Enter customer complaint message." }

            val nowMs = System.currentTimeMillis()
            val ticketNumber = "HEN-2026-WA${(nowMs % 10000L).toString().padStart(4, '0')}"
            val ticketRef = db.collection("service_tickets").document()
            val wamid = "wamid.sbx.${nowMs}"

            ticketRef.set(
                mapOf(
                    "ticketNumber" to ticketNumber,
                    "customerUid" to uid,
                    "customerId" to "WA-${phone.takeLast(4)}",
                    "customerName" to senderName.ifBlank { "WhatsApp Customer" }.take(100),
                    "customerMobile" to phone.take(24),
                    "address" to "WhatsApp Complaint Location (Verify GPS on arrival)",
                    "category" to CustomerServiceCategory.INTERNET_NOT_WORKING.label,
                    "description" to complaintText.trim().take(1200),
                    "photoUri1" to "",
                    "photoUri2" to "",
                    "beforePhotoUri1" to "",
                    "beforePhotoUri2" to "",
                    "latitude" to 0.0,
                    "longitude" to 0.0,
                    "preferredAppointmentTime" to "Today (WhatsApp Priority)",
                    "assignedStaffUid" to "",
                    "assignedStaffName" to "",
                    "priority" to "HIGH",
                    "status" to "AVAILABLE",
                    "aiCallConsent" to false,
                    "aiOptOut" to true,
                    "aiConfirmationStatus" to "OPTED_OUT",
                    "arrivalNotified" to false,
                    "completionNotes" to "",
                    "completionPhotoUri1" to "",
                    "completionPhotoUri2" to "",
                    "completionPhotoUris" to emptyList<String>(),
                    "customerSignatureData" to "",
                    "completedAtMs" to 0L,
                    "reopenCount" to 0,
                    "adminApprovalStatus" to "PENDING",
                    "adminApprovedBy" to "",
                    "pdfSharedWithCustomer" to false,
                    "railwireTicketId" to "",
                    "railwireSyncStatus" to "NOT_CONNECTED",
                    "railwireLastSyncMs" to 0L,
                    "railwireError" to "",
                    "sourceChannel" to "WHATSAPP",
                    "whatsappSenderPhone" to phone.take(30),
                    "whatsappMessageId" to wamid,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val evtId = "wa_sbx_${nowMs}"
            db.collection("whatsapp_webhook_events").document(evtId).set(
                mapOf(
                    "eventId" to evtId,
                    "eventType" to "messages",
                    "senderPhone" to phone.take(30),
                    "senderName" to senderName.ifBlank { phone }.take(100),
                    "signatureVerified" to true,
                    "processingStatus" to "PROCESSED",
                    "linkedTicketId" to ticketRef.id,
                    "payloadSummary" to complaintText.trim().take(600),
                    "receivedAtMs" to nowMs,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_conversations").document(phone).set(
                mapOf(
                    "phone" to phone.take(30),
                    "displayName" to senderName.ifBlank { phone }.take(100),
                    "lastMessage" to complaintText.trim().take(1000),
                    "lastTicketNumber" to ticketNumber,
                    "unreadCount" to 1,
                    "coexistenceEchoSynced" to false,
                    "lastMessageAtMs" to nowMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_messages").document().set(
                mapOf(
                    "conversationId" to phone,
                    "direction" to "INBOUND",
                    "phone" to phone.take(30),
                    "body" to complaintText.trim().take(2000),
                    "metaMessageId" to wamid,
                    "deliveryStatus" to "RECEIVED",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(ticketNumber)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "service_tickets")
            Result.failure(e)
        }
    }

    data class WhatsAppTicketCreatedResult(
        val ticketId: String,
        val ticketNumber: String,
        val formattedMessage: String,
        val whatsappBusinessUrl: String
    )

    suspend fun raiseServiceTicketByWhatsAppBusiness(
        customerName: String,
        customerPhone: String,
        customerId: String,
        address: String,
        category: String,
        description: String,
        businessSupportPhone: String,
        latitude: Double,
        longitude: Double,
        photoUri1: String,
        photoUri2: String,
        isAdminUser: Boolean,
        staffList: List<UserProfile>
    ): Result<WhatsAppTicketCreatedResult> {
        return try {
            val uid = requireUid()
            val phone = normalizePhone(customerPhone).take(24)
            require(phone.length >= 6) { "Enter a valid customer WhatsApp / mobile number." }

            val resolvedName = customerName.trim().ifBlank { "WhatsApp Customer" }.take(100)
            val resolvedAddress = address.trim().ifBlank { "Customer Premises (Confirm GPS)" }.take(250)
            require(resolvedAddress.length >= 2) { "Enter a valid site or installation address." }

            val resolvedDescription = description.trim().take(1200)
            require(resolvedDescription.length >= 3) { "Enter complaint details (minimum 3 characters)." }

            val resolvedCategory = CustomerServiceCategory.entries.firstOrNull {
                it.label.equals(category.trim(), ignoreCase = true)
            }?.label ?: CustomerServiceCategory.INTERNET_NOT_WORKING.label

            val resolvedCustomerId = customerId.trim().ifBlank { "WA-${phone.takeLast(4)}" }.take(60)
            val nowMs = System.currentTimeMillis()
            val ticketNumber = "HEN-2026-WA${(nowMs % 10000L).toString().padStart(4, '0')}"
            val ticketRef = db.collection("service_tickets").document()
            val wamid = "wamid.wabiz.$nowMs"
            val p1 = photoUri1.trim().take(500)
            val p2 = photoUri2.trim().take(500)

            ticketRef.set(
                mapOf(
                    "ticketNumber" to ticketNumber,
                    "customerUid" to uid,
                    "customerId" to resolvedCustomerId,
                    "customerName" to resolvedName,
                    "customerMobile" to phone,
                    "address" to resolvedAddress,
                    "category" to resolvedCategory,
                    "description" to resolvedDescription,
                    "photoUri1" to p1,
                    "photoUri2" to p2,
                    "beforePhotoUri1" to p1,
                    "beforePhotoUri2" to p2,
                    "latitude" to latitude,
                    "longitude" to longitude,
                    "preferredAppointmentTime" to "Today (WhatsApp Business)",
                    "assignedStaffUid" to "",
                    "assignedStaffName" to "",
                    "priority" to "HIGH",
                    "status" to "AVAILABLE",
                    "aiCallConsent" to false,
                    "aiOptOut" to true,
                    "aiConfirmationStatus" to "OPTED_OUT",
                    "arrivalNotified" to false,
                    "completionNotes" to "",
                    "completionPhotoUri1" to "",
                    "completionPhotoUri2" to "",
                    "completionPhotoUris" to emptyList<String>(),
                    "customerSignatureData" to "",
                    "customerSignaturePhotoUri" to "",
                    "completedAtMs" to 0L,
                    "reopenCount" to 0,
                    "adminApprovalStatus" to "PENDING",
                    "adminApprovedBy" to "",
                    "pdfSharedWithCustomer" to false,
                    "railwireTicketId" to "",
                    "railwireSyncStatus" to "NOT_CONNECTED",
                    "railwireLastSyncMs" to 0L,
                    "railwireError" to "",
                    "sourceChannel" to "WHATSAPP",
                    "whatsappSenderPhone" to phone.take(30),
                    "whatsappMessageId" to wamid,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            runCatching {
                db.collection("customer_notifications").document().set(
                    mapOf(
                        "targetUid" to "STAFF_BROADCAST",
                        "targetRole" to "STAFF",
                        "ticketId" to ticketRef.id,
                        "ticketNumber" to ticketNumber.take(30),
                        "title" to "WhatsApp Business Ticket $ticketNumber".take(120),
                        "message" to "$resolvedCategory for $resolvedName ($resolvedAddress) • Raised via WhatsApp Business".take(500),
                        "type" to "TICKET_AVAILABLE",
                        "read" to false,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (isAdminUser) {
                runCatching {
                    db.collection("whatsapp_conversations").document(phone.take(30)).set(
                        mapOf(
                            "phone" to phone.take(30),
                            "displayName" to resolvedName,
                            "lastMessage" to "[$ticketNumber] $resolvedCategory: $resolvedDescription".take(1000),
                            "lastTicketNumber" to ticketNumber,
                            "unreadCount" to 1,
                            "coexistenceEchoSynced" to false,
                            "lastMessageAtMs" to nowMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()

                    db.collection("whatsapp_messages").document().set(
                        mapOf(
                            "conversationId" to phone.take(30),
                            "direction" to "INBOUND",
                            "phone" to phone.take(30),
                            "body" to "[$ticketNumber] $resolvedCategory — $resolvedDescription".take(2000),
                            "metaMessageId" to wamid,
                            "deliveryStatus" to "RECEIVED",
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()

                    val staffWithPhones = staffList.filter {
                        it.role == "STAFF" && it.active && normalizePhone(it.phone).length >= 4
                    }
                    if (staffWithPhones.isNotEmpty()) {
                        val staffBatch = db.batch()
                        val alertMsg = "HIGHWAY EYE NETWORK [WhatsApp Business Ticket]\n" +
                            "Ticket: $ticketNumber ($resolvedCategory)\n" +
                            "Customer: $resolvedName (+$phone)\n" +
                            "Location: $resolvedAddress\n" +
                            "Open Highway Eye app to Pick Up this job."
                        staffWithPhones.forEach { staff ->
                            val sPhone = normalizePhone(staff.phone).take(30)
                            val jobId = "wa_biz_staff_${ticketRef.id}_$sPhone".replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128)
                            staffBatch.set(
                                db.collection("whatsapp_outbox").document(jobId),
                                mapOf(
                                    "recipientPhone" to sPhone,
                                    "recipientName" to staff.name.take(100),
                                    "recipientRole" to "STAFF",
                                    "jobType" to "STAFF_TICKET_ALERT",
                                    "referenceId" to ticketRef.id.take(128),
                                    "ticketNumber" to ticketNumber.take(40),
                                    "messageBody" to alertMsg.take(2000),
                                    "status" to "PENDING",
                                    "retryCount" to 0,
                                    "maxRetries" to 5,
                                    "nextRetryAtMs" to 0L,
                                    "metaMessageId" to "",
                                    "lastError" to "",
                                    "createdBy" to uid,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        staffBatch.commit().await()
                    }
                }
            }

            val waBody = buildString {
                appendLine("HIGHWAY EYE NETWORK - SERVICE TICKET")
                appendLine("Ticket No: $ticketNumber")
                appendLine("Customer: $resolvedName ($resolvedCustomerId)")
                appendLine("Mobile: +$phone")
                appendLine("Category: $resolvedCategory")
                appendLine("Address: $resolvedAddress")
                if (latitude != 0.0 || longitude != 0.0) {
                    appendLine("GPS: $latitude, $longitude")
                }
                append("Issue: $resolvedDescription")
            }
            val bizDigits = normalizePhone(businessSupportPhone)
            val waUrl = if (bizDigits.length >= 8) {
                "https://wa.me/$bizDigits?text=${android.net.Uri.encode(waBody)}"
            } else {
                ""
            }

            Result.success(
                WhatsAppTicketCreatedResult(
                    ticketId = ticketRef.id,
                    ticketNumber = ticketNumber,
                    formattedMessage = waBody,
                    whatsappBusinessUrl = waUrl
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "service_tickets")
            Result.failure(e)
        }
    }

    suspend fun completeEmbeddedSignupLogin(
        oauthCode: String,
        metaAppId: String,
        embeddedSignupConfigId: String,
        wabaId: String,
        phoneNumberId: String,
        businessPhoneDisplay: String,
        coexistenceEnabled: Boolean
    ): Result<String> {
        val path = "whatsapp_config/primary"
        return try {
            val uid = requireUid()
            val ref = db.collection("whatsapp_config").document("primary")
            val snap = ref.get().await()
            val current = snap.toObject(WhatsAppConfig::class.java) ?: WhatsAppConfig()
            val resolvedAppId = metaAppId.trim().ifBlank { current.metaAppId }.take(60)
            val resolvedCfgId = embeddedSignupConfigId.trim().ifBlank { current.embeddedSignupConfigId }.take(80)
            val resolvedWaba = wabaId.trim().ifBlank { current.wabaId }.take(60)
            val resolvedPhoneId = phoneNumberId.trim().ifBlank { current.phoneNumberId }.take(60)
            val resolvedPhone = businessPhoneDisplay.trim().ifBlank { current.businessPhoneDisplay }.take(30)
            val version = current.embeddedSignupVersion.coerceIn(4, 10)
            val nextStatus = when {
                resolvedWaba.isNotBlank() && resolvedPhoneId.isNotBlank() -> "WABA_SUBSCRIBED"
                oauthCode.isNotBlank() -> "CODE_EXCHANGED"
                current.sandboxMode -> "SANDBOX_ACTIVE"
                else -> "AWAITING_SIGNUP"
            }
            val createdAtValue = if (snap.exists()) snap.get("createdAt") ?: FieldValue.serverTimestamp()
            else FieldValue.serverTimestamp()

            ref.set(
                mapOf(
                    "enabled" to true,
                    "sandboxMode" to (current.sandboxMode && resolvedWaba.isBlank() && oauthCode.isBlank()),
                    "coexistenceEnabled" to coexistenceEnabled,
                    "graphVersion" to current.graphVersion.ifBlank { "v22.0" }.take(20),
                    "metaAppId" to resolvedAppId,
                    "embeddedSignupConfigId" to resolvedCfgId,
                    "embeddedSignupVersion" to version,
                    "wabaId" to resolvedWaba,
                    "phoneNumberId" to resolvedPhoneId,
                    "businessPhoneDisplay" to resolvedPhone,
                    "defaultLanguage" to current.defaultLanguage.ifBlank { "en" },
                    "autoNotifyAllStaffOnTicket" to current.autoNotifyAllStaffOnTicket,
                    "autoSendInvoices" to current.autoSendInvoices,
                    "autoSendRailwireUpdates" to current.autoSendRailwireUpdates,
                    "onboardingStatus" to nextStatus,
                    "updatedBy" to uid,
                    "createdAt" to createdAtValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            syncCompanyWhatsAppPhone(uid, resolvedPhone)
            Result.success(nextStatus)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun markWhatsAppWebConnected(businessPhoneDisplay: String): Result<Unit> {
        val path = "whatsapp_config/primary"
        return try {
            val uid = requireUid()
            val ref = db.collection("whatsapp_config").document("primary")
            val snap = ref.get().await()
            val current = snap.toObject(WhatsAppConfig::class.java) ?: WhatsAppConfig()
            val createdAtValue = if (snap.exists()) snap.get("createdAt") ?: FieldValue.serverTimestamp()
            else FieldValue.serverTimestamp()
            val nextStatus = when {
                current.wabaId.isNotBlank() && current.phoneNumberId.isNotBlank() -> "WABA_SUBSCRIBED"
                current.sandboxMode -> "SANDBOX_ACTIVE"
                else -> "CODE_EXCHANGED"
            }
            ref.set(
                mapOf(
                    "enabled" to true,
                    "sandboxMode" to current.sandboxMode,
                    "coexistenceEnabled" to true,
                    "graphVersion" to current.graphVersion.ifBlank { "v22.0" }.take(20),
                    "metaAppId" to current.metaAppId,
                    "embeddedSignupConfigId" to current.embeddedSignupConfigId,
                    "embeddedSignupVersion" to current.embeddedSignupVersion.coerceIn(4, 10),
                    "wabaId" to current.wabaId,
                    "phoneNumberId" to current.phoneNumberId,
                    "businessPhoneDisplay" to businessPhoneDisplay.trim().ifBlank { current.businessPhoneDisplay }.take(30),
                    "defaultLanguage" to current.defaultLanguage.ifBlank { "en" },
                    "autoNotifyAllStaffOnTicket" to current.autoNotifyAllStaffOnTicket,
                    "autoSendInvoices" to current.autoSendInvoices,
                    "autoSendRailwireUpdates" to current.autoSendRailwireUpdates,
                    "onboardingStatus" to nextStatus,
                    "updatedBy" to uid,
                    "createdAt" to createdAtValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            syncCompanyWhatsAppPhone(uid, businessPhoneDisplay.trim().ifBlank { current.businessPhoneDisplay })
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun loginWhatsAppBusinessByPhone(businessPhoneDisplay: String): Result<Unit> {
        val path = "whatsapp_config/primary"
        return try {
            val uid = requireUid()
            val normalized = normalizePhone(businessPhoneDisplay).take(30)
            require(normalized.length >= 8) { "Enter a valid WhatsApp Business phone number with country code." }
            val ref = db.collection("whatsapp_config").document("primary")
            val snap = ref.get().await()
            val current = snap.toObject(WhatsAppConfig::class.java) ?: WhatsAppConfig()
            val createdAtValue = if (snap.exists()) snap.get("createdAt") ?: FieldValue.serverTimestamp()
            else FieldValue.serverTimestamp()
            val nextStatus = when {
                current.wabaId.isNotBlank() && current.phoneNumberId.isNotBlank() -> "WABA_SUBSCRIBED"
                current.sandboxMode -> "SANDBOX_ACTIVE"
                else -> "CODE_EXCHANGED"
            }

            ref.set(
                mapOf(
                    "enabled" to true,
                    "sandboxMode" to current.sandboxMode,
                    "coexistenceEnabled" to true,
                    "graphVersion" to current.graphVersion.ifBlank { "v22.0" }.take(20),
                    "metaAppId" to current.metaAppId,
                    "embeddedSignupConfigId" to current.embeddedSignupConfigId,
                    "embeddedSignupVersion" to current.embeddedSignupVersion.coerceIn(4, 10),
                    "wabaId" to current.wabaId,
                    "phoneNumberId" to current.phoneNumberId,
                    "businessPhoneDisplay" to normalized,
                    "defaultLanguage" to current.defaultLanguage.ifBlank { "en" },
                    "autoNotifyAllStaffOnTicket" to current.autoNotifyAllStaffOnTicket,
                    "autoSendInvoices" to current.autoSendInvoices,
                    "autoSendRailwireUpdates" to current.autoSendRailwireUpdates,
                    "onboardingStatus" to nextStatus,
                    "updatedBy" to uid,
                    "createdAt" to createdAtValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            syncCompanyWhatsAppPhone(uid, normalized)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun recordAiBotTurn(
        senderPhone: String,
        customerMessage: String,
        attachedPhotoUris: List<String>,
        decision: WhatsAppAiTurnDecision,
        existingConv: WhatsAppConversation?,
        staffList: List<UserProfile>
    ): Result<WhatsAppBotTurnResult> {
        val path = "whatsapp_conversations"
        return try {
            val uid = requireUid()
            val phone = normalizePhone(senderPhone).take(30)
            require(phone.length >= 4) { "Valid customer WhatsApp phone number is required." }

            val nowMs = System.currentTimeMillis()
            val resolvedName = decision.extractedName.trim()
                .ifBlank { existingConv?.botCustomerName.orEmpty().trim() }
                .take(100)
            val resolvedReason = decision.mappedCategory
                .ifBlank { existingConv?.botIssueReason.orEmpty() }
                .ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label }
            val mergedPhotos = (existingConv?.botPhotoUris.orEmpty() + attachedPhotoUris)
                .map { it.trim().take(500) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)

            val inboundText = buildString {
                if (customerMessage.isNotBlank()) append(customerMessage.trim())
                if (attachedPhotoUris.isNotEmpty()) {
                    if (isNotEmpty()) append(" ")
                    append("[Shared ${attachedPhotoUris.size} issue photo(s)]")
                }
            }.ifBlank { "Customer interaction" }.take(2000)

            val inboundWamid = "wamid.ai.in.$nowMs"
            db.collection("whatsapp_messages").document().set(
                mapOf(
                    "conversationId" to phone,
                    "direction" to "INBOUND",
                    "phone" to phone,
                    "body" to inboundText,
                    "metaMessageId" to inboundWamid,
                    "deliveryStatus" to "RECEIVED",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            var createdTicketNumber = existingConv?.lastTicketNumber.orEmpty()
            var staffAlerted = 0

            if (decision.shouldCreateTicket && mergedPhotos.isNotEmpty()) {
                val ticketNumber = "HEN-2026-WA${(nowMs % 10000L).toString().padStart(4, '0')}"
                createdTicketNumber = ticketNumber
                val ticketRef = db.collection("service_tickets").document()
                val photo1 = mergedPhotos.getOrNull(0).orEmpty()
                val photo2 = mergedPhotos.getOrNull(1).orEmpty()
                val customerLabel = resolvedName.ifBlank { "WhatsApp Customer" }
                val ticketDesc = buildString {
                    append("WhatsApp AI Complaint: $resolvedReason")
                    if (customerMessage.isNotBlank()) append(" — ${customerMessage.trim()}")
                    append(" (Issue photos attached: ${mergedPhotos.size})")
                }.take(1200)

                ticketRef.set(
                    mapOf(
                        "ticketNumber" to ticketNumber,
                        "customerUid" to uid,
                        "customerId" to "WA-${phone.takeLast(4)}",
                        "customerName" to customerLabel,
                        "customerMobile" to phone.take(24),
                        "address" to "WhatsApp Complaint Site (Confirm GPS on arrival)",
                        "category" to resolvedReason,
                        "description" to ticketDesc,
                        "photoUri1" to photo1,
                        "photoUri2" to photo2,
                        "beforePhotoUri1" to photo1,
                        "beforePhotoUri2" to photo2,
                        "latitude" to 0.0,
                        "longitude" to 0.0,
                        "preferredAppointmentTime" to "Today (WhatsApp AI Priority)",
                        "assignedStaffUid" to "",
                        "assignedStaffName" to "",
                        "priority" to "HIGH",
                        "status" to "AVAILABLE",
                        "aiCallConsent" to false,
                        "aiOptOut" to true,
                        "aiConfirmationStatus" to "OPTED_OUT",
                        "arrivalNotified" to false,
                        "completionNotes" to "",
                        "completionPhotoUri1" to "",
                        "completionPhotoUri2" to "",
                        "completionPhotoUris" to emptyList<String>(),
                        "customerSignatureData" to "",
                        "customerSignaturePhotoUri" to "",
                        "completedAtMs" to 0L,
                        "reopenCount" to 0,
                        "adminApprovalStatus" to "PENDING",
                        "adminApprovedBy" to "",
                        "pdfSharedWithCustomer" to false,
                        "railwireTicketId" to "",
                        "railwireSyncStatus" to "NOT_CONNECTED",
                        "railwireLastSyncMs" to 0L,
                        "railwireError" to "",
                        "sourceChannel" to "WHATSAPP",
                        "whatsappSenderPhone" to phone,
                        "whatsappMessageId" to inboundWamid,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

                db.collection("customer_notifications").document().set(
                    mapOf(
                        "targetUid" to "STAFF_BROADCAST",
                        "targetRole" to "STAFF",
                        "ticketId" to ticketRef.id,
                        "ticketNumber" to ticketNumber.take(30),
                        "title" to "New WhatsApp Job ($ticketNumber)".take(120),
                        "message" to "$resolvedReason for $customerLabel with ${mergedPhotos.size} issue photo(s). Open for all staff pickup.".take(500),
                        "type" to "TICKET_AVAILABLE",
                        "read" to false,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

                val evtId = "wa_ai_${nowMs}"
                db.collection("whatsapp_webhook_events").document(evtId).set(
                    mapOf(
                        "eventId" to evtId,
                        "eventType" to "messages",
                        "senderPhone" to phone,
                        "senderName" to customerLabel,
                        "signatureVerified" to true,
                        "processingStatus" to "PROCESSED",
                        "linkedTicketId" to ticketRef.id,
                        "payloadSummary" to ticketDesc.take(600),
                        "receivedAtMs" to nowMs,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()

                val staffWithPhones = staffList.filter {
                    it.role == "STAFF" && it.active && normalizePhone(it.phone).length >= 4
                }
                if (staffWithPhones.isNotEmpty()) {
                    val staffBatch = db.batch()
                    val alertMsg = "HIGHWAY EYE NETWORK [WhatsApp AI Ticket]\n" +
                        "Ticket: $ticketNumber ($resolvedReason)\n" +
                        "Customer: $customerLabel (+$phone)\n" +
                        "Issue photos attached (${mergedPhotos.size}). Open app now to Pick Up!"
                    staffWithPhones.forEach { staff ->
                        val sPhone = normalizePhone(staff.phone).take(30)
                        val jobId = "wa_ai_staff_${ticketRef.id}_$sPhone".replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128)
                        staffBatch.set(
                            db.collection("whatsapp_outbox").document(jobId),
                            mapOf(
                                "recipientPhone" to sPhone,
                                "recipientName" to staff.name.take(100),
                                "recipientRole" to "STAFF",
                                "jobType" to "STAFF_TICKET_ALERT",
                                "referenceId" to ticketRef.id.take(128),
                                "ticketNumber" to ticketNumber.take(40),
                                "messageBody" to alertMsg.take(2000),
                                "status" to "PENDING",
                                "retryCount" to 0,
                                "maxRetries" to 5,
                                "nextRetryAtMs" to 0L,
                                "metaMessageId" to "",
                                "lastError" to "",
                                "createdBy" to uid,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        staffAlerted++
                    }
                    staffBatch.commit().await()
                }
            }

            val replyBody = decision.assistantReply.trim().take(2000)
            db.collection("whatsapp_outbox").document().set(
                mapOf(
                    "recipientPhone" to phone,
                    "recipientName" to resolvedName.ifBlank { phone }.take(100),
                    "recipientRole" to "CUSTOMER",
                    "jobType" to "TEXT_MESSAGE",
                    "referenceId" to createdTicketNumber.take(128),
                    "ticketNumber" to createdTicketNumber.take(40),
                    "messageBody" to replyBody,
                    "status" to "PENDING",
                    "retryCount" to 0,
                    "maxRetries" to 5,
                    "nextRetryAtMs" to 0L,
                    "metaMessageId" to "",
                    "lastError" to "",
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_messages").document().set(
                mapOf(
                    "conversationId" to phone,
                    "direction" to "OUTBOUND",
                    "phone" to phone,
                    "body" to replyBody,
                    "metaMessageId" to "wamid.ai.out.$nowMs",
                    "deliveryStatus" to "QUEUED",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("whatsapp_conversations").document(phone).set(
                mapOf(
                    "phone" to phone,
                    "displayName" to resolvedName.ifBlank { phone }.take(100),
                    "lastMessage" to replyBody.take(1000),
                    "lastTicketNumber" to createdTicketNumber.take(40),
                    "unreadCount" to 0,
                    "coexistenceEchoSynced" to false,
                    "lastMessageAtMs" to nowMs,
                    "botStage" to decision.nextStage,
                    "botCustomerName" to resolvedName,
                    "botIssueReason" to if (decision.nextStage in listOf("ASK_PHOTOS", "COMPLETED")) resolvedReason else existingConv?.botIssueReason.orEmpty(),
                    "botPhotoUris" to mergedPhotos,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(
                WhatsAppBotTurnResult(
                    phone = phone,
                    customerName = resolvedName,
                    nextStage = decision.nextStage,
                    mappedCategory = resolvedReason,
                    timeGreeting = decision.timeGreeting,
                    assistantReply = replyBody,
                    createdTicketNumber = createdTicketNumber,
                    attachedPhotoUris = mergedPhotos,
                    staffAlertedCount = staffAlerted
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun resetAiBotConversation(senderPhone: String): Result<Unit> {
        val path = "whatsapp_conversations"
        return try {
            requireUid()
            val phone = normalizePhone(senderPhone).take(30)
            require(phone.length >= 4) { "Valid phone number required." }
            db.collection("whatsapp_conversations").document(phone).set(
                mapOf(
                    "phone" to phone,
                    "displayName" to phone,
                    "lastMessage" to "AI Assistant session reset",
                    "lastTicketNumber" to "",
                    "unreadCount" to 0,
                    "coexistenceEchoSynced" to false,
                    "lastMessageAtMs" to System.currentTimeMillis(),
                    "botStage" to "IDLE",
                    "botCustomerName" to "",
                    "botIssueReason" to "",
                    "botPhotoUris" to emptyList<String>(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun postJson(
        urlStr: String,
        bearerToken: String,
        payload: JSONObject
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 12_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    suspend fun checkWhatsAppCloudApiHealth(): Result<WhatsAppApiHealth> {
        return try {
            requireUid()
            val cfg = runCatching {
                db.collection("whatsapp_config").document("primary").get()
                    .await().toObject(WhatsAppConfig::class.java)
            }.getOrNull() ?: WhatsAppConfig()

            val idToken = auth.currentUser?.getIdToken(false)?.await()?.token.orEmpty()
            val nowMs = System.currentTimeMillis()
            if (idToken.isBlank()) {
                return Result.success(
                    WhatsAppApiHealth(
                        checked = true,
                        ok = false,
                        graphVersion = cfg.graphVersion.ifBlank { "v22.0" },
                        embeddedSignupVersion = cfg.embeddedSignupVersion,
                        onboardingStatus = cfg.onboardingStatus,
                        webhookUrl = WHATSAPP_WEBHOOK_CALLBACK_URL,
                        message = "Firebase ID token unavailable; sign in again.",
                        checkedAtMs = nowMs
                    )
                )
            }

            val (code, body) = postJson(
                WHATSAPP_API_FUNCTION_URL,
                idToken,
                JSONObject().put("action", "GET_HEALTH")
            )
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (code in 200..299 && json?.optBoolean("ok") == true) {
                val hasToken = json.optBoolean("hasAccessTokenSecret", false)
                val hasSecret = json.optBoolean("hasAppSecret", false)
                val hasVerify = json.optBoolean("hasVerifyTokenSecret", false)
                Result.success(
                    WhatsAppApiHealth(
                        checked = true,
                        ok = true,
                        graphVersion = json.optString("graphVersion", cfg.graphVersion).ifBlank { "v22.0" },
                        embeddedSignupVersion = json.optInt("embeddedSignupVersion", cfg.embeddedSignupVersion),
                        onboardingStatus = json.optString("onboardingStatus", cfg.onboardingStatus),
                        hasAccessTokenSecret = hasToken,
                        hasAppSecret = hasSecret,
                        hasVerifyTokenSecret = hasVerify,
                        webhookUrl = json.optString("webhookCallbackUrl", WHATSAPP_WEBHOOK_CALLBACK_URL),
                        message = if (hasToken && hasSecret && hasVerify) {
                            "Cloud API online • All Meta secrets verified"
                        } else {
                            "Cloud Function online • Missing secrets in Cloud Secret Manager"
                        },
                        checkedAtMs = nowMs
                    )
                )
            } else {
                val errMsg = json?.optString("error").orEmpty().ifBlank { "HTTP $code" }
                Result.success(
                    WhatsAppApiHealth(
                        checked = true,
                        ok = false,
                        graphVersion = cfg.graphVersion.ifBlank { "v22.0" },
                        embeddedSignupVersion = cfg.embeddedSignupVersion,
                        onboardingStatus = cfg.onboardingStatus,
                        webhookUrl = WHATSAPP_WEBHOOK_CALLBACK_URL,
                        message = "Cloud Function unreachable or not deployed ($errMsg). Direct Graph token or outbox queue available.",
                        checkedAtMs = nowMs
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.success(
                WhatsAppApiHealth(
                    checked = true,
                    ok = false,
                    webhookUrl = WHATSAPP_WEBHOOK_CALLBACK_URL,
                    message = "Health check error: ${e.message ?: "Network unreachable"}",
                    checkedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun sendWhatsAppBusinessApiMessage(
        recipientPhone: String,
        recipientName: String,
        useTemplate: Boolean,
        templateName: String,
        templateLanguage: String,
        messageBody: String,
        phoneNumberIdOverride: String,
        graphVersionOverride: String,
        sessionBearerToken: String
    ): Result<String> {
        val path = "whatsapp_outbox"
        return try {
            val uid = requireUid()
            val normalized = normalizePhone(recipientPhone).take(30)
            require(normalized.length >= 6) { "Enter a valid customer WhatsApp phone number with country code." }

            val resolvedTemplate = templateName.trim().ifBlank { "hello_world" }.take(80)
            val resolvedLang = templateLanguage.trim().ifBlank { "en_US" }.take(20)
            val trimmedMsg = messageBody.trim().take(2000)
            if (!useTemplate) {
                require(trimmedMsg.isNotEmpty()) { "Enter a WhatsApp message body or choose Template mode." }
            }

            val cfg = runCatching {
                db.collection("whatsapp_config").document("primary").get()
                    .await().toObject(WhatsAppConfig::class.java)
            }.getOrNull() ?: WhatsAppConfig()

            val resolvedPhoneId = phoneNumberIdOverride.trim().ifBlank { cfg.phoneNumberId }.take(60)
            val resolvedGraph = graphVersionOverride.trim().ifBlank { cfg.graphVersion.ifBlank { "v22.0" } }.take(20)
            val displayBody = if (useTemplate) {
                buildString {
                    append("[Template: $resolvedTemplate ($resolvedLang)]")
                    if (trimmedMsg.isNotBlank()) append(" $trimmedMsg")
                }.take(2000)
            } else {
                trimmedMsg
            }
            val displayName = recipientName.trim().ifBlank { normalized }.take(100)
            val jobType = if (useTemplate) "TEMPLATE_MESSAGE" else "TEXT_MESSAGE"
            val nowMs = System.currentTimeMillis()

            // Path A: Direct Meta Graph API dispatch using ephemeral in-memory session token (never stored)
            val token = sessionBearerToken.trim()
            if (token.isNotBlank()) {
                require(resolvedPhoneId.isNotBlank()) { "Enter Meta Phone Number ID first." }
                val graphPayload = JSONObject().apply {
                    put("messaging_product", "whatsapp")
                    put("recipient_type", "individual")
                    put("to", normalized)
                    if (useTemplate) {
                        put("type", "template")
                        put(
                            "template",
                            JSONObject()
                                .put("name", resolvedTemplate)
                                .put("language", JSONObject().put("code", resolvedLang))
                        )
                    } else {
                        put("type", "text")
                        put(
                            "text",
                            JSONObject()
                                .put("preview_url", false)
                                .put("body", trimmedMsg)
                        )
                    }
                }
                val endpoint = "https://graph.facebook.com/$resolvedGraph/$resolvedPhoneId/messages"
                val (code, respBody) = postJson(endpoint, token, graphPayload)
                val respJson = runCatching { JSONObject(respBody) }.getOrNull()
                if (code !in 200..299) {
                    val errMsg = respJson?.optJSONObject("error")?.optString("message")
                        ?.ifBlank { null }
                        ?: "Meta Graph API HTTP $code"
                    return Result.failure(IllegalStateException(errMsg))
                }
                val wamid = respJson?.optJSONArray("messages")?.optJSONObject(0)?.optString("id").orEmpty()
                    .ifBlank { "wamid.direct.$nowMs" }

                recordDispatchedMessage(
                    uid = uid,
                    phone = normalized,
                    displayName = displayName,
                    jobType = jobType,
                    displayBody = displayBody,
                    templateName = if (useTemplate) resolvedTemplate else "",
                    templateLanguage = resolvedLang,
                    status = "SENT",
                    deliveryStatus = "SENT",
                    metaMessageId = wamid,
                    nowMs = nowMs
                )
                return Result.success("Dispatched via Meta Graph API ($resolvedGraph): $wamid")
            }

            // Path B: Dispatch via Cloud Function whatsappApi using Cloud Secret Manager META_ACCESS_TOKEN
            val idToken = auth.currentUser?.getIdToken(false)?.await()?.token.orEmpty()
            var cloudFailureNote = "Cloud Function not deployed or token not configured"
            if (idToken.isNotBlank()) {
                val cloudPayload = JSONObject()
                    .put("action", "SEND_TEST_MESSAGE")
                    .put("recipientPhone", normalized)
                    .put("useTemplate", useTemplate)
                    .put("templateName", resolvedTemplate)
                    .put("templateLanguage", resolvedLang)
                    .put("messageBody", trimmedMsg)
                    .put("phoneNumberId", resolvedPhoneId)
                val cloudCall = runCatching { postJson(WHATSAPP_API_FUNCTION_URL, idToken, cloudPayload) }
                val (code, respBody) = cloudCall.getOrDefault(0 to "")
                val json = runCatching { JSONObject(respBody) }.getOrNull()
                if (code in 200..299 && json?.optBoolean("ok") == true) {
                    val wamid = json.optString("metaMessageId").ifBlank { "wamid.cloud.$nowMs" }
                    recordDispatchedMessage(
                        uid = uid,
                        phone = normalized,
                        displayName = displayName,
                        jobType = jobType,
                        displayBody = displayBody,
                        templateName = if (useTemplate) resolvedTemplate else "",
                        templateLanguage = resolvedLang,
                        status = "SENT",
                        deliveryStatus = "SENT",
                        metaMessageId = wamid,
                        nowMs = nowMs
                    )
                    return Result.success("Sent via Cloud WhatsApp Business API: $wamid")
                } else {
                    val err = json?.optString("error").orEmpty().ifBlank { "HTTP $code" }
                    cloudFailureNote = err
                }
            }

            // Path C: Queue in whatsapp_outbox for Cloud Function dispatch / Sandbox inspection
            recordDispatchedMessage(
                uid = uid,
                phone = normalized,
                displayName = displayName,
                jobType = jobType,
                displayBody = displayBody,
                templateName = if (useTemplate) resolvedTemplate else "",
                templateLanguage = resolvedLang,
                status = "PENDING",
                deliveryStatus = "QUEUED",
                metaMessageId = "",
                nowMs = nowMs
            )
            Result.success("Queued in WhatsApp Outbox ($cloudFailureNote)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun recordDispatchedMessage(
        uid: String,
        phone: String,
        displayName: String,
        jobType: String,
        displayBody: String,
        templateName: String,
        templateLanguage: String,
        status: String,
        deliveryStatus: String,
        metaMessageId: String,
        nowMs: Long
    ) {
        db.collection("whatsapp_outbox").document().set(
            mapOf(
                "recipientPhone" to phone.take(30),
                "recipientName" to displayName.take(100),
                "recipientRole" to "CUSTOMER",
                "jobType" to jobType,
                "referenceId" to "",
                "ticketNumber" to "",
                "messageBody" to displayBody.take(2000),
                "templateName" to templateName.take(80),
                "templateLanguage" to templateLanguage.take(20),
                "status" to status,
                "retryCount" to 0,
                "maxRetries" to 5,
                "nextRetryAtMs" to 0L,
                "metaMessageId" to metaMessageId.take(160),
                "lastError" to "",
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        db.collection("whatsapp_conversations").document(phone).set(
            mapOf(
                "phone" to phone.take(30),
                "displayName" to displayName.take(100),
                "lastMessage" to displayBody.take(1000),
                "lastTicketNumber" to "",
                "unreadCount" to 0,
                "coexistenceEchoSynced" to false,
                "lastMessageAtMs" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        db.collection("whatsapp_messages").document().set(
            mapOf(
                "conversationId" to phone.take(30),
                "direction" to "OUTBOUND",
                "phone" to phone.take(30),
                "body" to displayBody.take(2000),
                "metaMessageId" to metaMessageId.take(160),
                "deliveryStatus" to deliveryStatus,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }
}
