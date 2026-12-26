import { initializeApp } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app.js";
import {
  initializeAppCheck,
  ReCaptchaV3Provider
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app-check.js";
import {
  getAuth,
  RecaptchaVerifier,
  signInWithPhoneNumber,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-auth.js";
import { getFunctions, httpsCallable } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-functions.js";
import QRCode from "https://cdn.jsdelivr.net/npm/qrcode@1.5.4/+esm";
import {
  computeChargeEstimate,
  renderChargeBanner,
  createChargeTicketBadge
} from "./chargePolicy.js";

const firebaseConfig = {
  apiKey: "AIzaSyB9pPg_QgXn2Qo0wJbjcfZ312mSbjrA-kw",
  authDomain: "gen-lang-client-0087227699.firebaseapp.com",
  projectId: "gen-lang-client-0087227699",
  storageBucket: "gen-lang-client-0087227699.firebasestorage.app",
  messagingSenderId: "106195162665",
  appId: "1:106195162665:android:cf1dd3b5fa88b8f966ee38"
};

const PORTAL_BASE_URL = "https://tickets.anamnetworks.com/customer.html";

const app = initializeApp(firebaseConfig);
const appCheckSiteKey = document
  .querySelector('meta[name="firebase-appcheck-site-key"]')
  ?.getAttribute("content")
  ?.trim();
if (appCheckSiteKey) {
  try {
    initializeAppCheck(app, {
      provider: new ReCaptchaV3Provider(appCheckSiteKey),
      isTokenAutoRefreshEnabled: true
    });
  } catch (err) {
    console.warn("App Check init skipped:", err);
  }
}

const auth = getAuth(app);
const functions = getFunctions(app, "us-central1");

const verifyQrFn = httpsCallable(functions, "verifyCustomerQrToken");
const phoneChallengeFn = httpsCallable(functions, "verifyCustomerQrPhoneChallenge");
const phoneLookupFn = httpsCallable(functions, "verifyCustomerPhoneLookup");
const claimSessionFn = httpsCallable(functions, "claimCustomerQrSession");
const submitTicketFn = httpsCallable(functions, "submitCustomerPortalTicket");
const getTicketsFn = httpsCallable(functions, "getCustomerPortalTickets");

const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

const state = {
  qrToken: "",
  desiredView: "raise",
  highlightTicketId: "",
  maskedMobile: "",
  maskedName: "",
  e164Phone: "",
  confirmationResult: null,
  recaptchaVerifier: null,
  customer: null,
  tickets: [],
  latitude: 0,
  longitude: 0,
  gpsCaptured: false,
  freeServiceChecked: false,
  lastStatusQrUrl: "",
  lastTicketId: ""
};

function extractQrTokenFromInput(raw) {
  const clean = String(raw || "").trim();
  if (!clean) return "";
  try {
    if (clean.startsWith("http://") || clean.startsWith("https://")) {
      const parsed = new URL(clean);
      return (parsed.searchParams.get("qt") || "").trim();
    }
  } catch {
    // ignore URL parse error and treat as raw token
  }
  return clean;
}

function getInitialPortalParams() {
  const params = new URLSearchParams(window.location.search);
  let qt = (params.get("qt") || "").trim();
  let view = (params.get("view") || "").trim().toLowerCase();
  let tid = (params.get("tid") || params.get("ticketId") || "").trim().toUpperCase();

  if (window.location.hash) {
    const hashParams = new URLSearchParams(window.location.hash.replace(/^#/, ""));
    if (!qt) qt = (hashParams.get("qt") || "").trim();
    if (!view) view = (hashParams.get("view") || "").trim().toLowerCase();
    if (!tid) tid = (hashParams.get("tid") || "").trim().toUpperCase();
  }
  return {
    qt,
    view: view === "status" ? "status" : "raise",
    tid
  };
}

function buildStatusCheckQrUrl(ticketId = "") {
  const params = new URLSearchParams();
  if (state.qrToken) params.set("qt", state.qrToken);
  params.set("view", "status");
  if (ticketId) params.set("tid", ticketId);
  return `${PORTAL_BASE_URL}?${params.toString()}`;
}

function setAuthModeUi(view) {
  state.desiredView = view === "status" ? "status" : "raise";
  const isStatus = state.desiredView === "status";
  $("modeRaiseBtn")?.classList.toggle("active", !isStatus);
  $("modeStatusBtn")?.classList.toggle("active", isStatus);
  $("lookupTicketIdGroup")?.classList.toggle("hidden", !isStatus);
  if ($("qrAuthEyebrow")) {
    $("qrAuthEyebrow").textContent = isStatus
      ? "Ticket Status Check QR Code"
      : "Customer Web Ticket Portal";
  }
  if ($("qrAuthTitle")) {
    $("qrAuthTitle").textContent = isStatus
      ? "Check Your Service Ticket Status"
      : "Customer Service Ticket Portal";
  }
}

function showBanner(msg, isError = false) {
  const banner = $("portalBanner");
  if (!banner) return;
  banner.textContent = msg;
  banner.classList.remove("hidden", "banner-error");
  if (isError) banner.classList.add("banner-error");
  clearTimeout(showBanner._timer);
  showBanner._timer = setTimeout(() => banner.classList.add("hidden"), 5500);
}

function formatDateTime(ms) {
  if (!ms) return "Just now";
  try {
    return new Date(ms).toLocaleString("en-IN", {
      dateStyle: "medium",
      timeStyle: "short"
    });
  } catch {
    return new Date(ms).toLocaleString();
  }
}

function statusPillClass(status) {
  const s = String(status || "OPEN").toUpperCase();
  if (s === "CLOSED" || s === "COMPLETED") return "pill-green";
  if (s === "ASSIGNED" || s === "IN PROGRESS") return "pill-amber";
  return "pill-open";
}

function priorityPillClass(priority) {
  const p = String(priority || "MEDIUM").toUpperCase();
  if (p === "URGENT") return "pill-urgent";
  if (p === "HIGH") return "pill-high";
  if (p === "LOW") return "pill-low";
  return "pill-medium";
}

function switchPortalView(view) {
  const isRaise = view === "raise";
  $("panelRaiseTicket")?.classList.toggle("hidden", !isRaise);
  $("panelMyTickets")?.classList.toggle("hidden", isRaise);
  $("tabBtnRaiseTicket")?.classList.toggle("active", isRaise);
  $("tabBtnMyTickets")?.classList.toggle("active", !isRaise);
  if (!isRaise) {
    loadCustomerTickets();
  }
}

function renderCustomerProfile() {
  const c = state.customer;
  if (!c) return;
  $("custDashName").textContent = c.name || "Customer";
  $("custDashMeta").textContent = `Customer ID: ${c.customerId} • ${c.maskedMobile || c.mobile}`;
  $("customerHeaderPill").textContent = c.maskedMobile || "Verified";

  $("portalCustName").value = c.name || "";
  $("portalCustId").value = c.customerId || "";
  $("portalCustMobile").value = c.mobile || c.maskedMobile || "";
  if (!$("portalServiceId").value.trim()) {
    $("portalServiceId").value = c.serviceId || "";
  }
  if (!$("portalAddress").value.trim()) {
    $("portalAddress").value = c.address || "";
  }
}

function showLoggedInDashboard(customer) {
  state.customer = customer;
  $("qrAuthCard")?.classList.add("hidden");
  $("customerPortalDashboard")?.classList.remove("hidden");
  $("customerLogoutBtn")?.classList.remove("hidden");
  renderCustomerProfile();
  switchPortalView(state.desiredView === "status" ? "status" : "raise");
  if (state.desiredView !== "status") {
    loadCustomerTickets();
  }
}

function showQrLoginScreen() {
  state.customer = null;
  state.tickets = [];
  $("customerPortalDashboard")?.classList.add("hidden");
  $("customerLogoutBtn")?.classList.add("hidden");
  $("qrAuthCard")?.classList.remove("hidden");
  $("customerHeaderPill").textContent = "QR & OTP Portal";
}

async function verifyTokenStep(token) {
  state.qrToken = extractQrTokenFromInput(token);
  if (!state.qrToken) {
    $("qrVerifyStatusText").textContent = state.desiredView === "status"
      ? "Verify your registered mobile number with OTP to view live ticket status."
      : "Verify your mobile number with OTP to raise a web ticket or check status.";
    $("universalPhoneBox")?.classList.remove("hidden");
    $("missingQrTokenBox")?.classList.add("hidden");
    $("phoneChallengeBox")?.classList.add("hidden");
    $("otpVerifyBox")?.classList.add("hidden");
    return false;
  }

  $("universalPhoneBox")?.classList.add("hidden");
  $("missingQrTokenBox")?.classList.add("hidden");
  $("qrVerifyStatusText").textContent = "Verifying your Customer QR pass on Highway Eye server...";
  try {
    const res = await verifyQrFn({ qt: state.qrToken });
    const data = res.data || {};
    state.maskedMobile = data.maskedMobile || "******";
    state.maskedName = data.maskedName || "Registered Customer";

    $("maskedCustomerNameText").textContent = state.maskedName;
    $("maskedMobileText").textContent = state.maskedMobile;
    $("qrVerifyStatusText").textContent = state.desiredView === "status"
      ? "QR Verified. Verify your registered mobile OTP to check your ticket status."
      : "QR Verified. Verify your registered mobile number with OTP to sign in.";
    $("phoneChallengeBox")?.classList.remove("hidden");
    return true;
  } catch (err) {
    const msg = err?.message || "Invalid or deactivated Customer QR code.";
    $("qrVerifyStatusText").textContent = msg;
    $("missingQrTokenBox")?.classList.remove("hidden");
    $("universalPhoneBox")?.classList.add("hidden");
    $("phoneChallengeBox")?.classList.add("hidden");
    $("otpVerifyBox")?.classList.add("hidden");
    showBanner(msg, true);
    return false;
  }
}

function getOrCreateRecaptcha() {
  if (state.recaptchaVerifier) {
    try {
      state.recaptchaVerifier.clear();
    } catch {
      // ignore
    }
    state.recaptchaVerifier = null;
  }
  state.recaptchaVerifier = new RecaptchaVerifier(auth, "recaptcha-container", {
    size: "normal"
  });
  return state.recaptchaVerifier;
}

async function handleSendOtp() {
  const usingUniversal = !state.qrToken;
  const mobileInput = (usingUniversal
    ? $("universalMobileInput")?.value
    : $("customerMobileInput")?.value)?.trim() || "";
  const lookupTicketId = ($("lookupTicketIdInput")?.value || state.highlightTicketId || "").trim().toUpperCase();

  if (mobileInput.replace(/\D/g, "").length < 10) {
    showBanner("Please enter your 10-digit registered mobile number.", true);
    return;
  }

  const btn = usingUniversal ? $("universalSendOtpBtn") : $("sendOtpBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Checking...";
  }
  try {
    const challengeRes = usingUniversal
      ? await phoneLookupFn({ mobileInput, ticketId: lookupTicketId })
      : await phoneChallengeFn({ qt: state.qrToken, mobileInput });

    const e164Phone = challengeRes.data?.e164Phone;
    if (!e164Phone) {
      throw new Error("Unable to confirm registered mobile number.");
    }
    state.e164Phone = e164Phone;
    state.maskedMobile = challengeRes.data?.maskedMobile || state.maskedMobile;
    if (lookupTicketId) state.highlightTicketId = lookupTicketId;

    if (btn) btn.textContent = "Sending OTP...";
    const verifier = getOrCreateRecaptcha();
    state.confirmationResult = await signInWithPhoneNumber(auth, e164Phone, verifier);
    $("otpVerifyBox")?.classList.remove("hidden");
    $("otpSentHint").textContent = `6-digit OTP sent to ${state.maskedMobile || e164Phone}.`;
    showBanner("OTP sent to your registered mobile number.");
  } catch (err) {
    showBanner(err?.message || "Unable to send OTP. Please check your number and reCAPTCHA.", true);
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = "Send OTP";
    }
  }
}

async function handleVerifyOtp() {
  const code = $("otpCodeInput")?.value.trim() || "";
  if (!state.confirmationResult) {
    showBanner("Please request an OTP first.", true);
    return;
  }
  if (!/^\d{6}$/.test(code)) {
    showBanner("Enter the valid 6-digit OTP code.", true);
    return;
  }

  const btn = $("verifyOtpBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Verifying...";
  }
  try {
    await state.confirmationResult.confirm(code);
    const claimed = await claimSessionFn({ qt: state.qrToken || "" });
    if (claimed.data?.customer) {
      showLoggedInDashboard(claimed.data.customer);
      showBanner("Mobile verified. Welcome to Highway Eye Customer Support.");
    }
  } catch (err) {
    showBanner(err?.message || "Invalid OTP code. Please try again.", true);
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = "Verify OTP & Login";
    }
  }
}


function syncPortalHighlightChips(categoryValue) {
  const wrap = $("portalHighlightedOptions");
  if (!wrap) return;
  wrap.querySelectorAll(".highlight-option-chip").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.category === categoryValue);
  });
}

