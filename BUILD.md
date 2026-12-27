# Build & Verification Guide

## Prerequisites
- JDK 17+
- Android SDK matching project `compileSdk` / `targetSdk`
- `ANDROID_SDK_ROOT` environment variable configured (do **not** create a `local.properties` file inside managed cloud containers)

## Common Gradle Commands
```bash
# Run all local JVM & Robolectric unit tests (17 suites, 59 tests)
./gradlew :app:testDebugUnitTest

# Run Android Lint checks
./gradlew :app:lintDebug

# Build the Debug APK
./gradlew :app:assembleDebug
```

## Outputs
- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk` (verified size: `23,915,514` bytes / `22.81 MB`)
- **Unit Test Report:** `app/build/reports/tests/testDebugUnitTest/index.html`
- **Lint Report:** `app/build/reports/lint-results-debug.html`

## Release Builds & ProGuard / R8
R8/ProGuard keep rules in `app/proguard-rules.pro` preserve Room entities and database subclasses, `StickerContentProvider`, `VoiceStickerWidgetProvider`, and `kotlinx.serialization` generated serializers.

For CI signed release builds via GitHub Actions (`.github/workflows/android-release.yml`), configure:
- `KEYSTORE_BASE64` — Base64-encoded release keystore
- `STORE_PASSWORD` — Keystore password
- `KEY_PASSWORD` — Upload key password
