import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";
import { defineSecret } from "firebase-functions/params";
import { onDocumentWritten } from "firebase-functions/v2/firestore";
import { onRequest } from "firebase-functions/v2/https";

export const DATABASE_ID = "ai-studio-android-highwaye-97ded8f8-df1a-467d-986f-d5589fba4ad3";
export const railwireApiSecret = defineSecret("RAILWIRE_API_SECRET");
export const railwireWebhookSecret = defineSecret("RAILWIRE_WEBHOOK_SECRET");

function getDb(): admin.firestore.Firestore {
  return getFirestore(admin.app(), DATABASE_ID);
}

export function verifyHmacSha256(
  rawBody: Buffer,
  providedHeader: string,
  secret: string
): boolean {
  if (!secret || !providedHeader) return false;
  const cleaned = providedHeader.trim().replace(/^sha256=/i, "");
  const expected = crypto.createHmac("sha256", secret).update(rawBody).digest("hex");
  const a = Buffer.from(cleaned, "utf8");
  const b = Buffer.from(expected, "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

async function writeSyncLog(
  db: admin.firestore.Firestore,
  entry: {
    queueId: string;
    internalTicketId: string;
    internalTicketNumber: string;
    railwireTicketId: string;
    direction: "OUTBOUND" | "INBOUND" | "SYSTEM";
    operation: string;
    status: "SUCCESS" | "FAILED" | "RETRY_SCHEDULED" | "DEAD_LETTER" | "DUPLICATE_IGNORED" | "AUTH_EXPIRED" | "CONFLICT";
    httpCode: number;
    message: string;
    actorUid: string;
  }
): Promise<void> {
  await db.collection("railwire_sync_logs").add({
    queueId: entry.queueId.slice(0, 128),
    internalTicketId: entry.internalTicketId.slice(0, 128),
    internalTicketNumber: entry.internalTicketNumber.slice(0, 40),
    railwireTicketId: entry.railwireTicketId.slice(0, 80),
    direction: entry.direction,
    operation: entry.operation.slice(0, 60),
    status: entry.status,
    httpCode: entry.httpCode,
    message: entry.message.slice(0, 400),
    actorUid: entry.actorUid.slice(0, 128),
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });
}

async function queueSyncWhatsAppAlert(
  db: admin.firestore.Firestore,
  ticketData: Record<string, unknown>,
  ticketId: string,
  messageBody: string
): Promise<void> {
  const phone = String(ticketData.customerMobile || "").trim();
  if (phone.length < 4) return;
  const waConfigSnap = await db.collection("whatsapp_config").doc("primary").get();
  if (waConfigSnap.exists && waConfigSnap.data()?.autoSendRailwireUpdates === false) {
    return;
  }
  await db.collection("whatsapp_outbox").add({
    recipientPhone: phone.slice(0, 30),
    recipientName: String(ticketData.customerName || "Subscriber").slice(0, 100),
    recipientRole: "CUSTOMER",
    jobType: "RAILWIRE_UPDATE",
    referenceId: ticketId.slice(0, 128),
    ticketNumber: String(ticketData.ticketNumber || "").slice(0, 40),
    messageBody: messageBody.slice(0, 2000),
    status: "PENDING",
    retryCount: 0,
    maxRetries: 5,
    nextRetryAtMs: 0,
    metaMessageId: "",
    lastError: "",
    createdBy: "RAILWIRE_SYNC",
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
}

export const onRailwireSyncQueueWrite = onDocumentWritten(
  {
    document: "railwire_sync_queue/{queueId}",
    database: DATABASE_ID,
    secrets: [railwireApiSecret],
  },
  async (event) => {
    const afterSnap = event.data?.after;
    if (!afterSnap || !afterSnap.exists) return;

    const queueData = afterSnap.data() || {};
    const status = String(queueData.status || "");
    const nextRetryAtMs = Number(queueData.nextRetryAtMs || 0);
    if (status !== "PENDING" && !(status === "FAILED" && nextRetryAtMs <= Date.now())) {
      return;
    }

    const db = getDb();
    const queueId = event.params.queueId;
    const queueRef = db.collection("railwire_sync_queue").doc(queueId);
    const ticketId = String(queueData.internalTicketId || "");
    const ticketNumber = String(queueData.internalTicketNumber || "");
    const operation = String(queueData.operation || "CREATE_TICKET");
    const idempotencyKey = String(queueData.idempotencyKey || queueId);
    const maxRetries = Math.max(1, Math.min(10, Number(queueData.maxRetries || 5)));
    const retryCount = Number(queueData.retryCount || 0);

    // Idempotency check
    const existingSuccess = await db
      .collection("railwire_sync_queue")
      .where("idempotencyKey", "==", idempotencyKey)
      .where("status", "==", "SUCCEEDED")
      .limit(1)
      .get();

    if (!existingSuccess.empty && existingSuccess.docs[0].id !== queueId) {
      await queueRef.update({
        status: "SUCCEEDED",
        lastError: "Duplicate idempotencyKey skipped safely.",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await writeSyncLog(db, {
        queueId,
        internalTicketId: ticketId,
        internalTicketNumber: ticketNumber,
        railwireTicketId: String(queueData.railwireTicketId || ""),
        direction: "OUTBOUND",
        operation,
        status: "DUPLICATE_IGNORED",
        httpCode: 200,
        message: `Idempotent duplicate ${idempotencyKey} ignored.`,
        actorUid: "CLOUD_FUNCTION",
      });
      return;
    }

    await queueRef.update({
      status: "PROCESSING",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    const ticketRef = db.collection("service_tickets").doc(ticketId);
    const ticketSnap = await ticketRef.get();
    if (!ticketSnap.exists) {
      await queueRef.update({
        status: "DEAD_LETTER",
        lastError: `Ticket ${ticketId} no longer exists.`,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return;
    }
    const ticketData = ticketSnap.data() || {};

    // Mandatory Admin Approval + Customer Digital Signature gate for CLOSE_TICKET
    if (operation === "CLOSE_TICKET") {
      const hasSig = String(ticketData.customerSignatureData || "").trim().length > 0;
      const isApproved =
        queueData.adminApprovedForClose === true &&
        ticketData.adminApprovalStatus === "APPROVED" &&
        ticketData.status === "CLOSED";

      if (!isApproved || !hasSig) {
        const reason = !hasSig
          ? "Blocked CLOSE_TICKET: missing customer digital signature."
          : "Blocked CLOSE_TICKET: requires Admin APPROVED + CLOSED status.";
        await queueRef.update({
          status: "FAILED",
          lastError: reason.slice(0, 300),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await ticketRef.update({
          railwireSyncStatus: "CONFLICT_REVIEW",
          railwireError: reason.slice(0, 300),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await db.collection("railwire_sync_conflicts").add({
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId: String(queueData.railwireTicketId || ticketData.railwireTicketId || ""),
          internalStatus: String(ticketData.status || ""),
          railwireStatus: "CLOSE_BLOCKED",
          conflictType: "MISSING_SIGNATURE_APPROVAL",
          resolutionStatus: "OPEN",
          notes: reason.slice(0, 400),
          resolvedBy: "",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await writeSyncLog(db, {
          queueId,
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId: String(queueData.railwireTicketId || ""),
          direction: "OUTBOUND",
          operation,
          status: "CONFLICT",
          httpCode: 409,
          message: reason,
          actorUid: "CLOUD_FUNCTION",
        });
        return;
      }
    }

    const configSnap = await db.collection("railwire_config").doc("primary").get();
    const cfg = configSnap.data() || {
      enabled: false,
      integrationMode: "SANDBOX_TEST",
      apiBaseUrl: "",
      anpPartnerId: "",
      authType: "SANDBOX_ONLY",
    };
    const mode = String(cfg.integrationMode || "SANDBOX_TEST");
    const nowMs = Date.now();
    const mapRef = db.collection("railwire_ticket_map").doc(ticketId);

    if (mode === "SANDBOX_TEST") {
      const existingRwId = String(queueData.railwireTicketId || ticketData.railwireTicketId || "").trim();
      const assignedRwId = existingRwId || `RW-SBX-${(ticketNumber || ticketId).slice(-6)}`;
      const newSyncStatus = operation === "CLOSE_TICKET" ? "CLOSE_CONFIRMED" : "CREATE_CONFIRMED";
      const rwStatus = operation === "CLOSE_TICKET" ? "CLOSED" : "OPEN";

      await mapRef.set(
        {
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber || String(ticketData.ticketNumber || ticketId),
          railwireTicketId: assignedRwId,
          syncStatus: newSyncStatus,
          lastDirection: "SANDBOX",
          internalStatus: String(ticketData.status || "AVAILABLE"),
          railwireStatus: rwStatus,
          lastSyncedAtMs: nowMs,
          lastError: "",
          updatedBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      await ticketRef.update({
        railwireTicketId: assignedRwId,
        railwireSyncStatus: newSyncStatus,
        railwireLastSyncMs: nowMs,
        railwireError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await queueRef.update({
        status: "SUCCEEDED",
        railwireTicketId: assignedRwId,
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await writeSyncLog(db, {
        queueId,
        internalTicketId: ticketId,
        internalTicketNumber: ticketNumber,
        railwireTicketId: assignedRwId,
        direction: "OUTBOUND",
        operation,
        status: "SUCCESS",
        httpCode: 200,
        message: `Sandbox two-way ${operation} confirmed (${assignedRwId}).`,
        actorUid: "CLOUD_FUNCTION",
      });
      await queueSyncWhatsAppAlert(
        db,
        ticketData,
        ticketId,
        operation === "CLOSE_TICKET"
          ? `HIGHWAY EYE NETWORK: Ticket ${ticketNumber} (${assignedRwId}) is verified & CLOSED.`
          : `HIGHWAY EYE NETWORK: Ticket ${ticketNumber} synced to RailWire (${assignedRwId}).`
      );
      return;
    }

    // Production Official API Mode
    if (cfg.enabled !== true || !cfg.apiBaseUrl) {
      await queueRef.update({
        status: "FAILED",
        lastError: "RailWire connector not enabled or apiBaseUrl missing.",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return;
    }

    const token = railwireApiSecret.value();
    if (!token) {
      await queueRef.update({
        status: "FAILED",
        lastError: "RAILWIRE_API_SECRET missing in Secret Manager.",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await writeSyncLog(db, {
        queueId,
        internalTicketId: ticketId,
        internalTicketNumber: ticketNumber,
        railwireTicketId: String(queueData.railwireTicketId || ""),
        direction: "OUTBOUND",
        operation,
        status: "AUTH_EXPIRED",
        httpCode: 401,
        message: "RAILWIRE_API_SECRET not provisioned.",
        actorUid: "CLOUD_FUNCTION",
      });
      return;
    }

    const apiBase = String(cfg.apiBaseUrl).replace(/\/+$/, "");
    const existingRwId = String(queueData.railwireTicketId || ticketData.railwireTicketId || "").trim();
    const targetUrl =
      operation === "CLOSE_TICKET" && existingRwId
        ? `${apiBase}/tickets/${encodeURIComponent(existingRwId)}/close`
        : `${apiBase}/tickets`;

    try {
      const response = await fetch(targetUrl, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "Authorization": `Bearer ${token}`,
          "Idempotency-Key": idempotencyKey,
        },
        body: JSON.stringify({
          internalTicketId: ticketId,
          ticketNumber,
          anpPartnerId: cfg.anpPartnerId || "",
          customerName: ticketData.customerName || "",
          customerMobile: ticketData.customerMobile || "",
          category: ticketData.category || "",
          description: ticketData.description || "",
          address: ticketData.address || "",
          status: ticketData.status || "AVAILABLE",
          operation,
          adminApproved: ticketData.adminApprovalStatus === "APPROVED",
        }),
      });

      if (response.status === 401 || response.status === 403) {
        await db.collection("railwire_config").doc("primary").set(
          {
            connectorStatus: "AUTH_EXPIRED",
            lastError: `Auth rejected HTTP ${response.status}`,
            updatedAt: admin.firestore.FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        await queueRef.update({
          status: "FAILED",
          lastError: `HTTP ${response.status} authentication expired.`,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await writeSyncLog(db, {
          queueId,
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId: existingRwId,
          direction: "OUTBOUND",
          operation,
          status: "AUTH_EXPIRED",
          httpCode: response.status,
          message: "Official RailWire token rejected/expired.",
          actorUid: "CLOUD_FUNCTION",
        });
        return;
      }

      if (!response.ok) {
        const nextRetry = retryCount + 1;
        const dead = nextRetry >= maxRetries;
        const backoffMs = Math.min(3600_000, 30_000 * Math.pow(2, nextRetry));
        await queueRef.update({
          status: dead ? "DEAD_LETTER" : "FAILED",
          retryCount: nextRetry,
          nextRetryAtMs: dead ? 0 : nowMs + backoffMs,
          lastError: `HTTP ${response.status} from RailWire API.`,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await ticketRef.update({
          railwireSyncStatus: "FAILED",
          railwireError: `HTTP ${response.status} (attempt ${nextRetry}/${maxRetries})`,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await writeSyncLog(db, {
          queueId,
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId: existingRwId,
          direction: "OUTBOUND",
          operation,
          status: dead ? "DEAD_LETTER" : "RETRY_SCHEDULED",
          httpCode: response.status,
          message: dead ? "Moved to dead-letter after max retries." : `Scheduled retry #${nextRetry}.`,
          actorUid: "CLOUD_FUNCTION",
        });
        return;
      }

      const json = (await response.json().catch(() => ({}))) as Record<string, unknown>;
      const confirmedRwId = String(json.railwireTicketId || json.ticketId || existingRwId || `RW-${ticketNumber}`);
      const syncStatus = operation === "CLOSE_TICKET" ? "CLOSE_CONFIRMED" : "CREATE_CONFIRMED";

      await mapRef.set(
        {
          internalTicketId: ticketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId: confirmedRwId,
          syncStatus,
          lastDirection: "OUTBOUND",
          internalStatus: String(ticketData.status || "AVAILABLE"),
          railwireStatus: operation === "CLOSE_TICKET" ? "CLOSED" : "OPEN",
          lastSyncedAtMs: nowMs,
          lastError: "",
          updatedBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      await ticketRef.update({
        railwireTicketId: confirmedRwId,
        railwireSyncStatus: syncStatus,
        railwireLastSyncMs: nowMs,
        railwireError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await queueRef.update({
        status: "SUCCEEDED",
        railwireTicketId: confirmedRwId,
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await writeSyncLog(db, {
        queueId,
        internalTicketId: ticketId,
        internalTicketNumber: ticketNumber,
        railwireTicketId: confirmedRwId,
        direction: "OUTBOUND",
        operation,
        status: "SUCCESS",
        httpCode: response.status,
        message: `${operation} confirmed by official RailWire API.`,
        actorUid: "CLOUD_FUNCTION",
      });
      await queueSyncWhatsAppAlert(
        db,
        ticketData,
        ticketId,
        operation === "CLOSE_TICKET"
          ? `HIGHWAY EYE NETWORK: Ticket ${ticketNumber} (${confirmedRwId}) is verified & CLOSED.`
          : `HIGHWAY EYE NETWORK: Ticket ${ticketNumber} synced to RailWire (${confirmedRwId}).`
      );
    } catch (err) {
      const nextRetry = retryCount + 1;
      const dead = nextRetry >= maxRetries;
      const backoffMs = Math.min(3600_000, 30_000 * Math.pow(2, nextRetry));
      const msg = err instanceof Error ? err.message : "Network error";
      await queueRef.update({
        status: dead ? "DEAD_LETTER" : "FAILED",
        retryCount: nextRetry,
        nextRetryAtMs: dead ? 0 : nowMs + backoffMs,
        lastError: msg.slice(0, 300),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await writeSyncLog(db, {
        queueId,
        internalTicketId: ticketId,
        internalTicketNumber: ticketNumber,
        railwireTicketId: existingRwId,
        direction: "OUTBOUND",
        operation,
        status: dead ? "DEAD_LETTER" : "RETRY_SCHEDULED",
        httpCode: 0,
        message: msg.slice(0, 400),
        actorUid: "CLOUD_FUNCTION",
      });
    }
  }
);

export const railwireWebhookReceiver = onRequest(
  {
    secrets: [railwireWebhookSecret],
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed." });
      return;
    }

    const db = getDb();
    const cfgSnap = await db.collection("railwire_config").doc("primary").get();
    const integrationMode = String(cfgSnap.data()?.integrationMode || "SANDBOX_TEST");
    const secret = railwireWebhookSecret.value();
    const rawBody = req.rawBody ? req.rawBody : Buffer.from(JSON.stringify(req.body || {}));
    const sigHeader = String(req.headers["x-railwire-signature"] || "");
    const signatureOk = secret
      ? verifyHmacSha256(rawBody, sigHeader, secret)
      : integrationMode === "SANDBOX_TEST";

    if (secret && !signatureOk) {
      res.status(403).json({ error: "Invalid RailWire webhook HMAC-SHA256 signature." });
      return;
    }

    const body = (req.body || {}) as Record<string, unknown>;
    const eventId = String(body.eventId || `rw_${Date.now()}`).replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
    const eventType = String(body.eventType || "TICKET_UPDATED");
    const railwireTicketId = String(body.railwireTicketId || "").slice(0, 80);

    const evtRef = db.collection("railwire_webhook_events").doc(eventId);
    const existingEvt = await evtRef.get();
    if (existingEvt.exists) {
      res.status(200).json({ ok: true, duplicateIgnored: true });
      return;
    }

    const nowMs = Date.now();
    let internalTicketId = String(body.internalTicketId || "");
    let processingStatus: "PROCESSED" | "CONFLICT" | "REJECTED" | "FAILED" = "PROCESSED";
    let errorMessage = "";

    if (!internalTicketId && railwireTicketId) {
      const mapQuery = await db
        .collection("railwire_ticket_map")
        .where("railwireTicketId", "==", railwireTicketId)
        .limit(1)
        .get();
      if (!mapQuery.empty) {
        internalTicketId = mapQuery.docs[0].id;
      }
    }

    if (eventType === "PING") {
      await db.collection("railwire_config").doc("primary").set(
        {
          lastHealthCheckMs: nowMs,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    } else if (eventType === "TICKET_CREATED" || eventType === "SANDBOX_INBOUND") {
      if (!internalTicketId) {
        const year = new Date().getFullYear();
        const ticketNumber = `HEN-${year}-RW${String(nowMs).slice(-4)}`;
        const ticketRef = db.collection("service_tickets").document();
        internalTicketId = ticketRef.id;
        await ticketRef.set({
          ticketNumber,
          customerUid: "RAILWIRE_PORTAL",
          customerId: String(body.subscriberId || railwireTicketId || "RW-SUB"),
          customerName: String(body.customerName || "RailWire Subscriber"),
          customerMobile: String(body.customerMobile || ""),
          address: String(body.address || "RailWire Service Location"),
          category: String(body.category || "Internet not working"),
          description: String(body.description || "Inbound complaint synced from RailWire portal."),
          photoUri1: "",
          photoUri2: "",
          beforePhotoUri1: "",
          beforePhotoUri2: "",
          latitude: 0,
          longitude: 0,
          preferredAppointmentTime: "ASAP",
          assignedStaffUid: "",
          assignedStaffName: "",
          priority: String(body.priority || "HIGH"),
          status: "AVAILABLE",
          aiCallConsent: false,
          aiOptOut: true,
          aiConfirmationStatus: "OPTED_OUT",
          arrivalNotified: false,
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
          railwireTicketId,
          railwireSyncStatus: "CREATE_CONFIRMED",
          railwireLastSyncMs: nowMs,
          railwireError: "",
          sourceChannel: "RAILWIRE",
          whatsappSenderPhone: "",
          whatsappMessageId: "",
          createdBy: "RAILWIRE_WEBHOOK",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });

        await db.collection("railwire_ticket_map").doc(internalTicketId).set({
          internalTicketId,
          internalTicketNumber: ticketNumber,
          railwireTicketId,
          syncStatus: "CREATE_CONFIRMED",
          lastDirection: "INBOUND",
          internalStatus: "AVAILABLE",
          railwireStatus: "OPEN",
          lastSyncedAtMs: nowMs,
          lastError: "",
          updatedBy: "RAILWIRE_WEBHOOK",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    } else if (eventType === "TICKET_CLOSED" && internalTicketId) {
      const tSnap = await db.collection("service_tickets").doc(internalTicketId).get();
      const tData = tSnap.data() || {};
      const hasSig = String(tData.customerSignatureData || "").trim().length > 0;
      const isApproved = tData.adminApprovalStatus === "APPROVED";

      if (!isApproved || !hasSig) {
        processingStatus = "CONFLICT";
        errorMessage = "Inbound close blocked: customer digital signature and Admin approval required.";
        await db.collection("railwire_sync_conflicts").add({
          internalTicketId,
          internalTicketNumber: String(tData.ticketNumber || ""),
          railwireTicketId,
          internalStatus: String(tData.status || "AVAILABLE"),
          railwireStatus: "CLOSED",
          conflictType: "PREMATURE_INBOUND_CLOSE",
          resolutionStatus: "OPEN",
          notes: errorMessage,
          resolvedBy: "",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await db.collection("service_tickets").doc(internalTicketId).update({
          railwireSyncStatus: "CONFLICT_REVIEW",
          railwireError: errorMessage.slice(0, 300),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      } else {
        await db.collection("service_tickets").doc(internalTicketId).update({
          railwireSyncStatus: "CLOSE_CONFIRMED",
          railwireLastSyncMs: nowMs,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }

    await evtRef.set({
      eventId,
      eventType: eventType.slice(0, 40),
      railwireTicketId,
      internalTicketId,
      signatureVerified: signatureOk,
      processingStatus,
      payloadSummary: JSON.stringify(body).slice(0, 600),
      errorMessage: errorMessage.slice(0, 300),
      receivedAtMs: nowMs,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    await writeSyncLog(db, {
      queueId: "",
      internalTicketId,
      internalTicketNumber: "",
      railwireTicketId,
      direction: "INBOUND",
      operation: eventType,
      status: processingStatus === "CONFLICT" ? "CONFLICT" : "SUCCESS",
      httpCode: processingStatus === "CONFLICT" ? 409 : 200,
      message: errorMessage || `Processed inbound ${eventType}.`,
      actorUid: "RAILWIRE_WEBHOOK",
    });

    res.status(200).json({ ok: true, internalTicketId, processingStatus });
  }
);
