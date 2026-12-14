import { createHash, timingSafeEqual } from "crypto";

const INBOUND_EMAIL_REGEX =
  /^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$/;

function isValidEmailAddress(raw: unknown): boolean {
  if (typeof raw !== "string") return false;
  const email = raw.trim();
  if (email.length < 5 || email.length > 150) return false;
  if (/[\r\n\0\s]/.test(email)) return false;
  if (email.includes("..")) return false;
  return INBOUND_EMAIL_REGEX.test(email);
}

function normalizeEmailAddress(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return raw.trim().toLowerCase();
}

export const ALLOWED_TICKET_CATEGORIES = [
  "Internet not working",
  "Slow internet",
  "Router problem",
  "CCTV camera problem",
  "CCTV installation",
  "Networking problem",
  "Fiber cable cut",
  "Fiber maintenance",
  "New internet connection",
  "Other complaints",
] as const;

export type TicketCategory = (typeof ALLOWED_TICKET_CATEGORIES)[number];

export interface ParsedInboundEmail {
  senderEmail: string;
  senderName: string;
  recipientEmail: string;
  subject: string;
  textBody: string;
  messageId: string;
  headers: Record<string, string>;
}

export interface InboundCustomerIdentity {
  customerUid: string;
  customerId: string;
  customerName: string;
  customerMobile: string;
}

export interface MatchedExistingTicket {
  id: string;
  ticketNumber: string;
  assignedStaffUid: string;
  customerName: string;
  status: string;
  dailyWorkLogs: string[];
}

export interface InboundEmailStore {
  reserveInboundEvent(
    eventId: string,
    metadata: {
      messageId: string;
      senderEmail: string;
      subject: string;
    }
  ): Promise<boolean>;
  finalizeInboundEvent(
    eventId: string,
    outcome: {
      action: string;
      ticketId: string;
      ticketNumber: string;
      reason: string;
    }
  ): Promise<void>;
  findCustomerByEmail(email: string): Promise<InboundCustomerIdentity | null>;
  findTicketByNumber(ticketNumber: string): Promise<MatchedExistingTicket | null>;
  findOpenTicketBySenderEmail(senderEmail: string): Promise<MatchedExistingTicket | null>;
  createEmailServiceTicket(payload: {
    customerUid: string;
    customerId: string;
    customerName: string;
    customerMobile: string;
    customerEmail: string;
    address: string;
    category: TicketCategory;
    description: string;
    senderEmail: string;
    emailSubject: string;
    emailMessageId: string;
  }): Promise<{ ticketId: string; ticketNumber: string }>;
  appendEmailReplyToTicket(params: {
    ticket: MatchedExistingTicket;
    senderEmail: string;
    senderName: string;
    subject: string;
    replySnippet: string;
  }): Promise<void>;
}

export interface InboundProcessResult {
  status: "CREATED" | "MERGED_REPLY" | "DUPLICATE" | "IGNORED_LOOP" | "INVALID_SENDER";
  ticketId: string;
  ticketNumber: string;
  reason: string;
}

const TICKET_NO_REGEX = /\b(HEN-\d{4}-(?:WA|RW|SBX|EM)?\d{2,6})\b/i;

export function verifyWebhookSecret(
  headers: Record<string, string | string[] | undefined>,
  expectedSecret: string
): boolean {
  const expected = expectedSecret.trim();
  if (!expected) return false;

  const lowerHeaders: Record<string, string> = {};
  for (const [k, v] of Object.entries(headers || {})) {
    const val = Array.isArray(v) ? v[0] : v;
    if (typeof val === "string") {
      lowerHeaders[k.toLowerCase()] = val;
    }
  }

  const authHeader = (lowerHeaders["authorization"] || "").trim();
  const bearerCandidate = authHeader.toLowerCase().startsWith("bearer ")
    ? authHeader.slice(7).trim()
    : "";
  const directCandidate = (lowerHeaders["x-webhook-secret"] || lowerHeaders["x-inbound-secret"] || "").trim();

  const candidates = [bearerCandidate, directCandidate].filter((c) => c.length > 0);
  if (candidates.length === 0) return false;

  const expectedDigest = createHash("sha256").update(expected, "utf8").digest();
  return candidates.some((candidate) => {
    const candidateDigest = createHash("sha256").update(candidate, "utf8").digest();
    return timingSafeEqual(expectedDigest, candidateDigest);
  });
}

