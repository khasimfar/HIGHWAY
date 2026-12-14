import { initializeApp } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  sendSignInLinkToEmail,
  isSignInWithEmailLink,
  signInWithEmailLink,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDoc,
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

const DATABASE_ID = "ai-studio-android-highwaye-97ded8f8-df1a-467d-986f-d5589fba4ad3";
const PRIMARY_ADMIN_EMAIL = "admin@anamnetworks.com";
const PUBLIC_TICKETS_URL = "https://tickets.anamnetworks.com";
const DOMAIN_PORTAL_URL = "https://www.anamnetworks.com/apk";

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
  if (path.includes("barcode") || path.includes("material")) return "barcode";
  if (path.includes("bill") || path.includes("invoice")) return "billing";
  if (path.includes("ticket") || path.includes("service") || path.includes("support")) return "tickets";
  if (path.includes("attendance") || path.includes("duty")) return "attendance";
  if (path.includes("map")) return "map";
  if (host === "tickets.anamnetworks.com" && (path === "/" || path === "/index.html" || path === "")) {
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
  billing: "/bill"
};

const EMAIL_REGEX = /^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$/;

function isValidEmailAddress(raw) {
  const clean = String(raw || "").trim().toLowerCase();
  return clean.length >= 5 && clean.length <= 150 && !clean.includes("..") && EMAIL_REGEX.test(clean);
}

function getActiveSupportEmail() {
  const configured = String(state.companyConfig?.supportEmail || "").trim().toLowerCase();
  return isValidEmailAddress(configured) ? configured : PRIMARY_ADMIN_EMAIL;
}

function isMailTicketEnabled() {
  return state.companyConfig?.mailTicketEnabled !== false;
}

function buildCustomerMailtoUri() {
  const supportEmail = getActiveSupportEmail();
  const brand = state.companyConfig?.companyName || "HIGHWAY EYE NETWORK";
  const category = $("ticketCategoryInput")?.value || "Internet not working";
  const subject = `New Service Ticket – ${brand} – ${category}`;
  const lines = [`RAISE SERVICE TICKET - ${brand}`];
  const custName = $("ticketCustomerNameInput")?.value.trim() || state.profile?.name || "";
  const custPhone = $("ticketPhoneInput")?.value.trim() || state.profile?.phone || "";
  const custEmail = ($("ticketEmailInput")?.value || state.profile?.email || "").trim().toLowerCase();
  const addr = $("ticketAddressInput")?.value.trim() || "";
  const desc = $("ticketDescInput")?.value.trim() || "Internet / fiber service issue reported via Mail QR";
  if (custName) lines.push(`Customer: ${custName}`);
  if (state.profile?.employeeId) lines.push(`Customer ID: ${state.profile.employeeId}`);
  if (custPhone) lines.push(`Mobile: ${custPhone}`);
  if (custEmail) lines.push(`Customer Email: ${custEmail}`);
  lines.push(`Category: ${category}`);
  if (addr) lines.push(`Address: ${addr}`);
  lines.push(`Issue: ${desc}`);
  return `mailto:${supportEmail}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(lines.join("\n"))}`;
}

function resolveQrTargetPayload(selection) {
  if (selection === "__MAIL_QR__") {
    return buildCustomerMailtoUri();
  }
  return selection || DOMAIN_PORTAL_URL;
}

function renderPortalQr(selection) {
  const selected = selection ?? $("qrRouteSelect")?.value ?? DOMAIN_PORTAL_URL;
  const target = resolveQrTargetPayload(selected);
  const qrCanvas = $("portalQrCanvas");
  const caption = $("qrCaptionUrl");
  if (caption) {
    caption.textContent = selected === "__MAIL_QR__"
      ? `mailto:${getActiveSupportEmail()} (Mail Ticket QR)`
      : target;
  }
  if (qrCanvas) {
    QRCode.toCanvas(qrCanvas, target, { width: 164, margin: 1 }, () => {});
  }
}

