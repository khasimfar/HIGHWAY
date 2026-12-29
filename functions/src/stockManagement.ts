import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import { onDocumentWritten } from "firebase-functions/v2/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { DATABASE_ID } from "./railwireSync";
import {
  applyTransactionToCounters,
  buildDailyReportSnapshot,
  buildStockIdempotencyKey,
  calculateAvailableStock,
  evaluateStockAlert,
  formatIstDateKey,
  resolveGstDocStockAction,
  roundQty,
  safeNum,
  StockTxnType,
} from "./stockCore";

function getDb() {
  return getFirestore(admin.app(), DATABASE_ID);
}

async function resolveUserRole(db: FirebaseFirestore.Firestore, uid: string, email?: string) {
  const emailLower = String(email || "").toLowerCase();
  if (emailLower === "admin@anamnetworks.com") {
    return { role: "ADMIN", active: true, name: "Admin" };
  }
  const adminDoc = await db.collection("admins").doc(uid).get();
  if (adminDoc.exists) {
    return { role: "ADMIN", active: true, name: String(adminDoc.data()?.email || "Admin") };
  }
  const userDoc = await db.collection("users").doc(uid).get();
  if (!userDoc.exists) return { role: "CUSTOMER", active: false, name: "Unknown" };
  const data = userDoc.data() || {};
  return {
    role: String(data.role || "CUSTOMER"),
    active: data.active === true,
    name: String(data.name || emailLower || uid),
  };
}

const VALID_TYPES: StockTxnType[] = [
  "OPENING",
  "PURCHASE",
  "SALE",
  "SALES_RETURN",
  "SUPPLIER_RETURN",
  "DAMAGED",
  "ADJUSTMENT_ADD",
  "ADJUSTMENT_REDUCE",
  "INVOICE_CANCEL_REVERSAL",
  "EDIT_AUDIT",
];

/**
 * Atomic, idempotent server-side Stock Transaction processor.
 * Supports multi-location shop balances, prevents duplicate deductions,
 * recalculates exact formula, updates daily snapshot, and raises alerts.
 */