function updatePortalChargeBanner() {
  const cat = $("portalCategory")?.value || "New CCTV Installation";
  const lat = state.gpsCaptured ? state.latitude : 0;
  const lng = state.gpsCaptured ? state.longitude : 0;
  const est = computeChargeEstimate(cat, lat, lng, state.freeServiceChecked);
  renderChargeBanner($("portalChargeBanner"), est, {
    checkboxId: "portalNewInstallWarrantyCheckbox",
    onWarrantyToggle: (checked) => {
      state.freeServiceChecked = checked;
      updatePortalChargeBanner();
    }
  });
  return est;
}

function updatePortalGpsUi() {
  const box = $("portalGpsBox");
  const statusEl = $("portalGpsStatus");
  const mapLink = $("portalGpsMapLink");
  const btn = $("portalCaptureGpsBtn");
  const ready = state.gpsCaptured && (state.latitude !== 0 || state.longitude !== 0);
  if (box) box.classList.toggle("ready", ready);
  if (btn) btn.textContent = ready ? "GPS Captured ✓ (Refresh)" : "Capture GPS Location *";
  if (statusEl) {
    statusEl.textContent = ready
      ? `Live GPS Locked: ${state.latitude.toFixed(6)}, ${state.longitude.toFixed(6)}`
      : "Required: Capture live GPS coordinates so our staff can navigate to your location.";
  }
  if (mapLink) {
    if (ready) {
      mapLink.href = `https://www.google.com/maps/dir/?api=1&destination=${state.latitude},${state.longitude}`;
      mapLink.textContent = `Open Captured Location (${state.latitude.toFixed(5)}, ${state.longitude.toFixed(5)})`;
      mapLink.classList.remove("hidden");
    } else {
      mapLink.classList.add("hidden");
    }
  }
  updatePortalChargeBanner();
}

