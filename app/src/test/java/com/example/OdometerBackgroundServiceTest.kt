package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.location.Location
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.DashboardMetrics
import com.example.data.SpeedAlertPolicy
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.location.DutyOdometerProcessor
import com.example.location.LiveDutyTelemetryUi
import com.example.location.OdometerForegroundService
import com.example.location.OdometerTelemetryBus
import com.example.reminders.ReminderScheduler
import com.example.ui.modules.ActiveGpsOdometerCard
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.OverviewScreen
import com.example.ui.modules.TicketsScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OdometerBackgroundServiceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        OdometerTelemetryBus.reset()
    }

    @Test
    fun `duty odometer processor retains distance across background intervals and blocks mock GPS`() {
        val processor = DutyOdometerProcessor(
            shiftId = "shift_bg_1",
            shiftUserId = "staff_1",
            initialDistanceKm = 1.0,
            initialMaxSpeedKmh = 20.0
        )
        val policy = SpeedAlertPolicy(
            odometerTrackingEnabled = true,
            speedAlertsEnabled = true,
            steppedAlertsEnabled = true,
            step1WarningKmh = 50,
            step2AlertKmh = 60,
            step3CriticalKmh = 80
        )

        val loc1 = Location("gps").apply {
            latitude = 28.6139
            longitude = 77.2090
            accuracy = 15f
            speed = 12f
        }
        val out1 = processor.processLocation(loc1, policy, nowMs = 10_000L)
        assertTrue(out1.telemetry.hasGpsFix)
        assertEquals(1.0, out1.telemetry.gpsTripDistanceKm, 0.01)

        // Simulate 180s interval after pressing Home button with ~1 km travel
        val loc2 = Location("gps").apply {
            latitude = 28.6229
            longitude = 77.2090
            accuracy = 40f
            speed = 19.5f // ~70.2 km/h -> STEP 2 OVERSPEED
        }
        val out2 = processor.processLocation(loc2, policy, nowMs = 190_000L)
        assertTrue(out2.telemetry.gpsTripDistanceKm > 1.8)
        assertTrue(out2.shouldTriggerSpeedAlert)
        assertEquals("STEP 2 OVERSPEED", out2.alertTierLabel)

        // Mock location is blocked cleanly
        val mockLoc = Location("gps").apply {
            latitude = 28.9999
            longitude = 77.9999
            androidx.core.location.LocationCompat.setMock(this, true)
        }
        val outMock = processor.processLocation(mockLoc, policy, nowMs = 200_000L)
        assertTrue(outMock.telemetry.isMockDetected)
        assertEquals(0.0, outMock.telemetry.currentSpeedKmh, 0.001)
    }

    @Test
    fun `odometer foreground service starts in foreground updates telemetry bus in background and stops cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        val startIntent = Intent(app, OdometerForegroundService::class.java).apply {
            action = OdometerForegroundService.ACTION_START_OR_UPDATE
            putExtra(OdometerForegroundService.EXTRA_SHIFT_ID, "shift_fgs_1")
            putExtra(OdometerForegroundService.EXTRA_USER_ID, "uid_tech_1")
            putExtra(OdometerForegroundService.EXTRA_EMPLOYEE_ID, "EMP-11")
            putExtra(OdometerForegroundService.EXTRA_EMPLOYEE_NAME, "Amit Verma")
            putExtra(OdometerForegroundService.EXTRA_CHECKIN_LAT, 28.6100)
            putExtra(OdometerForegroundService.EXTRA_CHECKIN_LNG, 77.2100)
            putExtra(OdometerForegroundService.EXTRA_INITIAL_DISTANCE_KM, 2.5)
            putExtra(OdometerForegroundService.EXTRA_ODO_ENABLED, true)
        }

        val controller = Robolectric.buildService(OdometerForegroundService::class.java, startIntent)
        val service = controller.create().startCommand(0, 0).get()

        val shadowService = shadowOf(service)
        assertNotNull(shadowService.lastForegroundNotification)
        assertEquals(OdometerForegroundService.NOTIFICATION_ID, shadowService.lastForegroundNotificationId)
        assertTrue(OdometerTelemetryBus.isServiceRunning.value)
        assertTrue(OdometerTelemetryBus.state.value.isBackgroundServiceActive)

        // Simulate two GPS fixes while activity is in background (Home screen pressed)
        service.handleLocationUpdate(
            Location("gps").apply {
                latitude = 28.6100
                longitude = 77.2100
                accuracy = 10f
                speed = 10f
            }
        )
        Thread.sleep(900L)
        service.handleLocationUpdate(
            Location("gps").apply {
                latitude = 28.6145
                longitude = 77.2100
                accuracy = 12f
                speed = 12f
            }
        )

        val updated = OdometerTelemetryBus.state.value
        assertTrue(updated.isBackgroundServiceActive)
        assertTrue(updated.gpsTripDistanceKm > 2.8)
        assertTrue(updated.currentSpeedKmh > 40.0)

        // Stop tracking cleanly on check-out / notification stop action
        val stopIntent = Intent(app, OdometerForegroundService::class.java).apply {
            action = OdometerForegroundService.ACTION_STOP_TRACKING
        }
        service.onStartCommand(stopIntent, 0, 1)
        assertFalse(OdometerTelemetryBus.isServiceRunning.value)
        controller.destroy()
    }

    @Test
    fun `active odometer card shows BG GPS LIVE badge when background service is active`() {
        val activeShift = AttendanceRecord(
            id = "att_bg_1",
            userId = "uid_1",
            employeeId = "EMP-05",
            employeeName = "Rohan Das",
            checkInTimeMs = System.currentTimeMillis() - 600_000L,
            startOdometerKm = 1200L,
            gpsDistanceKm = 3.25,
            status = "CHECKED_IN",
            approvalStatus = "APPROVED"
        )
        val liveTelemetry = LiveDutyTelemetryUi(
            isTracking = true,
            isBackgroundServiceActive = true,
            hasLocationPermission = true,
            isGpsEnabled = true,
            hasGpsFix = true,
            liveLatitude = 28.6139,
            liveLongitude = 77.2090,
            currentSpeedKmh = 38.0,
            maxSpeedKmh = 48.0,
            gpsTripDistanceKm = 3.25
        )

        composeRule.setContent {
            HighwayEyeTheme {
                ActiveGpsOdometerCard(
                    activeShift = activeShift,
                    liveTelemetry = liveTelemetry,
                    onRequestLocationPermission = {},
                    speedAlertPolicy = SpeedAlertPolicy(steppedAlertsEnabled = false)
                )
            }
        }

        composeRule.onNodeWithText("BG GPS LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("Background GPS Odometer Active (Runs on Home screen)").assertIsDisplayed()
    }

    @Test
    fun `staff overview shows live odometer meter card upon employee login`() {
        val staff = UserProfile(
            id = "staff_1",
            userId = "staff_1",
            name = "Vikram Field Tech",
            role = "STAFF",
            employeeId = "EMP-22",
            active = true
        )
        val activeShift = AttendanceRecord(
            id = "att_staff_1",
            userId = "staff_1",
            employeeId = "EMP-22",
            employeeName = "Vikram Field Tech",
            checkInTimeMs = System.currentTimeMillis() - 600_000L,
            startOdometerKm = 1500L,
            gpsDistanceKm = 4.5,
            lastSpeedKmh = 44.0,
            status = "CHECKED_IN",
            approvalStatus = "APPROVED"
        )
        val telemetry = LiveDutyTelemetryUi(
            isTracking = true,
            isBackgroundServiceActive = true,
            hasLocationPermission = true,
            isGpsEnabled = true,
            hasGpsFix = true,
            currentSpeedKmh = 44.0,
            maxSpeedKmh = 52.0,
            gpsTripDistanceKm = 4.5
        )

        composeRule.setContent {
            HighwayEyeTheme {
                OverviewScreen(
                    profile = staff,
                    metrics = DashboardMetrics(todayAttendance = 1),
                    attendance = listOf(activeShift),
                    tickets = emptyList(),
                    onOpenModule = {},
                    onOpenMap = {},
                    liveTelemetry = telemetry
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overview_service_desk_quick_button").assertIsDisplayed()
        composeRule.onNodeWithText("On-Site Ticket").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("staff_overview_odometer_card"))
        composeRule.onNodeWithTag("staff_overview_odometer_card").assertIsDisplayed()
        composeRule.onNodeWithText("ACTIVE GPS ODOMETER METER").assertIsDisplayed()
        composeRule.onNodeWithText("BG GPS LIVE").assertIsDisplayed()
    }

    @Test
    fun `employee overspeed triggers push alert notification on device and admin overview card`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val startIntent = Intent(app, OdometerForegroundService::class.java).apply {
            action = OdometerForegroundService.ACTION_START_OR_UPDATE
            putExtra(OdometerForegroundService.EXTRA_SHIFT_ID, "shift_speed_1")
            putExtra(OdometerForegroundService.EXTRA_USER_ID, "uid_driver_1")
            putExtra(OdometerForegroundService.EXTRA_EMPLOYEE_ID, "EMP-09")
            putExtra(OdometerForegroundService.EXTRA_EMPLOYEE_NAME, "Suresh Driver")
            putExtra(OdometerForegroundService.EXTRA_CHECKIN_LAT, 28.6100)
            putExtra(OdometerForegroundService.EXTRA_CHECKIN_LNG, 77.2100)
            putExtra(OdometerForegroundService.EXTRA_ODO_ENABLED, true)
            putExtra(OdometerForegroundService.EXTRA_SPEED_ALERTS_ENABLED, true)
            putExtra(OdometerForegroundService.EXTRA_STEP2_KMH, 60)
        }
        val controller = Robolectric.buildService(OdometerForegroundService::class.java, startIntent)
        val service = controller.create().startCommand(0, 0).get()

        service.handleLocationUpdate(
            Location("gps").apply {
                latitude = 28.6150
                longitude = 77.2150
                accuracy = 10f
                speed = 25.0f // 90 km/h -> overspeed > 80 km/h
            }
        )

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val postedNotifications = shadowOf(nm).allNotifications
        assertTrue(
            "Expected overspeed push notification to be posted",
            postedNotifications.any {
                it.channelId == ReminderScheduler.CHANNEL_SPEED_ALERTS
            }
        )
        controller.destroy()

        val admin = UserProfile(
            id = "admin1",
            userId = "admin1",
            name = "Admin Owner",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        var trackedUid: String? = null
        composeRule.setContent {
            HighwayEyeTheme {
                OverviewScreen(
                    profile = admin,
                    metrics = DashboardMetrics(todayAttendance = 1),
                    attendance = emptyList(),
                    tickets = emptyList(),
                    onOpenModule = {},
                    onOpenMap = {},
                    speedAlerts = listOf(
                        CustomerNotification(
                            id = "speed_notif_1",
                            title = "STEP 3 CRITICAL Speed Alert: Suresh Driver (90 km/h)",
                            message = "Suresh Driver crossed 80 km/h",
                            type = "SPEED_ALERT",
                            createdBy = "uid_driver_1",
                            read = false
                        )
                    ),
                    onTrackEmployeeLocation = { trackedUid = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("overview_speed_alerts_card"))
        composeRule.onNodeWithTag("overview_speed_alerts_card").assertIsDisplayed()
        composeRule.onNodeWithTag("overview_speed_alert_track_speed_notif_1").performClick()
        assertEquals("uid_driver_1", trackedUid)
    }

    @Test
    fun `staff can open and fill self on-site ticket form on Service Desk and Tickets screen`() {
        val staff = UserProfile(
            id = "staff_onsite_1",
            userId = "staff_onsite_1",
            name = "Karan Fiber Tech",
            role = "STAFF",
            employeeId = "EMP-31",
            active = true
        )
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staff,
                    serviceTickets = emptyList(),
                    staffMembers = emptyList(),
                    hasActiveCheckIn = true,
                    aiState = UiState.Loading,
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onStartOpeningVoicePrompt = { _, _ -> "" },
                    onEvaluateVoice = { _, _, _, _ -> },
                    onDirectDtmf = { _, _, _, _, _, _, _ -> },
                    onSubmitSatisfaction = { _, _, _ -> },
                    onStopVoice = {},
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("toggle_new_service_ticket_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("service_ticket_customer_name_input"))
        composeRule.onNodeWithText("Raise On-Site Service Ticket").assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_customer_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_LOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_MEDIUM").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_HIGH").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_URGENT").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("submit_service_ticket_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `staff can raise on-site ticket in TicketsScreen`() {
        val staff = UserProfile(
            id = "staff_onsite_2",
            userId = "staff_onsite_2",
            name = "Arjun Line Tech",
            role = "STAFF",
            employeeId = "EMP-32",
            active = true
        )
        composeRule.setContent {
            HighwayEyeTheme {
                TicketsScreen(
                    profile = staff,
                    tickets = emptyList(),
                    staffMembers = emptyList(),
                    isSubmitting = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onUpdateStatus = { _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onClaimTicket = {},
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toggle_create_ticket_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ticket_customer_input").assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_title_input").assertIsDisplayed()
    }

    @Test
    fun `standalone background over 60kmph guard alerts without check-in and survives null START_STICKY restart`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val staff = UserProfile(
            id = "uid_guard_1",
            userId = "uid_guard_1",
            name = "Deepak Rider",
            role = "STAFF",
            employeeId = "EMP-44",
            active = true
        )
        val policy = SpeedAlertPolicy(
            odometerTrackingEnabled = true,
            speedAlertsEnabled = true,
            steppedAlertsEnabled = true,
            step1WarningKmh = 40,
            step2AlertKmh = 60,
            step3CriticalKmh = 80
        )

        assertTrue(OdometerForegroundService.startStandaloneSpeedGuard(app, staff, policy))
        val startedIntent = shadowOf(app).nextStartedService
        assertNotNull(startedIntent)

        val controller = Robolectric.buildService(OdometerForegroundService::class.java, startedIntent)
        val service = controller.create().startCommand(0, 0).get()
        assertTrue(OdometerTelemetryBus.isServiceRunning.value)

        // Simulate speed > 60 km/h (19.0 m/s = 68.4 km/h) while app is in background
        service.handleLocationUpdate(
            Location("gps").apply {
                latitude = 28.6100
                longitude = 77.2100
                accuracy = 10f
                speed = 19.0f
            }
        )

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(nm).allNotifications.any { it.channelId == ReminderScheduler.CHANNEL_SPEED_ALERTS })
        assertTrue(OdometerTelemetryBus.state.value.isOverspeed)
        controller.destroy()

        // Simulate OS restarting killed service via START_STICKY (null intent)
        val restartedController = Robolectric.buildService(OdometerForegroundService::class.java, null)
        restartedController.create().startCommand(0, 1).get()
        assertTrue(OdometerTelemetryBus.isServiceRunning.value)
        assertTrue(OdometerTelemetryBus.state.value.isBackgroundServiceActive)
        restartedController.destroy()
        OdometerForegroundService.stopTracking(app)
    }

    @Test
    fun `active odometer card shows standalone BG 60 guard badge and toggle without check-in`() {
        var toggledTo = true
        composeRule.setContent {
            HighwayEyeTheme {
                ActiveGpsOdometerCard(
                    activeShift = null,
                    liveTelemetry = LiveDutyTelemetryUi(
                        isTracking = true,
                        isBackgroundServiceActive = true,
                        hasLocationPermission = true,
                        isGpsEnabled = true,
                        hasGpsFix = true,
                        currentSpeedKmh = 64.5,
                        maxSpeedKmh = 64.5,
                        isOverspeed = false,
                        isStandaloneSpeedGuardActive = true
                    ),
                    onRequestLocationPermission = {},
                    speedAlertPolicy = SpeedAlertPolicy(step2AlertKmh = 60),
                    showBackgroundGuardToggle = true,
                    standaloneSpeedGuardEnabled = true,
                    onToggleStandaloneSpeedGuard = { toggledTo = it }
                )
            }
        }

        composeRule.onNodeWithTag("bg_speed_guard_switch").assertIsDisplayed().performClick()
        assertFalse(toggledTo)
    }
}
