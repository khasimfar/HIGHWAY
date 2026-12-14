import * as admin from "firebase-admin";
import * as logger from "firebase-functions/logger";
import { defineSecret } from "firebase-functions/params";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import { DATABASE_ID } from "./railwireSync";
import {
  ADMIN_NOTIFICATION_EMAIL,
  CUSTOMER_CONFIRMATION_EMAIL_ENABLED,
  EmailJobRecord,
  EmailProviderConfig,
  EmailWorkflowStore,
  TicketEmailPayload,
  buildAdminTicketEmail,
  buildCustomerConfirmationEmail,
  computeRetryBackoffMs,
  dispatchTicketCreationEmails,
  isValidEmailAddress,
  maskEmailForLog,
  normalizeEmailAddress,
  resolveProviderName,
  sendEmailWithProvider,
} from "./emailCore";

export const emailApiKey = defineSecret("EMAIL_API_KEY");

function getDb(): admin.firestore.Firestore {
  return admin.firestore(DATABASE_ID);
}

function loadProviderConfig(apiKeyValue: string): EmailProviderConfig {
  return {
    provider: resolveProviderName(process.env.EMAIL_PROVIDER),
    apiKey: apiKeyValue,
    fromEmail: process.env.EMAIL_FROM || "support@anamnetworks.com",
    fromName: process.env.EMAIL_FROM_NAME || "Highway Eye Network",
    apiEndpoint: process.env.EMAIL_API_ENDPOINT || "",
    supportUrl: process.env.EMAIL_SUPPORT_URL || "https://www.anamnetworks.com/support",
    supportPhone: process.env.EMAIL_SUPPORT_PHONE || "",
  };
}