function capturePortalGpsLocation() {
  if (!navigator.geolocation) {
    showBanner("GPS geolocation is not supported on this browser. Please enable Location.", true);
    return;
  }
  const btn = $("portalCaptureGpsBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Capturing GPS...";
  }
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      state.latitude = Number(pos.coords.latitude.toFixed(6));
      state.longitude = Number(pos.coords.longitude.toFixed(6));
      state.gpsCaptured = state.latitude !== 0 || state.longitude !== 0;
      if (btn) btn.disabled = false;
      updatePortalGpsUi();
      showBanner(`GPS captured (${state.latitude.toFixed(5)}, ${state.longitude.toFixed(5)}).`);
    },
    (err) => {
      if (btn) btn.disabled = false;
      updatePortalGpsUi();
      showBanner(err?.message || "Unable to read GPS location. Allow browser location permission and try again.", true);
    },
    { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 }
  );
}

async function loadCustomerTickets() {
  if (!auth.currentUser) return;
  const list = $("myTicketsList");
  const pill = $("myTicketsCountPill");
  if (list) {
    list.replaceChildren(el("p", "muted", "Loading your tickets..."));
  }
  try {
    const res = await getTicketsFn({ qt: state.qrToken || "" });
    state.tickets = Array.isArray(res.data?.tickets) ? res.data.tickets : [];
    if (pill) pill.textContent = `${state.tickets.length} tickets`;
    renderMyTickets();

    if (state.highlightTicketId) {
      const targetTid = state.highlightTicketId;
      const match = state.tickets.find(
        (t) => String(t.ticketId || "").toUpperCase() === targetTid || String(t.docId || "").toUpperCase() === targetTid
      );
      if (match) {
        state.highlightTicketId = "";
        openTicketDetailModal(match);
      }
    }
  } catch (err) {
    if (list) {
      list.replaceChildren(el("p", "muted", err?.message || "Unable to load tickets."));
    }
  }
}

