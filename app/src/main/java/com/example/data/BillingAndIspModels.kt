package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class GstDocumentType(
    val label: String,
    val shortCode: String,
    val isSale: Boolean,
    val isPurchase: Boolean,
    val isReturn: Boolean,
    val adjustsStockOnFinalize: Boolean,
    val defaultGstEnabled: Boolean
) {
    GST_TAX_INVOICE("GST Tax Invoice", "INV", true, false, false, true, true),
    NON_GST_INVOICE("Non-GST Bill", "NGST", true, false, false, true, false),
    RETAIL_INVOICE("Retail Bill", "RET", true, false, false, true, true),
    PROFORMA_INVOICE("Proforma Invoice", "PI", true, false, false, false, true),
    ESTIMATE_QUOTATION("Quotation / Estimate", "QTN", true, false, false, false, true),
    SALES_ORDER("Sales Order", "SO", true, false, false, false, true),
    DELIVERY_CHALLAN("Delivery Challan", "DC", true, false, false, true, false),
    CREDIT_NOTE("Sales Return / Credit Note", "CN", false, false, true, true, true),
    DEBIT_NOTE("Purchase Return / Debit Note", "DN", false, true, true, true, true),
    PURCHASE_INVOICE("Purchase Bill", "PUR", false, true, false, true, true),
    BROADBAND_MONTHLY("Broadband Monthly Bill", "BB", true, false, false, false, true),
    INSTALLATION_INVOICE("Installation Invoice", "INST", true, false, false, true, true),
    EQUIPMENT_SALE("Equipment Sale Bill", "EQP", true, false, false, true, true);

    companion object {
        fun fromRaw(raw: String?): GstDocumentType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GST_TAX_INVOICE
    }
}

data class GstLineItem(
    val productId: String = "",
    val sku: String = "",
    val barcode: String = "",
    val name: String = "",
    val hsnSac: String = "998422",
    val qty: Double = 1.0,
    val unit: String = "Nos",
    val rate: Double = 0.0,
    val discountPercent: Double = 0.0,
    val gstRatePercent: Double = 18.0,
    val taxableAmount: Double = 0.0,
    val cgst: Double = 0.0,
    val sgst: Double = 0.0,
    val igst: Double = 0.0,
    val lineTotal: Double = 0.0
)

object GstBillingCalculator {
    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun computeLine(
        productId: String,
        sku: String,
        name: String,
        hsnSac: String,
        qty: Double,
        unit: String,
        rate: Double,
        discountPercent: Double,
        gstRatePercent: Double,
        isInterState: Boolean,
        taxEnabled: Boolean,
        barcode: String = ""
    ): GstLineItem {
        val gross = qty.coerceAtLeast(0.0) * rate.coerceAtLeast(0.0)
        val disc = (discountPercent.coerceIn(0.0, 100.0) / 100.0) * gross
        val taxable = round2((gross - disc).coerceAtLeast(0.0))
        val effectiveRate = if (taxEnabled) gstRatePercent.coerceIn(0.0, 50.0) else 0.0
        val totalTax = round2(taxable * (effectiveRate / 100.0))
        val cgst = if (isInterState) 0.0 else round2(totalTax / 2.0)
        val sgst = if (isInterState) 0.0 else round2(totalTax - cgst)
        val igst = if (isInterState) totalTax else 0.0
        val total = round2(taxable + cgst + sgst + igst)
        return GstLineItem(
            productId = productId,
            sku = sku,
            barcode = barcode.trim(),
            name = name.trim(),
            hsnSac = hsnSac.trim().ifBlank { "9984" },
            qty = qty,
            unit = unit.trim().ifBlank { "Nos" },
            rate = round2(rate),
            discountPercent = round2(discountPercent),
            gstRatePercent = effectiveRate,
            taxableAmount = taxable,
            cgst = cgst,
            sgst = sgst,
            igst = igst,
            lineTotal = total
        )
    }

