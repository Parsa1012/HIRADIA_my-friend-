package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ai.CircuitState
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.BidiUtils
import com.example.security.ApiKeyEntry
import com.example.security.ApiKeyStatus
import com.example.service.AnalysisLiveStatus
import com.example.ui.theme.ScientificError
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeyPoolSection(
    apiKeys: List<ApiKeyEntry>,
    activeModelName: String,
    uiLanguage: UiLanguage,
    isTestingAllKeys: Boolean = false,
    onAddKeys: (rawInput: String, label: String) -> Unit,
    onUpdateKey: (id: String, label: String, key: String, priority: Int) -> Unit,
    onMovePriority: (id: String, delta: Int) -> Unit,
    onMoveKeyModelPriority: (id: String, modelId: String, delta: Int) -> Unit = { _, _, _ -> },
    onToggleKey: (id: String, enabled: Boolean) -> Unit,
    onRemoveKey: (id: String) -> Unit,
    onTestKey: (id: String) -> Unit,
    onTestAllKeys: () -> Unit = {},
    onClearCooldowns: () -> Unit,
    onResetKeyCooldown: (id: String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    var newKeyInput by remember { mutableStateOf("") }
    var newLabelInput by remember { mutableStateOf("") }
    var editingEntryId by remember { mutableStateOf<String?>(null) }
    val editingEntry = remember(apiKeys, editingEntryId) {
        editingEntryId?.let { id -> apiKeys.firstOrNull { it.id == id } }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val hasCoolingOrQuotaKeys = apiKeys.any { it.isEnabled && (it.cooldownUntilMs > nowMs || it.quotaResetAtMs > nowMs) }
    LaunchedEffect(hasCoolingOrQuotaKeys, apiKeys) {
        nowMs = System.currentTimeMillis()
        while (apiKeys.any { it.isEnabled && (it.cooldownUntilMs > nowMs || it.quotaResetAtMs > nowMs) }) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val readyCount = apiKeys.count { it.isAvailableAt(nowMs) }
    val inUseCount = apiKeys.count { it.isEnabled && (it.inFlightCount > 0 || it.status == ApiKeyStatus.ACTIVE) }
    val cooldownCount = apiKeys.count { it.isEnabled && it.cooldownUntilMs > nowMs }
    val exhaustedCount = apiKeys.count { it.isEnabled && it.isQuotaSaturated(nowMs) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.apiKeyPoolTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (cooldownCount > 0 || exhaustedCount > 0) {
                    TextButton(onClick = onClearCooldowns) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.clearCooldownsAction)
                    }
                }
            }

            Text(
                text = strings.apiKeyPoolSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = if (isFa) "آماده: $readyCount از ${apiKeys.size}" else "Ready: $readyCount / ${apiKeys.size}",
                    highlight = readyCount > 0
                )
                if (inUseCount > 0) {
                    StatusPill(
                        text = if (isFa) "در حال استفاده: $inUseCount" else "In Use: $inUseCount",
                        highlight = true
                    )
                }
                if (cooldownCount > 0) {
                    StatusPill(
                        text = if (isFa) "مدار باز (Cooldown): $cooldownCount" else "Cooldown: $cooldownCount",
                        warning = true
                    )
                }
                if (exhaustedCount > 0) {
                    StatusPill(
                        text = if (isFa) "محدودیت سهمیه: $exhaustedCount" else "Quota Full: $exhaustedCount",
                        warning = true
                    )
                }
                StatusPill(
                    text = if (isFa) "مدل تست: ${BidiUtils.isolateLtr(activeModelName)}" else "Test model: $activeModelName"
                )
            }

            if (apiKeys.isNotEmpty()) {
                FilledTonalButton(
                    onClick = onTestAllKeys,
                    enabled = !isTestingAllKeys,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("test_all_api_keys_button")
                ) {
                    if (isTestingAllKeys) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isFa) "در حال تست همه کلیدها..." else "Testing all keys...")
                    } else {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.testAllKeysAction)
                    }
                }
            }

            OutlinedTextField(
                value = newLabelInput,
                onValueChange = { newLabelInput = it },
                label = { Text(if (isFa) "برچسب اختیاری (مثلاً کلید اول)" else "Optional label (e.g. Key #1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("api_key_label_input")
            )

            OutlinedTextField(
                value = newKeyInput,
                onValueChange = { newKeyInput = it },
                label = { Text(if (isFa) "کلید(های) Gemini API — چند کلید را خط‌به‌خط وارد کنید" else "Gemini API Key(s) — one or multiple lines") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().testTag("api_key_value_input")
            )

            Button(
                onClick = {
                    if (newKeyInput.isNotBlank()) {
                        onAddKeys(newKeyInput, newLabelInput)
                        newKeyInput = ""
                        newLabelInput = ""
                    }
                },
                enabled = newKeyInput.trim().length >= 16,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add_api_keys_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.addApiKeysAction)
            }

            if (apiKeys.isEmpty()) {
                Surface(
                    color = ScientificWarning.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isFa) {
                            "هنوز کلید API اضافه نشده است. برای تحلیل سریع و تا ۷۰ صفحه‌ای، یک یا چند کلید Gemini API اضافه کنید."
                        } else {
                            "No API keys saved yet. Add 1 or more Gemini API keys for fast parallel PDF analysis up to 70 pages."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ScientificWarning,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    apiKeys.forEachIndexed { idx, entry ->
                        ApiKeyItemCard(
                            entry = entry,
                            activeModelName = activeModelName,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < apiKeys.lastIndex,
                            nowMs = nowMs,
                            isFa = isFa,
                            testButtonLabel = strings.testKeyAction,
                            resetCooldownLabel = strings.resetCooldownBtn,
                            latencyLabel = strings.latencyLabel,
                            onMoveUp = { onMovePriority(entry.id, -1) },
                            onMoveDown = { onMovePriority(entry.id, 1) },
                            onToggle = { onToggleKey(entry.id, it) },
                            onTest = { onTestKey(entry.id) },
                            onResetCooldown = { onResetKeyCooldown(entry.id) },
                            onEdit = { editingEntryId = entry.id },
                            onDelete = { onRemoveKey(entry.id) }
                        )
                    }
                }
            }
        }
    }

    editingEntry?.let { entry ->
        var editLabel by remember(entry.id) { mutableStateOf(entry.label) }
        var editSecret by remember(entry.id) { mutableStateOf(entry.apiKey) }
        var editPriority by remember(entry.id) { mutableStateOf(entry.priority.toString()) }
        var revealSecret by remember(entry.id) { mutableStateOf(false) }
        val keyChain = entry.effectiveModelChain(activeModelName)

        Dialog(onDismissRequest = { editingEntryId = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (isFa) "ویرایش کلید، اولویت و زنجیره مدل" else "Edit Key, Priority & Model Chain", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = editLabel,
                        onValueChange = { editLabel = it },
                        label = { Text(if (isFa) "نام کلید" else "Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editPriority,
                        onValueChange = { input -> editPriority = input.filter { it.isDigit() }.take(2) },
                        label = { Text(if (isFa) "اولویت (۱ = بالاترین اولویت)" else "Priority (1 = highest)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editSecret,
                        onValueChange = { editSecret = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (revealSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { revealSecret = !revealSecret }) {
                                Icon(
                                    if (revealSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = if (isFa) "اولویت مدل‌های مستقل این کلید:" else "Per-key model fallback priority:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        keyChain.forEachIndexed { mIdx, modelId ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${mIdx + 1}.",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = BidiUtils.isolateLtr(modelId),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onMoveKeyModelPriority(entry.id, modelId, -1) },
                                        enabled = mIdx > 0,
                                        modifier = Modifier.size(48.dp).testTag("move_key_model_up_$mIdx")
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move model up", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onMoveKeyModelPriority(entry.id, modelId, 1) },
                                        enabled = mIdx < keyChain.lastIndex,
                                        modifier = Modifier.size(48.dp).testTag("move_key_model_down_$mIdx")
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move model down", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { editingEntryId = null }) {
                            Text(strings.closeLabel)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val parsedPrio = editPriority.toIntOrNull()?.coerceIn(1, 99) ?: entry.priority
                                onUpdateKey(entry.id, editLabel, editSecret, parsedPrio)
                                editingEntryId = null
                            },
                            enabled = editSecret.trim().length >= 16
                        ) {
                            Text(strings.saveLabel)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiKeyItemCard(
    entry: ApiKeyEntry,
    activeModelName: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    nowMs: Long,
    isFa: Boolean,
    testButtonLabel: String,
    resetCooldownLabel: String,
    latencyLabel: String,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onTest: () -> Unit,
    onResetCooldown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val cooldownSec = entry.remainingCooldownSec(nowMs)
    val quotaUsed = entry.effectiveWindowRequests(nowMs)
    val quotaLimit = entry.minuteQuotaLimit.coerceAtLeast(1)
    val quotaPct = entry.quotaUsagePercent(nowMs)
    val effectiveLatency = entry.avgLatencyMs ?: entry.lastLatencyMs
    val effectiveStatus = when {
        !entry.isEnabled -> ApiKeyStatus.READY
        entry.status == ApiKeyStatus.TESTING -> ApiKeyStatus.TESTING
        entry.status == ApiKeyStatus.INVALID -> ApiKeyStatus.INVALID
        entry.isQuotaSaturated(nowMs) -> ApiKeyStatus.QUOTA_EXHAUSTED
        cooldownSec > 0 -> ApiKeyStatus.COOLDOWN
        entry.inFlightCount > 0 -> ApiKeyStatus.ACTIVE
        else -> entry.status
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = if (isFa) "اولویت ${entry.priority}" else "#${entry.priority}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = BidiUtils.isolateLtr(entry.maskedKey()),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = entry.isEnabled, onCheckedChange = onToggle)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val (badgeText, badgeColor) = when {
                    !entry.isEnabled -> (if (isFa) "غیرفعال" else "Disabled") to MaterialTheme.colorScheme.onSurfaceVariant
                    effectiveStatus == ApiKeyStatus.TESTING -> (if (isFa) "در حال تست..." else "Testing...") to MaterialTheme.colorScheme.primary
                    effectiveStatus == ApiKeyStatus.INVALID -> (if (isFa) "نامعتبر / قرنطینه خودکار" else "Invalid / Quota Quarantined") to ScientificError
                    effectiveStatus == ApiKeyStatus.QUOTA_EXHAUSTED -> (if (isFa) "محدودیت 429 • ${cooldownSec}s" else "Rate-Limited 429 (${cooldownSec}s)") to ScientificWarning
                    effectiveStatus == ApiKeyStatus.COOLDOWN -> (if (isFa) "مدار باز • ${cooldownSec}s" else "Cooldown (${cooldownSec}s)") to ScientificWarning
                    effectiveStatus == ApiKeyStatus.ACTIVE -> (if (isFa) "در حال پردازش (${entry.inFlightCount.coerceAtLeast(1)}x)" else "In Use (${entry.inFlightCount.coerceAtLeast(1)}x)") to MaterialTheme.colorScheme.primary
                    else -> {
                        val msTag = effectiveLatency?.let { " • ${BidiUtils.isolateLtr("~${it}ms")}" }.orEmpty()
                        (if (isFa) "سالم (${entry.successCount} موفق)$msTag" else "Healthy (${entry.successCount} ok)$msTag") to ScientificSuccess
                    }
                }

                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (entry.isEnabled && effectiveStatus != ApiKeyStatus.INVALID) {
                val curModel = entry.currentModelLabel(activeModelName)
                val chain = entry.effectiveModelChain(activeModelName)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill(
                        text = if (isFa) "مدل فعال: ${BidiUtils.isolateLtr(curModel)}" else "Model: $curModel",
                        highlight = true
                    )
                    effectiveLatency?.let { ms ->
                        StatusPill(
                            text = "$latencyLabel: ${BidiUtils.isolateLtr("${ms}ms")}",
                            highlight = ms < 1_800L,
                            warning = ms >= 4_500L
                        )
                    }
                    if (chain.size > 1 && entry.modelPriorityChain.isNotEmpty()) {
                        StatusPill(
                            text = if (isFa) "زنجیره مستقل (${chain.size})" else "Custom chain (${chain.size})"
                        )
                    }
                    entry.modelCooldowns.forEach { (modelId, _) ->
                        val rem = entry.remainingModelCooldownSec(modelId, nowMs)
                        if (rem > 0L) {
                            StatusPill(
                                text = "${BidiUtils.isolateLtr(modelId)} (${rem}s)",
                                warning = true
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (effectiveStatus == ApiKeyStatus.TESTING) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        OutlinedButton(
                            onClick = onTest,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(testButtonLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (cooldownSec > 0L || entry.isQuotaSaturated(nowMs)) {
                        FilledTonalButton(
                            onClick = onResetCooldown,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("reset_key_cooldown_${entry.id}")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(resetCooldownLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move priority up", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move priority down", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit key", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete key", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (entry.isEnabled && effectiveStatus != ApiKeyStatus.INVALID) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isFa) "مصرف سهمیه لحظه‌ای: $quotaUsed از $quotaLimit در دقیقه" else "Minute quota: $quotaUsed / $quotaLimit RPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (quotaPct >= 80) ScientificWarning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (entry.errorCount > 0) {
                            Text(
                                text = if (isFa) "خطاها: ${entry.errorCount}" else "Errors: ${entry.errorCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ScientificWarning
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (quotaPct / 100f).coerceIn(0f, 1f) },
                        color = if (quotaPct >= 85) ScientificWarning else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (!entry.lastError.isNullOrBlank()) {
                Text(
                    text = entry.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (effectiveStatus == ApiKeyStatus.INVALID) ScientificError else ScientificWarning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveAnalysisStatusCard(
    status: AnalysisLiveStatus,
    uiLanguage: UiLanguage,
    onManageKeysClick: () -> Unit,
    onPauseClick: (() -> Unit)? = null,
    onResumeClick: (() -> Unit)? = null,
    onCancelClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = when {
                            status.isPausedRetrying -> Icons.Rounded.Autorenew
                            status.isPausedByUser -> Icons.Rounded.Pause
                            status.isRunning -> Icons.Rounded.Speed
                            else -> Icons.Rounded.Bolt
                        },
                        contentDescription = null,
                        tint = if (status.isPausedRetrying || status.isPausedByUser) ScientificWarning else MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.liveStatusTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                FilledTonalButton(
                    onClick = onManageKeysClick,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("manage_api_keys_shortcut")
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isFa) "${status.activeKeysCount} کلید فعال" else "${status.activeKeysCount} Active",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = if (isFa) "سالم: ${status.activeKeysCount}" else "Healthy: ${status.activeKeysCount}",
                    highlight = status.activeKeysCount > 0
                )
                if (status.isRunning || status.activeWorkersCount > 0) {
                    StatusPill(
                        text = if (isFa) "کارگر فعال: ${status.activeWorkersCount}" else "Workers: ${status.activeWorkersCount}",
                        highlight = status.activeWorkersCount > 0
                    )
                }
                if (status.coolingKeysCount > 0) {
                    StatusPill(
                        text = if (isFa) "خنک‌سازی: ${status.coolingKeysCount}" else "Cooldown: ${status.coolingKeysCount}",
                        warning = true
                    )
                }
                if (status.exhaustedKeysCount > 0) {
                    StatusPill(
                        text = if (isFa) "سهمیه پر: ${status.exhaustedKeysCount}" else "Quota Full: ${status.exhaustedKeysCount}",
                        warning = true
                    )
                }
                StatusPill(
                    text = if (isFa) "مدار: ${status.circuitState.titleFa}" else "Circuit: ${status.circuitState.titleEn}",
                    highlight = status.circuitState == CircuitState.CLOSED,
                    warning = status.circuitState != CircuitState.CLOSED
                )
                if (status.totalUnits > 0) {
                    StatusPill(
                        text = if (isFa) "بخش تکمیل‌شده: ${status.completedUnits}/${status.totalUnits} (${status.progressPercent}%)" else "Chunks: ${status.completedUnits}/${status.totalUnits} (${status.progressPercent}%)",
                        highlight = status.completedUnits == status.totalUnits
                    )
                }
                if (status.currentKeyLabel.isNotBlank()) {
                    StatusPill(
                        text = if (isFa) "کلید جاری: ${status.currentKeyLabel}" else "Key: ${status.currentKeyLabel}"
                    )
                }
                StatusPill(text = if (isFa) "مدل: ${BidiUtils.isolateLtr(status.currentModel)}" else "Model: ${status.currentModel}")
                status.estimatedRemainingSec?.takeIf { status.isRunning && it > 0 }?.let { eta ->
                    StatusPill(
                        text = if (isFa) "زمان باقی‌مانده: ~${formatEtaDuration(eta, true)}" else "ETA: ~${formatEtaDuration(eta, false)}"
                    )
                }
                if (!status.lastExceptionType.isNullOrBlank()) {
                    StatusPill(
                        text = status.lastExceptionType,
                        warning = true
                    )
                }
                if (status.retryCount > 0) {
                    StatusPill(
                        text = if (isFa) "تلاش مجدد: ${status.retryCount}" else "Retries: ${status.retryCount}",
                        warning = true
                    )
                }
            }

            if (status.stage.isNotBlank()) {
                Text(
                    text = status.stage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = if (status.isPausedRetrying || status.isPausedByUser) ScientificWarning else MaterialTheme.colorScheme.primary
                )
            }

            if ((status.isRunning || status.isPausedByUser) && status.totalUnits > 0) {
                LinearProgressIndicator(
                    progress = { (status.completedUnits.toFloat() / status.totalUnits.toFloat()).coerceIn(0.03f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if ((status.isRunning || status.isPausedByUser) &&
                (onPauseClick != null || onResumeClick != null || onCancelClick != null)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (status.isRunning && onPauseClick != null) {
                        FilledTonalButton(
                            onClick = onPauseClick,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("live_pause_analysis_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.pauseOperation)
                        }
                    }
                    if (status.isPausedByUser && onResumeClick != null) {
                        Button(
                            onClick = onResumeClick,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("live_resume_analysis_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.resumeOperation)
                        }
                    }
                    if (onCancelClick != null) {
                        OutlinedButton(
                            onClick = onCancelClick,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_cancel_analysis_button")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.cancelOperation, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (!status.lastError.isNullOrBlank()) {
                Surface(
                    color = if (status.isPausedRetrying) ScientificWarning.copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (status.isPausedRetrying) Icons.Rounded.Autorenew else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (status.isPausedRetrying) ScientificWarning else MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = status.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.isPausedRetrying) ScientificWarning else MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (status.logs.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    status.logs.take(6).forEach { logLine ->
                        Text(
                            text = logLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun formatEtaDuration(seconds: Int, isFa: Boolean): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) {
        if (isFa) "${mins}د ${secs}ث" else "${mins}m ${secs}s"
    } else {
        if (isFa) "${secs} ثانیه" else "${secs}s"
    }
}

@Composable
private fun StatusPill(
    text: String,
    highlight: Boolean = false,
    warning: Boolean = false
) {
    val bg = when {
        warning -> ScientificWarning.copy(alpha = 0.14f)
        highlight -> ScientificSuccess.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        warning -> ScientificWarning
        highlight -> ScientificSuccess
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(20.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
