# UPI-Tracker-by-JD

100% offline UPI expense tracker for Android (`READ_SMS` + `NotificationListenerService`) with zero `INTERNET` permission, integer-paise math, monthly/category budgets, daily spend summaries, and encrypted `.utbk` backup & restore.

## Personal Sideload Release Setup

### 1. Generate Your Personal Keystore (One-Time)

Create a local keystore outside Git tracking (for example in `keystores/`, which is gitignored):

```bash
mkdir -p keystores
keytool -genkeypair -v \
  -keystore keystores/upi-tracker-personal.jks \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias upitracker-personal
```

Back up `keystores/upi-tracker-personal.jks` safely—Android requires the same signing key for all future updates.

### 2. Configure `keystore.properties`

Copy `keystore.properties.example` to `keystore.properties` (also gitignored) and fill in your credentials:

```bash
cp keystore.properties.example keystore.properties
```

If `keystore.properties` is missing or incomplete (such as in CI), `assemblePersonal` logs a warning and falls back to `debugConfig` signing so verification builds continue to pass.

### 3. Build & Install via ADB (No Restricted-Settings Friction)

> **First-time migration from a debug build:** Because `personal` uses your release keystore with the same `applicationId` (`com.example.upitracker`), export a `.utbk` backup in **Settings -> Backup Data**, uninstall the debug-signed app (`adb uninstall com.example.upitracker`), install the release-signed APK, and restore your `.utbk` backup.

With USB debugging enabled on your phone, build and install directly in one command:

```bash
./gradlew installPersonal
```

Or build the minified APK and update manually over ADB (`-r` preserves all app data and permissions across future updates):

```bash
./gradlew assemblePersonal
adb install -r app/build/outputs/apk/personal/app-personal.apk
```

Installing via ADB avoids Android 13+ package-installer restricted-settings prompts when enabling Notification Read Access for real-time GPay and UPI Lite tracking.

## Verification

Run unit tests and assemble the minified personal APK:

```bash
./gradlew testDebugUnitTest assemblePersonal
```
