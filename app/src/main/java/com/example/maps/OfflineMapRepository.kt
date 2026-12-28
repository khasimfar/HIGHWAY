package com.example.maps

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.snapshotFlow
import com.example.data.MapTileProviderConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.compose.offline.DownloadProgress
import org.maplibre.compose.offline.DownloadStatus
import org.maplibre.compose.offline.OfflineManager
import org.maplibre.compose.offline.OfflinePack
import org.maplibre.compose.offline.OfflinePackDefinition
import org.maplibre.compose.offline.getOfflineManager
import org.maplibre.spatialk.geojson.BoundingBox
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

enum class OfflinePackStatus(val label: String) {
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    COMPLETED("Downloaded"),
    UPDATING("Updating"),
    ERROR("Error")
}

enum class EffectiveMapMode(val label: String) {
    ONLINE("Online OSM Vector"),
    OFFLINE_PACK_READY("Offline Map Active"),
    OFFLINE_NO_PACK("Offline (No Cached Area)")
}

data class MapBoundingBoxSpec(
    val west: Double,
    val south: Double,
    val east: Double,
    val north: Double
) {
    fun contains(lat: Double, lng: Double): Boolean =
        lat in south..north && lng in west..east

    fun centerLat(): Double = (south + north) / 2.0
    fun centerLng(): Double = (west + east) / 2.0
}

data class OfflineRegionPreset(
    val id: String,
    val name: String,
    val description: String,
    val bounds: MapBoundingBoxSpec,
    val defaultMinZoom: Int = 10,
    val defaultMaxZoom: Int = 14
)

