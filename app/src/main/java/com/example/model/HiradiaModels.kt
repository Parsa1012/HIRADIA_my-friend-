package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class DocFormat(val ext: String, val label: String) {
    PDF("pdf", "PDF"),
    DOCX("docx", "DOCX"),
    IMAGE("img", "IMAGE")
}

enum class PdfDocumentLayoutMode(
    val titleFa: String,
    val titleEn: String,
    val subtitleFa: String,
    val subtitleEn: String
) {
    EDITORIAL_HANDBOOK(
        titleFa = "جزوه آکادمیک و منسجم",
        titleEn = "Editorial Handbook",
        subtitleFa = "چیدمان استاندارد A4 با تیترهای سلسله‌مراتبی، نکات کلیدی، جداول و تصاویر علمی",
        subtitleEn = "Structured A4 academic layout with headings, key points, tables, and figures"
    ),
    COMPACT_EXAM_NOTES(
        titleFa = "خلاصه نکته‌محور و فشرده",
        titleEn = "Compact Exam Notes",
        subtitleFa = "تراکم بیشتر نکات امتحانی و فرمول‌ها در هر صفحه A4 برای مرور سریع",
        subtitleEn = "High-yield A4 typography packing formulas, definitions, and takeaways efficiently"
    ),
    ILLUSTRATED_REPORT(
        titleFa = "گزارش مصور علمی",
        titleEn = "Illustrated Scientific Report",
        subtitleFa = "تمرکز ویژه بر تصاویر علمی وب، دیاگرام‌های هوش مصنوعی و زیرنویس‌های تحلیلی",
        subtitleEn = "Figure-forward dossier highlighting web/AI scientific visuals and captions"
    )
}

enum class PdfCompressionLevel(
    val titleFa: String,
    val titleEn: String,
    val maxImageDim: Int,
    val jpegQuality: Int,
    val targetMaxKbPerPage: Int
) {
    AUTO_BALANCED(
        titleFa = "فشرده‌سازی خودکار و متعادل",
        titleEn = "Auto Balanced Compression",
        maxImageDim = 1280,
        jpegQuality = 78,
        targetMaxKbPerPage = 230
    ),
    HIGH_COMPRESSION(
        titleFa = "فشرده‌سازی بالا (حداقل حجم)",
        titleEn = "High Compression (Smallest File)",
        maxImageDim = 960,
        jpegQuality = 62,
        targetMaxKbPerPage = 130
    ),
    LIGHT_HIGH_QUALITY(
        titleFa = "کیفیت چاپ (فشرده‌سازی سبک)",
        titleEn = "Print Quality (Light Compression)",
        maxImageDim = 1600,
        jpegQuality = 88,
        targetMaxKbPerPage = 420
    )
}

enum class ContentLevel(val titleFa: String, val titleEn: String) {
    CONCISE("خلاصه", "Concise"),
    STANDARD("استاندارد", "Standard"),
    DETAILED("تشریحی و دقیق", "Detailed"),
    VERY_DETAILED("بسیار جامع", "Very Detailed")
}

enum class WritingStyle(val titleFa: String, val titleEn: String) {
    ACADEMIC("دانشگاهی رسمی", "Academic"),
    EDUCATIONAL("آموزشی تشریحی", "Educational"),
    CONCISE_NOTES("نکته‌محور و فشرده", "Concise Study Notes"),
    EXAM_ORIENTED("آمادگی امتحان", "Exam-Oriented")
}

enum class PresentationStyle(
    val titleFa: String,
    val titleEn: String,
    val primaryHex: String,
    val bgHex: String,
    val accentHex: String,
    val textHex: String
) {
    BOTANICAL_GREEN("سبز گیاه‌شناسی", "Botanical Green", "#1B3C2B", "#FBF8F1", "#C9A24D", "#15201A"),
    MINIMAL_ACADEMIC("آکادمیک مینیمال", "Minimal Academic", "#23322D", "#FFFFFF", "#8E6E24", "#18221D"),
    MODERN_SCIENTIFIC("علمی مدرن", "Modern Scientific", "#0F4C5C", "#F4F8F9", "#E09F3E", "#102A33"),
    TEXTBOOK_STYLE("سبک کتاب درسی", "Textbook Style", "#2D5A43", "#F6F2E9", "#B58328", "#1F2622"),
    DARK_SCIENTIFIC("علمی تیره", "Dark Scientific", "#4E9A74", "#121E18", "#D9B45A", "#F2EDE2"),
    WHITE_CLEAN("سفید و تمیز", "White & Clean", "#1B3C2B", "#FFFFFF", "#2D5A43", "#1A1F1C")
}

