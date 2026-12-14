import * as admin from "firebase-admin";
import * as logger from "firebase-functions/logger";
import { HttpsError, onCall, CallableRequest } from "firebase-functions/v2/https";
import { DATABASE_ID } from "./railwireSync";
import { ADMIN_NOTIFICATION_EMAIL, isValidEmailAddress, normalizeEmailAddress } from "./emailCore";
import {
  CUSTOMER_PORTAL_BASE_URL,
  buildCustomerPortalQrUrl,
  evaluateRateLimit,
  generateQrTokenAndHash,
  hashIdentifierForRateLimit,
  hashQrToken,
  isValidRawQrTokenFormat,
  mapInternalStatusToPortalStatus,
  maskCustomerName,
  maskPhoneNumber,
  normalizeIndianPhone,
  normalizePortalCategory,
  phonesMatch,
  sanitizePhotoDataUrls,
} from "./customerPortalCore";

function getDb(): admin.firestore.Firestore {
  return admin.firestore(DATABASE_ID);
}

function assertOptionalAppCheck(request: CallableRequest<unknown>): void {
  const enforce = process.env.ENFORCE_APP_CHECK === "true";
  if (enforce && !request.app) {
    throw new HttpsError("failed-precondition", "Firebase App Check verification is required.");
  }
}

async function consumeRateLimit(
  db: admin.firestore.Firestore,
  bucketKey: string,
  maxAttempts: number = 15
): Promise<void> {
  const ref = db.collection("qr_rate_limits").doc(bucketKey.slice(0, 120));
  const nowMs = Date.now();
  const result = await db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const evaluated = evaluateRateLimit(
      snap.exists ? (snap.data() as Record<string, number>) : null,
      nowMs,
      maxAttempts
    );
    tx.set(ref, {
      ...evaluated.nextRecord,
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    return evaluated;
  });

  if (!result.allowed) {
    throw new HttpsError(
      "resource-exhausted",
      `Too many verification attempts. Please retry after ${result.retryAfterSec} seconds.`
    );
  }
}

function getClientBucketSuffix(request: CallableRequest<unknown>, prefix: string): string {
  const rawIp =
    String(request.rawRequest?.headers?.["x-forwarded-for"] || "").split(",")[0].trim() ||
    String(request.rawRequest?.ip || "unknown");
  const uidPart = request.auth?.uid || "anon";
  return `${prefix}_${hashIdentifierForRateLimit(`${rawIp}|${uidPart}`)}`;
}

async function requireAdminCaller(
  db: admin.firestore.Firestore,
  request: CallableRequest<unknown>
): Promise<{ uid: string; email: string }> {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Admin sign-in is required.");
  }
  const uid = request.auth.uid;
  const email = normalizeEmailAddress(request.auth.token.email);
  if (email === ADMIN_NOTIFICATION_EMAIL) {
    return { uid, email };
  }
  const userSnap = await db.collection("users").doc(uid).get();
  const userData = userSnap.data();
  if (
    userSnap.exists &&
    String(userData?.role || "").toUpperCase() === "ADMIN" &&
    userData?.active === true
  ) {
    return { uid, email };
  }
  throw new HttpsError("permission-denied", "Only Admin accounts can manage Customer QR credentials.");
}

async function findActiveCustomerByToken(
  db: admin.firestore.Firestore,
  rawToken: unknown
): Promise<{ id: string; data: FirebaseFirestore.DocumentData }> {
  const cleanToken = String(rawToken || "").trim();
  if (!isValidRawQrTokenFormat(cleanToken)) {
    throw new HttpsError("invalid-argument", "Invalid Customer QR code format.");
  }
  const tokenHash = hashQrToken(cleanToken);
  const snap = await db
    .collection("customers")
    .where("qrTokenHash", "==", tokenHash)
    .limit(1)
    .get();

  if (snap.empty) {
    throw new HttpsError("not-found", "Invalid or expired Customer QR code.");
  }
  const docSnap = snap.docs[0];
  const data = docSnap.data();
  if (String(data.qrStatus || "REVOKED").toUpperCase() !== "ACTIVE") {
    throw new HttpsError("permission-denied", "This Customer QR code has been deactivated by Admin.");
  }
  return { id: docSnap.id, data };
}

