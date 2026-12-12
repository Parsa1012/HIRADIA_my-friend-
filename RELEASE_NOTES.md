# HIRADIA v1.0.5 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.5` (`versionCode = 6`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.5

- **Staggered Time-Delayed Request Queue (`StaggeredRequestQueue`)**: Enforces minimum dispatch spacing between outbound API calls so concurrent workers never burst simultaneously against Gemini endpoints.
- **Exponential Backoff Retry Policy (`ExponentialBackoffPolicy`)**: Automatically waits with growing exponential delays before retrying transient errors, rate limits, timeouts, and auto-resumes.
- **Circuit Breaker Protection (`AiCircuitBreaker`)**: Tracks consecutive failures (`CLOSED` → `OPEN` → `HALF_OPEN`), pauses outbound calls temporarily upon repeated cascading errors, and probes cleanly before resuming.
- **Dynamic Per-Key Quota Tracking & Instant Healthy Key Rotation**: Tracks per-key requests per minute (`minuteQuotaLimit`, `windowRequestCount`), automatically pulls saturated keys out of rotation (`QUOTA_EXHAUSTED`), and immediately shifts subsequent requests to healthy keys.
- **Structured Live Event Logging & Typed Exceptions (`AiEventLogger`, `HiradiaAiException`)**: Classifies failures (`RateLimitException`, `QuotaExhaustedException`, `KeyAuthenticationException`, `ModelNotFoundException`, `UpstreamServerException`, `NetworkTimeoutException`, `NetworkConnectivityException`, `CircuitBreakerOpenException`) with live in-app and Android Logcat monitoring.

## Previous Release Highlights (v1.0.4 & v1.0.3)

- **Universal v1 + v2 + v3 Signed APK**: 16 KB page-aligned (`zipalign -P 16`) with multi-scheme APK signing (`v1 + v2 + v3`) and full R8/ProGuard keep rules.
- **Gemini `gemini-3.5-flash-lite` Default, 70-Page Checkpoints & Foreground Service**: Priority/Round-Robin/Concurrent routing, one-tap presets, atomic per-page resume up to 70 pages, and background notification progress.
