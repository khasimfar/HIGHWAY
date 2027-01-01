import { initializeApp } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app.js";
import {
  initializeAppCheck,
  ReCaptchaV3Provider
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-app-check.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  RecaptchaVerifier,
  signInWithPhoneNumber,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  addDoc,
  getDocs,
  query,
  where,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-firestore.js";
import { getFunctions, httpsCallable } from "https://www.gstatic.com/firebasejs/11.1.0/firebase-functions.js";
import {
  computeChargeEstimate,
  renderChargeBanner,
  createChargeTicketBadge
} from "./chargePolicy.js";
import { startWebPresence, stopWebPresence } from "./web-presence.js";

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

const DATABASE_ID = "ai-studio-android-highwaye-97ded8f8-df1a-467d-986f-d5589fba4ad3";
const auth = getAuth(app);
const db = getFirestore(app, DATABASE_ID);
const googleProvider = new GoogleAuthProvider();
googleProvider.setCustomParameters({ prompt: "select_account" });
const functions = getFunctions(app, "us-central1");

function isGmailSession() {
  const user = auth.currentUser;
  return Boolean(user && user.email && !user.phoneNumber);
}

const CLOSED_TICKET_STATUSES = new Set(["CLOSED", "COMPLETED", "RESOLVED"]);

function isTicketOpen(ticket) {
  const s = String(ticket?.rawStatus || ticket?.status || "OPEN").trim().toUpperCase();
  return !CLOSED_TICKET_STATUSES.has(s);
}

function findOpenTicketInList(tickets) {
  return (Array.isArray(tickets) ? tickets : []).find((t) => isTicketOpen(t)) || null;
}

function syncOpenTicketLimitBanner() {
  const banner = $("openTicketLimitBanner");
  const submitBtn = $("submitPortalTicketBtn");
  const openTkt = findOpenTicketInList(state.tickets);
  if (banner) {
    if (openTkt) {
      const tid = String(openTkt.ticketId || openTkt.ticketNumber || openTkt.docId || "");
      const st = String(openTkt.rawStatus || openTkt.status || "OPEN");
      banner.textContent = `One ID can raise only 1 open ticket at a time. Your old ticket (${tid} • ${st}) is still open — please wait until it is closed before raising a new ticket.`;
      banner.classList.remove("hidden");
    } else {
      banner.textContent = "";
      banner.classList.add("hidden");
    }
  }
  if (submitBtn && submitBtn.textContent !== "Submitting...") {
    submitBtn.disabled = Boolean(openTkt);
  }
}

async function getVerifiedTokenEmail(user, forceRefresh = false) {
  if (!user) return "";
  try {
    const tokenRes = await user.getIdTokenResult(forceRefresh);
    if (tokenRes?.claims?.email_verified === true && tokenRes?.claims?.email) {
      return String(tokenRes.claims.email).trim().toLowerCase().slice(0, 150);
    }
  } catch (err) {
    console.warn("Unable to read ID token claims:", err);
  }
  return "";
}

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
  ticketBucket: "ALL",
  latitude: 0,
  longitude: 0,
  gpsCaptured: false,
  siteVisitPhotoDataUrl: "",
  cameraProblemPhotoDataUrl: "",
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
      ? "Ticket Status Check"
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
  const isGmail = c.authMode === "gmail";
  $("custDashName").textContent = c.name || "Customer";
  $("custDashMeta").textContent = isGmail
    ? `Customer ID: ${c.customerId} • ${c.email || c.maskedMobile}`
    : `Customer ID: ${c.customerId} • ${c.maskedMobile || c.mobile}`;
  $("customerHeaderPill").textContent = isGmail
    ? (c.email || "Gmail Verified")
    : (c.maskedMobile || "Verified");

  const nameEl = $("portalCustName");
  const mobileEl = $("portalCustMobile");
  if (nameEl) {
    nameEl.readOnly = !isGmail;
    if (!isGmail || !nameEl.value.trim()) nameEl.value = c.name || "";
    nameEl.placeholder = isGmail ? "Enter your full name" : "";
  }
  $("portalCustId").value = c.customerId || "";
  if (mobileEl) {
    mobileEl.readOnly = !isGmail;
    if (!isGmail || !mobileEl.value.trim()) mobileEl.value = c.mobile || (isGmail ? "" : c.maskedMobile) || "";
    mobileEl.placeholder = isGmail ? "Enter 10-digit mobile number for callback" : "";
  }
  if (!$("portalServiceId").value.trim()) {
    $("portalServiceId").value = c.serviceId || "";
  }
  if (!$("portalAddress").value.trim()) {
    $("portalAddress").value = c.address || "";
  }
}

