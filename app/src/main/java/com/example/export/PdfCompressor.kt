package com.example.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.model.PdfCompressionLevel
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class PdfCompressionResult(
    val file: File,
    val originalSizeBytes: Long,
    val compressedSizeBytes: Long,
    val savedPercent: Int,
    val wasReencoded: Boolean
)

/**
 * Automatic PDF compression helper:
 * 1) Pre-compresses/downscales embedded figures to JPEG before writing onto PdfDocument canvas,
 *    keeping all Persian/English StaticLayout typography 100% crisp vector.
 * 2) Automatically verifies total PDF size against per-page budgets and runs an adaptive
 *    PdfRenderer re-pack pass whenever heavy raster payloads exceed the budget.
 */
object PdfCompressor {

    fun decodeCompressedBitmapForPdf(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        level: PdfCompressionLevel
    ): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val maxW = minOf(level.maxImageDim, (targetWidthPx * 2.2f).toInt().coerceAtLeast(480))
        val maxH = minOf(level.maxImageDim, (targetHeightPx * 2.2f).toInt().coerceAtLeast(360))
        var sample = 1
        while ((bounds.outWidth / (sample * 2)) >= maxW && (bounds.outHeight / (sample * 2)) >= maxH) {
            sample *= 2
        }

        val decoded = try {
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            )
        } catch (_: OutOfMemoryError) {
            runCatching {
                BitmapFactory.decodeFile(
                    path,
                    BitmapFactory.Options().apply {
                        inSampleSize = (sample * 2).coerceAtLeast(2)
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                )
            }.getOrNull()
        } ?: return null

        // If the bitmap is still oversized or uncompressed PNG, perform a bounded JPEG quantization round-trip
        val needsResize = decoded.width > maxW || decoded.height > maxH
        val sized = if (needsResize) {
            val scale = minOf(maxW.toFloat() / decoded.width, maxH.toFloat() / decoded.height)
            val scaled = Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true
            )
            decoded.recycle()
            scaled
        } else {
            decoded
        }

        val baos = ByteArrayOutputStream()
        sized.compress(Bitmap.CompressFormat.JPEG, level.jpegQuality, baos)
        sized.recycle()
        val jpegBytes = baos.toByteArray()
        return BitmapFactory.decodeByteArray(
            jpegBytes,
            0,
            jpegBytes.size,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        )
    }

    /**
     * Automatically optimizes [pdfFile] according to [level].
     * Preserves crisp vector PDF directly when already under the target byte budget,
     * and applies adaptive page compression when heavy embedded raster media bloats the file.
     */
    fun autoCompressPdf(
        pdfFile: File,
        level: PdfCompressionLevel,
        preOptimizationEstimatedOriginalBytes: Long = 0L
    ): PdfCompressionResult {
        val rawWrittenSize = pdfFile.length()
        val baselineOriginal = maxOf(rawWrittenSize, preOptimizationEstimatedOriginalBytes)

        if (!pdfFile.exists() || rawWrittenSize <= 0L) {
            return PdfCompressionResult(
                file = pdfFile,
                originalSizeBytes = baselineOriginal,
                compressedSizeBytes = rawWrittenSize,
                savedPercent = computeSavedPercent(baselineOriginal, rawWrittenSize),
                wasReencoded = false
            )
        }

        var pageCount = 1
        val needsPostPass = runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    pageCount = renderer.pageCount.coerceAtLeast(1)
                    val budgetBytes = pageCount.toLong() * level.targetMaxKbPerPage * 1024L
                    rawWrittenSize > budgetBytes
                }
            }
        }.getOrDefault(false)

        if (!needsPostPass) {
            return PdfCompressionResult(
                file = pdfFile,
                originalSizeBytes = baselineOriginal,
                compressedSizeBytes = rawWrittenSize,
                savedPercent = computeSavedPercent(baselineOriginal, rawWrittenSize),
                wasReencoded = false
            )
        }

        val tempCompressed = File(pdfFile.parentFile, "${pdfFile.nameWithoutExtension}_cmp.pdf")
        val success = runCatching {
            val renderScale = when (level) {
                PdfCompressionLevel.HIGH_COMPRESSION -> 1.35f
                PdfCompressionLevel.AUTO_BALANCED -> 1.65f
                PdfCompressionLevel.LIGHT_HIGH_QUALITY -> 2.0f
            }
            val outPdf = PdfDocument()
            try {
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { page ->
                                val pageW = max(1, page.width)
                                val pageH = max(1, page.height)
                                val bmpW = (pageW * renderScale).roundToInt().coerceIn(480, 1480)
                                val bmpH = ((bmpW.toFloat() / pageW) * pageH).roundToInt().coerceAtLeast(360)
                                val rawBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                try {
                                    Canvas(rawBmp).drawColor(Color.WHITE)
                                    page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                    val jpegStream = ByteArrayOutputStream()
                                    rawBmp.compress(Bitmap.CompressFormat.JPEG, level.jpegQuality, jpegStream)
                                    val jpegBytes = jpegStream.toByteArray()
                                    val quantizedBmp = BitmapFactory.decodeByteArray(
                                        jpegBytes,
                                        0,
                                        jpegBytes.size,
                                        BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                                    )
                                    try {
                                        val info = PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create()
                                        val outPage = outPdf.startPage(info)
                                        if (quantizedBmp != null) {
                                            outPage.canvas.drawBitmap(
                                                quantizedBmp,
                                                null,
                                                android.graphics.RectF(0f, 0f, pageW.toFloat(), pageH.toFloat()),
                                                null
                                            )
                                        }
                                        outPdf.finishPage(outPage)
                                    } finally {
                                        quantizedBmp?.recycle()
                                    }
                                } finally {
                                    rawBmp.recycle()
                                }
                            }
                        }
                    }
                }
                FileOutputStream(tempCompressed).use { fos -> outPdf.writeTo(fos) }
            } finally {
                outPdf.close()
            }
            tempCompressed.exists() && tempCompressed.length() in 1 until (rawWrittenSize * 85 / 100)
        }.getOrDefault(false)

        return if (success) {
            val newSize = tempCompressed.length()
            if (pdfFile.exists()) pdfFile.delete()
            tempCompressed.renameTo(pdfFile)
            PdfCompressionResult(
                file = pdfFile,
                originalSizeBytes = baselineOriginal,
                compressedSizeBytes = newSize,
                savedPercent = computeSavedPercent(baselineOriginal, newSize),
                wasReencoded = true
            )
        } else {
            if (tempCompressed.exists()) tempCompressed.delete()
            PdfCompressionResult(
                file = pdfFile,
                originalSizeBytes = baselineOriginal,
                compressedSizeBytes = rawWrittenSize,
                savedPercent = computeSavedPercent(baselineOriginal, rawWrittenSize),
                wasReencoded = false
            )
        }
    }

    fun computeSavedPercent(originalBytes: Long, finalBytes: Long): Int {
        if (originalBytes <= 0L || finalBytes >= originalBytes) return 0
        return (((originalBytes - finalBytes) * 100.0) / originalBytes.toDouble())
            .roundToInt()
            .coerceIn(0, 95)
    }
}
