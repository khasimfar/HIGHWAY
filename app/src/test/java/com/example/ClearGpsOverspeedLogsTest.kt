package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.SpeedAlertPolicy
import com.example.data.UserProfile
import com.example.location.DrivingRouteStore
import com.example.ui.modules.AdminBackgroundOverspeedCard
import com.example.ui.modules.AdminDrivingReplayCard
import com.example.ui.modules.AdminGpsDisabledAlertsCard
import com.example.ui.modules.AdminOverspeedAlertsCard
import com.example.ui.theme.HighwayEyeTheme
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClearGpsOverspeedLogsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `route store clears single user and all users`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DrivingRouteStore.clearAllPoints(context)

        val nowMs = 1_766_000_000_000L
        DrivingRouteStore.appendPoint(
            context = context,
            userId = "staff_a",
            lat = 17.3850,
            lng = 78.4867,
            speedKmh = 72.0,
            timestampMs = nowMs,
            distanceKm = 1.1,
            overspeedThresholdKmh = 60,
            label = "GPS"
        )
        DrivingRouteStore.appendPoint(
            context = context,
            userId = "staff_b",
            lat = 17.4050,
            lng = 78.5050,
            speedKmh = 45.0,
            timestampMs = nowMs + 15_000L,
            distanceKm = 2.4,
            overspeedThresholdKmh = 60,
            label = "GPS"
        )

        assertEquals(1, DrivingRouteStore.readPoints(context, "staff_a").size)
        assertEquals(1, DrivingRouteStore.readPoints(context, "staff_b").size)

        DrivingRouteStore.clearPoints(context, "staff_a")
        assertTrue(DrivingRouteStore.readPoints(context, "staff_a").isEmpty())
        assertEquals(1, DrivingRouteStore.readPoints(context, "staff_b").size)

        DrivingRouteStore.clearAllPoints(context)
        assertTrue(DrivingRouteStore.readPoints(context, "staff_b").isEmpty())
    }

    @Test
    fun `gps disabled alerts card confirms before clearing logs`() {
        var cleared = false
        val alert = CustomerNotification(
            id = "gps_1",
            type = "GPS_DISABLED_ALERT",
            title = "GPS Turned Off",
            message = "Anil disabled GPS during shift",
            createdBy = "staff_anil",
            createdAt = Timestamp(1_766_000_000L, 0),
            read = false
        )

        composeRule.setContent {
            HighwayEyeTheme {
                AdminGpsDisabledAlertsCard(
                    gpsDisabledAlerts = listOf(alert),
                    onMarkAlertRead = {},
                    onClearLogs = { cleared = true }
                )
            }
        }

        composeRule.onNodeWithTag("clear_gps_disabled_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(cleared)

        composeRule.onNodeWithTag("confirm_clear_gps_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(cleared)
    }

    @Test
    fun `overspeed alerts card confirms before clearing logs`() {
        var cleared = false
        val alert = CustomerNotification(
            id = "spd_1",
            type = "SPEED_ALERT",
            title = "Overspeed Alert",
            message = "Anil reached 82 km/h",
            createdBy = "staff_anil",
            createdAt = Timestamp(1_766_000_000L, 0),
            read = false
        )
        val shift = AttendanceRecord(
            id = "att_spd_1",
            userId = "staff_anil",
            employeeId = "EMP-001",
            employeeName = "Anil",
            dateKey = "2026-12-20",
            overspeedCount = 2,
            maxSpeedKmh = 82.0,
            lastSpeedKmh = 68.0
        )

        composeRule.setContent {
            HighwayEyeTheme {
                AdminOverspeedAlertsCard(
                    speedAlerts = listOf(alert),
                    overspeedShifts = listOf(shift),
                    onMarkAlertRead = {},
                    onClearLogs = { cleared = true }
                )
            }
        }

        composeRule.onNodeWithTag("clear_overspeed_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(cleared)

        composeRule.onNodeWithTag("confirm_clear_overspeed_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(cleared)
    }

    @Test
    fun `driving replay card confirms before clearing route logs`() {
        var cleared = false
        val staff = UserProfile(
            userId = "staff_anil",
            name = "Anil",
            email = "anil@example.com",
            role = "STAFF",
            active = true,
            employeeId = "EMP-001"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                AdminDrivingReplayCard(
                    staffUsers = listOf(staff),
                    selectedStaffUid = staff.userId,
                    onSelectStaff = {},
                    availableDates = emptyList(),
                    selectedDateFilter = null,
                    onSelectDateFilter = {},
                    routePoints = emptyList(),
                    replayPointIndex = 0,
                    onReplayIndexChange = {},
                    isReplaying = false,
                    onToggleReplay = {},
                    onResetReplay = {},
                    replaySpeedMultiplier = 1,
                    onCycleSpeedMultiplier = {},
                    overspeedThresholdKmh = 60,
                    onClearRouteLogs = { cleared = true }
                )
            }
        }

        composeRule.onNodeWithTag("clear_route_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(cleared)

        composeRule.onNodeWithTag("confirm_clear_route_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(cleared)
    }

    @Test
    fun `background overspeed card confirms before clearing overspeed logs`() {
        var cleared = false

        composeRule.setContent {
            HighwayEyeTheme {
                AdminBackgroundOverspeedCard(
                    speedAlertPolicy = SpeedAlertPolicy(speedAlertsEnabled = true, odometerTrackingEnabled = true),
                    standaloneSpeedGuardEnabled = true,
                    onToggleStandaloneSpeedGuard = {},
                    onSaveSpeedAlertPolicy = {},
                    onClearOverspeedLogs = { cleared = true },
                    overspeedLogCount = 3
                )
            }
        }

        composeRule.onNodeWithTag("clear_map_overspeed_logs_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(cleared)

        composeRule.onNodeWithTag("confirm_clear_map_overspeed_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(cleared)
    }
}
