import assert from "node:assert/strict";
import test from "node:test";
import {
  applyTransactionToCounters,
  buildDailyReportSnapshot,
  buildStockIdempotencyKey,
  calculateAvailableStock,
  evaluateStockAlert,
  resolveGstDocStockAction,
} from "./stockCore.ts";

test("calculateAvailableStock computes exact formula", () => {
  const available = calculateAvailableStock({
    openingStock: 50,
    purchasedStock: 30,
    salesReturnStock: 5,
    soldStock: 20,
    damagedStock: 3,
    supplierReturnStock: 2,
    adjustmentDelta: 0,
  });
  // 50 + 30 + 5 - 20 - 3 - 2 = 60
  assert.equal(available, 60);
});

test("applyTransactionToCounters updates exact bucket and tracks qtyAdded/qtyRemoved", () => {
  let counters = {
    openingStock: 10,
    purchasedStock: 0,
    salesReturnStock: 0,
    soldStock: 0,
    damagedStock: 0,
    supplierReturnStock: 0,
    adjustmentDelta: 0,
  };

  let res = applyTransactionToCounters(counters, "PURCHASE", 15);
  counters = res.next;
  assert.equal(res.qtyAdded, 15);
  assert.equal(res.qtyRemoved, 0);
  assert.equal(calculateAvailableStock(counters), 25);

  res = applyTransactionToCounters(counters, "SALE", 7);
  counters = res.next;
  assert.equal(res.qtyRemoved, 7);
  assert.equal(calculateAvailableStock(counters), 18);

  res = applyTransactionToCounters(counters, "SALES_RETURN", 2);
  counters = res.next;
  assert.equal(calculateAvailableStock(counters), 20);

  res = applyTransactionToCounters(counters, "DAMAGED", 3);
  counters = res.next;
  assert.equal(calculateAvailableStock(counters), 17);

  res = applyTransactionToCounters(counters, "SUPPLIER_RETURN", 4);
  counters = res.next;
  assert.equal(calculateAvailableStock(counters), 13);

  // Cancel reversal restores 7 sold units
  res = applyTransactionToCounters(counters, "INVOICE_CANCEL_REVERSAL", 7, 1);
  counters = res.next;
  assert.equal(calculateAvailableStock(counters), 20);
});

test("resolveGstDocStockAction maps invoice types properly", () => {
  assert.deepEqual(resolveGstDocStockAction("GST_TAX_INVOICE"), { txnType: "SALE", deltaSign: -1 });
  assert.deepEqual(resolveGstDocStockAction("PURCHASE_INVOICE"), { txnType: "PURCHASE", deltaSign: 1 });
  assert.deepEqual(resolveGstDocStockAction("CREDIT_NOTE"), { txnType: "SALES_RETURN", deltaSign: 1 });
  assert.deepEqual(resolveGstDocStockAction("DEBIT_NOTE"), { txnType: "SUPPLIER_RETURN", deltaSign: -1 });
  assert.equal(resolveGstDocStockAction("ESTIMATE_QUOTATION").deltaSign, 0);
});

test("evaluateStockAlert classifies OUT_OF_STOCK, LOW_STOCK, MIN_QTY_WARNING, and healthy", () => {
  assert.equal(evaluateStockAlert("ONT Router", "Piece", 0, 5).alertType, "OUT_OF_STOCK");
  assert.equal(evaluateStockAlert("ONT Router", "Piece", 4, 5).alertType, "LOW_STOCK");
  assert.equal(evaluateStockAlert("ONT Router", "Piece", 6, 5).alertType, "MIN_QTY_WARNING");
  assert.equal(evaluateStockAlert("ONT Router", "Piece", 25, 5).alertType, null);
});

test("buildStockIdempotencyKey generates deterministic safe IDs", () => {
  const k1 = buildStockIdempotencyKey("gst", "inv/100", "SALE", "prod 1", "office_1");
  const k2 = buildStockIdempotencyKey("gst", "inv/100", "SALE", "prod 1", "office_1");
  assert.equal(k1, k2);
  assert.match(k1, /^[a-zA-Z0-9_-]+$/);
});

test("buildDailyReportSnapshot computes closing stock and valuation", () => {
  const snap = buildDailyReportSnapshot({
    dateKey: "2026-12-18",
    officeId: "office_1",
    productId: "prod_1",
    productName: "CAT6 Drum",
    sku: "CAT6-305",
    category: "Cables",
    supplierName: "D-Link",
    unit: "Box",
    openingStock: 10,
    purchasedQty: 5,
    soldQty: 12,
    salesReturnQty: 1,
    supplierReturnQty: 0,
    damagedQty: 1,
    adjustmentNetQty: 0,
    purchasePrice: 4000,
    sellingPrice: 5500,
    minStockAlert: 4,
  });
  assert.equal(snap.closingStock, 3);
  assert.equal(snap.totalPurchaseValue, 12000);
  assert.equal(snap.totalSellingValue, 16500);
  assert.equal(snap.isLowStock, true);
  assert.equal(snap.isOutOfStock, false);
});
