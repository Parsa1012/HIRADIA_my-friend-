# HIRADIA v1.0.1 — Release Notes

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.1` (`versionCode = 2`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, up to Android 16 / API 36)

## What's New in v1.0.1

- **Direct Installable APK Distribution**: Fixed GitHub Actions artifact packaging so `HIRADIA-v1.0.1.apk` is uploaded unzipped (`archive: false`) and published directly to GitHub Releases (`v1.0.1`) to prevent archive/package parsing errors on Android devices.
- **Updated CI Pipeline (Node 24)**: Upgraded GitHub Actions workflow (`actions/checkout@v7`, `actions/setup-java@v5`, `android-actions/setup-android@v4`, `actions/upload-artifact@v7`) with automatic zero-secret debug keystore generation and `apksigner` verification.
- **Improved Export & Document Handling**: Added memory-safe bitmap downsampling during PDF export and safer `file://` URI fallback during document ingestion.

## Core Features (v1.0.0+)

- **Academic Document Processing**: Multi-file upload (`PDF`, `DOCX`, `PPTX`, `JPG`, `JPEG`, `PNG`) with paged streaming and scan/low-resolution warnings.
- **Scientific Content Analysis & Editable Outline**: Structured extraction of chapters, definitions, Persian/English/Latin terminology, equations, and source page traceability powered by Firebase AI Logic.
- **Scientific Rewriting & Image Engine**: Academic, Educational, Concise, and Exam-oriented rewriting modes plus educational scientific diagram generation and Before/After comparison.
- **Slide Studio, QC & Exports**: Live 16:9 preview, Undo/Redo, single-slide regeneration, automated QC audit, and downloadable `.pptx`, Presentation `.pdf`, and A4 Study Notes `.pdf` exports with Vazirmatn Persian RTL rendering.
