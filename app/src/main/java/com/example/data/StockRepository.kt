package com.example.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Pure defensive mappers preventing uncaught RuntimeExceptions inside Firestore
 * snapshot listeners when documents come from Web/Cloud Functions or legacy schemas.
 */
object StockSafeMapper {
    fun safeDouble(value: Any?, default: Double = 0.0): Double {
        val parsed = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }
        return if (parsed != null && parsed.isFinite()) parsed else default
    }

    fun safeString(value: Any?, default: String = ""): String = when (value) {
        is String -> value
        null -> default
        else -> value.toString()
    }

    fun safeBoolean(value: Any?, default: Boolean = false): Boolean = when (value) {
        is Boolean -> value
        is String -> value.equals("true", ignoreCase = true)
        is Number -> value.toInt() != 0
        else -> default
    }

    fun safeTimestamp(value: Any?): Timestamp? = when (value) {
        is Timestamp -> value
        is java.util.Date -> Timestamp(value)
        is Number -> {
            val ms = value.toLong()
            if (ms > 0L) Timestamp(ms / 1000L, ((ms % 1000L) * 1_000_000L).toInt()) else null
        }
        else -> null
    }

    fun safeDoubleMap(value: Any?): Map<String, Double> {
        val raw = value as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Double>(raw.size)
        for ((k, v) in raw) {
            val key = k?.toString()?.trim().orEmpty()
            if (key.isNotBlank()) {
                out[key] = safeDouble(v, 0.0)
            }
        }
        return out
    }

    fun productFromMap(id: String, data: Map<String, Any?>): StockProduct = StockProduct(
        id = id,
        name = safeString(data["name"]),
        sku = safeString(data["sku"]),
        barcode = safeString(data["barcode"]),
        hsnCode = safeString(data["hsnCode"]),
        category = safeString(data["category"]),
        brand = safeString(data["brand"]),
        purchasePrice = safeDouble(data["purchasePrice"]),
        sellingPrice = safeDouble(data["sellingPrice"]),
        wholesalePrice = safeDouble(data["wholesalePrice"]),
        gstRatePercent = safeDouble(data["gstRatePercent"], 18.0),
        openingStock = safeDouble(data["openingStock"]),
        purchasedStock = safeDouble(data["purchasedStock"]),
        salesReturnStock = safeDouble(data["salesReturnStock"]),
        soldStock = safeDouble(data["soldStock"]),
        damagedStock = safeDouble(data["damagedStock"]),
        supplierReturnStock = safeDouble(data["supplierReturnStock"]),
        adjustmentDelta = safeDouble(data["adjustmentDelta"]),
        currentStock = safeDouble(data["currentStock"]),
        minStockAlert = safeDouble(data["minStockAlert"], 5.0),
        supplierId = safeString(data["supplierId"]),
        supplierName = safeString(data["supplierName"]),
        unit = safeString(data["unit"], "Piece").ifBlank { "Piece" },
        purchaseDate = safeString(data["purchaseDate"]),
        photoUri = safeString(data["photoUri"]),
        defaultOfficeId = safeString(data["defaultOfficeId"])
            .ifBlank { safeString(data["officeId"], "office_1") }
            .ifBlank { "office_1" },
        shopBalances = safeDoubleMap(data["shopBalances"]),
        allowNegativeStock = safeBoolean(data["allowNegativeStock"], false),
        active = safeBoolean(data["active"], true),
        createdBy = safeString(data["createdBy"]),
        updatedBy = safeString(data["updatedBy"]),
        createdAt = safeTimestamp(data["createdAt"]),
        updatedAt = safeTimestamp(data["updatedAt"])
    )

    fun transactionFromMap(id: String, data: Map<String, Any?>): StockTransaction = StockTransaction(
        id = id,
        idempotencyKey = safeString(data["idempotencyKey"]),
        productId = safeString(data["productId"]),
        productName = safeString(data["productName"]),
        sku = safeString(data["sku"]),
        category = safeString(data["category"]),
        supplierName = safeString(data["supplierName"]),
        officeId = safeString(data["officeId"], "office_1").ifBlank { "office_1" },
        transactionType = safeString(data["transactionType"], "OPENING").ifBlank { "OPENING" },
        previousQty = safeDouble(data["previousQty"]),
        qtyAdded = safeDouble(data["qtyAdded"]),
        qtyRemoved = safeDouble(data["qtyRemoved"]),
        newQty = safeDouble(data["newQty"]),
        unitPrice = safeDouble(data["unitPrice"]),
        referenceNo = safeString(data["referenceNo"]),
        referenceDocId = safeString(data["referenceDocId"]),
        dateKey = safeString(data["dateKey"]),
        performedByUid = safeString(data["performedByUid"]),
        performedByName = safeString(data["performedByName"]),
        remarks = safeString(data["remarks"]),
        createdAt = safeTimestamp(data["createdAt"])
    )

    fun categoryFromMap(id: String, data: Map<String, Any?>): StockCategory = StockCategory(
        id = id,
        name = safeString(data["name"]),
        description = safeString(data["description"]),
        active = safeBoolean(data["active"], true),
        updatedBy = safeString(data["updatedBy"]),
        createdAt = safeTimestamp(data["createdAt"]),
        updatedAt = safeTimestamp(data["updatedAt"])
    )

    fun supplierFromMap(id: String, data: Map<String, Any?>): SupplierRecord = SupplierRecord(
        id = id,
        name = safeString(data["name"]),
        contactPerson = safeString(data["contactPerson"]),
        phone = safeString(data["phone"]),
        email = safeString(data["email"]),
        address = safeString(data["address"]),
        gstin = safeString(data["gstin"]),
        active = safeBoolean(data["active"], true),
        updatedBy = safeString(data["updatedBy"]),
        createdAt = safeTimestamp(data["createdAt"]),
        updatedAt = safeTimestamp(data["updatedAt"])
    )

    fun alertFromMap(id: String, data: Map<String, Any?>): StockAlert = StockAlert(
        id = id,
        productId = safeString(data["productId"]),
        productName = safeString(data["productName"]),
        sku = safeString(data["sku"]),
        officeId = safeString(data["officeId"], "office_1").ifBlank { "office_1" },
        alertType = safeString(data["alertType"], "LOW_STOCK").ifBlank { "LOW_STOCK" },
        severity = safeString(data["severity"], "WARNING").ifBlank { "WARNING" },
        currentStock = safeDouble(data["currentStock"]),
        minStockAlert = safeDouble(data["minStockAlert"]),
        message = safeString(data["message"]),
        status = safeString(data["status"], "ACTIVE").ifBlank { "ACTIVE" },
        triggeredByUid = safeString(data["triggeredByUid"]),
        triggeredByName = safeString(data["triggeredByName"]),
        acknowledgedBy = safeString(data["acknowledgedBy"]),
        createdAt = safeTimestamp(data["createdAt"]),
        updatedAt = safeTimestamp(data["updatedAt"])
    )
}

