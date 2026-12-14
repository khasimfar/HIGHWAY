import test from "node:test";
import assert from "node:assert/strict";
import {
  CUSTOMER_PORTAL_BASE_URL,
  PORTAL_COMPLAINT_CATEGORIES,
  buildCustomerPortalQrUrl,
  evaluateRateLimit,
  generateQrTokenAndHash,
  hashQrToken,
  isValidRawQrTokenFormat,
  mapInternalStatusToPortalStatus,
  maskCustomerName,
  maskPhoneNumber,
  normalizeIndianPhone,
  normalizePortalCategory,
  phonesMatch,
  sanitizePhotoDataUrls,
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

test("QR URL builder targets Customer QR Portal without PII", () => {
  const { rawToken } = generateQrTokenAndHash();
  const url = buildCustomerPortalQrUrl(rawToken);
  assert.equal(url.startsWith(`${CUSTOMER_PORTAL_BASE_URL}?qt=`), true);
  assert.equal(url.includes(rawToken), true);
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

test("Portal category validation supports all 7 required categories", () => {
  assert.equal(PORTAL_COMPLAINT_CATEGORIES.length, 7);
  for (const cat of PORTAL_COMPLAINT_CATEGORIES) {
    assert.equal(normalizePortalCategory(cat), cat);
  }
  assert.equal(normalizePortalCategory("wifi problem"), "Wi-Fi Problem");
  assert.equal(normalizePortalCategory("frequent disconnection"), "Frequent Disconnection");
  assert.equal(normalizePortalCategory("fiber cable damage"), "Fiber Cable Damage");
  assert.equal(normalizePortalCategory(""), null);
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