export function stripHtmlToText(html: unknown): string {
  if (typeof html !== "string" || !html.trim()) return "";
  return html
    .replace(/<script[\s\S]*?>[\s\S]*?<\/script>/gi, " ")
    .replace(/<style[\s\S]*?>[\s\S]*?<\/style>/gi, " ")
    .replace(/<(br|p|div|li|tr|h[1-6])\b[^>]*>/gi, "\n")
    .replace(/<[^>]+>/g, " ")
    .replace(/&nbsp;/gi, " ")
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/\r/g, "")
    .replace(/[ \t]+\n/g, "\n")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}

export function parseEmailAddressAndName(raw: unknown): { email: string; name: string } {
  if (raw && typeof raw === "object") {
    const obj = raw as Record<string, unknown>;
    const nestedEmail = normalizeEmailAddress(obj.email || obj.Email || obj.address);
    const nestedName = String(obj.name || obj.Name || "").trim();
    if (isValidEmailAddress(nestedEmail)) {
      return { email: nestedEmail, name: nestedName };
    }
  }
  const text = String(raw || "").trim();
  if (!text) return { email: "", name: "" };

  const angleMatch = text.match(/^(.*?)\s*<([^<>]+)>\s*$/);
  if (angleMatch) {
    const cleanName = angleMatch[1].replace(/^["']|["']$/g, "").trim();
    const cleanEmail = normalizeEmailAddress(angleMatch[2]);
    return {
      email: isValidEmailAddress(cleanEmail) ? cleanEmail : "",
      name: cleanName,
    };
  }

  const embedded = text.match(/[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+/);
  const candidate = normalizeEmailAddress(embedded ? embedded[0] : text);
  return {
    email: isValidEmailAddress(candidate) ? candidate : "",
    name: "",
  };
}

function normalizeHeadersMap(rawHeaders: unknown): Record<string, string> {
  const out: Record<string, string> = {};
  if (!rawHeaders) return out;
  if (typeof rawHeaders === "string") {
    for (const line of rawHeaders.split(/\r?\n/)) {
      const idx = line.indexOf(":");
      if (idx > 0) {
        const key = line.slice(0, idx).trim().toLowerCase();
        const val = line.slice(idx + 1).trim();
        if (key) out[key] = val;
      }
    }
    return out;
  }
  if (Array.isArray(rawHeaders)) {
    for (const entry of rawHeaders) {
      if (entry && typeof entry === "object") {
        const obj = entry as Record<string, unknown>;
        const k = String(obj.Name || obj.name || "").trim().toLowerCase();
        const v = String(obj.Value || obj.value || "").trim();
        if (k) out[k] = v;
      }
    }
    return out;
  }
  if (typeof rawHeaders === "object") {
    for (const [k, v] of Object.entries(rawHeaders as Record<string, unknown>)) {
      out[k.toLowerCase()] = String(v ?? "").trim();
    }
  }
  return out;
}

export function parseInboundEmailPayload(rawBody: unknown): ParsedInboundEmail {
  const root = (rawBody && typeof rawBody === "object" ? rawBody : {}) as Record<string, unknown>;
  const dataNode =
    root.data && typeof root.data === "object" && !Array.isArray(root.data)
      ? (root.data as Record<string, unknown>)
      : root;

  const senderParsed = parseEmailAddressAndName(
    dataNode.from ??
      dataNode.FromFull ??
      dataNode.From ??
      dataNode.sender ??
      dataNode.senderEmail ??
      root.from
  );
  const recipientRaw = Array.isArray(dataNode.to) ? dataNode.to[0] : dataNode.to ?? dataNode.To ?? root.to;
  const recipientParsed = parseEmailAddressAndName(recipientRaw);

  const explicitName = String(
    dataNode.senderName || dataNode.fromName || dataNode.customerName || senderParsed.name || ""
  ).trim();

  const headers = normalizeHeadersMap(dataNode.headers ?? dataNode.Headers ?? root.headers);
  const subject = String(dataNode.subject ?? dataNode.Subject ?? root.subject ?? "")
    .replace(/[\r\n]+/g, " ")
    .trim()
    .slice(0, 250);

  const plainText = String(
    dataNode.text ??
      dataNode["stripped-text"] ??
      dataNode["body-plain"] ??
      dataNode.TextBody ??
      dataNode.body ??
      ""
  )
    .replace(/\r/g, "")
    .trim();
  const htmlFallback = stripHtmlToText(
    dataNode.html ?? dataNode["body-html"] ?? dataNode.HtmlBody ?? ""
  );
  const textBody = (plainText || htmlFallback || subject).trim().slice(0, 2000);

  const rawMsgId = String(
    dataNode.messageId ||
      dataNode.MessageID ||
      dataNode.email_id ||
      headers["message-id"] ||
      dataNode["Message-Id"] ||
      ""
  )
    .replace(/[<>]/g, "")
    .trim();

  const messageId =
    rawMsgId.slice(0, 160) ||
    createHash("sha256")
      .update(`${senderParsed.email}|${subject}|${textBody.slice(0, 250)}`, "utf8")
      .digest("hex")
      .slice(0, 48);

  return {
    senderEmail: senderParsed.email,
    senderName: explicitName || (senderParsed.email ? senderParsed.email.split("@")[0] : "Customer"),
    recipientEmail: recipientParsed.email,
    subject,
    textBody,
    messageId,
    headers,
  };
}

export function isAutoReplyOrSystemEmail(
  email: ParsedInboundEmail,
  trustedSupportEmails: string[]
): boolean {
  const sender = normalizeEmailAddress(email.senderEmail);
  if (!sender) return false;

  const blockedSet = new Set(
    trustedSupportEmails.map((e) => normalizeEmailAddress(e)).filter(Boolean)
  );
  if (blockedSet.has(sender)) return true;

  const localPart = sender.split("@")[0] || "";
  if (
    localPart === "mailer-daemon" ||
    localPart === "postmaster" ||
    localPart.startsWith("noreply") ||
    localPart.startsWith("no-reply") ||
    localPart.startsWith("bounces")
  ) {
    return true;
  }

  const autoSub = (email.headers["auto-submitted"] || "").toLowerCase();
  if (autoSub && autoSub !== "no") return true;

  const prec = (email.headers["precedence"] || "").toLowerCase();
  if (prec === "bulk" || prec === "auto_reply" || prec === "junk") return true;

  const subLower = email.subject.toLowerCase();
  if (
    subLower.startsWith("auto:") ||
    subLower.startsWith("automatic reply:") ||
    subLower.startsWith("out of office") ||
    subLower.startsWith("delivery status notification")
  ) {
    return true;
  }

  return false;
}

export function extractTicketNumberFromEmail(subject: string, textBody: string): string {
  const subMatch = subject.match(TICKET_NO_REGEX);
  if (subMatch) return subMatch[1].toUpperCase();
  const bodyMatch = textBody.match(TICKET_NO_REGEX);
  if (bodyMatch) return bodyMatch[1].toUpperCase();
  return "";
}

export function resolveTicketCategory(rawHint: string, combinedText: string): TicketCategory {
  const direct = ALLOWED_TICKET_CATEGORIES.find(
    (c) => c.toLowerCase() === rawHint.trim().toLowerCase()
  );
  if (direct) return direct;

  const lower = `${rawHint} ${combinedText}`.toLowerCase();
  if (lower.includes("cctv") && lower.includes("install")) return "CCTV installation";
  if (lower.includes("cctv") || lower.includes("camera")) return "CCTV camera problem";
  if (lower.includes("fiber") && lower.includes("cut")) return "Fiber cable cut";
  if (lower.includes("fiber")) return "Fiber maintenance";
  if (lower.includes("router") || lower.includes("modem") || lower.includes("wifi")) return "Router problem";
  if (lower.includes("slow") || lower.includes("speed") || lower.includes("buffering")) return "Slow internet";
  if (lower.includes("new connection") || lower.includes("new internet")) return "New internet connection";
  if (lower.includes("network")) return "Networking problem";
  if (lower.includes("internet") || lower.includes("no net") || lower.includes("down") || lower.includes("los")) {
    return "Internet not working";
  }
  return "Other complaints";
}

export function parseStructuredMailTicketFields(email: ParsedInboundEmail): {
  customerName: string;
  customerMobile: string;
  address: string;
  category: TicketCategory;
  description: string;
} {
  const lines = email.textBody.split(/\r?\n/).map((l) => l.trim());
  const kv: Record<string, string> = {};
  for (const line of lines) {
    const m = line.match(/^(Customer|Customer ID|Mobile|Phone|Category|Address|Issue|Description)\s*:\s*(.+)$/i);
    if (m) {
      kv[m[1].toLowerCase()] = m[2].trim();
    }
  }

  const customerName = (kv["customer"] || email.senderName || "Customer").slice(0, 100);
  const customerMobile = (kv["mobile"] || kv["phone"] || "").replace(/[^\d+\- ]/g, "").trim().slice(0, 24);
  const address = (kv["address"] || "Reported via Customer Email").slice(0, 250);
  const rawCategory = kv["category"] || "";
  const category = resolveTicketCategory(rawCategory, `${email.subject} ${email.textBody}`);

  const baseDesc = kv["issue"] || kv["description"] || email.textBody || email.subject;
  const subjectPrefix = email.subject ? `[Email: ${email.subject}] ` : "";
  let description = `${subjectPrefix}${baseDesc}`.trim();
  if (description.length < 3) {
    description = "Customer service inquiry submitted via email.";
  }
  return {
    customerName: customerName.length >= 1 ? customerName : "Customer",
    customerMobile,
    address: address.length >= 2 ? address : "Email Desk",
    category,
    description: description.slice(0, 1200),
  };
}

export function buildSyntheticEmailCustomerUid(senderEmail: string): string {
  const hash = createHash("sha256").update(normalizeEmailAddress(senderEmail), "utf8").digest("hex");
  return `MAIL_${hash.slice(0, 16).toUpperCase()}`;
}

export function sanitizeFirestoreDocId(rawId: string): string {
  const clean = rawId.replace(/[^a-zA-Z0-9_-]/g, "_").replace(/^_+|_+$/g, "");
  if (clean.length >= 4 && clean.length <= 128) return clean;
  return `em_${createHash("sha256").update(rawId, "utf8").digest("hex").slice(0, 32)}`;
}

export async function processInboundEmailEvent(params: {
  rawBody: unknown;
  trustedSupportEmails: string[];
  store: InboundEmailStore;
}): Promise<InboundProcessResult> {
  const parsed = parseInboundEmailPayload(params.rawBody);
  if (!isValidEmailAddress(parsed.senderEmail)) {
    return {
      status: "INVALID_SENDER",
      ticketId: "",
      ticketNumber: "",
      reason: "Inbound email did not contain a valid sender email address.",
    };
  }

  if (isAutoReplyOrSystemEmail(parsed, params.trustedSupportEmails)) {
    return {
      status: "IGNORED_LOOP",
      ticketId: "",
      ticketNumber: "",
      reason: "Ignored system mailer or automated reply loop.",
    };
  }

  const eventId = sanitizeFirestoreDocId(parsed.messageId);
  const reserved = await params.store.reserveInboundEvent(eventId, {
    messageId: parsed.messageId.slice(0, 160),
    senderEmail: parsed.senderEmail,
    subject: parsed.subject,
  });

  if (!reserved) {
    return {
      status: "DUPLICATE",
      ticketId: "",
      ticketNumber: "",
      reason: "Duplicate inbound email webhook delivery ignored.",
    };
  }

  const referencedTicketNo = extractTicketNumberFromEmail(parsed.subject, parsed.textBody);
  let existingTicket: MatchedExistingTicket | null = null;
  if (referencedTicketNo) {
    existingTicket = await params.store.findTicketByNumber(referencedTicketNo);
  } else if (/^(re|fwd):/i.test(parsed.subject)) {
    existingTicket = await params.store.findOpenTicketBySenderEmail(parsed.senderEmail);
  }

  if (existingTicket) {
    const replySnippet = parsed.textBody.slice(0, 280);
    await params.store.appendEmailReplyToTicket({
      ticket: existingTicket,
      senderEmail: parsed.senderEmail,
      senderName: parsed.senderName,
      subject: parsed.subject,
      replySnippet,
    });
    await params.store.finalizeInboundEvent(eventId, {
      action: "MERGED_REPLY",
      ticketId: existingTicket.id,
      ticketNumber: existingTicket.ticketNumber,
      reason: "Merged customer email reply into existing service ticket.",
    });
    return {
      status: "MERGED_REPLY",
      ticketId: existingTicket.id,
      ticketNumber: existingTicket.ticketNumber,
      reason: `Merged email reply into ticket ${existingTicket.ticketNumber}.`,
    };
  }

  const structured = parseStructuredMailTicketFields(parsed);
  const matchedCustomer = await params.store.findCustomerByEmail(parsed.senderEmail);
  const fallbackUid = buildSyntheticEmailCustomerUid(parsed.senderEmail);
  const created = await params.store.createEmailServiceTicket({
    customerUid: matchedCustomer?.customerUid || fallbackUid,
    customerId: matchedCustomer?.customerId || fallbackUid.slice(0, 14),
    customerName: matchedCustomer?.customerName || structured.customerName,
    customerMobile: matchedCustomer?.customerMobile || structured.customerMobile,
    customerEmail: parsed.senderEmail,
    address: structured.address,
    category: structured.category,
    description: structured.description,
    senderEmail: parsed.senderEmail,
    emailSubject: parsed.subject || `Email Support Request (${structured.category})`,
    emailMessageId: parsed.messageId.slice(0, 160),
  });

  await params.store.finalizeInboundEvent(eventId, {
    action: "CREATED",
    ticketId: created.ticketId,
    ticketNumber: created.ticketNumber,
    reason: "Created new EMAIL service ticket from inbound customer email.",
  });

  return {
    status: "CREATED",
    ticketId: created.ticketId,
    ticketNumber: created.ticketNumber,
    reason: `Created service ticket ${created.ticketNumber} from inbound customer email.`,
  };
}
