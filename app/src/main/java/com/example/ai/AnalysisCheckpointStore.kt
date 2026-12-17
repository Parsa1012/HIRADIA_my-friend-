package com.example.ai

import android.content.Context
import android.util.Log
import com.example.model.ContentLevel
import com.example.model.DeckLanguage
import com.example.model.PdfSectionItem
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.UploadedDocItem
import com.example.model.WritingStyle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "AnalysisCheckpoint"

data class AnalysisCheckpointData(
    val projectId: String,
    val signature: String,
    val totalUnits: Int,
    val completedUnits: Map<Int, ScientificOutline>,
    val updatedAt: Long = System.currentTimeMillis()
)

data class PdfSectionCheckpointData(
    val projectId: String,
    val signature: String,
    val totalBatches: Int,
    val completedBatches: Map<Int, List<PdfSectionItem>>,
    val updatedAt: Long = System.currentTimeMillis()
)

class AnalysisCheckpointStore(private val baseDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "analysis_checkpoints"))

    init {
        if (!baseDir.exists()) baseDir.mkdirs()
    }

    fun computeSignature(
        docs: List<UploadedDocItem>,
        outputLanguage: DeckLanguage,
        contentLevel: ContentLevel = ContentLevel.STANDARD,
        writingStyle: WritingStyle = WritingStyle.ACADEMIC
    ): String {
        val raw = buildString {
            append(outputLanguage.name).append('|')
            append(contentLevel.name).append('|')
            append(writingStyle.name).append('|')
            docs.forEach { d ->
                append(d.id).append(':')
                append(d.name).append(':')
                append(d.sizeBytes).append(':')
                append(d.pageCount).append(':')
                append(d.pageImagePaths.size).append(':')
                append(d.extractedText.length).append(';')
            }
        }
        return raw.hashCode().toString()
    }

    fun computePdfSignature(
        outline: ScientificOutline,
        settings: ProjectSettings
    ): String {
        val raw = buildString {
            append(outline.mainSubject).append('|')
            append(settings.deckLanguage.name).append('|')
            append(settings.contentLevel.name).append('|')
            append(settings.writingStyle.name).append('|')
            append(settings.pdfLayoutMode.name).append('|')
            append(settings.imageStrategy.name).append('|')
            outline.sections.filter { it.included }.forEach { s ->
                append(s.id).append(':').append(s.title).append(';')
            }
        }
        return raw.hashCode().toString()
    }

    private fun cacheFileFor(signature: String): File {
        val safeSig = signature.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(baseDir, "outline_cache_${safeSig}.json")
    }

    private fun pdfCacheFileFor(cacheKey: String): File {
        val safeSig = cacheKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(baseDir, "pdf_sections_cache_${safeSig}.json")
    }

    @Synchronized
    fun loadCachedOutline(signature: String): ScientificOutline? {
        val file = cacheFileFor(signature)
        if (!file.exists()) return null
        return runCatching {
            val outline = AiSchemasAndParsers.parseOutlineJson(file.readText(Charsets.UTF_8))
            if (outline.sections.isNotEmpty()) outline else null
        }.getOrNull()
    }

    @Synchronized
    fun saveCachedOutline(signature: String, outline: ScientificOutline) {
        if (outline.sections.isEmpty()) return
        runCatching {
            if (!baseDir.exists()) baseDir.mkdirs()
            val target = cacheFileFor(signature)
            val tmp = File(baseDir, "${target.name}.tmp")
            tmp.writeText(AiSchemasAndParsers.serializeOutlineJson(outline).toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            pruneOldCaches("outline_cache_", maxEntries = 24)
        }
    }

    @Synchronized
    fun loadCachedPdfSections(cacheKey: String): List<PdfSectionItem>? {
        val file = pdfCacheFileFor(cacheKey)
        if (!file.exists()) return null
        return runCatching {
            val parsed = AiSchemasAndParsers.parsePdfSectionsJson(file.readText(Charsets.UTF_8))
            parsed.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    @Synchronized
    fun saveCachedPdfSections(cacheKey: String, sections: List<PdfSectionItem>) {
        if (sections.isEmpty()) return
        runCatching {
            if (!baseDir.exists()) baseDir.mkdirs()
            val target = pdfCacheFileFor(cacheKey)
            val tmp = File(baseDir, "${target.name}.tmp")
            tmp.writeText(AiSchemasAndParsers.serializePdfSectionListJson(sections).toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            pruneOldCaches("pdf_sections_cache_", maxEntries = 24)
        }
    }

    private fun pruneOldCaches(prefix: String, maxEntries: Int) {
        val files = baseDir.listFiles { f -> f.isFile && f.name.startsWith(prefix) } ?: return
        if (files.size <= maxEntries) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxEntries)
            .forEach { runCatching { it.delete() } }
    }

    private fun fileFor(projectId: String): File {
        val safeId = projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        return File(baseDir, "ckpt_${safeId}.json")
    }

    private fun pdfSectionFileFor(projectId: String): File {
        val safeId = projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        return File(baseDir, "pdf_ckpt_${safeId}.json")
    }

    @Synchronized
    fun load(projectId: String, expectedSignature: String): AnalysisCheckpointData? {
        val file = fileFor(projectId)
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val sig = root.optString("signature")
            if (sig != expectedSignature) return null
            val total = root.optInt("totalUnits", 0)
            val unitsArr = root.optJSONArray("units") ?: JSONArray()
            val map = linkedMapOf<Int, ScientificOutline>()
            for (i in 0 until unitsArr.length()) {
                val item = unitsArr.getJSONObject(i)
                val unitIdx = item.optInt("index", -1)
                val outlineObj = item.optJSONObject("outline") ?: continue
                if (unitIdx > 0) {
                    map[unitIdx] = AiSchemasAndParsers.parseOutlineJson(outlineObj.toString())
                }
            }
            AnalysisCheckpointData(
                projectId = projectId,
                signature = sig,
                totalUnits = total,
                completedUnits = map,
                updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
            )
        }.onFailure { err ->
            Log.w(TAG, "Could not parse checkpoint for $projectId: ${err.message}")
        }.getOrNull()
    }

    @Synchronized
    fun save(data: AnalysisCheckpointData) {
        if (!baseDir.exists()) baseDir.mkdirs()
        val target = fileFor(data.projectId)
        val tmp = File(baseDir, "${target.name}.tmp")
        val root = JSONObject().apply {
            put("projectId", data.projectId)
            put("signature", data.signature)
            put("totalUnits", data.totalUnits)
            put("updatedAt", data.updatedAt)
            put("units", JSONArray().apply {
                data.completedUnits.toSortedMap().forEach { (idx, outline) ->
                    put(JSONObject().apply {
                        put("index", idx)
                        put("outline", AiSchemasAndParsers.serializeOutlineJson(outline))
                    })
                }
            })
        }
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    @Synchronized
    fun clear(projectId: String) {
        val target = fileFor(projectId)
        if (target.exists()) target.delete()
    }

    @Synchronized
    fun hasPdfCheckpoint(projectId: String): Boolean = pdfSectionFileFor(projectId).exists()

    @Synchronized
    fun loadPdfCheckpoint(projectId: String, expectedSignature: String): PdfSectionCheckpointData? {
        val file = pdfSectionFileFor(projectId)
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val sig = root.optString("signature")
            if (sig != expectedSignature) return null
            val total = root.optInt("totalBatches", 0)
            val batchesArr = root.optJSONArray("batches") ?: JSONArray()
            val map = linkedMapOf<Int, List<PdfSectionItem>>()
            for (i in 0 until batchesArr.length()) {
                val item = batchesArr.getJSONObject(i)
                val batchIdx = item.optInt("index", -1)
                val secArr = item.optJSONArray("sections") ?: item.optJSONArray("slides") ?: continue
                if (batchIdx >= 0) {
                    val parsed = (0 until secArr.length()).mapNotNull { sIdx ->
                        secArr.optJSONObject(sIdx)?.let {
                            AiSchemasAndParsers.parseSinglePdfSectionObject(it, sIdx)
                        }
                    }
                    if (parsed.isNotEmpty()) {
                        map[batchIdx] = parsed
                    }
                }
            }
            PdfSectionCheckpointData(
                projectId = projectId,
                signature = sig,
                totalBatches = total,
                completedBatches = map,
                updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
            )
        }.onFailure { err ->
            Log.w(TAG, "Could not parse PDF checkpoint for $projectId: ${err.message}")
        }.getOrNull()
    }

    @Synchronized
    fun savePdfCheckpoint(data: PdfSectionCheckpointData) {
        if (!baseDir.exists()) baseDir.mkdirs()
        val target = pdfSectionFileFor(data.projectId)
        val tmp = File(baseDir, "${target.name}.tmp")
        val root = JSONObject().apply {
            put("projectId", data.projectId)
            put("signature", data.signature)
            put("totalBatches", data.totalBatches)
            put("updatedAt", data.updatedAt)
            put("batches", JSONArray().apply {
                data.completedBatches.toSortedMap().forEach { (idx, sections) ->
                    put(JSONObject().apply {
                        put("index", idx)
                        put("sections", AiSchemasAndParsers.serializePdfSectionListJson(sections).optJSONArray("sections"))
                    })
                }
            })
        }
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    @Synchronized
    fun clearPdfCheckpoint(projectId: String) {
        val target = pdfSectionFileFor(projectId)
        if (target.exists()) target.delete()
    }

    @Synchronized
    fun clearAll(projectId: String) {
        clear(projectId)
        clearPdfCheckpoint(projectId)
    }
}
