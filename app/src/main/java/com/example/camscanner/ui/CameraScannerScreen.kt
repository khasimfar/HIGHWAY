package com.example.camscanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.camscanner.data.CameraScannerSubScreen

@Composable
fun CameraScannerScreen(
    viewModel: CameraScannerViewModel,
    onExitModule: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedCameras by viewModel.savedCameras.collectAsStateWithLifecycle()
    val scanHistory by viewModel.scanHistory.collectAsStateWithLifecycle()
    val rtspState by viewModel.rtspState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        onFeedback(msg)
        viewModel.clearFeedback()
    }

    BackHandler(enabled = uiState.activeSubScreen != CameraScannerSubScreen.HOME) {
        when (uiState.activeSubScreen) {
            CameraScannerSubScreen.DEVICE_DETAILS -> viewModel.navigateTo(CameraScannerSubScreen.NETWORK_SCAN)
            CameraScannerSubScreen.RTSP_LIVE_VIEW,
            CameraScannerSubScreen.NVR_CHANNELS -> {
                if (uiState.selectedDevice != null) {
                    viewModel.navigateTo(CameraScannerSubScreen.DEVICE_DETAILS)
                } else {
                    viewModel.navigateTo(CameraScannerSubScreen.HOME)
                }
            }
            else -> viewModel.navigateTo(CameraScannerSubScreen.HOME)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (uiState.activeSubScreen != CameraScannerSubScreen.HOME) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.navigateTo(CameraScannerSubScreen.HOME) },
                        modifier = Modifier.testTag("cam_scanner_sub_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Camera Scanner dashboard"
                        )
                    }
                    Text(
                        text = uiState.activeSubScreen.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.isScanning) {
                        TextButton(
                            onClick = viewModel::cancelScan,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cam_scanner_header_cancel_button")
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (uiState.activeSubScreen) {
                CameraScannerSubScreen.HOME -> ScannerDashboardView(
                    uiState = uiState,
                    savedCount = savedCameras.size,
                    reportsCount = scanHistory.size,
                    onRefreshNetwork = viewModel::refreshNetwork,
                    onNavigate = viewModel::navigateTo,
                    onOpenRtsp = { viewModel.openRtspForDevice(uiState.selectedDevice) }
                )
                CameraScannerSubScreen.NETWORK_SCAN -> NetworkScanView(
                    uiState = uiState,
                    onUpdateConfig = viewModel::updateScanConfig,
                    onStartScan = viewModel::startSubnetScan,
                    onStartAllIpSeriesScan = { viewModel.startAllIpSeriesScan() },
                    onFindByMac = viewModel::findCameraByMac,
                    onCancelScan = viewModel::cancelScan,
                    onSelectDevice = viewModel::openDeviceDetails,
                    onExportCsv = { viewModel.exportCurrentScanCsv(context) }
                )
                CameraScannerSubScreen.ONVIF_DISCOVERY -> OnvifDiscoveryView(
                    uiState = uiState,
                    onStartDiscovery = viewModel::startOnvifDiscovery,
                    onCancelScan = viewModel::cancelScan,
                    onSelectDevice = viewModel::openDeviceDetails
                )
                CameraScannerSubScreen.DEVICE_DETAILS -> {
                    val device = uiState.selectedDevice
                    if (device != null) {
                        val saved = savedCameras.firstOrNull { it.ip == device.ip }
                        DeviceDetailsView(
                            device = device,
                            savedEntity = saved,
                            isProbing = uiState.isProbingDevice,
                            onProbeOnvif = { xAddr, user, pass ->
                                viewModel.probeOnvifDeviceInfo(device, xAddr, user, pass)
                            },
                            onProbeVendor = { key, port, user, pass ->
                                viewModel.probeVendorAdapter(device, key, port, user, pass)
                            },
                            onSave = { label, notes, rtspUrl, storeCreds, user, pass ->
                                viewModel.saveDevice(device, label, notes, rtspUrl, storeCreds, user, pass)
                            },
                            onOpenRtsp = { viewModel.openRtspForDevice(device) },
                            onOpenNvr = { viewModel.openNvrForDevice(device) },
                            onLoadSavedCreds = { viewModel.credentialVault.loadCredential(device.ip) },
                            onClearSavedCreds = { viewModel.clearStoredCredential(device.ip) }
                        )
                    } else {
                        EmptyScannerState(
                            message = "Select a discovered or saved device first.",
                            actionLabel = "Go to Network Scan",
                            onAction = { viewModel.navigateTo(CameraScannerSubScreen.NETWORK_SCAN) }
                        )
                    }
                }
                CameraScannerSubScreen.RTSP_LIVE_VIEW -> RtspLiveView(
                    player = viewModel.rtspController.player,
                    rtspState = rtspState,
                    selectedDevice = uiState.selectedDevice,
                    initialUrl = uiState.rtspDraftUrl,
                    onLoadSavedCreds = { ip -> viewModel.credentialVault.loadCredential(ip) },
                    onPlay = { url, user, pass, expectedHost, saveEncrypted ->
                        viewModel.playRtsp(url, user, pass, expectedHost, saveEncrypted)
                    },
                    onPause = viewModel.rtspController::pause,
                    onResume = viewModel.rtspController::resume,
                    onStop = viewModel.rtspController::stop
                )
                CameraScannerSubScreen.NVR_CHANNELS -> NvrChannelsView(
                    device = uiState.selectedDevice,
                    isEnumerating = uiState.isEnumeratingNvr,
                    nvrResult = uiState.nvrResult,
                    onLoadSavedCreds = { ip -> viewModel.credentialVault.loadCredential(ip) },
                    onEnumerate = { dev, adapterKey, port, user, pass ->
                        viewModel.enumerateNvrChannels(dev, adapterKey, port, user, pass)
                    },
                    onOpenChannelRtsp = { streamUri ->
                        viewModel.openRtspForDevice(uiState.selectedDevice, streamUri)
                    },
                    onGoToSaved = { viewModel.navigateTo(CameraScannerSubScreen.SAVED_DEVICES) }
                )
                CameraScannerSubScreen.SAVED_DEVICES -> SavedDevicesView(
                    savedCameras = savedCameras,
                    onOpenDevice = { viewModel.openDeviceDetails(it.toDiscoveredDevice()) },
                    onOpenRtsp = { viewModel.openRtspForDevice(it.toDiscoveredDevice(), it.rtspTemplateUrl) },
                    onDeleteDevice = { viewModel.deleteSavedDevice(it.ip) },
                    onExportCsv = { viewModel.exportSavedDevicesCsv(context) }
                )
                CameraScannerSubScreen.SCAN_REPORTS -> ScanReportsView(
                    history = scanHistory,
                    currentDeviceCount = uiState.discoveredDevices.size,
                    onExportCurrent = { viewModel.exportCurrentScanCsv(context) },
                    onExportHistory = { viewModel.exportHistoryEntryCsv(context, it) },
                    onDeleteHistory = { viewModel.deleteHistoryEntry(it.id) }
                )
            }
        }
    }
}