export const processStockTransaction = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  const db = getDb();
  const actor = await resolveUserRole(
    db,
    request.auth.uid,
    request.auth.token.email as string | undefined
  );
  if (!actor.active || (actor.role !== "ADMIN" && actor.role !== "STAFF")) {
    throw new HttpsError("permission-denied", "Active Staff or Admin access required.");
  }

  const input = request.data || {};
  const productId = String(input.productId || "").trim();
  const officeId = String(input.officeId || "office_1").trim() || "office_1";
  const txnType = String(input.transactionType || "").toUpperCase() as StockTxnType;
  const quantity = safeNum(input.quantity);
  const referenceNo = String(input.referenceNo || "").trim().slice(0, 60);
  const referenceDocId = String(input.referenceDocId || "").trim().slice(0, 128);
  const remarks = String(input.remarks || "").trim().slice(0, 300);
  const reversalSign: 1 | -1 = Number(input.reversalSign) < 0 ? -1 : 1;
  const dateKey = String(input.dateKey || formatIstDateKey()).trim();

  if (!productId || !VALID_TYPES.includes(txnType) || (txnType !== "EDIT_AUDIT" && quantity <= 0)) {
    throw new HttpsError("invalid-argument", "Invalid product, transaction type, or quantity.");
  }

  if (
    actor.role !== "ADMIN" &&
    !["SALE", "SALES_RETURN", "SUPPLIER_RETURN", "DAMAGED"].includes(txnType)
  ) {
    throw new HttpsError("permission-denied", "Only Admin can perform adjustments or purchase edits.");
  }

  const idempotencyKey =
    String(input.idempotencyKey || "").trim().replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128) ||
    buildStockIdempotencyKey("txn", referenceDocId || referenceNo || `${Date.now()}`, txnType, productId, officeId);

  const productRef = db.collection("products").doc(productId);
  const txnRef = db.collection("stock_transactions").doc(idempotencyKey);

  const result = await db.runTransaction(async (tx) => {
    const existingTxn = await tx.get(txnRef);
    if (existingTxn.exists) {
      return { duplicate: true, transactionId: idempotencyKey, newQty: existingTxn.data()?.newQty ?? 0 };
    }

    const prodSnap = await tx.get(productRef);
    if (!prodSnap.exists) {
      throw new HttpsError("not-found", `Product ${productId} not found.`);
    }
    const p = prodSnap.data() || {};
    const allowNegative = p.allowNegativeStock === true;
    const shopBalances: Record<string, number> = {
      ...(typeof p.shopBalances === "object" && p.shopBalances ? p.shopBalances : {}),
    };
    const prevGlobal = calculateAvailableStock({
      openingStock: safeNum(p.openingStock),
      purchasedStock: safeNum(p.purchasedStock),
      salesReturnStock: safeNum(p.salesReturnStock),
      soldStock: safeNum(p.soldStock),
      damagedStock: safeNum(p.damagedStock),
      supplierReturnStock: safeNum(p.supplierReturnStock),
      adjustmentDelta: safeNum(p.adjustmentDelta),
    });

    const applied = applyTransactionToCounters(
      {
        openingStock: safeNum(p.openingStock),
        purchasedStock: safeNum(p.purchasedStock),
        salesReturnStock: safeNum(p.salesReturnStock),
        soldStock: safeNum(p.soldStock),
        damagedStock: safeNum(p.damagedStock),
        supplierReturnStock: safeNum(p.supplierReturnStock),
        adjustmentDelta: safeNum(p.adjustmentDelta),
      },
      txnType,
      quantity,
      reversalSign
    );

    const newGlobal = calculateAvailableStock(applied.next);
    if (!allowNegative && newGlobal < 0) {
      throw new HttpsError(
        "failed-precondition",
        `Insufficient stock for ${p.name || productId}. Available: ${prevGlobal}, Requested: ${quantity}`
      );
    }

    const prevOfficeQty = safeNum(shopBalances[officeId]);
    shopBalances[officeId] = roundQty(Math.max(allowNegative ? -999999 : 0, prevOfficeQty + applied.delta));

    const ts = admin.firestore.FieldValue.serverTimestamp();
    tx.update(productRef, {
      ...applied.next,
      currentStock: newGlobal,
      shopBalances,
      updatedBy: request.auth!.uid,
      updatedAt: ts,
    });

    tx.set(txnRef, {
      idempotencyKey,
      productId,
      productName: String(p.name || productId),
      sku: String(p.sku || ""),
      category: String(p.category || ""),
      supplierName: String(p.supplierName || ""),
      officeId,
      transactionType: txnType,
      previousQty: prevGlobal,
      qtyAdded: applied.qtyAdded,
      qtyRemoved: applied.qtyRemoved,
      newQty: newGlobal,
      unitPrice: safeNum(
        txnType === "PURCHASE" || txnType === "SUPPLIER_RETURN" ? p.purchasePrice : p.sellingPrice
      ),
      referenceNo,
      referenceDocId,
      dateKey,
      performedByUid: request.auth!.uid,
      performedByName: actor.name,
      remarks,
      createdAt: ts,
    });

    // Sync legacy business_products & stock_movements if doc exists
    const bpRef = db.collection("business_products").doc(productId);
    const bpSnap = await tx.get(bpRef);
    if (bpSnap.exists) {
      tx.update(bpRef, {
        currentStock: newGlobal,
        updatedBy: request.auth!.uid,
        updatedAt: ts,
      });
    }
    if (applied.delta !== 0) {
      tx.set(db.collection("stock_movements").doc(idempotencyKey), {
        productId,
        productName: String(p.name || productId),
        movementType: txnType === "ADJUSTMENT_ADD" || txnType === "ADJUSTMENT_REDUCE" ? "ADJUSTMENT" : txnType,
        qtyDelta: applied.delta,
        referenceNo,
        officeId,
        notes: remarks,
        createdBy: request.auth!.uid,
        createdAt: ts,
      });
    }

    return { duplicate: false, transactionId: idempotencyKey, previousQty: prevGlobal, newQty: newGlobal };
  });

  return result;
});

