package com.example

import com.example.data.GstDocumentType
import com.example.data.StockAlert
import com.example.data.StockCalculator
import com.example.data.StockProduct
import com.example.data.StockTransaction
import com.example.data.StockTxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockManagementTest {

    @Test
    fun availableStockFormulaMatchesSpecExactly() {
        // Opening + Purchased + SalesReturn - Sold - Damaged - SupplierReturn + Adjustment
        val available = StockCalculator.calculateAvailableStock(
            openingStock = 50.0,
            purchasedStock = 20.0,
            salesReturnStock = 5.0,
            soldStock = 18.0,
            damagedStock = 3.0,
            supplierReturnStock = 4.0,
            adjustmentDelta = 2.0
        )
        assertEquals(52.0, available, 0.001)
    }

    @Test
    fun resolveGstDocumentActionMapsEveryDocTypeCorrectly() {
        val sale = StockCalculator.resolveGstDocumentAction(GstDocumentType.GST_TAX_INVOICE)
        assertEquals(StockTxnType.SALE, sale.txnType)
        assertEquals(-1, sale.deltaSign)

        val purchase = StockCalculator.resolveGstDocumentAction(GstDocumentType.PURCHASE_INVOICE)
        assertEquals(StockTxnType.PURCHASE, purchase.txnType)
        assertEquals(1, purchase.deltaSign)

        val salesRet = StockCalculator.resolveGstDocumentAction(GstDocumentType.CREDIT_NOTE)
        assertEquals(StockTxnType.SALES_RETURN, salesRet.txnType)
        assertEquals(1, salesRet.deltaSign)

        val suppRet = StockCalculator.resolveGstDocumentAction(GstDocumentType.DEBIT_NOTE)
        assertEquals(StockTxnType.SUPPLIER_RETURN, suppRet.txnType)
        assertEquals(-1, suppRet.deltaSign)

        val estimate = StockCalculator.resolveGstDocumentAction(GstDocumentType.ESTIMATE_QUOTATION)
        assertEquals(0, estimate.deltaSign)
    }

    @Test
    fun idempotencyKeyIsDeterministicAndSanitized() {
        val k1 = StockCalculator.buildIdempotencyKey("gst", "INV/001", StockTxnType.SALE, "prod 1", "office_1")
        val k2 = StockCalculator.buildIdempotencyKey("gst", "INV/001", StockTxnType.SALE, "prod 1", "office_1")
        val k3 = StockCalculator.buildIdempotencyKey("gst", "INV/001", StockTxnType.SALE, "prod 1", "office_2")
        assertEquals(k1, k2)
        assertFalse(k1 == k3)
        assertTrue(k1.matches(Regex("^[a-zA-Z0-9_-]{1,128}$")))
    }

    @Test
    fun alertEvaluationDetectsOutLowMinWarningAndHealthy() {
        val out = StockCalculator.evaluateAlert("ONT Router", "Piece", 0.0, 5.0)
        assertEquals("OUT_OF_STOCK", out.alertType)
        assertEquals("CRITICAL", out.severity)

        val low = StockCalculator.evaluateAlert("ONT Router", "Piece", 4.0, 5.0)
        assertEquals("LOW_STOCK", low.alertType)
        assertEquals("WARNING", low.severity)

        val near = StockCalculator.evaluateAlert("ONT Router", "Piece", 6.0, 5.0)
        assertEquals("MIN_QTY_WARNING", near.alertType)

        val ok = StockCalculator.evaluateAlert("ONT Router", "Piece", 25.0, 5.0)
        assertNull(ok.alertType)
    }

    @Test
    fun multiLocationBalanceAndDailyReportIsolateShopsProperly() {
        val product = StockProduct(
            id = "p1",
            name = "CCTV Dome 2MP",
            sku = "CCTV-01",
            category = "CCTV",
            supplierName = "HikVision",
            purchasePrice = 1200.0,
            sellingPrice = 1800.0,
            openingStock = 20.0,
            purchasedStock = 10.0,
            soldStock = 5.0,
            currentStock = 25.0,
            minStockAlert = 6.0,
            defaultOfficeId = "office_1",
            shopBalances = mapOf("office_1" to 20.0, "office_2" to 5.0)
        )
        assertEquals(20.0, product.balanceAt("office_1"), 0.001)
        assertEquals(5.0, product.balanceAt("office_2"), 0.001)
        assertEquals(25.0, product.balanceAt("ALL"), 0.001)

        val txns = listOf(
            StockTransaction(
                id = "t1", productId = "p1", productName = product.name,
                officeId = "office_1", transactionType = StockTxnType.PURCHASE.name,
                qtyAdded = 10.0, dateKey = "2026-12-18"
            ),
            StockTransaction(
                id = "t2", productId = "p1", productName = product.name,
                officeId = "office_2", transactionType = StockTxnType.SALE.name,
                qtyRemoved = 5.0, dateKey = "2026-12-18"
            )
        )
        val reportOffice2 = StockCalculator.buildDailyReport(
            products = listOf(product),
            transactions = txns,
            dateKey = "2026-12-18",
            officeFilter = "office_2"
        )
        assertEquals(1, reportOffice2.size)
        val row = reportOffice2.first()
        assertEquals(10.0, row.openingStock, 0.001)
        assertEquals(0.0, row.purchasedQty, 0.001)
        assertEquals(5.0, row.soldQty, 0.001)
        assertEquals(5.0, row.closingStock, 0.001)
        assertTrue(row.isLowStock)
        assertFalse(row.isOutOfStock)
        assertEquals(6000.0, row.totalPurchaseValue, 0.001)
        assertEquals(9000.0, row.totalSellingValue, 0.001)
    }

    @Test
    fun dashboardSummaryAggregatesAllEightMetrics() {
        val products = listOf(
            StockProduct(
                id = "p1", name = "Item A", purchasePrice = 100.0, sellingPrice = 150.0,
                currentStock = 10.0, minStockAlert = 3.0, shopBalances = mapOf("office_1" to 10.0)
            ),
            StockProduct(
                id = "p2", name = "Item B", purchasePrice = 200.0, sellingPrice = 300.0,
                currentStock = 2.0, minStockAlert = 5.0, shopBalances = mapOf("office_1" to 2.0)
            ),
            StockProduct(
                id = "p3", name = "Item C", purchasePrice = 50.0, sellingPrice = 80.0,
                currentStock = 0.0, minStockAlert = 2.0, shopBalances = mapOf("office_1" to 0.0)
            )
        )
        val txns = listOf(
            StockTransaction(id = "t1", officeId = "office_1", qtyAdded = 8.0, dateKey = "2026-12-18"),
            StockTransaction(id = "t2", officeId = "office_1", qtyRemoved = 3.0, dateKey = "2026-12-18"),
            StockTransaction(id = "t3", officeId = "office_2", qtyAdded = 99.0, dateKey = "2026-12-18")
        )
        val alerts = listOf(
            StockAlert(id = "a1", status = "ACTIVE"),
            StockAlert(id = "a2", status = "RESOLVED")
        )

        val summary = StockCalculator.buildDashboardSummary(
            products = products,
            transactions = txns,
            alerts = alerts,
            officeFilter = "office_1",
            todayKey = "2026-12-18"
        )
        assertEquals(3, summary.totalItems)
        assertEquals(12.0, summary.totalQuantity, 0.001)
        assertEquals(1400.0, summary.totalPurchaseValue, 0.001)
        assertEquals(2100.0, summary.totalSellingValue, 0.001)
        assertEquals(1, summary.lowStockCount)
        assertEquals(1, summary.outOfStockCount)
        assertEquals(8.0, summary.todayStockIn, 0.001)
        assertEquals(3.0, summary.todayStockOut, 0.001)
        assertEquals(1, summary.activeAlertsCount)
    }

    @Test
    fun safeMapperAndRounding_handleMalformedWebDocsAndNonFiniteNumbers() {
        assertEquals(0.0, StockCalculator.roundQty(Double.NaN), 0.001)
        assertEquals(0.0, StockCalculator.roundQty(Double.POSITIVE_INFINITY), 0.001)
        assertEquals("0", StockCalculator.formatQty(Double.NaN))

        val prod = com.example.data.StockSafeMapper.productFromMap(
            id = "p_web_1",
            data = mapOf(
                "name" to "Patch Cord 2m",
                "sku" to "PC-2M",
                "purchasePrice" to "120.5",
                "sellingPrice" to 200L,
                "currentStock" to Double.NaN,
                "officeId" to "office_2",
                "shopBalances" to mapOf("office_1" to 4L, "office_2" to "7", "bad" to null),
                "active" to "true",
                "createdAt" to 1_700_000_000_000L
            )
        )
        assertEquals("p_web_1", prod.id)
        assertEquals(120.5, prod.purchasePrice, 0.001)
        assertEquals(200.0, prod.sellingPrice, 0.001)
        assertEquals(0.0, prod.currentStock, 0.001)
        assertEquals("office_2", prod.defaultOfficeId)
        assertEquals(4.0, prod.shopBalances["office_1"] ?: 0.0, 0.001)
        assertEquals(7.0, prod.shopBalances["office_2"] ?: 0.0, 0.001)
        assertEquals(0.0, prod.shopBalances["bad"] ?: 0.0, 0.001)
        assertTrue(prod.active)
        assertTrue(prod.createdAt != null)

        val txn = com.example.data.StockSafeMapper.transactionFromMap(
            id = "t_bad_1",
            data = mapOf(
                "productName" to "Patch Cord",
                "qtyAdded" to "3",
                "qtyRemoved" to null,
                "createdAt" to "not-a-timestamp"
            )
        )
        assertEquals(3.0, txn.qtyAdded, 0.001)
        assertEquals(0.0, txn.qtyRemoved, 0.001)
        assertNull(txn.createdAt)
    }
}
