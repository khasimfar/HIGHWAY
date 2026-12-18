const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";

const ADMIN_UID = "admin_uid_001";
const ADMIN_EMAIL = "admin@anamnetworks.com";
const STAFF_UID = "staff_uid_002";
const STAFF_EMAIL = "tech1@gmail.com";
const GMAIL_AUTO_STAFF_UID = "gmail_staff_uid_005";
const GMAIL_AUTO_STAFF_EMAIL = "fieldtech@gmail.com";
const CUSTOMER_UID = "cust_uid_003";
const CUSTOMER_EMAIL = "customer@gmail.com";
const OTHER_UID = "other_uid_004";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast() {
  return new Date(Date.now() - 2000);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ADMIN_UID).get());
  await assertFails(unauthDb.collection("tickets").get());
  await assertFails(unauthDb.collection("attendance").get());
  await assertFails(
    unauthDb.collection("users").doc("hacker").set({
      userId: "hacker",
      name: "Hacker",
      email: "hacker@example.com",
      phone: "",
      role: "ADMIN",
      active: true,
      employeeId: "ADM-999",
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
});

test("Email spoofing & privilege escalation: unverified admin email or self-assigned STAFF/ADMIN fails", async () => {
  const spoofAdminDb = testEnv
    .authenticatedContext("spoof_1", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();
  await assertFails(
    spoofAdminDb.collection("users").doc("spoof_1").set({
      userId: "spoof_1",
      name: "Spoof",
      email: ADMIN_EMAIL,
      phone: "",
      role: "ADMIN",
      active: true,
      employeeId: "ADM-1",
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
  await assertFails(spoofAdminDb.collection("users").get());

  // Regular verified Gmail user trying to self-register as ADMIN must fail
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, {
      email: CUSTOMER_EMAIL,
      email_verified: true,
    })
    .firestore();
  await assertFails(
    custDb.collection("users").doc(CUSTOMER_UID).set({
      userId: CUSTOMER_UID,
      name: "Fake Admin",
      email: CUSTOMER_EMAIL,
      phone: "",
      role: "ADMIN",
      active: true,
      employeeId: "ADM-999",
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
});

test("Admin login, Staff pre-registration, Staff activation, and Customer self-registration succeed", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  const ts = nowPast();
  // 1. Primary admin profile creation
  await assertSucceeds(
    adminDb.collection("users").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      name: "Anam Admin",
      email: ADMIN_EMAIL,
      phone: "9999999999",
      role: "ADMIN",
      active: true,
      employeeId: "ADM-001",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. Admin pre-authorizes Staff in staff_registry
  await assertSucceeds(
    adminDb.collection("staff_registry").doc(STAFF_EMAIL).set({
      email: STAFF_EMAIL,
      name: "Ravi Kumar",
      phone: "9876543210",
      employeeId: "EMP-101",
      department: "Fiber Splicing",
      active: true,
      claimedUid: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 3. Staff reads own registry entry, creates STAFF profile, and claims registry doc
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, {
      email: STAFF_EMAIL,
      email_verified: true,
    })
    .firestore();
  await assertSucceeds(staffDb.collection("staff_registry").doc(STAFF_EMAIL).get());
  // Staff cannot list entire staff_registry (PII protection)
  await assertFails(staffDb.collection("staff_registry").get());

  await assertSucceeds(
    staffDb.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("staff_registry").doc(STAFF_EMAIL).update({
      claimedUid: STAFF_UID,
      updatedAt: nowPast(),
    })
  );

  // Staff cannot escalate own role or change employeeId
  await assertFails(
    staffDb.collection("users").doc(STAFF_UID).update({
      role: "ADMIN",
      updatedAt: nowPast(),
    })
  );

  // 4. Unauthorized @gmail.com user CANNOT self-register as STAFF without Admin authorization in staff_registry
  const gmailAutoDb = testEnv
    .authenticatedContext(GMAIL_AUTO_STAFF_UID, {
      email: GMAIL_AUTO_STAFF_EMAIL,
      email_verified: true,
    })
    .firestore();
  await assertFails(
    gmailAutoDb.collection("users").doc(GMAIL_AUTO_STAFF_UID).set({
      userId: GMAIL_AUTO_STAFF_UID,
      name: "Unauthorized Tech",
      email: GMAIL_AUTO_STAFF_EMAIL,
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-GMAIL",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Admin cannot register a non-@gmail.com email as Staff
  await assertFails(
    adminDb.collection("staff_registry").doc("outsider@yahoo.com").set({
      email: "outsider@yahoo.com",
      name: "Non Gmail",
      phone: "",
      employeeId: "EMP-999",
      department: "Field",
      active: true,
      claimedUid: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 5. Gmail Customer self-registers as CUSTOMER
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, {
      email: CUSTOMER_EMAIL,
      email_verified: true,
    })
    .firestore();
  await assertSucceeds(
    custDb.collection("users").doc(CUSTOMER_UID).set({
      userId: CUSTOMER_UID,
      name: "Highway Plaza",
      email: CUSTOMER_EMAIL,
      phone: "",
      role: "CUSTOMER",
      active: true,
      employeeId: "CUS-CUST01",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Customer cannot read Admin or Staff profiles
  await assertFails(custDb.collection("users").doc(STAFF_UID).get());
  await assertFails(custDb.collection("users").get());

  // Non-admin cannot remove employees; Admin can remove staff_registry and user docs
  await assertFails(staffDb.collection("staff_registry").doc(STAFF_EMAIL).delete());
  await assertFails(custDb.collection("users").doc(STAFF_UID).delete());
  await assertSucceeds(adminDb.collection("staff_registry").doc(STAFF_EMAIL).delete());
  await assertSucceeds(adminDb.collection("users").doc(STAFF_UID).delete());
});

test("Attendance, Tickets, and Fiber Cuts enforce ownership, query filters, and terminal locking", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();
  const otherDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "other@gmail.com", email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Staff checks in and checks out
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_1").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-11-30",
      checkInTimeMs: 1796057000000,
      checkOutTimeMs: 0,
      checkInLat: 28.6139,
      checkInLng: 77.209,
      checkInAddress: "NH-44 Toll",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Camera verified",
      status: "CHECKED_IN",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Scoped query works; unfiltered query fails for staff
  await assertSucceeds(
    staffDb.collection("attendance").where("userId", "==", STAFF_UID).get()
  );
  await assertFails(staffDb.collection("attendance").get());

  // Check out succeeds once, then terminal lock blocks second checkout by staff
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_1").update({
      checkOutTimeMs: 1796060000000,
      checkOutLat: 28.62,
      checkOutLng: 77.21,
      checkOutAddress: "Depot",
      status: "CHECKED_OUT",
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    staffDb.collection("attendance").doc("att_1").update({
      checkOutAddress: "Tampered",
      status: "CHECKED_OUT",
      updatedAt: nowPast(),
    })
  );

  // Customer creates ticket; Admin assigns to Staff; Staff completes; terminal state locks further staff edits
  await assertSucceeds(
    custDb.collection("tickets").doc("tkt_1").set({
      customerId: CUSTOMER_UID,
      customerName: "Highway Plaza",
      employeeId: "",
      assigneeName: "",
      category: "FIBER_CUT",
      title: "Link Down KM 45",
      description: "LOS red on ONT",
      locationLabel: "NH-44 KM 45",
      latitude: 28.61,
      longitude: 77.21,
      priority: "CRITICAL",
      status: "PENDING",
      createdBy: CUSTOMER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("tickets").doc("tkt_1").update({
      employeeId: STAFF_UID,
      assigneeName: "Ravi Kumar",
      status: "IN_PROGRESS",
      updatedAt: nowPast(),
    })
  );

  await assertSucceeds(
    staffDb.collection("tickets").where("employeeId", "==", STAFF_UID).get()
  );
  await assertSucceeds(
    custDb.collection("tickets").where("customerId", "==", CUSTOMER_UID).get()
  );
  await assertFails(otherDb.collection("tickets").doc("tkt_1").get());

  // Assigned staff uploads Day 1 partial work photos & logs, setting status to PARTIALLY_COMPLETED
  await assertSucceeds(
    staffDb.collection("tickets").doc("tkt_1").update({
      status: "PARTIALLY_COMPLETED",
      dailyWorkPhotoUris: ["/files/day1_1.jpg", "/files/day1_2.jpg"],
      dailyWorkLogs: ["[2026-12-11 17:30] Ravi Kumar (PARTIALLY_COMPLETED): Trenching 400m done — 2 photo(s)"],
      updatedAt: nowPast(),
    })
  );
  // Unassigned user cannot upload daily work photos or mark ticket PARTIALLY_COMPLETED
  await assertFails(
    otherDb.collection("tickets").doc("tkt_1").update({
      status: "PARTIALLY_COMPLETED",
      dailyWorkPhotoUris: ["/files/spoof.jpg"],
      dailyWorkLogs: ["[Spoof]"],
      updatedAt: nowPast(),
    })
  );

  await assertSucceeds(
    staffDb.collection("tickets").doc("tkt_1").update({
      status: "COMPLETED",
      dailyWorkPhotoUris: ["/files/day1_1.jpg", "/files/day1_2.jpg", "/files/day2_1.jpg"],
      dailyWorkLogs: [
        "[2026-12-11 17:30] Ravi Kumar (PARTIALLY_COMPLETED): Trenching 400m done — 2 photo(s)",
        "[2026-12-12 11:00] Ravi Kumar (IN_PROGRESS): Splicing completed — 1 photo(s)"
      ],
      updatedAt: nowPast(),
    })
  );
  // Terminal state lock: staff cannot reopen completed ticket
  await assertFails(
    staffDb.collection("tickets").doc("tkt_1").update({
      status: "PENDING",
      updatedAt: nowPast(),
    })
  );

  // Unassigned PENDING ticket visible to all active staff and self-assignable
  await assertSucceeds(
    custDb.collection("tickets").doc("tkt_pool").set({
      customerId: CUSTOMER_UID,
      customerName: "NH44 Toll Plaza",
      employeeId: "",
      assigneeName: "",
      category: "ROUTER_ISSUE",
      title: "ONT Reboot Loop",
      description: "LOS blinking on router",
      locationLabel: "Toll Plaza KM 18",
      latitude: 28.62,
      longitude: 77.22,
      priority: "HIGH",
      status: "PENDING",
      photoUri1: "/files/p1.jpg",
      photoUri2: "/files/p2.jpg",
      completionPhotoUris: [],
      createdBy: CUSTOMER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("tickets").where("employeeId", "==", "").where("status", "==", "PENDING").get()
  );
  await assertSucceeds(
    staffDb.collection("tickets").doc("tkt_pool").update({
      employeeId: STAFF_UID,
      assigneeName: "Ravi Kumar",
      status: "IN_PROGRESS",
      updatedAt: nowPast(),
    })
  );

  // Shadow ghost field rejected
  await assertFails(
    staffDb.collection("fiber_cuts").doc("fc_1").set({
      technicianId: STAFF_UID,
      technicianName: "Ravi Kumar",
      customerName: "Highway Plaza",
      routeSection: "NH-44 KM 45",
      cableType: "24-Core Armored",
      coreColour: "Blue",
      numberOfCores: 24,
      numberOfJoints: 1,
      latitude: 28.61,
      longitude: 77.21,
      beforePhotoNote: "Cut photo",
      afterPhotoNote: "",
      status: "REPORTED",
      ghostAdminFlag: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid fiber cut report succeeds
  await assertSucceeds(
    staffDb.collection("fiber_cuts").doc("fc_1").set({
      technicianId: STAFF_UID,
      technicianName: "Ravi Kumar",
      customerName: "Highway Plaza",
      routeSection: "NH-44 KM 45",
      cableType: "24-Core Armored",
      coreColour: "Blue",
      numberOfCores: 24,
      numberOfJoints: 1,
      latitude: 28.61,
      longitude: 77.21,
      beforePhotoNote: "Cut photo",
      afterPhotoNote: "",
      status: "REPORTED",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(adminDb.collection("fiber_cuts").get());
});

test("Staff Expenses & UPI Config enforce strict ownership, no self-approval, pending-only receipt updates, and admin review", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const otherStaffDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "tech2@anamnetworks.com", email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(OTHER_UID).set({
      userId: OTHER_UID,
      name: "Amit Singh",
      email: "tech2@anamnetworks.com",
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-102",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Admin configures Company UPI settings; Staff can read, Staff & Customer cannot write
  await assertSucceeds(
    adminDb.collection("app_settings").doc("upi_config").set({
      companyUpiId: "highwayeye@okicici",
      payeeName: "HIGHWAY EYE NETWORK",
      defaultNote: "Field Expense",
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("app_settings").doc("upi_config").get());
  await assertFails(
    staffDb.collection("app_settings").doc("upi_config").set({
      companyUpiId: "evil@upi",
      payeeName: "Evil",
      defaultNote: "Hack",
      updatedBy: STAFF_UID,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("app_settings").doc("upi_config").get());

  // Staff cannot create pre-approved expense
  await assertFails(
    staffDb.collection("expense_records").doc("exp_bad").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      category: "PETROL",
      amount: 500,
      odometerKm: 1200,
      description: "Fuel refill",
      paymentMethod: "GOOGLE_PAY",
      upiPayeeId: "highwayeye@okicici",
      transactionReference: "HEN1234",
      upiStatus: "CLIENT_REPORTED_SUCCESS",
      billPhotoPath: "/files/bill.jpg",
      receiptUrl: "",
      expenseDate: "2026-11-30",
      submittedAt: ts,
      approvalStatus: "APPROVED",
      approvedBy: STAFF_UID,
      rejectionReason: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Staff creates valid PENDING expense
  await assertSucceeds(
    staffDb.collection("expense_records").doc("exp_1").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      category: "FIBER_CABLE_MATERIALS",
      amount: 1450.5,
      odometerKm: 0,
      description: "24F splice closure emergency",
      paymentMethod: "GOOGLE_PAY",
      upiPayeeId: "highwayeye@okicici",
      transactionReference: "HENEMP101ABCD",
      upiStatus: "CLIENT_REPORTED_SUCCESS",
      billPhotoPath: "/data/user/0/app/files/expense_photos/bill_1.jpg",
      receiptUrl: "",
      expenseDate: "2026-11-30",
      submittedAt: ts,
      approvalStatus: "PENDING",
      approvedBy: "",
      rejectionReason: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Staff can only query own expenses; other staff & customer denied
  await assertSucceeds(
    staffDb.collection("expense_records").where("userId", "==", STAFF_UID).get()
  );
  await assertFails(staffDb.collection("expense_records").get());
  await assertFails(otherStaffDb.collection("expense_records").doc("exp_1").get());
  await assertFails(custDb.collection("expense_records").doc("exp_1").get());

  // Staff can attach receipt while PENDING, but cannot self-approve
  await assertSucceeds(
    staffDb.collection("expense_records").doc("exp_1").update({
      receiptUrl: "/data/user/0/app/files/expense_photos/receipt_1.jpg",
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    staffDb.collection("expense_records").doc("exp_1").update({
      approvalStatus: "APPROVED",
      approvedBy: STAFF_UID,
      approvedAt: nowPast(),
      updatedAt: nowPast(),
    })
  );

  // Admin can approve, and once APPROVED, staff cannot modify receipt or amount
  await assertSucceeds(
    adminDb.collection("expense_records").doc("exp_1").update({
      approvalStatus: "APPROVED",
      approvedBy: ADMIN_UID,
      approvedAt: nowPast(),
      rejectionReason: "",
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    staffDb.collection("expense_records").doc("exp_1").update({
      receiptUrl: "/tampered.jpg",
      updatedAt: nowPast(),
    })
  );

  // Rejection requires non-empty rejectionReason
  await assertSucceeds(
    staffDb.collection("expense_records").doc("exp_2").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      category: "PETROL",
      amount: 300,
      odometerKm: 4100,
      description: "Highway bike fuel",
      paymentMethod: "CASH",
      upiPayeeId: "",
      transactionReference: "",
      upiStatus: "NOT_APPLICABLE",
      billPhotoPath: "/bill2.jpg",
      receiptUrl: "",
      expenseDate: "2026-11-30",
      submittedAt: ts,
      approvalStatus: "PENDING",
      approvedBy: "",
      rejectionReason: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    adminDb.collection("expense_records").doc("exp_2").update({
      approvalStatus: "REJECTED",
      approvedBy: ADMIN_UID,
      approvedAt: nowPast(),
      rejectionReason: "",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    adminDb.collection("expense_records").doc("exp_2").update({
      approvalStatus: "REJECTED",
      approvedBy: ADMIN_UID,
      approvedAt: nowPast(),
      rejectionReason: "Missing odometer photo",
      updatedAt: nowPast(),
    })
  );
});

test("Employee Reminders, Daily Status (GPS-free home arrival), and Meet Sessions enforce privacy and RBAC", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const otherDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "tech2@gmail.com", email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Reminder preference write & scoped read
  await assertSucceeds(
    staffDb.collection("employee_reminders").doc(`${STAFF_UID}_WAKE_UP_8AM`).set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      reminderType: "WAKE_UP_8AM",
      hour: 8,
      minute: 0,
      enabled: true,
      snoozeCount: 0,
      lastAction: "SCHEDULED",
      lastActionAtMs: 1796057000000,
      note: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(otherDb.collection("employee_reminders").doc(`${STAFF_UID}_WAKE_UP_8AM`).get());

  // Checkout must stop liveTrackingActive; trying checkOutTimeMs > 0 with liveTrackingActive: true must FAIL
  await assertFails(
    staffDb.collection("employee_daily_status").doc(`${STAFF_UID}_2026-11-30`).set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-11-30",
      wakeUpStatus: "DISMISSED",
      wakeUpTimeMs: 1796030000000,
      officeCallResponse: "COMING_TO_OFFICE",
      officeCallNotes: "",
      lunchStartMs: 1796045000000,
      lunchEndMs: 1796046800000,
      lunchDurationMinutes: 30,
      checkOutTimeMs: 1796060000000,
      liveTrackingActive: true,
      homeArrivalStatus: "YES_REACHED_HOME",
      homeArrivalTimeMs: 1796070000000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid daily status (checkout stops live tracking & 9 PM home arrival has zero GPS)
  await assertSucceeds(
    staffDb.collection("employee_daily_status").doc(`${STAFF_UID}_2026-11-30`).set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-11-30",
      wakeUpStatus: "DISMISSED",
      wakeUpTimeMs: 1796030000000,
      officeCallResponse: "COMING_TO_OFFICE",
      officeCallNotes: "",
      lunchStartMs: 1796045000000,
      lunchEndMs: 1796046800000,
      lunchDurationMinutes: 30,
      checkOutTimeMs: 1796060000000,
      liveTrackingActive: false,
      homeArrivalStatus: "YES_REACHED_HOME",
      homeArrivalTimeMs: 1796070000000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Google Meet session creation & missed call status update
  await assertSucceeds(
    adminDb.collection("meet_sessions").doc("meet_1").set({
      hostUid: ADMIN_UID,
      hostName: "Anam Admin",
      participantUid: STAFF_UID,
      participantName: "Ravi Kumar",
      meetingType: "ADMIN_TO_EMPLOYEE",
      title: "Morning Sync",
      meetUrl: "https://meet.google.com/new",
      status: "RINGING",
      participantEmails: STAFF_EMAIL,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("meet_sessions").where("participantUid", "==", STAFF_UID).get()
  );
  await assertSucceeds(
    staffDb.collection("meet_sessions").doc("meet_1").update({
      status: "MISSED",
      updatedAt: nowPast(),
    })
  );
});

test("Customer Service Tickets (HEN-2026), AI Call Logs, and Dissatisfied Urgent Reopen Feedback rules", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();
  const otherDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "other@gmail.com", email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Atomic sequential ticket_counter
  await assertSucceeds(
    custDb.collection("app_settings").doc("ticket_counter").set({
      nextNumber: 1,
      updatedBy: CUSTOMER_UID,
      updatedAt: ts,
    })
  );
  await assertFails(
    custDb.collection("app_settings").doc("ticket_counter").update({
      nextNumber: 99,
      updatedBy: CUSTOMER_UID,
      updatedAt: nowPast(),
    })
  );

  // 2. Customer creates service_ticket HEN-2026-00001
  await assertSucceeds(
    custDb.collection("service_tickets").doc("st_1").set({
      ticketNumber: "HEN-2026-00001",
      customerUid: CUSTOMER_UID,
      customerId: "CUS-001",
      customerName: "Anil Sharma",
      customerMobile: "9876543210",
      address: "Sector 14 Highway Enclave",
      category: "Internet not working",
      description: "LOS light blinking red since morning",
      photoUri1: "content://picker/1",
      photoUri2: "",
      latitude: 28.61,
      longitude: 77.21,
      preferredAppointmentTime: "Today 10 AM - 1 PM",
      assignedStaffUid: "",
      assignedStaffName: "",
      priority: "NORMAL",
      status: "NEW",
      aiCallConsent: true,
      aiOptOut: false,
      aiConfirmationStatus: "PENDING",
      arrivalNotified: false,
      completionNotes: "",
      completionPhotoUri1: "",
      completionPhotoUri2: "",
      customerSignatureData: "",
      completedAtMs: 0,
      reopenCount: 0,
      createdBy: CUSTOMER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 3. Admin assigns Staff; Staff logs Day 1 PARTIALLY_COMPLETED daily work photos, then completes with signature
  await assertSucceeds(
    adminDb.collection("service_tickets").doc("st_1").update({
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      status: "ASSIGNED",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_1").update({
      status: "PARTIALLY_COMPLETED",
      dailyWorkPhotoUris: ["/files/st_day1_a.jpg", "/files/st_day1_b.jpg"],
      dailyWorkLogs: ["[2026-12-11 18:00] Ravi Kumar (PARTIALLY_COMPLETED): Pole splicing done, OTDR test pending — 2 photo(s)"],
      dailyWorkNotes: "Pole splicing done, OTDR test pending",
      updatedAt: nowPast(),
    })
  );
  // Unassigned user cannot upload daily work photos or set PARTIALLY_COMPLETED
  await assertFails(
    otherDb.collection("service_tickets").doc("st_1").update({
      status: "PARTIALLY_COMPLETED",
      dailyWorkPhotoUris: ["/files/bad.jpg"],
      dailyWorkLogs: ["Unauthorized"],
      dailyWorkNotes: "Unauthorized",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_1").update({
      status: "COMPLETED",
      arrivalNotified: true,
      completionNotes: "Replaced damaged SC/APC patch cord.",
      completionPhotoUri1: "content://picker/done1",
      completionPhotoUri2: "",
      customerSignatureData: "0.1,0.2;0.5,0.6",
      completedAtMs: 1796060000000,
      updatedAt: nowPast(),
    })
  );

  // 4. Customer tries submitting rating 3 (Not satisfied) WITHOUT reopenTriggered=true -> MUST FAIL
  await assertFails(
    custDb.collection("customer_feedback").doc("fb_bad").set({
      ticketId: "st_1",
      ticketNumber: "HEN-2026-00001",
      customerUid: CUSTOMER_UID,
      customerName: "Anil Sharma",
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      ratingCode: 3,
      ratingLabel: "3 - Not satisfied",
      comments: "Still disconnecting",
      reopenTriggered: false,
      urgentEscalated: false,
      callbackRequested: true,
      createdAt: ts,
    })
  );

  // 5. Valid dissatisfied feedback triggers urgent reopen
  await assertSucceeds(
    custDb.collection("customer_feedback").doc("fb_1").set({
      ticketId: "st_1",
      ticketNumber: "HEN-2026-00001",
      customerUid: CUSTOMER_UID,
      customerName: "Anil Sharma",
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      ratingCode: 3,
      ratingLabel: "3 - Not satisfied",
      comments: "Still disconnecting",
      reopenTriggered: true,
      urgentEscalated: true,
      callbackRequested: true,
      createdAt: ts,
    })
  );
  await assertSucceeds(
    custDb.collection("service_tickets").doc("st_1").update({
      status: "REOPENED",
      priority: "URGENT",
      reopenCount: 1,
      updatedAt: nowPast(),
    })
  );

  // 6. AI Call log creation is allowed; tampering/deleting by non-admin fails
  await assertSucceeds(
    custDb.collection("ai_call_logs").doc("call_1").set({
      ticketId: "st_1",
      ticketNumber: "HEN-2026-00001",
      customerUid: CUSTOMER_UID,
      customerName: "Anil Sharma",
      phoneMasked: "******3210",
      callStage: "SATISFACTION",
      consentVerified: true,
      optOutRequested: false,
      dtmfChoice: "3",
      outcome: "DISSATISFIED_REOPENED",
      transcript: "Customer: Still disconnecting",
      aiSummary: "Customer dissatisfied; ticket reopened urgently.",
      durationSec: 40,
      retryCount: 0,
      humanCallbackRequested: true,
      createdBy: CUSTOMER_UID,
      createdAt: ts,
    })
  );
  await assertFails(otherDb.collection("ai_call_logs").doc("call_1").get());
  await assertFails(
    custDb.collection("ai_call_logs").doc("call_1").update({ outcome: "FULLY_SATISFIED" })
  );
});

test("Enterprise Security: Two-Office Geofence, Mock GPS blocking, Self-Pickup, Admin Closure Gate, Salary Payroll, Estimates/Invoices, and Audit Logs", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Offices & Company Config: Admin writes, Staff reads, Customer denied on offices
  await assertSucceeds(
    adminDb.collection("offices").doc("office_1").set({
      officeKey: "office_1",
      name: "Highway Eye HQ",
      address: "NH-44 KM 12",
      latitude: 28.6139,
      longitude: 77.209,
      radiusMeters: 150,
      active: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("app_settings").doc("company_config").set({
      companyName: "HIGHWAY EYE NETWORK",
      office1Address: "NH-44 KM 12",
      office2Address: "Fiber Depot Sector 62",
      currencyCode: "INR",
      currencySymbol: "₹",
      appLanguage: "English",
      defaultTaxRatePercent: 18,
      whatsappSupportPhone: "919876543210",
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("offices").get());
  await assertSucceeds(custDb.collection("app_settings").doc("company_config").get());
  await assertFails(
    staffDb.collection("offices").doc("office_1").update({ radiusMeters: 5000, updatedBy: STAFF_UID, updatedAt: nowPast() })
  );
  await assertFails(custDb.collection("offices").get());

  // 2. Mock-GPS attendance rejected; valid geofenced check-in & admin correction succeed
  await assertFails(
    staffDb.collection("attendance").doc("att_mock").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-01",
      checkInTimeMs: 1796100000000,
      checkOutTimeMs: 0,
      checkInLat: 28.6139,
      checkInLng: 77.209,
      checkInAddress: "Spoofed",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Camera verified",
      status: "CHECKED_IN",
      locationType: "OFFICE_1",
      targetSiteId: "office_1",
      distanceMeters: 5,
      geofenceStatus: "VERIFIED_IN_RANGE",
      mockLocationFlagged: true,
      adminCorrectionNote: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_geo").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-01",
      checkInTimeMs: 1796100000000,
      checkOutTimeMs: 0,
      checkInLat: 28.6139,
      checkInLng: 77.209,
      checkInAddress: "Highway Eye HQ",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Camera verified",
      status: "CHECKED_IN",
      locationType: "OFFICE_1",
      targetSiteId: "office_1",
      distanceMeters: 12,
      geofenceStatus: "VERIFIED_IN_RANGE",
      mockLocationFlagged: false,
      adminCorrectionNote: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("attendance").doc("att_geo").update({
      status: "HALF_DAY",
      adminCorrectionNote: "Approved half day shift",
      updatedAt: nowPast(),
    })
  );

  // 3. Service Ticket: Customer creates AVAILABLE -> Staff claims -> Staff blocked from CLOSED/pdfShared -> Staff submits COMPLETED_PENDING_APPROVAL -> Admin approves CLOSED & shares PDF
  await assertSucceeds(
    custDb.collection("service_tickets").doc("st_ent").set({
      ticketNumber: "HEN-2026-00099",
      customerUid: CUSTOMER_UID,
      customerId: "CUS-099",
      customerName: "Anil Sharma",
      customerMobile: "9876543210",
      address: "Plot 22 NH-44",
      category: "Router problem",
      description: "WAN LED off after power surge",
      photoUri1: "/files/camerax_1.jpg",
      photoUri2: "",
      beforePhotoUri1: "",
      beforePhotoUri2: "",
      latitude: 28.61,
      longitude: 77.21,
      preferredAppointmentTime: "Today 2 PM",
      assignedStaffUid: "",
      assignedStaffName: "",
      priority: "NORMAL",
      status: "AVAILABLE",
      aiCallConsent: true,
      aiOptOut: false,
      aiConfirmationStatus: "PENDING",
      arrivalNotified: false,
      completionNotes: "",
      completionPhotoUri1: "",
      completionPhotoUri2: "",
      customerSignatureData: "",
      completedAtMs: 0,
      reopenCount: 0,
      adminApprovalStatus: "PENDING",
      adminApprovedBy: "",
      pdfSharedWithCustomer: false,
      createdBy: CUSTOMER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Staff queries unassigned available pool & picks up ticket
  await assertSucceeds(
    staffDb.collection("service_tickets")
      .where("assignedStaffUid", "==", "")
      .where("status", "in", ["NEW", "AVAILABLE"])
      .get()
  );
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_ent").update({
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      status: "ASSIGNED",
      updatedAt: nowPast(),
    })
  );
  // Staff blocked from closing or sharing PDF directly
  await assertFails(
    staffDb.collection("service_tickets").doc("st_ent").update({
      status: "CLOSED",
      pdfSharedWithCustomer: true,
      updatedAt: nowPast(),
    })
  );
  // Staff uploads before/after photos + signature -> COMPLETED_PENDING_APPROVAL
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_ent").update({
      status: "COMPLETED_PENDING_APPROVAL",
      beforePhotoUri1: "/files/before1.jpg",
      completionNotes: "Replaced ONT adapter and spliced patch",
      completionPhotoUri1: "/files/after1.jpg",
      customerSignatureData: "0.1,0.2;0.7,0.8",
      completedAtMs: 1796105000000,
      adminApprovalStatus: "PENDING_REVIEW",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    adminDb.collection("service_tickets").doc("st_ent").update({
      status: "CLOSED",
      adminApprovalStatus: "APPROVED",
      adminApprovedBy: ADMIN_UID,
      pdfSharedWithCustomer: true,
      updatedAt: nowPast(),
    })
  );

  // 4. Salary Settings, Payroll Records, & Duplicate-Guarded Payment Requests
  await assertSucceeds(
    adminDb.collection("salary_settings").doc(STAFF_UID).set({
      staffUid: STAFF_UID,
      staffName: "Ravi Kumar",
      employeeId: "EMP-101",
      dailyWageInr: 900,
      halfDayFactor: 0.5,
      overtimeHourlyRate: 150,
      paidLeaveAllowance: 2,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("salary_settings").doc(STAFF_UID).get());
  await assertFails(
    staffDb.collection("salary_settings").doc(STAFF_UID).update({ dailyWageInr: 5000, updatedBy: STAFF_UID, updatedAt: nowPast() })
  );

  await assertSucceeds(
    adminDb.collection("salary_records").doc(`${STAFF_UID}_2026-12`).set({
      staffUid: STAFF_UID,
      staffName: "Ravi Kumar",
      employeeId: "EMP-101",
      monthKey: "2026-12",
      approvedWorkingDays: 22,
      halfDays: 0,
      paidLeaveDays: 1,
      unpaidLeaveDays: 0,
      holidayDays: 1,
      dailyWageInr: 900,
      overtimeHours: 4,
      overtimeAmount: 600,
      deductions: 0,
      adjustments: 500,
      netSalaryInr: 22700,
      status: "CALCULATED",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Staff cannot forge mismatched doc ID or pre-approve salary payment request
  await assertFails(
    staffDb.collection("payment_requests").doc("random_id").set({
      staffUid: STAFF_UID,
      staffName: "Ravi Kumar",
      employeeId: "EMP-101",
      monthKey: "2026-12",
      approvedWorkingDays: 22,
      dailyWageInr: 900,
      requestedAmountInr: 22700,
      notes: "December salary",
      status: "PENDING",
      paymentReference: "",
      reviewedBy: "",
      reviewedAtMs: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("payment_requests").doc(`${STAFF_UID}_2026-12`).set({
      staffUid: STAFF_UID,
      staffName: "Ravi Kumar",
      employeeId: "EMP-101",
      monthKey: "2026-12",
      approvedWorkingDays: 22,
      dailyWageInr: 900,
      requestedAmountInr: 22700,
      notes: "December salary",
      status: "PENDING",
      paymentReference: "",
      reviewedBy: "",
      reviewedAtMs: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("payment_requests").doc(`${STAFF_UID}_2026-12`).update({
      status: "PAID",
      paymentReference: "FAKE",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    adminDb.collection("payment_requests").doc(`${STAFF_UID}_2026-12`).update({
      status: "PAID",
      paymentReference: "UTR-99887766",
      reviewedBy: ADMIN_UID,
      reviewedAtMs: 1796109000000,
      updatedAt: nowPast(),
    })
  );

  // 5. Estimates & Invoices: Staff creates PENDING_ADMIN_APPROVAL; Customer blocked until Admin sets SHARED_WITH_CUSTOMER
  await assertSucceeds(
    staffDb.collection("estimates").doc("est_1").set({
      estimateNumber: "EST-2026-00001",
      ticketId: "st_ent",
      ticketNumber: "HEN-2026-00099",
      customerUid: CUSTOMER_UID,
      customerName: "Anil Sharma",
      customerPhone: "9876543210",
      customerAddress: "Plot 22 NH-44",
      itemDescription: "Dual-band gigabit ONT replacement",
      quantity: 1,
      unitPrice: 2200,
      labourCharges: 300,
      additionalCharges: 0,
      discount: 0,
      taxRatePercent: 18,
      grandTotal: 2950,
      termsAndConditions: "Valid 15 days",
      validityDate: "2026-12-16",
      status: "PENDING_ADMIN_APPROVAL",
      createdBy: STAFF_UID,
      createdByName: "Ravi Kumar",
      approvedBy: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("estimates").doc("est_1").get());
  await assertSucceeds(
    adminDb.collection("estimates").doc("est_1").update({
      status: "SHARED_WITH_CUSTOMER",
      approvedBy: ADMIN_UID,
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    custDb.collection("estimates")
      .where("customerUid", "==", CUSTOMER_UID)
      .where("status", "==", "SHARED_WITH_CUSTOMER")
      .get()
  );

  await assertSucceeds(
    staffDb.collection("invoices").doc("inv_1").set({
      invoiceNumber: "INV-2026-00001",
      ticketId: "st_ent",
      ticketNumber: "HEN-2026-00099",
      customerUid: CUSTOMER_UID,
      customerName: "Anil Sharma",
      customerPhone: "9876543210",
      customerAddress: "Plot 22 NH-44",
      itemDescription: "Dual-band gigabit ONT & fiber splice",
      quantity: 1,
      rate: 2200,
      labourCharges: 300,
      taxRatePercent: 18,
      discount: 0,
      totalAmount: 2950,
      paidAmount: 0,
      balanceAmount: 2950,
      dueDate: "2026-12-10",
      paymentStatus: "PENDING_ADMIN_APPROVAL",
      createdBy: STAFF_UID,
      createdByName: "Ravi Kumar",
      approvedBy: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("invoices").doc("inv_1").get());
  await assertSucceeds(
    adminDb.collection("invoices").doc("inv_1").update({
      paymentStatus: "SHARED_WITH_CUSTOMER",
      approvedBy: ADMIN_UID,
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    custDb.collection("invoices")
      .where("customerUid", "==", CUSTOMER_UID)
      .where("paymentStatus", "in", ["SHARED_WITH_CUSTOMER", "PARTIALLY_PAID", "PAID", "OVERDUE"])
      .get()
  );

  // 6. Audit Logs: Append-only immutable
  await assertSucceeds(
    staffDb.collection("audit_logs").doc("log_1").set({
      actorUid: STAFF_UID,
      actorRole: "STAFF",
      action: "CLAIM_TICKET",
      targetCollection: "service_tickets",
      recordId: "st_ent",
      summary: "Picked up HEN-2026-00099",
      createdAt: ts,
    })
  );
  await assertFails(staffDb.collection("audit_logs").get());
  await assertSucceeds(adminDb.collection("audit_logs").get());
  await assertFails(adminDb.collection("audit_logs").doc("log_1").update({ summary: "Tampered" }));
  await assertFails(adminDb.collection("audit_logs").doc("log_1").delete());
});

test("GST Billing, Inventory Stock Control, Parties, and Immutability enforce RBAC and audit rules", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const otherStaffDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "tech2@gmail.com", email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(OTHER_UID).set({
      userId: OTHER_UID,
      name: "Amit Singh",
      email: "tech2@gmail.com",
      phone: "9876543211",
      role: "STAFF",
      active: true,
      employeeId: "EMP-102",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Extended company_config with GST & RailWire ANP settings
  await assertSucceeds(
    adminDb.collection("app_settings").doc("company_config").set({
      companyName: "HIGHWAY EYE NETWORK",
      office1Address: "NH-44 KM 12",
      office2Address: "Sector 62 Depot",
      currencyCode: "INR",
      currencySymbol: "₹",
      appLanguage: "English",
      defaultTaxRatePercent: 18,
      businessGstin: "07AAACH1234F1Z5",
      businessState: "Delhi",
      billingMode: "GST_AND_NON_GST",
      businessType: "TRADING_AND_SERVICE",
      bankDetails: "HDFC Bank | A/C 1234567890",
      invoicePrefix: "HEN",
      authorizedSignatory: "Proprietor",
      upiId: "highwayeye@okicici",
      anpId: "ANP-TS-1024",
      railwireApiAuthorized: false,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );

  // 2. Business Products: Admin creates, negative stock rejected when allowNegativeStock=false, Staff can adjust stock only
  await assertFails(
    adminDb.collection("business_products").doc("prod_neg").set({
      name: "Dual-Band ONT",
      sku: "ONT-200",
      barcode: "89012345",
      hsnCode: "8517",
      category: "ROUTER",
      purchasePrice: 1200,
      sellingPrice: 2200,
      wholesalePrice: 1900,
      gstRatePercent: 18,
      unit: "Nos",
      currentStock: -2,
      minStockThreshold: 5,
      officeId: "office_1",
      allowNegativeStock: false,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("business_products").doc("prod_1").set({
      name: "Dual-Band ONT",
      sku: "ONT-200",
      barcode: "89012345",
      hsnCode: "8517",
      category: "ROUTER",
      purchasePrice: 1200,
      sellingPrice: 2200,
      wholesalePrice: 1900,
      gstRatePercent: 18,
      unit: "Nos",
      currentStock: 10,
      minStockThreshold: 2,
      officeId: "office_1",
      allowNegativeStock: false,
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("business_products").doc("prod_1").set({
      name: "Dual-Band ONT",
      sku: "ONT-200",
      barcode: "89012345",
      hsnCode: "8517",
      category: "ROUTER",
      purchasePrice: 1200,
      sellingPrice: 2200,
      wholesalePrice: 1900,
      gstRatePercent: 18,
      unit: "Nos",
      currentStock: 10,
      minStockThreshold: 2,
      officeId: "office_1",
      allowNegativeStock: false,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Staff cannot alter sellingPrice, but can adjust currentStock
  await assertFails(
    staffDb.collection("business_products").doc("prod_1").update({
      sellingPrice: 1,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    staffDb.collection("business_products").doc("prod_1").update({
      currentStock: 9,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
  await assertFails(custDb.collection("business_products").get());

  // 3. Stock Movements: Append-only immutable
  await assertSucceeds(
    staffDb.collection("stock_movements").doc("mov_1").set({
      productId: "prod_1",
      productName: "Dual-Band ONT",
      movementType: "SALE",
      qtyDelta: -1,
      referenceNo: "HEN/INV/26-27-00001",
      officeId: "office_1",
      notes: "GST Tax Invoice",
      createdBy: STAFF_UID,
      createdAt: ts,
    })
  );
  await assertFails(adminDb.collection("stock_movements").doc("mov_1").update({ qtyDelta: 0 }));
  await assertFails(adminDb.collection("stock_movements").doc("mov_1").delete());

  // 4. Parties: Staff/Admin read/write, Customer isolated to linkedUserUid
  await assertSucceeds(
    staffDb.collection("parties").doc("party_1").set({
      partyType: "CUSTOMER",
      linkedUserUid: CUSTOMER_UID,
      name: "Anil Sharma Enterprises",
      phone: "9876543210",
      email: CUSTOMER_EMAIL,
      billingAddress: "Plot 22 NH-44",
      gstin: "07AAACB1234F1Z2",
      stateName: "Delhi",
      openingBalance: 0,
      currentBalance: 0,
      creditLimit: 50000,
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    custDb.collection("parties").where("linkedUserUid", "==", CUSTOMER_UID).get()
  );
  await assertFails(custDb.collection("parties").get());

  // 5. GST Sequential Counter & Documents: Immutability after FINALIZED
  await assertSucceeds(
    staffDb.collection("app_settings").doc("gst_counter").set({
      nextNumber: 1,
      updatedBy: STAFF_UID,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("app_settings").doc("gst_counter").update({
      nextNumber: 5,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );

  const itemsJson = JSON.stringify([
    {
      productId: "prod_1",
      itemName: "Dual-Band ONT",
      hsnCode: "8517",
      qty: 1,
      unit: "Nos",
      rate: 2200,
      discountAmount: 0,
      gstRatePercent: 18,
      taxableAmount: 2200,
      cgst: 198,
      sgst: 198,
      igst: 0,
      lineTotal: 2596,
    },
  ]);

  // Staff creates DRAFT and Customer cannot see DRAFT
  await assertSucceeds(
    staffDb.collection("gst_documents").doc("doc_draft").set({
      docNumber: "DRAFT-001",
      financialYear: "26-27",
      docType: "ESTIMATE_QUOTATION",
      partyId: "party_1",
      partyUid: CUSTOMER_UID,
      partyName: "Anil Sharma Enterprises",
      partyPhone: "9876543210",
      partyGstin: "07AAACB1234F1Z2",
      partyAddress: "Plot 22 NH-44",
      placeOfSupply: "Delhi",
      isInterState: false,
      itemsJson,
      taxableTotal: 2200,
      cgstTotal: 198,
      sgstTotal: 198,
      igstTotal: 0,
      discountAmount: 0,
      transportCharges: 0,
      roundOff: 0,
      grandTotal: 2596,
      paidAmount: 0,
      balanceDue: 2596,
      paymentMode: "UPI",
      status: "DRAFT",
      sourceCategory: "BUSINESS_SALES",
      linkedTicketId: "",
      convertedFromId: "",
      notes: "Quotation draft",
      createdBy: STAFF_UID,
      createdByName: "Ravi Kumar",
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("gst_documents").doc("doc_draft").get());

  // Staff creates FINALIZED GST Tax Invoice
  await assertSucceeds(
    staffDb.collection("gst_documents").doc("doc_final").set({
      docNumber: "HEN/INV/26-27-00001",
      financialYear: "26-27",
      docType: "GST_TAX_INVOICE",
      partyId: "party_1",
      partyUid: CUSTOMER_UID,
      partyName: "Anil Sharma Enterprises",
      partyPhone: "9876543210",
      partyGstin: "07AAACB1234F1Z2",
      partyAddress: "Plot 22 NH-44",
      placeOfSupply: "Delhi",
      isInterState: false,
      itemsJson,
      taxableTotal: 2200,
      cgstTotal: 198,
      sgstTotal: 198,
      igstTotal: 0,
      discountAmount: 0,
      transportCharges: 0,
      roundOff: 0,
      grandTotal: 2596,
      paidAmount: 1000,
      balanceDue: 1596,
      paymentMode: "UPI",
      status: "FINALIZED",
      sourceCategory: "BUSINESS_SALES",
      linkedTicketId: "",
      convertedFromId: "doc_draft",
      notes: "",
      createdBy: STAFF_UID,
      createdByName: "Ravi Kumar",
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Customer can query & view own FINALIZED invoice; other staff cannot read or tamper
  await assertSucceeds(
    custDb
      .collection("gst_documents")
      .where("partyUid", "==", CUSTOMER_UID)
      .where("status", "==", "FINALIZED")
      .get()
  );
  await assertFails(otherStaffDb.collection("gst_documents").doc("doc_final").get());

  // Finalized invoice amounts/itemsJson cannot be silently edited, and even Admin cannot delete FINALIZED doc
  await assertFails(
    adminDb.collection("gst_documents").doc("doc_final").update({
      grandTotal: 100,
      updatedBy: ADMIN_UID,
      updatedAt: nowPast(),
    })
  );
  await assertFails(adminDb.collection("gst_documents").doc("doc_final").delete());

  // Recording payment collection & cancellation audit status on FINALIZED doc succeeds
  await assertSucceeds(
    staffDb.collection("gst_documents").doc("doc_final").update({
      paidAmount: 2596,
      balanceDue: 0,
      paymentMode: "UPI",
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(adminDb.collection("gst_documents").doc("doc_draft").delete());
});

test("RailWire ANP Subscribers, Plans, Ledger, Sync Status & Local ISP Topology/Faults enforce RBAC", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. RailWire Plans (Admin writes, authenticated users can read)
  await assertSucceeds(
    adminDb.collection("railwire_plans").doc("plan_1").set({
      planCode: "RW-100M",
      name: "RailWire Fiber 100 Mbps",
      speedLabel: "100 Mbps Unlimited",
      validityDays: 30,
      monthlyRental: 599,
      gstRatePercent: 18,
      installationCharge: 500,
      isRailwirePlan: true,
      active: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(custDb.collection("railwire_plans").get());
  await assertFails(
    staffDb.collection("railwire_plans").doc("plan_2").set({
      planCode: "RW-FREE",
      name: "Free Hack",
      speedLabel: "1 Gbps",
      validityDays: 30,
      monthlyRental: 0,
      gstRatePercent: 18,
      installationCharge: 0,
      isRailwirePlan: true,
      active: true,
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. RailWire Subscribers & Sync Status
  await assertSucceeds(
    staffDb.collection("railwire_subscribers").doc("sub_1").set({
      internalCustomerId: CUSTOMER_UID,
      externalSubscriberId: "RW-TS-9001",
      connectionId: "CONN-9001",
      anpId: "ANP-TS-1024",
      customerName: "Srinivas Rao",
      mobile: "9848012345",
      address: "Warangal Highway Ward 4",
      latitude: 17.9689,
      longitude: 79.5941,
      planName: "RailWire Fiber 100 Mbps",
      monthlyRental: 599,
      gstRatePercent: 18,
      activationDate: "2026-11-01",
      renewalDate: "2026-12-01",
      connectionStatus: "ACTIVE",
      paymentStatus: "PAID",
      assignedStaffUid: STAFF_UID,
      officeId: "office_1",
      syncedSource: "CSV",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    custDb.collection("railwire_subscribers").where("internalCustomerId", "==", CUSTOMER_UID).get()
  );
  await assertFails(custDb.collection("railwire_subscribers").get());

  await assertSucceeds(
    staffDb.collection("app_settings").doc("railwire_sync_status").set({
      connectorState: "MANUAL_AND_CSV_ONLY",
      lastCheckpointMs: 1796100000000,
      lastMessage: "Imported 1 RailWire subscriber rows via CSV.",
      schedulerIntervalMin: 5,
      updatedBy: STAFF_UID,
      updatedAt: ts,
    })
  );

  // 3. Segregated RailWire ANP Transaction Ledger
  await assertSucceeds(
    staffDb.collection("railwire_transactions").doc("rw_txn_1").set({
      subscriberId: "sub_1",
      subscriberName: "Srinivas Rao",
      externalTxnId: "RW-PAY-8877",
      txnType: "CUSTOMER_RECHARGE",
      amountInr: 706.82,
      commissionInr: 141.36,
      status: "RECORDED",
      paymentMode: "UPI",
      notes: "Collected at RailWire ANP portal",
      createdBy: STAFF_UID,
      createdAt: ts,
    })
  );
  await assertFails(custDb.collection("railwire_transactions").get());

  // 4. Local ISP Network Devices & Faults
  await assertSucceeds(
    staffDb.collection("network_devices").doc("dev_olt_1").set({
      deviceType: "OLT",
      name: "Syrotech GPON OLT-01",
      vendor: "Syrotech",
      model: "SY-GPON-8OLT",
      serialNumber: "SYR2026001",
      macAddress: "AA:BB:CC:DD:EE:01",
      managementIp: "10.20.0.10",
      ponPortCount: 8,
      parentDeviceId: "",
      subscriberId: "",
      officeId: "office_1",
      latitude: 17.969,
      longitude: 79.595,
      monitoringMode: "MANUAL",
      status: "VERIFIED_ONLINE",
      notes: "Main NOC rack",
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("network_devices").get());

  await assertSucceeds(
    staffDb.collection("network_faults").doc("flt_1").set({
      deviceId: "dev_olt_1",
      deviceName: "Syrotech GPON OLT-01",
      faultType: "OLT_PON_FAULT",
      severity: "CRITICAL",
      affectedCustomerCount: 32,
      description: "PON Port 3 LOS alarm after highway pole repair",
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      latitude: 17.969,
      longitude: 79.595,
      beforePhotoPath: "/files/expense_photos/fault_before.jpg",
      afterPhotoPath: "",
      resolutionNotes: "",
      status: "OPEN",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("network_faults").doc("flt_1").update({
      status: "RESOLVED",
      afterPhotoPath: "/files/expense_photos/fault_after.jpg",
      resolutionNotes: "Re-spliced feeder pigtail on PON3",
      updatedAt: nowPast(),
    })
  );
  await assertFails(custDb.collection("network_faults").get());
});

test("RailWire Two-Way Sync (7 collections) & Meta WhatsApp Cloud API v4 (5 collections) Security", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "919876500001",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Service ticket with WhatsApp sourceChannel + 1-10 completionPhotoUris
  await assertSucceeds(
    adminDb.collection("service_tickets").doc("st_wa_1").set({
      ticketNumber: "HEN-2026-WA001",
      customerUid: CUSTOMER_UID,
      customerId: "WA-1234",
      customerName: "Suresh",
      customerMobile: "919876501234",
      address: "Warangal Road",
      category: "Internet not working",
      description: "Complaint via WhatsApp Cloud API",
      photoUri1: "",
      photoUri2: "",
      beforePhotoUri1: "",
      beforePhotoUri2: "",
      latitude: 0,
      longitude: 0,
      preferredAppointmentTime: "Today",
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
      whatsappSenderPhone: "919876501234",
      whatsappMessageId: "wamid.12345",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_wa_1").update({
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      status: "ASSIGNED",
      updatedAt: nowPast(),
    })
  );

  // Staff submits 3 completion photos + customer signature + customer signature photo
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("st_wa_1").update({
      status: "COMPLETED_PENDING_APPROVAL",
      adminApprovalStatus: "PENDING_REVIEW",
      completionNotes: "Replaced ONT pigtail & tested 100Mbps throughput.",
      completionPhotoUri1: "/files/after_1.jpg",
      completionPhotoUri2: "/files/after_2.jpg",
      completionPhotoUris: ["/files/after_1.jpg", "/files/after_2.jpg", "/files/after_3.jpg"],
      customerSignatureData: "0.1,0.2;0.8,0.7",
      customerSignaturePhotoUri: "/files/sig_photo_1.jpg",
      completedAtMs: 1796100000000,
      updatedAt: nowPast(),
    })
  );

  // Admin closes ticket with PDF sharing enabled & queues closure PDF notification
  await assertSucceeds(
    adminDb.collection("service_tickets").doc("st_wa_1").update({
      status: "CLOSED",
      adminApprovalStatus: "APPROVED",
      adminApprovedBy: ADMIN_UID,
      pdfSharedWithCustomer: true,
      updatedAt: nowPast(),
    })
  );

  // 2. RailWire Config (Admin only; staff & customer blocked)
  await assertSucceeds(
    adminDb.collection("railwire_config").doc("primary").set({
      enabled: true,
      integrationMode: "SANDBOX_TEST",
      portalUrl: "https://ts.railwire.co.in/",
      apiBaseUrl: "https://api.railwire.example.com",
      anpPartnerId: "ANP-TS-101",
      authType: "SANDBOX_ONLY",
      secretManagerRef: "RAILWIRE_API_SECRET",
      webhookSecretRef: "RAILWIRE_WEBHOOK_SECRET",
      autoSyncOnCreate: true,
      autoSyncOnApprovedClose: true,
      pollingIntervalMin: 5,
      maxRetries: 5,
      connectorStatus: "SANDBOX_READY",
      lastHealthCheckMs: 1796100000000,
      lastError: "",
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(staffDb.collection("railwire_config").doc("primary").get());
  await assertFails(custDb.collection("railwire_config").doc("primary").get());

  // 3. RailWire Queue: Staff/Customer cannot enqueue CLOSE_TICKET; Admin can when adminApprovedForClose == true
  await assertFails(
    staffDb.collection("railwire_sync_queue").doc("q_bad_close").set({
      internalTicketId: "st_wa_1",
      internalTicketNumber: "HEN-2026-WA001",
      railwireTicketId: "RW-99",
      operation: "CLOSE_TICKET",
      direction: "OUTBOUND",
      status: "PENDING",
      idempotencyKey: "close_st_wa_1",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      payloadSummary: "Unauthorized close",
      adminApprovedForClose: true,
      lastError: "",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("railwire_sync_queue").doc("q_ok_close").set({
      internalTicketId: "st_wa_1",
      internalTicketNumber: "HEN-2026-WA001",
      railwireTicketId: "RW-99",
      operation: "CLOSE_TICKET",
      direction: "OUTBOUND",
      status: "PENDING",
      idempotencyKey: "close_st_wa_1_ok",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      payloadSummary: "Admin verified closure",
      adminApprovedForClose: true,
      lastError: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 4. RailWire Ticket Map, Logs (append-only), Webhooks, Mappings, Conflicts
  await assertSucceeds(
    adminDb.collection("railwire_ticket_map").doc("st_wa_1").set({
      internalTicketId: "st_wa_1",
      internalTicketNumber: "HEN-2026-WA001",
      railwireTicketId: "RW-99",
      syncStatus: "CREATE_CONFIRMED",
      lastDirection: "SANDBOX",
      internalStatus: "ASSIGNED",
      railwireStatus: "OPEN",
      lastSyncedAtMs: 1796100000000,
      lastError: "",
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("railwire_ticket_map").get());
  await assertFails(custDb.collection("railwire_ticket_map").get());

  await assertSucceeds(
    adminDb.collection("railwire_sync_logs").doc("log_1").set({
      queueId: "q_ok_close",
      internalTicketId: "st_wa_1",
      internalTicketNumber: "HEN-2026-WA001",
      railwireTicketId: "RW-99",
      direction: "OUTBOUND",
      operation: "CREATE_TICKET",
      status: "SUCCESS",
      httpCode: 200,
      message: "Sandbox synced",
      actorUid: ADMIN_UID,
      createdAt: ts,
    })
  );
  await assertFails(adminDb.collection("railwire_sync_logs").doc("log_1").update({ httpCode: 500 }));

  await assertSucceeds(
    adminDb.collection("railwire_webhook_events").doc("evt_1").set({
      eventId: "evt_1",
      eventType: "PING",
      railwireTicketId: "RW-99",
      internalTicketId: "st_wa_1",
      signatureVerified: true,
      processingStatus: "PROCESSED",
      payloadSummary: "Ping OK",
      errorMessage: "",
      receivedAtMs: 1796100000000,
      createdAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("railwire_field_mapping").doc("map_1").set({
      internalField: "ticketNumber",
      railwireField: "anp_reference_no",
      direction: "OUTBOUND",
      transformRule: "DIRECT",
      enabled: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("railwire_sync_conflicts").doc("conf_1").set({
      internalTicketId: "st_wa_1",
      internalTicketNumber: "HEN-2026-WA001",
      railwireTicketId: "RW-99",
      internalStatus: "IN_PROGRESS",
      railwireStatus: "CLOSED",
      conflictType: "PREMATURE_INBOUND_CLOSE",
      resolutionStatus: "OPEN",
      notes: "Missing customer digital signature",
      resolvedBy: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 5. WhatsApp Config (must enforce embeddedSignupVersion >= 4; Admin only)
  await assertFails(
    adminDb.collection("whatsapp_config").doc("primary").set({
      enabled: true,
      sandboxMode: true,
      coexistenceEnabled: true,
      graphVersion: "v22.0",
      metaAppId: "app_123",
      embeddedSignupConfigId: "cfg_v3",
      embeddedSignupVersion: 3, // Deprecated v3 MUST fail!
      wabaId: "",
      phoneNumberId: "",
      businessPhoneDisplay: "",
      defaultLanguage: "en",
      autoNotifyAllStaffOnTicket: true,
      autoSendInvoices: true,
      autoSendRailwireUpdates: true,
      onboardingStatus: "SANDBOX_ACTIVE",
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("whatsapp_config").doc("primary").set({
      enabled: true,
      sandboxMode: true,
      coexistenceEnabled: true,
      graphVersion: "v22.0",
      metaAppId: "app_123",
      embeddedSignupConfigId: "cfg_v4",
      embeddedSignupVersion: 4,
      wabaId: "waba_1",
      phoneNumberId: "pn_1",
      businessPhoneDisplay: "+919876543210",
      defaultLanguage: "en",
      autoNotifyAllStaffOnTicket: true,
      autoSendInvoices: true,
      autoSendRailwireUpdates: true,
      onboardingStatus: "SANDBOX_ACTIVE",
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(staffDb.collection("whatsapp_config").doc("primary").get());

  // 6. WhatsApp Outbox, Webhook Events, Conversations, Messages
  // Staff can ONLY read messages/outbox/conversations; ONLY Admin can send/write.
  await assertFails(
    staffDb.collection("whatsapp_outbox").doc("wa_job_staff_blocked").set({
      recipientPhone: "919876500001",
      recipientName: "Ravi Kumar",
      recipientRole: "STAFF",
      jobType: "STAFF_TICKET_ALERT",
      referenceId: "st_wa_1",
      ticketNumber: "HEN-2026-WA001",
      messageBody: "Staff should not be able to send WhatsApp messages",
      status: "PENDING",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      metaMessageId: "",
      lastError: "",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("whatsapp_outbox").doc("wa_job_1").set({
      recipientPhone: "919876500001",
      recipientName: "Ravi Kumar",
      recipientRole: "STAFF",
      jobType: "STAFF_TICKET_ALERT",
      referenceId: "st_wa_1",
      ticketNumber: "HEN-2026-WA001",
      messageBody: "New complaint ready for pickup",
      status: "PENDING",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      metaMessageId: "",
      lastError: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("whatsapp_outbox").doc("wa_job_1").get());
  await assertFails(custDb.collection("whatsapp_outbox").get());

  await assertSucceeds(
    adminDb.collection("whatsapp_webhook_events").doc("wa_evt_1").set({
      eventId: "wa_evt_1",
      eventType: "messages",
      senderPhone: "919876501234",
      senderName: "Suresh",
      signatureVerified: true,
      processingStatus: "PROCESSED",
      linkedTicketId: "st_wa_1",
      payloadSummary: "Internet down",
      receivedAtMs: 1796100000000,
      createdAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("whatsapp_conversations").doc("919876501234").set({
      phone: "919876501234",
      displayName: "Suresh",
      lastMessage: "Staff write must fail",
      lastTicketNumber: "HEN-2026-WA001",
      unreadCount: 1,
      coexistenceEchoSynced: false,
      lastMessageAtMs: 1796100000000,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("whatsapp_conversations").doc("919876501234").set({
      phone: "919876501234",
      displayName: "Suresh",
      lastMessage: "Internet down",
      lastTicketNumber: "HEN-2026-WA001",
      unreadCount: 1,
      coexistenceEchoSynced: false,
      lastMessageAtMs: 1796100000000,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("whatsapp_conversations").doc("919876501234").get());
  await assertFails(custDb.collection("whatsapp_conversations").get());

  await assertFails(
    staffDb.collection("whatsapp_messages").doc("wa_msg_staff_blocked").set({
      conversationId: "919876501234",
      direction: "OUTBOUND",
      phone: "919876501234",
      body: "Staff cannot send WhatsApp message",
      metaMessageId: "",
      deliveryStatus: "QUEUED",
      createdAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("whatsapp_messages").doc("wa_msg_1").set({
      conversationId: "919876501234",
      direction: "INBOUND",
      phone: "919876501234",
      body: "Internet down",
      metaMessageId: "wamid.12345",
      deliveryStatus: "RECEIVED",
      createdAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("whatsapp_messages").doc("wa_msg_1").get());
  await assertFails(adminDb.collection("whatsapp_messages").doc("wa_msg_1").update({ body: "Edited" }));
  await assertFails(custDb.collection("whatsapp_messages").get());

  // 7. WhatsApp AI Assistant conversation state & Closure PDF outbox job (Admin write / Staff blocked from write)
  await assertSucceeds(
    adminDb.collection("whatsapp_conversations").doc("919876501234").set({
      phone: "919876501234",
      displayName: "Suresh",
      lastMessage: "Good Morning, Suresh! Please share photo(s) of your CCTV camera problem.",
      lastTicketNumber: "HEN-2026-WA001",
      unreadCount: 0,
      coexistenceEchoSynced: false,
      lastMessageAtMs: 1796100001000,
      botStage: "ASK_PHOTOS",
      botCustomerName: "Suresh",
      botIssueReason: "CCTV camera problem",
      botPhotoUris: ["/files/wa_ai_issue_1.jpg"],
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("whatsapp_outbox").doc("wa_job_closure_pdf").set({
      recipientPhone: "919876501234",
      recipientName: "Suresh",
      recipientRole: "CUSTOMER",
      jobType: "TICKET_CLOSURE_PDF",
      referenceId: "st_wa_1",
      ticketNumber: "HEN-2026-WA001",
      messageBody: "Ticket closed with Before/After photos and Customer Signature PDF attached.",
      status: "PENDING",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      metaMessageId: "",
      lastError: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Active GPS Odometer Telemetry, 60 km/h Speed Alerts to Admin, and WhatsApp Template Outbox Rules", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "919876500001",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Staff checks in with startOdometerKm & initial GPS odometer fields
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_odo_1").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-09",
      checkInTimeMs: 1796800000000,
      checkOutTimeMs: 0,
      checkInLat: 17.9689,
      checkInLng: 79.5941,
      checkInAddress: "Highway Eye HQ",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Camera verified",
      status: "CHECKED_IN",
      startOdometerKm: 14520,
      gpsDistanceKm: 0,
      liveLatitude: 17.9689,
      liveLongitude: 79.5941,
      lastSpeedKmh: 0,
      maxSpeedKmh: 0,
      overspeedCount: 0,
      lastTelemetryAtMs: 1796800000000,
      mockLocationFlagged: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. Active-shift GPS odometer telemetry update while CHECKED_IN succeeds
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_odo_1").update({
      gpsDistanceKm: 12.45,
      liveLatitude: 17.9912,
      liveLongitude: 79.6122,
      lastSpeedKmh: 68.4,
      maxSpeedKmh: 68.4,
      overspeedCount: 1,
      lastTelemetryAtMs: 1796800900000,
      updatedAt: nowPast(),
    })
  );

  // Mock GPS telemetry tampering is rejected by rules
  await assertFails(
    staffDb.collection("attendance").doc("att_odo_1").update({
      mockLocationFlagged: true,
      updatedAt: nowPast(),
    })
  );

  // Staff cannot alter immutable identity/check-in timestamp during telemetry update
  await assertFails(
    staffDb.collection("attendance").doc("att_odo_1").update({
      checkInTimeMs: 1796800100000,
      updatedAt: nowPast(),
    })
  );

  // 3. Staff emits 60 km/h speed alert to ADMIN_BROADCAST (Admin reads, Customer denied)
  await assertSucceeds(
    staffDb.collection("customer_notifications").doc("spd_alert_1").set({
      targetUid: "ADMIN_BROADCAST",
      targetRole: "ADMIN",
      ticketId: "att_odo_1",
      ticketNumber: "68 km/h",
      title: "Speed Alert (>60 km/h): Ravi Kumar",
      message: "Ravi Kumar (EMP-101) crossed 60 km/h at 68.4 km/h near 17.9912, 79.6122.",
      type: "SPEED_ALERT",
      read: false,
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(adminDb.collection("customer_notifications").doc("spd_alert_1").get());
  await assertFails(custDb.collection("customer_notifications").doc("spd_alert_1").get());

  // 4. Staff checks out with final odometer distance & max speed; second check-out blocked
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_odo_1").update({
      checkOutTimeMs: 1796830000000,
      checkOutLat: 17.97,
      checkOutLng: 79.596,
      checkOutAddress: "Depot",
      status: "CHECKED_OUT",
      gpsDistanceKm: 24.8,
      maxSpeedKmh: 68.4,
      lastSpeedKmh: 0,
      lastTelemetryAtMs: 1796830000000,
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    staffDb.collection("attendance").doc("att_odo_1").update({
      gpsDistanceKm: 99.9,
      updatedAt: nowPast(),
    })
  );

  // 5. WhatsApp Business API template outbox job: Admin succeeds, Staff blocked
  await assertSucceeds(
    adminDb.collection("whatsapp_outbox").doc("wa_tpl_1").set({
      recipientPhone: "919876543210",
      recipientName: "Customer",
      recipientRole: "CUSTOMER",
      jobType: "TEMPLATE_MESSAGE",
      referenceId: "",
      ticketNumber: "",
      messageBody: "[Template: hello_world (en_US)] Test dispatch",
      templateName: "hello_world",
      templateLanguage: "en_US",
      status: "PENDING",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      metaMessageId: "",
      lastError: "",
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("whatsapp_outbox").doc("wa_tpl_staff_bad").set({
      recipientPhone: "919876543210",
      recipientName: "Customer",
      recipientRole: "CUSTOMER",
      jobType: "TEMPLATE_MESSAGE",
      referenceId: "",
      ticketNumber: "",
      messageBody: "[Template: hello_world (en_US)] Staff blocked",
      templateName: "hello_world",
      templateLanguage: "en_US",
      status: "PENDING",
      retryCount: 0,
      maxRetries: 5,
      nextRetryAtMs: 0,
      metaMessageId: "",
      lastError: "",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Attendance approval, Admin staff check-in, and Admin-only stepped speed alert policy", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const staffDb = testEnv.authenticatedContext(STAFF_UID, {
    email: STAFF_EMAIL,
    email_verified: true,
  }).firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      name: "Anam Admin",
      email: ADMIN_EMAIL,
      phone: "9999999999",
      role: "ADMIN",
      active: true,
      employeeId: "ADM-001",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Staff cannot self-approve on check-in
  await assertFails(
    staffDb.collection("attendance").doc("att_self_bad").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-09",
      checkInTimeMs: 1796800000000,
      checkOutTimeMs: 0,
      checkInLat: 17.96,
      checkInLng: 79.59,
      checkInAddress: "Office 1",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Verified",
      status: "CHECKED_IN",
      approvalStatus: "APPROVED",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. Staff valid check-in (PENDING) succeeds, then Admin approves it
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_pending_1").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-09",
      checkInTimeMs: 1796800000000,
      checkOutTimeMs: 0,
      checkInLat: 17.96,
      checkInLng: 79.59,
      checkInAddress: "Office 1",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Verified",
      status: "CHECKED_IN",
      approvalStatus: "PENDING",
      approvedBy: "",
      approvedAtMs: 0,
      markedByUid: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Staff cannot self-approve after check-in
  await assertFails(
    staffDb.collection("attendance").doc("att_pending_1").update({
      approvalStatus: "APPROVED",
      updatedAt: nowPast(),
    })
  );

  // Admin approves Staff attendance
  await assertSucceeds(
    adminDb.collection("attendance").doc("att_pending_1").update({
      approvalStatus: "APPROVED",
      approvedBy: ADMIN_UID,
      approvedAtMs: 1796800050000,
      updatedAt: nowPast(),
    })
  );

  // 3. Admin takes attendance on behalf of Staff (APPROVED); Staff cannot create for someone else
  await assertSucceeds(
    adminDb.collection("attendance").doc("att_admin_marked").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-09",
      checkInTimeMs: 1796800100000,
      checkOutTimeMs: 0,
      checkInLat: 17.96,
      checkInLng: 79.59,
      checkInAddress: "Admin Desk",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Marked by Admin",
      status: "CHECKED_IN",
      geofenceStatus: "ADMIN_MARKED",
      approvalStatus: "APPROVED",
      approvedBy: ADMIN_UID,
      approvedAtMs: 1796800100000,
      markedByUid: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("attendance").doc("att_staff_for_other").set({
      userId: "another_uid",
      employeeId: "EMP-999",
      employeeName: "Other",
      dateKey: "2026-12-09",
      checkInTimeMs: 1796800100000,
      checkOutTimeMs: 0,
      checkInLat: 17.96,
      checkInLng: 79.59,
      checkInAddress: "Office",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Attempt",
      status: "CHECKED_IN",
      approvalStatus: "PENDING",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 4. Admin-only speed_alert_policy: Admin writes, Staff reads, Staff writes denied
  await assertSucceeds(
    adminDb.collection("app_settings").doc("speed_alert_policy").set({
      odometerTrackingEnabled: true,
      speedAlertsEnabled: true,
      steppedAlertsEnabled: true,
      step1WarningKmh: 40,
      step2AlertKmh: 60,
      step3CriticalKmh: 80,
      disabledStaffUids: [],
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("app_settings").doc("speed_alert_policy").get());
  await assertFails(
    staffDb.collection("app_settings").doc("speed_alert_policy").update({
      speedAlertsEnabled: false,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
});

test("Office location attendance auto-approves within geofence while site attendance requires Admin approval", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("offices").doc("office_1").set({
      officeKey: "office_1",
      name: "Office 1 - Main Hub",
      address: "NH-44 Highway Operations Center",
      latitude: 28.6139,
      longitude: 77.2090,
      radiusMeters: 100.0,
      active: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Staff inside Office 1 geofence gets auto-approved attendance
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_office_ok").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-10",
      checkInTimeMs: 1796900000000,
      checkOutTimeMs: 0,
      checkInLat: 28.6140,
      checkInLng: 77.2091,
      checkInAddress: "Office 1 - Main Hub",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Verified",
      status: "CHECKED_IN",
      locationType: "OFFICE_1",
      targetSiteId: "office_1",
      distanceMeters: 15.0,
      geofenceStatus: "WITHIN_OFFICE_GEOFENCE",
      approvalStatus: "APPROVED",
      approvedBy: "AUTO_OFFICE_GEOFENCE",
      approvedAtMs: 1796900000000,
      markedByUid: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. Staff spoofing APPROVED from outside Office 1 coordinates fails
  await assertFails(
    staffDb.collection("attendance").doc("att_office_spoof").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-10",
      checkInTimeMs: 1796900000000,
      checkOutTimeMs: 0,
      checkInLat: 28.7500,
      checkInLng: 77.4000,
      checkInAddress: "Remote Site",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Verified",
      status: "CHECKED_IN",
      locationType: "OFFICE_1",
      targetSiteId: "office_1",
      distanceMeters: 10.0,
      geofenceStatus: "WITHIN_OFFICE_GEOFENCE",
      approvalStatus: "APPROVED",
      approvedBy: "AUTO_OFFICE_GEOFENCE",
      approvedAtMs: 1796900000000,
      markedByUid: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 3. Staff checking in at CUSTOMER_SITE cannot self-approve
  await assertFails(
    staffDb.collection("attendance").doc("att_site_bad").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-10",
      checkInTimeMs: 1796900000000,
      checkOutTimeMs: 0,
      checkInLat: 28.7500,
      checkInLng: 77.4000,
      checkInAddress: "Customer Tower Site",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Site Selfie",
      status: "CHECKED_IN",
      locationType: "CUSTOMER_SITE",
      targetSiteId: "ticket_123",
      distanceMeters: 25.0,
      geofenceStatus: "SITE_APPROVAL_REQUIRED",
      approvalStatus: "APPROVED",
      approvedBy: "AUTO_OFFICE_GEOFENCE",
      approvedAtMs: 1796900000000,
      markedByUid: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 4. Staff checking in at CUSTOMER_SITE as PENDING succeeds, then Admin approves
  await assertSucceeds(
    staffDb.collection("attendance").doc("att_site_pending").set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      dateKey: "2026-12-10",
      checkInTimeMs: 1796900000000,
      checkOutTimeMs: 0,
      checkInLat: 28.7500,
      checkInLng: 77.4000,
      checkInAddress: "Customer Tower Site",
      checkOutLat: 0,
      checkOutLng: 0,
      checkOutAddress: "",
      selfieNote: "Site Selfie",
      status: "CHECKED_IN",
      locationType: "CUSTOMER_SITE",
      targetSiteId: "ticket_123",
      distanceMeters: 25.0,
      geofenceStatus: "SITE_APPROVAL_REQUIRED",
      approvalStatus: "PENDING",
      approvedBy: "",
      approvedAtMs: 0,
      markedByUid: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("attendance").doc("att_site_pending").update({
      approvalStatus: "APPROVED",
      approvedBy: ADMIN_UID,
      approvedAtMs: 1796900050000,
      updatedAt: nowPast(),
    })
  );
});

test("Staff live locations RBAC (10 staff accounts), checkout tracking stop, and OSM map_config validation", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const otherStaffDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "tech2@gmail.com", email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(OTHER_UID).set({
      userId: OTHER_UID,
      name: "Amit Singh",
      email: "tech2@gmail.com",
      phone: "9876543211",
      role: "STAFF",
      active: true,
      employeeId: "EMP-102",
      createdAt: ts,
      updatedAt: ts,
    });
    for (let i = 3; i <= 10; i++) {
      const uid = `staff_uid_${String(i).padStart(3, "0")}`;
      await db.collection("staff_locations").doc(uid).set({
        userId: uid,
        employeeId: `EMP-${100 + i}`,
        employeeName: `Field Tech ${i}`,
        shiftId: `shift_${i}`,
        latitude: 28.61 + i * 0.01,
        longitude: 77.20 + i * 0.01,
        speedKmh: 32.0,
        gpsDistanceKm: 4.5,
        timestampMs: 1796900000000 + i * 15000,
        trackingActive: true,
        mockLocationFlagged: false,
        checkInLat: 28.61,
        checkInLng: 77.20,
        checkOutLat: 0,
        checkOutLng: 0,
        createdAt: ts,
        updatedAt: ts,
      });
    }
  });

  // 1. Staff 1 & Staff 2 write own live 15s location
  await assertSucceeds(
    staffDb.collection("staff_locations").doc(STAFF_UID).set({
      userId: STAFF_UID,
      employeeId: "EMP-101",
      employeeName: "Ravi Kumar",
      shiftId: "shift_1",
      latitude: 28.6145,
      longitude: 77.2095,
      speedKmh: 45.2,
      gpsDistanceKm: 3.1,
      timestampMs: 1796900015000,
      trackingActive: true,
      mockLocationFlagged: false,
      checkInLat: 28.6139,
      checkInLng: 77.2090,
      checkOutLat: 0,
      checkOutLng: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    otherStaffDb.collection("staff_locations").doc(OTHER_UID).set({
      userId: OTHER_UID,
      employeeId: "EMP-102",
      employeeName: "Amit Singh",
      shiftId: "shift_2",
      latitude: 28.5355,
      longitude: 77.3910,
      speedKmh: 28.0,
      gpsDistanceKm: 1.8,
      timestampMs: 1796900030000,
      trackingActive: true,
      mockLocationFlagged: false,
      checkInLat: 28.5355,
      checkInLng: 77.3910,
      checkOutLat: 0,
      checkOutLng: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Staff 1 can read own location, CANNOT list all or read Staff 2
  await assertSucceeds(
    staffDb.collection("staff_locations").where("userId", "==", STAFF_UID).get()
  );
  await assertFails(staffDb.collection("staff_locations").get());
  await assertFails(staffDb.collection("staff_locations").doc(OTHER_UID).get());
  await assertFails(custDb.collection("staff_locations").doc(STAFF_UID).get());

  // Admin can list all 10 staff locations
  const allSnap = await assertSucceeds(adminDb.collection("staff_locations").get());
  if (allSnap.size !== 10) {
    throw new Error(`Expected 10 staff locations for Admin, got ${allSnap.size}`);
  }

  // Staff marks checkout -> trackingActive = false
  await assertSucceeds(
    staffDb.collection("staff_locations").doc(STAFF_UID).update({
      latitude: 28.6200,
      longitude: 77.2150,
      speedKmh: 0,
      trackingActive: false,
      checkOutLat: 28.6200,
      checkOutLng: 77.2150,
      timestampMs: 1796936000000,
      updatedAt: nowPast(),
    })
  );

  // 2. OSM map_config: blocks tile.openstreetmap.org, allows OpenFreeMap, Admin-only write
  await assertFails(
    adminDb.collection("app_settings").doc("map_config").set({
      providerName: "Forbidden OSM Bulk",
      styleUrl: "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
      attributionText: "© OpenStreetMap contributors",
      maxOfflineZoom: 14,
      maxOfflineTiles: 3000,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("app_settings").doc("map_config").set({
      providerName: "OpenFreeMap Liberty",
      styleUrl: "https://tiles.openfreemap.org/styles/liberty",
      attributionText: "© OpenStreetMap contributors",
      maxOfflineZoom: 14,
      maxOfflineTiles: 3000,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("app_settings").doc("map_config").get());
  await assertFails(
    staffDb.collection("app_settings").doc("map_config").update({
      styleUrl: "https://tiles.openfreemap.org/styles/bright",
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
});

test("Email notification security: customerEmail cannot be spoofed and email_notifications is server-write-only", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();
  const ts = nowPast();

  const validTicketPayload = {
    ticketNumber: "HEN-2026-00901",
    customerUid: CUSTOMER_UID,
    customerId: "CUST-003",
    customerName: "Anam Subscriber",
    customerMobile: "9876543210",
    customerEmail: CUSTOMER_EMAIL,
    address: "Plot 10, Highway Corridor",
    category: "Internet not working",
    description: "No PPPoE session since morning",
    photoUri1: "",
    photoUri2: "",
    latitude: 28.6139,
    longitude: 77.2090,
    preferredAppointmentTime: "As soon as possible",
    assignedStaffUid: "",
    assignedStaffName: "",
    priority: "NORMAL",
    status: "NEW",
    aiCallConsent: false,
    aiOptOut: false,
    aiConfirmationStatus: "PENDING",
    arrivalNotified: false,
    completionNotes: "",
    completionPhotoUri1: "",
    completionPhotoUri2: "",
    customerSignatureData: "",
    completedAtMs: 0,
    reopenCount: 0,
    sourceChannel: "WEB_PORTAL",
    createdBy: CUSTOMER_UID,
    createdAt: ts,
    updatedAt: ts,
  };

  // Customer creating ticket with their own verified email succeeds
  await assertSucceeds(
    custDb.collection("service_tickets").doc("tkt_email_ok").set(validTicketPayload)
  );

  // Customer spoofing another email address fails
  await assertFails(
    custDb.collection("service_tickets").doc("tkt_email_spoof").set({
      ...validTicketPayload,
      customerEmail: "victim@example.com",
    })
  );

  // Customer adding an arbitrary adminEmail override field fails
  await assertFails(
    custDb.collection("service_tickets").doc("tkt_admin_override").set({
      ...validTicketPayload,
      adminEmail: "attacker@example.com",
    })
  );

  // Client writes (even Admin) to email_notifications are denied; only Admin SDK writes
  await assertFails(
    custDb.collection("email_notifications").doc("admin_tkt_email_ok").set({
      ticketId: "tkt_email_ok",
      recipientEmail: "attacker@example.com",
    })
  );
  await assertFails(
    adminDb.collection("email_notifications").doc("admin_tkt_email_ok").set({
      ticketId: "tkt_email_ok",
      recipientEmail: ADMIN_EMAIL,
    })
  );

  // Admin can read email_notifications, customer cannot list them
  await assertSucceeds(adminDb.collection("email_notifications").get());
  await assertFails(custDb.collection("email_notifications").get());

  // Admin can update supportEmail and mailTicketEnabled in company_config; customer can read but never write
  await assertSucceeds(
    adminDb.collection("app_settings").doc("company_config").set({
      companyName: "HIGHWAY EYE NETWORK",
      office1Address: "Office 1",
      office2Address: "Office 2",
      currencyCode: "INR",
      currencySymbol: "₹",
      appLanguage: "English",
      defaultTaxRatePercent: 18,
      supportEmail: "admin@anamnetworks.com",
      mailTicketEnabled: true,
      customerConfirmationMailEnabled: true,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(custDb.collection("app_settings").doc("company_config").get());
  await assertFails(
    custDb.collection("app_settings").doc("company_config").update({
      supportEmail: "attacker@example.com",
      updatedBy: CUSTOMER_UID,
      updatedAt: ts,
    })
  );

  // Inbound EMAIL ticket created with synthetic customerUid can be read, listed, and closed by matching verified customerEmail
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("service_tickets").doc("tkt_inbound_mail_1").set({
      ...validTicketPayload,
      ticketNumber: "HEN-2026-EM0042",
      customerUid: "MAIL_SYNTHETIC_999",
      createdBy: "MAIL_SYNTHETIC_999",
      customerEmail: CUSTOMER_EMAIL,
      senderEmail: CUSTOMER_EMAIL,
      emailSubject: "New Service Ticket via Customer Email",
      emailMessageId: "msg_inbound_42",
      sourceChannel: "EMAIL",
      status: "AVAILABLE",
    });
  });

  await assertSucceeds(custDb.collection("service_tickets").doc("tkt_inbound_mail_1").get());
  await assertSucceeds(
    custDb.collection("service_tickets").where("customerEmail", "==", CUSTOMER_EMAIL).get()
  );
  await assertSucceeds(
    custDb.collection("service_tickets").doc("tkt_inbound_mail_1").update({
      status: "CLOSED",
      priority: "NORMAL",
      reopenCount: 0,
      updatedAt: ts,
    })
  );

  const otherCustomerDb = testEnv
    .authenticatedContext("other_customer_uid", { email: "other.user@example.com", email_verified: true })
    .firestore();
  await assertFails(otherCustomerDb.collection("service_tickets").doc("tkt_inbound_mail_1").get());
  await assertFails(
    otherCustomerDb.collection("service_tickets").doc("tkt_sender_spoof").set({
      ...validTicketPayload,
      customerUid: "other_customer_uid",
      createdBy: "other_customer_uid",
      customerEmail: "other.user@example.com",
      senderEmail: CUSTOMER_EMAIL,
      sourceChannel: "EMAIL",
    })
  );
});

test("Customer QR Portal security: isolates customer records, blocks qrTokenHash writes, allows OPEN ticket pickup", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const cust1Db = testEnv
    .authenticatedContext(CUSTOMER_UID, { phone_number: "+919876543210" })
    .firestore();
  const cust2Db = testEnv
    .authenticatedContext("other_phone_cust_uid", { phone_number: "+919999900000" })
    .firestore();
  const ts = nowPast();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("customers").doc("cust_qr_1").set({
      userId: CUSTOMER_UID,
      customerCode: "HEN-CUST-1001",
      customerId: "HEN-CUST-1001",
      name: "Anil Sharma",
      phone: "+919876543210",
      mobile: "+919876543210",
      serviceId: "BB-90881",
      email: CUSTOMER_EMAIL,
      address: "Plot 22 NH-44",
      planName: "Fiber 100 Mbps",
      aiCallConsent: true,
      aiOptOut: false,
      preferredLanguage: "English / Hindi",
      qrTokenHash: "a".repeat(64),
      qrStatus: "ACTIVE",
      qrUpdatedAtMs: 1796100000000,
      qrIssuedBy: ADMIN_UID,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Customer 1 can read own record, Customer 2 cannot read Customer 1
  await assertSucceeds(cust1Db.collection("customers").doc("cust_qr_1").get());
  await assertFails(cust2Db.collection("customers").doc("cust_qr_1").get());

  // Non-admin cannot modify qrTokenHash or qrStatus
  await assertFails(
    cust1Db.collection("customers").doc("cust_qr_1").update({
      qrStatus: "REVOKED",
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("customers").doc("cust_qr_2").set({
      userId: "cust_2",
      customerCode: "C-2",
      name: "Test",
      phone: "9876500000",
      address: "Road 1",
      planName: "Fiber",
      aiCallConsent: true,
      aiOptOut: false,
      preferredLanguage: "English",
      qrTokenHash: "b".repeat(64),
      qrStatus: "ACTIVE",
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Server creates OPEN Customer QR Portal ticket
  await assertSucceeds(
    cust1Db.collection("service_tickets").doc("tkt_qr_open_1").set({
      ticketNumber: "HEN-2026-00980",
      customerUid: CUSTOMER_UID,
      customerId: "HEN-CUST-1001",
      customerName: "Anil Sharma",
      customerMobile: "+919876543210",
      serviceId: "BB-90881",
      address: "Plot 22 NH-44",
      category: "Internet Not Working",
      description: "Red LOS blinking on ONT router",
      photoUri1: "",
      photoUri2: "",
      photoUrls: ["portal_photo/photo_1"],
      latitude: 0,
      longitude: 0,
      preferredAppointmentTime: "As soon as possible",
      assignedStaffUid: "",
      assignedStaffName: "",
      priority: "NORMAL",
      status: "OPEN",
      resolutionRemarks: "",
      aiCallConsent: true,
      aiOptOut: false,
      aiConfirmationStatus: "PENDING",
      arrivalNotified: false,
      completionNotes: "",
      completionPhotoUri1: "",
      completionPhotoUri2: "",
      customerSignatureData: "",
      completedAtMs: 0,
      reopenCount: 0,
      sourceChannel: "CUSTOMER_QR_PORTAL",
      createdBy: CUSTOMER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Customer 2 cannot view Customer 1's ticket
  await assertFails(cust2Db.collection("service_tickets").doc("tkt_qr_open_1").get());

  // Customer 1 cannot assign staff or alter status to ASSIGNED / IN_PROGRESS / COMPLETED
  await assertFails(
    cust1Db.collection("service_tickets").doc("tkt_qr_open_1").update({
      status: "ASSIGNED",
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      updatedAt: ts,
    })
  );

  // Active staff can list unassigned OPEN pool and self-pickup to ASSIGNED
  await assertSucceeds(
    staffDb.collection("service_tickets")
      .where("assignedStaffUid", "==", "")
      .where("status", "in", ["NEW", "AVAILABLE", "OPEN"])
      .get()
  );
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("tkt_qr_open_1").update({
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      status: "ASSIGNED",
      updatedAt: ts,
    })
  );

  // Admin can update resolutionRemarks / CLOSE
  await assertSucceeds(
    adminDb.collection("service_tickets").doc("tkt_qr_open_1").update({
      status: "CLOSED",
      resolutionRemarks: "Fiber splice restored at DP box",
      updatedAt: ts,
    })
  );

  // qr_rate_limits is server-only
  await assertFails(adminDb.collection("qr_rate_limits").doc("rl_1").get());
  await assertFails(cust1Db.collection("qr_rate_limits").doc("rl_1").set({ count: 1 }));
});

test("Web Portal & Android Self-Ticket Generation: Customer, Staff, and Phone-only users create and claim tickets cleanly", async () => {
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();
  const phoneCustUid = "phone_web_cust_01";
  const phoneCustDb = testEnv
    .authenticatedContext(phoneCustUid, { phone_number: "+919811122233" })
    .firestore();
  const ts = nowPast();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
    // Pre-existing Admin QR customer directory doc for CUSTOMER_UID (must not block repeat tickets)
    await db.collection("customers").doc(CUSTOMER_UID).set({
      userId: CUSTOMER_UID,
      customerCode: "CUST-100",
      name: "Anil Sharma",
      phone: "+919876543210",
      address: "Plot 1",
      planName: "Fiber 100",
      aiCallConsent: true,
      aiOptOut: false,
      preferredLanguage: "English / Hindi",
      qrTokenHash: "c".repeat(64),
      qrStatus: "ACTIVE",
      qrIssuedBy: ADMIN_UID,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Phone-only customer visiting web portal can create users/{uid} even with empty email
  await assertSucceeds(
    phoneCustDb.collection("users").doc(phoneCustUid).set({
      userId: phoneCustUid,
      name: "Customer 2233",
      email: "",
      phone: "+919811122233",
      role: "CUSTOMER",
      active: true,
      employeeId: "CUST-PHONE",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 2. Exact public/app.js Web Portal ticket payload (Customer & Staff)
  const webPayloadBase = {
    ticketNumber: "HEN-2026-0001",
    customerId: "CUST-003",
    customerName: "Anil Sharma",
    customerMobile: "9876543210",
    address: "NH-44 Toll Plaza",
    category: "New CCTV Installation",
    description: "Install 4 IP cameras at gate",
    photoUri1: "",
    photoUri2: "",
    photoUrls: [],
    latitude: 28.6139,
    longitude: 77.209,
    preferredAppointmentTime: "As soon as possible",
    assignedStaffUid: "",
    assignedStaffName: "",
    priority: "URGENT",
    status: "NEW",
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
    customerSignatureData: "",
    completedAtMs: 0,
    reopenCount: 0,
    pdfSharedWithCustomer: false,
    railwireTicketId: "",
    railwireSyncStatus: "NOT_CONNECTED",
    sourceChannel: "WEB_PORTAL",
    createdAt: ts,
    updatedAt: ts,
  };

  await assertSucceeds(
    custDb.collection("app_settings").doc("ticket_counter").set({
      nextNumber: 1,
      updatedBy: CUSTOMER_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    custDb.collection("service_tickets").doc("web_cust_tkt_1").set({
      ...webPayloadBase,
      customerUid: CUSTOMER_UID,
      customerEmail: CUSTOMER_EMAIL,
      createdBy: CUSTOMER_UID,
    })
  );
  await assertSucceeds(
    phoneCustDb.collection("service_tickets").doc("web_phone_tkt_1").set({
      ...webPayloadBase,
      ticketNumber: "HEN-2026-0002",
      customerUid: phoneCustUid,
      createdBy: phoneCustUid,
    })
  );

  // 3. Exact Android CustomerServiceRepository Staff self/on-site ticket payload
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("android_staff_self_tkt").set({
      ...webPayloadBase,
      ticketNumber: "HEN-2026-00003",
      customerUid: STAFF_UID,
      customerId: "ONSITE-EMP-101",
      customerEmail: "walkin@gmail.com",
      photoUri1: "/files/p1.jpg",
      photoUri2: "/files/p2.jpg",
      beforePhotoUri1: "",
      beforePhotoUri2: "",
      status: "AVAILABLE",
      aiCallConsent: true,
      completionPhotoUris: [],
      adminApprovalStatus: "PENDING",
      adminApprovedBy: "",
      railwireLastSyncMs: 0,
      railwireError: "",
      sourceChannel: "APK",
      whatsappSenderPhone: "",
      whatsappMessageId: "",
      createdBy: STAFF_UID,
    })
  );

  // 4. Staff can self-claim available ticket
  await assertSucceeds(
    staffDb.collection("service_tickets").doc("web_cust_tkt_1").update({
      assignedStaffUid: STAFF_UID,
      assignedStaffName: "Ravi Kumar",
      status: "ASSIGNED",
      updatedAt: ts,
    })
  );

  // 5. Legacy tickets collection: Staff & Customer can create self/unassigned ticket and Staff can claim
  await assertSucceeds(
    staffDb.collection("tickets").doc("legacy_self_1").set({
      customerId: STAFF_UID,
      customerName: "Ravi Kumar",
      employeeId: "",
      assigneeName: "",
      category: "FIBER_CUT",
      title: "Self-reported Fiber Cut",
      description: "Line snapped near pole 12",
      locationLabel: "Pole 12 NH-44",
      latitude: 28.61,
      longitude: 77.20,
      priority: "URGENT",
      status: "PENDING",
      photoUri1: "/files/1.jpg",
      photoUri2: "/files/2.jpg",
      completionPhotoUris: [],
      createdBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.collection("tickets").doc("legacy_self_1").update({
      employeeId: STAFF_UID,
      assigneeName: "Ravi Kumar",
      status: "IN_PROGRESS",
      updatedAt: ts,
    })
  );
});

test("Stock Management Module: RBAC, immutable stock_transactions, price protection, multi-location balances, daily reports, and alerts", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const staffDb = testEnv
    .authenticatedContext(STAFF_UID, { email: STAFF_EMAIL, email_verified: true })
    .firestore();
  const custDb = testEnv
    .authenticatedContext(CUSTOMER_UID, { email: CUSTOMER_EMAIL, email_verified: true })
    .firestore();
  const ts = nowPast();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(STAFF_UID).set({
      userId: STAFF_UID,
      name: "Ravi Kumar",
      email: STAFF_EMAIL,
      phone: "9876543210",
      role: "STAFF",
      active: true,
      employeeId: "EMP-101",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // 1. Categories & Suppliers: Admin writes, Staff reads, Customer denied
  await assertSucceeds(
    adminDb.collection("stock_categories").doc("cat_cctv").set({
      name: "CCTV Cameras",
      description: "IP & HD dome/bullet cameras",
      active: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("suppliers").doc("sup_hik").set({
      name: "Hikvision Distributors",
      contactPerson: "Suresh",
      phone: "9876500001",
      email: "sales@hik.example",
      address: "Hyderabad",
      gstin: "36AAACH1234F1Z5",
      active: true,
      updatedBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("stock_categories").get());
  await assertSucceeds(staffDb.collection("suppliers").get());
  await assertFails(
    staffDb.collection("stock_categories").doc("cat_bad").set({
      name: "Bad",
      active: true,
      updatedBy: STAFF_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(custDb.collection("suppliers").get());

  // 2. Products: Admin creates, Staff reads & updates ONLY transactional quantities (no price tampering)
  const prodDoc = {
    name: "Hikvision 2MP IP Camera",
    sku: "HIK-2MP-01",
    barcode: "8901234567890",
    hsnCode: "8525",
    category: "CCTV Cameras",
    brand: "Hikvision",
    purchasePrice: 1400,
    sellingPrice: 2200,
    wholesalePrice: 1950,
    gstRatePercent: 18,
    openingStock: 20,
    purchasedStock: 10,
    salesReturnStock: 0,
    soldStock: 0,
    damagedStock: 0,
    supplierReturnStock: 0,
    adjustmentDelta: 0,
    currentStock: 30,
    minStockAlert: 5,
    supplierId: "sup_hik",
    supplierName: "Hikvision Distributors",
    unit: "Piece",
    purchaseDate: "2026-12-18",
    photoUri: "",
    defaultOfficeId: "office_1",
    shopBalances: { office_1: 20, office_2: 10 },
    allowNegativeStock: false,
    active: true,
    createdBy: ADMIN_UID,
    updatedBy: ADMIN_UID,
    createdAt: ts,
    updatedAt: ts,
  };
  await assertSucceeds(adminDb.collection("products").doc("prod_1").set(prodDoc));
  await assertSucceeds(staffDb.collection("products").get());
  await assertFails(custDb.collection("products").get());

  // Staff transactional sale stock deduction allowed
  await assertSucceeds(
    staffDb.collection("products").doc("prod_1").update({
      soldStock: 2,
      currentStock: 28,
      shopBalances: { office_1: 18, office_2: 10 },
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
  // Staff cannot alter sellingPrice or openingStock
  await assertFails(
    staffDb.collection("products").doc("prod_1").update({
      sellingPrice: 100,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    staffDb.collection("products").doc("prod_1").update({
      openingStock: 999,
      updatedBy: STAFF_UID,
      updatedAt: nowPast(),
    })
  );

  // 3. stock_transactions: Append-only immutable ledger; Staff allowed SALE/RETURN/DAMAGED only
  await assertSucceeds(
    staffDb.collection("stock_transactions").doc("gst_inv1_SALE_prod_1").set({
      idempotencyKey: "gst_inv1_SALE_prod_1",
      productId: "prod_1",
      productName: "Hikvision 2MP IP Camera",
      sku: "HIK-2MP-01",
      category: "CCTV Cameras",
      supplierName: "Hikvision Distributors",
      officeId: "office_1",
      transactionType: "SALE",
      previousQty: 30,
      qtyAdded: 0,
      qtyRemoved: 2,
      newQty: 28,
      unitPrice: 2200,
      referenceNo: "HEN-2026-001",
      referenceDocId: "inv1",
      dateKey: "2026-12-18",
      performedByUid: STAFF_UID,
      performedByName: "Ravi Kumar",
      remarks: "Sold via GST Invoice",
      createdAt: ts,
    })
  );
  // Staff cannot forge ADMIN adjustment or delete/update historical transaction
  await assertFails(
    staffDb.collection("stock_transactions").doc("txn_adj_bad").set({
      idempotencyKey: "txn_adj_bad",
      productId: "prod_1",
      productName: "Hikvision 2MP IP Camera",
      officeId: "office_1",
      transactionType: "ADJUSTMENT_ADD",
      previousQty: 28,
      qtyAdded: 50,
      qtyRemoved: 0,
      newQty: 78,
      dateKey: "2026-12-18",
      performedByUid: STAFF_UID,
      createdAt: ts,
    })
  );
  await assertFails(
    adminDb.collection("stock_transactions").doc("gst_inv1_SALE_prod_1").update({ qtyRemoved: 1 })
  );
  await assertFails(
    adminDb.collection("stock_transactions").doc("gst_inv1_SALE_prod_1").delete()
  );

  // 4. Daily Stock Reports: Admin writes, Staff reads, nobody deletes
  await assertSucceeds(
    adminDb.collection("stock_daily_reports").doc("2026-12-18_office_1_prod_1").set({
      dateKey: "2026-12-18",
      officeId: "office_1",
      productId: "prod_1",
      productName: "Hikvision 2MP IP Camera",
      sku: "HIK-2MP-01",
      category: "CCTV Cameras",
      supplierName: "Hikvision Distributors",
      unit: "Piece",
      openingStock: 20,
      purchasedQty: 10,
      soldQty: 2,
      salesReturnQty: 0,
      supplierReturnQty: 0,
      damagedQty: 0,
      adjustmentNetQty: 0,
      closingStock: 28,
      purchasePrice: 1400,
      sellingPrice: 2200,
      totalPurchaseValue: 39200,
      totalSellingValue: 61600,
      minStockAlert: 5,
      isLowStock: false,
      isOutOfStock: false,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertSucceeds(staffDb.collection("stock_daily_reports").get());
  await assertFails(
    staffDb.collection("stock_daily_reports").doc("2026-12-18_office_1_prod_1").update({ closingStock: 99 })
  );
  await assertFails(
    adminDb.collection("stock_daily_reports").doc("2026-12-18_office_1_prod_1").delete()
  );

  // 5. Stock Alerts: Staff/Admin create, Admin resolves, nobody deletes
  await assertSucceeds(
    staffDb.collection("stock_alerts").doc("alert_1").set({
      productId: "prod_1",
      productName: "Hikvision 2MP IP Camera",
      sku: "HIK-2MP-01",
      officeId: "office_1",
      alertType: "LOW_STOCK",
      severity: "WARNING",
      currentStock: 4,
      minStockAlert: 5,
      message: "Low stock: Hikvision 2MP IP Camera has 4 Piece remaining.",
      status: "ACTIVE",
      triggeredByUid: STAFF_UID,
      triggeredByName: "Ravi Kumar",
      acknowledgedBy: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    staffDb.collection("stock_alerts").doc("alert_1").update({ status: "RESOLVED", updatedAt: nowPast() })
  );
  await assertSucceeds(
    adminDb.collection("stock_alerts").doc("alert_1").update({
      status: "RESOLVED",
      acknowledgedBy: ADMIN_UID,
      updatedAt: nowPast(),
    })
  );
  await assertFails(adminDb.collection("stock_alerts").doc("alert_1").delete());
});
