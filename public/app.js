import { initializeApp } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  addDoc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  query,
  where,
  onSnapshot,
  runTransaction,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-firestore.js";
import { getFunctions, httpsCallable } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-functions.js";
import QRCode from "https://cdn.jsdelivr.net/npm/qrcode@1.5.4/+esm";
import {
  createStockController,
  calculateAvailableStock,
  resolveGstDocStockAction,
  buildStockIdempotencyKey,
  evaluateStockAlert
} from "./stock.js";
import {
  computeChargeEstimate,
  renderChargeBanner,
  createChargeTicketBadge
} from "./chargePolicy.js";
import { startWebPresence, stopWebPresence } from "./web-presence.js";

const DATABASE_ID = "ai-studio-android-highwaye-97ded8f8-df1a-467d-986f-d5589fba4ad3";
const PRIMARY_ADMIN_EMAIL = "admin@anamnetworks.com";
const PUBLIC_TICKETS_URL = "https://tickets.anamnetworks.com";
const DOMAIN_PORTAL_URL = "https://tickets.anamnetworks.com/apk";
const DEFAULT_UPI_ID = "7300100108@ptaxis";
const DEFAULT_UPI_PAYEE = "SYED KHASIM";

function resolveEffectiveUpiId() {
  const raw = String(state.companyConfig?.upiId || "").trim();
  if (!raw || raw.toLowerCase() === "highwayeye@okicici" || raw.toLowerCase() === "anamnetworks@okaxis") {
    return DEFAULT_UPI_ID;
  }
  return raw;
}

function buildUpiPaymentUri(amount, ref, note) {
  const pa = encodeURIComponent(resolveEffectiveUpiId());
  const pn = encodeURIComponent(DEFAULT_UPI_PAYEE);
  const tr = encodeURIComponent(String(ref || "HEN"));
  const tn = encodeURIComponent(String(note || "HIGHWAY EYE NETWORK").slice(0, 80));
  const am = Number(amount || 0);
  return am > 0
    ? `upi://pay?pa=${pa}&pn=${pn}&tr=${tr}&tn=${tn}&am=${am.toFixed(2)}&cu=INR`
    : `upi://pay?pa=${pa}&pn=${pn}&tr=${tr}&tn=${tn}&cu=INR`;
}

function applyRoleNavigationVisibility(profile) {
  const isCust = (profile?.role || "").toUpperCase() === "CUSTOMER";
  const navTabs = $("navTabs");
  if (navTabs) {
    navTabs.classList.toggle("hidden", isCust);
  }
  if (isCust) {
    switchTab("tickets", false);
  }
}

const firebaseConfig = {
  apiKey: "AIzaSyB9pPg_QgXn2Qo0wJbjcfZ312mSbjrA-kw",
  authDomain: "gen-lang-client-0087227699.firebaseapp.com",
  projectId: "gen-lang-client-0087227699",
  storageBucket: "gen-lang-client-0087227699.firebasestorage.app",
  messagingSenderId: "106195162665",
  appId: "1:106195162665:android:cf1dd3b5fa88b8f966ee38"
};

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app, DATABASE_ID);
const functions = getFunctions(app, "us-central1");
const manageCustomerQrFn = httpsCallable(functions, "manageCustomerQr");
const googleProvider = new GoogleAuthProvider();
let stockController = null;

const state = {
  user: null,
  profile: null,
  activeTab: "overview",
  users: [],
  attendance: [],
  staffLocations: [],
  tickets: [],
  products: [],
  movements: [],
  invoices: [],
  cart: [],
  companyConfig: null,
  customerQrDirectory: [],
  activeCustomerQr: null,
  activeCustomerQrMode: "raise",
  ticketGps: { captured: false, lat: 0, lng: 0 },
  freeServiceChecked: false,
  unsubs: [],
  map: null,
  mapLayerGroup: null
};

const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

function showBanner(msg) {
  const banner = $("feedbackBanner");
  if (!banner) return;
  banner.textContent = msg;
  banner.classList.remove("hidden");
  clearTimeout(showBanner._timer);
  showBanner._timer = setTimeout(() => banner.classList.add("hidden"), 4500);
}

function resolveTabFromPath() {
  const host = (window.location.hostname || "").toLowerCase();
  const path = window.location.pathname.toLowerCase();
  const tabParam = (new URLSearchParams(window.location.search).get("tab") || "").trim().toLowerCase();
  if (["overview", "map", "attendance", "tickets", "barcode", "billing"].includes(tabParam)) {
    return tabParam;
  }
  if (path.includes("barcode") || path.includes("material")) return "barcode";
  if (path.includes("bill") || path.includes("invoice")) return "billing";
  if (path.includes("ticket") || path.includes("service") || path.includes("support")) return "tickets";
  if (path.includes("attendance") || path.includes("duty")) return "attendance";
  if (path.includes("stock")) return "stock";
  if (path.includes("map")) return "map";
  if (host === "tickets.anamnetworks.com" && (path === "/" || path === "/index.html" || path === "" || path === "/public/" || path === "/public/index.html")) {
    return "tickets";
  }
  return "overview";
}

const TAB_PATHS = {
  overview: "/apk",
  map: "/map",
  attendance: "/attendance",
  tickets: "/support",
  barcode: "/barcode",
  stock: "/stock",
  billing: "/bill"
};

function resolveQrTargetPayload(selection) {
  return selection || DOMAIN_PORTAL_URL;
}

function renderPortalQr(selection) {
  const selected = selection ?? $("qrRouteSelect")?.value ?? DOMAIN_PORTAL_URL;
  const target = resolveQrTargetPayload(selected);
  const qrCanvas = $("portalQrCanvas");
  const caption = $("qrCaptionUrl");
  if (caption) {
    caption.textContent = target;
  }
  if (qrCanvas) {
    QRCode.toCanvas(qrCanvas, target, { width: 164, margin: 1 }, () => {});
  }
}

function switchTab(tabKey, syncHistory = true) {
  const isCust = (state.profile?.role || "").toUpperCase() === "CUSTOMER";
  const effectiveTab = isCust ? "tickets" : tabKey;
  state.activeTab = effectiveTab;
  document.querySelectorAll(".tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === effectiveTab);
  });
  document.querySelectorAll(".tab-panel").forEach((panel) => {
    panel.classList.toggle("hidden", panel.id !== `tab-${effectiveTab}`);
  });
  if (syncHistory && window.history?.replaceState && TAB_PATHS[tabKey]) {
    try {
      const curPath = window.location.pathname.toLowerCase();
      if (curPath.startsWith("/public/")) {
        window.history.replaceState(null, "", `/public/index.html?tab=${encodeURIComponent(effectiveTab)}`);
      } else {
        const targetPath = (tabKey === "tickets" && curPath.includes("ticket")) ? "/ticket" : TAB_PATHS[tabKey];
        window.history.replaceState(null, "", targetPath);
      }
    } catch {
      // ignore sandboxed origin history restrictions
    }
  }
  if (tabKey === "map") {
    ensureMapInitialized();
    renderMapMarkers();
  }
}

function round2(n) {
  return Math.round(Number(n || 0) * 100) / 100;
}

function computeEan13CheckDigit(twelveDigits) {
  const clean = String(twelveDigits).replace(/\D/g, "").padStart(12, "0").slice(-12);
  let sum = 0;
  for (let i = 0; i < 12; i++) {
    const d = Number(clean[i]);
    sum += i % 2 === 0 ? d : d * 3;
  }
  return (10 - (sum % 10)) % 10;
}

function generateEan13(seed = Date.now()) {
  const body9 = String(Math.abs(seed) % 1000000000).padStart(9, "0");
  const twelve = `890${body9}`;
  return `${twelve}${computeEan13CheckDigit(twelve)}`;
}

function isValidEan13(code) {
  const c = String(code || "").trim();
  if (!/^\d{13}$/.test(c)) return false;
  return Number(c[12]) === computeEan13CheckDigit(c.slice(0, 12));
}

function renderBarcodeSvg(svgEl, code) {
  const clean = String(code || "").trim();
  if (!clean || !window.JsBarcode) return;
  try {
    window.JsBarcode(svgEl, clean, {
      format: isValidEan13(clean) ? "EAN13" : "CODE128",
      width: 1.8,
      height: 48,
      displayValue: true,
      fontSize: 12,
      margin: 4
    });
  } catch {
    try {
      window.JsBarcode(svgEl, clean, { format: "CODE128", width: 1.6, height: 48, displayValue: true });
    } catch {
      // ignore unencodable custom strings
    }
  }
}

async function checkApkStatus() {
  const notice = $("apkStatusNotice");
  const dlBtn = $("downloadApkBtn");
  try {
    const metaResp = await fetch("./apk/version.json", { cache: "no-store" });
    const meta = metaResp.ok ? await metaResp.json() : null;
    const head = await fetch("./apk/highway-eye.apk", { method: "HEAD", cache: "no-store" });
    if (head.ok) {
      const bytes = Number(head.headers.get("content-length") || 0);
      const mb = bytes > 0 ? ` • ${(bytes / (1024 * 1024)).toFixed(1)} MB` : "";
      notice.textContent = `APK Ready for Download (v${meta?.versionName || "1.0"}${mb}) • Package ${meta?.packageName || "com.aistudio.highwayeye.xkmqvp"}`;
    } else {
      dlBtn.addEventListener("click", (ev) => {
        ev.preventDefault();
        showBanner("Copy app-debug.apk to public/apk/highway-eye.apk and run firebase deploy --only hosting.");
      });
      notice.textContent = "Website active. Place built APK at public/apk/highway-eye.apk before hosting deploy to enable direct browser download.";
    }
  } catch {
    notice.textContent = `Domain portal ready (${PUBLIC_TICKETS_URL}).`;
  }
}

function clearSubscriptions() {
  state.unsubs.forEach((fn) => {
    try { fn(); } catch {}
  });
  state.unsubs = [];
  stockController?.clearSubs();
}

