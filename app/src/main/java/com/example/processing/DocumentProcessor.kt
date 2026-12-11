package com.example.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import com.example.model.DocFormat
import com.example.model.UploadedDocItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DocumentProcessor(private val context: Context) {

    companion object {
        const val MAX_FILE_SIZE_BYTES = 25L * 1024L * 1024L
        private const val MAX_PDF_RENDER_PAGES = 16
        private const val TARGET_RENDER_WIDTH_PX = 1080
        private const val MAX_EMBEDDED_IMAGES = 12
    }

    data class OptimizedImagePayload(
        val bytes: ByteArray,
        val originalSizeBytes: Long,
        val optimizedSizeBytes: Long
    )

    private fun imageDir(): File {
        val dir = File(context.filesDir, "images")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun processUri(
        uri: Uri,
        onProgress: (String) -> Unit = {}
    ): Result<UploadedDocItem> = withContext(Dispatchers.IO) {
        runCatching {
            val meta = readDisplayNameAndSize(uri)
            val name = meta.first
            val size = meta.second
            if (size > MAX_FILE_SIZE_BYTES) {
                error("File '$name' exceeds 25 MB limit (${formatSize(size)}).")
            }
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val ext = name.substringAfterLast('.', "").lowercase()
            val format = detectFormat(ext, mime)
                ?: error("Unsupported format for '$name'. Allowed: PDF, DOCX, PPTX, JPG, JPEG, PNG.")

            onProgress("Extracting $name...")
            when (format) {
                DocFormat.PDF -> processPdf(uri, name, mime, size, onProgress)
                DocFormat.DOCX -> processDocx(uri, name, mime, size, onProgress)
                DocFormat.PPTX -> processPptx(uri, name, mime, size, onProgress)
                DocFormat.IMAGE -> processImage(uri, name, mime, size)
            }
        }
    }

    private fun detectFormat(ext: String, mime: String): DocFormat? = when {
        ext == "pdf" || mime == "application/pdf" -> DocFormat.PDF
        ext == "docx" || mime.contains("wordprocessingml") -> DocFormat.DOCX
        ext == "pptx" || mime.contains("presentationml") -> DocFormat.PPTX
        ext in listOf("jpg", "jpeg", "png") || mime.startsWith("image/") -> DocFormat.IMAGE
        else -> null
    }

    private fun readDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }
        val resolvedName = name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "document_${System.currentTimeMillis()}"
        if (size <= 0L && uri.scheme == "file") {
            size = uri.path?.let { File(it).length() } ?: 0L
        }
        return resolvedName to size
    }

    private suspend fun processPdf(
        uri: Uri,
        name: String,
        mime: String,
        size: Long,
        onProgress: (String) -> Unit
    ): UploadedDocItem {
        val tempPdf = File(context.cacheDir, "tmp_${UUID.randomUUID()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempPdf).use { output -> input.copyTo(output) }
        } ?: error("Unable to open PDF stream.")

        val pageImagePaths = mutableListOf<String>()
        val snippets = mutableListOf<String>()
        var totalPages = 0
        var lowContrastPages = 0

        try {
            ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    totalPages = renderer.pageCount
                    val pagesToRender = min(totalPages, MAX_PDF_RENDER_PAGES)
                    for (pageIndex in 0 until pagesToRender) {
                        currentCoroutineContext().ensureActive()
                        onProgress("Rendering PDF page ${pageIndex + 1}/$pagesToRender...")
                        renderer.openPage(pageIndex).use { page ->
                            val scale = TARGET_RENDER_WIDTH_PX.toFloat() / max(1, page.width).toFloat()
                            val targetW = TARGET_RENDER_WIDTH_PX
                            val targetH = max(1, (page.height * scale).toInt()).coerceAtMost(2000)
                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                if (estimateSharpnessScore(bitmap) < 6.0) {
                                    lowContrastPages++
                                }

                                val outFile = File(imageDir(), "pdf_p${pageIndex + 1}_${UUID.randomUUID().toString().take(6)}.jpg")
                                FileOutputStream(outFile).use { fos ->
                                    bitmap.compress(Bitmap.CompressFormat.JPEG, 78, fos)
                                }
                                pageImagePaths += outFile.absolutePath
                                snippets += "Page ${pageIndex + 1} (${page.width}x${page.height} pt)"
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        } finally {
            tempPdf.delete()
        }

        val truncationNote = if (totalPages > MAX_PDF_RENDER_PAGES) {
            "Processed first $MAX_PDF_RENDER_PAGES of $totalPages pages to optimize device memory. "
        } else ""
        val qualityWarning = buildString {
            append(truncationNote)
            if (lowContrastPages > 0) {
                append("Detected $lowContrastPages scanned or low-contrast page(s); Gemini Vision OCR will be used.")
            }
        }.ifBlank { null }

        return UploadedDocItem(
            uriString = uri.toString(),
            name = name,
            mimeType = mime.ifBlank { "application/pdf" },
            sizeBytes = size,
            format = DocFormat.PDF,
            pageCount = totalPages,
            extractedText = buildString {
                append("PDF Document: $name ($totalPages pages). ")
                append("Use multimodal page images attached for complete OCR, tables, equations, and diagram extraction.")
            },
            pageSnippets = snippets,
            pageImagePaths = pageImagePaths,
            isScannedOrLowQuality = true,
            qualityWarning = qualityWarning
        )
    }

    private suspend fun processDocx(
        uri: Uri,
        name: String,
        mime: String,
        size: Long,
        onProgress: (String) -> Unit
    ): UploadedDocItem {
        val textBuilder = StringBuilder()
        val snippets = mutableListOf<String>()
        val embeddedImages = mutableListOf<String>()

        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    val entryName = entry.name
                    if (entryName == "word/document.xml") {
                        onProgress("Parsing DOCX text & tables...")
                        val extracted = parseDocxXml(zip)
                        textBuilder.append(extracted)
                        extracted.chunked(700).take(12).forEachIndexed { idx, chunk ->
                            snippets += "Section ${idx + 1}: ${chunk.take(140)}..."
                        }
                    } else if (entryName.startsWith("word/media/") &&
                        isSupportedImageName(entryName) &&
                        embeddedImages.size < MAX_EMBEDDED_IMAGES
                    ) {
                        saveZipImage(zip, "docx")?.let { embeddedImages += it }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Unable to open DOCX stream.")

        val text = textBuilder.toString().trim()
        val warning = if (text.length < 40 && embeddedImages.isNotEmpty()) {
            "DOCX contains minimal selectable text and ${embeddedImages.size} embedded image(s); Vision OCR will analyze images."
        } else null

        return UploadedDocItem(
            uriString = uri.toString(),
            name = name,
            mimeType = mime,
            sizeBytes = size,
            format = DocFormat.DOCX,
            pageCount = max(1, snippets.size),
            extractedText = text.ifBlank { "DOCX file with ${embeddedImages.size} embedded images." },
            pageSnippets = snippets,
            pageImagePaths = embeddedImages,
            isScannedOrLowQuality = text.length < 40,
            qualityWarning = warning
        )
    }

    private suspend fun processPptx(
        uri: Uri,
        name: String,
        mime: String,
        size: Long,
        onProgress: (String) -> Unit
    ): UploadedDocItem {
        val slideTexts = sortedMapOf<Int, String>()
        val embeddedImages = mutableListOf<String>()

        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    val entryName = entry.name
                    val slideMatch = Regex("ppt/slides/slide(\\d+)\\.xml").matchEntire(entryName)
                    if (slideMatch != null) {
                        val slideNum = slideMatch.groupValues[1].toIntOrNull() ?: 0
                        onProgress("Reading PPTX slide $slideNum...")
                        slideTexts[slideNum] = parsePptxSlideXml(zip)
                    } else if (entryName.startsWith("ppt/media/") &&
                        isSupportedImageName(entryName) &&
                        embeddedImages.size < MAX_EMBEDDED_IMAGES
                    ) {
                        saveZipImage(zip, "pptx")?.let { embeddedImages += it }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Unable to open PPTX stream.")

        val combined = buildString {
            slideTexts.forEach { (num, body) ->
                appendLine("[Slide $num]")
                appendLine(body)
                appendLine()
            }
        }.trim()

        val snippets = slideTexts.entries.take(12).map { (num, body) ->
            "Slide $num: ${body.replace('\n', ' ').take(140)}"
        }

        return UploadedDocItem(
            uriString = uri.toString(),
            name = name,
            mimeType = mime,
            sizeBytes = size,
            format = DocFormat.PPTX,
            pageCount = max(1, slideTexts.size),
            extractedText = combined.ifBlank { "PPTX presentation with ${embeddedImages.size} media assets." },
            pageSnippets = snippets,
            pageImagePaths = embeddedImages,
            isScannedOrLowQuality = combined.length < 40,
            qualityWarning = if (combined.length < 40) "Low text density detected in PPTX; check slide images." else null
        )
    }

    private fun processImage(
        uri: Uri,
        name: String,
        mime: String,
        size: Long
    ): UploadedDocItem {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1400, 1400)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: error("Unable to decode image '$name'.")

        val outFile = File(imageDir(), "src_${UUID.randomUUID().toString().take(8)}.jpg")
        val sharpness: Double
        try {
            sharpness = estimateSharpnessScore(bitmap)
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
        } finally {
            bitmap.recycle()
        }

        val lowRes = bounds.outWidth < 700 || bounds.outHeight < 500
        val blurry = sharpness < 8.0
        val warning = when {
            lowRes && blurry -> "Low resolution (${bounds.outWidth}x${bounds.outHeight}) and soft focus detected. Some labels may be uncertain."
            lowRes -> "Low resolution (${bounds.outWidth}x${bounds.outHeight}). Small scientific labels may require manual verification."
            blurry -> "Image appears slightly blurry or low-contrast. Gemini Vision will mark unclear terms as uncertain."
            else -> null
        }

        return UploadedDocItem(
            uriString = uri.toString(),
            name = name,
            mimeType = mime.ifBlank { "image/jpeg" },
            sizeBytes = size,
            format = DocFormat.IMAGE,
            pageCount = 1,
            extractedText = "Textbook/Diagram Image: $name (${bounds.outWidth}x${bounds.outHeight} px). Analyze visually with Gemini.",
            pageSnippets = listOf("Image ${bounds.outWidth}x${bounds.outHeight}px"),
            pageImagePaths = listOf(outFile.absolutePath),
            isScannedOrLowQuality = lowRes || blurry,
            qualityWarning = warning
        )
    }

    private fun parseDocxXml(stream: InputStream): String {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, "UTF-8")
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "w:t" -> sb.append(parser.nextText())
                        "w:tab" -> sb.append(" | ")
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "w:p", "w:tr" -> sb.append('\n')
                        "w:tc" -> sb.append(" | ")
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString().replace(Regex("\n{3,}"), "\n\n")
    }

    private fun parsePptxSlideXml(stream: InputStream): String {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, "UTF-8")
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "a:t") {
                sb.append(parser.nextText()).append(' ')
            } else if (event == XmlPullParser.END_TAG && parser.name == "a:p") {
                sb.append('\n')
            }
            event = parser.next()
        }
        return sb.toString().trim()
    }

    private fun saveZipImage(zip: ZipInputStream, prefix: String): String? {
        val bytes = zip.readBytes()
        if (bytes.size < 1024) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1280, 1280)
        val bmp = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val outFile = File(imageDir(), "${prefix}_${UUID.randomUUID().toString().take(8)}.jpg")
        try {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
        } finally {
            bmp.recycle()
        }
        return outFile.absolutePath
    }

    private fun isSupportedImageName(entryName: String): Boolean {
        val lower = entryName.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        if (height > reqH || width > reqW) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / inSampleSize) >= reqH && (halfW / inSampleSize) >= reqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun estimateSharpnessScore(bitmap: Bitmap): Double {
        val stepX = max(1, bitmap.width / 80)
        val stepY = max(1, bitmap.height / 80)
        var totalDiff = 0L
        var samples = 0L
        var y = stepY
        while (y < bitmap.height - stepY) {
            var x = stepX
            while (x < bitmap.width - stepX) {
                val c = bitmap.getPixel(x, y)
                val cx = bitmap.getPixel(x + stepX, y)
                val cy = bitmap.getPixel(x, y + stepY)
                val l = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
                val lx = (Color.red(cx) + Color.green(cx) + Color.blue(cx)) / 3
                val ly = (Color.red(cy) + Color.green(cy) + Color.blue(cy)) / 3
                totalDiff += abs(l - lx) + abs(l - ly)
                samples += 2
                x += stepX
            }
            y += stepY
        }
        return if (samples == 0L) 10.0 else totalDiff.toDouble() / samples.toDouble()
    }

    fun loadScaledBitmap(path: String, maxDim: Int = 1024): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim, maxDim)
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun optimizeImageForUploadBytes(
        path: String,
        maxDim: Int = 1024,
        maxBytes: Int = 220_000
    ): OptimizedImagePayload? {
        val file = File(path)
        if (!file.exists()) return null
        val originalSize = file.length()
        val bmp = loadScaledBitmap(path, maxDim) ?: return null
        return try {
            val scaled = if (bmp.width > maxDim || bmp.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height)
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * ratio).toInt().coerceAtLeast(1),
                    (bmp.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else bmp

            var quality = 80
            var bytes = ByteArray(0)
            while (quality >= 52) {
                val out = java.io.ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                bytes = out.toByteArray()
                if (bytes.size <= maxBytes) break
                quality -= 12
            }
            if (scaled !== bmp) scaled.recycle()
            OptimizedImagePayload(
                bytes = bytes,
                originalSizeBytes = originalSize,
                optimizedSizeBytes = bytes.size.toLong()
            )
        } finally {
            bmp.recycle()
        }
    }

    fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format("%.1f MB", bytes / (1024f * 1024f))
        }
    }
}
