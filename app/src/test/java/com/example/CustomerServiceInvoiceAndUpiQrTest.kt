package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.dashboard.isCustomerServiceDeskOnly
import com.example.ui.dashboard.resolveEffectiveModuleForRole
import com.example.ui.dashboard.shouldShowMainNavChrome
import com.example.ui.modules.AppModule
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.FieldMapScreen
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
class CustomerServiceInvoiceAndUpiQrTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val staffProfile = UserProfile(
        userId = "staff_inv_1",
        name = "Imran Khan",
        email = "imran@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-204"
    )

    private val customerProfile = UserProfile(
        userId = "cust_inv_1",
        name = "Asha Verma",
        email = "asha@gmail.com",
        phone = "9876543210",
        role = "CUSTOMER",
        active = true,
        employeeId = "CUST-901"
    )

    @Test
    fun `customer login restricts workspace exclusively to service desk`() {
        assertTrue(isCustomerServiceDeskOnly(UserRole.CUSTOMER))
        assertEquals(AppModule.SERVICE_DESK, resolveEffectiveModuleForRole(UserRole.CUSTOMER, null))
        assertEquals(AppModule.SERVICE_DESK, resolveEffectiveModuleForRole(UserRole.CUSTOMER, AppModule.BARCODE_BILLING))
        assertFalse(shouldShowMainNavChrome(UserRole.CUSTOMER, null))

        assertFalse(isCustomerServiceDeskOnly(UserRole.STAFF))
        assertEquals(null, resolveEffectiveModuleForRole(UserRole.STAFF, null))
        assertTrue(shouldShowMainNavChrome(UserRole.STAFF, null))
        assertTrue(shouldShowMainNavChrome(UserRole.ADMIN, null))
    }

    @Test
    fun `default upi id resolves to 7300100108 at ptaxis and invoice pdf exports`() {
        assertEquals("7300100108@ptaxis", CompanyConfig().upiId)
        assertEquals("7300100108@ptaxis", UpiConfig().companyUpiId)
        assertEquals("SYED KHASIM", UpiConfig().payeeName)
        assertEquals("7300100108@ptaxis", UpiPaymentHelper.resolveCompanyUpiId(""))
        assertEquals("7300100108@ptaxis", UpiPaymentHelper.resolveCompanyUpiId("highwayeye@okicici"))
        assertEquals("custom@upi", UpiPaymentHelper.resolveCompanyUpiId("custom@upi"))

        val upiUri = UpiPaymentHelper.buildUpiUri(
            payeeUpiId = "",
            payeeName = "",
            amount = 750.0,
            transactionReference = "HEN-INV-0001",
            description = "Fiber Installation"
        ).toString()
        assertTrue(upiUri.contains("7300100108"))
        assertTrue(upiUri.contains("ptaxis"))
        assertTrue(upiUri.contains("cu=INR"))

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val item = GstBillingCalculator.computeLine(
            productId = "p1",
            sku = "PC-SC",
            name = "SC/APC Patch Cord",
            hsnSac = "8544",
            qty = 1.0,
            unit = "Nos",
            rate = 500.0,
            discountPercent = 0.0,
            gstRatePercent = 18.0,
            isInterState = false,
            taxEnabled = true,
            barcode = "8901112223338"
        )
        val doc = GstDocument(
            id = "inv_qr_pdf_1",
            docNumber = "HEN-INV-26-27-0099",
            partyName = "Asha Verma",
            itemsJson = GstBillingCalculator.encodeItems(listOf(item)),
            grandTotal = 590.0,
            balanceDue = 590.0,
            status = "FINALIZED"
        )
        val pdfFile = BarcodeToolkit.exportGstDocumentPdf(context, doc, CompanyConfig()).getOrThrow()
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
    }

    @Test
    fun `employee generates invoice with required materials done work and 7300100108@ptaxis upi qr`() {
        val ticket = CustomerServiceTicket(
            id = "tkt_inv_1",
            ticketNumber = "HEN-2026-00901",
            customerUid = "cust_inv_1",
            customerName = "Asha Verma",
            customerMobile = "9876543210",
            address = "Plot 12, Sector 5",
            category = "Fiber cable cut",
            description = "Drop cable damaged near pole",
            assignedStaffUid = staffProfile.userId,
            assignedStaffName = staffProfile.name,
            status = "IN_PROGRESS",
            completionNotes = "Spliced fiber & tested -18dBm signal",
            resolutionRemarks = "Optical Patch Cord x1 (₹177.00)"
        )
        val patchCord = BusinessProduct(
            id = "prod_pc",
            name = "Optical Patch Cord",
            sku = "PC-01",
            barcode = "8901234000018",
            sellingPrice = 150.0,
            gstRatePercent = 18.0,
            unit = "Nos",
            currentStock = 25.0
        )

        var capturedTicketId = ""
        var capturedItems: List<GstLineItem> = emptyList()
        var capturedNotes = ""

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(ticket),
                    staffMembers = listOf(staffProfile),
                    businessProducts = listOf(patchCord),
                    companyConfig = CompanyConfig(),
                    aiState = UiState.Loading,
                    isBusy = false,
                    onCreateTicket = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAssignTicket = { _, _, _ -> },
                    onNotifyArrival = {},
                    onCompleteTicket = { _, _, _, _, _ -> },
                    onGenerateTicketInvoice = { _, t, items, _, _, _, _, notes, onSaved ->
                        capturedTicketId = t.id
                        capturedItems = items
                        capturedNotes = notes
                        onSaved(GstDocument(id = "inv_gen_1", docNumber = "HEN-INS-26-27-0010", linkedTicketId = t.id))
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

        composeRule.onNodeWithText("Done Work: Spliced fiber & tested -18dBm signal", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("generate_ticket_invoice_HEN-2026-00901")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("ticket_invoice_generator_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("upi_qr_collection_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Payee: SYED KHASIM • UPI: 7300100108@ptaxis", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag("ticket_quick_product_PC-01").performScrollTo().performClick()
        composeRule.onNodeWithTag("ticket_material_name_input").performScrollTo().performTextReplacement("Splicing & Done Work")
        composeRule.onNodeWithTag("ticket_material_rate_input").performScrollTo().performTextReplacement("300")
        composeRule.onNodeWithTag("ticket_add_material_item_button").performScrollTo().performClick()

        composeRule.onNodeWithTag("confirm_generate_ticket_invoice_button").performClick()

        assertEquals("tkt_inv_1", capturedTicketId)
        assertEquals("Expected 2 items but got: ${capturedItems.map { it.name }}", 2, capturedItems.size)
        assertTrue(capturedNotes.contains("Spliced fiber"))
    }

    @Test
    fun `customer sees linked invoice and 7300100108@ptaxis upi qr right in service desk`() {
        val ticket = CustomerServiceTicket(
            id = "tkt_cust_1",
            ticketNumber = "HEN-2026-00902",
            customerUid = customerProfile.userId,
            customerName = customerProfile.name,
            customerMobile = customerProfile.phone,
            address = "Flat 4B, Highway Residency",
            category = "Router problem",
            description = "ONT power adapter replaced",
            status = "CLOSED",
            completionNotes = "Replaced 12V adapter and verified internet",
            resolutionRemarks = "12V 1.5A Adapter x1 (₹354.00)"
        )
        val line = GstBillingCalculator.computeLine(
            productId = "p_adp",
            sku = "ADP-12V",
            name = "12V 1.5A Adapter",
            hsnSac = "8504",
            qty = 1.0,
            unit = "Nos",
            rate = 300.0,
            discountPercent = 0.0,
            gstRatePercent = 18.0,
            isInterState = false,
            taxEnabled = true,
            barcode = "ADP-12V"
        )
        val invoice = GstDocument(
            id = "inv_cust_1",
            docNumber = "HEN-INV-26-27-0011",
            partyUid = customerProfile.userId,
            partyName = customerProfile.name,
            itemsJson = GstBillingCalculator.encodeItems(listOf(line)),
            grandTotal = 354.0,
            paidAmount = 0.0,
            balanceDue = 354.0,
            status = "FINALIZED",
            linkedTicketId = "tkt_cust_1"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = listOf(ticket),
                    staffMembers = emptyList(),
                    linkedInvoices = listOf(invoice),
                    companyConfig = CompanyConfig(),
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

        composeRule.onNodeWithTag("ticket_linked_invoice_HEN-INV-26-27-0011")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_invoice_upi_qr_button_HEN-INV-26-27-0011")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("upi_qr_collection_card").assertIsDisplayed()
        composeRule.onNodeWithText("Payee: SYED KHASIM • UPI: 7300100108@ptaxis", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun `highlighted service options appear in ticket form and staff can navigate customer gps`() {
        val gpsTicket = CustomerServiceTicket(
            id = "tkt_gps_nav_1",
            ticketNumber = "HEN-2026-00950",
            customerUid = "cust_nav_1",
            customerName = "Ravi Shankar",
            customerMobile = "9876543210",
            address = "Shop 8, Highway Plaza",
            category = CustomerServiceCategory.NEW_CCTV_INSTALLATION.label,
            description = "Need 4 dome cameras installed",
            latitude = 28.61395,
            longitude = 77.20905,
            status = "OPEN"
        )
        var shownOnMapId = ""

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(gpsTicket),
                    staffMembers = listOf(staffProfile),
                    companyConfig = CompanyConfig(),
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
                    onShowTicketOnMap = { t -> shownOnMapId = t.id }
                )
            }
        }

        // Staff sees Navigate Customer and Map Pin actions on ticket with GPS
        composeRule.onNodeWithTag("navigate_customer_location_HEN-2026-00950")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("show_ticket_map_HEN-2026-00950")
            .performScrollTo()
            .performClick()
        assertEquals("tkt_gps_nav_1", shownOnMapId)

        // Open new ticket creation form and verify all 5 highlighted options
        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("highlighted_service_options_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("highlighted_category_NEW_CCTV_INSTALLATION").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("highlighted_category_NEW_INTERNET_CONNECTION").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("highlighted_category_SITE_VISIT_MAINTENANCE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("highlighted_category_CAMERAS_PROBLEM").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("highlighted_category_INTERNET_PROBLEM").performScrollTo().performClick()
        composeRule.onNodeWithText("Category: Internet Problem").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `field map focuses customer ticket location banner for staff navigation`() {
        val gpsTicket = CustomerServiceTicket(
            id = "tkt_gps_map_2",
            ticketNumber = "HEN-2026-00951",
            customerName = "Meena Kumari",
            address = "Sector 14 Main Road",
            category = CustomerServiceCategory.CAMERAS_PROBLEM.label,
            latitude = 28.53551,
            longitude = 77.39102,
            status = "OPEN"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                FieldMapScreen(
                    fiberCuts = emptyList(),
                    tickets = emptyList(),
                    attendance = emptyList(),
                    serviceTickets = listOf(gpsTicket),
                    focusedTicketId = "tkt_gps_map_2"
                )
            }
        }

        composeRule.onNodeWithTag("focused_customer_ticket_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Start Turn-by-Turn Navigation").assertIsDisplayed()
    }

    @Test
    fun `service desk form exposes priority selector and highlights urgent tickets`() {
        val urgentTicket = CustomerServiceTicket(
            id = "tkt_urg_1",
            ticketNumber = "HEN-2026-00960",
            customerName = "Highway Toll Main",
            address = "NH44 Gate 1",
            category = CustomerServiceCategory.INTERNET_PROBLEM.label,
            description = "Backbone link down",
            priority = "URGENT",
            status = "OPEN"
        )
        val mediumTicket = CustomerServiceTicket(
            id = "tkt_med_1",
            ticketNumber = "HEN-2026-00961",
            customerName = "Anam Guest House",
            address = "Sector 9",
            category = CustomerServiceCategory.SITE_VISIT_MAINTENANCE.label,
            description = "Routine check",
            priority = "MEDIUM",
            status = "OPEN"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(urgentTicket, mediumTicket),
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

        // Urgent ticket is highlighted in the service desk list; medium ticket is not
        composeRule.onNodeWithTag("urgent_ticket_highlight_HEN-2026-00960")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("URGENT PRIORITY • IMMEDIATE ACTION")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("urgent_ticket_highlight_HEN-2026-00961")
            .assertDoesNotExist()

        // Priority selector offers Low, Medium, High, Urgent in the creation form
        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("service_ticket_priority_LOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_MEDIUM").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_HIGH").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("service_ticket_priority_URGENT").performScrollTo().performClick()
    }
}