function showLoggedInDashboard(customer) {
  state.customer = customer;
  if (auth.currentUser) {
    startWebPresence(db, auth.currentUser, {
      userName: customer?.name || auth.currentUser.displayName || auth.currentUser.email || "Customer",
      userRole: "CUSTOMER",
      customerId: customer?.customerId || "WEB-CUST",
      portalLabel: "Web • Customer Portal"
    });
  }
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
  syncOpenTicketLimitBanner();
  $("customerPortalDashboard")?.classList.add("hidden");
  $("customerLogoutBtn")?.classList.add("hidden");
  $("qrAuthCard")?.classList.remove("hidden");
  $("customerHeaderPill").textContent = "Gmail / OTP Portal";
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
      : "Required: Tap Capture GPS Location so our technician can navigate to your exact site.";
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

function compressCustomerPhoto(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Could not read selected image."));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("Unsupported or corrupted image file."));
      img.onload = () => {
        const maxDim = 800;
        let w = img.naturalWidth || img.width;
        let h = img.naturalHeight || img.height;
        const scale = Math.min(1, maxDim / Math.max(w, h));
        w = Math.max(1, Math.round(w * scale));
        h = Math.max(1, Math.round(h * scale));
        const canvas = document.createElement("canvas");
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext("2d");
        if (!ctx) return reject(new Error("Unable to compress photo in this browser."));
        ctx.drawImage(img, 0, 0, w, h);
        for (const q of [0.68, 0.56, 0.44, 0.34]) {
          const out = canvas.toDataURL("image/jpeg", q);
          if (out.length <= 210000) return resolve(out);
        }
        const c2 = document.createElement("canvas");
        c2.width = Math.max(1, Math.round(w * 0.65));
        c2.height = Math.max(1, Math.round(h * 0.65));
        c2.getContext("2d").drawImage(img, 0, 0, c2.width, c2.height);
        const outSmall = c2.toDataURL("image/jpeg", 0.4);
        if (outSmall.length <= 220000) return resolve(outSmall);
        reject(new Error("Photo is too large after compression. Please pick a smaller image."));
      };
      img.src = String(reader.result || "");
    };
    reader.readAsDataURL(file);
  });
}

function clearPortalPhoto(kind) {
  const isSite = kind === "site";
  if (isSite) state.siteVisitPhotoDataUrl = "";
  else state.cameraProblemPhotoDataUrl = "";
  const input = $(isSite ? "portalSitePhotoInput" : "portalCameraPhotoInput");
  const preview = $(isSite ? "portalSitePhotoPreview" : "portalCameraPhotoPreview");
  const removeBtn = $(isSite ? "portalSitePhotoRemoveBtn" : "portalCameraPhotoRemoveBtn");
  const statusEl = $(isSite ? "portalSitePhotoStatus" : "portalCameraPhotoStatus");
  const box = $(isSite ? "portalSitePhotoBox" : "portalCameraPhotoBox");
  if (input) input.value = "";
  if (preview) {
    preview.src = "";
    preview.classList.add("hidden");
  }
  if (removeBtn) removeBtn.classList.add("hidden");
  if (box) box.classList.remove("ready");
  if (statusEl) {
    statusEl.textContent = isSite
      ? "Required: Capture or select 1 clear photo of the site / maintenance location."
      : "Required: Capture or select 1 clear photo of the camera / issue screen.";
  }
}

async function handlePortalPhotoChange(kind, ev) {
  const file = ev.target?.files?.[0];
  if (!file) {
    clearPortalPhoto(kind);
    return;
  }
  if (!String(file.type || "").startsWith("image/")) {
    clearPortalPhoto(kind);
    showBanner("Please select a valid image file.", true);
    return;
  }
  const isSite = kind === "site";
  const preview = $(isSite ? "portalSitePhotoPreview" : "portalCameraPhotoPreview");
  const removeBtn = $(isSite ? "portalSitePhotoRemoveBtn" : "portalCameraPhotoRemoveBtn");
  const statusEl = $(isSite ? "portalSitePhotoStatus" : "portalCameraPhotoStatus");
  const box = $(isSite ? "portalSitePhotoBox" : "portalCameraPhotoBox");
  if (statusEl) statusEl.textContent = "Compressing photo...";
  try {
    const dataUrl = await compressCustomerPhoto(file);
    if (isSite) state.siteVisitPhotoDataUrl = dataUrl;
    else state.cameraProblemPhotoDataUrl = dataUrl;
    if (preview) {
      preview.src = dataUrl;
      preview.classList.remove("hidden");
    }
    if (removeBtn) removeBtn.classList.remove("hidden");
    if (box) box.classList.add("ready");
    if (statusEl) {
      const kb = Math.round((dataUrl.length * 0.75) / 1024);
      statusEl.textContent = `Photo attached ✓ (${kb} KB)`;
    }
    setPortalSubmitError("");
  } catch (err) {
    clearPortalPhoto(kind);
    showBanner(err?.message || "Could not process photo.", true);
  }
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

function mapAuthErrorMessage(err) {
  const code = err?.code || "";
  const messages = {
    "auth/operation-not-allowed": "This sign-in method is disabled in Firebase Console. Go to Build -> Authentication -> Sign-in method -> Enable Email/Password & Google -> Save.",
    "auth/configuration-not-found": "Authentication is not configured yet in Firebase Console. Go to Build -> Authentication -> Get started.",
    "auth/invalid-credential": "Invalid email or password. Please check your credentials and try again.",
    "auth/wrong-password": "Incorrect password. Please try again.",
    "auth/user-not-found": "No account found for this email. Tap Create New Account first.",
    "auth/email-already-in-use": "An account with this email already exists. Tap Sign In instead.",
    "auth/weak-password": "Password must be at least 6 characters long.",
    "auth/invalid-email": "Please enter a valid email address.",
    "auth/too-many-requests": "Too many failed attempts. Please wait a minute and try again.",
    "auth/popup-blocked": "Popup was blocked by your browser. Please allow popups for this site and try again.",
    "auth/unauthorized-domain": "This domain is not yet authorized in Firebase Authentication -> Settings -> Authorized domains."
  };
  return messages[code] || err?.message || "Authentication failed. Please try again.";
}

function setCustomerAuthError(msg = "") {
  const box = $("customerAuthErrorBox");
  if (!box) return;
  if (!msg) {
    box.textContent = "";
    box.classList.add("hidden");
  } else {
    box.textContent = msg;
    box.classList.remove("hidden");
  }
}

async function handleGmailSignIn() {
  setCustomerAuthError("");
  const btn = $("customerGoogleSignInBtn");
  const label = btn?.querySelector("span");
  if (btn) btn.disabled = true;
  if (label) label.textContent = "Opening Gmail Sign-In...";
  try {
    await signInWithPopup(auth, googleProvider);
    showBanner("Signed in with Gmail successfully.");
  } catch (err) {
    const msg = mapAuthErrorMessage(err);
    setCustomerAuthError(msg);
    showBanner(msg, true);
  } finally {
    if (btn) btn.disabled = false;
    if (label) label.textContent = "Login with Gmail (Google)";
  }
}

async function handleEmailSignIn(ev) {
  ev.preventDefault();
  setCustomerAuthError("");
  const email = $("customerAuthEmail")?.value.trim() || "";
  const password = $("customerAuthPassword")?.value || "";
  if (!email || !email.includes("@")) {
    const msg = mapAuthErrorMessage({ code: "auth/invalid-email" });
    setCustomerAuthError(msg);
    showBanner(msg, true);
    return;
  }
  if (!password) {
    const msg = "Please enter your password.";
    setCustomerAuthError(msg);
    showBanner(msg, true);
    return;
  }
  const btn = $("customerEmailLoginBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Signing in...";
  }
  try {
    await signInWithEmailAndPassword(auth, email, password);
    if ($("customerAuthPassword")) $("customerAuthPassword").value = "";
    showBanner("Signed in successfully.");
  } catch (err) {
    const msg = mapAuthErrorMessage(err);
    setCustomerAuthError(msg);
    showBanner(msg, true);
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = "Sign In";
    }
  }
}

