import test from "node:test";
import assert from "node:assert/strict";
import {
  extractTicketNumberFromEmail,
  isAutoReplyOrSystemEmail,
  parseInboundEmailPayload,
  parseStructuredMailTicketFields,
  processInboundEmailEvent,
  stripHtmlToText,
  verifyWebhookSecret,
  type InboundCustomerIdentity,
  type InboundEmailStore,
  type MatchedExistingTicket,
} from "./inboundEmailCore.ts";

class InMemoryInboundStore implements InboundEmailStore {
  events = new Map<string, Record<string, unknown>>();
  customers = new Map<string, InboundCustomerIdentity>();
  tickets = new Map<string, MatchedExistingTicket & Record<string, unknown>>();
  replies: Array<{ ticketNumber: string; snippet: string }> = [];
  seq = 1;

  async reserveInboundEvent(eventId: string, metadata: { messageId: string; senderEmail: string; subject: string }): Promise<boolean> {
    if (this.events.has(eventId)) return false;
    this.events.set(eventId, { ...metadata, action: "PROCESSING" });
    return true;
  }

  async finalizeInboundEvent(eventId: string, outcome: { action: string; ticketId: string; ticketNumber: string; reason: string }): Promise<void> {
    const prev = this.events.get(eventId) || {};
    this.events.set(eventId, { ...prev, ...outcome });
  }

  async findCustomerByEmail(email: string): Promise<InboundCustomerIdentity | null> {
    return this.customers.get(email.toLowerCase()) || null;
  }

  async findTicketByNumber(ticketNumber: string): Promise<MatchedExistingTicket | null> {
    for (const t of this.tickets.values()) {
      if (t.ticketNumber === ticketNumber) return t;
    }
    return null;
  }

  async findOpenTicketBySenderEmail(senderEmail: string): Promise<MatchedExistingTicket | null> {
    for (const t of this.tickets.values()) {
      if (t.customerEmail === senderEmail && t.status !== "CLOSED") return t;
    }
    return null;
  }

  async createEmailServiceTicket(payload: {
    customerUid: string;
    customerId: string;
    customerName: string;
    customerMobile: string;
    customerEmail: string;
    address: string;
    category: string;
    description: string;
    senderEmail: string;
    emailSubject: string;
    emailMessageId: string;
  }): Promise<{ ticketId: string; ticketNumber: string }> {
    const num = `HEN-2026-EM${String(this.seq++).padStart(4, "0")}`;
    const id = `tkt_${this.seq}`;
    this.tickets.set(id, {
      id,
      ticketNumber: num,
      assignedStaffUid: "",
      status: "AVAILABLE",
      dailyWorkLogs: [],
      ...payload,
    });
    return { ticketId: id, ticketNumber: num };
  }

  async appendEmailReplyToTicket(params: {
    ticket: MatchedExistingTicket;
    senderEmail: string;
    senderName: string;
    subject: string;
    replySnippet: string;
  }): Promise<void> {
    this.replies.push({ ticketNumber: params.ticket.ticketNumber, snippet: params.replySnippet });
    const existing = this.tickets.get(params.ticket.id);
    if (existing) {
      existing.dailyWorkLogs = [...existing.dailyWorkLogs, `${params.senderName}: ${params.replySnippet}`];
    }
  }
}

test("verifyWebhookSecret validates Bearer and x-webhook-secret in constant time", () => {
  assert.equal(verifyWebhookSecret({ authorization: "Bearer my-super-secret" }, "my-super-secret"), true);
  assert.equal(verifyWebhookSecret({ "x-webhook-secret": "my-super-secret" }, "my-super-secret"), true);
  assert.equal(verifyWebhookSecret({ authorization: "Bearer wrong-secret" }, "my-super-secret"), false);
  assert.equal(verifyWebhookSecret({}, "my-super-secret"), false);
  assert.equal(verifyWebhookSecret({ authorization: "Bearer anything" }, ""), false);
});

