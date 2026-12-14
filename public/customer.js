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

const firebaseConfig = {
  apiKey: "AIzaSyB9pPg_QgXn2Qo0wJbjcfZ312mSbjrA-kw",
  authDomain: "gen-lang-client-0087227699.firebaseapp.com",
  projectId: "gen-lang-client-0087227699",
  storageBucket: "gen-lang-client-0087227699.firebasestorage.app",
  messagingSenderId: "106195162665",
  appId: "1:106195162665:android:cf1dd3b5fa88b8f966ee38"
};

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
  maskedMobile: "",
  maskedName: "",
  e164Phone: "",
  confirmationResult: null,
  recaptchaVerifier: null,
  customer: null,
  tickets: [],
  photoUploads: []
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

function getInitialQrToken() {
  const params = new URLSearchParams(window.location.search);
  const qt = params.get("qt");
  if (qt) return qt.trim();
  if (window.location.hash.includes("qt=")) {
    const hashParams = new URLSearchParams(window.location.hash.replace(/^#/, ""));
    return (hashParams.get("qt") || "").trim();
  }
  return "";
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
  loadCustomerTickets();
}

function showQrLoginScreen() {
  state.customer = null;
  state.tickets = [];
  $("customerPortalDashboard")?.classList.add("hidden");
  $("customerLogoutBtn")?.classList.add("hidden");
  $("qrAuthCard")?.classList.remove("hidden");
  $("customerHeaderPill").textContent = "QR Verification";
}

async function verifyTokenStep(token) {
  state.qrToken = extractQrTokenFromInput(token);
  if (!state.qrToken) {
    $("qrVerifyStatusText").textContent = "No Customer QR token found in this link.";
    $("missingQrTokenBox")?.classList.remove("hidden");
    $("phoneChallengeBox")?.classList.add("hidden");
    $("otpVerifyBox")?.classList.add("hidden");
    return false;
  }

  $("missingQrTokenBox")?.classList.add("hidden");
  $("qrVerifyStatusText").textContent = "Verifying your Customer QR pass on Highway Eye server...";
  try {
    const res = await verifyQrFn({ qt: state.qrToken });
    const data = res.data || {};
    state.maskedMobile = data.maskedMobile || "******";
    state.maskedName = data.maskedName || "Registered Customer";

    $("maskedCustomerNameText").textContent = state.maskedName;
    $("maskedMobileText").textContent = state.maskedMobile;
    $("qrVerifyStatusText").textContent = "QR Verified. Verify your registered mobile number with OTP to sign in.";
    $("phoneChallengeBox")?.classList.remove("hidden");
    return true;
  } catch (err) {
    const msg = err?.message || "Invalid or deactivated Customer QR code.";
    $("qrVerifyStatusText").textContent = msg;
    $("missingQrTokenBox")?.classList.remove("hidden");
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
  const mobileInput = $("customerMobileInput")?.value.trim() || "";
  if (mobileInput.replace(/\D/g, "").length < 10) {
    showBanner("Please enter your 10-digit registered mobile number.", true);
    return;
  }

  const btn = $("sendOtpBtn");
  if (btn) {
    btn.disabled = true;
    btn.textContent = "Checking...";
  }
  try {
    const challengeRes = await phoneChallengeFn({
      qt: state.qrToken,
      mobileInput
    });
    const e164Phone = challengeRes.data?.e164Phone;
    if (!e164Phone) {
      throw new Error("Unable to confirm registered mobile number.");
    }
    state.e164Phone = e164Phone;
    if (btn) btn.textContent = "Sending OTP...";
    const verifier = getOrCreateRecaptcha();
    state.confirmationResult = await signInWithPhoneNumber(auth, e164Phone, verifier);
    $("otpVerifyBox")?.classList.remove("hidden");
    $("otpSentHint").textContent = `6-digit OTP sent to ${challengeRes.data?.maskedMobile || state.maskedMobile}.`;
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
    const claimed = await claimSessionFn({ qt: state.qrToken });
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
  state.photoUploads.forEach((p, idx) => {
    const wrap = el("div", "photo-preview-item");
    const img = document.createElement("img");
    img.src = p.dataUrl;
    img.alt = `Selected fault photo ${idx + 1}`;
    const rmBtn = el("button", "btn btn-outline btn-xs", "Remove");
    rmBtn.type = "button";
    rmBtn.addEventListener("click", () => {
      state.photoUploads.splice(idx, 1);
      renderPhotoPreviews();
    });
    wrap.append(img, rmBtn);
    grid.append(wrap);
  });
}

async function loadCustomerTickets() {
  if (!state.qrToken || !auth.currentUser) return;
  const list = $("myTicketsList");
  const pill = $("myTicketsCountPill");
  if (list) {
    list.replaceChildren(el("p", "muted", "Loading your tickets..."));
  }
  try {
    const res = await getTicketsFn({ qt: state.qrToken });
    state.tickets = Array.isArray(res.data?.tickets) ? res.data.tickets : [];
    if (pill) pill.textContent = `${state.tickets.length} tickets`;
    renderMyTickets();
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
    const viewBtn = el("button", "btn btn-outline", "Details");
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

  if (Array.isArray(ticket.photoUrls) && ticket.photoUrls.length > 0) {
    const photoStatus = el("p", "muted", "Loading uploaded photos...");
    body.append(photoStatus);
    try {
      const res = await getTicketsFn({
        qt: state.qrToken,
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
    btn.textContent = "Submitting...";
  }
  try {
    const res = await submitTicketFn({
      qt: state.qrToken,
      serviceId,
      category,
      address,
      description,
      photoUploads: state.photoUploads
    });
    const ticketId = res.data?.ticketId || res.data?.ticketNumber || "";
    $("portalDescription").value = "";
    state.photoUploads = [];
    if ($("portalPhotosInput")) $("portalPhotosInput").value = "";
    renderPhotoPreviews();

    $("ticketSuccessTitle").textContent = `Ticket Registered: ${ticketId}`;
    $("ticketSuccessBody").textContent =
      `Your complaint (${category}) has been saved with status OPEN. Admin has been notified and a technician will be assigned shortly.`;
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
  $("sendOtpBtn")?.addEventListener("click", handleSendOtp);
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

  $("portalPhotosInput")?.addEventListener("change", async (ev) => {
    const files = [...(ev.target?.files || [])].slice(0, 2);
    const next = [];
    for (const file of files) {
      try {
        const dataUrl = await compressImageToDataUrl(file);
        next.push({ name: file.name, dataUrl });
      } catch (err) {
        showBanner(err?.message || "Could not process selected photo.", true);
      }
    }
    state.photoUploads = next;
    renderPhotoPreviews();
  });
}

async function boot() {
  bindEvents();
  const initialToken = getInitialQrToken();
  const tokenOk = await verifyTokenStep(initialToken);

  onAuthStateChanged(auth, async (user) => {
    if (!user) {
      showQrLoginScreen();
      return;
    }
    if (!tokenOk && !state.qrToken) return;
    if (user.phoneNumber && state.qrToken) {
      try {
        const claimed = await claimSessionFn({ qt: state.qrToken });
        if (claimed.data?.customer) {
          showLoggedInDashboard(claimed.data.customer);
        }
      } catch (err) {
        // Different customer's phone session active in this browser — sign it out to prevent cross-account access
        await signOut(auth);
        showQrLoginScreen();
        showBanner(err?.message || "Please verify OTP for this QR's registered customer.", true);
      }
    }
  });
}

boot();
