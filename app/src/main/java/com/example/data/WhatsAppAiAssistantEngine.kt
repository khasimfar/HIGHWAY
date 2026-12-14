package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

data class WhatsAppAiTurnDecision(
    val assistantReply: String,
    val nextStage: String, // ASK_NAME | ASK_REASON | ASK_PHOTOS | COMPLETED
    val extractedName: String,
    val mappedCategory: String, // Internet not working | CCTV camera problem | Networking problem
    val timeGreeting: String, // Good Morning | Good Afternoon | Good Evening
    val shouldCreateTicket: Boolean
)

data class WhatsAppBotTurnUi(
    val customerPhone: String = "",
    val customerName: String = "",
    val stage: String = "IDLE",
    val mappedCategory: String = "",
    val timeGreeting: String = "",
    val assistantReply: String = "",
    val createdTicketNumber: String = "",
    val attachedPhotoUris: List<String> = emptyList()
)

fun currentIstTimeGreeting(nowMillis: Long = System.currentTimeMillis()): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
        timeInMillis = nowMillis
    }
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good Morning"
        in 12..16 -> "Good Afternoon"
        else -> "Good Evening"
    }
}

class WhatsAppAiAssistantEngine {

    private val turnSchema = Schema.obj(
        properties = mapOf(
            "assistantReply" to Schema.string(
                description = "Friendly, concise WhatsApp reply from HIGHWAY EYE NETWORK assistant following the exact 4-step complaint intake script."
            ),
            "nextStage" to Schema.enumeration(
                listOf("ASK_NAME", "ASK_REASON", "ASK_PHOTOS", "COMPLETED"),
                description = "Next state in the WhatsApp complaint assistant flow."
            ),
            "extractedName" to Schema.string(
                description = "Customer's full or first name extracted from the conversation, or empty string if still unknown."
            ),
            "mappedCategory" to Schema.enumeration(
                listOf(
                    CustomerServiceCategory.INTERNET_NOT_WORKING.label,
                    CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
                    CustomerServiceCategory.NETWORKING_PROBLEM.label
                ),
                description = "Mapped HIGHWAY EYE NETWORK issue category."
            ),
            "timeGreeting" to Schema.string(
                description = "Exact IST time-of-day greeting used: Good Morning, Good Afternoon, or Good Evening."
            ),
            "shouldCreateTicket" to Schema.boolean(
                description = "True ONLY when customer name AND complaint reason are known AND at least 1 issue photo has been attached."
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            You are the official WhatsApp Customer Complaint AI Assistant for HIGHWAY EYE NETWORK.
            Follow this exact 4-step workflow strictly in clear, polite English:
            Step 1 (ASK_NAME): When the customer greets ("Hi", "Hello", etc.) and their name is unknown, welcome them to HIGHWAY EYE NETWORK and ask for their Name.
            Step 2 (ASK_REASON): Once the customer tells their Name, address them by Name using the exact provided IST Time Greeting ("Good Morning, <Name>!", "Good Afternoon, <Name>!", or "Good Evening, <Name>!") and ask the reason for the complaint with 3 clear choices:
               1. Internet Issue
               2. CCTV Issue
               3. Networking Issue
            Step 3 (ASK_PHOTOS): Once the customer chooses or describes the complaint reason (map Internet -> "Internet not working", CCTV -> "CCTV camera problem", Networking -> "Networking problem"), acknowledge the issue politely and ask the customer to share clear photo(s) of the issue (e.g., router/ONT blinking lights, CCTV camera/DVR, or cable/network port). Set shouldCreateTicket = false while photos count == 0.
            Step 4 (COMPLETED): Once at least 1 issue photo is attached (photoCount > 0) and name & reason are known, set shouldCreateTicket = true, nextStage = "COMPLETED", and reply confirming the complaint ticket is registered with HIGHWAY EYE NETWORK and assigned in the app for ALL field technicians so an engineer picks it up right away.
            Always return valid JSON matching the responseSchema.
            """.trimIndent()
        )
    }

    private fun buildGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = turnSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildGenerationConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildGenerationConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary WhatsApp AI model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary WhatsApp AI model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun evaluateTurn(
        customerMessage: String,
        currentStage: String,
        knownName: String,
        knownReason: String,
        attachedPhotoCount: Int
    ): Result<WhatsAppAiTurnDecision> {
        val timeGreeting = currentIstTimeGreeting()
        val prompt = buildString {
            appendLine("Current IST Time Greeting: $timeGreeting")
            appendLine("Current Conversation Stage: ${currentStage.ifBlank { "IDLE" }}")
            appendLine("Known Customer Name: ${knownName.ifBlank { "(unknown)" }}")
            appendLine("Known Complaint Reason: ${knownReason.ifBlank { "(unknown)" }}")
            appendLine("Attached Issue Photo Count: $attachedPhotoCount")
            appendLine("Customer WhatsApp Message: ${customerMessage.ifBlank { "(Customer shared issue photo attachment)" }}")
            appendLine()
            appendLine(
                if (attachedPhotoCount > 0 && knownName.isNotBlank() && knownReason.isNotBlank()) {
                    "Issue photos have now been shared ($attachedPhotoCount photo(s)). Complete the workflow: set nextStage=\"COMPLETED\" and shouldCreateTicket=true."
                } else {
                    "Respond for the next required step in the 4-step complaint intake flow."
                }
            )
        }

        return try {
            val jsonText = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("Gemini AI returned an empty WhatsApp assistant response."))
            }

            val obj = JSONObject(jsonText)
            val rawCategory = obj.optString("mappedCategory", knownReason)
                .ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label }
            val resolvedCategory = when {
                rawCategory.contains("cctv", ignoreCase = true) ->
                    CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label
                rawCategory.contains("network", ignoreCase = true) ->
                    CustomerServiceCategory.NETWORKING_PROBLEM.label
                else -> CustomerServiceCategory.INTERNET_NOT_WORKING.label
            }
            val parsedName = obj.optString("extractedName", "").trim().ifBlank { knownName }
            val parsedStage = obj.optString("nextStage", "ASK_NAME").ifBlank { "ASK_NAME" }
            val allowCreate = obj.optBoolean("shouldCreateTicket", false) &&
                attachedPhotoCount > 0 &&
                parsedName.isNotBlank()

            Result.success(
                WhatsAppAiTurnDecision(
                    assistantReply = obj.getString("assistantReply").trim(),
                    nextStage = if (allowCreate) "COMPLETED" else parsedStage,
                    extractedName = parsedName,
                    mappedCategory = resolvedCategory,
                    timeGreeting = obj.optString("timeGreeting", timeGreeting).ifBlank { timeGreeting },
                    shouldCreateTicket = allowCreate
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "WhatsApp AI Assistant timed out after fallback attempt", e)
            Result.failure(IllegalStateException("WhatsApp AI Assistant timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "WhatsApp AI Assistant failed", e)
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "WhatsAppAiAssistant"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
        val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }
}
