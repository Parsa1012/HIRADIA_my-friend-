# HIRADIA (هیرادیا) — Science Deck AI

> **Turn Knowledge Into Visual Science**  
> Native Android Application (`com.hiradia.academic`) • v1.0.2

---

## معرفی فارسی (Persian Introduction)

**هیرادیا (HIRADIA)** یک اپلیکیشن تخصصی اندروید برای تبدیل اسناد دانشگاهی و علمی (PDF، DOCX، PPTX و تصویر صفحات کتاب) به ارائه‌های پاورپوینت قابل ویرایش (`.pptx`) و جزوه‌های مطالعاتی `.pdf` با پشتیبانی کامل از زبان فارسی راست‌به‌چپ (RTL)، تایپوگرافی **Vazirmatn** و اصطلاحات دوزبانه فارسی–انگلیسی–لاتین است.

امکانات کلیدی هیرادیا:
- **پردازش چندفرمته اسناد**: پشتیبانی از PDF (رندر صفحه‌به‌صفحه با مدیریت حافظه)، DOCX، PPTX و تصاویر JPG/PNG به همراه هشدار خودکار کیفیت اسکن.
- **تحلیل علمی و ساختار قابل ویرایش**: استخراج سرفصل‌ها، تعاریف، روابط، جداول، معادلات و واژه‌نامه تخصصی با جمنای (`Firebase AI Logic`) و امکان ویرایش کامل قبل از ساخت اسلاید.
- **بازنویسی آکادمیک فارسی و انگلیسی**: حالت‌های دانشگاهی، آموزشی، نکته‌محور و امتحانی با حفظ امانت‌داری علمی و برچسب‌گذاری موارد نامطمئن.
- **موتور تصویرسازی علمی**: تولید تصاویر آموزشی علمی و بازسازی دیاگرام‌ها با قابلیت **مقایسه قبل و بعد (اصلی در برابر بهبودیافته)**.
- **استودیوی اسلاید و کنترل کیفیت (QC)**: پیش‌نمایش ۱۶:۹، ویرایش کامل، واگرد/ازنو، بازتولید تک‌اسلاید و گزارش کنترل کیفیت علمی.
- **خروجی واقعی `.pptx` و `.pdf`**: تولید فایل پاورپوینت قابل ویرایش، PDF اسلایدها و PDF جزوه مطالعاتی با امکان ذخیره در دستگاه و اشتراک‌گذاری.

---

## Architecture & Tech Stack

- **Language & UI**: Kotlin, Jetpack Compose, Material Design 3 (Botanical Green, Warm Beige, Subtle Gold)
- **Typography**: Bundled `Vazirmatn`, `Playfair Display`, `Plus Jakarta Sans`, `JetBrains Mono`
- **AI & Security**: Firebase AI Logic (`gemini-4-hydrogen`, `gemini-3.5-flash-lite` failover, `gemini-nano-banana-2.1` image generation) protected by **Firebase App Check** (zero API keys stored inside the APK)
- **Persistence**: Room (`projects`, `export_records`) + Jetpack DataStore Preferences
- **Document Extraction**: Android `PdfRenderer` (paged streaming for low RAM usage), OpenXML `ZipInputStream` + `XmlPullParser` for DOCX/PPTX, `BitmapFactory` downsampling + sharpness inspection
- **Export Engines**:
  - `PptxExporter`: Pure Kotlin 16:9 OpenXML `.pptx` writer with editable shapes, RTL paragraphs, native tables, embedded visuals, and speaker notes
  - `PdfExporter`: Android `PdfDocument` + `StaticLayout` with `Vazirmatn` RTL shaping for both **Presentation PDF** and **A4 Study Notes PDF**

---

## Security & Privacy Notes

- No Gemini API keys are embedded in source code, Gradle files, or the compiled APK.
- All AI calls run through **Firebase AI Logic** + **Firebase App Check**.
- User documents, extracted pages, drafts, and exports are stored locally in app-private storage and Room; internet access is required only for Gemini cloud AI analysis/illustration.

---

## Build Instructions

1. Ensure JDK 17+ and Android SDK (API 36) are configured (`ANDROID_SDK_ROOT`).
2. Configure Firebase via `app/google-services.json` (provisioned for `com.hiradia.academic`).
3. Build the Debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. Run local Robolectric & unit tests:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
5. GitHub Actions automatically builds an installable debug APK (`hiradia-android-apk`) with zero signing secrets required. For Play Store release builds, configure your own keystore locally or via CI signing variables without committing `.jks` or `.keystore` files.