/**
 * Safety trigger on gst_documents: ensures finalized invoices/purchases/returns
 * and cancelled invoices reconcile idempotently with stock_transactions.
 */
export const onGstDocumentStockSync = onDocumentWritten(
  { document: "gst_documents/{docId}", database: DATABASE_ID },
  async (event) => {
    const after = event.data?.after?.data();
    const before = event.data?.before?.data();
    if (!after) return;

    const status = String(after.status || "");
    const prevStatus = String(before?.status || "");
    if (status === prevStatus) return;
    if (status !== "FINALIZED" && status !== "CANCELLED") return;

    const action = resolveGstDocStockAction(String(after.docType || ""));
    if (action.deltaSign === 0) return;

    let items: Array<Record<string, unknown>> = [];
    try {
      const parsed = JSON.parse(String(after.itemsJson || "[]"));
      if (Array.isArray(parsed)) items = parsed;
    } catch {
      return;
    }

    const db = getDb();
    const docId = event.params.docId;
    const officeId = String(after.officeId || "office_1") || "office_1";
    const dateKey = formatIstDateKey();

    for (const line of items) {
      const productId = String(line.productId || "").trim();
      const qty = safeNum(line.quantity ?? line.qty ?? 0);
      if (!productId || qty <= 0) continue;

      const isCancel = status === "CANCELLED" && prevStatus === "FINALIZED";
      const txnType: StockTxnType = isCancel ? "INVOICE_CANCEL_REVERSAL" : action.txnType;
      const reversalSign: 1 | -1 = action.deltaSign < 0 ? 1 : -1;
      const idempotencyKey = buildStockIdempotencyKey("gst", docId, txnType, productId, officeId);

      const prodRef = db.collection("products").doc(productId);
      const txnRef = db.collection("stock_transactions").doc(idempotencyKey);

      await db.runTransaction(async (tx) => {
        const [existingTxn, prodSnap] = await Promise.all([tx.get(txnRef), tx.get(prodRef)]);
        if (existingTxn.exists || !prodSnap.exists) return;

        const p = prodSnap.data() || {};
        const counters = {
          openingStock: safeNum(p.openingStock),
          purchasedStock: safeNum(p.purchasedStock),
          salesReturnStock: safeNum(p.salesReturnStock),
          soldStock: safeNum(p.soldStock),
          damagedStock: safeNum(p.damagedStock),
          supplierReturnStock: safeNum(p.supplierReturnStock),
          adjustmentDelta: safeNum(p.adjustmentDelta),
        };
        const prevGlobal = calculateAvailableStock(counters);
        const applied = applyTransactionToCounters(counters, txnType, qty, reversalSign);
        const newGlobal = calculateAvailableStock(applied.next);

        const shopBalances: Record<string, number> = {
          ...(typeof p.shopBalances === "object" && p.shopBalances ? p.shopBalances : {}),
        };
        shopBalances[officeId] = roundQty(safeNum(shopBalances[officeId]) + applied.delta);

        const ts = admin.firestore.FieldValue.serverTimestamp();
        tx.update(prodRef, {
          ...applied.next,
          currentStock: newGlobal,
          shopBalances,
          updatedBy: String(after.updatedBy || "CLOUD_FUNCTION"),
          updatedAt: ts,
        });
        tx.set(txnRef, {
          idempotencyKey,
          productId,
          productName: String(p.name || line.name || productId),
          sku: String(p.sku || line.sku || ""),
          category: String(p.category || ""),
          supplierName: String(p.supplierName || ""),
          officeId,
          transactionType: txnType,
          previousQty: prevGlobal,
          qtyAdded: applied.qtyAdded,
          qtyRemoved: applied.qtyRemoved,
          newQty: newGlobal,
          unitPrice: safeNum(line.unitPrice ?? p.sellingPrice),
          referenceNo: String(after.docNumber || docId),
          referenceDocId: docId,
          dateKey,
          performedByUid: String(after.updatedBy || after.createdBy || "CLOUD_FUNCTION"),
          performedByName: String(after.createdByName || "Billing Sync"),
          remarks: isCancel
            ? `Auto reversal for cancelled ${after.docType}`
            : `Auto sync from finalized ${after.docType}`,
          createdAt: ts,
        });
      });
    }
  }
);

