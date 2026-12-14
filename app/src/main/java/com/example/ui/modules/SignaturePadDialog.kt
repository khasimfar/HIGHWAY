package com.example.ui.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.ServiceCompletionPdfExporter
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.NavyBlue

@Composable
fun SignaturePadDialog(
    customerName: String,
    ticketNumber: String,
    onDismiss: () -> Unit,
    onConfirmed: (serializedSignature: String) -> Unit
) {
    val strokes = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    var activeStroke by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    fun normalize(offset: Offset): Pair<Float, Float> {
        val w = canvasSize.width.coerceAtLeast(1).toFloat()
        val h = canvasSize.height.coerceAtLeast(1).toFloat()
        return (offset.x / w).coerceIn(0f, 1f) to (offset.y / h).coerceIn(0f, 1f)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Customer Digital Signature") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Sign below to confirm work completion for $ticketNumber ($customerName).",
                    style = MaterialTheme.typography.bodySmall
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(IndianWhite)
                        .border(1.5.dp, NavyBlue, RoundedCornerShape(12.dp))
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    activeStroke = listOf(normalize(start))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeStroke = activeStroke + normalize(change.position)
                                },
                                onDragEnd = {
                                    if (activeStroke.isNotEmpty()) {
                                        strokes.add(activeStroke)
                                        activeStroke = emptyList()
                                    }
                                },
                                onDragCancel = {
                                    activeStroke = emptyList()
                                }
                            )
                        }
                        .testTag("customer_signature_canvas")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val allStrokes = if (activeStroke.isNotEmpty()) strokes + listOf(activeStroke) else strokes.toList()
                        allStrokes.forEach { stroke ->
                            if (stroke.isNotEmpty()) {
                                val path = Path()
                                val first = stroke.first()
                                path.moveTo(first.first * size.width, first.second * size.height)
                                stroke.drop(1).forEach { pt ->
                                    path.lineTo(pt.first * size.width, pt.second * size.height)
                                }
                                drawPath(
                                    path = path,
                                    color = NavyBlue,
                                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                        drawLine(
                            color = Color.LightGray,
                            start = Offset(20f, size.height - 28f),
                            end = Offset(size.width - 20f, size.height - 28f),
                            strokeWidth = 2f
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = {
                            strokes.clear()
                            activeStroke = emptyList()
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("Clear Pad") }
                    Text(
                        text = "${strokes.size} strokes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val data = ServiceCompletionPdfExporter.serializeSignatureStrokes(strokes.toList())
                    onConfirmed(data)
                },
                enabled = strokes.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("confirm_signature_button")
            ) {
                Text("Save Signature")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Cancel") }
        }
    )
}
