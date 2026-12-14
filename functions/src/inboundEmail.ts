import * as admin from "firebase-admin";
import * as logger from "firebase-functions/logger";
import { defineSecret } from "firebase-functions/params";
import { onRequest } from "firebase-functions/v2/https";
import { ADMIN_NOTIFICATION_EMAIL, maskEmailForLog, normalizeEmailAddress } from "./emailCore";
import { DATABASE_ID } from "./railwireSync";
import {
  InboundCustomerIdentity,
  InboundEmailStore,
  MatchedExistingTicket,
  processInboundEmailEvent,
  verifyWebhookSecret,
} from "./inboundEmailCore";

export const inboundEmailWebhookSecret = defineSecret("INBOUND_EMAIL_WEBHOOK_SECRET");

function getDb(): admin.firestore.Firestore {
  return admin.firestore(DATABASE_ID);
}

function createFirestoreInboundStore(db: admin.firestore.Firestore): InboundEmailStore {
  return {
    async reserveInboundEvent(eventId, metadata): Promise<boolean> {
      const ref = db.collection("inbound_email_events").doc(eventId);
      return db.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        if (snap.exists) {
          return false;
        }
        tx.set(ref, {
          messageId: metadata.messageId,
          senderEmail: metadata.senderEmail.slice(0, 150),
          subject: metadata.subject.slice(0, 250),
          action: "PROCESSING",
          ticketId: "",
          ticketNumber: "",
          reason: "",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        return true;
      });
    },

    async finalizeInboundEvent(eventId, outcome): Promise<void> {
      await db.collection("inbound_email_events").doc(eventId).update({
        action: outcome.action,
        ticketId: outcome.ticketId.slice(0, 128),
        ticketNumber: outcome.ticketNumber.slice(0, 40),
        reason: outcome.reason.slice(0, 250),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    },

    async findCustomerByEmail(email: string): Promise<InboundCustomerIdentity | null> {
      const clean = normalizeEmailAddress(email);
      if (!clean) return null;

      try {
        const userSnap = await db
          .collection("users")
          .where("email", "==", clean)
          .limit(1)
          .get();
        if (!userSnap.empty) {
          const doc = userSnap.docs[0];
          const data = doc.data();
          return {
            customerUid: String(data.userId || doc.id),
            customerId: String(data.employeeId || doc.id.slice(0, 12)),
            customerName: String(data.name || ""),
            customerMobile: String(data.phone || ""),
          };
        }
      } catch (err) {
        logger.warn("User lookup by email failed", {
          err: err instanceof Error ? err.message : String(err),
        });
      }

      try {
        const authUser = await admin.auth().getUserByEmail(clean);
        return {
          customerUid: authUser.uid,
          customerId: `CUS-${authUser.uid.slice(0, 6).toUpperCase()}`,
          customerName: authUser.displayName || "",
          customerMobile: authUser.phoneNumber || "",
        };
      } catch {
        return null;
      }
    },

    async findTicketByNumber(ticketNumber: string): Promise<MatchedExistingTicket | null> {
      const snap = await db
        .collection("service_tickets")
        .where("ticketNumber", "==", ticketNumber)
        .limit(1)
        .get();
      if (snap.empty) return null;
      const doc = snap.docs[0];
      const data = doc.data();
      return {
        id: doc.id,
        ticketNumber: String(data.ticketNumber || doc.id),
        assignedStaffUid: String(data.assignedStaffUid || ""),
        customerName: String(data.customerName || "Customer"),
        status: String(data.status || "AVAILABLE"),
        dailyWorkLogs: Array.isArray(data.dailyWorkLogs)
          ? data.dailyWorkLogs.map((x) => String(x))
          : [],
      };
    },

    async findOpenTicketBySenderEmail(senderEmail: string): Promise<MatchedExistingTicket | null> {
      const clean = normalizeEmailAddress(senderEmail);
      if (!clean) return null;
      const snap = await db
        .collection("service_tickets")
        .where("customerEmail", "==", clean)
        .limit(10)
        .get();
      if (snap.empty) return null;
      const openDoc = snap.docs.find((d) => {
        const st = String(d.data().status || "");
        return st !== "CLOSED";
      });
      if (!openDoc) return null;
      const data = openDoc.data();
      return {
        id: openDoc.id,
        ticketNumber: String(data.ticketNumber || openDoc.id),
        assignedStaffUid: String(data.assignedStaffUid || ""),
        customerName: String(data.customerName || "Customer"),
        status: String(data.status || "AVAILABLE"),
        dailyWorkLogs: Array.isArray(data.dailyWorkLogs)
          ? data.dailyWorkLogs.map((x) => String(x))
          : [],
      };
    },

    async createEmailServiceTicket(payload) {
      const counterRef = db.collection("app_settings").doc("ticket_counter");
      const ticketRef = db.collection("service_tickets").doc();
      const year = new Date().getUTCFullYear();

      const ticketNumber = await db.runTransaction(async (tx) => {
        const cSnap = await tx.get(counterRef);
        const seq = cSnap.exists ? Number(cSnap.data()?.nextNumber || 0) + 1 : 1;
        const generated = `HEN-${year}-EM${String(seq).padStart(4, "0")}`;
        tx.set(
          counterRef,
          {
            nextNumber: seq,
            updatedBy: "INBOUND_EMAIL_WEBHOOK",
            updatedAt: admin.firestore.FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(ticketRef, {
          ticketNumber: generated,
          customerUid: payload.customerUid.slice(0, 128),
          customerId: payload.customerId.slice(0, 60),
          customerName: payload.customerName.slice(0, 100),
          customerMobile: payload.customerMobile.slice(0, 24),
          customerEmail: payload.customerEmail.slice(0, 150),
          address: payload.address.slice(0, 250),
          category: payload.category,
          description: payload.description.slice(0, 1200),
          photoUri1: "",
          photoUri2: "",
          beforePhotoUri1: "",
          beforePhotoUri2: "",
          latitude: 0,
          longitude: 0,
          preferredAppointmentTime: "Today 10:00 AM - 01:00 PM",
          assignedStaffUid: "",
          assignedStaffName: "",
          priority: "NORMAL",
          status: "AVAILABLE",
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
          completionPhotoUris: [],
          customerSignatureData: "",
          customerSignaturePhotoUri: "",
          completedAtMs: 0,
          adminApprovalStatus: "PENDING",
          adminApprovedBy: "",
          pdfSharedWithCustomer: false,
          reopenCount: 0,
          railwireTicketId: "",
          railwireSyncStatus: "NOT_CONNECTED",
          sourceChannel: "EMAIL",
          senderEmail: payload.senderEmail.slice(0, 150),
          emailSubject: payload.emailSubject.slice(0, 250),
          emailMessageId: payload.emailMessageId.slice(0, 160),
          createdBy: payload.customerUid.slice(0, 128),
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        return generated;
      });

      return { ticketId: ticketRef.id, ticketNumber };
    },

    async appendEmailReplyToTicket({ ticket, senderEmail, senderName, subject, replySnippet }) {
      const logEntry = `Email reply (${senderName} <${senderEmail}>): ${subject} — ${replySnippet}`.slice(0, 320);
      const updatedLogs = [...ticket.dailyWorkLogs, logEntry].slice(-30);
      await db.collection("service_tickets").doc(ticket.id).update({
        dailyWorkLogs: updatedLogs,
        dailyWorkNotes: logEntry.slice(0, 1000),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });

      const targetUid = ticket.assignedStaffUid || "ADMIN_BROADCAST";
      const targetRole = ticket.assignedStaffUid ? "STAFF" : "ADMIN";
      await db.collection("customer_notifications").add({
        targetUid,
        targetRole,
        ticketId: ticket.id,
        ticketNumber: ticket.ticketNumber.slice(0, 40),
        title: `Customer Email Reply: ${ticket.ticketNumber}`,
        message: `${senderName}: ${replySnippet.slice(0, 180)}`,
        type: "TICKET_EMAIL_REPLY",
        read: false,
        createdBy: "INBOUND_EMAIL_WEBHOOK",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    },
  };
}

/**
 * HTTPS Webhook converting customer inbound emails (e.g. sent to admin@anamnetworks.com)
 * into Highway Eye Service Tickets (sourceChannel: "EMAIL") or merging replies onto existing tickets.
 */
export const inboundEmailToServiceTicket = onRequest(
  {
    secrets: [inboundEmailWebhookSecret],
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method Not Allowed. Use POST." });
      return;
    }

    const expectedSecret = inboundEmailWebhookSecret.value() || "";
    if (!expectedSecret.trim()) {
      res.status(503).json({ error: "INBOUND_EMAIL_WEBHOOK_SECRET is not configured." });
      return;
    }

    if (!verifyWebhookSecret(req.headers, expectedSecret)) {
      res.status(403).json({ error: "Unauthorized inbound email webhook secret." });
      return;
    }

    const db = getDb();
    let trustedSupportEmails = [
      ADMIN_NOTIFICATION_EMAIL,
      process.env.EMAIL_FROM || "support@anamnetworks.com",
    ];
    try {
      const cfgSnap = await db.collection("app_settings").doc("company_config").get();
      const configuredSupport = normalizeEmailAddress(cfgSnap.data()?.supportEmail);
      if (configuredSupport) {
        trustedSupportEmails = [...trustedSupportEmails, configuredSupport];
      }
    } catch (cfgErr) {
      logger.warn("Unable to load company_config for inbound email loop guard", {
        err: cfgErr instanceof Error ? cfgErr.message : String(cfgErr),
      });
    }

    try {
      const store = createFirestoreInboundStore(db);
      const result = await processInboundEmailEvent({
        rawBody: req.body,
        trustedSupportEmails,
        store,
      });

      logger.info("[inboundEmailToServiceTicket] Processed webhook", {
        status: result.status,
        ticketNumber: result.ticketNumber,
        sender: maskEmailForLog(String((req.body as Record<string, unknown>)?.from || "")),
      });

      const httpCode = result.status === "INVALID_SENDER" ? 400 : 200;
      res.status(httpCode).json(result);
    } catch (err) {
      logger.error("[inboundEmailToServiceTicket] Processing failed", {
        err: err instanceof Error ? err.message : String(err),
      });
      res.status(500).json({ error: "Failed to process inbound customer email." });
    }
  }
);