function createFirestoreEmailStore(db: admin.firestore.Firestore): EmailWorkflowStore {
  return {
    async reserveJob(jobId: string, initialRecord: EmailJobRecord): Promise<boolean> {
      const ref = db.collection("email_notifications").doc(jobId);
      return db.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        if (snap.exists) {
          return false;
        }
        tx.set(ref, {
          ...initialRecord,
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        return true;
      });
    },
    async markJobSent(jobId: string, provider: string, providerMessageId: string): Promise<void> {
      await db.collection("email_notifications").doc(jobId).update({
        provider,
        providerMessageId: providerMessageId.slice(0, 160),
        status: "SENT",
        nextRetryAtMs: 0,
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    },
    async markJobFailed(
      jobId: string,
      provider: string,
      retryCount: number,
      maxRetries: number,
      nextRetryAtMs: number,
      error: string,
      deadLetter: boolean
    ): Promise<void> {
      await db.collection("email_notifications").doc(jobId).update({
        provider,
        status: deadLetter ? "DEAD_LETTER" : "FAILED",
        retryCount,
        maxRetries,
        nextRetryAtMs,
        lastError: error.slice(0, 300),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    },
  };
}

async function resolveRegisteredCustomerEmail(
  db: admin.firestore.Firestore,
  ticketData: Record<string, unknown>
): Promise<string> {
  const fromTicket = normalizeEmailAddress(ticketData.customerEmail);
  if (isValidEmailAddress(fromTicket)) {
    return fromTicket;
  }

  const customerUid = String(ticketData.customerUid || "").trim();
  if (!customerUid || customerUid.startsWith("WA_")) {
    return "";
  }

  try {
    const userDoc = await db.collection("users").doc(customerUid).get();
    const fromUserDoc = normalizeEmailAddress(userDoc.data()?.email);
    if (isValidEmailAddress(fromUserDoc)) {
      return fromUserDoc;
    }
  } catch (err) {
    logger.warn("Unable to read user profile for email lookup", {
      uid: customerUid.slice(0, 24),
      err: err instanceof Error ? err.message : String(err),
    });
  }

  try {
    const authUser = await admin.auth().getUser(customerUid);
    const fromAuth = normalizeEmailAddress(authUser.email);
    if (isValidEmailAddress(fromAuth)) {
      return fromAuth;
    }
  } catch {
    // User record may not exist in Auth (e.g., synthetic/on-site entry)
  }

  return "";
}

function toTicketEmailPayload(data: Record<string, unknown>): TicketEmailPayload {
  const createdTs = data.createdAt as admin.firestore.Timestamp | undefined;
  return {
    ticketNumber: String(data.ticketNumber || ""),
    customerUid: String(data.customerUid || ""),
    customerId: String(data.customerId || ""),
    customerName: String(data.customerName || ""),
    customerMobile: String(data.customerMobile || ""),
    customerEmail: String(data.customerEmail || ""),
    address: String(data.address || ""),
    category: String(data.category || ""),
    description: String(data.description || ""),
    preferredAppointmentTime: String(data.preferredAppointmentTime || ""),
    status: String(data.status || "NEW"),
    sourceChannel: String(data.sourceChannel || "APK"),
    createdAtMs: createdTs && typeof createdTs.toMillis === "function" ? createdTs.toMillis() : Date.now(),
  };
}

interface AdminMailPolicy {
  adminEmail: string;
  mailTicketEnabled: boolean;
  customerConfirmationEnabled: boolean;
}

async function loadAdminMailPolicy(db: admin.firestore.Firestore): Promise<AdminMailPolicy> {
  try {
    const snap = await db.collection("app_settings").doc("company_config").get();
    const cfg = snap.exists ? snap.data() : undefined;
    const rawEmail = normalizeEmailAddress(cfg?.supportEmail);
    return {
      adminEmail: isValidEmailAddress(rawEmail) ? rawEmail : ADMIN_NOTIFICATION_EMAIL,
      mailTicketEnabled: cfg?.mailTicketEnabled !== false,
      customerConfirmationEnabled: cfg?.customerConfirmationMailEnabled !== false,
    };
  } catch (err) {
    logger.warn("Unable to load company_config mail policy; using defaults", {
      err: err instanceof Error ? err.message : String(err),
    });
    return {
      adminEmail: ADMIN_NOTIFICATION_EMAIL,
      mailTicketEnabled: true,
      customerConfirmationEnabled: CUSTOMER_CONFIRMATION_EMAIL_ENABLED,
    };
  }
}

export async function dispatchTicketRegistrationEmails(
  db: admin.firestore.Firestore,
  ticketId: string,
  ticketData: Record<string, unknown>
): Promise<void> {
  const [resolvedCustomerEmail, policy] = await Promise.all([
    resolveRegisteredCustomerEmail(db, ticketData),
    loadAdminMailPolicy(db),
  ]);
  const payload = toTicketEmailPayload(ticketData);
  const providerConfig = loadProviderConfig(emailApiKey.value());
  const store = createFirestoreEmailStore(db);

  await dispatchTicketCreationEmails({
    ticketId,
    ticketData: payload,
    resolvedCustomerEmail,
    providerConfig,
    store,
    trustedAdminEmail: policy.adminEmail,
    mailTicketEnabled: policy.mailTicketEnabled,
    customerConfirmationEnabled: policy.customerConfirmationEnabled,
    logger: {
      info: (msg) => logger.info(msg),
      warn: (msg) => logger.warn(msg),
      error: (msg) => logger.error(msg),
    },
  });
}

async function deliverSingleEmailJobDoc(
  db: admin.firestore.Firestore,
  jobSnap: admin.firestore.QueryDocumentSnapshot | admin.firestore.DocumentSnapshot,
  providerConfig: EmailProviderConfig
): Promise<boolean> {
  const job = jobSnap.data();
  if (!job) return false;
  const ticketId = String(job.ticketId || "");
  if (!ticketId) return false;

  const ticketSnap = await db.collection("service_tickets").doc(ticketId).get();
  if (!ticketSnap.exists) {
    await jobSnap.ref.update({
      status: "DEAD_LETTER",
      lastError: "Source ticket no longer exists.",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    return false;
  }

  const ticketData = ticketSnap.data() || {};
  const payload = toTicketEmailPayload(ticketData);
  const [resolvedCustomerEmail, policy] = await Promise.all([
    resolveRegisteredCustomerEmail(db, ticketData),
    loadAdminMailPolicy(db),
  ]);
  const recipientType = String(job.recipientType || "") === "CUSTOMER" ? "CUSTOMER" : "ADMIN";

  // Admin recipient is always enforced by Admin-only company_config (default admin@anamnetworks.com)
  const rendered =
    recipientType === "ADMIN"
      ? buildAdminTicketEmail(ticketId, payload, resolvedCustomerEmail, policy.adminEmail)
      : policy.customerConfirmationEnabled && isValidEmailAddress(resolvedCustomerEmail)
        ? buildCustomerConfirmationEmail(
            ticketId,
            payload,
            resolvedCustomerEmail,
            providerConfig.supportUrl,
            providerConfig.supportPhone,
            policy.adminEmail
          )
        : null;

  if (!rendered) {
    await jobSnap.ref.update({
      status: "SKIPPED_INVALID_EMAIL",
      nextRetryAtMs: 0,
      lastError: "Customer email missing or invalid.",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    return false;
  }

  const result = await sendEmailWithProvider(providerConfig, rendered);
  const providerName = resolveProviderName(providerConfig.provider);
  if (result.ok) {
    await jobSnap.ref.update({
      provider: providerName,
      providerMessageId: result.messageId.slice(0, 160),
      status: "SENT",
      nextRetryAtMs: 0,
      lastError: "",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    logger.info("Retry email succeeded", {
      jobId: jobSnap.id,
      recipientType,
      to: maskEmailForLog(rendered.to),
    });
    return true;
  }

  const retryCount = Number(job.retryCount || 0) + 1;
  const maxRetries = Math.max(1, Number(job.maxRetries || 5));
  const deadLetter = !result.retryable || retryCount >= maxRetries;
  const nextRetryAtMs = deadLetter ? 0 : Date.now() + computeRetryBackoffMs(retryCount);

  await jobSnap.ref.update({
    provider: providerName,
    status: deadLetter ? "DEAD_LETTER" : "FAILED",
    retryCount,
    nextRetryAtMs,
    lastError: result.error.slice(0, 300),
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return false;
}

export async function retryDueTicketEmailNotifications(db: admin.firestore.Firestore): Promise<number> {
  const nowMs = Date.now();
  const providerConfig = loadProviderConfig(emailApiKey.value());
  if (!providerConfig.apiKey) {
    return 0;
  }

  const dueSnap = await db
    .collection("email_notifications")
    .where("status", "==", "FAILED")
    .where("nextRetryAtMs", "<=", nowMs)
    .limit(10)
    .get();

  let sentCount = 0;
  for (const jobDoc of dueSnap.docs) {
    if (Number(jobDoc.data().nextRetryAtMs || 0) > 0) {
      const ok = await deliverSingleEmailJobDoc(db, jobDoc, providerConfig);
      if (ok) sentCount++;
    }
  }
  return sentCount;
}

async function isAdminCaller(
  db: admin.firestore.Firestore,
  authToken: admin.auth.DecodedIdToken
): Promise<boolean> {
  const email = (authToken.email || "").toLowerCase();
  if (email === ADMIN_NOTIFICATION_EMAIL && authToken.email_verified === true) {
    return true;
  }
  const adminDoc = await db.collection("admins").doc(authToken.uid).get();
  if (adminDoc.exists) return true;
  const userDoc = await db.collection("users").doc(authToken.uid).get();
  return userDoc.exists && userDoc.data()?.role === "ADMIN" && userDoc.data()?.active === true;
}

/**
 * Authenticated & Admin-only callable function to safely retry failed ticket email notifications.
 * Admin recipient (admin@anamnetworks.com) is immutable server-side; staff notifications stay disabled.
 */
export const retryTicketEmailNotification = onCall(
  {
    secrets: [emailApiKey],
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Authentication is required.");
    }
    const db = getDb();
    const isAdmin = await isAdminCaller(db, request.auth.token);
    if (!isAdmin) {
      throw new HttpsError("permission-denied", "Only Admin can retry email notifications.");
    }

    const ticketId = String(request.data?.ticketId || "").trim();
    if (!ticketId || ticketId.length > 128) {
      throw new HttpsError("invalid-argument", "Valid ticketId is required.");
    }

    const providerConfig = loadProviderConfig(emailApiKey.value());
    const jobsSnap = await db
      .collection("email_notifications")
      .where("ticketId", "==", ticketId)
      .get();

    if (jobsSnap.empty) {
      const ticketSnap = await db.collection("service_tickets").doc(ticketId).get();
      if (!ticketSnap.exists) {
        throw new HttpsError("not-found", "Service ticket not found.");
      }
      await dispatchTicketRegistrationEmails(db, ticketId, (ticketSnap.data() || {}) as Record<string, unknown>);
      return { ok: true, retried: 2 };
    }

    let retried = 0;
    for (const jobDoc of jobsSnap.docs) {
      const status = String(jobDoc.data().status || "");
      if (status !== "SENT" && status !== "SKIPPED_INVALID_EMAIL") {
        await deliverSingleEmailJobDoc(db, jobDoc, providerConfig);
        retried++;
      }
    }
    return { ok: true, retried };
  }
);

/**
 * Authenticated & ownership-checked callable allowing customer (ticket owner) or Admin
 * to inspect non-sensitive email delivery status for a ticket.
 */
export const getTicketEmailNotificationStatus = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  const ticketId = String(request.data?.ticketId || "").trim();
  if (!ticketId || ticketId.length > 128) {
    throw new HttpsError("invalid-argument", "Valid ticketId is required.");
  }

  const db = getDb();
  const ticketSnap = await db.collection("service_tickets").doc(ticketId).get();
  if (!ticketSnap.exists) {
    throw new HttpsError("not-found", "Service ticket not found.");
  }

  const ticketData = ticketSnap.data() || {};
  const isOwner = ticketData.customerUid === request.auth.uid || ticketData.createdBy === request.auth.uid;
  const isAdmin = await isAdminCaller(db, request.auth.token);
  if (!isOwner && !isAdmin) {
    throw new HttpsError("permission-denied", "Access denied for this ticket.");
  }

  const adminJobSnap = await db.collection("email_notifications").doc(`admin_${ticketId}`).get();
  const custJobSnap = await db.collection("email_notifications").doc(`customer_${ticketId}`).get();

  return {
    ticketId,
    ticketNumber: String(ticketData.ticketNumber || ""),
    adminEmailStatus: adminJobSnap.exists ? String(adminJobSnap.data()?.status || "PENDING") : "PENDING",
    customerEmailStatus: custJobSnap.exists ? String(custJobSnap.data()?.status || "PENDING") : "PENDING",
    staffEmailNotificationsEnabled: false,
  };
});