async function verifyCustomerOwnershipForRequest(
  db: admin.firestore.Firestore,
  request: CallableRequest<unknown>,
  rawToken: unknown
): Promise<{ customerDocId: string; customer: FirebaseFirestore.DocumentData; authUid: string; authPhone: string }> {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Please verify your mobile OTP before accessing your portal.");
  }
  const authUid = request.auth.uid;
  const authPhone = String(request.auth.token.phone_number || "").trim();
  if (!authPhone) {
    throw new HttpsError("permission-denied", "Phone OTP authentication is required for the Customer QR Portal.");
  }

  const { id, data } = await findActiveCustomerByToken(db, rawToken);
  const storedPhone = data.mobile || data.phone || "";
  if (!phonesMatch(authPhone, storedPhone)) {
    throw new HttpsError(
      "permission-denied",
      "Your verified mobile number does not match the customer registered to this QR code."
    );
  }

  if (data.userId && !String(data.userId).startsWith("pending_") && !String(data.userId).startsWith("onsite_")) {
    if (String(data.userId) !== authUid) {
      // Allow re-binding if the same verified phone number signed in on a new session/device
      await db.collection("customers").doc(id).update({
        userId: authUid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
  } else {
    await db.collection("customers").doc(id).update({
      userId: authUid,
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
  }

  return { customerDocId: id, customer: data, authUid, authPhone };
}

/**
 * Admin-only Customer & QR lifecycle endpoint:
 * - Generates cryptographically random tokens and stores ONLY SHA-256 hashes in Firestore.
 * - Supports creating/updating customers, regenerating QR (revoking prior token), deactivating QR, and listing customers.
 */
export const manageCustomerQr = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    const adminUser = await requireAdminCaller(db, request);
    const payload = (request.data || {}) as Record<string, unknown>;
    const action = String(payload.action || "LIST_CUSTOMERS").trim().toUpperCase();

    if (action === "LIST_CUSTOMERS") {
      const snap = await db.collection("customers").limit(200).get();
      const customers = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          const customerId = String(d.customerId || d.customerCode || docSnap.id).slice(0, 60);
          const mobile = normalizeIndianPhone(d.mobile || d.phone || "") || String(d.mobile || d.phone || "");
          return {
            docId: docSnap.id,
            customerId,
            customerCode: String(d.customerCode || customerId),
            name: String(d.name || "Customer"),
            mobile,
            maskedMobile: mobile ? maskPhoneNumber(mobile) : "",
            serviceId: String(d.serviceId || d.customerCode || ""),
            address: String(d.address || ""),
            email: String(d.email || ""),
            planName: String(d.planName || "Fiber Broadband"),
            qrStatus: String(d.qrStatus || (d.qrTokenHash ? "ACTIVE" : "NONE")),
            hasQr: Boolean(d.qrTokenHash) && String(d.qrStatus || "").toUpperCase() === "ACTIVE",
            qrUpdatedAtMs: Number(d.qrUpdatedAtMs || 0),
          };
        })
        .sort((a, b) => b.qrUpdatedAtMs - a.qrUpdatedAtMs || a.name.localeCompare(b.name));
      return { ok: true, customers };
    }

    if (action === "UPSERT_AND_GENERATE_QR") {
      const existingDocId = String(payload.customerDocId || "").trim().slice(0, 128);
      const name = String(payload.name || "").trim().slice(0, 100);
      const normalizedPhone = normalizeIndianPhone(payload.mobile || payload.phone);
      const serviceId = String(payload.serviceId || "").trim().slice(0, 80);
      const address = String(payload.address || "").trim().slice(0, 250);
      const rawEmail = normalizeEmailAddress(payload.email);
      const email = isValidEmailAddress(rawEmail) ? rawEmail : "";
      const planName = String(payload.planName || "Fiber Broadband").trim().slice(0, 80) || "Fiber Broadband";

      if (name.length < 2) {
        throw new HttpsError("invalid-argument", "Customer name is required.");
      }
      if (!normalizedPhone) {
        throw new HttpsError("invalid-argument", "Valid 10-digit or E.164 registered mobile number is required.");
      }

      const ref = existingDocId
        ? db.collection("customers").doc(existingDocId)
        : db.collection("customers").doc();
      const existingSnap = existingDocId ? await ref.get() : null;
      const existingData = existingSnap?.exists ? existingSnap.data() : null;

      const requestedCustId = String(payload.customerId || payload.customerCode || "").trim().slice(0, 40);
      const customerId =
        requestedCustId ||
        String(existingData?.customerId || existingData?.customerCode || "") ||
        `HEN-CUST-${ref.id.slice(0, 6).toUpperCase()}`;

      const { rawToken, qrTokenHash } = generateQrTokenAndHash();
      const nowMs = Date.now();
      const qrUrl = buildCustomerPortalQrUrl(rawToken, CUSTOMER_PORTAL_BASE_URL);

      const docPayload: Record<string, unknown> = {
        userId: String(existingData?.userId || `pending_${ref.id.slice(0, 24)}`),
        customerId,
        customerCode: customerId.slice(0, 40),
        name,
        phone: normalizedPhone,
        mobile: normalizedPhone,
        serviceId: serviceId || customerId,
        address,
        email,
        planName,
        aiCallConsent: existingData?.aiCallConsent !== undefined ? Boolean(existingData.aiCallConsent) : true,
        aiOptOut: existingData?.aiOptOut !== undefined ? Boolean(existingData.aiOptOut) : false,
        preferredLanguage: String(existingData?.preferredLanguage || "English / Hindi").slice(0, 30),
        qrTokenHash,
        qrStatus: "ACTIVE",
        qrUpdatedAtMs: nowMs,
        qrIssuedBy: adminUser.uid,
        createdBy: String(existingData?.createdBy || adminUser.uid),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      };
      if (!existingSnap?.exists) {
        docPayload.createdAt = admin.firestore.FieldValue.serverTimestamp();
      }

      await ref.set(docPayload, { merge: true });
      logger.info("Customer QR generated by Admin", {
        customerDocId: ref.id,
        adminUid: adminUser.uid,
      });

      return {
        ok: true,
        customerDocId: ref.id,
        customerId,
        name,
        mobile: normalizedPhone,
        maskedMobile: maskPhoneNumber(normalizedPhone),
        serviceId: docPayload.serviceId,
        address,
        qrStatus: "ACTIVE",
        qrToken: rawToken,
        qrUrl,
      };
    }

    if (action === "REGENERATE_QR") {
      const customerDocId = String(payload.customerDocId || "").trim();
      if (!customerDocId) {
        throw new HttpsError("invalid-argument", "customerDocId is required.");
      }
      const ref = db.collection("customers").doc(customerDocId);
      const snap = await ref.get();
      if (!snap.exists) {
        throw new HttpsError("not-found", "Customer record not found.");
      }
      const d = snap.data() || {};
      const { rawToken, qrTokenHash } = generateQrTokenAndHash();
      const nowMs = Date.now();
      await ref.update({
        qrTokenHash,
        qrStatus: "ACTIVE",
        qrUpdatedAtMs: nowMs,
        qrIssuedBy: adminUser.uid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {
        ok: true,
        customerDocId: ref.id,
        customerId: String(d.customerId || d.customerCode || ref.id),
        name: String(d.name || "Customer"),
        maskedMobile: maskPhoneNumber(d.mobile || d.phone || ""),
        qrStatus: "ACTIVE",
        qrToken: rawToken,
        qrUrl: buildCustomerPortalQrUrl(rawToken, CUSTOMER_PORTAL_BASE_URL),
      };
    }

    if (action === "DEACTIVATE_QR") {
      const customerDocId = String(payload.customerDocId || "").trim();
      if (!customerDocId) {
        throw new HttpsError("invalid-argument", "customerDocId is required.");
      }
      const ref = db.collection("customers").doc(customerDocId);
      const snap = await ref.get();
      if (!snap.exists) {
        throw new HttpsError("not-found", "Customer record not found.");
      }
      await ref.update({
        qrTokenHash: "",
        qrStatus: "REVOKED",
        qrUpdatedAtMs: Date.now(),
        qrIssuedBy: adminUser.uid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return { ok: true, customerDocId: ref.id, qrStatus: "REVOKED" };
    }

    throw new HttpsError("invalid-argument", `Unsupported Customer QR action: ${action}`);
  }
);

/**
 * Verifies an opaque QR token on the backend and returns ONLY masked mobile/name hints.
 * Never returns raw customerId, raw phone, or address before Firebase Phone OTP completes.
 */
export const verifyCustomerQrToken = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "verify_qr"), 20);

    const payload = (request.data || {}) as Record<string, unknown>;
    const { data } = await findActiveCustomerByToken(db, payload.qt);
    const storedMobile = data.mobile || data.phone || "";
    if (!normalizeIndianPhone(storedMobile)) {
      throw new HttpsError(
        "failed-precondition",
        "Customer account does not have a valid registered mobile number. Please contact Highway Eye support."
      );
    }

    return {
      valid: true,
      qrStatus: "ACTIVE",
      maskedMobile: maskPhoneNumber(storedMobile),
      maskedName: maskCustomerName(data.name),
    };
  }
);

