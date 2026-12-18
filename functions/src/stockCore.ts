export type StockTxnType =
  | "OPENING"
  | "PURCHASE"
  | "SALE"
  | "SALES_RETURN"
  | "SUPPLIER_RETURN"
  | "DAMAGED"
  | "ADJUSTMENT_ADD"
  | "ADJUSTMENT_REDUCE"
  | "INVOICE_CANCEL_REVERSAL"
  | "EDIT_AUDIT";

export interface StockProductCounters {
  openingStock: number;
  purchasedStock: number;
  salesReturnStock: number;
  soldStock: number;
  damagedStock: number;
  supplierReturnStock: number;
  adjustmentDelta: number;
}

export interface StockAlertEvaluation {
  alertType: "OUT_OF_STOCK" | "LOW_STOCK" | "MIN_QTY_WARNING" | null;
  severity: "CRITICAL" | "WARNING" | "INFO";
  message: string;
}

/**
 * Exact required formula:
 * Available Stock = Opening Stock + Purchased Stock + Customer Sales Returns
 *                 - Sold Stock - Damaged Stock - Supplier Returns (+ Adjustments)
 */
export function calculateAvailableStock(c: StockProductCounters): number {
  const raw =
    safeNum(c.openingStock) +
    safeNum(c.purchasedStock) +
    safeNum(c.salesReturnStock) -
    safeNum(c.soldStock) -
    safeNum(c.damagedStock) -
    safeNum(c.supplierReturnStock) +
    safeNum(c.adjustmentDelta);
  return roundQty(raw);
}

export function safeNum(val: unknown): number {
  const n = Number(val);
  return Number.isFinite(n) ? n : 0;
}

export function roundQty(val: number): number {
  return Math.round(val * 1000) / 1000;
}

export function sanitizeIdSegment(raw: string): string {
  return String(raw || "")
    .trim()
    .replace(/[^a-zA-Z0-9_-]/g, "_")
    .slice(0, 48);
}

export function buildStockIdempotencyKey(
  prefix: string,
  referenceId: string,
  txnType: StockTxnType,
  productId: string,
  officeId: string
): string {
  const parts = [
    sanitizeIdSegment(prefix),
    sanitizeIdSegment(referenceId),
    sanitizeIdSegment(txnType),
    sanitizeIdSegment(productId),
    sanitizeIdSegment(officeId),
  ].filter(Boolean);
  return parts.join("_").slice(0, 128);
}

export function resolveGstDocStockAction(docType: string): {
  txnType: StockTxnType;
  deltaSign: 1 | -1 | 0;
} {
  switch (String(docType || "").toUpperCase()) {
    case "PURCHASE_INVOICE":
      return { txnType: "PURCHASE", deltaSign: 1 };
    case "CREDIT_NOTE":
      return { txnType: "SALES_RETURN", deltaSign: 1 };
    case "DEBIT_NOTE":
      return { txnType: "SUPPLIER_RETURN", deltaSign: -1 };
    case "GST_TAX_INVOICE":
    case "NON_GST_INVOICE":
    case "RETAIL_INVOICE":
    case "DELIVERY_CHALLAN":
    case "INSTALLATION_INVOICE":
    case "EQUIPMENT_SALE":
      return { txnType: "SALE", deltaSign: -1 };
    default:
      // Quotations, proforma invoices, sales orders, broadband monthly plans don't move physical stock
      return { txnType: "EDIT_AUDIT", deltaSign: 0 };
  }
}

