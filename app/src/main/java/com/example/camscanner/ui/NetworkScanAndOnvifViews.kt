package com.example.camscanner.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.camscanner.data.CameraScanPorts
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.SavedCameraEntity
import com.example.camscanner.data.ScanConfig
import com.example.camscanner.scanner.CameraMacVendorLookup
import com.example.camscanner.security.CredentialVault
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.VendorAdapterRegistry

@Composable
internal fun NetworkScanView(
    uiState: CameraScannerUiState,
    onUpdateConfig: ((ScanConfig) -> ScanConfig) -> Unit,
    onStartScan: () -> Unit,
    onStartAllIpSeriesScan: () -> Unit,
    onFindByMac: (String) -> Unit,
    onCancelScan: () -> Unit,
    onSelectDevice: (DiscoveredDevice) -> Unit,
    onExportCsv: () -> Unit
) {
    val cfg = uiState.scanConfig
    var maxLimitText by remember(cfg.maxAddresses) { mutableStateOf(cfg.maxAddresses.toString()) }
    var macInput by remember(cfg.macLookupQuery) { mutableStateOf(cfg.macLookupQuery) }
    val macQueryHex = remember(cfg.macLookupQuery) { CameraMacVendorLookup.normalizeHex(cfg.macLookupQuery) }
    val displayedDevices = remember(uiState.discoveredDevices, macQueryHex) {
        if (macQueryHex.isEmpty()) {
            uiState.discoveredDevices
        } else {
            uiState.discoveredDevices.filter { CameraMacVendorLookup.matchesQuery(it.macAddress, macQueryHex) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Authorized LAN Scan Settings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-detect local subnet", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = if (uiState.networkInfo.isConnected) {
                                    "${uiState.networkInfo.transportType}: ${uiState.networkInfo.localIp}/${uiState.networkInfo.prefixLength}"
                                } else {
                                    "Active Wi-Fi/Ethernet subnet not detected"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = cfg.autoDetectSubnet,
                            onCheckedChange = { checked ->
                                onUpdateConfig {
                                    it.copy(
                                        autoDetectSubnet = checked,
                                        startIp = if (checked && uiState.networkInfo.isConnected) uiState.networkInfo.suggestedStartIp else it.startIp,
                                        endIp = if (checked && uiState.networkInfo.isConnected) uiState.networkInfo.suggestedEndIp else it.endIp
                                    )
                                }
                            },
                            modifier = Modifier.testTag("cam_scan_auto_subnet_switch")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = cfg.startIp,
                            onValueChange = { v -> onUpdateConfig { it.copy(autoDetectSubnet = false, startIp = v) } },
                            label = { Text("Start IPv4") },
                            singleLine = true,
                            enabled = !uiState.isScanning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cam_scan_start_ip_input")
                        )
                        OutlinedTextField(
                            value = cfg.endIp,
                            onValueChange = { v -> onUpdateConfig { it.copy(autoDetectSubnet = false, endIp = v) } },
                            label = { Text("End IPv4") },
                            singleLine = true,
                            enabled = !uiState.isScanning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cam_scan_end_ip_input")
                        )
                    }

                    OutlinedTextField(
                        value = maxLimitText,
                        onValueChange = { v ->
                            val digits = v.filter { it.isDigit() }.take(4)
                            maxLimitText = digits
                            val parsed = digits.toIntOrNull()
                            if (parsed != null) {
                                onUpdateConfig {
                                    it.copy(maxAddresses = parsed.coerceIn(1, NetworkSafetyValidator.ABSOLUTE_MAX_SCAN_ADDRESSES))
                                }
                            }
                        },
                        label = { Text("Safe max addresses (default 1024)") },
                        singleLine = true,
                        enabled = !uiState.isScanning,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_scan_max_limit_input")
                    )

                    Text("TCP Ports to scan", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CameraScanPorts.DEFAULT_PORTS.forEach { port ->
                            val selected = port in cfg.ports
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (!uiState.isScanning) {
                                        onUpdateConfig {
                                            val next = if (selected) it.ports - port else (it.ports + port).sorted()
                                            it.copy(ports = next)
                                        }
                                    }
                                },
                                label = { Text("$port") },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("cam_scan_port_chip_$port")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        if (uiState.isScanning) {
                            Button(
                                onClick = onCancelScan,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("cam_scan_cancel_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel Scan")
                            }
                        } else {
                            Button(
                                onClick = onStartScan,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("cam_scan_start_button")
                            ) {
                                Icon(Icons.Default.Radar, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Start Scan")
                            }
                        }
                        OutlinedButton(
                            onClick = onExportCsv,
                            enabled = uiState.discoveredDevices.isNotEmpty() && !uiState.isScanning,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_scan_export_csv_button")
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Export CSV")
                            Spacer(Modifier.width(4.dp))
                            Text("CSV")
                        }
                    }

                    FilledTonalButton(
                        onClick = onStartAllIpSeriesScan,
                        enabled = !uiState.isScanning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("scan_all_ip_series_btn")
                    ) {
                        Icon(Icons.Default.Hub, contentDescription = "Scan all IP series")
                        Spacer(Modifier.width(8.dp))
                        Text("Scan All IP Series (192.168 / 10.0 / 172.16)")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Text("Find IP Camera by MAC Address", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = macInput,
                            onValueChange = { next ->
                                macInput = next
                                onUpdateConfig { it.copy(macLookupQuery = next) }
                            },
                            label = { Text("MAC (e.g. 44:19:B6 or partial)") },
                            singleLine = true,
                            trailingIcon = {
                                if (macInput.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            macInput = ""
                                            onUpdateConfig { it.copy(macLookupQuery = "") }
                                        }
                                    ) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear MAC filter")
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mac_lookup_input")
                        )
                        Button(
                            onClick = { onFindByMac(macInput) },
                            enabled = !uiState.isScanning && macInput.isNotBlank(),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("mac_lookup_btn")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Find camera by MAC")
                            Spacer(Modifier.width(4.dp))
                            Text("Find")
                        }
                    }

                    if (uiState.isScanning || uiState.totalHostsCount > 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { uiState.scanProgressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = uiState.scanStatusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = if (macQueryHex.isNotEmpty()) {
                    "MAC Matches (${displayedDevices.size} of ${uiState.discoveredDevices.size})"
                } else {
                    "Discovered Devices (${uiState.discoveredDevices.size})"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (displayedDevices.isEmpty()) {
            item {
                Text(
                    text = when {
                        uiState.isScanning -> "Scanning local & common CCTV IP series..."
                        macQueryHex.isNotEmpty() -> "No device matched MAC \"$macInput\" yet. Tap Find to scan all IP series."
                        else -> "No responding hosts yet. Tap Start Scan or Scan All IP Series on an authorized network."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(displayedDevices, key = { it.ip }) { device ->
                DiscoveredDeviceRow(device = device, onClick = { onSelectDevice(device) })
            }
        }
    }
}

@Composable
internal fun OnvifDiscoveryView(
    uiState: CameraScannerUiState,
    onStartDiscovery: () -> Unit,
    onCancelScan: () -> Unit,
    onSelectDevice: (DiscoveredDevice) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ONVIF WS-Discovery",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Sends a UDP multicast Probe to 239.255.255.250:3702 and parses replies safely with DTD/XXE disabled. XAddr URLs are validated to match the responding local host.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (uiState.isScanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = onCancelScan,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_onvif_cancel_button")
                        ) {
                            Text("Cancel Probe")
                        }
                    } else {
                        Button(
                            onClick = onStartDiscovery,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_onvif_start_button")
                        ) {
                            Icon(Icons.Default.WifiTethering, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Discover ONVIF Cameras / NVRs")
                        }
                    }
                    Text(
                        text = uiState.scanStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (uiState.onvifDevices.isEmpty()) {
            item {
                Text(
                    text = "No ONVIF replies recorded in this session.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(uiState.onvifDevices, key = { it.ip }) { device ->
                DiscoveredDeviceRow(device = device, onClick = { onSelectDevice(device) })
            }
        }
    }
}

@Composable
internal fun DiscoveredDeviceRow(
    device: DiscoveredDevice,
    onClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("cam_device_card_${device.ip}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = device.label.ifBlank { device.ip },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                AssistChip(
                    onClick = onClick,
                    label = {
                        Text(
                            if (device.vendorConfirmed) "Confirmed" else "Tentative",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
            }
            Text(
                text = "IP: ${device.ip} • ${device.deviceType.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${device.manufacturer}${if (device.model.isNotBlank()) " ${device.model}" else ""} (${device.evidenceSource})",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "MAC: ${device.macAddress}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (device.openPorts.isNotEmpty()) {
                Text(
                    text = "Open ports: ${device.openPorts.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeviceDetailsView(
    device: DiscoveredDevice,
    savedEntity: SavedCameraEntity?,
    isProbing: Boolean,
    onProbeOnvif: (String, String, String) -> Unit,
    onProbeVendor: (String, Int, String, String) -> Unit,
    onSave: (String, String, String, Boolean, String, String) -> Unit,
    onOpenRtsp: () -> Unit,
    onOpenNvr: () -> Unit,
    onLoadSavedCreds: () -> CredentialVault.StoredCredential?,
    onClearSavedCreds: () -> Unit
) {
    var label by remember(device.ip, savedEntity?.label) {
        mutableStateOf(savedEntity?.label ?: device.label)
    }
    var notes by remember(device.ip, savedEntity?.notes) {
        mutableStateOf(savedEntity?.notes ?: device.notes)
    }
    var rtspTemplate by remember(device.ip, savedEntity?.rtspTemplateUrl) {
        mutableStateOf(savedEntity?.rtspTemplateUrl ?: "rtsp://${device.ip}:554/stream1")
    }
    var xAddr by remember(device.ip, device.onvifXAddr) {
        mutableStateOf(device.onvifXAddr.ifBlank { "http://${device.ip}/onvif/device_service" })
    }
    var selectedAdapterKey by remember(device.ip, device.adapterKey) {
        mutableStateOf(
            VendorAdapterRegistry.byKey(device.adapterKey)?.adapterKey ?: "HIKVISION"
        )
    }
    var probePortText by remember(device.ip) {
        val defaultPort = when {
            80 in device.openPorts -> 80
            8080 in device.openPorts -> 8080
            443 in device.openPorts -> 443
            else -> 80
        }
        mutableStateOf(defaultPort.toString())
    }
    var username by remember(device.ip) { mutableStateOf("") }
    var password by remember(device.ip) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var saveCredsEncrypted by remember { mutableStateOf(false) }
    var adapterMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(device.ip) {
        val stored = onLoadSavedCreds()
        if (stored != null && username.isBlank()) {
            username = stored.username
            password = stored.password
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = device.ip,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    DetailLine("Device Type", device.deviceType.label)
                    DetailLine(
                        "Manufacturer",
                        "${device.manufacturer} (${if (device.vendorConfirmed) "Confirmed" else "Tentative"})"
                    )
                    DetailLine("Model", device.model.ifBlank { "Not reported" })
                    DetailLine("Firmware", device.firmware.ifBlank { "Not reported" })
                    DetailLine("Open Ports", device.openPorts.joinToString(", ").ifBlank { "None recorded" })
                    DetailLine("ONVIF URL", device.onvifXAddr.ifBlank { "Not discovered" })
                    DetailLine("RTSP Port 554", if (device.rtspAvailable) "Open" else "Not detected")
                    DetailLine("MAC Address", device.macAddress.ifBlank { "Not available" })
                    if (device.httpServerBanner.isNotBlank()) {
                        DetailLine("HTTP Banner", device.httpServerBanner)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(
                            onClick = onOpenRtsp,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_details_open_rtsp_button")
                        ) {
                            Icon(Icons.Default.LiveTv, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("RTSP View")
                        }
                        FilledTonalButton(
                            onClick = onOpenNvr,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_details_open_nvr_button")
                        ) {
                            Icon(Icons.Default.GridView, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("NVR Channels")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Authorized Device Query (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Enter credentials only for cameras/NVRs you are authorized to manage. Credentials are never logged or exported.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_details_username_input")
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_details_password_input")
                    )
                    OutlinedTextField(
                        value = xAddr,
                        onValueChange = { xAddr = it },
                        label = { Text("ONVIF XAddr") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onProbeOnvif(xAddr, username, password) },
                        enabled = !isProbing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cam_details_probe_onvif_button")
                    ) {
                        Text(if (isProbing) "Querying..." else "Query ONVIF GetDeviceInformation")
                    }

                    HorizontalDivider()

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ExposedDropdownMenuBox(
                            expanded = adapterMenuExpanded,
                            onExpandedChange = { adapterMenuExpanded = !adapterMenuExpanded },
                            modifier = Modifier.weight(1.4f)
                        ) {
                            OutlinedTextField(
                                value = VendorAdapterRegistry.byKey(selectedAdapterKey)?.displayName ?: selectedAdapterKey,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Vendor Adapter") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(adapterMenuExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = adapterMenuExpanded,
                                onDismissRequest = { adapterMenuExpanded = false }
                            ) {
                                VendorAdapterRegistry.ALL.forEach { adapter ->
                                    DropdownMenuItem(
                                        text = { Text(adapter.displayName) },
                                        onClick = {
                                            selectedAdapterKey = adapter.adapterKey
                                            adapterMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = probePortText,
                            onValueChange = { probePortText = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    VendorAdapterRegistry.byKey(selectedAdapterKey)?.let { adapter ->
                        Text(
                            text = adapter.compatibilityNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onProbeVendor(selectedAdapterKey, probePortText.toIntOrNull() ?: 80, username, password)
                        },
                        enabled = !isProbing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cam_details_probe_vendor_button")
                    ) {
                        Text("Query Manufacturer API")
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Save to Room Database",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Device label (e.g. Gate Dome Cam 1)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_details_label_input")
                    )
                    OutlinedTextField(
                        value = rtspTemplate,
                        onValueChange = { rtspTemplate = it },
                        label = { Text("RTSP URL template (without password)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = saveCredsEncrypted,
                            onCheckedChange = { saveCredsEncrypted = it },
                            modifier = Modifier.testTag("cam_details_store_creds_checkbox")
                        )
                        Text(
                            text = "Encrypt entered credentials in Android Keystore (never in Room/CSV)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onSave(label, notes, rtspTemplate, saveCredsEncrypted, username, password)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_details_save_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save Device")
                        }
                        if (savedEntity?.hasStoredCredential == true) {
                            OutlinedButton(
                                onClick = onClearSavedCreds,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Clear Keys")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.6f)
        )
    }
}