test("parseInboundEmailPayload handles SendGrid/Resend/Mail QR payloads and strips unsafe HTML", () => {
  const htmlClean = stripHtmlToText(
    "<div>Hello<script>alert(1)</script><br/>Router red light blinking &amp; no net</div>"
  );
  assert.equal(htmlClean.includes("alert"), false);
  assert.equal(htmlClean.includes("Router red light blinking & no net"), true);

  const parsed = parseInboundEmailPayload({
    from: "Anita Sharma <anita.sharma@example.com>",
    to: "admin@anamnetworks.com",
    subject: "New Service Ticket – Fiber cable cut",
    text: [
      "RAISE SERVICE TICKET - HIGHWAY EYE NETWORK",
      "Customer: Anita Sharma",
      "Mobile: 9876501234",
      "Category: Fiber cable cut",
      "Address: Sector 15 Noida",
      "Issue: Cable snapped near pole 12",
    ].join("\n"),
    messageId: "<msg-001@mail.example.com>",
  });

  assert.equal(parsed.senderEmail, "anita.sharma@example.com");
  assert.equal(parsed.senderName, "Anita Sharma");
  assert.equal(parsed.messageId, "msg-001@mail.example.com");

  const structured = parseStructuredMailTicketFields(parsed);
  assert.equal(structured.customerName, "Anita Sharma");
  assert.equal(structured.customerMobile, "9876501234");
  assert.equal(structured.category, "Fiber cable cut");
  assert.equal(structured.address, "Sector 15 Noida");
  assert.equal(structured.description.includes("Cable snapped near pole 12"), true);
});

test("isAutoReplyOrSystemEmail blocks self-send loops and automated mailers", () => {
  const selfSend = parseInboundEmailPayload({
    from: "Highway Eye <admin@anamnetworks.com>",
    subject: "New Service Ticket",
    text: "Loop test",
  });
  assert.equal(isAutoReplyOrSystemEmail(selfSend, ["admin@anamnetworks.com"]), true);

  const autoReply = parseInboundEmailPayload({
    from: "customer@example.com",
    subject: "Re: Support",
    text: "I am on vacation",
    headers: { "Auto-Submitted": "auto-replied" },
  });
  assert.equal(isAutoReplyOrSystemEmail(autoReply, ["admin@anamnetworks.com"]), true);

  const normalCustomer = parseInboundEmailPayload({
    from: "customer@example.com",
    subject: "Internet down",
    text: "Please help",
  });
  assert.equal(isAutoReplyOrSystemEmail(normalCustomer, ["admin@anamnetworks.com"]), false);
});

test("processInboundEmailEvent creates EMAIL service ticket linked to registered customer, merges replies, and deduplicates", async () => {
  const store = new InMemoryInboundStore();
  store.customers.set("anita@example.com", {
    customerUid: "uid_anita_1",
    customerId: "CUS-101",
    customerName: "Anita Sharma",
    customerMobile: "9876501234",
  });

  const payload1 = {
    from: "Anita <anita@example.com>",
    to: "admin@anamnetworks.com",
    subject: "Internet not working at Sector 15",
    text: "PPPoE down since 8 AM",
    messageId: "resend-msg-100",
  };

  const first = await processInboundEmailEvent({
    rawBody: payload1,
    trustedSupportEmails: ["admin@anamnetworks.com"],
    store,
  });
  assert.equal(first.status, "CREATED");
  assert.equal(first.ticketNumber, "HEN-2026-EM0001");
  const created = [...store.tickets.values()][0];
  assert.equal(created.customerUid, "uid_anita_1");
  assert.equal(created.customerEmail, "anita@example.com");

  // Duplicate delivery with same messageId must be ignored
  const dup = await processInboundEmailEvent({
    rawBody: payload1,
    trustedSupportEmails: ["admin@anamnetworks.com"],
    store,
  });
  assert.equal(dup.status, "DUPLICATE");
  assert.equal(store.tickets.size, 1);

  // Follow-up reply referencing HEN-2026-EM0001 merges into existing ticket
  assert.equal(extractTicketNumberFromEmail("Re: HEN-2026-EM0001 update", ""), "HEN-2026-EM0001");
  const replyRes = await processInboundEmailEvent({
    rawBody: {
      from: "anita@example.com",
      to: "admin@anamnetworks.com",
      subject: "Re: Your Service Ticket Registered – HEN-2026-EM0001",
      text: "Gate is open after 2 PM for technician.",
      messageId: "resend-msg-101",
    },
    trustedSupportEmails: ["admin@anamnetworks.com"],
    store,
  });
  assert.equal(replyRes.status, "MERGED_REPLY");
  assert.equal(replyRes.ticketNumber, "HEN-2026-EM0001");
  assert.equal(store.tickets.size, 1);
  assert.equal(store.replies.length, 1);
});