    fun encodeItems(items: List<GstLineItem>): String {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("productId", item.productId)
                    put("sku", item.sku)
                    put("barcode", item.barcode)
                    put("name", item.name)
                    put("hsnSac", item.hsnSac)
                    put("qty", item.qty)
                    put("unit", item.unit)
                    put("rate", item.rate)
                    put("discountPercent", item.discountPercent)
                    put("gstRatePercent", item.gstRatePercent)
                    put("taxableAmount", item.taxableAmount)
                    put("cgst", item.cgst)
                    put("sgst", item.sgst)
                    put("igst", item.igst)
                    put("lineTotal", item.lineTotal)
                }
            )
        }
        return array.toString()
    }

    fun decodeItems(json: String): List<GstLineItem> {
        if (json.isBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    add(
                        GstLineItem(
                            productId = o.optString("productId", ""),
                            sku = o.optString("sku", ""),
                            barcode = o.optString("barcode", ""),
                            name = o.optString("name", ""),
                            hsnSac = o.optString("hsnSac", "9984"),
                            qty = o.optDouble("qty", 1.0),
                            unit = o.optString("unit", "Nos"),
                            rate = o.optDouble("rate", 0.0),
                            discountPercent = o.optDouble("discountPercent", 0.0),
                            gstRatePercent = o.optDouble("gstRatePercent", 0.0),
                            taxableAmount = o.optDouble("taxableAmount", 0.0),
                            cgst = o.optDouble("cgst", 0.0),
                            sgst = o.optDouble("sgst", 0.0),
                            igst = o.optDouble("igst", 0.0),
                            lineTotal = o.optDouble("lineTotal", 0.0)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun currentFinancialYearCode(calendar: java.util.Calendar = java.util.Calendar.getInstance()): String {
        val month = calendar.get(java.util.Calendar.MONTH) + 1
        val year = calendar.get(java.util.Calendar.YEAR)
        val startYear = if (month >= 4) year else year - 1
        val endYearShort = (startYear + 1) % 100
        return String.format(Locale.US, "%02d-%02d", startYear % 100, endYearShort)
    }

    fun computeRoundOff(rawTotal: Double): Double {
        val rounded = round(rawTotal)
        val diff = round2(rounded - rawTotal)
        return if (abs(diff) <= 0.5) diff else 0.0
    }
}

@Keep
@IgnoreExtraProperties
data class BusinessProduct(
    @DocumentId val id: String = "",
    val name: String = "",
    val sku: String = "",
    val barcode: String = "",
    val hsnCode: String = "8517",
    val category: String = "NETWORKING",
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val wholesalePrice: Double = 0.0,
    val gstRatePercent: Double = 18.0,
    val unit: String = "Nos",
    val currentStock: Double = 0.0,
    val minStockThreshold: Double = 5.0,
    val officeId: String = "office_1",
    val allowNegativeStock: Boolean = false,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockMovement(
    @DocumentId val id: String = "",
    val productId: String = "",
    val productName: String = "",
    val movementType: String = "OPENING", // OPENING | PURCHASE | SALE | RETURN | ADJUSTMENT
    val qtyDelta: Double = 0.0,
    val referenceNo: String = "",
    val officeId: String = "office_1",
    val notes: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BusinessParty(
    @DocumentId val id: String = "",
    val partyType: String = "CUSTOMER", // CUSTOMER | SUPPLIER | BOTH
    val linkedUserUid: String = "",
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val billingAddress: String = "",
    val gstin: String = "",
    val stateName: String = "Telangana",
    val openingBalance: Double = 0.0,
    val currentBalance: Double = 0.0, // Positive = receivable, Negative = payable
    val creditLimit: Double = 0.0,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GstDocument(
    @DocumentId val id: String = "",
    val docNumber: String = "",
    val financialYear: String = "26-27",
    val docType: String = "GST_TAX_INVOICE",
    val partyId: String = "",
    val partyUid: String = "",
    val partyName: String = "",
    val partyPhone: String = "",
    val partyGstin: String = "",
    val partyAddress: String = "",
    val placeOfSupply: String = "Telangana",
    val isInterState: Boolean = false,
    val itemsJson: String = "[]",
    val taxableTotal: Double = 0.0,
    val cgstTotal: Double = 0.0,
    val sgstTotal: Double = 0.0,
    val igstTotal: Double = 0.0,
    val discountAmount: Double = 0.0,
    val transportCharges: Double = 0.0,
    val roundOff: Double = 0.0,
    val grandTotal: Double = 0.0,
    val paidAmount: Double = 0.0,
    val balanceDue: Double = 0.0,
    val paymentMode: String = "UPI",
    val status: String = "DRAFT", // DRAFT | FINALIZED | CANCELLED
    val sourceCategory: String = "BUSINESS_SALES", // BUSINESS_SALES | PURCHASE | BROADBAND_SERVICE | ANP_RECHARGE
    val linkedTicketId: String = "",
    val convertedFromId: String = "",
    val notes: String = "",
    val createdBy: String = "",
    val createdByName: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireSubscriber(
    @DocumentId val id: String = "",
    val internalCustomerId: String = "",
    val externalSubscriberId: String = "",
    val connectionId: String = "",
    val anpId: String = "",
    val customerName: String = "",
    val mobile: String = "",
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val planName: String = "",
    val monthlyRental: Double = 0.0,
    val gstRatePercent: Double = 18.0,
    val activationDate: String = "",
    val renewalDate: String = "",
    val connectionStatus: String = "ACTIVE", // NEW | PENDING_INSTALLATION | ACTIVE | SUSPENDED | TERMINATED
    val paymentStatus: String = "PAID", // PAID | DUE | OVERDUE
    val assignedStaffUid: String = "",
    val officeId: String = "office_1",
    val syncedSource: String = "MANUAL", // MANUAL | CSV | RAILWIRE_API
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwirePlan(
    @DocumentId val id: String = "",
    val planCode: String = "",
    val name: String = "",
    val speedLabel: String = "",
    val validityDays: Int = 30,
    val monthlyRental: Double = 0.0,
    val gstRatePercent: Double = 18.0,
    val installationCharge: Double = 0.0,
    val isRailwirePlan: Boolean = true,
    val active: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireTransaction(
    @DocumentId val id: String = "",
    val subscriberId: String = "",
    val subscriberName: String = "",
    val externalTxnId: String = "",
    val txnType: String = "CUSTOMER_RECHARGE", // CUSTOMER_RECHARGE | WALLET_TOPUP | COMMISSION | PARTNER_SETTLEMENT
    val amountInr: Double = 0.0,
    val commissionInr: Double = 0.0,
    val status: String = "RECORDED", // RECORDED | VERIFIED | DISPUTED
    val paymentMode: String = "UPI",
    val notes: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RailwireSyncStatus(
    @DocumentId val id: String = "railwire_sync_status",
    val connectorState: String = "MANUAL_AND_CSV_ONLY", // MANUAL_AND_CSV_ONLY | AWAITING_OFFICIAL_CREDENTIALS | API_SYNC_ACTIVE
    val lastCheckpointMs: Long = 0L,
    val lastMessage: String = "Using manual & CSV subscriber records. Official RailWire API credentials not provisioned.",
    val schedulerIntervalMin: Int = 5,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NetworkDevice(
    @DocumentId val id: String = "",
    val deviceType: String = "OLT", // OLT | ONU_ONT | ROUTER | SWITCH | SPLITTER_ODF
    val name: String = "",
    val vendor: String = "Syrotech", // Huawei | ZTE | Syrotech | TP-Link | MikroTik | Other
    val model: String = "",
    val serialNumber: String = "",
    val macAddress: String = "",
    val managementIp: String = "",
    val ponPortCount: Int = 8,
    val parentDeviceId: String = "",
    val subscriberId: String = "",
    val officeId: String = "office_1",
    val latitude: Double = 18.0453,
    val longitude: Double = 78.2608,
    val monitoringMode: String = "MANUAL", // MANUAL | SNMP
    val status: String = "REGISTERED", // REGISTERED | VERIFIED_ONLINE | FAULT | MAINTENANCE
    val notes: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NetworkFault(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val faultType: String = "FIBER_CUT", // FIBER_CUT | OLT_PON_FAULT | ONU_OFFLINE | POWER_FAILURE | OUTAGE
    val severity: String = "HIGH", // LOW | MEDIUM | HIGH | CRITICAL
    val affectedCustomerCount: Int = 1,
    val description: String = "",
    val assignedStaffUid: String = "",
    val assignedStaffName: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val beforePhotoPath: String = "",
    val afterPhotoPath: String = "",
    val resolutionNotes: String = "",
    val status: String = "OPEN", // OPEN | IN_PROGRESS | RESOLVED
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
