package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val TAG = "WebImageFetcher"
private const val USER_AGENT = "HIRADIA-Academic-PDF/1.1 (Android; scientific-education)"

data class WebImageCandidate(
    val title: String,
    val imageUrl: String,
    val thumbUrl: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val attribution: String,
    val pageUrl: String
)

data class DownloadedWebImage(
    val localPath: String,
    val title: String,
    val attribution: String,
    val sourceUrl: String
)

/**
 * Searches and downloads real, open-license scientific/educational photographs and diagrams
 * over HTTPS from Wikimedia Commons and Wikipedia REST APIs (no 3rd-party API key required).
 */
class WebImageFetcher(private val context: Context) {

    private fun imageDir(): File {
        val dir = File(context.filesDir, "images")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun imageCacheDir(): File {
        val dir = File(context.filesDir, "images_cache")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun stableHash(input: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }

    private fun loadCachedQueryImage(cleanQuery: String): DownloadedWebImage? {
        val metaFile = File(imageCacheDir(), "q_${stableHash(cleanQuery.lowercase())}.json")
        if (!metaFile.exists()) return null
        return runCatching {
            val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
            val localPath = obj.optString("localPath")
            val imgFile = File(localPath)
            if (!imgFile.exists() || imgFile.length() < 1_024L) return null
            DownloadedWebImage(
                localPath = localPath,
                title = obj.optString("title", "Scientific Figure"),
                attribution = obj.optString("attribution", "Wikimedia Commons"),
                sourceUrl = obj.optString("sourceUrl")
            )
        }.getOrNull()
    }

    private fun saveCachedQueryImage(cleanQuery: String, downloaded: DownloadedWebImage) {
        runCatching {
            val metaFile = File(imageCacheDir(), "q_${stableHash(cleanQuery.lowercase())}.json")
            metaFile.writeText(
                JSONObject().apply {
                    put("localPath", downloaded.localPath)
                    put("title", downloaded.title)
                    put("attribution", downloaded.attribution)
                    put("sourceUrl", downloaded.sourceUrl)
                }.toString(),
                Charsets.UTF_8
            )
        }
    }

    suspend fun searchScientificImages(
        query: String,
        limit: Int = 6
    ): List<WebImageCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = sanitizeSearchQuery(query)
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val candidates = mutableListOf<WebImageCandidate>()

        // 1. Wikimedia Commons generator search with imageinfo & attribution metadata
        runCatching {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val apiUrl = "https://commons.wikimedia.org/w/api.php" +
                "?action=query" +
                "&generator=search" +
                "&gsrnamespace=6" +
                "&gsrlimit=${(limit * 2).coerceIn(6, 12)}" +
                "&gsrsearch=$encoded" +
                "&prop=imageinfo" +
                "&iiprop=url|mime|size|extmetadata" +
                "&iiurlwidth=1080" +
                "&format=json"
            val json = fetchGetText(apiUrl)
            candidates += parseWikimediaSearchJson(json, limit)
        }.onFailure { err ->
            Log.w(TAG, "Wikimedia Commons query failed for '$cleanQuery': ${err.message}")
        }

        // 2. Wikipedia page summary lead image fallback when Commons returns few/no raster images
        if (candidates.size < 2) {
            runCatching {
                val wikiCandidate = fetchWikipediaLeadCandidate(cleanQuery)
                if (wikiCandidate != null && candidates.none { it.imageUrl == wikiCandidate.imageUrl }) {
                    candidates += wikiCandidate
                }
            }.onFailure { err ->
                Log.w(TAG, "Wikipedia summary fallback failed for '$cleanQuery': ${err.message}")
            }
        }

        candidates.take(limit)
    }

    suspend fun searchAndDownloadFirst(query: String): DownloadedWebImage? = withContext(Dispatchers.IO) {
        val cleanQuery = sanitizeSearchQuery(query)
        if (cleanQuery.isBlank()) return@withContext null
        loadCachedQueryImage(cleanQuery)?.let { return@withContext it }

        val list = searchScientificImages(cleanQuery, limit = 5)
        for (candidate in list) {
            val downloaded = downloadCandidate(candidate)
            if (downloaded != null) {
                saveCachedQueryImage(cleanQuery, downloaded)
                return@withContext downloaded
            }
        }
        null
    }

    suspend fun downloadCandidate(candidate: WebImageCandidate): DownloadedWebImage? = withContext(Dispatchers.IO) {
        val targetUrl = candidate.thumbUrl.ifBlank { candidate.imageUrl }
        if (!targetUrl.startsWith("https://")) return@withContext null

        val outFile = File(imageDir(), "web_${stableHash(targetUrl)}.jpg")
        if (outFile.exists() && outFile.length() >= 2_048L) {
            return@withContext DownloadedWebImage(
                localPath = outFile.absolutePath,
                title = candidate.title,
                attribution = candidate.attribution.ifBlank { "Wikimedia Commons" },
                sourceUrl = candidate.pageUrl.ifBlank { targetUrl }
            )
        }

        val bytes = runCatching { fetchGetBytes(targetUrl) }.getOrNull() ?: return@withContext null
        if (bytes.size < 2_048) return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth < 240 || bounds.outHeight < 180) return@withContext null

        var sample = 1
        while ((bounds.outWidth / (sample * 2)) >= 1280 && (bounds.outHeight / (sample * 2)) >= 1280) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return@withContext null

        try {
            FileOutputStream(outFile).use { fos ->
                decoded.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
        } finally {
            decoded.recycle()
        }

        DownloadedWebImage(
            localPath = outFile.absolutePath,
            title = candidate.title,
            attribution = candidate.attribution.ifBlank { "Wikimedia Commons" },
            sourceUrl = candidate.pageUrl.ifBlank { targetUrl }
        )
    }

    private fun fetchWikipediaLeadCandidate(query: String): WebImageCandidate? {
        val searchEncoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "https://en.wikipedia.org/w/api.php?action=opensearch&search=$searchEncoded&limit=3&namespace=0&format=json"
        val openSearchRaw = fetchGetText(searchUrl)
        val rootArr = org.json.JSONArray(openSearchRaw)
        val titlesArr = rootArr.optJSONArray(1) ?: return null
        for (i in 0 until titlesArr.length()) {
            val pageTitle = titlesArr.optString(i).trim()
            if (pageTitle.isBlank()) continue
            val slug = URLEncoder.encode(pageTitle.replace(' ', '_'), "UTF-8")
            val summaryJson = runCatching {
                fetchGetText("https://en.wikipedia.org/api/rest_v1/page/summary/$slug")
            }.getOrNull() ?: continue
            val parsed = parseWikipediaSummaryJson(summaryJson)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun fetchGetText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchGetBytes(urlStr: String): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 24_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "image/jpeg,image/png,image/webp,*/*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun sanitizeSearchQuery(raw: String): String =
            raw.replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("[^\\p{L}\\p{N}\\s\\-+]"), " ")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
                .take(80)

        fun parseWikimediaSearchJson(rawJson: String, limit: Int = 6): List<WebImageCandidate> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val out = mutableListOf<WebImageCandidate>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val pageObj = pages.optJSONObject(key) ?: continue
                val infoArr = pageObj.optJSONArray("imageinfo") ?: continue
                val info = infoArr.optJSONObject(0) ?: continue
                val mime = info.optString("mime").lowercase()
                if (mime !in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")) continue

                val width = info.optInt("width", 0)
                val height = info.optInt("height", 0)
                val thumbUrl = info.optString("thumburl")
                val origUrl = info.optString("url")
                val usableUrl = thumbUrl.ifBlank { origUrl }
                if (!usableUrl.startsWith("https://")) continue
                if (width in 1 until 260 || height in 1 until 180) continue

                val cleanTitle = pageObj.optString("title")
                    .removePrefix("File:")
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .trim()

                val extMeta = info.optJSONObject("extmetadata")
                val rawArtist = extMeta?.optJSONObject("Artist")?.optString("value").orEmpty()
                    .replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
                    .take(60)
                val license = extMeta?.optJSONObject("LicenseShortName")?.optString("value").orEmpty().trim()
                val attribution = buildString {
                    append("Wikimedia Commons")
                    if (rawArtist.isNotBlank()) append(" • ").append(rawArtist)
                    if (license.isNotBlank()) append(" (").append(license).append(")")
                }

                out += WebImageCandidate(
                    title = cleanTitle.ifBlank { "Scientific Figure" },
                    imageUrl = origUrl,
                    thumbUrl = usableUrl,
                    mimeType = mime,
                    width = width,
                    height = height,
                    attribution = attribution,
                    pageUrl = info.optString("descriptionurl")
                )
            }
            return out.sortedByDescending { it.width * it.height }.take(limit)
        }

        fun parseWikipediaSummaryJson(rawJson: String): WebImageCandidate? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val thumb = root.optJSONObject("thumbnail") ?: root.optJSONObject("originalimage") ?: return null
            val src = thumb.optString("source")
            if (!src.startsWith("https://")) return null
            val lower = src.lowercase()
            if (lower.endsWith(".svg") || lower.endsWith(".gif")) return null
            val width = thumb.optInt("width", 0)
            val height = thumb.optInt("height", 0)
            if (width in 1 until 240 || height in 1 until 180) return null
            val title = root.optString("title").trim().ifBlank { "Wikipedia Scientific Figure" }
            val pageUrl = root.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page").orEmpty()
            return WebImageCandidate(
                title = title,
                imageUrl = root.optJSONObject("originalimage")?.optString("source").orEmpty().ifBlank { src },
                thumbUrl = src,
                mimeType = if (lower.endsWith(".png")) "image/png" else "image/jpeg",
                width = width,
                height = height,
                attribution = "Wikipedia • $title",
                pageUrl = pageUrl
            )
        }
    }
}
