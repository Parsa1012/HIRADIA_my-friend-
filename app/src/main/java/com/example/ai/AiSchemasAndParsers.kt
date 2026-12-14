package com.example.ai

import com.example.model.IssueSeverity
import com.example.model.OutlineSection
import com.example.model.PdfSectionItem
import com.example.model.PdfSectionLayout
import com.example.model.QualityControlReport
import com.example.model.QualityIssue
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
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

    val pdfSectionsSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "sections" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "layoutType" to Schema.enumeration(
                                values = PdfSectionLayout.entries.map { it.name },
                                description = "Best PDF academic section layout"
                            ),
                            "title" to Schema.string(),
                            "subtitle" to Schema.string(),
                            "bullets" to Schema.array(Schema.string()),
                            "bodyParagraph" to Schema.string(),
                            "formulas" to Schema.array(Schema.string("Clean Unicode equations, reactions, or key quantitative formulas e.g. ΔG = ΔH - T·ΔS")),
                            "processSteps" to Schema.array(Schema.string()),
                            "tableHeaders" to Schema.array(Schema.string()),
                            "tableRows" to Schema.array(Schema.array(Schema.string())),
                            "sourcePageRef" to Schema.string(),
                            "webImageQuery" to Schema.string("Specific English Wikimedia/Wikipedia scientific search query (2-5 keywords, e.g. 'chloroplast ultrastructure diagram') when a real photograph/diagram helps, else empty"),
                            "imagePrompt" to Schema.string("Accurate scientific AI illustration description if needed, else empty"),
                            "imageCaption" to Schema.string(),
                            "studyNotes" to Schema.string("Exam tips, deeper academic context, or common misconceptions"),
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

    val singlePdfSectionSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "layoutType" to Schema.enumeration(values = PdfSectionLayout.entries.map { it.name }),
                "title" to Schema.string(),
                "subtitle" to Schema.string(),
                "bullets" to Schema.array(Schema.string()),
                "bodyParagraph" to Schema.string(),
                "formulas" to Schema.array(Schema.string()),
                "processSteps" to Schema.array(Schema.string()),
                "tableHeaders" to Schema.array(Schema.string()),
                "tableRows" to Schema.array(Schema.array(Schema.string())),
                "sourcePageRef" to Schema.string(),
                "webImageQuery" to Schema.string(),
                "imagePrompt" to Schema.string(),
                "imageCaption" to Schema.string(),
                "studyNotes" to Schema.string()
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
                            "sectionIndex" to Schema.integer("0-based PDF section index"),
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

    fun restPdfSectionsSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("sections", JSONObject().put("type", "ARRAY").put("items", restSinglePdfSectionSchema()))
        })
    }

    fun restSinglePdfSectionSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("layoutType", JSONObject().put("type", "STRING").put("enum", JSONArray(PdfSectionLayout.entries.map { it.name })))
            put("title", strProp())
            put("subtitle", strProp())
            put("bullets", strArrayProp())
            put("bodyParagraph", strProp())
            put("formulas", strArrayProp())
            put("processSteps", strArrayProp())
            put("tableHeaders", strArrayProp())
            put("tableRows", JSONObject().put("type", "ARRAY").put("items", strArrayProp()))
            put("sourcePageRef", strProp())
            put("webImageQuery", strProp())
            put("imagePrompt", strProp())
            put("imageCaption", strProp())
            put("studyNotes", strProp())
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
                    put("sectionIndex", JSONObject().put("type", "INTEGER"))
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

    fun extractAndRepairJsonObject(raw: String, arrayFallbackKey: String? = null): JSONObject {
        val cleaned = stripMarkdownAndPreamble(raw)
        if (cleaned.isBlank()) return JSONObject()

        runCatching {
            return if (cleaned.startsWith("[")) {
                val arr = JSONArray(cleaned)
                JSONObject().apply { put(arrayFallbackKey ?: "items", arr) }
            } else {
                JSONObject(cleaned)
            }
        }

        val repaired = repairTruncatedJson(removeTrailingCommas(cleaned))
        return runCatching {
            if (repaired.startsWith("[")) {
                val arr = JSONArray(repaired)
                JSONObject().apply { put(arrayFallbackKey ?: "items", arr) }
            } else {
                JSONObject(repaired)
            }
        }.getOrElse {
            if (arrayFallbackKey != null) {
                val salvagedArr = salvageArrayObjects(cleaned)
                if (salvagedArr.length() > 0) {
                    return JSONObject().apply { put(arrayFallbackKey, salvagedArr) }
                }
            }
            JSONObject()
        }
    }

    private fun stripMarkdownAndPreamble(raw: String): String {
        var text = raw.trim()
        val fenceRegex = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        val fenceMatch = fenceRegex.find(text)
        if (fenceMatch != null) {
            text = fenceMatch.groupValues[1].trim()
        } else {
            text = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
        val firstObj = text.indexOf('{')
        val firstArr = text.indexOf('[')
        val startIdx = when {
            firstObj >= 0 && firstArr >= 0 -> minOf(firstObj, firstArr)
            firstObj >= 0 -> firstObj
            firstArr >= 0 -> firstArr
            else -> return ""
        }
        val sliced = text.substring(startIdx)
        val lastObj = sliced.lastIndexOf('}')
        val lastArr = sliced.lastIndexOf(']')
        val endIdx = maxOf(lastObj, lastArr)
        return if (endIdx > 0 && isLikelyComplete(sliced)) {
            sliced.substring(0, endIdx + 1).trim()
        } else {
            sliced.trim()
        }
    }

    private fun isLikelyComplete(json: String): Boolean {
        var inString = false
        var escaped = false
        var depth = 0
        for (ch in json) {
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (ch) {
                    '{', '[' -> depth++
                    '}', ']' -> {
                        depth--
                        if (depth == 0) return true
                    }
                }
            }
        }
        return false
    }

    private fun removeTrailingCommas(input: String): String {
        val sb = StringBuilder(input.length)
        var inString = false
        var escaped = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (escaped) {
                sb.append(ch)
                escaped = false
                i++
                continue
            }
            if (ch == '\\' && inString) {
                sb.append(ch)
                escaped = true
                i++
                continue
            }
            if (ch == '"') {
                inString = !inString
                sb.append(ch)
                i++
                continue
            }
            if (!inString && ch == ',') {
                var j = i + 1
                while (j < input.length && input[j].isWhitespace()) j++
                if (j < input.length && (input[j] == '}' || input[j] == ']')) {
                    i++
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    private fun repairTruncatedJson(input: String): String {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        var lastSafeCut = input.length

        for (i in input.indices) {
            val ch = input[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (ch) {
                    '{', '[' -> stack.addLast(ch)
                    '}' -> if (stack.lastOrNull() == '{') {
                        stack.removeLast()
                        lastSafeCut = i + 1
                    }
                    ']' -> if (stack.lastOrNull() == '[') {
                        stack.removeLast()
                        lastSafeCut = i + 1
                    }
                    ',' -> lastSafeCut = i
                }
            }
        }

        if (stack.isEmpty() && !inString) return input

        val trimmed = buildString {
            var base = input
            if (inString || base.trimEnd().endsWith(":")) {
                val safeEnd = minOf(lastSafeCut, base.length)
                base = base.substring(0, safeEnd).trimEnd().trimEnd(',')
            } else {
                base = base.trimEnd().trimEnd(',')
            }
            append(base)
        }

        val openStack = ArrayDeque<Char>()
        var sInStr = false
        var sEsc = false
        for (ch in trimmed) {
            if (sEsc) {
                sEsc = false
                continue
            }
            if (ch == '\\' && sInStr) {
                sEsc = true
                continue
            }
            if (ch == '"') {
                sInStr = !sInStr
                continue
            }
            if (!sInStr) {
                when (ch) {
                    '{', '[' -> openStack.addLast(ch)
                    '}' -> if (openStack.lastOrNull() == '{') openStack.removeLast()
                    ']' -> if (openStack.lastOrNull() == '[') openStack.removeLast()
                }
            }
        }

        return buildString {
            append(trimmed)
            if (sInStr) append('"')
            while (openStack.isNotEmpty()) {
                append(if (openStack.removeLast() == '{') '}' else ']')
            }
        }
    }

    private fun salvageArrayObjects(input: String): JSONArray {
        val result = JSONArray()
        var inString = false
        var escaped = false
        var depth = 0
        var objStart = -1
        for (i in input.indices) {
            val ch = input[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') {
                    if (depth == 1 || (depth == 0 && !input.trimStart().startsWith("{"))) {
                        objStart = i
                    }
                    depth++
                } else if (ch == '}') {
                    depth--
                    if (objStart >= 0 && ((depth == 1 && input.trimStart().startsWith("{")) || depth == 0)) {
                        val candidate = removeTrailingCommas(input.substring(objStart, i + 1))
                        runCatching { JSONObject(candidate) }.onSuccess { parsed ->
                            if (parsed.has("title") || parsed.has("bullets") || parsed.has("keyConcepts")) {
                                result.put(parsed)
                            }
                        }
                        objStart = -1
                    }
                }
            }
        }
        return result
    }

    fun parseOutlineJson(raw: String): ScientificOutline {
        val obj = extractAndRepairJsonObject(raw, arrayFallbackKey = "sections")
        val sectionsArr = obj.optJSONArray("sections") ?: JSONArray()
        val rawSections = (0 until sectionsArr.length()).mapNotNull { i ->
            val s = sectionsArr.optJSONObject(i) ?: return@mapNotNull null
            val title = cleanAcademicText(s.optString("title"))
            val subtitle = cleanAcademicText(s.optString("subtitle"))
            val concepts = s.optJSONArray("keyConcepts").toStringList()
            val processes = s.optJSONArray("processes").toStringList()
            val eqs = s.optJSONArray("equationsOrTables").toStringList().map(::formatScientificNotation)
            if (title.isBlank() && concepts.isEmpty() && processes.isEmpty() && eqs.isEmpty()) return@mapNotNull null
            OutlineSection(
                title = title.ifBlank { concepts.firstOrNull() ?: "بخش علمی" },
                subtitle = subtitle,
                pageRef = cleanAcademicText(s.optString("pageRef")),
                keyConcepts = concepts,
                processes = processes,
                equationsOrTables = eqs,
                visualCue = cleanAcademicText(s.optString("visualCue")),
                isUncertain = s.optBoolean("isUncertain", false),
                uncertaintyNote = cleanAcademicText(s.optString("uncertaintyNote"))
            )
        }
        val terms = parseTerms(obj.optJSONArray("terminology"))
        val consolidatedSections = consolidateSections(rawSections, terms)

        return ScientificOutline(
            mainSubject = cleanAcademicText(obj.optString("mainSubject")),
            detectedDiscipline = cleanAcademicText(obj.optString("detectedDiscipline")),
            summary = cleanAcademicText(obj.optString("summary")),
            learningObjectives = obj.optJSONArray("learningObjectives").toStringList(),
            sections = consolidatedSections,
            terminology = terms,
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
        if (partials.size == 1) {
            val single = partials.first()
            return single.copy(
                mainSubject = single.mainSubject.ifBlank { fallbackTitle },
                sections = consolidateSections(single.sections, single.terminology)
            )
        }

        val mainSubject = partials.firstNotNullOfOrNull { it.mainSubject.takeIf { s -> s.isNotBlank() } } ?: fallbackTitle
        val discipline = partials.firstNotNullOfOrNull { it.detectedDiscipline.takeIf { s -> s.isNotBlank() } }.orEmpty()
        val summary = partials.map { it.summary.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .take(1400)
        val objectives = partials.flatMap { it.learningObjectives }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10)
        val visuals = partials.flatMap { it.visualElementsDetected }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(24)
        val refs = partials.flatMap { it.sourceReferences }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(24)

        val seenTerms = mutableSetOf<String>()
        val mergedTerms = mutableListOf<ScientificTerm>()
        partials.flatMap { it.terminology }.forEach { term ->
            val key = "${term.english.trim().lowercase()}|${term.persian.trim().lowercase()}"
            if (key != "|" && seenTerms.add(key)) {
                mergedTerms += term
            }
        }

        val rawSections = partials.flatMap { it.sections }
            .filter { it.title.isNotBlank() || it.keyConcepts.isNotEmpty() || it.processes.isNotEmpty() }
        val consolidatedSections = consolidateSections(rawSections, mergedTerms)

        return ScientificOutline(
            mainSubject = mainSubject,
            detectedDiscipline = discipline,
            summary = summary,
            learningObjectives = objectives,
            sections = consolidatedSections,
            terminology = mergedTerms.take(45),
            visualElementsDetected = visuals,
            sourceReferences = refs
        )
    }

    private fun consolidateSections(
        sections: List<OutlineSection>,
        terminology: List<ScientificTerm>
    ): List<OutlineSection> {
        if (sections.isEmpty()) return emptyList()
        val termTitles = terminology.flatMap {
            listOf(it.persian.trim().lowercase(), it.english.trim().lowercase())
        }.filter { it.length >= 3 }.toSet()

        val mergedByTitle = linkedMapOf<String, OutlineSection>()
        for (sec in sections) {
            val normKey = normalizeHeadingKey(sec.title)
            val existing = mergedByTitle[normKey]
            if (existing != null) {
                mergedByTitle[normKey] = existing.copy(
                    subtitle = existing.subtitle.ifBlank { sec.subtitle },
                    pageRef = mergePageRefs(existing.pageRef, sec.pageRef),
                    keyConcepts = (existing.keyConcepts + sec.keyConcepts).distinct().take(8),
                    processes = (existing.processes + sec.processes).distinct().take(6),
                    equationsOrTables = (existing.equationsOrTables + sec.equationsOrTables).distinct().take(6),
                    visualCue = existing.visualCue.ifBlank { sec.visualCue },
                    isUncertain = existing.isUncertain || sec.isUncertain,
                    uncertaintyNote = listOf(existing.uncertaintyNote, sec.uncertaintyNote).filter { it.isNotBlank() }.distinct().joinToString(" • ")
                )
            } else {
                val isGlossaryStub = sections.size > 3 &&
                    sec.title.trim().lowercase() in termTitles &&
                    sec.keyConcepts.size <= 1 &&
                    sec.processes.isEmpty() &&
                    sec.equationsOrTables.isEmpty() &&
                    sec.subtitle.isBlank()
                if (!isGlossaryStub) {
                    mergedByTitle[normKey] = sec
                }
            }
        }
        return mergedByTitle.values.toList().ifEmpty { sections }
    }

    private fun normalizeHeadingKey(title: String): String =
        title.lowercase()
            .replace(Regex("[\\d۰-۹]+[.)\\-:]*\\s*"), "")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title.lowercase().trim() }

    private fun mergePageRefs(a: String, b: String): String {
        val parts = listOf(a.trim(), b.trim()).filter { it.isNotBlank() }.distinct()
        return parts.joinToString(", ").take(40)
    }

    fun parsePdfSectionsJson(raw: String): List<PdfSectionItem> {
        val root = extractAndRepairJsonObject(raw, arrayFallbackKey = "sections")
        val arr = root.optJSONArray("sections") ?: root.optJSONArray("slides") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val section = parseSinglePdfSectionObject(obj, idx)
            val hasContent = section.title.isNotBlank() ||
                section.bullets.isNotEmpty() ||
                section.bodyParagraph.isNotBlank() ||
                section.formulas.isNotEmpty() ||
                section.processSteps.isNotEmpty() ||
                section.tableRows.isNotEmpty()
            if (hasContent) section else null
        }.mapIndexed { idx, s -> s.copy(index = idx) }
    }

    fun serializePdfSectionListJson(sections: List<PdfSectionItem>): JSONObject = JSONObject().apply {
        put("sections", JSONArray().apply {
            sections.forEach { sec ->
                put(JSONObject().apply {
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
                    put("bilingualTerms", JSONArray().apply {
                        sec.bilingualTerms.forEach { t ->
                            put(JSONObject().apply {
                                put("persian", t.persian)
                                put("english", t.english)
                                put("latin", t.latin)
                                put("definition", t.definition)
                            })
                        }
                    })
                    put("sourcePageRef", sec.sourcePageRef)
                    put("webImageQuery", sec.webImageQuery)
                    put("imagePrompt", sec.imagePrompt)
                    put("imageCaption", sec.imageCaption)
                    put("studyNotes", sec.studyNotes)
                })
            }
        })
    }

    fun parseSinglePdfSectionObject(obj: JSONObject, idx: Int): PdfSectionItem {
        val rawLayout = obj.optString("layoutType").trim().uppercase().replace(' ', '_')
        val layout = runCatching {
            PdfSectionLayout.valueOf(rawLayout)
        }.getOrElse {
            when {
                "COVER" in rawLayout || "TITLE" in rawLayout -> PdfSectionLayout.TITLE_COVER
                "OBJECTIVE" in rawLayout -> PdfSectionLayout.OBJECTIVES
                "PROCESS" in rawLayout || "STEP" in rawLayout -> PdfSectionLayout.PROCESS_STEPS
                "TABLE" in rawLayout || "COMPAR" in rawLayout -> PdfSectionLayout.COMPARISON_TABLE
                "DIAGRAM" in rawLayout || "IMAGE" in rawLayout || "FIGURE" in rawLayout -> PdfSectionLayout.DIAGRAM_FOCUS
                "SUMMARY" in rawLayout || "TAKEAWAY" in rawLayout -> PdfSectionLayout.SUMMARY_TAKEAWAYS
                "GLOSSARY" in rawLayout || "REFER" in rawLayout -> PdfSectionLayout.GLOSSARY_REFERENCES
                else -> PdfSectionLayout.CONCEPT_EXPLANATION
            }
        }

        val rowsArr = obj.optJSONArray("tableRows") ?: JSONArray()
        val rows = (0 until rowsArr.length()).mapNotNull { r ->
            rowsArr.optJSONArray(r)?.toStringList()?.takeIf { it.isNotEmpty() }
        }

        val parsedFormulas = obj.optJSONArray("formulas")
            .toStringList()
            .map(::formatScientificNotation)
            .distinct()

        return PdfSectionItem(
            id = obj.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
            index = idx,
            layoutType = layout,
            title = formatScientificNotation(cleanAcademicText(obj.optString("title"))),
            subtitle = formatScientificNotation(cleanAcademicText(obj.optString("subtitle"))),
            bullets = obj.optJSONArray("bullets").toStringList().map(::formatScientificNotation),
            bodyParagraph = formatScientificNotation(cleanAcademicText(obj.optString("bodyParagraph"))),
            formulas = parsedFormulas,
            processSteps = obj.optJSONArray("processSteps").toStringList().map(::formatScientificNotation),
            tableHeaders = obj.optJSONArray("tableHeaders").toStringList(),
            tableRows = rows,
            bilingualTerms = parseTerms(obj.optJSONArray("bilingualTerms")),
            sourcePageRef = cleanAcademicText(obj.optString("sourcePageRef")),
            webImageQuery = cleanAcademicText(obj.optString("webImageQuery")),
            imagePrompt = cleanAcademicText(obj.optString("imagePrompt")),
            imageCaption = cleanAcademicText(obj.optString("imageCaption")),
            studyNotes = formatScientificNotation(
                cleanAcademicText(obj.optString("studyNotes").ifBlank { obj.optString("speakerNotes") })
            )
        )
    }

    fun parseQcJson(raw: String): QualityControlReport {
        val obj = extractAndRepairJsonObject(raw, arrayFallbackKey = "issues")
        val arr = obj.optJSONArray("issues") ?: JSONArray()
        val issues = (0 until arr.length()).mapNotNull { i ->
            val it = arr.optJSONObject(i) ?: return@mapNotNull null
            val sev = runCatching { IssueSeverity.valueOf(it.optString("severity").trim().uppercase()) }
                .getOrDefault(IssueSeverity.WARNING)
            val secIdx = if (it.has("sectionIndex")) it.optInt("sectionIndex", 0) else it.optInt("slideIndex", 0)
            QualityIssue(
                sectionIndex = secIdx.coerceAtLeast(0),
                severity = sev,
                category = cleanAcademicText(it.optString("category")),
                message = cleanAcademicText(it.optString("message")),
                recommendation = cleanAcademicText(it.optString("recommendation")),
                sourcePageRef = cleanAcademicText(it.optString("sourcePageRef"))
            )
        }
        return QualityControlReport(
            summary = cleanAcademicText(obj.optString("summary")),
            issues = issues
        )
    }

    private fun parseTerms(arr: JSONArray?): List<ScientificTerm> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val fa = cleanAcademicText(t.optString("persian"))
            val en = cleanAcademicText(t.optString("english"))
            val la = cleanAcademicText(t.optString("latin"))
            if (fa.isBlank() && en.isBlank()) return@mapNotNull null
            ScientificTerm(
                persian = fa,
                english = en,
                latin = la,
                definition = cleanAcademicText(t.optString("definition"))
            )
        }
    }

    fun formatScientificNotation(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.trim()
            .replace("$$", "")
            .replace("\\(", "")
            .replace("\\)", "")
            .replace("\\[", "")
            .replace("\\]", "")

        text = text.replace(Regex("\\$([^$]{1,160})\\$"), "$1")
        text = text.replace(Regex("\\\\d?frac\\{([^{}]+)\\}\\{([^{}]+)\\}"), "($1)/($2)")
        text = text.replace(Regex("\\\\sqrt\\{([^{}]+)\\}"), "√($1)")
        text = text.replace(Regex("\\\\text\\{([^{}]+)\\}"), "$1")
        text = text.replace(Regex("\\\\mathrm\\{([^{}]+)\\}"), "$1")

        val replacements = listOf(
            "\\Delta" to "Δ", "\\delta" to "δ",
            "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ",
            "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ",
            "\\sigma" to "σ", "\\Sigma" to "Σ", "\\Omega" to "Ω",
            "\\omega" to "ω", "\\pi" to "π", "\\phi" to "φ",
            "\\rho" to "ρ", "\\eta" to "η", "\\kappa" to "κ",
            "\\leftrightarrow" to "⇌", "\\rightleftharpoons" to "⇌",
            "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←",
            "\\Rightarrow" to "⇒", "\\implies" to "⇒",
            "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
            "\\pm" to "±", "\\approx" to "≈", "\\neq" to "≠",
            "\\leq" to "≤", "\\geq" to "≥", "\\le" to "≤", "\\ge" to "≥",
            "\\infty" to "∞", "\\partial" to "∂", "\\nabla" to "∇",
            "\\int" to "∫", "\\sum" to "∑", "\\prod" to "∏",
            "\\circ" to "°", "\\%" to "%",
            "<->" to "⇌", "->" to "→"
        )
        for ((src, dst) in replacements) {
            text = text.replace(src, dst)
        }

        text = text.replace(Regex("\\^\\{([0-9+\\-]+)\\}")) { m -> toSuperscript(m.groupValues[1]) }
        text = text.replace(Regex("_\\{([0-9+\\-]+)\\}")) { m -> toSubscript(m.groupValues[1]) }
        text = text.replace(Regex("\\^([0-9])(?=[^0-9A-Za-z]|$)")) { m -> toSuperscript(m.groupValues[1]) }
        text = text.replace(Regex("(?<=[A-Za-z)])_([0-9])(?=[^0-9]|$)")) { m -> toSubscript(m.groupValues[1]) }
        text = text.replace(Regex("([Δδ])\\s+([A-Za-z])"), "$1$2")

        return text.replace(Regex("\\s{2,}"), " ").trim()
    }

    private fun toSuperscript(s: String): String = s.map { ch ->
        when (ch) {
            '0' -> '⁰'; '1' -> '¹'; '2' -> '²'; '3' -> '³'; '4' -> '⁴'
            '5' -> '⁵'; '6' -> '⁶'; '7' -> '⁷'; '8' -> '⁸'; '9' -> '⁹'
            '+' -> '⁺'; '-' -> '⁻'
            else -> ch
        }
    }.joinToString("")

    private fun toSubscript(s: String): String = s.map { ch ->
        when (ch) {
            '0' -> '₀'; '1' -> '₁'; '2' -> '₂'; '3' -> '₃'; '4' -> '₄'
            '5' -> '₅'; '6' -> '₆'; '7' -> '₇'; '8' -> '₈'; '9' -> '₉'
            '+' -> '₊'; '-' -> '₋'
            else -> ch
        }
    }.joinToString("")

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length())
            .map { cleanAcademicText(optString(it)) }
            .filter { it.isNotBlank() }
    }

    private fun cleanAcademicText(raw: String?): String =
        raw.orEmpty()
            .replace("\uFFFD", "")
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")
            .trim()
}