/**
 * Verifies the registered mobile number entered by the customer against the QR token on the backend
 * before triggering Firebase Phone Auth OTP, preventing arbitrary phone enumeration.
 */
export const verifyCustomerQrPhoneChallenge = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "phone_challenge"), 10);

    const payload = (request.data || {}) as Record<string, unknown>;
    const { data } = await findActiveCustomerByToken(db, payload.qt);
    const storedMobile = data.mobile || data.phone || "";
    const normalizedStored = normalizeIndianPhone(storedMobile);
    if (!normalizedStored) {
      throw new HttpsError("failed-precondition", "No registered mobile number found for this customer.");
    }

    const mobileInput = String(payload.mobileInput || "").trim();
    if (!phonesMatch(mobileInput, normalizedStored)) {
      throw new HttpsError(
        "permission-denied",
        "The mobile number you entered does not match the registered number for this QR."
      );
    }

    return {
      matched: true,
      e164Phone: normalizedStored,
      maskedMobile: maskPhoneNumber(normalizedStored),
    };
  }
);

/**
 * Claims an authenticated Customer QR Portal session after Firebase Phone Auth OTP succeeds.
 * Returns ONLY the verified customer's own profile details.
 */
export const claimCustomerQrSession = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "claim_qr"), 20);

    const payload = (request.data || {}) as Record<string, unknown>;
    const { customerDocId, customer } = await verifyCustomerOwnershipForRequest(db, request, payload.qt);
    const mobile = normalizeIndianPhone(customer.mobile || customer.phone || "") || String(customer.mobile || customer.phone || "");

    return {
      ok: true,
      customer: {
        customerDocId,
        customerId: String(customer.customerId || customer.customerCode || customerDocId),
        name: String(customer.name || "Customer"),
        mobile,
        maskedMobile: maskPhoneNumber(mobile),
        serviceId: String(customer.serviceId || customer.customerCode || ""),
        address: String(customer.address || ""),
        email: String(customer.email || ""),
        planName: String(customer.planName || "Fiber Broadband"),
      },
    };
  }
);

