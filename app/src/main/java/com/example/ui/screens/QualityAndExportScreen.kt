package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.IssueSeverity
import com.example.processing.DocumentProcessor
import com.example.ui.theme.ScientificError
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning

@Composable
fun QualityAndExportScreen(
    project: HiradiaProject,
    uiLanguage: UiLanguage,
    exportHistory: List<ExportRecord>,
    documentProcessor: DocumentProcessor,
    onRunQualityControl: () -> Unit,
    onJumpToSection: (Int) -> Unit,
    onExportHandbookPdf: () -> Unit,
    onExportCompactPdf: () -> Unit,
    onExportIllustratedPdf: () -> Unit,
    onSaveRecordToDevice: (ExportRecord) -> Unit,
    onShareRecord: (ExportRecord) -> Unit,
    onDeleteExportRecord: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    val qc = project.qcReport
    val compression = project.settings.pdfCompressionLevel

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // QC Health Score Hero Card
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (qc != null) {
                                val crit = qc.issues.count { it.severity == IssueSeverity.CRITICAL }
                                val warn = qc.issues.count { it.severity == IssueSeverity.WARNING }
                                val sug = qc.issues.count { it.severity == IssueSeverity.SUGGESTION }
                                val score = (100 - crit * 18 - warn * 7 - sug * 2).coerceIn(12, 100)
                                val ringColor = when {
                                    score >= 85 -> ScientificSuccess
                                    score >= 65 -> ScientificWarning
                                    else -> ScientificError
                                }
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                                    CircularProgressIndicator(
                                        progress = { score / 100f },
                                        strokeWidth = 6.dp,
                                        color = ringColor,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Text(
                                        text = "$score%",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ringColor
                                    )
                                }
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(54.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.AutoMirrored.Rounded.FactCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = strings.qualityControlTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = strings.qcDisclaimer,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = onRunQualityControl,
                            enabled = project.sections.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("run_qc_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.runQualityControlBtn)
                        }
                    }
                }
            }

            if (qc != null) {
                item {
                    val criticalCount = qc.issues.count { it.severity == IssueSeverity.CRITICAL }
                    val warnCount = qc.issues.count { it.severity == IssueSeverity.WARNING }
                    val sugCount = qc.issues.count { it.severity == IssueSeverity.SUGGESTION }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SeverityCounterChip(strings.criticalLabel, criticalCount, ScientificError, Modifier.weight(1f))
                        SeverityCounterChip(strings.warningLabel, warnCount, ScientificWarning, Modifier.weight(1f))
                        SeverityCounterChip(strings.suggestionLabel, sugCount, ScientificSuccess, Modifier.weight(1f))
                    }
                }

                if (qc.summary.isNotBlank()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = qc.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                itemsIndexed(qc.issues, key = { idx, issue -> "${issue.id}_$idx" }) { _, issue ->
                    val accent = when (issue.severity) {
                        IssueSeverity.CRITICAL -> MaterialTheme.colorScheme.error
                        IssueSeverity.WARNING -> ScientificWarning
                        IssueSeverity.SUGGESTION -> MaterialTheme.colorScheme.primary
                    }
                    val bg = when (issue.severity) {
                        IssueSeverity.CRITICAL -> MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                        IssueSeverity.WARNING -> ScientificWarning.copy(alpha = 0.14f)
                        IssueSeverity.SUGGESTION -> MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .width(5.dp)
                                    .heightIn(min = 84.dp)
                                    .background(accent)
                            )
                            Column(
                                modifier = Modifier.weight(1f).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = accent.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "${issue.category} • ${if (isFa) "بخش" else "Section"} ${issue.sectionIndex + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    TextButton(onClick = { onJumpToSection(issue.sectionIndex) }) {
                                        Text(if (isFa) "بخش ${issue.sectionIndex + 1}" else "Section ${issue.sectionIndex + 1}")
                                    }
                                }
                                Text(issue.message, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                if (issue.recommendation.isNotBlank()) {
                                    Text(
                                        text = issue.recommendation,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Active Automatic PDF Compression Status Pill + 3 PDF Output Modes
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isFa) "خروجی‌های استاندارد PDF علمی" else "Academic PDF Export Studio",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = ScientificSuccess.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ScientificSuccess.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Compress, contentDescription = null, tint = ScientificSuccess, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (isFa) {
                                    "${strings.compressionSavedLabel}: ${compression.titleFa} (بهینه‌سازی خودکار تصاویر و صفحات A4)"
                                } else {
                                    "${strings.compressionSavedLabel}: ${compression.titleEn} (Auto image & page optimization)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = ScientificSuccess,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExportFormatOptionCard(
                        icon = Icons.Rounded.PictureAsPdf,
                        badge = "A4 • HANDBOOK",
                        title = strings.exportHandbookPdfBtn,
                        subtitle = if (isFa) "جزوه آکادمیک منسجم شامل چکیده، اهداف یادگیری، تیترهای شماره‌دار، جداول، فرمول‌ها و تصاویر علمی با فشرده‌سازی خودکار"
                        else "Editorial A4 academic handbook with abstract, objectives, formulas, tables, web/AI visuals & auto-compression",
                        buttonLabel = strings.exportHandbookPdfBtn,
                        isPrimary = true,
                        enabled = project.sections.isNotEmpty(),
                        testTag = "export_handbook_pdf_button",
                        onClick = onExportHandbookPdf
                    )
                    ExportFormatOptionCard(
                        icon = Icons.Rounded.AutoStories,
                        badge = "A4 • COMPACT",
                        title = strings.exportCompactPdfBtn,
                        subtitle = if (isFa) "نسخه فشرده و نکته‌محور برای مرور سریع امتحان با حداکثر تراکم مطالب در هر صفحه A4"
                        else "High-yield A4 exam revision layout packing key points and equations efficiently",
                        buttonLabel = strings.exportCompactPdfBtn,
                        isPrimary = false,
                        enabled = project.sections.isNotEmpty(),
                        testTag = "export_compact_pdf_button",
                        onClick = onExportCompactPdf
                    )
                    ExportFormatOptionCard(
                        icon = Icons.Rounded.Image,
                        badge = "A4 • ILLUSTRATED",
                        title = strings.exportIllustratedPdfBtn,
                        subtitle = if (isFa) "گزارش مصور علمی با نمایش برجسته تصاویر دریافت‌شده از وب، دیاگرام‌های AI و زیرنویس‌های تشریحی"
                        else "Visual-forward scientific PDF placing web photos and AI schematics prominently beneath headings",
                        buttonLabel = strings.exportIllustratedPdfBtn,
                        isPrimary = false,
                        useOutlined = true,
                        enabled = project.sections.isNotEmpty(),
                        testTag = "export_illustrated_pdf_button",
                        onClick = onExportIllustratedPdf
                    )
                }
            }

            // Export History with Compression Savings Badge
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(strings.exportHistoryTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }

            if (exportHistory.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.noExportsYet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(exportHistory, key = { it.id }) { rec ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = rec.formatLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = rec.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${rec.projectTitle} • ${documentProcessor.formatSize(rec.fileSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (rec.compressionSavedPercent > 0) {
                                            Surface(
                                                color = ScientificSuccess.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = if (isFa) "${rec.compressionSavedPercent}% فشرده‌تر" else "-${rec.compressionSavedPercent}% compressed",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ScientificSuccess,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                IconButton(onClick = { onDeleteExportRecord(rec.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteLabel, tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { onSaveRecordToDevice(rec) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_export_${rec.id}")
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.saveToDeviceBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onShareRecord(rec) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_export_${rec.id}")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.shareFileBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportFormatOptionCard(
    icon: ImageVector,
    badge: String,
    title: String,
    subtitle: String,
    buttonLabel: String,
    isPrimary: Boolean,
    useOutlined: Boolean = false,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(
            width = 1.dp,
            color = if (isPrimary) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = if (isPrimary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            when {
                isPrimary -> Button(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag(testTag)
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(buttonLabel)
                }
                useOutlined -> OutlinedButton(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag(testTag)
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(buttonLabel)
                }
                else -> FilledTonalButton(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag(testTag)
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun SeverityCounterChip(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}
