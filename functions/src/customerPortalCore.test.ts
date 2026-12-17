import test from "node:test";
import assert from "node:assert/strict";
import {
  CUSTOMER_PORTAL_BASE_URL,
  PORTAL_COMPLAINT_CATEGORIES,
  buildCustomerPortalQrUrl,
  buildCustomerStatusCheckQrUrl,
  buildPhoneLookupCandidates,
  evaluateRateLimit,
  generateQrTokenAndHash,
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
} from "./customerPortalCore.ts";

test("QR token generation produces opaque token and distinct SHA-256 hash", () => {
  const pair1 = generateQrTokenAndHash();
  const pair2 = generateQrTokenAndHash();

  assert.equal(isValidRawQrTokenFormat(pair1.rawToken), true);
  assert.equal(pair1.qrTokenHash.length, 64);
  assert.equal(pair1.qrTokenHash, hashQrToken(pair1.rawToken));
  assert.notEqual(pair1.rawToken, pair2.rawToken);
  assert.notEqual(pair1.qrTokenHash, pair2.qrTokenHash);
  assert.equal(pair1.qrTokenHash.includes(pair1.rawToken), false);
});

test("QR URL builder targets Customer QR Portal and Status Check QR without PII", () => {
  const { rawToken } = generateQrTokenAndHash();
  const url = buildCustomerPortalQrUrl(rawToken);
  assert.equal(url.startsWith(`${CUSTOMER_PORTAL_BASE_URL}?qt=`), true);
  assert.equal(url.includes(rawToken), true);

  const statusWithToken = buildCustomerStatusCheckQrUrl(rawToken);
  assert.equal(statusWithToken.includes(`qt=${rawToken}`), true);
  assert.equal(statusWithToken.includes("view=status"), true);

  const universalStatus = buildCustomerStatusCheckQrUrl("", "HEN-2026-00012");
  assert.equal(universalStatus, `${CUSTOMER_PORTAL_BASE_URL}?view=status&tid=HEN-2026-00012`);

  const candidates = buildPhoneLookupCandidates("+91 98765 43210");
  assert.equal(candidates.includes("+919876543210"), true);
  assert.equal(candidates.includes("9876543210"), true);
});

test("Phone normalization, matching, and masking", () => {
  assert.equal(normalizeIndianPhone("9876543210"), "+919876543210");
  assert.equal(normalizeIndianPhone("09876543210"), "+919876543210");
  assert.equal(normalizeIndianPhone("+91 98765-43210"), "+919876543210");
  assert.equal(phonesMatch("9876543210", "+919876543210"), true);
  assert.equal(phonesMatch("9876543210", "+919876500000"), false);
  assert.equal(maskPhoneNumber("+919876543210"), "+91 ******3210");
  assert.equal(maskCustomerName("Ramesh Sharma"), "Ra**** Sh****");
});

test("Portal category validation supports highlighted and standard categories", () => {
  assert.equal(PORTAL_COMPLAINT_CATEGORIES.length, 12);
  for (const cat of PORTAL_COMPLAINT_CATEGORIES) {
    assert.equal(normalizePortalCategory(cat), cat);
  }
  assert.equal(normalizePortalCategory("new cctv installation"), "New CCTV Installation");
  assert.equal(normalizePortalCategory("new internet connection"), "New Internet Connection");
  assert.equal(normalizePortalCategory("site visit & maintenance"), "Site Visit & Maintenance");
  assert.equal(normalizePortalCategory("cameras problem"), "Cameras Problem");
  assert.equal(normalizePortalCategory("internet problem"), "Internet Problem");
  assert.equal(normalizePortalCategory("wifi problem"), "Wi-Fi Problem");
  assert.equal(normalizePortalCategory("frequent disconnection"), "Frequent Disconnection");
  assert.equal(normalizePortalCategory("fiber cable damage"), "Fiber Cable Damage");
  assert.equal(normalizePortalCategory(""), null);
});

test("Mandatory GPS coordinate validation rejects missing or zero coordinates", () => {
  assert.equal(parseMandatoryGpsCoordinates(0, 0), null);
  assert.equal(parseMandatoryGpsCoordinates("", ""), null);
  assert.equal(parseMandatoryGpsCoordinates(95, 77), null);
  assert.deepEqual(parseMandatoryGpsCoordinates(28.6139123, 77.2090123), {
    latitude: 28.613912,
    longitude: 77.209012,
  });
});