/**
 * Automatic alerts when a product hits OUT_OF_STOCK, LOW_STOCK, MIN_QTY_WARNING,
 * or when Admin edits item metadata/prices/opening stock.
 */
export const onProductStockAlertTrigger = onDocumentWritten(
  { document: "products/{productId}", database: DATABASE_ID },
  async (event) => {
    const after = event.data?.after?.data();
    const before = event.data?.before?.data();
    if (!after) return;

    const db = getDb();
    const productId = event.params.productId;
    const productName = String(after.name || productId);
    const currentStock = safeNum(after.currentStock);
    const minStockAlert = safeNum(after.minStockAlert);
    const evalResult = evaluateStockAlert(
      productName,
      String(after.unit || "Piece"),
      currentStock,
      minStockAlert
    );
    const ts = admin.firestore.FieldValue.serverTimestamp();

    if (evalResult.alertType) {
      const alertId = `stock_${productId}_${evalResult.alertType}`.slice(0, 128);
      const alertRef = db.collection("stock_alerts").doc(alertId);
      const prevStock = safeNum(before?.currentStock);
      if (!before || prevStock !== currentStock || minStockAlert !== safeNum(before?.minStockAlert)) {
        await alertRef.set(
          {
            productId,
            productName,
            sku: String(after.sku || ""),
            officeId: String(after.defaultOfficeId || "office_1"),
            alertType: evalResult.alertType,
            severity: evalResult.severity,
            currentStock,
            minStockAlert,
            message: evalResult.message,
            status: "ACTIVE",
            triggeredByUid: String(after.updatedBy || "CLOUD_FUNCTION"),
            triggeredByName: "System Monitor",
            acknowledgedBy: "",
            createdAt: ts,
            updatedAt: ts,
          },
          { merge: true }
        );

        await db.collection("customer_notifications").add({
          targetUid: "ADMIN_BROADCAST",
          targetRole: "ADMIN",
          ticketId: productId,
          ticketNumber: String(after.sku || ""),
          title: evalResult.alertType === "OUT_OF_STOCK" ? "Out of Stock Alert" : "Low Stock Alert",
          message: evalResult.message,
          type: `STOCK_${evalResult.alertType}`,
          read: false,
          createdBy: "CLOUD_FUNCTION",
          createdAt: ts,
          updatedAt: ts,
        });
      }
    }

    // Notify admin if item prices/opening stock/name were edited
    if (
      before &&
      (before.purchasePrice !== after.purchasePrice ||
        before.sellingPrice !== after.sellingPrice ||
        before.openingStock !== after.openingStock ||
        before.name !== after.name)
    ) {
      await db.collection("stock_alerts").add({
        productId,
        productName,
        sku: String(after.sku || ""),
        officeId: String(after.defaultOfficeId || "office_1"),
        alertType: "STOCK_EDITED",
        severity: "INFO",
        currentStock,
        minStockAlert,
        message: `Stock item edited: ${productName} (Buy ₹${safeNum(after.purchasePrice)}, Sell ₹${safeNum(after.sellingPrice)}).`,
        status: "ACTIVE",
        triggeredByUid: String(after.updatedBy || "CLOUD_FUNCTION"),
        triggeredByName: "Admin Edit",
        acknowledgedBy: "",
        createdAt: ts,
        updatedAt: ts,
      });
    }
  }
);

/**
 * Scheduled nightly job (23:55 IST) building immutable daily stock snapshots
 * in `stock_daily_reports` per product and shop location.
 */
