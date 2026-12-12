# HIRADIA v1.0.4 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.4` (`versionCode = 5`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.4

- **Universal APK Signing & Parse-Error Fix (`v1 + v2 + v3`)**: Fixed package parsing errors on Android devices and OEM file managers by aligning the APK with 16 KB page support (`zipalign -P 16`), verifying `debugConfig` signing in `buildTypes.debug`, and applying **APK Signature Scheme v1 (JAR) + v2 + v3** alongside SHA-256 checksum verification (`HIRADIA-v1.0.4.apk.sha256`).
- **Hardened Gradle, Packaging & ProGuard/R8 Rules**: Added `multiDexEnabled = true`, clean `packaging` exclusions and uncompressed 16 KB aligned `jniLibs`, and full `proguard-rules.pro` keep rules for Room entities/DAOs, Firebase AI/App Check registrars, Kotlin Coroutines, DataStore, Foreground Service, and domain models.

## Previous Release Highlights (v1.0.3 & v1.0.2)

- **Gemini `gemini-3.5-flash-lite` Default & Model Routing**: Removed deprecated `gemini-2.5-flash-lite` references and added user model selection (`gemini-3.5-flash-lite`, `gemini-2.5-flash`, `gemini-2.5-pro`) with valid fallback routing.
- **API Key Priorities, Modes & One-Tap Presets**: Per-key priorities (`1, 2, 3...`), Priority Queue / Round-Robin / Controlled Concurrent strategies, and three one-tap presets (**Stable & Economic**, **High Speed**, **Resilient Anti-Drop**).
- **70-Page Processing, Checkpoint Auto-Resume & Foreground Service**: Atomic per-page checkpoints (`AnalysisCheckpointStore`), automatic self-healing resume across timeouts/429s/network drops, Android `dataSync` foreground service notifications, and persistent Top Toolbar live progress.
- **Safe Startup & Exports**: Safe Firebase-independent initialization (`HiradiaApplication`), encrypted `AndroidKeyStore` AES-256-GCM key vault, 16:9 Slide Studio with Undo/Redo, automated QC, and real `.pptx` & `.pdf` exports.