export function applyTransactionToCounters(
  current: StockProductCounters,
  txnType: StockTxnType,
  qty: number,
  reversalSign: 1 | -1 = 1
): { next: StockProductCounters; qtyAdded: number; qtyRemoved: number; delta: number } {
  const absQty = roundQty(Math.abs(safeNum(qty)));
  const next: StockProductCounters = {
    openingStock: safeNum(current.openingStock),
    purchasedStock: safeNum(current.purchasedStock),
    salesReturnStock: safeNum(current.salesReturnStock),
    soldStock: safeNum(current.soldStock),
    damagedStock: safeNum(current.damagedStock),
    supplierReturnStock: safeNum(current.supplierReturnStock),
    adjustmentDelta: safeNum(current.adjustmentDelta),
  };

  let delta = 0;
  switch (txnType) {
    case "OPENING":
      next.openingStock = roundQty(next.openingStock + absQty);
      delta = absQty;
      break;
    case "PURCHASE":
      next.purchasedStock = roundQty(next.purchasedStock + absQty);
      delta = absQty;
      break;
    case "SALES_RETURN":
      next.salesReturnStock = roundQty(next.salesReturnStock + absQty);
      delta = absQty;
      break;
    case "SALE":
      next.soldStock = roundQty(next.soldStock + absQty);
      delta = -absQty;
      break;
    case "DAMAGED":
      next.damagedStock = roundQty(next.damagedStock + absQty);
      delta = -absQty;
      break;
    case "SUPPLIER_RETURN":
      next.supplierReturnStock = roundQty(next.supplierReturnStock + absQty);
      delta = -absQty;
      break;
    case "ADJUSTMENT_ADD":
      next.adjustmentDelta = roundQty(next.adjustmentDelta + absQty);
      delta = absQty;
      break;
    case "ADJUSTMENT_REDUCE":
      next.adjustmentDelta = roundQty(next.adjustmentDelta - absQty);
      delta = -absQty;
      break;
    case "INVOICE_CANCEL_REVERSAL":
      next.adjustmentDelta = roundQty(next.adjustmentDelta + reversalSign * absQty);
      delta = reversalSign * absQty;
      break;
    case "EDIT_AUDIT":
      delta = 0;
      break;
  }

  return {
    next,
    qtyAdded: delta > 0 ? roundQty(delta) : 0,
    qtyRemoved: delta < 0 ? roundQty(Math.abs(delta)) : 0,
    delta: roundQty(delta),
  };
}

export function evaluateStockAlert(
  productName: string,
  unit: string,
  currentStock: number,
  minStockAlert: number
): StockAlertEvaluation {
  const stock = roundQty(safeNum(currentStock));
  const min = Math.max(0, safeNum(minStockAlert));
  const label = unit || "units";

  if (stock <= 0) {
    return {
      alertType: "OUT_OF_STOCK",
      severity: "CRITICAL",
      message: `Out of stock: ${productName} has ${stock} ${label} available.`,
    };
  }
  if (min > 0 && stock <= min) {
    return {
      alertType: "LOW_STOCK",
      severity: "WARNING",
      message: `Low stock alert: ${productName} has ${stock} ${label} (min ${min}).`,
    };
  }
  if (min > 0 && stock <= Math.ceil(min * 1.25)) {
    return {
      alertType: "MIN_QTY_WARNING",
      severity: "INFO",
      message: `Approaching minimum stock: ${productName} has ${stock} ${label} (min ${min}).`,
    };
  }
  return { alertType: null, severity: "INFO", message: "" };
}

export function formatIstDateKey(date: Date = new Date()): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(date);
  const y = parts.find((p) => p.type === "year")?.value || "2026";
  const m = parts.find((p) => p.type === "month")?.value || "01";
  const d = parts.find((p) => p.type === "day")?.value || "01";
  return `${y}-${m}-${d}`;
}

export function buildDailyReportSnapshot(params: {
  dateKey: string;
  officeId: string;
  productId: string;
  productName: string;
  sku: string;
  category: string;
  supplierName: string;
  unit: string;
  openingStock: number;
  purchasedQty: number;
  soldQty: number;
  salesReturnQty: number;
  supplierReturnQty: number;
  damagedQty: number;
  adjustmentNetQty: number;
  purchasePrice: number;
  sellingPrice: number;
  minStockAlert: number;
}) {
  const closingStock = calculateAvailableStock({
    openingStock: params.openingStock,
    purchasedStock: params.purchasedQty,
    salesReturnStock: params.salesReturnQty,
    soldStock: params.soldQty,
    damagedStock: params.damagedQty,
    supplierReturnStock: params.supplierReturnQty,
    adjustmentDelta: params.adjustmentNetQty,
  });
  const totalPurchaseValue = roundQty(Math.max(0, closingStock) * safeNum(params.purchasePrice));
  const totalSellingValue = roundQty(Math.max(0, closingStock) * safeNum(params.sellingPrice));
  return {
    ...params,
    closingStock,
    totalPurchaseValue,
    totalSellingValue,
    isOutOfStock: closingStock <= 0,
    isLowStock: closingStock > 0 && params.minStockAlert > 0 && closingStock <= params.minStockAlert,
  };
}