enum class ImageStrategy(val titleFa: String, val titleEn: String) {
    WEB_AND_AI_HYBRID("ترکیب هوشمند تصاویر وب و هوش مصنوعی", "Web Photos + AI Illustrations"),
    WEB_IMAGES_ONLY("جستجو و دریافت تصاویر علمی از وب", "Web Scientific Photos Only"),
    AI_GENERATED_ONLY("تولید تصویرسازی علمی با هوش مصنوعی", "AI Illustrations Only"),
    IMPROVE_EXISTING("بازسازی و بهبود تصاویر منبع", "Enhance Source Figures"),
    PRESERVE_ORIGINAL("حفظ تصاویر استخراج‌شده سند", "Preserve Original Images")
}

enum class ImageSourceType(val titleFa: String, val titleEn: String) {
    NONE("بدون تصویر", "None"),
    WEB_FETCHED("تصویر علمی وب", "Web Scientific Photo"),
    AI_GENERATED("تصویرسازی هوش مصنوعی", "AI Illustration"),
    SCIENTIFIC_SCHEMATIC("نمودار علمی برداری", "Scientific Schematic"),
    SOURCE_DOC("برگرفته از فایل منبع", "From Source Document")
}

enum class DeckLanguage(val titleFa: String, val titleEn: String) {
    PERSIAN("فارسی علمی (RTL)", "Persian (RTL)"),
    ENGLISH("انگلیسی آکادمیک (LTR)", "English (LTR)"),
    BILINGUAL_PERSIAN_ENGLISH("فارسی با اصطلاحات انگلیسی و لاتین", "Persian + English/Latin Terms")
}

enum class PdfSectionLayout(val titleFa: String, val titleEn: String) {
    TITLE_COVER("جلد و معرفی پژوهش", "Cover & Overview"),
    OBJECTIVES("اهداف یادگیری", "Learning Objectives"),
    CONCEPT_EXPLANATION("شرح و تبیین علمی", "Concept Explanation"),
    PROCESS_STEPS("مراحل و مکانیسم", "Process & Mechanism"),
    COMPARISON_TABLE("جدول مقایسه‌ای", "Comparison Table"),
    DIAGRAM_FOCUS("تمرکز بر تصویر و دیاگرام", "Figure & Diagram Focus"),
    SUMMARY_TAKEAWAYS("جمع‌بندی نکات کلیدی", "Key Takeaways"),
    GLOSSARY_REFERENCES("واژه‌نامه و منابع", "Glossary & References")
}

enum class IssueSeverity {
    CRITICAL,
    WARNING,
    SUGGESTION
}

