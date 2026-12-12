package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage

@Composable
fun HelpScreen(uiLanguage: UiLanguage) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    val workflowItems = if (isFa) listOf(
        "بارگذاری اسناد درسی (PDF، DOCX، PPTX یا تصویر صفحات کتاب)",
        "استخراج متن، جداول، معادلات و تصاویر + تشخیص اسکن کم‌کیفیت",
        "بررسی و ویرایش ساختار رئوس مطالب علمی پیش از ساخت اسلاید",
        "تنظیم سبک نگارش (دانشگاهی/آموزشی/نکته‌محور)، تم بصری و زبان خروجی",
        "بازنویسی دقیق علمی با حفظ واژگان فارسی، انگلیسی و لاتین",
        "بهبود دیاگرام‌های اصلی یا تولید تصویرسازی علمی آموزشی با مقایسه قبل و بعد",
        "مونتاژ خودکار اسلایدها با چیدمان استاندارد ۱۶:۹ و فونت فارسی",
        "پیش‌نمایش و ویرایش کامل اسلایدها همراه با واگرد/ازنو و بازتولید تک‌اسلاید",
        "کنترل کیفیت علمی خودکار (QC) برای تطبیق با منبع و کشف ابهام‌ها",
        "خروجی واقعی پاورپوینت قابل ویرایش (.pptx) و PDF (اسلاید و جزوه ویراستاری‌شده)"
    ) else listOf(
        "Upload academic source files (PDF, DOCX, PPTX, JPG, JPEG, PNG).",
        "Extract pages, tables, equations, and visuals with scan-quality alerts.",
        "Review and edit the Gemini-extracted scientific outline before generation.",
        "Configure depth, writing mode, visual theme, image strategy, and language.",
        "Rewrite content accurately preserving Persian, English, and Latin terminology.",
        "Generate educational illustrations or enhance diagrams with Before/After comparison.",
        "Assemble widescreen 16:9 academic slide layouts with source page citations.",
        "Edit titles, bullets, captions, layouts, and regenerate single slides with Undo/Redo.",
        "Run automated Quality Control (QC) to flag omissions, overflows, or missing refs.",
        "Export genuine editable .pptx and high-res .pdf (Presentation & Editorial Study Notes)."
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
        "اسناد آپلودشده و تاریخچه پروژه‌ها به‌صورت محلی در حافظه امن دستگاه (Room) نگهداری می‌شوند. کلیدهای Gemini API شما در استخر چندکلیدی تنظیمات، به‌صورت رمزنگاری‌شده (Android Keystore AES-256) روی دستگاه ذخیره شده و درخواست‌های تحلیل علمی به‌صورت مستقیم و موازی با چرخش خودکار در زمان محدودیت نرخ (429) اجرا می‌شوند."
    } else {
        "Uploaded documents, project drafts, and exports remain stored locally on your device using Room and private app storage. Your Gemini API keys in the Multi-API Key Pool are encrypted on-device via Android Keystore (AES-256-GCM) and used directly for concurrent page analysis with automatic 429 cooldown rotation."
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                HelpSectionCard(
                    title = strings.helpWorkflowTitle,
                    icon = Icons.Rounded.AutoAwesome,
                    items = workflowItems,
                    numbered = true,
                    isFa = isFa
                )
            }
            item {
                HelpSectionCard(
                    title = strings.helpAccuracyTitle,
                    icon = Icons.Rounded.VerifiedUser,
                    items = accuracyRules,
                    numbered = true,
                    isFa = isFa
                )
            }
            item {
                HelpSectionCard(
                    title = strings.helpPrivacyTitle,
                    icon = Icons.Rounded.Security,
                    items = listOf(privacyNote),
                    numbered = false,
                    isFa = isFa
                )
            }
        }
    }
}

@Composable
private fun HelpSectionCard(
    title: String,
    icon: ImageVector,
    items: List<String>,
    numbered: Boolean,
    isFa: Boolean
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items.forEachIndexed { idx, line ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (numbered) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = formatHelpNum(idx + 1, isFa),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun formatHelpNum(n: Int, isFa: Boolean): String {
    val raw = n.toString().padStart(2, '0')
    if (!isFa) return raw
    val faDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    return raw.map { ch -> if (ch in '0'..'9') faDigits[ch - '0'] else ch }.joinToString("")
}
