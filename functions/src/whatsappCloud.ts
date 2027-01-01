import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";
import { defineSecret } from "firebase-functions/params";
import { onDocumentCreated, onDocumentWritten } from "firebase-functions/v2/firestore";
import { onRequest } from "firebase-functions/v2/https";
import { DATABASE_ID, verifyHmacSha256 } from "./railwireSync";

export const metaAccessToken = defineSecret("META_ACCESS_TOKEN");
export const metaAppSecret = defineSecret("META_APP_SECRET");
export const metaWebhookVerifyToken = defineSecret("META_WEBHOOK_VERIFY_TOKEN");

function getDb(): admin.firestore.Firestore {
  return getFirestore(admin.app(), DATABASE_ID);
}

function getGraphVersion(cfgData?: Record<string, unknown>): string {
  return String(cfgData?.graphVersion || process.env.META_GRAPH_VERSION || "v22.0").trim();
}

function normalizePhone(raw: string): string {
  const digits = raw.replace(/[^\d]/g, "");
  if (digits.length === 10) return `91${digits}`;
  return digits || raw.trim();
}

function getIstTimeGreeting(date: Date = new Date()): string {
  const hourStr = new Intl.DateTimeFormat("en-US", {
    timeZone: "Asia/Kolkata",
    hour: "2-digit",
    hour12: false,
  }).format(date);
  const hour = Number(hourStr);
  if (hour >= 5 && hour <= 11) return "Good Morning";
  if (hour >= 12 && hour <= 16) return "Good Afternoon";
  return "Good Evening";
}

function mapComplaintReason(text: string): string | null {
  const lower = text.trim().toLowerCase();
  if (lower === "1" || lower.includes("internet") || lower.includes("wifi") || lower.includes("broadband") || lower.includes("fiber") || lower.includes("los")) {
    return "Internet not working";
  }
  if (lower === "2" || lower.includes("cctv") || lower.includes("camera") || lower.includes("dvr") || lower.includes("nvr")) {
    return "CCTV camera problem";
  }
  if (lower === "3" || lower.includes("network") || lower.includes("lan") || lower.includes("switch") || lower.includes("wiring")) {
    return "Networking problem";
  }
  return null;
}

async function isAdminCaller(
  db: admin.firestore.Firestore,
  decoded: admin.auth.DecodedIdToken
): Promise<boolean> {
  const email = (decoded.email || "").toLowerCase();
  if (email === "admin@anamnetworks.com" && decoded.email_verified === true) {
    return true;
  }
  const adminDoc = await db.collection("admins").doc(decoded.uid).get();
  if (adminDoc.exists) return true;
  const userDoc = await db.collection("users").doc(decoded.uid).get();
  return userDoc.exists && userDoc.data()?.role === "ADMIN" && userDoc.data()?.active === true;
}

export const ADMIN_WHATSAPP_BUSINESS_PHONE = "917897898257";

export async function notifyAllStaffTicketOutbox(
  db: admin.firestore.Firestore,
  ticketId: string,
  ticketData: Record<string, unknown>
): Promise<void> {
  const cfgSnap = await db.collection("whatsapp_config").doc("primary").get();
  const autoNotifyStaff = !cfgSnap.exists || cfgSnap.data()?.autoNotifyAllStaffOnTicket !== false;

  const ticketNumber = String(ticketData.ticketNumber || ticketId);
  const category = String(ticketData.category || "Service Complaint");
  const customerName = String(ticketData.customerName || "Customer");
  const customerMobile = String(ticketData.customerMobile || "");
  const address = String(ticketData.address || "Customer Site");
  const source = String(ticketData.sourceChannel || "APK");
  const priority = String(ticketData.priority || "MEDIUM").toUpperCase();
  const reachTime = String(ticketData.preferredAppointmentTime || "To be assigned");
  const lat = Number(ticketData.latitude || 0);
  const lng = Number(ticketData.longitude || 0);
  const gpsLine = lat !== 0 || lng !== 0
    ? `\nMap: https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}`
    : "";

  const adminBody =
    `HIGHWAY EYE NETWORK — NEW TICKET [${source}]\n` +
    `Ticket: ${ticketNumber} | Priority: ${priority}\n` +
    `Category: ${category}\n` +
    `Customer: ${customerName}${customerMobile ? ` (${customerMobile})` : ""}\n` +
    `Address: ${address}\n` +
    `Tech Reaching: ${reachTime}${gpsLine}`;

  const batch = db.batch();
  let count = 0;

  // Always queue WhatsApp Business alert to Admin (7897898257)
  const adminPhone = normalizePhone(
    String(cfgSnap.exists ? cfgSnap.data()?.adminBusinessPhone || ADMIN_WHATSAPP_BUSINESS_PHONE : ADMIN_WHATSAPP_BUSINESS_PHONE)
  ) || ADMIN_WHATSAPP_BUSINESS_PHONE;
  const adminJobId = `admin_alert_${ticketId}_${adminPhone}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
  batch.set(db.collection("whatsapp_outbox").doc(adminJobId), {
    recipientPhone: adminPhone.slice(0, 30),
    recipientName: "Highway Eye Admin",
    recipientRole: "ADMIN",
    jobType: "ADMIN_TICKET_ALERT",
    referenceId: ticketId.slice(0, 128),
    ticketNumber: ticketNumber.slice(0, 40),
    messageBody: adminBody.slice(0, 2000),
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
  count++;

  if (autoNotifyStaff) {
    const staffMap = new Map<string, { name: string; uid: string }>();
    const usersSnap = await db
      .collection("users")
      .where("role", "==", "STAFF")
      .where("active", "==", true)
      .get();
    for (const doc of usersSnap.docs) {
      const d = doc.data();
      const phone = normalizePhone(String(d.phone || ""));
      if (phone.length >= 4) {
        staffMap.set(phone, { name: String(d.name || "Technician"), uid: doc.id });
      }
    }

    const registrySnap = await db
      .collection("staff_registry")
      .where("active", "==", true)
      .get();
    for (const doc of registrySnap.docs) {
      const d = doc.data();
      const phone = normalizePhone(String(d.phone || ""));
      if (phone.length >= 4 && !staffMap.has(phone)) {
        staffMap.set(phone, { name: String(d.name || "Technician"), uid: doc.id });
      }
    }

    const body =
      `HIGHWAY EYE NETWORK [${source} Complaint]\n` +
      `Ticket: ${ticketNumber} | Issue: ${category} (${priority})\n` +
      `Customer: ${customerName} (${address})\n` +
      `Tech Reaching: ${reachTime}${gpsLine}\n` +
      `Open Highway Eye APK now to Pick Up this job. First technician to claim gets assigned.`;

    for (const [phone, info] of staffMap.entries()) {
      const jobId = `staff_alert_${ticketId}_${phone}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
      const ref = db.collection("whatsapp_outbox").doc(jobId);
      batch.set(ref, {
        recipientPhone: phone.slice(0, 30),
        recipientName: info.name.slice(0, 100),
        recipientRole: "STAFF",
        jobType: "STAFF_TICKET_ALERT",
        referenceId: ticketId.slice(0, 128),
        ticketNumber: ticketNumber.slice(0, 40),
        messageBody: body.slice(0, 2000),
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
      count++;
    }
  }

  if (count > 0) {
    await batch.commit();
  }
}

