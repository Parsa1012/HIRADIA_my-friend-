package com.example.ai

import android.content.Context
import android.util.Log
import com.example.model.DeckLanguage
import com.example.model.ScientificOutline
import com.example.model.UploadedDocItem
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

class AnalysisCheckpointStore(private val baseDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "analysis_checkpoints"))

    init {
        if (!baseDir.exists()) baseDir.mkdirs()
    }

    fun computeSignature(docs: List<UploadedDocItem>, outputLanguage: DeckLanguage): String {
        val raw = buildString {
            append(outputLanguage.name).append('|')
            docs.forEach { d ->
                append(d.id).append(':')
                append(d.name).append(':')
                append(d.sizeBytes).append(':')
                append(d.pageCount).append(':')
                append(d.pageImagePaths.size).append(';')
            }
        }
        return raw.hashCode().toString()
    }

    private fun fileFor(projectId: String): File {
        val safeId = projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        return File(baseDir, "ckpt_${safeId}.json")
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
}
