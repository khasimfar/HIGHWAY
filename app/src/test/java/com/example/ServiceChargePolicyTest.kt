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
import com.example.data.CustomerServiceCategory
import com.example.data.CustomerServiceTicket
import com.example.data.ServiceChargePolicy
import com.example.data.UiState
import com.example.data.UserProfile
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
class ServiceChargePolicyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val customerProfile = UserProfile(
        userId = "cust_medak",
        name = "Suresh Reddy",
        email = "suresh@example.com",
        phone = "9876500000",
        role = "CUSTOMER",
        active = true,
        employeeId = "CUST-201"
    )

    @Test
    fun `cctv within 10km of medak charges 300 minimum and no extra petrol`() {
        // ~5 km north of Medak (18.0453, 78.2608)
        val est = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
            latitude = 18.0900,
            longitude = 78.2608
        )
        assertTrue(est.isCctvService)
        assertFalse(est.isInternetService)
        assertEquals(300, est.baseVisitingChargeInr)
        assertEquals("Medak", est.nearestHubName)
        assertTrue(est.distanceFromMedakKm in 3.0..8.0)
        assertTrue(est.withinFreeRadius)
        assertFalse(est.petrolChargeApplicable)
        assertEquals(0.0, est.extraDistanceKm, 0.01)
        assertTrue(est.chargeLabel.contains("₹300"))
        assertTrue(est.serviceAreaLabel.contains("Within 10 km"))
        assertTrue(est.serviceAreaLabel.contains("Medak"))
        assertFalse(est.serviceAreaLabel.contains("35 km"))
    }

    @Test
    fun `cctv within 10km of chegunta charges 300 minimum and no extra petrol`() {
        // ~4.3 km north of Chegunta (17.9713, 78.4618)
        val est = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
            latitude = 18.0100,
            longitude = 78.4618
        )
        assertTrue(est.isCctvService)
        assertEquals(300, est.baseVisitingChargeInr)
        assertEquals("Chegunta", est.nearestHubName)
        assertTrue(est.distanceFromCheguntaKm in 3.0..8.0)
        assertTrue(est.withinFreeRadius)
        assertFalse(est.petrolChargeApplicable)
        assertTrue(est.serviceAreaLabel.contains("Chegunta"))
        assertTrue(est.serviceAreaLabel.contains("Within 10 km"))
    }

    @Test
    fun `internet service within 10km charges 0 rupees visiting charge`() {
        val est = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.INTERNET_NOT_WORKING.label,
            latitude = 18.0500,
            longitude = 78.2700
        )
        assertFalse(est.isCctvService)
        assertTrue(est.isInternetService)
        assertEquals(0, est.baseVisitingChargeInr)
        assertTrue(est.withinFreeRadius)
        assertFalse(est.petrolChargeApplicable)
        assertTrue(est.chargeLabel.contains("₹0"))
        assertTrue(est.chargeLabel.contains("Internet"))
    }

    @Test
    fun `beyond 10km from medak and chegunta enables petrol charges for both cctv repair and internet`() {
        // ~15 km north of Medak (outside both 10 km hubs)
        val cctvFar = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CAMERAS_PROBLEM.label,
            latitude = 18.1800,
            longitude = 78.2608
        )
        assertEquals(300, cctvFar.baseVisitingChargeInr)
        assertTrue(cctvFar.nearestHubDistanceKm > 10.0)
        assertFalse(cctvFar.withinFreeRadius)
        assertTrue(cctvFar.petrolChargeApplicable)
        assertTrue(cctvFar.extraDistanceKm > 4.0)
        assertTrue(cctvFar.chargeLabel.contains("Petrol"))
        assertTrue(cctvFar.serviceAreaLabel.contains("beyond 10 km", ignoreCase = true))

        val internetFar = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.INTERNET_PROBLEM.label,
            latitude = 17.3850,
            longitude = 78.4867
        )
        assertEquals(0, internetFar.baseVisitingChargeInr)
        assertTrue(internetFar.petrolChargeApplicable)
        assertTrue(internetFar.chargeLabel.contains("₹0"))
        assertTrue(internetFar.chargeLabel.contains("Petrol"))
    }

    @Test
    fun `new cctv installation has 0 charges and no petrol charge even beyond 10km`() {
        val localInstall = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.NEW_CCTV_INSTALLATION.label,
            latitude = 18.0453,
            longitude = 78.2608
        )
        assertTrue(localInstall.isNewCctvInstallation)
        assertFalse(localInstall.isCctvService)
        assertFalse(localInstall.isChargeableVisit)
        assertEquals(0, localInstall.baseVisitingChargeInr)
        assertFalse(localInstall.petrolChargeApplicable)
        assertTrue(localInstall.conditions.isEmpty())
        assertTrue(localInstall.chargeLabel.contains("₹0"))
        assertTrue(localInstall.chargeLabel.contains("New CCTV Installation"))

        val farInstall = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_INSTALLATION.label,
            latitude = 17.3850,
            longitude = 78.4867
        )
        assertTrue(farInstall.isNewCctvInstallation)
        assertEquals(0, farInstall.baseVisitingChargeInr)
        assertFalse(farInstall.petrolChargeApplicable)
        assertTrue(farInstall.withinFreeRadius)
        assertTrue(farInstall.conditions.isEmpty())
    }

    @Test
    fun `site visit and maintenance charges 300 minimum with conditions and petrol beyond 10km`() {
        val localVisit = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.SITE_VISIT_MAINTENANCE.label,
            latitude = 18.0453,
            longitude = 78.2608
        )
        assertFalse(localVisit.isCctvService)
        assertTrue(localVisit.isSiteVisitOrMaintenance)
        assertTrue(localVisit.isChargeableVisit)
        assertEquals(300, localVisit.baseVisitingChargeInr)
        assertFalse(localVisit.petrolChargeApplicable)
        assertTrue(localVisit.chargeLabel.contains("₹300"))
        assertTrue(localVisit.chargeLabel.contains("Site Visit & Maintenance"))
        assertTrue(localVisit.conditions.any { it.contains("Site Visit, Maintenance & Cameras/CCTV") })
        assertTrue(localVisit.conditions.any { it.contains("10 km from Medak") && it.contains("10 km from Chegunta") })
        assertFalse(localVisit.conditions.any { it.contains("35 km") })

        val farFiberMaint = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.FIBER_MAINTENANCE.label,
            latitude = 17.3850,
            longitude = 78.4867
        )
        assertTrue(farFiberMaint.isSiteVisitOrMaintenance)
        assertTrue(farFiberMaint.isChargeableVisit)
        assertEquals(300, farFiberMaint.baseVisitingChargeInr)
        assertTrue(farFiberMaint.petrolChargeApplicable)
        assertTrue(farFiberMaint.chargeLabel.contains("Petrol"))
    }

    @Test
    fun `other non chargeable category has 0 visiting charge`() {
        val est = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.OTHER_COMPLAINTS.label,
            latitude = 18.0453,
            longitude = 78.2608
        )
        assertFalse(est.isCctvService)
        assertFalse(est.isSiteVisitOrMaintenance)
        assertFalse(est.isChargeableVisit)
        assertEquals(0, est.baseVisitingChargeInr)
        assertFalse(est.petrolChargeApplicable)
    }

    @Test
    fun `ticket create form updates charge card live between cctv and internet`() {
        val farCctvTicket = CustomerServiceTicket(
            id = "t_far",
            ticketNumber = "HEN-2026-0991",
            customerUid = customerProfile.userId,
            customerName = customerProfile.name,
            address = "Highway Junction",
            category = CustomerServiceCategory.CAMERAS_PROBLEM.label,
            description = "DVR offline",
            latitude = 17.3850,
            longitude = 78.4867,
            status = "OPEN"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = listOf(farCctvTicket),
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

        // Existing ticket beyond 35 km shows ₹300 CCTV + Petrol alert
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("ticket_charge_HEN-2026-0991_card"))
        composeRule.onNodeWithTag("ticket_charge_HEN-2026-0991_card").assertIsDisplayed()
        composeRule.onNodeWithText("₹300 Min. Visit (CCTV) + Petrol").assertIsDisplayed()

        // Open create ticket form and verify New CCTV Installation has ₹0 charges, Cameras Problem shows ₹300, Internet shows ₹0
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("toggle_new_service_ticket_button"))
        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("highlighted_category_NEW_CCTV_INSTALLATION"))
        composeRule.onNodeWithTag("highlighted_category_NEW_CCTV_INSTALLATION").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("create_ticket_charge_label"))
        composeRule.onNodeWithTag("create_ticket_charge_label").assertIsDisplayed()
        composeRule.onNodeWithText("₹0 Visit Charge (New CCTV Installation — No Charges)").assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("highlighted_category_CAMERAS_PROBLEM"))
        composeRule.onNodeWithTag("highlighted_category_CAMERAS_PROBLEM").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("create_ticket_charge_label"))
        composeRule.onNodeWithText("₹300 Min. Visit Charge (CCTV)").assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("highlighted_category_INTERNET_PROBLEM"))
        composeRule.onNodeWithTag("highlighted_category_INTERNET_PROBLEM").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("create_ticket_charge_label"))
        composeRule.onNodeWithText("₹0 Visit Charge (Internet — Free)").assertIsDisplayed()
    }

    @Test
    fun `new installation customer gets 5 free services in 1 year with fuel charges applicable`() {
        val nowMs = System.currentTimeMillis()
        val sixtyDaysAgoMs = nowMs - (60L * 86_400_000L)
        val priorFreeTickets = (1..2).map { idx ->
            CustomerServiceTicket(
                id = "free_$idx",
                customerUid = customerProfile.userId,
                category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
                freeServiceApplied = true,
                freeServiceNumber = idx,
                installationDateIso = ServiceChargePolicy.formatDateIso(sixtyDaysAgoMs),
                status = "CLOSED"
            )
        }
        val warranty = ServiceChargePolicy.evaluateNewInstallationWarranty(
            existingTickets = priorFreeTickets,
            customerUid = customerProfile.userId,
            nowMs = nowMs
        )
        assertTrue(warranty.isNewInstallationCustomer)
        assertTrue(warranty.isWithinOneYear)
        assertTrue(warranty.isEligibleForFreeService)
        assertEquals(2, warranty.usedFreeServices)
        assertEquals(3, warranty.freeServicesRemaining)
        assertEquals(3, warranty.serviceNumberIfApplied)

        // Even within 35 km of Medak, CCTV ₹300 is waived to ₹0 and fuel charges remain applicable!
        val est = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
            latitude = 18.0500,
            longitude = 78.2700,
            warranty = warranty
        )
        assertEquals(0, est.baseVisitingChargeInr)
        assertTrue(est.freeServiceApplied)
        assertEquals(3, est.freeServiceNumber)
        assertEquals(2, est.freeServicesRemainingAfter)
        assertTrue(est.petrolChargeApplicable)
        assertTrue(est.chargeLabel.contains("₹0 Free Service #3/5"))
        assertTrue(est.chargeLabel.contains("Fuel Charges"))
    }

    @Test
    fun `new installation warranty stops after 5 services or after 1 year`() {
        val nowMs = System.currentTimeMillis()
        val recentInstallMs = nowMs - (30L * 86_400_000L)
        val fiveUsed = (1..5).map { idx ->
            CustomerServiceTicket(
                id = "used_$idx",
                customerUid = customerProfile.userId,
                freeServiceApplied = true,
                freeServiceNumber = idx,
                installationDateIso = ServiceChargePolicy.formatDateIso(recentInstallMs)
            )
        }
        val exhaustedWarranty = ServiceChargePolicy.evaluateNewInstallationWarranty(
            existingTickets = fiveUsed,
            customerUid = customerProfile.userId,
            nowMs = nowMs
        )
        assertFalse(exhaustedWarranty.isEligibleForFreeService)
        assertEquals(0, exhaustedWarranty.freeServicesRemaining)
        val exhaustedEst = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
            latitude = 18.0500,
            longitude = 78.2700,
            warranty = exhaustedWarranty
        )
        assertEquals(300, exhaustedEst.baseVisitingChargeInr)
        assertFalse(exhaustedEst.freeServiceApplied)

        val overOneYearAgoMs = nowMs - (400L * 86_400_000L)
        val expiredWarranty = ServiceChargePolicy.evaluateNewInstallationWarranty(
            existingTickets = emptyList(),
            customerUid = customerProfile.userId,
            explicitInstallationDateMs = overOneYearAgoMs,
            nowMs = nowMs
        )
        assertFalse(expiredWarranty.isWithinOneYear)
        assertFalse(expiredWarranty.isEligibleForFreeService)
        val expiredEst = ServiceChargePolicy.estimateForTicket(
            category = CustomerServiceCategory.CCTV_CAMERA_PROBLEM.label,
            latitude = 18.0500,
            longitude = 78.2700,
            warranty = expiredWarranty
        )
        assertEquals(300, expiredEst.baseVisitingChargeInr)
        assertFalse(expiredEst.freeServiceApplied)
    }

    @Test
    fun `checking new installation checkbox waives cctv 300 and shows fuel charges applicable`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = emptyList(),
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

        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("highlighted_category_CAMERAS_PROBLEM").performScrollTo().performClick()
        composeRule.onNodeWithText("₹300 Min. Visit Charge (CCTV)").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("new_install_warranty_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithText("₹0 Free Service #1/5 (1-Yr New Install) + Fuel Charges").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("create_ticket_charge_warranty_label").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `selecting site visit maintenance and cameras shows charges and conditions block`() {
        composeRule.setContent {
            HighwayEyeTheme {
                CustomerServiceDeskScreen(
                    profile = customerProfile,
                    serviceTickets = emptyList(),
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

        composeRule.onNodeWithTag("toggle_new_service_ticket_button").performScrollTo().performClick()

        composeRule.onNodeWithTag("highlighted_category_SITE_VISIT_MAINTENANCE").performScrollTo().performClick()
        composeRule.onNodeWithText("₹300 Min. Visit Charge (Site Visit & Maintenance)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("create_ticket_charge_conditions").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("SITE VISIT & MAINTENANCE CHARGES & CONDITIONS").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("highlighted_category_CAMERAS_PROBLEM").performScrollTo().performClick()
        composeRule.onNodeWithText("₹300 Min. Visit Charge (CCTV)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CAMERAS / CCTV CHARGES & CONDITIONS").performScrollTo().assertIsDisplayed()
    }
}