data class OfflineMapPackInfo(
    val id: String,
    val name: String,
    val styleUrl: String,
    val bounds: MapBoundingBoxSpec,
    val minZoom: Int,
    val maxZoom: Int,
    val status: OfflinePackStatus,
    val completedResources: Long,
    val requiredResources: Long,
    val completedBytes: Long,
    val estimatedTiles: Long,
    val estimatedBytes: Long,
    val errorMessage: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = when {
            status == OfflinePackStatus.COMPLETED -> 1f
            requiredResources > 0L -> (completedResources.toFloat() / requiredResources.toFloat()).coerceIn(0f, 1f)
            estimatedTiles > 0L -> (completedResources.toFloat() / estimatedTiles.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

interface OfflineStorageDriver {
    val isNativeAvailable: Boolean
    suspend fun createAndStartPack(
        packId: String,
        name: String,
        styleUrl: String,
        bounds: MapBoundingBoxSpec,
        minZoom: Int,
        maxZoom: Int,
        pixelRatio: Float,
        onProgress: (OfflinePackStatus, Long, Long, Long, String) -> Unit
    ): Result<Unit>

    suspend fun pausePack(packId: String): Result<Unit>
    suspend fun resumePack(packId: String): Result<Unit>
    suspend fun invalidatePack(packId: String): Result<Unit>
    suspend fun deletePack(packId: String): Result<Unit>
    fun restoreNativePacks(onSynced: (Map<String, OfflinePackStatusUpdate>) -> Unit)
}

data class OfflinePackStatusUpdate(
    val status: OfflinePackStatus,
    val completedResources: Long,
    val requiredResources: Long,
    val completedBytes: Long,
    val errorMessage: String = ""
)

/**
 * Wraps MapLibre Compose 0.13.1 OfflineManager (`context.getOfflineManager()`).
 * Fails gracefully if native MapLibre is unavailable (e.g., JVM/Robolectric tests) so metadata and
 * fallback tests run deterministically without native crashes.
 */
class MapLibreOfflineStorageDriver(
    context: Context,
    private val scope: CoroutineScope
) : OfflineStorageDriver {

    private val appContext = context.applicationContext
    private var offlineManager: OfflineManager? = null
    private val activeNativePacks = mutableMapOf<String, OfflinePack>()

    override val isNativeAvailable: Boolean
        get() = ensureManager() != null

    private fun ensureManager(): OfflineManager? {
        if (offlineManager != null) return offlineManager
        return runCatching<OfflineManager?> {
            val manager = getOfflineManager(appContext)
            manager.setTileCountLimit(OfflineMapRepository.DEFAULT_MAX_OFFLINE_TILES.toLong())
            offlineManager = manager
            manager
        }.getOrNull()
    }

    private fun parsePackIdFromMetadata(metadata: ByteArray?): String? {
        if (metadata == null) return null
        val raw = runCatching { metadata.decodeToString() }.getOrNull() ?: return null
        return runCatching { JSONObject(raw).optString("id").takeIf { it.isNotBlank() } }.getOrNull()
    }

    private fun attachProgressObserver(
        packId: String,
        pack: OfflinePack,
        onProgress: (OfflinePackStatus, Long, Long, Long, String) -> Unit
    ) {
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow { pack.downloadProgress }.collect { progress ->
                when (progress) {
                    is DownloadProgress.Healthy -> {
                        val completed = progress.completedResourceCount
                        val required = progress.requiredResourceCount
                        val bytes = progress.completedResourceBytes
                        val status = when (progress.status) {
                            DownloadStatus.Complete -> OfflinePackStatus.COMPLETED
                            DownloadStatus.Paused -> OfflinePackStatus.PAUSED
                            else -> OfflinePackStatus.DOWNLOADING
                        }
                        onProgress(status, completed, required, bytes, "")
                    }
                    is DownloadProgress.Error -> {
                        onProgress(
                            OfflinePackStatus.ERROR,
                            0L,
                            0L,
                            0L,
                            progress.message.ifBlank { "Offline tile download error" }
                        )
                    }
                    is DownloadProgress.TileLimitExceeded -> {
                        onProgress(
                            OfflinePackStatus.ERROR,
                            0L,
                            0L,
                            0L,
                            "Tile limit exceeded (${progress.limit} max). Zoom out or shrink bounding box."
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    override suspend fun createAndStartPack(
        packId: String,
        name: String,
        styleUrl: String,
        bounds: MapBoundingBoxSpec,
        minZoom: Int,
        maxZoom: Int,
        pixelRatio: Float,
        onProgress: (OfflinePackStatus, Long, Long, Long, String) -> Unit
    ): Result<Unit> {
        val manager = ensureManager()
            ?: return Result.failure(IllegalStateException("MapLibre native offline storage unavailable on this host"))
        return runCatching {
            val metaJson = JSONObject()
                .put("id", packId)
                .put("name", name)
                .put("styleUrl", styleUrl)
                .toString()
                .encodeToByteArray()

            val definition = OfflinePackDefinition.TilePyramid(
                styleUrl = styleUrl,
                bounds = BoundingBox(
                    west = bounds.west,
                    south = bounds.south,
                    east = bounds.east,
                    north = bounds.north
                ),
                minZoom = minZoom,
                maxZoom = maxZoom
            )
            val pack = manager.create(definition = definition, metadata = metaJson)
            activeNativePacks[packId] = pack
            attachProgressObserver(packId, pack, onProgress)
            manager.resume(pack)
        }
    }

    override suspend fun pausePack(packId: String): Result<Unit> {
        val manager = ensureManager() ?: return Result.failure(IllegalStateException("Native offline storage unavailable"))
        val pack = findNativePack(manager, packId) ?: return Result.failure(IllegalStateException("Offline pack not found"))
        return runCatching { manager.pause(pack) }
    }

    override suspend fun resumePack(packId: String): Result<Unit> {
        val manager = ensureManager() ?: return Result.failure(IllegalStateException("Native offline storage unavailable"))
        val pack = findNativePack(manager, packId) ?: return Result.failure(IllegalStateException("Offline pack not found"))
        return runCatching { manager.resume(pack) }
    }

    override suspend fun invalidatePack(packId: String): Result<Unit> {
        val manager = ensureManager() ?: return Result.failure(IllegalStateException("Native offline storage unavailable"))
        val pack = findNativePack(manager, packId) ?: return Result.failure(IllegalStateException("Offline pack not found"))
        return runCatching {
            manager.invalidate(pack)
            manager.resume(pack)
        }
    }

    override suspend fun deletePack(packId: String): Result<Unit> {
        val manager = ensureManager() ?: return Result.failure(IllegalStateException("Native offline storage unavailable"))
        val pack = findNativePack(manager, packId)
        activeNativePacks.remove(packId)
        return if (pack != null) {
            runCatching { manager.delete(pack) }
        } else {
            Result.success(Unit)
        }
    }

    private fun findNativePack(manager: OfflineManager, packId: String): OfflinePack? {
        activeNativePacks[packId]?.let { return it }
        val found = manager.packs.firstOrNull { parsePackIdFromMetadata(it.metadata) == packId }
        if (found != null) {
            activeNativePacks[packId] = found
            return found
        }
        return null
    }

    override fun restoreNativePacks(onSynced: (Map<String, OfflinePackStatusUpdate>) -> Unit) {
        val manager = ensureManager() ?: return
        scope.launch {
            val synced = mutableMapOf<String, OfflinePackStatusUpdate>()
            manager.packs.forEach { pack ->
                val pid = parsePackIdFromMetadata(pack.metadata) ?: return@forEach
                activeNativePacks[pid] = pack
                val prog = pack.downloadProgress
                if (prog is DownloadProgress.Healthy) {
                    val status = when (prog.status) {
                        DownloadStatus.Complete -> OfflinePackStatus.COMPLETED
                        DownloadStatus.Paused -> OfflinePackStatus.PAUSED
                        else -> OfflinePackStatus.DOWNLOADING
                    }
                    synced[pid] = OfflinePackStatusUpdate(
                        status = status,
                        completedResources = prog.completedResourceCount,
                        requiredResources = prog.requiredResourceCount,
                        completedBytes = prog.completedResourceBytes
                    )
                }
            }
            if (synced.isNotEmpty()) {
                onSynced(synced)
            }
        }
    }
}

class OfflineMapRepository(
    context: Context,
    val connectivityObserver: NetworkConnectivityObserver,
    private val driver: OfflineStorageDriver? = null,
    private val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val activeDriver: OfflineStorageDriver =
        driver ?: MapLibreOfflineStorageDriver(context.applicationContext, coroutineScope)

    private val _packs = MutableStateFlow<List<OfflineMapPackInfo>>(emptyList())
    val packs: StateFlow<List<OfflineMapPackInfo>> = _packs.asStateFlow()

    private val _localStyleOverride = MutableStateFlow<String?>(prefs.getString(KEY_LOCAL_STYLE_URL, null))
    val localStyleOverride: StateFlow<String?> = _localStyleOverride.asStateFlow()

    private val _totalStorageBytes = MutableStateFlow(0L)
    val totalStorageBytes: StateFlow<Long> = _totalStorageBytes.asStateFlow()

    val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline

    private val _effectiveMapMode = MutableStateFlow(computeEffectiveMode(connectivityObserver.isOnline.value, emptyList()))
    val effectiveMapMode: StateFlow<EffectiveMapMode> = _effectiveMapMode.asStateFlow()

    init {
        reloadPersistedPacks()
        coroutineScope.launch(Dispatchers.Unconfined) {
            connectivityObserver.isOnline.collect { online ->
                _effectiveMapMode.value = computeEffectiveMode(online, _packs.value)
            }
        }
        activeDriver.restoreNativePacks { updates ->
            val updated = _packs.value.map { pack ->
                val u = updates[pack.id] ?: return@map pack
                pack.copy(
                    status = u.status,
                    completedResources = maxOf(pack.completedResources, u.completedResources),
                    requiredResources = maxOf(pack.requiredResources, u.requiredResources),
                    completedBytes = maxOf(pack.completedBytes, u.completedBytes),
                    errorMessage = u.errorMessage,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            saveAndPublishPacks(updated)
        }
    }

    fun reloadPersistedPacks() {
        val raw = prefs.getString(KEY_PACKS_JSON, null)
        val loaded = decodePacksJson(raw)
        _packs.value = loaded
        _totalStorageBytes.value = loaded.sumOf { it.completedBytes }
        _effectiveMapMode.value = computeEffectiveMode(connectivityObserver.isOnline.value, loaded)
    }

    private fun computeEffectiveMode(online: Boolean, packList: List<OfflineMapPackInfo>): EffectiveMapMode =
        when {
            online -> EffectiveMapMode.ONLINE
            packList.any { it.status == OfflinePackStatus.COMPLETED || it.completedResources > 0L } ->
                EffectiveMapMode.OFFLINE_PACK_READY
            else -> EffectiveMapMode.OFFLINE_NO_PACK
        }

    fun setLocalStyleUrlOverride(url: String?) {
        val trimmed = url?.trim()?.takeIf { it.isNotBlank() }
        if (trimmed != null) {
            val validation = validateTileProviderUrl(trimmed)
            if (validation.isFailure) return
            prefs.edit().putString(KEY_LOCAL_STYLE_URL, trimmed).apply()
        } else {
            prefs.edit().remove(KEY_LOCAL_STYLE_URL).apply()
        }
        _localStyleOverride.value = trimmed
    }

    /**
     * Automatically selects the active OpenStreetMap vector style URL.
     * When offline, prefers the style URL of a completed offline map pack whose region matches
     * (or the largest completed offline pack) so MapLibre serves tiles seamlessly from local storage.
     */
    fun resolveEffectiveStyleUrl(
        configuredRemoteUrl: String,
        targetLat: Double? = null,
        targetLng: Double? = null
    ): String {
        val preferred = _localStyleOverride.value ?: configuredRemoteUrl.ifBlank {
            MapTileProviderConfig.DEFAULT_OSM_STYLE_URL
        }
        if (isOnline.value) return preferred

        val completedPacks = _packs.value.filter {
            it.status == OfflinePackStatus.COMPLETED || it.completedResources > 0L
        }
        if (completedPacks.isEmpty()) return preferred

        if (targetLat != null && targetLng != null && (targetLat != 0.0 || targetLng != 0.0)) {
            val covering = completedPacks.firstOrNull { it.bounds.contains(targetLat, targetLng) }
            if (covering != null) return covering.styleUrl
        }
        return completedPacks.maxByOrNull { it.completedBytes }?.styleUrl ?: preferred
    }

    fun findCoveringPack(lat: Double, lng: Double): OfflineMapPackInfo? {
        if (lat == 0.0 && lng == 0.0) return null
        return _packs.value.firstOrNull {
            it.status == OfflinePackStatus.COMPLETED && it.bounds.contains(lat, lng)
        }
    }

    suspend fun downloadRegion(
        name: String,
        styleUrl: String,
        bounds: MapBoundingBoxSpec,
        minZoom: Int,
        maxZoom: Int,
        pixelRatio: Float = 2f,
        maxAllowedTiles: Int = DEFAULT_MAX_OFFLINE_TILES
    ): Result<OfflineMapPackInfo> {
        val cleanName = name.trim().ifBlank { "Corridor Region" }
        val cleanUrl = styleUrl.trim().ifBlank { MapTileProviderConfig.DEFAULT_OSM_STYLE_URL }
        validateTileProviderUrl(cleanUrl).onFailure { return Result.failure(it) }

        val safeMinZoom = minZoom.coerceIn(MIN_ALLOWED_ZOOM, MAX_ALLOWED_ZOOM)
        val safeMaxZoom = maxZoom.coerceIn(safeMinZoom, MAX_ALLOWED_ZOOM)
        val estTiles = estimateTileCount(bounds, safeMinZoom, safeMaxZoom)
        if (estTiles > maxAllowedTiles) {
            return Result.failure(
                IllegalArgumentException(
                    "Selected area requires ~$estTiles tiles (limit $maxAllowedTiles per pack). Shrink area or reduce Max Zoom."
                )
            )
        }

        val estBytes = estTiles * ESTIMATED_BYTES_PER_VECTOR_TILE
        val packId = "osm_pack_${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val initialPack = OfflineMapPackInfo(
            id = packId,
            name = cleanName,
            styleUrl = cleanUrl,
            bounds = bounds,
            minZoom = safeMinZoom,
            maxZoom = safeMaxZoom,
            status = OfflinePackStatus.DOWNLOADING,
            completedResources = 0L,
            requiredResources = estTiles,
            completedBytes = 0L,
            estimatedTiles = estTiles,
            estimatedBytes = estBytes,
            createdAtMs = now,
            updatedAtMs = now
        )
        upsertPack(initialPack)

        val nativeResult = activeDriver.createAndStartPack(
            packId = packId,
            name = cleanName,
            styleUrl = cleanUrl,
            bounds = bounds,
            minZoom = safeMinZoom,
            maxZoom = safeMaxZoom,
            pixelRatio = pixelRatio
        ) { status, completed, required, bytes, err ->
            val current = _packs.value.firstOrNull { it.id == packId } ?: return@createAndStartPack
            upsertPack(
                current.copy(
                    status = status,
                    completedResources = completed,
                    requiredResources = if (required > 0L) required else current.requiredResources,
                    completedBytes = if (bytes > 0L) bytes else current.completedBytes,
                    errorMessage = err,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        return if (nativeResult.isSuccess) {
            Result.success(_packs.value.firstOrNull { it.id == packId } ?: initialPack)
        } else {
            val errMsg = nativeResult.exceptionOrNull()?.message.orEmpty()
            val errorPack = initialPack.copy(
                status = OfflinePackStatus.ERROR,
                errorMessage = errMsg.ifBlank { "Unable to start MapLibre offline download" },
                updatedAtMs = System.currentTimeMillis()
            )
            upsertPack(errorPack)
            Result.failure(nativeResult.exceptionOrNull() ?: IllegalStateException(errorPack.errorMessage))
        }
    }

    suspend fun pausePack(packId: String): Result<Unit> {
        val existing = _packs.value.firstOrNull { it.id == packId }
            ?: return Result.failure(IllegalArgumentException("Offline pack not found"))
        val res = activeDriver.pausePack(packId)
        upsertPack(
            existing.copy(
                status = OfflinePackStatus.PAUSED,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return if (res.isSuccess || !activeDriver.isNativeAvailable) Result.success(Unit) else res
    }

    suspend fun resumePack(packId: String): Result<Unit> {
        val existing = _packs.value.firstOrNull { it.id == packId }
            ?: return Result.failure(IllegalArgumentException("Offline pack not found"))
        if (!isOnline.value) {
            return Result.failure(IllegalStateException("Internet required to resume offline map download."))
        }
        val res = activeDriver.resumePack(packId)
        upsertPack(
            existing.copy(
                status = if (existing.progressFraction >= 1f) OfflinePackStatus.COMPLETED else OfflinePackStatus.DOWNLOADING,
                errorMessage = "",
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return if (res.isSuccess || !activeDriver.isNativeAvailable) Result.success(Unit) else res
    }

    suspend fun updatePack(packId: String): Result<Unit> {
        val existing = _packs.value.firstOrNull { it.id == packId }
            ?: return Result.failure(IllegalArgumentException("Offline pack not found"))
        if (!isOnline.value) {
            return Result.failure(IllegalStateException("Internet required to update offline map pack."))
        }
        val res = activeDriver.invalidatePack(packId)
        upsertPack(
            existing.copy(
                status = OfflinePackStatus.UPDATING,
                errorMessage = "",
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return if (res.isSuccess || !activeDriver.isNativeAvailable) Result.success(Unit) else res
    }

    suspend fun deletePack(packId: String): Result<Unit> {
        activeDriver.deletePack(packId)
        val filtered = _packs.value.filterNot { it.id == packId }
        saveAndPublishPacks(filtered)
        return Result.success(Unit)
    }

    /**
     * Helper used by tests or metadata sync to persist pack progress updates directly.
     */
    fun upsertPack(pack: OfflineMapPackInfo) {
        val mutable = _packs.value.toMutableList()
        val idx = mutable.indexOfFirst { it.id == pack.id }
        if (idx >= 0) {
            mutable[idx] = pack
        } else {
            mutable.add(0, pack)
        }
        saveAndPublishPacks(mutable)
    }

    private fun saveAndPublishPacks(list: List<OfflineMapPackInfo>) {
        val sorted = list.sortedByDescending { it.updatedAtMs }
        _packs.value = sorted
        _totalStorageBytes.value = sorted.sumOf { it.completedBytes }
        _effectiveMapMode.value = computeEffectiveMode(connectivityObserver.isOnline.value, sorted)
        prefs.edit().putString(KEY_PACKS_JSON, encodePacksJson(sorted)).apply()
    }

    companion object {
        private const val PREFS_NAME = "highway_eye_offline_maps"
        private const val KEY_PACKS_JSON = "offline_packs_json"
        private const val KEY_LOCAL_STYLE_URL = "local_style_url"
        const val MIN_ALLOWED_ZOOM = 6
        const val MAX_ALLOWED_ZOOM = 15
        const val DEFAULT_MAX_OFFLINE_TILES = 3000
        const val ESTIMATED_BYTES_PER_VECTOR_TILE = 18_500L

        val PRESET_REGIONS: List<OfflineRegionPreset> = listOf(
            OfflineRegionPreset(
                id = "medak_town_hq",
                name = "Medak Town Hub (Telangana)",
                description = "Office 1 corridor & Medak service radius (~12 km)",
                bounds = MapBoundingBoxSpec(west = 78.16, south = 17.95, east = 78.36, north = 18.14),
                defaultMinZoom = 10,
                defaultMaxZoom = 14
            ),
            OfflineRegionPreset(
                id = "chegunta_medak_depot",
                name = "Chegunta Fiber Depot (Medak Dist.)",
                description = "Office 2 Chegunta & NH-44 Telangana POP zone",
                bounds = MapBoundingBoxSpec(west = 78.36, south = 17.87, east = 78.56, north = 18.07),
                defaultMinZoom = 10,
                defaultMaxZoom = 14
            ),
            OfflineRegionPreset(
                id = "warangal_nh163",
                name = "NH-163 Warangal Corridor",
                description = "Telangana fiber ring & highway feeder nodes",
                bounds = MapBoundingBoxSpec(west = 79.48, south = 17.88, east = 79.68, north = 18.06),
                defaultMinZoom = 10,
                defaultMaxZoom = 14
            ),
            OfflineRegionPreset(
                id = "hyderabad_orr",
                name = "Hyderabad ORR Telecom Zone",
                description = "Outer Ring Road backbone & RailWire POPs",
                bounds = MapBoundingBoxSpec(west = 78.34, south = 17.30, east = 78.58, north = 17.52),
                defaultMinZoom = 10,
                defaultMaxZoom = 13
            )
        )

        fun buildCorridorAroundPoint(
            lat: Double,
            lng: Double,
            radiusKm: Double = 6.0
        ): MapBoundingBoxSpec {
            val safeLat = lat.coerceIn(-80.0, 80.0)
            val dLat = radiusKm / 111.0
            val cosLat = cos(Math.toRadians(safeLat)).coerceAtLeast(0.2)
            val dLng = radiusKm / (111.32 * cosLat)
            return MapBoundingBoxSpec(
                west = (lng - dLng).coerceIn(-179.9, 179.9),
                south = (safeLat - dLat).coerceIn(-84.0, 84.0),
                east = (lng + dLng).coerceIn(-179.9, 179.9),
                north = (safeLat + dLat).coerceIn(-84.0, 84.0)
            )
        }

        fun validateTileProviderUrl(url: String): Result<String> {
            val clean = url.trim()
            if (!clean.startsWith("https://") || clean.length < 10 || clean.length > 300) {
                return Result.failure(
                    IllegalArgumentException("Tile style URL must be a valid https:// URL.")
                )
            }
            if (clean.contains("tile.openstreetmap.org", ignoreCase = true) ||
                clean.contains("openstreetmap.org/tile", ignoreCase = true)
            ) {
                return Result.failure(
                    IllegalArgumentException(
                        "Bulk downloading from public tile.openstreetmap.org is prohibited by OSM Tile Usage Policy. Use an offline-permitted provider such as OpenFreeMap."
                    )
                )
            }
            return Result.success(clean)
        }

        fun estimateTileCount(bounds: MapBoundingBoxSpec, minZoom: Int, maxZoom: Int): Long {
            var total = 0L
            for (z in minZoom..maxZoom) {
                val n = 2.0.pow(z.toDouble())
                val xMin = ((bounds.west + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
                val xMax = ((bounds.east + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
                val latNorthRad = Math.toRadians(bounds.north.coerceIn(-85.0, 85.0))
                val latSouthRad = Math.toRadians(bounds.south.coerceIn(-85.0, 85.0))
                val yMin = ((1.0 - ln(tan(latNorthRad) + 1.0 / cos(latNorthRad)) / PI) / 2.0 * n)
                    .toInt().coerceIn(0, n.toInt() - 1)
                val yMax = ((1.0 - ln(tan(latSouthRad) + 1.0 / cos(latSouthRad)) / PI) / 2.0 * n)
                    .toInt().coerceIn(0, n.toInt() - 1)
                val cols = (kotlin.math.abs(xMax - xMin) + 1).toLong()
                val rows = (kotlin.math.abs(yMax - yMin) + 1).toLong()
                total += (cols * rows)
            }
            return total.coerceAtLeast(1L)
        }

        fun formatStorageSize(bytes: Long): String {
            return when {
                bytes <= 0L -> "0 KB"
                bytes < 1024L * 1024L -> "${(bytes / 1024.0).let { "%.1f".format(it) }} KB"
                else -> "${(bytes / (1024.0 * 1024.0)).let { "%.2f".format(it) }} MB"
            }
        }

        private fun encodePacksJson(list: List<OfflineMapPackInfo>): String {
            val arr = JSONArray()
            list.forEach { p ->
                arr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("styleUrl", p.styleUrl)
                        .put("west", p.bounds.west)
                        .put("south", p.bounds.south)
                        .put("east", p.bounds.east)
                        .put("north", p.bounds.north)
                        .put("minZoom", p.minZoom)
                        .put("maxZoom", p.maxZoom)
                        .put("status", p.status.name)
                        .put("completedResources", p.completedResources)
                        .put("requiredResources", p.requiredResources)
                        .put("completedBytes", p.completedBytes)
                        .put("estimatedTiles", p.estimatedTiles)
                        .put("estimatedBytes", p.estimatedBytes)
                        .put("errorMessage", p.errorMessage)
                        .put("createdAtMs", p.createdAtMs)
                        .put("updatedAtMs", p.updatedAtMs)
                )
            }
            return arr.toString()
        }

        private fun decodePacksJson(raw: String?): List<OfflineMapPackInfo> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val rawStatus = obj.optString("status", OfflinePackStatus.PAUSED.name)
                        val parsedStatus = runCatching { OfflinePackStatus.valueOf(rawStatus) }
                            .getOrDefault(OfflinePackStatus.PAUSED)
                        // If app restarted mid-download without completion, show PAUSED/ready to resume cleanly.
                        val restoredStatus = if (parsedStatus == OfflinePackStatus.DOWNLOADING ||
                            parsedStatus == OfflinePackStatus.UPDATING
                        ) {
                            OfflinePackStatus.PAUSED
                        } else {
                            parsedStatus
                        }
                        add(
                            OfflineMapPackInfo(
                                id = obj.getString("id"),
                                name = obj.getString("name"),
                                styleUrl = obj.optString("styleUrl", MapTileProviderConfig.DEFAULT_OSM_STYLE_URL),
                                bounds = MapBoundingBoxSpec(
                                    west = obj.getDouble("west"),
                                    south = obj.getDouble("south"),
                                    east = obj.getDouble("east"),
                                    north = obj.getDouble("north")
                                ),
                                minZoom = obj.optInt("minZoom", 10),
                                maxZoom = obj.optInt("maxZoom", 14),
                                status = restoredStatus,
                                completedResources = obj.optLong("completedResources", 0L),
                                requiredResources = obj.optLong("requiredResources", 0L),
                                completedBytes = obj.optLong("completedBytes", 0L),
                                estimatedTiles = obj.optLong("estimatedTiles", 0L),
                                estimatedBytes = obj.optLong("estimatedBytes", 0L),
                                errorMessage = obj.optString("errorMessage", ""),
                                createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