export async function notifyTicketClaimedOutbox(
  db: admin.firestore.Firestore,
  ticketId: string,
  ticketData: Record<string, unknown>
): Promise<void> {
  const customerPhone = normalizePhone(
    String(ticketData.whatsappSenderPhone || ticketData.customerMobile || "")
  );
  if (customerPhone.length < 4) return;
  const ticketNumber = String(ticketData.ticketNumber || ticketId);
  const staffName = String(ticketData.assignedStaffName || "Field Technician");

  await db.collection("whatsapp_outbox").add({
    recipientPhone: customerPhone.slice(0, 30),
    recipientName: String(ticketData.customerName || "Customer").slice(0, 100),
    recipientRole: "CUSTOMER",
    jobType: "TICKET_CLAIM_UPDATE",
    referenceId: ticketId.slice(0, 128),
    ticketNumber: ticketNumber.slice(0, 40),
    messageBody: `HIGHWAY EYE NETWORK: ${staffName} has received and accepted your service ticket ${ticketNumber}. Our engineer will arrive shortly.`,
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

async function createWhatsAppServiceTicket(
  db: admin.firestore.Firestore,
  senderPhone: string,
  senderName: string,
  messageBody: string,
  metaMessageId: string,
  category = "Internet not working",
  photoUris: string[] = []
): Promise<{ ticketId: string; ticketNumber: string }> {
  const nowMs = Date.now();
  const year = new Date().getFullYear();
  const ticketNumber = `HEN-${year}-WA${String(nowMs).slice(-4)}`;
  const ref = db.collection("service_tickets").doc();
  const photo1 = String(photoUris[0] || "").slice(0, 500);
  const photo2 = String(photoUris[1] || "").slice(0, 500);

  await ref.set({
    ticketNumber,
    customerUid: `WA_${senderPhone}`.slice(0, 128),
    customerId: `WA-${senderPhone.slice(-4)}`,
    customerName: (senderName || "WhatsApp Customer").slice(0, 100),
    customerMobile: senderPhone.slice(0, 24),
    address: "Reported via WhatsApp — Confirm GPS on arrival",
    category,
    description: (messageBody || "Complaint raised via WhatsApp Cloud API").slice(0, 1200),
    photoUri1: photo1,
    photoUri2: photo2,
    beforePhotoUri1: photo1,
    beforePhotoUri2: photo2,
    latitude: 0,
    longitude: 0,
    preferredAppointmentTime: "Today (WhatsApp Priority)",
    assignedStaffUid: "",
    assignedStaffName: "",
    priority: "HIGH",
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
    customerSignaturePhotoUri: "",
    completedAtMs: 0,
    reopenCount: 0,
    adminApprovalStatus: "PENDING",
    adminApprovedBy: "",
    pdfSharedWithCustomer: false,
    railwireTicketId: "",
    railwireSyncStatus: "NOT_CONNECTED",
    railwireLastSyncMs: 0,
    railwireError: "",
    sourceChannel: "WHATSAPP",
    whatsappSenderPhone: senderPhone.slice(0, 30),
    whatsappMessageId: metaMessageId.slice(0, 160),
    createdBy: "WHATSAPP_WEBHOOK",
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });

  await db.collection("whatsapp_conversations").doc(senderPhone).set(
    {
      phone: senderPhone.slice(0, 30),
      displayName: (senderName || senderPhone).slice(0, 100),
      lastMessage: messageBody.slice(0, 1000),
      lastTicketNumber: ticketNumber,
      unreadCount: admin.firestore.FieldValue.increment(1),
      coexistenceEchoSynced: false,
      lastMessageAtMs: nowMs,
      botStage: "COMPLETED",
      botCustomerName: (senderName || "WhatsApp Customer").slice(0, 100),
      botIssueReason: category,
      botPhotoUris: photoUris.slice(0, 4),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await db.collection("whatsapp_messages").add({
    conversationId: senderPhone,
    direction: "INBOUND",
    phone: senderPhone.slice(0, 30),
    body: messageBody.slice(0, 2000),
    metaMessageId: metaMessageId.slice(0, 160),
    deliveryStatus: "RECEIVED",
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });

  return { ticketId: ref.id, ticketNumber };
}

async function queueWhatsAppBotReply(
  db: admin.firestore.Firestore,
  phone: string,
  displayName: string,
  replyBody: string,
  stage: string,
  customerName: string,
  issueReason: string,
  photoUris: string[],
  ticketNumber = ""
): Promise<void> {
  const nowMs = Date.now();
  await db.collection("whatsapp_outbox").add({
    recipientPhone: phone.slice(0, 30),
    recipientName: (displayName || phone).slice(0, 100),
    recipientRole: "CUSTOMER",
    jobType: "TEXT_MESSAGE",
    referenceId: ticketNumber.slice(0, 128),
    ticketNumber: ticketNumber.slice(0, 40),
    messageBody: replyBody.slice(0, 2000),
    status: "PENDING",
    retryCount: 0,
    maxRetries: 5,
    nextRetryAtMs: 0,
    metaMessageId: "",
    lastError: "",
    createdBy: "WHATSAPP_AI_BOT",
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });

  await db.collection("whatsapp_conversations").doc(phone).set(
    {
      phone: phone.slice(0, 30),
      displayName: (customerName || displayName || phone).slice(0, 100),
      lastMessage: replyBody.slice(0, 1000),
      lastTicketNumber: ticketNumber.slice(0, 40),
      unreadCount: 0,
      coexistenceEchoSynced: false,
      lastMessageAtMs: nowMs,
      botStage: stage,
      botCustomerName: customerName.slice(0, 100),
      botIssueReason: issueReason.slice(0, 80),
      botPhotoUris: photoUris.slice(0, 4),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
}

export const whatsappWebhook = onRequest(
  {
    secrets: [metaAppSecret, metaWebhookVerifyToken],
  },
  async (req, res) => {
    if (req.method === "GET") {
      const mode = String(req.query["hub.mode"] || "");
      const token = String(req.query["hub.verify_token"] || "");
      const challenge = String(req.query["hub.challenge"] || "");
      const expectedToken = metaWebhookVerifyToken.value();

      if (mode === "subscribe" && expectedToken && token === expectedToken) {
        res.status(200).send(challenge);
      } else {
        res.status(403).send("Webhook verification failed.");
      }
      return;
    }

    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed." });
      return;
    }

    const appSecret = metaAppSecret.value();
    const rawBody = req.rawBody ? req.rawBody : Buffer.from(JSON.stringify(req.body || {}));
    const sigHeader = String(req.headers["x-hub-signature-256"] || "");
    const signatureOk = appSecret ? verifyHmacSha256(rawBody, sigHeader, appSecret) : true;

    if (appSecret && !signatureOk) {
      res.status(403).json({ error: "Invalid Meta X-Hub-Signature-256." });
      return;
    }

    const db = getDb();
    const payload = (req.body || {}) as Record<string, unknown>;
    const entries = Array.isArray(payload.entry) ? payload.entry : [];
    const nowMs = Date.now();
    const timeGreeting = getIstTimeGreeting();

    for (const rawEntry of entries) {
      const entry = rawEntry as Record<string, unknown>;
      const changes = Array.isArray(entry.changes) ? entry.changes : [];
      for (const rawChange of changes) {
        const change = rawChange as Record<string, unknown>;
        const field = String(change.field || "messages");
        const val = (change.value || {}) as Record<string, unknown>;
        const contacts = Array.isArray(val.contacts) ? val.contacts : [];
        const contactName =
          contacts.length > 0
            ? String(((contacts[0] as Record<string, unknown>).profile as Record<string, unknown> | undefined)?.name || "")
            : "";

        // 1. Inbound customer messages -> Stateful AI Bot Flow (Hi -> Name -> Time Greeting -> Internet/CCTV/Networking -> Photos -> Assign ALL Staff)
        const messages = Array.isArray(val.messages) ? val.messages : [];
        for (const rawMsg of messages) {
          const msg = rawMsg as Record<string, unknown>;
          const msgId = String(msg.id || `wamid_${nowMs}`).replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
          const fromPhone = normalizePhone(String(msg.from || ""));
          const msgType = String(msg.type || "text").toLowerCase();
          const interactiveObj = (msg.interactive || {}) as Record<string, unknown>;
          const buttonTitle = String(((interactiveObj.button_reply as Record<string, unknown> | undefined)?.title) || "");
          const listTitle = String(((interactiveObj.list_reply as Record<string, unknown> | undefined)?.title) || "");
          const imageObj = (msg.image || {}) as Record<string, unknown>;
          const mediaRef = msgType === "image" && imageObj.id ? `wa_media://${String(imageObj.id)}` : "";
          const textBody = String(
            ((msg.text as Record<string, unknown> | undefined)?.body) ||
              buttonTitle ||
              listTitle ||
              imageObj.caption ||
              (mediaRef ? "[Issue Photo Shared]" : msgType)
          ).trim();

          const evtRef = db.collection("whatsapp_webhook_events").doc(msgId);
          if ((await evtRef.get()).exists) {
            continue;
          }

          const convSnap = await db.collection("whatsapp_conversations").doc(fromPhone).get();
          const conv = convSnap.exists ? (convSnap.data() || {}) : {};
          const currentStage = String(conv.botStage || "IDLE");
          let botName = String(conv.botCustomerName || "");
          let botReason = String(conv.botIssueReason || "");
          const existingPhotos = Array.isArray(conv.botPhotoUris) ? (conv.botPhotoUris as string[]) : [];
          const mergedPhotos = mediaRef ? Array.from(new Set([...existingPhotos, mediaRef])).slice(0, 4) : existingPhotos;

          await db.collection("whatsapp_messages").add({
            conversationId: fromPhone,
            direction: "INBOUND",
            phone: fromPhone.slice(0, 30),
            body: textBody.slice(0, 2000),
            metaMessageId: String(msg.id || msgId).slice(0, 160),
            deliveryStatus: "RECEIVED",
            createdAt: admin.firestore.FieldValue.serverTimestamp(),
          });

          const lowerText = textBody.toLowerCase();
          const isGreeting = /^(hi|hello|hey|namaste|start|help)\b/.test(lowerText) && textBody.length < 25;
          let linkedTicketId = "";

          if (currentStage === "IDLE" || currentStage === "COMPLETED" || isGreeting) {
            if (textBody.includes("RAISE SERVICE TICKET")) {
              const reasonFromQr = mapComplaintReason(textBody) || "Internet not working";
              const nameMatch = textBody.match(/Customer:\s*([^\n]+)/i);
              botName = (nameMatch?.[1] || contactName || "Customer").trim();
              botReason = reasonFromQr;
              if (mergedPhotos.length > 0) {
                const created = await createWhatsAppServiceTicket(
                  db, fromPhone, botName, textBody, String(msg.id || msgId), botReason, mergedPhotos
                );
                linkedTicketId = created.ticketId;
                await queueWhatsAppBotReply(
                  db, fromPhone, botName,
                  `${timeGreeting}, ${botName}! Ticket ${created.ticketNumber} (${botReason}) is registered and assigned in the app for all staff.`,
                  "COMPLETED", botName, botReason, mergedPhotos, created.ticketNumber
                );
              } else {
                await queueWhatsAppBotReply(
                  db, fromPhone, botName,
                  `${timeGreeting}, ${botName}! We noted your ${botReason} request. Please share issue photo(s) so all technicians in the app receive it immediately.`,
                  "ASK_PHOTOS", botName, botReason, []
                );
              }
            } else {
              await queueWhatsAppBotReply(
                db, fromPhone, contactName || fromPhone,
                "Welcome to HIGHWAY EYE NETWORK! May I know your good Name, please?",
                "ASK_NAME", "", "", []
              );
            }
          } else if (currentStage === "ASK_NAME") {
            botName = textBody.replace(/^(my name is|i am|this is)\s+/i, "").trim().slice(0, 80) || contactName || "Customer";
            await queueWhatsAppBotReply(
              db, fromPhone, botName,
              `${timeGreeting}, ${botName}! How can HIGHWAY EYE NETWORK help you today? Please reply with the reason for your complaint:\n1. Internet Issue\n2. CCTV Issue\n3. Networking Issue`,
              "ASK_REASON", botName, "", mergedPhotos
            );
          } else if (currentStage === "ASK_REASON") {
            botReason = mapComplaintReason(textBody) || "Internet not working";
            const nameDisplay = botName || contactName || "Customer";
            if (mergedPhotos.length > 0) {
              const created = await createWhatsAppServiceTicket(
                db, fromPhone, nameDisplay, `WhatsApp AI Complaint: ${botReason} — ${textBody}`, String(msg.id || msgId), botReason, mergedPhotos
              );
              linkedTicketId = created.ticketId;
              await queueWhatsAppBotReply(
                db, fromPhone, nameDisplay,
                `Thank you, ${nameDisplay}! Your ticket ${created.ticketNumber} (${botReason}) with issue photo(s) has been assigned in the HIGHWAY EYE app for ALL technicians.`,
                "COMPLETED", nameDisplay, botReason, mergedPhotos, created.ticketNumber
              );
            } else {
              await queueWhatsAppBotReply(
                db, fromPhone, nameDisplay,
                `${timeGreeting}, ${nameDisplay}! Noted: ${botReason}. Please share clear issue photo(s) (router/ONT lights, CCTV camera, or cable) so we can register and assign it in the app for all staff.`,
                "ASK_PHOTOS", nameDisplay, botReason, []
              );
            }
          } else {
            // ASK_PHOTOS stage
            const nameDisplay = botName || contactName || "Customer";
            const finalReason = botReason || mapComplaintReason(textBody) || "Internet not working";
            if (mergedPhotos.length > 0) {
              const created = await createWhatsAppServiceTicket(
                db, fromPhone, nameDisplay,
                `WhatsApp AI Complaint: ${finalReason} (${mergedPhotos.length} photo(s) attached). ${textBody}`,
                String(msg.id || msgId),
                finalReason,
                mergedPhotos
              );
              linkedTicketId = created.ticketId;
              await queueWhatsAppBotReply(
                db, fromPhone, nameDisplay,
                `Thank you, ${nameDisplay}! We received your issue photo(s). Ticket ${created.ticketNumber} (${finalReason}) is now assigned in the HIGHWAY EYE NETWORK app for ALL available technicians.`,
                "COMPLETED", nameDisplay, finalReason, mergedPhotos, created.ticketNumber
              );
            } else {
              await queueWhatsAppBotReply(
                db, fromPhone, nameDisplay,
                `Please attach photo(s) of the ${finalReason} issue in WhatsApp so our technician team can pick up your ticket right away.`,
                "ASK_PHOTOS", nameDisplay, finalReason, []
              );
            }
          }

          await evtRef.set({
            eventId: msgId,
            eventType: field,
            senderPhone: fromPhone.slice(0, 30),
            senderName: (botName || contactName || fromPhone).slice(0, 100),
            signatureVerified: signatureOk,
            processingStatus: "PROCESSED",
            linkedTicketId,
            payloadSummary: textBody.slice(0, 600),
            receivedAtMs: nowMs,
            createdAt: admin.firestore.FieldValue.serverTimestamp(),
          });
        }

        // 2. Delivery / read statuses -> update outbox
        const statuses = Array.isArray(val.statuses) ? val.statuses : [];
        for (const rawSt of statuses) {
          const st = rawSt as Record<string, unknown>;
          const wamid = String(st.id || "");
          const deliveryState = String(st.status || "").toUpperCase();
          if (wamid && ["SENT", "DELIVERED", "READ", "FAILED"].includes(deliveryState)) {
            const outboxSnap = await db
              .collection("whatsapp_outbox")
              .where("metaMessageId", "==", wamid)
              .limit(1)
              .get();
            if (!outboxSnap.empty) {
              await outboxSnap.docs[0].ref.update({
                status: deliveryState,
                updatedAt: admin.firestore.FieldValue.serverTimestamp(),
              });
            }
          }
        }

        // 3. Business App Coexistence echoes
        const echoes = Array.isArray(val.message_echoes) ? val.message_echoes : [];
        for (const rawEcho of echoes) {
          const echo = rawEcho as Record<string, unknown>;
          const toPhone = normalizePhone(String(echo.to || echo.recipient_id || ""));
          const bodyText = String(((echo.text as Record<string, unknown> | undefined)?.body) || "Business App Coexistence message");
          if (toPhone.length >= 4) {
            await db.collection("whatsapp_conversations").doc(toPhone).set(
              {
                phone: toPhone.slice(0, 30),
                displayName: toPhone,
                lastMessage: bodyText.slice(0, 1000),
                lastTicketNumber: "",
                unreadCount: 0,
                coexistenceEchoSynced: true,
                lastMessageAtMs: nowMs,
                updatedAt: admin.firestore.FieldValue.serverTimestamp(),
              },
              { merge: true }
            );
            await db.collection("whatsapp_messages").add({
              conversationId: toPhone,
              direction: "COEXISTENCE_ECHO",
              phone: toPhone.slice(0, 30),
              body: bodyText.slice(0, 2000),
              metaMessageId: String(echo.id || "").slice(0, 160),
              deliveryStatus: "SYNCED",
              createdAt: admin.firestore.FieldValue.serverTimestamp(),
            });
          }
        }
      }
    }

    res.status(200).json({ ok: true });
  }
);

/**
 * Triggered when Sandbox or deferred events are inserted into whatsapp_webhook_events with status RECEIVED.
 */
export const processWhatsAppWebhookEvent = onDocumentCreated(
  {
    document: "whatsapp_webhook_events/{eventId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const data = snap.data() || {};
    if (data.processingStatus !== "RECEIVED") return;

    const db = getDb();
    const senderPhone = normalizePhone(String(data.senderPhone || "919876543210"));
    const senderName = String(data.senderName || "WhatsApp Customer");
    const summary = String(data.payloadSummary || "WhatsApp customer service complaint");
    const eventId = event.params.eventId;

    const created = await createWhatsAppServiceTicket(db, senderPhone, senderName, summary, eventId);
    await snap.ref.update({
      processingStatus: "PROCESSED",
      linkedTicketId: created.ticketId,
    });
  }
);

function buildMultipartMediaBody(
  boundary: string,
  mimeType: string,
  filename: string,
  fileBytes: Buffer
): Buffer {
  const part1 = Buffer.from(
    `--${boundary}\r\n` +
      `Content-Disposition: form-data; name="messaging_product"\r\n\r\n` +
      `whatsapp\r\n` +
      `--${boundary}\r\n` +
      `Content-Disposition: form-data; name="type"\r\n\r\n` +
      `${mimeType}\r\n` +
      `--${boundary}\r\n` +
      `Content-Disposition: form-data; name="file"; filename="${filename}"\r\n` +
      `Content-Type: ${mimeType}\r\n\r\n`,
    "utf8"
  );
  const part2 = Buffer.from(`\r\n--${boundary}--\r\n`, "utf8");
  return Buffer.concat([part1, fileBytes, part2]);
}

export const dispatchWhatsAppJob = onDocumentWritten(
  {
    document: "whatsapp_outbox/{jobId}",
    database: DATABASE_ID,
    secrets: [metaAccessToken],
  },
  async (event) => {
    const afterSnap = event.data?.after;
    if (!afterSnap || !afterSnap.exists) return;

    const job = afterSnap.data() || {};
    const status = String(job.status || "");
    const nextRetryAtMs = Number(job.nextRetryAtMs || 0);
    if (status !== "PENDING" && !(status === "FAILED" && nextRetryAtMs <= Date.now())) {
      return;
    }

    const db = getDb();
    const jobId = event.params.jobId;
    const jobRef = afterSnap.ref;
    const recipientPhone = normalizePhone(String(job.recipientPhone || ""));
    const recipientName = String(job.recipientName || recipientPhone);
    const messageBody = String(job.messageBody || "");
    const maxRetries = Math.max(1, Math.min(10, Number(job.maxRetries || 5)));
    const retryCount = Number(job.retryCount || 0);
    const nowMs = Date.now();

    await jobRef.update({
      status: "PROCESSING",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    const cfgSnap = await db.collection("whatsapp_config").doc("primary").get();
    const cfg = cfgSnap.data() || { sandboxMode: true, enabled: false };
    const sandboxMode = cfg.sandboxMode !== false || cfg.enabled !== true;

    if (sandboxMode) {
      const sbxId = `wamid.sbx.${jobId}.${nowMs}`.slice(0, 160);
      await jobRef.update({
        status: "DELIVERED",
        metaMessageId: sbxId,
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await db.collection("whatsapp_conversations").doc(recipientPhone).set(
        {
          phone: recipientPhone.slice(0, 30),
          displayName: recipientName.slice(0, 100),
          lastMessage: messageBody.slice(0, 1000),
          lastTicketNumber: String(job.ticketNumber || "").slice(0, 40),
          unreadCount: 0,
          coexistenceEchoSynced: false,
          lastMessageAtMs: nowMs,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      await db.collection("whatsapp_messages").add({
        conversationId: recipientPhone,
        direction: "OUTBOUND",
        phone: recipientPhone.slice(0, 30),
        body: messageBody.slice(0, 2000),
        metaMessageId: sbxId,
        deliveryStatus: "DELIVERED",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return;
    }

    const token = metaAccessToken.value();
    const phoneNumberId = String(cfg.phoneNumberId || process.env.META_PHONE_NUMBER_ID || "").trim();
    const graphVersion = getGraphVersion(cfg);

    if (!token || !phoneNumberId) {
      await jobRef.update({
        status: "FAILED",
        lastError: "META_ACCESS_TOKEN or META_PHONE_NUMBER_ID not configured.",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return;
    }

    try {
      let mediaId = "";
      if (job.mediaBase64 && typeof job.mediaBase64 === "string") {
        const boundary = `----HighwayEyeBoundary${nowMs}`;
        const fileBuf = Buffer.from(job.mediaBase64, "base64");
        const multipart = buildMultipartMediaBody(boundary, "application/pdf", `${job.ticketNumber || "document"}.pdf`, fileBuf);
        const mediaResp = await fetch(`https://graph.facebook.com/${graphVersion}/${phoneNumberId}/media`, {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${token}`,
            "Content-Type": `multipart/form-data; boundary=${boundary}`,
          },
          body: new Uint8Array(multipart),
        });
        if (mediaResp.ok) {
          const mediaJson = (await mediaResp.json().catch(() => ({}))) as Record<string, unknown>;
          mediaId = String(mediaJson.id || "");
        }
      }

      const templateName = String(job.templateName || "").trim();
      const templateLanguage = String(job.templateLanguage || "en_US").trim() || "en_US";

      const payloadBody = mediaId
        ? {
            messaging_product: "whatsapp",
            recipient_type: "individual",
            to: recipientPhone,
            type: "document",
            document: {
              id: mediaId,
              caption: messageBody.slice(0, 1024),
              filename: `${job.ticketNumber || "HIGHWAY_EYE"}.pdf`,
            },
          }
        : templateName
          ? {
              messaging_product: "whatsapp",
              recipient_type: "individual",
              to: recipientPhone,
              type: "template",
              template: {
                name: templateName.slice(0, 80),
                language: { code: templateLanguage.slice(0, 20) },
              },
            }
          : {
              messaging_product: "whatsapp",
              recipient_type: "individual",
              to: recipientPhone,
              type: "text",
              text: { preview_url: false, body: messageBody.slice(0, 2000) },
            };

      const resp = await fetch(`https://graph.facebook.com/${graphVersion}/${phoneNumberId}/messages`, {
        method: "POST",
        headers: {
          "Authorization": `Bearer ${token}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payloadBody),
      });

      if (!resp.ok) {
        const nextRetry = retryCount + 1;
        const dead = nextRetry >= maxRetries;
        const backoffMs = Math.min(3600_000, 30_000 * Math.pow(2, nextRetry));
        await jobRef.update({
          status: dead ? "DEAD_LETTER" : "FAILED",
          retryCount: nextRetry,
          nextRetryAtMs: dead ? 0 : nowMs + backoffMs,
          lastError: `Meta Cloud API HTTP ${resp.status}`,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        return;
      }

      const json = (await resp.json().catch(() => ({}))) as Record<string, unknown>;
      const msgs = Array.isArray(json.messages) ? json.messages : [];
      const metaId = msgs.length > 0 ? String((msgs[0] as Record<string, unknown>).id || "") : `wamid_${nowMs}`;

      await jobRef.update({
        status: "SENT",
        metaMessageId: metaId.slice(0, 160),
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      await db.collection("whatsapp_conversations").doc(recipientPhone).set(
        {
          phone: recipientPhone.slice(0, 30),
          displayName: recipientName.slice(0, 100),
          lastMessage: messageBody.slice(0, 1000),
          lastTicketNumber: String(job.ticketNumber || "").slice(0, 40),
          unreadCount: 0,
          coexistenceEchoSynced: false,
          lastMessageAtMs: nowMs,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      await db.collection("whatsapp_messages").add({
        conversationId: recipientPhone,
        direction: "OUTBOUND",
        phone: recipientPhone.slice(0, 30),
        body: messageBody.slice(0, 2000),
        metaMessageId: metaId.slice(0, 160),
        deliveryStatus: "SENT",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    } catch (err) {
      const nextRetry = retryCount + 1;
      const dead = nextRetry >= maxRetries;
      const backoffMs = Math.min(3600_000, 30_000 * Math.pow(2, nextRetry));
      const msg = err instanceof Error ? err.message : "Network error";
      await jobRef.update({
        status: dead ? "DEAD_LETTER" : "FAILED",
        retryCount: nextRetry,
        nextRetryAtMs: dead ? 0 : nowMs + backoffMs,
        lastError: msg.slice(0, 300),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
  }
);

export const whatsappApi = onRequest(
  {
    secrets: [metaAccessToken, metaAppSecret, metaWebhookVerifyToken],
  },
  async (req, res) => {
    const authHeader = String(req.headers.authorization || "");
    if (!authHeader.startsWith("Bearer ")) {
      res.status(401).json({ error: "Missing Firebase ID token." });
      return;
    }

    const db = getDb();
    let decoded: admin.auth.DecodedIdToken;
    try {
      decoded = await admin.auth().verifyIdToken(authHeader.slice(7).trim());
    } catch {
      res.status(401).json({ error: "Invalid Firebase ID token." });
      return;
    }

    if (!(await isAdminCaller(db, decoded))) {
      res.status(403).json({ error: "Admin authorization required." });
      return;
    }

    const body = (req.body || {}) as Record<string, unknown>;
    const action = String(body.action || "GET_HEALTH");
    const cfgRef = db.collection("whatsapp_config").doc("primary");
    const cfgSnap = await cfgRef.get();
    const cfg = cfgSnap.data() || {};
    const graphVersion = getGraphVersion(cfg);

    if (action === "GET_HEALTH") {
      res.status(200).json({
        ok: true,
        graphVersion,
        embeddedSignupVersion: Number(cfg.embeddedSignupVersion || 4),
        onboardingStatus: String(cfg.onboardingStatus || "AWAITING_SIGNUP"),
        wabaId: String(cfg.wabaId || process.env.META_WABA_ID || "").trim(),
        phoneNumberId: String(cfg.phoneNumberId || process.env.META_PHONE_NUMBER_ID || "").trim(),
        hasAccessTokenSecret: Boolean(metaAccessToken.value()),
        hasAppSecret: Boolean(metaAppSecret.value()),
        hasVerifyTokenSecret: Boolean(metaWebhookVerifyToken.value()),
        webhookCallbackUrl: "https://us-central1-gen-lang-client-0087227699.cloudfunctions.net/whatsappWebhook",
      });
      return;
    }

    if (action === "SEND_TEST_MESSAGE") {
      const recipientPhone = normalizePhone(String(body.recipientPhone || ""));
      if (recipientPhone.length < 4) {
        res.status(400).json({ error: "Valid recipientPhone required." });
        return;
      }
      const phoneNumberId = String(body.phoneNumberId || cfg.phoneNumberId || process.env.META_PHONE_NUMBER_ID || "").trim();
      const token = metaAccessToken.value();
      if (!token || !phoneNumberId) {
        res.status(400).json({ error: "META_ACCESS_TOKEN or Phone Number ID not configured." });
        return;
      }
      const useTemplate = body.useTemplate === true;
      const templateName = String(body.templateName || "hello_world").trim() || "hello_world";
      const templateLanguage = String(body.templateLanguage || "en_US").trim() || "en_US";
      const messageBody = String(body.messageBody || "").trim();
      if (!useTemplate && !messageBody) {
        res.status(400).json({ error: "messageBody is required for text messages." });
        return;
      }

      const payload = useTemplate
        ? {
            messaging_product: "whatsapp",
            recipient_type: "individual",
            to: recipientPhone,
            type: "template",
            template: {
              name: templateName.slice(0, 80),
              language: { code: templateLanguage.slice(0, 20) },
            },
          }
        : {
            messaging_product: "whatsapp",
            recipient_type: "individual",
            to: recipientPhone,
            type: "text",
            text: { preview_url: false, body: messageBody.slice(0, 2000) },
          };

      const resp = await fetch(`https://graph.facebook.com/${graphVersion}/${phoneNumberId}/messages`, {
        method: "POST",
        headers: {
          "Authorization": `Bearer ${token}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payload),
      });

      const respJson = (await resp.json().catch(() => ({}))) as Record<string, unknown>;
      if (!resp.ok) {
        const errObj = (respJson.error || {}) as Record<string, unknown>;
        const errMsg = String(errObj.message || `Meta Cloud API HTTP ${resp.status}`);
        res.status(resp.status).json({ error: errMsg });
        return;
      }
      const msgs = Array.isArray(respJson.messages) ? respJson.messages : [];
      const metaMessageId = msgs.length > 0 ? String((msgs[0] as Record<string, unknown>).id || "") : "";
      res.status(200).json({
        ok: true,
        metaMessageId,
        graphVersion,
        phoneNumberId,
      });
      return;
    }

    if (action === "EXCHANGE_EMBEDDED_SIGNUP") {
      const version = Number(body.embeddedSignupVersion || cfg.embeddedSignupVersion || 4);
      if (version < 4) {
        res.status(400).json({ error: "Embedded Signup v2/v3 retired Oct 15, 2026. Version 4 is required." });
        return;
      }
      const code = String(body.code || "").trim();
      const wabaId = String(body.wabaId || cfg.wabaId || process.env.META_WABA_ID || "").trim();
      const phoneNumberId = String(body.phoneNumberId || cfg.phoneNumberId || process.env.META_PHONE_NUMBER_ID || "").trim();
      const appId = String(body.metaAppId || cfg.metaAppId || process.env.META_APP_ID || "").trim();
      const appSecret = metaAppSecret.value();
      const token = metaAccessToken.value();

      if (code && appId && appSecret) {
        const exchangeUrl =
          `https://graph.facebook.com/${graphVersion}/oauth/access_token` +
          `?client_id=${encodeURIComponent(appId)}` +
          `&client_secret=${encodeURIComponent(appSecret)}` +
          `&code=${encodeURIComponent(code)}`;
        const exResp = await fetch(exchangeUrl);
        if (!exResp.ok) {
          res.status(400).json({ error: `Meta OAuth code exchange failed HTTP ${exResp.status}` });
          return;
        }
      }

      if (wabaId && token) {
        await fetch(`https://graph.facebook.com/${graphVersion}/${wabaId}/subscribed_apps`, {
          method: "POST",
          headers: { "Authorization": `Bearer ${token}` },
        });
      }

      await cfgRef.set(
        {
          wabaId: wabaId.slice(0, 60),
          phoneNumberId: phoneNumberId.slice(0, 60),
          metaAppId: appId.slice(0, 60),
          embeddedSignupVersion: version,
          onboardingStatus: wabaId && phoneNumberId ? "WABA_SUBSCRIBED" : "CODE_EXCHANGED",
          updatedBy: decoded.uid,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      res.status(200).json({ ok: true, onboardingStatus: wabaId ? "WABA_SUBSCRIBED" : "CODE_EXCHANGED" });
      return;
    }

    if (action === "SYNC_COEXISTENCE") {
      const phoneNumberId = String(cfg.phoneNumberId || process.env.META_PHONE_NUMBER_ID || "").trim();
      const token = metaAccessToken.value();
      if (!phoneNumberId || !token) {
        res.status(400).json({ error: "Configure Phone Number ID and META_ACCESS_TOKEN first." });
        return;
      }
      for (const syncType of ["history", "smb_app_state_sync"]) {
        await fetch(`https://graph.facebook.com/${graphVersion}/${phoneNumberId}/smb_app_data`, {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${token}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({ messaging_product: "whatsapp", sync_type: syncType }),
        });
      }
      res.status(200).json({ ok: true, coexistenceSynced: true });
      return;
    }

    if (action === "RETRY_OUTBOX") {
      const jobId = String(body.jobId || "").trim();
      if (!jobId) {
        res.status(400).json({ error: "jobId required." });
        return;
      }
      await db.collection("whatsapp_outbox").doc(jobId).update({
        status: "PENDING",
        nextRetryAtMs: 0,
        lastError: "",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      res.status(200).json({ ok: true, jobId });
      return;
    }

    res.status(400).json({ error: `Unsupported action: ${action}` });
  }
);

export const onGstDocumentFinalized = onDocumentWritten(
  {
    document: "gst_documents/{docId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const afterSnap = event.data?.after;
    if (!afterSnap || !afterSnap.exists) return;

    const beforeData = event.data?.before?.data() || {};
    const afterData = afterSnap.data() || {};

    const justFinalized = beforeData.status !== "FINALIZED" && afterData.status === "FINALIZED";
    const paymentAdded =
      afterData.status === "FINALIZED" &&
      Number(afterData.paidAmount || 0) > Number(beforeData.paidAmount || 0);

    if (!justFinalized && !paymentAdded) return;

    const phone = normalizePhone(String(afterData.partyPhone || ""));
    if (phone.length < 4) return;

    const db = getDb();
    const cfgSnap = await db.collection("whatsapp_config").doc("primary").get();
    if (cfgSnap.exists && cfgSnap.data()?.autoSendInvoices === false) {
      return;
    }

    const docNumber = String(afterData.docNumber || event.params.docId);
    const grandTotal = Number(afterData.grandTotal || 0).toFixed(2);
    const paid = Number(afterData.paidAmount || 0).toFixed(2);
    const balance = Number(afterData.balanceDue || 0).toFixed(2);

    const jobType = paymentAdded ? "PAYMENT_RECEIPT" : "INVOICE_PDF";
    const messageBody = paymentAdded
      ? `HIGHWAY EYE NETWORK Payment Receipt: ${docNumber} | Paid: INR ${paid} | Balance Due: INR ${balance}. Thank you!`
      : `HIGHWAY EYE NETWORK GST Invoice ${docNumber} generated | Total: INR ${grandTotal} | Balance Due: INR ${balance}.`;

    await db.collection("whatsapp_outbox").add({
      recipientPhone: phone.slice(0, 30),
      recipientName: String(afterData.partyName || "Customer").slice(0, 100),
      recipientRole: "CUSTOMER",
      jobType,
      referenceId: event.params.docId.slice(0, 128),
      ticketNumber: docNumber.slice(0, 40),
      messageBody: messageBody.slice(0, 2000),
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
);
