package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.model.DeckLanguage
import com.example.model.IssueSeverity
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.QualityIssue
import com.example.model.ScientificOutline
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.model.UploadedDocItem
import com.example.processing.DocumentProcessor
import com.example.security.ApiKeyPoolManager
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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val PRIMARY_TIMEOUT_MS = 32_000L
private const val FALLBACK_TIMEOUT_MS = 42_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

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

class ScientificAiEngine(
    private val context: Context,
    private val documentProcessor: DocumentProcessor,
    private val apiKeyPool: ApiKeyPoolManager,
    private val restClient: GeminiRestClient = GeminiRestClient(),
    val eventLogger: AiEventLogger = AiEventLogger(),
    val circuitBreaker: AiCircuitBreaker = AiCircuitBreaker(eventLogger = eventLogger),
    val requestQueue: StaggeredRequestQueue = StaggeredRequestQueue(eventLogger = eventLogger)
) {
    private val transientHttpRegex = Regex("\\b(?:429|503|504)\\b")
    private val nonTransientHttpRegex = Regex("\\b(?:400|401|403)\\b")
    private val transientPhrases = listOf(
        "unavailable", "overloaded", "high demand", "resource exhausted",
        "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
    )

    private data class AnalysisWorkUnit(
        val index: Int,
        val label: String,
        val promptText: String,
        val imagePath: String? = null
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

    private fun firebaseImageModel(): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = GeminiModelCatalog.IMAGE_PRIMARY_MODEL,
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
        onKeyAssigned: (maskedKeyLabel: String, modelName: String) -> Unit = { _, _ -> },
        onRetry: () -> Unit = {},
        onLog: (String) -> Unit = {}
    ): String {
        if (apiKeyPool.hasAnyEnabledKey()) {
            return executeViaKeyPool(
                requestLabel = requestLabel,
                preferIdleKeys = preferIdleKeys,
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
            withTimeout(PRIMARY_TIMEOUT_MS) {
                buildString { primary.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            onRetry()
            onKeyAssigned("Firebase AI", fallbackModel)
            onLog("تاخیر در مدل اصلی؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFirebaseFailure(e)) throw e
            onRetry()
            onKeyAssigned("Firebase AI", fallbackModel)
            onLog("خطای موقت؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        }
    }

    private suspend fun <T> executeViaKeyPool(
        requestLabel: String = "Task",
        preferIdleKeys: Boolean = true,
        onKeyAssigned: (maskedKeyLabel: String, modelName: String) -> Unit = { _, _ -> },
        onRetry: () -> Unit = {},
        onLog: (String) -> Unit,
        block: suspend (apiKey: String, keyId: String, modelName: String, timeoutMs: Int) -> T
    ): T {
        val cfg = apiKeyPool.executionConfig.value
        val modelChain = GeminiModelCatalog.fallbackChainFor(cfg.primaryModel)
        var modelIdx = 0
        val triedKeysInRound = mutableSetOf<String>()
        var lastException: Exception? = null
        val enabledCount = apiKeyPool.currentSummary().enabledCount.coerceAtLeast(1)
        val maxAttempts = (enabledCount * modelChain.size * 2).coerceIn(4, 18)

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

            var keyEntry = apiKeyPool.acquireKey(
                excludedIds = triedKeysInRound,
                mode = cfg.keySelectionMode,
                preferIdleKeys = preferIdleKeys
            )

            if (keyEntry == null) {
                if (modelIdx + 1 < modelChain.size && triedKeysInRound.isNotEmpty()) {
                    modelIdx++
                    triedKeysInRound.clear()
                    val nextModel = modelChain[modelIdx]
                    eventLogger.log(
                        AiEventSeverity.INFO,
                        "ModelRouter",
                        "سوییچ به مدل جایگزین معتبر: $nextModel",
                        onLiveLine = onLog
                    )
                    keyEntry = apiKeyPool.acquireKey(mode = cfg.keySelectionMode, preferIdleKeys = preferIdleKeys)
                } else {
                    val waitMs = apiKeyPool.earliestCooldownRemainingMs()
                    if (waitMs in 1L..15_000L) {
                        val waitSec = ((waitMs + 999L) / 1000L)
                        eventLogger.log(
                            AiEventSeverity.WARN,
                            "KeyPool",
                            "همه کلیدها در خنک‌سازی یا پایان سهمیه هستند؛ انتظار ${waitSec}s...",
                            onLiveLine = onLog
                        )
                        delay(waitMs + 250L)
                        triedKeysInRound.clear()
                        keyEntry = apiKeyPool.acquireKey(mode = cfg.keySelectionMode, preferIdleKeys = preferIdleKeys)
                    }
                }
            }

            if (keyEntry == null) {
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

            if (keyEntry.quotaUsagePercent() >= 100) {
                eventLogger.log(
                    AiEventSeverity.INFO,
                    "QuotaTracker",
                    "${keyEntry.label} به سقف سهمیه لحظه‌ای (${keyEntry.minuteQuotaLimit} درخواست/دقیقه) رسید؛ درخواست بعدی به کلید سالم منتقل می‌شود.",
                    onLiveLine = onLog
                )
            }

            val modelForCall = modelChain[modelIdx]
            onKeyAssigned("${keyEntry.label} (${keyEntry.maskedKey()})", modelForCall)

            var keySettled = false
            try {
                // Staggered delayed queue prevents simultaneous bursts at the server
                requestQueue.awaitTurn(
                    minSpacingMs = cfg.requestSpacingMs,
                    label = "$requestLabel • ${keyEntry.label}",
                    onLiveLine = onLog
                )

                val result = block(keyEntry.apiKey, keyEntry.id, modelForCall, cfg.requestTimeoutMs)
                apiKeyPool.markSuccess(keyEntry.id)
                keySettled = true
                circuitBreaker.recordSuccess { line -> onLog(line) }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: QuotaExhaustedException) {
                lastException = e
                onRetry()
                apiKeyPool.markQuotaExhausted(keyEntry.id, e.resetDelayMs, e.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 12_000L)
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "QuotaTracker",
                    "${keyEntry.label}: سهمیه پر شد ← خروج فوری از چرخه و انتظار ${retryWaitMs / 1000.0}s پیش از کلید سالم بعدی",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: RateLimitException) {
                lastException = e
                onRetry()
                apiKeyPool.markCooldown(keyEntry.id, e.retryAfterMs, e.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 14_000L)
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "RateLimit",
                    "${keyEntry.label} (اولویت ${keyEntry.priority}): 429 ← خنک‌سازی ${e.retryAfterMs / 1000}s و مکث بازگشتی ${retryWaitMs / 1000.0}s پیش از کلید بعدی",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: KeyAuthenticationException) {
                lastException = e
                onRetry()
                apiKeyPool.markInvalid(keyEntry.id, e.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, 1_000L, maxDelayMs = 6_000L)
                eventLogger.log(
                    AiEventSeverity.ERROR,
                    "Auth",
                    "${keyEntry.label} (${keyEntry.maskedKey()}): نامعتبر (${e.statusCode}) ← انتقال به کلید سالم پس از ${retryWaitMs / 1000.0}s",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: ModelNotFoundException) {
                lastException = e
                onRetry()
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, 1_000L, maxDelayMs = 6_000L)
                if (modelIdx + 1 < modelChain.size) {
                    modelIdx++
                    triedKeysInRound.clear()
                    eventLogger.log(
                        AiEventSeverity.WARN,
                        "ModelRouter",
                        "مدل $modelForCall یافت نشد (404) ← سوییچ به ${modelChain[modelIdx]} پس از ${retryWaitMs / 1000.0}s",
                        e,
                        onLog
                    )
                } else {
                    triedKeysInRound += keyEntry.id
                    eventLogger.log(AiEventSeverity.ERROR, "ModelRouter", e.userMessageFa, e, onLog)
                }
                delay(retryWaitMs)
            } catch (e: UpstreamServerException) {
                lastException = e
                onRetry()
                apiKeyPool.markCooldown(keyEntry.id, 15_000L, e.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                if ((cfg.switchModelOnTransientError || triedKeysInRound.size >= enabledCount) && modelIdx + 1 < modelChain.size) {
                    modelIdx++
                    if (triedKeysInRound.size >= enabledCount) triedKeysInRound.clear()
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(
                    AiEventSeverity.ERROR,
                    "UpstreamServer",
                    "خطای سرور ${e.statusCode} در ${keyEntry.label} ← مکث ${retryWaitMs / 1000.0}s و چرخش به کلید/مدل سالم بعدی",
                    e,
                    onLog
                )
                delay(retryWaitMs)
            } catch (e: NetworkTimeoutException) {
                lastException = e
                onRetry()
                apiKeyPool.markCooldown(keyEntry.id, 18_000L, e.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(e) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                if (cfg.switchModelOnTransientError && modelIdx + 1 < modelChain.size) {
                    modelIdx++
                }
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(
                    AiEventSeverity.WARN,
                    "Timeout",
                    "Timeout روی ${keyEntry.label} ← انتظار نمایی ${retryWaitMs / 1000.0}s و انتقال به کلید سالم",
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
                val timeoutEx = NetworkTimeoutException(cfg.requestTimeoutMs, e.localizedMessage ?: "Socket timeout", e)
                lastException = timeoutEx
                onRetry()
                apiKeyPool.markCooldown(keyEntry.id, 18_000L, timeoutEx.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(timeoutEx) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 15_000L)
                eventLogger.log(AiEventSeverity.WARN, "Timeout", timeoutEx.userMessageFa, timeoutEx, onLog)
                delay(retryWaitMs)
            } catch (e: UnknownHostException) {
                val netEx = NetworkConnectivityException(e.localizedMessage ?: "Unknown host", e)
                lastException = netEx
                circuitBreaker.recordFailure(netEx) { line -> onLog(line) }
                eventLogger.log(AiEventSeverity.ERROR, "Network", netEx.userMessageFa, netEx, onLog)
                throw RecoverableAnalysisException(
                    userMessage = "اتصال اینترنت موقتاً قطع شد — سیستم به محض برقراری ارتباط از صفحه متوقف‌شده ادامه می‌دهد.",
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
                circuitBreaker.recordFailure(ioEx) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
                val retryWaitMs = ExponentialBackoffPolicy.computeDelayMs(attempt, cfg.retryBaseDelayMs, maxDelayMs = 12_000L)
                eventLogger.log(AiEventSeverity.WARN, "NetworkIO", ioEx.userMessageFa, ioEx, onLog)
                delay(retryWaitMs)
            } catch (e: Exception) {
                lastException = e
                onRetry()
                val wrapped = UpstreamServerException(500, sanitizeSensitiveMessage(e.localizedMessage, 140).ifBlank { "Unexpected error" }, e)
                apiKeyPool.markCooldown(keyEntry.id, 10_000L, wrapped.userMessageFa)
                keySettled = true
                circuitBreaker.recordFailure(wrapped) { line -> onLog(line) }
                triedKeysInRound += keyEntry.id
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
        onProgress: (AnalysisProgressUpdate) -> Unit = {},
        onPartialOutline: suspend (ScientificOutline, completed: Int, total: Int) -> Unit = { _, _, _ -> }
    ): ScientificOutline = withContext(Dispatchers.IO) {
        val units = buildAnalysisUnits(docs, outputLanguage)
        val cfg = apiKeyPool.executionConfig.value
        val usingPool = apiKeyPool.hasAnyEnabledKey()

        if (!usingPool && !isFirebaseReady(context)) {
            error("هیچ کلید API فعالی در استخر تنظیم نشده است. لطفاً در تنظیمات حداقل یک کلید Gemini API وارد و فعال کنید.")
        }

        val signature = checkpointStore.computeSignature(docs, outputLanguage)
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
                    "ادامه خودکار از صفحه ${completedMap.size + 1} از ${units.size}"
                } else {
                    "آماده‌سازی ${units.size} بخش/صفحه (${cfg.primaryModel})"
                },
                completedUnits = completedMap.size,
                totalUnits = units.size,
                currentModel = cfg.primaryModel,
                activeWorkersCount = 0,
                totalRetries = 0,
                estimatedRemainingSec = computeEtaSec(completedMap.size),
                logMessage = if (completedMap.isNotEmpty()) {
                    "بازیابی Checkpoint: ${completedMap.size} صفحه قبلی حفظ شد؛ پردازش ${pendingUnits.size} صفحه باقیمانده..."
                } else {
                    "شروع تحلیل با مدل ${cfg.primaryModel}، حالت ${cfg.keySelectionMode.titleFa} و هم‌زمانی ${concurrency}x"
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
                                try {
                                    if (unit.imagePath != null) {
                                        if (usingPool) {
                                            val opt = documentProcessor.optimizeImageForUploadBytes(
                                                unit.imagePath,
                                                maxDim = 1024,
                                                maxBytes = 200_000
                                            )
                                            if (opt != null) {
                                                inlineImages += GeminiRestClient.InlineImage("image/jpeg", opt.bytes)
                                            }
                                        } else {
                                            documentProcessor.loadScaledBitmap(unit.imagePath, 960)?.let { fbBitmaps += it }
                                        }
                                    }

                                    val cb = circuitBreaker.snapshot.value
                                    val doneBefore = completedCounter.get()
                                    onProgress(
                                        AnalysisProgressUpdate(
                                            stage = "در حال پردازش ${unit.label}",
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
                                        onKeyAssigned = { keyLabel, modelUsed ->
                                            latestKeyLabel.set(keyLabel)
                                            latestModelName.set(modelUsed)
                                            val curCb = circuitBreaker.snapshot.value
                                            val doneCur = completedCounter.get()
                                            onProgress(
                                                AnalysisProgressUpdate(
                                                    stage = "در حال پردازش ${unit.label}",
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
                                                    stage = "پردازش ${unit.label}",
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
                                            stage = "تکمیل ${unit.label} ($doneNow از ${units.size})",
                                            completedUnits = doneNow,
                                            totalUnits = units.size,
                                            currentModel = latestModelName.get(),
                                            currentPageLabel = unit.label,
                                            currentKeyLabel = latestKeyLabel.get(),
                                            activeWorkersCount = (activeWorkers.get() - 1).coerceAtLeast(0),
                                            totalRetries = totalRetriesCounter.get(),
                                            estimatedRemainingSec = computeEtaSec(doneNow),
                                            logMessage = "صفحه/بخش ذخیره شد: ${unit.label} ($doneNow/${units.size})"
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
        checkpointStore.clear(projectId)
        onProgress(
            AnalysisProgressUpdate(
                stage = "تکمیل استخراج ساختار علمی",
                completedUnits = units.size,
                totalUnits = units.size,
                currentModel = latestModelName.get(),
                currentKeyLabel = latestKeyLabel.get(),
                activeWorkersCount = 0,
                totalRetries = totalRetriesCounter.get(),
                estimatedRemainingSec = 0,
                logMessage = "تحلیل کامل شد (${units.size} بخش، ${merged.sections.size} سرفصل، ${merged.terminology.size} اصطلاح)"
            )
        )
        merged
    }

    private fun buildAnalysisUnits(
        docs: List<UploadedDocItem>,
        outputLanguage: DeckLanguage
    ): List<AnalysisWorkUnit> {
        val rulesHeader = buildString {
            appendLine("You are HIRADIA Scientific Document Analyzer.")
            appendLine("CRITICAL SCIENTIFIC ACCURACY RULES:")
            appendLine("1. Never invent scientific facts, references, organs, or numbers.")
            appendLine("2. Preserve scientific names, Latin terminology, chemical/math formulas, units, and classifications verbatim.")
            appendLine("3. Mark unclear or low-contrast scanned passages with isUncertain=true and explain in uncertaintyNote.")
            appendLine("4. Preserve exact page numbers and source references in pageRef.")
            appendLine("5. Do NOT discard diagrams, tables, or key equations.")
            appendLine("Output language preference: ${outputLanguage.name} (provide Persian explanations when Persian or Bilingual, always keep English + Latin terms).")
        }

        val pageUnits = mutableListOf<AnalysisWorkUnit>()
        var unitCounter = 0

        docs.forEach { doc ->
            if (doc.pageImagePaths.isNotEmpty() && apiKeyPool.hasAnyEnabledKey()) {
                val pages = doc.pageImagePaths.take(DocumentProcessor.MAX_PDF_RENDER_PAGES)
                pages.forEachIndexed { pageIdx, imgPath ->
                    unitCounter++
                    val snippetHint = doc.pageSnippets.getOrNull(pageIdx).orEmpty()
                    val prompt = buildString {
                        appendLine(rulesHeader)
                        appendLine("Analyze THIS SINGLE PAGE/VISUAL (${pageIdx + 1} of ${doc.pageCount}) from '${doc.name}' (${doc.format.label}).")
                        if (snippetHint.isNotBlank()) appendLine("Page snippet hint: $snippetHint")
                        if (doc.format.label != "PDF" && doc.extractedText.isNotBlank()) {
                            appendLine("Document text context excerpt:\n${doc.extractedText.take(4500)}")
                        }
                        if (doc.qualityWarning != null) appendLine("Quality note: ${doc.qualityWarning}")
                    }
                    pageUnits += AnalysisWorkUnit(
                        index = unitCounter,
                        label = "${doc.name.take(16)} • ص ${pageIdx + 1}",
                        promptText = prompt,
                        imagePath = imgPath
                    )
                }
            } else {
                val chunks = doc.extractedText.ifBlank { "Document ${doc.name}" }.chunked(7000).take(30)
                chunks.forEachIndexed { cIdx, chunk ->
                    unitCounter++
                    val prompt = buildString {
                        appendLine(rulesHeader)
                        appendLine("=== SOURCE DOCUMENT: ${doc.name} (${doc.format.label}, part ${cIdx + 1}/${chunks.size}, ${doc.pageCount} pages) ===")
                        appendLine(chunk)
                        if (doc.qualityWarning != null) appendLine("Quality warning: ${doc.qualityWarning}")
                    }
                    pageUnits += AnalysisWorkUnit(
                        index = unitCounter,
                        label = "${doc.name.take(16)} • بخش ${cIdx + 1}",
                        promptText = prompt,
                        imagePath = if (cIdx == 0) doc.pageImagePaths.firstOrNull() else null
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

    suspend fun generateSlidesFromOutline(
        outline: ScientificOutline,
        settings: ProjectSettings,
        docs: List<UploadedDocItem>
    ): List<SlideItem> = withContext(Dispatchers.IO) {
        val activeSections = outline.sections.filter { it.included }
        val targetSlideHint = when {
            settings.slideCountMode.targetCount > 0 -> settings.slideCountMode.targetCount
            settings.customSlideCount > 0 -> settings.customSlideCount
            else -> (activeSections.size + 4).coerceIn(6, 20)
        }

        val promptText = buildString {
            appendLine("You are HIRADIA Scientific Rewriting & Slide Architecture Engine.")
            appendLine("Transform the verified outline into approximately $targetSlideHint structured academic slides.")
            appendLine("REWRITING REQUIREMENTS:")
            appendLine("- Writing mode: ${settings.writingStyle.name}. Content depth: ${settings.contentLevel.name}.")
            appendLine("- Language: ${settings.deckLanguage.name}.")
            appendLine("- For key scientific terms in Persian/Bilingual mode, format as: فارسی (English / Latin), e.g., مریستم رأسی (Apical Meristem).")
            appendLine("- Never fabricate scientific facts, data, or citations. Keep strict fidelity to the outline & source.")
            appendLine("- Include objectives slide=${settings.includeObjectives}, comparison tables=${settings.includeComparisonTables}, process steps=${settings.includeFlowcharts}, summary=${settings.includeSummary}, glossary=${settings.includeGlossary}, page numbers=${settings.includePageNumbers}, Latin terms=${settings.includeLatinTerms}.")
            appendLine("- Keep bullets concise and scannable (max 5 bullets per slide) to prevent slide text overflow.")
            appendLine("- For diagram-heavy sections, populate imagePrompt and imageCaption.")
            appendLine()
            appendLine("MAIN SUBJECT: ${outline.mainSubject} (${outline.detectedDiscipline})")
            appendLine("SUMMARY: ${outline.summary}")
            appendLine("OBJECTIVES: ${outline.learningObjectives.joinToString("; ")}")
            appendLine("SECTIONS:")
            activeSections.forEachIndexed { idx, s ->
                appendLine("${idx + 1}. ${s.title} [p.${s.pageRef}] - Concepts: ${s.keyConcepts.joinToString(", ")} | Processes: ${s.processes.joinToString(" -> ")} | Tables/Eq: ${s.equationsOrTables.joinToString("; ")} | Visual: ${s.visualCue} | Uncertain: ${s.isUncertain} (${s.uncertaintyNote})")
            }
            appendLine("TERMINOLOGY:")
            outline.terminology.take(35).forEach { t ->
                appendLine("- ${t.persian} | ${t.english} | ${t.latin}: ${t.definition}")
            }
            appendLine("SOURCE REFERENCES: ${outline.sourceReferences.joinToString("; ")}")
        }

        val jsonStr = executeJsonWithPoolOrFirebase(
            promptText = promptText,
            restSchema = AiSchemasAndParsers.restDeckSchema(),
            firebaseSchema = AiSchemasAndParsers.deckSchema
        )
        if (jsonStr.isBlank()) error("Gemini returned an empty slide deck.")
        val rawSlides = AiSchemasAndParsers.parseDeckJson(jsonStr)
        val sourceImages = docs.flatMap { it.pageImagePaths }

        rawSlides.mapIndexed { idx, slide ->
            val matchedOriginal = if (sourceImages.isNotEmpty() &&
                (slide.layoutType == SlideLayoutType.DIAGRAM_FOCUS || slide.imagePrompt.isNotBlank())
            ) {
                sourceImages[idx % sourceImages.size]
            } else null

            slide.copy(
                index = idx,
                originalImagePath = matchedOriginal,
                imagePath = if (settings.imageStrategy.name == "PRESERVE_ORIGINAL") matchedOriginal else null
            )
        }
    }

    suspend fun regenerateSingleSlide(
        slide: SlideItem,
        outline: ScientificOutline?,
        settings: ProjectSettings,
        instruction: String
    ): SlideItem = withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("Regenerate ONLY this single academic slide without altering facts or inventing data.")
            appendLine("Language: ${settings.deckLanguage.name}. Writing mode: ${settings.writingStyle.name}.")
            appendLine("User instruction: ${instruction.ifBlank { "Improve academic clarity, structure, and scientific precision." }}")
            appendLine("Current slide title: ${slide.title}")
            appendLine("Current subtitle: ${slide.subtitle}")
            appendLine("Current bullets: ${slide.bullets.joinToString(" | ")}")
            appendLine("Current paragraph: ${slide.bodyParagraph}")
            appendLine("Source page ref: ${slide.sourcePageRef}")
            outline?.let { appendLine("Course subject context: ${it.mainSubject}") }
        }

        val jsonStr = executeJsonWithPoolOrFirebase(
            promptText = promptText,
            restSchema = AiSchemasAndParsers.restSingleSlideSchema(),
            firebaseSchema = AiSchemasAndParsers.singleSlideSchema
        )
        if (jsonStr.isBlank()) error("Gemini returned empty content while regenerating slide.")
        AiSchemasAndParsers.parseSingleSlideObject(JSONObject(jsonStr), slide.index).copy(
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
            executeViaKeyPool(requestLabel = "ImageGen", onLog = {}) { apiKey, keyId, _, timeoutMs ->
                try {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_PRIMARY_MODEL, prompt, timeoutMs = timeoutMs.coerceAtLeast(50_000), keyId = keyId)
                } catch (e: ModelNotFoundException) {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_FALLBACK_MODEL, prompt, timeoutMs = timeoutMs.coerceAtLeast(50_000), keyId = keyId)
                }
            }
        } else {
            if (!isFirebaseReady(context)) {
                error("برای تولید تصویر علمی، حداقل یک کلید Gemini API در تنظیمات وارد کنید.")
            }
            withTimeout(IMAGE_TIMEOUT_MS) {
                firebaseImageModel().generateContent(prompt)
                    .candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            } ?: error("Image model did not return a generated illustration.")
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
            val opt = documentProcessor.optimizeImageForUploadBytes(originalPath, maxDim = 1024, maxBytes = 250_000)
                ?: error("Original source image could not be loaded.")
            val inline = GeminiRestClient.InlineImage("image/jpeg", opt.bytes)
            executeViaKeyPool(requestLabel = "DiagramEnhance", onLog = {}) { apiKey, keyId, _, timeoutMs ->
                try {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_PRIMARY_MODEL, prompt, inline, timeoutMs = timeoutMs.coerceAtLeast(50_000), keyId = keyId)
                } catch (e: ModelNotFoundException) {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_FALLBACK_MODEL, prompt, inline, timeoutMs = timeoutMs.coerceAtLeast(50_000), keyId = keyId)
                }
            }
        } else {
            if (!isFirebaseReady(context)) {
                error("برای بهبود دیاگرام، حداقل یک کلید Gemini API در تنظیمات وارد کنید.")
            }
            val originalBmp = documentProcessor.loadScaledBitmap(originalPath, 1024)
                ?: error("Original source image could not be loaded.")
            try {
                val promptContent: Content = content {
                    image(originalBmp)
                    text(prompt)
                }
                withTimeout(IMAGE_TIMEOUT_MS) {
                    firebaseImageModel().generateContent(promptContent)
                        .candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()?.image
                } ?: error("Image model could not reconstruct this diagram.")
            } finally {
                originalBmp.recycle()
            }
        }

        saveBitmapToFiles(resultBitmap, "ai_enh")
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
            appendLine("SOURCE EXCERPT: ${docs.joinToString("\n") { it.extractedText.take(2500) }}")
            appendLine("GENERATED SLIDES:")
            slides.forEachIndexed { idx, s ->
                appendLine("[$idx] ${s.title} (p.${s.sourcePageRef}): ${s.bullets.joinToString("; ")} ${s.bodyParagraph.take(300)}")
            }
        }

        val aiReport = executeJsonWithPoolOrFirebase(
            promptText = promptText,
            restSchema = AiSchemasAndParsers.restQcSchema(),
            firebaseSchema = AiSchemasAndParsers.qcSchema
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
