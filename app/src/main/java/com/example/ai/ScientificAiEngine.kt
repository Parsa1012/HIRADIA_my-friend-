package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.model.ContentLevel
import com.example.model.DeckLanguage
import com.example.model.DocFormat
import com.example.model.IssueSeverity
import com.example.model.OutlineSection
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.QualityIssue
import com.example.model.ScientificOutline
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.model.UploadedDocItem
import com.example.model.WritingStyle
import com.example.processing.DocumentProcessor
import com.example.security.ApiKeyPoolManager
import com.example.security.EnginePreset
import com.example.security.GeminiModelCatalog
import com.example.security.isFirebaseReady
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val PRIMARY_TIMEOUT_MS = 52_000L
private const val FALLBACK_TIMEOUT_MS = 60_000L
private const val IMAGE_TIMEOUT_MS = 75_000L

class RecoverableAnalysisException(
    val userMessage: String,
    val suggestedDelayMs: Long = 8_000L,
    val exceptionType: String? = null,
    cause: Throwable? = null
) : Exception(userMessage, cause)

data class AnalysisProgressUpdate(
    val stage: String,
    val completedUnits: Int,
    val totalUnits: Int,
    val currentModel: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
    val currentPageLabel: String = "",
    val currentKeyLabel: String = "",
    val activeWorkersCount: Int = 0,
    val totalRetries: Int = 0,
    val estimatedRemainingSec: Int? = null,
    val logMessage: String? = null,
    val circuitState: CircuitState = CircuitState.CLOSED,
    val circuitFailures: Int = 0,
    val exceptionType: String? = null
)

data class SlideGenerationProgress(
    val stageFa: String,
    val stageEn: String,
    val completedBatches: Int,
    val totalBatches: Int,
    val generatedSlidesCount: Int
)

data class SlideGenerationResult(
    val slides: List<SlideItem>,
    val failedSectionIds: List<String> = emptyList(),
    val failedSectionTitles: List<String> = emptyList(),
    val errorSummary: String? = null,
    val fromCache: Boolean = false
)