/**
 * Repository for the complete Stock Management System.
 * Uses Firestore transactions with deterministic idempotency keys,
 * preserves immutable stock_transactions ledger, supports multi-location
 * shop balances, and keeps legacy business_products/stock_movements synced.
 */
class StockRepository(private val db: FirebaseFirestore) {

    private fun <T> observeSafeList(
        query: Query,
        mapper: (id: String, data: Map<String, Any?>) -> T
    ): Flow<List<T>> = callbackFlow {
        val reg = try {
            query.addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = runCatching {
                    snap?.documents?.mapNotNull { doc ->
                        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: return@mapNotNull null
                        runCatching { mapper(doc.id, data) }.getOrNull()
                    }.orEmpty()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        } catch (_: Exception) {
            trySend(emptyList())
            null
        }
        awaitClose { reg?.remove() }
    }

    fun observeProducts(): Flow<List<StockProduct>> = observeSafeList(
        query = db.collection("products").orderBy("name", Query.Direction.ASCENDING),
        mapper = StockSafeMapper::productFromMap
    )

    fun observeTransactions(limit: Long = 300): Flow<List<StockTransaction>> = observeSafeList(
        query = db.collection("stock_transactions")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit),
        mapper = StockSafeMapper::transactionFromMap
    )

    fun observeCategories(): Flow<List<StockCategory>> = observeSafeList(
        query = db.collection("stock_categories").orderBy("name", Query.Direction.ASCENDING),
        mapper = StockSafeMapper::categoryFromMap
    )

    fun observeSuppliers(): Flow<List<SupplierRecord>> = observeSafeList(
        query = db.collection("suppliers").orderBy("name", Query.Direction.ASCENDING),
        mapper = StockSafeMapper::supplierFromMap
    )

    fun observeAlerts(): Flow<List<StockAlert>> = observeSafeList(
        query = db.collection("stock_alerts")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(120),
        mapper = StockSafeMapper::alertFromMap
    )

