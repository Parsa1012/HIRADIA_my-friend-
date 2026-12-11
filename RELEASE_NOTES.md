# HIRADIA v1.0.2 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.2` (`versionCode = 3`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.2

- **Safe Startup Without Mandatory Firebase**: Added `HiradiaApplication` and guarded `AppCheckInit` so `"Default FirebaseApp is not initialized in this process com.hiradia.academic"` never crashes or blocks analysis; scientific extraction works independently via local Gemini API keys.
- **Multi-API Key Pool & Load Balancing**: Added encrypted on-device storage (`AndroidKeyStore` AES-GCM) in Settings for managing, enabling/disabling, editing, testing, and rotating multiple Gemini API keys with automatic 429/Quota cooldown and instant failover.
- **Concurrent Worker Pool & Payload Optimization**: Multi-page PDFs and multi-image documents are compressed intelligently (`optimizeImageForUploadBytes`) and processed concurrently up to `min(activeKeys, 4)` parallel workers with backoff and exact page-order merging.
- **Live Status Log & Never-Locked Analyze Button**: Added `LiveAnalysisStatusCard` displaying active/cooling key counts, current stage, completed pages, timestamped logs, and exact error diagnostics while ensuring the Analyze button never remains locked after errors or cancellation.

## Core Features (v1.0.0+)

- Multi-format upload (`PDF`, `DOCX`, `PPTX`, `JPG`, `JPEG`, `PNG`), Gemini scientific outline extraction & editing, Persian/English/Latin academic rewriting, scientific illustration generation/diagram comparison, 16:9 Slide Studio with Undo/Redo, automated QC, and real `.pptx` & `.pdf` exports.
