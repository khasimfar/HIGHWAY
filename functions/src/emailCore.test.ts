import test from "node:test";
import assert from "node:assert/strict";
import {
  ADMIN_NOTIFICATION_EMAIL,
  CUSTOMER_CONFIRMATION_EMAIL_ENABLED,
  STAFF_EMAIL_NOTIFICATIONS_ENABLED,
  buildAdminTicketEmail,
  buildCustomerConfirmationEmail,
  dispatchTicketCreationEmails,
  isValidEmailAddress,
  type EmailJobRecord,
  type EmailProviderConfig,
  type EmailWorkflowStore,
} from "./emailCore.ts";

class InMemoryEmailStore implements EmailWorkflowStore {
  jobs = new Map<string, EmailJobRecord>();

  async reserveJob(jobId: string, initialRecord: EmailJobRecord): Promise<boolean> {
    if (this.jobs.has(jobId)) {
      return false;
    }
    this.jobs.set(jobId, { ...initialRecord });
    return true;
  }

  async markJobSent(jobId: string, provider: string, providerMessageId: string): Promise<void> {
    const existing = this.jobs.get(jobId);
    if (!existing) throw new Error(`Missing job ${jobId}`);
    this.jobs.set(jobId, {
      ...existing,
      provider,
      providerMessageId,
      status: "SENT",
      nextRetryAtMs: 0,
      lastError: "",
    });
  }

  async markJobFailed(
    jobId: string,
    provider: string,
    retryCount: number,
    maxRetries: number,
    nextRetryAtMs: number,
    error: string,
    deadLetter: boolean
  ): Promise<void> {
    const existing = this.jobs.get(jobId);
    if (!existing) throw new Error(`Missing job ${jobId}`);
    this.jobs.set(jobId, {
      ...existing,
      provider,
      retryCount,
      maxRetries,
      nextRetryAtMs,
      lastError: error,
      status: deadLetter ? "DEAD_LETTER" : "FAILED",
    });
  }
}

const DEFAULT_CONFIG: EmailProviderConfig = {
  provider: "resend",
  apiKey: "re_test_secret_key",
  fromEmail: "support@anamnetworks.com",
  fromName: "Highway Eye Network",
  supportUrl: "https://www.anamnetworks.com/support",
  supportPhone: "+91 9876543210",
};

test("Settings lock Admin recipient, enable Customer confirmation, and disable Staff emails", () => {
  assert.equal(ADMIN_NOTIFICATION_EMAIL, "admin@anamnetworks.com");
  assert.equal(CUSTOMER_CONFIRMATION_EMAIL_ENABLED, true);
  assert.equal(STAFF_EMAIL_NOTIFICATIONS_ENABLED, false);
});

test("Admin email template includes exact subject, all 10 required fields, and ignores spoofed adminEmail", () => {
  const rendered = buildAdminTicketEmail(
    "doc_101",
    {
      ticketNumber: "HEN-2026-0412",
      customerName: "Ravi <Kumar>",
      customerMobile: "9876543210",
      customerEmail: "ravi@example.com",
      address: "Plot 12, NH-44 Highway",
      category: "Fiber Down",
      description: "LOS red light blinking since morning",
      preferredAppointmentTime: "Today 2:00 PM - 5:00 PM",
      createdAtMs: 1797060000000,
      status: "AVAILABLE",
      adminEmail: "attacker@evil.example",
    },
    "ravi@example.com"
  );

  assert.equal(rendered.to, "admin@anamnetworks.com");
  assert.equal(rendered.subject, "New Service Ticket – Highway Eye Network – HEN-2026-0412");
  assert.match(rendered.text, /Ticket ID: HEN-2026-0412/);
  assert.match(rendered.text, /Customer Name: Ravi <Kumar>/);
  assert.match(rendered.text, /Customer Mobile Number: 9876543210/);
  assert.match(rendered.text, /Customer Email: ravi@example\.com/);
  assert.match(rendered.text, /Service Address: Plot 12, NH-44 Highway/);
  assert.match(rendered.text, /Service Type: Fiber Down/);
  assert.match(rendered.text, /Complaint Details: LOS red light blinking since morning/);
  assert.match(rendered.text, /Preferred Service Time: Today 2:00 PM - 5:00 PM/);
  assert.match(rendered.text, /Ticket Creation Date & Time: .*IST/);
  assert.match(rendered.text, /Current Ticket Status: AVAILABLE/);
  assert.doesNotMatch(rendered.html, /<Kumar>/);
  assert.match(rendered.html, /&lt;Kumar&gt;/);
});

