package com.example

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.CustomerQrDirectoryItem
import com.example.data.CustomerServiceCategory
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.ui.modules.QrAccessScreen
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
class CustomerQrPortalTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `customer portal qr urls resolve to CUSTOMER_QR_PORTAL`() {
        assertEquals(
            "CUSTOMER_QR_PORTAL",
            DomainAppLinkRouter.resolveRouteFromUri(
                Uri.parse("https://tickets.anamnetworks.com/customer.html?qt=abc123")
            )
        )
        assertEquals(
            "CUSTOMER_QR_PORTAL",
            DomainAppLinkRouter.resolveRouteFromUri(
                Uri.parse("https://tickets.anamnetworks.com/customer?qt=abc123")
            )
        )
        assertEquals(
            "CUSTOMER_QR_PORTAL",
            DomainAppLinkRouter.resolveRouteFromRawQr("https://tickets.anamnetworks.com/customer.html?qt=tok_999")
        )
        assertEquals(
            "CUSTOMER_QR_PORTAL",
            DomainAppLinkRouter.resolveRouteFromRawQr("tickets.anamnetworks.com/customer?qt=tok_999")
        )
    }

    @Test
    fun `all 7 customer portal complaint categories and 5 highlighted options map cleanly`() {
        assertEquals(CustomerServiceCategory.NEW_CCTV_INSTALLATION, CustomerServiceCategory.fromLabel("New CCTV Installation"))
        assertEquals(CustomerServiceCategory.NEW_INTERNET_CONNECTION, CustomerServiceCategory.fromLabel("New Internet Connection"))
        assertEquals(CustomerServiceCategory.SITE_VISIT_MAINTENANCE, CustomerServiceCategory.fromLabel("Site Visit & Maintenance"))
        assertEquals(CustomerServiceCategory.CAMERAS_PROBLEM, CustomerServiceCategory.fromLabel("Cameras Problem"))
        assertEquals(CustomerServiceCategory.INTERNET_PROBLEM, CustomerServiceCategory.fromLabel("Internet Problem"))
        assertEquals(5, CustomerServiceCategory.HIGHLIGHTED_CATEGORIES.size)
        assertEquals(CustomerServiceCategory.INTERNET_NOT_WORKING, CustomerServiceCategory.fromLabel("Internet Not Working"))
        assertEquals(CustomerServiceCategory.SLOW_INTERNET, CustomerServiceCategory.fromLabel("Slow Internet"))
        assertEquals(CustomerServiceCategory.FREQUENT_DISCONNECTION, CustomerServiceCategory.fromLabel("Frequent Disconnection"))
        assertEquals(CustomerServiceCategory.ROUTER_PROBLEM, CustomerServiceCategory.fromLabel("Router Problem"))
        assertEquals(CustomerServiceCategory.FIBER_CABLE_CUT, CustomerServiceCategory.fromLabel("Fiber Cable Damage"))
        assertEquals(CustomerServiceCategory.WIFI_PROBLEM, CustomerServiceCategory.fromLabel("Wi-Fi Problem"))
        assertEquals(CustomerServiceCategory.OTHER_COMPLAINTS, CustomerServiceCategory.fromLabel("Other"))
    }

    @Test
    fun `qr access screen shows customer portal qr generator only for admin and submits details`() {
        val admin = UserProfile(
            id = "adm1",
            userId = "adm1",
            name = "Admin User",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        var capturedName = ""
        var capturedMobile = ""
        var capturedServiceId = ""

        composeRule.setContent {
            HighwayEyeTheme {
                QrAccessScreen(
                    profile = admin,
                    customers = emptyList(),
                    onVerifyCustomerQr = { Result.success(null) },
                    onSignOut = {},
                    customerQrDirectory = listOf(
                        CustomerQrDirectoryItem(
                            docId = "cust_1",
                            customerId = "CUST-101",
                            name = "Ramesh Kumar",
                            maskedMobile = "+91 ******3210",
                            serviceId = "BB-9001",
                            qrStatus = "ACTIVE"
                        )
                    ),
                    onGenerateCustomerPortalQr = { name, mobile, _, serviceId, _ ->
                        capturedName = name
                        capturedMobile = mobile
                        capturedServiceId = serviceId
                    }
                )
            }
        }

        composeRule.onNodeWithTag("admin_customer_qr_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_cust_qr_name_input").performScrollTo().performTextInput("Suresh Patel")
        composeRule.onNodeWithTag("admin_cust_qr_mobile_input").performScrollTo().performTextInput("9876543210")
        composeRule.onNodeWithTag("admin_cust_qr_service_id_input").performScrollTo().performTextInput("BB-555")
        composeRule.onNodeWithTag("admin_cust_qr_generate_button").performScrollTo().performClick()

        assertEquals("Suresh Patel", capturedName)
        assertEquals("9876543210", capturedMobile)
        assertEquals("BB-555", capturedServiceId)
    }

    @Test
    fun `qr access screen hides admin customer portal qr card for customer and staff`() {
        val customer = UserProfile(
            id = "c1",
            userId = "c1",
            name = "Customer User",
            role = "CUSTOMER",
            employeeId = "CUST-01",
            active = true
        )

        composeRule.setContent {
            HighwayEyeTheme {
                QrAccessScreen(
                    profile = customer,
                    customers = emptyList(),
                    onVerifyCustomerQr = { Result.success(null) },
                    onSignOut = {}
                )
            }
        }

        assertTrue(composeRule.onAllNodesWithTag("admin_customer_qr_card").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_cust_qr_generate_button").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("customer_web_ticket_status_qr_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_chip_customer_web_ticket").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_chip_ticket_status_check").performScrollTo().performClick()
    }

    @Test
    fun `customer web ticket and ticket status check qr urls build and route accurately`() {
        val statusForTicket = DomainAppLinkRouter.buildCustomerStatusCheckQrUrl(ticketNumber = "HEN-2026-00012")
        assertTrue(statusForTicket.contains("view=status"))
        assertTrue(statusForTicket.contains("tid=HEN-2026-00012"))
        assertEquals("CUSTOMER_QR_PORTAL", DomainAppLinkRouter.resolveRouteFromRawQr(DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL))
        assertEquals("CUSTOMER_QR_PORTAL", DomainAppLinkRouter.resolveRouteFromRawQr(DomainAppLinkRouter.CUSTOMER_TICKET_STATUS_QR_URL))
        assertEquals("CUSTOMER_QR_PORTAL", DomainAppLinkRouter.resolveRouteFromRawQr(statusForTicket))
    }
}
