package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class DocFormat(val ext: String, val label: String) {
    PDF("pdf", "PDF"),
    DOCX("docx", "DOCX"),
    PPTX("pptx", "PPTX"),
    IMAGE("img", "IMAGE")
}

enum class OutputFormat(val titleFa: String, val titleEn: String) {
    PPTX_ONLY("فقط پاورپوینت (PPTX)", "PowerPoint Only (PPTX)"),
    PDF_ONLY("فقط پی‌دی‌اف (PDF)", "PDF Only"),
    BOTH("هر دو (PPTX و PDF)", "Both PPTX & PDF")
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
    PRESERVE_ORIGINAL("حفظ تصاویر اصلی", "Preserve Originals"),
    IMPROVE_EXISTING("بهبود کیفیت تصاویر موجود", "Improve Existing Images"),
    RECREATE_DIAGRAMS("بازسازی دیاگرام‌های علمی", "Recreate Diagrams"),
    GENERATE_NEW("تولید تصویرسازی علمی جدید", "Generate New Illustrations"),
    COMBINATION("ترکیب هوشمند همه روش‌ها", "Smart Hybrid Combination")
}

enum class SlideCountMode(val titleFa: String, val titleEn: String, val targetCount: Int) {
    AUTO("خودکار بر اساس حجم سند", "Automatic", 0),
    SHORT("کوتاه (۶ تا ۸ اسلاید)", "Short (6-8)", 7),
    STANDARD("استاندارد (۱۰ تا ۱۲ اسلاید)", "Standard (10-12)", 11),
    DETAILED("جامع (۱۴ تا ۱۸ اسلاید)", "Detailed (14-18)", 15),
    CUSTOM("تعداد دلخواه", "Custom Count", 10)
}

enum class DeckLanguage(val titleFa: String, val titleEn: String) {
    PERSIAN("فارسی علمی (RTL)", "Persian (RTL)"),
    ENGLISH("انگلیسی آکادمیک (LTR)", "English (LTR)"),
    BILINGUAL_PERSIAN_ENGLISH("فارسی با اصطلاحات انگلیسی و لاتین", "Persian + English/Latin Terms")
}

enum class SlideLayoutType(val titleFa: String, val titleEn: String) {
    TITLE_COVER("اسلاید عنوان", "Cover Slide"),
    OBJECTIVES("اهداف یادگیری", "Learning Objectives"),
    CONCEPT_EXPLANATION("توضیح مفهوم علمی", "Concept Explanation"),
    PROCESS_STEPS("مراحل و فرآیند", "Process & Mechanism"),
    COMPARISON_TABLE("جدول مقایسه‌ای", "Comparison Table"),
    DIAGRAM_FOCUS("تمرکز بر دیاگرام علمی", "Diagram Focus"),
    SUMMARY_TAKEAWAYS("جمع‌بندی نکات کلیدی", "Key Takeaways"),
    GLOSSARY_REFERENCES("واژه‌نامه و منابع", "Glossary & References")
}

