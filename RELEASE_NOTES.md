# HIRADIA v1.0.0 — First Official Android Release

**Application Name:** HIRADIA (هیرادیا)  
**Package ID:** `com.hiradia.academic`  
**Version:** `1.0.0` (`versionCode = 1`)  
**Target Compatibility:** Android 7.0+ (`minSdk = 24`, including Android 8.0+ and Android 16 / API 36)

## What's Included in v1.0.0

- **Academic Document Processing**: Multi-file upload via Android Storage Access Framework (`PDF`, `DOCX`, `PPTX`, `JPG`, `JPEG`, `PNG`) with memory-safe page streaming and scan/low-resolution quality warnings.
- **Scientific Content Analysis & Editable Outline**: Structured extraction of chapters, definitions, Persian/English/Latin terminology, equations, visual cues, and source page traceability powered by Firebase AI Logic (`gemini-4-hydrogen` + `gemini-3.5-flash-lite` failover).
- **Scientific Rewriting Engine**: Academic, Educational, Concise, and Exam-oriented modes in Persian RTL, English LTR, and Bilingual Persian+English/Latin formats.
- **Scientific Image Engine**: Educational diagram generation (`gemini-nano-banana-2.1`) and source diagram reconstruction with an interactive Before/After comparison dialog and clear AI illustration disclaimers.
- **Slide Studio & Quality Control**: Live 16:9 preview, Undo/Redo, slide reordering, single-slide regeneration, layout & text-scale customization, and automated QC audit (`Critical`, `Warning`, `Suggestion`).
- **Real Downloadable Exports**: Editable 16:9 `.pptx` presentations, Presentation `.pdf`, and A4 Study Notes `.pdf` with Vazirmatn RTL rendering, local Export History, Save to Device, and Share Sheet support.

## Known Limitations

- AI document analysis, rewriting, QC, and scientific image generation require active internet connectivity and Firebase AI Logic / App Check configuration (offline mode applies only to viewing saved projects and exporting previously generated decks).
- Very large PDFs render the first 12 pages per pass to keep memory consumption safe on mid-range Android smartphones.
- Automated QC assists with source consistency checks and is not a substitute for human academic peer review.
