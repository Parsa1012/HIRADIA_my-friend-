# HIRADIA (هیرادیا) — Science Deck AI

> **Turn Knowledge Into Visual Science**  
> Native Android Application (`com.hiradia.academic`) • v1.0.3

---

## معرفی فارسی (Persian Introduction)

**هیرادیا (HIRADIA)** یک اپلیکیشن تخصصی اندروید برای تبدیل اسناد دانشگاهی و علمی (PDF، DOCX، PPTX و تصویر صفحات کتاب تا ۷۰ صفحه) به ارائه‌های پاورپوینت قابل ویرایش (`.pptx`) و جزوه‌های مطالعاتی `.pdf` با پشتیبانی کامل از زبان فارسی راست‌به‌چپ (RTL)، تایپوگرافی **Vazirmatn** و اصطلاحات دوزبانه فارسی–انگلیسی–لاتین است.

امکانات کلیدی هیرادیا در نسخه ۱.۰.۳:
- **استخر هوشمند چند کلید API با اولویت و پیش‌فرض آماده**: پشتیبانی از اولویت‌بندی ترتیبی (`1, 2, 3...`)، چرخش چرخشی و پردازش هم‌زمان کنترل‌شده همراه با پیش‌فرض‌های یک‌ضربه‌ای «پایدار و اقتصادی»، «سرعت بالا» و «ضدقطعی و مقاوم» روی مدل پیش‌فرض `gemini-3.5-flash-lite`.
- **پردازش تا ۷۰ صفحه با ازسرگیری خودکار**: ذخیره پایدار پیشرفت هر صفحه (Checkpoint) و ادامه خودکار از همان صفحه متوقف‌شده هنگام Timeout یا قطعی اینترنت.
- **سرویس پس‌زمینه و نوار پیشرفت زنده**: نمایش درصد و صفحه فعلی هم در نوار ابزار بالای برنامه و هم در اعلان اندروید (`ForegroundService`) بدون توقف هنگام خروج از اپ.
- **بازنویسی آکادمیک فارسی و انگلیسی**: حالت‌های دانشگاهی، آموزشی، نکته‌محور و امتحانی با حفظ امانت‌داری علمی و برچسب‌گذاری موارد نامطمئن.
- **موتور تصویرسازی علمی و استودیوی ۱۶:۹**: تولید تصاویر آموزشی، مقایسه قبل و بعد دیاگرام‌ها، کنترل کیفیت علمی (QC) و خروجی واقعی `.pptx` و `.pdf`.

---

## Architecture & Tech Stack

- **Language & UI**: Kotlin, Jetpack Compose, Material Design 3 (Botanical Green, Warm Beige, Subtle Gold)
- **Typography**: Bundled `Vazirmatn`, `Playfair Display`, `Plus Jakarta Sans`, `JetBrains Mono`
- **AI & Key Routing**: Direct Gemini REST API Pool encrypted at rest via **Android Keystore (AES-256-GCM)**, supporting `gemini-3.5-flash-lite` (default), `gemini-2.5-flash`, and `gemini-2.5-pro` with automatic 429 cooldown failover and priority/round-robin/concurrent scheduling
- **Background & Resilience**: Android `dataSync` `AnalysisForegroundService` + atomic `AnalysisCheckpointStore` + Room (`projects`, `export_records`) + Jetpack DataStore Preferences
- **Document Extraction**: Android `PdfRenderer` (up to 70 pages per document), OpenXML `ZipInputStream` + `XmlPullParser` for DOCX/PPTX, `BitmapFactory` downsampling + sharpness inspection
- **Export Engines**:
  - `PptxExporter`: Pure Kotlin 16:9 OpenXML `.pptx` writer with editable shapes, RTL paragraphs, native tables, embedded visuals, and speaker notes
  - `PdfExporter`: Android `PdfDocument` + `StaticLayout` with `Vazirmatn` RTL shaping for both **Presentation PDF** and **A4 Study Notes PDF**

---

## Build & Release Instructions

1. Ensure JDK 17+ and Android SDK (API 36) are configured (`ANDROID_SDK_ROOT`).
2. Build the Debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. Run JVM unit tests:
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "com.example.ExampleUnitTest"
   ```
4. GitHub Actions automatically builds, verifies, tests, and publishes `HIRADIA-v1.0.3.apk` (zero signing secrets required).
