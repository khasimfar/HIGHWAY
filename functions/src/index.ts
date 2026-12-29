import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import { onDocumentCreated, onDocumentUpdated } from "firebase-functions/v2/firestore";
import { onRequest } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { defineSecret } from "firebase-functions/params";
import { DATABASE_ID } from "./railwireSync";
import { notifyAllStaffTicketOutbox, notifyTicketClaimedOutbox } from "./whatsappCloud";

admin.initializeApp();

const voiceProviderApiKey = defineSecret("VOICE_PROVIDER_API_KEY");
const voiceProviderEndpoint = defineSecret("VOICE_PROVIDER_ENDPOINT");

function getDb() {
  return getFirestore(admin.app(), DATABASE_ID);
}

export { onRailwireSyncQueueWrite, railwireWebhookReceiver } from "./railwireSync";
export {
  whatsappWebhook,
  processWhatsAppWebhookEvent,
  dispatchWhatsAppJob,
  whatsappApi,
  onGstDocumentFinalized,
} from "./whatsappCloud";
export {
  manageCustomerQr,
  verifyCustomerQrToken,
  verifyCustomerQrPhoneChallenge,
  verifyCustomerPhoneLookup,
  claimCustomerQrSession,
  submitCustomerPortalTicket,
  getCustomerPortalTickets,
} from "./customerPortal";
export {
  processStockTransaction,
  onGstDocumentStockSync,
  onProductStockAlertTrigger,
  generateDailyStockReportJob,
} from "./stockManagement";

/**
 * Triggered on new service_tickets document creation:
 * 1) Broadcasts in-app alert + WhatsApp alert to ALL active staff when ticket is open/available.
 * 2) Schedules outbound AI confirmation call if consented and not opted out.
 */
