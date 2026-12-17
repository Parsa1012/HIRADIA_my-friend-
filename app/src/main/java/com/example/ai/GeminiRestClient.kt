package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiRestClient {

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }

    data class InlineImage(
        val mimeType: String = "image/jpeg",
        val bytes: ByteArray
    )

    data class KeyValidationReport(
        val message: String,
        val latencyMs: Long
    )

    suspend fun validateApiKeyDetailed(
        apiKey: String,
        modelName: String = com.example.security.GeminiModelCatalog.DEFAULT_TEXT_MODEL
    ): Result<KeyValidationReport> = withContext(Dispatchers.IO) {
        runCatching {
            val started = System.currentTimeMillis()
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with OK"))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("maxOutputTokens", 8)
                        .put("temperature", 0.0)
                )
            }
            executePost(
                urlStr = "$BASE_URL/models/${modelName.trim()}:generateContent",
                apiKey = apiKey,
                keyId = "test",
                modelName = modelName.trim(),
                bodyJson = payload.toString(),
                timeoutMs = 25_000
            )
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            KeyValidationReport(message = "OK ($modelName • ${elapsed}ms)", latencyMs = elapsed)
        }
    }

    suspend fun validateApiKey(
        apiKey: String,
        modelName: String = com.example.security.GeminiModelCatalog.DEFAULT_TEXT_MODEL
    ): Result<String> = validateApiKeyDetailed(apiKey, modelName).map { it.message }

    suspend fun generateJson(
        apiKey: String,
        modelName: String,
        promptText: String,
        images: List<GeminiRestClient.InlineImage> = emptyList(),
        responseSchemaJson: JSONObject? = null,
        maxOutputTokens: Int = 8192,
        temperature: Double = 0.25,
        timeoutMs: Int = 55_000,
        keyId: String = ""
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
            put("temperature", temperature)
            if (responseSchemaJson != null) {
                put("response_schema", responseSchemaJson)
            }
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts)
                )
            )
            put("generationConfig", genConfig)
        }

        val responseBody = executePost(
            urlStr = "$BASE_URL/models/$modelName:generateContent",
            apiKey = apiKey,
            keyId = keyId,
            modelName = modelName,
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
        timeoutMs: Int = 70_000,
        keyId: String = ""
    ): Bitmap = withContext(Dispatchers.IO) {
        val framedPrompt = "Generate a visual image file (do not reply with text only). $promptText"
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
            put(JSONObject().put("text", framedPrompt))
        }

        fun buildPayload(includeTextModality: Boolean): String {
            val modalities = JSONArray().apply {
                put("IMAGE")
                if (includeTextModality) put("TEXT")
            }
            return JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", parts)
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put("responseModalities", modalities)
                )
            }.toString()
        }

        val responseBody = try {
            executePost(
                urlStr = "$BASE_URL/models/$modelName:generateContent",
                apiKey = apiKey,
                keyId = keyId,
                modelName = modelName,
                bodyJson = buildPayload(includeTextModality = false),
                timeoutMs = timeoutMs
            )
        } catch (e: InvalidRequestException) {
            val msg = e.userMessageFa.lowercase()
            if ("modalit" in msg || "text" in msg || "image" in msg) {
                executePost(
                    urlStr = "$BASE_URL/models/$modelName:generateContent",
                    apiKey = apiKey,
                    keyId = keyId,
                    modelName = modelName,
                    bodyJson = buildPayload(includeTextModality = true),
                    timeoutMs = timeoutMs
                )
            } else {
                throw e
            }
        }

        val root = JSONObject(responseBody)
        val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        val candidates = root.optJSONArray("candidates")
            ?: throw ImageGenerationException(
                modelName = modelName,
                detail = if (blockReason.isNotBlank()) "Prompt blocked ($blockReason)" else "No candidates returned by image model."
            )

        val fallbackText = StringBuilder()
        var finishReason = ""
        for (c in 0 until candidates.length()) {
            val cand = candidates.optJSONObject(c) ?: continue
            if (finishReason.isBlank()) finishReason = cand.optString("finishReason")
            val contentParts = cand.optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (p in 0 until contentParts.length()) {
                val part = contentParts.optJSONObject(p) ?: continue
                val inlineData = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                val b64 = inlineData?.optString("data").orEmpty()
                if (b64.isNotBlank()) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) return@withContext bmp
                }
                val textPart = part.optString("text")
                if (textPart.isNotBlank() && fallbackText.length < 120) {
                    fallbackText.append(textPart).append(' ')
                }
            }
        }

        val reason = buildString {
            if (finishReason.isNotBlank()) append("finishReason=$finishReason")
            if (fallbackText.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(fallbackText.toString().trim())
            }
            if (isEmpty()) append("Response did not include image bytes.")
        }
        throw ImageGenerationException(modelName = modelName, detail = reason)
    }

    private suspend fun executePost(
        urlStr: String,
        apiKey: String,
        keyId: String,
        modelName: String,
        bodyJson: String,
        timeoutMs: Int
    ): String {
        coroutineContext.ensureActive()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-goog-api-key", apiKey.trim())
        }
        val cancelHook = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { conn.disconnect() }
            }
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
                throw mapHttpError(code, parseRetryAfter(conn), parseApiError(body, code), keyId, modelName)
            }
            return body
        } catch (e: java.net.SocketTimeoutException) {
            coroutineContext.ensureActive()
            throw NetworkTimeoutException(timeoutMs, e.localizedMessage ?: "Socket timeout", e)
        } catch (e: java.net.UnknownHostException) {
            coroutineContext.ensureActive()
            throw NetworkConnectivityException(e.localizedMessage ?: "DNS/Internet unavailable", e)
        } catch (e: java.io.IOException) {
            coroutineContext.ensureActive()
            throw NetworkConnectivityException(e.localizedMessage ?: "Network I/O error", e)
        } finally {
            cancelHook?.dispose()
            conn.disconnect()
        }
    }

    private fun mapHttpError(
        code: Int,
        retryAfterMs: Long?,
        msg: String,
        keyId: String,
        modelName: String
    ): HiradiaAiException {
        val lower = msg.lowercase()
        return when (code) {
            429 -> {
                if ("quota" in lower || "resource_exhausted" in lower || "exhausted" in lower) {
                    QuotaExhaustedException(
                        keyId = keyId,
                        resetDelayMs = (retryAfterMs ?: 60_000L).coerceIn(20_000L, 120_000L),
                        detail = msg
                    )
                } else {
                    RateLimitException(
                        keyId = keyId,
                        retryAfterMs = (retryAfterMs ?: 35_000L).coerceIn(12_000L, 120_000L),
                        detail = msg
                    )
                }
            }
            400 -> InvalidRequestException(modelName, msg)
            401, 403 -> KeyAuthenticationException(keyId, code, msg)
            404 -> ModelNotFoundException(modelName, msg)
            500, 502, 503, 504 -> UpstreamServerException(code, msg)
            else -> UpstreamServerException(code, msg)
        }
    }

    private fun extractTextFromResponse(responseBody: String): String {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates")
            ?: throw UpstreamServerException(502, "Empty Gemini response candidates.")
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
        val rawText = if (!parsedMsg.isNullOrBlank()) {
            "HTTP $code: $parsedMsg"
        } else {
            "HTTP $code: ${body.take(180).ifBlank { "Request failed" }}"
        }
        return sanitizeSensitiveMessage(rawText, 180)
    }
}
