package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.roundToLong

enum class StockTxnType(val label: String, val isInward: Boolean) {
    OPENING("Opening Stock", true),
    PURCHASE("Purchase In", true),
    SALE("Sold (Invoice)", false),
    SALES_RETURN("Sales Return", true),
    SUPPLIER_RETURN("Supplier Return", false),
    DAMAGED("Damaged Stock", false),
    ADJUSTMENT_ADD("Adjustment (+)", true),
    ADJUSTMENT_REDUCE("Adjustment (-)", false),
    INVOICE_CANCEL_REVERSAL("Invoice Cancel Reversal", true),
    EDIT_AUDIT("Item Edit History", true)
}

enum class StockSubScreen(val title: String) {
    DASHBOARD("Stock Dashboard"),
    STOCK_LIST("Stock List"),
    ADD_ITEM("Add New Item"),
    EDIT_ITEM("Edit Item"),
    DAILY_REPORT("Daily Stock Report"),
    MOVEMENT_HISTORY("Stock Movement History"),
    LOW_STOCK_REPORT("Low Stock Report"),
    STOCK_ADJUSTMENT("Stock Adjustment"),
    PURCHASE_ENTRY("Purchase Stock Entry"),
    DAMAGED_ENTRY("Damaged Stock Entry")
}

object StockUnits {
    val ALL = listOf("Piece", "Box", "Meter", "Roll", "Drum", "Kg", "Litre", "Set", "Nos", "Pack")
}

object StockDefaultShops {
    val SHOPS = listOf(
        "office_1" to "Main Shop (Office 1)",
        "office_2" to "Branch Depot (Office 2)"
    )

