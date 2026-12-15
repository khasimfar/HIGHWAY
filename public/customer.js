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
import {
  getStorage,
  ref,
  uploadBytes,
  getDownloadURL
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-storage.js";
import QRCode from "https://cdn.jsdelivr.net/npm/qrcode@1.5.4/+esm";

const firebaseConfig = {
  apiKey: "AIzaSyB9pPg_QgXn2Qo0wJbjcfZ312mSbjrA-kw",
  authDomain: "gen-lang-client-0087227699.firebaseapp.com",
  projectId: "gen-lang-client-0087227699",
  storageBucket: "gen-lang-client-0087227699.firebasestorage.app",
  messagingSenderId: "106195162665",
  appId: "1:106195162665:android:cf1dd3b5fa88b8f966ee38"
};

const MAX_PHOTO_BYTES = 5 * 1024 * 1024;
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
const storage = getStorage(app);
const functions = getFunctions(app, "us-central1");

async function uploadComplaintPhoto(file) {
  const user = auth.currentUser;

  if (!user) {
    throw new Error("Customer is not logged in");
  }

  const filePath =
    `complaint_photos/${user.uid}/${Date.now()}_${file.name}`;

  const photoRef = ref(storage, filePath);

  await uploadBytes(photoRef, file, {
    contentType: file.type
  });

  const photoURL = await getDownloadURL(photoRef);

  return {
    photoPath: filePath,
    photoURL: photoURL
  };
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
  selectedPhotoFiles: [],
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

function compressImageToDataUrl(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Unable to read image file."));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("Unsupported image format."));
      img.onload = () => {
        const maxDim = 900;
        let { width, height } = img;
        if (width > maxDim || height > maxDim) {
          const ratio = Math.min(maxDim / width, maxDim / height);
          width = Math.round(width * ratio);
          height = Math.round(height * ratio);
        }
        const canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext("2d");
        ctx.drawImage(img, 0, 0, width, height);
        const dataUrl = canvas.toDataURL("image/jpeg", 0.72);
        resolve(dataUrl);
      };
      img.src = String(reader.result || "");
    };
    reader.readAsDataURL(file);
  });
}

function renderPhotoPreviews() {
  const grid = $("portalPhotoPreviewGrid");
  if (!grid) return;
  grid.replaceChildren();
  state.selectedPhotoFiles.forEach((item, idx) => {
    const wrap = el("div", "photo-preview-item");
    const img = document.createElement("img");
    img.src = item.previewUrl;
    img.alt = `Selected fault photo ${idx + 1}`;
    const rmBtn = el("button", "btn btn-outline btn-xs", "Remove");
    rmBtn.type = "button";
    rmBtn.addEventListener("click", () => {
      if (item.previewUrl?.startsWith("blob:")) {
        URL.revokeObjectURL(item.previewUrl);
      }
      state.selectedPhotoFiles.splice(idx, 1);
      renderPhotoPreviews();
    });
    wrap.append(img, rmBtn);
    grid.append(wrap);
  });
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
    const card = el("div", "list-row ticket-card-row");
    const left = el("div");
    const empLabel = t.assignedEmployee
      ? `Assigned: ${t.assignedEmployee}`
      : "Assigned Employee: Pending assignment";
    const remarksLabel = t.resolutionRemarks
      ? ` • Remarks: ${t.resolutionRemarks}`
      : "";
    left.append(
      el("strong", "", `${t.ticketId} • ${t.category}`),
      el("div", "muted", `${t.description}`),
      el("div", "muted", `Created: ${formatDateTime(t.createdAtMs)} • ${empLabel}${remarksLabel}`)
    );

    const right = el("div", "form-actions");
    right.append(el("span", `pill ${statusPillClass(t.status)}`, t.status));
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

  const rows = [
    ["Ticket ID", ticket.ticketId],
    ["Status", ticket.status],
    ["Service ID / Broadband ID", ticket.serviceId || "N/A"],
    ["Complaint Category", ticket.category],
    ["Description", ticket.description],
    ["Address", ticket.address],
    ["Created Date", formatDateTime(ticket.createdAtMs)],
    ["Assigned Employee", ticket.assignedEmployee || "Awaiting Technician Pickup"],
    ["Resolution Remarks", ticket.resolutionRemarks || "No remarks added yet"]
  ];
  for (const [k, v] of rows) {
    const row = el("div", "detail-kv-row");
    row.append(el("span", "muted", k), el("strong", "", v));
    body.append(row);
  }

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
    if (directStorageUrls.length > 0) {
      const photoWrap = el("div", "photo-preview-grid");
      for (const u of directStorageUrls) {
        const img = document.createElement("img");
        img.src = u;
        img.alt = `Ticket ${ticket.ticketId} attachment`;
        photoWrap.append(img);
      }
      body.append(photoWrap);
    } else {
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
          const photoWrap = el("div", "photo-preview-grid");
          for (const p of photos) {
            if (p.dataUrl) {
              const img = document.createElement("img");
              img.src = p.dataUrl;
              img.alt = `Ticket ${ticket.ticketId} attachment`;
              photoWrap.append(img);
            }
          }
          body.append(photoWrap);
        }
      } catch {
        photoStatus.textContent = "Uploaded photos saved securely with Admin.";
      }
    }
  }

  modal.classList.remove("hidden");
}