function switchTab(tabKey, syncHistory = true) {
  state.activeTab = tabKey;
  document.querySelectorAll(".tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === tabKey);
  });
  document.querySelectorAll(".tab-panel").forEach((panel) => {
    panel.classList.toggle("hidden", panel.id !== `tab-${tabKey}`);
  });
  if (syncHistory && window.history?.replaceState && TAB_PATHS[tabKey]) {
    try {
      const curPath = window.location.pathname.toLowerCase();
      const targetPath = (tabKey === "tickets" && curPath.includes("ticket")) ? "/ticket" : TAB_PATHS[tabKey];
      window.history.replaceState(null, "", targetPath);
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
    const metaResp = await fetch("/apk/version.json", { cache: "no-store" });
    const meta = metaResp.ok ? await metaResp.json() : null;
    const head = await fetch("/apk/highway-eye.apk", { method: "HEAD", cache: "no-store" });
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
}

async function resolveProfile(user) {
  const ref = doc(db, "users", user.uid);
  const snap = await getDoc(ref);
  if (snap.exists()) {
    return { id: snap.id, ...snap.data() };
  }
  const email = (user.email || "").trim().toLowerCase();
  let role = "CUSTOMER";
  let empId = `CUST-${user.uid.slice(0, 5).toUpperCase()}`;
  let name = user.displayName || "Highway Eye User";

  if (email === PRIMARY_ADMIN_EMAIL) {
    role = "ADMIN";
    empId = "ADM-01";
  } else if (email) {
    const regSnap = await getDoc(doc(db, "staff_registry", email));
    if (regSnap.exists() && regSnap.data().active) {
      role = "STAFF";
      empId = regSnap.data().employeeId || `EMP-${user.uid.slice(0, 4).toUpperCase()}`;
      name = regSnap.data().name || name;
    }
  }

  const profileData = {
    userId: user.uid,
    name,
    email,
    phone: "",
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
    if ($("qrRouteSelect")?.value === "__MAIL_QR__") {
      renderPortalQr("__MAIL_QR__");
    }
    renderAdminMailSettings();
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
    let uidTickets = [];
    let emailTickets = [];
    const publishMergedCustomerTickets = () => {
      const merged = new Map();
      for (const t of uidTickets) merged.set(t.id, t);
      for (const t of emailTickets) merged.set(t.id, t);
      state.tickets = [...merged.values()];
      renderAll();
    };
    state.unsubs.push(onSnapshot(query(collection(db, "service_tickets"), where("customerUid", "==", uid)), (snap) => {
      uidTickets = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      publishMergedCustomerTickets();
    }, handleErr("service_tickets_uid")));

    const verifiedEmail = auth.currentUser?.emailVerified
      ? String(auth.currentUser?.email || "").trim().toLowerCase()
      : "";
    if (isValidEmailAddress(verifiedEmail)) {
      state.unsubs.push(onSnapshot(query(collection(db, "service_tickets"), where("customerEmail", "==", verifiedEmail)), (snap) => {
        emailTickets = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        publishMergedCustomerTickets();
      }, handleErr("service_tickets_email")));
    }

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
  state.map = window.L.map("osmMap").setView([28.6139, 77.2090], 11);
  window.L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution: "© OpenStreetMap contributors"
  }).addTo(state.map);
  state.mapLayerGroup = window.L.layerGroup().addTo(state.map);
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
    if (t.latitude && t.longitude) {
      const c = window.L.circleMarker([t.latitude, t.longitude], { radius: 7, color: "#ff9933" }).addTo(state.mapLayerGroup);
      c.bindPopup(`${t.ticketNumber || "Ticket"} • ${t.customerName || ""}`);
      points.push([t.latitude, t.longitude]);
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

function renderAdminMailSettings() {
  const isAdmin = (state.profile?.role || "").toUpperCase() === "ADMIN";
  const adminCard = $("adminMailSettingsCard");
  if (adminCard) adminCard.classList.toggle("hidden", !isAdmin);

  const supportEmail = getActiveSupportEmail();
  const mailEnabled = isMailTicketEnabled();
  const custEnabled = state.companyConfig?.customerConfirmationMailEnabled !== false;

  const pill = $("adminMailStatusPill");
  if (pill) {
    pill.textContent = mailEnabled ? "MAIL ON" : "MAIL PAUSED";
    pill.className = `pill ${mailEnabled ? "pill-green" : "pill-amber"}`;
  }

  const emailInput = $("adminSupportEmailInput");
  if (emailInput && document.activeElement !== emailInput) {
    emailInput.value = supportEmail;
  }
  const mailCheckbox = $("adminMailTicketEnabledCheckbox");
  if (mailCheckbox) mailCheckbox.checked = mailEnabled;
  const custCheckbox = $("adminCustMailEnabledCheckbox");
  if (custCheckbox) {
    custCheckbox.checked = custEnabled;
    custCheckbox.disabled = !mailEnabled;
  }

  const mailBar = $("customerMailQrBar");
  if (mailBar) mailBar.classList.toggle("hidden", !mailEnabled && !isAdmin);
  const infoSpan = $("customerMailQrInfo");
  if (infoSpan) {
    const custEmail = String(state.profile?.email || state.user?.email || "").trim().toLowerCase();
    const isCustomer = (state.profile?.role || "").toUpperCase() === "CUSTOMER";
    const mergeHint = isCustomer && isValidEmailAddress(custEmail)
      ? ` • Emailed tickets from ${custEmail} auto-merged`
      : "";
    infoSpan.textContent = mailEnabled
      ? `Mail Ticket Option: Active (${supportEmail})${mergeHint}`
      : `Ticket Mail Option: Paused by Admin (${supportEmail})${mergeHint}`;
  }
  const mailAppBtn = $("openCustomerMailAppBtn");
  if (mailAppBtn) {
    mailAppBtn.href = buildCustomerMailtoUri();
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

function showAdminCustomerQrPreview(data) {
  state.activeCustomerQr = data;
  const box = $("adminCustQrPreviewBox");
  const canvas = $("adminCustQrCanvas");
  const title = $("adminCustQrTitle");
  const meta = $("adminCustQrMeta");
  const openLink = $("openCustQrPortalLink");
  if (!box || !canvas || !data?.qrUrl) return;
  box.classList.remove("hidden");
  if (title) title.textContent = `${data.name} (${data.customerId})`;
  if (meta) {
    meta.textContent = `Mobile: ${data.maskedMobile || data.mobile || ""} • Service ID: ${data.serviceId || "N/A"} • Status: ACTIVE`;
  }
  if (openLink) openLink.href = data.qrUrl;
  QRCode.toCanvas(canvas, data.qrUrl, { width: 180, margin: 1 }, () => {});
}

function printActiveCustomerQrCard() {
  const data = state.activeCustomerQr;
  const canvas = $("adminCustQrCanvas");
  if (!data || !canvas) return;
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
  sub.textContent = "Scan QR & verify Mobile OTP to raise or track service tickets";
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
  portalHint.textContent = "tickets.anamnetworks.com";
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
  renderAdminMailSettings();
  renderAdminCustomerQrDirectory();
  const list = $("ticketsList");
  const pill = $("ticketsCountPill");
  if (!list || !pill) return;

  if (state.profile) {
    const nameEl = $("ticketCustomerNameInput");
    const phoneEl = $("ticketPhoneInput");
    const emailEl = $("ticketEmailInput");
    const roleUpper = (state.profile.role || "CUSTOMER").toUpperCase();
    const accountEmail = (state.profile.email || state.user?.email || "").trim().toLowerCase();
    if (nameEl && !nameEl.value.trim()) nameEl.value = state.profile.name || "";
    if (phoneEl && !phoneEl.value.trim() && state.profile.phone) phoneEl.value = state.profile.phone;
    if (emailEl) {
      if (roleUpper === "CUSTOMER" && accountEmail) {
        emailEl.value = accountEmail;
        emailEl.readOnly = true;
      } else {
        emailEl.readOnly = false;
        if (!emailEl.value.trim() && accountEmail && roleUpper !== "ADMIN" && roleUpper !== "STAFF") {
          emailEl.value = accountEmail;
        }
      }
    }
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
    const row = el("div", "list-row");
    const left = el("div");
    const mobilePart = t.customerMobile ? ` • ${t.customerMobile}` : "";
    const servicePart = t.serviceId ? ` • Service ID: ${t.serviceId}` : "";
    const channelPart = t.sourceChannel && t.sourceChannel !== "APK" ? ` • VIA ${t.sourceChannel}` : "";
    const mailSender = t.senderEmail || (t.sourceChannel === "EMAIL" ? t.customerEmail : "");
    const mailMeta = mailSender || t.emailSubject
      ? ` • Email: ${mailSender || "N/A"}${t.emailSubject ? ` (${t.emailSubject})` : ""}`
      : "";
    const dailyPhotos = Array.isArray(t.dailyWorkPhotoUris) ? t.dailyWorkPhotoUris.length : 0;
    const dailyLogs = Array.isArray(t.dailyWorkLogs) ? t.dailyWorkLogs : [];
    const dailySummary = dailyPhotos > 0 || dailyLogs.length > 0
      ? ` • Daily Photos: ${dailyPhotos}${dailyLogs.length ? ` (${dailyLogs[dailyLogs.length - 1]})` : ""}`
      : "";
    const remarksPart = t.resolutionRemarks ? ` • Remarks: ${t.resolutionRemarks}` : "";
    left.append(
      el("strong", "", `${t.ticketNumber || t.id} • ${t.customerName || "Customer"}${mobilePart}${servicePart}`),
      el("div", "muted", `${t.category || ""} — ${t.address || ""} (${t.description || ""})${channelPart}${mailMeta}${dailySummary}${remarksPart}`)
    );
    const right = el("div", "form-actions");
    const statusClass = t.status === "CLOSED" ? "pill-green" : (t.status === "OPEN" ? "pill-open" : "pill-amber");
    right.append(el("span", `pill ${statusClass}`, String(t.status || "NEW").replaceAll("_", " ")));

    if (role === "ADMIN" || role === "STAFF") {
      const phoneDigits = String(t.whatsappSenderPhone || t.customerMobile || "").replace(/[^\d]/g, "");
      const waTarget = phoneDigits.length === 10 ? `91${phoneDigits}` : phoneDigits;
      const waText = `HIGHWAY EYE NETWORK — Ticket ${t.ticketNumber || t.id} (${String(t.status || "OPEN").replaceAll("_", " ")}). Daily Photos: ${dailyPhotos}. Track live: https://www.anamnetworks.com/ticket`;
      const waLink = el("a", "btn btn-ghost", "WA");
      waLink.href = waTarget.length >= 8
        ? `https://wa.me/${waTarget}?text=${encodeURIComponent(waText)}`
        : `https://wa.me/?text=${encodeURIComponent(waText)}`;
      waLink.target = "_blank";
      waLink.rel = "noopener noreferrer";
      right.append(waLink);
    }

    if (role === "ADMIN" && t.status !== "CLOSED") {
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
            completionNotes: t.completionNotes || "Resolved via Admin Web Portal (www.anamnetworks.com)",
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
        notes: `[BC:${bc}] Issued via www.anamnetworks.com to ${state.profile.name}`,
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
        row.append(
          el("span", "", `${l.name} [BC:${l.barcode}] × ${l.qty}`),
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
    const row = el("div", "list-row");
    const left = el("div");
    left.append(
      el("strong", "", `${inv.docNumber || inv.id} • ${inv.partyName || "Customer"}`),
      el("div", "muted", `Total: ₹${Number(inv.grandTotal || 0).toFixed(2)} • Due: ₹${Number(inv.balanceDue || 0).toFixed(2)} • ${inv.status}`)
    );
    const printBtn = el("button", "btn btn-outline", "Print Invoice");
    printBtn.type = "button";
    printBtn.addEventListener("click", () => window.print());
    row.append(left, printBtn);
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
  $("sendMailLinkBtn")?.addEventListener("click", async () => {
    const emailInput = $("mailLoginEmailInput");
    const statusMsg = $("mailLoginStatusMsg");
    const cleanEmail = String(emailInput?.value || "").trim().toLowerCase();
    if (!isValidEmailAddress(cleanEmail)) {
      if (statusMsg) {
        statusMsg.classList.add("error");
        statusMsg.textContent = "Enter a valid Email ID for Mail Login.";
      }
      showBanner("Enter a valid Email ID for Mail Login.");
      return;
    }
    const btn = $("sendMailLinkBtn");
    if (btn) {
      btn.disabled = true;
      btn.textContent = "Sending...";
    }
    try {
      const originBase = (window.location.hostname || "").toLowerCase().includes("anamnetworks.com")
        ? window.location.origin
        : PUBLIC_TICKETS_URL;
      await sendSignInLinkToEmail(auth, cleanEmail, {
        url: `${originBase}/auth/email-link`,
        handleCodeInApp: true
      });
      window.localStorage.setItem("highwayEyeEmailForSignIn", cleanEmail);
      if (statusMsg) {
        statusMsg.classList.remove("error");
        statusMsg.textContent = `Mail Login link sent to ${cleanEmail}. Check your inbox and open the link to sign in.`;
      }
      showBanner(`Mail Login link sent to ${cleanEmail}.`);
    } catch (err) {
      if (statusMsg) {
        statusMsg.classList.add("error");
        statusMsg.textContent = err.message || "Unable to send Mail Login link.";
      }
      showBanner(err.message || "Unable to send Mail Login link.");
    } finally {
      if (btn) {
        btn.disabled = false;
        btn.textContent = "Send Mail Link";
      }
    }
  });
  $("signOutBtn")?.addEventListener("click", async () => {
    clearSubscriptions();
    await signOut(auth);
  });

  $("copyPortalUrlBtn")?.addEventListener("click", async () => {
    const selected = $("qrRouteSelect")?.value || DOMAIN_PORTAL_URL;
    const payload = resolveQrTargetPayload(selected);
    try {
      await navigator.clipboard.writeText(payload);
      showBanner(`Copied ${selected === "__MAIL_QR__" ? getActiveSupportEmail() + " Mail QR URI" : payload}`);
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
    const slug = selectedUrl === "__MAIL_QR__"
      ? "customer-mail-ticket"
      : (selectedUrl.split("/").pop() || "portal").replace(/[^a-zA-Z0-9_-]/g, "_");
    const link = document.createElement("a");
    link.download = `anamnetworks-qr-${slug}.png`;
    link.href = qrCanvas.toDataURL("image/png");
    link.click();
    showBanner(selectedUrl === "__MAIL_QR__"
      ? `Downloaded Mail Ticket QR PNG for ${getActiveSupportEmail()}`
      : `Downloaded QR PNG for ${selectedUrl}`);
  });

  $("adminMailTicketEnabledCheckbox")?.addEventListener("change", (ev) => {
    const custCheckbox = $("adminCustMailEnabledCheckbox");
    if (custCheckbox) custCheckbox.disabled = !ev.target.checked;
  });

  $("saveAdminMailSettingsBtn")?.addEventListener("click", async () => {
    if (!state.profile || (state.profile.role || "").toUpperCase() !== "ADMIN") {
      showBanner("Only Admin can change Ticket Mail Option.");
      return;
    }
    const cleanEmail = ($("adminSupportEmailInput")?.value || "").trim().toLowerCase();
    if (!isValidEmailAddress(cleanEmail)) {
      showBanner("Enter a valid Admin / Support email address (e.g. admin@anamnetworks.com).");
      return;
    }
    const mailEnabled = Boolean($("adminMailTicketEnabledCheckbox")?.checked);
    const custEnabled = Boolean($("adminCustMailEnabledCheckbox")?.checked);
    const cur = state.companyConfig || {};
    const currencyCode = cur.currencyCode || "INR";
    try {
      await setDoc(doc(db, "app_settings", "company_config"), {
        companyName: cur.companyName || "HIGHWAY EYE NETWORK",
        office1Address: cur.office1Address || "Head Office, Main Fiber NOC",
        office2Address: cur.office2Address || "Branch Office 2, Dispatch Center",
        currencyCode,
        currencySymbol: cur.currencySymbol || (currencyCode === "USD" ? "$" : "₹"),
        appLanguage: cur.appLanguage || "English",
        defaultTaxRatePercent: typeof cur.defaultTaxRatePercent === "number" ? cur.defaultTaxRatePercent : 18.0,
        businessGstin: cur.businessGstin || "",
        businessState: cur.businessState || "Delhi",
        billingMode: cur.billingMode || "GST_AND_NON_GST",
        businessType: cur.businessType || "TRADING_AND_SERVICE",
        bankDetails: cur.bankDetails || "",
        invoicePrefix: cur.invoicePrefix || "HEN",
        authorizedSignatory: cur.authorizedSignatory || "Authorised Signatory",
        upiId: cur.upiId || "highwayeye@okicici",
        anpId: cur.anpId || "",
        railwireApiAuthorized: Boolean(cur.railwireApiAuthorized),
        whatsappSupportPhone: cur.whatsappSupportPhone || "",
        supportEmail: cleanEmail,
        mailTicketEnabled: mailEnabled,
        customerConfirmationMailEnabled: custEnabled,
        updatedBy: state.profile.userId,
        updatedAt: serverTimestamp()
      });
      showBanner(mailEnabled
        ? `Mail option enabled (${cleanEmail}). Customer Mail QR updated.`
        : `Ticket mail option paused (${cleanEmail}).`);
    } catch (err) {
      showBanner(err.message || "Failed to save Mail Option.");
    }
  });

  const openMailQrInHeader = () => {
    const qrSelect = $("qrRouteSelect");
    if (qrSelect) qrSelect.value = "__MAIL_QR__";
    renderPortalQr("__MAIL_QR__");
    $("portalQrCanvas")?.scrollIntoView({ behavior: "smooth", block: "center" });
    showBanner(`Mail Ticket QR generated for ${getActiveSupportEmail()}. Scan or download PNG above.`);
  };
  $("generateWebMailQrBtn")?.addEventListener("click", openMailQrInHeader);
  $("showCustomerMailQrBtn")?.addEventListener("click", openMailQrInHeader);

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
    const email = ($("custQrEmailInput")?.value || "").trim().toLowerCase();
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
        address,
        email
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
  $("downloadCustQrPngBtn")?.addEventListener("click", () => {
    const canvas = $("adminCustQrCanvas");
    const data = state.activeCustomerQr;
    if (!canvas || !data) return;
    const link = document.createElement("a");
    link.download = `customer-qr-${String(data.customerId || "pass").replace(/[^a-zA-Z0-9_-]/g, "_")}.png`;
    link.href = canvas.toDataURL("image/png");
    link.click();
    showBanner(`Downloaded Customer QR PNG for ${data.name}.`);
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
      const counterRef = doc(db, "app_settings", "gst_counter");
      const docRef = doc(collection(db, "gst_documents"));
      let createdDocNo = "";
      await runTransaction(db, async (tx) => {
        const cSnap = await tx.get(counterRef);
        const prodSnaps = new Map();
        for (const l of lines) {
          if (l.productId && !prodSnaps.has(l.productId)) {
            prodSnaps.set(l.productId, await tx.get(doc(db, "business_products", l.productId)));
          }
        }
        const seq = cSnap.exists() ? Number(cSnap.data().nextNumber || 0) + 1 : 1;
        createdDocNo = `HEN-WEB-${String(seq).padStart(4, "0")}`;
        tx.set(counterRef, { nextNumber: seq, updatedBy: state.profile.userId, updatedAt: serverTimestamp() });

        for (const l of lines) {
          const pSnap = prodSnaps.get(l.productId);
          if (pSnap && pSnap.exists()) {
            const cur = Number(pSnap.data().currentStock || 0);
            const allowNeg = Boolean(pSnap.data().allowNegativeStock);
            const next = round2(cur - l.qty);
            if (next < 0 && !allowNeg) throw new Error(`Insufficient stock for ${l.name}.`);
            tx.update(doc(db, "business_products", l.productId), {
              currentStock: next,
              updatedBy: state.profile.userId,
              updatedAt: serverTimestamp()
            });
          }
          tx.set(doc(collection(db, "stock_movements")), {
            productId: l.productId,
            productName: l.name,
            movementType: "SALE",
            qtyDelta: -l.qty,
            referenceNo: `BILL:${createdDocNo}`,
            officeId: "office_1",
            notes: `[BC:${l.barcode}] Web bill ${createdDocNo} to ${partyName}`,
            createdBy: state.profile.userId,
            createdAt: serverTimestamp()
          });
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
          placeOfSupply: "Delhi",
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
          sourceCategory: "BUSINESS_SALES",
          linkedTicketId: "",
          convertedFromId: "",
          notes: "Created on www.anamnetworks.com",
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
    const rawEmailInput = ($("ticketEmailInput")?.value || "").trim().toLowerCase();
    const category = $("ticketCategoryInput")?.value || "Internet not working";
    const preferredTime = ($("ticketPreferredTimeInput")?.value || "As soon as possible").trim().slice(0, 80);
    const address = $("ticketAddressInput")?.value.trim() || "";
    const description = $("ticketDescInput")?.value.trim() || "";

    const emailRegex = /^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$/;
    if (rawEmailInput && (!emailRegex.test(rawEmailInput) || rawEmailInput.includes(".."))) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Please enter a valid customer email address.";
      }
      showBanner("Please enter a valid customer email address.");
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

    if (submitBtn) {
      submitBtn.disabled = true;
      submitBtn.textContent = "Submitting...";
    }

    try {
      if (!state.profile) {
        const cred = await signInWithPopup(auth, googleProvider);
        state.profile = await resolveProfile(cred.user);
      }

      const activeProfile = state.profile;
      const activeRole = (activeProfile.role || "CUSTOMER").toUpperCase();
      const verifiedAccountEmail = (auth.currentUser?.email || activeProfile.email || "").trim().toLowerCase();
      const resolvedCustomerEmail = (
        activeRole === "CUSTOMER"
          ? (verifiedAccountEmail || rawEmailInput)
          : (rawEmailInput || "")
      ).slice(0, 150);

      const counterRef = doc(db, "app_settings", "ticket_counter");
      const tRef = doc(collection(db, "service_tickets"));
      const year = new Date().getFullYear();
      let ticketNo = "";
      await runTransaction(db, async (tx) => {
        const cSnap = await tx.get(counterRef);
        const seq = cSnap.exists() ? Number(cSnap.data().nextNumber || 0) + 1 : 1;
        ticketNo = `HEN-${year}-${String(seq).padStart(4, "0")}`;
        tx.set(counterRef, { nextNumber: seq, updatedBy: activeProfile.userId, updatedAt: serverTimestamp() });
        tx.set(tRef, {
          ticketNumber: ticketNo,
          customerUid: activeProfile.userId,
          customerId: activeProfile.employeeId || activeProfile.userId.slice(0, 10),
          customerName: (customerNameInput || activeProfile.name || "Customer").slice(0, 100),
          customerMobile: (customerPhoneInput || activeProfile.phone || "").slice(0, 24),
          customerEmail: resolvedCustomerEmail,
          address: address.slice(0, 250),
          category,
          description: description.slice(0, 1200),
          photoUri1: "",
          photoUri2: "",
          latitude: 0,
          longitude: 0,
          preferredAppointmentTime: preferredTime,
          assignedStaffUid: "",
          assignedStaffName: "",
          priority: "NORMAL",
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
          createdBy: activeProfile.userId,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      });
      if ($("ticketAddressInput")) $("ticketAddressInput").value = "";
      if ($("ticketDescInput")) $("ticketDescInput").value = "";
      if (statusDiv) {
        statusDiv.classList.remove("error");
        if (!isMailTicketEnabled()) {
          statusDiv.textContent = `Ticket Raised! ID: ${ticketNo} • Email alerts paused by Admin.`;
        } else {
          const adminMail = getActiveSupportEmail();
          statusDiv.textContent = resolvedCustomerEmail
            ? `Ticket Raised! ID: ${ticketNo} • Confirmation emails queued for ${adminMail} & ${resolvedCustomerEmail}.`
            : `Ticket Raised! ID: ${ticketNo} • Notification email queued for ${adminMail}.`;
        }
      }
      showBanner(`Ticket ${ticketNo} raised on tickets.anamnetworks.com.`);
    } catch (err) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Error: " + (err.message || "Failed to raise ticket.");
      }
      showBanner(err.message || "Failed to raise ticket.");
    } finally {
      if (submitBtn) {
        submitBtn.disabled = false;
        submitBtn.textContent = "Submit Ticket";
      }
    }
  });

  $("sendAndSyncEmailTicketBtn")?.addEventListener("click", async () => {
    const statusDiv = $("ticketStatusMsg");
    const emailBtn = $("sendAndSyncEmailTicketBtn");
    const customerNameInput = $("ticketCustomerNameInput")?.value.trim() || "";
    const customerPhoneInput = $("ticketPhoneInput")?.value.trim() || "";
    const rawEmailInput = ($("ticketEmailInput")?.value || "").trim().toLowerCase();
    const category = $("ticketCategoryInput")?.value || "Internet not working";
    const preferredTime = ($("ticketPreferredTimeInput")?.value || "As soon as possible").trim().slice(0, 80);
    const address = ($("ticketAddressInput")?.value.trim() || "Reported via Customer Email").slice(0, 250);
    const description = ($("ticketDescInput")?.value.trim() || `${category} reported via email.`).slice(0, 1200);

    if (rawEmailInput && !isValidEmailAddress(rawEmailInput)) {
      showBanner("Please enter a valid customer email address.");
      return;
    }

    if (emailBtn) {
      emailBtn.disabled = true;
      emailBtn.textContent = "Syncing Mail Ticket...";
    }

    try {
      if (!state.profile) {
        const cred = await signInWithPopup(auth, googleProvider);
        state.profile = await resolveProfile(cred.user);
      }

      const activeProfile = state.profile;
      const activeRole = (activeProfile.role || "CUSTOMER").toUpperCase();
      const verifiedAccountEmail = (auth.currentUser?.email || activeProfile.email || "").trim().toLowerCase();
      const resolvedCustomerEmail = (
        activeRole === "CUSTOMER"
          ? (verifiedAccountEmail || "")
          : (rawEmailInput || verifiedAccountEmail || "")
      ).slice(0, 150);

      const ticketCustomerUid = activeRole === "ADMIN" && resolvedCustomerEmail && resolvedCustomerEmail !== verifiedAccountEmail
        ? `MAIL_${resolvedCustomerEmail.replace(/[^a-z0-9]/g, "_").slice(0, 32)}`
        : activeProfile.userId;

      const emailSubject = `New Service Ticket – ${state.companyConfig?.companyName || "HIGHWAY EYE NETWORK"} – ${category}`.slice(0, 250);
      const counterRef = doc(db, "app_settings", "ticket_counter");
      const tRef = doc(collection(db, "service_tickets"));
      const year = new Date().getFullYear();
      let ticketNo = "";
      await runTransaction(db, async (tx) => {
        const cSnap = await tx.get(counterRef);
        const seq = cSnap.exists() ? Number(cSnap.data().nextNumber || 0) + 1 : 1;
        ticketNo = `HEN-${year}-EM${String(seq).padStart(4, "0")}`;
        tx.set(counterRef, { nextNumber: seq, updatedBy: activeProfile.userId, updatedAt: serverTimestamp() });
        tx.set(tRef, {
          ticketNumber: ticketNo,
          customerUid: ticketCustomerUid,
          customerId: activeProfile.employeeId || activeProfile.userId.slice(0, 10),
          customerName: (customerNameInput || activeProfile.name || "Customer").slice(0, 100),
          customerMobile: (customerPhoneInput || activeProfile.phone || "").slice(0, 24),
          customerEmail: resolvedCustomerEmail,
          address: address.length >= 2 ? address : "Email Desk",
          category,
          description: description.length >= 3 ? description : "Customer email support inquiry",
          photoUri1: "",
          photoUri2: "",
          latitude: 0,
          longitude: 0,
          preferredAppointmentTime: preferredTime,
          assignedStaffUid: "",
          assignedStaffName: "",
          priority: "NORMAL",
          status: "AVAILABLE",
          aiCallConsent: false,
          aiOptOut: true,
          aiConfirmationStatus: "OPTED_OUT",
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
          sourceChannel: "EMAIL",
          senderEmail: resolvedCustomerEmail,
          emailSubject,
          emailMessageId: "",
          createdBy: activeProfile.userId,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      });

      if (activeRole !== "ADMIN") {
        window.location.href = buildCustomerMailtoUri();
      }
      if (statusDiv) {
        statusDiv.classList.remove("error");
        statusDiv.textContent = `Email Ticket ${ticketNo} merged into Service Tickets!`;
      }
      showBanner(`Email Ticket ${ticketNo} synced into Service Tickets.`);
    } catch (err) {
      if (statusDiv) {
        statusDiv.classList.add("error");
        statusDiv.textContent = "Error: " + (err.message || "Failed to sync email ticket.");
      }
      showBanner(err.message || "Failed to sync email ticket.");
    } finally {
      if (emailBtn) {
        emailBtn.disabled = false;
        emailBtn.textContent = "Send Email & Show in Service Tickets";
      }
    }
  });
}

async function completePendingEmailLinkAuth() {
  if (!isSignInWithEmailLink(auth, window.location.href)) return;
  let email = window.localStorage.getItem("highwayEyeEmailForSignIn") || "";
  if (!isValidEmailAddress(email)) {
    email = window.prompt("Confirm your Email ID to complete Highway Eye Mail Login:") || "";
  }
  const cleanEmail = email.trim().toLowerCase();
  if (!isValidEmailAddress(cleanEmail)) {
    showBanner("Valid email address is required to complete Mail Login.");
    return;
  }
  try {
    await signInWithEmailLink(auth, cleanEmail, window.location.href);
    window.localStorage.removeItem("highwayEyeEmailForSignIn");
    if (window.history?.replaceState) {
      window.history.replaceState({}, document.title, "/support");
    }
    showBanner(`Signed in via Mail Login (${cleanEmail}). Emailed tickets merged automatically.`);
  } catch (err) {
    showBanner(err.message || "Mail Login link expired or invalid.");
  }
}

async function init() {
  bindEvents();
  checkApkStatus();
  await completePendingEmailLinkAuth();
  const initialTab = resolveTabFromPath();
  switchTab(initialTab, false);

  const qrSelect = $("qrRouteSelect");
  const curHost = (window.location.hostname || "").toLowerCase();
  const curPath = window.location.pathname.toLowerCase();
  const initialQrUrl = (curHost === "tickets.anamnetworks.com" || curPath.includes("support") || curPath.includes("ticket"))
    ? PUBLIC_TICKETS_URL
    : (initialTab !== "overview" && TAB_PATHS[initialTab])
      ? `https://www.anamnetworks.com${TAB_PATHS[initialTab]}`
      : PUBLIC_TICKETS_URL;
  if (qrSelect) qrSelect.value = initialQrUrl;
  renderPortalQr(initialQrUrl);

  onAuthStateChanged(auth, async (user) => {
    state.user = user;
    if (!user) {
      clearSubscriptions();
      state.profile = null;
      state.companyConfig = null;
      const emailEl = $("ticketEmailInput");
      if (emailEl) {
        emailEl.readOnly = false;
        emailEl.value = "";
      }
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
      renderTickets();
      subscribeLiveData(profile);
    } catch (err) {
      showBanner(err.message || "Profile load failed.");
    }
  });
}

init();