function renderMyTickets() {
  const list = $("myTicketsList");
  if (!list) return;
  list.replaceChildren();
  if (state.tickets.length === 0) {
    list.append(el("p", "muted", "You have not raised any service tickets yet."));
    return;
  }
  for (const t of state.tickets) {
    const prioRaw = String(t.priority || "MEDIUM").toUpperCase();
    const isUrgent = prioRaw === "URGENT" || String(t.rawStatus || "").toUpperCase() === "URGENT";
    const card = el("div", isUrgent ? "list-row ticket-card-row ticket-urgent-highlight" : "list-row ticket-card-row");
    const left = el("div");
    const empLabel = t.assignedEmployee
      ? `Assigned: ${t.assignedEmployee}`
      : "Assigned Employee: Pending assignment";
    const remarksLabel = t.resolutionRemarks
      ? ` • Remarks: ${t.resolutionRemarks}`
      : "";
    if (isUrgent) {
      left.append(el("div", "urgent-priority-banner", "URGENT PRIORITY"));
    }
    const reachLabel = t.preferredAppointmentTime ? ` • Tech Reaching: ${t.preferredAppointmentTime}` : "";
    const chargeEst = computeChargeEstimate(
      t.category,
      t.latitude,
      t.longitude,
      Boolean(t.freeServiceApplied)
    );
    left.append(
      el("strong", "", `${t.ticketId} • ${t.category}`),
      el("div", "muted", `${t.description}`),
      el("div", "muted", `Created: ${formatDateTime(t.createdAtMs)}${reachLabel} • ${empLabel}${remarksLabel}`),
      createChargeTicketBadge(chargeEst)
    );

    const right = el("div", "form-actions");
    right.append(
      el("span", `pill ${priorityPillClass(prioRaw)}`, prioRaw === "NORMAL" ? "MEDIUM" : prioRaw),
      el("span", `pill ${statusPillClass(t.status)}`, t.status)
    );
    const waStatusUrl = `https://tickets.anamnetworks.com/customer.html?view=status&tid=${encodeURIComponent(t.ticketId)}`;
    const waSummary =
      `HIGHWAY EYE NETWORK — Ticket ${t.ticketId}\n` +
      `Status: ${t.status}\n` +
      `Category: ${t.category}\n` +
      `Check Status: ${waStatusUrl}`;
    const waBtn = el("a", "btn btn-green", "WhatsApp");
    waBtn.href = `https://wa.me/917300100108?text=${encodeURIComponent(waSummary)}`;
    waBtn.target = "_blank";
    waBtn.rel = "noopener noreferrer";
    right.append(waBtn);

    const viewBtn = el("button", "btn btn-outline", "Status & QR");
    viewBtn.type = "button";
    viewBtn.addEventListener("click", () => openTicketDetailModal(t));
    right.append(viewBtn);

    card.append(left, right);
    list.append(card);
  }
}

