package com.example.ui.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*

@Composable
fun LocalNetworkIspScreen(
    devices: List<NetworkDevice>,
    faults: List<NetworkFault>,
    subscribers: List<RailwireSubscriber>,
    isBusy: Boolean,
    onSaveDevice: (String?, String, String, String, String, String, String, String, Int, String, String, String, Double, Double, String, String, String) -> Unit,
    onReportFault: (NetworkDevice?, String, String, String, Int, String, Double, Double, String) -> Unit,
    onUpdateFaultStatus: (String, String, String, String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    broadbandBillingContent: (@Composable () -> Unit)? = null
) {
    var tab by remember { mutableStateOf("TOPOLOGY") } // TOPOLOGY | DEVICES | MAP | FAULTS | BILLING
    if (tab == "BILLING" && broadbandBillingContent != null) {
        Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "TOPOLOGY" to "Topology View",
                    "MAP" to "GPS Fiber Map",
                    "DEVICES" to "Devices (${devices.size})",
                    "FAULTS" to "Faults (${faults.size})",
                    "BILLING" to "Broadband Bills"
                ).forEach { (k, lbl) ->
                    FilterChip(
                        selected = tab == k,
                        onClick = { tab = k },
                        label = { Text(lbl) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                broadbandBillingContent()
            }
        }
        return
    }
    var showDeviceDialog by remember { mutableStateOf(false) }
    var editingDevice by remember { mutableStateOf<NetworkDevice?>(null) }
    var showFaultDialog by remember { mutableStateOf(false) }
    var resolvingFault by remember { mutableStateOf<NetworkFault?>(null) }

    val olts = devices.filter { it.deviceType == "OLT" }
    val splitters = devices.filter { it.deviceType == "SPLITTER_ODF" }
    val onus = devices.filter { it.deviceType == "ONU_ONT" }
    val routersSwitches = devices.filter { it.deviceType in listOf("ROUTER", "SWITCH") }
    val openFaults = faults.count { it.status != "RESOLVED" }

    val mapPins = remember(devices, faults) {
        devices.filter { it.latitude != 0.0 || it.longitude != 0.0 }.map {
            NetworkMapPin(it.id, "${it.deviceType}: ${it.name}", "${it.vendor} ${it.model} • ${it.status}", it.latitude, it.longitude, it.status == "FAULT")
        } + faults.filter { (it.latitude != 0.0 || it.longitude != 0.0) && it.status != "RESOLVED" }.map {
            NetworkMapPin(it.id, "FAULT: ${it.deviceName}", "${it.faultType} • ${it.affectedCustomerCount} subs", it.latitude, it.longitude, true)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = NavyBlue)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("LOCAL ISP NOC & FIBER TOPOLOGY", style = MaterialTheme.typography.labelMedium, color = Saffron)
                    Text("OLTs, ONUs, Fiber & Faults", style = MaterialTheme.typography.titleLarge, color = IndianWhite, fontWeight = FontWeight.Bold)
                    Text("Huawei • ZTE • Syrotech • TP-Link • MikroTik (Manual & SNMP-ready)", style = MaterialTheme.typography.bodySmall, color = IndianWhite.copy(alpha = 0.8f))
                    TricolourAccentBar()
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCard("Network Nodes", devices.size.toString(), Icons.Default.Hub, NavyBlue, Modifier.weight(1f))
                MetricCard("Open Faults", openFaults.toString(), Icons.Default.Warning, if (openFaults > 0) StatusRed else IndianGreen, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { editingDevice = null; showDeviceDialog = true }, enabled = !isBusy, modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)) {
                    Text("+ Add OLT/ONU/Node")
                }
                OutlinedButton(onClick = { showFaultDialog = true }, enabled = !isBusy, modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)) {
                    Text("Report Fault")
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOfNotNull(
                    "TOPOLOGY" to "Topology View",
                    "MAP" to "GPS Fiber Map",
                    "DEVICES" to "Devices (${devices.size})",
                    "FAULTS" to "Faults (${faults.size})",
                    if (broadbandBillingContent != null) "BILLING" to "Broadband Bills" else null
                ).forEach { (k, lbl) ->
                    FilterChip(
                        selected = tab == k,
                        onClick = { tab = k },
                        label = { Text(lbl) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        when (tab) {
            "TOPOLOGY" -> {
                item {
                    IspTopologyDiagramCard(
                        oltCount = olts.size,
                        splitterCount = splitters.size,
                        routerCount = routersSwitches.size,
                        onuCount = onus.size,
                        subscriberCount = subscribers.size,
                        openFaults = openFaults
                    )
                }
                item {
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Distribution Hierarchy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
                            Text("• Core Routers / Switches: ${routersSwitches.size}")
                            Text("• Fiber OLTs: ${olts.size} (${olts.sumOf { it.ponPortCount }} PON ports)")
                            Text("• Distribution Splitters / ODFs: ${splitters.size}")
                            Text("• Customer ONUs / ONTs: ${onus.size}")
                            Text("• Linked Subscribers: ${subscribers.size}")
                        }
                    }
                }
            }
            "MAP" -> {
                item {
                    CorridorMapCard(pins = mapPins)
                }
                item {
                    Text("Pinned Nodes & Outages (${mapPins.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(mapPins, key = { it.id }) { pin ->
                    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(pin.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Text("${pin.subtitle} • (${pin.lat}, ${pin.lng})", style = MaterialTheme.typography.bodySmall)
                            }
                            StatusBadge(text = if (pin.isAlert) "FAULT" else "ACTIVE")
                        }
                    }
                }
            }
            "DEVICES" -> {
                if (devices.isEmpty()) {
                    item { EmptyStateView(Icons.Default.Router, "No Network Hardware Added", "Register your OLTs, Splitters, MikroTik/TP-Link routers, and customer ONUs with serial & MAC.") }
                } else {
                    items(devices, key = { it.id }) { dev ->
                        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${dev.deviceType}: ${dev.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyBlue)
                                    StatusBadge(text = dev.status)
                                }
                                Text("${dev.vendor} ${dev.model} • SN: ${dev.serialNumber.ifBlank { "-" }} • MAC: ${dev.macAddress.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                                Text("IP: ${dev.managementIp.ifBlank { "Manual" }} • Mode: ${dev.monitoringMode} • Ports: ${dev.ponPortCount} • ${dev.officeId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { editingDevice = dev; showDeviceDialog = true }) { Text("Edit Node") }
                            }
                        }
                    }
                }
            }
            "FAULTS" -> {
                if (faults.isEmpty()) {
                    item { EmptyStateView(Icons.Default.CheckCircle, "Zero Network Outages", "All OLT, PON, ONU, and fiber trunk corridors are operating normally.") }
                } else {
                    items(faults, key = { it.id }) { fault ->
                        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${fault.faultType.replace('_', ' ')} • ${fault.deviceName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    StatusBadge(text = fault.status)
                                }
                                Text("Severity: ${fault.severity} • Affected Customers: ${fault.affectedCustomerCount}", style = MaterialTheme.typography.labelMedium, color = StatusRed)
                                Text(fault.description, style = MaterialTheme.typography.bodySmall)
                                if (fault.beforePhotoPath.isNotBlank()) {
                                    Text("CameraX before-proof attached.", style = MaterialTheme.typography.labelSmall, color = IndianGreen)
                                }
                                if (fault.status != "RESOLVED") {
                                    Button(onClick = { resolvingFault = fault }, colors = ButtonDefaults.buttonColors(containerColor = IndianGreen)) {
                                        Text("Resolve with Live CameraX Photo")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeviceDialog) {
        val d = editingDevice
        var devType by remember { mutableStateOf(d?.deviceType ?: "OLT") }
        var name by remember { mutableStateOf(d?.name.orEmpty()) }
        var vendor by remember { mutableStateOf(d?.vendor ?: "Syrotech") }
        var model by remember { mutableStateOf(d?.model.orEmpty()) }
        var serial by remember { mutableStateOf(d?.serialNumber.orEmpty()) }
        var mac by remember { mutableStateOf(d?.macAddress.orEmpty()) }
        var ip by remember { mutableStateOf(d?.managementIp.orEmpty()) }
        var ports by remember { mutableStateOf((d?.ponPortCount ?: 8).toString()) }
        var lat by remember { mutableStateOf((d?.latitude ?: 18.0453).toString()) }
        var lng by remember { mutableStateOf((d?.longitude ?: 78.2608).toString()) }
        var mode by remember { mutableStateOf(d?.monitoringMode ?: "MANUAL") }
        var status by remember { mutableStateOf(d?.status ?: "REGISTERED") }

        AlertDialog(
            onDismissRequest = { showDeviceDialog = false },
            title = { Text(if (d == null) "Register ISP Hardware" else "Edit ${d.name}") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("OLT", "SPLITTER_ODF", "ONU_ONT", "ROUTER", "SWITCH").forEach { t ->
                                FilterChip(selected = devType == t, onClick = { devType = t }, label = { Text(t) })
                            }
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Huawei", "ZTE", "Syrotech", "TP-Link", "MikroTik", "Other").forEach { v ->
                                FilterChip(selected = vendor == v, onClick = { vendor = v }, label = { Text(v) })
                            }
                        }
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Node / Device Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = ports, onValueChange = { ports = it }, label = { Text("PON/LAN Ports") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.8f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = serial, onValueChange = { serial = it }, label = { Text("Serial No") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = mac, onValueChange = { mac = it }, label = { Text("MAC") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("Management IP (for SNMP-ready)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = mode == "MANUAL", onClick = { mode = "MANUAL" }, label = { Text("Manual") })
                            FilterChip(selected = mode == "SNMP", onClick = { mode = "SNMP" }, label = { Text("SNMP Ready") })
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("REGISTERED", "VERIFIED_ONLINE", "FAULT", "MAINTENANCE").forEach { st ->
                                FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text("Lat") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = lng, onValueChange = { lng = it }, label = { Text("Lng") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        LocationCaptureButton(
                            label = "Capture Node GPS",
                            onCaptured = { nLat, nLng, _ -> lat = nLat.toString(); lng = nLng.toString() },
                            onMessage = onFeedback,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.trim().length < 2) onFeedback("Node name required.")
                    else {
                        onSaveDevice(
                            d?.id, devType, name, vendor, model, serial, mac, ip,
                            ports.toIntOrNull() ?: 8, "", "", "office_1",
                            lat.toDoubleOrNull() ?: 18.0453, lng.toDoubleOrNull() ?: 78.2608,
                            mode, status, ""
                        )
                        showDeviceDialog = false
                    }
                }) { Text("Save Node") }
            },
            dismissButton = { TextButton(onClick = { showDeviceDialog = false }) { Text("Cancel") } }
        )
    }

    if (showFaultDialog) {
        var faultType by remember { mutableStateOf("FIBER_CUT") }
        var severity by remember { mutableStateOf("HIGH") }
        var devName by remember { mutableStateOf(devices.firstOrNull()?.name ?: "Main OLT") }
        var affected by remember { mutableStateOf("10") }
        var desc by remember { mutableStateOf("") }
        var lat by remember { mutableStateOf(18.0453) }
        var lng by remember { mutableStateOf(78.2608) }
        var beforePhoto by remember { mutableStateOf("") }
        var openCamera by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showFaultDialog = false },
            title = { Text("Report Network Outage / Fault") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("FIBER_CUT", "OLT_PON_FAULT", "ONU_OFFLINE", "POWER_FAILURE", "OUTAGE").forEach { t ->
                            FilterChip(selected = faultType == t, onClick = { faultType = t }, label = { Text(t.replace('_', ' ')) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("LOW", "MEDIUM", "HIGH", "CRITICAL").forEach { s ->
                            FilterChip(selected = severity == s, onClick = { severity = s }, label = { Text(s) })
                        }
                    }
                    OutlinedTextField(value = devName, onValueChange = { devName = it }, label = { Text("Device / Route Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = affected, onValueChange = { affected = it }, label = { Text("Affected Subscribers") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Fault Details *") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    LocationCaptureButton("Capture Fault GPS", onCaptured = { a, b, _ -> lat = a; lng = b; onFeedback("Captured GPS: $a, $b") }, onMessage = onFeedback, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { openCamera = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (beforePhoto.isBlank()) "Capture Live Fault Photo (CameraX)" else "Live Photo Captured ✓")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (desc.trim().length < 3) onFeedback("Enter fault description.")
                    else {
                        val matched = devices.firstOrNull { it.name.equals(devName, true) }
                        onReportFault(matched, devName, faultType, severity, affected.toIntOrNull() ?: 1, desc, lat, lng, beforePhoto)
                        showFaultDialog = false
                    }
                }) { Text("Submit Fault") }
            },
            dismissButton = { TextButton(onClick = { showFaultDialog = false }) { Text("Cancel") } }
        )

        if (openCamera) {
            CameraXPhotoCaptureDialog(
                title = "Live Network Fault Photo",
                subtitle = "Capture live site condition. Gallery uploads are disabled.",
                filePrefix = "fault_before",
                onDismiss = { openCamera = false },
                onCaptured = { path -> beforePhoto = path; openCamera = false }
            )
        }
    }

    resolvingFault?.let { fault ->
        var notes by remember { mutableStateOf("") }
        var afterPhoto by remember { mutableStateOf("") }
        var openCamera by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { resolvingFault = null },
            title = { Text("Resolve Fault: ${fault.deviceName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Resolution Notes *") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { openCamera = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (afterPhoto.isBlank()) "Capture Live After-Fix Photo" else "After-Fix Photo Ready ✓")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (notes.trim().length < 3) onFeedback("Enter resolution notes.")
                    else {
                        onUpdateFaultStatus(fault.id, "RESOLVED", afterPhoto, notes)
                        resolvingFault = null
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = IndianGreen)) { Text("Mark Resolved") }
            },
            dismissButton = { TextButton(onClick = { resolvingFault = null }) { Text("Cancel") } }
        )

        if (openCamera) {
            CameraXPhotoCaptureDialog(
                title = "Live Resolution Photo",
                subtitle = "Capture live repaired fiber / OLT / ONU state.",
                filePrefix = "fault_after",
                onDismiss = { openCamera = false },
                onCaptured = { path -> afterPhoto = path; openCamera = false }
            )
        }
    }
}

@Composable
private fun IspTopologyDiagramCard(
    oltCount: Int,
    splitterCount: Int,
    routerCount: Int,
    onuCount: Int,
    subscriberCount: Int,
    openFaults: Int
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = NavyBlue),
        modifier = Modifier.fillMaxWidth().testTag("isp_topology_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Interactive Fiber Topology Chain", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = IndianWhite)
            Box(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val y = size.height * 0.5f
                    val xs = listOf(size.width * 0.10f, size.width * 0.35f, size.width * 0.62f, size.width * 0.88f)
                    val lineColor = if (openFaults > 0) Saffron else IndianGreen
                    drawLine(color = lineColor, start = Offset(xs[0], y), end = Offset(xs[3], y), strokeWidth = 5f)
                    val nodeColors = listOf(Saffron, Color.White, IndianGreen, Color(0xFF64B5F6))
                    xs.forEachIndexed { idx, x ->
                        drawCircle(color = nodeColors[idx].copy(alpha = 0.25f), radius = 26f, center = Offset(x, y))
                        drawCircle(color = nodeColors[idx], radius = 14f, center = Offset(x, y))
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Core/OLT\n(${routerCount + oltCount})", style = MaterialTheme.typography.labelSmall, color = Saffron)
                Text("Splitter\n($splitterCount)", style = MaterialTheme.typography.labelSmall, color = IndianWhite)
                Text("ONU/ONT\n($onuCount)", style = MaterialTheme.typography.labelSmall, color = IndianGreenContainer)
                Text("Subscribers\n($subscriberCount)", style = MaterialTheme.typography.labelSmall, color = IndianWhite)
            }
        }
    }
}