async function handleEmailSignUp() {
  setCustomerAuthError("");
  const email = $("customerAuthEmail")?.value.trim() || "";
  const password = $("customerAuthPassword")?.value || "";
  if (!email || !email.includes("@")) {
    const msg = mapAuthErrorMessage({ code: "auth/invalid-email" });
    setCustomerAuthError(msg);
    showBanner(msg, true);
    return;
  }
  if (password.length < 6) {
    const msg = mapAuthErrorMessage({ code: "auth/weak-password" });
    setCustomerAuthError(msg);
    showBanner(msg, true);
    return;
  }
  const btn = $("customerEmailSignupBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Creating...";
  }
  try {
    await createUserWithEmailAndPassword(auth, email, password);
    if ($("customerAuthPassword")) $("customerAuthPassword").value = "";
    showBanner("Account created! Welcome to Highway Eye Customer Support.");
  } catch (err) {
    const msg = mapAuthErrorMessage(err);
    setCustomerAuthError(msg);
    showBanner(msg, true);
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = "Create New Account";
    }
  }
}

function normalizeTicketDoc(docSnap) {
  const t = docSnap.data() || {};
  const createdAtMs = typeof t.createdAt?.toMillis === "function"
    ? t.createdAt.toMillis()
    : Number(t.createdAtMs || 0);
  const updatedAtMs = typeof t.updatedAt?.toMillis === "function"
    ? t.updatedAt.toMillis()
    : Number(t.updatedAtMs || createdAtMs);
  return {
    docId: docSnap.id,
    ticketId: String(t.ticketNumber || docSnap.id),
    ticketNumber: String(t.ticketNumber || docSnap.id),
    serviceId: String(t.serviceId || ""),
    category: String(t.category || "Other"),
    description: String(t.description || ""),
    address: String(t.address || ""),
    latitude: Number(t.latitude || 0),
    longitude: Number(t.longitude || 0),
    preferredAppointmentTime: String(t.preferredAppointmentTime || ""),
    priority: String(t.priority || "MEDIUM"),
    status: String(t.status || "OPEN"),
    rawStatus: String(t.status || "OPEN"),
    assignedEmployee: String(t.assignedStaffName || ""),
    resolutionRemarks: String(t.resolutionRemarks || ""),
    customerName: String(t.customerName || ""),
    customerMobile: String(t.customerMobile || ""),
    photoUrls: Array.isArray(t.photoUrls) ? t.photoUrls : [],
    freeServiceApplied: Boolean(t.freeServiceApplied),
    createdAtMs,
    updatedAtMs
  };
}

