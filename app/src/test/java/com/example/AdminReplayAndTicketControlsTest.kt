package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.CustomerServiceTicket
import com.example.data.SpeedAlertPolicy
import com.example.data.StaffLocationRecord
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.location.DrivingRoutePoint
import com.example.location.DrivingRouteReplayBuilder
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.FieldMapScreen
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
class AdminReplayAndTicketControlsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val adminProfile = UserProfile(
        userId = "admin_1",
        name = "Admin Owner",
        email = "admin@anamnetworks.com",
        role = "ADMIN",
        active = true,
        employeeId = "ADM-001"
    )

    private val staffProfile = UserProfile(
        userId = "staff_anil",
        name = "Anil",
        email = "anil@example.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-001"
    )

    @Test
    fun `route replay builder merges attendance locations and overspeed alert GPS points`() {
        val baseSec = 1_766_000_000L
        val baseMs = baseSec * 1000L
        val attendance = listOf(
            AttendanceRecord(
                id = "att_1",
                userId = staffProfile.userId,
                employeeId = staffProfile.employeeId,
                employeeName = staffProfile.name,
                dateKey = "2026-12-20",
                checkInLat = 17.3850,
                checkInLng = 78.4867,
                checkInTimeMs = baseMs,
                liveLatitude = 17.3920,
                liveLongitude = 78.4920,
                lastSpeedKmh = 42.0,
                gpsDistanceKm = 1.2,
                lastTelemetryAtMs = baseMs + 120_000L,
                status = "CHECKED_IN"
            )
        )
        val locations = listOf(
            StaffLocationRecord(
                id = staffProfile.userId,
                userId = staffProfile.userId,
                employeeName = staffProfile.name,
                latitude = 17.4050,
                longitude = 78.5050,
                speedKmh = 35.0,
                gpsDistanceKm = 3.5,
                timestampMs = baseMs + 240_000L,
                trackingActive = true
            )
        )
        val speedAlerts = listOf(
            CustomerNotification(
                id = "alert_1",
                type = "SPEED_ALERT",
                createdBy = staffProfile.userId,
                message = "Anil (EMP-001) crossed 60 km/h (ALERT) at 78.4 km/h. GPS: 17.39850, 78.49850 • Trip Odometer: 2.35 km.",
                createdAt = Timestamp(baseSec + 180L, 0)
            )
        )
        val recorded = listOf(
            DrivingRoutePoint(
                lat = 17.3880,
                lng = 78.4890,
                speedKmh = 28.0,
                timestampMs = baseMs + 60_000L,
                distanceKm = 0.5,
                label = "GPS",
                isOverspeed = false
            )
        )

        val points = DrivingRouteReplayBuilder.buildRoutePoints(
            staffUid = staffProfile.userId,
            dateFilter = null,
            recordedPoints = recorded,
            attendance = attendance,
            staffLocations = locations,
            speedAlerts = speedAlerts,
            overspeedThresholdKmh = 60
        )

        assertTrue(points.size >= 4)
        val overspeedPt = points.firstOrNull { it.isOverspeed }
        assertTrue(overspeedPt != null)
        assertEquals(17.39850, overspeedPt!!.lat, 0.0001)
        assertEquals(78.49850, overspeedPt.lng, 0.0001)
        assertEquals(78.4, overspeedPt.speedKmh, 0.1)
        assertEquals(2.35, overspeedPt.distanceKm, 0.01)
    }

    @Test
    fun `field map shows admin background overspeed and route replay controls and toggles policies`() {
        var bgToggled: Boolean? = null
        var savedPolicy: SpeedAlertPolicy? = null
        val nowMs = System.currentTimeMillis()
        val staffLocations = listOf(
            StaffLocationRecord(
                id = staffProfile.userId,
                userId = staffProfile.userId,
                employeeId = staffProfile.employeeId,
                employeeName = staffProfile.name,
                checkInLat = 17.3850,
                checkInLng = 78.4867,
                latitude = 17.4050,
                longitude = 78.5050,
                speedKmh = 72.0,
                gpsDistanceKm = 4.2,
                timestampMs = nowMs,
                trackingActive = true
            )
        )

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = emptyList(),
                    tickets = emptyList(),
                    attendance = emptyList(),
                    currentUserId = adminProfile.userId,
                    isAdmin = true,
                    staffLocations = staffLocations,
                    staffUsers = listOf(staffProfile),
                    speedAlertPolicy = SpeedAlertPolicy(speedAlertsEnabled = false, odometerTrackingEnabled = true),
                    onSaveSpeedAlertPolicy = { savedPolicy = it },
                    standaloneSpeedGuardEnabled = false,
                    onToggleStandaloneSpeedGuard = { bgToggled = it }
                )
            }
        }

        composeRule.onNodeWithTag("field_map_list")
            .performScrollToNode(hasTestTag("admin_background_overspeed_card"))
        composeRule.onNodeWithTag("admin_background_overspeed_card").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_background_mode_switch").performClick()
        assertEquals(true, bgToggled)

        composeRule.onNodeWithTag("admin_overspeed_enable_switch").performClick()
        assertEquals(true, savedPolicy?.speedAlertsEnabled)

        composeRule.onNodeWithTag("field_map_list")
            .performScrollToNode(hasTestTag("admin_driving_replay_card"))
        composeRule.onNodeWithTag("admin_driving_replay_card").assertIsDisplayed()
        composeRule.onNodeWithTag("replay_play_pause_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("replay_speed_button").performScrollTo().performClick()
    }

    @Test
    fun `admin can reopen edit work changes and delete service ticket with confirmation`() {
        var reopenedTicket: Pair<CustomerServiceTicket, String>? = null
        var editedWork: List<String>? = null
        var deletedTicket: CustomerServiceTicket? = null
        val closedTicket = CustomerServiceTicket(
            id = "st_admin_ctrl_1",
            ticketNumber = "HEN-9001",
            customerName = "Ramesh Babu",
            customerMobile = "9876543210",
            address = "Main Road, Hyd",
            category = "Fiber Cut",
            description = "Old fiber break",
            dailyWorkNotes = "Initial splice done",
            completionNotes = "Restored signal",
            resolutionRemarks = "Verified OK",
            status = "CLOSED",
            priority = "HIGH"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = adminProfile,
                    serviceTickets = listOf(closedTicket),
                    staffMembers = listOf(staffProfile),
                    aiState = UiState.Loading,
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onAdminReopenTicket = { t, reason -> reopenedTicket = t to reason },
                    onAdminEditTicketWork = { _, desc, daily, comp, rem ->
                        editedWork = listOf(desc, daily, comp, rem)
                    },
                    onAdminDeleteTicket = { deletedTicket = it },
                    onStartOpeningVoicePrompt = { _, _ -> "" },
                    onEvaluateVoice = { _, _, _, _ -> },
                    onDirectDtmf = { _, _, _, _, _, _, _ -> },
                    onSubmitSatisfaction = { _, _, _ -> },
                    onStopVoice = {},
                    onFeedback = {}
                )
            }
        }

        // 1. Reopen
        composeRule.onNodeWithTag("admin_reopen_ticket_HEN-9001").performScrollTo().performClick()
        composeRule.onNodeWithTag("reopen_ticket_reason_input").performTextInput("Recheck splice loss")
        composeRule.onNodeWithTag("confirm_reopen_ticket_button").performClick()
        assertEquals("HEN-9001", reopenedTicket?.first?.ticketNumber)
        assertEquals("Recheck splice loss", reopenedTicket?.second)

        // 2. Edit Work
        composeRule.onNodeWithTag("admin_edit_work_HEN-9001").performScrollTo().performClick()
        composeRule.onNodeWithTag("edit_work_completion_notes_input").performTextClearance()
        composeRule.onNodeWithTag("edit_work_completion_notes_input").performTextInput("Replaced connector & re-tested")
        composeRule.onNodeWithTag("confirm_edit_work_button").performClick()
        assertFalse(editedWork.isNullOrEmpty())
        assertEquals("Replaced connector & re-tested", editedWork!![2])

        // 3. Delete
        composeRule.onNodeWithTag("admin_delete_ticket_HEN-9001").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_delete_ticket_button").performClick()
        assertEquals("st_admin_ctrl_1", deletedTicket?.id)
    }
}