async function resolveProfile(user) {
  const ref = doc(db, "users", user.uid);
  const snap = await getDoc(ref);
  if (snap.exists()) {
    return { id: snap.id, ...snap.data() };
  }
  const rawEmail = (user.email || "").trim().toLowerCase();
  const phone = (user.phoneNumber || "").trim().slice(0, 30);
  const email = rawEmail || `${user.uid.slice(0, 12).toLowerCase()}@phone.anamnetworks.local`;
  let role = "CUSTOMER";
  let empId = `CUST-${user.uid.slice(0, 5).toUpperCase()}`;
  let name = (user.displayName || "").trim() || (phone ? `Customer ${phone.slice(-4)}` : "Highway Eye User");

  if (rawEmail && user.emailVerified && rawEmail === PRIMARY_ADMIN_EMAIL) {
    role = "ADMIN";
    empId = "ADM-01";
  } else if (rawEmail && user.emailVerified && rawEmail.endsWith("@gmail.com")) {
    try {
      const regSnap = await getDoc(doc(db, "staff_registry", rawEmail));
      if (regSnap.exists() && regSnap.data().active) {
        role = "STAFF";
        empId = regSnap.data().employeeId || `EMP-${user.uid.slice(0, 4).toUpperCase()}`;
        name = regSnap.data().name || name;
      }
    } catch (regErr) {
      console.warn("staff_registry lookup skipped:", regErr);
    }
  }

  const profileData = {
    userId: user.uid,
    name: name.slice(0, 100),
    email: email.slice(0, 150),
    phone,
    role,
    active: true,
    employeeId: empId,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  await setDoc(ref, profileData);
  return { id: user.uid, ...profileData };
}

function subscribeLiveData(profile) {
  clearSubscriptions();
  const uid = profile.userId;
  const role = (profile.role || "CUSTOMER").toUpperCase();

  const handleErr = (label) => (err) => {
    console.warn(label, err);
  };

  state.unsubs.push(onSnapshot(doc(db, "app_settings", "company_config"), (snap) => {
    state.companyConfig = snap.exists() ? snap.data() : null;
    renderTickets();
  }, handleErr("company_config")));

  if (role === "ADMIN") {
    state.unsubs.push(onSnapshot(collection(db, "users"), (snap) => {
      state.users = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("users")));
    state.unsubs.push(onSnapshot(collection(db, "attendance"), (snap) => {
      state.attendance = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("attendance")));
    state.unsubs.push(onSnapshot(collection(db, "staff_locations"), (snap) => {
      state.staffLocations = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderMapMarkers();
      renderOverview();
    }, handleErr("staff_locations")));
    state.unsubs.push(onSnapshot(collection(db, "service_tickets"), (snap) => {
      state.tickets = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("service_tickets")));
    state.unsubs.push(onSnapshot(collection(db, "gst_documents"), (snap) => {
      state.invoices = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("gst_documents")));
    refreshAdminCustomerQrDirectory();
  } else if (role === "STAFF") {
    state.unsubs.push(onSnapshot(query(collection(db, "attendance"), where("userId", "==", uid)), (snap) => {
      state.attendance = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("attendance")));
    state.unsubs.push(onSnapshot(query(collection(db, "staff_locations"), where("userId", "==", uid)), (snap) => {
      state.staffLocations = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderMapMarkers();
      renderOverview();
    }, handleErr("staff_locations")));
    state.unsubs.push(onSnapshot(query(collection(db, "service_tickets"), where("assignedStaffUid", "==", uid)), (snap) => {
      state.tickets = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("service_tickets")));
    state.unsubs.push(onSnapshot(query(collection(db, "gst_documents"), where("createdBy", "==", uid)), (snap) => {
      state.invoices = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("gst_documents")));
  } else {
    state.unsubs.push(onSnapshot(query(collection(db, "service_tickets"), where("customerUid", "==", uid)), (snap) => {
      state.tickets = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("service_tickets_uid")));

    state.unsubs.push(onSnapshot(
      query(collection(db, "gst_documents"), where("partyUid", "==", uid), where("status", "==", "FINALIZED")),
      (snap) => {
        state.invoices = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      handleErr("gst_documents")
    ));
  }

  if (role === "ADMIN" || role === "STAFF") {
    state.unsubs.push(onSnapshot(collection(db, "business_products"), (snap) => {
      state.products = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("business_products")));
    state.unsubs.push(onSnapshot(collection(db, "stock_movements"), (snap) => {
      state.movements = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      renderAll();
    }, handleErr("stock_movements")));
    stockController?.subscribe(profile);
  }
}

function computeEmployeeHoldings() {
  const byProd = new Map(state.products.map((p) => [p.id, p]));
  const map = new Map();
  for (const mv of state.movements) {
    const ref = String(mv.referenceNo || "").trim();
    const sign = ref.startsWith("EMP_ISSUE:") ? 1 : (ref.startsWith("EMP_RETURN:") || ref.startsWith("EMP_USE:")) ? -1 : 0;
    if (sign === 0) continue;
    const parts = ref.slice(ref.indexOf(":") + 1).split("|");
    const empId = parts[0] || "";
    const staffUid = parts[1] || empId;
    const staffName = parts[2] || empId;
    if (!staffUid) continue;
    const key = `${staffUid}__${mv.productId}`;
    const cur = map.get(key) || {
      staffUid,
      staffEmpId: empId,
      staffName,
      productId: mv.productId,
      productName: byProd.get(mv.productId)?.name || mv.productName || "Item",
      barcode: byProd.get(mv.productId)?.barcode || byProd.get(mv.productId)?.sku || "",
      unit: byProd.get(mv.productId)?.unit || "Nos",
      qty: 0
    };
    cur.qty = round2(cur.qty + sign * Math.abs(Number(mv.qtyDelta || 0)));
    map.set(key, cur);
  }
  return [...map.values()].filter((x) => x.qty > 0.001);
}

function renderOverview() {
  const wrap = $("overviewMetrics");
  if (!wrap) return;
  wrap.replaceChildren();
  const checkedInCount = state.attendance.filter((a) => a.status === "CHECKED_IN").length;
  const openTickets = state.tickets.filter((t) => t.status !== "COMPLETED").length;
  const items = [
    ["Live Tracked Staff", state.staffLocations.length],
    ["Active Shifts", checkedInCount],
    ["Open Service Tickets", openTickets],
    ["Barcode Catalog Items", state.products.length],
    ["Invoices", state.invoices.length]
  ];
  for (const [label, val] of items) {
    const card = el("div", "metric-card");
    card.append(el("div", "metric-val", val), el("div", "metric-label", label));
    wrap.append(card);
  }
}

function ensureMapInitialized() {
  if (state.map || !window.L) return;
  // Default to Medak HQ (Telangana) instead of New Delhi until browser GPS resolves
  state.map = window.L.map("osmMap").setView([18.0453, 78.2608], 12);
  window.L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution: "© OpenStreetMap contributors"
  }).addTo(state.map);
  state.mapLayerGroup = window.L.layerGroup().addTo(state.map);
  if (navigator.geolocation) {
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const lat = pos.coords.latitude;
        const lng = pos.coords.longitude;
        state.myLocation = [lat, lng];
        if (state.map) {
          state.map.setView([lat, lng], 14);
          if (state.myLocationMarker) {
            state.map.removeLayer(state.myLocationMarker);
          }
          state.myLocationMarker = window.L.circleMarker([lat, lng], {
            radius: 9,
            color: "#003399",
            fillColor: "#1e88e5",
            fillOpacity: 0.9,
            weight: 3
          }).addTo(state.map).bindPopup("My Current Location");
        }
      },
      () => {},
      { enableHighAccuracy: true, timeout: 8000, maximumAge: 60000 }
    );
  }
  setTimeout(() => state.map.invalidateSize(), 150);
}

function renderMapMarkers() {
  if (!state.map || !state.mapLayerGroup || !window.L) return;
  state.mapLayerGroup.clearLayers();
  const points = [];
  for (const loc of state.staffLocations) {
    if (loc.latitude && loc.longitude) {
      const m = window.L.marker([loc.latitude, loc.longitude]).addTo(state.mapLayerGroup);
      m.bindPopup(`${loc.employeeName || "Staff"} (${loc.employeeId || ""}) • ${Math.round(loc.speedKmh || 0)} km/h`);
      points.push([loc.latitude, loc.longitude]);
    }
  }
  for (const t of state.tickets) {
    const lat = Number(t.latitude || 0);
    const lng = Number(t.longitude || 0);
    if (lat !== 0 || lng !== 0) {
      const c = window.L.circleMarker([lat, lng], { radius: 8, color: "#ff9933", fillColor: "#ff9933", fillOpacity: 0.7 }).addTo(state.mapLayerGroup);
      const wrap = document.createElement("div");
      const titleEl = document.createElement("strong");
      titleEl.textContent = `${t.ticketNumber || "Ticket"} • ${t.customerName || "Customer"}`;
      const descEl = document.createElement("div");
      descEl.textContent = `${t.category || ""} • ${t.address || ""}`;
      const navAnchor = document.createElement("a");
      navAnchor.href = `https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}`;
      navAnchor.target = "_blank";
      navAnchor.rel = "noopener noreferrer";
      navAnchor.textContent = "Navigate Customer Location";
      navAnchor.style.cssText = "display:inline-block;margin-top:6px;font-weight:700;color:#138808;";
      wrap.append(titleEl, descEl, navAnchor);
      c.bindPopup(wrap);
      points.push([lat, lng]);
    }
  }
  if (points.length > 0) {
    state.map.fitBounds(points, { padding: [32, 32], maxZoom: 15 });
  }
}

function renderAttendance() {
  const list = $("attendanceList");
  const pill = $("attendanceCountPill");
  if (!list || !pill) return;
  pill.textContent = `${state.attendance.length} records`;
  list.replaceChildren();
  const sorted = [...state.attendance].sort((a, b) => (b.checkInTimeMs || 0) - (a.checkInTimeMs || 0));
  if (sorted.length === 0) {
    list.append(el("p", "muted", "No attendance records loaded."));
    return;
  }
  const isAdmin = state.profile?.role === "ADMIN";
  for (const rec of sorted.slice(0, 40)) {
    const row = el("div", "list-row");
    const left = el("div");
    left.append(
      el("strong", "", `${rec.employeeName || rec.employeeId || "Staff"} (${rec.dateKey || ""})`),
      el("div", "muted", `${rec.status || ""} • ${rec.locationType || ""} • ${rec.checkInAddress || ""}`)
    );
    const right = el("div", "form-actions");
    const isApproved = rec.approvalStatus === "APPROVED";
    const badge = el("span", `pill ${isApproved ? "pill-green" : "pill-amber"}`, rec.approvalStatus || "PENDING");
    right.append(badge);
    if (isAdmin && !isApproved) {
      const btn = el("button", "btn btn-primary", "Approve");
      btn.type = "button";
      btn.addEventListener("click", async () => {
        try {
          await updateDoc(doc(db, "attendance", rec.id), {
            approvalStatus: "APPROVED",
            approvedBy: state.profile.name,
            approvedAtMs: Date.now(),
            updatedAt: serverTimestamp()
          });
          showBanner(`Approved attendance for ${rec.employeeName}.`);
        } catch (err) {
          showBanner(err.message || "Approval failed.");
        }
      });
      right.append(btn);
    }
    row.append(left, right);
    list.append(row);
  }
}

async function refreshAdminCustomerQrDirectory() {
  if (!state.profile || (state.profile.role || "").toUpperCase() !== "ADMIN") return;
  try {
    const res = await manageCustomerQrFn({ action: "LIST_CUSTOMERS" });
    state.customerQrDirectory = Array.isArray(res.data?.customers) ? res.data.customers : [];
    renderAdminCustomerQrDirectory();
  } catch (err) {
    console.warn("Customer QR directory load skipped:", err?.message || err);
  }
}

function resolveActiveCustomerQrTarget(data, mode = state.activeCustomerQrMode) {
  if (!data) return "";
  if (mode === "status") {
    if (data.statusQrUrl) return data.statusQrUrl;
    if (data.qrUrl) {
      const sep = data.qrUrl.includes("?") ? "&" : "?";
      return `${data.qrUrl}${sep}view=status`;
    }
    return "https://tickets.anamnetworks.com/customer.html?view=status";
  }
  return data.qrUrl || "https://tickets.anamnetworks.com/customer.html?view=raise";
}

function showAdminCustomerQrPreview(data, mode = state.activeCustomerQrMode) {
  state.activeCustomerQr = data;
  state.activeCustomerQrMode = mode === "status" ? "status" : "raise";
  const box = $("adminCustQrPreviewBox");
  const canvas = $("adminCustQrCanvas");
  const title = $("adminCustQrTitle");
  const meta = $("adminCustQrMeta");
  const openLink = $("openCustQrPortalLink");
  const targetUrl = resolveActiveCustomerQrTarget(data, state.activeCustomerQrMode);
  if (!box || !canvas || !targetUrl) return;

  $("custQrModeRaiseBtn")?.classList.toggle("active", state.activeCustomerQrMode !== "status");
  $("custQrModeStatusBtn")?.classList.toggle("active", state.activeCustomerQrMode === "status");
  box.classList.remove("hidden");

  const label = state.activeCustomerQrMode === "status" ? "Ticket Status Check QR" : "Customer Web Ticket QR";
  if (title) title.textContent = `${label} — ${data.name} (${data.customerId})`;
  if (meta) {
    meta.textContent = `Mobile: ${data.maskedMobile || data.mobile || "OTP Verified"} • Service ID: ${data.serviceId || "N/A"} • ${targetUrl}`;
  }
  if (openLink) openLink.href = targetUrl;
  QRCode.toCanvas(canvas, targetUrl, { width: 180, margin: 1 }, () => {});
}

function printActiveCustomerQrCard() {
  const data = state.activeCustomerQr;
  const canvas = $("adminCustQrCanvas");
  if (!data || !canvas) return;
  const isStatus = state.activeCustomerQrMode === "status";
  const imgUrl = canvas.toDataURL("image/png");
  const win = window.open("", "_blank", "width=520,height=680");
  if (!win) {
    showBanner("Allow popups to print the Customer QR Card.");
    return;
  }
  const docHtml = win.document;
  docHtml.open();
  docHtml.write(`<!doctype html><html><head><title>Customer Support QR - ${data.customerId}</title></head><body></body></html>`);
  docHtml.close();

  const card = docHtml.createElement("div");
  card.style.cssText = "font-family:sans-serif;max-width:360px;margin:24px auto;padding:20px;border:2px solid #142c50;border-radius:16px;text-align:center;";
  const h2 = docHtml.createElement("h2");
  h2.textContent = "HIGHWAY EYE NETWORK";
  h2.style.cssText = "margin:0 0 4px;color:#142c50;";
  const sub = docHtml.createElement("p");
  sub.textContent = isStatus
    ? "Scan QR & verify Mobile OTP to check live Ticket Status"
    : "Scan QR & verify Mobile OTP to raise web ticket or check status";
  sub.style.cssText = "margin:0 0 14px;color:#4a5568;font-size:13px;";
  const img = docHtml.createElement("img");
  img.src = imgUrl;
  img.style.cssText = "width:210px;height:210px;border:1px solid #d8e1ef;border-radius:12px;";
  const cust = docHtml.createElement("h3");
  cust.textContent = data.name || "Customer";
  cust.style.cssText = "margin:12px 0 4px;color:#142c50;";
  const details = docHtml.createElement("p");
  details.textContent = `Customer ID: ${data.customerId} • Service ID: ${data.serviceId || "N/A"}`;
  details.style.cssText = "margin:0 0 6px;font-size:13px;color:#162033;";
  const portalHint = docHtml.createElement("p");
  portalHint.textContent = isStatus ? "Ticket Status Check • tickets.anamnetworks.com" : "Web Ticket Portal • tickets.anamnetworks.com";
  portalHint.style.cssText = "margin:0;font-weight:700;color:#138808;font-size:13px;";

  card.append(h2, sub, img, cust, details, portalHint);
  docHtml.body.append(card);
  setTimeout(() => win.print(), 250);
}

function renderAdminCustomerQrDirectory() {
  const isAdmin = (state.profile?.role || "").toUpperCase() === "ADMIN";
  const card = $("adminCustomerQrCard");
  if (card) card.classList.toggle("hidden", !isAdmin);
  if (!isAdmin) return;

  const pill = $("adminCustomerQrCountPill");
  if (pill) pill.textContent = `${state.customerQrDirectory.length} customers`;

  const list = $("adminCustomerQrList");
  if (!list) return;
  list.replaceChildren();

  if (state.customerQrDirectory.length === 0) {
    list.append(el("p", "muted", "No registered QR customers yet. Add a customer above to generate their unique QR."));
    return;
  }

  for (const c of state.customerQrDirectory.slice(0, 40)) {
    const row = el("div", "list-row");
    const left = el("div");
    left.append(
      el("strong", "", `${c.name} (${c.customerId})`),
      el("div", "muted", `Mobile: ${c.maskedMobile || c.mobile || "N/A"} • Service ID: ${c.serviceId || "N/A"} • ${c.address || ""}`)
    );
    const right = el("div", "form-actions");
    const isActive = c.qrStatus === "ACTIVE";
    right.append(el("span", `pill ${isActive ? "pill-green" : "pill-red"}`, `QR ${c.qrStatus || "NONE"}`));

    const regenBtn = el("button", "btn btn-outline", isActive ? "Regenerate QR" : "Activate QR");
    regenBtn.type = "button";
    regenBtn.addEventListener("click", async () => {
      try {
        const res = await manageCustomerQrFn({ action: "REGENERATE_QR", customerDocId: c.docId });
        showAdminCustomerQrPreview({ ...res.data, serviceId: c.serviceId });
        showBanner(`Generated new QR for ${c.name}. Prior QR invalidated.`);
        refreshAdminCustomerQrDirectory();
      } catch (err) {
        showBanner(err?.message || "Failed to regenerate QR.");
      }
    });
    right.append(regenBtn);

    if (isActive) {
      const revokeBtn = el("button", "btn btn-outline", "Deactivate");
      revokeBtn.type = "button";
      revokeBtn.addEventListener("click", async () => {
        try {
          await manageCustomerQrFn({ action: "DEACTIVATE_QR", customerDocId: c.docId });
          showBanner(`Deactivated QR for ${c.name}.`);
          refreshAdminCustomerQrDirectory();
        } catch (err) {
          showBanner(err?.message || "Failed to deactivate QR.");
        }
      });
      right.append(revokeBtn);
    }

    row.append(left, right);
    list.append(row);
  }
}

function renderTickets() {
  renderAdminCustomerQrDirectory();
  const list = $("ticketsList");
  const pill = $("ticketsCountPill");
  if (!list || !pill) return;

  if (state.profile) {
    const nameEl = $("ticketCustomerNameInput");
    const phoneEl = $("ticketPhoneInput");
    if (nameEl && !nameEl.value.trim()) nameEl.value = state.profile.name || "";
    if (phoneEl && !phoneEl.value.trim() && state.profile.phone) phoneEl.value = state.profile.phone;
  }

  pill.textContent = `${state.tickets.length} tickets`;
  list.replaceChildren();
  const sorted = [...state.tickets].sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
  if (sorted.length === 0) {
    list.append(el("p", "muted", state.profile ? "No service tickets available." : "Submit the form above (Google Sign-In required) or sign in to view live tickets."));
    return;
  }
  const role = state.profile?.role || "";
  for (const t of sorted.slice(0, 40)) {
    const prioRaw = String(t.priority || "MEDIUM").toUpperCase();
    const isUrgent = prioRaw === "URGENT" || String(t.status || "").toUpperCase() === "URGENT";
    const row = el("div", isUrgent ? "list-row ticket-urgent-highlight" : "list-row");
    const left = el("div");
    const mobilePart = t.customerMobile ? ` • ${t.customerMobile}` : "";
    const servicePart = t.serviceId ? ` • Service ID: ${t.serviceId}` : "";
    const channelPart = t.sourceChannel && t.sourceChannel !== "APK" ? ` • VIA ${t.sourceChannel}` : "";
    const dailyPhotos = Array.isArray(t.dailyWorkPhotoUris) ? t.dailyWorkPhotoUris.length : 0;
    const dailyLogs = Array.isArray(t.dailyWorkLogs) ? t.dailyWorkLogs : [];
    const dailySummary = dailyPhotos > 0 || dailyLogs.length > 0
      ? ` • Daily Photos: ${dailyPhotos}${dailyLogs.length ? ` (${dailyLogs[dailyLogs.length - 1]})` : ""}`
      : "";
    const remarksPart = t.resolutionRemarks ? ` • Required Materials / Remarks: ${t.resolutionRemarks}` : "";
    const doneWorkPart = t.completionNotes ? ` • Done Work: ${t.completionNotes}` : "";
    const linkedInv = state.invoices.find((inv) => inv.linkedTicketId === t.id);
    const invSummary = linkedInv
      ? ` • Invoice ${linkedInv.docNumber}: ₹${Number(linkedInv.grandTotal || 0).toFixed(2)} (Pay UPI: ${resolveEffectiveUpiId()})`
      : "";
    const hasGps = Number(t.latitude || 0) !== 0 || Number(t.longitude || 0) !== 0;
    const gpsPart = hasGps ? ` • GPS: ${Number(t.latitude).toFixed(5)}, ${Number(t.longitude).toFixed(5)}` : "";
    const reachLabel = String(t.preferredAppointmentTime || "").trim();
    const reachPart = reachLabel ? ` • Tech Reaching: ${reachLabel}` : "";
    if (isUrgent) {
      left.append(el("div", "urgent-priority-banner", "URGENT PRIORITY • IMMEDIATE ATTENTION"));
    }
    const chargeEst = computeChargeEstimate(
      t.category,
      t.latitude,
      t.longitude,
      Boolean(t.freeServiceApplied)
    );
    left.append(
      el("strong", "", `${t.ticketNumber || t.id} • ${t.customerName || "Customer"}${mobilePart}${servicePart}`),
      el("div", "muted", `${t.category || ""} — ${t.address || ""} (${t.description || ""})${reachPart}${gpsPart}${channelPart}${dailySummary}${remarksPart}${doneWorkPart}${invSummary}`),
      createChargeTicketBadge(chargeEst)
    );
    const right = el("div", "form-actions");
    const prioClass =
      prioRaw === "URGENT"
        ? "pill-urgent"
        : prioRaw === "HIGH"
          ? "pill-high"
          : prioRaw === "LOW"
            ? "pill-low"
            : "pill-medium";
    const prioLabel = prioRaw === "NORMAL" ? "MEDIUM" : prioRaw;
    right.append(el("span", `pill ${prioClass}`, prioLabel));
    const statusClass = t.status === "CLOSED" ? "pill-green" : (t.status === "OPEN" ? "pill-open" : "pill-amber");
    right.append(el("span", `pill ${statusClass}`, String(t.status || "NEW").replaceAll("_", " ")));

    if ((role === "ADMIN" || role === "STAFF") && hasGps) {
      const navLink = el("a", "btn btn-navigate", "Navigate Customer");
      navLink.href = `https://www.google.com/maps/dir/?api=1&destination=${Number(t.latitude)},${Number(t.longitude)}`;
      navLink.target = "_blank";
      navLink.rel = "noopener noreferrer";
      right.append(navLink);

      const mapFocusBtn = el("button", "btn btn-outline", "Map Pin");
      mapFocusBtn.type = "button";
      mapFocusBtn.addEventListener("click", () => {
        switchTab("overview");
        ensureMapInitialized();
        renderMapMarkers();
        if (state.map) {
          state.map.setView([Number(t.latitude), Number(t.longitude)], 16);
        }
      });
      right.append(mapFocusBtn);
    }

    if (role === "ADMIN" || role === "STAFF") {
      const phoneDigits = String(t.whatsappSenderPhone || t.customerMobile || "").replace(/[^\d]/g, "");
      const waTarget = phoneDigits.length === 10 ? `91${phoneDigits}` : phoneDigits;
      const statusCheckUrl = `https://tickets.anamnetworks.com/customer.html?view=status&tid=${encodeURIComponent(t.ticketNumber || t.id)}`;
      const waText = `HIGHWAY EYE NETWORK — Ticket ${t.ticketNumber || t.id} (${String(t.status || "OPEN").replaceAll("_", " ")}). Daily Photos: ${dailyPhotos}. Check status: ${statusCheckUrl}`;
      const waLink = el("a", "btn btn-ghost", "WA");
      waLink.href = waTarget.length >= 8
        ? `https://wa.me/${waTarget}?text=${encodeURIComponent(waText)}`
        : `https://wa.me/?text=${encodeURIComponent(waText)}`;
      waLink.target = "_blank";
      waLink.rel = "noopener noreferrer";
      right.append(waLink);

      if (role === "ADMIN") {
        const statusQrBtn = el("button", "btn btn-outline", "Status QR");
        statusQrBtn.type = "button";
        statusQrBtn.addEventListener("click", () => {
          showAdminCustomerQrPreview({
            name: t.customerName || "Customer",
            customerId: t.ticketNumber || t.customerId || t.id,
            maskedMobile: t.customerMobile || "Registered Mobile",
            serviceId: t.serviceId || "",
            qrUrl: `https://tickets.anamnetworks.com/customer.html?view=raise`,
            statusQrUrl: statusCheckUrl
          }, "status");
          $("adminCustQrPreviewBox")?.scrollIntoView({ behavior: "smooth", block: "center" });
        });
        right.append(statusQrBtn);
      }
    }

    if (role === "ADMIN" && t.status !== "CLOSED") {
      const reachBtn = el("button", "btn btn-outline", "Reach Time");
      reachBtn.type = "button";
      reachBtn.addEventListener("click", async () => {
        const currentReach = String(t.preferredAppointmentTime || "").trim();
        const nextReach = window.prompt(
          `Set technician reaching date & time for ${t.ticketNumber || t.id}\nExample: 20 Dec 2026, 02:30 PM`,
          currentReach
        );
        if (nextReach === null) return;
        const trimmed = nextReach.trim().slice(0, 80);
        if (!trimmed) {
          showBanner("Enter a valid reaching date and time.");
          return;
        }
        try {
          await updateDoc(doc(db, "service_tickets", t.id), {
            preferredAppointmentTime: trimmed,
            updatedAt: serverTimestamp()
          });
          showBanner(`Technician reaching time updated to ${trimmed} for ${t.ticketNumber || t.id}.`);
        } catch (err) {
          showBanner(err?.message || "Unable to update reaching date & time.");
        }
      });
      right.append(reachBtn);

      const resolveBtn = el("button", "btn btn-green", "Resolve");
      resolveBtn.type = "button";
      resolveBtn.addEventListener("click", async () => {
        const ok = window.confirm(`Close Ticket (${t.customerName || t.ticketNumber})\nMark '${t.category}' issue as RESOLVED?`);
        if (!ok) return;
        try {
          await updateDoc(doc(db, "service_tickets", t.id), {
            status: "CLOSED",
            adminApprovalStatus: "APPROVED",
            adminApprovedBy: state.profile.userId,
            completionNotes: t.completionNotes || "Resolved via Admin Web Portal (tickets.anamnetworks.com)",
            completedAtMs: Date.now(),
            updatedAt: serverTimestamp()
          });
          showBanner(`Ticket ${t.ticketNumber} marked RESOLVED.`);
        } catch (err) {
          showBanner(err.message || "Unable to resolve ticket.");
        }
      });
      right.append(resolveBtn);
    }

    row.append(left, right);
    list.append(row);
  }
}

function renderProductsAndHoldings() {
  const isAdmin = state.profile?.role === "ADMIN";
  $("adminCreateBarcodeCard")?.classList.toggle("hidden", !isAdmin);
  $("productsCountPill").textContent = `${state.products.length} items`;

  const holdingsList = $("employeeHoldingsList");
  holdingsList.replaceChildren();
  const holdings = computeEmployeeHoldings();
  if (holdings.length === 0) {
    holdingsList.append(el("p", "muted", "No employee material balances issued via barcode yet."));
  } else {
    for (const h of holdings) {
      const row = el("div", "list-row");
      const left = el("div");
      left.append(
        el("strong", "", `${h.staffName} (${h.staffEmpId}) • ${h.productName}`),
        el("div", "muted", `Barcode: ${h.barcode}`)
      );
      row.append(left, el("span", "pill pill-green", `Held: ${h.qty} ${h.unit}`));
      holdingsList.append(row);
    }
  }

  const grid = $("productsList");
  grid.replaceChildren();
  if (state.products.length === 0) {
    grid.append(el("p", "muted", "No barcode items in catalog yet."));
    return;
  }
  for (const prod of state.products) {
    const card = el("div", "product-card");
    const code = prod.barcode || prod.sku;
    card.append(
      el("strong", "", prod.name),
      el("div", "muted", `SKU: ${prod.sku} • Stock: ${prod.currentStock} ${prod.unit} • ₹${Number(prod.sellingPrice || 0).toFixed(2)} (+${prod.gstRatePercent || 0}% GST)`)
    );
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", "barcode-svg");
    card.append(svg);
    renderBarcodeSvg(svg, code);

    const actions = el("div", "form-actions");
    const issueBtn = el("button", "btn btn-outline", "Issue to Staff");
    issueBtn.type = "button";
    issueBtn.addEventListener("click", () => issueMaterialToSelfOrStaff(prod, 1));
    const billBtn = el("button", "btn btn-primary", "Add to Bill");
    billBtn.type = "button";
    billBtn.addEventListener("click", () => {
      addProductToCart(prod);
      switchTab("billing");
    });
    actions.append(issueBtn, billBtn);
    card.append(actions);
    grid.append(card);
  }
}

async function issueMaterialToSelfOrStaff(prod, qty) {
  if (!state.profile) return;
  try {
    await runTransaction(db, async (tx) => {
      const pRef = doc(db, "business_products", prod.id);
      const pSnap = await tx.get(pRef);
      const cur = Number(pSnap.data()?.currentStock || 0);
      const allowNeg = Boolean(pSnap.data()?.allowNegativeStock);
      const next = round2(cur - qty);
      if (next < 0 && !allowNeg) throw new Error(`Insufficient stock for ${prod.name}.`);
      tx.update(pRef, {
        currentStock: next,
        updatedBy: state.profile.userId,
        updatedAt: serverTimestamp()
      });
      const mvRef = doc(collection(db, "stock_movements"));
      const bc = prod.barcode || prod.sku;
      tx.set(mvRef, {
        productId: prod.id,
        productName: prod.name,
        movementType: "ADJUSTMENT",
        qtyDelta: -qty,
        referenceNo: `EMP_ISSUE:${state.profile.employeeId}|${state.profile.userId}|${state.profile.name}`,
        officeId: prod.officeId || "office_1",
        notes: `[BC:${bc}] Issued via tickets.anamnetworks.com to ${state.profile.name}`,
        createdBy: state.profile.userId,
        createdAt: serverTimestamp()
      });
    });
    showBanner(`Issued ${qty} ${prod.unit} of ${prod.name} to ${state.profile.name}.`);
  } catch (err) {
    showBanner(err.message || "Material issue failed.");
  }
}

function addProductToCart(prod) {
  const existing = state.cart.find((c) => c.productId === prod.id);
  if (existing) {
    existing.qty += 1;
  } else {
    state.cart.push({
      productId: prod.id,
      sku: prod.sku,
      barcode: prod.barcode || prod.sku,
      name: prod.name,
      hsnSac: prod.hsnCode || "8517",
      qty: 1,
      unit: prod.unit || "Nos",
      rate: Number(prod.sellingPrice || 0),
      discountPercent: 0,
      gstRatePercent: Number(prod.gstRatePercent || 18)
    });
  }
  renderBilling();
}

function computeComputedCartLines() {
  const docType = $("billDocType")?.value || "GST_TAX_INVOICE";
  const taxEnabled = docType !== "NON_GST_INVOICE";
  return state.cart.map((item) => {
    const gross = item.qty * item.rate;
    const taxableAmount = round2(gross);
    const effectiveRate = taxEnabled ? item.gstRatePercent : 0;
    const tax = round2(taxableAmount * (effectiveRate / 100));
    const cgst = round2(tax / 2);
    const sgst = round2(tax - cgst);
    return {
      ...item,
      gstRatePercent: effectiveRate,
      taxableAmount,
      cgst,
      sgst,
      igst: 0,
      lineTotal: round2(taxableAmount + cgst + sgst)
    };
  });
}

function renderBilling() {
  const role = state.profile?.role;
  $("billingComposerCard")?.classList.toggle("hidden", !(role === "ADMIN" || role === "STAFF"));
  $("invoicesCountPill").textContent = `${state.invoices.length} bills`;

  const cartEl = $("billCartList");
  const summaryEl = $("billSummaryRow");
  if (cartEl && summaryEl) {
    cartEl.replaceChildren();
    const lines = computeComputedCartLines();
    if (lines.length === 0) {
      cartEl.append(el("p", "muted", "Scan or enter a barcode above to add items to this invoice."));
      summaryEl.textContent = "Grand Total: ₹0.00";
    } else {
      for (const l of lines) {
        const row = el("div", "list-row");
        const office = $("billShopLocation")?.value || "office_1";
        const availInfo = stockController?.getAvailableStock(l.productId, office);
        const badgeText = availInfo
          ? (availInfo.qty <= 0 ? `Out of Stock (0 ${availInfo.unit})` : `Avail: ${availInfo.qty} ${availInfo.unit}`)
          : "";
        const left = el("div");
        left.append(el("span", "", `${l.name} [BC:${l.barcode}] × ${l.qty}`));
        if (badgeText) {
          const cls = availInfo.qty <= 0 ? "pill pill-red" : (availInfo.min > 0 && availInfo.qty <= availInfo.min ? "pill pill-amber" : "pill pill-green");
          const b = el("span", cls, badgeText);
          b.style.marginLeft = "8px";
          left.append(b);
        }
        row.append(
          left,
          el("strong", "", `₹${l.lineTotal.toFixed(2)}`)
        );
        cartEl.append(row);
      }
      const grand = round2(lines.reduce((s, x) => s + x.lineTotal, 0));
      summaryEl.textContent = `Items: ${lines.length} • GST Included • Grand Total: ₹${grand.toFixed(2)}`;
    }
  }

  const invList = $("invoicesList");
  invList.replaceChildren();
  const sorted = [...state.invoices].sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
  if (sorted.length === 0) {
    invList.append(el("p", "muted", "No invoices saved yet."));
    return;
  }
  for (const inv of sorted.slice(0, 40)) {
    const upiPayAmt = Number(inv.balanceDue || 0) > 0 ? Number(inv.balanceDue) : Number(inv.grandTotal || 0);
    const upiId = resolveEffectiveUpiId();
    const row = el("div", "list-row");
    const left = el("div");
    left.append(
      el("strong", "", `${inv.docNumber || inv.id} • ${inv.partyName || "Customer"}`),
      el("div", "muted", `Total: ₹${Number(inv.grandTotal || 0).toFixed(2)} • Due: ₹${Number(inv.balanceDue || 0).toFixed(2)} • ${inv.status} • UPI: ${upiId} (${DEFAULT_UPI_PAYEE})`)
    );
    const right = el("div", "form-actions");
    const qrCanvas = document.createElement("canvas");
    qrCanvas.width = 64;
    qrCanvas.height = 64;
    qrCanvas.title = `UPI QR: ${upiId}`;
    QRCode.toCanvas(qrCanvas, buildUpiPaymentUri(upiPayAmt, inv.docNumber, `Bill ${inv.docNumber}`), { width: 64, margin: 1 }, () => {});
    const printBtn = el("button", "btn btn-outline", "Print Invoice");
    printBtn.type = "button";
    printBtn.addEventListener("click", () => window.print());
    right.append(qrCanvas, printBtn);
    if ((state.profile?.role || "").toUpperCase() === "ADMIN" && inv.status === "FINALIZED") {
      const cancelBtn = el("button", "btn btn-outline", "Cancel & Reverse");
      cancelBtn.type = "button";
      cancelBtn.style.color = "#c62828";
      cancelBtn.addEventListener("click", async () => {
        const reason = window.prompt(`Reason for cancelling ${inv.docNumber || inv.id}?`, "Cancelled by Admin");
        if (reason === null) return;
        await stockController?.cancelInvoiceAndReverseStock(inv, $("billShopLocation")?.value || "office_1", reason);
      });
      right.append(cancelBtn);
    }
    row.append(left, right);
    invList.append(row);
  }
}

function renderAll() {
  renderOverview();
  renderAttendance();
  renderTickets();
  renderProductsAndHoldings();
  renderBilling();
}

function bindEvents() {
  document.querySelectorAll(".tab").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });
  document.querySelectorAll(".route-pill[data-nav]").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.nav));
  });

  const doSignIn = async () => {
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (err) {
      showBanner(err.message || "Google Sign-In failed.");
    }
  };
  $("signInBtn")?.addEventListener("click", doSignIn);
  $("gateSignInBtn")?.addEventListener("click", doSignIn);
  $("signOutBtn")?.addEventListener("click", async () => {
    clearSubscriptions();
    await stopWebPresence();
    await signOut(auth);
  });

  $("copyPortalUrlBtn")?.addEventListener("click", async () => {
    const selected = $("qrRouteSelect")?.value || DOMAIN_PORTAL_URL;
    const payload = resolveQrTargetPayload(selected);
    try {
      await navigator.clipboard.writeText(payload);
      showBanner(`Copied ${payload}`);
    } catch {
      showBanner(payload);
    }
  });

  $("qrRouteSelect")?.addEventListener("change", (ev) => {
    renderPortalQr(ev.target.value);
  });

  $("downloadPortalQrBtn")?.addEventListener("click", () => {
    const qrCanvas = $("portalQrCanvas");
    if (!qrCanvas) return;
    const selectedUrl = $("qrRouteSelect")?.value || DOMAIN_PORTAL_URL;
    const slug = (selectedUrl.split("/").pop() || "portal").replace(/[^a-zA-Z0-9_-]/g, "_");
    const link = document.createElement("a");
    link.download = `anamnetworks-qr-${slug}.png`;
    link.href = qrCanvas.toDataURL("image/png");
    link.click();
    showBanner(`Downloaded QR PNG for ${selectedUrl}`);
  });

  $("refreshCustomerQrListBtn")?.addEventListener("click", refreshAdminCustomerQrDirectory);
  $("adminCustomerQrForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.profile || (state.profile.role || "").toUpperCase() !== "ADMIN") {
      showBanner("Only Admin can generate Customer QRs.");
      return;
    }
    const name = $("custQrNameInput")?.value.trim() || "";
    const mobile = $("custQrMobileInput")?.value.trim() || "";
    const customerId = $("custQrIdInput")?.value.trim() || "";
    const serviceId = $("custQrServiceIdInput")?.value.trim() || "";
    const address = $("custQrAddressInput")?.value.trim() || "";
    const btn = $("generateCustomerPortalQrBtn");
    if (btn) {
      btn.disabled = true;
      btn.textContent = "Generating...";
    }
    try {
      const res = await manageCustomerQrFn({
        action: "UPSERT_AND_GENERATE_QR",
        name,
        mobile,
        customerId,
        serviceId,
        address
      });
      showAdminCustomerQrPreview(res.data);
      $("adminCustomerQrForm")?.reset();
      showBanner(`Generated unique Customer Portal QR for ${res.data?.name || name}.`);
      refreshAdminCustomerQrDirectory();
    } catch (err) {
      showBanner(err?.message || "Failed to generate Customer QR.");
    } finally {
      if (btn) {
        btn.disabled = false;
        btn.textContent = "Generate Customer QR";
      }
    }
  });
  $("custQrModeRaiseBtn")?.addEventListener("click", () => {
    if (state.activeCustomerQr) showAdminCustomerQrPreview(state.activeCustomerQr, "raise");
  });
  $("custQrModeStatusBtn")?.addEventListener("click", () => {
    if (state.activeCustomerQr) showAdminCustomerQrPreview(state.activeCustomerQr, "status");
  });
  $("previewUniversalTicketQrBtn")?.addEventListener("click", () => {
    showAdminCustomerQrPreview({
      name: "All Customers",
      customerId: "WEB-TICKET-PORTAL",
      maskedMobile: "OTP Login",
      serviceId: "Any Customer",
      qrUrl: "https://tickets.anamnetworks.com/customer.html?view=raise",
      statusQrUrl: "https://tickets.anamnetworks.com/customer.html?view=status"
    }, "raise");
  });
  $("previewUniversalStatusQrBtn")?.addEventListener("click", () => {
    showAdminCustomerQrPreview({
      name: "All Customers",
      customerId: "TICKET-STATUS-CHECK",
      maskedMobile: "OTP Login",
      serviceId: "Any Customer",
      qrUrl: "https://tickets.anamnetworks.com/customer.html?view=raise",
      statusQrUrl: "https://tickets.anamnetworks.com/customer.html?view=status"
    }, "status");
  });
  $("downloadCustQrPngBtn")?.addEventListener("click", () => {
    const canvas = $("adminCustQrCanvas");
    const data = state.activeCustomerQr;
    if (!canvas || !data) return;
    const prefix = state.activeCustomerQrMode === "status" ? "ticket-status-qr" : "customer-web-ticket-qr";
    const link = document.createElement("a");
    link.download = `${prefix}-${String(data.customerId || "pass").replace(/[^a-zA-Z0-9_-]/g, "_")}.png`;
    link.href = canvas.toDataURL("image/png");
    link.click();
    showBanner(`Downloaded QR PNG for ${data.name}.`);
  });
  $("printCustQrBtn")?.addEventListener("click", printActiveCustomerQrCard);

  $("fitMapBtn")?.addEventListener("click", () => renderMapMarkers());

  $("genEanBtn")?.addEventListener("click", () => {
    $("prodBarcode").value = generateEan13();
  });

  $("createBarcodeForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.profile) return;
    const name = $("prodName").value.trim();
    const sku = $("prodSku").value.trim().toUpperCase();
    const barcode = $("prodBarcode").value.trim() || generateEan13();
    const price = Number($("prodPrice").value || 0);
    const gst = Number($("prodGst").value || 18);
    const stock = Number($("prodStock").value || 0);
    if (name.length < 2 || sku.length < 2) {
      showBanner("Enter valid item name and SKU.");
      return;
    }
    try {
      const ref = doc(collection(db, "business_products"));
      await setDoc(ref, {
        name,
        sku,
        barcode,
        hsnCode: "8517",
        category: "NETWORKING",
        purchasePrice: price,
        sellingPrice: price,
        wholesalePrice: price,
        gstRatePercent: gst,
        unit: "Nos",
        currentStock: stock,
        minStockThreshold: 3,
        officeId: "office_1",
        allowNegativeStock: false,
        updatedBy: state.profile.userId,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      $("prodName").value = "";
      $("prodSku").value = "";
      $("prodBarcode").value = "";
      showBanner(`Saved ${name} (${barcode}).`);
    } catch (err) {
      showBanner(err.message || "Failed to create item.");
    }
  });

  $("barcodeLookupBtn")?.addEventListener("click", () => {
    const q = $("barcodeSearchInput").value.trim().toLowerCase();
    const match = state.products.find((p) =>
      (p.barcode || "").toLowerCase() === q || (p.sku || "").toLowerCase() === q
    ) || state.products.find((p) => (p.name || "").toLowerCase().includes(q));
    const box = $("identifiedProductBox");
    box.replaceChildren();
    if (!match) {
      box.classList.add("hidden");
      showBanner(`No barcode matched "${q}".`);
      return;
    }
    box.classList.remove("hidden");
    const card = el("div", "product-card");
    card.append(
      el("strong", "", `Identified: ${match.name} (${match.sku})`),
      el("div", "muted", `Barcode: ${match.barcode || match.sku} • Stock: ${match.currentStock} ${match.unit} • ₹${Number(match.sellingPrice || 0).toFixed(2)}`)
    );
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", "barcode-svg");
    card.append(svg);
    renderBarcodeSvg(svg, match.barcode || match.sku);
    box.append(card);
  });

  $("billAddBarcodeBtn")?.addEventListener("click", () => {
    const q = $("billBarcodeInput").value.trim().toLowerCase();
    const match = state.products.find((p) =>
      (p.barcode || "").toLowerCase() === q || (p.sku || "").toLowerCase() === q
    );
    if (!match) {
      showBanner(`No product found for "${q}".`);
      return;
    }
    $("billBarcodeInput").value = "";
    addProductToCart(match);
  });

  $("billDocType")?.addEventListener("change", () => renderBilling());
  $("billShopLocation")?.addEventListener("change", () => renderBilling());

  $("finalizeWebBillBtn")?.addEventListener("click", async () => {
    if (!state.profile || state.cart.length === 0) {
      showBanner("Add at least one barcode item first.");
      return;
    }
    const lines = computeComputedCartLines();
    const docType = $("billDocType").value || "GST_TAX_INVOICE";
    const partyName = $("billPartyName").value.trim() || "Walk-in Customer";
    const partyPhone = $("billPartyPhone").value.trim();
    const taxableTotal = round2(lines.reduce((s, x) => s + x.taxableAmount, 0));
    const cgstTotal = round2(lines.reduce((s, x) => s + x.cgst, 0));
    const sgstTotal = round2(lines.reduce((s, x) => s + x.sgst, 0));
    const grandTotal = round2(taxableTotal + cgstTotal + sgstTotal);
    const paidInput = $("billPaidAmount").value;
    const paidAmount = paidInput === "" ? grandTotal : round2(Math.min(grandTotal, Math.max(0, Number(paidInput))));
    const balanceDue = round2(Math.max(0, grandTotal - paidAmount));

    try {
      const cleanOffice = $("billShopLocation")?.value || "office_1";
      const stockAction = resolveGstDocStockAction(docType);
      const counterRef = doc(db, "app_settings", "gst_counter");
      const docRef = doc(collection(db, "gst_documents"));
      const nowIst = new Date(Date.now() + (5.5 * 60 + new Date().getTimezoneOffset()) * 60000);
      const dateKey = `${nowIst.getFullYear()}-${String(nowIst.getMonth() + 1).padStart(2, "0")}-${String(nowIst.getDate()).padStart(2, "0")}`;
      let createdDocNo = "";
      await runTransaction(db, async (tx) => {
        const cSnap = await tx.get(counterRef);
        const prodSnaps = new Map();
        const masterSnaps = new Map();
        const idemSnaps = new Map();
        for (const l of lines) {
          if (l.productId && !prodSnaps.has(l.productId)) {
            prodSnaps.set(l.productId, await tx.get(doc(db, "business_products", l.productId)));
            masterSnaps.set(l.productId, await tx.get(doc(db, "products", l.productId)));
            const idem = buildStockIdempotencyKey("gst", docRef.id, stockAction.txnType, l.productId, cleanOffice);
            idemSnaps.set(l.productId, await tx.get(doc(db, "stock_transactions", idem)));
          }
        }
        const seq = cSnap.exists() ? Number(cSnap.data().nextNumber || 0) + 1 : 1;
        createdDocNo = `HEN-WEB-${String(seq).padStart(4, "0")}`;
        tx.set(counterRef, { nextNumber: seq, updatedBy: state.profile.userId, updatedAt: serverTimestamp() });

        if (stockAction.deltaSign !== 0) {
          for (const l of lines) {
            if (!l.productId) continue;
            const idem = buildStockIdempotencyKey("gst", docRef.id, stockAction.txnType, l.productId, cleanOffice);
            if (idemSnaps.get(l.productId)?.exists()) continue;
            const signedDelta = round2(l.qty * stockAction.deltaSign);
            const pSnap = prodSnaps.get(l.productId);
            const mSnap = masterSnaps.get(l.productId);
            let prev = 0, next = 0, prodCat = "", prodSup = "", prodUnit = l.unit || "Piece", minA = 0;

            if (pSnap && pSnap.exists()) {
              const cur = Number(pSnap.data().currentStock || 0);
              prev = cur;
              const allowNeg = Boolean(pSnap.data().allowNegativeStock);
              next = round2(cur + signedDelta);
              if (next < 0 && !allowNeg) throw new Error(`Insufficient stock for ${l.name} (Available: ${cur}).`);
              tx.update(doc(db, "business_products", l.productId), {
                currentStock: next,
                updatedBy: state.profile.userId,
                updatedAt: serverTimestamp()
              });
            }
            if (mSnap && mSnap.exists()) {
              const d = mSnap.data();
              prodCat = d.category || "";
              prodSup = d.supplierName || "";
              prodUnit = d.unit || prodUnit;
              minA = Number(d.minStockAlert || 0);
              prev = calculateAvailableStock(d);
              let purchased = Number(d.purchasedStock || 0);
              let salesRet = Number(d.salesReturnStock || 0);
              let sold = Number(d.soldStock || 0);
              let suppRet = Number(d.supplierReturnStock || 0);
              if (stockAction.txnType === "PURCHASE") purchased += l.qty;
              else if (stockAction.txnType === "SALES_RETURN") salesRet += l.qty;
              else if (stockAction.txnType === "SUPPLIER_RETURN") suppRet += l.qty;
              else sold += l.qty;
              next = round2(Number(d.openingStock || 0) + purchased + salesRet - sold - Number(d.damagedStock || 0) - suppRet + Number(d.adjustmentDelta || 0));
              if (next < 0 && !d.allowNegativeStock) throw new Error(`Insufficient stock for ${l.name} (Available: ${prev} ${prodUnit}).`);
              const balances = { ...(d.shopBalances || {}) };
              balances[cleanOffice] = round2(Number(balances[cleanOffice] || 0) + signedDelta);
              tx.update(doc(db, "products", l.productId), {
                purchasedStock: round2(purchased),
                salesReturnStock: round2(salesRet),
                soldStock: round2(sold),
                supplierReturnStock: round2(suppRet),
                currentStock: next,
                shopBalances: balances,
                updatedBy: state.profile.userId,
                updatedAt: serverTimestamp()
              });
              const ev = evaluateStockAlert(l.name, prodUnit, next, minA);
              if (ev.alertType) {
                tx.set(doc(db, "stock_alerts", `stock_${l.productId}_${ev.alertType}`.slice(0, 128)), {
                  productId: l.productId, productName: l.name, sku: l.sku || "", officeId: cleanOffice,
                  alertType: ev.alertType, severity: ev.severity, currentStock: next, minStockAlert: minA,
                  message: ev.message, status: "ACTIVE", triggeredByUid: state.profile.userId,
                  triggeredByName: state.profile.name || "Staff", acknowledgedBy: "",
                  createdAt: serverTimestamp(), updatedAt: serverTimestamp()
                });
              }
            }
            tx.set(doc(db, "stock_transactions", idem), {
              idempotencyKey: idem, productId: l.productId, productName: l.name, sku: l.sku || "",
              category: prodCat, supplierName: prodSup, officeId: cleanOffice, transactionType: stockAction.txnType,
              previousQty: prev, qtyAdded: signedDelta > 0 ? l.qty : 0, qtyRemoved: signedDelta < 0 ? l.qty : 0,
              newQty: next, unitPrice: Number(l.rate || 0), referenceNo: createdDocNo, referenceDocId: docRef.id,
              dateKey, performedByUid: state.profile.userId, performedByName: state.profile.name || "Staff",
              remarks: `[BC:${l.barcode}] Web ${docType} ${createdDocNo} (${partyName})`, createdAt: serverTimestamp()
            });
            tx.set(doc(db, "stock_movements", idem), {
              productId: l.productId, productName: l.name, movementType: stockAction.txnType,
              qtyDelta: signedDelta, referenceNo: `BILL:${createdDocNo}`, officeId: cleanOffice,
              notes: `[BC:${l.barcode}] Web bill ${createdDocNo} (${partyName})`,
              createdBy: state.profile.userId, createdAt: serverTimestamp()
            });
          }
        }

        tx.set(docRef, {
          docNumber: createdDocNo,
          financialYear: "26-27",
          docType,
          partyId: "",
          partyUid: "",
          partyName,
          partyPhone,
          partyGstin: "",
          partyAddress: "",
          placeOfSupply: "Telangana",
          isInterState: false,
          itemsJson: JSON.stringify(lines),
          taxableTotal,
          cgstTotal,
          sgstTotal,
          igstTotal: 0,
          discountAmount: 0,
          transportCharges: 0,
          roundOff: 0,
          grandTotal,
          paidAmount,
          balanceDue,
          paymentMode: "UPI",
          status: "FINALIZED",
          sourceCategory: docType === "PURCHASE_INVOICE" ? "PURCHASE" : "BUSINESS_SALES",
          linkedTicketId: "",
          convertedFromId: "",
          notes: "Created on tickets.anamnetworks.com",
          createdBy: state.profile.userId,
          createdByName: state.profile.name,
          updatedBy: state.profile.userId,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      });
      state.cart = [];
      $("billPaidAmount").value = "";
      renderBilling();
      showBanner(`Finalized ${createdDocNo} (₹${grandTotal.toFixed(2)}).`);
    } catch (err) {
      showBanner(err.message || "Failed to finalize bill.");
    }
  });

  function syncWebHighlightChips(cat) {
    $("webHighlightedOptions")?.querySelectorAll(".highlight-option-chip").forEach((chip) => {
      chip.classList.toggle("active", chip.dataset.category === cat);
    });
  }

  function updateWebChargeBanner() {
    const cat = $("ticketCategoryInput")?.value || "New CCTV Installation";
    const lat = state.ticketGps.captured ? state.ticketGps.lat : 0;
    const lng = state.ticketGps.captured ? state.ticketGps.lng : 0;
    const est = computeChargeEstimate(cat, lat, lng, state.freeServiceChecked);
    renderChargeBanner($("webChargeBanner"), est, {
      checkboxId: "webNewInstallWarrantyCheckbox",
      onWarrantyToggle: (checked) => {
        state.freeServiceChecked = checked;
        updateWebChargeBanner();
      }
    });
    return est;
  }

  function updateWebTicketGpsUi() {
    const ready = state.ticketGps.captured && (state.ticketGps.lat !== 0 || state.ticketGps.lng !== 0);
    const box = $("webGpsBox");
    const statusEl = $("webGpsStatus");
    const mapLink = $("webGpsMapLink");
    const btn = $("webCaptureGpsBtn");
    if (box) box.classList.toggle("ready", ready);
    if (btn) btn.textContent = ready ? "GPS Captured ✓ (Refresh)" : "Capture GPS Location *";
    if (statusEl) {
      statusEl.textContent = ready
        ? `Live GPS Locked: ${state.ticketGps.lat.toFixed(6)}, ${state.ticketGps.lng.toFixed(6)}`
        : "Required: Capture live GPS so assigned staff can navigate directly to your location.";
    }
    if (mapLink) {
      if (ready) {
        mapLink.href = `https://www.google.com/maps/dir/?api=1&destination=${state.ticketGps.lat},${state.ticketGps.lng}`;
        mapLink.textContent = `Open Captured Location (${state.ticketGps.lat.toFixed(5)}, ${state.ticketGps.lng.toFixed(5)})`;
        mapLink.classList.remove("hidden");
      } else {
        mapLink.classList.add("hidden");
      }
    }
    updateWebChargeBanner();
  }

  $("ticketCategoryInput")?.addEventListener("change", (ev) => {
    syncWebHighlightChips(ev.target.value);
    updateWebChargeBanner();
  });
  $("webHighlightedOptions")?.addEventListener("click", (ev) => {
    const chip = ev.target.closest(".highlight-option-chip");
    if (!chip) return;
    const cat = chip.dataset.category;
    if (!cat) return;
    if ($("ticketCategoryInput")) $("ticketCategoryInput").value = cat;
    syncWebHighlightChips(cat);
    updateWebChargeBanner();
  });
  updateWebChargeBanner();

  $("webCaptureGpsBtn")?.addEventListener("click", () => {
    if (!navigator.geolocation) {
      showBanner("GPS geolocation is not supported on this browser.");
      return;
    }
    const btn = $("webCaptureGpsBtn");
    if (btn) {
      btn.disabled = true;
      btn.textContent = "Capturing GPS...";
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        state.ticketGps = {
          captured: true,
          lat: Number(pos.coords.latitude.toFixed(6)),
          lng: Number(pos.coords.longitude.toFixed(6))
        };
        if (btn) btn.disabled = false;
        updateWebTicketGpsUi();
        showBanner(`GPS captured (${state.ticketGps.lat.toFixed(5)}, ${state.ticketGps.lng.toFixed(5)}).`);
      },
      (err) => {
        if (btn) btn.disabled = false;
        updateWebTicketGpsUi();
        showBanner(err?.message || "Enable browser location permission and try again.");
      },
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 }
    );
  });

  function getDefaultReachDateAndTime() {
    const dt = new Date();
    dt.setHours(dt.getHours() + 1);
    const rem = dt.getMinutes() % 15;
    if (rem !== 0) dt.setMinutes(dt.getMinutes() + (15 - rem));
    const pad = (n) => String(n).padStart(2, "0");
    return {
      date: `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())}`,
      time: `${pad(dt.getHours())}:${pad(dt.getMinutes())}`
    };
  }

  function formatReachDateTime(dateStr, timeStr) {
    if (!dateStr || !timeStr) return "";
    const [y, m, d] = String(dateStr).split("-").map(Number);
    const [hh, mm] = String(timeStr).split(":").map(Number);
    if (!y || !m || !d || Number.isNaN(hh) || Number.isNaN(mm)) return "";
    const dt = new Date(y, m - 1, d, hh, mm);
    const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    const ampm = hh >= 12 ? "PM" : "AM";
    const h12 = hh % 12 || 12;
    const pad = (n) => String(n).padStart(2, "0");
    return `${pad(dt.getDate())} ${months[dt.getMonth()]} ${dt.getFullYear()}, ${pad(h12)}:${pad(mm)} ${ampm}`;
  }

  function resetWebReachInputs() {
    const def = getDefaultReachDateAndTime();
    const dateEl = $("ticketReachDateInput");
    const timeEl = $("ticketReachTimeInput");
    if (dateEl && !dateEl.value) dateEl.value = def.date;
    if (timeEl && !timeEl.value) timeEl.value = def.time;
  }
  resetWebReachInputs();

  $("newTicketForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const submitBtn = $("submitTicketBtn");
    const statusDiv = $("ticketStatusMsg");
    if (statusDiv) {
      statusDiv.textContent = "";
      statusDiv.classList.remove("error");
    }

    const customerNameInput = $("ticketCustomerNameInput")?.value.trim() || "";
    const customerPhoneInput = $("ticketPhoneInput")?.value.trim() || "";
    const category = $("ticketCategoryInput")?.value || "New CCTV Installation";
    const reachDateVal = $("ticketReachDateInput")?.value.trim() || "";
    const reachTimeVal = $("ticketReachTimeInput")?.value.trim() || "";
    const preferredTime = formatReachDateTime(reachDateVal, reachTimeVal).slice(0, 80);
    const address = $("ticketAddressInput")?.value.trim() || "";
    const description = $("ticketDescInput")?.value.trim() || "";

    if (!preferredTime) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Select both the technician reaching date and time.";
      }
      showBanner("Select technician reaching date and time before submitting.");
      return;
    }

    if (address.length < 3 || description.length < 3) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Enter your flat/street address and issue details.";
      }
      showBanner("Enter service address and issue details.");
      return;
    }

    if (!state.ticketGps.captured || (state.ticketGps.lat === 0 && state.ticketGps.lng === 0)) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "GPS location is mandatory. Click 'Capture GPS Location' first.";
      }
      showBanner("GPS location is mandatory before raising a ticket.");
      $("webCaptureGpsBtn")?.scrollIntoView({ behavior: "smooth", block: "center" });
      return;
    }

    if (submitBtn) {
      submitBtn.disabled = true;
      submitBtn.textContent = "Submitting Ticket...";
    }

    try {
      if (!state.profile) {
        if (auth.currentUser) {
          state.profile = await resolveProfile(auth.currentUser);
        } else {
          const cred = await signInWithPopup(auth, googleProvider);
          state.profile = await resolveProfile(cred.user);
        }
      }

      const readVerifiedTokenEmail = async (forceRefresh = false) => {
        if (!auth.currentUser) return "";
        try {
          const tokenRes = await auth.currentUser.getIdTokenResult(forceRefresh);
          if (tokenRes?.claims?.email_verified === true && tokenRes?.claims?.email) {
            return String(tokenRes.claims.email).trim().toLowerCase().slice(0, 150);
          }
        } catch (tokenErr) {
          console.warn("Unable to read ID token claims:", tokenErr);
        }
        return "";
      };

      const activeProfile = state.profile;
      const uid = auth.currentUser?.uid || activeProfile.userId;
      const roleUpper = String(activeProfile.role || "CUSTOMER").toUpperCase();
      const verifiedEmail = await readVerifiedTokenEmail(false);
      const closedStatuses = new Set(["CLOSED", "COMPLETED", "RESOLVED"]);
      const inputPhoneDigits = customerPhoneInput.replace(/\D/g, "").slice(-10);

      let existingOpen = null;
      if (roleUpper === "CUSTOMER") {
        const queries = [getDocs(query(collection(db, "service_tickets"), where("customerUid", "==", uid)))];
        if (verifiedEmail) {
          queries.push(getDocs(query(collection(db, "service_tickets"), where("customerEmail", "==", verifiedEmail))));
        }
        const results = await Promise.allSettled(queries);
        const seen = new Map();
        for (const r of results) {
          if (r.status === "fulfilled") {
            r.value.forEach((d) => seen.set(d.id, { id: d.id, ...d.data() }));
          }
        }
        existingOpen = [...seen.values()].find((t) => !closedStatuses.has(String(t.status || "OPEN").trim().toUpperCase())) || null;
      } else if (inputPhoneDigits.length === 10) {
        existingOpen = (state.tickets || []).find((t) => {
          if (closedStatuses.has(String(t.status || "OPEN").trim().toUpperCase())) return false;
          const tDigits = String(t.customerMobile || "").replace(/\D/g, "").slice(-10);
          return tDigits === inputPhoneDigits;
        }) || null;
      }
      if (existingOpen) {
        const openNo = String(existingOpen.ticketNumber || existingOpen.id || "");
        const openSt = String(existingOpen.status || "OPEN");
        throw new Error(`One ID can raise only 1 open ticket at a time. Ticket ${openNo} (${openSt}) is still open. Please close the old ticket before raising a new one.`);
      }

      const uploadedPhotoUrls = [];

      const lat = Number(state.ticketGps.lat);
      const lng = Number(state.ticketGps.lng);
      if (!Number.isFinite(lat) || !Number.isFinite(lng) || (lat === 0 && lng === 0)) {
        throw new Error("Live GPS location is mandatory. Tap 'Capture GPS Location *' first.");
      }
      const rawPriority = String($("ticketPriorityInput")?.value || "MEDIUM").trim().toUpperCase();
      const priority = ["LOW", "MEDIUM", "HIGH", "URGENT"].includes(rawPriority) ? rawPriority : "MEDIUM";

      const counterRef = doc(db, "app_settings", "ticket_counter");
      const tRef = doc(collection(db, "service_tickets"));
      const year = new Date().getFullYear();
      let ticketNo = "";
      try {
        await runTransaction(db, async (tx) => {
          const cSnap = await tx.get(counterRef);
          const seq = cSnap.exists() ? Number(cSnap.data().nextNumber || 0) + 1 : 1;
          ticketNo = `HEN-${year}-${String(seq).padStart(4, "0")}`;
          tx.set(counterRef, { nextNumber: seq, updatedBy: uid, updatedAt: serverTimestamp() });
        });
      } catch (counterErr) {
        console.warn("ticket_counter fallback:", counterErr);
        const fallbackSeq = Math.max(1000, Math.floor(Date.now() / 1000) % 99999);
        ticketNo = `HEN-${year}-${String(fallbackSeq).padStart(5, "0")}`;
      }

      const ticketPayload = {
        ticketNumber: ticketNo,
        customerUid: uid,
        customerId: String(activeProfile.employeeId || uid.slice(0, 10)).slice(0, 60),
        customerName: (customerNameInput || activeProfile.name || "Customer").slice(0, 100),
        customerMobile: (customerPhoneInput || activeProfile.phone || "").slice(0, 24),
        ...(verifiedEmail ? { customerEmail: verifiedEmail } : {}),
        address: address.slice(0, 250),
        category,
        description: description.slice(0, 1200),
        photoUri1: String(uploadedPhotoUrls[0] || "").slice(0, 500),
        photoUri2: String(uploadedPhotoUrls[1] || "").slice(0, 500),
        photoUrls: uploadedPhotoUrls,
        latitude: lat,
        longitude: lng,
        preferredAppointmentTime: preferredTime,
        assignedStaffUid: "",
        assignedStaffName: "",
        priority,
        status: "NEW",
        aiCallConsent: false,
        aiOptOut: false,
        aiConfirmationStatus: "PENDING",
        arrivalNotified: false,
        dailyWorkPhotoUris: [],
        dailyWorkLogs: [],
        dailyWorkNotes: "",
        completionNotes: "",
        completionPhotoUri1: "",
        completionPhotoUri2: "",
        customerSignatureData: "",
        completedAtMs: 0,
        reopenCount: 0,
        pdfSharedWithCustomer: false,
        railwireTicketId: "",
        railwireSyncStatus: "NOT_CONNECTED",
        sourceChannel: "WEB_PORTAL",
        createdBy: uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      };
      try {
        await setDoc(tRef, ticketPayload);
      } catch (writeErr) {
        if (writeErr?.code !== "permission-denied" || !auth.currentUser) {
          throw writeErr;
        }
        const refreshedEmail = await readVerifiedTokenEmail(true);
        if (refreshedEmail) {
          ticketPayload.customerEmail = refreshedEmail;
        } else {
          delete ticketPayload.customerEmail;
        }
        ticketPayload.createdAt = serverTimestamp();
        ticketPayload.updatedAt = serverTimestamp();
        await setDoc(tRef, ticketPayload);
      }

      const navUrl = `https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}`;
      const customerLabel = (customerNameInput || activeProfile.name || "Customer").slice(0, 80);
      const urgentPrefix = priority === "URGENT" ? "[URGENT] " : "";
      try {
        await addDoc(collection(db, "customer_notifications"), {
          targetUid: "STAFF_BROADCAST",
          targetRole: "STAFF",
          ticketId: tRef.id,
          ticketNumber: ticketNo,
          title: `${urgentPrefix}Navigate Customer ${ticketNo} (${category})`.slice(0, 120),
          message: `${customerLabel} • ${address} • Tech Reaching: ${preferredTime} • Priority: ${priority} • GPS: ${lat}, ${lng} • Navigate: ${navUrl}`.slice(0, 500),
          type: "TICKET_AVAILABLE",
          read: false,
          createdBy: uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
        await addDoc(collection(db, "customer_notifications"), {
          targetUid: "ADMIN_BROADCAST",
          targetRole: "ADMIN",
          ticketId: tRef.id,
          ticketNumber: ticketNo,
          title: `${urgentPrefix}New Customer Web Ticket (${ticketNo})`.slice(0, 120),
          message: `${customerLabel} raised ${category} (${priority}) (${address}) • Tech Reaching: ${preferredTime} • GPS: ${lat}, ${lng} • Nav: ${navUrl}`.slice(0, 500),
          type: "TICKET_NEW",
          read: false,
          createdBy: uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      } catch (notifErr) {
        console.warn("customer_notifications write skipped:", notifErr);
      }

      const submittedCharge = computeChargeEstimate(category, lat, lng, state.freeServiceChecked);
      if ($("ticketAddressInput")) $("ticketAddressInput").value = "";
      if ($("ticketDescInput")) $("ticketDescInput").value = "";
      if ($("ticketPriorityInput")) $("ticketPriorityInput").value = "MEDIUM";
      const nextDef = getDefaultReachDateAndTime();
      if ($("ticketReachDateInput")) $("ticketReachDateInput").value = nextDef.date;
      if ($("ticketReachTimeInput")) $("ticketReachTimeInput").value = nextDef.time;
      state.ticketGps = { captured: false, lat: 0, lng: 0 };
      state.freeServiceChecked = false;
      updateWebTicketGpsUi();

      if (statusDiv) {
        statusDiv.classList.remove("error");
        statusDiv.replaceChildren();
        statusDiv.append(
          document.createTextNode(`Ticket Raised! ID: ${ticketNo} • Charges: ${submittedCharge.chargeLabel} • Technician Reaching: ${preferredTime} • Live GPS saved. `)
        );
        const waText =
          `HIGHWAY EYE NETWORK — NEW TICKET\n` +
          `Ticket: ${ticketNo} | Priority: ${priority}\n` +
          `Customer: ${customerLabel}${customerPhoneInput ? ` (${customerPhoneInput})` : ""}\n` +
          `Category: ${category}\n` +
          `Charges: ${submittedCharge.chargeLabel}\n` +
          `Distance: ${submittedCharge.serviceAreaLabel}\n` +
          `Address: ${address}\n` +
          `Details: ${description}\n` +
          `Tech Reaching: ${preferredTime}\n` +
          `GPS Map: ${navUrl}`;
        const adminWaLink = el("a", "btn btn-green", "Send to Admin WhatsApp (7897898257)");
        adminWaLink.href = `https://wa.me/917897898257?text=${encodeURIComponent(waText)}`;
        adminWaLink.target = "_blank";
        adminWaLink.rel = "noopener noreferrer";
        adminWaLink.style.marginLeft = "8px";
        statusDiv.append(adminWaLink);
      }
      showBanner(`Ticket ${ticketNo} raised on tickets.anamnetworks.com (Tech Reaching: ${preferredTime}).`);
    } catch (err) {
      const code = String(err?.code || "");
      const errText = code === "permission-denied"
        ? "Permission denied saving your ticket. Admin needs to deploy the updated Firestore rules, or send your ticket via WhatsApp (7897898257)."
        : (err?.message || "Failed to raise ticket.");
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Error: " + errText;
      }
      showBanner(errText);
    } finally {
      if (submitBtn) {
        submitBtn.disabled = false;
        submitBtn.textContent = "Submit Ticket";
      }
    }
  });
}