async function loadCustomerTickets() {
  if (!auth.currentUser) return;
  const list = $("myTicketsList");
  const pill = $("myTicketsCountPill");
  if (list) {
    list.replaceChildren(el("p", "muted", "Loading your tickets..."));
  }
  try {
    if (isGmailSession()) {
      const user = auth.currentUser;
      const verifiedEmail = await getVerifiedTokenEmail(user, false);
      const queries = [
        getDocs(query(collection(db, "service_tickets"), where("customerUid", "==", user.uid)))
      ];
      if (verifiedEmail) {
        queries.push(
          getDocs(query(collection(db, "service_tickets"), where("customerEmail", "==", verifiedEmail)))
        );
      }
      const results = await Promise.allSettled(queries);
      const merged = new Map();
      let anySuccess = false;
      for (const r of results) {
        if (r.status === "fulfilled") {
          anySuccess = true;
          r.value.forEach((docSnap) => merged.set(docSnap.id, normalizeTicketDoc(docSnap)));
        }
      }
      if (!anySuccess) {
        throw new Error("Unable to load tickets right now. Please try again.");
      }
      state.tickets = [...merged.values()].sort(
        (a, b) => (b.updatedAtMs || b.createdAtMs) - (a.updatedAtMs || a.createdAtMs)
      );
      if (state.tickets.length > 0) {
        const latest = state.tickets[0];
        if ($("portalCustMobile") && !$("portalCustMobile").value.trim() && latest.customerMobile) {
          $("portalCustMobile").value = latest.customerMobile;
        }
        if ($("portalAddress") && !$("portalAddress").value.trim() && latest.address) {
          $("portalAddress").value = latest.address;
        }
        if ($("portalServiceId") && !$("portalServiceId").value.trim() && latest.serviceId) {
          $("portalServiceId").value = latest.serviceId;
        }
      }
    } else {
      const res = await getTicketsFn({ qt: state.qrToken || "" });
      state.tickets = Array.isArray(res.data?.tickets) ? res.data.tickets : [];
    }

    if (pill) pill.textContent = `${state.tickets.length} tickets`;
    syncOpenTicketLimitBanner();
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

function getCustomerTicketBucket(t) {
  const s = String(t.rawStatus || t.status || "OPEN").trim().toUpperCase();
  const assigned = Boolean(String(t.assignedEmployee || "").trim());
  if (s === "CLOSED" || s === "COMPLETED" || s === "RESOLVED") return "CLOSED";
  if ((s === "NEW" || s === "AVAILABLE" || s === "OPEN") && !assigned) return "NEW";
  return "PENDING";
}

function buildCustomerTicketCard(t) {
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
  waBtn.href = `https://wa.me/917897898257?text=${encodeURIComponent(waSummary)}`;
  waBtn.target = "_blank";
  waBtn.rel = "noopener noreferrer";
  right.append(waBtn);

  const viewBtn = el("button", "btn btn-outline", "View Status");
  viewBtn.type = "button";
  viewBtn.addEventListener("click", () => openTicketDetailModal(t));
  right.append(viewBtn);

  card.append(left, right);
  return card;
}

function updateCustomerBucketTabs(newList, pendingList, closedList) {
  const total = newList.length + pendingList.length + closedList.length;
  if ($("custTabAll")) $("custTabAll").textContent = `All (${total})`;
  if ($("custTabNew")) $("custTabNew").textContent = `New (${newList.length})`;
  if ($("custTabPending")) $("custTabPending").textContent = `Pending (${pendingList.length})`;
  if ($("custTabClosed")) $("custTabClosed").textContent = `Closed (${closedList.length})`;
  const tabsWrap = $("myTicketsBucketTabs");
  if (tabsWrap) {
    tabsWrap.querySelectorAll("button[data-bucket]").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.bucket === state.ticketBucket);
    });
  }
}

