# HIRADIA v1.1.1 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.1.1` (`versionCode = 12`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.1.1

- **Popup & Toolbar Progress Strip Fixes**:
  - Automatically dismisses the top progress strip and pipeline stepper cleanly right after reaching `100%` completion so completed projects never remain stuck on screen.
  - Eliminated duplicate stacked progress banners and early-return stale UI states when switching or deleting projects.
- **Instant & Universal Pause / Resume / Cancel**:
  - Added race-free `AnalysisControlSignal` + cooperative pipeline pause gate so **Pause**, **Resume**, and **Cancel** work reliably across document analysis, PDF section rewriting, web/AI diagram fetching, and the background PDF build queue.
  - Active `HttpURLConnection` network calls now abort immediately when cancelled instead of waiting for read timeouts.
- **Speed, Caching & UI/UX Improvements**:
  - Quick Start study profiles, collapsible Advanced Settings, interactive A4 live density & theme preview, per-key token bucket parallel rate limiting, persistent disk section/image caching, and per-key latency diagnostics.
- **Zero-Signing / Zero-Encryption GitHub Release Build**:
  - Built as a directly installable debug APK (`HIRADIA-v1.1.1.apk`) without release keystore signing, encryption secrets, or obfuscation (`isMinifyEnabled = false`), ensuring clean installation and reliable GitHub Actions releases.