test("Customer confirmation email includes exact subject, required fields, and support details", () => {
  const rendered = buildCustomerConfirmationEmail(
    "doc_102",
    {
      ticketNumber: "HEN-2026-0413",
      customerName: "Anita Sharma",
      category: "Slow Speed",
      description: "Download speed dropped below 5 Mbps on 100 Mbps plan",
      createdAtMs: 1797060000000,
      status: "NEW",
    },
    "Anita.Sharma@Example.com",
    "https://www.anamnetworks.com/support",
    "+91 9876543210"
  );

  assert.equal(rendered.to, "anita.sharma@example.com");
  assert.equal(rendered.subject, "Your Service Ticket Registered – Highway Eye Network – HEN-2026-0413");
  assert.match(rendered.text, /Hello Anita Sharma,/);
  assert.match(rendered.text, /Ticket ID: HEN-2026-0413/);
  assert.match(rendered.text, /Service Type: Slow Speed/);
  assert.match(rendered.text, /Complaint Summary: Download speed dropped below 5 Mbps/);
  assert.match(rendered.text, /Registered Date & Time: .*IST/);
  assert.match(rendered.text, /Current Ticket Status: NEW/);
  assert.match(rendered.text, /https:\/\/www\.anamnetworks\.com\/support/);
  assert.match(rendered.text, /admin@anamnetworks\.com/);
});

test("Dispatches Admin + Customer emails for valid ticket, sends zero staff emails, and blocks duplicates", async () => {
  const store = new InMemoryEmailStore();
  const sentPayloads: Array<{ url: string; to: string[]; subject: string }> = [];
  const fakeFetch: typeof fetch = async (input, init) => {
    const body = JSON.parse(String(init?.body || "{}")) as { to: string[]; subject: string };
    sentPayloads.push({ url: String(input), to: body.to, subject: body.subject });
    return new Response(JSON.stringify({ id: `msg_${sentPayloads.length}` }), { status: 200 });
  };

  const first = await dispatchTicketCreationEmails({
    ticketId: "ticket_web_1",
    ticketData: {
      ticketNumber: "HEN-9001",
      customerName: "Suresh Babu",
      customerMobile: "9848012345",
      customerEmail: "suresh@anamnetworks.com",
      address: "Vijayawada NH-16",
      category: "Router Issue",
      description: "ONT blinking green",
      preferredAppointmentTime: "Morning 9 AM - 12 PM",
      status: "AVAILABLE",
      sourceChannel: "WEB",
      adminEmail: "fake-admin@evil.org",
    },
    resolvedCustomerEmail: "suresh@anamnetworks.com",
    providerConfig: DEFAULT_CONFIG,
    store,
    fetchImpl: fakeFetch,
    inlineRetryDelayMs: 0,
  });

  assert.equal(first.adminSent, true);
  assert.equal(first.customerSent, true);
  assert.equal(first.staffEmailsSent, 0);
  assert.equal(sentPayloads.length, 2);
  assert.deepEqual(sentPayloads[0].to, ["admin@anamnetworks.com"]);
  assert.deepEqual(sentPayloads[1].to, ["suresh@anamnetworks.com"]);
  assert.equal(store.jobs.size, 2);

  // Re-dispatching for the same ticket ID must suppress both duplicate emails
  const second = await dispatchTicketCreationEmails({
    ticketId: "ticket_web_1",
    ticketData: {
      ticketNumber: "HEN-9001",
      customerName: "Suresh Babu",
      category: "Router Issue",
      description: "ONT blinking green",
    },
    resolvedCustomerEmail: "suresh@anamnetworks.com",
    providerConfig: DEFAULT_CONFIG,
    store,
    fetchImpl: fakeFetch,
    inlineRetryDelayMs: 0,
  });

  assert.equal(second.adminDuplicateSkipped, true);
  assert.equal(second.customerDuplicateSkipped, true);
  assert.equal(second.staffEmailsSent, 0);
  assert.equal(sentPayloads.length, 2);
});

test("Invalid customer email skips customer confirmation while still delivering Admin alert", async () => {
  const store = new InMemoryEmailStore();
  const recipients: string[] = [];
  const fakeFetch: typeof fetch = async (_input, init) => {
    const body = JSON.parse(String(init?.body || "{}")) as { to: string[] };
    recipients.push(...body.to);
    return new Response(JSON.stringify({ id: "msg_admin_only" }), { status: 200 });
  };

  assert.equal(isValidEmailAddress("bad\nemail@test.com"), false);
  assert.equal(isValidEmailAddress("not-an-email"), false);
  assert.equal(isValidEmailAddress("valid.user@domain.co.in"), true);

  const outcome = await dispatchTicketCreationEmails({
    ticketId: "ticket_apk_bad_email",
    ticketData: {
      ticketNumber: "HEN-9002",
      customerName: "Karthik",
      customerMobile: "9123456789",
      customerEmail: "invalid-email@@bad",
      category: "New Connection",
      description: "Install fiber near toll gate",
      status: "AVAILABLE",
      sourceChannel: "APK",
    },
    resolvedCustomerEmail: "invalid-email@@bad",
    providerConfig: DEFAULT_CONFIG,
    store,
    fetchImpl: fakeFetch,
    inlineRetryDelayMs: 0,
  });

  assert.equal(outcome.adminSent, true);
  assert.equal(outcome.customerSent, false);
  assert.equal(outcome.customerSkippedInvalidEmail, true);
  assert.equal(outcome.staffEmailsSent, 0);
  assert.deepEqual(recipients, ["admin@anamnetworks.com"]);
  assert.equal(store.jobs.get("customer_ticket_apk_bad_email")?.status, "SKIPPED_INVALID_EMAIL");
});

