import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as logger from "firebase-functions/logger";
import { HttpsError, onCall, CallableRequest } from "firebase-functions/v2/https";
import { DATABASE_ID } from "./railwireSync";
import {
  CUSTOMER_PORTAL_BASE_URL,
  buildCustomerPortalQrUrl,
  buildCustomerStatusCheckQrUrl,
  buildPhoneLookupCandidates,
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
  normalizePortalPriority,
  parseMandatoryGpsCoordinates,
  phonesMatch,
  sanitizePhotoDataUrls,
  sanitizeStoragePhotoUrls,
} from "./customerPortalCore";

const ADMIN_BOOTSTRAP_EMAIL = "admin@anamnetworks.com";

function getDb(): admin.firestore.Firestore {
  return getFirestore(admin.app(), DATABASE_ID);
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
  const email = String(request.auth.token.email || "").trim().toLowerCase();
  if (email === ADMIN_BOOTSTRAP_EMAIL) {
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

async function verifyCustomerPhoneOwnershipForRequest(
  db: admin.firestore.Firestore,
  request: CallableRequest<unknown>
): Promise<{ customerDocId: string; customer: FirebaseFirestore.DocumentData; authUid: string; authPhone: string }> {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Please verify your mobile OTP before accessing your portal.");
  }
  const authUid = request.auth.uid;
  const authPhone = String(request.auth.token.phone_number || "").trim();
  if (!authPhone) {
    throw new HttpsError("permission-denied", "Phone OTP authentication is required for the Customer Portal.");
  }

  const candidates = buildPhoneLookupCandidates(authPhone);
  let matchedSnap: FirebaseFirestore.DocumentSnapshot | null = null;

  const byUidSnap = await db.collection("customers").where("userId", "==", authUid).limit(1).get();
  if (!byUidSnap.empty) {
    matchedSnap = byUidSnap.docs[0];
  }

  if (!matchedSnap && candidates.length > 0) {
    const byMobileSnap = await db.collection("customers").where("mobile", "in", candidates).limit(5).get();
    matchedSnap = byMobileSnap.docs.find((d) => phonesMatch(d.data()?.mobile || d.data()?.phone || "", authPhone)) || null;
  }

  if (!matchedSnap && candidates.length > 0) {
    const byPhoneSnap = await db.collection("customers").where("phone", "in", candidates).limit(5).get();
    matchedSnap = byPhoneSnap.docs.find((d) => phonesMatch(d.data()?.mobile || d.data()?.phone || "", authPhone)) || null;
  }

  if (matchedSnap?.exists) {
    const data = matchedSnap.data() || {};
    if (String(data.userId || "") !== authUid) {
      await db.collection("customers").doc(matchedSnap.id).update({
        userId: authUid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
    return { customerDocId: matchedSnap.id, customer: data, authUid, authPhone };
  }

  // Fallback for customers who previously raised tickets without an admin-issued QR pass
  if (candidates.length > 0) {
    const ticketSnap = await db
      .collection("service_tickets")
      .where("customerMobile", "in", candidates)
      .limit(5)
      .get();
    const matchingTicket = ticketSnap.docs
      .map((d) => d.data())
      .find((t) => phonesMatch(t.customerMobile || "", authPhone));
    if (matchingTicket) {
      return {
        customerDocId: authUid,
        customer: {
          customerId: String(matchingTicket.customerId || `HEN-MOB-${authUid.slice(0, 6).toUpperCase()}`),
          name: String(matchingTicket.customerName || "Customer"),
          mobile: normalizeIndianPhone(authPhone) || authPhone,
          serviceId: String(matchingTicket.serviceId || ""),
          address: String(matchingTicket.address || ""),
          planName: "Fiber Broadband",
        },
        authUid,
        authPhone,
      };
    }
  }

  return {
    customerDocId: authUid,
    customer: {
      customerId: `HEN-MOB-${authUid.slice(0, 6).toUpperCase()}`,
      name: "Highway Eye Customer",
      mobile: normalizeIndianPhone(authPhone) || authPhone,
      serviceId: "",
      address: "",
      planName: "Fiber Broadband",
    },
    authUid,
    authPhone,
  };
}

async function verifyCustomerEmailOwnershipForTicket(
  db: admin.firestore.Firestore,
  request: CallableRequest<unknown>,
  payload: Record<string, unknown>
): Promise<{
  customerDocId: string;
  customer: FirebaseFirestore.DocumentData;
  authUid: string;
  authPhone: string;
  verifiedEmail: string;
  sourceChannel: "WEB_PORTAL";
}> {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Please sign in before raising a support ticket.");
  }
  const authUid = request.auth.uid;
  const rawTokenEmail = String(request.auth.token.email || "").trim().toLowerCase().slice(0, 150);
  if (!rawTokenEmail) {
    throw new HttpsError("permission-denied", "A verified email or mobile OTP session is required to raise a ticket.");
  }
  const verifiedEmail = request.auth.token.email_verified === true ? rawTokenEmail : "";

  const rawName = String(payload.customerName || request.auth.token.name || "").trim().slice(0, 100);
  const rawMobile = String(payload.customerMobile || "").trim().slice(0, 24);
  const normalizedMobile = normalizeIndianPhone(rawMobile) || rawMobile.replace(/[^\d+\s-]/g, "").slice(0, 24);

  const byUidSnap = await db.collection("customers").where("userId", "==", authUid).limit(1).get();
  if (!byUidSnap.empty) {
    const matched = byUidSnap.docs[0];
    const data = matched.data() || {};
    return {
      customerDocId: matched.id,
      customer: {
        ...data,
        customerId: String(data.customerId || data.customerCode || `HEN-GM-${authUid.slice(0, 6).toUpperCase()}`),
        name: rawName.length >= 2 ? rawName : String(data.name || rawTokenEmail.split("@")[0] || "Customer").slice(0, 100),
        mobile: normalizedMobile || String(data.mobile || data.phone || "").slice(0, 24),
      },
      authUid,
      authPhone: "",
      verifiedEmail,
      sourceChannel: "WEB_PORTAL",
    };
  }

  return {
    customerDocId: authUid,
    customer: {
      customerId: `HEN-GM-${authUid.slice(0, 6).toUpperCase()}`,
      name: rawName.length >= 2 ? rawName : String(rawTokenEmail.split("@")[0] || "Customer").slice(0, 100),
      mobile: normalizedMobile,
      serviceId: String(payload.serviceId || "").trim().slice(0, 80),
      address: String(payload.address || "").trim().slice(0, 250),
      planName: "Web Portal Customer",
    },
    authUid,
    authPhone: "",
    verifiedEmail,
    sourceChannel: "WEB_PORTAL",
  };
}

async function verifyCustomerSessionOwnership(
  db: admin.firestore.Firestore,
  request: CallableRequest<unknown>,
  rawToken: unknown
): Promise<{ customerDocId: string; customer: FirebaseFirestore.DocumentData; authUid: string; authPhone: string }> {
  const cleanToken = String(rawToken || "").trim();
  if (cleanToken) {
    return verifyCustomerOwnershipForRequest(db, request, cleanToken);
  }
  return verifyCustomerPhoneOwnershipForRequest(db, request);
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
        statusQrUrl: buildCustomerStatusCheckQrUrl(rawToken, undefined, CUSTOMER_PORTAL_BASE_URL),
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
        statusQrUrl: buildCustomerStatusCheckQrUrl(rawToken, undefined, CUSTOMER_PORTAL_BASE_URL),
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
 * Validates a customer's mobile number (and optional Ticket ID) for universal Web Ticket / Ticket Status Check QR
 * before triggering Firebase Phone Auth OTP. Never leaks raw customer/ticket PII prior to OTP verification.
 */
export const verifyCustomerPhoneLookup = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "phone_lookup"), 12);

    const payload = (request.data || {}) as Record<string, unknown>;
    const normalizedInput = normalizeIndianPhone(payload.mobileInput || payload.mobile);
    if (!normalizedInput) {
      throw new HttpsError("invalid-argument", "Please enter a valid 10-digit registered mobile number.");
    }

    const ticketIdInput = String(payload.ticketId || "").trim().toUpperCase().slice(0, 48);
    if (ticketIdInput) {
      const byNumSnap = await db
        .collection("service_tickets")
        .where("ticketNumber", "==", ticketIdInput)
        .limit(1)
        .get();
      if (!byNumSnap.empty) {
        const ticketData = byNumSnap.docs[0].data() || {};
        if (!phonesMatch(ticketData.customerMobile || "", normalizedInput)) {
          throw new HttpsError(
            "permission-denied",
            "The mobile number you entered does not match the registered mobile for that Ticket ID."
          );
        }
      }
    }

    const candidates = buildPhoneLookupCandidates(normalizedInput);
    let maskedName = "Highway Eye Customer";
    if (candidates.length > 0) {
      const custSnap = await db.collection("customers").where("mobile", "in", candidates).limit(3).get();
      const matchedCust = custSnap.docs.find((d) => phonesMatch(d.data()?.mobile || d.data()?.phone || "", normalizedInput));
      if (matchedCust) {
        maskedName = maskCustomerName(matchedCust.data()?.name);
      } else {
        const tSnap = await db.collection("service_tickets").where("customerMobile", "in", candidates).limit(3).get();
        const matchedTicket = tSnap.docs.find((d) => phonesMatch(d.data()?.customerMobile || "", normalizedInput));
        if (matchedTicket) {
          maskedName = maskCustomerName(matchedTicket.data()?.customerName);
        }
      }
    }

    return {
      matched: true,
      e164Phone: normalizedInput,
      maskedMobile: maskPhoneNumber(normalizedInput),
      maskedName,
    };
  }
);

