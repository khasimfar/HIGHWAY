package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.MapTileProviderConfig
import com.example.location.LiveDutyTelemetryUi
import com.example.maps.EffectiveMapMode
import com.example.maps.MapBoundingBoxSpec
import com.example.maps.OfflineMapPackInfo
import com.example.maps.OfflineMapRepository
import com.example.maps.OfflinePackStatus
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OfflineMapsScreen(
    isAdmin: Boolean,
    mapConfig: MapTileProviderConfig,
    offlineMapRepo: OfflineMapRepository,
    liveTelemetry: LiveDutyTelemetryUi = LiveDutyTelemetryUi(),
    onSaveMapConfig: (MapTileProviderConfig) -> Unit = {},
    onFeedback: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val packs by offlineMapRepo.packs.collectAsStateWithLifecycle()
    val isOnline by offlineMapRepo.isOnline.collectAsStateWithLifecycle()
    val effectiveMode by offlineMapRepo.effectiveMapMode.collectAsStateWithLifecycle()
    val totalBytes by offlineMapRepo.totalStorageBytes.collectAsStateWithLifecycle()
    val localStyleOverride by offlineMapRepo.localStyleOverride.collectAsStateWithLifecycle()
    val manualOverride by offlineMapRepo.connectivityObserver.manualOfflineOverride.collectAsStateWithLifecycle()

    val effectiveRemoteUrl = remember(localStyleOverride, mapConfig.styleUrl) {
        localStyleOverride?.takeIf { it.isNotBlank() }
            ?: mapConfig.styleUrl.ifBlank { MapTileProviderConfig.DEFAULT_OSM_STYLE_URL }
    }

    var providerUrlInput by remember(effectiveRemoteUrl) { mutableStateOf(effectiveRemoteUrl) }
    var selectedRegionMode by remember { mutableStateOf("PRESET") } // PRESET, GPS_CORRIDOR, CUSTOM
    var selectedPresetIdx by remember { mutableStateOf(0) }
    var regionNameInput by remember {
        mutableStateOf(OfflineMapRepository.PRESET_REGIONS.first().name)
    }
    var minZoom by remember { mutableStateOf(10) }
    var maxZoom by remember { mutableStateOf(14) }

    val initialBounds = OfflineMapRepository.PRESET_REGIONS.first().bounds
    var westInput by remember { mutableStateOf(initialBounds.west.toString()) }
    var southInput by remember { mutableStateOf(initialBounds.south.toString()) }
    var eastInput by remember { mutableStateOf(initialBounds.east.toString()) }
    var northInput by remember { mutableStateOf(initialBounds.north.toString()) }
    var actionBusy by remember { mutableStateOf(false) }

    val selectedBounds = remember(selectedRegionMode, selectedPresetIdx, westInput, southInput, eastInput, northInput, liveTelemetry) {
        when (selectedRegionMode) {
            "GPS_CORRIDOR" -> {
                val lat = liveTelemetry.liveLatitude.takeIf { it != 0.0 } ?: 28.6139
                val lng = liveTelemetry.liveLongitude.takeIf { it != 0.0 } ?: 77.2090
                OfflineMapRepository.buildCorridorAroundPoint(lat, lng, radiusKm = 6.0)
            }
            "CUSTOM" -> {
                val w = westInput.toDoubleOrNull() ?: initialBounds.west
                val s = southInput.toDoubleOrNull() ?: initialBounds.south
                val e = eastInput.toDoubleOrNull() ?: initialBounds.east
                val n = northInput.toDoubleOrNull() ?: initialBounds.north
                MapBoundingBoxSpec(
                    west = minOf(w, e).coerceIn(-179.9, 179.9),
                    south = minOf(s, n).coerceIn(-84.0, 84.0),
                    east = maxOf(w, e).coerceIn(-179.9, 179.9),
                    north = maxOf(s, n).coerceIn(-84.0, 84.0)
                )
            }
            else -> {
                val preset = OfflineMapRepository.PRESET_REGIONS.getOrElse(selectedPresetIdx) {
                    OfflineMapRepository.PRESET_REGIONS.first()
                }
                preset.bounds
            }
        }
    }

    val estTiles = remember(selectedBounds, minZoom, maxZoom) {
        OfflineMapRepository.estimateTileCount(selectedBounds, minZoom, maxZoom)
    }
    val estBytes = remember(estTiles) {
        estTiles * OfflineMapRepository.ESTIMATED_BYTES_PER_VECTOR_TILE
    }
    val urlValidation = remember(providerUrlInput) {
        OfflineMapRepository.validateTileProviderUrl(providerUrlInput)
    }
    val tileLimitOk = estTiles <= mapConfig.maxOfflineTiles.coerceAtLeast(OfflineMapRepository.DEFAULT_MAX_OFFLINE_TILES)
    val timeFormatter = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("offline_maps_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Online/Offline Status & Storage Header
        item {
            val statusColor = when (effectiveMode) {
                EffectiveMapMode.ONLINE -> IndianGreenContainer
                EffectiveMapMode.OFFLINE_PACK_READY -> SaffronContainer
                EffectiveMapMode.OFFLINE_NO_PACK -> StatusRedContainer
            }
            val statusTextColor = when (effectiveMode) {
                EffectiveMapMode.ONLINE -> OnIndianGreenContainer
                EffectiveMapMode.OFFLINE_PACK_READY -> OnSaffronContainer
                EffectiveMapMode.OFFLINE_NO_PACK -> StatusRed
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = statusColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_map_status_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = statusTextColor
                            )
                            Column {
                                Text(
                                    text = effectiveMode.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = statusTextColor,
                                    modifier = Modifier.testTag("offline_effective_mode_label")
                                )
                                Text(
                                    text = "${packs.size} saved area(s) • Storage used: ${OfflineMapRepository.formatStorageSize(totalBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = statusTextColor.copy(alpha = 0.85f)
                                )
                            }
                        }
                        StatusBadge(
                            text = if (isOnline) "ONLINE" else "OFFLINE"
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (manualOverride == true) "Manual Offline Map Mode (Active)" else "Automatic Network Switching",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = statusTextColor
                            )
                            Text(
                                text = "Switches seamlessly to local OSM packs when signal drops on highways.",
                                style = MaterialTheme.typography.bodySmall,
                                color = statusTextColor.copy(alpha = 0.8f)
                            )
                        }
                        Switch(
                            checked = manualOverride == true,
                            onCheckedChange = { forceOffline ->
                                offlineMapRepo.connectivityObserver.setManualOfflineOverride(
                                    if (forceOffline) true else null
                                )
                                onFeedback(
                                    if (forceOffline) "Switched map to Offline Mode (using downloaded area packs)"
                                    else "Restored automatic online/offline map switching"
                                )
                            },
                            modifier = Modifier.testTag("manual_offline_switch")
                        )
                    }
                }
            }
        }

        // 2. Configurable OSM Vector Tile Provider
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Configurable OSM Vector Provider",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Uses OpenStreetMap vector styles via MapLibre. Public tile.openstreetmap.org bulk downloading is disabled automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(
                            "Liberty" to MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
                            "Bright" to MapTileProviderConfig.BRIGHT_OSM_STYLE_URL,
                            "Positron" to MapTileProviderConfig.POSITRON_OSM_STYLE_URL
                        ).forEach { (label, url) ->
                            FilterChip(
                                selected = providerUrlInput == url,
                                onClick = { providerUrlInput = url },
                                label = { Text(label) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = providerUrlInput,
                        onValueChange = { providerUrlInput = it },
                        label = { Text("Vector Style JSON URL") },
                        singleLine = true,
                        isError = urlValidation.isFailure,
                        supportingText = {
                            if (urlValidation.isFailure) {
                                Text(
                                    urlValidation.exceptionOrNull()?.message ?: "Invalid provider URL",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tile_provider_url_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                urlValidation.onSuccess { clean ->
                                    offlineMapRepo.setLocalStyleUrlOverride(clean)
                                    onFeedback("Applied OSM style URL on this device.")
                                }.onFailure { err ->
                                    onFeedback(err.message ?: "Invalid tile URL")
                                }
                            },
                            enabled = urlValidation.isSuccess,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("apply_local_provider_button")
                        ) {
                            Text("Use on Device")
                        }
                        if (isAdmin) {
                            Button(
                                onClick = {
                                    urlValidation.onSuccess { clean ->
                                        onSaveMapConfig(
                                            mapConfig.copy(
                                                styleUrl = clean,
                                                providerName = "Custom OSM Vector",
                                                attributionText = "© OpenStreetMap contributors"
                                            )
                                        )
                                        offlineMapRepo.setLocalStyleUrlOverride(null)
                                    }.onFailure { err ->
                                        onFeedback(err.message ?: "Invalid tile URL")
                                    }
                                },
                                enabled = urlValidation.isSuccess,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("save_org_provider_button")
                            ) {
                                Text("Save for Team")
                            }
                        }
                    }
                }
            }
        }

        // 3. Select Area & Download Offline Pack
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Download Geographic Area",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(
                            "PRESET" to "Hub Presets",
                            "GPS_CORRIDOR" to "My GPS 6 km",
                            "CUSTOM" to "Custom Box"
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = selectedRegionMode == key,
                                onClick = {
                                    selectedRegionMode = key
                                    if (key == "GPS_CORRIDOR") {
                                        regionNameInput = "My Field GPS Corridor"
                                    } else if (key == "CUSTOM") {
                                        regionNameInput = "Custom Highway Zone"
                                    } else {
                                        val p = OfflineMapRepository.PRESET_REGIONS.getOrElse(selectedPresetIdx) {
                                            OfflineMapRepository.PRESET_REGIONS.first()
                                        }
                                        regionNameInput = p.name
                                        minZoom = p.defaultMinZoom
                                        maxZoom = p.defaultMaxZoom
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("region_mode_${key.lowercase()}")
                            )
                        }
                    }

                    if (selectedRegionMode == "PRESET") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OfflineMapRepository.PRESET_REGIONS.forEachIndexed { idx, preset ->
                                val selected = selectedPresetIdx == idx
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) NavyContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPresetIdx = idx
                                            regionNameInput = preset.name
                                            minZoom = preset.defaultMinZoom
                                            maxZoom = preset.defaultMaxZoom
                                        }
                                        .testTag("preset_region_${preset.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selected,
                                            onClick = null
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = preset.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = preset.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (selectedRegionMode == "CUSTOM") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = southInput,
                                onValueChange = { southInput = it },
                                label = { Text("South Lat") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = northInput,
                                onValueChange = { northInput = it },
                                label = { Text("North Lat") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = westInput,
                                onValueChange = { westInput = it },
                                label = { Text("West Lng") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = eastInput,
                                onValueChange = { eastInput = it },
                                label = { Text("East Lng") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        val lat = liveTelemetry.liveLatitude.takeIf { it != 0.0 } ?: 28.6139
                        val lng = liveTelemetry.liveLongitude.takeIf { it != 0.0 } ?: 77.2090
                        Text(
                            text = "Corridor centered at ${"%.4f".format(Locale.US, lat)}, ${"%.4f".format(Locale.US, lng)} (±6 km box)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    OutlinedTextField(
                        value = regionNameInput,
                        onValueChange = { regionNameInput = it },
                        label = { Text("Offline Area Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_region_name_input")
                    )

                    // Zoom Steppers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Min Zoom: $minZoom", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { if (minZoom > OfflineMapRepository.MIN_ALLOWED_ZOOM) minZoom-- },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("-") }
                                OutlinedButton(
                                    onClick = { if (minZoom < maxZoom) minZoom++ },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("+") }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Max Zoom: $maxZoom", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { if (maxZoom > minZoom) maxZoom-- },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("-") }
                                OutlinedButton(
                                    onClick = { if (maxZoom < OfflineMapRepository.MAX_ALLOWED_ZOOM) maxZoom++ },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("+") }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (tileLimitOk) IndianGreenContainer else StatusRedContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Estimate: ~$estTiles tiles • ~${OfflineMapRepository.formatStorageSize(estBytes)}" +
                                if (!tileLimitOk) " (Exceeds ${mapConfig.maxOfflineTiles} tile limit — zoom out or reduce area)" else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tileLimitOk) OnIndianGreenContainer else StatusRed,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Button(
                        onClick = {
                            if (!isOnline) {
                                onFeedback("Connect to internet (or disable Manual Offline override) to download map tiles.")
                                return@Button
                            }
                            actionBusy = true
                            scope.launch {
                                val res = offlineMapRepo.downloadRegion(
                                    name = regionNameInput,
                                    styleUrl = providerUrlInput,
                                    bounds = selectedBounds,
                                    minZoom = minZoom,
                                    maxZoom = maxZoom,
                                    maxAllowedTiles = mapConfig.maxOfflineTiles.coerceAtLeast(OfflineMapRepository.DEFAULT_MAX_OFFLINE_TILES)
                                )
                                actionBusy = false
                                res.onSuccess {
                                    onFeedback("Started downloading '${it.name}' for offline use.")
                                }.onFailure { err ->
                                    onFeedback(err.message ?: "Unable to start offline map download.")
                                }
                            }
                        },
                        enabled = !actionBusy && urlValidation.isSuccess && tileLimitOk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("download_offline_pack_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (actionBusy) "Starting Download..." else "Download Offline Map Pack", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 4. Saved / Downloaded Areas Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Downloaded Areas (${packs.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = OfflineMapRepository.formatStorageSize(totalBytes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (packs.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.OfflinePin,
                    title = "No Offline Areas Saved",
                    subtitle = "Select a highway hub or GPS corridor above and download an offline OSM pack before entering low-network areas."
                )
            }
        } else {
            items(packs, key = { it.id }) { pack ->
                OfflinePackCard(
                    pack = pack,
                    timeFormatter = timeFormatter,
                    onPause = {
                        scope.launch {
                            offlineMapRepo.pausePack(pack.id)
                                .onSuccess { onFeedback("Paused '${pack.name}'") }
                                .onFailure { onFeedback(it.message ?: "Pause failed") }
                        }
                    },
                    onResume = {
                        scope.launch {
                            offlineMapRepo.resumePack(pack.id)
                                .onSuccess { onFeedback("Resumed '${pack.name}'") }
                                .onFailure { onFeedback(it.message ?: "Resume failed") }
                        }
                    },
                    onUpdate = {
                        scope.launch {
                            offlineMapRepo.updatePack(pack.id)
                                .onSuccess { onFeedback("Refreshing tiles for '${pack.name}'") }
                                .onFailure { onFeedback(it.message ?: "Update failed") }
                        }
                    },
                    onDelete = {
                        scope.launch {
                            offlineMapRepo.deletePack(pack.id)
                                .onSuccess { onFeedback("Deleted '${pack.name}' from device storage.") }
                        }
                    }
                )
            }
        }

        // 5. Required OSM Attribution & License Compliance Footer
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_osm_attribution_footer")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.osm_attribution),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.map_offline_ready_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflinePackCard(
    pack: OfflineMapPackInfo,
    timeFormatter: SimpleDateFormat,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: () -> Unit
) {
    val storedBytes = if (pack.completedBytes > 0L) pack.completedBytes else 0L
    val totalTiles = if (pack.requiredResources > 0L) pack.requiredResources else pack.estimatedTiles
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_pack_card_${pack.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Zoom ${pack.minZoom}–${pack.maxZoom} • Updated ${timeFormatter.format(Date(pack.updatedAtMs))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(text = pack.status.label)
            }

            LinearProgressIndicator(
                progress = { pack.progressFraction },
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${pack.completedResources} / $totalTiles resources (${(pack.progressFraction * 100).toInt()}%)",
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = "Size: ${OfflineMapRepository.formatStorageSize(storedBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (pack.errorMessage.isNotBlank()) {
                Text(
                    text = pack.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (pack.status == OfflinePackStatus.DOWNLOADING || pack.status == OfflinePackStatus.UPDATING) {
                    OutlinedButton(
                        onClick = onPause,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pause_pack_${pack.id}")
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = "Pause", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pause", maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onResume,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("resume_pack_${pack.id}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Resume", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (pack.status == OfflinePackStatus.COMPLETED) "Verify" else "Resume", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onUpdate,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("update_pack_${pack.id}")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Update", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Update", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("delete_pack_${pack.id}")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", maxLines = 1)
                }
            }
        }
    }
}
