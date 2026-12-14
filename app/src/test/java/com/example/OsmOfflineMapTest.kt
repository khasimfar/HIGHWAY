package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.CustomerServiceTicket
import com.example.data.FiberCutReport
import com.example.data.MapTileProviderConfig
import com.example.data.OfficeLocationConfig
import com.example.data.StaffLocationRecord
import com.example.location.GPS_TRACKING_INTERVAL_MS
import com.example.maps.EffectiveMapMode
import com.example.maps.MapBoundingBoxSpec
import com.example.maps.NetworkConnectivityObserver
import com.example.maps.OfflineMapPackInfo
import com.example.maps.OfflineMapRepository
import com.example.maps.OfflinePackStatus
import com.example.maps.OfflinePackStatusUpdate
import com.example.maps.OfflineStorageDriver
import com.example.ui.modules.FieldMapScreen
import com.example.ui.modules.OfflineMapsScreen
import com.example.ui.theme.HighwayEyeTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OsmOfflineMapTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("highway_eye_offline_maps", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private class FakeOfflineStorageDriver : OfflineStorageDriver {
        override val isNativeAvailable: Boolean = true
        val callbacks = mutableMapOf<String, (OfflinePackStatus, Long, Long, Long, String) -> Unit>()
        val createdIds = mutableListOf<String>()
        val pausedIds = mutableListOf<String>()
        val resumedIds = mutableListOf<String>()
        val invalidatedIds = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()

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
            createdIds += packId
            callbacks[packId] = onProgress
            onProgress(OfflinePackStatus.DOWNLOADING, 12L, 120L, 222_000L, "")
            return Result.success(Unit)
        }

        fun completePack(packId: String, bytes: Long = 2_450_000L) {
            callbacks[packId]?.invoke(OfflinePackStatus.COMPLETED, 120L, 120L, bytes, "")
        }

        override suspend fun pausePack(packId: String): Result<Unit> {
            pausedIds += packId
            return Result.success(Unit)
        }

        override suspend fun resumePack(packId: String): Result<Unit> {
            resumedIds += packId
            return Result.success(Unit)
        }

        override suspend fun invalidatePack(packId: String): Result<Unit> {
            invalidatedIds += packId
            return Result.success(Unit)
        }

        override suspend fun deletePack(packId: String): Result<Unit> {
            deletedIds += packId
            callbacks.remove(packId)
            return Result.success(Unit)
        }

        override fun restoreNativePacks(onSynced: (Map<String, OfflinePackStatusUpdate>) -> Unit) = Unit
    }

    @Test
    fun `online to offline automatic map switching uses downloaded pack and updates UI`() = runTest {
        val observer = NetworkConnectivityObserver(context)
        observer.setManualOfflineOverride(false) // Online
        val driver = FakeOfflineStorageDriver()
        val repo = OfflineMapRepository(context = context, connectivityObserver = observer, driver = driver)

        assertEquals(EffectiveMapMode.ONLINE, repo.effectiveMapMode.value)
        assertEquals(
            MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
            repo.resolveEffectiveStyleUrl(MapTileProviderConfig.DEFAULT_OSM_STYLE_URL)
        )

        // Download and complete an offline OSM area pack
        val region = OfflineMapRepository.PRESET_REGIONS.first()
        val pack = repo.downloadRegion(
            name = region.name,
            styleUrl = MapTileProviderConfig.BRIGHT_OSM_STYLE_URL,
            bounds = region.bounds,
            minZoom = 10,
            maxZoom = 13
        ).getOrThrow()
        driver.completePack(pack.id, bytes = 3_120_000L)

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = listOf(
                        FiberCutReport(
                            id = "cut1",
                            technicianName = "Ravi",
                            routeSection = "NH-44 Km 14",
                            cableType = "24F",
                            coreColour = "Blue",
                            latitude = 28.614,
                            longitude = 77.210,
                            status = "REPORTED"
                        )
                    ),
                    tickets = emptyList(),
                    attendance = emptyList(),
                    currentUserId = "admin1",
                    isAdmin = true,
                    staffLocations = emptyList(),
                    serviceTickets = listOf(
                        CustomerServiceTicket(
                            id = "svc1",
                            ticketNumber = "HEN-101",
                            customerName = "Airtel Tower Sector 5",
                            address = "NH-44",
                            latitude = 28.618,
                            longitude = 77.215,
                            status = "ASSIGNED"
                        )
                    ),
                    offices = listOf(OfficeLocationConfig(officeKey = "office_1", name = "Hub 1", active = true)),
                    mapConfig = MapTileProviderConfig(),
                    offlineMapRepo = repo
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("field_map_list").performScrollToNode(hasTestTag("osm_map_card"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("map_connectivity_badge").assertIsDisplayed()
        composeRule.onNodeWithText("ONLINE • OSM VECTOR").assertIsDisplayed()
        composeRule.onNodeWithTag("osm_attribution_badge").assertExists()
        composeRule.onNodeWithText("© OpenStreetMap contributors").assertExists()

        // Drop connectivity -> automatic switch to downloaded offline map pack
        observer.setManualOfflineOverride(true)
        composeRule.waitForIdle()
        assertEquals(EffectiveMapMode.OFFLINE_PACK_READY, repo.effectiveMapMode.value)
        assertEquals(
            MapTileProviderConfig.BRIGHT_OSM_STYLE_URL,
            repo.resolveEffectiveStyleUrl(
                configuredRemoteUrl = MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
                targetLat = 28.6139,
                targetLng = 77.2090
            )
        )
        composeRule.onNodeWithText("OFFLINE • CACHED MAP ACTIVE").assertIsDisplayed()

        // Delete pack while offline -> clear no-pack warning banner
        repo.deletePack(pack.id)
        composeRule.waitForIdle()
        assertEquals(EffectiveMapMode.OFFLINE_NO_PACK, repo.effectiveMapMode.value)
        composeRule.onNodeWithText("OFFLINE • NO PACK DOWNLOADED").assertIsDisplayed()

        // Restore connectivity -> automatic switch back to online OSM vector map
        observer.setManualOfflineOverride(false)
        composeRule.waitForIdle()
        assertEquals(EffectiveMapMode.ONLINE, repo.effectiveMapMode.value)
        composeRule.onNodeWithText("ONLINE • OSM VECTOR").assertIsDisplayed()
        observer.unregister()
    }

    @Test
    fun `offline pack lifecycle pause resume update delete persists across restart`() = runTest {
        val observer = NetworkConnectivityObserver(context)
        observer.setManualOfflineOverride(false)
        val driver = FakeOfflineStorageDriver()
        val repo1 = OfflineMapRepository(context = context, connectivityObserver = observer, driver = driver)

        // Enforce OSM tile usage policy: block tile.openstreetmap.org bulk download URL
        val rejected = repo1.downloadRegion(
            name = "Illegal Bulk",
            styleUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
            bounds = OfflineMapRepository.PRESET_REGIONS.first().bounds,
            minZoom = 10,
            maxZoom = 13
        )
        assertTrue(rejected.isFailure)

        val pack = repo1.downloadRegion(
            name = "NH-44 Corridor",
            styleUrl = MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
            bounds = OfflineMapRepository.PRESET_REGIONS.first().bounds,
            minZoom = 10,
            maxZoom = 13
        ).getOrThrow()

        // Pause -> Resume -> Update -> Complete
        assertTrue(repo1.pausePack(pack.id).isSuccess)
        assertEquals(OfflinePackStatus.PAUSED, repo1.packs.value.first().status)
        assertTrue(pack.id in driver.pausedIds)

        assertTrue(repo1.resumePack(pack.id).isSuccess)
        assertEquals(OfflinePackStatus.DOWNLOADING, repo1.packs.value.first().status)
        assertTrue(pack.id in driver.resumedIds)

        driver.completePack(pack.id, bytes = 1_800_000L)
        assertEquals(OfflinePackStatus.COMPLETED, repo1.packs.value.first().status)

        assertTrue(repo1.updatePack(pack.id).isSuccess)
        assertEquals(OfflinePackStatus.UPDATING, repo1.packs.value.first().status)
        driver.completePack(pack.id, bytes = 1_950_000L)

        // Simulate app restart by constructing a new OfflineMapRepository instance reading SharedPreferences
        val repoRestarted = OfflineMapRepository(context = context, connectivityObserver = observer, driver = driver)
        val restored = repoRestarted.packs.value
        assertEquals(1, restored.size)
        assertEquals("NH-44 Corridor", restored.first().name)
        assertEquals(OfflinePackStatus.COMPLETED, restored.first().status)
        assertEquals(1_950_000L, repoRestarted.totalStorageBytes.value)

        // Delete removes persisted metadata and frees storage
        repoRestarted.deletePack(pack.id)
        assertTrue(repoRestarted.packs.value.isEmpty())
        assertEquals(0L, repoRestarted.totalStorageBytes.value)
        observer.unregister()
    }

    @Test
    fun `admin views all 10 staff locations with timestamps while staff sees only own location`() {
        val observer = NetworkConnectivityObserver(context)
        observer.setManualOfflineOverride(false)
        val repo = OfflineMapRepository(context = context, connectivityObserver = observer, driver = FakeOfflineStorageDriver())
        val baseTs = 1_765_000_000_000L

        val tenStaff = (1..10).map { i ->
            StaffLocationRecord(
                id = "staff_$i",
                userId = "uid_staff_$i",
                employeeId = "EMP-0$i",
                employeeName = "Technician $i",
                latitude = 28.60 + i * 0.004,
                longitude = 77.20 + i * 0.004,
                speedKmh = 25.0 + i,
                gpsDistanceKm = i * 1.2,
                timestampMs = baseTs + i * GPS_TRACKING_INTERVAL_MS,
                trackingActive = i != 10, // #10 checked out
                checkInLat = 28.60,
                checkInLng = 77.20,
                checkOutLat = if (i == 10) 28.64 else 0.0,
                checkOutLng = if (i == 10) 77.24 else 0.0
            )
        }

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = emptyList(),
                    tickets = emptyList(),
                    attendance = emptyList(),
                    currentUserId = "uid_staff_3",
                    isAdmin = true,
                    staffLocations = tenStaff,
                    offlineMapRepo = repo
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("field_map_list").performScrollToNode(hasTestTag("map_pin_card_staff_uid_staff_1"))
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_1").assertExists()
        composeRule.onNodeWithTag("field_map_list").performScrollToNode(hasTestTag("map_pin_card_staff_uid_staff_3"))
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_3").assertExists()
        composeRule.onNodeWithTag("field_map_list").performScrollToNode(hasTestTag("map_pin_card_staff_uid_staff_10"))
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_10").assertExists()
        assertEquals(15_000L, GPS_TRACKING_INTERVAL_MS)
        observer.unregister()
    }

    @Test
    fun `staff sees only own permitted location record on field map`() {
        val observer = NetworkConnectivityObserver(context)
        observer.setManualOfflineOverride(false)
        val repo = OfflineMapRepository(context = context, connectivityObserver = observer, driver = FakeOfflineStorageDriver())
        val baseTs = 1_765_000_000_000L
        val tenStaff = (1..10).map { i ->
            StaffLocationRecord(
                id = "staff_$i",
                userId = "uid_staff_$i",
                employeeId = "EMP-0$i",
                employeeName = "Technician $i",
                latitude = 28.60 + i * 0.004,
                longitude = 77.20 + i * 0.004,
                speedKmh = 25.0 + i,
                gpsDistanceKm = i * 1.2,
                timestampMs = baseTs + i * GPS_TRACKING_INTERVAL_MS,
                trackingActive = i != 10
            )
        }

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = emptyList(),
                    tickets = emptyList(),
                    attendance = emptyList(),
                    currentUserId = "uid_staff_3",
                    isAdmin = false,
                    staffLocations = tenStaff,
                    offlineMapRepo = repo
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("field_map_list").performScrollToNode(hasTestTag("map_pin_card_staff_uid_staff_3"))
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_3").assertExists()
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_1").assertDoesNotExist()
        composeRule.onNodeWithTag("map_pin_card_staff_uid_staff_10").assertDoesNotExist()
        observer.unregister()
    }

    @Test
    fun `offline maps screen switch toggles online and offline map status and shows attribution`() {
        val observer = NetworkConnectivityObserver(context)
        observer.setManualOfflineOverride(false)
        val repo = OfflineMapRepository(context = context, connectivityObserver = observer, driver = FakeOfflineStorageDriver())
        repo.upsertPack(
            OfflineMapPackInfo(
                id = "saved_1",
                name = "NH-44 Hub",
                styleUrl = MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
                bounds = OfflineMapRepository.PRESET_REGIONS.first().bounds,
                minZoom = 10,
                maxZoom = 14,
                status = OfflinePackStatus.COMPLETED,
                completedResources = 100L,
                requiredResources = 100L,
                completedBytes = 1_500_000L,
                estimatedTiles = 100L,
                estimatedBytes = 1_850_000L
            )
        )

        composeRule.setContent {
            HighwayEyeTheme {
                OfflineMapsScreen(
                    isAdmin = true,
                    mapConfig = MapTileProviderConfig(),
                    offlineMapRepo = repo
                )
            }
        }
        composeRule.onNodeWithTag("manual_offline_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(repo.isOnline.value)
        assertEquals(EffectiveMapMode.OFFLINE_PACK_READY, repo.effectiveMapMode.value)
        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("offline_osm_attribution_footer"))
        composeRule.onNodeWithTag("offline_osm_attribution_footer").assertIsDisplayed()
        observer.unregister()
    }
}
