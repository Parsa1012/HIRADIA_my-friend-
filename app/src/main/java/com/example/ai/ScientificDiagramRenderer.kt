package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.DeckLanguage
import com.example.model.PresentationStyle
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Generates clean, high-resolution (1080x840) schematic scientific diagrams directly from
 * a slide's verified extracted concepts, process steps, or comparison matrices whenever
 * a slide benefits from a structured diagram or cloud image synthesis is unavailable.
 */
class ScientificDiagramRenderer(private val context: Context) {

    private val vazirmatn: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.vazirmatn) ?: Typeface.DEFAULT
    }

    private fun outputDir(): File {
        val dir = File(context.filesDir, "images")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun renderSlideSchematic(
        slide: SlideItem,
        style: PresentationStyle,
        language: DeckLanguage
    ): String? {
        val hasProcess = slide.processSteps.isNotEmpty()
        val hasTable = slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty()
        val hasConcepts = slide.bullets.isNotEmpty() || slide.bilingualTerms.isNotEmpty()
        if (!hasProcess && !hasTable && !hasConcepts && slide.bodyParagraph.isBlank()) return null

        val width = 1080
        val height = 840
        val isRtl = language != DeckLanguage.ENGLISH
        val primary = Color.parseColor(style.primaryHex)
        val accent = Color.parseColor(style.accentHex)
        val bg = Color.parseColor(if (style.bgHex.equals("#121E18", true)) "#16261E" else "#F9F6EE")
        val cardBg = Color.parseColor(if (style.bgHex.equals("#121E18", true)) "#1F352A" else "#FFFFFF")
        val textCol = Color.parseColor(if (style.bgHex.equals("#121E18", true)) "#F2EDE2" else "#15201A")

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(bg)

            // Subtle scientific dot grid
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                alpha = 32
            }
            var gx = 36f
            while (gx < width) {
                var gy = 36f
                while (gy < height) {
                    canvas.drawCircle(gx, gy, 2.2f, dotPaint)
                    gy += 44f
                }
                gx += 44f
            }

            // Header badge bar
            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
            canvas.drawRoundRect(RectF(36f, 28f, width - 36f, 114f), 22f, 22f, headerPaint)
            val titleLayout = buildRtlSafeLayout(
                text = slide.title.ifBlank { "نمودار علمی" },
                widthPx = width - 120,
                spSize = 27f,
                color = Color.WHITE,
                bold = true,
                isRtl = isRtl
            )
            canvas.save()
            canvas.translate(60f, 38f + ((76f - titleLayout.height).coerceAtLeast(0f) / 2f))
            titleLayout.draw(canvas)
            canvas.restore()

            when {
                hasProcess -> drawProcessDiagram(canvas, width, height, slide, primary, accent, cardBg, textCol, isRtl)
                hasTable -> drawMatrixDiagram(canvas, width, height, slide, primary, accent, cardBg, textCol, isRtl)
                else -> drawConceptMap(canvas, width, height, slide, primary, accent, cardBg, textCol, isRtl)
            }

            val file = File(outputDir(), "diag_${UUID.randomUUID().toString().take(8)}.png")
            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            file.absolutePath
        } finally {
            bitmap.recycle()
        }
    }

    private fun drawProcessDiagram(
        canvas: Canvas,
        width: Int,
        height: Int,
        slide: SlideItem,
        primary: Int,
        accent: Int,
        cardBg: Int,
        textCol: Int,
        isRtl: Boolean
    ) {
        val steps = slide.processSteps.take(5)
        val topY = 148f
        val availableH = height - topY - 46f
        val gap = 22f
        val cardH = ((availableH - gap * (steps.size - 1)) / steps.size.coerceAtLeast(1)).coerceIn(88f, 128f)
        val left = 54f
        val right = width - 54f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        val arrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }

        steps.forEachIndexed { idx, step ->
            val y = topY + idx * (cardH + gap)
            val rect = RectF(left, y, right, y + cardH)
            canvas.drawRoundRect(rect, 20f, 20f, fillPaint)
            canvas.drawRoundRect(rect, 20f, 20f, strokePaint)

            val badgeSize = 54f
            val badgeCx = if (isRtl) right - 46f else left + 46f
            val badgeCy = y + cardH / 2f
            canvas.drawCircle(badgeCx, badgeCy, badgeSize / 2f, badgePaint)

            val numLayout = buildRtlSafeLayout(
                text = "${idx + 1}",
                widthPx = 44,
                spSize = 23f,
                color = Color.WHITE,
                bold = true,
                isRtl = false,
                center = true
            )
            canvas.save()
            canvas.translate(badgeCx - 22f, badgeCy - numLayout.height / 2f)
            numLayout.draw(canvas)
            canvas.restore()

            val textW = (right - left - 122f).toInt().coerceAtLeast(200)
            val textX = if (isRtl) left + 22f else left + 92f
            val stepLayout = buildRtlSafeLayout(step, textW, 21f, textCol, false, isRtl)
            canvas.save()
            canvas.translate(textX, y + ((cardH - stepLayout.height).coerceAtLeast(8f) / 2f))
            stepLayout.draw(canvas)
            canvas.restore()

            if (idx < steps.lastIndex) {
                val ax = width / 2f
                val ay1 = y + cardH + 2f
                val ay2 = y + cardH + gap - 4f
                canvas.drawLine(ax, ay1, ax, ay2 - 5f, arrowPaint)
                val path = Path().apply {
                    moveTo(ax, ay2)
                    lineTo(ax - 9f, ay2 - 12f)
                    lineTo(ax + 9f, ay2 - 12f)
                    close()
                }
                canvas.drawPath(path, arrowHeadPaint)
            }
        }
    }

    private fun drawMatrixDiagram(
        canvas: Canvas,
        width: Int,
        height: Int,
        slide: SlideItem,
        primary: Int,
        accent: Int,
        cardBg: Int,
        textCol: Int,
        isRtl: Boolean
    ) {
        val headers = slide.tableHeaders.take(4)
        val rows = slide.tableRows.take(5)
        val cols = headers.size.coerceAtLeast(1)
        val left = 42f
        val totalW = width - 84f
        val colW = totalW / cols
        var curY = 152f

        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
        val rowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }

        val headerLayouts = headers.map {
            buildRtlSafeLayout(it, (colW - 20f).toInt().coerceAtLeast(60), 19f, Color.WHITE, true, isRtl)
        }
        val headerH = ((headerLayouts.maxOfOrNull { it.height } ?: 34) + 28f).coerceAtLeast(64f)
        canvas.drawRoundRect(RectF(left, curY, left + totalW, curY + headerH), 14f, 14f, headerBg)
        headerLayouts.forEachIndexed { idx, l ->
            val cx = if (isRtl) left + totalW - (idx + 1) * colW else left + idx * colW
            canvas.save()
            canvas.translate(cx + 10f, curY + (headerH - l.height) / 2f)
            l.draw(canvas)
            canvas.restore()
        }
        curY += headerH + 10f

        rows.forEach { r ->
            if (curY > height - 90f) return@forEach
            val cellLayouts = (0 until cols).map { c ->
                buildRtlSafeLayout(r.getOrElse(c) { "" }, (colW - 20f).toInt().coerceAtLeast(60), 18f, textCol, false, isRtl)
            }
            val rowH = ((cellLayouts.maxOfOrNull { it.height } ?: 32) + 24f).coerceIn(58f, 130f)
            val rect = RectF(left, curY, left + totalW, curY + rowH)
            canvas.drawRoundRect(rect, 12f, 12f, rowBg)
            canvas.drawRoundRect(rect, 12f, 12f, border)
            cellLayouts.forEachIndexed { c, l ->
                val cx = if (isRtl) left + totalW - (c + 1) * colW else left + c * colW
                canvas.save()
                canvas.translate(cx + 10f, curY + (rowH - l.height) / 2f)
                l.draw(canvas)
                canvas.restore()
            }
            curY += rowH + 8f
        }
    }

    private fun drawConceptMap(
        canvas: Canvas,
        width: Int,
        height: Int,
        slide: SlideItem,
        primary: Int,
        accent: Int,
        cardBg: Int,
        textCol: Int,
        isRtl: Boolean
    ) {
        val items = buildList {
            slide.bullets.forEach { add(it) }
            if (isEmpty() && slide.bilingualTerms.isNotEmpty()) {
                slide.bilingualTerms.forEach { t ->
                    add("${t.persian.ifBlank { t.english }}: ${t.definition}".trim(':', ' '))
                }
            }
            if (isEmpty() && slide.bodyParagraph.isNotBlank()) {
                slide.bodyParagraph.split('.', '،', '؛').map { it.trim() }.filter { it.length > 8 }.forEach { add(it) }
            }
        }.take(4)

        val centerCx = width / 2f
        val centerCy = height * 0.44f
        val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
        val hubBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val connectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            strokeWidth = 3.5f
        }
        val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val nodeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primary
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }

        val nodeRects = when (items.size) {
            1 -> listOf(RectF(180f, 520f, width - 180f, 700f))
            2 -> listOf(
                RectF(56f, 500f, width / 2f - 28f, 720f),
                RectF(width / 2f + 28f, 500f, width - 56f, 720f)
            )
            3 -> listOf(
                RectF(50f, 155f, width / 2f - 140f, 345f),
                RectF(width / 2f + 140f, 155f, width - 50f, 345f),
                RectF(170f, 560f, width - 170f, 760f)
            )
            else -> listOf(
                RectF(44f, 150f, width / 2f - 150f, 355f),
                RectF(width / 2f + 150f, 150f, width - 44f, 355f),
                RectF(44f, 535f, width / 2f - 150f, 755f),
                RectF(width / 2f + 150f, 535f, width - 44f, 755f)
            )
        }

        nodeRects.forEach { r ->
            canvas.drawLine(centerCx, centerCy, r.centerX(), r.centerY(), connectorPaint)
        }

        // Draw central hub
        val hubRect = RectF(centerCx - 165f, centerCy - 84f, centerCx + 165f, centerCy + 84f)
        canvas.drawRoundRect(hubRect, 30f, 30f, hubPaint)
        canvas.drawRoundRect(hubRect, 30f, 30f, hubBorder)
        val centerText = slide.subtitle.ifBlank { slide.title }.take(70)
        val hubLayout = buildRtlSafeLayout(centerText, 290, 21f, Color.WHITE, true, isRtl, center = true)
        canvas.save()
        canvas.translate(hubRect.left + 20f, centerCy - hubLayout.height / 2f)
        hubLayout.draw(canvas)
        canvas.restore()

        // Draw peripheral concept nodes
        items.forEachIndexed { idx, txt ->
            val r = nodeRects.getOrNull(idx) ?: return@forEachIndexed
            canvas.drawRoundRect(r, 22f, 22f, nodePaint)
            canvas.drawRoundRect(r, 22f, 22f, nodeBorder)
            val l = buildRtlSafeLayout(txt, (r.width() - 32f).toInt().coerceAtLeast(100), 19f, textCol, false, isRtl)
            canvas.save()
            canvas.translate(r.left + 16f, r.top + ((r.height() - l.height).coerceAtLeast(12f) / 2f))
            l.draw(canvas)
            canvas.restore()
        }
    }

    private fun buildRtlSafeLayout(
        text: String,
        widthPx: Int,
        spSize: Float,
        color: Int,
        bold: Boolean,
        isRtl: Boolean,
        center: Boolean = false
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = spSize
            typeface = if (bold) Typeface.create(vazirmatn, Typeface.BOLD) else vazirmatn
        }
        val alignment = when {
            center -> Layout.Alignment.ALIGN_CENTER
            else -> Layout.Alignment.ALIGN_NORMAL
        }
        val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(40))
            .setAlignment(alignment)
            .setTextDirection(dir)
            .setLineSpacing(2f, 1.2f)
            .setIncludePad(false)
            .build()
    }
}