    fun labelFor(officeId: String): String {
        return SHOPS.firstOrNull { it.first == officeId }?.second
            ?: officeId.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

@Keep
@IgnoreExtraProperties
data class StockProduct(
    @DocumentId val id: String = "",
    val name: String = "",
    val sku: String = "",
    val barcode: String = "",
    val hsnCode: String = "",
    val category: String = "",
    val brand: String = "",
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val wholesalePrice: Double = 0.0,
    val gstRatePercent: Double = 18.0,
    val openingStock: Double = 0.0,
    val purchasedStock: Double = 0.0,
    val salesReturnStock: Double = 0.0,
    val soldStock: Double = 0.0,
    val damagedStock: Double = 0.0,
    val supplierReturnStock: Double = 0.0,
    val adjustmentDelta: Double = 0.0,
    val currentStock: Double = 0.0,
    val minStockAlert: Double = 5.0,
    val supplierId: String = "",
    val supplierName: String = "",
    val unit: String = "Piece",
    val purchaseDate: String = "",
    val photoUri: String = "",
    val defaultOfficeId: String = "office_1",
    val shopBalances: Map<String, Double> = emptyMap(),
    val allowNegativeStock: Boolean = false,
    val active: Boolean = true,
    val createdBy: String = "",
    val updatedBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val computedAvailable: Double
        get() = StockCalculator.calculateAvailableStock(
            openingStock = openingStock,
            purchasedStock = purchasedStock,
            salesReturnStock = salesReturnStock,
            soldStock = soldStock,
            damagedStock = damagedStock,
            supplierReturnStock = supplierReturnStock,
            adjustmentDelta = adjustmentDelta
        )

    fun balanceAt(officeId: String): Double {
        if (officeId.isBlank() || officeId == "ALL") return currentStock
        return shopBalances[officeId] ?: if (defaultOfficeId == officeId) currentStock else 0.0
    }

    @get:Exclude
    val isOutOfStock: Boolean get() = currentStock <= 0.0
    @get:Exclude
    val isLowStock: Boolean get() = currentStock > 0.0 && minStockAlert > 0.0 && currentStock <= minStockAlert
    @get:Exclude
    val purchaseValue: Double get() = StockCalculator.roundQty(currentStock.coerceAtLeast(0.0) * purchasePrice)
    @get:Exclude
    val sellingValue: Double get() = StockCalculator.roundQty(currentStock.coerceAtLeast(0.0) * sellingPrice)
}

@Keep
@IgnoreExtraProperties
data class StockTransaction(
    @DocumentId val id: String = "",
    val idempotencyKey: String = "",
    val productId: String = "",
    val productName: String = "",
    val sku: String = "",
    val category: String = "",
    val supplierName: String = "",
    val officeId: String = "office_1",
    val transactionType: String = "OPENING",
    val previousQty: Double = 0.0,
    val qtyAdded: Double = 0.0,
    val qtyRemoved: Double = 0.0,
    val newQty: Double = 0.0,
    val unitPrice: Double = 0.0,
    val referenceNo: String = "",
    val referenceDocId: String = "",
    val dateKey: String = "",
    val performedByUid: String = "",
    val performedByName: String = "",
    val remarks: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockDailyReportRow(
    @DocumentId val id: String = "",
    val dateKey: String = "",
    val officeId: String = "office_1",
    val productId: String = "",
    val productName: String = "",
    val sku: String = "",
    val category: String = "",
    val supplierName: String = "",
    val unit: String = "Piece",
    val openingStock: Double = 0.0,
    val purchasedQty: Double = 0.0,
    val soldQty: Double = 0.0,
    val salesReturnQty: Double = 0.0,
    val supplierReturnQty: Double = 0.0,
    val damagedQty: Double = 0.0,
    val adjustmentNetQty: Double = 0.0,
    val closingStock: Double = 0.0,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val totalPurchaseValue: Double = 0.0,
    val totalSellingValue: Double = 0.0,
    val minStockAlert: Double = 0.0,
    val isLowStock: Boolean = false,
    val isOutOfStock: Boolean = false,
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockCategory(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val active: Boolean = true,
    val updatedBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SupplierRecord(
    @DocumentId val id: String = "",
    val name: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    val active: Boolean = true,
    val updatedBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockAlert(
    @DocumentId val id: String = "",
    val productId: String = "",
    val productName: String = "",
    val sku: String = "",
    val officeId: String = "office_1",
    val alertType: String = "LOW_STOCK",
    val severity: String = "WARNING",
    val currentStock: Double = 0.0,
    val minStockAlert: Double = 0.0,
    val message: String = "",
    val status: String = "ACTIVE",
    val triggeredByUid: String = "",
    val triggeredByName: String = "",
    val acknowledgedBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class StockDashboardSummary(
    val totalItems: Int = 0,
    val totalQuantity: Double = 0.0,
    val totalPurchaseValue: Double = 0.0,
    val totalSellingValue: Double = 0.0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val todayStockIn: Double = 0.0,
    val todayStockOut: Double = 0.0,
    val activeAlertsCount: Int = 0
)

data class StockAlertEvaluation(
    val alertType: String?,
    val severity: String,
    val message: String
)

data class GstStockAction(
    val txnType: StockTxnType,
    val deltaSign: Int
)

object StockCalculator {
    fun roundQty(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val scaled = value * 1000.0
        if (!scaled.isFinite()) return 0.0
        return scaled.roundToLong() / 1000.0
    }

    fun formatQty(value: Double): String {
        val rounded = roundQty(value)
        return if (rounded % 1.0 == 0.0) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    fun todayDateKey(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date())
    }

    /**
     * Exact formula:
     * Available Stock = Opening Stock + Purchased Stock + Customer Sales Returns
     *                 - Sold Stock - Damaged Stock - Supplier Returns (+ Adjustments)
     */
    fun calculateAvailableStock(
        openingStock: Double,
        purchasedStock: Double,
        salesReturnStock: Double,
        soldStock: Double,
        damagedStock: Double,
        supplierReturnStock: Double,
        adjustmentDelta: Double = 0.0
    ): Double = roundQty(
        openingStock + purchasedStock + salesReturnStock -
            soldStock - damagedStock - supplierReturnStock + adjustmentDelta
    )

    fun resolveGstDocumentAction(docType: GstDocumentType): GstStockAction = when (docType) {
        GstDocumentType.PURCHASE_INVOICE -> GstStockAction(StockTxnType.PURCHASE, 1)
        GstDocumentType.CREDIT_NOTE -> GstStockAction(StockTxnType.SALES_RETURN, 1)
        GstDocumentType.DEBIT_NOTE -> GstStockAction(StockTxnType.SUPPLIER_RETURN, -1)
        GstDocumentType.GST_TAX_INVOICE,
        GstDocumentType.NON_GST_INVOICE,
        GstDocumentType.RETAIL_INVOICE,
        GstDocumentType.DELIVERY_CHALLAN,
        GstDocumentType.INSTALLATION_INVOICE,
        GstDocumentType.EQUIPMENT_SALE -> GstStockAction(StockTxnType.SALE, -1)
        else -> GstStockAction(StockTxnType.EDIT_AUDIT, 0)
    }

    fun sanitizeIdSegment(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)

    fun buildIdempotencyKey(
        prefix: String,
        referenceId: String,
        txnType: StockTxnType,
        productId: String,
        officeId: String
    ): String = listOf(prefix, referenceId, txnType.name, productId, officeId)
        .map { sanitizeIdSegment(it) }
        .filter { it.isNotBlank() }
        .joinToString("_")
        .take(128)

    fun evaluateAlert(
        productName: String,
        unit: String,
        currentStock: Double,
        minStockAlert: Double
    ): StockAlertEvaluation {
        val stock = roundQty(currentStock)
        val label = unit.ifBlank { "units" }
        return when {
            stock <= 0.0 -> StockAlertEvaluation(
                alertType = "OUT_OF_STOCK",
                severity = "CRITICAL",
                message = "Out of stock: $productName has ${formatQty(stock)} $label remaining."
            )
            minStockAlert > 0.0 && stock <= minStockAlert -> StockAlertEvaluation(
                alertType = "LOW_STOCK",
                severity = "WARNING",
                message = "Low stock: $productName has ${formatQty(stock)} $label (min ${formatQty(minStockAlert)})."
            )
            minStockAlert > 0.0 && stock <= ceil(minStockAlert * 1.25) -> StockAlertEvaluation(
                alertType = "MIN_QTY_WARNING",
                severity = "INFO",
                message = "Near minimum stock: $productName has ${formatQty(stock)} $label (min ${formatQty(minStockAlert)})."
            )
            else -> StockAlertEvaluation(null, "INFO", "")
        }
    }

    fun buildDashboardSummary(
        products: List<StockProduct>,
        transactions: List<StockTransaction>,
        alerts: List<StockAlert>,
        officeFilter: String = "ALL",
        todayKey: String = todayDateKey()
    ): StockDashboardSummary {
        val scopedTxns = transactions.filter {
            it.dateKey == todayKey && (officeFilter == "ALL" || it.officeId == officeFilter)
        }
        val activeProducts = products.filter { it.active }
        var totalQty = 0.0
        var totalBuy = 0.0
        var totalSell = 0.0
        var lowCount = 0
        var outCount = 0

        for (p in activeProducts) {
            val bal = p.balanceAt(officeFilter)
            totalQty += bal
            totalBuy += bal.coerceAtLeast(0.0) * p.purchasePrice
            totalSell += bal.coerceAtLeast(0.0) * p.sellingPrice
            when {
                bal <= 0.0 -> outCount++
                p.minStockAlert > 0.0 && bal <= p.minStockAlert -> lowCount++
            }
        }

        return StockDashboardSummary(
            totalItems = activeProducts.size,
            totalQuantity = roundQty(totalQty),
            totalPurchaseValue = roundQty(totalBuy),
            totalSellingValue = roundQty(totalSell),
            lowStockCount = lowCount,
            outOfStockCount = outCount,
            todayStockIn = roundQty(scopedTxns.sumOf { it.qtyAdded }),
            todayStockOut = roundQty(scopedTxns.sumOf { it.qtyRemoved }),
            activeAlertsCount = alerts.count { it.status == "ACTIVE" }
        )
    }

    /**
     * Dynamically reconstructs the Daily Stock Report for any date, shop, category,
     * supplier, and search filter using live products and immutable stock_transactions.
     */
    fun buildDailyReport(
        products: List<StockProduct>,
        transactions: List<StockTransaction>,
        dateKey: String,
        officeFilter: String = "ALL",
        categoryFilter: String = "ALL",
        supplierFilter: String = "ALL",
        searchQuery: String = ""
    ): List<StockDailyReportRow> {
        val q = searchQuery.trim().lowercase(Locale.US)
        val filteredProducts = products.filter { p ->
            p.active &&
                (categoryFilter == "ALL" || p.category.equals(categoryFilter, ignoreCase = true)) &&
                (supplierFilter == "ALL" || p.supplierName.equals(supplierFilter, ignoreCase = true)) &&
                (q.isBlank() ||
                    p.name.lowercase(Locale.US).contains(q) ||
                    p.sku.lowercase(Locale.US).contains(q) ||
                    p.barcode.lowercase(Locale.US).contains(q))
        }

        return filteredProducts.map { p ->
            val prodTxns = transactions.filter {
                it.productId == p.id && (officeFilter == "ALL" || it.officeId == officeFilter)
            }
            val dayTxns = prodTxns.filter { it.dateKey == dateKey }
            val futureTxns = prodTxns.filter { it.dateKey > dateKey }

            val purchased = roundQty(dayTxns.filter { it.transactionType == StockTxnType.PURCHASE.name }.sumOf { it.qtyAdded })
            val sold = roundQty(dayTxns.filter { it.transactionType == StockTxnType.SALE.name }.sumOf { it.qtyRemoved })
            val salesRet = roundQty(dayTxns.filter { it.transactionType == StockTxnType.SALES_RETURN.name }.sumOf { it.qtyAdded })
            val suppRet = roundQty(dayTxns.filter { it.transactionType == StockTxnType.SUPPLIER_RETURN.name }.sumOf { it.qtyRemoved })
            val damaged = roundQty(dayTxns.filter { it.transactionType == StockTxnType.DAMAGED.name }.sumOf { it.qtyRemoved })
            val adjNet = roundQty(
                dayTxns.filter {
                    it.transactionType == StockTxnType.ADJUSTMENT_ADD.name ||
                        it.transactionType == StockTxnType.ADJUSTMENT_REDUCE.name ||
                        it.transactionType == StockTxnType.INVOICE_CANCEL_REVERSAL.name
                }.sumOf { it.qtyAdded - it.qtyRemoved }
            )

            val futureNet = futureTxns.sumOf { it.qtyAdded - it.qtyRemoved }
            val currentBal = p.balanceAt(officeFilter)
            val closing = roundQty(currentBal - futureNet)
            val dayNet = purchased + salesRet - sold - damaged - suppRet + adjNet
            val opening = roundQty(closing - dayNet)

            StockDailyReportRow(
                id = "${dateKey}_${officeFilter}_${p.id}",
                dateKey = dateKey,
                officeId = if (officeFilter == "ALL") p.defaultOfficeId else officeFilter,
                productId = p.id,
                productName = p.name,
                sku = p.sku,
                category = p.category,
                supplierName = p.supplierName,
                unit = p.unit,
                openingStock = opening,
                purchasedQty = purchased,
                soldQty = sold,
                salesReturnQty = salesRet,
                supplierReturnQty = suppRet,
                damagedQty = damaged,
                adjustmentNetQty = adjNet,
                closingStock = closing,
                purchasePrice = p.purchasePrice,
                sellingPrice = p.sellingPrice,
                totalPurchaseValue = roundQty(closing.coerceAtLeast(0.0) * p.purchasePrice),
                totalSellingValue = roundQty(closing.coerceAtLeast(0.0) * p.sellingPrice),
                minStockAlert = p.minStockAlert,
                isOutOfStock = closing <= 0.0,
                isLowStock = closing > 0.0 && p.minStockAlert > 0.0 && closing <= p.minStockAlert
            )
        }.sortedBy { it.productName.lowercase(Locale.US) }
    }
}
