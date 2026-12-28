package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class EmployeeMaterialAction(val label: String) {
    ISSUE_TO_EMPLOYEE("Issue to Employee"),
    RETURN_TO_STORE("Return Unused to Store"),
    MARK_CONSUMED("Mark Consumed at Site")
}

data class EmployeeMaterialHolding(
    val staffUid: String,
    val staffEmpId: String,
    val staffName: String,
    val productId: String,
    val productName: String,
    val barcode: String,
    val sku: String,
    val unit: String,
    val heldQty: Double,
    val lastNotes: String,
    val lastUpdatedSeconds: Long
)

class BarcodeBillingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUid(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in.")

    private fun round2(value: Double): Double = round(value * 100.0) / 100.0

    private fun <T> Flow<T>.guardErrors(uid: String, op: OperationType, path: String): Flow<T> =
        catch { err ->
            val fsErr = generateSequence(err) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && err is CancellationException) throw err
            if (auth.currentUser?.uid == uid) {
                (fsErr ?: err as? Exception)?.let { handleFirestoreError(it, op, path) }
            }
            throw err
        }

    fun observeBusinessProducts(): Flow<List<BusinessProduct>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("business_products").snapshots().map { snap ->
                snap.toObjects(BusinessProduct::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.name.lowercase(Locale.US) }
            }.guardErrors(uid, OperationType.LIST, "business_products")
        )
    }

    fun observeStockMovements(): Flow<List<StockMovement>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("stock_movements").snapshots().map { snap ->
                snap.toObjects(StockMovement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "stock_movements")
        )
    }

    fun observeGstDocuments(role: UserRole): Flow<List<GstDocument>> = flow {
        val uid = requireUid()
        when (role) {
            UserRole.ADMIN, UserRole.ACCOUNTS -> emitAll(
                db.collection("gst_documents").snapshots().map { snap ->
                    snap.toObjects(GstDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }.guardErrors(uid, OperationType.LIST, "gst_documents")
            )
            UserRole.STAFF -> {
                val ownFlow = db.collection("gst_documents")
                    .whereEqualTo("createdBy", uid)
                    .snapshots()
                    .map { it.toObjects(GstDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                val broadbandFlow = db.collection("gst_documents")
                    .whereEqualTo("sourceCategory", "BROADBAND_SERVICE")
                    .snapshots()
                    .map { it.toObjects(GstDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                emitAll(
                    combine(ownFlow, broadbandFlow) { own, bb ->
                        (own + bb).distinctBy { it.id }.sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }.guardErrors(uid, OperationType.LIST, "gst_documents")
                )
            }
            UserRole.CUSTOMER -> emitAll(
                db.collection("gst_documents")
                    .whereEqualTo("partyUid", uid)
                    .whereEqualTo("status", "FINALIZED")
                    .snapshots().map { snap ->
                        snap.toObjects(GstDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }.guardErrors(uid, OperationType.LIST, "gst_documents")
            )
        }
    }

    suspend fun saveBusinessProduct(
        productId: String?,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        unit: String,
        currentStock: Double,
        minStockThreshold: Double,
        officeId: String,
        allowNegativeStock: Boolean
    ): Result<String> {
        return try {
            val uid = requireUid()
            val cleanName = name.trim().take(120)
            val cleanSku = sku.trim().uppercase(Locale.US).take(40)
            require(cleanName.length >= 2) { "Item name must be at least 2 characters." }
            require(cleanSku.length >= 2) { "SKU must be at least 2 characters." }
            require(purchasePrice >= 0.0 && sellingPrice >= 0.0 && wholesalePrice >= 0.0) {
                "Prices cannot be negative."
            }
            require(currentStock >= 0.0 || allowNegativeStock) {
                "Stock cannot be negative."
            }

            val resolvedBarcode = barcode.trim().ifBlank {
                BarcodeToolkit.generateBarcodeForItem(cleanSku)
            }.take(40)

            val col = db.collection("business_products")
            val isNew = productId.isNullOrBlank()
            val ref = if (isNew) col.document() else col.document(productId)

            val data = mutableMapOf<String, Any>(
                "name" to cleanName,
                "sku" to cleanSku,
                "barcode" to resolvedBarcode,
                "hsnCode" to hsnCode.trim().ifBlank { "8517" }.take(20),
                "category" to category.trim().ifBlank { "NETWORKING" }.take(40),
                "purchasePrice" to round2(purchasePrice),
                "sellingPrice" to round2(sellingPrice),
                "wholesalePrice" to round2(wholesalePrice.takeIf { it > 0 } ?: sellingPrice),
                "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                "unit" to unit.trim().ifBlank { "Nos" }.take(20),
                "currentStock" to round2(currentStock),
                "minStockThreshold" to round2(minStockThreshold.coerceAtLeast(0.0)),
                "officeId" to officeId.trim().ifBlank { "office_1" }.take(40),
                "allowNegativeStock" to allowNegativeStock,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (isNew) {
                data["createdAt"] = FieldValue.serverTimestamp()
                ref.set(data).await()
                if (currentStock > 0.0) {
                    val moveRef = db.collection("stock_movements").document()
                    moveRef.set(
                        mapOf(
                            "productId" to ref.id,
                            "productName" to cleanName,
                            "movementType" to "OPENING",
                            "qtyDelta" to round2(currentStock),
                            "referenceNo" to "BC:$resolvedBarcode",
                            "officeId" to officeId.trim().ifBlank { "office_1" },
                            "notes" to "[BC:$resolvedBarcode] Opening stock created",
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } else {
                ref.update(data).await()
            }
            Result.success(resolvedBarcode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "business_products")
            Result.failure(e)
        }
    }

    suspend fun deleteBusinessProduct(productId: String): Result<Unit> {
        return try {
            requireUid()
            require(productId.isNotBlank()) { "Invalid product ID." }
            db.collection("business_products").document(productId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "business_products/$productId")
            Result.failure(e)
        }
    }

    suspend fun recordEmployeeMaterialAction(
        product: BusinessProduct,
        action: EmployeeMaterialAction,
        qty: Double,
        staffUid: String,
        staffEmpId: String,
        staffName: String,
        siteNotes: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(product.id.isNotBlank()) { "Product must exist in catalog." }
            require(qty > 0.0) { "Quantity must be greater than zero." }
            require(staffUid.isNotBlank()) { "Select an employee." }

            val cleanQty = round2(qty)
            val prodRef = db.collection("business_products").document(product.id)
            val moveRef = db.collection("stock_movements").document()
            val empTag = staffEmpId.ifBlank { staffUid.take(8) }
            val bcCode = product.barcode.ifBlank { product.sku }

            val movementType: String
            val qtyDelta: Double
            val refPrefix: String
            val stockDelta: Double
            when (action) {
                EmployeeMaterialAction.ISSUE_TO_EMPLOYEE -> {
                    movementType = "ADJUSTMENT"
                    qtyDelta = -cleanQty
                    refPrefix = "EMP_ISSUE"
                    stockDelta = -cleanQty
                }
                EmployeeMaterialAction.RETURN_TO_STORE -> {
                    movementType = "RETURN"
                    qtyDelta = cleanQty
                    refPrefix = "EMP_RETURN"
                    stockDelta = cleanQty
                }
                EmployeeMaterialAction.MARK_CONSUMED -> {
                    movementType = "SALE"
                    qtyDelta = -cleanQty
                    refPrefix = "EMP_USE"
                    stockDelta = 0.0
                }
            }

            db.runTransaction { tx ->
                val prodSnap = tx.get(prodRef)
                val existingStock = prodSnap.getDouble("currentStock") ?: product.currentStock
                val allowNeg = prodSnap.getBoolean("allowNegativeStock") ?: product.allowNegativeStock
                val nextStock = round2(existingStock + stockDelta)
                if (stockDelta != 0.0) {
                    if (nextStock < 0.0 && !allowNeg) {
                        throw IllegalStateException("Insufficient stock for ${product.name} (Available: $existingStock ${product.unit}).")
                    }
                    // Staff update rule only permits ['currentStock', 'updatedBy', 'updatedAt']
                    tx.update(
                        prodRef,
                        mapOf(
                            "currentStock" to nextStock,
                            "updatedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                val noteText = buildString {
                    append("[BC:$bcCode] ")
                    append(
                        when (action) {
                            EmployeeMaterialAction.ISSUE_TO_EMPLOYEE -> "Issued to $staffName ($empTag)"
                            EmployeeMaterialAction.RETURN_TO_STORE -> "Returned by $staffName ($empTag)"
                            EmployeeMaterialAction.MARK_CONSUMED -> "Used on site by $staffName ($empTag)"
                        }
                    )
                    if (siteNotes.isNotBlank()) append(" • ${siteNotes.trim().take(120)}")
                }
                tx.set(
                    moveRef,
                    mapOf(
                        "productId" to product.id,
                        "productName" to product.name,
                        "movementType" to movementType,
                        "qtyDelta" to qtyDelta,
                        "referenceNo" to "$refPrefix:$empTag|$staffUid|$staffName",
                        "officeId" to product.officeId.ifBlank { "office_1" },
                        "notes" to noteText,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "stock_movements")
            Result.failure(e)
        }
    }

    suspend fun saveOrFinalizeGstDocument(
        docId: String?,
        docType: GstDocumentType,
        partyUid: String,
        partyName: String,
        partyPhone: String,
        partyGstin: String,
        partyAddress: String,
        placeOfSupply: String,
        isInterState: Boolean,
        items: List<GstLineItem>,
        paidAmount: Double,
        paymentMode: String,
        finalize: Boolean,
        deductStoreStock: Boolean,
        usedFromStaffUid: String = "",
        usedFromStaffEmpId: String = "",
        usedFromStaffName: String = "",
        linkedTicketId: String = "",
        notes: String = "",
        companyPrefix: String = "HEN",
        creatorName: String = "",
        officeId: String = "office_1",
        discountAmount: Double = 0.0
    ): Result<GstDocument> {
        return try {
            val uid = requireUid()
            require(items.isNotEmpty()) { "Add at least one barcode item to the bill." }
            val cleanPartyName = partyName.trim().ifBlank { "Walk-in Customer" }.take(100)
            require(cleanPartyName.length >= 2) { "Customer name must be at least 2 characters." }

            val taxableTotal = round2(items.sumOf { it.taxableAmount })
            val cgstTotal = round2(items.sumOf { it.cgst })
            val sgstTotal = round2(items.sumOf { it.sgst })
            val igstTotal = round2(items.sumOf { it.igst })
            val subTotalBeforeDiscount = round2(taxableTotal + cgstTotal + sgstTotal + igstTotal)
            val cleanDiscount = round2(discountAmount.coerceIn(0.0, subTotalBeforeDiscount))
            val rawGrand = round2((subTotalBeforeDiscount - cleanDiscount).coerceAtLeast(0.0))
            val roundOff = GstBillingCalculator.computeRoundOff(rawGrand)
            val grandTotal = round2((rawGrand + roundOff).coerceAtLeast(0.0))
            val cleanPaid = round2(paidAmount.coerceIn(0.0, grandTotal))
            val balanceDue = round2((grandTotal - cleanPaid).coerceAtLeast(0.0))
            val itemsJson = GstBillingCalculator.encodeItems(items)
            require(itemsJson.length <= 20000) { "Too many items for one invoice." }

            val fy = GstBillingCalculator.currentFinancialYearCode()
            val counterRef = db.collection("app_settings").document("gst_counter")
            val docsCol = db.collection("gst_documents")
            val isNew = docId.isNullOrBlank()
            val docRef = if (isNew) docsCol.document() else docsCol.document(docId)
            val finalStatus = if (finalize) "FINALIZED" else "DRAFT"

            val savedDoc = db.runTransaction { tx ->
                // 1. Read counter & existing doc & products first
                val counterSnap = tx.get(counterRef)
                val existingDocSnap = if (!isNew) tx.get(docRef) else null
                val cleanOffice = officeId.trim().ifBlank { "office_1" }
                val stockAction = StockCalculator.resolveGstDocumentAction(docType)
                val distinctIds = if (finalize && deductStoreStock && stockAction.deltaSign != 0) {
                    items.filter { it.productId.isNotBlank() && it.qty > 0.0 }
                        .map { it.productId }
                        .distinct()
                } else emptyList()

                val productSnaps = distinctIds.associateWith {
                    tx.get(db.collection("business_products").document(it))
                }
                val masterProductSnaps = distinctIds.associateWith {
                    tx.get(db.collection("products").document(it))
                }
                val existingStockTxnSnaps = distinctIds.associateWith { prodId ->
                    val idem = StockCalculator.buildIdempotencyKey("gst", docRef.id, stockAction.txnType, prodId, cleanOffice)
                    tx.get(db.collection("stock_transactions").document(idem))
                }

                val seqNum = if (counterSnap.exists()) {
                    (counterSnap.getLong("nextNumber") ?: 0L) + 1L
                } else {
                    1L
                }

                val existingDocNumber = existingDocSnap?.getString("docNumber")?.takeIf { it.isNotBlank() }
                val resolvedDocNumber = if (existingDocNumber != null && !finalize) {
                    existingDocNumber
                } else {
                    val prefix = companyPrefix.trim().uppercase(Locale.US).ifBlank { "HEN" }.take(6)
                    "$prefix-${docType.shortCode}-$fy-${String.format(Locale.US, "%04d", seqNum)}"
                }.take(40)

                if (existingDocNumber == null || finalize) {
                    tx.set(
                        counterRef,
                        mapOf(
                            "nextNumber" to seqNum,
                            "updatedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (finalize && stockAction.deltaSign != 0) {
                    val todayKey = StockCalculator.todayDateKey()
                    val groupedQty = items.filter { it.productId.isNotBlank() && it.qty > 0.0 }
                        .groupBy { it.productId }
                    groupedQty.forEach { (prodId, prodItems) ->
                        val totalQty = StockCalculator.roundQty(prodItems.sumOf { it.qty })
                        val firstItem = prodItems.first()
                        val bcCode = firstItem.barcode.ifBlank { firstItem.sku }
                        val signedDelta = StockCalculator.roundQty(totalQty * stockAction.deltaSign)
                        val idemId = StockCalculator.buildIdempotencyKey("gst", docRef.id, stockAction.txnType, prodId, cleanOffice)

                        if (deductStoreStock) {
                            if (existingStockTxnSnaps[prodId]?.exists() == true) {
                                return@forEach // Prevent duplicate stock deduction/addition
                            }
                            val prodSnap = productSnaps[prodId]
                            var prevLegacyStock = 0.0
                            if (prodSnap != null && prodSnap.exists()) {
                                val currentStock = prodSnap.getDouble("currentStock") ?: 0.0
                                prevLegacyStock = currentStock
                                val allowNeg = prodSnap.getBoolean("allowNegativeStock") ?: false
                                val nextStock = StockCalculator.roundQty(currentStock + signedDelta)
                                if (nextStock < 0.0 && !allowNeg) {
                                    throw IllegalStateException("Insufficient stock for ${firstItem.name} (Available: $currentStock).")
                                }
                                tx.update(
                                    db.collection("business_products").document(prodId),
                                    mapOf(
                                        "currentStock" to nextStock,
                                        "updatedBy" to uid,
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                            }

                            val masterSnap = masterProductSnaps[prodId]
                            var prevStock = prevLegacyStock
                            var nextStock = StockCalculator.roundQty(prevLegacyStock + signedDelta)
                            var prodCategory = ""
                            var prodSupplier = ""
                            var prodUnit = firstItem.unit.ifBlank { "Piece" }
                            var minAlert = 0.0

                            if (masterSnap != null && masterSnap.exists()) {
                                val opening = masterSnap.getDouble("openingStock") ?: 0.0
                                var purchased = masterSnap.getDouble("purchasedStock") ?: 0.0
                                var salesRet = masterSnap.getDouble("salesReturnStock") ?: 0.0
                                var sold = masterSnap.getDouble("soldStock") ?: 0.0
                                var damaged = masterSnap.getDouble("damagedStock") ?: 0.0
                                var suppRet = masterSnap.getDouble("supplierReturnStock") ?: 0.0
                                val adj = masterSnap.getDouble("adjustmentDelta") ?: 0.0
                                val allowNeg = masterSnap.getBoolean("allowNegativeStock") ?: false
                                prodCategory = masterSnap.getString("category").orEmpty()
                                prodSupplier = masterSnap.getString("supplierName").orEmpty()
                                prodUnit = masterSnap.getString("unit").orEmpty().ifBlank { prodUnit }
                                minAlert = masterSnap.getDouble("minStockAlert") ?: 0.0

                                prevStock = StockCalculator.calculateAvailableStock(
                                    opening, purchased, salesRet, sold, damaged, suppRet, adj
                                )
                                when (stockAction.txnType) {
                                    StockTxnType.PURCHASE -> purchased += totalQty
                                    StockTxnType.SALES_RETURN -> salesRet += totalQty
                                    StockTxnType.SUPPLIER_RETURN -> suppRet += totalQty
                                    else -> sold += totalQty
                                }
                                nextStock = StockCalculator.calculateAvailableStock(
                                    opening, purchased, salesRet, sold, damaged, suppRet, adj
                                )
                                if (nextStock < 0.0 && !allowNeg) {
                                    throw IllegalStateException("Insufficient stock for ${firstItem.name} (Available: ${StockCalculator.formatQty(prevStock)} $prodUnit).")
                                }
                                @Suppress("UNCHECKED_CAST")
                                val shopBalances = ((masterSnap.get("shopBalances") as? Map<String, Number>) ?: emptyMap())
                                    .mapValues { it.value.toDouble() }
                                    .toMutableMap()
                                shopBalances[cleanOffice] = StockCalculator.roundQty((shopBalances[cleanOffice] ?: 0.0) + signedDelta)

                                tx.update(
                                    db.collection("products").document(prodId),
                                    mapOf(
                                        "purchasedStock" to StockCalculator.roundQty(purchased),
                                        "salesReturnStock" to StockCalculator.roundQty(salesRet),
                                        "soldStock" to StockCalculator.roundQty(sold),
                                        "supplierReturnStock" to StockCalculator.roundQty(suppRet),
                                        "currentStock" to nextStock,
                                        "shopBalances" to shopBalances,
                                        "updatedBy" to uid,
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                            }

                            tx.set(
                                db.collection("stock_transactions").document(idemId),
                                mapOf(
                                    "idempotencyKey" to idemId,
                                    "productId" to prodId,
                                    "productName" to firstItem.name.take(140),
                                    "sku" to firstItem.sku.take(50),
                                    "category" to prodCategory,
                                    "supplierName" to prodSupplier,
                                    "officeId" to cleanOffice,
                                    "transactionType" to stockAction.txnType.name,
                                    "previousQty" to prevStock,
                                    "qtyAdded" to if (signedDelta > 0.0) totalQty else 0.0,
                                    "qtyRemoved" to if (signedDelta < 0.0) totalQty else 0.0,
                                    "newQty" to nextStock,
                                    "unitPrice" to firstItem.rate,
                                    "referenceNo" to resolvedDocNumber,
                                    "referenceDocId" to docRef.id,
                                    "dateKey" to todayKey,
                                    "performedByUid" to uid,
                                    "performedByName" to creatorName.ifBlank { "Staff" },
                                    "remarks" to "[BC:$bcCode] ${docType.label} $resolvedDocNumber ($cleanPartyName)",
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )

                            val eval = StockCalculator.evaluateAlert(firstItem.name, prodUnit, nextStock, minAlert)
                            if (eval.alertType != null && masterSnap?.exists() == true) {
                                tx.set(
                                    db.collection("stock_alerts").document("stock_${prodId}_${eval.alertType}".take(128)),
                                    mapOf(
                                        "productId" to prodId,
                                        "productName" to firstItem.name.take(140),
                                        "sku" to firstItem.sku.take(50),
                                        "officeId" to cleanOffice,
                                        "alertType" to eval.alertType,
                                        "severity" to eval.severity,
                                        "currentStock" to nextStock,
                                        "minStockAlert" to minAlert,
                                        "message" to eval.message,
                                        "status" to "ACTIVE",
                                        "triggeredByUid" to uid,
                                        "triggeredByName" to creatorName.ifBlank { "Staff" },
                                        "acknowledgedBy" to "",
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                            }

                            tx.set(
                                db.collection("stock_movements").document(idemId),
                                mapOf(
                                    "productId" to prodId,
                                    "productName" to firstItem.name,
                                    "movementType" to stockAction.txnType.name,
                                    "qtyDelta" to signedDelta,
                                    "referenceNo" to "BILL:$resolvedDocNumber",
                                    "officeId" to cleanOffice,
                                    "notes" to "[BC:$bcCode] ${docType.label} $resolvedDocNumber ($cleanPartyName)",
                                    "createdBy" to uid,
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else if (usedFromStaffUid.isNotBlank()) {
                            val empTag = usedFromStaffEmpId.ifBlank { usedFromStaffUid.take(8) }
                            tx.set(
                                db.collection("stock_movements").document(idemId),
                                mapOf(
                                    "productId" to prodId,
                                    "productName" to firstItem.name,
                                    "movementType" to "SALE",
                                    "qtyDelta" to -totalQty,
                                    "referenceNo" to "EMP_USE:$empTag|$usedFromStaffUid|$usedFromStaffName",
                                    "officeId" to cleanOffice,
                                    "notes" to "[BC:$bcCode] Billed from $usedFromStaffName kit on $resolvedDocNumber",
                                    "createdBy" to uid,
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                }

                val payload = mutableMapOf<String, Any>(
                    "docNumber" to resolvedDocNumber,
                    "financialYear" to fy,
                    "docType" to docType.name,
                    "partyId" to "",
                    "partyUid" to partyUid.trim().take(128),
                    "partyName" to cleanPartyName,
                    "partyPhone" to partyPhone.trim().take(30),
                    "partyGstin" to partyGstin.trim().uppercase(Locale.US).take(20),
                    "partyAddress" to partyAddress.trim().take(200),
                    "placeOfSupply" to placeOfSupply.trim().ifBlank { "Telangana" }.take(60),
                    "isInterState" to isInterState,
                    "itemsJson" to itemsJson,
                    "taxableTotal" to taxableTotal,
                    "cgstTotal" to cgstTotal,
                    "sgstTotal" to sgstTotal,
                    "igstTotal" to igstTotal,
                    "discountAmount" to cleanDiscount,
                    "transportCharges" to 0.0,
                    "roundOff" to roundOff,
                    "grandTotal" to grandTotal,
                    "paidAmount" to cleanPaid,
                    "balanceDue" to balanceDue,
                    "paymentMode" to paymentMode.trim().ifBlank { "UPI" }.take(30),
                    "status" to finalStatus,
                    "sourceCategory" to when (docType) {
                        GstDocumentType.PURCHASE_INVOICE -> "PURCHASE"
                        GstDocumentType.BROADBAND_MONTHLY -> "BROADBAND_SERVICE"
                        else -> "BUSINESS_SALES"
                    },
                    "linkedTicketId" to linkedTicketId.trim().take(128),
                    "convertedFromId" to "",
                    "notes" to notes.trim().take(400),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (isNew) {
                    payload["createdBy"] = uid
                    payload["createdByName"] = creatorName.trim().take(100)
                    payload["createdAt"] = FieldValue.serverTimestamp()
                    tx.set(docRef, payload)
                } else {
                    tx.update(docRef, payload)
                }

                GstDocument(
                    id = docRef.id,
                    docNumber = resolvedDocNumber,
                    financialYear = fy,
                    docType = docType.name,
                    partyUid = partyUid.trim(),
                    partyName = cleanPartyName,
                    partyPhone = partyPhone.trim(),
                    partyGstin = partyGstin.trim().uppercase(Locale.US),
                    partyAddress = partyAddress.trim(),
                    placeOfSupply = placeOfSupply.trim().ifBlank { "Telangana" },
                    isInterState = isInterState,
                    itemsJson = itemsJson,
                    taxableTotal = taxableTotal,
                    cgstTotal = cgstTotal,
                    sgstTotal = sgstTotal,
                    igstTotal = igstTotal,
                    discountAmount = cleanDiscount,
                    roundOff = roundOff,
                    grandTotal = grandTotal,
                    paidAmount = cleanPaid,
                    balanceDue = balanceDue,
                    paymentMode = paymentMode.trim().ifBlank { "UPI" },
                    status = finalStatus,
                    sourceCategory = when (docType) {
                        GstDocumentType.PURCHASE_INVOICE -> "PURCHASE"
                        GstDocumentType.BROADBAND_MONTHLY -> "BROADBAND_SERVICE"
                        else -> "BUSINESS_SALES"
                    },
                    linkedTicketId = linkedTicketId.trim(),
                    notes = notes.trim(),
                    createdBy = uid,
                    createdByName = creatorName.trim(),
                    updatedBy = uid
                )
            }.await()

            Result.success(savedDoc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "gst_documents")
            Result.failure(e)
        }
    }

    /**
     * Cancels a finalized invoice/purchase/note and atomically reverses its exact stock movement
     * using deterministic idempotency keys (safe against retries or double-clicks).
     */
    suspend fun cancelGstDocumentAndReverseStock(
        doc: GstDocument,
        officeId: String = "office_1",
        reason: String,
        actorName: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(doc.id.isNotBlank()) { "Invalid document ID." }
            require(doc.status == "FINALIZED") { "Only finalized bills can be cancelled." }
            val cleanOffice = officeId.trim().ifBlank { "office_1" }
            val parsedType = GstDocumentType.fromRaw(doc.docType)
            val originalAction = StockCalculator.resolveGstDocumentAction(parsedType)
            val reversalSign = -originalAction.deltaSign
            val lineItems = GstBillingCalculator.decodeItems(doc.itemsJson)
                .filter { it.productId.isNotBlank() && it.qty > 0.0 }
                .groupBy { it.productId }
            val todayKey = StockCalculator.todayDateKey()

            db.runTransaction { tx ->
                val docRef = db.collection("gst_documents").document(doc.id)
                val docSnap = tx.get(docRef)
                if (!docSnap.exists() || docSnap.getString("status") == "CANCELLED") {
                    return@runTransaction
                }

                val prodIds = if (reversalSign != 0) lineItems.keys.toList() else emptyList()
                val masterSnaps = prodIds.associateWith { tx.get(db.collection("products").document(it)) }
                val bpSnaps = prodIds.associateWith { tx.get(db.collection("business_products").document(it)) }
                val revTxnSnaps = prodIds.associateWith { prodId ->
                    val idem = StockCalculator.buildIdempotencyKey("gst", doc.id, StockTxnType.INVOICE_CANCEL_REVERSAL, prodId, cleanOffice)
                    tx.get(db.collection("stock_transactions").document(idem))
                }

                val noteText = (doc.notes.trim() + " [CANCELLED: ${reason.trim().ifBlank { "Admin cancellation" }}]").trim().take(400)
                tx.update(
                    docRef,
                    mapOf(
                        "status" to "CANCELLED",
                        "notes" to noteText,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                if (reversalSign != 0) {
                    lineItems.forEach { (prodId, prodItems) ->
                        if (revTxnSnaps[prodId]?.exists() == true) return@forEach
                        val qty = StockCalculator.roundQty(prodItems.sumOf { it.qty })
                        val signedRev = StockCalculator.roundQty(qty * reversalSign)
                        val firstItem = prodItems.first()
                        val idem = StockCalculator.buildIdempotencyKey("gst", doc.id, StockTxnType.INVOICE_CANCEL_REVERSAL, prodId, cleanOffice)

                        val mSnap = masterSnaps[prodId]
                        var prevStock = 0.0
                        var nextStock = 0.0
                        if (mSnap != null && mSnap.exists()) {
                            val opening = mSnap.getDouble("openingStock") ?: 0.0
                            val purchased = mSnap.getDouble("purchasedStock") ?: 0.0
                            val salesRet = mSnap.getDouble("salesReturnStock") ?: 0.0
                            val sold = mSnap.getDouble("soldStock") ?: 0.0
                            val damaged = mSnap.getDouble("damagedStock") ?: 0.0
                            val suppRet = mSnap.getDouble("supplierReturnStock") ?: 0.0
                            val adj = mSnap.getDouble("adjustmentDelta") ?: 0.0
                            prevStock = StockCalculator.calculateAvailableStock(opening, purchased, salesRet, sold, damaged, suppRet, adj)
                            val nextAdj = StockCalculator.roundQty(adj + signedRev)
                            nextStock = StockCalculator.calculateAvailableStock(opening, purchased, salesRet, sold, damaged, suppRet, nextAdj)
                            @Suppress("UNCHECKED_CAST")
                            val balances = ((mSnap.get("shopBalances") as? Map<String, Number>) ?: emptyMap())
                                .mapValues { it.value.toDouble() }
                                .toMutableMap()
                            balances[cleanOffice] = StockCalculator.roundQty((balances[cleanOffice] ?: 0.0) + signedRev)
                            tx.update(
                                db.collection("products").document(prodId),
                                mapOf(
                                    "adjustmentDelta" to nextAdj,
                                    "currentStock" to nextStock,
                                    "shopBalances" to balances,
                                    "updatedBy" to uid,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }

                        val bSnap = bpSnaps[prodId]
                        if (bSnap != null && bSnap.exists()) {
                            val curBp = bSnap.getDouble("currentStock") ?: 0.0
                            if (mSnap == null || !mSnap.exists()) prevStock = curBp
                            val nextBp = if (mSnap != null && mSnap.exists()) nextStock else StockCalculator.roundQty(curBp + signedRev)
                            tx.update(
                                db.collection("business_products").document(prodId),
                                mapOf(
                                    "currentStock" to nextBp,
                                    "updatedBy" to uid,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }

                        tx.set(
                            db.collection("stock_transactions").document(idem),
                            mapOf(
                                "idempotencyKey" to idem,
                                "productId" to prodId,
                                "productName" to firstItem.name.take(140),
                                "sku" to firstItem.sku.take(50),
                                "category" to (mSnap?.getString("category").orEmpty()),
                                "supplierName" to (mSnap?.getString("supplierName").orEmpty()),
                                "officeId" to cleanOffice,
                                "transactionType" to StockTxnType.INVOICE_CANCEL_REVERSAL.name,
                                "previousQty" to prevStock,
                                "qtyAdded" to if (signedRev > 0.0) qty else 0.0,
                                "qtyRemoved" to if (signedRev < 0.0) qty else 0.0,
                                "newQty" to nextStock,
                                "unitPrice" to firstItem.rate,
                                "referenceNo" to doc.docNumber,
                                "referenceDocId" to doc.id,
                                "dateKey" to todayKey,
                                "performedByUid" to uid,
                                "performedByName" to actorName.ifBlank { "Admin" },
                                "remarks" to "Reversed ${doc.docNumber}: ${reason.trim().ifBlank { "Cancelled" }}",
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                        tx.set(
                            db.collection("stock_movements").document(idem),
                            mapOf(
                                "productId" to prodId,
                                "productName" to firstItem.name.take(120),
                                "movementType" to "INVOICE_CANCEL_REVERSAL",
                                "qtyDelta" to signedRev,
                                "referenceNo" to "CANCEL:${doc.docNumber}",
                                "officeId" to cleanOffice,
                                "notes" to "Cancelled ${doc.docNumber}: ${reason.trim().ifBlank { "Reversed" }}",
                                "createdBy" to uid,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "gst_documents")
            Result.failure(e)
        }
    }

    suspend fun recordGstPayment(
        doc: GstDocument,
        additionalPaidAmount: Double,
        paymentMode: String,
        appendNote: String = ""
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(doc.id.isNotBlank()) { "Invalid bill ID." }
            require(additionalPaidAmount > 0.0) { "Enter a valid payment amount." }
            val nextPaid = round2((doc.paidAmount + additionalPaidAmount).coerceIn(0.0, doc.grandTotal))
            val nextDue = round2((doc.grandTotal - nextPaid).coerceAtLeast(0.0))
            val cleanAppend = appendNote.trim()
            val mergedNotes = if (cleanAppend.isBlank()) {
                doc.notes
            } else {
                listOf(doc.notes.trim(), cleanAppend)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .take(400)
            }
            db.collection("gst_documents").document(doc.id).update(
                mapOf(
                    "paidAmount" to nextPaid,
                    "balanceDue" to nextDue,
                    "paymentMode" to paymentMode.trim().ifBlank { "UPI" },
                    "status" to doc.status,
                    "notes" to mergedNotes,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "gst_documents/${doc.id}")
            Result.failure(e)
        }
    }

    companion object {
        fun computeEmployeeMaterialHoldings(
            movements: List<StockMovement>,
            products: List<BusinessProduct>
        ): List<EmployeeMaterialHolding> {
            val prodById = products.associateBy { it.id }
            data class Acc(
                var staffEmpId: String = "",
                var staffName: String = "",
                var netQty: Double = 0.0,
                var lastNotes: String = "",
                var lastSec: Long = 0L
            )

            val map = linkedMapOf<Pair<String, String>, Acc>()
            movements.forEach { mv ->
                val ref = mv.referenceNo.trim()
                val sign = when {
                    ref.startsWith("EMP_ISSUE:") -> 1.0
                    ref.startsWith("EMP_RETURN:") -> -1.0
                    ref.startsWith("EMP_USE:") -> -1.0
                    else -> 0.0
                }
                if (sign == 0.0) return@forEach

                val payload = ref.substringAfter(':')
                val parts = payload.split('|')
                val empId = parts.getOrNull(0).orEmpty()
                val staffUid = parts.getOrNull(1).orEmpty().ifBlank { empId }
                val staffName = parts.getOrNull(2).orEmpty().ifBlank { empId }
                if (staffUid.isBlank()) return@forEach

                val key = staffUid to mv.productId
                val acc = map.getOrPut(key) { Acc(empId, staffName) }
                if (acc.staffName.isBlank()) acc.staffName = staffName
                if (acc.staffEmpId.isBlank()) acc.staffEmpId = empId
                acc.netQty += sign * abs(mv.qtyDelta)
                val sec = mv.createdAt?.seconds ?: 0L
                if (sec >= acc.lastSec) {
                    acc.lastSec = sec
                    acc.lastNotes = mv.notes
                }
            }

            return map.entries.mapNotNull { (key, acc) ->
                val qty = round(acc.netQty * 100.0) / 100.0
                if (qty <= 0.001) return@mapNotNull null
                val (staffUid, productId) = key
                val prod = prodById[productId]
                EmployeeMaterialHolding(
                    staffUid = staffUid,
                    staffEmpId = acc.staffEmpId,
                    staffName = acc.staffName,
                    productId = productId,
                    productName = prod?.name ?: movements.firstOrNull { it.productId == productId }?.productName.orEmpty(),
                    barcode = prod?.barcode.orEmpty(),
                    sku = prod?.sku.orEmpty(),
                    unit = prod?.unit ?: "Nos",
                    heldQty = qty,
                    lastNotes = acc.lastNotes,
                    lastUpdatedSeconds = acc.lastSec
                )
            }.sortedWith(compareBy({ it.staffName.lowercase(Locale.US) }, { it.productName.lowercase(Locale.US) }))
        }
    }
}