async function init() {
  stockController = createStockController({
    db,
    showBanner,
    onProductsChange: () => renderBilling(),
    onAlertsChange: (activeAlerts) => {
      const box = $("overviewStockAlertsBanner");
      if (!box) return;
      const isAdmin = (state.profile?.role || "").toUpperCase() === "ADMIN";
      if (!isAdmin || activeAlerts.length === 0) {
        box.classList.add("hidden");
        box.replaceChildren();
        return;
      }
      box.classList.remove("hidden");
      box.replaceChildren();
      const row = el("div", "section-head");
      const left = el("div");
      left.append(
        el("strong", "", `Stock Alerts (${activeAlerts.length})`),
        el("div", "muted", activeAlerts[0].message || "Review low/out-of-stock or edited items.")
      );
      const openBtn = el("button", "btn btn-primary", "Open Stock");
      openBtn.type = "button";
      openBtn.addEventListener("click", () => switchTab("stock"));
      row.append(left, openBtn);
      box.append(row);
    }
  });
  bindEvents();
  checkApkStatus();
  const initialTab = resolveTabFromPath();
  switchTab(initialTab, false);

  const qrSelect = $("qrRouteSelect");
  const curHost = (window.location.hostname || "").toLowerCase();
  const curPath = window.location.pathname.toLowerCase();
  const initialQrUrl = (curHost === "tickets.anamnetworks.com" || curPath.includes("support") || curPath.includes("ticket"))
    ? PUBLIC_TICKETS_URL
    : (initialTab !== "overview" && TAB_PATHS[initialTab])
      ? `https://tickets.anamnetworks.com${TAB_PATHS[initialTab]}`
      : PUBLIC_TICKETS_URL;
  if (qrSelect) qrSelect.value = initialQrUrl;
  renderPortalQr(initialQrUrl);

  onAuthStateChanged(auth, async (user) => {
    state.user = user;
    if (!user) {
      clearSubscriptions();
      await stopWebPresence();
      state.profile = null;
      state.companyConfig = null;
      applyRoleNavigationVisibility(null);
      $("authStatusPill").textContent = "Guest Portal";
      $("signInBtn").classList.remove("hidden");
      $("signOutBtn").classList.add("hidden");
      $("authGateCard").classList.remove("hidden");
      renderAll();
      return;
    }

    $("signInBtn").classList.add("hidden");
    $("signOutBtn").classList.remove("hidden");
    $("authGateCard").classList.add("hidden");
    try {
      const profile = await resolveProfile(user);
      state.profile = profile;
      $("authStatusPill").textContent = `${profile.role} • ${profile.employeeId}`;
      applyRoleNavigationVisibility(profile);
      renderTickets();
      subscribeLiveData(profile);
      startWebPresence(db, user, {
        userName: profile?.name || user.displayName || user.email || "Web User",
        userRole: profile?.role || "CUSTOMER",
        customerId: profile?.employeeId || "WEB",
        portalLabel: "Web • Ticket Portal"
      });
    } catch (err) {
      showBanner(err.message || "Profile load failed.");
    }
  });
}

init();
