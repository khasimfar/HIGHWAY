# Highway Eye Network — Production Deployment Guide (GitHub Pages + Firebase Backend)

## 1. Architecture Overview
- **Static Web Frontend (`public/`)**: Hosted on **GitHub Pages** from branch `main` at **`https://tickets.anamnetworks.com`**.
  - `public/CNAME` -> `tickets.anamnetworks.com`
  - `public/.nojekyll` -> Ensures `public/.well-known/assetlinks.json` is served publicly for Android App Links verification.
  - `public/customer.html` -> Separate Customer-only QR + Mobile OTP Ticket Raising & Status Portal (`https://tickets.anamnetworks.com/customer.html?qt=<token>`), with Firebase Storage complaint photo upload (`complaint_photos/{uid}/...`).
  - `public/404.html` -> SPA fallback for `/support`, `/ticket`, `/customer`, `/apk`, `/barcode`, `/bill`, `/attendance`, and `/map`.
- **Backend & Database**: Hosted on **Firebase** project `gen-lang-client-0087227699` (Firestore database `ai-studio-android-highwaye-97ded8f8-df1a-467d-986f-d5589fba4ad3`, Firebase Authentication, Firebase Storage `storage.rules`, and Cloud Functions v2 in `functions/`).

---

## 2. Production DNS & GitHub Repository Settings
1. **DNS Record (in your domain registrar for `anamnetworks.com`)**:
   - Add a `CNAME` record:
     - **Host / Name**: `tickets`
     - **Target / Value**: `<YOUR_GITHUB_USERNAME>.github.io`
2. **GitHub Repository Settings -> Pages**:
   - **Source**: **GitHub Actions** (uses `.github/workflows/static.yml` targeting `main` and uploading `./public`).
   - **Custom domain**: `tickets.anamnetworks.com` (enable **Enforce HTTPS** once DNS propagates and TLS certificate issues).
3. **Firebase Authentication & App Check**:
   - Open **Firebase Console -> Project `gen-lang-client-0087227699` -> Authentication -> Settings -> Authorized domains** and add **`tickets.anamnetworks.com`** (and `www.anamnetworks.com`).
   - Under **Authentication -> Sign-in method**, enable **Phone** authentication (required for Customer QR OTP login).
   - Under **Storage**, ensure Firebase Storage is initialized with the default bucket (`gen-lang-client-0087227699.firebasestorage.app`) for `storage.rules`.
   - *(Optional Production Hardening)* Register your Web App Check reCAPTCHA v3/Enterprise site key in `public/customer.html` (`<meta name="firebase-appcheck-site-key" content="...">`) and set `ENFORCE_APP_CHECK=true` in `functions/.env`.

---

## 3. Deploy Firebase Backend (Functions, Firestore Rules & Storage Rules) Separately
Run locally in your terminal (never commit `functions/.env` or secrets):

```bash
firebase login
firebase use gen-lang-client-0087227699

# Optional WhatsApp / RailWire secrets if enabled:
# firebase functions:secrets:set META_ACCESS_TOKEN
# firebase functions:secrets:set META_APP_SECRET
# firebase functions:secrets:set META_WEBHOOK_VERIFY_TOKEN

# Install, test, and build Functions
cd functions
npm install
npm test
npm run build
cd ..

# Deploy Firestore security rules, Storage rules & Cloud Functions backend
firebase deploy --only firestore:rules,storage,functions
```

---

## 4. Commit & Push to `main` to Trigger GitHub Pages Deployment
From your repository root:

```bash
git status
git add .
git commit -m "Configure production GitHub Pages deployment for tickets.anamnetworks.com"
git push origin main
```

Note: `public/apk/highway-eye.apk` is ~93.5 MiB (below GitHub's 100 MiB per-file limit). If future builds exceed 100 MiB, host the APK in GitHub Releases and point `public/index.html` / `public/apk/version.json` to that release asset URL.

---

## 5. Post-Deployment Verification
1. Open **GitHub Repository -> Actions -> Deploy static content to Pages** and confirm the workflow succeeds cleanly on `main`.
2. Verify live endpoints:
   - `https://tickets.anamnetworks.com` (loads Service Desk & Portal)
   - `https://tickets.anamnetworks.com/customer.html` (loads Customer QR + Mobile OTP Portal)
   - `https://tickets.anamnetworks.com/.well-known/assetlinks.json` (returns HTTP 200 JSON)
   - `https://tickets.anamnetworks.com/apk/version.json` (returns APK metadata)
3. Sign in on `https://tickets.anamnetworks.com` via Google Sign-In and verify Customer QR generation, OTP login, complaint photo upload to Firebase Storage, and live sync with Android APK.
