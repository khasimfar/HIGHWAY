package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.data.CustomerServiceTicket
import com.example.data.DashboardMetrics
import com.example.data.UserProfile
import com.example.data.WhatsAppApiHealth
import com.example.data.WhatsAppConfig
import com.example.data.WhatsAppRepository
import com.example.ui.modules.AppModule
import com.example.ui.modules.OverviewScreen
import com.example.ui.modules.WhatsAppBusinessTicketScreen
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
class WhatsAppBusinessTicketTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `removed modules are absent from AppModule and WHATSAPP_BUSINESS_TICKET is present`() {
        val names = AppModule.entries.map { it.name }.toSet()
        assertFalse(names.contains("WHATSAPP_HUB"))
        assertFalse(names.contains("RAILWIRE_ANP"))
        assertFalse(names.contains("RAILWIRE_LOGIN"))
        assertFalse(names.contains("RAILWIRE_SYNC"))
        assertFalse(names.contains("WHATSAPP_LOGIN"))
        assertTrue(names.contains("WHATSAPP_BUSINESS_TICKET"))
    }

    @Test
    fun `admin overview hides removed buttons and exposes WhatsApp Business Ticket`() {
        val admin = UserProfile(
            id = "admin1",
            userId = "admin1",
            name = "Admin User",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        var openedModule: AppModule? = null

        composeRule.setContent {
            HighwayEyeTheme {
                OverviewScreen(
                    profile = admin,
                    metrics = DashboardMetrics(),
                    attendance = emptyList(),
                    tickets = emptyList(),
                    onOpenModule = { openedModule = it },
                    onOpenMap = {}
                )
            }
        }
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithText("WhatsApp Cloud Hub").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("RailWire ANP Desk").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("RailWire ANP Login").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("RailWire Two-Way Sync").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("WhatsApp Web QR Login").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("overview_railwire_login_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("overview_whatsapp_login_button").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("overview_whatsapp_business_ticket_button").assertIsDisplayed().performClick()
        assertEquals(AppModule.WHATSAPP_BUSINESS_TICKET, openedModule)
    }

    @Test
    fun `customer overview shows Raise Service Ticket via WhatsApp Business card`() {
        val customer = UserProfile(
            id = "cust1",
            userId = "cust1",
            name = "Arjun Rao",
            phone = "9876543210",
            role = "CUSTOMER",
            employeeId = "CUST-101",
            active = true
        )
        var openedModule: AppModule? = null

        composeRule.setContent {
            HighwayEyeTheme {
                OverviewScreen(
                    profile = customer,
                    metrics = DashboardMetrics(),
                    attendance = emptyList(),
                    tickets = emptyList(),
                    onOpenModule = { openedModule = it },
                    onOpenMap = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customer_whatsapp_business_ticket_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(AppModule.WHATSAPP_BUSINESS_TICKET, openedModule)
    }

    @Test
    fun `WhatsAppBusinessTicketScreen submits service ticket with WhatsApp Business details`() {
        val customer = UserProfile(
            id = "cust1",
            userId = "cust1",
            name = "Arjun Rao",
            phone = "9876543210",
            role = "CUSTOMER",
            employeeId = "CUST-101",
            active = true
        )
        var capturedPhone = ""
        var capturedAddress = ""
        var capturedDescription = ""
        var capturedLaunch = false

        composeRule.setContent {
            HighwayEyeTheme {
                WhatsAppBusinessTicketScreen(
                    profile = customer,
                    companyName = "HIGHWAY EYE NETWORK",
                    whatsappSupportPhone = "919900112233",
                    waConfig = WhatsAppConfig(businessPhoneDisplay = "919900112233"),
                    serviceTickets = listOf(
                        CustomerServiceTicket(
                            id = "t1",
                            ticketNumber = "HEN-2026-WA0101",
                            customerName = "Arjun Rao",
                            customerMobile = "919876543210",
                            address = "NH44 Toll Plaza",
                            category = "Internet not working",
                            description = "LOS red light blinking",
                            status = "AVAILABLE",
                            sourceChannel = "WHATSAPP"
                        )
                    ),
                    staffMembers = emptyList(),
                    outboxJobs = emptyList(),
                    apiHealth = WhatsAppApiHealth(),
                    lastCreatedTicket = null,
                    isBusy = false,
                    onRaiseTicketByWhatsAppBusiness = { _, cPhone, _, addr, _, desc, _, _, _, _, _, launch ->
                        capturedPhone = cPhone
                        capturedAddress = addr
                        capturedDescription = desc
                        capturedLaunch = launch
                    },
                    onClearLastCreatedTicket = {},
                    onClaimTicket = {},
                    onBroadcastTicketToStaff = { _, _ -> },
                    onRetryOutboxJob = {},
                    onSaveBusinessNumber = {},
                    onSaveBusinessApiConfig = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onCheckApiHealth = {},
                    onSendBusinessApiMessage = { _, _, _, _, _, _, _, _, _ -> },
                    onOpenServiceDesk = {},
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("wa_biz_address_input").performScrollTo().performTextInput("Sector 12 Fiber Box")
        composeRule.onNodeWithTag("wa_biz_description_input").performScrollTo().performTextInput("Fiber down since morning")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wa_biz_raise_and_open_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()

        assertEquals("9876543210", capturedPhone)
        assertEquals("Sector 12 Fiber Box", capturedAddress)
        assertEquals("Fiber down since morning", capturedDescription)
        assertTrue(capturedLaunch)

        composeRule.onNodeWithTag("wa_biz_lazy_list")
            .performScrollToNode(hasTestTag("wa_biz_tab_ticket_queue"))
        composeRule.onNodeWithTag("wa_biz_tab_ticket_queue").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wa_biz_lazy_list")
            .performScrollToNode(hasTestTag("wa_biz_ticket_card_HEN-2026-WA0101"))
        composeRule.onNodeWithTag("wa_biz_ticket_card_HEN-2026-WA0101").assertIsDisplayed()
    }
}
