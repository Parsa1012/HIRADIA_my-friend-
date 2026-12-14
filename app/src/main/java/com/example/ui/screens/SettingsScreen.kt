package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.ContentLevel
import com.example.model.DeckLanguage
import com.example.model.ImageStrategy
import com.example.model.PdfCompressionLevel
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PresentationStyle
import com.example.model.ProjectSettings
import com.example.model.WritingStyle
import com.example.security.AiExecutionConfig
import com.example.security.ApiKeyEntry
import com.example.security.EnginePreset
import com.example.security.KeySelectionMode
import com.example.ui.components.AiEngineConfigSection
import com.example.ui.components.ApiKeyPoolSection
import com.example.ui.components.parseHexColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: ProjectSettings,
    uiLanguage: UiLanguage,
    darkMode: Boolean,
    apiKeys: List<ApiKeyEntry>,
    executionConfig: AiExecutionConfig,
    isTestingAllKeys: Boolean = false,
    onUpdateSettings: (ProjectSettings) -> Unit,
    onToggleUiLanguage: () -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    onApplyPreset: (EnginePreset) -> Unit,
    onSelectPrimaryModel: (String) -> Unit,
    onSelectKeyMode: (KeySelectionMode) -> Unit,
    onAddApiKeys: (String, String) -> Unit,
    onUpdateApiKey: (String, String, String, Int) -> Unit,
    onMoveKeyPriority: (String, Int) -> Unit,
    onMoveKeyModelPriority: (String, String, Int) -> Unit = { _, _, _ -> },
    onToggleApiKey: (String, Boolean) -> Unit,
    onRemoveApiKey: (String) -> Unit,
    onTestApiKey: (String) -> Unit,
    onTestAllApiKeys: () -> Unit = {},
    onClearCooldowns: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.projectSettingsTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isFa) "پیکربندی ۷ مدل جمنای، استخر کلیدها، تصاویر وب و فشرده‌سازی خودکار PDF"
                        else "Configure 7 Gemini models, API key pool, web visuals & automatic PDF compression",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // App Interface Preferences
            item {
                SettingsGroupCard(
                    title = if (isFa) "تنظیمات ظاهری و زبان برنامه" else "Interface & Theme",
                    icon = Icons.Rounded.DarkMode
                ) {
                    SettingSwitchRow(
                        label = strings.darkModeLabel,
                        checked = darkMode,
                        onCheckedChange = onToggleDarkMode,
                        tag = "dark_mode_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onToggleUiLanguage() }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.languageSwitchLabel, style = MaterialTheme.typography.bodyLarge)
                        FilterChip(
                            selected = true,
                            onClick = onToggleUiLanguage,
                            label = { Text(uiLanguage.label) }
                        )
                    }
                }
            }

            // Smart Engine Presets, 7-Model Choice & Key Mode
            item {
                AiEngineConfigSection(
                    config = executionConfig,
                    uiLanguage = uiLanguage,
                    onApplyPreset = onApplyPreset,
                    onSelectModel = onSelectPrimaryModel,
                    onSelectKeyMode = onSelectKeyMode
                )
            }

            // Multi-API Key Pool Manager (Priority, Status, Test, Toggle)
            item {
                ApiKeyPoolSection(
                    apiKeys = apiKeys,
                    activeModelName = executionConfig.primaryModel,
                    uiLanguage = uiLanguage,
                    isTestingAllKeys = isTestingAllKeys,
                    onAddKeys = onAddApiKeys,
                    onUpdateKey = onUpdateApiKey,
                    onMovePriority = onMoveKeyPriority,
                    onMoveKeyModelPriority = onMoveKeyModelPriority,
                    onToggleKey = onToggleApiKey,
                    onRemoveKey = onRemoveApiKey,
                    onTestKey = onTestApiKey,
                    onTestAllKeys = onTestAllApiKeys,
                    onClearCooldowns = onClearCooldowns
                )
            }

            // PDF Layout Style
            item {
                SettingsGroupCard(strings.pdfLayoutLabel, Icons.Rounded.PictureAsPdf) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfDocumentLayoutMode.entries.forEach { mode ->
                            val selected = settings.pdfLayoutMode == mode
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onUpdateSettings(settings.copy(pdfLayoutMode = mode)) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (isFa) mode.titleFa else mode.titleEn,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (isFa) mode.subtitleFa else mode.subtitleEn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Automatic PDF Compression Level
            item {
                SettingsGroupCard(strings.pdfCompressionLabel, Icons.Rounded.Compress) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfCompressionLevel.entries.forEach { level ->
                            FilterChip(
                                selected = settings.pdfCompressionLevel == level,
                                onClick = { onUpdateSettings(settings.copy(pdfCompressionLevel = level)) },
                                label = { Text(if (isFa) level.titleFa else level.titleEn) }
                            )
                        }
                    }
                    val activeComp = settings.pdfCompressionLevel
                    Text(
                        text = if (isFa) {
                            "فشرده‌سازی خودکار فعال: حداکثر ابعاد تصویر ${activeComp.maxImageDim}px • کیفیت JPEG ${activeComp.jpegQuality}% • بهینه‌سازی خودکار حجم هر صفحه A4"
                        } else {
                            "Auto compression active: max ${activeComp.maxImageDim}px raster, ${activeComp.jpegQuality}% JPEG quality, ~${activeComp.targetMaxKbPerPage} KB/page target"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SettingsGroupCard(strings.contentLevelLabel, Icons.Rounded.Tune) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ContentLevel.entries.forEach { item ->
                            FilterChip(
                                selected = settings.contentLevel == item,
                                onClick = { onUpdateSettings(settings.copy(contentLevel = item)) },
                                label = { Text(if (isFa) item.titleFa else item.titleEn) }
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroupCard(strings.writingStyleLabel, Icons.Rounded.AutoStories) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        WritingStyle.entries.forEach { item ->
                            FilterChip(
                                selected = settings.writingStyle == item,
                                onClick = { onUpdateSettings(settings.copy(writingStyle = item)) },
                                label = { Text(if (isFa) item.titleFa else item.titleEn) }
                            )
                        }
                    }
                }
            }

            // Mini Visual Preview Cards for A4 PDF Themes
            item {
                SettingsGroupCard(strings.presentationThemeLabel, Icons.Rounded.Palette) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PresentationStyle.entries.forEach { style ->
                            val selected = settings.presentationStyle == style
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .width(156.dp)
                                    .clickable { onUpdateSettings(settings.copy(presentationStyle = style)) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(parseHexColor(style.bgHex))
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(12.dp)
                                                .background(parseHexColor(style.primaryHex))
                                        )
                                        Column(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(36.dp)
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(parseHexColor(style.accentHex))
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(56.dp)
                                                    .height(3.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(parseHexColor(style.textHex).copy(alpha = 0.5f))
                                            )
                                        }
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isFa) style.titleFa else style.titleEn,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Web Photos + AI Illustrations Strategy
            item {
                SettingsGroupCard(strings.imageStrategyLabel, Icons.Rounded.Image) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ImageStrategy.entries.forEach { strat ->
                            FilterChip(
                                selected = settings.imageStrategy == strat,
                                onClick = { onUpdateSettings(settings.copy(imageStrategy = strat)) },
                                label = { Text(if (isFa) strat.titleFa else strat.titleEn) }
                            )
                        }
                    }
                    Text(
                        text = if (isFa) {
                            "در حالت ترکیبی، برنامه تصاویر واقعی علمی را از Wikimedia و Wikipedia جستجو کرده و در کنار تصویرسازی هوش مصنوعی در PDF قرار می‌دهد."
                        } else {
                            "Hybrid mode blends real scientific photography from Wikimedia Commons/Wikipedia with Gemini AI diagrams."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SettingsGroupCard(strings.deckLanguageLabel, Icons.Rounded.Language) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DeckLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.deckLanguage == lang,
                                onClick = { onUpdateSettings(settings.copy(deckLanguage = lang)) },
                                label = { Text(if (isFa) lang.titleFa else lang.titleEn) }
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroupCard(strings.additionalOptionsLabel, Icons.Rounded.CheckCircle) {
                    SettingSwitchRow(if (isFa) "واژه‌نامه علمی" else "Include Glossary", settings.includeGlossary, { onUpdateSettings(settings.copy(includeGlossary = it)) })
                    SettingSwitchRow(if (isFa) "تعاریف علمی دقیق" else "Include Definitions", settings.includeDefinitions, { onUpdateSettings(settings.copy(includeDefinitions = it)) })
                    SettingSwitchRow(if (isFa) "جداول مقایسه‌ای" else "Include Comparison Tables", settings.includeComparisonTables, { onUpdateSettings(settings.copy(includeComparisonTables = it)) })
                    SettingSwitchRow(if (isFa) "فلوچارت و مراحل فرآیند" else "Include Process Flowcharts", settings.includeFlowcharts, { onUpdateSettings(settings.copy(includeFlowcharts = it)) })
                    SettingSwitchRow(if (isFa) "اهداف یادگیری" else "Include Learning Objectives", settings.includeObjectives, { onUpdateSettings(settings.copy(includeObjectives = it)) })
                    SettingSwitchRow(if (isFa) "بخش جمع‌بندی نهایی" else "Include Summary Section", settings.includeSummary, { onUpdateSettings(settings.copy(includeSummary = it)) })
                    SettingSwitchRow(if (isFa) "شماره صفحه در PDF" else "Include PDF Page Numbers", settings.includePageNumbers, { onUpdateSettings(settings.copy(includePageNumbers = it)) })
                    SettingSwitchRow(if (isFa) "فهرست مراجع" else "Include References", settings.includeReferences, { onUpdateSettings(settings.copy(includeReferences = it)) })
                    SettingSwitchRow(if (isFa) "کپشن علمی تصاویر" else "Include Scientific Captions", settings.includeCaptions, { onUpdateSettings(settings.copy(includeCaptions = it)) })
                    SettingSwitchRow(if (isFa) "اصطلاحات لاتین و علمی" else "Include Latin Terminology", settings.includeLatinTerms, { onUpdateSettings(settings.copy(includeLatinTerms = it)) })
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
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
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier
        )
    }
}
