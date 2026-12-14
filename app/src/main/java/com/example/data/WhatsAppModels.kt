package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class WhatsAppConfig(
    @DocumentId val id: String = "primary",
    val enabled: Boolean = true,
    val sandboxMode: Boolean = true,
    val coexistenceEnabled: Boolean = true,
    val graphVersion: String = "v22.0",
    val metaAppId: String = "",
    val embeddedSignupConfigId: String = "",
    val embeddedSignupVersion: Int = 4, // Must be >= 4 (v2/v3 retired Oct 15, 2026)
    val wabaId: String = "",
    val phoneNumberId: String = "",
    val businessPhoneDisplay: String = "",
    val defaultLanguage: String = "en",
    val autoNotifyAllStaffOnTicket: Boolean = true,
    val autoSendInvoices: Boolean = true,
    val autoSendRailwireUpdates: Boolean = true,
    val onboardingStatus: String = "SANDBOX_ACTIVE", // AWAITING_SIGNUP | CODE_EXCHANGED | WABA_SUBSCRIBED | SANDBOX_ACTIVE | ERROR
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WhatsAppOutboxJob(
    @DocumentId val id: String = "",
    val recipientPhone: String = "",
    val recipientName: String = "",
    val recipientRole: String = "CUSTOMER", // CUSTOMER | STAFF | ADMIN
    val jobType: String = "TEXT_MESSAGE", // STAFF_TICKET_ALERT | TICKET_CLAIM_UPDATE | INVOICE_PDF | PAYMENT_RECEIPT | BROADBAND_REMINDER | RAILWIRE_UPDATE | TEXT_MESSAGE
    val referenceId: String = "",
    val ticketNumber: String = "",
    val messageBody: String = "",
    val templateName: String = "",
    val templateLanguage: String = "en_US",
    val status: String = "PENDING", // PENDING | PROCESSING | SENT | DELIVERED | READ | FAILED | DEAD_LETTER
    val retryCount: Int = 0,
    val maxRetries: Int = 5,
    val nextRetryAtMs: Long = 0L,
    val metaMessageId: String = "",
    val lastError: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WhatsAppWebhookEvent(
    @DocumentId val id: String = "",
    val eventId: String = "",
    val eventType: String = "messages",
    val senderPhone: String = "",
    val senderName: String = "",
    val signatureVerified: Boolean = true,
    val processingStatus: String = "RECEIVED", // RECEIVED | PROCESSED | DUPLICATE_IGNORED | FAILED
    val linkedTicketId: String = "",
    val payloadSummary: String = "",
    val receivedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WhatsAppConversation(
    @DocumentId val id: String = "",
    val phone: String = "",
    val displayName: String = "",
    val lastMessage: String = "",
    val lastTicketNumber: String = "",
    val unreadCount: Int = 0,
    val coexistenceEchoSynced: Boolean = false,
    val lastMessageAtMs: Long = 0L,
    val botStage: String = "IDLE", // IDLE | ASK_NAME | ASK_REASON | ASK_PHOTOS | COMPLETED
    val botCustomerName: String = "",
    val botIssueReason: String = "",
    val botPhotoUris: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WhatsAppMessageRecord(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val direction: String = "OUTBOUND", // INBOUND | OUTBOUND | COEXISTENCE_ECHO
    val phone: String = "",
    val body: String = "",
    val metaMessageId: String = "",
    val deliveryStatus: String = "SENT",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class WhatsAppBotTurnResult(
    val phone: String,
    val customerName: String,
    val nextStage: String,
    val mappedCategory: String,
    val timeGreeting: String,
    val assistantReply: String,
    val createdTicketNumber: String = "",
    val attachedPhotoUris: List<String> = emptyList(),
    val staffAlertedCount: Int = 0
)

data class WhatsAppApiHealth(
    val checked: Boolean = false,
    val ok: Boolean = false,
    val graphVersion: String = "v22.0",
    val embeddedSignupVersion: Int = 4,
    val onboardingStatus: String = "SANDBOX_ACTIVE",
    val hasAccessTokenSecret: Boolean = false,
    val hasAppSecret: Boolean = false,
    val hasVerifyTokenSecret: Boolean = false,
    val webhookUrl: String = "https://us-central1-gen-lang-client-0087227699.cloudfunctions.net/whatsappWebhook",
    val message: String = "",
    val checkedAtMs: Long = 0L
)

