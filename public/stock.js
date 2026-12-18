import {
  collection,
  doc,
  addDoc,
  setDoc,
  updateDoc,
  query,
  orderBy,
  limit,
  onSnapshot,
  runTransaction,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-firestore.js";

const DEFAULT_SHOPS = [
  { id: "office_1", label: "Main Shop" },
  { id: "office_2", label: "Branch Depot" }
];
const UNITS = ["Piece", "Box", "Meter", "Roll", "Set", "Kg", "Litre", "Packet"];
const DEFAULT_CATEGORIES = ["CCTV", "Networking", "Fiber Cable", "Routers & ONT", "Accessories", "Tools"];

function roundQty(v) {
  return Math.round(Number(v || 0) * 100) / 100;
}

function fmtQty(v) {
  const n = roundQty(v);
  return Number.isInteger(n) ? String(n) : n.toFixed(2);
}

function fmtMoney(v) {
  return "₹" + Number(v || 0).toFixed(2);
}

function todayIstKey() {
  const now = new Date();
  const ist = new Date(now.getTime() + (5.5 * 60 + now.getTimezoneOffset()) * 60000);
  const y = ist.getFullYear();
  const m = String(ist.getMonth() + 1).padStart(2, "0");
  const d = String(ist.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function shopLabel(officeId) {
  return DEFAULT_SHOPS.find((s) => s.id === officeId)?.label || officeId || "Main Shop";
}

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

export function calculateAvailableStock(p) {
  return roundQty(
    Number(p?.openingStock || 0) +
    Number(p?.purchasedStock || 0) +
    Number(p?.salesReturnStock || 0) -
    Number(p?.soldStock || 0) -
    Number(p?.damagedStock || 0) -
    Number(p?.supplierReturnStock || 0) +
    Number(p?.adjustmentDelta || 0)
  );
}

export function balanceAtShop(p, officeFilter) {
  if (!p) return 0;
  if (!officeFilter || officeFilter === "ALL") return calculateAvailableStock(p);
  const balances = p.shopBalances || {};
  if (Object.prototype.hasOwnProperty.call(balances, officeFilter)) {
    return roundQty(balances[officeFilter]);
  }
  return (p.officeId || "office_1") === officeFilter ? calculateAvailableStock(p) : 0;
}

export function resolveGstDocStockAction(docType) {
  switch (String(docType || "").toUpperCase()) {
    case "PURCHASE_INVOICE":
      return { txnType: "PURCHASE", deltaSign: 1 };
    case "CREDIT_NOTE":
      return { txnType: "SALES_RETURN", deltaSign: 1 };
    case "DEBIT_NOTE":
      return { txnType: "SUPPLIER_RETURN", deltaSign: -1 };
    case "PROFORMA_INVOICE":
    case "ESTIMATE_QUOTATION":
    case "SALES_ORDER":
    case "BROADBAND_MONTHLY":
      return { txnType: "SALE", deltaSign: 0 };
    default:
      return { txnType: "SALE", deltaSign: -1 };
  }
}

export function buildStockIdempotencyKey(prefix, refId, txnType, productId, officeId) {
  const safe = (s) => String(s || "na").replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 28);
  return `${safe(prefix)}_${safe(refId)}_${safe(txnType)}_${safe(productId)}_${safe(officeId)}`.slice(0, 128);
}

export function evaluateStockAlert(name, unit, qty, minAlert) {
  if (qty <= 0) {
    return {
      alertType: "OUT_OF_STOCK",
      severity: "CRITICAL",
      message: `${name} is OUT OF STOCK (${fmtQty(qty)} ${unit}).`
    };
  }
  if (minAlert > 0 && qty <= minAlert) {
    return {
      alertType: qty <= minAlert * 0.5 ? "MIN_QTY_WARNING" : "LOW_STOCK",
      severity: "WARNING",
      message: `${name} is low (${fmtQty(qty)} / min ${fmtQty(minAlert)} ${unit}).`
    };
  }
  return { alertType: null, severity: "INFO", message: "" };
}

function generateEan13() {
  const base = "890" + String(Math.floor(100000000 + Math.random() * 899999999));
  let sum = 0;
  for (let i = 0; i < 12; i++) sum += Number(base[i]) * (i % 2 === 0 ? 1 : 3);
  return base + String((10 - (sum % 10)) % 10);
}

function compressImageFileToDataUrl(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Could not read image."));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("Invalid image file."));
      img.onload = () => {
        const maxDim = 320;
        const scale = Math.min(1, maxDim / Math.max(img.width, img.height));
        const w = Math.max(1, Math.round(img.width * scale));
        const h = Math.max(1, Math.round(img.height * scale));
        const canvas = document.createElement("canvas");
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext("2d");
        ctx.drawImage(img, 0, 0, w, h);
        const url = canvas.toDataURL("image/jpeg", 0.72);
        if (url.length > 340000) reject(new Error("Compressed image is still too large."));
        else resolve(url);
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  });
}

function csvCell(v) {
  const s = String(v ?? "");
  return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

export function createStockController({ db, showBanner, onAlertsChange, onProductsChange }) {
  const state = {
    profile: null,
    officeFilter: "ALL",
    subView: "dashboard",
    editingProductId: null,
    products: [],
    transactions: [],
    categories: [],
    suppliers: [],
    alerts: [],
    reportDate: todayIstKey(),
    reportSearch: "",
    reportCategory: "ALL",
    reportSupplier: "ALL",
    listSearch: "",
    ledgerSearch: "",
    unsubs: []
  };

  function isAdmin() {
    return (state.profile?.role || "").toUpperCase() === "ADMIN";
  }

  function clearSubs() {
    state.unsubs.forEach((fn) => {
      try { fn(); } catch {}
    });
    state.unsubs = [];
    state.products = [];
    state.transactions = [];
    state.categories = [];
    state.suppliers = [];
    state.alerts = [];
    onAlertsChange?.([]);
    onProductsChange?.([]);
  }

  function subscribe(profile) {
    clearSubs();
    state.profile = profile;
    const role = (profile?.role || "").toUpperCase();
    if (!profile || (role !== "ADMIN" && role !== "STAFF")) {
      render();
      return;
    }
    const errLog = (name) => (err) => console.warn(`stock:${name}`, err);
    state.unsubs.push(onSnapshot(collection(db, "products"), (snap) => {
      state.products = snap.docs.map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => String(a.name || "").localeCompare(String(b.name || "")));
      onProductsChange?.(state.products);
      render();
    }, errLog("products")));
    state.unsubs.push(onSnapshot(
      query(collection(db, "stock_transactions"), orderBy("createdAt", "desc"), limit(400)),
      (snap) => {
        state.transactions = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        render();
      },
      errLog("stock_transactions")
    ));
    state.unsubs.push(onSnapshot(collection(db, "stock_categories"), (snap) => {
      state.categories = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      render();
    }, errLog("stock_categories")));
    state.unsubs.push(onSnapshot(collection(db, "suppliers"), (snap) => {
      state.suppliers = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      render();
    }, errLog("suppliers")));
    state.unsubs.push(onSnapshot(
      query(collection(db, "stock_alerts"), orderBy("createdAt", "desc"), limit(100)),
      (snap) => {
        state.alerts = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        onAlertsChange?.(state.alerts.filter((a) => a.status === "ACTIVE"));
        render();
      },
      errLog("stock_alerts")
    ));
  }

  function computeSummary() {
    const today = todayIstKey();
    const activeProds = state.products.filter((p) => p.active !== false);
    let totalQty = 0, buyVal = 0, sellVal = 0, low = 0, out = 0, todayIn = 0, todayOut = 0;
    for (const p of activeProds) {
      const bal = balanceAtShop(p, state.officeFilter);
      totalQty += Math.max(0, bal);
      buyVal += Math.max(0, bal) * Number(p.purchasePrice || 0);
      sellVal += Math.max(0, bal) * Number(p.sellingPrice || 0);
      if (bal <= 0) out++;
      else if (Number(p.minStockAlert || 0) > 0 && bal <= Number(p.minStockAlert || 0)) low++;
    }
    for (const t of state.transactions) {
      if (t.dateKey !== today) continue;
      if (state.officeFilter !== "ALL" && t.officeId !== state.officeFilter) continue;
      todayIn += Number(t.qtyAdded || 0);
      todayOut += Number(t.qtyRemoved || 0);
    }
    return {
      totalItems: activeProds.length,
      totalQty: roundQty(totalQty),
      buyVal: roundQty(buyVal),
      sellVal: roundQty(sellVal),
      low,
      out,
      todayIn: roundQty(todayIn),
      todayOut: roundQty(todayOut)
    };
  }

  function buildDailyReportRows() {
    const dateKey = state.reportDate || todayIstKey();
    const q = state.reportSearch.trim().toLowerCase();
    const filteredProds = state.products.filter((p) => {
      if (p.active === false) return false;
      if (state.reportCategory !== "ALL" && (p.category || "") !== state.reportCategory) return false;
      if (state.reportSupplier !== "ALL" && (p.supplierName || "") !== state.reportSupplier) return false;
      if (q && !`${p.name} ${p.sku} ${p.barcode}`.toLowerCase().includes(q)) return false;
      return true;
    });
    return filteredProds.map((p) => {
      const closing = balanceAtShop(p, state.officeFilter);
      let purchased = 0, sold = 0, salesRet = 0, suppRet = 0, damaged = 0, netDay = 0;
      for (const t of state.transactions) {
        if (t.productId !== p.id || t.dateKey !== dateKey) continue;
        if (state.officeFilter !== "ALL" && t.officeId !== state.officeFilter) continue;
        const add = Number(t.qtyAdded || 0);
        const rem = Number(t.qtyRemoved || 0);
        netDay += add - rem;
        if (t.transactionType === "PURCHASE") purchased += add;
        else if (t.transactionType === "SALE") sold += rem;
        else if (t.transactionType === "SALES_RETURN") salesRet += add;
        else if (t.transactionType === "SUPPLIER_RETURN") suppRet += rem;
        else if (t.transactionType === "DAMAGED") damaged += rem;
      }
      const opening = roundQty(closing - netDay);
      const minA = Number(p.minStockAlert || 0);
      const status = closing <= 0 ? "OUT_OF_STOCK" : (minA > 0 && closing <= minA ? "LOW_STOCK" : "IN_STOCK");
      return {
        dateKey,
        productId: p.id,
        productName: p.name || "",
        sku: p.sku || "",
        category: p.category || "",
        supplierName: p.supplierName || "",
        unit: p.unit || "Piece",
        officeId: state.officeFilter === "ALL" ? "ALL" : state.officeFilter,
        openingStock: opening,
        purchasedQty: roundQty(purchased),
        soldQty: roundQty(sold),
        salesReturnQty: roundQty(salesRet),
        supplierReturnQty: roundQty(suppRet),
        damagedQty: roundQty(damaged),
        closingStock: closing,
        purchaseValue: roundQty(Math.max(0, closing) * Number(p.purchasePrice || 0)),
        sellingValue: roundQty(Math.max(0, closing) * Number(p.sellingPrice || 0)),
        status
      };
    });
  }

  function exportReportCsv(rows) {
    const header = [
      "Date", "Item Name", "SKU", "Category", "Supplier", "Shop",
      "Opening", "Purchased", "Sold", "Sales Return", "Supplier Return", "Damaged",
      "Closing", "Unit", "Purchase Value (INR)", "Selling Value (INR)", "Status"
    ];
    const lines = [header.map(csvCell).join(",")];
    for (const r of rows) {
      lines.push([
        r.dateKey, r.productName, r.sku, r.category, r.supplierName,
        r.officeId === "ALL" ? "All Shops" : shopLabel(r.officeId),
        fmtQty(r.openingStock), fmtQty(r.purchasedQty), fmtQty(r.soldQty),
        fmtQty(r.salesReturnQty), fmtQty(r.supplierReturnQty), fmtQty(r.damagedQty),
        fmtQty(r.closingStock), r.unit, r.purchaseValue.toFixed(2), r.sellingValue.toFixed(2), r.status
      ].map(csvCell).join(","));
    }
    const blob = new Blob(["\uFEFF" + lines.join("\r\n")], { type: "text/csv;charset=utf-8;" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `daily-stock-report-${state.reportDate}.csv`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    showBanner(`Exported Excel CSV for ${state.reportDate} (${rows.length} items).`);
  }

  function printReportPdf(rows) {
    const win = window.open("", "_blank", "width=1100,height=720");
    if (!win) {
      showBanner("Allow pop-ups to print or save Daily Stock Report PDF.");
      return;
    }
    const trs = rows.map((r) => `
      <tr>
        <td>${r.productName}</td><td>${r.sku}</td><td>${r.category}</td><td>${r.supplierName}</td>
        <td>${fmtQty(r.openingStock)}</td><td>${fmtQty(r.purchasedQty)}</td><td>${fmtQty(r.soldQty)}</td>
        <td>${fmtQty(r.salesReturnQty)}</td><td>${fmtQty(r.supplierReturnQty)}</td><td>${fmtQty(r.damagedQty)}</td>
        <td><strong>${fmtQty(r.closingStock)} ${r.unit}</strong></td>
        <td>${fmtMoney(r.purchaseValue)}</td><td>${fmtMoney(r.sellingValue)}</td><td>${r.status}</td>
      </tr>`).join("");
    win.document.write(`<!doctype html><html><head><title>Daily Stock Report ${state.reportDate}</title>
      <style>body{font-family:Arial,sans-serif;padding:18px;color:#142c50}table{width:100%;border-collapse:collapse;font-size:11px;margin-top:12px}
      th,td{border:1px solid #cbd5e1;padding:6px;text-align:left}th{background:#142c50;color:#fff}</style></head>
      <body><h2>Highway Eye Network — Daily Stock Report</h2>
      <p>Date: <strong>${state.reportDate}</strong> • Shop: <strong>${state.officeFilter === "ALL" ? "All Shops" : shopLabel(state.officeFilter)}</strong> • Items: ${rows.length}</p>
      <table><thead><tr><th>Item</th><th>SKU</th><th>Category</th><th>Supplier</th><th>Open</th><th>Purch</th><th>Sold</th><th>S.Ret</th><th>Sup.Ret</th><th>Dmg</th><th>Close</th><th>Buy Val</th><th>Sell Val</th><th>Status</th></tr></thead>
      <tbody>${trs}</tbody></table></body></html>`);
    win.document.close();
    win.focus();
    win.print();
  }

  async function saveSnapshots(rows) {
    if (!isAdmin() || rows.length === 0) return;
    try {
      for (const r of rows) {
        const id = `${r.dateKey}_${r.officeId}_${r.productId}`.replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 128);
        await setDoc(doc(db, "stock_daily_reports", id), {
          ...r,
          generatedBy: state.profile.userId,
          updatedAt: serverTimestamp()
        });
      }
      showBanner(`Saved ${rows.length} daily stock snapshot(s) to cloud.`);
    } catch (err) {
      showBanner(`Snapshot error: ${err.message}`);
    }
  }

  async function recordTransaction({ productId, officeId, txnType, qty, unitPrice, referenceNo, supplierName, remarks }) {
    const cleanQty = roundQty(qty);
    if (!productId || cleanQty <= 0) {
      showBanner("Select an item and enter a valid positive quantity.");
      return false;
    }
    const cleanOffice = officeId || "office_1";
    const prodRef = doc(db, "products", productId);
    const bpRef = doc(db, "business_products", productId);
    const txRef = doc(collection(db, "stock_transactions"));
    const mvRef = doc(db, "stock_movements", txRef.id);
    const dateKey = todayIstKey();
    const isAdd = ["PURCHASE", "SALES_RETURN", "ADJUSTMENT_ADD", "OPENING"].includes(txnType);
    const signed = isAdd ? cleanQty : -cleanQty;

    try {
      const nextStock = await runTransaction(db, async (tx) => {
        const pSnap = await tx.get(prodRef);
        const bpSnap = await tx.get(bpRef);
        if (!pSnap.exists()) throw new Error("Stock item not found.");
        const d = pSnap.data();
        const prev = calculateAvailableStock(d);
        let purchased = Number(d.purchasedStock || 0);
        let salesRet = Number(d.salesReturnStock || 0);
        let sold = Number(d.soldStock || 0);
        let damaged = Number(d.damagedStock || 0);
        let suppRet = Number(d.supplierReturnStock || 0);
        let adj = Number(d.adjustmentDelta || 0);
        if (txnType === "PURCHASE") purchased += cleanQty;
        else if (txnType === "SALES_RETURN") salesRet += cleanQty;
        else if (txnType === "SALE") sold += cleanQty;
        else if (txnType === "DAMAGED") damaged += cleanQty;
        else if (txnType === "SUPPLIER_RETURN") suppRet += cleanQty;
        else adj += signed;

        const next = roundQty(Number(d.openingStock || 0) + purchased + salesRet - sold - damaged - suppRet + adj);
        if (next < 0 && !d.allowNegativeStock) {
          throw new Error(`Insufficient stock for ${d.name} (Available: ${fmtQty(prev)} ${d.unit || "Piece"}).`);
        }
        const shopBalances = { ...(d.shopBalances || {}) };
        shopBalances[cleanOffice] = roundQty(Number(shopBalances[cleanOffice] || 0) + signed);

        tx.update(prodRef, {
          purchasedStock: roundQty(purchased),
          salesReturnStock: roundQty(salesRet),
          soldStock: roundQty(sold),
          damagedStock: roundQty(damaged),
          supplierReturnStock: roundQty(suppRet),
          adjustmentDelta: roundQty(adj),
          currentStock: next,
          shopBalances,
          updatedBy: state.profile.userId,
          updatedAt: serverTimestamp()
        });
        if (bpSnap.exists()) {
          tx.update(bpRef, {
            currentStock: next,
            updatedBy: state.profile.userId,
            updatedAt: serverTimestamp()
          });
        }
        tx.set(txRef, {
          idempotencyKey: txRef.id,
          productId,
          productName: d.name || "",
          sku: d.sku || "",
          category: d.category || "",
          supplierName: supplierName || d.supplierName || "",
          officeId: cleanOffice,
          transactionType: txnType,
          previousQty: prev,
          qtyAdded: isAdd ? cleanQty : 0,
          qtyRemoved: isAdd ? 0 : cleanQty,
          newQty: next,
          unitPrice: Number(unitPrice ?? (txnType === "PURCHASE" ? d.purchasePrice : d.sellingPrice) ?? 0),
          referenceNo: referenceNo || "",
          referenceDocId: "",
          dateKey,
          performedByUid: state.profile.userId,
          performedByName: state.profile.name || "User",
          remarks: remarks || txnType,
          createdAt: serverTimestamp()
        });
        tx.set(mvRef, {
          productId,
          productName: d.name || "",
          movementType: ["SALE", "PURCHASE", "ADJUSTMENT", "SALES_RETURN", "SUPPLIER_RETURN", "DAMAGED"].includes(txnType) ? txnType : "ADJUSTMENT",
          qtyDelta: signed,
          referenceNo: referenceNo || txnType,
          officeId: cleanOffice,
          notes: remarks || txnType,
          createdBy: state.profile.userId,
          createdAt: serverTimestamp()
        });
        const ev = evaluateStockAlert(d.name || "Item", d.unit || "Piece", next, Number(d.minStockAlert || 0));
        if (ev.alertType) {
          tx.set(doc(db, "stock_alerts", `stock_${productId}_${ev.alertType}`.slice(0, 128)), {
            productId,
            productName: d.name || "",
            sku: d.sku || "",
            officeId: cleanOffice,
            alertType: ev.alertType,
            severity: ev.severity,
            currentStock: next,
            minStockAlert: Number(d.minStockAlert || 0),
            message: ev.message,
            status: "ACTIVE",
            triggeredByUid: state.profile.userId,
            triggeredByName: state.profile.name || "User",
            acknowledgedBy: "",
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp()
          });
        }
        return next;
      });
      showBanner(`${txnType.replace(/_/g, " ")} saved. Available stock: ${fmtQty(nextStock)}`);
      state.subView = "ledger";
      render();
      return true;
    } catch (err) {
      showBanner(`Error: ${err.message}`);
      return false;
    }
  }

  async function resolveAlert(alertId) {
    try {
      await updateDoc(doc(db, "stock_alerts", alertId), {
        status: "RESOLVED",
        acknowledgedBy: state.profile.userId,
        updatedAt: serverTimestamp()
      });
      showBanner("Stock alert resolved.");
    } catch (err) {
      showBanner(`Error: ${err.message}`);
    }
  }

  async function cancelInvoiceAndReverseStock(inv, officeId, reason) {
    if (!isAdmin()) {
      showBanner("Only Admin can cancel invoices and reverse stock.");
      return;
    }
    const cleanOffice = officeId || "office_1";
    const action = resolveGstDocStockAction(inv.docType);
    const revSign = -action.deltaSign;
    let items = [];
    try { items = JSON.parse(inv.itemsJson || "[]"); } catch {}
    const grouped = new Map();
    for (const it of items) {
      if (!it.productId || Number(it.qty || 0) <= 0) continue;
      const cur = grouped.get(it.productId) || { ...it, qty: 0 };
      cur.qty += Number(it.qty || 0);
      grouped.set(it.productId, cur);
    }

    try {
      await runTransaction(db, async (tx) => {
        const docRef = doc(db, "gst_documents", inv.id);
        const docSnap = await tx.get(docRef);
        if (!docSnap.exists() || docSnap.data().status === "CANCELLED") return;
        const pSnaps = new Map();
        const bpSnaps = new Map();
        const revSnaps = new Map();
        for (const pid of grouped.keys()) {
          pSnaps.set(pid, await tx.get(doc(db, "products", pid)));
          bpSnaps.set(pid, await tx.get(doc(db, "business_products", pid)));
          const idem = buildStockIdempotencyKey("gst", inv.id, "INVOICE_CANCEL_REVERSAL", pid, cleanOffice);
          revSnaps.set(pid, await tx.get(doc(db, "stock_transactions", idem)));
        }
        tx.update(docRef, {
          status: "CANCELLED",
          notes: `${inv.notes || ""} [CANCELLED: ${reason || "Admin cancellation"}]`.trim().slice(0, 400),
          updatedBy: state.profile.userId,
          updatedAt: serverTimestamp()
        });
        if (revSign === 0) return;
        const dateKey = todayIstKey();
        for (const [pid, item] of grouped.entries()) {
          const idem = buildStockIdempotencyKey("gst", inv.id, "INVOICE_CANCEL_REVERSAL", pid, cleanOffice);
          if (revSnaps.get(pid)?.exists()) continue;
          const qty = roundQty(item.qty);
          const signedRev = roundQty(qty * revSign);
          const pSnap = pSnaps.get(pid);
          const bpSnap = bpSnaps.get(pid);
          let prev = 0, next = 0, cat = "", sup = "";
          if (pSnap?.exists()) {
            const d = pSnap.data();
            cat = d.category || "";
            sup = d.supplierName || "";
            prev = calculateAvailableStock(d);
            const nextAdj = roundQty(Number(d.adjustmentDelta || 0) + signedRev);
            next = roundQty(prev + signedRev);
            const balances = { ...(d.shopBalances || {}) };
            balances[cleanOffice] = roundQty(Number(balances[cleanOffice] || 0) + signedRev);
            tx.update(doc(db, "products", pid), {
              adjustmentDelta: nextAdj,
              currentStock: next,
              shopBalances: balances,
              updatedBy: state.profile.userId,
              updatedAt: serverTimestamp()
            });
          }
          if (bpSnap?.exists()) {
            const curBp = Number(bpSnap.data().currentStock || 0);
            if (!pSnap?.exists()) prev = curBp;
            const nextBp = pSnap?.exists() ? next : roundQty(curBp + signedRev);
            tx.update(doc(db, "business_products", pid), {
              currentStock: nextBp,
              updatedBy: state.profile.userId,
              updatedAt: serverTimestamp()
            });
          }
          tx.set(doc(db, "stock_transactions", idem), {
            idempotencyKey: idem,
            productId: pid,
            productName: item.name || "",
            sku: item.sku || "",
            category: cat,
            supplierName: sup,
            officeId: cleanOffice,
            transactionType: "INVOICE_CANCEL_REVERSAL",
            previousQty: prev,
            qtyAdded: signedRev > 0 ? qty : 0,
            qtyRemoved: signedRev < 0 ? qty : 0,
            newQty: next,
            unitPrice: Number(item.rate || 0),
            referenceNo: inv.docNumber || inv.id,
            referenceDocId: inv.id,
            dateKey,
            performedByUid: state.profile.userId,
            performedByName: state.profile.name || "Admin",
            remarks: `Reversed ${inv.docNumber || inv.id}: ${reason || "Cancelled"}`,
            createdAt: serverTimestamp()
          });
          tx.set(doc(db, "stock_movements", idem), {
            productId: pid,
            productName: item.name || "",
            movementType: "INVOICE_CANCEL_REVERSAL",
            qtyDelta: signedRev,
            referenceNo: `CANCEL:${inv.docNumber || inv.id}`,
            officeId: cleanOffice,
            notes: `Cancelled ${inv.docNumber || inv.id}: ${reason || "Reversed"}`,
            createdBy: state.profile.userId,
            createdAt: serverTimestamp()
          });
        }
      });
      showBanner(`Cancelled ${inv.docNumber || inv.id} and reversed stock movement.`);
    } catch (err) {
      showBanner(`Cancel error: ${err.message}`);
    }
  }

  function render() {
    const root = document.getElementById("stockModuleRoot");
    if (!root) return;
    root.replaceChildren();
    if (!state.profile || !["ADMIN", "STAFF"].includes((state.profile.role || "").toUpperCase())) {
      root.append(el("p", "muted", "Sign in as Admin or Staff to access Stock Management."));
      return;
    }

    // Shop filter strip
    const shopRow = el("div", "form-actions");
    shopRow.style.marginBottom = "10px";
    shopRow.style.flexWrap = "wrap";
    for (const s of [{ id: "ALL", label: "All Shops" }, ...DEFAULT_SHOPS]) {
      const b = el("button", `tab ${state.officeFilter === s.id ? "active" : ""}`, s.label);
      b.type = "button";
      b.addEventListener("click", () => { state.officeFilter = s.id; render(); });
      shopRow.append(b);
    }
    root.append(shopRow);

    // Sub-navigation covering all 10 screens
    const tabs = [
      ["dashboard", "Dashboard"],
      ["list", "Stock List"],
      ...(isAdmin() ? [["add", "Add Item"]] : []),
      ["report", "Daily Report"],
      ["ledger", "Movement History"],
      ["low", "Low Stock"],
      ...(isAdmin() ? [["adjust", "Adjustment"], ["purchase", "Purchase Entry"]] : []),
      ["damaged", "Damaged / Return"]
    ];
    const nav = el("div", "nav-tabs");
    nav.style.marginBottom = "12px";
    for (const [k, label] of tabs) {
      const b = el("button", `tab ${(state.subView === k || (state.subView === "edit" && k === "list")) ? "active" : ""}`, label);
      b.type = "button";
      b.addEventListener("click", () => { state.subView = k; state.editingProductId = null; render(); });
      nav.append(b);
    }
    root.append(nav);

    if (state.subView === "dashboard") renderDashboard(root);
    else if (state.subView === "list") renderStockList(root, false);
    else if (state.subView === "low") renderStockList(root, true);
    else if (state.subView === "add") renderItemForm(root, null);
    else if (state.subView === "edit") renderItemForm(root, state.products.find((p) => p.id === state.editingProductId) || null);
    else if (state.subView === "report") renderDailyReport(root);
    else if (state.subView === "ledger") renderLedger(root);
    else if (state.subView === "adjust") renderTxnForm(root, "Stock Adjustment & Returns", ["ADJUSTMENT_ADD", "ADJUSTMENT_REDUCE", "SALES_RETURN", "SUPPLIER_RETURN"]);
    else if (state.subView === "purchase") renderTxnForm(root, "Purchase Stock Entry", ["PURCHASE"]);
    else if (state.subView === "damaged") renderTxnForm(root, "Damaged Stock & Return Entry", ["DAMAGED", "SALES_RETURN", "SUPPLIER_RETURN"]);
  }

  function renderDashboard(root) {
    const s = computeSummary();
    const grid = el("div", "grid-metrics");
    const cards = [
      ["Total Items", s.totalItems],
      ["Total Stock Qty", fmtQty(s.totalQty)],
      ["Purchase Value", fmtMoney(s.buyVal)],
      ["Selling Value", fmtMoney(s.sellVal)],
      ["Low Stock Items", s.low],
      ["Out of Stock Items", s.out],
      ["Today's Stock In", `+${fmtQty(s.todayIn)}`],
      ["Today's Stock Out", `-${fmtQty(s.todayOut)}`]
    ];
    for (const [label, val] of cards) {
      const c = el("div", "metric-card");
      c.append(el("div", "metric-val", val), el("div", "metric-label", label));
      grid.append(c);
    }
    root.append(grid);

    const activeAlerts = state.alerts.filter((a) => a.status === "ACTIVE" && (state.officeFilter === "ALL" || a.officeId === state.officeFilter));
    const card = el("div", "card");
    card.append(el("h3", "", `Active Stock Alerts (${activeAlerts.length})`));
    if (activeAlerts.length === 0) {
      card.append(el("p", "muted", "All stock levels look healthy."));
    } else {
      const list = el("div", "stack-list");
      for (const a of activeAlerts.slice(0, 25)) {
        const row = el("div", "list-row");
        const left = el("div");
        left.append(el("strong", "", `${(a.alertType || "ALERT").replace(/_/g, " ")}`), el("div", "muted", a.message || ""));
        row.append(left);
        if (isAdmin()) {
          const btn = el("button", "btn btn-outline", "Resolve");
          btn.type = "button";
          btn.addEventListener("click", () => resolveAlert(a.id));
          row.append(btn);
        }
        list.append(row);
      }
      card.append(list);
    }
    root.append(card);

    if (isAdmin()) {
      const catSup = el("div", "card");
      catSup.append(el("h3", "", "Categories & Suppliers"));
      const f = el("div", "form-grid");
      const catIn = el("input"); catIn.placeholder = "New category name";
      const catBtn = el("button", "btn btn-outline", "+ Save Category"); catBtn.type = "button";
      catBtn.addEventListener("click", async () => {
        if (!catIn.value.trim()) return;
        await addDoc(collection(db, "stock_categories"), { name: catIn.value.trim(), description: "", active: true, createdBy: state.profile.userId, createdAt: serverTimestamp() });
        catIn.value = "";
        showBanner("Category saved.");
      });
      const supIn = el("input"); supIn.placeholder = "New supplier name";
      const supPhone = el("input"); supPhone.placeholder = "Supplier phone";
      const supBtn = el("button", "btn btn-outline", "+ Save Supplier"); supBtn.type = "button";
      supBtn.addEventListener("click", async () => {
        if (!supIn.value.trim()) return;
        await addDoc(collection(db, "suppliers"), { name: supIn.value.trim(), contactPerson: "", phone: supPhone.value.trim(), email: "", address: "", gstin: "", active: true, createdBy: state.profile.userId, createdAt: serverTimestamp() });
        supIn.value = ""; supPhone.value = "";
        showBanner("Supplier saved.");
      });
      f.append(catIn, catBtn, supIn, supPhone, supBtn);
      catSup.append(f);
      root.append(catSup);
    }
  }

  function renderStockList(root, lowOnly) {
    const card = el("div", "card");
    const head = el("div", "search-row");
    const search = el("input");
    search.type = "search";
    search.placeholder = lowOnly ? "Search low/out-of-stock..." : "Search item, SKU, barcode, supplier...";
    search.value = state.listSearch;
    search.addEventListener("input", (e) => { state.listSearch = e.target.value; render(); });
    head.append(search);
    card.append(head);

    const q = state.listSearch.trim().toLowerCase();
    const list = state.products.filter((p) => {
      if (p.active === false) return false;
      const bal = balanceAtShop(p, state.officeFilter);
      if (lowOnly && !(bal <= 0 || (Number(p.minStockAlert || 0) > 0 && bal <= Number(p.minStockAlert || 0)))) return false;
      if (q && !`${p.name} ${p.sku} ${p.barcode} ${p.category} ${p.supplierName}`.toLowerCase().includes(q)) return false;
      return true;
    });

    const stack = el("div", "stack-list");
    if (list.length === 0) stack.append(el("p", "muted", lowOnly ? "No low-stock or out-of-stock items!" : "No stock items found."));
    for (const p of list) {
      const bal = balanceAtShop(p, state.officeFilter);
      const out = bal <= 0;
      const low = !out && Number(p.minStockAlert || 0) > 0 && bal <= Number(p.minStockAlert || 0);
      const row = el("div", "list-row");
      const left = el("div");
      left.append(
        el("strong", "", p.name),
        el("div", "muted", `SKU: ${p.sku} • ${p.category || "-"} • Buy ${fmtMoney(p.purchasePrice)} • Sell ${fmtMoney(p.sellingPrice)} • Min ${fmtQty(p.minStockAlert)} • Sup: ${p.supplierName || "-"}`)
      );
      const right = el("div", "form-actions");
      right.append(el("span", `pill ${out ? "pill-red" : low ? "pill-amber" : "pill-green"}`, `${fmtQty(bal)} ${p.unit || "Piece"}`));
      if (isAdmin()) {
        const edit = el("button", "btn btn-outline", "Edit");
        edit.type = "button";
        edit.addEventListener("click", () => { state.editingProductId = p.id; state.subView = "edit"; render(); });
        right.append(edit);
      }
      row.append(left, right);
      stack.append(row);
    }
    card.append(stack);
    root.append(card);
  }

  function renderItemForm(root, existing) {
    const card = el("div", "card");
    card.append(el("h3", "", existing ? `Edit Item: ${existing.name}` : "Add New Stock Item"));
    let photoUri = existing?.photoUri || "";
    const form = el("form", "support-form");
    const grid = el("div", "form-grid");
    const mk = (lbl, val, type = "text", req = false) => {
      const w = el("div");
      w.append(el("label", "", lbl));
      const inp = el("input");
      inp.type = type;
      inp.value = val ?? "";
      if (req) inp.required = true;
      if (type === "number") inp.step = "0.01";
      w.append(inp);
      grid.append(w);
      return inp;
    };
    const nameIn = mk("Item Name *", existing?.name || "", "text", true);
    const skuIn = mk("SKU / Code *", existing?.sku || "", "text", true);
    const bcIn = mk("Barcode (auto if blank)", existing?.barcode || "");
    const brandIn = mk("Brand", existing?.brand || "");
    const hsnIn = mk("HSN Code", existing?.hsnCode || "8517");
    const buyIn = mk("Purchase Price (INR) *", existing?.purchasePrice ?? 0, "number", true);
    const sellIn = mk("Selling Price (INR) *", existing?.sellingPrice ?? 0, "number", true);
    const gstIn = mk("GST %", existing?.gstRatePercent ?? 18, "number");
    const minIn = mk("Min Stock Alert Qty", existing?.minStockAlert ?? 3, "number");
    const openOrDeltaIn = mk(existing ? "Qty Adjustment (+/-)" : "Opening Stock Qty *", existing ? 0 : 10, "number", !existing);
    const supIn = mk("Supplier Name", existing?.supplierName || "");
    const dateIn = mk("Purchase Date", existing?.purchaseDate || todayIstKey(), "date");
    const remarksIn = existing ? mk("Edit History Remarks *", "", "text", true) : null;

    const catWrap = el("div"); catWrap.append(el("label", "", "Category"));
    const catSel = el("select");
    const catOpts = [...new Set([...DEFAULT_CATEGORIES, ...state.categories.map((c) => c.name), existing?.category].filter(Boolean))];
    for (const c of catOpts) { const o = el("option", "", c); o.value = c; if (c === existing?.category) o.selected = true; catSel.append(o); }
    catWrap.append(catSel); grid.append(catWrap);

    const unitWrap = el("div"); unitWrap.append(el("label", "", "Unit"));
    const unitSel = el("select");
    for (const u of UNITS) { const o = el("option", "", u); o.value = u; if (u === (existing?.unit || "Piece")) o.selected = true; unitSel.append(o); }
    unitWrap.append(unitSel); grid.append(unitWrap);

    const shopWrap = el("div"); shopWrap.append(el("label", "", "Shop Location"));
    const shopSel = el("select");
    for (const s of DEFAULT_SHOPS) { const o = el("option", "", s.label); o.value = s.id; if (s.id === (existing?.officeId || (state.officeFilter === "ALL" ? "office_1" : state.officeFilter))) o.selected = true; shopSel.append(o); }
    shopWrap.append(shopSel); grid.append(shopWrap);

    const photoWrap = el("div"); photoWrap.append(el("label", "", "Optional Item Photo"));
    const photoIn = el("input"); photoIn.type = "file"; photoIn.accept = "image/*";
    photoIn.addEventListener("change", async (e) => {
      const f = e.target.files?.[0];
      if (!f) return;
      try { photoUri = await compressImageFileToDataUrl(f); showBanner("Item photo attached."); }
      catch (err) { showBanner(err.message); }
    });
    photoWrap.append(photoIn); grid.append(photoWrap);

    form.append(grid);
    const actions = el("div", "form-actions");
    const eanBtn = el("button", "btn btn-outline", "Auto EAN-13"); eanBtn.type = "button";
    eanBtn.addEventListener("click", () => { bcIn.value = generateEan13(); });
    const saveBtn = el("button", "btn btn-primary", existing ? "Save Changes & Log History" : "Add Stock Item"); saveBtn.type = "submit";
    const cancelBtn = el("button", "btn btn-outline", "Cancel"); cancelBtn.type = "button";
    cancelBtn.addEventListener("click", () => { state.subView = "list"; render(); });
    actions.append(eanBtn, saveBtn, cancelBtn);
    form.append(actions);

    form.addEventListener("submit", async (e) => {
      e.preventDefault();
      const name = nameIn.value.trim();
      const sku = skuIn.value.trim().toUpperCase();
      const bc = bcIn.value.trim() || sku || generateEan13();
      const office = shopSel.value;
      const buy = Number(buyIn.value || 0);
      const sell = Number(sellIn.value || 0);
      const gst = Number(gstIn.value || 18);
      const minA = Number(minIn.value || 0);
      const qtyVal = roundQty(openOrDeltaIn.value || 0);
      const sup = supIn.value.trim();
      const cat = catSel.value;
      const unit = unitSel.value;

      try {
        if (!existing) {
          const pRef = doc(collection(db, "products"));
          const bpRef = doc(db, "business_products", pRef.id);
          const txRef = doc(collection(db, "stock_transactions"));
          const shopBalances = { [office]: qtyVal };
          await runTransaction(db, async (tx) => {
            tx.set(pRef, {
              name, sku, barcode: bc, hsnCode: hsnIn.value.trim() || "8517",
              category: cat, brand: brandIn.value.trim(), purchasePrice: buy, sellingPrice: sell, wholesalePrice: sell,
              gstRatePercent: gst, openingStock: qtyVal, purchasedStock: 0, salesReturnStock: 0, soldStock: 0,
              damagedStock: 0, supplierReturnStock: 0, adjustmentDelta: 0, currentStock: qtyVal,
              minStockAlert: minA, supplierId: "", supplierName: sup, unit, purchaseDate: dateIn.value || todayIstKey(),
              photoUri, officeId: office, shopBalances, allowNegativeStock: false, active: true,
              createdBy: state.profile.userId, updatedBy: state.profile.userId,
              createdAt: serverTimestamp(), updatedAt: serverTimestamp()
            });
            tx.set(bpRef, {
              name, sku, barcode: bc, hsnCode: hsnIn.value.trim() || "8517", category: cat,
              purchasePrice: buy, sellingPrice: sell, wholesalePrice: sell, gstRatePercent: gst, unit,
              currentStock: qtyVal, minStockThreshold: minA, officeId: office, allowNegativeStock: false,
              updatedBy: state.profile.userId, createdAt: serverTimestamp(), updatedAt: serverTimestamp()
            });
            if (qtyVal > 0) {
              tx.set(txRef, {
                idempotencyKey: txRef.id, productId: pRef.id, productName: name, sku, category: cat, supplierName: sup,
                officeId: office, transactionType: "OPENING", previousQty: 0, qtyAdded: qtyVal, qtyRemoved: 0,
                newQty: qtyVal, unitPrice: buy, referenceNo: `OPEN-${sku}`, referenceDocId: pRef.id,
                dateKey: dateIn.value || todayIstKey(), performedByUid: state.profile.userId,
                performedByName: state.profile.name || "Admin", remarks: "Opening stock entry", createdAt: serverTimestamp()
              });
            }
          });
          showBanner(`Added "${name}" (${sku}) with opening stock ${fmtQty(qtyVal)} ${unit}.`);
        } else {
          const pRef = doc(db, "products", existing.id);
          const bpRef = doc(db, "business_products", existing.id);
          const txRef = doc(collection(db, "stock_transactions"));
          await runTransaction(db, async (tx) => {
            const pSnap = await tx.get(pRef);
            const bpSnap = await tx.get(bpRef);
            if (!pSnap.exists()) throw new Error("Item not found.");
            const d = pSnap.data();
            const prev = calculateAvailableStock(d);
            const nextAdj = roundQty(Number(d.adjustmentDelta || 0) + qtyVal);
            const next = roundQty(prev + qtyVal);
            if (next < 0 && !d.allowNegativeStock) throw new Error(`Stock cannot go negative (${fmtQty(prev)} available).`);
            const balances = { ...(d.shopBalances || {}) };
            if (qtyVal !== 0) balances[office] = roundQty(Number(balances[office] || 0) + qtyVal);
            tx.update(pRef, {
              name, sku, barcode: bc, hsnCode: hsnIn.value.trim() || "8517", category: cat, brand: brandIn.value.trim(),
              purchasePrice: buy, sellingPrice: sell, wholesalePrice: sell, gstRatePercent: gst,
              minStockAlert: minA, supplierName: sup, unit, photoUri, officeId: office,
              adjustmentDelta: nextAdj, currentStock: next, shopBalances: balances,
              updatedBy: state.profile.userId, updatedAt: serverTimestamp()
            });
            if (bpSnap.exists()) {
              tx.update(bpRef, {
                name, sku, barcode: bc, category: cat, purchasePrice: buy, sellingPrice: sell, wholesalePrice: sell,
                gstRatePercent: gst, unit, currentStock: next, minStockThreshold: minA, officeId: office,
                updatedBy: state.profile.userId, updatedAt: serverTimestamp()
              });
            }
            const tType = qtyVal > 0 ? "ADJUSTMENT_ADD" : qtyVal < 0 ? "ADJUSTMENT_REDUCE" : "EDIT_AUDIT";
            tx.set(txRef, {
              idempotencyKey: txRef.id, productId: existing.id, productName: name, sku, category: cat, supplierName: sup,
              officeId: office, transactionType: tType, previousQty: prev,
              qtyAdded: qtyVal > 0 ? qtyVal : 0, qtyRemoved: qtyVal < 0 ? Math.abs(qtyVal) : 0,
              newQty: next, unitPrice: buy, referenceNo: `EDIT-${sku}`, referenceDocId: existing.id,
              dateKey: todayIstKey(), performedByUid: state.profile.userId,
              performedByName: state.profile.name || "Admin",
              remarks: remarksIn?.value.trim() || "Item edited", createdAt: serverTimestamp()
            });
            tx.set(doc(db, "stock_alerts", `edit_${existing.id}_${Date.now()}`.slice(0, 128)), {
              productId: existing.id, productName: name, sku, officeId: office,
              alertType: "STOCK_EDITED", severity: "INFO", currentStock: next, minStockAlert: minA,
              message: `${name} edited by ${state.profile.name || "Admin"}: ${remarksIn?.value.trim() || "Updated details"}`,
              status: "ACTIVE", triggeredByUid: state.profile.userId, triggeredByName: state.profile.name || "Admin",
              acknowledgedBy: "", createdAt: serverTimestamp(), updatedAt: serverTimestamp()
            });
          });
          showBanner(`Updated "${name}" and logged immutable audit history.`);
        }
        state.subView = "list";
        state.editingProductId = null;
        render();
      } catch (err) {
        showBanner(`Error: ${err.message}`);
      }
    });

    card.append(form);
    root.append(card);
  }

  function renderDailyReport(root) {
    const card = el("div", "card");
    card.append(el("h3", "", "Daily Stock Report"));
    const controls = el("div", "form-grid");
    const dateIn = el("input"); dateIn.type = "date"; dateIn.value = state.reportDate;
    dateIn.addEventListener("change", (e) => { state.reportDate = e.target.value; render(); });
    const searchIn = el("input"); searchIn.type = "search"; searchIn.placeholder = "Search item name..."; searchIn.value = state.reportSearch;
    searchIn.addEventListener("input", (e) => { state.reportSearch = e.target.value; render(); });
    const catSel = el("select");
    const cats = ["ALL", ...new Set(state.products.map((p) => p.category).filter(Boolean))];
    for (const c of cats) { const o = el("option", "", c === "ALL" ? "All Categories" : c); o.value = c; if (c === state.reportCategory) o.selected = true; catSel.append(o); }
    catSel.addEventListener("change", (e) => { state.reportCategory = e.target.value; render(); });
    const supSel = el("select");
    const sups = ["ALL", ...new Set(state.products.map((p) => p.supplierName).filter(Boolean))];
    for (const s of sups) { const o = el("option", "", s === "ALL" ? "All Suppliers" : s); o.value = s; if (s === state.reportSupplier) o.selected = true; supSel.append(o); }
    supSel.addEventListener("change", (e) => { state.reportSupplier = e.target.value; render(); });
    controls.append(dateIn, searchIn, catSel, supSel);
    card.append(controls);

    const rows = buildDailyReportRows();
    const btns = el("div", "form-actions");
    btns.style.margin = "10px 0";
    const pdfBtn = el("button", "btn btn-primary", "Export PDF / Print"); pdfBtn.type = "button";
    pdfBtn.addEventListener("click", () => printReportPdf(rows));
    const xlsBtn = el("button", "btn btn-green", "Export Excel (CSV)"); xlsBtn.type = "button";
    xlsBtn.addEventListener("click", () => exportReportCsv(rows));
    btns.append(pdfBtn, xlsBtn);
    if (isAdmin()) {
      const snapBtn = el("button", "btn btn-outline", "Save Cloud Snapshot"); snapBtn.type = "button";
      snapBtn.addEventListener("click", () => saveSnapshots(rows));
      btns.append(snapBtn);
    }
    card.append(btns);

    const tblWrap = el("div");
    tblWrap.style.overflowX = "auto";
    const tbl = el("table");
    tbl.style.cssText = "width:100%;border-collapse:collapse;font-size:12px;";
    const thead = el("thead");
    const htr = el("tr");
    for (const h of ["Item", "Category", "Supplier", "Open", "Purch", "Sold", "S.Ret", "Sup.Ret", "Dmg", "Closing", "Buy Val", "Sell Val", "Status"]) {
      const th = el("th", "", h);
      th.style.cssText = "text-align:left;padding:6px;border-bottom:2px solid #d8e1ef;background:#f3f6fb;";
      htr.append(th);
    }
    thead.append(htr);
    tbl.append(thead);
    const tbody = el("tbody");
    for (const r of rows) {
      const tr = el("tr");
      const vals = [
        `${r.productName} (${r.sku})`, r.category, r.supplierName || "-",
        fmtQty(r.openingStock), fmtQty(r.purchasedQty), fmtQty(r.soldQty),
        fmtQty(r.salesReturnQty), fmtQty(r.supplierReturnQty), fmtQty(r.damagedQty),
        `${fmtQty(r.closingStock)} ${r.unit}`, fmtMoney(r.purchaseValue), fmtMoney(r.sellingValue), r.status
      ];
      for (const v of vals) {
        const td = el("td", "", v);
        td.style.cssText = "padding:6px;border-bottom:1px solid #e9eef7;";
        tr.append(td);
      }
      tbody.append(tr);
    }
    tbl.append(tbody);
    tblWrap.append(tbl);
    card.append(tblWrap);
    root.append(card);
  }

  function renderLedger(root) {
    const card = el("div", "card");
    card.append(el("h3", "", "Stock Movement History (Immutable Ledger)"));
    const search = el("input");
    search.type = "search";
    search.placeholder = "Search item, ref #, type, user...";
    search.value = state.ledgerSearch;
    search.style.marginBottom = "10px";
    search.addEventListener("input", (e) => { state.ledgerSearch = e.target.value; render(); });
    card.append(search);

    const q = state.ledgerSearch.trim().toLowerCase();
    const list = state.transactions.filter((t) =>
      (state.officeFilter === "ALL" || t.officeId === state.officeFilter) &&
      (!q || `${t.productName} ${t.referenceNo} ${t.transactionType} ${t.performedByName}`.toLowerCase().includes(q))
    );
    const stack = el("div", "stack-list");
    if (list.length === 0) stack.append(el("p", "muted", "No stock movement records yet."));
    for (const t of list.slice(0, 150)) {
      const add = Number(t.qtyAdded || 0);
      const rem = Number(t.qtyRemoved || 0);
      const row = el("div", "list-row");
      const left = el("div");
      left.append(
        el("strong", "", `${t.productName} • ${(t.transactionType || "").replace(/_/g, " ")}`),
        el("div", "muted", `${t.dateKey} • ${shopLabel(t.officeId)} • Prev ${fmtQty(t.previousQty)} → New ${fmtQty(t.newQty)} • Ref: ${t.referenceNo || "-"} • By: ${t.performedByName || "-"} • ${t.remarks || ""}`)
      );
      row.append(left, el("span", `pill ${add > 0 ? "pill-green" : rem > 0 ? "pill-red" : ""}`, add > 0 ? `+${fmtQty(add)}` : rem > 0 ? `-${fmtQty(rem)}` : "EDIT"));
      stack.append(row);
    }
    card.append(stack);
    root.append(card);
  }

  function renderTxnForm(root, title, allowedTypes) {
    const card = el("div", "card");
    card.append(el("h3", "", title));
    if (state.products.length === 0) {
      card.append(el("p", "muted", "Add stock items first."));
      root.append(card);
      return;
    }
    const form = el("form", "support-form");
    const grid = el("div", "form-grid");
    const pWrap = el("div"); pWrap.append(el("label", "", "Select Item *"));
    const pSel = el("select");
    for (const p of state.products) {
      const o = el("option", "", `${p.name} (${p.sku}) — ${fmtQty(balanceAtShop(p, state.officeFilter))} ${p.unit}`);
      o.value = p.id; pSel.append(o);
    }
    pWrap.append(pSel); grid.append(pWrap);

    const tWrap = el("div"); tWrap.append(el("label", "", "Transaction Type *"));
    const tSel = el("select");
    for (const t of allowedTypes) { const o = el("option", "", t.replace(/_/g, " ")); o.value = t; tSel.append(o); }
    tWrap.append(tSel); grid.append(tWrap);

    const sWrap = el("div"); sWrap.append(el("label", "", "Shop Location"));
    const sSel = el("select");
    for (const s of DEFAULT_SHOPS) { const o = el("option", "", s.label); o.value = s.id; if (s.id === (state.officeFilter === "ALL" ? "office_1" : state.officeFilter)) o.selected = true; sSel.append(o); }
    sWrap.append(sSel); grid.append(sWrap);

    const qIn = el("input"); qIn.type = "number"; qIn.step = "0.01"; qIn.min = "0.01"; qIn.placeholder = "Quantity *"; qIn.required = true;
    const priceIn = el("input"); priceIn.type = "number"; priceIn.step = "0.01"; priceIn.placeholder = "Unit Price (optional)";
    const refIn = el("input"); refIn.placeholder = "Reference Bill / PO / Note #";
    const supIn = el("input"); supIn.placeholder = "Supplier Name (optional)";
    const remIn = el("input"); remIn.placeholder = "Remarks *"; remIn.required = true;
    grid.append(qIn, priceIn, refIn, supIn, remIn);
    form.append(grid);
    const btn = el("button", "btn btn-primary", "Save Stock Transaction"); btn.type = "submit";
    form.append(btn);
    form.addEventListener("submit", async (e) => {
      e.preventDefault();
      await recordTransaction({
        productId: pSel.value,
        officeId: sSel.value,
        txnType: tSel.value,
        qty: Number(qIn.value || 0),
        unitPrice: priceIn.value ? Number(priceIn.value) : null,
        referenceNo: refIn.value.trim(),
        supplierName: supIn.value.trim(),
        remarks: remIn.value.trim()
      });
    });
    card.append(form);
    root.append(card);
  }

  return {
    subscribe,
    clearSubs,
    render,
    getProducts: () => state.products,
    getActiveAlerts: () => state.alerts.filter((a) => a.status === "ACTIVE"),
    getAvailableStock: (productId, officeId) => {
      const p = state.products.find((x) => x.id === productId);
      return p ? { qty: balanceAtShop(p, officeId || "office_1"), min: Number(p.minStockAlert || 0), unit: p.unit || "Piece" } : null;
    },
    cancelInvoiceAndReverseStock
  };
}