enum class StudyProfile(
    val titleFa: String,
    val titleEn: String,
    val badgeFa: String,
    val badgeEn: String,
    val subtitleFa: String,
    val subtitleEn: String,
    val contentLevel: ContentLevel,
    val writingStyle: WritingStyle,
    val pdfLayoutMode: PdfDocumentLayoutMode,
    val imageStrategy: ImageStrategy,
    val compressionLevel: PdfCompressionLevel,
    val recommendedModel: String,
    val highSpeedMode: Boolean
) {
    FAST_EXAM_CRAM(
        titleFa = "مرور سریع شب امتحان",
        titleEn = "Fast Exam Cram",
        badgeFa = "سریع و فشرده",
        badgeEn = "Fast & Compact",
        subtitleFa = "نکات امتحانی، فرمول‌های کلیدی، فشرده‌سازی بالا و مدل سریع جمنای",
        subtitleEn = "High-yield exam takeaways, key formulas, max compression & fast Gemini model",
        contentLevel = ContentLevel.CONCISE,
        writingStyle = WritingStyle.EXAM_ORIENTED,
        pdfLayoutMode = PdfDocumentLayoutMode.COMPACT_EXAM_NOTES,
        imageStrategy = ImageStrategy.WEB_IMAGES_ONLY,
        compressionLevel = PdfCompressionLevel.HIGH_COMPRESSION,
        recommendedModel = "gemini-3.5-flash-lite",
        highSpeedMode = true
    ),
    DEEP_LECTURE_NOTES(
        titleFa = "جزوه عمیق و کامل درسی",
        titleEn = "Deep Lecture Notes",
        badgeFa = "جامع آکادمیک",
        badgeEn = "Deep Academic",
        subtitleFa = "تبیین دقیق دانشگاهی، واژه‌نامه دوزبانه، جداول و کیفیت متعادل",
        subtitleEn = "In-depth lecture coverage, bilingual glossary, tables & balanced A4 layout",
        contentLevel = ContentLevel.DETAILED,
        writingStyle = WritingStyle.ACADEMIC,
        pdfLayoutMode = PdfDocumentLayoutMode.EDITORIAL_HANDBOOK,
        imageStrategy = ImageStrategy.WEB_AND_AI_HYBRID,
        compressionLevel = PdfCompressionLevel.AUTO_BALANCED,
        recommendedModel = "gemini-3.8-flash",
        highSpeedMode = false
    ),
    VISUAL_DIAGRAM_SHEET(
        titleFa = "گزارش مصور و دیاگرام‌محور",
        titleEn = "Visual Diagram Sheet",
        badgeFa = "مصور و تشریحی",
        badgeEn = "Visual Diagrams",
        subtitleFa = "تمرکز بر نمودارهای علمی وب، تصویرسازی AI و زیرنویس تحلیلی با کیفیت چاپ",
        subtitleEn = "Diagram-first scientific pages pairing Wikimedia visuals & AI figures at print clarity",
        contentLevel = ContentLevel.STANDARD,
        writingStyle = WritingStyle.EDUCATIONAL,
        pdfLayoutMode = PdfDocumentLayoutMode.ILLUSTRATED_REPORT,
        imageStrategy = ImageStrategy.WEB_AND_AI_HYBRID,
        compressionLevel = PdfCompressionLevel.LIGHT_HIGH_QUALITY,
        recommendedModel = "gemini-3-flash-preview",
        highSpeedMode = false
    )
}

enum class PipelineStage(val stepIndex: Int) {
    IDLE(0),
    EXTRACTING_OUTLINE(1),
    GENERATING_SECTIONS(2),
    FETCHING_DIAGRAMS(3),
    BUILDING_PDF(4),
    COMPLETED(5),
    FAILED(0),
    CANCELLED(0)
}

data class PipelineLiveState(
    val stage: PipelineStage = PipelineStage.IDLE,
    val currentUnit: Int = 0,
    val totalUnits: Int = 0,
    val stageFraction: Float = 0f,
    val headline: String = "",
    val detail: String = "",
    val estimatedRemainingSec: Int? = null,
    val startedAtMs: Long = 0L,
    val isPaused: Boolean = false
) {
    val isActive: Boolean
        get() = stage == PipelineStage.EXTRACTING_OUTLINE ||
            stage == PipelineStage.GENERATING_SECTIONS ||
            stage == PipelineStage.FETCHING_DIAGRAMS ||
            stage == PipelineStage.BUILDING_PDF

    val overallProgress: Float
        get() = when (stage) {
            PipelineStage.IDLE, PipelineStage.FAILED, PipelineStage.CANCELLED -> 0f
            PipelineStage.COMPLETED -> 1f
            PipelineStage.EXTRACTING_OUTLINE -> 0.05f + 0.25f * stageFraction.coerceIn(0f, 1f)
            PipelineStage.GENERATING_SECTIONS -> 0.30f + 0.35f * stageFraction.coerceIn(0f, 1f)
            PipelineStage.FETCHING_DIAGRAMS -> 0.65f + 0.20f * stageFraction.coerceIn(0f, 1f)
            PipelineStage.BUILDING_PDF -> 0.85f + 0.15f * stageFraction.coerceIn(0f, 1f)
        }.coerceIn(0f, 1f)
}