/**
 * Submits a customer service ticket into the existing `service_tickets` collection.
 * Strictly ignores any browser-supplied customerId/name/mobile and derives them from the verified QR + Phone Auth customer doc.
 */
export const submitCustomerPortalTicket = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "submit_ticket"), 12);

    const payload = (request.data || {}) as Record<string, unknown>;
    const { customerDocId, customer, authUid } = await verifyCustomerOwnershipForRequest(db, request, payload.qt);

    const category = normalizePortalCategory(payload.category);
    if (!category) {
      throw new HttpsError("invalid-argument", "Please select a valid complaint category.");
    }

    const description = String(payload.description || "").trim().slice(0, 1200);
    if (description.length < 3) {
      throw new HttpsError("invalid-argument", "Please describe your issue (at least 3 characters).");
    }

    const address = String(payload.address || customer.address || "").trim().slice(0, 250);
    if (address.length < 2) {
      throw new HttpsError("invalid-argument", "Please enter your service address.");
    }

    const serviceId = String(payload.serviceId || customer.serviceId || customer.customerCode || "")
      .trim()
      .slice(0, 80);

    const sanitizedPhotos = sanitizePhotoDataUrls(payload.photoUploads);
    const ticketRef = db.collection("service_tickets").doc();
    const year = new Date().getFullYear();
    const counterRef = db.collection("app_settings").doc("ticket_counter");

    const { ticketNumber } = await db.runTransaction(async (tx) => {
      const counterSnap = await tx.get(counterRef);
      const nextNum = counterSnap.exists ? Number(counterSnap.data()?.nextNumber || 0) + 1 : 1;
      tx.set(
        counterRef,
        {
          nextNumber: nextNum,
          updatedBy: authUid,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      const formatted = `HEN-${year}-${String(nextNum).padStart(5, "0")}`;
      return { ticketNumber: formatted };
    });

    const customerId = String(customer.customerId || customer.customerCode || customerDocId).slice(0, 60);
    const customerName = String(customer.name || "Customer").slice(0, 100);
    const customerMobile = String(normalizeIndianPhone(customer.mobile || customer.phone || "") || customer.mobile || customer.phone || "").slice(0, 24);
    const rawEmail = normalizeEmailAddress(customer.email);
    const customerEmail = isValidEmailAddress(rawEmail) ? rawEmail : "";

    const photoUrls: string[] = [];
    for (let i = 0; i < sanitizedPhotos.length; i++) {
      const photoRef = ticketRef.collection("portal_photos").doc(`photo_${i + 1}`);
      await photoRef.set({
        ticketId: ticketRef.id,
        ticketNumber,
        customerUid: authUid,
        mimeType: sanitizedPhotos[i].mimeType,
        dataUrl: sanitizedPhotos[i].dataUrl,
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      photoUrls.push(`portal_photo/${photoRef.id}`);
    }

    const priority = category === "Fiber Cable Damage" ? "HIGH" : "NORMAL";
    const nowMs = Date.now();

    await ticketRef.set({
      ticketNumber,
      customerUid: authUid,
      customerId,
      customerName,
      customerMobile,
      customerEmail,
      serviceId,
      address,
      category,
      description,
      photoUri1: "",
      photoUri2: "",
      photoUrls,
      beforePhotoUri1: "",
      beforePhotoUri2: "",
      latitude: 0.0,
      longitude: 0.0,
      preferredAppointmentTime: "As soon as possible",
      assignedStaffUid: "",
      assignedStaffName: "",
      priority,
      status: "OPEN",
      resolutionRemarks: "",
      aiCallConsent: Boolean(customer.aiCallConsent ?? true),
      aiOptOut: Boolean(customer.aiOptOut ?? false),
      aiConfirmationStatus: customer.aiOptOut ? "OPTED_OUT" : "PENDING",
      arrivalNotified: false,
      dailyWorkPhotoUris: [],
      dailyWorkLogs: [],
      dailyWorkNotes: "",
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
      railwireTicketId: "",
      railwireSyncStatus: "NOT_CONNECTED",
      railwireLastSyncMs: 0,
      railwireError: "",
      sourceChannel: "CUSTOMER_QR_PORTAL",
      whatsappSenderPhone: "",
      whatsappMessageId: "",
      senderEmail: "",
      emailSubject: "",
      emailMessageId: "",
      createdBy: authUid,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    await db.collection("customer_notifications").add({
      targetUid: "ADMIN_BROADCAST",
      targetRole: "ADMIN",
      ticketId: ticketRef.id,
      ticketNumber,
      title: `New Customer QR Ticket (${ticketNumber})`,
      message: `${customerName} raised ${category} via Customer QR Portal (${address}).`,
      type: "TICKET_NEW",
      read: false,
      createdBy: "CLOUD_FUNCTION",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    logger.info("Customer QR Portal ticket created", {
      ticketDocId: ticketRef.id,
      ticketNumber,
      customerId,
    });

    return {
      ok: true,
      ticketDocId: ticketRef.id,
      ticketId: ticketNumber,
      ticketNumber,
      status: "OPEN",
      createdAtMs: nowMs,
    };
  }
);

/**
 * Returns ONLY the verified customer's own service tickets with normalized Customer Portal statuses.
 */
export const getCustomerPortalTickets = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    const payload = (request.data || {}) as Record<string, unknown>;
    const { customerDocId, customer, authUid } = await verifyCustomerOwnershipForRequest(db, request, payload.qt);
    const customerId = String(customer.customerId || customer.customerCode || customerDocId);

    const byUidSnap = await db
      .collection("service_tickets")
      .where("customerUid", "==", authUid)
      .limit(100)
      .get();

    const byCustomerIdSnap = customerId
      ? await db
          .collection("service_tickets")
          .where("customerId", "==", customerId)
          .limit(100)
          .get()
      : null;

    const merged = new Map<string, FirebaseFirestore.QueryDocumentSnapshot>();
    for (const d of byUidSnap.docs) {
      merged.set(d.id, d);
    }
    if (byCustomerIdSnap) {
      for (const d of byCustomerIdSnap.docs) {
        const data = d.data();
        const mobileMatches = phonesMatch(data.customerMobile || "", customer.mobile || customer.phone || "");
        if (String(data.customerUid || "") === authUid || mobileMatches) {
          merged.set(d.id, d);
        }
      }
    }

    const inspectTicketId = String(payload.includePhotosForTicketId || "").trim();
    const tickets = [...merged.values()]
      .map((docSnap) => {
        const t = docSnap.data();
        const createdAtMs =
          typeof t.createdAt?.toMillis === "function" ? t.createdAt.toMillis() : Number(t.createdAtMs || 0);
        const updatedAtMs =
          typeof t.updatedAt?.toMillis === "function" ? t.updatedAt.toMillis() : Number(t.updatedAtMs || createdAtMs);
        return {
          docId: docSnap.id,
          ticketId: String(t.ticketNumber || docSnap.id),
          ticketNumber: String(t.ticketNumber || docSnap.id),
          serviceId: String(t.serviceId || customer.serviceId || ""),
          category: String(t.category || "Other"),
          description: String(t.description || ""),
          address: String(t.address || ""),
          status: mapInternalStatusToPortalStatus(t.status, t.assignedStaffUid),
          rawStatus: String(t.status || "OPEN"),
          assignedEmployee: String(t.assignedStaffName || ""),
          resolutionRemarks: String(t.resolutionRemarks || t.completionNotes || ""),
          photoUrls: Array.isArray(t.photoUrls) ? t.photoUrls : [],
          createdAtMs,
          updatedAtMs,
        };
      })
      .sort((a, b) => b.createdAtMs - a.createdAtMs);

    let photos: Array<{ id: string; dataUrl: string }> = [];
    if (inspectTicketId && merged.has(inspectTicketId)) {
      const photosSnap = await db
        .collection("service_tickets")
        .doc(inspectTicketId)
        .collection("portal_photos")
        .limit(4)
        .get();
      photos = photosSnap.docs.map((p) => ({
        id: p.id,
        dataUrl: String(p.data()?.dataUrl || ""),
      }));
    }

    return { ok: true, tickets, photos };
  }
);
