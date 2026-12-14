export const ADMIN_NOTIFICATION_EMAIL = "admin@anamnetworks.com";
export const CUSTOMER_CONFIRMATION_EMAIL_ENABLED = true;
export const STAFF_EMAIL_NOTIFICATIONS_ENABLED = false;

export type EmailProviderName = "resend" | "sendgrid" | "brevo" | "postmark" | "webhook";
export type EmailJobStatus =
  | "PENDING"
  | "PROCESSING"
  | "SENT"
  | "SKIPPED_INVALID_EMAIL"
  | "FAILED"
  | "DEAD_LETTER";

export interface EmailProviderConfig {
  provider: EmailProviderName;
  apiKey: string;
  fromEmail: string;
  fromName: string;
  apiEndpoint?: string;
  supportUrl?: string;
  supportPhone?: string;
}

export interface TicketEmailPayload {
  ticketNumber?: string;
  customerUid?: string;
  customerId?: string;
  customerName?: string;
  customerMobile?: string;
  customerEmail?: string;
  address?: string;
  category?: string;
  description?: string;
  preferredAppointmentTime?: string;
  status?: string;
  sourceChannel?: string;
  createdAtMs?: number;
  // Explicitly ignored if supplied by untrusted clients
  adminEmail?: string;
}

export interface RenderedEmail {
  to: string;
  subject: string;
  text: string;
  html: string;
}

export interface EmailDeliveryResult {
  ok: boolean;
  retryable: boolean;
  httpCode: number;
  messageId: string;
  error: string;
}

export interface EmailJobRecord {
  idempotencyKey: string;
  ticketId: string;
  ticketNumber: string;
  recipientType: "ADMIN" | "CUSTOMER";
  recipientEmail: string;
  subject: string;
  provider: string;
  providerMessageId: string;
  status: EmailJobStatus;
  retryCount: number;
  maxRetries: number;
  nextRetryAtMs: number;
  lastError: string;
  createdBy: string;
}

export interface EmailWorkflowStore {
  reserveJob(jobId: string, initialRecord: EmailJobRecord): Promise<boolean>;
  markJobSent(jobId: string, provider: string, providerMessageId: string): Promise<void>;
  markJobFailed(
    jobId: string,
    provider: string,
    retryCount: number,
    maxRetries: number,
    nextRetryAtMs: number,
    error: string,
    deadLetter: boolean
  ): Promise<void>;
}

const EMAIL_REGEX =
  /^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$/;

export function isValidEmailAddress(raw: unknown): boolean {
  if (typeof raw !== "string") return false;
  const email = raw.trim();
  if (email.length < 5 || email.length > 150) return false;
  if (/[\r\n\0\s]/.test(email)) return false;
  if (email.includes("..")) return false;
  return EMAIL_REGEX.test(email);
}

export function normalizeEmailAddress(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return raw.trim().toLowerCase();
}

export function maskEmailForLog(email: string): string {
  const clean = normalizeEmailAddress(email);
  const at = clean.indexOf("@");
  if (at <= 1) return "***";
  const local = clean.slice(0, at);
  const domain = clean.slice(at + 1);
  return `${local[0]}***@${domain}`;
}

export function maskPhoneForLog(phone: unknown): string {
  const digits = String(phone || "").replace(/[^\d]/g, "");
  if (digits.length < 4) return "N/A";
  return `******${digits.slice(-4)}`;
}