async function handleSubmitTicket(ev) {
  ev.preventDefault();
  const serviceId = $("portalServiceId")?.value.trim() || "";
  const category = $("portalCategory")?.value || "Internet Not Working";
  const address = $("portalAddress")?.value.trim() || "";
  const description = $("portalDescription")?.value.trim() || "";

  if (description.length < 3) {
    showBanner("Please describe your issue (at least 3 characters).", true);
    return;
  }
  if (address.length < 2) {
    showBanner("Please enter your service address.", true);
    return;
  }

  const btn = $("submitPortalTicketBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = state.selectedPhotoFiles.length > 0 ? "Uploading Photos..." : "Submitting...";
  }
  try {
    const uploadedPhotoUrls = [];
    for (const item of state.selectedPhotoFiles.slice(0, 2)) {
      const uploaded = await uploadComplaintPhoto(item.file);
      uploadedPhotoUrls.push(uploaded.photoURL);
    }
    if (btn) btn.textContent = "Submitting...";
    const res = await submitTicketFn({
      qt: state.qrToken || "",
      serviceId,
      category,
      address,
      description,
      photoUrls: uploadedPhotoUrls
    });
    const ticketId = res.data?.ticketId || res.data?.ticketNumber || "";
    $("portalDescription").value = "";
    for (const item of state.selectedPhotoFiles) {
      if (item.previewUrl?.startsWith("blob:")) URL.revokeObjectURL(item.previewUrl);
    }
    state.selectedPhotoFiles = [];
    if ($("portalPhotosInput")) $("portalPhotosInput").value = "";
    renderPhotoPreviews();

    state.lastTicketId = ticketId;
    state.lastStatusQrUrl = buildStatusCheckQrUrl(ticketId);
    $("ticketSuccessTitle").textContent = `Ticket Registered: ${ticketId}`;
    $("ticketSuccessBody").textContent =
      `Your complaint (${category}) has been saved with status OPEN. Scan the Status Check QR below anytime to track updates.`;
    if ($("successStatusQrUrl")) {
      $("successStatusQrUrl").textContent = state.lastStatusQrUrl;
    }
    const statusCanvas = $("successStatusQrCanvas");
    if (statusCanvas) {
      QRCode.toCanvas(statusCanvas, state.lastStatusQrUrl, { width: 140, margin: 1 }, () => {});
    }
    $("ticketSuccessCard")?.classList.remove("hidden");
    showBanner(`Ticket ${ticketId} created successfully.`);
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
  $("portalTicketForm")?.addEventListener("submit", handleSubmitTicket);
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

  $("portalPhotosInput")?.addEventListener("change", async (ev) => {
    const files = [...(ev.target?.files || [])].slice(0, 2);
    for (const oldItem of state.selectedPhotoFiles) {
      if (oldItem.previewUrl?.startsWith("blob:")) URL.revokeObjectURL(oldItem.previewUrl);
    }
    const next = [];
    for (const file of files) {
      if (!file.type || !file.type.startsWith("image/")) {
        showBanner("Only image files can be uploaded.", true);
        continue;
      }
      if (file.size <= 0 || file.size > MAX_PHOTO_BYTES) {
        showBanner(`${file.name} exceeds 5 MB limit.`, true);
        continue;
      }
      try {
        const previewUrl = URL.createObjectURL(file);
        next.push({ file, name: file.name, previewUrl });
      } catch {
        const dataUrl = await compressImageToDataUrl(file);
        next.push({ file, name: file.name, previewUrl: dataUrl });
      }
    }
    state.selectedPhotoFiles = next;
    renderPhotoPreviews();
  });
}

async function boot() {
  bindEvents();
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
