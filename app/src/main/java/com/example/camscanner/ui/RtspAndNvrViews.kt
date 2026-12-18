package com.example.camscanner.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.NvrEnumerationResult
import com.example.camscanner.data.RtspSuggestions
import com.example.camscanner.data.SavedCameraEntity
import com.example.camscanner.data.ScanHistoryEntity
import com.example.camscanner.rtsp.RtspPlaybackState
import com.example.camscanner.security.CredentialVault
import com.example.camscanner.vendor.VendorAdapterRegistry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
internal fun RtspLiveView(
    player: ExoPlayer,
    rtspState: RtspPlaybackState,
    selectedDevice: DiscoveredDevice?,
    initialUrl: String,
    onLoadSavedCreds: (String) -> CredentialVault.StoredCredential?,
    onPlay: (String, String, String, String?, Boolean) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    var rtspUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var username by remember(selectedDevice?.ip) { mutableStateOf("") }
    var password by remember(selectedDevice?.ip) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var rememberEncrypted by remember { mutableStateOf(false) }

    LaunchedEffect(selectedDevice?.ip) {
        val ip = selectedDevice?.ip ?: return@LaunchedEffect
        val saved = onLoadSavedCreds(ip)
        if (saved != null && username.isBlank()) {
            username = saved.username
            password = saved.password
        }
    }

    val suggestions = remember(selectedDevice?.ip, selectedDevice?.adapterKey) {
        RtspSuggestions.suggestionsFor(
            ip = selectedDevice?.ip.orEmpty(),
            adapterKey = selectedDevice?.adapterKey.orEmpty()
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .testTag("cam_rtsp_player_container")
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                this.player = player
                            }
                        },
                        update = { view ->
                            if (view.player !== player) {
                                view.player = player
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (rtspState is RtspPlaybackState.Connecting) {
                        CircularProgressIndicator()
                    }
                    if (rtspState is RtspPlaybackState.Idle) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "Enter RTSP URL and authorized credentials, then tap Play",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            val stateLabel = when (rtspState) {
                is RtspPlaybackState.Idle -> "Idle"
                is RtspPlaybackState.Connecting -> "Connecting to stream..."
                is RtspPlaybackState.Playing -> "Playing live RTSP stream"
                is RtspPlaybackState.Paused -> "Paused"
                is RtspPlaybackState.Error -> "Error: ${rtspState.message}"
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (rtspState is RtspPlaybackState.Error) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (rtspState is RtspPlaybackState.Error) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (rtspState is RtspPlaybackState.Paused) {
                            onResume()
                        } else {
                            onPlay(rtspUrl, username, password, selectedDevice?.ip, rememberEncrypted)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cam_rtsp_play_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play RTSP stream")
                    Spacer(Modifier.width(4.dp))
                    Text("Play")
                }
                FilledTonalButton(
                    onClick = onPause,
                    enabled = rtspState is RtspPlaybackState.Playing || rtspState is RtspPlaybackState.Connecting,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cam_rtsp_pause_button")
                ) {
                    Icon(Icons.Default.Pause, contentDescription = "Pause RTSP stream")
                    Spacer(Modifier.width(4.dp))
                    Text("Pause")
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cam_rtsp_stop_button")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop RTSP stream")
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = rtspUrl,
                        onValueChange = { rtspUrl = it },
                        label = { Text("RTSP URL (without password)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_rtsp_url_input")
                    )
                    Text(
                        text = "Editable stream path suggestions:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.forEach { (label, url) ->
                            SuggestionChip(
                                onClick = { rtspUrl = url },
                                label = { Text(label) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_rtsp_user_input")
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
                            .testTag("cam_rtsp_pass_input")
                    )
                    if (selectedDevice != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = rememberEncrypted,
                                onCheckedChange = { rememberEncrypted = it }
                            )
                            Text(
                                text = "Save credentials encrypted in Android Keystore for ${selectedDevice.ip}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Text(
                        text = "Playback depends on camera/NVR model, H.264/H.265 codec support, LAN reachability, and valid authentication. Credentials are blocked from being sent to mismatched hosts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NvrChannelsView(
    device: DiscoveredDevice?,
    isEnumerating: Boolean,
    nvrResult: NvrEnumerationResult?,
    onLoadSavedCreds: (String) -> CredentialVault.StoredCredential?,
    onEnumerate: (DiscoveredDevice, String, Int, String, String) -> Unit,
    onOpenChannelRtsp: (String) -> Unit,
    onGoToSaved: () -> Unit
) {
    if (device == null) {
        EmptyScannerState(
            message = "Select an NVR from Network Scan, ONVIF Discovery, or Saved Devices to query channels.",
            actionLabel = "Open Saved Devices",
            onAction = onGoToSaved
        )
        return
    }

    var adapterKey by remember(device.ip, device.adapterKey) {
        mutableStateOf(VendorAdapterRegistry.byKey(device.adapterKey)?.adapterKey ?: "HIKVISION")
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var portText by remember(device.ip) {
        mutableStateOf((if (80 in device.openPorts) 80 else if (443 in device.openPorts) 443 else 80).toString())
    }
    var username by remember(device.ip) { mutableStateOf("") }
    var password by remember(device.ip) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    LaunchedEffect(device.ip) {
        val saved = onLoadSavedCreds(device.ip)
        if (saved != null && username.isBlank()) {
            username = saved.username
            password = saved.password
        }
    }

    val selectedAdapter = VendorAdapterRegistry.byKey(adapterKey)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "NVR: ${device.label.ifBlank { device.ip }}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ExposedDropdownMenuBox(
                            expanded = menuExpanded,
                            onExpandedChange = { menuExpanded = !menuExpanded },
                            modifier = Modifier.weight(1.4f)
                        ) {
                            OutlinedTextField(
                                value = selectedAdapter?.displayName ?: adapterKey,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("NVR Adapter") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menuExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                VendorAdapterRegistry.ALL.forEach { adapter ->
                                    DropdownMenuItem(
                                        text = { Text(adapter.displayName) },
                                        onClick = {
                                            adapterKey = adapter.adapterKey
                                            menuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    if (selectedAdapter != null) {
                        Text(
                            text = "${selectedAdapter.apiProtocolLabel}: ${selectedAdapter.compatibilityNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Authorized NVR Username") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cam_nvr_user_input")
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
                            .testTag("cam_nvr_pass_input")
                    )
                    Button(
                        onClick = {
                            onEnumerate(device, adapterKey, portText.toIntOrNull() ?: 80, username, password)
                        },
                        enabled = !isEnumerating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cam_nvr_enumerate_button")
                    ) {
                        if (isEnumerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (isEnumerating) "Querying NVR..." else "Enumerate Channels")
                    }
                }
            }
        }

        if (nvrResult != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (nvrResult.supported) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${nvrResult.adapterName} — ${if (nvrResult.supported) "Supported" else "Not Supported / Failed"}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(text = nvrResult.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            items(nvrResult.channels, key = { it.channelNumber }) { ch ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Ch ${ch.channelNumber}: ${ch.name}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Status: ${when (ch.online) { true -> "Online"; false -> "Offline"; null -> "Not reported by API" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (ch.streamUri.isNotBlank()) {
                                Text(
                                    text = ch.streamUri,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (ch.streamUri.isNotBlank()) {
                            IconButton(
                                onClick = { onOpenChannelRtsp(ch.streamUri) },
                                modifier = Modifier.testTag("cam_nvr_play_ch_${ch.channelNumber}")
                            ) {
                                Icon(Icons.Default.PlayCircle, contentDescription = "Open channel ${ch.channelNumber} RTSP stream")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedDevicesView(
    savedCameras: List<SavedCameraEntity>,
    onOpenDevice: (SavedCameraEntity) -> Unit,
    onOpenRtsp: (SavedCameraEntity) -> Unit,
    onDeleteDevice: (SavedCameraEntity) -> Unit,
    onExportCsv: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Saved Cameras & NVRs (${savedCameras.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            OutlinedButton(
                onClick = onExportCsv,
                enabled = savedCameras.isNotEmpty(),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cam_saved_export_csv_button")
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = "Export saved devices CSV")
                Spacer(Modifier.width(4.dp))
                Text("CSV")
            }
        }

        if (savedCameras.isEmpty()) {
            EmptyScannerState(message = "No saved devices yet. Open a discovered camera or NVR and tap Save Device.")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(savedCameras, key = { it.ip }) { cam ->
                    ElevatedCard(
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDevice(cam) }
                            .testTag("cam_saved_item_${cam.ip}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cam.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "${cam.ip} • ${cam.manufacturer}${if (cam.model.isNotBlank()) " ${cam.model}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onOpenRtsp(cam) }) {
                                    Icon(Icons.Default.LiveTv, contentDescription = "Play RTSP for ${cam.label}")
                                }
                                IconButton(onClick = { onDeleteDevice(cam) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete ${cam.label}")
                                }
                            }
                            if (cam.hasStoredCredential) {
                                Text(
                                    text = "Encrypted Keystore credentials stored",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScanReportsView(
    history: List<ScanHistoryEntity>,
    currentDeviceCount: Int,
    onExportCurrent: () -> Unit,
    onExportHistory: (ScanHistoryEntity) -> Unit,
    onDeleteHistory: (ScanHistoryEntity) -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Export Scan Results (CSV)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Exports timestamp, IP, device type, manufacturer/model, open ports, and notes. Passwords and tokens are strictly excluded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onExportCurrent,
                        enabled = currentDeviceCount > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cam_reports_export_current_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Export Current Scan ($currentDeviceCount devices)")
                    }
                }
            }
        }

        item {
            Text(
                text = "Scan History (${history.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (history.isEmpty()) {
            item {
                Text(
                    text = "No saved scan reports yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(history, key = { it.id }) { entry ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${entry.scanType} • ${entry.deviceCount} device(s)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${fmt.format(Date(entry.timestampMs))} • ${entry.networkType}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = entry.targetRange,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { onExportHistory(entry) },
                            modifier = Modifier.testTag("cam_report_export_${entry.id}")
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Export scan report CSV")
                        }
                        IconButton(onClick = { onDeleteHistory(entry) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete scan report")
                        }
                    }
                }
            }
        }
    }
}
