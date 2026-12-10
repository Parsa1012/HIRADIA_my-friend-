package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.model.DeckLanguage
import com.example.model.IssueSeverity
import com.example.model.OutlineSection
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.QualityIssue
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.model.UploadedDocItem
import com.example.processing.DocumentProcessor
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "ScientificAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

class ScientificAiEngine(
    private val context: Context,
    private val documentProcessor: DocumentProcessor
) {
    private val transientHttpRegex = Regex("\\b(?:429|503|504)\\b")
    private val nonTransientHttpRegex = Regex("\\b(?:400|401|403)\\b")
    private val transientPhrases = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded"
    )

    private fun imageOutputDir(): File {
        val dir = File(context.filesDir, "images")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private val outlineSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "mainSubject" to Schema.string("Primary scientific subject of the source material"),
                "detectedDiscipline" to Schema.string("Academic discipline e.g. Botany, Cell Biology, Organic Chemistry"),
                "summary" to Schema.string("Concise academic overview faithful to source"),
                "learningObjectives" to Schema.array(Schema.string()),
                "visualElementsDetected" to Schema.array(Schema.string()),
                "sourceReferences" to Schema.array(Schema.string()),
                "terminology" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "persian" to Schema.string(),
                            "english" to Schema.string(),
                            "latin" to Schema.string(),
                            "definition" to Schema.string()
                        )
                    )
                ),
                "sections" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(),
                            "subtitle" to Schema.string(),
                            "pageRef" to Schema.string(),
                            "keyConcepts" to Schema.array(Schema.string()),
                            "processes" to Schema.array(Schema.string()),
                            "equationsOrTables" to Schema.array(Schema.string()),
                            "visualCue" to Schema.string(),
                            "isUncertain" to Schema.boolean(),
                            "uncertaintyNote" to Schema.string()
                        )
                    )
                )
            )
        )
    }

    private val deckSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "slides" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "layoutType" to Schema.enumeration(
                                values = SlideLayoutType.entries.map { it.name },
                                description = "Best academic slide layout"
                            ),
                            "title" to Schema.string(),
                            "subtitle" to Schema.string(),
                            "bullets" to Schema.array(Schema.string()),
                            "bodyParagraph" to Schema.string(),
                            "processSteps" to Schema.array(Schema.string()),
                            "tableHeaders" to Schema.array(Schema.string()),
                            "tableRows" to Schema.array(Schema.array(Schema.string())),
                            "sourcePageRef" to Schema.string(),
                            "imagePrompt" to Schema.string("Accurate scientific illustration description if needed, else empty"),
                            "imageCaption" to Schema.string(),
                            "speakerNotes" to Schema.string(),
                            "bilingualTerms" to Schema.array(
                                Schema.obj(
                                    properties = mapOf(
                                        "persian" to Schema.string(),
                                        "english" to Schema.string(),
                                        "latin" to Schema.string(),
                                        "definition" to Schema.string()
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
    }

    private val singleSlideSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "layoutType" to Schema.enumeration(values = SlideLayoutType.entries.map { it.name }),
                "title" to Schema.string(),
                "subtitle" to Schema.string(),
                "bullets" to Schema.array(Schema.string()),
                "bodyParagraph" to Schema.string(),
                "processSteps" to Schema.array(Schema.string()),
                "tableHeaders" to Schema.array(Schema.string()),
                "tableRows" to Schema.array(Schema.array(Schema.string())),
                "sourcePageRef" to Schema.string(),
                "imagePrompt" to Schema.string(),
                "imageCaption" to Schema.string(),
                "speakerNotes" to Schema.string()
            )
        )
    }

    private val qcSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(),
                "issues" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "slideIndex" to Schema.integer("0-based slide index"),
                            "severity" to Schema.enumeration(listOf("CRITICAL", "WARNING", "SUGGESTION")),
                            "category" to Schema.string(),
                            "message" to Schema.string(),
                            "recommendation" to Schema.string(),
                            "sourcePageRef" to Schema.string()
                        )
                    )
                )
            )
        )
    }

    private fun structuredModel(schema: Schema, modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryOutlineModel by lazy { structuredModel(outlineSchema, "gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackOutlineModel by lazy { structuredModel(outlineSchema, "gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private val primaryDeckModel by lazy { structuredModel(deckSchema, "gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackDeckModel by lazy { structuredModel(deckSchema, "gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private val primarySingleSlideModel by lazy { structuredModel(singleSlideSchema, "gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackSingleSlideModel by lazy { structuredModel(singleSlideSchema, "gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private val primaryQcModel by lazy { structuredModel(qcSchema, "gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackQcModel by lazy { structuredModel(qcSchema, "gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private val imageGenerationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || nonTransientHttpRegex.containsMatchIn(msg)) return false
            return transientHttpRegex.containsMatchIn(msg) || transientPhrases.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun analyzeDocuments(
        docs: List<UploadedDocItem>,
        outputLanguage: DeckLanguage
    ): ScientificOutline = withContext(Dispatchers.IO) {
        val loadedBitmaps = mutableListOf<Bitmap>()
        try {
            val promptContent = content {
                text(
                    buildString {
                        appendLine("You are HIRADIA Scientific Document Analyzer.")
                        appendLine("CRITICAL SCIENTIFIC ACCURACY RULES:")
                        appendLine("1. Never invent scientific facts, references, organs, or numbers.")
                        appendLine("2. Preserve scientific names, Latin terminology, chemical/math formulas, units, and classifications verbatim.")
                        appendLine("3. Mark unclear or low-contrast scanned passages with isUncertain=true and explain in uncertaintyNote.")
                        appendLine("4. Preserve page numbers and source references in pageRef.")
                        appendLine("5. Do NOT discard diagrams, tables, or key equations.")
                        appendLine("Output language preference: ${outputLanguage.name} (provide Persian explanations when Persian or Bilingual, always keep English + Latin terms).")
                        appendLine()
                        docs.forEachIndexed { idx, d ->
                            appendLine("=== SOURCE DOCUMENT ${idx + 1}: ${d.name} (${d.format.label}, ${d.pageCount} pages) ===")
                            appendLine(d.extractedText.take(14000))
                            if (d.qualityWarning != null) {
                                appendLine("Quality warning: ${d.qualityWarning}")
                            }
                        }
                    }
                )
                // Attach up to 5 key page/diagram images under memory/payload budget
                docs.flatMap { it.pageImagePaths }.take(5).forEach { path ->
                    documentProcessor.loadScaledBitmap(path, 960)?.let { bmp ->
                        loadedBitmaps += bmp
                        image(bmp)
                    }
                }
            }

            val jsonStr = runWithFallback(primaryOutlineModel, fallbackOutlineModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }

            if (jsonStr.isBlank()) error("Gemini returned an empty scientific outline.")
            parseOutlineJson(jsonStr)
        } finally {
            loadedBitmaps.forEach { it.recycle() }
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
            appendLine("- For diagram-heavy sections, populate imagePrompt (botanical/scientific diagram description with clean background and biological accuracy) and imageCaption.")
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

        val jsonStr = runWithFallback(primaryDeckModel, fallbackDeckModel) { model ->
            val sb = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }

        if (jsonStr.isBlank()) error("Gemini returned an empty slide deck.")
        val rawSlides = parseDeckJson(jsonStr)
        val sourceImages = docs.flatMap { it.pageImagePaths }

        // Attach matching source images as originalImagePath for comparison / preservation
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

        val jsonStr = runWithFallback(primarySingleSlideModel, fallbackSingleSlideModel) { model ->
            val sb = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
        if (jsonStr.isBlank()) error("Gemini returned empty content while regenerating slide.")
        val obj = JSONObject(jsonStr)
        parseSingleSlideObject(obj, slide.index).copy(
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

        val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = imageGenerationModel.generateContent(prompt)
            response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()?.image
        } ?: error("Image model did not return a generated illustration.")

        saveBitmapToFiles(bitmap, "ai_sci")
    }

    suspend fun enhanceOrRecreateDiagram(
        originalPath: String,
        slideTitle: String,
        caption: String,
        deckLanguage: DeckLanguage
    ): String = withContext(Dispatchers.IO) {
        val originalBmp = documentProcessor.loadScaledBitmap(originalPath, 1024)
            ?: error("Original source image could not be loaded.")
        try {
            val labelHint = if (deckLanguage == DeckLanguage.ENGLISH) "English labels" else "clear Persian/English scientific labels"
            val promptContent: Content = content {
                image(originalBmp)
                text(
                    "Recreate and clarify this scientific educational diagram for '$slideTitle' ($caption). " +
                        "Strictly preserve every biological/scientific structure, directional arrow, spatial relationship, and sequence from the original image. " +
                        "Do NOT invent new organs, cells, or reversed labels. Clean white background, crisp lines, $labelHint."
                )
            }
            val resultBitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = imageGenerationModel.generateContent(promptContent)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            } ?: error("Image model could not reconstruct this diagram.")

            saveBitmapToFiles(resultBitmap, "ai_enh")
        } finally {
            originalBmp.recycle()
        }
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
                    message = "Slide ${idx + 1} ('${s.title}') may be overcrowded (${s.bullets.size} bullets, ${s.bodyParagraph.length} chars).",
                    recommendation = "Split across two slides or tighten phrasing to prevent overflow in PPTX/PDF.",
                    sourcePageRef = s.sourcePageRef
                )
            }
            if (idx > 0 && s.layoutType != SlideLayoutType.SUMMARY_TAKEAWAYS &&
                s.layoutType != SlideLayoutType.GLOSSARY_REFERENCES &&
                s.sourcePageRef.isBlank()
            ) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.SUGGESTION,
                    category = "Source Traceability",
                    message = "Slide ${idx + 1} ('${s.title}') has no source page reference.",
                    recommendation = "Attach the original textbook page or slide number.",
                    sourcePageRef = ""
                )
            }
            if (s.imagePath != null && s.imageCaption.isBlank()) {
                deterministicIssues += QualityIssue(
                    slideIndex = idx,
                    severity = IssueSeverity.WARNING,
                    category = "Missing Figure Caption",
                    message = "Slide ${idx + 1} includes a visual figure without a scientific caption.",
                    recommendation = "Add an explanatory caption noting whether the visual is original or AI-illustrated.",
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

        val aiReport = runWithFallback(primaryQcModel, fallbackQcModel) { model ->
            val sb = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }

        val parsedAi = if (aiReport.isNotBlank()) parseQcJson(aiReport) else QualityControlReport()
        QualityControlReport(
            checkedAt = System.currentTimeMillis(),
            summary = parsedAi.summary.ifBlank {
                "Checked ${slides.size} slides against source material."
            },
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

    private fun parseOutlineJson(raw: String): ScientificOutline {
        val obj = JSONObject(raw)
        val sectionsArr = obj.optJSONArray("sections") ?: JSONArray()
        val sections = (0 until sectionsArr.length()).map { i ->
            val s = sectionsArr.getJSONObject(i)
            OutlineSection(
                title = s.optString("title"),
                subtitle = s.optString("subtitle"),
                pageRef = s.optString("pageRef"),
                keyConcepts = s.optJSONArray("keyConcepts").toStringList(),
                processes = s.optJSONArray("processes").toStringList(),
                equationsOrTables = s.optJSONArray("equationsOrTables").toStringList(),
                visualCue = s.optString("visualCue"),
                isUncertain = s.optBoolean("isUncertain", false),
                uncertaintyNote = s.optString("uncertaintyNote")
            )
        }
        return ScientificOutline(
            mainSubject = obj.optString("mainSubject"),
            detectedDiscipline = obj.optString("detectedDiscipline"),
            summary = obj.optString("summary"),
            learningObjectives = obj.optJSONArray("learningObjectives").toStringList(),
            sections = sections,
            terminology = parseTerms(obj.optJSONArray("terminology")),
            visualElementsDetected = obj.optJSONArray("visualElementsDetected").toStringList(),
            sourceReferences = obj.optJSONArray("sourceReferences").toStringList()
        )
    }

    private fun parseDeckJson(raw: String): List<SlideItem> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("slides") ?: JSONArray()
        return (0 until arr.length()).map { idx ->
            parseSingleSlideObject(arr.getJSONObject(idx), idx)
        }
    }

    private fun parseSingleSlideObject(obj: JSONObject, idx: Int): SlideItem {
        val layout = runCatching {
            SlideLayoutType.valueOf(obj.optString("layoutType"))
        }.getOrDefault(SlideLayoutType.CONCEPT_EXPLANATION)

        val rowsArr = obj.optJSONArray("tableRows") ?: JSONArray()
        val rows = (0 until rowsArr.length()).map { r ->
            rowsArr.optJSONArray(r).toStringList()
        }

        return SlideItem(
            index = idx,
            layoutType = layout,
            title = obj.optString("title"),
            subtitle = obj.optString("subtitle"),
            bullets = obj.optJSONArray("bullets").toStringList(),
            bodyParagraph = obj.optString("bodyParagraph"),
            processSteps = obj.optJSONArray("processSteps").toStringList(),
            tableHeaders = obj.optJSONArray("tableHeaders").toStringList(),
            tableRows = rows,
            bilingualTerms = parseTerms(obj.optJSONArray("bilingualTerms")),
            sourcePageRef = obj.optString("sourcePageRef"),
            imagePrompt = obj.optString("imagePrompt"),
            imageCaption = obj.optString("imageCaption"),
            speakerNotes = obj.optString("speakerNotes")
        )
    }

    private fun parseQcJson(raw: String): QualityControlReport {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("issues") ?: JSONArray()
        val issues = (0 until arr.length()).map { i ->
            val it = arr.getJSONObject(i)
            val sev = runCatching { IssueSeverity.valueOf(it.optString("severity")) }
                .getOrDefault(IssueSeverity.WARNING)
            QualityIssue(
                slideIndex = it.optInt("slideIndex", 0).coerceAtLeast(0),
                severity = sev,
                category = it.optString("category"),
                message = it.optString("message"),
                recommendation = it.optString("recommendation"),
                sourcePageRef = it.optString("sourcePageRef")
            )
        }
        return QualityControlReport(
            summary = obj.optString("summary"),
            issues = issues
        )
    }

    private fun parseTerms(arr: JSONArray?): List<ScientificTerm> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val t = arr.getJSONObject(i)
            ScientificTerm(
                persian = t.optString("persian"),
                english = t.optString("english"),
                latin = t.optString("latin"),
                definition = t.optString("definition")
            )
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
    }
}
