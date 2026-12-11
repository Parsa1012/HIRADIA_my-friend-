package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "ScientificAiEngine"
private const val PRIMARY_TIMEOUT_MS = 30_000L
private const val FALLBACK_TIMEOUT_MS = 40_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private const val REST_PRIMARY_MODEL = "gemini-2.5-flash"
private const val REST_FALLBACK_MODEL = "gemini-2.5-flash-lite"
private const val REST_IMAGE_PRIMARY_MODEL = "gemini-3.1-flash-image"
private const val REST_IMAGE_FALLBACK_MODEL = "gemini-2.5-flash-image"

data class AnalysisProgressUpdate(
    val stage: String,
    val completedUnits: Int,
    val totalUnits: Int,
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
            modelName = "gemini-nano-banana-2.1",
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

    /**
     * Executes an AI JSON call using the Multi-API Key Pool first (zero Firebase dependency),
     * with automatic 429/Quota cooldown, key rotation, and optional Firebase AI Logic fallback.
     */
    private suspend fun executeJsonWithPoolOrFirebase(
        promptText: String,
        images: List<GeminiRestClient.InlineImage> = emptyList(),
        rawBitmapsForFirebase: List<Bitmap> = emptyList(),
        restSchema: JSONObject,
        firebaseSchema: Schema,
        onLog: (String) -> Unit = {}
    ): String {
        if (apiKeyPool.hasAnyEnabledKey()) {
            return executeViaKeyPool(onLog) { apiKey, modelName ->
                restClient.generateJson(
                    apiKey = apiKey,
                    modelName = modelName,
                    promptText = promptText,
                    images = images,
                    responseSchemaJson = restSchema
                )
            }
        }

        if (!isFirebaseReady(context)) {
            error(
                "هیچ کلید API فعالی در استخر تنظیم نشده و Firebase هم در دسترس نیست. لطفاً در بخش تنظیمات حداقل یک کلید Gemini API اضافه کنید."
            )
        }

        onLog("استفاده از مسیر پشتیبان Firebase AI Logic (کلید API محلی ثبت نشده است)")
        val primary = firebaseStructuredModel(firebaseSchema, "gemini-4-hydrogen", ThinkingLevel.LOW)
        val fallback = firebaseStructuredModel(firebaseSchema, "gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
        val promptContent: Content = content {
            text(promptText)
            rawBitmapsForFirebase.forEach { image(it) }
        }
        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                buildString {
                    primary.generateContentStream(promptContent).collect { append(it.text.orEmpty()) }
                }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            onLog("مدل اصلی Firebase با تاخیر مواجه شد؛ سوییچ به مدل سریع‌تر...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString {
                    fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFirebaseFailure(e)) throw e
            onLog("خطای موقت Firebase؛ سوییچ به مدل پشتیبان...")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                buildString {
                    fallback.generateContentStream(promptContent).collect { append(it.text.orEmpty()) }
                }
            }
        }
    }

    private suspend fun <T> executeViaKeyPool(
        onLog: (String) -> Unit,
        block: suspend (apiKey: String, modelName: String) -> T
    ): T {
        val triedInvalidOrFailed = mutableSetOf<String>()
        var lastException: Exception? = null
        val maxAttempts = (apiKeyPool.currentSummary().enabledCount * 2).coerceIn(3, 12)
        var modelName = REST_PRIMARY_MODEL

        for (attempt in 1..maxAttempts) {
            currentCoroutineContext().ensureActive()
            var keyEntry = apiKeyPool.acquireKey(excludedIds = triedInvalidOrFailed)
            if (keyEntry == null) {
                val waitMs = apiKeyPool.earliestCooldownRemainingMs()
                if (waitMs in 1L..15_000L) {
                    val waitSec = ((waitMs + 999L) / 1000L)
                    onLog("همه کلیدها در خنک‌سازی هستند؛ انتظار ${waitSec}s تا آزاد شدن کلید بعدی...")
                    delay(waitMs + 250L)
                    triedInvalidOrFailed.clear()
                    keyEntry = apiKeyPool.acquireKey()
                }
            }

            if (keyEntry == null) {
                val summary = apiKeyPool.currentSummary()
                val msg = "هیچ کلید آماده در استخر وجود ندارد (کل: ${summary.totalCount}، خنک‌سازی: ${summary.cooldownCount}، نامعتبر: ${summary.invalidCount})."
                throw IllegalStateException(lastException?.message ?: msg, lastException)
            }

            try {
                val result = block(keyEntry.apiKey, modelName)
                apiKeyPool.markSuccess(keyEntry.id)
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiHttpException) {
                lastException = e
                when (e.statusCode) {
                    429 -> {
                        val cdMs = (e.retryAfterMs ?: 45_000L).coerceIn(15_000L, 120_000L)
                        apiKeyPool.markCooldown(keyEntry.id, cdMs, e.message)
                        triedInvalidOrFailed += keyEntry.id
                        onLog("${keyEntry.label} (${keyEntry.maskedKey()}) محدودیت نرخ 429 گرفت ← خنک‌سازی ${cdMs / 1000}s و چرخش به کلید بعدی")
                    }
                    401, 403 -> {
                        apiKeyPool.markInvalid(keyEntry.id, e.message)
                        triedInvalidOrFailed += keyEntry.id
                        onLog("${keyEntry.label} (${keyEntry.maskedKey()}) نامعتبر یا غیرمجاز بود (${e.statusCode}) ← علامت‌گذاری و جابه‌جایی به کلید بعدی")
                    }
                    404 -> {
                        if (modelName != REST_FALLBACK_MODEL) {
                            modelName = REST_FALLBACK_MODEL
                            onLog("سوییچ به مدل جایگزین $modelName برای ${keyEntry.label}")
                        } else {
                            triedInvalidOrFailed += keyEntry.id
                        }
                    }
                    503, 504 -> {
                        apiKeyPool.markCooldown(keyEntry.id, 15_000L, e.message)
                        triedInvalidOrFailed += keyEntry.id
                        onLog("${keyEntry.label} خطای موقت سرور (${e.statusCode}) داشت ← انتقال به کلید بعدی")
                        delay(500L * attempt.coerceAtMost(4))
                    }
                    else -> {
                        triedInvalidOrFailed += keyEntry.id
                        onLog("خطا در ${keyEntry.label}: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                lastException = e
                triedInvalidOrFailed += keyEntry.id
                onLog("خطای شبکه در ${keyEntry.label} (${keyEntry.maskedKey()}): ${e.localizedMessage ?: "Timeout"}")
                delay(400L)
            }
        }
        throw lastException ?: IllegalStateException("All API keys in pool failed to complete the request.")
    }

    suspend fun analyzeDocuments(
        docs: List<UploadedDocItem>,
        outputLanguage: DeckLanguage,
        onProgress: (AnalysisProgressUpdate) -> Unit = {}
    ): ScientificOutline = withContext(Dispatchers.IO) {
        val units = buildAnalysisUnits(docs, outputLanguage)
        val poolSummary = apiKeyPool.currentSummary()
        val usingPool = apiKeyPool.hasAnyEnabledKey()

        if (!usingPool && !isFirebaseReady(context)) {
            error("هیچ کلید API فعالی در استخر تنظیم نشده است. لطفاً در صفحه تنظیمات (یا نوار بالای همین صفحه) حداقل یک کلید Gemini API وارد و فعال کنید.")
        }

        val concurrency = if (usingPool) {
            apiKeyPool.activeConcurrencyLimit().coerceIn(1, units.size.coerceAtLeast(1))
        } else 1

        onProgress(
            AnalysisProgressUpdate(
                stage = if (units.size > 1) "بهینه‌سازی تصاویر و آماده‌سازی ${units.size} بخش موازی" else "در حال آماده‌سازی سند برای تحلیل علمی",
                completedUnits = 0,
                totalUnits = units.size,
                logMessage = if (usingPool) {
                    "شروع تحلیل با ${poolSummary.readyCount} کلید فعال و هم‌زمانی $concurrency کارگر (${units.size} بخش/صفحه)"
                } else {
                    "شروع تحلیل تکی با مسیر پشتیبان Firebase"
                }
            )
        )

        val semaphore = Semaphore(concurrency)
        val completedCounter = AtomicInteger(0)

        val partialResults: List<ScientificOutline> = coroutineScope {
            units.map { unit ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val inlineImages = mutableListOf<GeminiRestClient.InlineImage>()
                        val fbBitmaps = mutableListOf<Bitmap>()

                        try {
                            if (unit.imagePath != null) {
                                if (usingPool) {
                                    val opt = documentProcessor.optimizeImageForUploadBytes(unit.imagePath, maxDim = 1024, maxBytes = 210_000)
                                    if (opt != null) {
                                        inlineImages += GeminiRestClient.InlineImage("image/jpeg", opt.bytes)
                                        val origKb = (opt.originalSizeBytes / 1024L).coerceAtLeast(1L)
                                        val optKb = (opt.optimizedSizeBytes / 1024L).coerceAtLeast(1L)
                                        onProgress(
                                            AnalysisProgressUpdate(
                                                stage = "در حال تحلیل موازی (${completedCounter.get()}/${units.size})",
                                                completedUnits = completedCounter.get(),
                                                totalUnits = units.size,
                                                logMessage = "${unit.label}: بهینه‌سازی تصویر ($origKb KB ← $optKb KB) و ارسال..."
                                            )
                                        )
                                    }
                                } else {
                                    documentProcessor.loadScaledBitmap(unit.imagePath, 960)?.let { bmp ->
                                        fbBitmaps += bmp
                                    }
                                }
                            }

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
                                            logMessage = msg
                                        )
                                    )
                                }
                            )

                            val doneNow = completedCounter.incrementAndGet()
                            onProgress(
                                AnalysisProgressUpdate(
                                    stage = "در حال دریافت نتایج (${doneNow}/${units.size})",
                                    completedUnits = doneNow,
                                    totalUnits = units.size,
                                    logMessage = "تکمیل ${unit.label} ($doneNow از ${units.size})"
                                )
                            )
                            AiSchemasAndParsers.parseOutlineJson(jsonStr)
                        } finally {
                            fbBitmaps.forEach { it.recycle() }
                        }
                    }
                }
            }.awaitAll()
        }

        val fallbackTitle = docs.firstOrNull()?.name?.substringBeforeLast('.').orEmpty().ifBlank { "Academic Document" }
        val merged = AiSchemasAndParsers.mergePartialOutlines(partialResults, fallbackTitle)
        onProgress(
            AnalysisProgressUpdate(
                stage = "تکمیل استخراج ساختار علمی",
                completedUnits = units.size,
                totalUnits = units.size,
                logMessage = "تحلیل کامل شد: ${merged.sections.size} سرفصل و ${merged.terminology.size} اصطلاح تخصصی استخراج گردید."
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
                val pages = doc.pageImagePaths.take(16)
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
                        label = "${doc.name.take(18)} • ص ${pageIdx + 1}",
                        promptText = prompt,
                        imagePath = imgPath
                    )
                }
            } else {
                // Text-only or single-request chunked path
                val chunks = doc.extractedText.ifBlank { "Document ${doc.name}" }.chunked(9000).take(4)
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
                        label = "${doc.name.take(18)} • بخش ${cIdx + 1}",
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
            else -> (activeSections.size + 4).coerceIn(6, 16)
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
            outline.terminology.take(25).forEach { t ->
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
            executeViaKeyPool(onLog = {}) { apiKey, _ ->
                try {
                    restClient.generateImage(apiKey, REST_IMAGE_PRIMARY_MODEL, prompt)
                } catch (e: GeminiHttpException) {
                    if (e.statusCode == 404) {
                        restClient.generateImage(apiKey, REST_IMAGE_FALLBACK_MODEL, prompt)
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
            executeViaKeyPool(onLog = {}) { apiKey, _ ->
                try {
                    restClient.generateImage(apiKey, REST_IMAGE_PRIMARY_MODEL, prompt, inline)
                } catch (e: GeminiHttpException) {
                    if (e.statusCode == 404) {
                        restClient.generateImage(apiKey, REST_IMAGE_FALLBACK_MODEL, prompt, inline)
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
