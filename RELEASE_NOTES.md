# HIRADIA v1.0.6 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.6` (`versionCode = 7`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.6

- **Smart Multi-Key Pool Health & Distinct-Key Parallel Leasing**: Tracks five explicit key health states (`سالم و آماده`, `در حال استفاده`, `محدودیت سهمیه (429 / Quota)`, `نامعتبر / خطای احراز هویت`, `مدار باز (Cooldown)`) with live 1-second cooldown/quota countdowns and per-key `inFlightCount` leasing so concurrent workers spread across distinct healthy keys without bursting a single key.
- **Batch Key Validation («تست همه کلیدها») & Duplicate Hygiene**: Validates all active/saved keys in bounded concurrency with one tap, cleanly masks stored secrets, and reports exact added/duplicate/invalid counts with defensive vault parsing against corrupted storage rows.
- **Pause, Resume & Cancel Controls**: Full pause (`مکث`), checkpointed resume (`ادامه تحلیل`), and cancel (`لغو عملیات`) support across the live status card, top toolbar strip, and foreground notification.
- **Live Telemetry Dashboard**: Displays completed chunks, active concurrent workers (`کارگر فعال`), masked current key & model, estimated remaining time (`ETA`), and total retries (`تلاش مجدد`).
- **Model Fallback & Secret Sanitization**: Walks valid non-deprecated fallback models cleanly on 404/500/503/quota failures and scrubs raw `AIza...` keys, auth headers, and stack traces from all UI logs and error toasts.

## Previous Release Highlights (v1.0.5, v1.0.4 & v1.0.3)

- **Resilience Engine (`StaggeredRequestQueue`, `ExponentialBackoffPolicy`, `AiCircuitBreaker`, `AiEventLogger`)**: Request spacing, exponential retry backoff, circuit breaker (`CLOSED` → `OPEN` → `HALF_OPEN`), and dynamic per-key RPM tracking.
- **Universal v1 + v2 + v3 Signed APK**: 16 KB page-aligned (`zipalign -P 16`) with multi-scheme APK signing (`v1 + v2 + v3`) and R8/ProGuard keep rules.
- **Gemini `gemini-3.5-flash-lite` Default & 70-Page Checkpoints**: Priority/Round-Robin/Concurrent routing, one-tap presets, and atomic per-page resume up to 70 pages.
