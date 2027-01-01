import {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.1.0/firebase-firestore.js";

const COLLECTION = "online_devices";
const HEARTBEAT_INTERVAL_MS = 60_000;
const STORAGE_KEY = "highway_eye_web_device_id";

let activeState = null;
let heartbeatTimer = null;
let listenersBound = false;

function getOrCreateWebDeviceId() {
  try {
    const existing = localStorage.getItem(STORAGE_KEY) || "";
    if (/^[a-zA-Z0-9_-]{8,40}$/.test(existing)) return existing;
    const raw = (crypto?.randomUUID ? crypto.randomUUID().replace(/-/g, "") : String(Math.random()).slice(2))
      .replace(/[^a-zA-Z0-9]/g, "");
    const generated = `web_${raw.slice(0, 16) || Date.now().toString(36)}`;
    localStorage.setItem(STORAGE_KEY, generated);
    return generated;
  } catch {
    return `web_${Date.now().toString(36)}`;
  }
}

function detectBrowserLabel() {
  const ua = (navigator?.userAgent || "").toLowerCase();
  const browser = ua.includes("edg")
    ? "Edge"
    : ua.includes("chrome") || ua.includes("crios")
      ? "Chrome"
      : ua.includes("safari") && !ua.includes("chrome")
        ? "Safari"
        : ua.includes("firefox")
          ? "Firefox"
          : "Browser";
  const os = ua.includes("android")
    ? "Android"
    : ua.includes("iphone") || ua.includes("ipad")
      ? "iOS"
      : ua.includes("windows")
        ? "Windows"
        : ua.includes("mac os")
          ? "macOS"
          : ua.includes("linux")
            ? "Linux"
            : "Web";
  return `${browser} • ${os}`.slice(0, 30);
}

function normalizeRole(rawRole) {
  const r = String(rawRole || "CUSTOMER").trim().toUpperCase();
  return ["ADMIN", "STAFF", "ACCOUNTS", "CUSTOMER"].includes(r) ? r : "CUSTOMER";
}

function buildDocId(uid) {
  const uidPrefix = String(uid || "").replace(/[^a-zA-Z0-9]/g, "").slice(0, 24) || "usr";
  const installId = getOrCreateWebDeviceId();
  return `${uidPrefix}_${installId}`.slice(0, 120);
}

async function writePresence(db, user, options, online) {
  if (!db || !user?.uid) return;
  try {
    const docId = buildDocId(user.uid);
    const ref = doc(db, COLLECTION, docId);
    const fallbackName = String(user.displayName || user.email?.split("@")[0] || "Customer").trim();
    const userName = String(options?.userName || fallbackName || "Customer").trim().slice(0, 100) || "Customer";
    const userRole = normalizeRole(options?.userRole || "CUSTOMER");
    const employeeId = String(options?.customerId || "WEB").trim().slice(0, 40);
    const portalLabel = String(options?.portalLabel || "Web Portal").trim().slice(0, 72);
    const deviceModel = portalLabel.startsWith("Web") ? portalLabel.slice(0, 80) : `Web • ${portalLabel}`.slice(0, 80);

    const payload = {
      userId: String(user.uid).slice(0, 128),
      userName,
      userRole,
      employeeId,
      deviceModel,
      androidVersion: detectBrowserLabel(),
      appVersion: "WEB",
      online: Boolean(online),
      lastSeenMs: Math.floor(Date.now()),
      updatedAt: serverTimestamp()
    };

    let docExists = false;
    try {
      const snap = await getDoc(ref);
      docExists = snap.exists();
    } catch (readErr) {
      console.warn("Web presence pre-check failed, attempting create:", readErr?.message || readErr);
      docExists = false;
    }

    if (!docExists) {
      try {
        await setDoc(ref, {
          ...payload,
          createdAt: serverTimestamp()
        });
      } catch {
        await updateDoc(ref, payload);
      }
    } else {
      await updateDoc(ref, payload);
    }
  } catch (err) {
    // Non-fatal: never block customer portal actions if presence write fails
    console.warn("Web presence update skipped:", err?.message || err);
  }
}

function bindLifecycleListeners() {
  if (listenersBound || typeof window === "undefined") return;
  listenersBound = true;
  document.addEventListener("visibilitychange", () => {
    if (!activeState) return;
    const isVisible = document.visibilityState === "visible";
    writePresence(activeState.db, activeState.user, activeState.options, isVisible);
  });
  window.addEventListener("pagehide", () => {
    if (!activeState) return;
    writePresence(activeState.db, activeState.user, activeState.options, false);
  });
}

export function startWebPresence(db, user, options = {}) {
  if (!db || !user?.uid) return;
  activeState = { db, user, options };
  bindLifecycleListeners();
  writePresence(db, user, options, true);
  if (heartbeatTimer) clearInterval(heartbeatTimer);
  heartbeatTimer = setInterval(() => {
    if (!activeState || document.visibilityState !== "visible") return;
    writePresence(activeState.db, activeState.user, activeState.options, true);
  }, HEARTBEAT_INTERVAL_MS);
}

export async function stopWebPresence() {
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer);
    heartbeatTimer = null;
  }
  const prev = activeState;
  activeState = null;
  if (prev) {
    await writePresence(prev.db, prev.user, prev.options, false);
  }
}
