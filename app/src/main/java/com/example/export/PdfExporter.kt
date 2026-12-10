package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.PresentationStyle
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class PdfExporter(private val context: Context) {

    private val vazirmatnTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.vazirmatn) ?: Typeface.DEFAULT
    }

    private fun exportsDir(): File {
        val dir = File(context.filesDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun exportPresentationPdf(project: HiradiaProject): File = withContext(Dispatchers.IO) {
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]+"), "_").take(32).ifBlank { "hiradia_slides" }
        val outFile = File(exportsDir(), "${safeTitle}_slides_${System.currentTimeMillis()}.pdf")
        val theme = project.settings.presentationStyle
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH

        val width = 960
        val height = 540
        val pdf = PdfDocument()

        try {
            project.slides.forEachIndexed { idx, slide ->
                val pageInfo = PdfDocument.PageInfo.Builder(width, height, idx + 1).create()
                val page = pdf.startPage(pageInfo)
                drawSlidePage(page.canvas, width, height, slide, idx + 1, project.slides.size, theme, isRtl, project.settings.includePageNumbers)
                pdf.finishPage(page)
            }
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
        } finally {
            pdf.close()
        }
        outFile
    }

    suspend fun exportStudyNotesPdf(project: HiradiaProject): File = withContext(Dispatchers.IO) {
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]+"), "_").take(32).ifBlank { "hiradia_notes" }
        val outFile = File(exportsDir(), "${safeTitle}_study_notes_${System.currentTimeMillis()}.pdf")
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH

        val width = 595 // A4 pt
        val height = 842
        val margin = 44f
        val contentWidth = (width - margin * 2).toInt()
        val pdf = PdfDocument()

        try {
            var pageNum = 1
            var pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
            var page = pdf.startPage(pageInfo)
            var canvas = page.canvas
            drawNotesHeader(canvas, width.toFloat(), project, isRtl)
            var y = 148f

            fun newPageIfNeeded(neededHeight: Float) {
                if (y + neededHeight > height - 48f) {
                    drawNotesFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title)
                    pdf.finishPage(page)
                    pageNum++
                    pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
                    page = pdf.startPage(pageInfo)
                    canvas = page.canvas
                    canvas.drawColor(Color.parseColor("#FBF8F1"))
                    y = 46f
                }
            }

            // Summary & Learning Objectives
            project.outline?.let { outline ->
                if (outline.summary.isNotBlank()) {
                    val sumLayout = buildLayout(outline.summary, contentWidth, 11.5f, Color.parseColor("#15201A"), false, isRtl)
                    newPageIfNeeded(sumLayout.height + 36f)
                    y += drawSectionHeading(canvas, if (isRtl) "چکیده علمی منبع" else "Scientific Abstract", margin, y, contentWidth, isRtl)
                    canvas.save()
                    canvas.translate(margin, y)
                    sumLayout.draw(canvas)
                    canvas.restore()
                    y += sumLayout.height + 16f
                }
            }

            project.slides.forEachIndexed { idx, slide ->
                if (idx == 0 && slide.layoutType == SlideLayoutType.TITLE_COVER) return@forEachIndexed
                newPageIfNeeded(130f)

                val heading = if (slide.sourcePageRef.isNotBlank()) {
                    "${slide.title} (${slide.sourcePageRef})"
                } else slide.title
                y += drawSectionHeading(canvas, heading, margin, y, contentWidth, isRtl)

                if (slide.subtitle.isNotBlank()) {
                    val sub = buildLayout(slide.subtitle, contentWidth, 10.5f, Color.parseColor("#8E6E24"), true, isRtl)
                    newPageIfNeeded(sub.height + 8f)
                    canvas.save(); canvas.translate(margin, y); sub.draw(canvas); canvas.restore()
                    y += sub.height + 6f
                }

                if (slide.bodyParagraph.isNotBlank()) {
                    val body = buildLayout(slide.bodyParagraph, contentWidth, 11f, Color.parseColor("#15201A"), false, isRtl)
                    newPageIfNeeded(body.height + 10f)
                    canvas.save(); canvas.translate(margin, y); body.draw(canvas); canvas.restore()
                    y += body.height + 8f
                }

                slide.bullets.forEach { b ->
                    val bLayout = buildLayout("• $b", contentWidth - 10, 10.8f, Color.parseColor("#1F2A24"), false, isRtl)
                    newPageIfNeeded(bLayout.height + 6f)
                    canvas.save(); canvas.translate(margin + 4f, y); bLayout.draw(canvas); canvas.restore()
                    y += bLayout.height + 5f
                }

                slide.processSteps.forEachIndexed { sIdx, step ->
                    val sLayout = buildLayout("${sIdx + 1}. $step", contentWidth - 12, 10.8f, Color.parseColor("#1B3C2B"), false, isRtl)
                    newPageIfNeeded(sLayout.height + 6f)
                    canvas.save(); canvas.translate(margin + 6f, y); sLayout.draw(canvas); canvas.restore()
                    y += sLayout.height + 5f
                }

                if (slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty()) {
                    val tableH = 26f + slide.tableRows.take(6).size * 24f
                    newPageIfNeeded(tableH + 14f)
                    drawPdfTable(canvas, margin, y, contentWidth.toFloat(), slide.tableHeaders, slide.tableRows.take(6), isRtl)
                    y += tableH + 12f
                }

                val imgPath = slide.imagePath ?: slide.originalImagePath
                if (!imgPath.isNullOrBlank() && File(imgPath).exists()) {
                    newPageIfNeeded(210f)
                    drawScaledBitmap(canvas, imgPath, RectF(margin + 30f, y, width - margin - 30f, y + 175f))
                    y += 182f
                    if (slide.imageCaption.isNotBlank()) {
                        val capText = if (slide.isAiGeneratedImage) "${slide.imageCaption} [AI Educational Illustration]" else slide.imageCaption
                        val cap = buildLayout(capText, contentWidth, 9.5f, Color.parseColor("#4B5B52"), false, isRtl)
                        canvas.save(); canvas.translate(margin, y); cap.draw(canvas); canvas.restore()
                        y += cap.height + 10f
                    }
                }
                y += 12f
            }

            // Glossary section
            val terms = project.outline?.terminology.orEmpty()
            if (project.settings.includeGlossary && terms.isNotEmpty()) {
                newPageIfNeeded(90f)
                y += drawSectionHeading(canvas, if (isRtl) "واژه‌نامه علمی دوزبانه" else "Scientific Terminology Glossary", margin, y, contentWidth, isRtl)
                terms.take(25).forEach { t ->
                    val line = buildString {
                        if (t.persian.isNotBlank()) append(t.persian).append(" — ")
                        append(t.english)
                        if (t.latin.isNotBlank()) append(" [").append(t.latin).append("]")
                        if (t.definition.isNotBlank()) append(": ").append(t.definition)
                    }
                    val tLayout = buildLayout(line, contentWidth, 10f, Color.parseColor("#15201A"), false, isRtl)
                    newPageIfNeeded(tLayout.height + 6f)
                    canvas.save(); canvas.translate(margin, y); tLayout.draw(canvas); canvas.restore()
                    y += tLayout.height + 5f
                }
            }

            drawNotesFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title)
            pdf.finishPage(page)
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
        } finally {
            pdf.close()
        }
        outFile
    }

    private fun drawSlidePage(
        canvas: Canvas,
        width: Int,
        height: Int,
        slide: SlideItem,
        pageNum: Int,
        total: Int,
        theme: PresentationStyle,
        isRtl: Boolean,
        includePageNumber: Boolean
    ) {
        val isCover = slide.layoutType == SlideLayoutType.TITLE_COVER
        val bgColor = Color.parseColor(if (isCover) theme.primaryHex else theme.bgHex)
        val titleColor = Color.parseColor(if (isCover) "#FFFFFF" else (slide.customAccentHex ?: theme.primaryHex))
        val bodyColor = Color.parseColor(if (isCover) "#F6F2E9" else theme.textHex)
        val accentColor = Color.parseColor(theme.accentHex)

        canvas.drawColor(bgColor)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawRect(44f, 106f, width - 44f, 109f, accentPaint)

        val titleLayout = buildLayout(slide.title, width - 88, if (isCover) 28f else 22f, titleColor, true, isRtl)
        canvas.save()
        canvas.translate(44f, 30f)
        titleLayout.draw(canvas)
        canvas.restore()

        if (slide.subtitle.isNotBlank()) {
            val subLayout = buildLayout(slide.subtitle, width - 88, 13.5f, accentColor, false, isRtl)
            canvas.save()
            canvas.translate(44f, 80f)
            subLayout.draw(canvas)
            canvas.restore()
        }

        val imgPath = slide.imagePath ?: slide.originalImagePath
        val hasImage = !imgPath.isNullOrBlank() && File(imgPath).exists()
        val textWidth = if (hasImage) 480 else (width - 88)
        val textX = if (hasImage && isRtl) width - 44f - textWidth else 44f
        var curY = 126f

        val textScale = slide.textScale.coerceIn(0.8f, 1.3f)
        if (slide.bodyParagraph.isNotBlank()) {
            val pLayout = buildLayout(slide.bodyParagraph, textWidth, 13.5f * textScale, bodyColor, false, isRtl)
            canvas.save(); canvas.translate(textX, curY); pLayout.draw(canvas); canvas.restore()
            curY += pLayout.height + 10f
        }
        slide.bullets.take(6).forEach { b ->
            val bLayout = buildLayout("• $b", textWidth, 13f * textScale, bodyColor, false, isRtl)
            if (curY + bLayout.height < height - 56f) {
                canvas.save(); canvas.translate(textX, curY); bLayout.draw(canvas); canvas.restore()
                curY += bLayout.height + 7f
            }
        }
        slide.processSteps.take(6).forEachIndexed { idx, step ->
            val sLayout = buildLayout("${idx + 1}. $step", textWidth, 12.5f * textScale, bodyColor, false, isRtl)
            if (curY + sLayout.height < height - 56f) {
                canvas.save(); canvas.translate(textX, curY); sLayout.draw(canvas); canvas.restore()
                curY += sLayout.height + 6f
            }
        }

        if (slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty() && curY < height - 150f) {
            drawPdfTable(canvas, textX, curY + 4f, textWidth.toFloat(), slide.tableHeaders, slide.tableRows.take(4), isRtl)
        }

        if (hasImage && imgPath != null) {
            val imgLeft = if (isRtl) 44f else (width - 44f - 360f)
            val imgRect = RectF(imgLeft, 130f, imgLeft + 360f, 415f)
            drawScaledBitmap(canvas, imgPath, imgRect)
            if (slide.imageCaption.isNotBlank()) {
                val capText = if (slide.isAiGeneratedImage) "${slide.imageCaption} (AI Illustration)" else slide.imageCaption
                val capLayout = buildLayout(capText, 360, 10f, accentColor, false, isRtl)
                canvas.save(); canvas.translate(imgLeft, 424f); capLayout.draw(canvas); canvas.restore()
            }
        }

        val footerText = buildString {
            append("HIRADIA • Science Deck AI")
            if (slide.sourcePageRef.isNotBlank()) append("  |  ${slide.sourcePageRef}")
            if (includePageNumber) append("  |  $pageNum / $total")
        }
        val footerLayout = buildLayout(footerText, width - 88, 9.5f, accentColor, false, isRtl)
        canvas.save(); canvas.translate(44f, height - 30f); footerLayout.draw(canvas); canvas.restore()
    }

    private fun drawNotesHeader(canvas: Canvas, width: Float, project: HiradiaProject, isRtl: Boolean) {
        canvas.drawColor(Color.parseColor("#FBF8F1"))
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        canvas.drawRect(0f, 0f, width, 124f, headerPaint)
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9A24D") }
        canvas.drawRect(0f, 120f, width, 124f, goldPaint)

        val titleLayout = buildLayout(project.title, (width - 88).toInt(), 20f, Color.WHITE, true, isRtl)
        canvas.save(); canvas.translate(44f, 26f); titleLayout.draw(canvas); canvas.restore()

        val sub = "HIRADIA • ${project.outline?.detectedDiscipline.orEmpty().ifBlank { "Academic Study Notes" }}"
        val subLayout = buildLayout(sub, (width - 88).toInt(), 11f, Color.parseColor("#F7EED7"), false, isRtl)
        canvas.save(); canvas.translate(44f, 82f); subLayout.draw(canvas); canvas.restore()
    }

    private fun drawNotesFooter(canvas: Canvas, width: Float, height: Float, pageNum: Int, title: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DAD2C0") }
        canvas.drawLine(44f, height - 34f, width - 44f, height - 34f, paint)
        val footer = buildLayout("HIRADIA • $title  |  Page $pageNum", (width - 88).toInt(), 9f, Color.parseColor("#4B5B52"), false, false)
        canvas.save(); canvas.translate(44f, height - 26f); footer.draw(canvas); canvas.restore()
    }

    private fun drawSectionHeading(canvas: Canvas, text: String, x: Float, y: Float, width: Int, isRtl: Boolean): Float {
        val layout = buildLayout(text, width, 13.5f, Color.parseColor("#1B3C2B"), true, isRtl)
        canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9A24D"); strokeWidth = 1.5f }
        canvas.drawLine(x, y + layout.height + 3f, x + width, y + layout.height + 3f, linePaint)
        return layout.height + 10f
    }

    private fun drawPdfTable(
        canvas: Canvas,
        x: Float,
        y: Float,
        totalWidth: Float,
        headers: List<String>,
        rows: List<List<String>>,
        isRtl: Boolean
    ) {
        val cols = headers.size.coerceAtLeast(1)
        val colW = totalWidth / cols
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEE8DA") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C9A24D")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }

        canvas.drawRect(x, y, x + totalWidth, y + 26f, headerPaint)
        headers.forEachIndexed { idx, h ->
            val cellX = if (isRtl) x + totalWidth - (idx + 1) * colW else x + idx * colW
            val l = buildLayout(h, (colW - 8).toInt().coerceAtLeast(24), 9.5f, Color.WHITE, true, isRtl)
            canvas.save(); canvas.translate(cellX + 4f, y + 5f); l.draw(canvas); canvas.restore()
        }

        var rowY = y + 26f
        rows.forEach { row ->
            canvas.drawRect(x, rowY, x + totalWidth, rowY + 24f, rowPaint)
            canvas.drawRect(x, rowY, x + totalWidth, rowY + 24f, borderPaint)
            for (c in 0 until cols) {
                val cellX = if (isRtl) x + totalWidth - (c + 1) * colW else x + c * colW
                val l = buildLayout(row.getOrElse(c) { "" }, (colW - 8).toInt().coerceAtLeast(24), 9f, Color.parseColor("#15201A"), false, isRtl)
                canvas.save(); canvas.translate(cellX + 4f, rowY + 4f); l.draw(canvas); canvas.restore()
            }
            rowY += 24f
        }
    }

    private fun drawScaledBitmap(canvas: Canvas, path: String, dest: RectF) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val reqW = dest.width().toInt().coerceAtLeast(320)
        val reqH = dest.height().toInt().coerceAtLeast(320)
        while ((bounds.outWidth / (sample * 2)) >= reqW && (bounds.outHeight / (sample * 2)) >= reqH) {
            sample *= 2
        }
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        try {
            val scale = minOf(dest.width() / bmp.width.coerceAtLeast(1), dest.height() / bmp.height.coerceAtLeast(1))
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val left = dest.left + (dest.width() - drawW) / 2f
            val top = dest.top + (dest.height() - drawH) / 2f
            canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            bmp.recycle()
        }
    }

    private fun buildLayout(
        text: String,
        widthPx: Int,
        spSize: Float,
        color: Int,
        bold: Boolean,
        isRtl: Boolean
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = spSize
            typeface = if (bold) Typeface.create(vazirmatnTypeface, Typeface.BOLD) else vazirmatnTypeface
        }
        val alignment = if (isRtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(40))
            .setAlignment(alignment)
            .setLineSpacing(2f, 1.15f)
            .setIncludePad(false)
            .build()
    }
}
