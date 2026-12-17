import * as crypto from "node:crypto";

export const CUSTOMER_PORTAL_BASE_URL = "https://tickets.anamnetworks.com/customer.html";

export const HIGHLIGHTED_PORTAL_CATEGORIES = [
  "New CCTV Installation",
  "New Internet Connection",
  "Site Visit & Maintenance",
  "Cameras Problem",
  "Internet Problem",
] as const;

export const PORTAL_COMPLAINT_CATEGORIES = [
  ...HIGHLIGHTED_PORTAL_CATEGORIES,
  "Internet Not Working",
  "Slow Internet",
  "Frequent Disconnection",
  "Router Problem",
  "Fiber Cable Damage",
  "Wi-Fi Problem",
  "Other",
] as const;

export type PortalComplaintCategory = (typeof PORTAL_COMPLAINT_CATEGORIES)[number];

export type PortalTicketStatus =
  | "OPEN"
  | "ASSIGNED"
  | "IN PROGRESS"
  | "COMPLETED"
  | "CLOSED";

export const PORTAL_TICKET_PRIORITIES = ["LOW", "MEDIUM", "HIGH", "URGENT"] as const;

export type PortalTicketPriority = (typeof PORTAL_TICKET_PRIORITIES)[number];

export function normalizePortalPriority(rawPriority: unknown): PortalTicketPriority {
  const clean = String(rawPriority || "").trim().toUpperCase();
  if (clean === "LOW") return "LOW";
  if (clean === "HIGH") return "HIGH";
  if (clean === "URGENT" || clean === "CRITICAL") return "URGENT";
  return "MEDIUM";
}

export type CustomerQrStatus = "ACTIVE" | "REVOKED";

export interface RateLimitRecord {
  count: number;
  windowStartMs: number;
  blockedUntilMs: number;
}

export interface RateLimitEvaluation {
  allowed: boolean;
  retryAfterSec: number;
  nextRecord: RateLimitRecord;
}

export function hashQrToken(rawToken: string): string {
  const clean = String(rawToken || "").trim();
  if (!clean) return "";
  return crypto.createHash("sha256").update(clean, "utf8").digest("hex");
}

export function generateQrTokenAndHash(): { rawToken: string; qrTokenHash: string } {
  const rawToken = crypto.randomBytes(32).toString("base64url");
  return {
    rawToken,
    qrTokenHash: hashQrToken(rawToken),
  };
}

export function isValidRawQrTokenFormat(rawToken: string): boolean {
  const clean = String(rawToken || "").trim();
  return /^[A-Za-z0-9_-]{24,128}$/.test(clean);
}

export function buildCustomerPortalQrUrl(
  rawToken: string,
  baseUrl: string = CUSTOMER_PORTAL_BASE_URL
): string {
  const cleanBase = String(baseUrl || CUSTOMER_PORTAL_BASE_URL).trim().replace(/\/+$/, "");
  return `${cleanBase}?qt=${encodeURIComponent(rawToken.trim())}`;
}

export function buildCustomerStatusCheckQrUrl(
  rawToken?: string,
  ticketId?: string,
  baseUrl: string = CUSTOMER_PORTAL_BASE_URL
): string {
  const cleanBase = String(baseUrl || CUSTOMER_PORTAL_BASE_URL).trim().replace(/\/+$/, "");
  const params = new URLSearchParams();
  const cleanToken = String(rawToken || "").trim();
  const cleanTicketId = String(ticketId || "").trim();
  if (cleanToken) params.set("qt", cleanToken);
  params.set("view", "status");
  if (cleanTicketId) params.set("tid", cleanTicketId);
  return `${cleanBase}?${params.toString()}`;
}

export function buildPhoneLookupCandidates(raw: unknown): string[] {
  const normalized = normalizeIndianPhone(raw);
  const digits = String(raw || "").replace(/[^\d]/g, "");
  const candidates = new Set<string>();
  if (normalized) candidates.add(normalized);
  if (digits.length >= 10) {
    const last10 = digits.slice(-10);
    candidates.add(last10);
    candidates.add(`+91${last10}`);
    candidates.add(`91${last10}`);
  }
  const rawTrimmed = String(raw || "").trim();
  if (rawTrimmed) candidates.add(rawTrimmed);
  return [...candidates].slice(0, 8);
}