async function openTicketDetailModal(ticket) {
  const modal = $("ticketDetailModal");
  const body = $("ticketDetailBody");
  if (!modal || !body) return;
  $("detailModalTitle").textContent = `Ticket ${ticket.ticketId}`;
  body.replaceChildren();

  const hasGps = Number(ticket.latitude || 0) !== 0 || Number(ticket.longitude || 0) !== 0;
  const rows = [
    ["Ticket ID", ticket.ticketId],
    ["Priority", String(ticket.priority || "MEDIUM").toUpperCase()],
    ["Status", ticket.status],
    ["Service ID / Broadband ID", ticket.serviceId || "N/A"],
    ["Complaint Category", ticket.category],
    ["Description", ticket.description],
    ["Address", ticket.address],
    ...(hasGps ? [["Customer GPS", `${Number(ticket.latitude).toFixed(5)}, ${Number(ticket.longitude).toFixed(5)}`]] : []),
    ["Technician Reaching Date & Time", ticket.preferredAppointmentTime || "To be assigned"],
    ["Created Date", formatDateTime(ticket.createdAtMs)],
    ["Assigned Employee", ticket.assignedEmployee || "Awaiting Technician Pickup"],
    ["Resolution Remarks", ticket.resolutionRemarks || "No remarks added yet"]
  ];
  for (const [k, v] of rows) {
    const row = el("div", "detail-kv-row");
    row.append(el("span", "muted", k), el("strong", "", v));
    body.append(row);
  }

  const detailChargeEst = computeChargeEstimate(
    ticket.category,
    ticket.latitude,
    ticket.longitude,
    Boolean(ticket.freeServiceApplied)
  );
  const detailChargeCard = el("div", "charge-policy-card");
  renderChargeBanner(detailChargeCard, detailChargeEst);
  body.append(detailChargeCard);

  // Ticket Status Check QR Code block inside Details modal
  const statusQrUrl = buildStatusCheckQrUrl(ticket.ticketId);
  const qrBox = el("div", "admin-cust-qr-preview");
  const qrCanvas = document.createElement("canvas");
  qrCanvas.width = 136;
  qrCanvas.height = 136;
  const qrTextCol = el("div");
  qrTextCol.style.flex = "1 1 200px";
  const dlBtn = el("button", "btn btn-outline btn-xs", "Download Status QR PNG");
  dlBtn.type = "button";
  dlBtn.addEventListener("click", () => {
    const link = document.createElement("a");
    link.download = `ticket-status-qr-${ticket.ticketId}.png`;
    link.href = qrCanvas.toDataURL("image/png");
    link.click();
  });
  qrTextCol.append(
    el("strong", "", "Ticket Status Check QR Code"),
    el("div", "muted", `Scan anytime to track ${ticket.ticketId} with Mobile OTP.`),
    dlBtn
  );
  qrBox.append(qrCanvas, qrTextCol);
  body.append(qrBox);
  QRCode.toCanvas(qrCanvas, statusQrUrl, { width: 136, margin: 1 }, () => {});

  if (Array.isArray(ticket.photoUrls) && ticket.photoUrls.length > 0) {
    const directStorageUrls = ticket.photoUrls.filter((u) => typeof u === "string" && u.startsWith("https://"));
    const hasPortalPhotos = ticket.photoUrls.some((u) => typeof u === "string" && !u.startsWith("https://"));
    const photoWrap = el("div", "photo-preview-grid");
    for (const u of directStorageUrls) {
      const img = document.createElement("img");
      img.src = u;
      img.alt = `Ticket ${ticket.ticketId} attachment`;
      photoWrap.append(img);
    }
    if (directStorageUrls.length > 0) {
      body.append(photoWrap);
    }
    if (hasPortalPhotos) {
      const photoStatus = el("p", "muted", "Loading uploaded photos...");
      body.append(photoStatus);
      try {
        const res = await getTicketsFn({
          qt: state.qrToken || "",
          includePhotosForTicketId: ticket.docId
        });
        photoStatus.remove();
        const photos = res.data?.photos || [];
        if (photos.length > 0) {
          for (const p of photos) {
            if (p.dataUrl) {
              const img = document.createElement("img");
              img.src = p.dataUrl;
              img.alt = `Ticket ${ticket.ticketId} attachment`;
              photoWrap.append(img);
            }
          }
          if (!photoWrap.parentNode) body.append(photoWrap);
        }
      } catch {
        photoStatus.textContent = "Uploaded photos saved securely with Admin.";
      }
    }
  }

  modal.classList.remove("hidden");
}

