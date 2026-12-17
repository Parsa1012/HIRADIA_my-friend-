package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.BidiUtils
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.PdfJobStatus
import com.example.model.PdfQueueJob
import com.example.model.StudyProfile
import com.example.security.GeminiModelCatalog
import com.example.ui.components.StudyProfileSelectorCard
import com.example.ui.theme.AntiqueGold
import com.example.ui.theme.BotanicalGreen700
import com.example.ui.theme.BotanicalGreen900
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiLanguage: UiLanguage,
    currentProject: HiradiaProject = HiradiaProject(),
    recentProjects: List<HiradiaProject>,
    exportHistory: List<ExportRecord>,
    pdfJobQueue: List<PdfQueueJob> = emptyList(),
    readyApiKeysCount: Int = 0,
    totalApiKeysCount: Int = 0,
    activeModelName: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
    onToggleLanguage: () -> Unit,
    onNewProject: () -> Unit,
    onPickDocuments: () -> Unit,
    onOpenProject: (HiradiaProject) -> Unit,
    onDeleteProject: (String) -> Unit,
    onSelectStudyProfile: (StudyProfile) -> Unit = {},
    onQuickStartGeneratePdf: (StudyProfile) -> Unit = {},
    onSaveRecordToDevice: (ExportRecord) -> Unit = {},
    onShareRecord: (ExportRecord) -> Unit = {},
    onRegenerateRecord: (ExportRecord) -> Unit = {},
    onNavigateSettings: () -> Unit,
    onNavigateStudio: () -> Unit = {},
    onNavigateExport: () -> Unit,
    onNavigateHelp: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Asymmetric Observatory Hero Masthead
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = BotanicalGreen900),
                    border = BorderStroke(1.dp, AntiqueGold.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_botanical_1796927090508),
                            contentDescription = "HIRADIA Botanical Scientific Banner",
                            contentScale = ContentScale.Crop,
                            alpha = 0.22f,
                            modifier = Modifier.matchParentSize()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            BotanicalGreen900.copy(alpha = 0.80f),
                                            BotanicalGreen700.copy(alpha = 0.88f),
                                            BotanicalGreen900.copy(alpha = 0.96f)
                                        )
                                    )
                                )
                        )
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val ringColor = AntiqueGold.copy(alpha = 0.14f)
                            val cx = size.width * 0.86f
                            val cy = size.height * 0.22f
                            drawCircle(color = ringColor, radius = 92f, center = Offset(cx, cy), style = Stroke(width = 1.6f))
                            drawCircle(color = ringColor, radius = 148f, center = Offset(cx, cy), style = Stroke(width = 1.1f))
                            drawCircle(color = AntiqueGold.copy(alpha = 0.24f), radius = 4f, center = Offset(cx - 92f, cy))
                        }

                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = AntiqueGold.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(20.dp),
                                    border = BorderStroke(1.dp, AntiqueGold.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_hiradia_logo),
                                            contentDescription = strings.appName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        val verFa = BuildConfig.VERSION_NAME.map { ch ->
                                            if (ch in '0'..'9') ('۰' + (ch - '0')) else ch
                                        }.joinToString("")
                                        Text(
                                            text = if (isFa) "هیرادیا • ${BidiUtils.isolateLtr("v${BuildConfig.VERSION_NAME}")}" else "HIRADIA • v${BuildConfig.VERSION_NAME}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AntiqueGold,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                FilledTonalButton(
                                    onClick = onToggleLanguage,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = Color.White.copy(alpha = 0.14f),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("toggle_language_button")
                                ) {
                                    Icon(Icons.Rounded.Language, contentDescription = strings.languageSwitchLabel, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isFa) "EN" else "فارسی")
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = if (isFa) "آزمایشگاه هوشمند تدوین جزوه و PDF علمی" else "Academic Scientific PDF Atelier",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                                Text(
                                    text = strings.subtitleEngine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFE9E2D2)
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HeroStatChip(
                                    icon = Icons.Rounded.Key,
                                    text = if (isFa) "کلید آماده: $readyApiKeysCount از $totalApiKeysCount" else "Keys Ready: $readyApiKeysCount/$totalApiKeysCount",
                                    accent = if (readyApiKeysCount > 0) Color(0xFF8BE2AE) else Color(0xFFFAD38C)
                                )
                                HeroStatChip(
                                    icon = Icons.Rounded.Bolt,
                                    text = BidiUtils.isolateLtr(activeModelName),
                                    mono = true
                                )
                                HeroStatChip(
                                    icon = Icons.Rounded.Compress,
                                    text = if (isFa) "فشرده‌سازی خودکار PDF" else "Auto PDF Compression",
                                    accent = Color(0xFFE8D39A)
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                            ) {
                                Button(
                                    onClick = onNewProject,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AntiqueGold,
                                        contentColor = BotanicalGreen900
                                    ),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("new_project_button")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.newProject, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onNavigateHelp,
                                    border = BorderStroke(1.dp, AntiqueGold.copy(alpha = 0.7f)),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("help_guide_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = strings.helpAndGuide, tint = AntiqueGold)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.helpAndGuide, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            // 1.5 Quick Start (1-2 Taps) with Smart Study Profiles
            item {
                val activeProfile = currentProject.settings.studyProfile ?: StudyProfile.DEEP_LECTURE_NOTES
                val activeJobsCount = pdfJobQueue.count { it.status == PdfJobStatus.QUEUED || it.status == PdfJobStatus.RUNNING }
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth().testTag("quick_start_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.quickStartTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = strings.quickStartSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (activeJobsCount > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = if (isFa) "$activeJobsCount در صف PDF" else "$activeJobsCount queued",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        StudyProfileSelectorCard(
                            activeProfile = currentProject.settings.studyProfile,
                            uiLanguage = uiLanguage,
                            onSelectProfile = onSelectStudyProfile
                        )

                        Button(
                            onClick = {
                                if (currentProject.documents.isNotEmpty()) {
                                    onQuickStartGeneratePdf(activeProfile)
                                } else {
                                    onSelectStudyProfile(activeProfile)
                                    onPickDocuments()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("quick_start_generate_button")
                        ) {
                            Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (currentProject.documents.isNotEmpty()) {
                                    if (isFa) "تولید سریع PDF (${activeProfile.titleFa})" else "Quick Build PDF (${activeProfile.titleEn})"
                                } else {
                                    if (isFa) "آپلود فایل و ساخت خودکار PDF" else "Pick File & Auto-Build PDF"
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 2. Tactile Dashed Document Dropzone Portal (PDF, DOCX, IMG)
            item {
                val dashColor = MaterialTheme.colorScheme.secondary
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onPickDocuments)
                        .testTag("upload_dropzone_card")
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Canvas(modifier = Modifier.matchParentSize().padding(6.dp)) {
                            drawRoundRect(
                                color = dashColor.copy(alpha = 0.5f),
                                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                                style = Stroke(
                                    width = 1.6.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                                )
                            )
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = strings.uploadDocumentsTitle,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(14.dp).size(30.dp)
                                )
                            }
                            Text(
                                text = strings.uploadDocumentsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.uploadDocumentsSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                listOf("PDF", "DOCX", "IMG").forEach { fmt ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = fmt,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Button(
                                onClick = onPickDocuments,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_pick_files_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.pickFilesButton)
                            }
                        }
                    }
                }
            }

            // 3. 2x2 Bento Quick-Access Workspace Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        BentoActionTile(
                            icon = Icons.Rounded.Settings,
                            title = strings.navSettings,
                            subtitle = if (isFa) "۷ مدل جمنای، کلیدها و فشرده‌سازی" else "7 Models, Keys & Compression",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = onNavigateSettings,
                            modifier = Modifier.weight(1f).testTag("quick_settings_card")
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.DownloadDone,
                            title = strings.exportHistoryTitle,
                            subtitle = if (isFa) "${exportHistory.size} فایل PDF خروجی" else "${exportHistory.size} exported PDF(s)",
                            tint = MaterialTheme.colorScheme.secondary,
                            onClick = onNavigateExport,
                            modifier = Modifier.weight(1f).testTag("quick_exports_card")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        BentoActionTile(
                            icon = Icons.Rounded.PictureAsPdf,
                            title = strings.navStudio,
                            subtitle = if (isFa) "بخش‌های PDF، عکس وب و AI" else "PDF Sections, Web & AI Visuals",
                            tint = ScientificSuccess,
                            onClick = onNavigateStudio,
                            modifier = Modifier.weight(1f)
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.Key,
                            title = if (isFa) "سلامت کلیدهای API" else "API Key Pool",
                            subtitle = if (readyApiKeysCount == 0 && totalApiKeysCount == 0) {
                                if (isFa) "نیازمند ثبت کلید جمنای" else "Add a Gemini key"
                            } else {
                                if (isFa) "$readyApiKeysCount کلید آماده پردازش" else "$readyApiKeysCount healthy key(s)"
                            },
                            tint = if (readyApiKeysCount > 0) ScientificSuccess else ScientificWarning,
                            onClick = onNavigateSettings,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3.5 Recent PDFs Quick Re-Download / Share / Regenerate
            if (exportHistory.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.exportHistoryTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        FilledTonalButton(
                            onClick = onNavigateExport,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(if (isFa) "همه خروجی‌ها" else "View All", maxLines = 1)
                        }
                    }
                }

                items(exportHistory.take(3), key = { "dash_exp_${it.id}" }) { rec ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = BidiUtils.isolateLtr(rec.formatLabel),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = rec.projectTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { onSaveRecordToDevice(rec) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = strings.saveToDeviceBtn, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.saveToDeviceBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onShareRecord(rec) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = strings.shareFileBtn, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.shareFileBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onRegenerateRecord(rec) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = strings.regeneratePdfBtn, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.regeneratePdfBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            // 4. Recent Projects Archive
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.recentProjectsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (recentProjects.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "${recentProjects.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (recentProjects.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_studio_1796927090765),
                                contentDescription = strings.noProjectsTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            )
                            Text(strings.noProjectsTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = strings.noProjectsSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(recentProjects, key = { it.id }) { proj ->
                    val statusLabel = when {
                        proj.sections.isNotEmpty() -> if (isFa) "${proj.sections.size} بخش PDF آماده" else "${proj.sections.size} PDF sections"
                        proj.outline != null -> if (isFa) "${proj.outline.sections.size} سرفصل" else "${proj.outline.sections.size} sections"
                        else -> if (isFa) "سند خام" else "Draft"
                    }
                    val statusColor = when {
                        proj.sections.isNotEmpty() -> ScientificSuccess
                        proj.outline != null -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProject(proj) }
                            .testTag("project_card_${proj.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (proj.sections.isNotEmpty()) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(11.dp).size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = proj.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = statusColor.copy(alpha = 0.13f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusColor,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    val dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                        .format(Date(proj.updatedAt))
                                    Text(
                                        text = "${proj.documents.size} ${if (isFa) "فایل" else "doc"} • $dateStr",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteProject(proj.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = strings.deleteLabel,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatChip(
    icon: ImageVector,
    text: String,
    accent: Color = Color(0xFFF6EFE0),
    mono: Boolean = false
) {
    Surface(
        color = Color.White.copy(alpha = 0.11f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = if (mono) FontFamily.Monospace else null,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BentoActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .heightIn(min = 86.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = tint.copy(alpha = 0.12f),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(7.dp).size(19.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