export function normalizeIndianPhone(raw: unknown): string {
  const digits = String(raw || "").replace(/[^\d]/g, "");
  if (!digits) return "";
  if (digits.length === 10) {
    return `+91${digits}`;
  }
  if (digits.length === 11 && digits.startsWith("0")) {
    return `+91${digits.slice(1)}`;
  }
  if (digits.length === 12 && digits.startsWith("91")) {
    return `+${digits}`;
  }
  if (digits.length >= 8 && digits.length <= 15) {
    return `+${digits}`;
  }
  return "";
}

export function phonesMatch(a: unknown, b: unknown): boolean {
  const normA = normalizeIndianPhone(a);
  const normB = normalizeIndianPhone(b);
  if (!normA || !normB) return false;
  if (normA === normB) return true;
  const digitsA = normA.replace(/[^\d]/g, "");
  const digitsB = normB.replace(/[^\d]/g, "");
  if (digitsA.length >= 10 && digitsB.length >= 10) {
    return digitsA.slice(-10) === digitsB.slice(-10) && (
      normA.startsWith("+91") && normB.startsWith("+91")
    );
  }
  return false;
}

export function maskPhoneNumber(raw: unknown): string {
  const normalized = normalizeIndianPhone(raw);
  const digits = normalized ? normalized.replace(/[^\d]/g, "") : String(raw || "").replace(/[^\d]/g, "");
  if (digits.length < 4) return "******";
  const last4 = digits.slice(-4);
  if (normalized.startsWith("+91")) {
    return `+91 ******${last4}`;
  }
  return `******${last4}`;
}

export function maskCustomerName(raw: unknown): string {
  const clean = String(raw || "").trim();
  if (!clean) return "Registered Customer";
  return clean
    .split(/\s+/)
    .slice(0, 3)
    .map((part) => {
      if (part.length <= 2) return `${part[0] || "*"}*`;
      const visible = part.slice(0, 2);
      return `${visible}${"*".repeat(Math.min(4, part.length - 2))}`;
    })
    .join(" ");
}

export function normalizePortalCategory(raw: unknown): PortalComplaintCategory | null {
  const clean = String(raw || "").trim();
  if (!clean) return null;
  const match = PORTAL_COMPLAINT_CATEGORIES.find(
    (c) => c.toLowerCase() === clean.toLowerCase()
  );
  if (match) return match;

  const lower = clean.toLowerCase();
  if (lower.includes("cctv") && (lower.includes("install") || lower.includes("new"))) return "New CCTV Installation";
  if ((lower.includes("new") || lower.includes("conn")) && lower.includes("internet")) return "New Internet Connection";
  if (lower.includes("site visit") || lower.includes("maintenance") || lower.includes("mantanace")) return "Site Visit & Maintenance";
  if (lower.includes("camera")) return "Cameras Problem";
  if (lower === "internet problem") return "Internet Problem";
  if (lower.includes("not working") || lower.includes("no internet")) return "Internet Not Working";
  if (lower.includes("slow")) return "Slow Internet";
  if (lower.includes("disconnect") || lower.includes("drop")) return "Frequent Disconnection";
  if (lower.includes("router")) return "Router Problem";
  if (lower.includes("fiber") || lower.includes("cable")) return "Fiber Cable Damage";
  if (lower.includes("wi-fi") || lower.includes("wifi")) return "Wi-Fi Problem";
  if (lower.includes("other")) return "Other";
  return null;
}

export function parseMandatoryGpsCoordinates(
  rawLat: unknown,
  rawLng: unknown
): { latitude: number; longitude: number } | null {
  if (rawLat === null || rawLat === undefined || rawLat === "" || rawLng === null || rawLng === undefined || rawLng === "") {
    return null;
  }
  const lat = Number(rawLat);
  const lng = Number(rawLng);
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null;
  if (lat === 0 && lng === 0) return null;
  if (lat < -90 || lat > 90 || lng < -180 || lng > 180) return null;
  return {
    latitude: Number(lat.toFixed(6)),
    longitude: Number(lng.toFixed(6)),
  };
}

