# ShieldLock

A local-first Android app locker for personal use. ShieldLock lets the device owner choose launcher-visible apps and place its own authentication surface over them when Android permits.

## Scope and honest limitations

ShieldLock is a best-effort app-lock utility, not an Android system lock screen or a Device Owner application. Android and OEM power-management rules may delay or stop usage monitoring, restrict overlays, or allow bypass through Settings, force-stop, uninstall, safe mode, another profile, or reboot. Do not use it as a substitute for the phone's screen lock.

## MVP capabilities

- Native Kotlin, Android Gradle Plugin, Jetpack Compose and Material 3.
- Local credential verifier using salted PBKDF2-HMAC-SHA256; salt and verifier are encrypted at rest with AES-GCM using a non-exportable Android Keystore key. The raw credential is never persisted.
- PIN, password and 3×3 pattern credential flows.
- A searchable list of launchable apps, with protected-app selection stored locally.
- Explicit Usage Access and overlay permission setup.
- User-started monitoring service with an ongoing notification and visible status.
- A recognizable ShieldLock overlay for protected packages.
- Light, dark and AMOLED appearance choices plus lock-surface style presets.
- Emergency pause from the dashboard and recovery guidance.

## Requirements and permissions

- Android 8.0 (API 26) or newer.
- Usage Access (PACKAGE_USAGE_STATS): used only to identify the foreground package.
- Display over other apps (SYSTEM_ALERT_WINDOW): required to place ShieldLock's own lock surface above a selected app.
- Notifications: used to show an understandable monitoring notification (Android 13+ runtime permission).
- No account, server, analytics, advertising SDK or Internet permission.

The monitor is started by the owner from the app. Device/OEM behavior can still affect reliability. ShieldLock excludes itself and key system/recovery flows from the protected-app picker.

## Build locally

1. Install Android Studio with Android SDK Platform 37 and JDK 17.
2. Open the repository in Android Studio, or run:

   ./gradlew --no-daemon testDebugUnitTest lint assembleDebug

3. Install app/build/outputs/apk/debug/app-debug.apk on an Android device.

## GitHub Actions APK

Every push to main, pull request, or manual workflow_dispatch runs Android Debug APK. On a successful run, open the repository's Actions tab, select the run, and download the shieldlock-debug-<run number> artifact. The artifact contains only the debug APK and is retained for 3 days. Debug APKs are for testing and are not Play Store releases.

## Privacy

The app stores its configuration and protected-app selection on the device. Credentials are represented by a salted PBKDF2 verifier, not plaintext. The verifier material is protected at rest with Android Keystore AES-GCM encryption for newly saved credentials. No credential or usage data is transmitted by ShieldLock. Android system permissions and the local monitoring service are visible to the owner.

## Known limitations

- App-lock enforcement depends on Usage Access, overlay access, service execution, and OEM background policies.
- Android may restrict foreground activity launches and overlay behavior. The app uses its own overlay instead of trying to impersonate a system lock screen.
- The pattern lock is a convenience credential and should not be treated as a replacement for the device's system authentication.
- The pattern credential is currently entered by tapping a 3×3 node sequence, not by drawing a continuous path.\n- Biometric unlock, recovery codes, scheduled windows, custom wallpapers, advanced lock-screen customization and change-credential flows are not included in this first MVP.\n- Keystore encryption of the stored verifier, physical-device validation and OEM-specific behavior remain follow-up work.

## License

Personal-use project. Review third-party dependency licenses before redistribution.
