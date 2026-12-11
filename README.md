# Money Management Android (`money-management-android`)

Lightweight Kotlin Android app (~1.5–3 MB release APK, `arm64-v8a`) that:
1. Listens to bank & e-wallet notifications (`MSB`, `ZaloPay`, `MoMo`) via `NotificationListenerService`.
2. Captures best-effort GPS coordinates (`FusedLocationProviderClient`).
3. Queues events offline in SQLite (`PendingTxDbHelper`) and retries via `WorkManager` with HMAC-SHA256 signatures (`X-Timestamp`, `X-Signature`), deleting local rows immediately once accepted by the backend.
4. Secures secrets and Supabase OAuth tokens in `EncryptedSharedPreferences` (Android Keystore).
5. Gates the embedded `WebView` dashboard behind `BiometricPrompt` + `FLAG_SECURE`, exchanging a 30-second one-time ticket via `POST /api/auth/webview-exchange` for an `HttpOnly` cookie.

## Build APK via GitHub Actions

Push a tag `v*` (e.g., `v1.0.0`) or trigger **Build Android APK** manually from the GitHub Actions tab.

## Local Build & Install via CLI

Requires **JDK 17**, **Android SDK (API 34)**, and `ANDROID_HOME` (or `local.properties` with `sdk.dir=...`):

```powershell
# Verify USB-connected phone (enable USB Debugging first)
adb devices

# Build & install debug APK directly to the phone
.\gradlew.bat installDebug

# Or build APK only (app/build/outputs/apk/debug/app-debug.apk) and install via adb
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