/**
 * Claims an authenticated Customer Portal session after Firebase Phone Auth OTP succeeds.
 * Works both for per-customer QR tokens (`qt`) and universal Web Ticket / Ticket Status Check OTP sessions.
 */
export const claimCustomerQrSession = onCall(
  { cors: true },
  async (request) => {
    assertOptionalAppCheck(request);
    const db = getDb();
    await consumeRateLimit(db, getClientBucketSuffix(request, "claim_qr"), 20);

    const payload = (request.data || {}) as Record<string, unknown>;
    const { customerDocId, customer } = await verifyCustomerSessionOwnership(db, request, payload.qt);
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
        planName: String(customer.planName || "Fiber Broadband"),
      },
    };
  }
);

/**
 * Submits a customer service ticket into the existing `service_tickets` collection.
 * Strictly ignores any browser-supplied customerId/name/mobile and derives them from the verified QR / Phone Auth customer doc.
 */
export const submitCustomerPortalTicket = onCall(
  { cors: true },
  async (request) => {
    try {
      assertOptionalAppCheck(request);
      const db = getDb();
      await consumeRateLimit(db, getClientBucketSuffix(request, "submit_ticket"), 12);

    const payload = (request.data || {}) as Record<string, unknown>;
    const cleanQrToken = String(payload.qt || "").trim();
    const hasPhoneClaim = Boolean(String(request.auth?.token.phone_number || "").trim());
    const hasEmailClaim = Boolean(String(request.auth?.token.email || "").trim());
    const isWebEmailFallback = !cleanQrToken && !hasPhoneClaim && hasEmailClaim;

    const session = isWebEmailFallback
      ? await verifyCustomerEmailOwnershipForTicket(db, request, payload)
      : {
          ...(await verifyCustomerSessionOwnership(db, request, cleanQrToken)),
          verifiedEmail: "",
          sourceChannel: "CUSTOMER_QR_PORTAL" as const,
        };
    const { customerDocId, customer, authUid, verifiedEmail, sourceChannel } = session;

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

    const coords = parseMandatoryGpsCoordinates(payload.latitude, payload.longitude);
    if (!coords) {
      throw new HttpsError("invalid-argument", "Live GPS location is mandatory to raise a ticket.");
    }

    const candidateCustomerId = String(customer.customerId || customer.customerCode || customerDocId).trim().slice(0, 60);
    const candidateMobile = String(normalizeIndianPhone(customer.mobile || customer.phone || "") || customer.mobile || customer.phone || "").trim();
    const candidatePhoneList = buildPhoneLookupCandidates(candidateMobile);
    const closedStatuses = new Set(["CLOSED", "COMPLETED", "RESOLVED"]);
    const existingDocs = new Map<string, FirebaseFirestore.DocumentData>();

    const byUidOpenSnap = await db.collection("service_tickets").where("customerUid", "==", authUid).limit(50).get();
    for (const d of byUidOpenSnap.docs) existingDocs.set(d.id, d.data());

    if (candidateCustomerId && candidateCustomerId !== authUid) {
      const byCustIdOpenSnap = await db.collection("service_tickets").where("customerId", "==", candidateCustomerId).limit(50).get();
      for (const d of byCustIdOpenSnap.docs) existingDocs.set(d.id, d.data());
    }
    if (verifiedEmail) {
      const byEmailOpenSnap = await db.collection("service_tickets").where("customerEmail", "==", verifiedEmail).limit(50).get();
      for (const d of byEmailOpenSnap.docs) existingDocs.set(d.id, d.data());
    }
    if (candidatePhoneList.length > 0) {
      const byMobileOpenSnap = await db.collection("service_tickets").where("customerMobile", "in", candidatePhoneList).limit(50).get();
      for (const d of byMobileOpenSnap.docs) {
        const data = d.data();
        if (phonesMatch(data.customerMobile || "", candidateMobile)) {
          existingDocs.set(d.id, data);
        }
      }
    }
    for (const [docId, data] of existingDocs.entries()) {
      const st = String(data.status || "OPEN").trim().toUpperCase();
      if (!closedStatuses.has(st)) {
        const existingNum = String(data.ticketNumber || docId);
        throw new HttpsError(
          "failed-precondition",
          `One ID can raise only 1 open ticket at a time. Ticket ${existingNum} (${st}) is still open. Please wait until it is closed before raising a new ticket.`
        );
      }
    }

    const sanitizedStorageUrls = sanitizeStoragePhotoUrls(payload.photoUrls);
    const sanitizedPhotos = sanitizedStorageUrls.length >= 2
      ? []
      : sanitizePhotoDataUrls(payload.photoUploads).slice(0, 2 - sanitizedStorageUrls.length);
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

    const photoUrls: string[] = [...sanitizedStorageUrls];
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

    const priority = normalizePortalPriority(payload.priority);
    const preferredAppointmentTime = String(payload.preferredAppointmentTime || "").trim().slice(0, 80) || "As soon as possible";
    const nowMs = Date.now();
    const navUrl = `https://www.google.com/maps/dir/?api=1&destination=${coords.latitude},${coords.longitude}`;
    const gpsSummary = `GPS: ${coords.latitude}, ${coords.longitude}`;

    await ticketRef.set({
      ticketNumber,
      customerUid: authUid,
      customerId,
      customerName,
      customerMobile,
      customerEmail: verifiedEmail,
      serviceId,
      address,
      category,
      description,
      photoUri1: String(photoUrls[0] || "").slice(0, 500),
      photoUri2: String(photoUrls[1] || "").slice(0, 500),
      photoUrls,
      beforePhotoUri1: "",
      beforePhotoUri2: "",
      latitude: coords.latitude,
      longitude: coords.longitude,
      preferredAppointmentTime,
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
      sourceChannel,
      whatsappSenderPhone: "",
      whatsappMessageId: "",
      senderEmail: verifiedEmail,
      emailSubject: "",
      emailMessageId: "",
      createdBy: authUid,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    const urgentPrefix = priority === "URGENT" ? "[URGENT] " : "";
    await db.collection("customer_notifications").add({
      targetUid: "ADMIN_BROADCAST",
      targetRole: "ADMIN",
      ticketId: ticketRef.id,
      ticketNumber,
      title: `${urgentPrefix}New Customer Ticket (${ticketNumber})`,
      message: `${customerName} raised ${category} (${priority}) (${address}) • Tech Reaching: ${preferredAppointmentTime} • ${gpsSummary} • Nav: ${navUrl}`.slice(0, 500),
      type: "TICKET_NEW",
      read: false,
      createdBy: "CLOUD_FUNCTION",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    await db.collection("customer_notifications").add({
      targetUid: "STAFF_BROADCAST",
      targetRole: "STAFF",
      ticketId: ticketRef.id,
      ticketNumber,
      title: `${urgentPrefix}Navigate Customer ${ticketNumber} (${category})`.slice(0, 120),
      message: `${customerName} • ${address} • Tech Reaching: ${preferredAppointmentTime} • Priority: ${priority} • ${gpsSummary} • Navigate: ${navUrl}`.slice(0, 500),
      type: "TICKET_AVAILABLE",
      read: false,
      createdBy: "CLOUD_FUNCTION",
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    if (sourceChannel === "WEB_PORTAL") {
      await db.collection("customer_notifications").add({
        targetUid: authUid,
        targetRole: "CUSTOMER",
        ticketId: ticketRef.id,
        ticketNumber,
        title: `Ticket Raised (${ticketNumber})`.slice(0, 120),
        message: `Your ${category} ticket (${priority}) has been raised. Expected reach: ${preferredAppointmentTime}.`.slice(0, 500),
        type: "TICKET_RAISED_CONFIRM",
        read: false,
        createdBy: "CLOUD_FUNCTION",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }

    logger.info("Customer Portal ticket created", {
      ticketDocId: ticketRef.id,
      ticketNumber,
      customerId,
      sourceChannel,
      priority,
      preferredAppointmentTime,
      latitude: coords.latitude,
      longitude: coords.longitude,
    });

    return {
      ok: true,
      ticketDocId: ticketRef.id,
      ticketId: ticketNumber,
      ticketNumber,
      priority,
      preferredAppointmentTime,
      latitude: coords.latitude,
      longitude: coords.longitude,
      status: "OPEN",
      createdAtMs: nowMs,
    };
    } catch (err) {
      if (err instanceof HttpsError) {
        throw err;
      }
      logger.error("submitCustomerPortalTicket unexpected error", err);
      throw new HttpsError(
        "internal",
        "Unable to save your ticket on the server right now. Please try again or contact support on WhatsApp (7897898257)."
      );
    }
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
    const { customerDocId, customer, authUid, authPhone } = await verifyCustomerSessionOwnership(db, request, payload.qt);
    const customerId = String(customer.customerId || customer.customerCode || customerDocId);
    const phoneCandidates = buildPhoneLookupCandidates(customer.mobile || customer.phone || authPhone);

    const byUidSnap = await db
      .collection("service_tickets")
      .where("customerUid", "==", authUid)
      .limit(100)
      .get();

    const byCustomerIdSnap = customerId && customerId !== authUid
      ? await db
          .collection("service_tickets")
          .where("customerId", "==", customerId)
          .limit(100)
          .get()
      : null;

    const byMobileSnap = phoneCandidates.length > 0
      ? await db
          .collection("service_tickets")
          .where("customerMobile", "in", phoneCandidates)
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
        const mobileMatches = phonesMatch(data.customerMobile || "", customer.mobile || customer.phone || authPhone);
        if (String(data.customerUid || "") === authUid || mobileMatches) {
          merged.set(d.id, d);
        }
      }
    }
    if (byMobileSnap) {
      for (const d of byMobileSnap.docs) {
        const data = d.data();
        if (phonesMatch(data.customerMobile || "", authPhone)) {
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
          priority: String(t.priority || "MEDIUM").toUpperCase(),
          status: mapInternalStatusToPortalStatus(t.status, t.assignedStaffUid),
          rawStatus: String(t.status || "OPEN"),
          preferredAppointmentTime: String(t.preferredAppointmentTime || ""),
          assignedEmployee: String(t.assignedStaffName || ""),
          resolutionRemarks: String(t.resolutionRemarks || t.completionNotes || ""),
          latitude: Number(t.latitude || 0),
          longitude: Number(t.longitude || 0),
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