export function escapeHtml(value: unknown): string {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function formatIstDateTime(epochMs?: number): string {
  const date = epochMs && Number.isFinite(epochMs) && epochMs > 0 ? new Date(epochMs) : new Date();
  return (
    new Intl.DateTimeFormat("en-IN", {
      timeZone: "Asia/Kolkata",
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      hour12: true,
    }).format(date) + " IST"
  );
}

export function computeRetryBackoffMs(retryCount: number): number {
  const exp = Math.max(0, Math.min(8, retryCount));
  return Math.min(3_600_000, 60_000 * Math.pow(2, exp));
}

export function resolveProviderName(raw: unknown): EmailProviderName {
  const normalized = String(raw || "resend").trim().toLowerCase();
  if (
    normalized === "resend" ||
    normalized === "sendgrid" ||
    normalized === "brevo" ||
    normalized === "postmark" ||
    normalized === "webhook"
  ) {
    return normalized;
  }
  return "resend";
}

export function isValidNewTicketPayload(ticketData: TicketEmailPayload | null | undefined): boolean {
  if (!ticketData) return false;
  const hasCustomer = String(ticketData.customerName || "").trim().length >= 1;
  const hasCategory = String(ticketData.category || "").trim().length >= 1;
  const hasDescription = String(ticketData.description || "").trim().length >= 1;
  return hasCustomer && (hasCategory || hasDescription);
}

export function buildAdminTicketEmail(
  ticketId: string,
  ticketData: TicketEmailPayload,
  resolvedCustomerEmail: string,
  trustedAdminEmail: string = ADMIN_NOTIFICATION_EMAIL
): RenderedEmail {
  const adminRecipient = isValidEmailAddress(trustedAdminEmail)
    ? normalizeEmailAddress(trustedAdminEmail)
    : ADMIN_NOTIFICATION_EMAIL;
  const ticketLabel = String(ticketData.ticketNumber || ticketId).trim();
  const customerName = String(ticketData.customerName || "Customer").trim();
  const customerMobile = String(ticketData.customerMobile || "Not provided").trim() || "Not provided";
  const customerEmail = isValidEmailAddress(resolvedCustomerEmail)
    ? normalizeEmailAddress(resolvedCustomerEmail)
    : "Not registered";
  const address = String(ticketData.address || "Not provided").trim() || "Not provided";
  const serviceType = String(ticketData.category || "Service Request").trim() || "Service Request";
  const complaintDetails = String(ticketData.description || "No details provided").trim() || "No details provided";
  const preferredTime =
    String(ticketData.preferredAppointmentTime || "As soon as possible").trim() || "As soon as possible";
  const createdTimeStr = formatIstDateTime(ticketData.createdAtMs);
  const statusStr = String(ticketData.status || "NEW").replace(/_/g, " ").trim();

  // Admin recipient is permanently locked to admin@anamnetworks.com
  const subject = `New Service Ticket – Highway Eye Network – ${ticketLabel}`;

  const text = [
    "HIGHWAY EYE NETWORK — NEW SERVICE TICKET ALERT",
    "",
    `Ticket ID: ${ticketLabel}`,
    `Customer Name: ${customerName}`,
    `Customer Mobile Number: ${customerMobile}`,
    `Customer Email: ${customerEmail}`,
    `Service Address: ${address}`,
    `Service Type: ${serviceType}`,
    `Complaint Details: ${complaintDetails}`,
    `Preferred Service Time: ${preferredTime}`,
    `Ticket Creation Date & Time: ${createdTimeStr}`,
    `Current Ticket Status: ${statusStr}`,
    "",
    "Manage ticket: https://www.anamnetworks.com/ticket",
  ].join("\n");

  const html = `
  <div style="font-family:Arial,sans-serif;max-width:640px;margin:0 auto;color:#1a202c;border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;">
    <div style="background:#0b2447;color:#ffffff;padding:18px 24px;">
      <div style="font-size:12px;letter-spacing:0.8px;color:#fbbf24;font-weight:bold;">HIGHWAY EYE NETWORK</div>
      <h2 style="margin:6px 0 0;font-size:20px;">New Service Ticket – ${escapeHtml(ticketLabel)}</h2>
    </div>
    <div style="padding:20px 24px;background:#ffffff;">
      <p style="margin-top:0;">A new customer service ticket has been registered on Highway Eye Network.</p>
      <table style="width:100%;border-collapse:collapse;font-size:14px;">
        <tr><td style="padding:8px 0;font-weight:bold;width:190px;">Ticket ID</td><td style="padding:8px 0;">${escapeHtml(ticketLabel)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Customer Name</td><td style="padding:8px 0;">${escapeHtml(customerName)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Customer Mobile</td><td style="padding:8px 0;">${escapeHtml(customerMobile)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Customer Email</td><td style="padding:8px 0;">${escapeHtml(customerEmail)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Service Address</td><td style="padding:8px 0;">${escapeHtml(address)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Service Type</td><td style="padding:8px 0;">${escapeHtml(serviceType)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Complaint Details</td><td style="padding:8px 0;">${escapeHtml(complaintDetails)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Preferred Service Time</td><td style="padding:8px 0;">${escapeHtml(preferredTime)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Created Date &amp; Time</td><td style="padding:8px 0;">${escapeHtml(createdTimeStr)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Current Status</td><td style="padding:8px 0;"><strong>${escapeHtml(statusStr)}</strong></td></tr>
      </table>
      <p style="margin-top:18px;font-size:13px;color:#4a5568;">
        Open live operations portal: <a href="https://www.anamnetworks.com/ticket">https://www.anamnetworks.com/ticket</a>
      </p>
    </div>
  </div>`.trim();

  return {
    to: adminRecipient,
    subject,
    text,
    html,
  };
}

export function buildCustomerConfirmationEmail(
  ticketId: string,
  ticketData: TicketEmailPayload,
  customerEmail: string,
  supportUrl = "https://www.anamnetworks.com/support",
  supportPhone = "",
  supportEmail = ADMIN_NOTIFICATION_EMAIL
): RenderedEmail {
  const normalizedSupportEmail = isValidEmailAddress(supportEmail)
    ? normalizeEmailAddress(supportEmail)
    : ADMIN_NOTIFICATION_EMAIL;
  const normalizedCustomerEmail = normalizeEmailAddress(customerEmail);
  const ticketLabel = String(ticketData.ticketNumber || ticketId).trim();
  const customerName = String(ticketData.customerName || "Valued Customer").trim();
  const serviceType = String(ticketData.category || "Service Request").trim() || "Service Request";
  const rawDescription = String(ticketData.description || "Service complaint logged").trim();
  const complaintSummary =
    rawDescription.length > 260 ? `${rawDescription.slice(0, 257)}...` : rawDescription;
  const registeredTimeStr = formatIstDateTime(ticketData.createdAtMs);
  const statusStr = String(ticketData.status || "NEW").replace(/_/g, " ").trim();
  const cleanSupportUrl = supportUrl || "https://www.anamnetworks.com/support";
  const supportPhoneLine = supportPhone.trim() ? `Support Phone: ${supportPhone.trim()}\n` : "";
  const supportPhoneHtml = supportPhone.trim()
    ? `<div><strong>Support Phone:</strong> ${escapeHtml(supportPhone.trim())}</div>`
    : "";

  const subject = `Your Service Ticket Registered – Highway Eye Network – ${ticketLabel}`;

  const text = [
    `Hello ${customerName},`,
    "",
    "Thank you for contacting Highway Eye Network. Your service ticket has been successfully registered.",
    "",
    `Ticket ID: ${ticketLabel}`,
    `Service Type: ${serviceType}`,
    `Complaint Summary: ${complaintSummary}`,
    `Registered Date & Time: ${registeredTimeStr}`,
    `Current Ticket Status: ${statusStr}`,
    "",
    "Highway Eye Network Customer Support:",
    `Portal: ${cleanSupportUrl}`,
    `Email: ${normalizedSupportEmail}`,
    supportPhoneLine ? supportPhoneLine.trimEnd() : "",
    "",
    "We will keep you updated as our field team reviews and resolves your request.",
  ]
    .filter((line) => line !== undefined)
    .join("\n");

  const html = `
  <div style="font-family:Arial,sans-serif;max-width:640px;margin:0 auto;color:#1a202c;border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;">
    <div style="background:#138808;color:#ffffff;padding:18px 24px;">
      <div style="font-size:12px;letter-spacing:0.8px;font-weight:bold;">HIGHWAY EYE NETWORK</div>
      <h2 style="margin:6px 0 0;font-size:20px;">Service Ticket Registered – ${escapeHtml(ticketLabel)}</h2>
    </div>
    <div style="padding:20px 24px;background:#ffffff;">
      <p style="margin-top:0;">Dear <strong>${escapeHtml(customerName)}</strong>,</p>
      <p>Your service ticket has been registered with Highway Eye Network. Please save your Ticket ID for reference.</p>
      <table style="width:100%;border-collapse:collapse;font-size:14px;">
        <tr><td style="padding:8px 0;font-weight:bold;width:180px;">Customer Name</td><td style="padding:8px 0;">${escapeHtml(customerName)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Ticket ID</td><td style="padding:8px 0;"><strong>${escapeHtml(ticketLabel)}</strong></td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Service Type</td><td style="padding:8px 0;">${escapeHtml(serviceType)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Complaint Summary</td><td style="padding:8px 0;">${escapeHtml(complaintSummary)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Registered Date &amp; Time</td><td style="padding:8px 0;">${escapeHtml(registeredTimeStr)}</td></tr>
        <tr><td style="padding:8px 0;font-weight:bold;">Current Status</td><td style="padding:8px 0;">${escapeHtml(statusStr)}</td></tr>
      </table>
      <div style="margin-top:18px;padding:14px;background:#f8fafc;border-radius:8px;font-size:13px;color:#334155;">
        <div style="font-weight:bold;margin-bottom:6px;">Highway Eye Network Customer Support</div>
        <div><strong>Web Portal:</strong> <a href="${escapeHtml(cleanSupportUrl)}">${escapeHtml(cleanSupportUrl)}</a></div>
        <div><strong>Support Email:</strong> ${escapeHtml(normalizedSupportEmail)}</div>
        ${supportPhoneHtml}
      </div>
    </div>
  </div>`.trim();

  return {
    to: normalizedCustomerEmail,
    subject,
    text,
    html,
  };
}

export async function sendEmailWithProvider(
  config: EmailProviderConfig,
  email: RenderedEmail,
  fetchImpl: typeof fetch = fetch
): Promise<EmailDeliveryResult> {
  if (!config.apiKey || !config.apiKey.trim()) {
    return {
      ok: false,
      retryable: true,
      httpCode: 0,
      messageId: "",
      error: "EMAIL_API_KEY secret is not configured.",
    };
  }
  if (!isValidEmailAddress(email.to)) {
    return {
      ok: false,
      retryable: false,
      httpCode: 400,
      messageId: "",
      error: "Invalid recipient email address.",
    };
  }
  if (!isValidEmailAddress(config.fromEmail)) {
    return {
      ok: false,
      retryable: false,
      httpCode: 400,
      messageId: "",
      error: "Configured sender email (EMAIL_FROM) is invalid.",
    };
  }

  const fromName = (config.fromName || "Highway Eye Network").trim();
  const fromEmail = normalizeEmailAddress(config.fromEmail);
  const provider = resolveProviderName(config.provider);

  let endpoint = "";
  let headers: Record<string, string> = {
    "Content-Type": "application/json",
  };
  let payload: unknown;

  switch (provider) {
    case "sendgrid": {
      endpoint = config.apiEndpoint?.trim() || "https://api.sendgrid.com/v3/mail/send";
      headers = {
        ...headers,
        Authorization: `Bearer ${config.apiKey.trim()}`,
      };
      payload = {
        personalizations: [{ to: [{ email: email.to }] }],
        from: { email: fromEmail, name: fromName },
        reply_to: { email: ADMIN_NOTIFICATION_EMAIL, name: fromName },
        subject: email.subject,
        content: [
          { type: "text/plain", value: email.text },
          { type: "text/html", value: email.html },
        ],
      };
      break;
    }
    case "brevo": {
      endpoint = config.apiEndpoint?.trim() || "https://api.brevo.com/v3/smtp/email";
      headers = {
        ...headers,
        "api-key": config.apiKey.trim(),
      };
      payload = {
        sender: { email: fromEmail, name: fromName },
        to: [{ email: email.to }],
        replyTo: { email: ADMIN_NOTIFICATION_EMAIL, name: fromName },
        subject: email.subject,
        textContent: email.text,
        htmlContent: email.html,
      };
      break;
    }
    case "postmark": {
      endpoint = config.apiEndpoint?.trim() || "https://api.postmarkapp.com/email";
      headers = {
        ...headers,
        Accept: "application/json",
        "X-Postmark-Server-Token": config.apiKey.trim(),
      };
      payload = {
        From: `${fromName} <${fromEmail}>`,
        To: email.to,
        ReplyTo: ADMIN_NOTIFICATION_EMAIL,
        Subject: email.subject,
        TextBody: email.text,
        HtmlBody: email.html,
      };
      break;
    }
    case "webhook": {
      endpoint = (config.apiEndpoint || "").trim();
      if (!endpoint.startsWith("https://")) {
        return {
          ok: false,
          retryable: false,
          httpCode: 400,
          messageId: "",
          error: "EMAIL_API_ENDPOINT must use https:// for webhook provider.",
        };
      }
      headers = {
        ...headers,
        Authorization: `Bearer ${config.apiKey.trim()}`,
      };
      payload = {
        from: { email: fromEmail, name: fromName },
        to: email.to,
        replyTo: ADMIN_NOTIFICATION_EMAIL,
        subject: email.subject,
        text: email.text,
        html: email.html,
      };
      break;
    }
    case "resend":
    default: {
      endpoint = config.apiEndpoint?.trim() || "https://api.resend.com/emails";
      headers = {
        ...headers,
        Authorization: `Bearer ${config.apiKey.trim()}`,
      };
      payload = {
        from: `${fromName} <${fromEmail}>`,
        to: [email.to],
        reply_to: ADMIN_NOTIFICATION_EMAIL,
        subject: email.subject,
        text: email.text,
        html: email.html,
      };
      break;
    }
  }

  try {
    const response = await fetchImpl(endpoint, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
    });
    const rawBody = await response.text();
    let parsed: Record<string, unknown> = {};
    try {
      parsed = rawBody ? (JSON.parse(rawBody) as Record<string, unknown>) : {};
    } catch {
      parsed = {};
    }

    if (response.ok) {
      const msgId = String(
        parsed.id ||
          parsed.messageId ||
          parsed.MessageID ||
          response.headers.get("x-message-id") ||
          ""
      ).slice(0, 160);
      return {
        ok: true,
        retryable: false,
        httpCode: response.status,
        messageId: msgId,
        error: "",
      };
    }

    const retryable =
      response.status === 408 ||
      response.status === 425 ||
      response.status === 429 ||
      response.status >= 500;
    const providerErr = String(
      parsed.message || parsed.error || rawBody || `HTTP ${response.status}`
    ).slice(0, 280);

    return {
      ok: false,
      retryable,
      httpCode: response.status,
      messageId: "",
      error: `HTTP ${response.status}: ${providerErr}`.slice(0, 300),
    };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Network request failed";
    return {
      ok: false,
      retryable: true,
      httpCode: 0,
      messageId: "",
      error: message.slice(0, 300),
    };
  }
}