export const generateDailyStockReportJob = onSchedule(
  {
    schedule: "55 23 * * *",
    timeZone: "Asia/Kolkata",
  },
  async () => {
    const db = getDb();
    const dateKey = formatIstDateKey();
    const [productsSnap, txnsSnap] = await Promise.all([
      db.collection("products").where("active", "==", true).get(),
      db.collection("stock_transactions").where("dateKey", "==", dateKey).get(),
    ]);

    const grouped = new Map<
      string,
      {
        purchasedQty: number;
        soldQty: number;
        salesReturnQty: number;
        supplierReturnQty: number;
        damagedQty: number;
        adjustmentNetQty: number;
      }
    >();

    for (const d of txnsSnap.docs) {
      const t = d.data();
      const key = `${t.officeId || "office_1"}__${t.productId}`;
      const bucket = grouped.get(key) || {
        purchasedQty: 0,
        soldQty: 0,
        salesReturnQty: 0,
        supplierReturnQty: 0,
        damagedQty: 0,
        adjustmentNetQty: 0,
      };
      const added = safeNum(t.qtyAdded);
      const removed = safeNum(t.qtyRemoved);
      switch (String(t.transactionType || "")) {
        case "PURCHASE":
          bucket.purchasedQty += added;
          break;
        case "SALE":
          bucket.soldQty += removed;
          break;
        case "SALES_RETURN":
          bucket.salesReturnQty += added;
          break;
        case "SUPPLIER_RETURN":
          bucket.supplierReturnQty += removed;
          break;
        case "DAMAGED":
          bucket.damagedQty += removed;
          break;
        case "ADJUSTMENT_ADD":
          bucket.adjustmentNetQty += added;
          break;
        case "ADJUSTMENT_REDUCE":
          bucket.adjustmentNetQty -= removed;
          break;
        case "INVOICE_CANCEL_REVERSAL":
          bucket.adjustmentNetQty += added - removed;
          break;
      }
      grouped.set(key, bucket);
    }

    const batch = db.batch();
    const ts = admin.firestore.FieldValue.serverTimestamp();
    for (const doc of productsSnap.docs) {
      const p = doc.data();
      const officeMap: Record<string, number> =
        typeof p.shopBalances === "object" && p.shopBalances
          ? p.shopBalances
          : { [String(p.defaultOfficeId || "office_1")]: safeNum(p.currentStock) };

      for (const [officeId, closing] of Object.entries(officeMap)) {
        const b = grouped.get(`${officeId}__${doc.id}`) || {
          purchasedQty: 0,
          soldQty: 0,
          salesReturnQty: 0,
          supplierReturnQty: 0,
          damagedQty: 0,
          adjustmentNetQty: 0,
        };
        const openingForDay = roundQty(
          safeNum(closing) -
            (b.purchasedQty + b.salesReturnQty - b.soldQty - b.damagedQty - b.supplierReturnQty + b.adjustmentNetQty)
        );
        const snap = buildDailyReportSnapshot({
          dateKey,
          officeId,
          productId: doc.id,
          productName: String(p.name || doc.id),
          sku: String(p.sku || ""),
          category: String(p.category || ""),
          supplierName: String(p.supplierName || ""),
          unit: String(p.unit || "Piece"),
          openingStock: openingForDay,
          purchasedQty: roundQty(b.purchasedQty),
          soldQty: roundQty(b.soldQty),
          salesReturnQty: roundQty(b.salesReturnQty),
          supplierReturnQty: roundQty(b.supplierReturnQty),
          damagedQty: roundQty(b.damagedQty),
          adjustmentNetQty: roundQty(b.adjustmentNetQty),
          purchasePrice: safeNum(p.purchasePrice),
          sellingPrice: safeNum(p.sellingPrice),
          minStockAlert: safeNum(p.minStockAlert),
        });
        const reportId = `${dateKey}_${officeId}_${doc.id}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
        batch.set(db.collection("stock_daily_reports").doc(reportId), {
          ...snap,
          updatedBy: "CLOUD_SCHEDULER",
          updatedAt: ts,
        });
      }
    }
    await batch.commit();
  }
);
