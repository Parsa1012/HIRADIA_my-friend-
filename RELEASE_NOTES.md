# HIRADIA v1.0.8 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.8` (`versionCode = 9`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.8

- **Custom HIRADIA App Icon & Brand Identity**: Added the custom botanical-molecular HIRADIA launcher icon across all Android mipmap densities (`mdpi`–`xxxhdpi`), adaptive foreground/background layers, monochrome themed icon, notification icon, top bar badge, and dashboard masthead.
- **State & Undo Stability Fixes**: Fixed race conditions where background visual synthesis or slide/diagram AI updates could overwrite newer edits; coalesced rapid typing and slider drags cleanly in the Undo/Redo stack; and ensured partial multi-file document imports navigate smoothly.
- **AI Pipeline & Preview Fixes**: Fixed slide-target count calculation, enabled multimodal PDF page chunking on Firebase fallback, enriched Quality Control prompts with outline section context for PDFs, isolated image model fallback routing from text chains, and improved Slide Studio cover/text clipping.
- **Zero-Secret GitHub Actions Build**: Fixed GitHub Actions workflow action versions and removed fragile manual build-tools signing steps so `HIRADIA-v1.0.8.apk` builds, tests, and publishes cleanly without external signing secrets or encryption setup.

## Previous Release Highlights (v1.0.7, v1.0.6, v1.0.5)

- **Multi-Key Pool, Circuit Breaker & Telemetry**: Priority/Round-Robin/Concurrent routing, per-key RPM quota tracking, staggered request queue, exponential backoff retries, pause/resume/cancel controls, and secret sanitization.
- **Gemini `gemini-3.5-flash-lite` Default & 70-Page Checkpoints**: Structured JSON extraction, editable Slide Studio (`16:9`), scientific diagram rendering, and real `.pptx` + RTL `.pdf` export.
