# Highway Eye Network — Ticket Email Notification Setup & Deployment Guide

## 1. Notification Behavior Summary
- **Admin Notification Email**: `admin@anamnetworks.com` (locked server-side; clients cannot alter or override recipient).
- **Customer Confirmation Email**: **ENABLED** (validated format before sending; skipped cleanly if missing/invalid while still notifying Admin).
- **Staff Email Notifications**: **DISABLED** (no emails are ever queued or delivered to employees/staff).
- **Trigger & Idempotency**: `onServiceTicketCreated` triggers on newly created documents in `service_tickets/{ticketId}` only (updates do not re-trigger emails) and writes idempotency tracking jobs in `email_notifications/{jobId}`.

---

## 2. Configure Email Provider & Verified Sender Domain
Choose any supported transactional provider (`resend`, `sendgrid`, `brevo`, `postmark`, or custom HTTPS `webhook`) and verify your sender domain (`anamnetworks.com` DNS records: SPF, DKIM, and DMARC).

Create `functions/.env` (never commit secrets here—only non-secret config):
```env
EMAIL_PROVIDER=resend
EMAIL_FROM=support@anamnetworks.com
EMAIL_FROM_NAME=Highway Eye Network
EMAIL_SUPPORT_URL=https://www.anamnetworks.com/support
EMAIL_SUPPORT_PHONE=+91-XXXXXXXXXX
```

---

## 3. Store API Key in Google Cloud Secret Manager
Never store SMTP credentials or API keys in Android APK, web frontend, or git-tracked `.env` files. Set `EMAIL_API_KEY` via Firebase Secret Manager:

```bash
firebase login
firebase use gen-lang-client-0087227699
firebase functions:secrets:set EMAIL_API_KEY
```

Grant your Cloud Functions runtime access to `EMAIL_API_KEY` when prompted during deployment.

---

## 4. Install Functions Dependencies, Build & Deploy
From the project root:

```bash
cd functions
npm install
npm run build
cd ..

firebase deploy --only functions,firestore:rules,hosting
```

To deploy only Cloud Functions:
```bash
firebase deploy --only functions
```

---

## 5. Verification & Testing Instructions
1. **Cloud Function Core Unit Tests (no network/secrets required)**:
   ```bash
   node --test functions/src/emailCore.test.ts
   ```
2. **Android Unit & Compose UI Tests**:
   ```bash
   ./gradlew :app:testDebugUnitTest --console=plain
   ```
3. **End-to-End Staging / Live Test**:
   - After deploying Functions with `EMAIL_API_KEY` set and sender domain verified, submit a test ticket from:
     - **Website**: `https://www.anamnetworks.com/support`
     - **Android APK**: Service Tickets & AI Calls screen -> New Complaint
   - Verify:
     - Generated Ticket ID (`HEN-YYYY-...`) displays immediately in the UI.
     - Admin email arrives at `admin@anamnetworks.com` with subject `New Service Ticket – Highway Eye Network – [Ticket ID]`.
     - Customer confirmation email arrives at the customer's registered email with subject `Your Service Ticket Registered – Highway Eye Network – [Ticket ID]`.
     - Zero ticket emails are sent to staff accounts.
     - Inspect delivery status in Firestore `email_notifications/admin_<ticketId>` and `email_notifications/customer_<ticketId>` (Admin view only), or call `retryTicketEmailNotification` (Admin-only) if retrying a failed delivery.