    suspend fun addNewProduct(
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        brand: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        openingStock: Double,
        minStockAlert: Double,
        supplierName: String,
        unit: String,
        purchaseDate: String,
        photoUri: String,
        officeId: String,
        allowNegativeStock: Boolean,
        actorUid: String,
        actorName: String
    ): Result<String> = runCatching {
        val cleanName = name.trim()
        val cleanSku = sku.trim().uppercase()
        require(cleanName.isNotBlank()) { "Item name is required." }
        require(cleanSku.isNotBlank()) { "Item code / SKU is required." }
        require(purchasePrice >= 0.0 && sellingPrice >= 0.0) { "Prices must be non-negative." }
        require(openingStock >= 0.0) { "Opening stock cannot be negative." }

        val cleanOffice = officeId.trim().ifBlank { "office_1" }
        val cleanCat = category.trim().ifBlank { "General" }
        val cleanUnit = unit.trim().ifBlank { "Piece" }
        val cleanDate = purchaseDate.trim().ifBlank { StockCalculator.todayDateKey() }
        val prodId = "prd_${StockCalculator.sanitizeIdSegment(cleanSku).lowercase()}_${UUID.randomUUID().toString().take(6)}"
        val openQty = StockCalculator.roundQty(openingStock)

        val prodRef = db.collection("products").document(prodId)
        val bpRef = db.collection("business_products").document(prodId)
        val txnId = StockCalculator.buildIdempotencyKey("open", prodId, StockTxnType.OPENING, prodId, cleanOffice)
        val txnRef = db.collection("stock_transactions").document(txnId)
        val movRef = db.collection("stock_movements").document(txnId)

        db.runTransaction { tx ->
            val ts = FieldValue.serverTimestamp()
            tx.set(
                prodRef,
                mapOf(
                    "name" to cleanName.take(140),
                    "sku" to cleanSku.take(50),
                    "barcode" to barcode.trim().take(60),
                    "hsnCode" to hsnCode.trim().take(20),
                    "category" to cleanCat.take(80),
                    "brand" to brand.trim().take(60),
                    "purchasePrice" to StockCalculator.roundQty(purchasePrice),
                    "sellingPrice" to StockCalculator.roundQty(sellingPrice),
                    "wholesalePrice" to StockCalculator.roundQty(wholesalePrice),
                    "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                    "openingStock" to openQty,
                    "purchasedStock" to 0.0,
                    "salesReturnStock" to 0.0,
                    "soldStock" to 0.0,
                    "damagedStock" to 0.0,
                    "supplierReturnStock" to 0.0,
                    "adjustmentDelta" to 0.0,
                    "currentStock" to openQty,
                    "minStockAlert" to StockCalculator.roundQty(minStockAlert.coerceAtLeast(0.0)),
                    "supplierId" to "",
                    "supplierName" to supplierName.trim().take(120),
                    "unit" to cleanUnit.take(30),
                    "purchaseDate" to cleanDate,
                    "photoUri" to photoUri.trim().take(300000),
                    "defaultOfficeId" to cleanOffice,
                    "shopBalances" to mapOf(cleanOffice to openQty),
                    "allowNegativeStock" to allowNegativeStock,
                    "active" to true,
                    "createdBy" to actorUid,
                    "updatedBy" to actorUid,
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            )

            // Keep existing Billing module catalog synchronized
            tx.set(
                bpRef,
                mapOf(
                    "name" to cleanName.take(120),
                    "sku" to cleanSku.take(40),
                    "barcode" to barcode.trim().take(60),
                    "hsnCode" to hsnCode.trim().take(20),
                    "category" to cleanCat.take(60),
                    "purchasePrice" to StockCalculator.roundQty(purchasePrice),
                    "sellingPrice" to StockCalculator.roundQty(sellingPrice),
                    "wholesalePrice" to StockCalculator.roundQty(wholesalePrice),
                    "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                    "unit" to cleanUnit.take(20),
                    "currentStock" to openQty,
                    "minStockThreshold" to StockCalculator.roundQty(minStockAlert.coerceAtLeast(0.0)),
                    "officeId" to cleanOffice,
                    "allowNegativeStock" to allowNegativeStock,
                    "updatedBy" to actorUid,
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            )

            tx.set(
                txnRef,
                mapOf(
                    "idempotencyKey" to txnId,
                    "productId" to prodId,
                    "productName" to cleanName.take(140),
                    "sku" to cleanSku.take(50),
                    "category" to cleanCat.take(80),
                    "supplierName" to supplierName.trim().take(120),
                    "officeId" to cleanOffice,
                    "transactionType" to StockTxnType.OPENING.name,
                    "previousQty" to 0.0,
                    "qtyAdded" to openQty,
                    "qtyRemoved" to 0.0,
                    "newQty" to openQty,
                    "unitPrice" to StockCalculator.roundQty(purchasePrice),
                    "referenceNo" to "OPEN:$cleanSku",
                    "referenceDocId" to prodId,
                    "dateKey" to cleanDate,
                    "performedByUid" to actorUid,
                    "performedByName" to actorName.ifBlank { "Admin" },
                    "remarks" to "Opening stock added for ${StockDefaultShops.labelFor(cleanOffice)}",
                    "createdAt" to ts
                )
            )

            if (openQty > 0.0) {
                tx.set(
                    movRef,
                    mapOf(
                        "productId" to prodId,
                        "productName" to cleanName.take(120),
                        "movementType" to "OPENING",
                        "qtyDelta" to openQty,
                        "referenceNo" to "OPEN:$cleanSku",
                        "officeId" to cleanOffice,
                        "notes" to "Opening stock entry",
                        "createdBy" to actorUid,
                        "createdAt" to ts
                    )
                )
            }

            val eval = StockCalculator.evaluateAlert(cleanName, cleanUnit, openQty, minStockAlert)
            if (eval.alertType != null) {
                val alertId = "stock_${prodId}_${eval.alertType}".take(128)
                tx.set(
                    db.collection("stock_alerts").document(alertId),
                    mapOf(
                        "productId" to prodId,
                        "productName" to cleanName.take(140),
                        "sku" to cleanSku.take(50),
                        "officeId" to cleanOffice,
                        "alertType" to eval.alertType,
                        "severity" to eval.severity,
                        "currentStock" to openQty,
                        "minStockAlert" to StockCalculator.roundQty(minStockAlert),
                        "message" to eval.message,
                        "status" to "ACTIVE",
                        "triggeredByUid" to actorUid,
                        "triggeredByName" to actorName.ifBlank { "Admin" },
                        "acknowledgedBy" to "",
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                )
            }
        }.await()

        // Ensure category and supplier appear in masters
        upsertCategoryIfNew(cleanCat, actorUid)
        if (supplierName.isNotBlank()) upsertSupplierIfNew(supplierName.trim(), actorUid)
        prodId
    }

    /**
     * Edits item metadata/prices and optionally adjusts quantity while ALWAYS writing
     * immutable audit entries in stock_transactions & notifying Admin.
     */
    suspend fun editProduct(
        productId: String,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        brand: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        minStockAlert: Double,
        supplierName: String,
        unit: String,
        photoUri: String,
        allowNegativeStock: Boolean,
        qtyChangeDelta: Double,
        officeId: String,
        remarks: String,
        actorUid: String,
        actorName: String
    ): Result<Unit> = runCatching {
        require(name.trim().isNotBlank()) { "Item name is required." }
        val cleanOffice = officeId.trim().ifBlank { "office_1" }
        val prodRef = db.collection("products").document(productId)
        val bpRef = db.collection("business_products").document(productId)
        val dateKey = StockCalculator.todayDateKey()
        val editKey = "edit_${productId}_${System.currentTimeMillis()}".take(128)

        db.runTransaction { tx ->
            val snap = tx.get(prodRef)
            require(snap.exists()) { "Product not found." }
            val bpSnap = tx.get(bpRef)

            val prevOpening = StockSafeMapper.safeDouble(snap.get("openingStock"))
            val prevPurchased = StockSafeMapper.safeDouble(snap.get("purchasedStock"))
            val prevSalesRet = StockSafeMapper.safeDouble(snap.get("salesReturnStock"))
            val prevSold = StockSafeMapper.safeDouble(snap.get("soldStock"))
            val prevDamaged = StockSafeMapper.safeDouble(snap.get("damagedStock"))
            val prevSuppRet = StockSafeMapper.safeDouble(snap.get("supplierReturnStock"))
            val prevAdj = StockSafeMapper.safeDouble(snap.get("adjustmentDelta"))
            val prevGlobal = StockCalculator.calculateAvailableStock(
                prevOpening, prevPurchased, prevSalesRet, prevSold, prevDamaged, prevSuppRet, prevAdj
            )

            val delta = StockCalculator.roundQty(qtyChangeDelta)
            val nextAdj = StockCalculator.roundQty(prevAdj + delta)
            val nextGlobal = StockCalculator.calculateAvailableStock(
                prevOpening, prevPurchased, prevSalesRet, prevSold, prevDamaged, prevSuppRet, nextAdj
            )
            if (nextGlobal < 0.0 && !allowNegativeStock) {
                throw IllegalStateException("Stock cannot go below zero (Available: $prevGlobal).")
            }

            val balances = StockSafeMapper.safeDoubleMap(snap.get("shopBalances")).toMutableMap()
            balances[cleanOffice] = StockCalculator.roundQty((balances[cleanOffice] ?: 0.0) + delta)

            val ts = FieldValue.serverTimestamp()
            val cleanName = name.trim().take(140)
            val cleanSku = sku.trim().uppercase().take(50)
            val cleanCat = category.trim().ifBlank { "General" }.take(80)
            val cleanUnit = unit.trim().ifBlank { "Piece" }.take(30)

            tx.update(
                prodRef,
                mapOf(
                    "name" to cleanName,
                    "sku" to cleanSku,
                    "barcode" to barcode.trim().take(60),
                    "hsnCode" to hsnCode.trim().take(20),
                    "category" to cleanCat,
                    "brand" to brand.trim().take(60),
                    "purchasePrice" to StockCalculator.roundQty(purchasePrice),
                    "sellingPrice" to StockCalculator.roundQty(sellingPrice),
                    "wholesalePrice" to StockCalculator.roundQty(wholesalePrice),
                    "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                    "minStockAlert" to StockCalculator.roundQty(minStockAlert.coerceAtLeast(0.0)),
                    "supplierName" to supplierName.trim().take(120),
                    "unit" to cleanUnit,
                    "photoUri" to photoUri.trim().take(300000),
                    "allowNegativeStock" to allowNegativeStock,
                    "adjustmentDelta" to nextAdj,
                    "currentStock" to nextGlobal,
                    "shopBalances" to balances,
                    "updatedBy" to actorUid,
                    "updatedAt" to ts
                )
            )

            if (bpSnap.exists()) {
                tx.update(
                    bpRef,
                    mapOf(
                        "name" to cleanName.take(120),
                        "sku" to cleanSku.take(40),
                        "barcode" to barcode.trim().take(60),
                        "hsnCode" to hsnCode.trim().take(20),
                        "category" to cleanCat.take(60),
                        "purchasePrice" to StockCalculator.roundQty(purchasePrice),
                        "sellingPrice" to StockCalculator.roundQty(sellingPrice),
                        "wholesalePrice" to StockCalculator.roundQty(wholesalePrice),
                        "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                        "unit" to cleanUnit.take(20),
                        "currentStock" to nextGlobal,
                        "minStockThreshold" to StockCalculator.roundQty(minStockAlert.coerceAtLeast(0.0)),
                        "allowNegativeStock" to allowNegativeStock,
                        "updatedBy" to actorUid,
                        "updatedAt" to ts
                    )
                )
            }

            val txnType = when {
                delta > 0.0 -> StockTxnType.ADJUSTMENT_ADD
                delta < 0.0 -> StockTxnType.ADJUSTMENT_REDUCE
                else -> StockTxnType.EDIT_AUDIT
            }
            val editNote = buildString {
                append(remarks.trim().ifBlank { "Item updated by ${actorName.ifBlank { "Admin" }}" })
                val oldBuy = snap.getDouble("purchasePrice") ?: 0.0
                val oldSell = snap.getDouble("sellingPrice") ?: 0.0
                if (oldBuy != purchasePrice || oldSell != sellingPrice) {
                    append(" [Price: ₹$oldBuy/₹$oldSell → ₹$purchasePrice/₹$sellingPrice]")
                }
            }.take(350)

            tx.set(
                db.collection("stock_transactions").document(editKey),
                mapOf(
                    "idempotencyKey" to editKey,
                    "productId" to productId,
                    "productName" to cleanName,
                    "sku" to cleanSku,
                    "category" to cleanCat,
                    "supplierName" to supplierName.trim().take(120),
                    "officeId" to cleanOffice,
                    "transactionType" to txnType.name,
                    "previousQty" to prevGlobal,
                    "qtyAdded" to if (delta > 0.0) delta else 0.0,
                    "qtyRemoved" to if (delta < 0.0) -delta else 0.0,
                    "newQty" to nextGlobal,
                    "unitPrice" to StockCalculator.roundQty(purchasePrice),
                    "referenceNo" to "EDIT:$cleanSku",
                    "referenceDocId" to productId,
                    "dateKey" to dateKey,
                    "performedByUid" to actorUid,
                    "performedByName" to actorName.ifBlank { "Admin" },
                    "remarks" to editNote,
                    "createdAt" to ts
                )
            )

            // Admin alert for stock edit
            tx.set(
                db.collection("stock_alerts").document("edit_${productId}_${System.currentTimeMillis()}".take(128)),
                mapOf(
                    "productId" to productId,
                    "productName" to cleanName,
                    "sku" to cleanSku,
                    "officeId" to cleanOffice,
                    "alertType" to "STOCK_EDITED",
                    "severity" to "INFO",
                    "currentStock" to nextGlobal,
                    "minStockAlert" to StockCalculator.roundQty(minStockAlert),
                    "message" to "Edited $cleanName: $editNote",
                    "status" to "ACTIVE",
                    "triggeredByUid" to actorUid,
                    "triggeredByName" to actorName.ifBlank { "Admin" },
                    "acknowledgedBy" to "",
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            )

            val eval = StockCalculator.evaluateAlert(cleanName, cleanUnit, nextGlobal, minStockAlert)
            if (eval.alertType != null) {
                tx.set(
                    db.collection("stock_alerts").document("stock_${productId}_${eval.alertType}".take(128)),
                    mapOf(
                        "productId" to productId,
                        "productName" to cleanName,
                        "sku" to cleanSku,
                        "officeId" to cleanOffice,
                        "alertType" to eval.alertType,
                        "severity" to eval.severity,
                        "currentStock" to nextGlobal,
                        "minStockAlert" to StockCalculator.roundQty(minStockAlert),
                        "message" to eval.message,
                        "status" to "ACTIVE",
                        "triggeredByUid" to actorUid,
                        "triggeredByName" to actorName.ifBlank { "Admin" },
                        "acknowledgedBy" to "",
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                )
            }
        }.await()

        upsertCategoryIfNew(category.trim(), actorUid)
        if (supplierName.isNotBlank()) upsertSupplierIfNew(supplierName.trim(), actorUid)
    }

    /**
     * Atomic transaction for Purchase Stock, Damaged Stock, Sales Return,
     * Supplier Return, Stock Adjustment (+ / -), or Invoice Cancel Reversal.
     */
    suspend fun recordStockTransaction(
        productId: String,
        officeId: String,
        txnType: StockTxnType,
        quantity: Double,
        unitPriceOverride: Double? = null,
        referenceNo: String,
        referenceDocId: String = "",
        dateKey: String = StockCalculator.todayDateKey(),
        supplierNameOverride: String = "",
        remarks: String,
        actorUid: String,
        actorName: String,
        idempotencyKeyOverride: String = "",
        reversalSign: Int = 1
    ): Result<Double> = runCatching {
        val absQty = StockCalculator.roundQty(kotlin.math.abs(quantity))
        require(absQty > 0.0) { "Quantity must be greater than zero." }
        val cleanOffice = officeId.trim().ifBlank { "office_1" }
        val txnId = idempotencyKeyOverride.trim().ifBlank {
            StockCalculator.buildIdempotencyKey(
                prefix = "man",
                referenceId = referenceDocId.ifBlank { referenceNo.ifBlank { UUID.randomUUID().toString().take(8) } },
                txnType = txnType,
                productId = productId,
                officeId = cleanOffice
            )
        }.take(128)

        val prodRef = db.collection("products").document(productId)
        val bpRef = db.collection("business_products").document(productId)
        val txnRef = db.collection("stock_transactions").document(txnId)

        db.runTransaction { tx ->
            val existingTxn = tx.get(txnRef)
            if (existingTxn.exists()) {
                return@runTransaction existingTxn.getDouble("newQty") ?: 0.0
            }

            val snap = tx.get(prodRef)
            require(snap.exists()) { "Product not found in Stock Management." }
            val bpSnap = tx.get(bpRef)

            var opening = StockSafeMapper.safeDouble(snap.get("openingStock"))
            var purchased = StockSafeMapper.safeDouble(snap.get("purchasedStock"))
            var salesRet = StockSafeMapper.safeDouble(snap.get("salesReturnStock"))
            var sold = StockSafeMapper.safeDouble(snap.get("soldStock"))
            var damaged = StockSafeMapper.safeDouble(snap.get("damagedStock"))
            var suppRet = StockSafeMapper.safeDouble(snap.get("supplierReturnStock"))
            var adj = StockSafeMapper.safeDouble(snap.get("adjustmentDelta"))
            val allowNeg = StockSafeMapper.safeBoolean(snap.get("allowNegativeStock"), false)
            val minAlert = StockSafeMapper.safeDouble(snap.get("minStockAlert"))
            val name = StockSafeMapper.safeString(snap.get("name"))
            val sku = StockSafeMapper.safeString(snap.get("sku"))
            val category = StockSafeMapper.safeString(snap.get("category"))
            val unit = StockSafeMapper.safeString(snap.get("unit"), "Piece").ifBlank { "Piece" }
            val supplier = supplierNameOverride.ifBlank { StockSafeMapper.safeString(snap.get("supplierName")) }

            val prevGlobal = StockCalculator.calculateAvailableStock(
                opening, purchased, salesRet, sold, damaged, suppRet, adj
            )

            val delta = when (txnType) {
                StockTxnType.OPENING -> { opening += absQty; absQty }
                StockTxnType.PURCHASE -> { purchased += absQty; absQty }
                StockTxnType.SALES_RETURN -> { salesRet += absQty; absQty }
                StockTxnType.SALE -> { sold += absQty; -absQty }
                StockTxnType.DAMAGED -> { damaged += absQty; -absQty }
                StockTxnType.SUPPLIER_RETURN -> { suppRet += absQty; -absQty }
                StockTxnType.ADJUSTMENT_ADD -> { adj += absQty; absQty }
                StockTxnType.ADJUSTMENT_REDUCE -> { adj -= absQty; -absQty }
                StockTxnType.INVOICE_CANCEL_REVERSAL -> {
                    val d = reversalSign * absQty
                    adj += d
                    d
                }
                StockTxnType.EDIT_AUDIT -> 0.0
            }

            val nextGlobal = StockCalculator.calculateAvailableStock(
                opening, purchased, salesRet, sold, damaged, suppRet, adj
            )
            if (nextGlobal < 0.0 && !allowNeg) {
                throw IllegalStateException("Insufficient stock for $name (Available: ${StockCalculator.formatQty(prevGlobal)} $unit).")
            }

            val balances = StockSafeMapper.safeDoubleMap(snap.get("shopBalances")).toMutableMap()
            balances[cleanOffice] = StockCalculator.roundQty((balances[cleanOffice] ?: 0.0) + delta)

            val ts = FieldValue.serverTimestamp()
            tx.update(
                prodRef,
                mapOf(
                    "openingStock" to StockCalculator.roundQty(opening),
                    "purchasedStock" to StockCalculator.roundQty(purchased),
                    "salesReturnStock" to StockCalculator.roundQty(salesRet),
                    "soldStock" to StockCalculator.roundQty(sold),
                    "damagedStock" to StockCalculator.roundQty(damaged),
                    "supplierReturnStock" to StockCalculator.roundQty(suppRet),
                    "adjustmentDelta" to StockCalculator.roundQty(adj),
                    "currentStock" to nextGlobal,
                    "shopBalances" to balances,
                    "updatedBy" to actorUid,
                    "updatedAt" to ts
                )
            )

            if (bpSnap.exists()) {
                tx.update(
                    bpRef,
                    mapOf(
                        "currentStock" to nextGlobal,
                        "updatedBy" to actorUid,
                        "updatedAt" to ts
                    )
                )
            }

            val price = unitPriceOverride ?: if (txnType == StockTxnType.PURCHASE || txnType == StockTxnType.SUPPLIER_RETURN) {
                snap.getDouble("purchasePrice") ?: 0.0
            } else {
                snap.getDouble("sellingPrice") ?: 0.0
            }

            tx.set(
                txnRef,
                mapOf(
                    "idempotencyKey" to txnId,
                    "productId" to productId,
                    "productName" to name,
                    "sku" to sku,
                    "category" to category,
                    "supplierName" to supplier,
                    "officeId" to cleanOffice,
                    "transactionType" to txnType.name,
                    "previousQty" to prevGlobal,
                    "qtyAdded" to if (delta > 0.0) StockCalculator.roundQty(delta) else 0.0,
                    "qtyRemoved" to if (delta < 0.0) StockCalculator.roundQty(-delta) else 0.0,
                    "newQty" to nextGlobal,
                    "unitPrice" to StockCalculator.roundQty(price),
                    "referenceNo" to referenceNo.trim().take(60),
                    "referenceDocId" to referenceDocId.trim().take(128),
                    "dateKey" to dateKey.trim().ifBlank { StockCalculator.todayDateKey() },
                    "performedByUid" to actorUid,
                    "performedByName" to actorName.ifBlank { "Staff" },
                    "remarks" to remarks.trim().take(300),
                    "createdAt" to ts
                )
            )

            if (delta != 0.0) {
                tx.set(
                    db.collection("stock_movements").document(txnId),
                    mapOf(
                        "productId" to productId,
                        "productName" to name.take(120),
                        "movementType" to txnType.name.let {
                            if (it == "ADJUSTMENT_ADD" || it == "ADJUSTMENT_REDUCE") "ADJUSTMENT" else it
                        },
                        "qtyDelta" to StockCalculator.roundQty(delta),
                        "referenceNo" to referenceNo.trim().take(60),
                        "officeId" to cleanOffice,
                        "notes" to remarks.trim().take(240),
                        "createdBy" to actorUid,
                        "createdAt" to ts
                    )
                )
            }

            val eval = StockCalculator.evaluateAlert(name, unit, nextGlobal, minAlert)
            if (eval.alertType != null) {
                tx.set(
                    db.collection("stock_alerts").document("stock_${productId}_${eval.alertType}".take(128)),
                    mapOf(
                        "productId" to productId,
                        "productName" to name,
                        "sku" to sku,
                        "officeId" to cleanOffice,
                        "alertType" to eval.alertType,
                        "severity" to eval.severity,
                        "currentStock" to nextGlobal,
                        "minStockAlert" to minAlert,
                        "message" to eval.message,
                        "status" to "ACTIVE",
                        "triggeredByUid" to actorUid,
                        "triggeredByName" to actorName.ifBlank { "Staff" },
                        "acknowledgedBy" to "",
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                )
            }
            nextGlobal
        }.await()
    }

    suspend fun saveDailyReportSnapshots(
        rows: List<StockDailyReportRow>,
        actorUid: String
    ): Result<Int> = runCatching {
        if (rows.isEmpty()) return@runCatching 0
        val batch = db.batch()
        val ts = FieldValue.serverTimestamp()
        rows.take(400).forEach { r ->
            val reportId = StockCalculator.sanitizeIdSegment("${r.dateKey}_${r.officeId}_${r.productId}").take(128)
            batch.set(
                db.collection("stock_daily_reports").document(reportId),
                mapOf(
                    "dateKey" to r.dateKey,
                    "officeId" to r.officeId,
                    "productId" to r.productId,
                    "productName" to r.productName,
                    "sku" to r.sku,
                    "category" to r.category,
                    "supplierName" to r.supplierName,
                    "unit" to r.unit,
                    "openingStock" to r.openingStock,
                    "purchasedQty" to r.purchasedQty,
                    "soldQty" to r.soldQty,
                    "salesReturnQty" to r.salesReturnQty,
                    "supplierReturnQty" to r.supplierReturnQty,
                    "damagedQty" to r.damagedQty,
                    "adjustmentNetQty" to r.adjustmentNetQty,
                    "closingStock" to r.closingStock,
                    "purchasePrice" to r.purchasePrice,
                    "sellingPrice" to r.sellingPrice,
                    "totalPurchaseValue" to r.totalPurchaseValue,
                    "totalSellingValue" to r.totalSellingValue,
                    "minStockAlert" to r.minStockAlert,
                    "isLowStock" to r.isLowStock,
                    "isOutOfStock" to r.isOutOfStock,
                    "updatedBy" to actorUid,
                    "updatedAt" to ts
                )
            )
        }
        batch.commit().await()
        rows.size
    }

    suspend fun updateAlertStatus(
        alertId: String,
        newStatus: String,
        adminUid: String
    ): Result<Unit> = runCatching {
        db.collection("stock_alerts").document(alertId).update(
            mapOf(
                "status" to newStatus,
                "acknowledgedBy" to adminUid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun addCategory(name: String, description: String, adminUid: String): Result<Unit> = runCatching {
        val clean = name.trim()
        require(clean.isNotBlank()) { "Category name required." }
        val id = "cat_${StockCalculator.sanitizeIdSegment(clean).lowercase()}"
        val ts = FieldValue.serverTimestamp()
        db.collection("stock_categories").document(id).set(
            mapOf(
                "name" to clean.take(80),
                "description" to description.trim().take(200),
                "active" to true,
                "updatedBy" to adminUid,
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            SetOptions.merge()
        ).await()
    }

    suspend fun addSupplier(
        name: String,
        contactPerson: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        adminUid: String
    ): Result<Unit> = runCatching {
        val clean = name.trim()
        require(clean.isNotBlank()) { "Supplier name required." }
        val id = "sup_${StockCalculator.sanitizeIdSegment(clean).lowercase()}"
        val ts = FieldValue.serverTimestamp()
        db.collection("suppliers").document(id).set(
            mapOf(
                "name" to clean.take(120),
                "contactPerson" to contactPerson.trim().take(80),
                "phone" to phone.trim().take(24),
                "email" to email.trim().take(120),
                "address" to address.trim().take(240),
                "gstin" to gstin.trim().uppercase().take(20),
                "active" to true,
                "updatedBy" to adminUid,
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            SetOptions.merge()
        ).await()
    }

    private suspend fun upsertCategoryIfNew(name: String, actorUid: String) {
        if (name.isBlank()) return
        runCatching {
            val id = "cat_${StockCalculator.sanitizeIdSegment(name).lowercase()}"
            val ref = db.collection("stock_categories").document(id)
            if (!ref.get().await().exists()) {
                val ts = FieldValue.serverTimestamp()
                ref.set(
                    mapOf(
                        "name" to name.take(80),
                        "description" to "",
                        "active" to true,
                        "updatedBy" to actorUid,
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                ).await()
            }
        }
    }

    private suspend fun upsertSupplierIfNew(name: String, actorUid: String) {
        if (name.isBlank()) return
        runCatching {
            val id = "sup_${StockCalculator.sanitizeIdSegment(name).lowercase()}"
            val ref = db.collection("suppliers").document(id)
            if (!ref.get().await().exists()) {
                val ts = FieldValue.serverTimestamp()
                ref.set(
                    mapOf(
                        "name" to name.take(120),
                        "contactPerson" to "",
                        "phone" to "",
                        "email" to "",
                        "address" to "",
                        "gstin" to "",
                        "active" to true,
                        "updatedBy" to actorUid,
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                ).await()
            }
        }
    }
}
