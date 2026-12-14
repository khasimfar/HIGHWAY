package com.example.data

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

data class AiVoiceDecision(
    val assistantReply: String,
    val detectedOutcome: String,
    val dtmfEquivalent: String,
    val requiresUrgentReopen: Boolean,
    val requestsHumanSupport: Boolean,
    val optOutRequested: Boolean,
    val summary: String
)

class AiVoiceCallEngine(context: Context) {

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val aiSchema = Schema.obj(
        properties = mapOf(
            "assistantReply" to Schema.string("Polite spoken response identifying HIGHWAY EYE NETWORK and confirming next step in clear English."),
            "detectedOutcome" to Schema.enumeration(
                listOf(
                    "CONFIRMED",
                    "RESCHEDULED",
                    "HUMAN_SUPPORT",
                    "FULLY_SATISFIED",
                    "PARTIALLY_SATISFIED",
                    "DISSATISFIED_REOPENED",
                    "OPTED_OUT"
                ),
                description = "Call outcome state matching the customer response"
            ),
            "dtmfEquivalent" to Schema.string("Single digit or word like 1, 2, 3, 4, 5, 9, or 0"),
            "requiresUrgentReopen" to Schema.boolean("True whenever customer is unsatisfied, issue persists, or revisit/human escalation is requested."),
            "requestsHumanSupport" to Schema.boolean("True if customer asks for a human agent or callback."),
            "optOutRequested" to Schema.boolean("True if customer opts out of automated calls."),
            "summary" to Schema.string("Concise 1-sentence admin log summary.")
        )
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = aiSchema
            }
        )
    }

    init {
        val appContext = context.applicationContext
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("en", "IN")
                ttsReady = true
            }
        }
    }

    fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hen_ai_${System.currentTimeMillis()}")
        }
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    fun buildOpeningPrompt(ticket: CustomerServiceTicket, stage: String): String {
        return when (stage) {
            "CONFIRMATION" ->
                "Hello ${ticket.customerName}. This is the automated service assistant from HIGHWAY EYE NETWORK calling about ticket ${ticket.ticketNumber} for ${ticket.category}. Please say or press 1 to confirm your appointment for ${ticket.preferredAppointmentTime}, 2 to reschedule, 0 for human support, or 9 to opt out."
            "TECH_ARRIVAL" ->
                "Hello ${ticket.customerName}. This is HIGHWAY EYE NETWORK. Technician ${ticket.assignedStaffName.ifBlank { "on duty" }} is arriving for ticket ${ticket.ticketNumber}. Press 1 if you are available, 2 to reschedule, or 0 for support."
            "SATISFACTION" ->
                "Hello ${ticket.customerName}. This is HIGHWAY EYE NETWORK checking after technician visit for ticket ${ticket.ticketNumber}. Press or say 1 if fully satisfied, 2 if partially satisfied, 3 if not satisfied, 4 to request a technician revisit, 5 for human support, or 9 to opt out."
            else ->
                "Hello ${ticket.customerName}. This is HIGHWAY EYE NETWORK follow-up support regarding ticket ${ticket.ticketNumber}. How can we assist you?"
        }
    }

    suspend fun evaluateCustomerUtterance(
        ticket: CustomerServiceTicket,
        stage: String,
        customerUtterance: String
    ): Result<AiVoiceDecision> {
        if (ticket.aiOptOut || !ticket.aiCallConsent) {
            return Result.failure(
                IllegalStateException("Customer has opted out or AI call consent is not enabled.")
            )
        }
        return try {
            val prompt = buildString {
                appendLine("You are the polite HIGHWAY EYE NETWORK AI Customer Support Voice Assistant.")
                appendLine("Compliance Rules:")
                appendLine("1. Always remain respectful, clear, and concise (under 2 sentences).")
                appendLine("2. If customer expresses ANY dissatisfaction, unresolved fault, revisit request, or asks for a person, NEVER auto-close; set requiresUrgentReopen=true.")
                appendLine("3. If customer says stop calls / opt out / do not call, set optOutRequested=true and detectedOutcome=OPTED_OUT.")
                appendLine("Context:")
                appendLine("- Call Stage: $stage")
                appendLine("- Ticket Number: ${ticket.ticketNumber}")
                appendLine("- Category: ${ticket.category}")
                appendLine("- Customer: ${ticket.customerName}")
                appendLine("- Customer Said / Pressed: $customerUtterance")
            }

            val response = withTimeout(60_000L) {
                model.generateContent(prompt)
            }
            val jsonText = response.text?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Gemini AI returned an empty response."))

            val obj = JSONObject(jsonText)
            Result.success(
                AiVoiceDecision(
                    assistantReply = obj.getString("assistantReply"),
                    detectedOutcome = obj.getString("detectedOutcome"),
                    dtmfEquivalent = obj.optString("dtmfEquivalent", ""),
                    requiresUrgentReopen = obj.optBoolean("requiresUrgentReopen", false),
                    requestsHumanSupport = obj.optBoolean("requestsHumanSupport", false),
                    optOutRequested = obj.optBoolean("optOutRequested", false),
                    summary = obj.optString("summary", "AI call completed.")
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI voice evaluation timed out", e)
            Result.failure(IllegalStateException("AI assistant timed out after 60 seconds. Please retry or transfer to a human agent."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI voice evaluation failed", e)
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "AiVoiceCallEngine"
    }
}