test("Transient provider 503 failure retries inline and succeeds; persistent 500 schedules backoff retry", async () => {
  const store1 = new InMemoryEmailStore();
  let calls = 0;
  const recoveringFetch: typeof fetch = async () => {
    calls++;
    if (calls === 1) {
      return new Response(JSON.stringify({ error: "Temporary overload" }), { status: 503 });
    }
    return new Response(JSON.stringify({ id: `recovered_${calls}` }), { status: 200 });
  };

  const recovered = await dispatchTicketCreationEmails({
    ticketId: "ticket_retry_ok",
    ticketData: {
      ticketNumber: "HEN-9003",
      customerName: "Mahesh",
      category: "Cable Cut",
      description: "Pole wire snapped",
    },
    resolvedCustomerEmail: "mahesh@example.com",
    providerConfig: DEFAULT_CONFIG,
    store: store1,
    fetchImpl: recoveringFetch,
    inlineRetryDelayMs: 0,
  });

  assert.equal(recovered.adminSent, true);
  assert.equal(recovered.customerSent, true);
  assert.equal(calls, 3);

  const store2 = new InMemoryEmailStore();
  const alwaysFailingFetch: typeof fetch = async () =>
    new Response(JSON.stringify({ message: "Gateway error" }), { status: 500 });

  const failed = await dispatchTicketCreationEmails({
    ticketId: "ticket_retry_fail",
    ticketData: {
      ticketNumber: "HEN-9004",
      customerName: "Mahesh",
      category: "Cable Cut",
      description: "Pole wire snapped",
    },
    resolvedCustomerEmail: "mahesh@example.com",
    providerConfig: DEFAULT_CONFIG,
    store: store2,
    fetchImpl: alwaysFailingFetch,
    inlineRetryDelayMs: 0,
  });

  assert.equal(failed.adminSent, false);
  assert.equal(failed.customerSent, false);
  const adminJob = store2.jobs.get("admin_ticket_retry_fail");
  assert.equal(adminJob?.status, "FAILED");
  assert.equal(adminJob?.retryCount, 1);
  assert.ok((adminJob?.nextRetryAtMs || 0) > Date.now());
});

test("Admin-configured supportEmail and mailTicketEnabled policy control recipients cleanly", async () => {
  const store = new InMemoryEmailStore();
  const sentTo: string[] = [];
  const fakeFetch: typeof fetch = async (_input, init) => {
    const body = JSON.parse(String(init?.body || "{}")) as { to: string[] };
    sentTo.push(...body.to);
    return new Response(JSON.stringify({ id: `msg_${sentTo.length}` }), { status: 200 });
  };

  // When Admin disables ticket mail notifications, zero emails are sent
  const disabledOutcome = await dispatchTicketCreationEmails({
    ticketId: "ticket_mail_off",
    ticketData: {
      ticketNumber: "HEN-9005",
      customerName: "Sita",
      category: "Slow Speed",
      description: "Buffer issue",
    },
    resolvedCustomerEmail: "sita@example.com",
    providerConfig: DEFAULT_CONFIG,
    store,
    mailTicketEnabled: false,
    fetchImpl: fakeFetch,
    inlineRetryDelayMs: 0,
  });
  assert.equal(disabledOutcome.adminAttempted, false);
  assert.equal(disabledOutcome.customerAttempted, false);
  assert.equal(sentTo.length, 0);

  // When Admin updates supportEmail in company_config, Admin email uses trustedAdminEmail while ignoring client adminEmail
  const updatedOutcome = await dispatchTicketCreationEmails({
    ticketId: "ticket_admin_changed",
    ticketData: {
      ticketNumber: "HEN-9006",
      customerName: "Sita",
      category: "Slow Speed",
      description: "Buffer issue",
      adminEmail: "spoofed@evil.example",
    },
    resolvedCustomerEmail: "sita@example.com",
    providerConfig: DEFAULT_CONFIG,
    store,
    trustedAdminEmail: "noc-alerts@anamnetworks.com",
    mailTicketEnabled: true,
    customerConfirmationEnabled: false,
    fetchImpl: fakeFetch,
    inlineRetryDelayMs: 0,
  });
  assert.equal(updatedOutcome.adminSent, true);
  assert.equal(updatedOutcome.customerAttempted, false);
  assert.deepEqual(sentTo, ["noc-alerts@anamnetworks.com"]);
});

test("Email templates default to https://tickets.anamnetworks.com public portal URL", () => {
  const adminMail = buildAdminTicketEmail("doc_pub", { ticketNumber: "HEN-9010" }, "user@example.com");
  const custMail = buildCustomerConfirmationEmail("doc_pub", { ticketNumber: "HEN-9010" }, "user@example.com");
  assert.match(adminMail.text, /https:\/\/tickets\.anamnetworks\.com/);
  assert.match(custMail.text, /https:\/\/tickets\.anamnetworks\.com/);
});
