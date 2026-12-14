package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.modules.BarcodeBillingScreen
import com.example.ui.modules.BarcodeMaterialScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BarcodeMaterialAndBillingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `ean13 and code128 barcode generation and bitmap decoding round trip`() {
        val ean13 = BarcodeToolkit.generateEan13Barcode(seed = 123456789L)
        assertTrue(ean13.startsWith("890"))
        assertTrue(BarcodeToolkit.isValidEan13(ean13))

        val eanBmp = BarcodeToolkit.generateBarcodeBitmap(ean13, widthPx = 480, heightPx = 140)
        assertNotNull(eanBmp)
        assertEquals(ean13, BarcodeToolkit.decodeBarcodeFromBitmap(eanBmp!!))

        val code128 = BarcodeToolkit.generateBarcodeForItem(sku = "ONT-SYR", seed = 77L, preferEan13 = false)
        assertTrue(code128.startsWith("HEN-ONT-SYR"))
        val codeBmp = BarcodeToolkit.generateBarcodeBitmap(code128, widthPx = 480, heightPx = 140)
        assertNotNull(codeBmp)
        assertEquals(code128, BarcodeToolkit.decodeBarcodeFromBitmap(codeBmp!!))
    }

    @Test
    fun `employee material holdings compute net held quantities after issue return and consume`() {
        val router = BusinessProduct(
            id = "p_ont",
            name = "Syrotech Dual-Band ONT",
            sku = "ONT-01",
            barcode = "8901234567892",
            sellingPrice = 1800.0,
            gstRatePercent = 18.0,
            unit = "Nos",
            currentStock = 20.0
        )
        val movements = listOf(
            StockMovement(
                id = "m1",
                productId = "p_ont",
                productName = router.name,
                movementType = "ADJUSTMENT",
                qtyDelta = -10.0,
                referenceNo = "EMP_ISSUE:EMP-02|staff_ramesh|Ramesh",
                notes = "[BC:8901234567892] Issued to Ramesh"
            ),
            StockMovement(
                id = "m2",
                productId = "p_ont",
                productName = router.name,
                movementType = "RETURN",
                qtyDelta = 3.0,
                referenceNo = "EMP_RETURN:EMP-02|staff_ramesh|Ramesh",
                notes = "[BC:8901234567892] Returned unused"
            ),
            StockMovement(
                id = "m3",
                productId = "p_ont",
                productName = router.name,
                movementType = "SALE",
                qtyDelta = -2.0,
                referenceNo = "EMP_USE:EMP-02|staff_ramesh|Ramesh",
                notes = "[BC:8901234567892] Installed at customer site"
            )
        )

        val holdings = BarcodeBillingRepository.computeEmployeeMaterialHoldings(movements, listOf(router))
        assertEquals(1, holdings.size)
        assertEquals(5.0, holdings.first().heldQty, 0.01)
        assertEquals("8901234567892", holdings.first().barcode)
    }

    @Test
    fun `barcode line item json and invoice pdf generation preserve barcode`() {
        val line = GstBillingCalculator.computeLine(
            productId = "p1",
            sku = "CBL-24C",
            name = "24-Core OFC Drum",
            hsnSac = "8544",
            qty = 2.0,
            unit = "Nos",
            rate = 1000.0,
            discountPercent = 0.0,
            gstRatePercent = 18.0,
            isInterState = false,
            taxEnabled = true,
            barcode = "8901234567892"
        )
        assertEquals(2360.0, line.lineTotal, 0.01)

        val encoded = GstBillingCalculator.encodeItems(listOf(line))
        val decoded = GstBillingCalculator.decodeItems(encoded)
        assertEquals(1, decoded.size)
        assertEquals("8901234567892", decoded.first().barcode)

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val doc = GstDocument(
            id = "doc1",
            docNumber = "HEN-INV-26-27-0001",
            partyName = "Suresh Broadband",
            itemsJson = encoded,
            taxableTotal = 2000.0,
            cgstTotal = 180.0,
            sgstTotal = 180.0,
            grandTotal = 2360.0,
            paidAmount = 2360.0,
            balanceDue = 0.0,
            status = "FINALIZED"
        )
        val pdfFile = BarcodeToolkit.exportGstDocumentPdf(context, doc).getOrThrow()
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
        assertTrue(pdfFile.readBytes().copyOfRange(0, 5).decodeToString().startsWith("%PDF-"))
    }

    @Test
    fun `barcode material screen identifies item and submits employee issue`() {
        val admin = UserProfile(id = "adm1", userId = "adm1", name = "Admin", role = "ADMIN", employeeId = "ADM-01", active = true)
        val staff = UserProfile(id = "st1", userId = "st1", name = "Ramesh Tech", role = "STAFF", employeeId = "EMP-05", active = true)
        val item = BusinessProduct(
            id = "prod1",
            name = "Fiber Patch Cord SC/APC",
            sku = "PC-01",
            barcode = "8900001234569",
            sellingPrice = 120.0,
            gstRatePercent = 18.0,
            unit = "Nos",
            currentStock = 50.0
        )

        var recordedStaffId = ""
        var recordedQty = 0.0

        composeRule.setContent {
            HighwayEyeTheme {
                BarcodeMaterialScreen(
                    profile = admin,
                    products = listOf(item),
                    movements = emptyList(),
                    staffUsers = listOf(staff),
                    companyConfig = CompanyConfig(),
                    isBusy = false,
                    onSaveProduct = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onDeleteProduct = { _, _ -> },
                    onRecordEmployeeMaterial = { _, _, qty, staffUid, _, _, _, _ ->
                        recordedQty = qty
                        recordedStaffId = staffUid
                    },
                    onAddToBill = {},
                    onOpenBilling = {},
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("barcode_lookup_input").performTextInput("8900001234569")
        composeRule.onNodeWithTag("barcode_lookup_button").performClick()
        composeRule.onNodeWithText("IDENTIFIED ITEM").assertIsDisplayed()

        composeRule.onNodeWithTag("identified_issue_material_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("employee_material_list").performScrollToNode(hasTestTag("submit_employee_material_button"))
        composeRule.onNodeWithTag("submit_employee_material_button").performScrollTo().performClick()

        assertEquals("st1", recordedStaffId)
        assertEquals(1.0, recordedQty, 0.01)
    }

    @Test
    fun `barcode billing screen adds item by barcode and finalizes gst bill`() {
        val staff = UserProfile(id = "st1", userId = "st1", name = "Ramesh Tech", role = "STAFF", employeeId = "EMP-05", active = true)
        val item = BusinessProduct(
            id = "prod1",
            name = "Dual Band ONT",
            sku = "ONT-88",
            barcode = "8905556667774",
            sellingPrice = 1000.0,
            gstRatePercent = 18.0,
            unit = "Nos",
            currentStock = 12.0
        )

        var finalizedItems: List<GstLineItem> = emptyList()
        var wasFinalized = false

        composeRule.setContent {
            HighwayEyeTheme {
                BarcodeBillingScreen(
                    profile = staff,
                    products = listOf(item),
                    documents = emptyList(),
                    customerUsers = emptyList(),
                    staffUsers = listOf(staff),
                    companyConfig = CompanyConfig(),
                    pendingProduct = null,
                    onConsumePendingProduct = {},
                    isBusy = false,
                    onSaveOrFinalizeBill = { _, _, _, _, _, _, _, _, _, items, _, _, finalize, _, _, _, _, _, _, _, _, _ ->
                        finalizedItems = items
                        wasFinalized = finalize
                    },
                    onRecordPayment = { _, _, _ -> },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("billing_barcode_input").performTextInput("8905556667774")
        composeRule.onNodeWithTag("billing_add_barcode_button").performClick()
        composeRule.onNodeWithTag("barcode_billing_list").performScrollToNode(hasTestTag("finalize_bill_button"))
        composeRule.onNodeWithTag("finalize_bill_button").performScrollTo().performClick()

        assertTrue(wasFinalized)
        assertEquals(1, finalizedItems.size)
        assertEquals("8905556667774", finalizedItems.first().barcode)
        assertEquals(1180.0, finalizedItems.first().lineTotal, 0.01)
    }
}
