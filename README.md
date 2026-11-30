# LoChat Android (`1.0.0`)

Native Kotlin + Jetpack Compose Matrix client for LoChat (`https://lochat.com`), featuring native E2EE (Olm + Megolm + SSSS + Cross-Signing + Online Key Backup), WebRTC 1-on-1 audio/video calls & group calls, scheduled messages (exact AlarmManager + WorkManager), Telegram sticker pack import, hybrid live activity status, and in-app OTA auto-update via GitHub Releases.

## Build locally

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
.\gradlew.bat assembleRelease --no-daemon
```

Release signing is read from Gradle properties, environment variables, or `local.properties`:
- `LOCHAT_KEYSTORE_PATH`
- `LOCHAT_KEYSTORE_PASSWORD`
- `LOCHAT_KEY_ALIAS`
- `LOCHAT_KEY_PASSWORD`

## Auto-Update Flow

`AppUpdateManager` checks `https://api.github.com/repos/vuisme/lochat-android/releases/latest` at startup (throttled to every 4 hours) and on manual check in **Settings -> Kiểm tra cập nhật**. When a newer SemVer tag (`vX.Y.Z`) with an `.apk` asset is available, the user can download it in-app with live progress and launch the Android installer directly.

## GitHub Actions CI/CD

Workflow: `.github/workflows/android-ci.yml`
- Push / PR to `main`: runs `testDebugUnitTest` and builds a Debug APK artifact.
- Push a version tag (`git tag v1.0.1 && git push origin v1.0.1`): runs unit tests, builds & signs `LoChat-Android-v1.0.1.apk`, generates `SHA256SUMS.txt`, and publishes a GitHub Release automatically.

Required repository secrets for consistent release signing across updates:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`
