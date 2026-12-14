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
        "بارگذاری اسناد درسی (PDF، DOCX یا تصویر صفحات کتاب و جزوه)",
        "استخراج متن، جداول، معادلات و تصاویر + تشخیص اسکن کم‌کیفیت",
        "تحلیل سریع علمی و استخراج رئوس مطالب با زنجیره ۷ مدل جمنای و چرخش خودکار کلیدها",
        "تنظیم سبک صفحه‌آرایی PDF (جزوه آکادمیک / خلاصه امتحانی / گزارش مصور) و سطح فشرده‌سازی",
        "بازنویسی دقیق علمی با حفظ واژگان فارسی، انگلیسی، فرمول‌های یونی‌کد و اصطلاحات لاتین",
        "جستجو و دریافت تصاویر علمی واقعی از وب (Wikimedia / Wikipedia) در کنار تصویرسازی هوش مصنوعی",
        "امکان بازسازی و شفاف‌سازی دیاگرام‌های اصلی منبع با مقایسه قبل و بعد",
        "ویرایش کامل بخش‌های PDF در کارگاه پیش‌نمایش همراه با واگرد/ازنو و بازتولید تک‌بخش",
        "کنترل کیفیت علمی خودکار (QC) برای تطبیق با منبع و شناسایی بخش‌های نیازمند بررسی",
        "تولید و فشرده‌سازی خودکار فایل نهایی PDF با نمایش درصد کاهش حجم و ذخیره یا اشتراک‌گذاری"
    ) else listOf(
        "Upload academic source files (PDF, DOCX, JPG, JPEG, PNG).",
        "Extract pages, tables, equations, and visuals with scan-quality alerts.",
        "Extract clean scientific sections using the 7-model Gemini fallback chain & multi-key pool.",
        "Configure PDF layout mode (Editorial Handbook, Compact Exam Notes, Illustrated) & compression.",
        "Rewrite academic content accurately preserving Persian, English, formulas, and Latin terms.",
        "Combine real scientific photos from Wikimedia/Wikipedia with AI educational illustrations.",
        "Reconstruct blurry textbook diagrams with side-by-side Before/After verification.",
        "Refine every PDF section in PDF Studio with live A4 preview, Undo/Redo, and web image picker.",
        "Run automated Quality Control (QC) to flag omissions, dense sections, or missing citations.",
        "Generate and auto-compress crisp A4 PDF documents with real size-reduction badges."
    )

    val accuracyRules = if (isFa) listOf(
        "هیچ حقیقت علمی یا مرجع پژوهشی جعلی توسط مدل تولید نمی‌شود.",
        "نام‌های علمی، اصطلاحات لاتین، واحدها و فرمول‌ها عیناً حفظ می‌شوند.",
        "بخش‌های مبهم یا ناخوانای اسکن با برچسب عدم قطعیت علامت‌گذاری می‌شوند.",
        "منبع تصاویر وب (Wikimedia/Wikipedia) و برچسب تصاویر هوش مصنوعی به‌روشنی درج می‌شوند.",
        "ردیابی منبع و شماره صفحه در تمام بخش‌های PDF حفظ می‌شود."
    ) else listOf(
        "Never invent scientific facts, anatomical structures, or fabricated citations.",
        "Preserve Latin taxonomy, units, chemical/math formulas, and source meanings.",
        "Mark blurry or ambiguous source passages as uncertain rather than guessing.",
        "Attribute web scientific photos cleanly and distinguish AI illustrations from micrographs.",
        "Maintain source page traceability across all A4 PDF sections."
    )

    val privacyNote = if (isFa) {
        "اسناد آپلودشده و تاریخچه پروژه‌ها به‌صورت محلی در حافظه امن دستگاه (Room) نگهداری می‌شوند. کلیدهای Gemini API شما در استخر چندکلیدی تنظیمات، به‌صورت رمزنگاری‌شده (Android Keystore AES-256) روی دستگاه ذخیره شده و درخواست‌های تحلیل علمی به‌صورت مستقیم و موازی با چرخش خودکار بین ۷ مدل جمنای اجرا می‌شوند."
    } else {
        "Uploaded documents, project drafts, and PDF exports remain stored locally on your device using Room and private app storage. Your Gemini API keys in the Multi-API Key Pool are encrypted on-device via Android Keystore (AES-256-GCM) and rotated across 7 Gemini models with automatic 429 cooldown protection."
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
