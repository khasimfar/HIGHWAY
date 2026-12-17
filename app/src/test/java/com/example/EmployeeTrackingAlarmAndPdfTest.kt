package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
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
import com.example.data.CustomerServiceTicket
import com.example.data.DashboardMetrics
import com.example.data.SHIFT_DURATION_MS
import com.example.data.ServiceCompletionPdfExporter
import com.example.data.StaffLocationRecord
import com.example.data.StaffRegistryEntry
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.isShiftAutoCheckoutDue
import com.example.location.GpsDisableAlertTracker
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderSoundPlayer
import com.example.ui.modules.AttendanceScreen
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.FieldMapScreen
import com.example.ui.modules.OverviewScreen
import com.example.ui.modules.StaffManagementScreen
import com.example.ui.theme.HighwayEyeTheme
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EmployeeTrackingAlarmAndPdfTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        ReminderSoundPlayer.stopAll()
    }

    @Test
    fun `gps disable alert tracker fires on disabled check-in and mid-shift toggle with debounce`() {
        val tracker = GpsDisableAlertTracker(cooldownMs = 300_000L)

        // GPS disabled right at check-in time -> alerts Admin immediately
        val atCheckIn = tracker.evaluate(
            shiftId = "shift_1",
            gpsEnabled = false,
            hasPermission = true,
            nowMs = 1_000L
        )
        assertNotNull(atCheckIn)
        assertTrue(atCheckIn!!.contains("GPS", ignoreCase = true))
        assertTrue(atCheckIn.contains("OFF", ignoreCase = true))

        // Immediate repeat check within cooldown -> debounced
        assertNull(
            tracker.evaluate(
                shiftId = "shift_1",
                gpsEnabled = false,
                hasPermission = true,
                nowMs = 5_000L
            )
        )

        // GPS turns back ON, then OFF again -> re-armed and fires immediately
        assertNull(
            tracker.evaluate(
                shiftId = "shift_1",
                gpsEnabled = true,
                hasPermission = true,
                nowMs = 10_000L
            )
        )
        val turnedOffMidShift = tracker.evaluate(
            shiftId = "shift_1",
            gpsEnabled = false,
            hasPermission = true,
            nowMs = 15_000L
        )
        assertNotNull(turnedOffMidShift)
    }

    @Test
    fun `8am alarm plays for 30 seconds max then auto stops`() {
        assertEquals(30_000L, ReminderSoundPlayer.ALARM_MAX_DURATION_MS)
        val context = ApplicationProvider.getApplicationContext<Context>()

        ReminderSoundPlayer.playAlarmSound(context = context, loop = true)
        assertTrue(ReminderSoundPlayer.isAlarmPlaying.value)
        assertEquals(30_000L, ReminderSoundPlayer.lastAutoStopDurationMs)

        // Advance Robolectric main looper by 29s -> still active
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(29))
        assertTrue(ReminderSoundPlayer.isAlarmPlaying.value)

        // Advance past 30s -> stops automatically
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertFalse(ReminderSoundPlayer.isAlarmPlaying.value)
    }

    @Test
    fun `shift auto checkout due after 10 hours and accepted shift does not impose 24h check-in lock`() {
        assertEquals(36_000_000L, SHIFT_DURATION_MS)
        assertFalse(isShiftAutoCheckoutDue(checkInTimeMs = 1_000L, nowMs = 1_000L + 35_999_999L))
        assertTrue(isShiftAutoCheckoutDue(checkInTimeMs = 1_000L, nowMs = 1_000L + 36_000_000L))

        val now = System.currentTimeMillis()
        val staff = UserProfile(
            id = "emp_1",
            userId = "emp_1",
            name = "Ravi Kumar",
            role = "STAFF",
            employeeId = "EMP-101",
            active = true
        )
        val completedAcceptedShift = AttendanceRecord(
            id = "att_prev",
            userId = "emp_1",
            employeeId = "EMP-101",
            employeeName = "Ravi Kumar",
            checkInTimeMs = now - 3_600_000L,
            checkOutTimeMs = now - 1_800_000L,
            status = "CHECKED_OUT",
            approvalStatus = "APPROVED"
        )

        var checkInTriggered = false
        composeRule.setContent {
            HighwayEyeTheme {
                AttendanceScreen(
                    profile = staff,
                    records = listOf(completedAcceptedShift),
                    isSubmitting = false,
                    onCheckIn = { _, _, _, _, _, _, _, _, _, _, _ -> checkInTriggered = true },
                    onCheckOut = { _, _, _, _, _, _ -> },
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("attendance_checkin_button"))
        composeRule.onNodeWithTag("attendance_checkin_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertTrue(checkInTriggered)
        composeRule.onNodeWithTag("attendance_shift_locked_banner").assertDoesNotExist()
    }

    @Test
    fun `customer ticket push notification helper identifies ticket alerts and excludes attendance alerts`() {
        assertTrue(ReminderAlarmReceiver.isCustomerTicketPushType("TICKET_NEW"))
        assertTrue(ReminderAlarmReceiver.isCustomerTicketPushType("TICKET_AVAILABLE"))
        assertTrue(ReminderAlarmReceiver.isCustomerTicketPushType("TICKET_REOPENED_URGENT"))
        assertTrue(ReminderAlarmReceiver.isCustomerTicketPushType("PORTAL_ALERT", ticketId = "tk_100"))
        assertFalse(ReminderAlarmReceiver.isCustomerTicketPushType("SPEED_ALERT", ticketId = "att_1"))
        assertFalse(ReminderAlarmReceiver.isCustomerTicketPushType("GPS_DISABLED_ALERT"))
        assertFalse(ReminderAlarmReceiver.isCustomerTicketPushType("ATTENDANCE_SITE_APPROVAL"))
    }

    @Test
    fun `clicking employee name in Overview triggers track callback`() {
        val admin = UserProfile(
            id = "admin1",
            userId = "admin1",
            name = "Admin Owner",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        val activeShift = AttendanceRecord(
            id = "att_emp1",
            userId = "emp_uid_1",
            employeeId = "EMP-101",
            employeeName = "Ravi Kumar",
            checkInTimeMs = System.currentTimeMillis() - 600_000L,
            checkInLat = 28.6200,
            checkInLng = 77.2200,
            liveLatitude = 28.6285,
            liveLongitude = 77.2295,
            lastSpeedKmh = 42.5,
            gpsDistanceKm = 4.2,
            status = "CHECKED_IN",
            approvalStatus = "APPROVED"
        )
        var trackedUid: String? = null

        composeRule.setContent {
            HighwayEyeTheme {
                OverviewScreen(
                    profile = admin,
                    metrics = DashboardMetrics(todayAttendance = 1),
                    attendance = listOf(activeShift),
                    tickets = emptyList(),
                    onOpenModule = {},
                    onOpenMap = {},
                    gpsDisabledAlerts = listOf(
                        CustomerNotification(
                            id = "notif_gps_1",
                            title = "GPS Disabled Alert: Ravi Kumar",
                            message = "Ravi Kumar disabled GPS at site",
                            type = "GPS_DISABLED_ALERT",
                            createdBy = "emp_uid_1",
                            read = false
                        )
                    ),
                    onTrackEmployeeLocation = { trackedUid = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("overview_gps_disabled_alerts_card"))
        composeRule.onNodeWithTag("overview_gps_disabled_alerts_card").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("overview_track_employee_emp_uid_1"))
        composeRule.onNodeWithTag("overview_track_employee_emp_uid_1")
            .assertIsDisplayed()
            .performClick()
        assertEquals("emp_uid_1", trackedUid)
    }

    @Test
    fun `FieldMapScreen focuses clicked employee and renders tracking banner`() {
        val admin = UserProfile(
            id = "admin1",
            userId = "admin1",
            name = "Admin Owner",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        val activeShift = AttendanceRecord(
            id = "att_emp1",
            userId = "emp_uid_1",
            employeeId = "EMP-101",
            employeeName = "Ravi Kumar",
            checkInTimeMs = System.currentTimeMillis() - 600_000L,
            checkInLat = 28.6200,
            checkInLng = 77.2200,
            liveLatitude = 28.6285,
            liveLongitude = 77.2295,
            lastSpeedKmh = 42.5,
            gpsDistanceKm = 4.2,
            status = "CHECKED_IN",
            approvalStatus = "APPROVED"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = emptyList(),
                    tickets = emptyList(),
                    attendance = listOf(activeShift),
                    currentUserId = admin.userId,
                    isAdmin = true,
                    staffLocations = listOf(
                        StaffLocationRecord(
                            id = "emp_uid_1",
                            userId = "emp_uid_1",
                            employeeId = "EMP-101",
                            employeeName = "Ravi Kumar",
                            latitude = 28.6285,
                            longitude = 77.2295,
                            speedKmh = 42.5,
                            gpsDistanceKm = 4.2,
                            timestampMs = System.currentTimeMillis(),
                            trackingActive = true
                        )
                    ),
                    focusedStaffUid = "emp_uid_1"
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("focused_employee_tracking_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Tracking: Ravi Kumar (EMP-101)").assertIsDisplayed()
    }

    @Test
    fun `clicking employee name in StaffManagementScreen navigates to track employee`() {
        var trackedFromStaff: String? = null
        composeRule.setContent {
            HighwayEyeTheme {
                StaffManagementScreen(
                    staffRegistry = listOf(
                        StaffRegistryEntry(
                            email = "suresh@gmail.com",
                            name = "Suresh Yadav",
                            employeeId = "EMP-202",
                            department = "Fiber",
                            claimedUid = "uid_suresh",
                            active = true
                        )
                    ),
                    users = listOf(
                        UserProfile(
                            id = "uid_suresh",
                            userId = "uid_suresh",
                            name = "Suresh Yadav",
                            email = "suresh@gmail.com",
                            role = "STAFF",
                            employeeId = "EMP-202",
                            active = true
                        )
                    ),
                    isSubmitting = false,
                    onRegisterStaff = { _, _, _, _, _ -> },
                    onToggleRegistryActive = { _, _ -> },
                    onToggleUserActive = { _, _ -> },
                    onRemoveStaffInvite = { _, _ -> },
                    onRemoveUser = { _, _ -> },
                    onTrackEmployeeLocation = { trackedFromStaff = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("registry_track_employee_EMP-202"))
        composeRule.onNodeWithTag("registry_track_employee_EMP-202").performClick()
        assertEquals("uid_suresh", trackedFromStaff)
    }

    @Test
    fun `AttendanceScreen shows GPS disabled alert card and tracks clicked employee`() {
        var trackedFromAttendance: String? = null
        composeRule.setContent {
            HighwayEyeTheme {
                AttendanceScreen(
                    profile = UserProfile(id = "adm", userId = "adm", name = "Admin", role = "ADMIN", employeeId = "ADM-1"),
                    records = listOf(
                        AttendanceRecord(
                            id = "att_202",
                            userId = "uid_suresh",
                            employeeId = "EMP-202",
                            employeeName = "Suresh Yadav",
                            checkInTimeMs = System.currentTimeMillis() - 1000L,
                            status = "CHECKED_IN",
                            approvalStatus = "PENDING"
                        )
                    ),
                    gpsDisabledAlerts = listOf(
                        CustomerNotification(
                            id = "gps_202",
                            title = "GPS Disabled Alert: Suresh Yadav",
                            message = "Suresh turned off GPS",
                            type = "GPS_DISABLED_ALERT",
                            createdBy = "uid_suresh"
                        )
                    ),
                    isSubmitting = false,
                    onCheckIn = { _, _, _, _, _, _, _, _, _, _, _ -> },
                    onCheckOut = { _, _, _, _, _, _ -> },
                    onTrackEmployeeLocation = { trackedFromAttendance = it },
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("admin_gps_disabled_alerts_card"))
        composeRule.onNodeWithTag("admin_gps_disabled_alerts_card").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("pending_track_employee_att_202"))
        composeRule.onNodeWithTag("pending_track_employee_att_202").performClick()
        assertEquals("uid_suresh", trackedFromAttendance)
    }

    @Test
    fun `customer can view service closure PDF with attached service photos and export valid PDF file`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photoFile = File(context.cacheDir, "test_service_after.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val customer = UserProfile(
            id = "cust_1",
            userId = "cust_1",
            name = "Meera Nair",
            role = "CUSTOMER",
            employeeId = "CUST-1",
            active = true
        )
        val ticket = CustomerServiceTicket(
            id = "tk_pdf_1",
            ticketNumber = "HEN-501",
            customerUid = "cust_1",
            customerName = "Meera Nair",
            address = "Sector 18 Noida",
            category = "Fiber Cut / Red LOS",
            description = "LOS blinking red",
            status = "COMPLETED",
            assignedStaffUid = "emp_1",
            assignedStaffName = "Ravi Kumar",
            beforePhotoUri1 = photoFile.absolutePath,
            completionPhotoUris = listOf(photoFile.absolutePath),
            completionNotes = "Spliced drop fiber and verified -18dBm",
            customerSignatureData = "0.10,0.20;0.80,0.60"
        )

        val pdfResult = ServiceCompletionPdfExporter.exportTicketPdfToCache(context, ticket)
        assertTrue(pdfResult.isSuccess)
        val pdfFile = pdfResult.getOrThrow()
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
        assertTrue(pdfFile.readBytes().take(5).toByteArray().decodeToString().startsWith("%PDF-"))

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customer,
                    serviceTickets = listOf(ticket),
                    staffMembers = emptyList(),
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

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("view_closure_pdf_HEN-501"))
        composeRule.onNodeWithTag("view_closure_pdf_HEN-501")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customer_pdf_preview_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Service Photos (2)")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_viewer_service_photo_0")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `admin can quick resolve web portal ticket via confirmation dialog`() {
        val admin = UserProfile(
            id = "adm1",
            userId = "adm1",
            name = "Admin Owner",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        val webTicket = CustomerServiceTicket(
            id = "tk_web_1",
            ticketNumber = "HEN-2026-0099",
            customerUid = "cust_web_1",
            customerName = "Anam Subscriber",
            customerMobile = "9876543210",
            address = "Plot 12, Main Market",
            category = "Internet not working",
            description = "LOS light red since morning",
            status = "NEW",
            sourceChannel = "WEB_PORTAL"
        )
        var resolvedTicketId = ""
        var resolvedNote = ""

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = admin,
                    serviceTickets = listOf(webTicket),
                    staffMembers = emptyList(),
                    aiState = UiState.Loading,
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onAdminQuickResolve = { tk, note ->
                        resolvedTicketId = tk.id
                        resolvedNote = note
                    },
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

        composeRule.onNodeWithTag("quick_resolve_ticket_HEN-2026-0099")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Close Ticket (Anam Subscriber)").assertIsDisplayed()
        composeRule.onNodeWithText("Mark 'Internet not working' issue as RESOLVED?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_quick_resolve_ticket_button").performClick()

        assertEquals("tk_web_1", resolvedTicketId)
        assertTrue(resolvedNote.isNotBlank())
    }
}
