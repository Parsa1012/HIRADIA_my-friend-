# HIRADIA v1.0.9 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.9` (`versionCode = 10`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.9

- **Zero-Secret / Zero-Signing GitHub Actions CI**: Configured `android-actions/setup-android@v4` with automatic Android SDK 36.1 package & license provisioning, `gradle/actions/setup-gradle@v4`, and `--no-configuration-cache` clean debug builds (`HIRADIA-v1.0.9.apk`) using ephemeral `debug.keystore` so GitHub Actions builds and publishes reliably without signing keystores, encryption secrets, or manual passwords.
- **ViewModel & Background Concurrency Bug Fixes**: Fixed background visual synthesis job leaks when switching/creating/deleting projects, importing files, regenerating single slides, or exporting PPTX/PDF; added project-ID stale-write guards across async AI/QC jobs; cancelled running foreground analysis automatically when deleting the active project; and added automatic schematic diagram rendering for recovered failed sections.
- **Bilingual Settings Localization**: Added English descriptions (`descEn`) for all Engine Presets and API Key Selection Modes so switching to English UI cleanly translates every routing card.

## Previous Release Highlights (v1.0.8, v1.0.7, v1.0.6)

- **Per-Key Model Priority Chains, Smart Pool & Checkpoints**: Independent per-key Gemini model fallback chains (`gemini-3.5-flash-lite` default, `gemini-2.5-flash`, `gemini-2.5-pro`), invalid-key auto-quarantine, 45–75s adaptive timeouts, dense formula/diagram optimization, and resume-from-checkpoint support.
- **Custom Brand Identity & Export Engines**: Botanical-molecular HIRADIA launcher icon, 16:9 Slide Studio with Undo/Redo, scientific schematic renderer, and real editable `.pptx` + RTL `.pdf` exports.