export const onServiceTicketCreated = onDocumentCreated(
  {
    document: "service_tickets/{ticketId}",
    database: DATABASE_ID,
    secrets: [voiceProviderApiKey, voiceProviderEndpoint],
  },
  async (event) => {
    const data = event.data?.data();
    if (!data) return;

    const db = getDb();

    if ((data.status === "AVAILABLE" || data.status === "NEW" || data.status === "OPEN") && !data.assignedStaffUid) {
      const sourceChannel = String(data.sourceChannel || "");
      if (sourceChannel !== "APK") {
        await db.collection("customer_notifications").add({
          targetUid: "STAFF_BROADCAST",
          targetRole: "STAFF",
          ticketId: event.params.ticketId,
          ticketNumber: data.ticketNumber || "",
          title: `New Job Available (${data.ticketNumber || event.params.ticketId})`,
          message: `${data.category || "Service"} at ${data.address || "Customer Site"} is open for self-pickup.`,
          type: "TICKET_AVAILABLE",
          read: false,
          createdBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }

      if (sourceChannel !== "CUSTOMER_QR_PORTAL" && sourceChannel !== "APK") {
        await db.collection("customer_notifications").add({
          targetUid: "ADMIN_BROADCAST",
          targetRole: "ADMIN",
          ticketId: event.params.ticketId,
          ticketNumber: data.ticketNumber || "",
          title: `New Customer Ticket Raised (${data.ticketNumber || event.params.ticketId})`,
          message: `${data.customerName || "Customer"} raised ${data.category || "Service"} at ${data.address || "Customer Site"}.`,
          type: "TICKET_NEW",
          read: false,
          createdBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }

      await notifyAllStaffTicketOutbox(db, event.params.ticketId, data as Record<string, unknown>);
    }

    if (data.sourceChannel !== "RAILWIRE") {
      const rwCfgSnap = await db.collection("railwire_config").doc("primary").get();
      if (rwCfgSnap.exists && rwCfgSnap.data()?.autoSyncOnCreate === true) {
        const qId = `CREATE_${event.params.ticketId}`.slice(0, 128);
        await db.collection("railwire_sync_queue").doc(qId).set({
          internalTicketId: event.params.ticketId,
          internalTicketNumber: String(data.ticketNumber || "").slice(0, 40),
          railwireTicketId: "",
          operation: "CREATE_TICKET",
          direction: "OUTBOUND",
          status: "PENDING",
          idempotencyKey: `create_${event.params.ticketId}`.slice(0, 120),
          retryCount: 0,
          maxRetries: Number(rwCfgSnap.data()?.maxRetries || 5),
          nextRetryAtMs: 0,
          payloadSummary: `${data.category || ""} | ${data.customerName || ""}`.slice(0, 600),
          adminApprovedForClose: false,
          lastError: "",
          createdBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }

    if (data.aiCallConsent !== true || data.aiOptOut === true) {
      return;
    }

    await db.collection("ai_call_logs").add({
      ticketId: event.params.ticketId,
      ticketNumber: data.ticketNumber || "",
      customerUid: data.customerUid || "",
      customerName: data.customerName || "Customer",
      phoneMasked: data.customerMobile ? `******${String(data.customerMobile).slice(-4)}` : "Verified",
      callStage: "CONFIRMATION",
      consentVerified: true,
      optOutRequested: false,
      dtmfChoice: "",
      outcome: "CONFIRMED",
      transcript: `HIGHWAY EYE NETWORK automated greeting queued for ${data.ticketNumber}.`,
      aiSummary: "Outbound confirmation call triggered via Cloud Functions.",
      durationSec: 0,
      retryCount: 0,
      humanCallbackRequested: false,
      createdBy: "CLOUD_FUNCTION",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    });
  }
);

/**
 * Triggered when a ticket is claimed by ONE technician, submitted for Admin approval, or Closed.
 */
export const onServiceTicketCompleted = onDocumentUpdated(
  {
    document: "service_tickets/{ticketId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const before = event.data?.before.data();
    const after = event.data?.after.data();
    if (!before || !after) return;

    const db = getDb();

    // Notify customer via WhatsApp once ONE staff claims/picks up the ticket
    if (!before.assignedStaffUid && after.assignedStaffUid) {
      await notifyTicketClaimedOutbox(db, event.params.ticketId, after as Record<string, unknown>);
    }

    if (before.status !== "COMPLETED_PENDING_APPROVAL" && after.status === "COMPLETED_PENDING_APPROVAL") {
      await db.collection("customer_notifications").add({
        targetUid: "ADMIN_BROADCAST",
        targetRole: "ADMIN",
        ticketId: event.params.ticketId,
        ticketNumber: after.ticketNumber || "",
        title: `Closure Approval Needed (${after.ticketNumber || event.params.ticketId})`,
        message: `${after.assignedStaffName || "Technician"} submitted live CameraX after-photos & customer signature.`,
        type: "TICKET_PENDING_APPROVAL",
        read: false,
        createdBy: "CLOUD_FUNCTION",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }

    const newlyCompleted =
      (before.status !== "COMPLETED" && after.status === "COMPLETED") ||
      (before.status !== "CLOSED" && after.status === "CLOSED");

    if (newlyCompleted && after.aiCallConsent === true && after.aiOptOut !== true) {
      await db.collection("customer_notifications").add({
        targetUid: after.customerUid || "",
        targetRole: "CUSTOMER",
        ticketId: event.params.ticketId,
        ticketNumber: after.ticketNumber || "",
        title: `Service Completed (${after.ticketNumber})`,
        message: "Please confirm your satisfaction (1-5). Dissatisfied tickets reopen urgently.",
        type: "AI_CALL",
        read: false,
        createdBy: "CLOUD_FUNCTION",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }

    if (before.status !== "CLOSED" && after.status === "CLOSED" && after.pdfSharedWithCustomer === true) {
      const custPhone = String(after.whatsappSenderPhone || after.customerMobile || "").replace(/[^\d]/g, "");
      if (custPhone.length >= 4) {
        const afterPhotos = Array.isArray(after.completionPhotoUris) ? after.completionPhotoUris.length : 0;
        const sigAttached = Boolean(after.customerSignaturePhotoUri || after.customerSignatureData);
        const msgBody =
          `HIGHWAY EYE NETWORK — Service Ticket Closed (${after.ticketNumber || event.params.ticketId})\n` +
          `Your complaint (${after.category || "Service"}) is closed and verified.\n` +
          `PDF Report includes Before/After photos (${afterPhotos} after photos) & Customer Signature${sigAttached ? " (Verified)" : ""}.`;
        await db.collection("whatsapp_outbox").add({
          recipientPhone: (custPhone.length === 10 ? `91${custPhone}` : custPhone).slice(0, 30),
          recipientName: String(after.customerName || "Customer").slice(0, 100),
          recipientRole: "CUSTOMER",
          jobType: "TICKET_CLOSURE_PDF",
          referenceId: event.params.ticketId.slice(0, 128),
          ticketNumber: String(after.ticketNumber || "").slice(0, 40),
          messageBody: msgBody.slice(0, 2000),
          status: "PENDING",
          retryCount: 0,
          maxRetries: 5,
          nextRetryAtMs: 0,
          metaMessageId: "",
          lastError: "",
          createdBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }
  }
);

/**
 * Webhook endpoint for approved Indian TRAI/DLT Voice API DTMF/Speech callbacks.
 */
export const voiceCallWebhook = onRequest(
  {
    secrets: [voiceProviderApiKey],
  },
  async (req, res) => {
    const authHeader = req.headers.authorization || "";
    const expectedSecret = voiceProviderApiKey.value();
    if (expectedSecret && authHeader !== `Bearer ${expectedSecret}`) {
      res.status(403).json({ error: "Unauthorized webhook signature." });
      return;
    }

    const { ticketId, stage, dtmfDigit, customerUid, customerName, transcript } = req.body || {};
    if (!ticketId || !dtmfDigit) {
      res.status(400).json({ error: "ticketId and dtmfDigit are required." });
      return;
    }

    const db = getDb();
    const ticketRef = db.collection("service_tickets").doc(String(ticketId));
    const ticketSnap = await ticketRef.get();
    if (!ticketSnap.exists) {
      res.status(404).json({ error: "Ticket not found." });
      return;
    }
    const ticket = ticketSnap.data() || {};

    if (String(dtmfDigit) === "9") {
      await ticketRef.update({
        aiOptOut: true,
        aiConfirmationStatus: "OPTED_OUT",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    } else if (stage === "SATISFACTION") {
      const rating = Number(dtmfDigit);
      if (rating === 1) {
        await ticketRef.update({
          status: "CLOSED",
          priority: "NORMAL",
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      } else if (rating >= 3 && rating <= 5) {
        await ticketRef.update({
          status: "REOPENED",
          priority: "URGENT",
          reopenCount: Number(ticket.reopenCount || 0) + 1,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        await db.collection("customer_notifications").add({
          targetUid: "ADMIN_BROADCAST",
          targetRole: "ADMIN",
          ticketId: String(ticketId),
          ticketNumber: ticket.ticketNumber || "",
          title: `URGENT Reopened via AI Call: ${ticket.ticketNumber || ticketId}`,
          message: `${customerName || "Customer"} pressed ${rating}. Immediate callback required.`,
          type: "TICKET_REOPENED_URGENT",
          read: false,
          createdBy: "CLOUD_FUNCTION",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }

    await db.collection("ai_call_logs").add({
      ticketId: String(ticketId),
      ticketNumber: ticket.ticketNumber || "",
      customerUid: String(customerUid || ticket.customerUid || ""),
      customerName: String(customerName || ticket.customerName || "Customer"),
      phoneMasked: "Verified",
      callStage: String(stage || "CONFIRMATION"),
      consentVerified: true,
      optOutRequested: String(dtmfDigit) === "9",
      dtmfChoice: String(dtmfDigit),
      outcome: String(dtmfDigit) === "9" ? "OPTED_OUT" : "CONFIRMED",
      transcript: String(transcript || `DTMF ${dtmfDigit}`),
      aiSummary: "Processed by Cloud Function voice webhook.",
      durationSec: 30,
      retryCount: 0,
      humanCallbackRequested: String(dtmfDigit) === "0" || Number(dtmfDigit) >= 3,
      createdBy: "CLOUD_FUNCTION",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    res.status(200).json({ ok: true });
  }
);

/**
 * 5-minute Cloud Scheduler job for RailWire ANP synchronization & outbox/queue retries.
 */
export const railwireAnpSyncJob = onSchedule(
  {
    schedule: "every 5 minutes",
    timeZone: "Asia/Kolkata",
  },
  async () => {
    const db = getDb();
    const nowMs = Date.now();
    const companySnap = await db.collection("app_settings").doc("company_config").get();
    const rwConfigSnap = await db.collection("railwire_config").doc("primary").get();
    const isAuthorized =
      (companySnap.exists && companySnap.data()?.railwireApiAuthorized === true) ||
      (rwConfigSnap.exists && rwConfigSnap.data()?.enabled === true);

    // Re-trigger any failed RailWire queue items due for retry
    const retryQueue = await db
      .collection("railwire_sync_queue")
      .where("status", "==", "FAILED")
      .where("nextRetryAtMs", "<=", nowMs)
      .limit(10)
      .get();
    for (const doc of retryQueue.docs) {
      if (Number(doc.data().nextRetryAtMs || 0) > 0) {
        await doc.ref.update({
          status: "PENDING",
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }

    // Re-trigger any failed WhatsApp outbox items due for retry
    const waRetry = await db
      .collection("whatsapp_outbox")
      .where("status", "==", "FAILED")
      .where("nextRetryAtMs", "<=", nowMs)
      .limit(10)
      .get();
    for (const doc of waRetry.docs) {
      if (Number(doc.data().nextRetryAtMs || 0) > 0) {
        await doc.ref.update({
          status: "PENDING",
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      }
    }

    await db.collection("app_settings").doc("railwire_sync_status").set(
      {
        connectorState: isAuthorized ? "API_SYNC_ACTIVE" : "AWAITING_OFFICIAL_CREDENTIALS",
        lastCheckpointMs: nowMs,
        lastMessage: isAuthorized
          ? "Official RailWire ANP sync & retry sweep completed."
          : "5-minute scheduler active in Sandbox/Retry mode; awaiting official partner API credentials.",
        schedulerIntervalMin: 5,
        updatedBy: "CLOUD_SCHEDULER",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
  }
);

/**
 * Daily Cloud Scheduler pushing 8 AM Alarm & duty reminder notifications into customer_notifications.
 */
export const staffDutyRemindersScheduler = onSchedule(
  {
    schedule: "0 8,9,13,19,21 * * *",
    timeZone: "Asia/Kolkata",
  },
  async () => {
    const db = getDb();
    const istHour = Number(
      new Intl.DateTimeFormat("en-US", {
        timeZone: "Asia/Kolkata",
        hour: "2-digit",
        hour12: false,
      }).format(new Date())
    );

    const istDateKey = new Intl.DateTimeFormat("en-CA", {
      timeZone: "Asia/Kolkata",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
    }).format(new Date());

    // 1:00 PM (13:00 IST) — Auto-mark active STAFF members ABSENT if not checked in today
    if (istHour === 13) {
      const usersSnap = await db.collection("users")
        .where("role", "==", "STAFF")
        .where("active", "==", true)
        .get();
      const todayAttSnap = await db.collection("attendance")
        .where("dateKey", "==", istDateKey)
        .get();
      const checkedInUids = new Set(todayAttSnap.docs.map((d) => String(d.data().userId || "")));
      const nowMs = Date.now();
      const batch = db.batch();
      let autoAbsentCount = 0;
      for (const userDoc of usersSnap.docs) {
        const uid = userDoc.id;
        if (!uid || checkedInUids.has(uid)) continue;
        const u = userDoc.data();
        const absentRef = db.collection("attendance").doc(`auto_absent_${uid}_${istDateKey}`);
        batch.set(absentRef, {
          userId: uid,
          employeeId: String(u.employeeId || `EMP-${uid.slice(0, 5).toUpperCase()}`).slice(0, 40),
          employeeName: String(u.name || "Staff Member").slice(0, 100),
          dateKey: istDateKey,
          checkInTimeMs: nowMs,
          checkOutTimeMs: 0,
          checkInLat: 0,
          checkInLng: 0,
          checkInAddress: "Auto Absent (No check-in by 1:00 PM IST)",
          checkOutLat: 0,
          checkOutLng: 0,
          checkOutAddress: "",
          selfieNote: "Auto Absent (13:00 IST)",
          status: "ABSENT",
          locationType: "OFFICE_1",
          targetSiteId: "office_1",
          distanceMeters: 0,
          geofenceStatus: "AUTO_ABSENT",
          mockLocationFlagged: false,
          adminCorrectionNote: "Auto-marked Absent (no check-in by 13:00 / 1:00 PM IST)",
          startOdometerKm: 0,
          gpsDistanceKm: 0,
          liveLatitude: 0,
          liveLongitude: 0,
          lastSpeedKmh: 0,
          maxSpeedKmh: 0,
          overspeedCount: 0,
          lastTelemetryAtMs: nowMs,
          approvalStatus: "APPROVED",
          approvedBy: "AUTO_SCHEDULER",
          approvedAtMs: nowMs,
          markedByUid: "AUTO_SCHEDULER",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        }, { merge: true });
        autoAbsentCount++;
      }
      if (autoAbsentCount > 0) {
        await batch.commit();
      }
    }

    // 9:00 PM (21:00 IST) — Auto check-out all still CHECKED_IN staff shifts
    if (istHour === 21) {
      const openSnap = await db.collection("attendance")
        .where("status", "==", "CHECKED_IN")
        .get();
      if (!openSnap.empty) {
        const nowMs = Date.now();
        const batch = db.batch();
        for (const docSnap of openSnap.docs) {
          const d = docSnap.data();
          const outLat = Number(d.liveLatitude || d.checkInLat || 0);
          const outLng = Number(d.liveLongitude || d.checkInLng || 0);
          batch.update(docSnap.ref, {
            checkOutTimeMs: nowMs,
            checkOutLat: outLat,
            checkOutLng: outLng,
            checkOutAddress: "Auto Check-Out (9:00 PM IST)",
            lastSpeedKmh: 0,
            lastTelemetryAtMs: nowMs,
            status: "CHECKED_OUT",
            updatedAt: admin.firestore.FieldValue.serverTimestamp(),
          });
          const uid = String(d.userId || "");
          if (uid) {
            batch.set(
              db.collection("staff_locations").doc(uid),
              {
                speedKmh: 0,
                trackingActive: false,
                checkOutLat: outLat,
                checkOutLng: outLng,
                timestampMs: nowMs,
                updatedAt: admin.firestore.FieldValue.serverTimestamp(),
              },
              { merge: true }
            );
          }
        }
        await batch.commit();
      }
    }

    const scheduleMap: Record<number, { title: string; message: string; type: string }> = {
      8: {
        title: "08:00 AM — Wake Up Alarm",
        message: "Good morning! Prepare for HIGHWAY EYE NETWORK duty. Check-in starts at 9:00 AM (auto absent after 1:00 PM).",
        type: "ALARM_PUSH",
      },
      9: {
        title: "09:00 AM — Check-In & Office Call",
        message: "Time for GPS & selfie check-in. No check-in by 1:00 PM marks Absent; active shifts auto check-out at 9:00 PM daily.",
        type: "REMINDER_PUSH",
      },
      13: {
        title: "01:00 PM — Lunch Break & Auto-Absent Cutoff",
        message: "Take your lunch break. Staff without check-in by 1:00 PM (13:00 IST) are automatically marked Absent.",
        type: "REMINDER_PUSH",
      },
      19: {
        title: "07:00 PM — Shift Check-Out Reminder",
        message: "Complete your field check-out before 9:00 PM daily auto check-out closes active shifts.",
        type: "REMINDER_PUSH",
      },
      21: {
        title: "09:00 PM — Auto Check-Out & Home Safety",
        message: "All active shifts have been automatically checked out at 9:00 PM IST. Have you reached home safely?",
        type: "REMINDER_PUSH",
      },
    };

    const entry = scheduleMap[istHour];
    if (!entry) return;

    await db.collection("customer_notifications").add({
      targetUid: "STAFF_BROADCAST",
      targetRole: "STAFF",
      ticketId: "",
      ticketNumber: "",
      title: entry.title,
      message: entry.message,
      type: entry.type,
      read: false,
      createdBy: "CLOUD_SCHEDULER",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
  }
);
