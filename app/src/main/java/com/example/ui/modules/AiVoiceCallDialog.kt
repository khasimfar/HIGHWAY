package com.example.ui.modules

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.*
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun AiVoiceCallDialog(
    ticket: CustomerServiceTicket,
    stage: String,
    aiState: UiState<AiVoiceDecision>,
    onStartOpeningPrompt: () -> String,
    onEvaluateUtterance: (utterance: String, retryCount: Int) -> Unit,
    onDirectDtmf: (digit: String, outcome: String, optOut: Boolean, callback: Boolean, summary: String) -> Unit,
    onSatisfactionSubmit: (SatisfactionOption, String) -> Unit,
    onStopVoice: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var openingPrompt by remember { mutableStateOf("") }
    var utteranceInput by remember { mutableStateOf("") }
    var retryCount by remember { mutableIntStateOf(0) }
    var isListening by remember { mutableStateOf(false) }
    var speechNote by remember { mutableStateOf<String?>(null) }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val speechRecognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(Unit) {
        openingPrompt = onStartOpeningPrompt()
        onDispose {
            onStopVoice()
            speechRecognizer?.destroy()
        }
    }

    fun startSpeechCapture() {
        val sr = speechRecognizer ?: run {
            speechNote = "Speech recognition unavailable on this device. Type response or tap keypad."
            return
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { isListening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { isListening = false }
            override fun onError(error: Int) {
                isListening = false
                speechNote = "Voice capture retry needed ($error). You can type or tap DTMF."
            }
            override fun onResults(results: Bundle?) {
                isListening = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    utteranceInput = spoken
                    onEvaluateUtterance(spoken, retryCount)
                    retryCount = (retryCount + 1).coerceAtMost(2)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN"))
        }
        sr.startListening(intent)
    }

    val audioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        if (granted) startSpeechCapture()
    }

    AlertDialog(
        onDismissRequest = {
            onStopVoice()
            onDismiss()
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = NavyBlue)
                Spacer(Modifier.width(8.dp))
                Text("AI Voice Call • ${ticket.ticketNumber}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!ticket.aiCallConsent || ticket.aiOptOut) {
                    Card(colors = CardDefaults.cardColors(containerColor = StatusRedContainer)) {
                        Text(
                            text = "Customer opted out or has not consented to AI calling. Use human callback instead.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusRed,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.ai_call_consent_disclosure),
                        style = MaterialTheme.typography.labelSmall,
                        color = IndianGreen
                    )
                    Surface(
                        color = NavyContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = openingPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = OnNavyContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    OutlinedTextField(
                        value = utteranceInput,
                        onValueChange = { utteranceInput = it },
                        label = { Text("Customer Voice / Reply") },
                        placeholder = { Text("e.g., Internet still slow, send technician again") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("ai_call_utterance_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (hasAudioPerm) startSpeechCapture()
                                else audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isListening) "Listening..." else "Speak")
                        }
                        Button(
                            onClick = {
                                if (utteranceInput.isNotBlank()) {
                                    onEvaluateUtterance(utteranceInput, retryCount)
                                    retryCount = (retryCount + 1).coerceAtMost(2)
                                }
                            },
                            enabled = utteranceInput.isNotBlank() && aiState !is UiState.Loading,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("ai_call_send_button")
                        ) {
                            Text("Ask AI")
                        }
                    }

                    speechNote?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = StatusAmber)
                    }

                    when (aiState) {
                        is UiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Gemini 3.8 Flash processing call response...", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        is UiState.Error -> {
                            Text(aiState.message, style = MaterialTheme.typography.bodySmall, color = StatusRed)
                        }
                        is UiState.Success -> {
                            if (aiState.data.assistantReply.isNotBlank()) {
                                Card(colors = CardDefaults.cardColors(containerColor = IndianGreenContainer)) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("AI Response (${aiState.data.detectedOutcome}):", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, color = OnIndianGreenContainer)
                                        Text(aiState.data.assistantReply, style = MaterialTheme.typography.bodySmall, color = OnIndianGreenContainer)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("DTMF Keypad Options", style = MaterialTheme.typography.labelLarge)
                    if (stage == "SATISFACTION") {
                        SatisfactionOption.entries.forEach { option ->
                            OutlinedButton(
                                onClick = {
                                    onSatisfactionSubmit(option, utteranceInput)
                                    onDirectDtmf(
                                        option.code.toString(),
                                        when (option.code) {
                                            1 -> "FULLY_SATISFIED"
                                            2 -> "PARTIALLY_SATISFIED"
                                            else -> "DISSATISFIED_REOPENED"
                                        },
                                        false,
                                        option.triggersReopen || option.code == 2,
                                        "DTMF ${option.label}"
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(option.label)
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onDirectDtmf("1", "CONFIRMED", false, false, "Customer confirmed appointment via keypad 1")
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text("1 Confirm") }
                            OutlinedButton(
                                onClick = {
                                    onDirectDtmf("2", "RESCHEDULED", false, false, "Customer requested reschedule via keypad 2")
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) { Text("2 Reschedule") }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                onDirectDtmf("0", "HUMAN_SUPPORT", false, true, "Customer requested human support agent")
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.SupportAgent, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("0 Human Agent")
                        }
                        TextButton(
                            onClick = {
                                onDirectDtmf("9", "OPTED_OUT", true, false, "Customer opted out of AI calls via keypad 9")
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("9 Opt Out") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onStopVoice()
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("End Call")
            }
        }
    )
}
