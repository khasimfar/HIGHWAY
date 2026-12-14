# Highway Eye Network — Android APK & AAB Update Guide

This project uses **Native Android (Kotlin + Jetpack Compose + Gradle Kotlin DSL)** with Firebase (`com.aistudio.highwayeye.xkmqvp`).

---

## 1. Keep App Identity & Bump Version (`app/build.gradle.kts`)

Never change `applicationId` (`com.aistudio.highwayeye.xkmqvp`) between releases—changing it causes Android and Google Play to treat the build as a brand-new app instead of an update.

Inside `app/build.gradle.kts` -> `android.defaultConfig`:
- Increment `versionCode` strictly by at least `1` on every release (currently `1` -> set to `2`, `3`, etc.).
- Update `versionName` for display (currently `"1.0"` -> e.g. `"1.1.0"`).

```kotlin
defaultConfig {
    applicationId = "com.aistudio.highwayeye.xkmqvp"
    minSdk = 24
    targetSdk = 36
    versionCode = 2
    versionName = "1.1.0"
}
```

---

## 2. Signing Requirements

### Important Rules
- **Do NOT modify `debug.keystore`, `debug.keystore.base64`, or the `signingConfigs` / `buildTypes` blocks in `app/build.gradle.kts`.**
- Store API keys (such as `MAPS_API_KEY`) in the **AI Studio Secrets panel** (do not hardcode keys or use `local.properties`).

### Release Keystore & Environment Variables
The `release` signing config reads credentials from environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`, key alias `upload`).

1. If generating APKs/AABs inside AI Studio, use the **settings/export menu** directly.
2. If exporting to Android Studio / CI to publish to Google Play:
   - Generate or supply your upload keystore (`my-upload-key.jks`, alias `upload`) via `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD`.
   - Extract the release SHA-1 and SHA-256 fingerprints:
     ```bash
     keytool -list -v -keystore my-upload-key.jks -alias upload
     ```
   - **Critical for Google Sign-In & Firebase:** Add **both** your upload key's and Google Play App Signing's SHA-1 / SHA-256 fingerprints in **Firebase Console -> Project Settings -> Your Apps (`com.aistudio.highwayeye.xkmqvp`)**, then download the updated `google-services.json` if needed. Without the release SHA-1/SHA-256 registered, Google Sign-In (`CredentialManager`) will fail on release APKs/AABs.

---

## 3. Build Outputs

Run Gradle directly (in this cloud container use `gradle`, not `./gradlew`):

- **Debug APK (internal testing):**
  ```bash
  gradle :app:assembleDebug
  ```
- **Release APK (direct sideload testing):**
  ```bash
  gradle :app:assembleRelease
  ```
- **Release AAB (recommended for Google Play Console):**
  ```bash
  gradle :app:bundleRelease
  ```

---

## 4. Pre-Release Testing & Verification Checklist

1. **Automated Tests:**
   - Android unit tests:
     ```bash
     gradle :app:testDebugUnitTest
     ```
   - Firestore security rules suite (`11` test suites):
     ```bash
     firebase emulators:exec --only firestore --project demo-no-project "FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 node --test firestore.test.js"
     ```
2. **In-Place Upgrade Test:**
   - Install the previous APK on a physical Android device, sign in with Google, and install the new signed APK over it to verify there is no signature mismatch (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
3. **Core Feature Smoke Test:**
   - Admin/Staff/Customer Google Sign-In (`atoroisid@gmail.com` for primary Admin, Admin-registered `@gmail.com` for Staff).
   - **RailWire ANP Login** (`ts.railwire.co.in` in-app WebView) & Two-Way Sync Console.
   - **WhatsApp Login** (Meta Embedded Signup v4, WhatsApp Web Companion, and linked WhatsApp phone number).
   - Service Ticket creation (2 live CameraX photos + GPS) & closure (1–10 after-work CameraX photos + customer digital signature).
4. **Backend Sync Check (Before Going Live):**
   - Deploy `firestore.rules` and `functions/` (Firebase Functions Gen 2, Node.js 22).
   - Configure Cloud Secret Manager entries: `META_ACCESS_TOKEN`, `META_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, `RAILWIRE_API_SECRET`, and `RAILWIRE_WEBHOOK_SECRET`.
