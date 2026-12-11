# HIRADIA v1.0.3 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.3` (`versionCode = 4`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.3

- **Updated Gemini Model Routing (`gemini-3.5-flash-lite` Default)**: Completely removed deprecated `gemini-2.5-flash-lite` references and set `gemini-3.5-flash-lite` as the default primary model with user model selection (`gemini-3.5-flash-lite`, `gemini-2.5-flash`, `gemini-2.5-pro`) and a valid non-deprecated fallback chain for both key testing and project analysis.
- **API Key Priorities, Selection Modes & One-Tap Presets**: Added per-key priority ordering (`1, 2, 3...` with up/down and numeric editing), live key status indicators, three key routing strategies (**Priority Queue**, **Round-Robin**, **Controlled Concurrent**), and three one-tap presets (**Stable & Economic**, **High Speed**, **Resilient Anti-Drop**).
- **70-Page Document Processing & Automatic Checkpoint Resume**: Expanded per-document processing capacity up to **70 pages**, added atomic per-page checkpoints (`AnalysisCheckpointStore`) synced continuously to Room, and implemented automatic self-healing resume across timeouts, 429 cooldowns, and temporary internet drops without skipping or repeating completed pages.
- **Foreground Service, Live Notification & Top Toolbar Progress**: Added Android `dataSync` `AnalysisForegroundService` with live percentage/page notifications and a persistent Top Toolbar progress strip across all screens so analysis continues reliably in the background when leaving or closing the app screen.

## Previous Release Highlights (v1.0.2)

- Safe Firebase-independent startup (`HiradiaApplication`), encrypted on-device key vault (`AndroidKeyStore` AES-256-GCM), smart image compression (`optimizeImageForUploadBytes`), multi-format upload (`PDF`, `DOCX`, `PPTX`, `JPG`, `JPEG`, `PNG`), 16:9 Slide Studio with Undo/Redo, automated QC, and real `.pptx` & `.pdf` exports.
