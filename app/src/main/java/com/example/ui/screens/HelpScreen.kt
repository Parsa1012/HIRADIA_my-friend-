package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage

@Composable
fun HelpScreen(uiLanguage: UiLanguage) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    val workflowItems = if (isFa) listOf(
        "۱. بارگذاری اسناد درسی (PDF، DOCX، PPTX یا تصویر صفحات کتاب)",
        "۲. استخراج متن، جداول، معادلات و تصاویر + تشخیص اسکن کم‌کیفیت",
        "۳. بررسی و ویرایش ساختار رئوس مطالب علمی پیش از ساخت اسلاید",
        "۴. تنظیم سبک نگارش (دانشگاهی/آموزشی/نکته‌محور)، تم بصری و زبان خروجی",
        "۵. بازنویسی دقیق علمی با حفظ واژگان فارسی، انگلیسی و لاتین",
        "۶. بهبود دیاگرام‌های اصلی یا تولید تصویرسازی علمی آموزشی با مقایسه قبل و بعد",
        "۷. مونتاژ خودکار اسلایدها با چیدمان استاندارد ۱۶:۹ و فونت فارسی",
        "۸. پیش‌نمایش و ویرایش کامل اسلایدها همراه با واگرد/ازنو و بازتولید تک‌اسلاید",
        "۹. کنترل کیفیت علمی خودکار (QC) برای تطبیق با منبع و کشف ابهام‌ها",
        "۱۰. خروجی واقعی پاورپوینت قابل ویرایش (.pptx) و PDF (اسلاید و جزوه)"
    ) else listOf(
        "1. Upload academic source files (PDF, DOCX, PPTX, JPG, JPEG, PNG).",
        "2. Extract pages, tables, equations, and visuals with scan-quality alerts.",
        "3. Review and edit the Gemini-extracted scientific outline before generation.",
        "4. Configure depth, writing mode, visual theme, image strategy, and language.",
        "5. Rewrite content accurately preserving Persian, English, and Latin terminology.",
        "6. Generate educational illustrations or enhance diagrams with Before/After comparison.",
        "7. Assemble widescreen 16:9 academic slide layouts with source page citations.",
        "8. Edit titles, bullets, captions, layouts, and regenerate single slides with Undo/Redo.",
        "9. Run automated Quality Control (QC) to flag omissions, overflows, or missing refs.",
        "10. Export genuine editable .pptx and high-res .pdf (Presentation & Study Notes)."
    )

    val accuracyRules = if (isFa) listOf(
        "هیچ حقیقت علمی یا مرجع پژوهشی جعلی توسط مدل تولید نمی‌شود.",
        "نام‌های علمی، اصطلاحات لاتین، واحدها و فرمول‌ها عیناً حفظ می‌شوند.",
        "بخش‌های مبهم یا ناخوانای اسکن با برچسب عدم قطعیت علامت‌گذاری می‌شوند.",
        "هیچ تصویرسازی هوش مصنوعی به‌عنوان عکس میکروسکوپی واقعی معرفی نمی‌شود.",
        "ردیابی منبع و شماره صفحه در تمام اسلایدها حفظ می‌شود."
    ) else listOf(
        "Never invent scientific facts, anatomical structures, or fabricated citations.",
        "Preserve Latin taxonomy, units, chemical/math formulas, and source meanings.",
        "Mark blurry or ambiguous source passages as uncertain rather than guessing.",
        "Clearly label AI-generated illustrations as educational visuals, never real micrographs.",
        "Maintain source page traceability across slides and study notes."
    )

    val privacyNote = if (isFa) {
        "اسناد آپلودشده و تاریخچه پروژه‌ها به‌صورت محلی در حافظه امن دستگاه (Room) نگهداری می‌شوند. کلیدهای Gemini API شما در استخر چندکلیدی تنظیمات، به‌صورت رمزنگاری‌شده (Android Keystore AES-256) روی دستگاه ذخیره شده و درخواست‌های تحلیل علمی به‌صورت مستقیم و موازی با چرخش خودکار در زمان محدودیت نرخ (429) اجرا می‌شوند—بدون وابستگی اجباری به Firebase."
    } else {
        "Uploaded documents, project drafts, and exports remain stored locally on your device using Room and private app storage. Your Gemini API keys in the Multi-API Key Pool are encrypted on-device via Android Keystore (AES-256-GCM) and used directly for concurrent page analysis with automatic 429 cooldown rotation, without requiring Firebase."
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                HelpSectionCard(strings.helpWorkflowTitle, workflowItems)
            }
            item {
                HelpSectionCard(strings.helpAccuracyTitle, accuracyRules)
            }
            item {
                HelpSectionCard(strings.helpPrivacyTitle, listOf(privacyNote))
            }
        }
    }
}

@Composable
private fun HelpSectionCard(title: String, items: List<String>) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            items.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
