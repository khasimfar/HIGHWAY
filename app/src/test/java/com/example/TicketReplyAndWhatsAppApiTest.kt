package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.data.CustomerServiceTicket
import com.example.data.TicketReplyEntry
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.WhatsAppConfig
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.theme.HighwayEyeTheme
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
class TicketReplyAndWhatsAppApiTest {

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

    private val accountsProfile = UserProfile(
        userId = "acc_1",
        name = "Meera Accounts",
        email = "accounts@anamnetworks.com",
        role = "ACCOUNTS",
        active = true,
        employeeId = "ACC-001"
    )

    private val adminProfile = UserProfile(
        userId = "admin_1",
        name = "Admin User",
        email = "admin@anamnetworks.com",
        role = "ADMIN",
        active = true,
        employeeId = "ADM-001"
    )

    private val staffProfile = UserProfile(
        userId = "tech_1",
        name = "Anil",
        email = "anil@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-001"
    )

    private val repliedTicket = CustomerServiceTicket(
        id = "t_reply_1",
        ticketNumber = "HEN-2026-0701",
        customerUid = customerProfile.userId,
        customerName = customerProfile.name,
        customerMobile = "9876543210",
        address = "Medak Main Road",
        category = "Internet Problem",
        description = "Broadband outage since morning",
        status = "OPEN",
        latestReplyMessage = "Team dispatched, arriving in 30 mins",
        latestReplyByName = "Meera Accounts",
        latestReplyByRole = "ACCOUNTS",
        latestReplyAt = "2026-12-25T05:30:00Z",
        replyHistory = listOf(
            TicketReplyEntry(
                message = "Ticket acknowledged by desk",
                sentByUid = "admin_1",
                sentByName = "Admin User",
                sentByRole = "ADMIN",
                sentAt = "2026-12-25T04:00:00Z",
                viaWhatsAppApi = false
            ),
            TicketReplyEntry(
                message = "Team dispatched, arriving in 30 mins",
                sentByUid = "acc_1",
                sentByName = "Meera Accounts",
                sentByRole = "ACCOUNTS",
                sentAt = "2026-12-25T05:30:00Z",
                viaWhatsAppApi = true
            )
        )
    )

    @Test
    fun `customer dashboard shows scrolling reply banner and opens reply history`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = listOf(repliedTicket),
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

        // Customer must not see reply action button
        composeRule.onNodeWithTag("reply_ticket_button_HEN-2026-0701").assertDoesNotExist()

        // Scrolling banner must be displayed at top of customer dashboard
        composeRule.onNodeWithTag("customer_reply_scrolling_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("customer_reply_marquee_text", useUnmergedTree = true).assertExists()

        // Latest reply strip on ticket card
        composeRule.onNodeWithTag("ticket_latest_reply_HEN-2026-0701").performScrollTo().assertIsDisplayed()

        // Tap scrolling banner opens TicketDetailHistoryDialog with reply history timeline
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("customer_reply_scrolling_banner"))
        composeRule.onNodeWithTag("customer_reply_scrolling_banner").performClick()
        composeRule.onNodeWithTag("detail_reply_history_header").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Admin / Accounts Replies (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_reply_history_item_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_reply_history_item_1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `accounts user sends reply with whatsapp business api enabled`() {
        var sentMessage = ""
        var sentViaWaApi = false
        var sentToken = ""

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = accountsProfile,
                    serviceTickets = listOf(repliedTicket),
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
                    waConfig = WhatsAppConfig(phoneNumberId = "1234567890", graphVersion = "v22.0"),
                    onReplyTicket = { _, message, viaWa, token ->
                        sentMessage = message
                        sentViaWaApi = viaWa
                        sentToken = token
                    }
                )
            }
        }

        composeRule.onNodeWithTag("reply_ticket_button_HEN-2026-0701").performScrollTo().performClick()
        composeRule.onNodeWithTag("ticket_reply_whatsapp_api_switch").assertIsOn()
        composeRule.onNodeWithTag("ticket_reply_input").performTextInput("Invoice confirmed, tech on the way.")
        composeRule.onNodeWithTag("ticket_reply_wa_token_input").performTextInput("EAAB_TEST_TOKEN")
        composeRule.onNodeWithTag("submit_ticket_reply_button").performClick()

        assertEquals("Invoice confirmed, tech on the way.", sentMessage)
        assertTrue(sentViaWaApi)
        assertEquals("EAAB_TEST_TOKEN", sentToken)
    }

    @Test
    fun `admin can toggle whatsapp business api off and staff cannot reply`() {
        var sentViaWaApi = true
        var sentMessage = ""

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = adminProfile,
                    serviceTickets = listOf(repliedTicket),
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
                    onReplyTicket = { _, message, viaWa, _ ->
                        sentMessage = message
                        sentViaWaApi = viaWa
                    }
                )
            }
        }

        composeRule.onNodeWithTag("reply_ticket_button_HEN-2026-0701").performScrollTo().performClick()
        composeRule.onNodeWithTag("ticket_reply_input").performScrollTo().performTextInput("Dashboard only update.")
        composeRule.onNodeWithTag("ticket_reply_whatsapp_api_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("submit_ticket_reply_button").performClick()

        assertEquals("Dashboard only update.", sentMessage)
        assertFalse(sentViaWaApi)
    }

    @Test
    fun `staff cannot see admin or accounts reply button`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(repliedTicket),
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
                    onReplyTicket = { _, _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("reply_ticket_button_HEN-2026-0701").assertDoesNotExist()
    }
}
