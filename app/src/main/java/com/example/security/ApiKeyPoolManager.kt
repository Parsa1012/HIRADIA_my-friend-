package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.ai.sanitizeSensitiveMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "ApiKeyPoolManager"
private const val PREFS_NAME = "hiradia_secure_key_pool"
private const val PREFS_PAYLOAD_KEY = "encrypted_keys_payload"
private const val PREFS_CONFIG_KEY = "ai_execution_config_v1"
private const val KEYSTORE_ALIAS = "hiradia_api_key_aes"
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val AES_GCM_MODE = "AES/GCM/NoPadding"

object GeminiModelCatalog {
    const val DEFAULT_TEXT_MODEL = "gemini-3.5-flash-lite"
    const val IMAGE_PRIMARY_MODEL = "gemini-2.5-flash-image"
    const val IMAGE_FALLBACK_MODEL = "gemini-3.1-flash-image-preview"

    val supportedImageModels: List<String> = listOf(
        IMAGE_PRIMARY_MODEL,
        IMAGE_FALLBACK_MODEL
    )

    data class ModelOption(
        val id: String,
        val titleFa: String,
        val titleEn: String,
        val subtitleFa: String,
        val subtitleEn: String,
        val tierFa: String = "",
        val tierEn: String = ""
    )

    val supportedTextModels: List<ModelOption> = listOf(
        ModelOption(
            id = "gemini-3.5-flash-lite",
            titleFa = "gemini-3.5-flash-lite (پیش‌فرض)",
            titleEn = "gemini-3.5-flash-lite (Default)",
            subtitleFa = "سریع، پایدار و اقتصادی برای پردازش اسناد و جزوه‌های چندصفحه‌ای",
            subtitleEn = "Fast, economical workhorse for multi-page documents and outlines",
            tierFa = "سریع و اقتصادی",
            tierEn = "Fast Lite"
        ),
        ModelOption(
            id = "gemini-3-flash-preview",
            titleFa = "gemini-3-flash-preview",
            titleEn = "gemini-3-flash-preview",
            subtitleFa = "مدل سریع نسل ۳ با درک چندرسانه‌ای روان برای صفحات عکس‌دار",
            subtitleEn = "Gemini 3 Flash preview with agile multimodal page comprehension",
            tierFa = "نسل ۳ سریع",
            tierEn = "Gen 3 Flash"
        ),
        ModelOption(
            id = "gemini-3.8-flash",
            titleFa = "gemini-3.8-flash",
            titleEn = "gemini-3.8-flash",
            subtitleFa = "مدل استاندارد Flash با دقت بالا در استخراج جداول، فرمول‌ها و متن علمی",
            subtitleEn = "Production Flash balancing speed and precision for tables & formulas",
            tierFa = "دقیق و متعادل",
            tierEn = "Balanced"
        ),
        ModelOption(
            id = "gemini-3.1-pro-preview",
            titleFa = "gemini-3.1-pro-preview",
            titleEn = "gemini-3.1-pro-preview",
            subtitleFa = "استدلال علمی عمیق Pro برای متون تخصصی سنگین، واکنش‌ها و اثبات‌ها",
            subtitleEn = "High-precision Pro reasoning for dense technical & mathematical texts",
            tierFa = "تحلیل عمیق Pro",
            tierEn = "Pro Reasoning"
        ),
        ModelOption(
            id = "gemini-4-hydrogen",
            titleFa = "gemini-4-hydrogen",
            titleEn = "gemini-4-hydrogen",
            subtitleFa = "مدل پرسرعت نسل ۴ برای ساختاردهی تمیز و بازنویسی پیاپی بخش‌های PDF",
            subtitleEn = "Gemini 4 fast tier for clean structured academic note generation",
            tierFa = "نسل ۴ • چابک",
            tierEn = "Gen 4 • Fast"
        ),
        ModelOption(
            id = "gemini-4-neon",
            titleFa = "gemini-4-neon",
            titleEn = "gemini-4-neon",
            subtitleFa = "مدل متعادل نسل ۴ با کیفیت نگارشی نزدیک به پرچمدار و سرعت بسیار خوب",
            subtitleEn = "Gemini 4 high-throughput tier combining deep insight with speed",
            tierFa = "نسل ۴ • هوشمند",
            tierEn = "Gen 4 • Smart"
        ),
        ModelOption(
            id = "gemini-4-carbon",
            titleFa = "gemini-4-carbon",
            titleEn = "gemini-4-carbon",
            subtitleFa = "پرچمدار نسل ۴ برای پیچیده‌ترین منابع علمی، تحلیل تطبیقی و ممیزی کیفیت",
            subtitleEn = "Gemini 4 flagship model for complex scientific synthesis and QC audits",
            tierFa = "نسل ۴ • پرچمدار",
            tierEn = "Gen 4 • Flagship"
        )
    )

    private val legacyModelMap = mapOf(
        "gemini-2.5-flash-lite" to "gemini-3.5-flash-lite",
        "gemini-2.5-flash" to "gemini-3.8-flash",
        "gemini-2.5-pro" to "gemini-3.1-pro-preview"
    )

    fun isValidTextModel(modelId: String): Boolean =
        supportedTextModels.any { it.id == modelId }

    fun normalizeModel(modelId: String?): String {
        val clean = modelId?.trim().orEmpty()
        if (clean.isBlank()) return DEFAULT_TEXT_MODEL
        val mapped = legacyModelMap[clean] ?: clean
        return if (isValidTextModel(mapped)) mapped else DEFAULT_TEXT_MODEL
    }

    /**
     * Ordered list of valid active models starting with [primaryModel].
     */
    fun fallbackChainFor(primaryModel: String): List<String> {
        val primary = normalizeModel(primaryModel)
        val others = supportedTextModels.map { it.id }.filter { it != primary }
        return listOf(primary) + others
    }

    /**
     * Normalizes a per-key model priority list, preserving the user's preferred order
     * and appending any remaining valid text models as trailing fallbacks.
     */
    fun normalizeChain(chain: List<String>, defaultPrimary: String = DEFAULT_TEXT_MODEL): List<String> {
        val clean = chain.mapNotNull { id ->
            val trimmed = id.trim()
            val mapped = legacyModelMap[trimmed] ?: trimmed
            if (isValidTextModel(mapped)) mapped else null
        }.distinct()
        if (clean.isEmpty()) return fallbackChainFor(defaultPrimary)
        val remaining = supportedTextModels.map { it.id }.filter { it !in clean }
        return clean + remaining
    }
}

