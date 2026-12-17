# HIRADIA v1.1 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.1` (`versionCode = 11`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.1

- **Startup Crash & Upgrade Fixes**:
  - Upgraded Room schema to `version = 3` with an explicit `MIGRATION_2_3` preserving existing projects and export records when updating from v1.0.9.
  - Moved large raster brand/hero drawables to `drawable-nodpi` to prevent out-of-memory bitmap upscaling crashes on high-DPI (`xxhdpi`/`xxxhdpi`) devices at app launch.
  - Hardened Compose `LazyRow`/`LazyColumn` list keys across PDF Studio, Upload & Outline, and Quality & Export screens, plus deduplicated recovered section merges to prevent duplicate-key runtime exceptions.
- **PDF-Only Studio & Expanded AI Engine**:
  - Focused PDF generation studio with 7 Gemini models, independent per-key model fallback chains, web + AI hybrid scientific image fetching, and automatic post-export PDF compression.
- **Zero-Signing / Zero-Encryption GitHub Release Build**:
  - Built as an installable debug APK (`HIRADIA-v1.1.apk`) without release keystore signing, encryption secrets, or minification (`isMinifyEnabled = false`), matching the zero-secret GitHub Actions workflow.
