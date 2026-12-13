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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import com.example.model.OutputFormat
import com.example.model.PresentationStyle
import com.example.model.ProjectSettings
import com.example.model.SlideCountMode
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
                        text = if (isFa) "پیکربندی مدل‌های جمنای، استخر کلیدها و استاندارد علمی خروجی"
                        else "Configure Gemini execution routing, key pool, and academic output styling",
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

            // Smart Engine Presets, Model Choice & Key Mode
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

            // Output Format & Content Depth
            item {
                SettingsGroupCard(strings.outputFormatLabel, Icons.Rounded.Slideshow) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutputFormat.entries.forEach { item ->
                            FilterChip(
                                selected = settings.outputFormat == item,
                                onClick = { onUpdateSettings(settings.copy(outputFormat = item)) },
                                label = { Text(if (isFa) item.titleFa else item.titleEn) }
                            )
                        }
                    }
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

            // Mini Visual Preview Cards for Presentation Themes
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
                                    // Miniature 16:9 slide color preview
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(parseHexColor(style.bgHex))
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(10.dp)
                                                .background(parseHexColor(style.primaryHex))
                                        )
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(parseHexColor(style.accentHex))
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(44.dp)
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(parseHexColor(style.textHex).copy(alpha = 0.55f))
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
                }
            }

            item {
                SettingsGroupCard(strings.slideCountLabel, Icons.Rounded.FormatListNumbered) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SlideCountMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.slideCountMode == mode,
                                onClick = { onUpdateSettings(settings.copy(slideCountMode = mode)) },
                                label = { Text(if (isFa) mode.titleFa else mode.titleEn) }
                            )
                        }
                    }
                    if (settings.slideCountMode == SlideCountMode.CUSTOM) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = if (isFa) "${settings.customSlideCount} اسلاید" else "${settings.customSlideCount} slides",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Slider(
                                    value = settings.customSlideCount.toFloat(),
                                    onValueChange = { onUpdateSettings(settings.copy(customSlideCount = it.toInt())) },
                                    valueRange = 4f..24f,
                                    steps = 19
                                )
                            }
                        }
                    }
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
                    SettingSwitchRow(if (isFa) "اسلاید جمع‌بندی" else "Include Summary Slides", settings.includeSummary, { onUpdateSettings(settings.copy(includeSummary = it)) })
                    SettingSwitchRow(if (isFa) "شماره صفحه منبع" else "Include Source Page Numbers", settings.includePageNumbers, { onUpdateSettings(settings.copy(includePageNumbers = it)) })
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