enum class KeySelectionMode(
    val titleFa: String,
    val titleEn: String,
    val descFa: String,
    val descEn: String
) {
    PRIORITY_QUEUE(
        titleFa = "اولویت‌بندی ترتیبی",
        titleEn = "Priority Queue",
        descFa = "شروع از کلید اولویت ۱؛ در زمان محدودیت یا Timeout به کلید بعدی می‌رود.",
        descEn = "Starts with Priority #1 key and fails over to the next key on rate-limit or timeout."
    ),
    ROUND_ROBIN(
        titleFa = "چرخش چرخشی (توزیع بار)",
        titleEn = "Round-Robin",
        descFa = "درخواست‌ها را به‌صورت مساوی بین کلیدهای فعال می‌چرخاند.",
        descEn = "Distributes requests evenly across all healthy enabled API keys."
    ),
    CONTROLLED_CONCURRENT(
        titleFa = "پردازش هم‌زمان کنترل‌شده",
        titleEn = "Controlled Concurrent",
        descFa = "اجرای موازی بچ‌ها بین کلیدهای فعال با سقف ایمن برای حداکثر سرعت.",
        descEn = "Runs parallel batches across active keys within safe concurrency limits."
    )
}

enum class EnginePreset(
    val titleFa: String,
    val titleEn: String,
    val descFa: String,
    val descEn: String
) {
    STABLE_ECONOMIC(
        titleFa = "پایدار و اقتصادی",
        titleEn = "Stable & Economic",
        descFa = "اولویت ترتیبی + سرعت کنترل‌شده (۱ کارگر، مهلت ۶۰ ثانیه) برای جلوگیری از Rate Limit",
        descEn = "Priority queue + paced single worker (60s timeout) to avoid rate limits."
    ),
    HIGH_SPEED(
        titleFa = "سرعت بالا",
        titleEn = "High Speed",
        descFa = "هم‌زمانی کنترل‌شده بین کلیدهای فعال (تا ۴ کارگر، مهلت ۴۵ ثانیه) برای فایل‌های بزرگ",
        descEn = "Controlled concurrency across active keys (up to 4 workers, 45s timeout) for large decks."
    ),
    RESILIENT_ANTI_DROP(
        titleFa = "ضدقطعی و مقاوم",
        titleEn = "Resilient Anti-Drop",
        descFa = "چرخش هوشمند روی کلید و زنجیره مدل مستقل هر کلید هنگام Timeout یا خطا با مهلت ۵۵ ثانیه",
        descEn = "Smart key & per-key model fallback rotation on timeout/errors (55s timeout)."
    )
}

data class AiExecutionConfig(
    val primaryModel: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
    val keySelectionMode: KeySelectionMode = KeySelectionMode.PRIORITY_QUEUE,
    val activePreset: EnginePreset? = EnginePreset.RESILIENT_ANTI_DROP,
    val maxConcurrency: Int = 2,
    val batchSize: Int = 2,
    val interBatchDelayMs: Long = 400L,
    val requestSpacingMs: Long = 750L,
    val retryBaseDelayMs: Long = 1_500L,
    val perKeyRpmLimit: Int = 12,
    val requestTimeoutMs: Int = 50_000,
    val switchModelOnTransientError: Boolean = true
) {
    companion object {
        fun fromPreset(preset: EnginePreset, model: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL): AiExecutionConfig {
            val safeModel = GeminiModelCatalog.normalizeModel(model)
            return when (preset) {
                EnginePreset.STABLE_ECONOMIC -> AiExecutionConfig(
                    primaryModel = safeModel,
                    keySelectionMode = KeySelectionMode.PRIORITY_QUEUE,
                    activePreset = preset,
                    maxConcurrency = 1,
                    batchSize = 2,
                    interBatchDelayMs = 900L,
                    requestSpacingMs = 1_200L,
                    retryBaseDelayMs = 2_000L,
                    perKeyRpmLimit = 10,
                    requestTimeoutMs = 60_000,
                    switchModelOnTransientError = false
                )
                EnginePreset.HIGH_SPEED -> AiExecutionConfig(
                    primaryModel = safeModel,
                    keySelectionMode = KeySelectionMode.CONTROLLED_CONCURRENT,
                    activePreset = preset,
                    maxConcurrency = 4,
                    batchSize = 3,
                    interBatchDelayMs = 250L,
                    requestSpacingMs = 500L,
                    retryBaseDelayMs = 1_200L,
                    perKeyRpmLimit = 14,
                    requestTimeoutMs = 45_000,
                    switchModelOnTransientError = true
                )
                EnginePreset.RESILIENT_ANTI_DROP -> AiExecutionConfig(
                    primaryModel = safeModel,
                    keySelectionMode = KeySelectionMode.ROUND_ROBIN,
                    activePreset = preset,
                    maxConcurrency = 2,
                    batchSize = 2,
                    interBatchDelayMs = 450L,
                    requestSpacingMs = 750L,
                    retryBaseDelayMs = 1_500L,
                    perKeyRpmLimit = 12,
                    requestTimeoutMs = 55_000,
                    switchModelOnTransientError = true
                )
            }
        }
    }
}

enum class ApiKeyStatus {
    READY,
    ACTIVE,
    COOLDOWN,
    QUOTA_EXHAUSTED,
    INVALID,
    TESTING
}

data class ApiKeyEntry(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val apiKey: String,
    val priority: Int = 1,
    val isEnabled: Boolean = true,
    val status: ApiKeyStatus = ApiKeyStatus.READY,
    val cooldownUntilMs: Long = 0L,
    val quotaResetAtMs: Long = 0L,
    val windowStartMs: Long = 0L,
    val windowRequestCount: Int = 0,
    val minuteQuotaLimit: Int = 12,
    val consecutiveErrors: Int = 0,
    val errorCount: Int = 0,
    val lastError: String? = null,
    val requestCount: Int = 0,
    val successCount: Int = 0,
    val inFlightCount: Int = 0,
    val modelPriorityChain: List<String> = emptyList(),
    val activeModel: String? = null,
    val modelCooldowns: Map<String, Long> = emptyMap(),
    val modelErrors: Map<String, Int> = emptyMap(),
    val lastUsedAtMs: Long = 0L,
    val lastLatencyMs: Long? = null,
    val avgLatencyMs: Long? = null,
    val latencySampleCount: Int = 0
) {
    fun withLatencySample(latencyMs: Long?): ApiKeyEntry {
        val sample = latencyMs?.takeIf { it > 0L } ?: return this
        val prevCount = latencySampleCount.coerceAtLeast(0)
        val prevAvg = avgLatencyMs ?: sample
        val nextCount = prevCount + 1
        val nextAvg = ((prevAvg * prevCount) + sample) / nextCount
        return copy(
            lastLatencyMs = sample,
            avgLatencyMs = nextAvg,
            latencySampleCount = nextCount
        )
    }
    fun maskedKey(): String = maskApiKey(apiKey)

    fun effectiveModelChain(defaultPrimary: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL): List<String> =
        if (modelPriorityChain.isEmpty()) {
            GeminiModelCatalog.fallbackChainFor(defaultPrimary)
        } else {
            GeminiModelCatalog.normalizeChain(modelPriorityChain, defaultPrimary)
        }

    fun currentModelLabel(defaultPrimary: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL): String =
        activeModel?.takeIf { GeminiModelCatalog.isValidTextModel(it) }
            ?: effectiveModelChain(defaultPrimary).first()

    fun isModelAvailableAt(modelName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isAvailableAt(nowMs)) return false
        return (modelCooldowns[modelName] ?: 0L) <= nowMs
    }

    fun nextAvailableModel(
        defaultPrimary: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
        nowMs: Long = System.currentTimeMillis(),
        excludedModels: Set<String> = emptySet()
    ): String? {
        if (!isAvailableAt(nowMs)) return null
        return effectiveModelChain(defaultPrimary).firstOrNull { model ->
            model !in excludedModels && (modelCooldowns[model] ?: 0L) <= nowMs
        }
    }

    fun remainingModelCooldownSec(modelName: String, nowMs: Long = System.currentTimeMillis()): Long {
        val diff = (modelCooldowns[modelName] ?: 0L) - nowMs
        return if (diff > 0L) ((diff + 999L) / 1000L) else 0L
    }

    fun effectiveWindowRequests(nowMs: Long = System.currentTimeMillis()): Int =
        if (windowStartMs <= 0L || nowMs - windowStartMs >= 60_000L) 0 else windowRequestCount

    fun quotaUsagePercent(nowMs: Long = System.currentTimeMillis()): Int {
        val limit = minuteQuotaLimit.coerceAtLeast(1)
        val used = if (status == ApiKeyStatus.QUOTA_EXHAUSTED && quotaResetAtMs > nowMs) limit else effectiveWindowRequests(nowMs)
        return ((used * 100) / limit).coerceIn(0, 100)
    }

    fun isQuotaSaturated(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (quotaResetAtMs > nowMs) return true
        val activeUsed = effectiveWindowRequests(nowMs)
        return activeUsed >= minuteQuotaLimit.coerceAtLeast(1)
    }

    fun isAvailableAt(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isEnabled) return false
        if (status == ApiKeyStatus.INVALID) return false
        if (cooldownUntilMs > nowMs) return false
        if (isQuotaSaturated(nowMs)) return false
        return true
    }

    fun remainingCooldownSec(nowMs: Long = System.currentTimeMillis()): Long {
        val maxWaitMs = maxOf(cooldownUntilMs - nowMs, quotaResetAtMs - nowMs)
        return if (maxWaitMs > 0L) ((maxWaitMs + 999L) / 1000L) else 0L
    }
}

