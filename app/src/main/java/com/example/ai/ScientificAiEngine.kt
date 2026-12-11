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

private const val PRIMARY_TIMEOUT_MS = 32_000L
private const val FALLBACK_TIMEOUT_MS = 42_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

class RecoverableAnalysisException(
    val userMessage: String,
    val suggestedDelayMs: Long = 8_000L,
    cause: Throwable? = null
) : Exception(userMessage, cause)

data class AnalysisProgressUpdate(
    val stage: String,
    val completedUnits: Int,
    val totalUnits: Int,
    val currentModel: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
    val currentPageLabel: String = "",
    val logMessage: String? = null
)

class ScientificAiEngine(
    private val context: Context,
    private val documentProcessor: DocumentProcessor,
    private val apiKeyPool: ApiKeyPoolManager,
    private val restClient: GeminiRestClient = GeminiRestClient()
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
        onLog: (String) -> Unit = {}
    ): String {
        if (apiKeyPool.hasAnyEnabledKey()) {
            val cfg = apiKeyPool.executionConfig.value
            return executeViaKeyPool(onLog) { apiKey, modelName, timeoutMs ->
                restClient.generateJson(
                    apiKey = apiKey,
                    modelName = modelName,
                    promptText = promptText,
                    images = images,
                    responseSchemaJson = restSchema,
                    timeoutMs = timeoutMs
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
            onLog("تاخیر در مدل اصلی؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFirebaseFailure(e)) throw e
            onLog("خطای موقت؛ سوییچ به مدل جایگزین معتبر $fallbackModel...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString { fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) } }
            }
        }
    }

    private suspend fun <T> executeViaKeyPool(
        onLog: (String) -> Unit,
        block: suspend (apiKey: String, modelName: String, timeoutMs: Int) -> T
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
            val activeModel = modelChain[modelIdx]

            var keyEntry = apiKeyPool.acquireKey(
                excludedIds = triedKeysInRound,
                mode = cfg.keySelectionMode
            )

            if (keyEntry == null) {
                // If all keys were tried on current model and model switching is allowed, step to next valid model
                if (cfg.switchModelOnTransientError && modelIdx + 1 < modelChain.size && triedKeysInRound.isNotEmpty()) {
                    modelIdx++
                    triedKeysInRound.clear()
                    val nextModel = modelChain[modelIdx]
                    onLog("سوییچ به مدل جایگزین معتبر: $nextModel")
                    keyEntry = apiKeyPool.acquireKey(mode = cfg.keySelectionMode)
                } else {
                    val waitMs = apiKeyPool.earliestCooldownRemainingMs()
                    if (waitMs in 1L..15_000L) {
                        val waitSec = ((waitMs + 999L) / 1000L)
                        onLog("همه کلیدها در خنک‌سازی هستند؛ انتظار ${waitSec}s...")
                        delay(waitMs + 250L)
                        triedKeysInRound.clear()
                        keyEntry = apiKeyPool.acquireKey(mode = cfg.keySelectionMode)
                    }
                }
            }

            if (keyEntry == null) {
                val summary = apiKeyPool.currentSummary()
                if (summary.invalidCount >= summary.enabledCount && summary.enabledCount > 0) {
                    throw IllegalStateException("همه کلیدهای فعال نامعتبر هستند (۴۰۱/۴۰۳). لطفاً کلیدهای تنظیمات را بررسی کنید.")
                }
                val cdMs = apiKeyPool.earliestCooldownRemainingMs().coerceIn(5_000L, 35_000L)
                throw RecoverableAnalysisException(
                    userMessage = "همه کلیدها موقتاً در خنک‌سازی یا محدودیت هستند؛ ادامه خودکار پس از ${cdMs / 1000} ثانیه.",
                    suggestedDelayMs = cdMs,
                    cause = lastException
                )
            }

            val modelForCall = modelChain[modelIdx]
            try {
                val result = block(keyEntry.apiKey, modelForCall, cfg.requestTimeoutMs)
                apiKeyPool.markSuccess(keyEntry.id)
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiHttpException) {
                lastException = e
                when (e.statusCode) {
                    429 -> {
                        val cdMs = (e.retryAfterMs ?: 40_000L).coerceIn(12_000L, 120_000L)
                        apiKeyPool.markCooldown(keyEntry.id, cdMs, e.message)
                        triedKeysInRound += keyEntry.id
                        onLog("اولویت ${keyEntry.priority} (${keyEntry.label}): محدودیت 429 ← خنک‌سازی ${cdMs / 1000}s و سوییچ به کلید بعدی")
                    }
                    401, 403 -> {
                        apiKeyPool.markInvalid(keyEntry.id, e.message)
                        triedKeysInRound += keyEntry.id
                        onLog("${keyEntry.label} (${keyEntry.maskedKey()}): نامعتبر (${e.statusCode}) ← جابه‌جایی به کلید بعدی")
                    }
                    404 -> {
                        if (modelIdx + 1 < modelChain.size) {
                            modelIdx++
                            onLog("مدل $modelForCall در دسترس نیست (404) ← سوییچ به مدل معتبر ${modelChain[modelIdx]}")
                        } else {
                            triedKeysInRound += keyEntry.id
                        }
                    }
                    500, 502, 503, 504 -> {
                        apiKeyPool.markCooldown(keyEntry.id, 15_000L, e.message)
                        triedKeysInRound += keyEntry.id
                        if (cfg.switchModelOnTransientError && modelIdx + 1 < modelChain.size) {
                            modelIdx++
                            onLog("خطای سرور ${e.statusCode} روی ${keyEntry.label} ← سوییچ کلید و مدل به ${modelChain[modelIdx]}")
                        } else {
                            onLog("خطای موقت سرور (${e.statusCode}) در ${keyEntry.label} ← رفتن به کلید بعدی")
                        }
                        delay(500L * attempt.coerceAtMost(4))
                    }
                    else -> {
                        triedKeysInRound += keyEntry.id
                        onLog("خطا در ${keyEntry.label}: ${e.message}")
                    }
                }
            } catch (e: SocketTimeoutException) {
                lastException = e
                apiKeyPool.markCooldown(keyEntry.id, 18_000L, "Timeout (${cfg.requestTimeoutMs / 1000}s)")
                triedKeysInRound += keyEntry.id
                if (cfg.switchModelOnTransientError && modelIdx + 1 < modelChain.size) {
                    modelIdx++
                    onLog("Timeout در ${keyEntry.label} ← سوییچ کلید و مدل (${modelChain[modelIdx]})")
                } else {
                    onLog("Timeout در ${keyEntry.label} ← سوییچ خودکار به کلید بعدی")
                }
            } catch (e: UnknownHostException) {
                lastException = e
                throw RecoverableAnalysisException(
                    userMessage = "اتصال اینترنت موقتاً قطع شد — سیستم به محض برقراری ارتباط از صفحه متوقف‌شده ادامه می‌دهد.",
                    suggestedDelayMs = 8_000L,
                    cause = e
                )
            } catch (e: IOException) {
                lastException = e
                apiKeyPool.markCooldown(keyEntry.id, 12_000L, e.localizedMessage ?: "Network I/O error")
                triedKeysInRound += keyEntry.id
                onLog("نوسان شبکه در ${keyEntry.label}: ${e.localizedMessage ?: "IOException"} ← تلاش با کلید بعدی")
                delay(600L)
            } catch (e: Exception) {
                lastException = e
                triedKeysInRound += keyEntry.id
                onLog("خطای غیرمنتظره در ${keyEntry.label}: ${e.localizedMessage ?: "Error"}")
                delay(400L)
            }
        }

        throw RecoverableAnalysisException(
            userMessage = lastException?.localizedMessage ?: "همه کلیدها موقتاً پاسخ ندادند؛ ادامه خودکار انجام می‌شود.",
            suggestedDelayMs = 10_000L,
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

                                    onProgress(
                                        AnalysisProgressUpdate(
                                            stage = "در حال پردازش ${unit.label}",
                                            completedUnits = completedCounter.get(),
                                            totalUnits = units.size,
                                            currentModel = apiKeyPool.executionConfig.value.primaryModel,
                                            currentPageLabel = unit.label
                                        )
                                    )

                                    val jsonStr = executeJsonWithPoolOrFirebase(
                                        promptText = unit.promptText,
                                        images = inlineImages,
                                        rawBitmapsForFirebase = fbBitmaps,
                                        restSchema = AiSchemasAndParsers.restOutlineSchema(),
                                        firebaseSchema = AiSchemasAndParsers.outlineSchema,
                                        onLog = { msg ->
                                            onProgress(
                                                AnalysisProgressUpdate(
                                                    stage = "پردازش ${unit.label}",
                                                    completedUnits = completedCounter.get(),
                                                    totalUnits = units.size,
                                                    currentModel = apiKeyPool.executionConfig.value.primaryModel,
                                                    currentPageLabel = unit.label,
                                                    logMessage = msg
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
                                            currentModel = apiKeyPool.executionConfig.value.primaryModel,
                                            currentPageLabel = unit.label,
                                            logMessage = "صفحه/بخش ذخیره شد: ${unit.label} ($doneNow/${units.size})"
                                        )
                                    )
                                } finally {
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
                currentModel = apiKeyPool.executionConfig.value.primaryModel,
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
            executeViaKeyPool(onLog = {}) { apiKey, _, timeoutMs ->
                try {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_PRIMARY_MODEL, prompt, timeoutMs = timeoutMs.coerceAtLeast(50_000))
                } catch (e: GeminiHttpException) {
                    if (e.statusCode == 404) {
                        restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_FALLBACK_MODEL, prompt, timeoutMs = timeoutMs.coerceAtLeast(50_000))
                    } else throw e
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
            executeViaKeyPool(onLog = {}) { apiKey, _, timeoutMs ->
                try {
                    restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_PRIMARY_MODEL, prompt, inline, timeoutMs = timeoutMs.coerceAtLeast(50_000))
                } catch (e: GeminiHttpException) {
                    if (e.statusCode == 404) {
                        restClient.generateImage(apiKey, GeminiModelCatalog.IMAGE_FALLBACK_MODEL, prompt, inline, timeoutMs = timeoutMs.coerceAtLeast(50_000))
                    } else throw e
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
