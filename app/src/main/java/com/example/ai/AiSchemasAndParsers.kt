package com.example.ai

import com.example.model.IssueSeverity
import com.example.model.OutlineSection
import com.example.model.QualityControlReport
import com.example.model.QualityIssue
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.google.firebase.ai.type.Schema
import org.json.JSONArray
import org.json.JSONObject

object AiSchemasAndParsers {

    val outlineSchema: Schema by lazy {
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

    val deckSchema: Schema by lazy {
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

    val singleSlideSchema: Schema by lazy {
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

    val qcSchema: Schema by lazy {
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

    fun restOutlineSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("mainSubject", strProp())
            put("detectedDiscipline", strProp())
            put("summary", strProp())
            put("learningObjectives", strArrayProp())
            put("visualElementsDetected", strArrayProp())
            put("sourceReferences", strArrayProp())
            put("terminology", JSONObject().put("type", "ARRAY").put("items", termRestObj()))
            put("sections", JSONObject().put("type", "ARRAY").put("items", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("title", strProp())
                    put("subtitle", strProp())
                    put("pageRef", strProp())
                    put("keyConcepts", strArrayProp())
                    put("processes", strArrayProp())
                    put("equationsOrTables", strArrayProp())
                    put("visualCue", strProp())
                    put("isUncertain", JSONObject().put("type", "BOOLEAN"))
                    put("uncertaintyNote", strProp())
                })
            }))
        })
    }

    fun restDeckSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("slides", JSONObject().put("type", "ARRAY").put("items", restSingleSlideSchema()))
        })
    }

    fun restSingleSlideSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("layoutType", JSONObject().put("type", "STRING").put("enum", JSONArray(SlideLayoutType.entries.map { it.name })))
            put("title", strProp())
            put("subtitle", strProp())
            put("bullets", strArrayProp())
            put("bodyParagraph", strProp())
            put("processSteps", strArrayProp())
            put("tableHeaders", strArrayProp())
            put("tableRows", JSONObject().put("type", "ARRAY").put("items", strArrayProp()))
            put("sourcePageRef", strProp())
            put("imagePrompt", strProp())
            put("imageCaption", strProp())
            put("speakerNotes", strProp())
            put("bilingualTerms", JSONObject().put("type", "ARRAY").put("items", termRestObj()))
        })
    }

    fun restQcSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("summary", strProp())
            put("issues", JSONObject().put("type", "ARRAY").put("items", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("slideIndex", JSONObject().put("type", "INTEGER"))
                    put("severity", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("CRITICAL", "WARNING", "SUGGESTION"))))
                    put("category", strProp())
                    put("message", strProp())
                    put("recommendation", strProp())
                    put("sourcePageRef", strProp())
                })
            }))
        })
    }

    private fun strProp() = JSONObject().put("type", "STRING")
    private fun strArrayProp() = JSONObject().put("type", "ARRAY").put("items", strProp())
    private fun termRestObj() = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("persian", strProp())
            put("english", strProp())
            put("latin", strProp())
            put("definition", strProp())
        })
    }

    fun parseOutlineJson(raw: String): ScientificOutline {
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

    fun serializeOutlineJson(outline: ScientificOutline): JSONObject = JSONObject().apply {
        put("mainSubject", outline.mainSubject)
        put("detectedDiscipline", outline.detectedDiscipline)
        put("summary", outline.summary)
        put("learningObjectives", JSONArray(outline.learningObjectives))
        put("visualElementsDetected", JSONArray(outline.visualElementsDetected))
        put("sourceReferences", JSONArray(outline.sourceReferences))
        put("terminology", JSONArray().apply {
            outline.terminology.forEach { t ->
                put(JSONObject().apply {
                    put("persian", t.persian)
                    put("english", t.english)
                    put("latin", t.latin)
                    put("definition", t.definition)
                })
            }
        })
        put("sections", JSONArray().apply {
            outline.sections.forEach { s ->
                put(JSONObject().apply {
                    put("title", s.title)
                    put("subtitle", s.subtitle)
                    put("pageRef", s.pageRef)
                    put("keyConcepts", JSONArray(s.keyConcepts))
                    put("processes", JSONArray(s.processes))
                    put("equationsOrTables", JSONArray(s.equationsOrTables))
                    put("visualCue", s.visualCue)
                    put("isUncertain", s.isUncertain)
                    put("uncertaintyNote", s.uncertaintyNote)
                })
            }
        })
    }

    fun mergePartialOutlines(partials: List<ScientificOutline>, fallbackTitle: String): ScientificOutline {
        if (partials.isEmpty()) return ScientificOutline(mainSubject = fallbackTitle)
        if (partials.size == 1) return partials.first()

        val mainSubject = partials.firstNotNullOfOrNull { it.mainSubject.takeIf { s -> s.isNotBlank() } } ?: fallbackTitle
        val discipline = partials.firstNotNullOfOrNull { it.detectedDiscipline.takeIf { s -> s.isNotBlank() } }.orEmpty()
        val summary = partials.map { it.summary.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" • ").take(1200)
        val objectives = partials.flatMap { it.learningObjectives }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10)
        val visuals = partials.flatMap { it.visualElementsDetected }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(20)
        val refs = partials.flatMap { it.sourceReferences }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(20)

        val seenTerms = mutableSetOf<String>()
        val mergedTerms = mutableListOf<ScientificTerm>()
        partials.flatMap { it.terminology }.forEach { term ->
            val key = "${term.english.lowercase()}|${term.persian.lowercase()}"
            if (key != "|" && seenTerms.add(key)) {
                mergedTerms += term
            }
        }

        val mergedSections = partials.flatMap { it.sections }
            .filter { it.title.isNotBlank() || it.keyConcepts.isNotEmpty() }

        return ScientificOutline(
            mainSubject = mainSubject,
            detectedDiscipline = discipline,
            summary = summary,
            learningObjectives = objectives,
            sections = mergedSections,
            terminology = mergedTerms.take(40),
            visualElementsDetected = visuals,
            sourceReferences = refs
        )
    }

    fun parseDeckJson(raw: String): List<SlideItem> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("slides") ?: JSONArray()
        return (0 until arr.length()).map { idx ->
            parseSingleSlideObject(arr.getJSONObject(idx), idx)
        }
    }

    fun parseSingleSlideObject(obj: JSONObject, idx: Int): SlideItem {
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

    fun parseQcJson(raw: String): QualityControlReport {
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
