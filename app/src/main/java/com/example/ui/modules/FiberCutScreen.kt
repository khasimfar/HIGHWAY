package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.FiberCutReport
import com.example.ui.theme.CameraXPhotoCaptureDialog
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.LocationCaptureButton
import com.example.ui.theme.StatusBadge

@Composable
fun FiberCutScreen(
    reports: List<FiberCutReport>,
    isSubmitting: Boolean,
    onCreateFiberCut: (
        customerName: String,
        routeSection: String,
        cableType: String,
        coreColour: String,
        numberOfCores: Long,
        numberOfJoints: Long,
        lat: Double,
        lng: Double,
        beforePhotoNote: String
    ) -> Unit,
    onMarkRestored: (reportId: String, joints: Long, afterPhotoNote: String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var customerName by remember { mutableStateOf("") }
    var routeSection by remember { mutableStateOf("") }
    var cableType by remember { mutableStateOf("24-Core Armored") }
    var coreColour by remember { mutableStateOf("Blue") }
    var coresText by remember { mutableStateOf("24") }
    var jointsText by remember { mutableStateOf("1") }
    var lat by remember { mutableStateOf(28.6139) }
    var lng by remember { mutableStateOf(77.2090) }
    var beforePhotoNote by remember { mutableStateOf("") }
    var showBeforeCameraDialog by remember { mutableStateOf(false) }

    if (showBeforeCameraDialog) {
        CameraXPhotoCaptureDialog(
            title = "Live Fiber Cut Before-Photo",
            subtitle = "Capture live camera photo of damaged splice/cable (gallery upload blocked).",
            filePrefix = "fibercut_before",
            onDismiss = { showBeforeCameraDialog = false },
            onCaptured = { photoPath ->
                beforePhotoNote = photoPath
                showBeforeCameraDialog = false
                onFeedback("Live CameraX fiber cut photo captured.")
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Log Highway Fiber Cut", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Customer / Backbone Link") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("fibercut_customer_input")
                    )
                    OutlinedTextField(
                        value = routeSection,
                        onValueChange = { routeSection = it },
                        label = { Text("Highway Section (e.g. NH-44 KM 142)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("fibercut_route_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cableType,
                            onValueChange = { cableType = it },
                            label = { Text("Cable Type") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = coreColour,
                            onValueChange = { coreColour = it },
                            label = { Text("Core Colour") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = coresText,
                            onValueChange = { coresText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Cores") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = jointsText,
                            onValueChange = { jointsText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Joints") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LocationCaptureButton(
                            label = "GPS Pin",
                            onCaptured = { newLat, newLng, _ ->
                                lat = newLat
                                lng = newLng
                                onFeedback("Fiber cut GPS pinned: ${"%.5f".format(lat)}, ${"%.5f".format(lng)}")
                            },
                            onMessage = onFeedback,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { showBeforeCameraDialog = true },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Live Before Photo")
                        }
                    }
                    if (beforePhotoNote.isNotBlank()) {
                        Text(
                            beforePhotoNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = IndianGreen
                        )
                    }
                    Button(
                        onClick = {
                            if (customerName.isBlank() || routeSection.trim().length < 2) {
                                onFeedback("Enter customer/link name and highway route section.")
                            } else {
                                onCreateFiberCut(
                                    customerName,
                                    routeSection,
                                    cableType,
                                    coreColour,
                                    coresText.toLongOrNull() ?: 24L,
                                    jointsText.toLongOrNull() ?: 1L,
                                    lat,
                                    lng,
                                    beforePhotoNote.ifBlank { "Cut documented at ${"%.4f".format(lat)}, ${"%.4f".format(lng)}" }
                                )
                                customerName = ""
                                routeSection = ""
                                beforePhotoNote = ""
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("submit_fibercut_button")
                    ) {
                        Text("Submit Fiber Cut Report")
                    }
                }
            }
        }

        item {
            Text("Fiber Cut Reports (${reports.size})", style = MaterialTheme.typography.titleLarge)
        }

        if (reports.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.Cable,
                    title = "No Fiber Cuts Logged",
                    subtitle = "Log highway fiber breaks with core counts, joints, and GPS pins."
                )
            }
        } else {
            items(reports, key = { it.id }) { report ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${report.routeSection} • ${report.customerName}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(text = report.status)
                        }
                        Text(
                            "${report.cableType} • ${report.coreColour} • ${report.numberOfCores} cores • ${report.numberOfJoints} joints",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Tech: ${report.technicianName} • GPS ${"%.4f".format(report.latitude)}, ${"%.4f".format(report.longitude)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (report.status != "RESTORED") {
                            Button(
                                onClick = {
                                    onMarkRestored(
                                        report.id,
                                        report.numberOfJoints.coerceAtLeast(1L),
                                        "Optical power verified & splice sealed"
                                    )
                                },
                                enabled = !isSubmitting,
                                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Mark Link Restored")
                            }
                        }
                    }
                }
            }
        }
    }
}
