package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class RailwireSyncConfig(
    @DocumentId val id: String = "primary",
    val enabled: Boolean = false,
    val integrationMode: String = "SANDBOX_TEST", // OFFICIAL_REST_API | AUTHORIZED_WEBHOOK | AUTHORIZED_POLLING_EXPORT | SANDBOX_TEST
    val portalUrl: String = "https://ts.railwire.co.in/",
    val apiBaseUrl: String = "",
    val anpPartnerId: String = "",
    val authType: String = "SANDBOX_ONLY", // BEARER_TOKEN | API_KEY | OAUTH2_CLIENT | HMAC_WEBHOOK | SANDBOX_ONLY
    val secretManagerRef: String = "RAILWIRE_API_SECRET",
    val webhookSecretRef: String = "RAILWIRE_WEBHOOK_SECRET",
    val autoSyncOnCreate: Boolean = true,
    val autoSyncOnApprovedClose: Boolean = true,
    val pollingIntervalMin: Int = 5,
    val maxRetries: Int = 5,
    val connectorStatus: String = "SANDBOX_READY", // AWAITING_CREDENTIALS | SANDBOX_READY | ACTIVE | AUTH_EXPIRED | ERROR
    val lastHealthCheckMs: Long = 0L,
    val lastError: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireTicketMap(
    @DocumentId val id: String = "",
    val internalTicketId: String = "",
    val internalTicketNumber: String = "",
    val railwireTicketId: String = "",
    val syncStatus: String = "NOT_CONNECTED",
    val lastDirection: String = "OUTBOUND",
    val internalStatus: String = "AVAILABLE",
    val railwireStatus: String = "OPEN",
    val lastSyncedAtMs: Long = 0L,
    val lastError: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireSyncQueueItem(
    @DocumentId val id: String = "",
    val internalTicketId: String = "",
    val internalTicketNumber: String = "",
    val railwireTicketId: String = "",
    val operation: String = "CREATE_TICKET", // CREATE_TICKET | UPDATE_TICKET | CLOSE_TICKET | PULL_STATUS
    val direction: String = "OUTBOUND", // OUTBOUND | INBOUND
    val status: String = "PENDING", // PENDING | PROCESSING | SUCCEEDED | FAILED | DEAD_LETTER
    val idempotencyKey: String = "",
    val retryCount: Int = 0,
    val maxRetries: Int = 5,
    val nextRetryAtMs: Long = 0L,
    val payloadSummary: String = "",
    val adminApprovedForClose: Boolean = false,
    val lastError: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireSyncLog(
    @DocumentId val id: String = "",
    val queueId: String = "",
    val internalTicketId: String = "",
    val internalTicketNumber: String = "",
    val railwireTicketId: String = "",
    val direction: String = "OUTBOUND",
    val operation: String = "",
    val status: String = "SUCCESS",
    val httpCode: Int = 200,
    val message: String = "",
    val actorUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireWebhookEvent(
    @DocumentId val id: String = "",
    val eventId: String = "",
    val eventType: String = "TICKET_CREATED",
    val railwireTicketId: String = "",
    val internalTicketId: String = "",
    val signatureVerified: Boolean = false,
    val processingStatus: String = "PROCESSED",
    val payloadSummary: String = "",
    val errorMessage: String = "",
    val receivedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireFieldMapping(
    @DocumentId val id: String = "",
    val internalField: String = "",
    val railwireField: String = "",
    val direction: String = "BIDIRECTIONAL",
    val transformRule: String = "DIRECT",
    val enabled: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireSyncConflict(
    @DocumentId val id: String = "",
    val internalTicketId: String = "",
    val internalTicketNumber: String = "",
    val railwireTicketId: String = "",
    val internalStatus: String = "",
    val railwireStatus: String = "",
    val conflictType: String = "PREMATURE_INBOUND_CLOSE",
    val resolutionStatus: String = "OPEN",
    val notes: String = "",
    val resolvedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class SandboxTestResult(
    val caseNumber: Int,
    val title: String,
    val passed: Boolean,
    val detail: String
)