function getDefaultPortalReach() {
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

function formatPortalReachDateTime(dateStr, timeStr) {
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

function setDefaultPortalReachInputs(force = false) {
  const def = getDefaultPortalReach();
  const dateEl = $("portalReachDate");
  const timeEl = $("portalReachTime");
  if (dateEl && (force || !dateEl.value)) dateEl.value = def.date;
  if (timeEl && (force || !timeEl.value)) timeEl.value = def.time;
}

async function handleSubmitTicket(ev) {
  ev.preventDefault();
  const serviceId = $("portalServiceId")?.value.trim() || "";
  const category = $("portalCategory")?.value || "New CCTV Installation";
  const rawPriority = String($("portalPriority")?.value || "MEDIUM").trim().toUpperCase();
  const priority = ["LOW", "MEDIUM", "HIGH", "URGENT"].includes(rawPriority) ? rawPriority : "MEDIUM";
  const reachDate = $("portalReachDate")?.value.trim() || "";
  const reachTime = $("portalReachTime")?.value.trim() || "";
  const preferredAppointmentTime = formatPortalReachDateTime(reachDate, reachTime).slice(0, 80);
  const address = $("portalAddress")?.value.trim() || "";
  const description = $("portalDescription")?.value.trim() || "";

  if (!preferredAppointmentTime) {
    showBanner("Please select the date and time when the technician should reach.", true);
    return;
  }
  if (description.length < 3) {
    showBanner("Please describe your issue (at least 3 characters).", true);
    return;
  }
  if (address.length < 2) {
    showBanner("Please enter your service address.", true);
    return;
  }
  if (!state.gpsCaptured || (state.latitude === 0 && state.longitude === 0)) {
    showBanner("GPS location is mandatory. Tap 'Capture GPS Location' before submitting.", true);
    $("portalCaptureGpsBtn")?.scrollIntoView({ behavior: "smooth", block: "center" });
    return;
  }

  const btn = $("submitPortalTicketBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Submitting...";
  }
  try {
    const res = await submitTicketFn({
      qt: state.qrToken || "",
      serviceId,
      category,
      priority,
      preferredAppointmentTime,
      address,
      description,
      latitude: state.latitude,
      longitude: state.longitude,
      photoUrls: []
    });
    const ticketId = res.data?.ticketId || res.data?.ticketNumber || "";
    $("portalDescription").value = "";
    if ($("portalPriority")) $("portalPriority").value = "MEDIUM";
    setDefaultPortalReachInputs(true);
    const submittedLat = state.latitude;
    const submittedLng = state.longitude;
    const submittedWarranty = state.freeServiceChecked;
    const submittedCharge = computeChargeEstimate(category, submittedLat, submittedLng, submittedWarranty);
    state.latitude = 0;
    state.longitude = 0;
    state.gpsCaptured = false;
    state.freeServiceChecked = false;
    updatePortalGpsUi();

    state.lastTicketId = ticketId;
    state.lastStatusQrUrl = buildStatusCheckQrUrl(ticketId);
    $("ticketSuccessTitle").textContent = `Ticket Registered: ${ticketId}`;
    $("ticketSuccessBody").textContent =
      `Your ticket (${category}) has been registered. Charges: ${submittedCharge.chargeLabel} (${submittedCharge.serviceAreaLabel}). Technician Reaching: ${preferredAppointmentTime}.`;
    const adminWaEl = $("portalAdminWhatsAppLink");
    if (adminWaEl) {
      const custName = state.customer?.name || $("portalCustName")?.value || "Customer";
      const custPhone = state.customer?.mobile || $("portalCustMobile")?.value || "";
      const waText =
        `HIGHWAY EYE NETWORK — NEW TICKET\n` +
        `Ticket: ${ticketId} | Priority: ${priority}\n` +
        `Customer: ${custName}${custPhone ? ` (${custPhone})` : ""}\n` +
        `Category: ${category}\n` +
        `Charges: ${submittedCharge.chargeLabel}\n` +
        `Distance: ${submittedCharge.serviceAreaLabel}\n` +
        `Address: ${address}\n` +
        `Details: ${description}\n` +
        `Tech Reaching: ${preferredAppointmentTime}\n` +
        `GPS Map: https://www.google.com/maps/dir/?api=1&destination=${submittedLat},${submittedLng}`;
      adminWaEl.href = `https://wa.me/917300100108?text=${encodeURIComponent(waText)}`;
    }
    if ($("successStatusQrUrl")) {
      $("successStatusQrUrl").textContent = state.lastStatusQrUrl;
    }
    const statusCanvas = $("successStatusQrCanvas");
    if (statusCanvas) {
      QRCode.toCanvas(statusCanvas, state.lastStatusQrUrl, { width: 140, margin: 1 }, () => {});
    }
    $("ticketSuccessCard")?.classList.remove("hidden");
    showBanner(`Ticket ${ticketId} created (Tech Reaching: ${preferredAppointmentTime}).`);
    loadCustomerTickets();
  } catch (err) {
    showBanner(err?.message || "Failed to submit ticket. Please try again.", true);
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = "Submit Ticket";
    }
  }
}

async function handleLogout() {
  await signOut(auth);
  state.confirmationResult = null;
  if ($("otpCodeInput")) $("otpCodeInput").value = "";
  $("otpVerifyBox")?.classList.add("hidden");
  showQrLoginScreen();
  showBanner("You have logged out safely.");
}

function bindEvents() {
  $("verifyManualQrBtn")?.addEventListener("click", () => {
    verifyTokenStep($("manualQrInput")?.value || "");
  });
  $("switchToMobileOtpBtn")?.addEventListener("click", () => {
    state.qrToken = "";
    verifyTokenStep("");
  });
  $("modeRaiseBtn")?.addEventListener("click", () => setAuthModeUi("raise"));
  $("modeStatusBtn")?.addEventListener("click", () => setAuthModeUi("status"));

  $("sendOtpBtn")?.addEventListener("click", handleSendOtp);
  $("universalSendOtpBtn")?.addEventListener("click", handleSendOtp);
  $("resendOtpBtn")?.addEventListener("click", handleSendOtp);
  $("verifyOtpBtn")?.addEventListener("click", handleVerifyOtp);
  $("customerLogoutBtn")?.addEventListener("click", handleLogout);
  $("dashLogoutBtn")?.addEventListener("click", handleLogout);
  $("tabBtnRaiseTicket")?.addEventListener("click", () => switchPortalView("raise"));
  $("tabBtnMyTickets")?.addEventListener("click", () => switchPortalView("status"));
  $("viewMyTicketsAfterSubmitBtn")?.addEventListener("click", () => switchPortalView("status"));
  $("refreshMyTicketsBtn")?.addEventListener("click", loadCustomerTickets);
  $("portalCaptureGpsBtn")?.addEventListener("click", capturePortalGpsLocation);
  $("portalTicketForm")?.addEventListener("submit", handleSubmitTicket);
  $("portalCategory")?.addEventListener("change", (ev) => {
    syncPortalHighlightChips(ev.target.value);
    updatePortalChargeBanner();
  });
  $("portalHighlightedOptions")?.addEventListener("click", (ev) => {
    const chip = ev.target.closest(".highlight-option-chip");
    if (!chip) return;
    const cat = chip.dataset.category;
    if (!cat) return;
    if ($("portalCategory")) $("portalCategory").value = cat;
    syncPortalHighlightChips(cat);
    updatePortalChargeBanner();
  });
  $("closeDetailModalBtn")?.addEventListener("click", () => {
    $("ticketDetailModal")?.classList.add("hidden");
  });
  $("downloadSuccessStatusQrBtn")?.addEventListener("click", () => {
    const canvas = $("successStatusQrCanvas");
    if (!canvas || !state.lastTicketId) return;
    const link = document.createElement("a");
    link.download = `ticket-status-qr-${state.lastTicketId}.png`;
    link.href = canvas.toDataURL("image/png");
    link.click();
  });
}

async function boot() {
  bindEvents();
  setDefaultPortalReachInputs(false);
  updatePortalChargeBanner();
  const initial = getInitialPortalParams();
  setAuthModeUi(initial.view);
  state.highlightTicketId = initial.tid;
  if (initial.tid && $("lookupTicketIdInput")) {
    $("lookupTicketIdInput").value = initial.tid;
  }

  await verifyTokenStep(initial.qt);

  onAuthStateChanged(auth, async (user) => {
    if (!user) {
      showQrLoginScreen();
      return;
    }
    if (user.phoneNumber) {
      try {
        const claimed = await claimSessionFn({ qt: state.qrToken || "" });
        if (claimed.data?.customer) {
          showLoggedInDashboard(claimed.data.customer);
        }
      } catch (err) {
        await signOut(auth);
        showQrLoginScreen();
        showBanner(err?.message || "Please verify OTP for this QR's registered customer.", true);
      }
    }
  });
}

boot();
