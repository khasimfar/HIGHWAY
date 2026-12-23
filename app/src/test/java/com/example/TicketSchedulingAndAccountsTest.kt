package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.CustomerServiceTicket
import com.example.data.TicketAssignmentHistoryEntry
import com.example.data.TicketRescheduleHistoryEntry
import com.example.data.TicketScheduling
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.auth.AuthScreen
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TicketSchedulingAndAccountsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val customerProfile = UserProfile(
        userId = "cust_1",
        name = "Ravi Kumar",
        email = "ravi@example.com",
        phone = "9876543210",
        role = "CUSTOMER",
        active = true,
        employeeId = "CUST-101"
    )

    private val staffProfile = UserProfile(
        userId = "tech_anil",
        name = "Anil",
        email = "anil@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-001"
    )

    @Test
    fun `utc to ist conversion formats exact 5h30m offset`() {
        val utcIso = TicketScheduling.buildIsoUtcFromIst(
            year = 2026,
            monthZeroBased = Calendar.DECEMBER,
            dayOfMonth = 25,
            hourOfDay24 = 9,
            minute = 0
        )
        assertEquals("2026-12-25T03:30:00Z", utcIso)

        val endUtcIso = TicketScheduling.buildIsoUtcFromIst(
            year = 2026,
            monthZeroBased = Calendar.DECEMBER,
            dayOfMonth = 25,
            hourOfDay24 = 11,
            minute = 0
        )
        assertEquals("2026-12-25T05:30:00Z", endUtcIso)

        val istText = TicketScheduling.formatIstDateTime(utcIso)
        assertTrue("Expected IST formatted time, got: $istText", istText.contains("25 Dec 2026") && istText.contains("09:00 AM") && istText.endsWith("IST"))

        val windowText = TicketScheduling.formatScheduledWindowIst(utcIso, endUtcIso)
        assertTrue("Expected IST window, got: $windowText", windowText.contains("09:00 AM") && windowText.contains("11:00 AM") && windowText.endsWith("IST"))
    }

    @Test
    fun `conflict check detects overlaps and ignores adjacent closed or other techs`() {
        val activeTicket = CustomerServiceTicket(
            id = "t_active",
            ticketNumber = "HEN-2026-0001",
            assignedStaffUid = "tech_anil",
            assignedTechnicianId = "tech_anil",
            assignedStaffName = "Anil",
            scheduledStart = "2026-12-25T03:30:00Z", // 09:00 IST
            scheduledEnd = "2026-12-25T05:30:00Z",   // 11:00 IST
            status = "ASSIGNED"
        )
        val closedTicket = activeTicket.copy(
            id = "t_closed",
            ticketNumber = "HEN-2026-0002",
            status = "CLOSED"
        )
        val otherTechTicket = activeTicket.copy(
            id = "t_other",
            ticketNumber = "HEN-2026-0003",
            assignedStaffUid = "tech_adil",
            assignedTechnicianId = "tech_adil",
            assignedStaffName = "Adil"
        )
        val allTickets = listOf(activeTicket, closedTicket, otherTechTicket)

        // Overlapping window: 10:00–12:00 IST
        val conflicts = TicketScheduling.findSchedulingConflicts(
            tickets = allTickets,
            technicianId = "tech_anil",
            candidateStartUtc = "2026-12-25T04:30:00Z",
            candidateEndUtc = "2026-12-25T06:30:00Z"
        )
        assertEquals(listOf("HEN-2026-0001"), conflicts.map { it.ticketNumber })

        // Adjacent non-overlapping window: 11:00–13:00 IST
        val adjacent = TicketScheduling.findSchedulingConflicts(
            tickets = allTickets,
            technicianId = "tech_anil",
            candidateStartUtc = "2026-12-25T05:30:00Z",
            candidateEndUtc = "2026-12-25T07:30:00Z"
        )
        assertTrue(adjacent.isEmpty())

        // Excluding the same ticket while rescheduling should yield zero conflicts
        val selfExcluded = TicketScheduling.findSchedulingConflicts(
            tickets = allTickets,
            technicianId = "tech_anil",
            candidateStartUtc = "2026-12-25T03:30:00Z",
            candidateEndUtc = "2026-12-25T05:30:00Z",
            excludeTicketId = "t_active"
        )
        assertTrue(selfExcluded.isEmpty())
    }

    @Test
    fun `sortTicketsByVisitTime orders scheduled active before unscheduled and closed`() {
        val late = CustomerServiceTicket(
            id = "late",
            ticketNumber = "HEN-2026-0102",
            scheduledStart = "2026-12-25T08:30:00Z", // 14:00 IST
            status = "ASSIGNED"
        )
        val early = CustomerServiceTicket(
            id = "early",
            ticketNumber = "HEN-2026-0101",
            scheduledStart = "2026-12-25T03:30:00Z", // 09:00 IST
            status = "ASSIGNED"
        )
        val unscheduled = CustomerServiceTicket(
            id = "none",
            ticketNumber = "HEN-2026-0103",
            scheduledStart = "",
            status = "OPEN"
        )
        val closedEarlier = CustomerServiceTicket(
            id = "closed",
            ticketNumber = "HEN-2026-0100",
            scheduledStart = "2026-12-25T02:30:00Z",
            status = "CLOSED"
        )

        val sorted = TicketScheduling.sortTicketsByVisitTime(listOf(closedEarlier, unscheduled, late, early))
        assertEquals(
            listOf("HEN-2026-0101", "HEN-2026-0102", "HEN-2026-0103", "HEN-2026-0100"),
            sorted.map { it.ticketNumber }
        )
    }

    @Test
    fun `customer view displays assigned on ist and history dialog`() {
        val ticket = CustomerServiceTicket(
            id = "t1",
            ticketNumber = "HEN-2026-0501",
            customerUid = customerProfile.userId,
            customerName = customerProfile.name,
            address = "Main Road, Block B",
            category = "Internet Problem",
            description = "LOS red light blinking",
            preferredSlot = "25 Dec 2026 • 09:00–11:00",
            assignedStaffUid = "tech_anil",
            assignedTechnicianId = "tech_anil",
            assignedStaffName = "Anil",
            assignedAt = "2026-12-24T10:15:00Z",       // 03:45 PM IST
            scheduledStart = "2026-12-25T03:30:00Z",   // 09:00 AM IST
            scheduledEnd = "2026-12-25T05:30:00Z",     // 11:00 AM IST
            status = "RESCHEDULED",
            assignmentHistory = listOf(
                TicketAssignmentHistoryEntry(
                    technicianId = "tech_adil",
                    technicianName = "Adil",
                    assignedAt = "2026-12-24T05:00:00Z",
                    reason = "Initial assignment"
                ),
                TicketAssignmentHistoryEntry(
                    technicianId = "tech_anil",
                    technicianName = "Anil",
                    assignedAt = "2026-12-24T10:15:00Z",
                    reason = "Reassigned closer tech"
                )
            ),
            rescheduleHistory = listOf(
                TicketRescheduleHistoryEntry(
                    previousStart = "2026-12-24T08:30:00Z",
                    previousEnd = "2026-12-24T10:30:00Z",
                    newStart = "2026-12-25T03:30:00Z",
                    newEnd = "2026-12-25T05:30:00Z",
                    changedAt = "2026-12-24T10:15:00Z",
                    reason = "Customer requested morning"
                )
            )
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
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

        composeRule.onNodeWithTag("ticket_assigned_on_HEN-2026-0501").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_details_button_HEN-2026-0501").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_scheduled_visit_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_assigned_on_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Assignment History (2)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Reschedule History (1)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `technician view shows visit sort banner and check in button triggers callback`() {
        var checkedInTicketNumber = ""
        val ticket = CustomerServiceTicket(
            id = "t_tech",
            ticketNumber = "HEN-2026-0601",
            customerUid = customerProfile.userId,
            customerName = customerProfile.name,
            address = "Site A",
            category = "Internet Problem",
            description = "Fiber drop repair",
            assignedStaffUid = staffProfile.userId,
            assignedTechnicianId = staffProfile.userId,
            assignedStaffName = staffProfile.name,
            assignedAt = "2026-12-24T10:15:00Z",
            scheduledStart = "2026-12-25T03:30:00Z",
            scheduledEnd = "2026-12-25T05:30:00Z",
            status = "ASSIGNED"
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
                    onFeedback = {},
                    onTechCheckIn = { checkedInTicketNumber = it.ticketNumber }
                )
            }
        }

        composeRule.onNodeWithTag("staff_sorted_by_visit_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("tech_check_in_ticket_HEN-2026-0601").performScrollTo().performClick()
        assertEquals("HEN-2026-0601", checkedInTicketNumber)
    }

    @Test
    fun `auth screen shows accounts portal chip and selects accounts role`() {
        var selected by mutableStateOf(UserRole.STAFF)
        composeRule.setContent {
            HighwayEyeTheme {
                AuthScreen(
                    selectedRole = selected,
                    onRoleSelected = { selected = it },
                    onAuthSuccess = {}
                )
            }
        }

        composeRule.onNodeWithTag("role_chip_accounts").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(UserRole.ACCOUNTS, selected)
        composeRule.onNodeWithText("Accounts login uses Admin-authorized @gmail.com IDs and unlocks Billing & GST, Payments, Expenses, Salary & Payroll, Stock & Invoices.").assertIsDisplayed()
    }
}
