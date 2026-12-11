package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiHttpException(
    val statusCode: Int,
    val retryAfterMs: Long?,
    override val message: String
) : Exception(message)

class GeminiRestClient {

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }

    data class InlineImage(
        val mimeType: String = "image/jpeg",
        val bytes: ByteArray
    )

    suspend fun validateApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$BASE_URL/models?pageSize=5").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                setRequestProperty("X-goog-api-key", apiKey.trim())
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = parseApiError(body, code)
                    throw GeminiHttpException(code, parseRetryAfter(conn), msg)
                }
                val models = JSONObject(body).optJSONArray("models")
                val count = models?.length() ?: 0
                "OK ($count+ models accessible)"
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun generateJson(
        apiKey: String,
        modelName: String,
        promptText: String,
        images: List<InlineImage> = emptyList(),
        responseSchemaJson: JSONObject? = null,
        maxOutputTokens: Int = 8192,
        timeoutMs: Int = 35_000
    ): String = withContext(Dispatchers.IO) {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", promptText))
            images.forEach { img ->
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", img.mimeType)
                            .put("data", Base64.encodeToString(img.bytes, Base64.NO_WRAP))
                    )
                )
            }
        }

        val genConfig = JSONObject().apply {
            put("response_mime_type", "application/json")
            put("max_output_tokens", maxOutputTokens)
            put("temperature", 0.2)
            if (responseSchemaJson != null) {
                put("response_schema", responseSchemaJson)
            }
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", genConfig)
        }

        val responseBody = executePost(
            urlStr = "$BASE_URL/models/$modelName:generateContent",
            apiKey = apiKey,
            bodyJson = payload.toString(),
            timeoutMs = timeoutMs
        )
        extractTextFromResponse(responseBody)
    }

    suspend fun generateImage(
        apiKey: String,
        modelName: String,
        promptText: String,
        referenceImage: InlineImage? = null,
        timeoutMs: Int = 60_000
    ): Bitmap = withContext(Dispatchers.IO) {
        val parts = JSONArray().apply {
            if (referenceImage != null) {
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", referenceImage.mimeType)
                            .put("data", Base64.encodeToString(referenceImage.bytes, Base64.NO_WRAP))
                    )
                )
            }
            put(JSONObject().put("text", promptText))
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("IMAGE"))
            )
        }

        val responseBody = executePost(
            urlStr = "$BASE_URL/models/$modelName:generateContent",
            apiKey = apiKey,
            bodyJson = payload.toString(),
            timeoutMs = timeoutMs
        )

        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates") ?: error("No candidates returned by image model.")
        for (c in 0 until candidates.length()) {
            val contentParts = candidates.optJSONObject(c)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: continue
            for (p in 0 until contentParts.length()) {
                val part = contentParts.optJSONObject(p) ?: continue
                val inlineData = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                val b64 = inlineData?.optString("data").orEmpty()
                if (b64.isNotBlank()) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) return@withContext bmp
                }
            }
        }
        error("Gemini image response did not include image bytes.")
    }

    private fun executePost(
        urlStr: String,
        apiKey: String,
        bodyJson: String,
        timeoutMs: Int
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-goog-api-key", apiKey.trim())
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(bodyJson)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                throw GeminiHttpException(code, parseRetryAfter(conn), parseApiError(body, code))
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun extractTextFromResponse(responseBody: String): String {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates")
            ?: throw GeminiHttpException(502, null, "Empty Gemini response candidates.")
        val sb = StringBuilder()
        val first = candidates.optJSONObject(0)
        val parts = first?.optJSONObject("content")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (t.isNotBlank()) sb.append(t)
            }
        }
        val raw = sb.toString().trim()
        // Strip accidental markdown fences if any
        return raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    private fun parseRetryAfter(conn: HttpURLConnection): Long? {
        val header = conn.getHeaderField("Retry-After")?.trim() ?: return null
        val secs = header.toLongOrNull() ?: return null
        return secs * 1000L
    }

    private fun parseApiError(body: String, code: Int): String {
        val parsedMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()
        return if (!parsedMsg.isNullOrBlank()) {
            "HTTP $code: $parsedMsg"
        } else {
            "HTTP $code: ${body.take(180).ifBlank { "Request failed" }}"
        }
    }
}