enum class PdfJobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class PdfQueueJob(
    val id: String = UUID.randomUUID().toString(),
    val projectId: String,
    val projectTitle: String,
    val layoutMode: PdfDocumentLayoutMode,
    val compressionLevel: PdfCompressionLevel,
    val status: PdfJobStatus = PdfJobStatus.QUEUED,
    val progressPercent: Int = 0,
    val stageLabel: String = "",
    val outputFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val compressionSavedPercent: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

object BidiUtils {
    private const val LRI = "\u2066"
    private const val PDI = "\u2069"
    private val latinTokenRegex = Regex("""(gemini-[a-zA-Z0-9._-]+|v\d+(?:\.\d+)+|p\.\s*\d+(?:[–\-,\s]+\d+)*|[A-Za-z][A-Za-z0-9_.\-+/]{2,})""")

    fun isolateLtr(text: String): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        return if (clean.startsWith(LRI) && clean.endsWith(PDI)) clean else "$LRI$clean$PDI"
    }

    fun formatMixedForRtl(text: String): String {
        if (text.isBlank()) return text
        return latinTokenRegex.replace(text) { m -> isolateLtr(m.value) }
    }

    fun formatPageBadge(pageRef: String, isFa: Boolean): String {
        val cleaned = pageRef.trim()
            .removePrefix("p.")
            .removePrefix("P.")
            .removePrefix("ص.")
            .removePrefix("ص")
            .trim()
        if (cleaned.isBlank()) return ""
        return if (isFa) "ص ${isolateLtr(cleaned)}" else isolateLtr("p. $cleaned")
    }
}

data class UploadedDocItem(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val format: DocFormat,
    val pageCount: Int,
    val extractedText: String,
    val pageSnippets: List<String> = emptyList(),
    val pageImagePaths: List<String> = emptyList(),
    val isScannedOrLowQuality: Boolean = false,
    val qualityWarning: String? = null
)

data class ScientificTerm(
    val persian: String,
    val english: String,
    val latin: String = "",
    val definition: String = ""
)

data class OutlineSection(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val subtitle: String = "",
    val pageRef: String = "",
    val keyConcepts: List<String> = emptyList(),
    val processes: List<String> = emptyList(),
    val equationsOrTables: List<String> = emptyList(),
    val visualCue: String = "",
    val isUncertain: Boolean = false,
    val uncertaintyNote: String = "",
    val included: Boolean = true
)

data class ScientificOutline(
    val mainSubject: String = "",
    val detectedDiscipline: String = "",
    val summary: String = "",
    val learningObjectives: List<String> = emptyList(),
    val sections: List<OutlineSection> = emptyList(),
    val terminology: List<ScientificTerm> = emptyList(),
    val visualElementsDetected: List<String> = emptyList(),
    val sourceReferences: List<String> = emptyList()
)

data class ProjectSettings(
    val pdfLayoutMode: PdfDocumentLayoutMode = PdfDocumentLayoutMode.EDITORIAL_HANDBOOK,
    val pdfCompressionLevel: PdfCompressionLevel = PdfCompressionLevel.AUTO_BALANCED,
    val contentLevel: ContentLevel = ContentLevel.STANDARD,
    val writingStyle: WritingStyle = WritingStyle.ACADEMIC,
    val presentationStyle: PresentationStyle = PresentationStyle.BOTANICAL_GREEN,
    val imageStrategy: ImageStrategy = ImageStrategy.WEB_AND_AI_HYBRID,
    val deckLanguage: DeckLanguage = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH,
    val studyProfile: StudyProfile? = null,
    val includeGlossary: Boolean = true,
    val includeDefinitions: Boolean = true,
    val includeComparisonTables: Boolean = true,
    val includeFlowcharts: Boolean = true,
    val includeObjectives: Boolean = true,
    val includeSummary: Boolean = true,
    val includePageNumbers: Boolean = true,
    val includeReferences: Boolean = true,
    val includeCaptions: Boolean = true,
    val includeLatinTerms: Boolean = true
)

data class PdfSectionItem(
    val id: String = UUID.randomUUID().toString(),
    val index: Int = 0,
    val layoutType: PdfSectionLayout = PdfSectionLayout.CONCEPT_EXPLANATION,
    val title: String = "",
    val subtitle: String = "",
    val bullets: List<String> = emptyList(),
    val bodyParagraph: String = "",
    val formulas: List<String> = emptyList(),
    val processSteps: List<String> = emptyList(),
    val tableHeaders: List<String> = emptyList(),
    val tableRows: List<List<String>> = emptyList(),
    val bilingualTerms: List<ScientificTerm> = emptyList(),
    val sourcePageRef: String = "",
    val imagePath: String? = null,
    val originalImagePath: String? = null,
    val webImageQuery: String = "",
    val imageSourceType: ImageSourceType = ImageSourceType.NONE,
    val imageAttribution: String = "",
    val imagePrompt: String = "",
    val imageCaption: String = "",
    val isAiGeneratedImage: Boolean = false,
    val imageWarning: String? = null,
    val textScale: Float = 1.0f,
    val customAccentHex: String? = null,
    val studyNotes: String = ""
)

