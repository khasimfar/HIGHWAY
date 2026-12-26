package com.example

import androidx.compose.ui.test.assertIsDisplayed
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
import com.example.data.ServiceChargePolicy
import com.example.data.StaffRegistryEntry
import com.example.data.SuperPhoneConfig
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.auth.AuthScreen
import com.example.ui.dashboard.CreatedTicketConfirmation
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.StaffManagementScreen
import com.example.ui.modules.SuperPhoneApiScreen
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
class TempStaffSuperPhoneAndBigChargesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val adminProfile = UserProfile(
        userId = "admin_1",
        name = "Admin User",
        email = "admin@anamnetworks.com",
        role = "ADMIN",
        active = true,
        employeeId = "ADM-001"
    )

    private val customerProfile = UserProfile(
        userId = "cust_1",
        name = "Suresh",
        email = "suresh@example.com",
        phone = "9876543210",
        role = "CUSTOMER",
        active = true,
        employeeId = "CUS-101"
    )

    @Test
    fun `temporary staff validity honors enabled flag and expiry timestamp`() {
        val nowMs = System.currentTimeMillis()
        val validTemp = StaffRegistryEntry(
            email = "temp@gmail.com",
            name = "Temp Tech",
            employeeId = "TMP-01",
            active = true,
            isTemporary = true,
            tempAccessEnabled = true,
            tempExpiresAtMs = nowMs + 3_600_000L
        )
        val expiredTemp = validTemp.copy(tempExpiresAtMs = nowMs - 10_000L)
        val loggedOutTemp = validTemp.copy(tempAccessEnabled = false)
        val regularStaff = StaffRegistryEntry(
            email = "reg@gmail.com",
            name = "Regular Tech",
            employeeId = "EMP-01",
            active = true,
            isTemporary = false
        )

        assertTrue(validTemp.isTempAccessCurrentlyValid(nowMs))
        assertFalse(expiredTemp.isTempAccessCurrentlyValid(nowMs))
        assertFalse(loggedOutTemp.isTempAccessCurrentlyValid(nowMs))
        assertTrue(regularStaff.isTempAccessCurrentlyValid(nowMs))
    }

    @Test
    fun `auth screen shows temporary staff chip under staff portal`() {
        composeRule.setContent {
            HighwayEyeTheme {
                AuthScreen(
                    selectedRole = UserRole.STAFF,
                    onRoleSelected = {},
                    onAuthSuccess = {}
                )
            }
        }

        composeRule.onNodeWithTag("staff_mode_temporary_chip").performScrollTo().performClick()
        composeRule.onNodeWithText("Temporary Staff Login:", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `admin can login logout and logout all temporary staff from staff management`() {
        var lastActionEmail = ""
        var lastEnableFlag: Boolean? = null
        var loggedOutAll = false
        val tempEntry = StaffRegistryEntry(
            email = "temp.helper@gmail.com",
            name = "Temp Helper",
            employeeId = "TMP-09",
            department = "CCTV",
            active = true,
            claimedUid = "uid_temp_9",
            isTemporary = true,
            tempAccessEnabled = true,
            tempExpiresAtMs = System.currentTimeMillis() + 7_200_000L
        )

        composeRule.setContent {
            HighwayEyeTheme {
                StaffManagementScreen(
                    staffRegistry = listOf(tempEntry),
                    users = emptyList(),
                    isSubmitting = false,
                    onRegisterStaff = { _, _, _, _, _ -> },
                    onToggleRegistryActive = { _, _ -> },
                    onToggleUserActive = { _, _ -> },
                    onRemoveStaffInvite = { _, _ -> },
                    onRemoveUser = { _, _ -> },
                    onSetTempLoginState = { email, _, enable, _, _ ->
                        lastActionEmail = email
                        lastEnableFlag = enable
                    },
                    onLogoutAllTempStaff = { loggedOutAll = true }
                )
            }
        }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("temp_staff_control_card"))
        composeRule.onNodeWithTag("temp_staff_control_card").assertIsDisplayed()
        composeRule.onNodeWithTag("temp_logout_disable_TMP-09").performScrollTo().performClick()
        assertEquals("temp.helper@gmail.com", lastActionEmail)
        assertEquals(false, lastEnableFlag)

        composeRule.onNodeWithTag("temp_login_enable_TMP-09").performScrollTo().performClick()
        assertEquals(true, lastEnableFlag)

        composeRule.onNodeWithTag("logout_all_temp_staff_button").performScrollTo().performClick()
        assertTrue(loggedOutAll)
    }

    @Test
    fun `super phone api screen enables config and dispatches call`() {
        var savedEnabled = false
        var calledPhone = ""

        composeRule.setContent {
            HighwayEyeTheme {
                SuperPhoneApiScreen(
                    profile = adminProfile,
                    config = SuperPhoneConfig(enabled = false, providerName = "Super Phone API"),
                    callLogs = emptyList(),
                    isBusy = false,
                    onSaveConfig = { enabled, _, _, _, _, _, _ -> savedEnabled = enabled },
                    onDispatchCall = { _, phone, _, _, _, _, _ -> calledPhone = phone },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("super_phone_enabled_switch"))
        composeRule.onNodeWithTag("super_phone_enabled_switch").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("save_super_phone_config_button"))
        composeRule.onNodeWithTag("save_super_phone_config_button").performClick()
        assertTrue(savedEnabled)

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("super_phone_call_phone_input"))
        composeRule.onNodeWithTag("super_phone_call_phone_input").performTextInput("9876543210")
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("dispatch_super_phone_call_button"))
        composeRule.onNodeWithTag("dispatch_super_phone_call_button").performClick()
        assertEquals("9876543210", calledPhone)
    }

    @Test
    fun `customer panel displays ticket charges in big letters on raise ticket and confirmation and card`() {
        val cctvTicket = CustomerServiceTicket(
            id = "t_cctv_big",
            ticketNumber = "HEN-2026-0901",
            customerUid = customerProfile.userId,
            customerName = customerProfile.name,
            customerMobile = "9876543210",
            address = "Medak Town",
            category = "CCTV Camera Offline",
            description = "Camera 2 offline",
            latitude = ServiceChargePolicy.MEDAK_HUB_LAT,
            longitude = ServiceChargePolicy.MEDAK_HUB_LNG,
            status = "OPEN"
        )
        val confirmEst = ServiceChargePolicy.estimateForTicket(
            category = "CCTV Camera Offline",
            latitude = ServiceChargePolicy.MEDAK_HUB_LAT,
            longitude = ServiceChargePolicy.MEDAK_HUB_LNG
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = listOf(cctvTicket),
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
                    onFeedback = {},
                    lastCreatedTicketConfirmation = CreatedTicketConfirmation(
                        ticketNumber = "HEN-2026-0902",
                        category = "CCTV Camera Offline",
                        chargeEstimate = confirmEst
                    )
                )
            }
        }

        // Big-letter charge headline shown on newly raised ticket confirmation card
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("created_ticket_charge_big_headline"))
        composeRule.onNodeWithTag("created_ticket_charge_big_headline").assertIsDisplayed()

        // Big-letter charge headline shown on existing customer ticket card
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("ticket_charge_HEN-2026-0901_big_headline"))
        composeRule.onNodeWithTag("ticket_charge_HEN-2026-0901_big_headline").assertIsDisplayed()

        // Open Raise Ticket form and verify big-letter charge display is visible
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("toggle_new_service_ticket_button"))
        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("create_ticket_charge_big_headline"))
        composeRule.onNodeWithTag("create_ticket_charge_big_headline").assertIsDisplayed()
    }
}