function renderMyTickets() {
  const list = $("myTicketsList");
  if (!list) return;
  list.replaceChildren();

  const newTickets = state.tickets.filter((t) => getCustomerTicketBucket(t) === "NEW");
  const pendingTickets = state.tickets.filter((t) => getCustomerTicketBucket(t) === "PENDING");
  const closedTickets = state.tickets.filter((t) => getCustomerTicketBucket(t) === "CLOSED");
  updateCustomerBucketTabs(newTickets, pendingTickets, closedTickets);

  if (state.tickets.length === 0) {
    list.append(el("p", "muted", "You have not raised any service tickets yet."));
    return;
  }

  const sections = [
    { key: "NEW", title: "New Tickets", pillClass: "pill-blue", items: newTickets, emptyText: "No new tickets." },
    { key: "PENDING", title: "Pending Tickets", pillClass: "pill-saffron", items: pendingTickets, emptyText: "No pending tickets." },
    { key: "CLOSED", title: "Closed Tickets", pillClass: "pill-green", items: closedTickets, emptyText: "No closed tickets." }
  ].filter((sec) => state.ticketBucket === "ALL" || state.ticketBucket === sec.key);

  let renderedAny = false;
  for (const sec of sections) {
    if (state.ticketBucket === "ALL" && sec.items.length === 0) continue;
    renderedAny = true;
    const header = el("div", "section-head");
    header.style.margin = "8px 0 4px";
    header.append(
      el("strong", "", sec.title),
      el("span", `pill ${sec.pillClass}`, `${sec.items.length}`)
    );
    list.append(header);
    if (sec.items.length === 0) {
      list.append(el("p", "muted", sec.emptyText));
    } else {
      for (const t of sec.items) {
        list.append(buildCustomerTicketCard(t));
      }
    }
  }
  if (!renderedAny) {
    list.append(el("p", "muted", "No tickets found in this category."));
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

  if (Array.isArray(ticket.photoUrls) && ticket.photoUrls.length > 0) {
    const directStorageUrls = ticket.photoUrls.filter(
      (u) => typeof u === "string" && (u.startsWith("https://") || u.startsWith("data:image/"))
    );
    const hasPortalPhotos = ticket.photoUrls.some(
      (u) => typeof u === "string" && !u.startsWith("https://") && !u.startsWith("data:image/")
    );
    const photoWrap = el("div", "photo-preview-grid");
    directStorageUrls.forEach((u, i) => {
      const img = document.createElement("img");
      img.src = u;
      img.alt = i === 0 ? "Site Visit & Maintenance photo" : "Camera Problem photo";
      photoWrap.append(img);
    });
    if (directStorageUrls.length > 0) {
      body.append(photoWrap);
    }
    if (hasPortalPhotos && !isGmailSession()) {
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

function setPortalSubmitError(msg = "", whatsappUrl = "") {
  const box = $("portalSubmitErrorBox");
  if (!box) return;
  if (!msg) {
    box.replaceChildren();
    box.classList.add("hidden");
  } else {
    box.replaceChildren(document.createTextNode(msg));
    if (whatsappUrl) {
      const wrap = el("div", "");
      wrap.style.marginTop = "8px";
      const waLink = el("a", "btn btn-green", "Send Ticket on WhatsApp (7897898257)");
      waLink.href = whatsappUrl;
      waLink.target = "_blank";
      waLink.rel = "noopener noreferrer";
      wrap.append(waLink);
      box.append(wrap);
    }
    box.classList.remove("hidden");
    box.scrollIntoView({ behavior: "smooth", block: "center" });
  }
}

async function handleSubmitTicket(ev) {
  ev.preventDefault();
  setPortalSubmitError("");
  const serviceId = $("portalServiceId")?.value.trim() || "";
  const category = $("portalCategory")?.value || "New CCTV Installation";
  const rawPriority = String($("portalPriority")?.value || "MEDIUM").trim().toUpperCase();
  const priority = ["LOW", "MEDIUM", "HIGH", "URGENT"].includes(rawPriority) ? rawPriority : "MEDIUM";
  const reachDate = $("portalReachDate")?.value.trim() || "";
  const reachTime = $("portalReachTime")?.value.trim() || "";
  const preferredAppointmentTime = formatPortalReachDateTime(reachDate, reachTime).slice(0, 80);
  const address = $("portalAddress")?.value.trim() || "";
  const description = $("portalDescription")?.value.trim() || "";

  const gmailMode = isGmailSession();
  const custNameInput = $("portalCustName")?.value.trim() || state.customer?.name || "";
  const custMobileInput = $("portalCustMobile")?.value.trim() || state.customer?.mobile || "";

  if (!auth.currentUser) {
    const msg = "Please sign in first before submitting a ticket.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    return;
  }
  if (gmailMode && custNameInput.length < 2) {
    const msg = "Please enter your full name.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    $("portalCustName")?.focus();
    return;
  }
  if (gmailMode && custMobileInput.replace(/\D/g, "").length < 10) {
    const msg = "Please enter a valid 10-digit mobile number so our technician can reach you.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    $("portalCustMobile")?.focus();
    return;
  }
  if (!preferredAppointmentTime) {
    const msg = "Please select the date and time when the technician should reach.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    return;
  }
  if (address.length < 2) {
    const msg = "Please enter your service address.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    $("portalAddress")?.focus();
    return;
  }
  if (description.length < 3) {
    const msg = "Please describe your issue (at least 3 characters).";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    $("portalDescription")?.focus();
    return;
  }
  const submitLat = Number(state.latitude);
  const submitLng = Number(state.longitude);
  if (!state.gpsCaptured || !Number.isFinite(submitLat) || !Number.isFinite(submitLng) || (submitLat === 0 && submitLng === 0)) {
    const msg = "Live GPS location is mandatory to raise a customer ticket. Tap 'Capture GPS Location *' first.";
    setPortalSubmitError(msg);
    showBanner(msg, true);
    $("portalCaptureGpsBtn")?.scrollIntoView({ behavior: "smooth", block: "center" });
    return;
  }
  const attachedPhotoUrls = [];
  const draftCharge = computeChargeEstimate(category, submitLat, submitLng, state.freeServiceChecked);
  const draftWaText =
    `HIGHWAY EYE NETWORK — NEW TICKET\n` +
    `Priority: ${priority}\n` +
    `Customer: ${custNameInput}${custMobileInput ? ` (${custMobileInput})` : ""}\n` +
    `Category: ${category}\n` +
    `Charges: ${draftCharge.chargeLabel}\n` +
    `Distance: ${draftCharge.serviceAreaLabel}\n` +
    `Address: ${address}\n` +
    `Details: ${description}\n` +
    `Tech Reaching: ${preferredAppointmentTime}\n` +
    `GPS Map: https://www.google.com/maps/dir/?api=1&destination=${submitLat},${submitLng}`;
  const draftWaUrl = `https://wa.me/917897898257?text=${encodeURIComponent(draftWaText)}`;

  const btn = $("submitPortalTicketBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Submitting...";
  }
  try {
    // 1 ID can raise only 1 open ticket at a time — run a live check before creating
    let existingOpen = findOpenTicketInList(state.tickets);
    if (gmailMode) {
      const user = auth.currentUser;
      const verifiedEmail = await getVerifiedTokenEmail(user, false);
      const checkQueries = [
        getDocs(query(collection(db, "service_tickets"), where("customerUid", "==", user.uid)))
      ];
      if (verifiedEmail) {
        checkQueries.push(
          getDocs(query(collection(db, "service_tickets"), where("customerEmail", "==", verifiedEmail)))
        );
      }
      const checkResults = await Promise.allSettled(checkQueries);
      const liveDocs = new Map();
      for (const r of checkResults) {
        if (r.status === "fulfilled") {
          r.value.forEach((d) => liveDocs.set(d.id, normalizeTicketDoc(d)));
        }
      }
      if (liveDocs.size > 0) {
        state.tickets = [...liveDocs.values()].sort(
          (a, b) => (b.updatedAtMs || b.createdAtMs) - (a.updatedAtMs || a.createdAtMs)
        );
        existingOpen = findOpenTicketInList(state.tickets);
      }
    } else {
      try {
        const latestRes = await getTicketsFn({ qt: state.qrToken || "" });
        if (Array.isArray(latestRes.data?.tickets)) {
          state.tickets = latestRes.data.tickets;
          existingOpen = findOpenTicketInList(state.tickets);
        }
      } catch {
        // Fall back to server-side guard inside submitCustomerPortalTicket
      }
    }
    if (existingOpen) {
      const openTid = String(existingOpen.ticketId || existingOpen.ticketNumber || existingOpen.docId || "");
      const openStatus = String(existingOpen.rawStatus || existingOpen.status || "OPEN");
      syncOpenTicketLimitBanner();
      const limitMsg = `One ID can raise only 1 open ticket at a time. Ticket ${openTid} (${openStatus}) is still open. Please wait until it is closed before raising a new ticket.`;
      setPortalSubmitError(limitMsg);
      showBanner(limitMsg, true);
      return;
    }

    let ticketId = "";
    let createdDocId = "";
    if (gmailMode) {
      const user = auth.currentUser;
      const emailLower = await getVerifiedTokenEmail(user, false);
      const year = new Date().getFullYear();
      const randNum = String(Math.floor(10000 + Math.random() * 90000));
      ticketId = `HEN-${year}-${randNum}`;
      const customerId = String(state.customer?.customerId || `HEN-GM-${user.uid.slice(0, 6).toUpperCase()}`).slice(0, 60);
      const hasGps = submitLat !== 0 || submitLng !== 0;
      const navUrl = hasGps
        ? `https://www.google.com/maps/dir/?api=1&destination=${submitLat},${submitLng}`
        : "Address provided";
      const gpsSummary = hasGps ? `GPS: ${submitLat}, ${submitLng}` : "GPS: Not attached";
      const urgentPrefix = priority === "URGENT" ? "[URGENT] " : "";

      const ticketPayload = {
        ticketNumber: ticketId,
        customerUid: user.uid,
        customerId,
        customerName: custNameInput.slice(0, 100),
        customerMobile: custMobileInput.slice(0, 24),
        customerEmail: emailLower,
        serviceId: serviceId.slice(0, 80),
        address: address.slice(0, 250),
        category,
        description: description.slice(0, 1200),
        photoUri1: "",
        photoUri2: "",
        photoUrls: attachedPhotoUrls,
        beforePhotoUri1: "",
        beforePhotoUri2: "",
        latitude: submitLat,
        longitude: submitLng,
        preferredAppointmentTime,
        assignedStaffUid: "",
        assignedStaffName: "",
        priority,
        status: "OPEN",
        resolutionRemarks: "",
        aiCallConsent: true,
        aiOptOut: false,
        aiConfirmationStatus: "PENDING",
        arrivalNotified: false,
        dailyWorkPhotoUris: [],
        dailyWorkLogs: [],
        dailyWorkNotes: "",
        completionNotes: "",
        completionPhotoUri1: "",
        completionPhotoUri2: "",
        completionPhotoUris: [],
        customerSignatureData: "",
        completedAtMs: 0,
        reopenCount: 0,
        adminApprovalStatus: "PENDING",
        adminApprovedBy: "",
        pdfSharedWithCustomer: false,
        railwireTicketId: "",
        railwireSyncStatus: "NOT_CONNECTED",
        railwireLastSyncMs: 0,
        railwireError: "",
        sourceChannel: "WEB_PORTAL",
        whatsappSenderPhone: "",
        whatsappMessageId: "",
        senderEmail: emailLower,
        emailSubject: "",
        emailMessageId: "",
        createdBy: user.uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      };

      let savedViaFunction = false;
      try {
        const ticketDocRef = await addDoc(collection(db, "service_tickets"), ticketPayload);
        createdDocId = ticketDocRef.id;
      } catch (writeErr) {
        if (writeErr?.code !== "permission-denied") {
          throw writeErr;
        }
        // Retry once after forcing an auth token refresh so email_verified/email claims stay current
        const refreshedEmail = await getVerifiedTokenEmail(user, true);
        ticketPayload.customerEmail = refreshedEmail;
        ticketPayload.senderEmail = refreshedEmail;
        ticketPayload.createdAt = serverTimestamp();
        ticketPayload.updatedAt = serverTimestamp();
        try {
          const retryRef = await addDoc(collection(db, "service_tickets"), ticketPayload);
          createdDocId = retryRef.id;
        } catch (retryErr) {
          if (retryErr?.code !== "permission-denied") {
            throw retryErr;
          }
          // Fall back to the server Cloud Function (handles verified web Email/Google users when client rules reject)
          try {
            const res = await submitTicketFn({
              qt: "",
              authMode: "web",
              customerName: custNameInput.slice(0, 100),
              customerMobile: custMobileInput.slice(0, 24),
              serviceId,
              category,
              priority,
              preferredAppointmentTime,
              address,
              description,
              latitude: submitLat,
              longitude: submitLng,
              photoUrls: attachedPhotoUrls
            });
            ticketId = res.data?.ticketId || res.data?.ticketNumber || ticketId;
            createdDocId = res.data?.ticketDocId || ticketId;
            savedViaFunction = true;
          } catch (fnErr) {
            console.error("Cloud Function fallback ticket submit error:", fnErr);
            const fallbackErr = new Error(
              "Unable to save ticket right now: direct save was denied by live Firestore rules and the backup ticket service returned an error. Admin must deploy the updated rules & Cloud Functions."
            );
            fallbackErr.code = String(fnErr?.code || "functions/internal");
            fallbackErr.isServerDeployError = true;
            throw fallbackErr;
          }
        }
      }

      if (!savedViaFunction) {
        const notifBase = {
          ticketId: createdDocId,
          ticketNumber: ticketId,
          read: false,
          createdBy: user.uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        };
        await Promise.allSettled([
          addDoc(collection(db, "customer_notifications"), {
            ...notifBase,
            targetUid: "ADMIN_BROADCAST",
            targetRole: "ADMIN",
            title: `${urgentPrefix}New Customer Ticket (${ticketId})`.slice(0, 120),
            message: `${custNameInput} raised ${category} (${priority}) (${address}) • Tech Reaching: ${preferredAppointmentTime} • ${gpsSummary} • Nav: ${navUrl}`.slice(0, 500),
            type: "TICKET_NEW"
          }),
          addDoc(collection(db, "customer_notifications"), {
            ...notifBase,
            targetUid: "STAFF_BROADCAST",
            targetRole: "STAFF",
            title: `${urgentPrefix}Navigate Customer ${ticketId} (${category})`.slice(0, 120),
            message: `${custNameInput} • ${address} • Tech Reaching: ${preferredAppointmentTime} • Priority: ${priority} • ${gpsSummary} • Navigate: ${navUrl}`.slice(0, 500),
            type: "TICKET_AVAILABLE"
          }),
          addDoc(collection(db, "customer_notifications"), {
            ...notifBase,
            targetUid: user.uid,
            targetRole: "CUSTOMER",
            title: `Ticket Raised (${ticketId})`.slice(0, 120),
            message: `Your ${category} ticket (${priority}) has been raised. Expected reach: ${preferredAppointmentTime}.`.slice(0, 500),
            type: "TICKET_RAISED_CONFIRM"
          })
        ]);
      }
    } else {
      const res = await submitTicketFn({
        qt: state.qrToken || "",
        serviceId,
        category,
        priority,
        preferredAppointmentTime,
        address,
        description,
        latitude: submitLat,
        longitude: submitLng,
        photoUrls: attachedPhotoUrls
      });
      ticketId = res.data?.ticketId || res.data?.ticketNumber || "";
      createdDocId = res.data?.ticketDocId || ticketId;
    }

    const nowMs = Date.now();
    // Immediately reflect new ticket in local list before refetch finishes
    state.tickets.unshift({
      docId: createdDocId || ticketId,
      ticketId,
      ticketNumber: ticketId,
      serviceId,
      category,
      description,
      address,
      latitude: submitLat,
      longitude: submitLng,
      preferredAppointmentTime,
      priority,
      status: "OPEN",
      rawStatus: "OPEN",
      assignedEmployee: "",
      resolutionRemarks: "",
      customerName: custNameInput,
      customerMobile: custMobileInput,
      photoUrls: attachedPhotoUrls,
      freeServiceApplied: Boolean(state.freeServiceChecked),
      createdAtMs: nowMs,
      updatedAtMs: nowMs
    });
    if ($("myTicketsCountPill")) {
      $("myTicketsCountPill").textContent = `${state.tickets.length} tickets`;
    }
    renderMyTickets();

    $("portalDescription").value = "";
    if ($("portalPriority")) $("portalPriority").value = "MEDIUM";
    setDefaultPortalReachInputs(true);
    const submittedWarranty = state.freeServiceChecked;
    const submittedCharge = computeChargeEstimate(category, submitLat, submitLng, submittedWarranty);
    state.latitude = 0;
    state.longitude = 0;
    state.gpsCaptured = false;
    state.freeServiceChecked = false;
    clearPortalPhoto("site");
    clearPortalPhoto("camera");
    updatePortalGpsUi();

    state.lastTicketId = ticketId;
    state.lastStatusQrUrl = buildStatusCheckQrUrl(ticketId);
    $("ticketSuccessTitle").textContent = `Ticket Registered: ${ticketId}`;
    $("ticketSuccessBody").textContent =
      `Your ticket (${category}) has been registered. Charges: ${submittedCharge.chargeLabel} (${submittedCharge.serviceAreaLabel}). Technician Reaching: ${preferredAppointmentTime}.`;
    const adminWaEl = $("portalAdminWhatsAppLink");
    if (adminWaEl) {
      const gpsLine = (submitLat !== 0 || submitLng !== 0)
        ? `GPS Map: https://www.google.com/maps/dir/?api=1&destination=${submitLat},${submitLng}`
        : `GPS: Not attached (use address)`;
      const waText =
        `HIGHWAY EYE NETWORK — NEW TICKET\n` +
        `Ticket: ${ticketId} | Priority: ${priority}\n` +
        `Customer: ${custNameInput}${custMobileInput ? ` (${custMobileInput})` : ""}\n` +
        `Category: ${category}\n` +
        `Charges: ${submittedCharge.chargeLabel}\n` +
        `Distance: ${submittedCharge.serviceAreaLabel}\n` +
        `Address: ${address}\n` +
        `Details: ${description}\n` +
        `Tech Reaching: ${preferredAppointmentTime}\n` +
        gpsLine;
      adminWaEl.href = `https://wa.me/917897898257?text=${encodeURIComponent(waText)}`;
    }
    const successCard = $("ticketSuccessCard");
    successCard?.classList.remove("hidden");
    successCard?.scrollIntoView({ behavior: "smooth", block: "center" });
    showBanner(`Ticket ${ticketId} created (Tech Reaching: ${preferredAppointmentTime}).`);
    loadCustomerTickets();
  } catch (err) {
    console.error("Customer ticket submit error:", err);
    const code = String(err?.code || "").toLowerCase();
    const rawMsg = String(err?.message || "").trim();
    const isPermDenied = code === "permission-denied" || code === "functions/permission-denied";
    const isInternalOrMissing =
      err?.isServerDeployError ||
      code === "internal" ||
      code === "functions/internal" ||
      code === "functions/not-found" ||
      code === "functions/unavailable" ||
      rawMsg.toLowerCase() === "internal";
    let msg;
    if (isPermDenied) {
      msg = "Permission denied saving your ticket. Admin needs to deploy the updated Firestore rules and ticket service. Meanwhile, tap below to send your ticket directly on WhatsApp.";
    } else if (isInternalOrMissing) {
      msg = err?.isServerDeployError
        ? rawMsg
        : "Server error while saving your ticket. The live ticket Cloud Function needs to be redeployed by Admin. Meanwhile, tap below to send your ticket directly on WhatsApp.";
    } else {
      msg = rawMsg || "Failed to submit ticket. Please try again.";
    }
    setPortalSubmitError(msg, (isPermDenied || isInternalOrMissing) ? draftWaUrl : "");
    showBanner(msg, true);
  } finally {
    if (btn) {
      btn.textContent = "Submit Ticket";
      btn.disabled = Boolean(findOpenTicketInList(state.tickets));
    }
  }
}

async function handleLogout() {
  await stopWebPresence();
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

  $("customerGoogleSignInBtn")?.addEventListener("click", handleGmailSignIn);
  $("customerEmailAuthForm")?.addEventListener("submit", handleEmailSignIn);
  $("customerEmailSignupBtn")?.addEventListener("click", handleEmailSignUp);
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
  $("myTicketsBucketTabs")?.addEventListener("click", (ev) => {
    const btn = ev.target.closest("button[data-bucket]");
    if (!btn) return;
    state.ticketBucket = btn.dataset.bucket || "ALL";
    renderMyTickets();
  });
  $("portalCaptureGpsBtn")?.addEventListener("click", capturePortalGpsLocation);
  $("portalSitePhotoInput")?.addEventListener("change", (ev) => handlePortalPhotoChange("site", ev));
  $("portalSitePhotoRemoveBtn")?.addEventListener("click", () => clearPortalPhoto("site"));
  $("portalCameraPhotoInput")?.addEventListener("change", (ev) => handlePortalPhotoChange("camera", ev));
  $("portalCameraPhotoRemoveBtn")?.addEventListener("click", () => clearPortalPhoto("camera"));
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
      await stopWebPresence();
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
    } else if (user.email) {
      const emailLower = String(user.email || "").trim().toLowerCase();
      showLoggedInDashboard({
        customerDocId: user.uid,
        customerId: `HEN-GM-${user.uid.slice(0, 6).toUpperCase()}`,
        name: String(user.displayName || emailLower.split("@")[0] || "Customer").slice(0, 100),
        email: emailLower,
        mobile: "",
        maskedMobile: emailLower,
        serviceId: "",
        address: "",
        planName: "Gmail Portal Customer",
        authMode: "gmail"
      });
    }
  });
}

boot();