data class AddKeysReport(
    val addedCount: Int = 0,
    val duplicateCount: Int = 0,
    val invalidCount: Int = 0
)

data class ApiKeyPoolSummary(
    val totalCount: Int = 0,
    val enabledCount: Int = 0,
    val readyCount: Int = 0,
    val inUseCount: Int = 0,
    val cooldownCount: Int = 0,
    val quotaExhaustedCount: Int = 0,
    val invalidCount: Int = 0
)

fun maskApiKey(raw: String): String {
    val clean = raw.trim()
    if (clean.length <= 8) return "••••"
    return "${clean.take(4)}••••${clean.takeLast(4)}"
}

interface KeyVaultStorage {
    fun loadRaw(): String?
    fun saveRaw(payload: String)
    fun loadConfigRaw(): String? = null
    fun saveConfigRaw(payload: String) {}
}

class AndroidKeystoreVaultStorage(context: Context) : KeyVaultStorage {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadRaw(): String? {
        val encoded = prefs.getString(PREFS_PAYLOAD_KEY, null) ?: return null
        return runCatching {
            if (encoded.startsWith("ENC1:")) {
                decryptWithKeystore(encoded.removePrefix("ENC1:"))
            } else {
                encoded
            }
        }.getOrElse { err ->
            Log.w(TAG, "Failed to decrypt key vault: ${err.message}")
            null
        }
    }

    override fun saveRaw(payload: String) {
        val stored = runCatching {
            "ENC1:" + encryptWithKeystore(payload)
        }.getOrElse { err ->
            Log.w(TAG, "Keystore unavailable, falling back to private prefs: ${err.message}")
            payload
        }
        prefs.edit().putString(PREFS_PAYLOAD_KEY, stored).apply()
    }

    override fun loadConfigRaw(): String? = prefs.getString(PREFS_CONFIG_KEY, null)