@Composable
private fun ScannerDashboardView(
    uiState: CameraScannerUiState,
    savedCount: Int,
    reportsCount: Int,
    onRefreshNetwork: () -> Unit,
    onNavigate: (CameraScannerSubScreen) -> Unit,
    onOpenRtsp: () -> Unit
) {
    val net = uiState.networkInfo
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "HIGHWAY EYE NETWORK",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "IP Camera & NVR Scanner",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        IconButton(
                            onClick = onRefreshNetwork,
                            modifier = Modifier.testTag("cam_scanner_refresh_network_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh network status",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Network",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                            Text(
                                text = net.transportType,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Local IPv4 / Subnet",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                            Text(
                                text = if (net.localIp.isNotBlank()) "${net.localIp}/${net.prefixLength}" else "Not detected",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Text(
                        text = "Status: ${uiState.scanStatusText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = "Authorized scan notice",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Authorized LAN use only. No default passwords or credential guessing are ever attempted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ScannerTileCard(
                    title = "Network Scan",
                    subtitle = "Subnet & IP range TCP ports",
                    icon = Icons.Default.Radar,
                    testTag = "cam_tile_network_scan",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CameraScannerSubScreen.NETWORK_SCAN) }
                )
                ScannerTileCard(
                    title = "ONVIF Discovery",
                    subtitle = "WS-Discovery multicast probe",
                    icon = Icons.Default.WifiTethering,
                    testTag = "cam_tile_onvif_discovery",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CameraScannerSubScreen.ONVIF_DISCOVERY) }
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ScannerTileCard(
                    title = "Saved Devices",
                    subtitle = "$savedCount saved camera(s) / NVR",
                    icon = Icons.Default.BookmarkAdded,
                    testTag = "cam_tile_saved_devices",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CameraScannerSubScreen.SAVED_DEVICES) }
                )
                ScannerTileCard(
                    title = "RTSP Live View",
                    subtitle = "Media3 ExoPlayer stream",
                    icon = Icons.Default.LiveTv,
                    testTag = "cam_tile_rtsp_live",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenRtsp
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ScannerTileCard(
                    title = "NVR Channels",
                    subtitle = "Authenticated API enum",
                    icon = Icons.Default.GridView,
                    testTag = "cam_tile_nvr_channels",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CameraScannerSubScreen.NVR_CHANNELS) }
                )
                ScannerTileCard(
                    title = "Scan Reports",
                    subtitle = "$reportsCount saved report(s) / CSV",
                    icon = Icons.Default.Assessment,
                    testTag = "cam_tile_scan_reports",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CameraScannerSubScreen.SCAN_REPORTS) }
                )
            }
        }
    }
}

@Composable
private fun ScannerTileCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 112.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun EmptyScannerState(
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.VideocamOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
