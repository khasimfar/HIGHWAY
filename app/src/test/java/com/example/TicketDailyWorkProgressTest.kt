package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.CustomerServiceTicket
import com.example.data.ServiceCompletionPdfExporter
import com.example.data.ServiceTicket
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.TicketsScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TicketDailyWorkProgressTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val staffProfile = UserProfile(
        userId = "staff_1",
        name = "Ravi Kumar",
        email = "ravi@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-101"
    )

    @Test
    fun `service desk renders partial completion status daily logs and daily photo dialog`() {
        val ticket = CustomerServiceTicket(
            id = "st_daily_1",
            ticketNumber = "HEN-2026-00421",
            customerUid = "cust_1",
            customerName = "Anam Fiber Client",
            address = "Sector 14, Highway Corridor",
            category = "Fiber cable cut",
            description = "Backbone splicing across 3 poles",
            photoUri1 = "/tmp/c1.jpg",
            photoUri2 = "/tmp/c2.jpg",
            beforePhotoUri1 = "/tmp/b1.jpg",
            assignedStaffUid = "staff_1",
            assignedStaffName = "Ravi Kumar",
            priority = "HIGH",
            status = "PARTIALLY_COMPLETED",
            dailyWorkPhotoUris = listOf("/tmp/d1.jpg", "/tmp/d2.jpg"),
            dailyWorkLogs = listOf(
                "[2026-12-12 17:30] Ravi Kumar (PARTIALLY_COMPLETED): Trenching completed, splicing tomorrow — 2 photo(s)"
            ),
            dailyWorkNotes = "Trenching completed, splicing tomorrow"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(ticket),
                    staffMembers = listOf(staffProfile),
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

        composeRule.onNodeWithText("PARTIALLY COMPLETED").assertIsDisplayed()
        composeRule.onNodeWithText("Daily: 2", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("daily_work_logs_card_HEN-2026-00421").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("after_photos_sign_button_HEN-2026-00421").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("daily_work_upload_button_HEN-2026-00421").performScrollTo().performClick()

        composeRule.onNodeWithTag("daily_work_status_partial_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_work_status_in_progress_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_work_note_input").performTextInput("Completed pole #2 joint")
        composeRule.onNodeWithTag("daily_work_camera_button").assertIsDisplayed()
        composeRule.onNodeWithTag("submit_daily_work_button").assertIsDisplayed()
    }

    @Test
    fun `pdf photo collector includes daily work progress photos alongside before and after`() {
        val ticket = CustomerServiceTicket(
            id = "st_pdf_1",
            ticketNumber = "HEN-2026-00422",
            photoUri1 = "/tmp/comp1.jpg",
            beforePhotoUri1 = "/tmp/before1.jpg",
            dailyWorkPhotoUris = listOf("/tmp/day1.jpg", "/tmp/day2.jpg"),
            completionPhotoUris = listOf("/tmp/after1.jpg", "/tmp/after2.jpg")
        )

        val attachments = ServiceCompletionPdfExporter.collectAllTicketPhotos(ticket)
        assertEquals(6, attachments.size)
        assertTrue(attachments.any { it.stage == "Daily Work" && it.uriOrPath == "/tmp/day1.jpg" })
        assertTrue(attachments.any { it.stage == "Daily Work" && it.uriOrPath == "/tmp/day2.jpg" })
    }

    @Test
    fun `legacy field tickets screen displays daily work progress and opens daily upload dialog`() {
        val legacyTicket = ServiceTicket(
            id = "tkt_daily_9",
            customerId = "cust_9",
            customerName = "Toll Plaza",
            employeeId = "staff_1",
            assigneeName = "Ravi Kumar",
            category = "FIBER_CUT",
            title = "NH44 Pole Splicing",
            description = "Multi-day backbone repair",
            status = "PARTIALLY_COMPLETED",
            photoUri1 = "/tmp/r1.jpg",
            photoUri2 = "/tmp/r2.jpg",
            dailyWorkPhotoUris = listOf("/tmp/ld1.jpg", "/tmp/ld2.jpg"),
            dailyWorkLogs = listOf("[2026-12-12 18:00] Ravi Kumar (PARTIALLY_COMPLETED): Day 1 jointing done")
        )

        composeRule.setContent {
            HighwayEyeTheme {
                TicketsScreen(
                    profile = staffProfile,
                    tickets = listOf(legacyTicket),
                    staffMembers = listOf(staffProfile),
                    isSubmitting = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onUpdateStatus = { _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithText("PARTIALLY COMPLETED").assertIsDisplayed()
        composeRule.onNodeWithText("Daily: 2/30", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_daily_logs_tkt_daily_9").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_daily_work_button_tkt_daily_9").performScrollTo().performClick()

        composeRule.onNodeWithTag("legacy_daily_work_status_partial_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("legacy_daily_work_note_input").performTextInput("Remaining OTDR check tomorrow")
        composeRule.onNodeWithTag("legacy_daily_work_camera_button").assertIsDisplayed()
        composeRule.onNodeWithTag("legacy_daily_work_submit_button").assertIsDisplayed()
    }
}
