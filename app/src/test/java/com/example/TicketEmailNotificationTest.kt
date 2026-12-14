package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.data.AiVoiceDecision
import com.example.data.CompanyConfig
import com.example.data.CustomerServiceCategory
import com.example.data.CustomerServiceTicket
import com.example.data.DomainAppLinkRouter
import com.example.data.MAIL_ID_SYNC_INTERVAL_MS
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.data.isSignInEmailLinkCandidate
import com.example.data.isValidMailLoginEmail
import com.example.ui.auth.AuthScreen
import com.example.ui.dashboard.CreatedTicketConfirmation
import com.example.ui.dashboard.runPeriodicMailIdSyncLoop
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.OfficeGeofenceSettingsScreen
import com.example.ui.modules.buildCustomerTicketMailBody
import com.example.ui.modules.buildCustomerTicketMailSubject
import com.example.ui.modules.buildCustomerTicketMailtoUri
import com.example.ui.modules.isValidSupportMailAddress
import com.example.ui.modules.parseScannedTicketQr
import com.example.ui.theme.HighwayEyeTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TicketEmailNotificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val adminProfile = UserProfile(
        id = "adm_1",
        userId = "adm_1",
        name = "Admin User",
        email = "admin@anamnetworks.com",
        phone = "9876543210",
        role = "ADMIN",
        employeeId = "ADM-01",
        active = true
    )

    private val customerProfile = UserProfile(
        id = "cust_1",
        userId = "cust_1",
        name = "Anita Sharma",
        email = "anita.sharma@example.com",
        phone = "9876501234",
        role = "CUSTOMER",
        employeeId = "CUST-101",
        active = true
    )

    private val staffProfile = UserProfile(
        id = "staff_1",
        userId = "staff_1",
        name = "Ravi Kumar",
        email = "ravi.staff@anamnetworks.com",
        phone = "9123456789",
        role = "STAFF",
        employeeId = "EMP-204",
        active = true
    )

    @Test
    fun `customer service ticket model preserves customerEmail field`() {
        val ticket = CustomerServiceTicket(
            id = "tk_10",
            ticketNumber = "HEN-2026-00010",
            customerName = "Anita Sharma",
            customerMobile = "9876501234",
            customerEmail = "anita.sharma@example.com",
            category = "Internet not working",
            status = "AVAILABLE"
        )
        assertEquals("anita.sharma@example.com", ticket.customerEmail)
        assertEquals("", CustomerServiceTicket().customerEmail)
    }

    @Test
    fun `mail ticket qr uri builds valid mailto payload and parses back via qr scanner`() {
        assertTrue(isValidSupportMailAddress("admin@anamnetworks.com"))
        assertFalse(isValidSupportMailAddress("invalid-email"))

        val subject = buildCustomerTicketMailSubject("HIGHWAY EYE NETWORK", CustomerServiceCategory.FIBER_CABLE_CUT.label)
        val body = buildCustomerTicketMailBody(
            companyName = "HIGHWAY EYE NETWORK",
            customerName = "Anita Sharma",
            customerId = "CUST-101",
            customerMobile = "9876501234",
            customerEmail = "anita.sharma@example.com",
            category = CustomerServiceCategory.FIBER_CABLE_CUT.label,
            address = "Sector 15 Noida",
            description = "Fiber cut outside gate"
        )
        val mailtoUri = buildCustomerTicketMailtoUri("support@anamnetworks.com", subject, body)
        assertTrue(mailtoUri.startsWith("mailto:support@anamnetworks.com?subject="))

        val parsed = parseScannedTicketQr(mailtoUri)
        assertTrue(parsed.isMailtoUrl)
        assertEquals("support@anamnetworks.com", parsed.supportEmail)
        assertEquals(CustomerServiceCategory.FIBER_CABLE_CUT, parsed.category)
        assertTrue(parsed.complaintText.contains("Fiber cut outside gate"))
    }

    @Test
    fun `customer portal pre-fills registered email and renders ticket confirmation banner with Ticket ID`() {
        var confirmation by mutableStateOf<CreatedTicketConfirmation?>(
            CreatedTicketConfirmation(
                ticketNumber = "HEN-2026-00991",
                customerEmail = "anita.sharma@example.com",
                category = "Fiber cable cut"
            )
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = emptyList(),
                    staffMembers = emptyList(),
                    aiState = UiState.Success(
                        AiVoiceDecision("", "", "", false, false, false, "")
                    ),
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onStartOpeningVoicePrompt = { _, _ -> "" },
                    onEvaluateVoice = { _, _, _, _ -> },
                    onDirectDtmf = { _, _, _, _, _, _, _ -> },
                    onSubmitSatisfaction = { _, _, _ -> },
                    onStopVoice = {},
                    onFeedback = {},
                    lastCreatedTicketConfirmation = confirmation,
                    onDismissCreatedTicketConfirmation = { confirmation = null }
                )
            }
        }

        composeRule.onNodeWithTag("created_ticket_confirmation_card").assertIsDisplayed()
        composeRule.onNodeWithText("Ticket Registered: HEN-2026-00991").assertIsDisplayed()
        composeRule.onNodeWithText("Admin Alert Email: Queued for admin@anamnetworks.com").assertIsDisplayed()
        composeRule.onNodeWithText("Customer Confirmation Email: Queued for anita.sharma@example.com").assertIsDisplayed()
        composeRule.onNodeWithText("Staff Ticket Emails: Disabled").assertIsDisplayed()

        composeRule.onNodeWithTag("dismiss_created_ticket_confirmation_button").performClick()
        assertNull(confirmation)

        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performClick()
        composeRule.onNodeWithTag("service_ticket_customer_email_input")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("anita.sharma@example.com")
    }

    @Test
    fun `customer can open Mail Ticket QR dialog with read-only official mail ID`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = emptyList(),
                    staffMembers = emptyList(),
                    aiState = UiState.Success(AiVoiceDecision("", "", "", false, false, false, "")),
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onStartOpeningVoicePrompt = { _, _ -> "" },
                    onEvaluateVoice = { _, _, _, _ -> },
                    onDirectDtmf = { _, _, _, _, _, _, _ -> },
                    onSubmitSatisfaction = { _, _, _ -> },
                    onStopVoice = {},
                    onFeedback = {},
                    supportEmail = "admin@anamnetworks.com",
                    mailTicketEnabled = true
                )
            }
        }

        composeRule.onNodeWithTag("service_desk_mail_qr_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("mail_ticket_qr_image").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Official Support Mail: admin@anamnetworks.com").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mail_qr_admin_email_input").assertDoesNotExist()
        composeRule.onNodeWithTag("mail_qr_send_email_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `admin can change support mail id toggle mail option and open Mail Ticket QR`() {
        var savedEmail = ""
        var savedMailEnabled = true
        var savedCustMailEnabled = true

        composeRule.setContent {
            HighwayEyeTheme {
                OfficeGeofenceSettingsScreen(
                    companyConfig = CompanyConfig(
                        companyName = "HIGHWAY EYE NETWORK",
                        supportEmail = "admin@anamnetworks.com",
                        mailTicketEnabled = true,
                        customerConfirmationMailEnabled = true
                    ),
                    offices = emptyList(),
                    auditLogs = emptyList(),
                    isBusy = false,
                    onSaveCompanyConfig = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSaveOfficeConfig = { _, _, _, _, _, _ -> },
                    onFeedback = {},
                    onSaveMailSettings = { email, mailOn, custOn ->
                        savedEmail = email
                        savedMailEnabled = mailOn
                        savedCustMailEnabled = custOn
                    }
                )
            }
        }

        composeRule.onNodeWithTag("admin_mail_settings_card").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_support_email_input").performTextClearance()
        composeRule.onNodeWithTag("admin_support_email_input").performTextInput("helpdesk@anamnetworks.com")
        composeRule.onNodeWithTag("admin_mail_option_switch").performClick()
        composeRule.onNodeWithTag("admin_save_mail_settings_button").performClick()

        assertEquals("helpdesk@anamnetworks.com", savedEmail)
        assertFalse(savedMailEnabled)
        assertTrue(savedCustMailEnabled)

        composeRule.onNodeWithTag("admin_generate_mail_qr_button").performClick()
        composeRule.onNodeWithTag("mail_ticket_qr_image").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mail_qr_admin_email_input").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `staff raising on-site ticket can enter optional customer email`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = emptyList(),
                    staffMembers = listOf(staffProfile),
                    aiState = UiState.Success(
                        AiVoiceDecision("", "", "", false, false, false, "")
                    ),
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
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

        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performClick()
        composeRule.onNodeWithTag("service_ticket_customer_email_input")
            .performScrollTo()
            .performTextInput("walkin.customer@example.com")
        composeRule.onNodeWithTag("service_ticket_customer_email_input")
            .assertTextContains("walkin.customer@example.com")
    }

    @Test
    fun `mail id periodic sync runs every 15 seconds and updates synced email`() = runTest {
        assertEquals(15_000L, MAIL_ID_SYNC_INTERVAL_MS)

        val remoteMails = listOf(
            "admin@anamnetworks.com",
            "noc-desk@anamnetworks.com",
            "priority-mail@anamnetworks.com"
        )
        var callCount = 0
        val syncedEmails = mutableListOf<String>()

        val job = launch {
            runPeriodicMailIdSyncLoop(
                intervalMs = MAIL_ID_SYNC_INTERVAL_MS,
                fetchConfig = {
                    val idx = callCount.coerceAtMost(remoteMails.lastIndex)
                    callCount++
                    Result.success(CompanyConfig(supportEmail = remoteMails[idx]))
                },
                onSynced = { cfg -> syncedEmails += cfg.supportEmail }
            )
        }

        runCurrent()
        assertEquals(listOf("admin@anamnetworks.com"), syncedEmails)

        advanceTimeBy(14_999L)
        runCurrent()
        assertEquals(1, syncedEmails.size)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(listOf("admin@anamnetworks.com", "noc-desk@anamnetworks.com"), syncedEmails)

        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(
            listOf("admin@anamnetworks.com", "noc-desk@anamnetworks.com", "priority-mail@anamnetworks.com"),
            syncedEmails
        )

        job.cancel()
    }

    @Test
    fun `admin settings displays 15s mail sync status updates mail id on sync and supports Sync Now`() {
        var configState by mutableStateOf(
            CompanyConfig(
                companyName = "HIGHWAY EYE NETWORK",
                supportEmail = "admin@anamnetworks.com"
            )
        )
        var manualSyncTriggered = false

        composeRule.setContent {
            HighwayEyeTheme {
                OfficeGeofenceSettingsScreen(
                    companyConfig = configState,
                    offices = emptyList(),
                    auditLogs = emptyList(),
                    isBusy = false,
                    onSaveCompanyConfig = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSaveOfficeConfig = { _, _, _, _, _, _ -> },
                    onFeedback = {},
                    lastMailSyncAtMs = 1_765_620_000_000L,
                    onSyncMailNow = {
                        manualSyncTriggered = true
                        configState = configState.copy(supportEmail = "synced15s@anamnetworks.com")
                    }
                )
            }
        }

        composeRule.onNodeWithTag("admin_mail_sync_status_text")
            .assertIsDisplayed()
            .assertTextContains("Every 15s", substring = true)

        composeRule.onNodeWithTag("admin_sync_mail_now_button").performClick()
        assertTrue(manualSyncTriggered)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_support_email_input")
            .assertTextContains("synced15s@anamnetworks.com")
    }

    @Test
    fun `mail login helpers validate email and recognize email-link deep link routes`() {
        assertTrue(isValidMailLoginEmail("anita.sharma@example.com"))
        assertFalse(isValidMailLoginEmail("bad-email"))

        val emailLink = "https://www.anamnetworks.com/auth/email-link?mode=signIn&oobCode=test-oob-123"
        assertTrue(isSignInEmailLinkCandidate(emailLink))
        assertEquals("EMAIL_LINK_AUTH", DomainAppLinkRouter.resolveRouteFromRawQr(emailLink))
    }

    @Test
    fun `auth screen renders passwordless mail login input send button and paste link controls`() {
        var selectedRole by mutableStateOf(UserRole.CUSTOMER)
        composeRule.setContent {
            HighwayEyeTheme {
                AuthScreen(
                    selectedRole = selectedRole,
                    onRoleSelected = { selectedRole = it },
                    onAuthSuccess = {}
                )
            }
        }

        composeRule.onNodeWithTag("mail_login_email_input")
            .performScrollTo()
            .assertIsDisplayed()
            .performTextInput("anita.sharma@example.com")
        composeRule.onNodeWithTag("send_mail_login_link_button")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_paste_mail_link_button")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("mail_login_link_input")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("complete_mail_login_button")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `customer service desk renders merged customer email ticket and syncs mail ticket from QR dialog`() {
        var syncedSubject = ""
        var syncedEmail = ""
        val emailTicket = CustomerServiceTicket(
            id = "tk_email_1",
            ticketNumber = "HEN-2026-EM0007",
            customerUid = "MAIL_SYNTHETIC_1",
            customerName = "Anita Sharma",
            customerEmail = "anita.sharma@example.com",
            senderEmail = "anita.sharma@example.com",
            emailSubject = "New Service Ticket – Fiber cable cut",
            sourceChannel = "EMAIL",
            category = "Fiber cable cut",
            description = "Reported via email to admin@anamnetworks.com",
            address = "Sector 15 Noida",
            status = "AVAILABLE"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = listOf(emailTicket),
                    staffMembers = emptyList(),
                    aiState = UiState.Success(AiVoiceDecision("", "", "", false, false, false, "")),
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onStartOpeningVoicePrompt = { _, _ -> "" },
                    onEvaluateVoice = { _, _, _, _ -> },
                    onDirectDtmf = { _, _, _, _, _, _, _ -> },
                    onSubmitSatisfaction = { _, _, _ -> },
                    onStopVoice = {},
                    onFeedback = {},
                    onCreateEmailSyncedTicket = { _, _, cEmail, _, _, _, subject ->
                        syncedEmail = cEmail
                        syncedSubject = subject
                    }
                )
            }
        }

        composeRule.onNodeWithTag("customer_mail_merge_banner").assertIsDisplayed()
        composeRule.onNodeWithText("HEN-2026-EM0007").assertIsDisplayed()
        composeRule.onNodeWithText("VIA EMAIL").assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_email_merge_info_HEN-2026-EM0007").assertIsDisplayed()

        composeRule.onNodeWithTag("service_desk_mail_qr_button").performClick()
        composeRule.onNodeWithTag("mail_qr_send_and_sync_button")
            .performScrollTo()
            .performClick()

        assertEquals("anita.sharma@example.com", syncedEmail)
        assertTrue(syncedSubject.contains("New Service Ticket"))
    }
}