export function mapInternalStatusToPortalStatus(
  internalStatus: unknown,
  assignedStaffUid?: unknown
): PortalTicketStatus {
  const status = String(internalStatus || "").trim().toUpperCase();
  const assignee = String(assignedStaffUid || "").trim();

  if (status === "CLOSED") return "CLOSED";
  if (status === "COMPLETED" || status === "COMPLETED_PENDING_APPROVAL") return "COMPLETED";
  if (
    status === "IN_PROGRESS" ||
    status === "IN PROGRESS" ||
    status === "TECH_EN_ROUTE" ||
    status === "PARTIALLY_COMPLETED"
  ) {
    return "IN PROGRESS";
  }
  if (status === "ASSIGNED" || (assignee.length > 0 && status === "OPEN")) {
    return "ASSIGNED";
  }
  return "OPEN";
}

export function evaluateRateLimit(
  existing: Partial<RateLimitRecord> | null | undefined,
  nowMs: number,
  maxAttempts: number = 15,
  windowMs: number = 10 * 60 * 1000,
  blockDurationMs: number = 15 * 60 * 1000
): RateLimitEvaluation {
  const blockedUntil = Number(existing?.blockedUntilMs || 0);
  if (blockedUntil > nowMs) {
    return {
      allowed: false,
      retryAfterSec: Math.max(1, Math.ceil((blockedUntil - nowMs) / 1000)),
      nextRecord: {
        count: Number(existing?.count || maxAttempts),
        windowStartMs: Number(existing?.windowStartMs || nowMs),
        blockedUntilMs: blockedUntil,
      },
    };
  }

  const prevStart = Number(existing?.windowStartMs || 0);
  const windowExpired = !prevStart || nowMs - prevStart >= windowMs;
  const nextCount = windowExpired ? 1 : Number(existing?.count || 0) + 1;
  const nextWindowStart = windowExpired ? nowMs : prevStart;

  if (nextCount > maxAttempts) {
    const nextBlockedUntil = nowMs + blockDurationMs;
    return {
      allowed: false,
      retryAfterSec: Math.ceil(blockDurationMs / 1000),
      nextRecord: {
        count: nextCount,
        windowStartMs: nextWindowStart,
        blockedUntilMs: nextBlockedUntil,
      },
    };
  }

  return {
    allowed: true,
    retryAfterSec: 0,
    nextRecord: {
      count: nextCount,
      windowStartMs: nextWindowStart,
      blockedUntilMs: 0,
    },
  };
}

export function hashIdentifierForRateLimit(value: string): string {
  return crypto.createHash("sha256").update(value || "unknown", "utf8").digest("hex").slice(0, 32);
}

export function sanitizePhotoDataUrls(rawUploads: unknown): Array<{ mimeType: string; dataUrl: string }> {
  if (!Array.isArray(rawUploads)) return [];
  const valid: Array<{ mimeType: string; dataUrl: string }> = [];
  for (const item of rawUploads) {
    if (valid.length >= 2) break;
    const rawStr = typeof item === "string" ? item.trim() : String((item as { dataUrl?: unknown })?.dataUrl || "").trim();
    if (!rawStr) continue;
    const match = /^data:(image\/(?:jpeg|jpg|png|webp));base64,[A-Za-z0-9+/=]+$/i.exec(rawStr);
    if (!match) continue;
    if (rawStr.length > 220_000) continue;
    valid.push({
      mimeType: match[1].toLowerCase(),
      dataUrl: rawStr,
    });
  }
  return valid;
}

export function sanitizeStoragePhotoUrls(
  rawUrls: unknown,
  allowedBucketHost: string = "gen-lang-client-0087227699"
): string[] {
  if (!Array.isArray(rawUrls)) return [];
  const valid: string[] = [];
  for (const item of rawUrls) {
    if (valid.length >= 2) break;
    const rawStr = typeof item === "string"
      ? item.trim()
      : String((item as { photoURL?: unknown; url?: unknown })?.photoURL || (item as { url?: unknown })?.url || "").trim();
    if (!rawStr || rawStr.length > 1200) continue;
    try {
      const parsed = new URL(rawStr);
      const host = parsed.hostname.toLowerCase();
      const isValidStorageHost =
        host === "firebasestorage.googleapis.com" ||
        host === "storage.googleapis.com";
      if (parsed.protocol !== "https:" || !isValidStorageHost) continue;
      if (allowedBucketHost && !rawStr.includes(allowedBucketHost)) continue;
      if (!rawStr.includes("complaint_photos")) continue;
      valid.push(rawStr);
    } catch {
      continue;
    }
  }
  return valid;
}
