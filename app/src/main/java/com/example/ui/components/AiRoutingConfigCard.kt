package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localization.UiLanguage
import com.example.model.BidiUtils
import com.example.security.AiExecutionConfig
import com.example.security.EnginePreset
import com.example.security.GeminiModelCatalog
import com.example.security.KeySelectionMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiEngineConfigSection(
    config: AiExecutionConfig,
    uiLanguage: UiLanguage,
    onApplyPreset: (EnginePreset) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectKeyMode: (KeySelectionMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val isFa = uiLanguage == UiLanguage.FA
    val fallbackChain = GeminiModelCatalog.fallbackChainFor(config.primaryModel)
    val selectedOption = GeminiModelCatalog.supportedTextModels.firstOrNull { it.id == config.primaryModel }
        ?: GeminiModelCatalog.supportedTextModels.first()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isFa) "پیکربندی هوشمند موتور و پیش‌فرض‌های آماده" else "Smart Engine Presets & 7-Model Routing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // 1. One-Tap Presets
            Text(
                text = if (isFa) "پیش‌فرض‌های آماده (اعمال با یک ضربه)" else "One-Tap Presets",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EnginePreset.entries.forEach { preset ->
                    val selected = config.activePreset == preset
                    val presetIcon = when (preset) {
                        EnginePreset.STABLE_ECONOMIC -> Icons.Rounded.AutoFixHigh
                        EnginePreset.HIGH_SPEED -> Icons.Rounded.Speed
                        EnginePreset.RESILIENT_ANTI_DROP -> Icons.Rounded.Shield
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onApplyPreset(preset) }
                            .testTag("preset_${preset.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = presetIcon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isFa) preset.titleFa else preset.titleEn,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isFa) preset.descFa else preset.descEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Primary Model Selection (7 Gemini models)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isFa) "انتخاب مدل اصلی جمنای (${GeminiModelCatalog.supportedTextModels.size} مدل)"
                        else "Primary Gemini Model (${GeminiModelCatalog.supportedTextModels.size} models)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GeminiModelCatalog.supportedTextModels.forEach { option ->
                    val tier = if (isFa) option.tierFa else option.tierEn
                    FilterChip(
                        selected = config.primaryModel == option.id,
                        onClick = { onSelectModel(option.id) },
                        label = {
                            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                Text(
                                    text = BidiUtils.isolateLtr(option.id),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (config.primaryModel == option.id) FontWeight.Bold else FontWeight.Medium
                                )
                                if (tier.isNotBlank()) {
                                    Text(
                                        text = tier,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("model_chip_${option.id}")
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isFa) "${selectedOption.titleFa} — ${selectedOption.subtitleFa}"
                        else "${selectedOption.titleEn} — ${selectedOption.subtitleEn}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isFa) {
                            "زنجیره جایگزین خودکار: ${fallbackChain.joinToString(" ← ") { BidiUtils.isolateLtr(it) }}"
                        } else {
                            "Auto fallback chain: ${fallbackChain.joinToString(" -> ")}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. Key Usage Mode
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Hub, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isFa) "نحوه استفاده از کلیدهای استخر" else "API Key Selection Strategy",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeySelectionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.keySelectionMode == mode,
                        onClick = { onSelectKeyMode(mode) },
                        label = { Text(if (isFa) mode.titleFa else mode.titleEn) },
                        modifier = Modifier.testTag("key_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Text(
                text = if (isFa) config.keySelectionMode.descFa else config.keySelectionMode.descEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isFa) {
                        "صف‌بندی با تاخیر: ${config.requestSpacingMs}ms • Retry بازگشت نمایی: ${config.retryBaseDelayMs / 1000.0}s+ • سقف سهمیه کلید: ${config.perKeyRpmLimit} در دقیقه • وقفه مدار: ۶ خطای متوالی"
                    } else {
                        "Queue spacing: ${config.requestSpacingMs}ms • Exponential retry base: ${config.retryBaseDelayMs}ms • Per-key cap: ${config.perKeyRpmLimit} RPM • Circuit breaker: 6 failures"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}