test("Portal ticket status normalizes internal workflow statuses cleanly", () => {
  assert.equal(mapInternalStatusToPortalStatus("OPEN", ""), "OPEN");
  assert.equal(mapInternalStatusToPortalStatus("NEW", ""), "OPEN");
  assert.equal(mapInternalStatusToPortalStatus("AVAILABLE", ""), "OPEN");
  assert.equal(mapInternalStatusToPortalStatus("ASSIGNED", "staff_1"), "ASSIGNED");
  assert.equal(mapInternalStatusToPortalStatus("TECH_EN_ROUTE", "staff_1"), "IN PROGRESS");
  assert.equal(mapInternalStatusToPortalStatus("IN_PROGRESS", "staff_1"), "IN PROGRESS");
  assert.equal(mapInternalStatusToPortalStatus("PARTIALLY_COMPLETED", "staff_1"), "IN PROGRESS");
  assert.equal(mapInternalStatusToPortalStatus("COMPLETED_PENDING_APPROVAL", "staff_1"), "COMPLETED");
  assert.equal(mapInternalStatusToPortalStatus("COMPLETED", "staff_1"), "COMPLETED");
  assert.equal(mapInternalStatusToPortalStatus("CLOSED", "staff_1"), "CLOSED");
});

test("Rate limiter blocks repeated brute-force QR verification attempts and resets after block", () => {
  let state: { count: number; windowStartMs: number; blockedUntilMs: number } | null = null;
  const start = 1_700_000_000_000;
  for (let i = 0; i < 3; i++) {
    const res = evaluateRateLimit(state, start + i * 1000, 3, 60_000, 120_000);
    assert.equal(res.allowed, true);
    state = res.nextRecord;
  }
  const blocked = evaluateRateLimit(state, start + 4000, 3, 60_000, 120_000);
  assert.equal(blocked.allowed, false);
  assert.equal(blocked.retryAfterSec > 0, true);

  const afterCooldown = evaluateRateLimit(blocked.nextRecord, start + 200_000, 3, 60_000, 120_000);
  assert.equal(afterCooldown.allowed, true);
});

test("Optional photo upload sanitizer accepts up to 2 valid bounded image data URLs and rejects invalid payloads", () => {
  const validJpeg = "data:image/jpeg;base64,AAAA";
  const validPng = "data:image/png;base64,BBBB";
  const third = "data:image/webp;base64,CCCC";
  const invalidScript = "data:text/html;base64,PHNjcmlwdD4=";

  const res = sanitizePhotoDataUrls([invalidScript, validJpeg, validPng, third]);
  assert.equal(res.length, 2);
  assert.equal(res[0].mimeType, "image/jpeg");
  assert.equal(res[1].mimeType, "image/png");
});

test("Firebase Storage photo URL sanitizer validates complaint_photos bucket URLs and bounds to 2", () => {
  const valid1 =
    "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0087227699.firebasestorage.app/o/complaint_photos%2Fuid1%2F123_router.jpg?alt=media&token=abc";
  const valid2 =
    "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0087227699.firebasestorage.app/o/complaint_photos%2Fuid1%2F456_cable.jpg?alt=media&token=def";
  const third =
    "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0087227699.firebasestorage.app/o/complaint_photos%2Fuid1%2F789_extra.jpg?alt=media&token=ghi";
  const badHost = "https://evil.example.com/complaint_photos/x.jpg";
  const wrongBucket = "https://firebasestorage.googleapis.com/v0/b/other-app.appspot.com/o/complaint_photos%2Fa.jpg";

  const sanitized = sanitizeStoragePhotoUrls([badHost, wrongBucket, valid1, valid2, third]);
  assert.deepEqual(sanitized, [valid1, valid2]);
});

test("Portal ticket priority normalizes Low, Medium, High, and Urgent safely", () => {
  assert.equal(normalizePortalPriority("low"), "LOW");
  assert.equal(normalizePortalPriority("MEDIUM"), "MEDIUM");
  assert.equal(normalizePortalPriority("normal"), "MEDIUM");
  assert.equal(normalizePortalPriority("high"), "HIGH");
  assert.equal(normalizePortalPriority("urgent"), "URGENT");
  assert.equal(normalizePortalPriority("critical"), "URGENT");
  assert.equal(normalizePortalPriority(""), "MEDIUM");
});