enum class IssueSeverity {
    CRITICAL,
    WARNING,
    SUGGESTION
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
    val outputFormat: OutputFormat = OutputFormat.BOTH,
    val contentLevel: ContentLevel = ContentLevel.STANDARD,
    val writingStyle: WritingStyle = WritingStyle.ACADEMIC,
    val presentationStyle: PresentationStyle = PresentationStyle.BOTANICAL_GREEN,
    val imageStrategy: ImageStrategy = ImageStrategy.COMBINATION,
    val slideCountMode: SlideCountMode = SlideCountMode.AUTO,
    val customSlideCount: Int = 10,
    val deckLanguage: DeckLanguage = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH,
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

data class SlideItem(
    val id: String = UUID.randomUUID().toString(),
    val index: Int = 0,
    val layoutType: SlideLayoutType = SlideLayoutType.CONCEPT_EXPLANATION,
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
    val imagePrompt: String = "",
    val imageCaption: String = "",
    val isAiGeneratedImage: Boolean = false,
    val imageWarning: String? = null,
    val textScale: Float = 1.0f,
    val customAccentHex: String? = null,
    val speakerNotes: String = ""
)

data class QualityIssue(
    val id: String = UUID.randomUUID().toString(),
    val slideIndex: Int,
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
    val title: String = "پروژه علمی جدید",
    val updatedAt: Long = System.currentTimeMillis(),
    val documents: List<UploadedDocItem> = emptyList(),
    val outline: ScientificOutline? = null,
    val settings: ProjectSettings = ProjectSettings(),
    val slides: List<SlideItem> = emptyList(),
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
            put("outputFormat", s.outputFormat.name)
            put("contentLevel", s.contentLevel.name)
            put("writingStyle", s.writingStyle.name)
            put("presentationStyle", s.presentationStyle.name)
            put("imageStrategy", s.imageStrategy.name)
            put("slideCountMode", s.slideCountMode.name)
            put("customSlideCount", s.customSlideCount)
            put("deckLanguage", s.deckLanguage.name)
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

        val slidesArr = JSONArray()
        project.slides.forEach { sl ->
            slidesArr.put(JSONObject().apply {
                put("id", sl.id)
                put("index", sl.index)
                put("layoutType", sl.layoutType.name)
                put("title", sl.title)
                put("subtitle", sl.subtitle)
                put("bullets", JSONArray(sl.bullets))
                put("bodyParagraph", sl.bodyParagraph)
                put("formulas", JSONArray(sl.formulas))
                put("processSteps", JSONArray(sl.processSteps))
                put("tableHeaders", JSONArray(sl.tableHeaders))
                put("tableRows", JSONArray().apply {
                    sl.tableRows.forEach { row -> put(JSONArray(row)) }
                })
                put("bilingualTerms", encodeTerms(sl.bilingualTerms))
                put("sourcePageRef", sl.sourcePageRef)
                put("imagePath", sl.imagePath ?: JSONObject.NULL)
                put("originalImagePath", sl.originalImagePath ?: JSONObject.NULL)
                put("imagePrompt", sl.imagePrompt)
                put("imageCaption", sl.imageCaption)
                put("isAiGeneratedImage", sl.isAiGeneratedImage)
                put("imageWarning", sl.imageWarning ?: JSONObject.NULL)
                put("textScale", sl.textScale.toDouble())
                put("customAccentHex", sl.customAccentHex ?: JSONObject.NULL)
                put("speakerNotes", sl.speakerNotes)
            })
        }
        root.put("slides", slidesArr)

        project.qcReport?.let { qc ->
            root.put("qcReport", JSONObject().apply {
                put("checkedAt", qc.checkedAt)
                put("summary", qc.summary)
                put("issues", JSONArray().apply {
                    qc.issues.forEach { iss ->
                        put(JSONObject().apply {
                            put("id", iss.id)
                            put("slideIndex", iss.slideIndex)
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
            docs += UploadedDocItem(
                id = d.optString("id", UUID.randomUUID().toString()),
                uriString = d.optString("uriString"),
                name = d.optString("name"),
                mimeType = d.optString("mimeType"),
                sizeBytes = d.optLong("sizeBytes"),
                format = runCatching { DocFormat.valueOf(d.optString("format")) }.getOrDefault(DocFormat.PDF),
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
            ProjectSettings(
                outputFormat = enumValueOrDefault(sObj.optString("outputFormat"), OutputFormat.BOTH),
                contentLevel = enumValueOrDefault(sObj.optString("contentLevel"), ContentLevel.STANDARD),
                writingStyle = enumValueOrDefault(sObj.optString("writingStyle"), WritingStyle.ACADEMIC),
                presentationStyle = enumValueOrDefault(sObj.optString("presentationStyle"), PresentationStyle.BOTANICAL_GREEN),
                imageStrategy = enumValueOrDefault(sObj.optString("imageStrategy"), ImageStrategy.COMBINATION),
                slideCountMode = enumValueOrDefault(sObj.optString("slideCountMode"), SlideCountMode.AUTO),
                customSlideCount = sObj.optInt("customSlideCount", 10),
                deckLanguage = enumValueOrDefault(sObj.optString("deckLanguage"), DeckLanguage.BILINGUAL_PERSIAN_ENGLISH),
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

        val slidesArr = root.optJSONArray("slides") ?: JSONArray()
        val slides = (0 until slidesArr.length()).map { idx ->
            val sl = slidesArr.getJSONObject(idx)
            val rowsArr = sl.optJSONArray("tableRows") ?: JSONArray()
            val rows = (0 until rowsArr.length()).map { rIdx ->
                rowsArr.optJSONArray(rIdx).toStringList()
            }
            SlideItem(
                id = sl.optString("id", UUID.randomUUID().toString()),
                index = sl.optInt("index", idx),
                layoutType = enumValueOrDefault(sl.optString("layoutType"), SlideLayoutType.CONCEPT_EXPLANATION),
                title = sl.optString("title"),
                subtitle = sl.optString("subtitle"),
                bullets = sl.optJSONArray("bullets").toStringList(),
                bodyParagraph = sl.optString("bodyParagraph"),
                formulas = sl.optJSONArray("formulas").toStringList(),
                processSteps = sl.optJSONArray("processSteps").toStringList(),
                tableHeaders = sl.optJSONArray("tableHeaders").toStringList(),
                tableRows = rows,
                bilingualTerms = decodeTerms(sl.optJSONArray("bilingualTerms")),
                sourcePageRef = sl.optString("sourcePageRef"),
                imagePath = sl.optString("imagePath").takeIf { !sl.isNull("imagePath") && it.isNotBlank() },
                originalImagePath = sl.optString("originalImagePath").takeIf { !sl.isNull("originalImagePath") && it.isNotBlank() },
                imagePrompt = sl.optString("imagePrompt"),
                imageCaption = sl.optString("imageCaption"),
                isAiGeneratedImage = sl.optBoolean("isAiGeneratedImage", false),
                imageWarning = sl.optString("imageWarning").takeIf { !sl.isNull("imageWarning") && it.isNotBlank() },
                textScale = sl.optDouble("textScale", 1.0).toFloat(),
                customAccentHex = sl.optString("customAccentHex").takeIf { !sl.isNull("customAccentHex") && it.isNotBlank() },
                speakerNotes = sl.optString("speakerNotes")
            )
        }

        val qc = root.optJSONObject("qcReport")?.let { q ->
            val issArr = q.optJSONArray("issues") ?: JSONArray()
            val issues = (0 until issArr.length()).map { i ->
                val obj = issArr.getJSONObject(i)
                QualityIssue(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    slideIndex = obj.optInt("slideIndex", 0),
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
            title = root.optString("title", "پروژه علمی"),
            updatedAt = root.optLong("updatedAt", System.currentTimeMillis()),
            documents = docs,
            outline = outline,
            settings = settings,
            slides = slides,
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
