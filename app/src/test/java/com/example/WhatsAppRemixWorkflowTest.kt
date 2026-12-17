package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.CompanyConfig
import com.example.data.CustomerServiceTicket
import com.example.data.GstBillingCalculator
import com.example.data.GstDocument
import com.example.data.GstDocumentType
import com.example.data.GstLineItem
import com.example.data.ServiceTicket
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.WhatsAppApiHealth
import com.example.data.WhatsAppConfig
import com.example.ui.modules.BarcodeBillingScreen
import com.example.ui.modules.CustomerServiceDeskScreen
import com.example.ui.modules.DomainAccessScreen
import com.example.ui.modules.TicketsScreen
import com.example.ui.modules.WhatsAppBusinessTicketScreen
import com.example.ui.modules.buildWhatsAppDomainShareMessage
import com.example.ui.modules.buildWhatsAppInvoiceMessage
import com.example.ui.modules.buildWhatsAppLegacyTicketUpdateMessage
import com.example.ui.modules.buildWhatsAppShareUrl
import com.example.ui.modules.buildWhatsAppTicketStatusUpdateMessage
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
class WhatsAppRemixWorkflowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val adminProfile = UserProfile(
        id = "adm1",
        userId = "adm1",
        name = "Admin Lead",
        role = "ADMIN",
        employeeId = "ADM-01",
        phone = "9876543210",
        active = true
    )

    private val staffProfile = UserProfile(
        id = "st1",
        userId = "st1",
        name = "Ravi Kumar",
        role = "STAFF",
        employeeId = "EMP-101",
        phone = "9123456789",
        active = true
    )

    @Test
    fun `whatsapp share url and message builders format service ticket legacy job invoice and domain portal`() {
        assertEquals(
            "https://wa.me/919876543210?text=Hello%20Anam",
            buildWhatsAppShareUrl("9876543210", "Hello Anam")
        )
        assertEquals(
            "https://wa.me/?text=Broadcast",
            buildWhatsAppShareUrl("", "Broadcast")
        )

        val serviceTicket = CustomerServiceTicket(
            id = "st_1",
            ticketNumber = "HEN-2026-WA99",
            customerName = "Anam Fiber Client",
            category = "Fiber cable cut",
            assignedStaffName = "Ravi Kumar",
            status = "PARTIALLY_COMPLETED",
            dailyWorkPhotoUris = listOf("/tmp/p1.jpg", "/tmp/p2.jpg"),
            dailyWorkLogs = listOf("[2026-12-12 18:10] Ravi Kumar (PARTIALLY_COMPLETED): Trenching completed")
        )
        val svcMsg = buildWhatsAppTicketStatusUpdateMessage("Anam Networks", serviceTicket)
        assertTrue(svcMsg.contains("*Anam Networks — Service Ticket Update*"))
        assertTrue(svcMsg.contains("HEN-2026-WA99"))
        assertTrue(svcMsg.contains("PARTIALLY COMPLETED"))
        assertTrue(svcMsg.contains("Daily Work Photos: 2 uploaded"))
        assertTrue(svcMsg.contains("https://tickets.anamnetworks.com/ticket"))

        val legacyTicket = ServiceTicket(
            id = "leg_1",
            title = "NH44 Backbone Splice",
            customerName = "Highway Toll",
            assigneeName = "Ravi Kumar",
            status = "PARTIALLY_COMPLETED",
            dailyWorkPhotoUris = listOf("/tmp/d1.jpg"),
            dailyWorkLogs = listOf("[2026-12-12 17:00] Pole jointing complete")
        )
        val legMsg = buildWhatsAppLegacyTicketUpdateMessage("Anam Networks", legacyTicket)
        assertTrue(legMsg.contains("NH44 Backbone Splice"))
        assertTrue(legMsg.contains("Daily Work Photos: 1/30 uploaded"))
        assertTrue(legMsg.contains("https://tickets.anamnetworks.com/ticket"))

        val line = GstLineItem(
            productId = "p1",
            sku = "ONT-AX",
            barcode = "890111222333",
            name = "Dual Band ONT Router",
            qty = 2.0,
            unit = "PCS",
            rate = 1000.0,
            lineTotal = 2360.0
        )
        val doc = GstDocument(
            id = "inv_1",
            docNumber = "HEN-INV-007",
            docType = GstDocumentType.GST_TAX_INVOICE.name,
            partyName = "Anam Subscriber",
            partyPhone = "9988776655",
            itemsJson = GstBillingCalculator.encodeItems(listOf(line)),
            grandTotal = 2360.0,
            balanceDue = 360.0
        )
        val cfg = CompanyConfig(
            companyName = "Anam Networks",
            currencySymbol = "₹",
            upiId = "anam@upi"
        )
        val invMsg = buildWhatsAppInvoiceMessage(cfg, doc)
        assertTrue(invMsg.contains("HEN-INV-007"))
        assertTrue(invMsg.contains("Dual Band ONT Router [890111222333] x2 = ₹2360.00"))
        assertTrue(invMsg.contains("Balance Due: ₹360.00"))
        assertTrue(invMsg.contains("Pay via UPI: anam@upi"))
        assertTrue(invMsg.contains("https://tickets.anamnetworks.com/bill"))

        val domainMsg = buildWhatsAppDomainShareMessage("Anam Networks", "APK Portal", "https://tickets.anamnetworks.com/apk")
        assertTrue(domainMsg.contains("Anam Networks"))
        assertTrue(domainMsg.contains("https://tickets.anamnetworks.com/apk"))
    }

    @Test
    fun `service desk and legacy tickets show whatsapp status update actions and daily progress whatsapp toggle`() {
        val svcTicket = CustomerServiceTicket(
            id = "st_wa_1",
            ticketNumber = "HEN-2026-00800",
            customerUid = "c1",
            customerName = "Anam Client",
            customerMobile = "9988776655",
            address = "Block A",
            category = "Fiber cable cut",
            description = "Splicing",
            assignedStaffUid = "st1",
            assignedStaffName = "Ravi Kumar",
            status = "PARTIALLY_COMPLETED"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = staffProfile,
                    serviceTickets = listOf(svcTicket),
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

        composeRule.onNodeWithTag("send_wa_update_HEN-2026-00800").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("daily_work_upload_button_HEN-2026-00800").performScrollTo().performClick()
        composeRule.onNodeWithTag("daily_work_send_wa_toggle").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `legacy field tickets screen displays share progress on whatsapp button`() {
        val legacyTicket = ServiceTicket(
            id = "tkt_wa_1",
            customerId = "cust_1",
            customerName = "Sector 7 Hub",
            employeeId = "st1",
            assigneeName = "Ravi Kumar",
            category = "FIBER_CUT",
            title = "Joint Box Replacement",
            description = "Pending final splice",
            status = "PARTIALLY_COMPLETED"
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
                    onFeedback = {},
                    companyName = "Anam Networks"
                )
            }
        }

        composeRule.onNodeWithTag("ticket_wa_update_button_tkt_wa_1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `barcode billing invoices tab renders whatsapp bill share button`() {
        val doc = GstDocument(
            id = "doc_wa_1",
            docNumber = "HEN-2026-INV9",
            docType = GstDocumentType.GST_TAX_INVOICE.name,
            partyName = "Walk-in Fiber User",
            partyPhone = "9876543210",
            grandTotal = 1180.0,
            balanceDue = 0.0,
            paymentMode = "UPI",
            status = "FINALIZED"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                BarcodeBillingScreen(
                    profile = adminProfile,
                    products = emptyList(),
                    documents = listOf(doc),
                    customerUsers = emptyList(),
                    staffUsers = listOf(staffProfile),
                    companyConfig = CompanyConfig(companyName = "Anam Networks"),
                    pendingProduct = null,
                    onConsumePendingProduct = {},
                    isBusy = false,
                    onSaveOrFinalizeBill = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onRecordPayment = { _, _, _ -> },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("tab_saved_invoices").performClick()
        composeRule.onNodeWithTag("invoice_wa_send_button_HEN-2026-INV9").assertIsDisplayed()
    }

    @Test
    fun `domain access screen renders whatsapp portal share button`() {
        composeRule.setContent {
            HighwayEyeTheme {
                DomainAccessScreen(
                    profile = adminProfile,
                    onNavigateRoute = {},
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("share_domain_whatsapp_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `whatsapp business hub shows daily work progress wa update and quick preset chips`() {
        val waTicket = CustomerServiceTicket(
            id = "wa_tkt_1",
            ticketNumber = "HEN-2026-WA01",
            customerUid = "c1",
            customerName = "Anam Subscriber",
            whatsappSenderPhone = "919876543210",
            category = "Internet not working",
            description = "LOS blinking red",
            status = "PARTIALLY_COMPLETED",
            sourceChannel = "WHATSAPP",
            dailyWorkPhotoUris = listOf("/tmp/w1.jpg", "/tmp/w2.jpg"),
            dailyWorkLogs = listOf("[2026-12-12 19:00] Pole check done")
        )

        composeRule.setContent {
            HighwayEyeTheme {
                WhatsAppBusinessTicketScreen(
                    profile = adminProfile,
                    companyName = "Anam Networks",
                    whatsappSupportPhone = "919876543210",
                    waConfig = WhatsAppConfig(enabled = true, businessPhoneDisplay = "919876543210"),
                    serviceTickets = listOf(waTicket),
                    staffMembers = listOf(staffProfile),
                    outboxJobs = emptyList(),
                    apiHealth = WhatsAppApiHealth(),
                    lastCreatedTicket = null,
                    isBusy = false,
                    onRaiseTicketByWhatsAppBusiness = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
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

        composeRule.onNodeWithTag("wa_biz_tab_ticket_queue").performClick()
        composeRule.onNodeWithTag("wa_biz_lazy_list").performScrollToNode(hasTestTag("wa_biz_send_update_HEN-2026-WA01"))
        composeRule.onNodeWithText("Daily Work: 2 photo(s)", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("wa_biz_send_update_HEN-2026-WA01").assertIsDisplayed()

        composeRule.onNodeWithTag("wa_biz_tab_business_setup").performClick()
        composeRule.onNodeWithTag("wa_biz_lazy_list").performScrollToNode(hasTestTag("wa_biz_preset_chip_partial"))
        composeRule.onNodeWithTag("wa_biz_preset_chip_partial").performClick()
        composeRule.onNodeWithTag("wa_biz_dispatch_message_input").assertTextContains("PARTIALLY COMPLETED", substring = true)
    }
}
