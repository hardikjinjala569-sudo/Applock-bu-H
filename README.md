# ShieldLock

A local-first Android app locker for personal use. ShieldLock lets the device owner choose launcher-visible apps and place its own authentication surface over them when Android permits.

## MVP capabilities

- Native Kotlin, Android Gradle Plugin, Jetpack Compose and Material 3.
- PIN, password and 3×3 tapped-node pattern credentials.
- Salted PBKDF2-HMAC-SHA256 credential verifiers; newly saved salt and verifier are encrypted at rest with AES-GCM using a non-exportable Android Keystore key. Raw credentials are never persisted.
- One-time recovery codes: a high-entropy code is shown to the owner while only a salted verifier is stored. Recovery verification can replace the primary credential and consumes the code.
- Optional Android system biometric unlock using AndroidX BiometricPrompt with the strong-biometric authenticator; the normal ShieldLock credential remains the fallback.
- Searchable launcher-visible app list and locally stored protected-app selection.
- Explicit Usage Access and Display over other apps permission setup.
- Owner-started foreground monitoring service, ongoing notification, visible status and emergency pause.
- Light, dark and AMOLED appearance choices plus lock-surface style presets.
- Progressive retry delays after incorrect credentials.
- Per-app unlock grace period: immediately re-lock on leaving an app, or keep that same app unlocked for 5, 10, 15 or 30 seconds. Other protected apps still require their own authentication.

## Requirements and permissions

- Android 8.0 (API 26) or newer.
- Usage Access (PACKAGE_USAGE_STATS): used to identify the foreground package.
- Display over other apps (SYSTEM_ALERT_WINDOW): required to place ShieldLock's own lock surface above a selected app.
- Notifications: used for the monitoring notification (Android 13+ runtime permission).
- No account, server, analytics, advertising SDK or Internet permission.

Biometric unlock is optional and appears only when Android reports an enrolled strong biometric is available. Device/OEM behavior may restrict launching the system prompt from the overlay flow; test on the target device and use the ShieldLock credential if biometric unlock is unavailable.

## Honest limitations

ShieldLock is a best-effort app-lock utility, not an Android system lock screen or a Device Owner application. Android and OEM power-management rules may delay or stop usage monitoring, restrict overlays or foreground activity launches, or allow bypass through Settings, force-stop, uninstall, safe mode, another profile or reboot. Do not use it as a substitute for the phone's screen lock.

- App-lock enforcement depends on Usage Access, overlay access, service execution and OEM background policies.
- ShieldLock uses its own clearly identified overlay; it does not impersonate Android system UI or misuse Accessibility.
- The pattern credential is entered by tapping a 3×3 node sequence, not by drawing a continuous path.
- Scheduled protection windows, custom wallpapers and advanced lock-screen customization are not implemented.
- Physical-device validation and OEM-specific behavior remain follow-up work.

## Build locally

1. Install Android Studio with Android SDK Platform 37 and JDK 17.
2. Open the repository in Android Studio, or run:

   `./gradlew --no-daemon testDebugUnitTest lint assembleDebug`

3. Install `app/build/outputs/apk/debug/app-debug.apk` on an Android device.

## GitHub Actions APK

Every push, pull request or manual workflow dispatch runs the Android Debug APK workflow. On a successful run, open the repository's Actions tab, select the run and download the `shieldlock-debug-<run number>` artifact. The artifact contains the debug APK only and is retained for 3 days. Debug APKs are for testing and are not Play Store releases.

## Privacy

Configuration, protected-app selection and credential verifiers stay on the device. Credentials are represented by salted PBKDF2 verifiers, not plaintext. Newly saved verifier material is protected at rest with Android Keystore AES-GCM encryption. No credential or usage data is transmitted by ShieldLock. Android system permissions and the local monitoring service are visible to the owner.

## License

Personal-use project. Review third-party dependency licenses before redistribution.


## System-wide sidebar and split-screen

- Enable **Settings → System-wide sidebar**, then grant **Display over other apps** and allow the ongoing notification.
- A movable left-edge handle appears over other launcher apps while the owner-enabled ShieldLock foreground service is active. Tap it or swipe inward to open the panel.
- The panel lists launcher-visible apps, including ordinary preinstalled apps, with **Open**, **Split** and **Float** actions. Android System UI and permission/package-installer surfaces are excluded.
- Split/freeform launch bounds are requests only. Android, the launcher, the target app and OEM window-management policy decide whether split-screen or floating mode is supported; an app may open full-screen instead.
- The sidebar can remain enabled while app-lock monitoring is paused. Disable it in Settings to remove the handle.