export interface DispatchOutcome {
  adminAttempted: boolean;
  adminSent: boolean;
  adminDuplicateSkipped: boolean;
  customerAttempted: boolean;
  customerSent: boolean;
  customerSkippedInvalidEmail: boolean;
  customerDuplicateSkipped: boolean;
  staffEmailsSent: number;
}

export async function dispatchTicketCreationEmails(params: {
  ticketId: string;
  ticketData: TicketEmailPayload;
  resolvedCustomerEmail: string;
  providerConfig: EmailProviderConfig;
  store: EmailWorkflowStore;
  trustedAdminEmail?: string;
  mailTicketEnabled?: boolean;
  customerConfirmationEnabled?: boolean;
  fetchImpl?: typeof fetch;
  logger?: { info: (msg: string) => void; warn: (msg: string) => void; error: (msg: string) => void };
  maxRetries?: number;
  inlineRetryDelayMs?: number;
}): Promise<DispatchOutcome> {
  const {
    ticketId,
    ticketData,
    resolvedCustomerEmail,
    providerConfig,
    store,
    trustedAdminEmail = ADMIN_NOTIFICATION_EMAIL,
    mailTicketEnabled = true,
    customerConfirmationEnabled = CUSTOMER_CONFIRMATION_EMAIL_ENABLED,
    fetchImpl = fetch,
    logger = console,
    maxRetries = 5,
    inlineRetryDelayMs = 250,
  } = params;

  const outcome: DispatchOutcome = {
    adminAttempted: false,
    adminSent: false,
    adminDuplicateSkipped: false,
    customerAttempted: false,
    customerSent: false,
    customerSkippedInvalidEmail: false,
    customerDuplicateSkipped: false,
    staffEmailsSent: 0, // Staff email notifications are strictly DISABLED
  };

  if (!mailTicketEnabled) {
    logger.info(`[ticketEmail] Skipped ticket=${ticketId}: mail notifications disabled by Admin.`);
    return outcome;
  }

  if (!isValidNewTicketPayload(ticketData)) {
    logger.warn(`[ticketEmail] Skipped invalid/incomplete ticket payload for ${ticketId}`);
    return outcome;
  }

  const adminRecipient = isValidEmailAddress(trustedAdminEmail)
    ? normalizeEmailAddress(trustedAdminEmail)
    : ADMIN_NOTIFICATION_EMAIL;
  const ticketNumber = String(ticketData.ticketNumber || ticketId).slice(0, 40);
  const providerName = resolveProviderName(providerConfig.provider);

  async function processSingleJob(
    jobId: string,
    recipientType: "ADMIN" | "CUSTOMER",
    recipientEmail: string,
    email: RenderedEmail | null,
    skipInvalidReason: string
  ): Promise<"SENT" | "FAILED" | "DUPLICATE" | "SKIPPED_INVALID"> {
    const initialStatus: EmailJobStatus = email ? "PENDING" : "SKIPPED_INVALID_EMAIL";
    const reserved = await store.reserveJob(jobId, {
      idempotencyKey: jobId,
      ticketId,
      ticketNumber,
      recipientType,
      recipientEmail: recipientEmail.slice(0, 150),
      subject: (email?.subject || "Invalid Customer Email").slice(0, 200),
      provider: providerName,
      providerMessageId: "",
      status: initialStatus,
      retryCount: 0,
      maxRetries,
      nextRetryAtMs: 0,
      lastError: email ? "" : skipInvalidReason.slice(0, 300),
      createdBy: "CLOUD_FUNCTION",
    });

    if (!reserved) {
      logger.info(`[ticketEmail] Duplicate suppressed for ${recipientType} ticket=${ticketNumber}`);
      return "DUPLICATE";
    }

    if (!email) {
      logger.warn(
        `[ticketEmail] Skipped ${recipientType} email for ticket=${ticketNumber}: invalid/missing email (${maskEmailForLog(recipientEmail)})`
      );
      return "SKIPPED_INVALID";
    }

    let result = await sendEmailWithProvider(providerConfig, email, fetchImpl);
    if (!result.ok && result.retryable && inlineRetryDelayMs >= 0) {
      if (inlineRetryDelayMs > 0) {
        await new Promise((r) => setTimeout(r, inlineRetryDelayMs));
      }
      result = await sendEmailWithProvider(providerConfig, email, fetchImpl);
    }

    if (result.ok) {
      await store.markJobSent(jobId, providerName, result.messageId);
      logger.info(
        `[ticketEmail] Sent ${recipientType} email for ticket=${ticketNumber} to=${maskEmailForLog(email.to)}`
      );
      return "SENT";
    }

    const nextRetryCount = 1;
    const deadLetter = !result.retryable || nextRetryCount >= maxRetries;
    const nextRetryAtMs = deadLetter ? 0 : Date.now() + computeRetryBackoffMs(nextRetryCount);
    await store.markJobFailed(
      jobId,
      providerName,
      nextRetryCount,
      maxRetries,
      nextRetryAtMs,
      result.error,
      deadLetter
    );
    logger.error(
      `[ticketEmail] Delivery failed ${recipientType} ticket=${ticketNumber} retryable=${result.retryable} err=${result.error}`
    );
    return "FAILED";
  }

  // 1) Admin email notification (server-configured Admin mail ID, default admin@anamnetworks.com)
  const adminJobId = `admin_${ticketId}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
  const adminEmail = buildAdminTicketEmail(ticketId, ticketData, resolvedCustomerEmail, adminRecipient);
  const adminRes = await processSingleJob(adminJobId, "ADMIN", adminRecipient, adminEmail, "");
  outcome.adminAttempted = adminRes !== "DUPLICATE";
  outcome.adminSent = adminRes === "SENT";
  outcome.adminDuplicateSkipped = adminRes === "DUPLICATE";

  // 2) Customer confirmation email (only if ENABLED in Admin settings and email passes validation)
  if (customerConfirmationEnabled) {
    const cleanCustEmail = normalizeEmailAddress(resolvedCustomerEmail);
    const custJobId = `customer_${ticketId}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
    if (isValidEmailAddress(cleanCustEmail)) {
      const custEmail = buildCustomerConfirmationEmail(
        ticketId,
        ticketData,
        cleanCustEmail,
        providerConfig.supportUrl,
        providerConfig.supportPhone,
        adminRecipient
      );
      const custRes = await processSingleJob(custJobId, "CUSTOMER", cleanCustEmail, custEmail, "");
      outcome.customerAttempted = custRes !== "DUPLICATE";
      outcome.customerSent = custRes === "SENT";
      outcome.customerDuplicateSkipped = custRes === "DUPLICATE";
    } else {
      const skipRes = await processSingleJob(
        custJobId,
        "CUSTOMER",
        cleanCustEmail,
        null,
        "Customer email is missing or failed format validation."
      );
      outcome.customerSkippedInvalidEmail = skipRes === "SKIPPED_INVALID";
      outcome.customerDuplicateSkipped = skipRes === "DUPLICATE";
    }
  }

  // 3) Staff email notifications remain DISABLED per configuration
  return outcome;
}