class ScientificAiEngine(
    private val context: Context,
    private val documentProcessor: DocumentProcessor,
    private val apiKeyPool: ApiKeyPoolManager,
    private val restClient: GeminiRestClient = GeminiRestClient(),
    val eventLogger: AiEventLogger = AiEventLogger(),
    val circuitBreaker: AiCircuitBreaker = AiCircuitBreaker(
        failureThreshold = 6,
        openDurationMs = 12_000L,
        eventLogger = eventLogger
    ),
    val requestQueue: StaggeredRequestQueue = StaggeredRequestQueue(eventLogger = eventLogger)
) {
    private val transientHttpRegex = Regex("\\b(?:429|503|504)\\b")
    private val nonTransientHttpRegex = Regex("\\b(?:400|401|403)\\b")
    private val transientPhrases = listOf(
        "unavailable", "overloaded", "high demand", "resource exhausted",
        "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
    )
    private val deckCache = ConcurrentHashMap<String, List<SlideItem>>()

    private data class AnalysisWorkUnit(
        val index: Int,
        val label: String,
        val promptText: String,
        val imagePaths: List<String> = emptyList(),
        val containsDenseVisuals: Boolean = false
    )

    private data class SlideBatchSpec(
        val batchIndex: Int,
        val sections: List<OutlineSection>,
        val includeIntro: Boolean,
        val includeOutro: Boolean,
        val targetSlideCount: Int
    )

    private fun imageOutputDir(): File {
        val dir = File(context.filesDir, "images")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun firebaseStructuredModel(schema: Schema, modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private fun firebaseImageModel(modelName: String = GeminiModelCatalog.IMAGE_PRIMARY_MODEL): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )

    private fun isTransientFirebaseFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || nonTransientHttpRegex.containsMatchIn(msg)) return false
            return transientHttpRegex.containsMatchIn(msg) || transientPhrases.any { it in msg }
        }
        return false
    }

    private suspend fun executeJsonWithPoolOrFirebase(
        promptText: String,
        images: List<GeminiRestClient.InlineImage> = emptyList(),
        rawBitmapsForFirebase: List<Bitmap> = emptyList(),
        restSchema: JSONObject,
        firebaseSchema: Schema,
        requestLabel: String = "JSON",
        preferIdleKeys: Boolean = false,
        minTimeoutMs: Int = 0,
        temperature: Double = 0.22,
        onKeyAssigned: (maskedKeyLabel: String, modelName: String) -> Unit = { _, _ -> },
        onRetry: () -> Unit = {},
        onLog: (String) -> Unit = {}
    ): String {
        if (apiKeyPool.hasAnyEnabledKey()) {
            return executeViaKeyPool(
                requestLabel = requestLabel,
                preferIdleKeys = preferIdleKeys,
                minTimeoutMs = minTimeoutMs,
                onKeyAssigned = onKeyAssigned,
                onRetry = onRetry,
                onLog = onLog
            ) { apiKey, keyId, modelName, timeoutMs ->
                restClient.generateJson(
                    apiKey = apiKey,
                    modelName = modelName,
                    promptText = promptText,
                    images = images,
                    responseSchemaJson = restSchema,
                    timeoutMs = timeoutMs,
                    temperature = temperature,
                    keyId = keyId
                )
            }
        }

        if (!isFirebaseReady(context)) {
            error("هیچ کلید API فعالی در استخر ثبت نشده است. لطفاً در تنظیمات حداقل یک کلید Gemini API اضافه کنید.")
        }

        val cfg = apiKeyPool.executionConfig.value
        val chain = GeminiModelCatalog.fallbackChainFor(cfg.primaryModel)
        val primaryModel = chain.first()
        val fallbackModel = chain.getOrElse(1) { GeminiModelCatalog.DEFAULT_TEXT_MODEL }

        onKeyAssigned("Firebase AI", primaryModel)
        onLog("مسیر پشتیبان Firebase با مدل $primaryModel")
        val primary = firebaseStructuredModel(firebaseSchema, primaryModel, ThinkingLevel.LOW)
        val fallback = firebaseStructuredModel(firebaseSchema, fallbackModel, ThinkingLevel.MINIMAL)
        val promptContent: Content = content {
            text(promptText)
            rawBitmapsForFirebase.forEach { image(it) }
        }
        return try {
            withTimeout(maxOf(PRIMARY_TIMEOUT_MS, minTimeoutMs.toLong())) {
                buildString { primary.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            onRetry()
            onKeyAssigned("Firebase AI", fallbackModel)
            onLog("تاخیر در مدل اصلی؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(maxOf(FALLBACK_TIMEOUT_MS, minTimeoutMs.toLong())) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFirebaseFailure(e)) throw e
            onRetry()
            onKeyAssigned("Firebase AI", fallbackModel)
            onLog("خطای موقت؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(maxOf(FALLBACK_TIMEOUT_MS, minTimeoutMs.toLong())) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        }
    }

    private suspend fun <T> executeViaKeyPool(
        requestLabel: String = "Task",
        preferIdleKeys: Boolean = true,
        minTimeoutMs: Int = 0,
        useTextModelChain: Boolean = true,
        onKeyAssigned: (maskedKeyLabel: String, modelName: String) -> Unit = { _, _ -> },
        onRetry: () -> Unit = {},
        onLog: (String) -> Unit,
        block: suspend (apiKey: String, keyId: String, modelName: String, timeoutMs: Int) -> T
    ): T {
        val cfg = apiKeyPool.executionConfig.value
        val triedModelsByKey = mutableMapOf<String, MutableSet<String>>()
        val exhaustedKeyIds = mutableSetOf<String>()
        var lastException: Exception? = null
        val enabledCount = apiKeyPool.currentSummary().enabledCount.coerceAtLeast(1)
        val maxChainLen = GeminiModelCatalog.supportedTextModels.size.coerceAtLeast(2)
        val maxAttempts = (enabledCount * maxChainLen * 2).coerceIn(6, 24)
        val effectiveTimeoutMs = maxOf(cfg.requestTimeoutMs, minTimeoutMs).coerceIn(20_000, 120_000)

        for (attempt in 1..maxAttempts) {
            currentCoroutineContext().ensureActive()

            try {
                circuitBreaker.beforeRequest { line -> onLog(line) }
            } catch (openEx: CircuitBreakerOpenException) {
                throw RecoverableAnalysisException(
                    userMessage = openEx.userMessageFa,
                    suggestedDelayMs = openEx.openRemainingMs.coerceIn(5_000L, 45_000L),
                    exceptionType = openEx.errorCode,
                    cause = openEx
                )
            }

            var acquired = if (useTextModelChain) {
                apiKeyPool.acquireKeyAndModel(
                    excludedIds = exhaustedKeyIds,
                    excludedModelsByKey = triedModelsByKey,
                    mode = cfg.keySelectionMode,
                    preferIdleKeys = preferIdleKeys,
                    defaultPrimary = cfg.primaryModel
                )
            } else {
                apiKeyPool.acquireKey(
                    excludedIds = exhaustedKeyIds,
                    mode = cfg.keySelectionMode,
                    preferIdleKeys = preferIdleKeys
                )?.let { it to cfg.primaryModel }
            }

            if (acquired == null && triedModelsByKey.isNotEmpty()) {
                triedModelsByKey.clear()
                exhaustedKeyIds.clear()
                val waitMs = apiKeyPool.earliestCooldownRemainingMs()
                if (waitMs in 1L..16_000L) {
                    val waitSec = ((waitMs + 999L) / 1000L)
                    eventLogger.log(
                        AiEventSeverity.WARN,
                        "KeyPool",
                        "همه کلیدها موقتاً در خنک‌سازی هستند؛ انتظار ${waitSec}s...",
                        onLiveLine = onLog
                    )
                    delay(waitMs + 250L)
                }
                acquired = if (useTextModelChain) {
                    apiKeyPool.acquireKeyAndModel(
                        mode = cfg.keySelectionMode,
                        preferIdleKeys = preferIdleKeys,
                        defaultPrimary = cfg.primaryModel
                    )
                } else {
                    apiKeyPool.acquireKey(
                        mode = cfg.keySelectionMode,
                        preferIdleKeys = preferIdleKeys
                    )?.let { it to cfg.primaryModel }
                }
            }

            if (acquired == null) {
                val summary = apiKeyPool.currentSummary()
                if (summary.invalidCount >= summary.enabledCount && summary.enabledCount > 0) {
                    val authEx = KeyAuthenticationException("pool", 401, "همه کلیدهای فعال نامعتبر هستند.")
                    eventLogger.log(AiEventSeverity.CRITICAL, "KeyPool", authEx.userMessageFa, authEx, onLog)
                    throw authEx
                }
                val cdMs = apiKeyPool.earliestCooldownRemainingMs().coerceIn(5_000L, 35_000L)
                val poolEx = QuotaExhaustedException("pool", cdMs, "کلیدهای فعال در حال بازیابی سهمیه هستند.")
                eventLogger.log(AiEventSeverity.WARN, "KeyPool", poolEx.userMessageFa, poolEx, onLog)
                throw RecoverableAnalysisException(
                    userMessage = "همه کلیدها موقتاً در خنک‌سازی یا محدودیت سهمیه هستند؛ ادامه خودکار پس از ${cdMs / 1000} ثانیه.",
                    suggestedDelayMs = cdMs,
                    exceptionType = poolEx.errorCode,
                    cause = lastException ?: poolEx
                )
            }

            val keyEntry = acquired.first
            val modelForCall = acquired.second

            if (keyEntry.quotaUsagePercent() >= 100) {
                eventLogger.log(
                    AiEventSeverity.INFO,
                    "QuotaTracker",
                    "${keyEntry.label} به سقف سهمیه لحظه‌ای (${keyEntry.minuteQuotaLimit} درخواست/دقیقه) رسید؛ درخواست بعدی به کلید سالم منتقل می‌شود.",
                    onLiveLine = onLog
                )
            }

            onKeyAssigned("${keyEntry.label} (${keyEntry.maskedKey()})", modelForCall)

            var keySettled = false
            try {
                requestQueue.awaitTurn(
                    minSpacingMs = cfg.requestSpacingMs,
                    label = "$requestLabel • ${keyEntry.label} [$modelForCall]",
                    onLiveLine = onLog
                )

                val result = block(keyEntry.apiKey, keyEntry.id, modelForCall, effectiveTimeoutMs)
                if (useTextModelChain) {
                    apiKeyPool.markSuccessForModel(keyEntry.id, modelForCall)
                } else {
                    apiKeyPool.markSuccess(keyEntry.id)
                }
                keySettled = true
                circuitBreaker.recordSuccess { line -> onLog(line) }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: QuotaExhaustedException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, e.resetDelayMs, e.userMessageFa, isQuotaLimit = false)
                } else {
                    apiKeyPool.markQuotaExhausted(keyEntry.id, e.resetDelayMs, e.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                val summaryAfter = apiKeyPool.currentSummary()
                if (summaryAfter.readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(e) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(
                    attempt = if (hasSameKeyFallback) 1 else attempt,
                    baseDelayMs = if (hasSameKeyFallback) 700L else cfg.retryBaseDelayMs,
                    maxDelayMs = 12_000L
                )
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "QuotaTracker",
                    if (hasSameKeyFallback) {
                        "${keyEntry.label}: سهمیه $modelForCall پر شد ← سوییچ خودکار روی مدل جایگزین همین کلید"
                    } else {
                        "${keyEntry.label}: سهمیه پر شد ← انتقال به کلید سالم بعدی پس از ${retryWaitMs / 1000.0}s"
                    },
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: RateLimitException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, e.retryAfterMs, e.userMessageFa, isQuotaLimit = false)
                } else {
                    apiKeyPool.markCooldown(keyEntry.id, e.retryAfterMs, e.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(e) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(
                    attempt = if (hasSameKeyFallback) 1 else attempt,
                    baseDelayMs = if (hasSameKeyFallback) 800L else cfg.retryBaseDelayMs,
                    maxDelayMs = 14_000L
                )
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "RateLimit",
                    if (hasSameKeyFallback) {
                        "${keyEntry.label}: 429 روی $modelForCall ← سوییچ به مدل جایگزین در همین کلید"
                    } else {
                        "${keyEntry.label} (اولویت ${keyEntry.priority}): 429 ← خنک‌سازی ${e.retryAfterMs / 1000}s و انتقال به کلید بعدی"
                    },
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: KeyAuthenticationException) {
                lastException = e
                onRetry()
                apiKeyPool.markInvalid(keyEntry.id, e.userMessageFa)
                keySettled = true
                exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0) {
                    circuitBreaker.recordFailure(e) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(1, 700L, maxDelayMs = 4_000L)
                eventLogger.log(
                    AiEventSeverity.ERROR,
                    "Auth",
                    "${keyEntry.label} (${keyEntry.maskedKey()}): نامعتبر (${e.statusCode}) ← قرنطینه خودکار و انتقال به کلید سالم",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: ModelNotFoundException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 120_000L, e.userMessageFa)
                } else {
                    apiKeyPool.releaseKey(keyEntry.id)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (useTextModelChain && (hasSameKeyFallback || apiKeyPool.currentSummary().readyCount > 0)) {
                    val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(1, 600L, maxDelayMs = 3_000L)
                    eventLogger.log(
                        AiEventSeverity.WARN,
                        "ModelRouter",
                        "مدل $modelForCall روی ${keyEntry.label} در دسترس نیست (404) ← سوییچ به مدل/کلید بعدی",
                        e,
                        onLog
                    )
                    delay(retryWaitMs)
                } else {
                    eventLogger.log(AiEventSeverity.ERROR, "ModelRouter", e.userMessageFa, e, onLog)
                    throw e
                }
            } catch (e: InvalidRequestException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 90_000L, e.userMessageFa)
                } else {
                    apiKeyPool.releaseKey(keyEntry.id)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (useTextModelChain && (hasSameKeyFallback || apiKeyPool.currentSummary().readyCount > 0)) {
                    eventLogger.log(
                        AiEventSeverity.WARN,
                        "ModelRouter",
                        "مدل $modelForCall درخواست را نپذیرفت (400) ← سوییچ روی ${keyEntry.label} یا کلید بعدی",
                        e,
                        onLog
                    )
                    delay(650L)
                } else {
                    eventLogger.log(AiEventSeverity.ERROR, "ModelRouter", e.userMessageFa, e, onLog)
                    throw e
                }
            } catch (e: ImageGenerationException) {
                lastException = e
                eventLogger.log(AiEventSeverity.WARN, "ImageRouter", e.userMessageFa, e, onLog)
                throw e
            } catch (e: UpstreamServerException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain && cfg.switchModelOnTransientError) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 18_000L, e.userMessageFa)
                } else {
                    apiKeyPool.markCooldown(keyEntry.id, 15_000L, e.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(e) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(
                    AiEventSeverity.ERROR,
                    "UpstreamServer",
                    "خطای سرور ${e.statusCode} روی ${keyEntry.label} ($modelForCall) ← مکث ${retryWaitMs / 1000.0}s و چرخش",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: NetworkTimeoutException) {
                lastException = e
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain && cfg.switchModelOnTransientError) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 18_000L, e.userMessageFa)
                } else {
                    apiKeyPool.markCooldown(keyEntry.id, 18_000L, e.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(e) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "Timeout",
                    "Timeout روی ${keyEntry.label} ($modelForCall) ← انتظار نمایی ${retryWaitMs / 1000.0}s و چرخش",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: NetworkConnectivityException) {
                lastException = e
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                eventLogger.log(AiEventSeverity.ERROR, "Network", e.userMessageFa, e, onLog)
                throw RecoverableAnalysisException(
                    userMessage = "اتصال اینترنت موقتاً قطع شد — ادامه خودکار پس از بازیابی شبکه.",
                    suggestedDelayMs = 8_000L,
                    exceptionType = e.errorCode,
                    cause = e
                )
            } catch (e: SocketTimeoutException) {
                val timeoutEx = NetworkTimeoutException(effectiveTimeoutMs, e.localizedMessage ?: "Socket timeout", e)
                lastException = timeoutEx
                onRetry()
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain && cfg.switchModelOnTransientError) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 18_000L, timeoutEx.userMessageFa)
                } else {
                    apiKeyPool.markCooldown(keyEntry.id, 18_000L, timeoutEx.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(timeoutEx) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(AiEventSeverity.WARN, "Timeout", timeoutEx.userMessageFa, timeoutEx, onLog)
                delay(retryWaitMs)
            } catch (e: UnknownHostException) {
                val netEx = NetworkConnectivityException(e.localizedMessage ?: "Unknown host", e)
                lastException = netEx
                circuitBreaker.recordFailure(netEx) { line -> onLog(line) }
                eventLogger.log(AiEventSeverity.ERROR, "Network", netEx.userMessageFa, netEx, onLog)
                throw RecoverableAnalysisException(
                    userMessage = "اتصال اینترنت موقتاً قطع شد — سیستم به محض برقراری ارتباط از بخش متوقف‌شده ادامه می‌دهد.",
                    suggestedDelayMs = 8_000L,
                    exceptionType = netEx.errorCode,
                    cause = netEx
                )
            } catch (e: IOException) {
                val ioEx = NetworkConnectivityException(e.localizedMessage ?: "I/O error", e)
                lastException = ioEx
                onRetry()
                apiKeyPool.markCooldown(keyEntry.id, 12_000L, ioEx.userMessageFa)
                keySettled = true
                exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0) {
                    circuitBreaker.recordFailure(ioEx) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 12_000L)
                eventLogger.log(AiEventSeverity.WARN, "NetworkIO", ioEx.userMessageFa, ioEx, onLog)
                delay(retryWaitMs)
            } catch (e: Exception) {
                lastException = e
                onRetry()
                val wrapped = UpstreamServerException(500, sanitizeSensitiveMessage(e.localizedMessage, 140).ifBlank { "Unexpected error" }, e)
                triedModelsByKey.getOrPut(keyEntry.id) { mutableSetOf() }.add(modelForCall)
                val hasSameKeyFallback = if (useTextModelChain) {
                    apiKeyPool.markModelFailure(keyEntry.id, modelForCall, 12_000L, wrapped.userMessageFa)
                } else {
                    apiKeyPool.markCooldown(keyEntry.id, 10_000L, wrapped.userMessageFa)
                    false
                }
                keySettled = true
                if (!hasSameKeyFallback) exhaustedKeyIds += keyEntry.id
                if (apiKeyPool.currentSummary().readyCount == 0 && !hasSameKeyFallback) {
                    circuitBreaker.recordFailure(wrapped) { line -> onLog(line) }
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 10_000L)
                eventLogger.log(AiEventSeverity.ERROR, "Engine", wrapped.userMessageFa, e, onLog)
                delay(retryWaitMs)
            } finally {
                if (!keySettled) {
                    withContext(NonCancellable) {
                        apiKeyPool.releaseKey(keyEntry.id)
                    }
                }
            }
        }

        val lastCode = (lastException as? HiradiaAiException)?.errorCode
        val cleanFallback = sanitizeSensitiveMessage(lastException?.localizedMessage, 180)
            .ifBlank { "همه کلیدها موقتاً پاسخ ندادند؛ ادامه خودکار انجام می‌شود." }
        throw RecoverableAnalysisException(
            userMessage = cleanFallback,
            suggestedDelayMs = 10_000L,
            exceptionType = lastCode,
            cause = lastException
        )
    }

    suspend fun analyzeDocumentsWithCheckpoints(
        projectId: String,
        docs: List<UploadedDocItem>,
        outputLanguage: DeckLanguage,
        checkpointStore: AnalysisCheckpointStore,
        settings: ProjectSettings = ProjectSettings(deckLanguage = outputLanguage),
        forceRefresh: Boolean = false,
        onProgress: (AnalysisProgressUpdate) -> Unit = {},
        onPartialOutline: suspend (ScientificOutline, completed: Int, total: Int) -> Unit = { _, _, _ -> }
    ): ScientificOutline = withContext(Dispatchers.IO) {
        val cfg = apiKeyPool.executionConfig.value
        val usingPool = apiKeyPool.hasAnyEnabledKey()

        if (!usingPool && !isFirebaseReady(context)) {
            error("هیچ کلید API فعالی در استخر تنظیم نشده است. لطفاً در تنظیمات حداقل یک کلید Gemini API وارد و فعال کنید.")
        }

        val signature = checkpointStore.computeSignature(
            docs = docs,
            outputLanguage = settings.deckLanguage,
            contentLevel = settings.contentLevel,
            writingStyle = settings.writingStyle
        )

        if (!forceRefresh) {
            checkpointStore.loadCachedOutline(signature)?.let { cached ->
                onProgress(
                    AnalysisProgressUpdate(
                        stage = "آماده برای بازنویسی و ساخت اسلاید (بازیابی از حافظه سریع • ${cached.sections.size} سرفصل)",
                        completedUnits = 1,
                        totalUnits = 1,
                        currentModel = cfg.primaryModel,
                        estimatedRemainingSec = 0,
                        logMessage = "ساختار علمی از حافظه کش برای سند و تنظیمات فعلی بازیابی شد (${cached.sections.size} سرفصل، ${cached.terminology.size} اصطلاح)."
                    )
                )
                onPartialOutline(cached, 1, 1)
                return@withContext cached
            }
        }

        onProgress(
            AnalysisProgressUpdate(
                stage = "در حال خواندن متن و گروه‌بندی منطقی صفحات...",
                completedUnits = 0,
                totalUnits = 1,
                currentModel = cfg.primaryModel,
                logMessage = "در حال خواندن متن و بخش‌بندی هوشمند اسناد (${docs.size} فایل)..."
            )
        )

        val units = buildAnalysisUnits(docs, settings, cfg.activePreset)
        val existing = checkpointStore.load(projectId, signature)
        val completedMap = existing?.completedUnits?.toMutableMap() ?: linkedMapOf()
        val checkpointMutex = Mutex()
        val fallbackTitle = docs.firstOrNull()?.name?.substringBeforeLast('.').orEmpty().ifBlank { "Academic Document" }

        val pendingUnits = units.filter { it.index !in completedMap.keys }
        val completedCounter = AtomicInteger(completedMap.size)
        val activeWorkers = AtomicInteger(0)
        val totalRetriesCounter = AtomicInteger(0)
        val sessionStartedAtMs = System.currentTimeMillis()
        val sessionInitialDone = completedMap.size
        val latestKeyLabel = AtomicReference("")
        val latestModelName = AtomicReference(cfg.primaryModel)

        fun computeEtaSec(doneTotal: Int): Int? {
            val remaining = (units.size - doneTotal).coerceAtLeast(0)
            if (remaining == 0) return 0
            val doneInSession = doneTotal - sessionInitialDone
            if (doneInSession <= 0) return null
            val elapsedMs = (System.currentTimeMillis() - sessionStartedAtMs).coerceAtLeast(1_000L)
            val msPerUnit = elapsedMs.toDouble() / doneInSession.toDouble()
            return ((msPerUnit * remaining) / 1000.0).toInt().coerceAtLeast(1)
        }

        val concurrency = if (usingPool) {
            apiKeyPool.activeConcurrencyLimit().coerceIn(1, pendingUnits.size.coerceAtLeast(1))
        } else 1
        val batchSize = cfg.batchSize.coerceIn(1, 6)

        onProgress(
            AnalysisProgressUpdate(
                stage = if (completedMap.isNotEmpty()) {
                    "استخراج ساختار و سرفصل‌ها (ادامه از بخش ${completedMap.size + 1} از ${units.size})"
                } else {
                    "استخراج ساختار و سرفصل‌ها (${units.size} بسته تحلیلی • ${cfg.primaryModel})"
                },
                completedUnits = completedMap.size,
                totalUnits = units.size,
                currentModel = cfg.primaryModel,
                activeWorkersCount = 0,
                totalRetries = 0,
                estimatedRemainingSec = computeEtaSec(completedMap.size),
                logMessage = if (completedMap.isNotEmpty()) {
                    "بازیابی Checkpoint: ${completedMap.size} بسته قبلی حفظ شد؛ تحلیل ${pendingUnits.size} بسته باقیمانده..."
                } else {
                    "شروع استخراج ساختار علمی (${units.size} بسته بهینه، ${cfg.primaryModel}، هم‌زمانی ${concurrency}x)"
                }
            )
        )

        if (pendingUnits.isNotEmpty()) {
            val semaphore = Semaphore(concurrency)
            val batches = pendingUnits.chunked(batchSize)

            for ((bIdx, batch) in batches.withIndex()) {
                currentCoroutineContext().ensureActive()
                coroutineScope {
                    batch.map { unit ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                currentCoroutineContext().ensureActive()
                                val inlineImages = mutableListOf<GeminiRestClient.InlineImage>()
                                val fbBitmaps = mutableListOf<Bitmap>()
                                val workersNow = activeWorkers.incrementAndGet()
                                val multiImage = unit.imagePaths.size > 1
                                try {
                                    if (unit.imagePaths.isNotEmpty()) {
                                        if (usingPool) {
                                            val targetMaxDim = when {
                                                unit.containsDenseVisuals -> if (multiImage) 1280 else 1440
                                                else -> if (multiImage) 1120 else 1280
                                            }
                                            val targetMaxBytes = when {
                                                unit.containsDenseVisuals -> if (multiImage) 280_000 else 380_000
                                                else -> if (multiImage) 195_000 else 280_000
                                            }
                                            unit.imagePaths.forEach { path ->
                                                val opt = documentProcessor.optimizeImageForUploadBytes(
                                                    path = path,
                                                    maxDim = targetMaxDim,
                                                    maxBytes = targetMaxBytes,
                                                    preserveFormulaLegibility = unit.containsDenseVisuals || !multiImage
                                                )
                                                if (opt != null) {
                                                    inlineImages += GeminiRestClient.InlineImage("image/jpeg", opt.bytes)
                                                }
                                            }
                                        } else {
                                            unit.imagePaths.take(2).forEach { path ->
                                                documentProcessor.loadScaledBitmap(path, 1150, preferRgb565 = true)?.let { fbBitmaps += it }
                                            }
                                        }
                                    }

                                    val cb = circuitBreaker.snapshot.value
                                    val doneBefore = completedCounter.get()
                                    onProgress(
                                        AnalysisProgressUpdate(
                                            stage = "استخراج ساختار و سرفصل‌ها • ${unit.label}",
                                            completedUnits = doneBefore,
                                            totalUnits = units.size,
                                            currentModel = latestModelName.get(),
                                            currentPageLabel = unit.label,
                                            currentKeyLabel = latestKeyLabel.get(),
                                            activeWorkersCount = workersNow,
                                            totalRetries = totalRetriesCounter.get(),
                                            estimatedRemainingSec = computeEtaSec(doneBefore),
                                            circuitState = cb.state,
                                            circuitFailures = cb.consecutiveFailures
                                        )
                                    )

                                    val jsonStr = executeJsonWithPoolOrFirebase(
                                        promptText = unit.promptText,
                                        images = inlineImages,
                                        rawBitmapsForFirebase = fbBitmaps,
                                        restSchema = AiSchemasAndParsers.restOutlineSchema(),
                                        firebaseSchema = AiSchemasAndParsers.outlineSchema,
                                        requestLabel = unit.label,
                                        preferIdleKeys = concurrency > 1,
                                        minTimeoutMs = when {
                                            unit.containsDenseVisuals -> 54_000
                                            multiImage -> 48_000
                                            else -> 42_000
                                        },
                                        temperature = 0.15,
                                        onKeyAssigned = { keyLabel, modelUsed ->
                                            latestKeyLabel.set(keyLabel)
                                            latestModelName.set(modelUsed)
                                            val curCb = circuitBreaker.snapshot.value
                                            val doneCur = completedCounter.get()
                                            onProgress(
                                                AnalysisProgressUpdate(
                                                    stage = "استخراج ساختار و سرفصل‌ها • ${unit.label}",
                                                    completedUnits = doneCur,
                                                    totalUnits = units.size,
                                                    currentModel = modelUsed,
                                                    currentPageLabel = unit.label,
                                                    currentKeyLabel = keyLabel,
                                                    activeWorkersCount = activeWorkers.get(),
                                                    totalRetries = totalRetriesCounter.get(),
                                                    estimatedRemainingSec = computeEtaSec(doneCur),
                                                    circuitState = curCb.state,
                                                    circuitFailures = curCb.consecutiveFailures
                                                )
                                            )
                                        },
                                        onRetry = {
                                            totalRetriesCounter.incrementAndGet()
                                        },
                                        onLog = { msg ->
                                            val curCb = circuitBreaker.snapshot.value
                                            val doneCur = completedCounter.get()
                                            onProgress(
                                                AnalysisProgressUpdate(
                                                    stage = "استخراج ساختار • ${unit.label}",
                                                    completedUnits = doneCur,
                                                    totalUnits = units.size,
                                                    currentModel = latestModelName.get(),
                                                    currentPageLabel = unit.label,
                                                    currentKeyLabel = latestKeyLabel.get(),
                                                    activeWorkersCount = activeWorkers.get(),
                                                    totalRetries = totalRetriesCounter.get(),
                                                    estimatedRemainingSec = computeEtaSec(doneCur),
                                                    logMessage = msg,
                                                    circuitState = curCb.state,
                                                    circuitFailures = curCb.consecutiveFailures
                                                )
                                            )
                                        }
                                    )

                                    val parsedUnit = AiSchemasAndParsers.parseOutlineJson(jsonStr)
                                    val (mergedSnapshot, doneNow) = checkpointMutex.withLock {
                                        completedMap[unit.index] = parsedUnit
                                        checkpointStore.save(
                                            AnalysisCheckpointData(
                                                projectId = projectId,
                                                signature = signature,
                                                totalUnits = units.size,
                                                completedUnits = completedMap.toMap()
                                            )
                                        )
                                        val orderedPartials = units.mapNotNull { completedMap[it.index] }
                                        val merged = AiSchemasAndParsers.mergePartialOutlines(orderedPartials, fallbackTitle)
                                        merged to completedMap.size
                                    }
                                    completedCounter.set(doneNow)
                                    onPartialOutline(mergedSnapshot, doneNow, units.size)

                                    onProgress(
                                        AnalysisProgressUpdate(
                                            stage = "تکمیل استخراج ${unit.label} ($doneNow از ${units.size})",
                                            completedUnits = doneNow,
                                            totalUnits = units.size,
                                            currentModel = latestModelName.get(),
                                            currentPageLabel = unit.label,
                                            currentKeyLabel = latestKeyLabel.get(),
                                            activeWorkersCount = (activeWorkers.get() - 1).coerceAtLeast(0),
                                            totalRetries = totalRetriesCounter.get(),
                                            estimatedRemainingSec = computeEtaSec(doneNow),
                                            logMessage = "ساختار ${unit.label} با ${parsedUnit.sections.size} سرفصل استخراج شد ($doneNow/${units.size})"
                                        )
                                    )
                                } finally {
                                    activeWorkers.decrementAndGet()
                                    fbBitmaps.forEach { it.recycle() }
                                }
                            }
                        }
                    }.awaitAll()
                }

                if (bIdx + 1 < batches.size && cfg.interBatchDelayMs > 0L) {
                    delay(cfg.interBatchDelayMs)
                }
            }
        }

        val orderedFinal = units.mapNotNull { completedMap[it.index] }
        val merged = AiSchemasAndParsers.mergePartialOutlines(orderedFinal, fallbackTitle)
        checkpointStore.saveCachedOutline(signature, merged)
        checkpointStore.clear(projectId)
        onProgress(
            AnalysisProgressUpdate(
                stage = "آماده برای بازنویسی و ساخت اسلاید (${merged.sections.size} سرفصل علمی)",
                completedUnits = units.size,
                totalUnits = units.size,
                currentModel = latestModelName.get(),
                currentKeyLabel = latestKeyLabel.get(),
                activeWorkersCount = 0,
                totalRetries = totalRetriesCounter.get(),
                estimatedRemainingSec = 0,
                logMessage = "تحلیل کامل شد (${units.size} بسته، ${merged.sections.size} سرفصل منسجم، ${merged.terminology.size} اصطلاح تخصصی)"
            )
        )
        merged
    }

    private suspend fun buildAnalysisUnits(
        docs: List<UploadedDocItem>,
        settings: ProjectSettings,
        preset: EnginePreset?
    ): List<AnalysisWorkUnit> {
        val detailGuide = when (settings.contentLevel) {
            ContentLevel.CONCISE -> "Concise overview: extract high-level major headings and core concepts (2-3 cohesive sections per chunk)."
            ContentLevel.STANDARD -> "Standard academic outline: extract logically grouped sections with key concepts, mechanisms, and key terms."
            ContentLevel.DETAILED -> "Detailed scientific outline: preserve sub-processes, experimental/clinical conditions, equations, and definitions."
            ContentLevel.VERY_DETAILED -> "Comprehensive syllabus-grade outline: extract full hierarchical headings, multi-step mechanisms, formulas, tables, and precise terminology."
        }
        val styleGuide = when (settings.writingStyle) {
            WritingStyle.ACADEMIC -> "Formal university academic tone."
            WritingStyle.EDUCATIONAL -> "Clear pedagogical textbook explanation tone."
            WritingStyle.CONCISE_NOTES -> "High-yield structured study-notes tone."
            WritingStyle.EXAM_ORIENTED -> "Exam-focused precision highlighting testable distinctions, definitions, and processes."
        }
        val langGuide = when (settings.deckLanguage) {
            DeckLanguage.PERSIAN -> "Write headings, summaries, and explanations in natural academic Persian (RTL). Keep universal Latin/English scientific symbols accurate."
            DeckLanguage.ENGLISH -> "Write headings, summaries, and explanations in formal academic English."
            DeckLanguage.BILINGUAL_PERSIAN_ENGLISH -> "Write natural academic Persian (RTL) explanations with bilingual scientific terms formatted cleanly as: فارسی (English), e.g., مریستم رأسی (Apical Meristem)."
        }

        val rulesHeader = buildString {
            appendLine("You are HIRADIA Senior Scientific Document Architect & Academic Editor.")
            appendLine("GOAL: Deeply read every paragraph, figure, table, and formula on the pages and extract coherent, high-yield ACADEMIC SECTIONS/TOPICS + crisp empirical insights (NEVER fragmented single-word stubs or superficial summaries).")
            appendLine("STRICT EXTRACTION RULES:")
            appendLine("1. Identify genuine academic themes/subsections in 'sections[]'. Each section MUST have:")
            appendLine("   - 'title': clean academic heading (with hierarchical structure if helpful).")
            appendLine("   - 'subtitle': a sharp 1-2 sentence thesis/takeaway explaining WHY this topic matters and its core conclusion or clinical/experimental insight.")
            appendLine("   - 'keyConcepts': 3-6 substantive analytical insights (format as 'Concept: crisp mechanism/distinction/quantitative takeaway', preserving exact numbers, units, and experimental thresholds).")
            appendLine("   - 'processes': ordered cause-and-effect steps if a pathway, method, lifecycle, or derivation appears.")
            appendLine("   - 'equationsOrTables': exact chemical/math formulas, experimental comparisons, or tabular variables observed. Format formulas using clean readable Unicode math symbols (e.g., ΔG = ΔH - T·ΔS, CO₂ + H₂O ⇌ H₂CO₃, E = mc², α, β, ≤, ≥, →) — avoid raw broken LaTeX markup.")
            appendLine("   - 'visualCue': concrete description of any chart, schematic, micrograph, or anatomical diagram on those pages (axes, labels, arrows, visual structure).")
            appendLine("   - 'pageRef': accurate page range (e.g., '3-4').")
            appendLine("2. Extract measurable learning outcomes in 'learningObjectives[]' and key bibliography/source markers in 'sourceReferences[]'.")
            appendLine("3. Put vocabulary/taxonomy definitions in 'terminology[]' (persian, english, latin, definition) — do NOT emit lone vocabulary words as sections.")
            appendLine("4. Never fabricate facts, citations, numbers, or unreadable passages. Mark genuinely blurry/illegible areas with isUncertain=true and explain in uncertaintyNote.")
            appendLine("5. Content Depth: $detailGuide")
            appendLine("6. Writing Style: $styleGuide")
            appendLine("7. Language: $langGuide")
        }

        val baseMaxPagesPerUnit = when {
            !apiKeyPool.hasAnyEnabledKey() -> 1
            preset == EnginePreset.HIGH_SPEED -> 3
            else -> 2
        }

        val pageUnits = mutableListOf<AnalysisWorkUnit>()
        var unitCounter = 0

        docs.forEach { doc ->
            if (doc.pageImagePaths.isNotEmpty() && (apiKeyPool.hasAnyEnabledKey() || doc.format == DocFormat.PDF)) {
                val pages = doc.pageImagePaths.take(DocumentProcessor.MAX_PDF_RENDER_PAGES)
                var idx = 0
                while (idx < pages.size) {
                    currentCoroutineContext().ensureActive()
                    val firstPath = pages[idx]
                    val firstHeavy = documentProcessor.estimatePageHeavinessScore(firstPath)
                    val isHeavyPage = firstHeavy >= 0.56f
                    val desiredCount = when {
                        baseMaxPagesPerUnit == 1 -> 1
                        isHeavyPage -> if (preset == EnginePreset.HIGH_SPEED) 2 else 1
                        else -> baseMaxPagesPerUnit
                    }
                    val groupPaths = mutableListOf<String>()
                    var groupContainsDense = isHeavyPage
                    for (offset in 0 until desiredCount) {
                        val candidateIdx = idx + offset
                        if (candidateIdx >= pages.size) break
                        val candidatePath = pages[candidateIdx]
                        if (offset > 0) {
                            val nextScore = documentProcessor.estimatePageHeavinessScore(candidatePath)
                            if (nextScore >= 0.62f) {
                                groupContainsDense = true
                                break
                            }
                        }
                        groupPaths += candidatePath
                    }

                    unitCounter++
                    val startPage = idx + 1
                    val endPage = idx + groupPaths.size
                    idx += groupPaths.size
                    val rangeLabel = if (startPage == endPage) "ص $startPage" else "ص $startPage-$endPage"
                    val prompt = buildString {
                        appendLine(rulesHeader)
                        appendLine("Analyze pages $startPage..$endPage of ${doc.pageCount} from '${doc.name}' (${doc.format.label}) together as a continuous scientific segment.")
                        if (groupContainsDense) {
                            appendLine("NOTE: These pages contain dense formulas, diagrams, or lecture slides — extract EVERY equation/reaction cleanly into 'equationsOrTables' and EVERY figure insight into 'visualCue'/'keyConcepts'.")
                        }
                        if (doc.format.label != "PDF" && doc.extractedText.isNotBlank()) {
                            appendLine("Text excerpt:\n${doc.extractedText.take(4500)}")
                        }
                        if (doc.qualityWarning != null) appendLine("Quality note: ${doc.qualityWarning}")
                    }
                    pageUnits += AnalysisWorkUnit(
                        index = unitCounter,
                        label = "${doc.name.take(14)} • $rangeLabel",
                        promptText = prompt,
                        imagePaths = groupPaths,
                        containsDenseVisuals = groupContainsDense
                    )
                    if (unitCounter % 3 == 0) yield()
                }
            } else {
                val rawText = doc.extractedText.ifBlank { "Document ${doc.name}" }
                val denseFormulaOrTableDoc = Regex("[=→⇌Δ∑∫√]").containsMatchIn(rawText) || rawText.count { it == '|' } > 12
                val chunks = splitTextOnParagraphs(
                    text = rawText,
                    maxChunkChars = if (denseFormulaOrTableDoc) 6_500 else 9_500,
                    maxChunks = 28
                )
                chunks.forEachIndexed { cIdx, chunk ->
                    unitCounter++
                    val prompt = buildString {
                        appendLine(rulesHeader)
                        appendLine("=== SOURCE: ${doc.name} (${doc.format.label}, part ${cIdx + 1}/${chunks.size}, ${doc.pageCount} pages) ===")
                        appendLine(chunk)
                        if (doc.qualityWarning != null) appendLine("Quality warning: ${doc.qualityWarning}")
                    }
                    pageUnits += AnalysisWorkUnit(
                        index = unitCounter,
                        label = "${doc.name.take(14)} • بخش ${cIdx + 1}/${chunks.size}",
                        promptText = prompt,
                        imagePaths = if (cIdx == 0) doc.pageImagePaths.take(1) else emptyList(),
                        containsDenseVisuals = denseFormulaOrTableDoc
                    )
                }
            }
        }

        return pageUnits.ifEmpty {
            listOf(
                AnalysisWorkUnit(
                    index = 1,
                    label = "Document",
                    promptText = rulesHeader + "\nNo extractable text found."
                )
            )
        }
    }

    private fun splitTextOnParagraphs(text: String, maxChunkChars: Int, maxChunks: Int): List<String> {
        val clean = text.trim()
        if (clean.length <= maxChunkChars) return listOf(clean)
        val paragraphs = clean.split(Regex("\n{2,}"))
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (p in paragraphs) {
            val trimmed = p.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.length > maxChunkChars) {
                if (current.isNotEmpty()) {
                    chunks += current.toString().trim()
                    current.clear()
                }
                chunks.addAll(trimmed.chunked(maxChunkChars))
                continue
            }
            if (current.length + trimmed.length + 2 > maxChunkChars && current.isNotEmpty()) {
                chunks += current.toString().trim()
                current.clear()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(trimmed)
        }
        if (current.isNotEmpty()) chunks += current.toString().trim()
        return chunks.take(maxChunks)
    }

    private fun computeDeckCacheKey(
        outline: ScientificOutline,
        settings: ProjectSettings,
        docs: List<UploadedDocItem>
    ): String {
        val raw = buildString {
            append(outline.mainSubject).append('|')
            append(outline.detectedDiscipline).append('|')
            outline.sections.filter { it.included }.forEach { s ->
                append(s.id).append(':').append(s.title).append(':').append(s.keyConcepts.joinToString(",")).append(';')
            }
            append(settings.contentLevel.name).append('|')
            append(settings.writingStyle.name).append('|')
            append(settings.deckLanguage.name).append('|')
            append(settings.slideCountMode.name).append('|')
            append(settings.customSlideCount).append('|')
            append(settings.includeObjectives).append('|')
            append(settings.includeComparisonTables).append('|')
            append(settings.includeFlowcharts).append('|')
            append(settings.includeSummary).append('|')
            append(settings.includeGlossary).append('|')
            append(settings.includeLatinTerms).append('|')
            append(docs.joinToString(",") { "${it.id}:${it.pageCount}" })
        }
        return raw.hashCode().toString()
    }

    suspend fun generateSlidesFromOutline(
        outline: ScientificOutline,
        settings: ProjectSettings,
        docs: List<UploadedDocItem>,
        projectId: String = "",
        checkpointStore: AnalysisCheckpointStore? = null,
        sectionIdsFilter: Set<String>? = null,
        forceRefresh: Boolean = false,
        onProgress: (SlideGenerationProgress) -> Unit = {},
        onBatchSlidesReady: suspend (orderedSlidesSoFar: List<SlideItem>, completedBatches: Int, totalBatches: Int) -> Unit = { _, _, _ -> }
    ): SlideGenerationResult = withContext(Dispatchers.IO) {
        val allIncluded = outline.sections.filter { it.included }
        val activeSections = if (sectionIdsFilter != null) {
            allIncluded.filter { it.id in sectionIdsFilter }
        } else {
            allIncluded
        }
        if (activeSections.isEmpty()) {
            return@withContext SlideGenerationResult(slides = emptyList())
        }

        val cacheKey = computeDeckCacheKey(outline, settings, docs)
        if (forceRefresh && sectionIdsFilter == null && checkpointStore != null && projectId.isNotBlank()) {
            checkpointStore.clearSlideCheckpoint(projectId)
        }
        if (!forceRefresh && sectionIdsFilter == null) {
            deckCache[cacheKey]?.let { cachedSlides ->
                onProgress(
                    SlideGenerationProgress(
                        stageFa = "بازیابی فوری ${cachedSlides.size} اسلاید از حافظه کش",
                        stageEn = "Loaded ${cachedSlides.size} cached slides",
                        completedBatches = 1,
                        totalBatches = 1,
                        generatedSlidesCount = cachedSlides.size
                    )
                )
                onBatchSlidesReady(cachedSlides, 1, 1)
                return@withContext SlideGenerationResult(slides = cachedSlides, fromCache = true)
            }
        }

        val cfg = apiKeyPool.executionConfig.value
        val sectionsPerBatch = when {
            settings.contentLevel == ContentLevel.VERY_DETAILED || settings.contentLevel == ContentLevel.DETAILED -> 2
            cfg.activePreset == EnginePreset.HIGH_SPEED -> 3
            else -> 2
        }.coerceIn(1, 3)

        val totalTargetSlides = when {
            settings.slideCountMode.targetCount > 0 -> settings.slideCountMode.targetCount
            settings.customSlideCount > 0 && settings.slideCountMode.name == "CUSTOM" -> settings.customSlideCount
            else -> (activeSections.size + 1 + (if (settings.includeObjectives) 1 else 0) + (if (settings.includeSummary || settings.includeGlossary) 1 else 0)).coerceIn(4, 24)
        }

        val sectionGroups = activeSections.chunked(sectionsPerBatch)
        val batches = sectionGroups.mapIndexed { idx, group ->
            val isFirst = idx == 0 && sectionIdsFilter == null
            val isLast = idx == sectionGroups.lastIndex && sectionIdsFilter == null
            val ratio = group.size.toFloat() / activeSections.size.toFloat()
            val batchSlideTarget = ((totalTargetSlides * ratio).toInt())
                .coerceAtLeast(group.size + (if (isFirst) 1 else 0))
                .coerceAtMost(7)
            SlideBatchSpec(
                batchIndex = idx,
                sections = group,
                includeIntro = isFirst,
                includeOutro = isLast,
                targetSlideCount = batchSlideTarget
            )
        }

        val usingPool = apiKeyPool.hasAnyEnabledKey()
        val batchResults = sortedMapOf<Int, List<SlideItem>>()
        val sourceImages = docs.flatMap { it.pageImagePaths }
        val slideCkptSig = checkpointStore?.computeDeckSignature(outline, settings).orEmpty()

        if (!forceRefresh && sectionIdsFilter == null && checkpointStore != null && projectId.isNotBlank()) {
            checkpointStore.loadSlideCheckpoint(projectId, slideCkptSig)?.let { ckpt ->
                if (ckpt.totalBatches == batches.size) {
                    batchResults.putAll(ckpt.completedBatches)
                }
            }
        }

        val pendingBatches = batches.filter { it.batchIndex !in batchResults.keys }
        val concurrency = if (usingPool) {
            apiKeyPool.activeConcurrencyLimit().coerceIn(1, pendingBatches.size.coerceAtLeast(1))
        } else 1
        val semaphore = Semaphore(concurrency)
        val failedSectionIds = mutableListOf<String>()
        val failedSectionTitles = mutableListOf<String>()
        val failureReasons = mutableListOf<String>()
        val mergeMutex = Mutex()
        val completedBatches = AtomicInteger(batchResults.size)

        if (batchResults.isNotEmpty()) {
            val resumedSlides = attachSourceImagesAndIndex(batchResults.values.flatten(), settings, sourceImages)
            onProgress(
                SlideGenerationProgress(
                    stageFa = "بازیابی ${batchResults.size} بسته از ${batches.size} از Checkpoint؛ ادامه از بسته ${batchResults.size + 1}...",
                    stageEn = "Resumed ${batchResults.size}/${batches.size} batches from checkpoint",
                    completedBatches = batchResults.size,
                    totalBatches = batches.size,
                    generatedSlidesCount = resumedSlides.size
                )
            )
            onBatchSlidesReady(resumedSlides, batchResults.size, batches.size)
        } else {
            onProgress(
                SlideGenerationProgress(
                    stageFa = "در حال بازنویسی علمی و ساخت اسلایدها (${batches.size} بسته موازی)...",
                    stageEn = "Rewriting scientific content across ${batches.size} batch(es)...",
                    completedBatches = 0,
                    totalBatches = batches.size,
                    generatedSlidesCount = 0
                )
            )
        }

        if (pendingBatches.isNotEmpty()) {
            coroutineScope {
                pendingBatches.map { batch ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            val promptText = buildSlideBatchPrompt(outline, settings, batch, batches.size)
                            try {
                                val jsonStr = executeJsonWithPoolOrFirebase(
                                    promptText = promptText,
                                    restSchema = AiSchemasAndParsers.restDeckSchema(),
                                    firebaseSchema = AiSchemasAndParsers.deckSchema,
                                    requestLabel = "Slides ${batch.batchIndex + 1}/${batches.size}",
                                    preferIdleKeys = concurrency > 1,
                                    minTimeoutMs = 54_000,
                                    temperature = 0.35,
                                    onLog = { msg ->
                                        eventLogger.log(AiEventSeverity.INFO, "SlideBuilder", msg)
                                    }
                                )
                                if (jsonStr.isBlank()) error("مدل پاسخ خالی برگرداند.")
                                val parsedSlides = AiSchemasAndParsers.parseDeckJson(jsonStr)
                                if (parsedSlides.isEmpty()) error("خروجی اسلاید قابل خواندن نبود.")

                                val orderedSoFar = mergeMutex.withLock {
                                    batchResults[batch.batchIndex] = parsedSlides
                                    if (sectionIdsFilter == null && checkpointStore != null && projectId.isNotBlank()) {
                                        checkpointStore.saveSlideCheckpoint(
                                            SlideCheckpointData(
                                                projectId = projectId,
                                                signature = slideCkptSig,
                                                totalBatches = batches.size,
                                                completedBatches = batchResults.toMap()
                                            )
                                        )
                                    }
                                    attachSourceImagesAndIndex(batchResults.values.flatten(), settings, sourceImages)
                                }
                                val doneCount = completedBatches.incrementAndGet()
                                onProgress(
                                    SlideGenerationProgress(
                                        stageFa = "بسته ${doneCount} از ${batches.size} آماده شد (${orderedSoFar.size} اسلاید در استودیو)",
                                        stageEn = "Batch $doneCount/${batches.size} ready (${orderedSoFar.size} slides)",
                                        completedBatches = doneCount,
                                        totalBatches = batches.size,
                                        generatedSlidesCount = orderedSoFar.size
                                    )
                                )
                                onBatchSlidesReady(orderedSoFar, doneCount, batches.size)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                val cleanErr = sanitizeSensitiveMessage(
                                    (e as? RecoverableAnalysisException)?.userMessage ?: e.localizedMessage,
                                    150
                                ).ifBlank { "خطا در بازنویسی این بخش" }
                                eventLogger.log(
                                    AiEventSeverity.ERROR,
                                    "SlideBuilder",
                                    "بسته اسلاید ${batch.batchIndex + 1} با خطا مواجه شد: $cleanErr",
                                    e
                                )
                                mergeMutex.withLock {
                                    batch.sections.forEach { sec ->
                                        failedSectionIds += sec.id
                                        failedSectionTitles += sec.title
                                    }
                                    failureReasons += cleanErr
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        val finalSlides = mergeMutex.withLock {
            attachSourceImagesAndIndex(batchResults.values.flatten(), settings, sourceImages)
        }
        if (sectionIdsFilter == null && failedSectionIds.isEmpty() && finalSlides.isNotEmpty()) {
            deckCache[cacheKey] = finalSlides
            if (projectId.isNotBlank()) {
                checkpointStore?.clearSlideCheckpoint(projectId)
            }
        }

        SlideGenerationResult(
            slides = finalSlides,
            failedSectionIds = failedSectionIds.distinct(),
            failedSectionTitles = failedSectionTitles.distinct(),
            errorSummary = failureReasons.distinct().firstOrNull()
        )
    }

    private fun attachSourceImagesAndIndex(
        slides: List<SlideItem>,
        settings: ProjectSettings,
        sourceImages: List<String>
    ): List<SlideItem> = slides.mapIndexed { idx, slide ->
        val matchedOriginal = if (sourceImages.isNotEmpty() &&
            (slide.layoutType == SlideLayoutType.DIAGRAM_FOCUS || slide.imagePrompt.isNotBlank())
        ) {
            sourceImages[idx % sourceImages.size]
        } else null

        slide.copy(
            index = idx,
            originalImagePath = slide.originalImagePath ?: matchedOriginal,
            imagePath = slide.imagePath ?: if (settings.imageStrategy.name == "PRESERVE_ORIGINAL") matchedOriginal else null
        )
    }

    private fun buildSlideBatchPrompt(
        outline: ScientificOutline,
        settings: ProjectSettings,
        batch: SlideBatchSpec,
        totalBatches: Int
    ): String = buildString {
        val depthRule = when (settings.contentLevel) {
            ContentLevel.CONCISE -> "High-yield synthesis: 3-4 crisp analytical bullets + 1-2 sentence synthesis paragraph."
            ContentLevel.STANDARD -> "Balanced university lecture deck: 4 analytical bullets (Concept: precise mechanism/detail) + clear 2-sentence explanatory bodyParagraph."
            ContentLevel.DETAILED -> "Detailed scientific slide prose: 4-5 evidence-backed bullets preserving quantitative thresholds, mechanisms, and caveats + thorough 2-3 sentence bodyParagraph & lecturer speakerNotes."
            ContentLevel.VERY_DETAILED -> "Comprehensive graduate-level deck: deep mechanism breakdown, formulas/comparisons, rich bodyParagraph, and detailed speakerNotes."
        }
        val langRule = when (settings.deckLanguage) {
            DeckLanguage.PERSIAN -> "Write ALL slide titles, subtitles, bullets, bodyParagraph, processSteps, tableHeaders/tableRows, imageCaption, and speakerNotes in eloquent, publication-grade academic Persian (RTL). Keep universal chemical/math formulas accurate."
            DeckLanguage.ENGLISH -> "Write ALL slide content in publication-grade formal academic English (LTR)."
            DeckLanguage.BILINGUAL_PERSIAN_ENGLISH -> "Write eloquent academic Persian (RTL) prose and format key scientific terms cleanly as: فارسی (English), e.g., مریستم رأسی (Apical Meristem). Keep imagePrompt in clear English for the illustration engine."
        }

        appendLine("You are HIRADIA Senior Academic Presentation Author & Scientific Illustrator.")
        appendLine("Generate ~${batch.targetSlideCount} cohesive, insightful JSON slides for Batch ${batch.batchIndex + 1}/$totalBatches.")
        appendLine("QUALITY & STRUCTURE MANDATES:")
        appendLine("- Return valid JSON matching schema {\"slides\": [...]} ONLY.")
        appendLine("- Writing mode: ${settings.writingStyle.name}. Depth: $depthRule")
        appendLine("- Language: $langRule")
        appendLine("- NEVER produce generic filler, vague one-word bullets, or fabricated facts/numbers. Every bullet must communicate a concrete mechanism, distinction, formula, or empirical insight formatted cleanly (e.g., 'اصل کلیدی: توضیح کامل علمی...').")
        appendLine("- Populate 'bodyParagraph' on content slides with 2-3 cohesive academic sentences connecting the ideas (NOT empty).")
        appendLine("- Whenever equations, chemical reactions, or quantitative laws apply to a slide, populate 'formulas[]' with clean, human-readable Unicode formulas (e.g., 'ΔG = ΔH - T·ΔS', '6CO₂ + 6H₂O → C₆H₁₂O₆ + 6O₂') rather than raw LaTeX backslashes.")
        appendLine("- Populate 'speakerNotes' with practical lecture commentary or exam/clinical takeaway tips.")
        appendLine("- Use layoutType diversity matched to content:")
        appendLine("  * PROCESS_STEPS: populate 3-5 ordered 'processSteps' when sequential stages/mechanisms exist.")
        appendLine("  * COMPARISON_TABLE: when comparing structures, methods, or parameters (includeComparisonTables=${settings.includeComparisonTables}), populate 'tableHeaders' (2-4 cols) and 'tableRows' (2-4 rows).")
        appendLine("  * DIAGRAM_FOCUS & CONCEPT_EXPLANATION: pair clear bullets with visual explanation.")
        appendLine("- VISUAL SYNTHESIS MANDATE: On at least half of content slides (especially CONCEPT_EXPLANATION, PROCESS_STEPS, DIAGRAM_FOCUS), write a vivid, anatomically/scientifically concrete English prompt in 'imagePrompt' (describing the exact diagram, structures, labels, directional arrows, and light academic background — NO generic clip-art) PLUS a concise localized figure title in 'imageCaption'.")
        appendLine("- Populate 'bilingualTerms' per slide with 1-3 essential terms relevant to that slide.")
        if (batch.includeIntro) {
            appendLine("- Start with 1 TITLE_COVER slide for '${outline.mainSubject}' (${outline.detectedDiscipline}) with an engaging academic subtitle.")
            if (settings.includeObjectives && outline.learningObjectives.isNotEmpty()) {
                appendLine("- Include 1 OBJECTIVES slide covering measurable outcomes: ${outline.learningObjectives.take(5).joinToString("; ")}.")
            }
        }
        if (batch.includeOutro) {
            if (settings.includeSummary) {
                appendLine("- End with 1 SUMMARY_TAKEAWAYS slide synthesizing core mechanisms and practical takeaways.")
            }
            if (settings.includeGlossary && outline.terminology.isNotEmpty()) {
                appendLine("- Include 1 GLOSSARY_REFERENCES slide summarizing key bilingual terms and source references.")
            }
        }
        appendLine()
        appendLine("SUBJECT: ${outline.mainSubject} (${outline.detectedDiscipline})")
        if (outline.summary.isNotBlank()) appendLine("OVERVIEW: ${outline.summary.take(700)}")
        appendLine("SECTIONS FOR THIS BATCH:")
        batch.sections.forEachIndexed { idx, s ->
            appendLine("${idx + 1}. ${s.title} [p.${s.pageRef}]")
            if (s.subtitle.isNotBlank()) appendLine("   Thesis/Summary: ${s.subtitle}")
            if (s.keyConcepts.isNotEmpty()) appendLine("   Key Insights: ${s.keyConcepts.joinToString(" | ")}")
            if (s.processes.isNotEmpty()) appendLine("   Processes: ${s.processes.joinToString(" -> ")}")
            if (s.equationsOrTables.isNotEmpty()) appendLine("   Tables/Equations: ${s.equationsOrTables.joinToString("; ")}")
            if (s.visualCue.isNotBlank()) appendLine("   Visual Cue: ${s.visualCue}")
            if (s.isUncertain && s.uncertaintyNote.isNotBlank()) appendLine("   Uncertain Note: ${s.uncertaintyNote}")
        }
        if (outline.terminology.isNotEmpty()) {
            appendLine("KEY TERMINOLOGY:")
            outline.terminology.take(if (batch.includeOutro) 22 else 14).forEach { t ->
                appendLine("- ${t.persian} | ${t.english}${if (t.latin.isNotBlank()) " | ${t.latin}" else ""}: ${t.definition.take(140)}")
            }
        }
        if (batch.includeOutro && settings.includeReferences && outline.sourceReferences.isNotEmpty()) {
            appendLine("SOURCE REFERENCES: ${outline.sourceReferences.joinToString("; ")}")
        }
    }

    suspend fun regenerateSingleSlide(
        slide: SlideItem,
        outline: ScientificOutline?,
        settings: ProjectSettings,
        instruction: String
    ): SlideItem = withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("Regenerate and elevate ONLY this single academic slide without fabricating facts or numbers.")
            appendLine("Language: ${settings.deckLanguage.name}. Writing mode: ${settings.writingStyle.name}. Depth: ${settings.contentLevel.name}.")
            appendLine("User instruction: ${instruction.ifBlank { "Elevate academic precision, explanatory prose, structured insights, and visual diagram prompt." }}")
            appendLine("Current layout: ${slide.layoutType.name}")
            appendLine("Current title: ${slide.title}")
            appendLine("Current subtitle: ${slide.subtitle}")
            appendLine("Current paragraph: ${slide.bodyParagraph}")
            appendLine("Current bullets: ${slide.bullets.joinToString(" | ")}")
            if (slide.processSteps.isNotEmpty()) appendLine("Current processSteps: ${slide.processSteps.joinToString(" -> ")}")
            if (slide.tableHeaders.isNotEmpty()) appendLine("Current table headers: ${slide.tableHeaders.joinToString(" | ")}")
            if (slide.speakerNotes.isNotBlank()) appendLine("Current speaker notes: ${slide.speakerNotes}")
            appendLine("Source page ref: ${slide.sourcePageRef}")
            outline?.let { appendLine("Course subject context: ${it.mainSubject} (${it.detectedDiscipline})") }
        }

        val jsonStr = executeJsonWithPoolOrFirebase(
            promptText = promptText,
            restSchema = AiSchemasAndParsers.restSingleSlideSchema(),
            firebaseSchema = AiSchemasAndParsers.singleSlideSchema,
            minTimeoutMs = 42_000,
            temperature = 0.35
        )
        if (jsonStr.isBlank()) error("مدل پاسخ خالی برگرداند.")
        val repairedObj = AiSchemasAndParsers.extractAndRepairJsonObject(jsonStr)
        AiSchemasAndParsers.parseSingleSlideObject(repairedObj, slide.index).copy(
            id = slide.id,
            imagePath = slide.imagePath,
            originalImagePath = slide.originalImagePath,
            isAiGeneratedImage = slide.isAiGeneratedImage,
            textScale = slide.textScale,
            customAccentHex = slide.customAccentHex
        )
    }

    suspend fun generateScientificIllustration(
        subjectPrompt: String,
        discipline: String,
        deckLanguage: DeckLanguage
    ): String = withContext(Dispatchers.IO) {
        val labelHint = when (deckLanguage) {
            DeckLanguage.PERSIAN -> "Use clear, legible Persian scientific labels."
            DeckLanguage.ENGLISH -> "Use clear, legible English scientific labels."
            DeckLanguage.BILINGUAL_PERSIAN_ENGLISH -> "Use clean bilingual Persian and English scientific labels."
        }
        val prompt = buildString {
            append("Create an accurate, textbook-grade scientific educational diagram illustration for $discipline: ")
            append(subjectPrompt)
            append(". Clean ivory/white scientific background, botanical dark green and subtle gold accent palette, ")
            append("anatomically and structurally accurate proportions, clear directional process arrows if applicable, ")
            append("no decorative clutter, no fabricated organs or imaginary structures. $labelHint")
        }

        val bitmap = if (apiKeyPool.hasAnyEnabledKey()) {
            executeViaKeyPool(
                requestLabel = "ImageGen",
                minTimeoutMs = 65_000,
                useTextModelChain = false,
                onLog = { msg -> eventLogger.log(AiEventSeverity.INFO, "ImageGen", msg) }
            ) { apiKey, keyId, _, timeoutMs ->
                generateImageAcrossModels(
                    apiKey = apiKey,
                    keyId = keyId,
                    prompt = prompt,
                    inlineImage = null,
                    timeoutMs = timeoutMs.coerceAtLeast(65_000)
                )
            }
        } else {
            if (!isFirebaseReady(context)) {
                error("برای تولید تصویر علمی، حداقل یک کلید Gemini API در تنظیمات وارد کنید.")
            }
            generateFirebaseImageWithFallback(content { text(prompt) })
                ?: throw ImageGenerationException(
                    GeminiModelCatalog.IMAGE_FALLBACK_MODEL,
                    "Image model did not return a generated illustration."
                )
        }

        saveBitmapToFiles(bitmap, "ai_sci")
    }

    suspend fun enhanceOrRecreateDiagram(
        originalPath: String,
        slideTitle: String,
        caption: String,
        deckLanguage: DeckLanguage
    ): String = withContext(Dispatchers.IO) {
        val labelHint = if (deckLanguage == DeckLanguage.ENGLISH) "English labels" else "clear Persian/English scientific labels"
        val prompt = "Recreate and clarify this scientific educational diagram for '$slideTitle' ($caption). " +
            "Strictly preserve every biological/scientific structure, directional arrow, spatial relationship, and sequence from the original image. " +
            "Do NOT invent new organs, cells, or reversed labels. Clean white background, crisp lines, $labelHint."

        val resultBitmap = if (apiKeyPool.hasAnyEnabledKey()) {
            val opt = documentProcessor.optimizeImageForUploadBytes(originalPath, maxDim = 1280, maxBytes = 320_000)
                ?: error("Original source image could not be loaded.")
            val inline = GeminiRestClient.InlineImage("image/jpeg", opt.bytes)
            executeViaKeyPool(
                requestLabel = "DiagramEnhance",
                minTimeoutMs = 65_000,
                useTextModelChain = false,
                onLog = { msg -> eventLogger.log(AiEventSeverity.INFO, "DiagramEnhance", msg) }
            ) { apiKey, keyId, _, timeoutMs ->
                generateImageAcrossModels(
                    apiKey = apiKey,
                    keyId = keyId,
                    prompt = prompt,
                    inlineImage = inline,
                    timeoutMs = timeoutMs.coerceAtLeast(65_000)
                )
            }
        } else {
            if (!isFirebaseReady(context)) {
                error("برای بهبود دیاگرام، حداقل یک کلید Gemini API در تنظیمات وارد کنید.")
            }
            val originalBmp = documentProcessor.loadScaledBitmap(originalPath, 1024, preferRgb565 = true)
                ?: error("Original source image could not be loaded.")
            try {
                val promptContent: Content = content {
                    image(originalBmp)
                    text(prompt)
                }
                generateFirebaseImageWithFallback(promptContent)
                    ?: throw ImageGenerationException(
                        GeminiModelCatalog.IMAGE_FALLBACK_MODEL,
                        "Image model could not reconstruct this diagram."
                    )
            } finally {
                originalBmp.recycle()
            }
        }

        saveBitmapToFiles(resultBitmap, "ai_enh")
    }

    private suspend fun generateFirebaseImageWithFallback(promptContent: Content): Bitmap? {
        for ((idx, modelName) in GeminiModelCatalog.supportedImageModels.withIndex()) {
            try {
                val img = withTimeout(IMAGE_TIMEOUT_MS) {
                    firebaseImageModel(modelName).generateContent(promptContent)
                        .candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()?.image
                }
                if (img != null) return img
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventLogger.log(AiEventSeverity.WARN, "FirebaseImage", "مدل تصویر $modelName خطا داد (${e.message})", e)
                if (idx == GeminiModelCatalog.supportedImageModels.lastIndex) throw e
            }
        }
        return null
    }

    private suspend fun generateImageAcrossModels(
        apiKey: String,
        keyId: String,
        prompt: String,
        inlineImage: GeminiRestClient.InlineImage?,
        timeoutMs: Int
    ): Bitmap {
        val imageModels = GeminiModelCatalog.supportedImageModels
        var lastModelError: HiradiaAiException? = null
        for ((idx, modelName) in imageModels.withIndex()) {
            try {
                eventLogger.log(AiEventSeverity.INFO, "ImageRouter", "تلاش برای تولید تصویر با مدل $modelName")
                return restClient.generateImage(
                    apiKey = apiKey,
                    modelName = modelName,
                    promptText = prompt,
                    referenceImage = inlineImage,
                    timeoutMs = timeoutMs,
                    keyId = keyId
                )
            } catch (e: ModelNotFoundException) {
                lastModelError = e
                eventLogger.log(AiEventSeverity.WARN, "ImageRouter", "مدل تصویر $modelName یافت نشد (404)؛ آزمایش مدل بعدی...", e)
                if (idx == imageModels.lastIndex) throw e
            } catch (e: InvalidRequestException) {
                lastModelError = e
                eventLogger.log(AiEventSeverity.WARN, "ImageRouter", "مدل تصویر $modelName درخواست را نپذیرفت (400)؛ آزمایش مدل بعدی...", e)
                if (idx == imageModels.lastIndex) throw e
            } catch (e: ImageGenerationException) {
                lastModelError = e
                eventLogger.log(AiEventSeverity.WARN, "ImageRouter", "مدل تصویر $modelName تصویری برنگرداند؛ آزمایش مدل بعدی...", e)
                if (idx == imageModels.lastIndex) throw e
            }
        }
        throw lastModelError ?: ImageGenerationException("image", "No supported image model succeeded.")
    }

    suspend fun runQualityControl(
        slides: List<SlideItem>,
        outline: ScientificOutline?,
        docs: List<UploadedDocItem>
    ): QualityControlReport = withContext(Dispatchers.IO) {
        val deterministicIssues = mutableListOf<QualityIssue>()
        slides.forEachIndexed { idx, s ->
            if (s.title.isBlank()) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.CRITICAL,
                    category = "Missing Title",
                    message = "Slide ${idx + 1} has an empty title.",
                    recommendation = "Add a descriptive scientific title.",
                    sourcePageRef = s.sourcePageRef
                )
            }
            if (s.bullets.size > 6 || s.bodyParagraph.length > 620) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.WARNING,
                    category = "Text Overflow Risk",
                    message = "Slide ${idx + 1} ('${s.title}') may be overcrowded (${s.bullets.size} bullets).",
                    recommendation = "Split across two slides or tighten phrasing.",
                    sourcePageRef = s.sourcePageRef
                )
            }
            if (idx > 0 && s.layoutType != SlideLayoutType.SUMMARY_TAKEAWAYS && s.layoutType != SlideLayoutType.GLOSSARY_REFERENCES && s.sourcePageRef.isBlank()) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.SUGGESTION,
                    category = "Source Traceability",
                    message = "Slide ${idx + 1} ('${s.title}') has no source page reference.",
                    recommendation = "Attach the original textbook page number.",
                    sourcePageRef = ""
                )
            }
            if (s.imagePath != null && s.imageCaption.isBlank()) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.WARNING,
                    category = "Missing Figure Caption",
                    message = "Slide ${idx + 1} includes a visual figure without a scientific caption.",
                    recommendation = "Add an explanatory caption.",
                    sourcePageRef = s.sourcePageRef
                )
            }
        }

        val promptText = buildString {
            appendLine("Audit these generated academic slides against the source outline and documents.")
            appendLine("Identify: omitted key scientific concepts, altered terminology, unsupported claims, or broken RTL/bilingual terms.")
            appendLine("NEVER state the deck is scientifically verified; frame findings as assistive audit checks.")
            appendLine("SOURCE SUMMARY: ${outline?.summary.orEmpty()}")
            val outlineDigest = outline?.sections.orEmpty().take(18).joinToString("\n") { s ->
                "- ${s.title} [p.${s.pageRef}]: ${s.subtitle} | ${s.keyConcepts.take(4).joinToString("; ")}"
            }
            if (outlineDigest.isNotBlank()) {
                appendLine("SOURCE OUTLINE SECTIONS:\n$outlineDigest")
            }
            val textExcerpts = docs.mapNotNull { doc ->
                doc.extractedText.takeIf { it.isNotBlank() && !it.startsWith("PDF Document") }?.take(2200)
            }.joinToString("\n")
            if (textExcerpts.isNotBlank()) {
                appendLine("SOURCE EXCERPT:\n$textExcerpts")
            }
            appendLine("GENERATED SLIDES:")
            slides.forEachIndexed { idx, s ->
                appendLine("[$idx] ${s.title} (p.${s.sourcePageRef}): ${s.bullets.joinToString("; ")} ${s.bodyParagraph.take(300)}")
            }
        }

        val aiReport = executeJsonWithPoolOrFirebase(
            promptText = promptText,
            restSchema = AiSchemasAndParsers.restQcSchema(),
            firebaseSchema = AiSchemasAndParsers.qcSchema,
            minTimeoutMs = 38_000
        )
        val parsedAi = if (aiReport.isNotBlank()) AiSchemasAndParsers.parseQcJson(aiReport) else QualityControlReport()
        QualityControlReport(
            checkedAt = System.currentTimeMillis(),
            summary = parsedAi.summary.ifBlank { "Checked ${slides.size} slides against source material." },
            issues = deterministicIssues + parsedAi.issues
        )
    }

    private fun saveBitmapToFiles(bitmap: Bitmap, prefix: String): String {
        val file = File(imageOutputDir(), "${prefix}_${UUID.randomUUID().toString().take(8)}.png")
        try {
            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
        } finally {
            bitmap.recycle()
        }
        return file.absolutePath
    }
}