data class QualityIssue(
    val id: String = UUID.randomUUID().toString(),
    val sectionIndex: Int,
    val severity: IssueSeverity,
    val category: String,
    val message: String,
    val recommendation: String,
    val sourcePageRef: String = ""
)

data class QualityControlReport(
    val checkedAt: Long = System.currentTimeMillis(),
    val summary: String = "",
    val issues: List<QualityIssue> = emptyList()
)

data class HiradiaProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "جزوه علمی جدید",
    val updatedAt: Long = System.currentTimeMillis(),
    val documents: List<UploadedDocItem> = emptyList(),
    val outline: ScientificOutline? = null,
    val settings: ProjectSettings = ProjectSettings(),
    val sections: List<PdfSectionItem> = emptyList(),
    val qcReport: QualityControlReport? = null
)

data class ExportRecord(
    val id: String = UUID.randomUUID().toString(),
    val projectId: String,
    val projectTitle: String,
    val formatLabel: String,
    val mimeType: String,
    val filePath: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val originalSizeBytes: Long = fileSizeBytes,
    val compressionSavedPercent: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

object ProjectJsonCodec {
    fun encodeProject(project: HiradiaProject): String {
        val root = JSONObject()
        root.put("id", project.id)
        root.put("title", project.title)
        root.put("updatedAt", project.updatedAt)

        val docsArr = JSONArray()
        project.documents.forEach { d ->
            docsArr.put(JSONObject().apply {
                put("id", d.id)
                put("uriString", d.uriString)
                put("name", d.name)
                put("mimeType", d.mimeType)
                put("sizeBytes", d.sizeBytes)
                put("format", d.format.name)
                put("pageCount", d.pageCount)
                put("extractedText", d.extractedText.take(45000))
                put("pageSnippets", JSONArray(d.pageSnippets))
                put("pageImagePaths", JSONArray(d.pageImagePaths))
                put("isScannedOrLowQuality", d.isScannedOrLowQuality)
                put("qualityWarning", d.qualityWarning ?: JSONObject.NULL)
            })
        }
        root.put("documents", docsArr)

        project.outline?.let { o ->
            val oJson = JSONObject().apply {
                put("mainSubject", o.mainSubject)
                put("detectedDiscipline", o.detectedDiscipline)
                put("summary", o.summary)
                put("learningObjectives", JSONArray(o.learningObjectives))
                put("visualElementsDetected", JSONArray(o.visualElementsDetected))
                put("sourceReferences", JSONArray(o.sourceReferences))
                put("sections", JSONArray().apply {
                    o.sections.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id)
                            put("title", s.title)
                            put("subtitle", s.subtitle)
                            put("pageRef", s.pageRef)
                            put("keyConcepts", JSONArray(s.keyConcepts))
                            put("processes", JSONArray(s.processes))
                            put("equationsOrTables", JSONArray(s.equationsOrTables))
                            put("visualCue", s.visualCue)
                            put("isUncertain", s.isUncertain)
                            put("uncertaintyNote", s.uncertaintyNote)
                            put("included", s.included)
                        })
                    }
                })
                put("terminology", encodeTerms(o.terminology))
            }
            root.put("outline", oJson)
        }

        val s = project.settings
        root.put("settings", JSONObject().apply {
            put("pdfLayoutMode", s.pdfLayoutMode.name)
            put("pdfCompressionLevel", s.pdfCompressionLevel.name)
            put("contentLevel", s.contentLevel.name)
            put("writingStyle", s.writingStyle.name)
            put("presentationStyle", s.presentationStyle.name)
            put("imageStrategy", s.imageStrategy.name)
            put("deckLanguage", s.deckLanguage.name)
            put("studyProfile", s.studyProfile?.name ?: JSONObject.NULL)
            put("includeGlossary", s.includeGlossary)
            put("includeDefinitions", s.includeDefinitions)
            put("includeComparisonTables", s.includeComparisonTables)
            put("includeFlowcharts", s.includeFlowcharts)
            put("includeObjectives", s.includeObjectives)
            put("includeSummary", s.includeSummary)
            put("includePageNumbers", s.includePageNumbers)
            put("includeReferences", s.includeReferences)
            put("includeCaptions", s.includeCaptions)
            put("includeLatinTerms", s.includeLatinTerms)
        })

        val sectionsArr = JSONArray()
        project.sections.forEach { sec ->
            sectionsArr.put(JSONObject().apply {
                put("id", sec.id)
                put("index", sec.index)
                put("layoutType", sec.layoutType.name)
                put("title", sec.title)
                put("subtitle", sec.subtitle)
                put("bullets", JSONArray(sec.bullets))
                put("bodyParagraph", sec.bodyParagraph)
                put("formulas", JSONArray(sec.formulas))
                put("processSteps", JSONArray(sec.processSteps))
                put("tableHeaders", JSONArray(sec.tableHeaders))
                put("tableRows", JSONArray().apply {
                    sec.tableRows.forEach { row -> put(JSONArray(row)) }
                })
                put("bilingualTerms", encodeTerms(sec.bilingualTerms))
                put("sourcePageRef", sec.sourcePageRef)
                put("imagePath", sec.imagePath ?: JSONObject.NULL)
                put("originalImagePath", sec.originalImagePath ?: JSONObject.NULL)
                put("webImageQuery", sec.webImageQuery)
                put("imageSourceType", sec.imageSourceType.name)
                put("imageAttribution", sec.imageAttribution)
                put("imagePrompt", sec.imagePrompt)
                put("imageCaption", sec.imageCaption)
                put("isAiGeneratedImage", sec.isAiGeneratedImage)
                put("imageWarning", sec.imageWarning ?: JSONObject.NULL)
                put("textScale", sec.textScale.toDouble())
                put("customAccentHex", sec.customAccentHex ?: JSONObject.NULL)
                put("studyNotes", sec.studyNotes)
            })
        }
        root.put("pdfSections", sectionsArr)

        project.qcReport?.let { qc ->
            root.put("qcReport", JSONObject().apply {
                put("checkedAt", qc.checkedAt)
                put("summary", qc.summary)
                put("issues", JSONArray().apply {
                    qc.issues.forEach { iss ->
                        put(JSONObject().apply {
                            put("id", iss.id)
                            put("sectionIndex", iss.sectionIndex)
                            put("severity", iss.severity.name)
                            put("category", iss.category)
                            put("message", iss.message)
                            put("recommendation", iss.recommendation)
                            put("sourcePageRef", iss.sourcePageRef)
                        })
                    }
                })
            })
        }

        return root.toString()
    }

    fun decodeProject(raw: String): HiradiaProject {
        val root = JSONObject(raw)
        val docs = mutableListOf<UploadedDocItem>()
        val docsArr = root.optJSONArray("documents") ?: JSONArray()
        for (i in 0 until docsArr.length()) {
            val d = docsArr.getJSONObject(i)
            val format = when (val rawFmt = d.optString("format").uppercase()) {
                "DOCX" -> DocFormat.DOCX
                "IMAGE" -> DocFormat.IMAGE
                else -> if (rawFmt == "PDF") DocFormat.PDF else DocFormat.PDF
            }
            docs += UploadedDocItem(
                id = d.optString("id", UUID.randomUUID().toString()),
                uriString = d.optString("uriString"),
                name = d.optString("name"),
                mimeType = d.optString("mimeType"),
                sizeBytes = d.optLong("sizeBytes"),
                format = format,
                pageCount = d.optInt("pageCount", 1),
                extractedText = d.optString("extractedText"),
                pageSnippets = d.optJSONArray("pageSnippets").toStringList(),
                pageImagePaths = d.optJSONArray("pageImagePaths").toStringList(),
                isScannedOrLowQuality = d.optBoolean("isScannedOrLowQuality", false),
                qualityWarning = d.optString("qualityWarning").takeIf { !d.isNull("qualityWarning") && it.isNotBlank() }
            )
        }

        val outline = root.optJSONObject("outline")?.let { o ->
            val secArr = o.optJSONArray("sections") ?: JSONArray()
            val sections = (0 until secArr.length()).map { idx ->
                val s = secArr.getJSONObject(idx)
                OutlineSection(
                    id = s.optString("id", UUID.randomUUID().toString()),
                    title = s.optString("title"),
                    subtitle = s.optString("subtitle"),
                    pageRef = s.optString("pageRef"),
                    keyConcepts = s.optJSONArray("keyConcepts").toStringList(),
                    processes = s.optJSONArray("processes").toStringList(),
                    equationsOrTables = s.optJSONArray("equationsOrTables").toStringList(),
                    visualCue = s.optString("visualCue"),
                    isUncertain = s.optBoolean("isUncertain", false),
                    uncertaintyNote = s.optString("uncertaintyNote"),
                    included = s.optBoolean("included", true)
                )
            }
            ScientificOutline(
                mainSubject = o.optString("mainSubject"),
                detectedDiscipline = o.optString("detectedDiscipline"),
                summary = o.optString("summary"),
                learningObjectives = o.optJSONArray("learningObjectives").toStringList(),
                sections = sections,
                terminology = decodeTerms(o.optJSONArray("terminology")),
                visualElementsDetected = o.optJSONArray("visualElementsDetected").toStringList(),
                sourceReferences = o.optJSONArray("sourceReferences").toStringList()
            )
        }

        val sObj = root.optJSONObject("settings")
        val settings = if (sObj != null) {
            val rawStrategy = sObj.optString("imageStrategy").uppercase()
            val mappedStrategy = when (rawStrategy) {
                "COMBINATION" -> ImageStrategy.WEB_AND_AI_HYBRID
                "GENERATE_NEW" -> ImageStrategy.AI_GENERATED_ONLY
                "RECREATE_DIAGRAMS" -> ImageStrategy.IMPROVE_EXISTING
                else -> enumValueOrDefault(rawStrategy, ImageStrategy.WEB_AND_AI_HYBRID)
            }
            ProjectSettings(
                pdfLayoutMode = enumValueOrDefault(sObj.optString("pdfLayoutMode"), PdfDocumentLayoutMode.EDITORIAL_HANDBOOK),
                pdfCompressionLevel = enumValueOrDefault(sObj.optString("pdfCompressionLevel"), PdfCompressionLevel.AUTO_BALANCED),
                contentLevel = enumValueOrDefault(sObj.optString("contentLevel"), ContentLevel.STANDARD),
                writingStyle = enumValueOrDefault(sObj.optString("writingStyle"), WritingStyle.ACADEMIC),
                presentationStyle = enumValueOrDefault(sObj.optString("presentationStyle"), PresentationStyle.BOTANICAL_GREEN),
                imageStrategy = mappedStrategy,
                deckLanguage = enumValueOrDefault(sObj.optString("deckLanguage"), DeckLanguage.BILINGUAL_PERSIAN_ENGLISH),
                studyProfile = sObj.optString("studyProfile").takeIf { !sObj.isNull("studyProfile") && it.isNotBlank() }?.let { rawProfile ->
                    runCatching { StudyProfile.valueOf(rawProfile) }.getOrNull()
                },
                includeGlossary = sObj.optBoolean("includeGlossary", true),
                includeDefinitions = sObj.optBoolean("includeDefinitions", true),
                includeComparisonTables = sObj.optBoolean("includeComparisonTables", true),
                includeFlowcharts = sObj.optBoolean("includeFlowcharts", true),
                includeObjectives = sObj.optBoolean("includeObjectives", true),
                includeSummary = sObj.optBoolean("includeSummary", true),
                includePageNumbers = sObj.optBoolean("includePageNumbers", true),
                includeReferences = sObj.optBoolean("includeReferences", true),
                includeCaptions = sObj.optBoolean("includeCaptions", true),
                includeLatinTerms = sObj.optBoolean("includeLatinTerms", true)
            )
        } else ProjectSettings()

        val sectionsArr = root.optJSONArray("pdfSections") ?: root.optJSONArray("slides") ?: JSONArray()
        val sections = (0 until sectionsArr.length()).map { idx ->
            val sec = sectionsArr.getJSONObject(idx)
            val rowsArr = sec.optJSONArray("tableRows") ?: JSONArray()
            val rows = (0 until rowsArr.length()).map { rIdx ->
                rowsArr.optJSONArray(rIdx).toStringList()
            }
            val imgPath = sec.optString("imagePath").takeIf { !sec.isNull("imagePath") && it.isNotBlank() }
            val isAi = sec.optBoolean("isAiGeneratedImage", false)
            val rawSrcType = sec.optString("imageSourceType")
            val resolvedSrcType = if (rawSrcType.isNotBlank()) {
                enumValueOrDefault(rawSrcType, ImageSourceType.NONE)
            } else {
                when {
                    imgPath == null -> ImageSourceType.NONE
                    isAi -> ImageSourceType.AI_GENERATED
                    else -> ImageSourceType.SOURCE_DOC
                }
            }
            PdfSectionItem(
                id = sec.optString("id", UUID.randomUUID().toString()),
                index = sec.optInt("index", idx),
                layoutType = enumValueOrDefault(sec.optString("layoutType"), PdfSectionLayout.CONCEPT_EXPLANATION),
                title = sec.optString("title"),
                subtitle = sec.optString("subtitle"),
                bullets = sec.optJSONArray("bullets").toStringList(),
                bodyParagraph = sec.optString("bodyParagraph"),
                formulas = sec.optJSONArray("formulas").toStringList(),
                processSteps = sec.optJSONArray("processSteps").toStringList(),
                tableHeaders = sec.optJSONArray("tableHeaders").toStringList(),
                tableRows = rows,
                bilingualTerms = decodeTerms(sec.optJSONArray("bilingualTerms")),
                sourcePageRef = sec.optString("sourcePageRef"),
                imagePath = imgPath,
                originalImagePath = sec.optString("originalImagePath").takeIf { !sec.isNull("originalImagePath") && it.isNotBlank() },
                webImageQuery = sec.optString("webImageQuery"),
                imageSourceType = resolvedSrcType,
                imageAttribution = sec.optString("imageAttribution"),
                imagePrompt = sec.optString("imagePrompt"),
                imageCaption = sec.optString("imageCaption"),
                isAiGeneratedImage = isAi,
                imageWarning = sec.optString("imageWarning").takeIf { !sec.isNull("imageWarning") && it.isNotBlank() },
                textScale = sec.optDouble("textScale", 1.0).toFloat(),
                customAccentHex = sec.optString("customAccentHex").takeIf { !sec.isNull("customAccentHex") && it.isNotBlank() },
                studyNotes = sec.optString("studyNotes").ifBlank { sec.optString("speakerNotes") }
            )
        }

        val qc = root.optJSONObject("qcReport")?.let { q ->
            val issArr = q.optJSONArray("issues") ?: JSONArray()
            val issues = (0 until issArr.length()).map { i ->
                val obj = issArr.getJSONObject(i)
                val secIdx = if (obj.has("sectionIndex")) obj.optInt("sectionIndex", 0) else obj.optInt("slideIndex", 0)
                QualityIssue(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    sectionIndex = secIdx.coerceAtLeast(0),
                    severity = enumValueOrDefault(obj.optString("severity"), IssueSeverity.WARNING),
                    category = obj.optString("category"),
                    message = obj.optString("message"),
                    recommendation = obj.optString("recommendation"),
                    sourcePageRef = obj.optString("sourcePageRef")
                )
            }
            QualityControlReport(
                checkedAt = q.optLong("checkedAt", System.currentTimeMillis()),
                summary = q.optString("summary"),
                issues = issues
            )
        }

        return HiradiaProject(
            id = root.optString("id", UUID.randomUUID().toString()),
            title = root.optString("title", "جزوه علمی"),
            updatedAt = root.optLong("updatedAt", System.currentTimeMillis()),
            documents = docs,
            outline = outline,
            settings = settings,
            sections = sections,
            qcReport = qc
        )
    }

    private fun encodeTerms(terms: List<ScientificTerm>): JSONArray = JSONArray().apply {
        terms.forEach { t ->
            put(JSONObject().apply {
                put("persian", t.persian)
                put("english", t.english)
                put("latin", t.latin)
                put("definition", t.definition)
            })
        }
    }

    private fun decodeTerms(arr: JSONArray?): List<ScientificTerm> {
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

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String, fallback: T): T =
        runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
}