    override fun saveConfigRaw(payload: String) {
        prefs.edit().putString(PREFS_CONFIG_KEY, payload).apply()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptWithKeystore(plainText: String): String {
        val cipher = Cipher.getInstance(AES_GCM_MODE)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptWithKeystore(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_MODE)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }
}

class ApiKeyPoolManager(
    private val storage: KeyVaultStorage,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(AndroidKeystoreVaultStorage(context))

    private val mutex = Mutex()
    private var roundRobinCursor = 0

    private val _keys = MutableStateFlow<List<ApiKeyEntry>>(loadFromVault())
    val keys: StateFlow<List<ApiKeyEntry>> = _keys.asStateFlow()

    private val _executionConfig = MutableStateFlow<AiExecutionConfig>(loadConfigFromVault())
    val executionConfig: StateFlow<AiExecutionConfig> = _executionConfig.asStateFlow()

    fun currentSummary(nowMs: Long = clockMs()): ApiKeyPoolSummary {
        val list = _keys.value
        val enabled = list.filter { it.isEnabled }
        return ApiKeyPoolSummary(
            totalCount = list.size,
            enabledCount = enabled.size,
            readyCount = enabled.count { it.isAvailableAt(nowMs) },
            inUseCount = enabled.count { it.inFlightCount > 0 || it.status == ApiKeyStatus.ACTIVE },
            cooldownCount = enabled.count {
                it.status != ApiKeyStatus.INVALID && it.cooldownUntilMs > nowMs
            },
            quotaExhaustedCount = enabled.count {
                it.status != ApiKeyStatus.INVALID && it.isQuotaSaturated(nowMs)
            },
            invalidCount = enabled.count { it.status == ApiKeyStatus.INVALID }
        )
    }

    fun activeConcurrencyLimit(): Int {
        val cfg = _executionConfig.value
        val ready = currentSummary().readyCount.coerceAtLeast(1)
        return when (cfg.keySelectionMode) {
            KeySelectionMode.PRIORITY_QUEUE -> cfg.maxConcurrency.coerceIn(1, 2).coerceAtMost(ready)
            KeySelectionMode.ROUND_ROBIN -> cfg.maxConcurrency.coerceIn(1, 3).coerceAtMost(ready)
            KeySelectionMode.CONTROLLED_CONCURRENT -> cfg.maxConcurrency.coerceIn(1, 4).coerceAtMost(ready)
        }
    }

    fun hasAnyEnabledKey(): Boolean = _keys.value.any { it.isEnabled }

    suspend fun updateExecutionConfig(transform: (AiExecutionConfig) -> AiExecutionConfig) = mutex.withLock {
        val next = transform(_executionConfig.value).let { cfg ->
            cfg.copy(
                primaryModel = GeminiModelCatalog.normalizeModel(cfg.primaryModel),
                maxConcurrency = cfg.maxConcurrency.coerceIn(1, 4),
                batchSize = cfg.batchSize.coerceIn(1, 6),
                requestSpacingMs = cfg.requestSpacingMs.coerceIn(0L, 5_000L),
                retryBaseDelayMs = cfg.retryBaseDelayMs.coerceIn(500L, 10_000L),
                perKeyRpmLimit = cfg.perKeyRpmLimit.coerceIn(3, 60),
                requestTimeoutMs = cfg.requestTimeoutMs.coerceIn(15_000, 120_000)
            )
        }
        _executionConfig.value = next
        syncQuotaLimits(next.perKeyRpmLimit)
        persistConfigToVault(next)
    }

    suspend fun applyPreset(preset: EnginePreset) = mutex.withLock {
        val currentModel = _executionConfig.value.primaryModel
        val next = AiExecutionConfig.fromPreset(preset, currentModel)
        _executionConfig.value = next
        syncQuotaLimits(next.perKeyRpmLimit)
        persistConfigToVault(next)
    }

    private fun syncQuotaLimits(rpmLimit: Int) {
        _keys.value = _keys.value.map { entry ->
            entry.copy(minuteQuotaLimit = rpmLimit.coerceIn(3, 60))
        }
    }

    suspend fun setPrimaryModel(modelId: String) = mutex.withLock {
        val normalized = GeminiModelCatalog.normalizeModel(modelId)
        val next = _executionConfig.value.copy(
            primaryModel = normalized
        )
        _executionConfig.value = next
        persistConfigToVault(next)
    }

    suspend fun setKeySelectionMode(mode: KeySelectionMode) = mutex.withLock {
        val nextConcurrency = when (mode) {
            KeySelectionMode.PRIORITY_QUEUE -> 1
            KeySelectionMode.ROUND_ROBIN -> 2
            KeySelectionMode.CONTROLLED_CONCURRENT -> 4
        }
        val next = _executionConfig.value.copy(
            keySelectionMode = mode,
            activePreset = null,
            maxConcurrency = nextConcurrency
        )
        _executionConfig.value = next
        persistConfigToVault(next)
    }

    suspend fun addKeys(
        rawInput: String,
        customLabel: String = "",
        modelPriorityChain: List<String> = emptyList()
    ): Int = addKeysDetailed(rawInput, customLabel, modelPriorityChain).addedCount

    suspend fun addKeysDetailed(
        rawInput: String,
        customLabel: String = "",
        modelPriorityChain: List<String> = emptyList()
    ): AddKeysReport = mutex.withLock {
        val rawTokens = rawInput.split('\n', ',', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawTokens.isEmpty()) return@withLock AddKeysReport()

        val current = _keys.value.toMutableList()
        val seenInBatch = mutableSetOf<String>()
        var nextPriority = (current.maxOfOrNull { it.priority } ?: 0) + 1
        var added = 0
        var duplicates = 0
        var invalid = 0

        val defaultRpm = _executionConfig.value.perKeyRpmLimit
        val normalizedCustomChain = if (modelPriorityChain.isNotEmpty()) {
            GeminiModelCatalog.normalizeChain(modelPriorityChain, _executionConfig.value.primaryModel)
        } else {
            emptyList()
        }
        val validTokens = rawTokens.filter { it.length >= 16 }
        invalid = rawTokens.size - validTokens.size

        validTokens.forEach { keyStr ->
            val isDuplicate = !seenInBatch.add(keyStr) || current.any { it.apiKey == keyStr }
            if (isDuplicate) {
                duplicates++
            } else {
                val indexNum = current.size + 1
                val label = when {
                    customLabel.isNotBlank() && validTokens.size == 1 -> customLabel.trim()
                    customLabel.isNotBlank() -> "${customLabel.trim()} #$indexNum"
                    else -> "API Key #$indexNum"
                }
                current += ApiKeyEntry(
                    label = label,
                    apiKey = keyStr,
                    priority = nextPriority++,
                    isEnabled = true,
                    status = ApiKeyStatus.READY,
                    minuteQuotaLimit = defaultRpm,
                    modelPriorityChain = normalizedCustomChain,
                    activeModel = normalizedCustomChain.firstOrNull()
                )
                added++
            }
        }
        if (added > 0) {
            val sorted = current.sortedBy { it.priority }
            _keys.value = sorted
            persistToVault(sorted)
        }
        AddKeysReport(addedCount = added, duplicateCount = duplicates, invalidCount = invalid)
    }

    suspend fun updateKey(
        id: String,
        newLabel: String,
        newKey: String,
        newPriority: Int? = null,
        modelPriorityChain: List<String>? = null
    ): Boolean = mutex.withLock {
        val cleanKey = newKey.trim()
        if (cleanKey.length < 16) return@withLock false
        if (_keys.value.any { it.id != id && it.apiKey == cleanKey }) return@withLock false
        val defaultPrimary = _executionConfig.value.primaryModel
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                val keyChanged = entry.apiKey != cleanKey
                val updatedChain = modelPriorityChain?.let {
                    if (it.isEmpty()) emptyList() else GeminiModelCatalog.normalizeChain(it, defaultPrimary)
                } ?: entry.modelPriorityChain
                entry.copy(
                    label = newLabel.trim().ifBlank { entry.label },
                    apiKey = cleanKey,
                    priority = (newPriority ?: entry.priority).coerceIn(1, 99),
                    status = if (keyChanged) ApiKeyStatus.READY else entry.status,
                    cooldownUntilMs = if (keyChanged) 0L else entry.cooldownUntilMs,
                    quotaResetAtMs = if (keyChanged) 0L else entry.quotaResetAtMs,
                    consecutiveErrors = if (keyChanged) 0 else entry.consecutiveErrors,
                    lastError = if (keyChanged) null else entry.lastError,
                    modelPriorityChain = updatedChain,
                    activeModel = updatedChain.firstOrNull() ?: entry.activeModel,
                    modelCooldowns = if (keyChanged) emptyMap() else entry.modelCooldowns,
                    modelErrors = if (keyChanged) emptyMap() else entry.modelErrors
                )
            } else entry
        }.sortedBy { it.priority }
        _keys.value = next
        persistToVault(next)
        true
    }

    suspend fun updateKeyModelChain(id: String, chain: List<String>) = mutex.withLock {
        val defaultPrimary = _executionConfig.value.primaryModel
        val normalized = if (chain.isEmpty()) emptyList() else GeminiModelCatalog.normalizeChain(chain, defaultPrimary)
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    modelPriorityChain = normalized,
                    activeModel = normalized.firstOrNull()
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun moveKeyModelPriority(id: String, modelId: String, delta: Int) = mutex.withLock {
        val defaultPrimary = _executionConfig.value.primaryModel
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                val currentChain = entry.effectiveModelChain(defaultPrimary).toMutableList()
                val idx = currentChain.indexOf(modelId)
                if (idx != -1) {
                    val targetIdx = (idx + delta).coerceIn(0, currentChain.lastIndex)
                    if (idx != targetIdx) {
                        val moved = currentChain.removeAt(idx)
                        currentChain.add(targetIdx, moved)
                    }
                    entry.copy(
                        modelPriorityChain = currentChain,
                        activeModel = currentChain.firstOrNull()
                    )
                } else entry
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun setKeyPriority(id: String, newPriority: Int) = mutex.withLock {
        val clamped = newPriority.coerceIn(1, 99)
        val next = _keys.value.map { entry ->
            if (entry.id == id) entry.copy(priority = clamped) else entry
        }.sortedBy { it.priority }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun moveKeyPriority(id: String, delta: Int) = mutex.withLock {
        val sorted = _keys.value.sortedBy { it.priority }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == id }
        if (idx == -1) return@withLock
        val targetIdx = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (idx == targetIdx) return@withLock
        val item = sorted.removeAt(idx)
        sorted.add(targetIdx, item)
        val reindexed = sorted.mapIndexed { pos, entry -> entry.copy(priority = pos + 1) }
        _keys.value = reindexed
        persistToVault(reindexed)
    }

    suspend fun toggleKey(id: String, enabled: Boolean) = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    isEnabled = enabled,
                    status = if (enabled && entry.status == ApiKeyStatus.INVALID) ApiKeyStatus.READY else entry.status,
                    cooldownUntilMs = if (enabled) 0L else entry.cooldownUntilMs,
                    modelCooldowns = if (enabled) emptyMap() else entry.modelCooldowns,
                    modelErrors = if (enabled) emptyMap() else entry.modelErrors,
                    lastError = if (enabled) null else entry.lastError
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun removeKey(id: String) = mutex.withLock {
        val next = _keys.value.filterNot { it.id == id }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun clearAllCooldowns() = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.isEnabled) {
                entry.copy(
                    status = ApiKeyStatus.READY,
                    cooldownUntilMs = 0L,
                    quotaResetAtMs = 0L,
                    windowStartMs = 0L,
                    windowRequestCount = 0,
                    consecutiveErrors = 0,
                    modelCooldowns = emptyMap(),
                    modelErrors = emptyMap(),
                    activeModel = entry.modelPriorityChain.firstOrNull(),
                    lastError = null
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun resetKeyCooldown(id: String) = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.id == id && entry.isEnabled) {
                entry.copy(
                    status = ApiKeyStatus.READY,
                    cooldownUntilMs = 0L,
                    quotaResetAtMs = 0L,
                    windowStartMs = 0L,
                    windowRequestCount = 0,
                    consecutiveErrors = 0,
                    modelCooldowns = emptyMap(),
                    modelErrors = emptyMap(),
                    activeModel = entry.modelPriorityChain.firstOrNull(),
                    lastError = null
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun setKeyTesting(id: String) = mutex.withLock {
        _keys.value = _keys.value.map {
            if (it.id == id) it.copy(status = ApiKeyStatus.TESTING, lastError = null) else it
        }
    }

    suspend fun recordTestResult(
        id: String,
        valid: Boolean,
        message: String? = null,
        latencyMs: Long? = null
    ) = mutex.withLock {
        val cleanError = sanitizeSensitiveMessage(message, 140).ifBlank { "خطا در تست اعتبار کلید" }
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                val baseUpdated = entry.copy(
                    status = if (valid) ApiKeyStatus.READY else ApiKeyStatus.INVALID,
                    cooldownUntilMs = 0L,
                    quotaResetAtMs = 0L,
                    consecutiveErrors = if (valid) 0 else entry.consecutiveErrors + 1,
                    modelCooldowns = if (valid) emptyMap() else entry.modelCooldowns,
                    modelErrors = if (valid) emptyMap() else entry.modelErrors,
                    lastError = if (valid) null else cleanError
                )
                if (valid) baseUpdated.withLatencySample(latencyMs) else baseUpdated
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    private fun refreshEntryStates(now: Long, defaultRpm: Int): List<ApiKeyEntry> {
        return _keys.value.map { entry ->
            val windowExpired = entry.windowStartMs <= 0L || (now - entry.windowStartMs) >= 60_000L
            val nextWindowStart = if (windowExpired) 0L else entry.windowStartMs
            val nextWindowCount = if (windowExpired) 0 else entry.windowRequestCount
            val nextQuotaReset = if (entry.quotaResetAtMs > 0L && entry.quotaResetAtMs <= now) 0L else entry.quotaResetAtMs
            val nextCooldown = if (entry.cooldownUntilMs > 0L && entry.cooldownUntilMs <= now) 0L else entry.cooldownUntilMs
            val activeModelCooldowns = entry.modelCooldowns.filterValues { it > now }
            val limit = entry.minuteQuotaLimit.coerceAtLeast(1).let { if (it <= 0) defaultRpm else it }

            val nextStatus = when {
                !entry.isEnabled -> entry.status
                entry.status == ApiKeyStatus.INVALID -> ApiKeyStatus.INVALID
                nextCooldown > now -> ApiKeyStatus.COOLDOWN
                nextQuotaReset > now || nextWindowCount >= limit -> ApiKeyStatus.QUOTA_EXHAUSTED
                entry.inFlightCount > 0 -> ApiKeyStatus.ACTIVE
                entry.status == ApiKeyStatus.COOLDOWN || entry.status == ApiKeyStatus.QUOTA_EXHAUSTED || entry.status == ApiKeyStatus.ACTIVE -> ApiKeyStatus.READY
                else -> entry.status
            }

            entry.copy(
                status = nextStatus,
                cooldownUntilMs = nextCooldown,
                modelCooldowns = activeModelCooldowns,
                quotaResetAtMs = if (nextStatus == ApiKeyStatus.QUOTA_EXHAUSTED && nextQuotaReset <= now && nextWindowStart > 0L) {
                    nextWindowStart + 60_000L
                } else nextQuotaReset,
                windowStartMs = nextWindowStart,
                windowRequestCount = nextWindowCount,
                lastError = if (nextStatus == ApiKeyStatus.READY && entry.status != ApiKeyStatus.READY) null else entry.lastError
            )
        }
    }

    /**
     * Picks the next healthy, non-quota-exhausted key according to [mode].
     * Automatically resets expired cooldowns and 60s quota windows, rotates away from errored keys,
     * and spreads parallel workers across distinct idle keys when [preferIdleKeys] is true.
     */
    suspend fun acquireKey(
        excludedIds: Set<String> = emptySet(),
        mode: KeySelectionMode = _executionConfig.value.keySelectionMode,
        preferIdleKeys: Boolean = (mode != KeySelectionMode.PRIORITY_QUEUE)
    ): ApiKeyEntry? = mutex.withLock {
        val now = clockMs()
        val cfg = _executionConfig.value
        val refreshed = refreshEntryStates(now, cfg.perKeyRpmLimit)

        val candidates = refreshed
            .filter { it.isAvailableAt(now) && it.id !in excludedIds }
            .sortedWith(
                compareBy<ApiKeyEntry> { if (preferIdleKeys) it.inFlightCount else 0 }
                    .thenBy { if (mode == KeySelectionMode.PRIORITY_QUEUE) it.priority else it.windowRequestCount }
                    .thenBy { it.consecutiveErrors }
                    .thenBy { if (mode == KeySelectionMode.PRIORITY_QUEUE) it.windowRequestCount else it.lastUsedAtMs }
                    .thenBy { it.priority }
            )

        if (candidates.isEmpty()) {
            _keys.value = refreshed
            return@withLock null
        }

        val idleFiltered = if (preferIdleKeys) {
            candidates.filter { it.inFlightCount == 0 }.ifEmpty { candidates }
        } else candidates

        val healthyPool = idleFiltered.filter { it.consecutiveErrors == 0 }.ifEmpty { idleFiltered }
        val selected = when (mode) {
            KeySelectionMode.PRIORITY_QUEUE -> healthyPool.first()
            KeySelectionMode.ROUND_ROBIN, KeySelectionMode.CONTROLLED_CONCURRENT -> {
                val pick = healthyPool[roundRobinCursor % healthyPool.size]
                roundRobinCursor = (roundRobinCursor + 1) % Int.MAX_VALUE
                pick
            }
        }

        val chosenModel = selected.nextAvailableModel(cfg.primaryModel, now)
            ?: selected.effectiveModelChain(cfg.primaryModel).first()

        val updatedList = refreshed.map { entry ->
            if (entry.id == selected.id) {
                val activeStart = if (entry.windowStartMs <= 0L || now - entry.windowStartMs >= 60_000L) now else entry.windowStartMs
                val nextCount = entry.windowRequestCount + 1
                val saturatedNow = nextCount >= entry.minuteQuotaLimit.coerceAtLeast(1)
                entry.copy(
                    status = if (saturatedNow) ApiKeyStatus.QUOTA_EXHAUSTED else ApiKeyStatus.ACTIVE,
                    windowStartMs = activeStart,
                    windowRequestCount = nextCount,
                    quotaResetAtMs = if (saturatedNow) activeStart + 60_000L else entry.quotaResetAtMs,
                    requestCount = entry.requestCount + 1,
                    inFlightCount = entry.inFlightCount + 1,
                    lastUsedAtMs = now,
                    activeModel = chosenModel
                )
            } else entry
        }
        _keys.value = updatedList
        updatedList.first { it.id == selected.id }
    }

    /**
     * Acquires the best available (key, model) pair where the model comes from THAT key's
     * independent [ApiKeyEntry.effectiveModelChain] excluding any cooled-down or caller-excluded models.
     */
    suspend fun acquireKeyAndModel(
        excludedIds: Set<String> = emptySet(),
        excludedModelsByKey: Map<String, Set<String>> = emptyMap(),
        mode: KeySelectionMode = _executionConfig.value.keySelectionMode,
        preferIdleKeys: Boolean = (mode != KeySelectionMode.PRIORITY_QUEUE),
        defaultPrimary: String = _executionConfig.value.primaryModel
    ): Pair<ApiKeyEntry, String>? = mutex.withLock {
        val now = clockMs()
        val cfg = _executionConfig.value
        val refreshed = refreshEntryStates(now, cfg.perKeyRpmLimit)

        val eligiblePairs = refreshed
            .filter { it.isAvailableAt(now) && it.id !in excludedIds }
            .mapNotNull { entry ->
                val model = entry.nextAvailableModel(
                    defaultPrimary = defaultPrimary,
                    nowMs = now,
                    excludedModels = excludedModelsByKey[entry.id].orEmpty()
                )
                if (model != null) entry to model else null
            }
            .sortedWith(
                compareBy<Pair<ApiKeyEntry, String>> { if (preferIdleKeys) it.first.inFlightCount else 0 }
                    .thenBy { if (mode == KeySelectionMode.PRIORITY_QUEUE) it.first.priority else it.first.windowRequestCount }
                    .thenBy { it.first.modelErrors[it.second] ?: 0 }
                    .thenBy { it.first.consecutiveErrors }
                    .thenBy { it.first.lastUsedAtMs }
                    .thenBy { it.first.priority }
            )

        if (eligiblePairs.isEmpty()) {
            _keys.value = refreshed
            return@withLock null
        }

        val idlePairs = if (preferIdleKeys) {
            eligiblePairs.filter { it.first.inFlightCount == 0 }.ifEmpty { eligiblePairs }
        } else eligiblePairs

        val cleanPairs = idlePairs.filter {
            (it.first.modelErrors[it.second] ?: 0) == 0 && it.first.consecutiveErrors == 0
        }.ifEmpty { idlePairs }

        val (selected, selectedModel) = when (mode) {
            KeySelectionMode.PRIORITY_QUEUE -> cleanPairs.first()
            KeySelectionMode.ROUND_ROBIN, KeySelectionMode.CONTROLLED_CONCURRENT -> {
                val pick = cleanPairs[roundRobinCursor % cleanPairs.size]
                roundRobinCursor = (roundRobinCursor + 1) % Int.MAX_VALUE
                pick
            }
        }

        val updatedList = refreshed.map { entry ->
            if (entry.id == selected.id) {
                val activeStart = if (entry.windowStartMs <= 0L || now - entry.windowStartMs >= 60_000L) now else entry.windowStartMs
                val nextCount = entry.windowRequestCount + 1
                val saturatedNow = nextCount >= entry.minuteQuotaLimit.coerceAtLeast(1)
                entry.copy(
                    status = if (saturatedNow) ApiKeyStatus.QUOTA_EXHAUSTED else ApiKeyStatus.ACTIVE,
                    windowStartMs = activeStart,
                    windowRequestCount = nextCount,
                    quotaResetAtMs = if (saturatedNow) activeStart + 60_000L else entry.quotaResetAtMs,
                    requestCount = entry.requestCount + 1,
                    inFlightCount = entry.inFlightCount + 1,
                    lastUsedAtMs = now,
                    activeModel = selectedModel
                )
            } else entry
        }
        _keys.value = updatedList
        val lockedEntry = updatedList.first { it.id == selected.id }
        lockedEntry to selectedModel
    }

    suspend fun releaseKey(id: String) = mutex.withLock {
        val now = clockMs()
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val nextFlight = (entry.inFlightCount - 1).coerceAtLeast(0)
                val restoredStatus = when {
                    !entry.isEnabled -> entry.status
                    entry.status == ApiKeyStatus.INVALID -> ApiKeyStatus.INVALID
                    entry.cooldownUntilMs > now -> ApiKeyStatus.COOLDOWN
                    entry.isQuotaSaturated(now) -> ApiKeyStatus.QUOTA_EXHAUSTED
                    nextFlight > 0 -> ApiKeyStatus.ACTIVE
                    else -> ApiKeyStatus.READY
                }
                entry.copy(inFlightCount = nextFlight, status = restoredStatus)
            } else entry
        }
    }

    suspend fun releaseAllInFlight() = mutex.withLock {
        val now = clockMs()
        _keys.value = _keys.value.map { entry ->
            if (entry.inFlightCount > 0 || entry.status == ApiKeyStatus.ACTIVE) {
                val restoredStatus = when {
                    entry.status == ApiKeyStatus.INVALID -> ApiKeyStatus.INVALID
                    entry.cooldownUntilMs > now -> ApiKeyStatus.COOLDOWN
                    entry.isQuotaSaturated(now) -> ApiKeyStatus.QUOTA_EXHAUSTED
                    else -> ApiKeyStatus.READY
                }
                entry.copy(inFlightCount = 0, status = restoredStatus)
            } else entry
        }
    }

    suspend fun markSuccess(id: String, latencyMs: Long? = null) = mutex.withLock {
        val now = clockMs()
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val nextFlight = (entry.inFlightCount - 1).coerceAtLeast(0)
                val restoredStatus = when {
                    entry.cooldownUntilMs > now -> ApiKeyStatus.COOLDOWN
                    entry.isQuotaSaturated(now) -> ApiKeyStatus.QUOTA_EXHAUSTED
                    nextFlight > 0 -> ApiKeyStatus.ACTIVE
                    else -> ApiKeyStatus.READY
                }
                entry.copy(
                    status = restoredStatus,
                    inFlightCount = nextFlight,
                    consecutiveErrors = 0,
                    lastError = null,
                    successCount = entry.successCount + 1
                ).withLatencySample(latencyMs)
            } else entry
        }
    }

    suspend fun markSuccessForModel(
        id: String,
        modelName: String,
        latencyMs: Long? = null
    ) = mutex.withLock {
        val now = clockMs()
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val nextFlight = (entry.inFlightCount - 1).coerceAtLeast(0)
                val nextModelCooldowns = entry.modelCooldowns - modelName
                val nextModelErrors = entry.modelErrors - modelName
                val restoredStatus = when {
                    entry.cooldownUntilMs > now -> ApiKeyStatus.COOLDOWN
                    entry.isQuotaSaturated(now) -> ApiKeyStatus.QUOTA_EXHAUSTED
                    nextFlight > 0 -> ApiKeyStatus.ACTIVE
                    else -> ApiKeyStatus.READY
                }
                entry.copy(
                    status = restoredStatus,
                    inFlightCount = nextFlight,
                    consecutiveErrors = 0,
                    lastError = null,
                    activeModel = modelName,
                    modelCooldowns = nextModelCooldowns,
                    modelErrors = nextModelErrors,
                    successCount = entry.successCount + 1
                ).withLatencySample(latencyMs)
            } else entry
        }
    }

    /**
     * Records a failure for [modelName] on key [id] WITHOUT harming other keys in the pool
     * or blocking healthy fallback models on the SAME key.
     * Returns true if at least one alternative healthy model remains available on this key right now.
     */
    suspend fun markModelFailure(
        id: String,
        modelName: String,
        cooldownMs: Long,
        reason: String,
        isQuotaLimit: Boolean = false
    ): Boolean = mutex.withLock {
        val now = clockMs()
        val defaultPrimary = _executionConfig.value.primaryModel
        val cleanReason = sanitizeSensitiveMessage(reason, 140)
        var hasFallbackOnSameKey = false

        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val nextFlight = (entry.inFlightCount - 1).coerceAtLeast(0)
                val currentModelErrCount = (entry.modelErrors[modelName] ?: 0) + 1
                val clampedDelay = cooldownMs.coerceIn(if (isQuotaLimit) 12_000L else 5_000L, 180_000L)
                val updatedCooldowns = entry.modelCooldowns + (modelName to (now + clampedDelay))
                val updatedErrors = entry.modelErrors + (modelName to currentModelErrCount)

                val candidateFallback = entry.effectiveModelChain(defaultPrimary).firstOrNull { cand ->
                    cand != modelName && (updatedCooldowns[cand] ?: 0L) <= now
                }
                hasFallbackOnSameKey = candidateFallback != null && !entry.isQuotaSaturated(now) && entry.cooldownUntilMs <= now

                if (hasFallbackOnSameKey) {
                    entry.copy(
                        status = if (nextFlight > 0) ApiKeyStatus.ACTIVE else ApiKeyStatus.READY,
                        inFlightCount = nextFlight,
                        activeModel = candidateFallback,
                        modelCooldowns = updatedCooldowns,
                        modelErrors = updatedErrors,
                        errorCount = entry.errorCount + 1,
                        lastError = "$modelName: $cleanReason"
                    )
                } else {
                    val nextConsecutive = entry.consecutiveErrors + 1
                    val keyCooldownUntil = now + minOf(
                        updatedCooldowns.values.filter { it > now }.minOrNull()?.minus(now) ?: clampedDelay,
                        60_000L
                    ).coerceAtLeast(4_000L)
                    entry.copy(
                        status = if (isQuotaLimit) ApiKeyStatus.QUOTA_EXHAUSTED else ApiKeyStatus.COOLDOWN,
                        cooldownUntilMs = if (isQuotaLimit) entry.cooldownUntilMs else keyCooldownUntil,
                        quotaResetAtMs = if (isQuotaLimit) now + clampedDelay else entry.quotaResetAtMs,
                        consecutiveErrors = nextConsecutive,
                        errorCount = entry.errorCount + 1,
                        inFlightCount = nextFlight,
                        modelCooldowns = updatedCooldowns,
                        modelErrors = updatedErrors,
                        lastError = cleanReason
                    )
                }
            } else entry
        }
        hasFallbackOnSameKey
    }

    suspend fun markQuotaExhausted(id: String, resetDelayMs: Long, reason: String) = mutex.withLock {
        val now = clockMs()
        val until = now + resetDelayMs.coerceIn(10_000L, 180_000L)
        val cleanReason = sanitizeSensitiveMessage(reason, 140)
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val observedUsed = entry.effectiveWindowRequests(now)
                val adaptiveLimit = if (observedUsed in 2 until entry.minuteQuotaLimit) {
                    observedUsed
                } else entry.minuteQuotaLimit
                entry.copy(
                    status = ApiKeyStatus.QUOTA_EXHAUSTED,
                    quotaResetAtMs = until,
                    minuteQuotaLimit = adaptiveLimit,
                    consecutiveErrors = entry.consecutiveErrors + 1,
                    errorCount = entry.errorCount + 1,
                    inFlightCount = (entry.inFlightCount - 1).coerceAtLeast(0),
                    lastError = cleanReason
                )
            } else entry
        }
    }

    suspend fun markCooldown(id: String, cooldownMs: Long, reason: String) = mutex.withLock {
        val now = clockMs()
        val cleanReason = sanitizeSensitiveMessage(reason, 140)
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val nextConsecutive = entry.consecutiveErrors + 1
                // Escalate cooldown if this key trips repeated consecutive errors (circuit-open cooldown)
                val scaledMs = if (nextConsecutive >= 3) {
                    maxOf(cooldownMs, 25_000L).coerceIn(15_000L, 180_000L)
                } else {
                    cooldownMs.coerceIn(4_000L, 180_000L)
                }
                entry.copy(
                    status = ApiKeyStatus.COOLDOWN,
                    cooldownUntilMs = now + scaledMs,
                    consecutiveErrors = nextConsecutive,
                    errorCount = entry.errorCount + 1,
                    inFlightCount = (entry.inFlightCount - 1).coerceAtLeast(0),
                    lastError = cleanReason
                )
            } else entry
        }
    }

    suspend fun markInvalid(id: String, reason: String) = mutex.withLock {
        val cleanReason = sanitizeSensitiveMessage(reason, 140)
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    status = ApiKeyStatus.INVALID,
                    cooldownUntilMs = 0L,
                    quotaResetAtMs = 0L,
                    consecutiveErrors = entry.consecutiveErrors + 1,
                    errorCount = entry.errorCount + 1,
                    inFlightCount = 0,
                    lastError = cleanReason
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun earliestCooldownRemainingMs(): Long = mutex.withLock {
        val now = clockMs()
        val defaultPrimary = _executionConfig.value.primaryModel
        val diffs = _keys.value
            .filter { it.isEnabled && it.status != ApiKeyStatus.INVALID }
            .mapNotNull { entry ->
                val cd = (entry.cooldownUntilMs - now).takeIf { it > 0L }
                val qd = (entry.quotaResetAtMs - now).takeIf { it > 0L }
                val keyWait = listOfNotNull(cd, qd).maxOrNull()
                if (keyWait != null) {
                    keyWait
                } else {
                    val chain = entry.effectiveModelChain(defaultPrimary)
                    val anyReadyModel = chain.any { (entry.modelCooldowns[it] ?: 0L) <= now }
                    if (anyReadyModel) null
                    else chain.mapNotNull { m -> ((entry.modelCooldowns[m] ?: 0L) - now).takeIf { it > 0L } }.minOrNull()
                }
            }
        diffs.minOrNull() ?: 0L
    }

    private fun loadFromVault(): List<ApiKeyEntry> {
        val raw = runCatching { storage.loadRaw() }.getOrNull() ?: return emptyList()
        return runCatching {
            val defaultConfig = loadConfigFromVault()
            val defaultRpm = defaultConfig.perKeyRpmLimit
            raw.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("V1\t") || it.startsWith("V2\t") || it.startsWith("V3\t") }
                .mapIndexedNotNull { idx, line ->
                    runCatching {
                        val parts = line.split('\t')
                        if (parts.size < 5) return@mapIndexedNotNull null
                        val id = decodeHexUtf8(parts[1]).ifBlank { UUID.randomUUID().toString() }
                        val label = decodeHexUtf8(parts[2]).ifBlank { "API Key #${idx + 1}" }
                        val key = decodeHexUtf8(parts[3]).trim()
                        if (key.length < 16) return@mapIndexedNotNull null
                        val enabled = parts[4] != "0"
                        val priority = if ((parts[0] == "V2" || parts[0] == "V3") && parts.size >= 6) {
                            parts[5].toIntOrNull()?.coerceIn(1, 99) ?: (idx + 1)
                        } else {
                            idx + 1
                        }
                        val chain = if (parts[0] == "V3" && parts.size >= 7 && parts[6].isNotBlank()) {
                            decodeHexUtf8(parts[6])
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .let { parsed ->
                                    if (parsed.isEmpty()) emptyList()
                                    else GeminiModelCatalog.normalizeChain(parsed, defaultConfig.primaryModel)
                                }
                        } else {
                            emptyList()
                        }
                        ApiKeyEntry(
                            id = id,
                            label = label,
                            apiKey = key,
                            priority = priority,
                            isEnabled = enabled,
                            status = ApiKeyStatus.READY,
                            minuteQuotaLimit = defaultRpm,
                            modelPriorityChain = chain,
                            activeModel = chain.firstOrNull()
                        )
                    }.getOrNull()
                }
                .distinctBy { it.apiKey }
                .sortedBy { it.priority }
                .toList()
        }.getOrDefault(emptyList())
    }

    private fun persistToVault(list: List<ApiKeyEntry>) {
        val serialized = list.sortedBy { it.priority }.joinToString("\n") { entry ->
            val chainRaw = entry.modelPriorityChain.joinToString(",")
            listOf(
                "V3",
                encodeHexUtf8(entry.id),
                encodeHexUtf8(entry.label),
                encodeHexUtf8(entry.apiKey),
                if (entry.isEnabled) "1" else "0",
                entry.priority.toString(),
                encodeHexUtf8(chainRaw)
            ).joinToString("\t")
        }
        storage.saveRaw(serialized)
    }

    private fun loadConfigFromVault(): AiExecutionConfig {
        val raw = runCatching { storage.loadConfigRaw() }.getOrNull() ?: return AiExecutionConfig()
        return runCatching {
            val parts = raw.split('\t')
            if (parts.size < 8 || (parts[0] != "CFG1" && parts[0] != "CFG2")) return AiExecutionConfig()
            val model = GeminiModelCatalog.normalizeModel(parts[1])
            val mode = runCatching { KeySelectionMode.valueOf(parts[2]) }.getOrDefault(KeySelectionMode.PRIORITY_QUEUE)
            val preset = parts[3].takeIf { it != "NONE" }?.let { name ->
                runCatching { EnginePreset.valueOf(name) }.getOrNull()
            }
            val concurrency = parts[4].toIntOrNull()?.coerceIn(1, 4) ?: 2
            val batchSize = parts[5].toIntOrNull()?.coerceIn(1, 6) ?: 2
            val delayMs = parts[6].toLongOrNull()?.coerceIn(0L, 5000L) ?: 400L
            val timeoutMs = parts[7].toIntOrNull()?.coerceIn(15_000, 120_000) ?: 50_000
            val switchModel = parts.getOrNull(8) != "0"
            val spacingMs = parts.getOrNull(9)?.toLongOrNull()?.coerceIn(0L, 5_000L) ?: 750L
            val retryBaseMs = parts.getOrNull(10)?.toLongOrNull()?.coerceIn(500L, 10_000L) ?: 1_500L
            val rpmLimit = parts.getOrNull(11)?.toIntOrNull()?.coerceIn(3, 60) ?: 12
            AiExecutionConfig(
                primaryModel = model,
                keySelectionMode = mode,
                activePreset = preset,
                maxConcurrency = concurrency,
                batchSize = batchSize,
                interBatchDelayMs = delayMs,
                requestSpacingMs = spacingMs,
                retryBaseDelayMs = retryBaseMs,
                perKeyRpmLimit = rpmLimit,
                requestTimeoutMs = timeoutMs,
                switchModelOnTransientError = switchModel
            )
        }.getOrDefault(AiExecutionConfig())
    }

    private fun persistConfigToVault(cfg: AiExecutionConfig) {
        val serialized = listOf(
            "CFG2",
            cfg.primaryModel,
            cfg.keySelectionMode.name,
            cfg.activePreset?.name ?: "NONE",
            cfg.maxConcurrency.toString(),
            cfg.batchSize.toString(),
            cfg.interBatchDelayMs.toString(),
            cfg.requestTimeoutMs.toString(),
            if (cfg.switchModelOnTransientError) "1" else "0",
            cfg.requestSpacingMs.toString(),
            cfg.retryBaseDelayMs.toString(),
            cfg.perKeyRpmLimit.toString()
        ).joinToString("\t")
        storage.saveConfigRaw(serialized)
    }

    private fun encodeHexUtf8(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun decodeHexUtf8(hex: String): String {
        if (hex.length % 2 != 0) return ""
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return ""
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return ""
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return String(out, Charsets.UTF_8)
    }
}
