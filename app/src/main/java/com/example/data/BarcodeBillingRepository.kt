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
        val query = when (role) {
            UserRole.ADMIN -> db.collection("gst_documents")
            UserRole.STAFF -> db.collection("gst_documents").whereEqualTo("createdBy", uid)
            UserRole.CUSTOMER -> db.collection("gst_documents")
                .whereEqualTo("partyUid", uid)
                .whereEqualTo("status", "FINALIZED")
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(GstDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "gst_documents")
        )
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
        creatorName: String = ""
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
            val rawGrand = round2(taxableTotal + cgstTotal + sgstTotal + igstTotal)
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
                val productSnaps = if (finalize && deductStoreStock && docType.adjustsStockOnFinalize) {
                    items.filter { it.productId.isNotBlank() && it.qty > 0.0 }
                        .distinctBy { it.productId }
                        .associate { it.productId to tx.get(db.collection("business_products").document(it.productId)) }
                } else emptyMap()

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

                if (finalize && docType.adjustsStockOnFinalize) {
                    val groupedQty = items.filter { it.productId.isNotBlank() && it.qty > 0.0 }
                        .groupBy { it.productId }
                    groupedQty.forEach { (prodId, prodItems) ->
                        val totalQty = round2(prodItems.sumOf { it.qty })
                        val firstItem = prodItems.first()
                        val bcCode = firstItem.barcode.ifBlank { firstItem.sku }

                        if (deductStoreStock) {
                            val prodSnap = productSnaps[prodId]
                            if (prodSnap != null && prodSnap.exists()) {
                                val currentStock = prodSnap.getDouble("currentStock") ?: 0.0
                                val allowNeg = prodSnap.getBoolean("allowNegativeStock") ?: false
                                val nextStock = round2(currentStock - totalQty)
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
                            tx.set(
                                db.collection("stock_movements").document(),
                                mapOf(
                                    "productId" to prodId,
                                    "productName" to firstItem.name,
                                    "movementType" to "SALE",
                                    "qtyDelta" to -totalQty,
                                    "referenceNo" to "BILL:$resolvedDocNumber",
                                    "officeId" to "office_1",
                                    "notes" to "[BC:$bcCode] Billed on $resolvedDocNumber to $cleanPartyName",
                                    "createdBy" to uid,
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else if (usedFromStaffUid.isNotBlank()) {
                            val empTag = usedFromStaffEmpId.ifBlank { usedFromStaffUid.take(8) }
                            tx.set(
                                db.collection("stock_movements").document(),
                                mapOf(
                                    "productId" to prodId,
                                    "productName" to firstItem.name,
                                    "movementType" to "SALE",
                                    "qtyDelta" to -totalQty,
                                    "referenceNo" to "EMP_USE:$empTag|$usedFromStaffUid|$usedFromStaffName",
                                    "officeId" to "office_1",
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
                    "placeOfSupply" to placeOfSupply.trim().ifBlank { "Delhi" }.take(60),
                    "isInterState" to isInterState,
                    "itemsJson" to itemsJson,
                    "taxableTotal" to taxableTotal,
                    "cgstTotal" to cgstTotal,
                    "sgstTotal" to sgstTotal,
                    "igstTotal" to igstTotal,
                    "discountAmount" to 0.0,
                    "transportCharges" to 0.0,
                    "roundOff" to roundOff,
                    "grandTotal" to grandTotal,
                    "paidAmount" to cleanPaid,
                    "balanceDue" to balanceDue,
                    "paymentMode" to paymentMode.trim().ifBlank { "UPI" }.take(30),
                    "status" to finalStatus,
                    "sourceCategory" to "BUSINESS_SALES",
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
                    placeOfSupply = placeOfSupply.trim().ifBlank { "Delhi" },
                    isInterState = isInterState,
                    itemsJson = itemsJson,
                    taxableTotal = taxableTotal,
                    cgstTotal = cgstTotal,
                    sgstTotal = sgstTotal,
                    igstTotal = igstTotal,
                    roundOff = roundOff,
                    grandTotal = grandTotal,
                    paidAmount = cleanPaid,
                    balanceDue = balanceDue,
                    paymentMode = paymentMode.trim().ifBlank { "UPI" },
                    status = finalStatus,
                    sourceCategory = "BUSINESS_SALES",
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

    suspend fun recordGstPayment(
        doc: GstDocument,
        additionalPaidAmount: Double,
        paymentMode: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(doc.id.isNotBlank()) { "Invalid bill ID." }
            require(additionalPaidAmount > 0.0) { "Enter a valid payment amount." }
            val nextPaid = round2((doc.paidAmount + additionalPaidAmount).coerceIn(0.0, doc.grandTotal))
            val nextDue = round2((doc.grandTotal - nextPaid).coerceAtLeast(0.0))
            db.collection("gst_documents").document(doc.id).update(
                mapOf(
                    "paidAmount" to nextPaid,
                    "balanceDue" to nextDue,
                    "paymentMode" to paymentMode.trim().ifBlank { "UPI" },
                    "status" to doc.status,
                    "notes" to doc.notes,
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
