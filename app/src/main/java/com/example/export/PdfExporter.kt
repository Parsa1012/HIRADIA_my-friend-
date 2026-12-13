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
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.PresentationStyle
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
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
                currentCoroutineContext().ensureActive()
                if (idx > 0 && idx % 3 == 0) yield()
                val pageInfo = PdfDocument.PageInfo.Builder(width, height, idx + 1).create()
                val page = pdf.startPage(pageInfo)
                drawSlidePage(
                    canvas = page.canvas,
                    width = width,
                    height = height,
                    slide = slide,
                    pageNum = idx + 1,
                    total = project.slides.size,
                    theme = theme,
                    isRtl = isRtl,
                    includePageNumber = project.settings.includePageNumbers
                )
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
        val margin = 42f
        val contentWidth = (width - margin * 2).toInt()
        val bottomGuard = height - 48f
        val pdf = PdfDocument()

        try {
            var pageNum = 1
            var pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
            var page = pdf.startPage(pageInfo)
            var canvas = page.canvas
            var y = drawNotesCoverHeader(canvas, width.toFloat(), project, isRtl)

            fun startNextPage() {
                drawNotesFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title, isRtl)
                pdf.finishPage(page)
                pageNum++
                pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
                page = pdf.startPage(pageInfo)
                canvas = page.canvas
                drawNotesRunningHeader(canvas, width.toFloat(), project, isRtl)
                y = 58f
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > bottomGuard) {
                    startNextPage()
                }
            }

            // Executive Scientific Abstract + Learning Objectives Callouts
            project.outline?.let { outline ->
                if (outline.summary.isNotBlank()) {
                    val headingTxt = if (isRtl) "چکیده علمی منبع" else "Scientific Abstract"
                    val sumLayout = buildLayout(outline.summary, contentWidth - 28, 10.8f, Color.parseColor("#15201A"), false, isRtl)
                    val boxH = sumLayout.height + 44f
                    ensureSpace(boxH + 12f)
                    drawCalloutBox(
                        canvas = canvas,
                        x = margin,
                        y = y,
                        w = contentWidth.toFloat(),
                        h = boxH,
                        fillColor = Color.parseColor("#EDF3EE"),
                        accentColor = Color.parseColor("#1B3C2B"),
                        isRtl = isRtl
                    )
                    val hLayout = buildLayout(headingTxt, contentWidth - 28, 11.5f, Color.parseColor("#1B3C2B"), true, isRtl)
                    canvas.save(); canvas.translate(margin + 14f, y + 12f); hLayout.draw(canvas); canvas.restore()
                    canvas.save(); canvas.translate(margin + 14f, y + 18f + hLayout.height); sumLayout.draw(canvas); canvas.restore()
                    y += boxH + 14f
                }

                if (outline.learningObjectives.isNotEmpty() && project.settings.includeObjectives) {
                    val objTitle = if (isRtl) "اهداف کلیدی یادگیری" else "Learning Objectives"
                    val objLines = outline.learningObjectives.take(6).mapIndexed { idx, obj ->
                        "${toLocalizedNumber(idx + 1, isRtl)}. $obj"
                    }
                    val objText = objLines.joinToString("\n")
                    val objLayout = buildLayout(objText, contentWidth - 28, 10.3f, Color.parseColor("#2B2415"), false, isRtl)
                    val boxH = objLayout.height + 42f
                    ensureSpace(boxH + 12f)
                    drawCalloutBox(
                        canvas = canvas,
                        x = margin,
                        y = y,
                        w = contentWidth.toFloat(),
                        h = boxH,
                        fillColor = Color.parseColor("#FBF4E2"),
                        accentColor = Color.parseColor("#C9A24D"),
                        isRtl = isRtl
                    )
                    val hLayout = buildLayout(objTitle, contentWidth - 28, 11.2f, Color.parseColor("#8E6E24"), true, isRtl)
                    canvas.save(); canvas.translate(margin + 14f, y + 11f); hLayout.draw(canvas); canvas.restore()
                    canvas.save(); canvas.translate(margin + 14f, y + 16f + hLayout.height); objLayout.draw(canvas); canvas.restore()
                    y += boxH + 16f
                }
            }

            var sectionSeq = 0
            project.slides.forEachIndexed { idx, slide ->
                currentCoroutineContext().ensureActive()
                if (idx > 0) yield()
                if (idx == 0 && slide.layoutType == SlideLayoutType.TITLE_COVER) return@forEachIndexed
                sectionSeq++

                ensureSpace(96f)
                y += drawEditorialSectionHeading(
                    canvas = canvas,
                    number = sectionSeq,
                    title = slide.title.ifBlank { if (isRtl) "بخش علمی" else "Scientific Section" },
                    pageRef = slide.sourcePageRef,
                    x = margin,
                    y = y,
                    width = contentWidth,
                    isRtl = isRtl
                )

                if (slide.subtitle.isNotBlank()) {
                    val sub = buildLayout(slide.subtitle, contentWidth - 8, 10.5f, Color.parseColor("#8E6E24"), true, isRtl)
                    ensureSpace(sub.height + 8f)
                    canvas.save(); canvas.translate(margin + 4f, y); sub.draw(canvas); canvas.restore()
                    y += sub.height + 8f
                }

                if (slide.bodyParagraph.isNotBlank()) {
                    val body = buildLayout(slide.bodyParagraph, contentWidth - 8, 10.8f, Color.parseColor("#18221D"), false, isRtl, lineMult = 1.26f)
                    ensureSpace(body.height + 10f)
                    canvas.save(); canvas.translate(margin + 4f, y); body.draw(canvas); canvas.restore()
                    y += body.height + 10f
                }

                slide.bullets.forEach { b ->
                    val bLayout = buildLayout(b, contentWidth - 26, 10.5f, Color.parseColor("#1F2A24"), false, isRtl, lineMult = 1.22f)
                    ensureSpace(bLayout.height + 8f)
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2D5A43") }
                    val dotX = if (isRtl) margin + contentWidth - 8f else margin + 8f
                    canvas.drawCircle(dotX, y + 7f, 2.7f, dotPaint)
                    val textX = if (isRtl) margin + 4f else margin + 18f
                    canvas.save(); canvas.translate(textX, y); bLayout.draw(canvas); canvas.restore()
                    y += bLayout.height + 6f
                }

                if (slide.processSteps.isNotEmpty()) {
                    val stepCardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1ECE0") }
                    val stepBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
                    slide.processSteps.forEachIndexed { sIdx, step ->
                        val sLayout = buildLayout(step, contentWidth - 46, 10.2f, Color.parseColor("#15201A"), false, isRtl)
                        val rowH = (sLayout.height + 14f).coerceAtLeast(28f)
                        ensureSpace(rowH + 6f)
                        canvas.drawRoundRect(RectF(margin, y, margin + contentWidth, y + rowH), 8f, 8f, stepCardFill)
                        val badgeCx = if (isRtl) margin + contentWidth - 16f else margin + 16f
                        val badgeCy = y + rowH / 2f
                        canvas.drawCircle(badgeCx, badgeCy, 9f, stepBadgePaint)
                        val numL = buildLayout(
                            text = toLocalizedNumber(sIdx + 1, isRtl),
                            widthPx = 18,
                            spSize = 8.5f,
                            color = Color.WHITE,
                            bold = true,
                            isRtl = false,
                            alignOverride = Layout.Alignment.ALIGN_CENTER
                        )
                        canvas.save(); canvas.translate(badgeCx - 9f, badgeCy - numL.height / 2f); numL.draw(canvas); canvas.restore()
                        val textX = if (isRtl) margin + 10f else margin + 32f
                        canvas.save(); canvas.translate(textX, y + (rowH - sLayout.height) / 2f); sLayout.draw(canvas); canvas.restore()
                        y += rowH + 5f
                    }
                    y += 4f
                }

                if (slide.formulas.isNotEmpty()) {
                    val fFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEF4F0") }
                    val fBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#2D5A43")
                        alpha = 140
                        style = Paint.Style.STROKE
                        strokeWidth = 1f
                    }
                    slide.formulas.take(4).forEach { formula ->
                        val cleanF = formula.trim()
                        if (cleanF.isNotEmpty()) {
                            val fLayout = buildLayout(
                                text = cleanF,
                                widthPx = contentWidth - 24,
                                spSize = 10.2f,
                                color = Color.parseColor("#1B3C2B"),
                                bold = true,
                                isRtl = false
                            )
                            val boxH = (fLayout.height + 14f).coerceAtLeast(26f)
                            ensureSpace(boxH + 6f)
                            val rect = RectF(margin, y, margin + contentWidth, y + boxH)
                            canvas.drawRoundRect(rect, 8f, 8f, fFill)
                            canvas.drawRoundRect(rect, 8f, 8f, fBorder)
                            canvas.save(); canvas.translate(margin + 12f, y + (boxH - fLayout.height) / 2f); fLayout.draw(canvas); canvas.restore()
                            y += boxH + 6f
                        }
                    }
                    y += 4f
                }

                if (slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty()) {
                    val tableResult = drawPaginatedPdfTable(
                        canvasProvider = { canvas },
                        margin = margin,
                        startY = y,
                        totalWidth = contentWidth.toFloat(),
                        bottomGuard = bottomGuard,
                        headers = slide.tableHeaders,
                        rows = slide.tableRows.take(8),
                        isRtl = isRtl,
                        onNeedNewPage = { startNextPage(); y }
                    )
                    y = tableResult + 10f
                }

                val imgPath = slide.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
                    ?: slide.originalImagePath?.takeIf { it.isNotBlank() && File(it).exists() }
                if (imgPath != null) {
                    val capLayout = if (slide.imageCaption.isNotBlank()) {
                        val capTag = when {
                            slide.isAiGeneratedImage -> if (isRtl) " [تصویرسازی آموزشی هوش مصنوعی]" else " [AI Educational Illustration]"
                            slide.imagePath != slide.originalImagePath -> if (isRtl) " [دیاگرام شماتیک علمی]" else " [Scientific Schematic]"
                            else -> ""
                        }
                        buildLayout(
                            text = "${slide.imageCaption}$capTag",
                            widthPx = contentWidth,
                            spSize = 9.2f,
                            color = Color.parseColor("#4B5B52"),
                            bold = false,
                            isRtl = isRtl,
                            alignOverride = Layout.Alignment.ALIGN_CENTER
                        )
                    } else null
                    val neededSpace = 184f + (capLayout?.height?.plus(12f) ?: 6f)
                    ensureSpace(neededSpace)
                    val frameRect = RectF(margin + 18f, y, width - margin - 18f, y + 178f)
                    drawFramedBitmap(canvas, imgPath, frameRect, Color.parseColor("#C9A24D"))
                    y += 184f
                    if (capLayout != null) {
                        canvas.save(); canvas.translate(margin, y); capLayout.draw(canvas); canvas.restore()
                        y += capLayout.height + 10f
                    }
                }

                y += 14f
            }

            // Bilingual Terminology Glossary Section
            val terms = project.outline?.terminology.orEmpty()
            if (project.settings.includeGlossary && terms.isNotEmpty()) {
                ensureSpace(95f)
                y += drawEditorialSectionHeading(
                    canvas = canvas,
                    number = sectionSeq + 1,
                    title = if (isRtl) "واژه‌نامه علمی و اصطلاحات تخصصی" else "Scientific Terminology Glossary",
                    pageRef = "",
                    x = margin,
                    y = y,
                    width = contentWidth,
                    isRtl = isRtl
                )
                val termBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5F0E4") }
                val termBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#DAD2C0")
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f
                }
                terms.take(28).forEach { t ->
                    val titleLine = buildString {
                        if (t.persian.isNotBlank()) append(t.persian)
                        if (t.english.isNotBlank()) {
                            if (isNotEmpty()) append("  •  ")
                            append(t.english)
                        }
                        if (t.latin.isNotBlank()) append(" [").append(t.latin).append("]")
                    }
                    val headL = buildLayout(titleLine, contentWidth - 20, 10f, Color.parseColor("#1B3C2B"), true, isRtl)
                    val defL = if (t.definition.isNotBlank()) {
                        buildLayout(t.definition, contentWidth - 20, 9.5f, Color.parseColor("#334139"), false, isRtl)
                    } else null
                    val boxH = headL.height + (defL?.height ?: 0) + if (defL != null) 18f else 12f
                    ensureSpace(boxH + 6f)
                    val rect = RectF(margin, y, margin + contentWidth, y + boxH)
                    canvas.drawRoundRect(rect, 8f, 8f, termBg)
                    canvas.drawRoundRect(rect, 8f, 8f, termBorder)
                    canvas.save(); canvas.translate(margin + 10f, y + 6f); headL.draw(canvas); canvas.restore()
                    if (defL != null) {
                        canvas.save(); canvas.translate(margin + 10f, y + 9f + headL.height); defL.draw(canvas); canvas.restore()
                    }
                    y += boxH + 6f
                }
            }

            drawNotesFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title, isRtl)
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

        if (isCover) {
            val topRibbon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            canvas.drawRect(0f, 0f, width.toFloat(), 8f, topRibbon)
            canvas.drawRect(48f, height - 104f, width - 48f, height - 101f, topRibbon)

            var coverY = 152f
            val titleLayout = buildLayout(slide.title, width - 120, 32f, Color.WHITE, true, isRtl, lineMult = 1.2f)
            canvas.save(); canvas.translate(60f, coverY); titleLayout.draw(canvas); canvas.restore()
            coverY += titleLayout.height + 14f

            if (slide.subtitle.isNotBlank()) {
                val subLayout = buildLayout(slide.subtitle, width - 120, 17f, accentColor, false, isRtl, lineMult = 1.25f)
                if (coverY + subLayout.height < height - 114f) {
                    canvas.save(); canvas.translate(60f, coverY); subLayout.draw(canvas); canvas.restore()
                    coverY += subLayout.height + 14f
                }
            }
            if (slide.bodyParagraph.isNotBlank()) {
                val descLayout = buildLayout(slide.bodyParagraph, width - 120, 13f, Color.parseColor("#E5DFD2"), false, isRtl)
                if (coverY + descLayout.height < height - 110f) {
                    canvas.save(); canvas.translate(60f, coverY); descLayout.draw(canvas); canvas.restore()
                }
            }
        } else {
            val topStripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = titleColor }
            canvas.drawRect(0f, 0f, width.toFloat(), 5f, topStripe)

            val titleY = 24f
            val titleLayout = buildLayout(slide.title, width - 110, 21.5f, titleColor, true, isRtl)
            canvas.save(); canvas.translate(44f, titleY); titleLayout.draw(canvas); canvas.restore()

            var headerBottom = titleY + titleLayout.height
            if (slide.subtitle.isNotBlank()) {
                val subLayout = buildLayout(slide.subtitle, width - 110, 13f, accentColor, true, isRtl)
                val subY = headerBottom + 6f
                canvas.save(); canvas.translate(44f, subY); subLayout.draw(canvas); canvas.restore()
                headerBottom = subY + subLayout.height
            }

            val dividerY = maxOf(96f, headerBottom + 10f)
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            canvas.drawRect(44f, dividerY, width - 44f, dividerY + 3f, accentPaint)

            val activeImgPath = slide.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
                ?: slide.originalImagePath?.takeIf { it.isNotBlank() && File(it).exists() }
            val textWidth = if (activeImgPath != null) 482 else (width - 88)
            val textX = if (activeImgPath != null && isRtl) width - 44f - textWidth else 44f
            var curY = dividerY + 14f
            val contentBottom = height - 48f
            val textScale = slide.textScale.coerceIn(0.8f, 1.25f)

            if (slide.bodyParagraph.isNotBlank()) {
                val pLayout = buildLayout(slide.bodyParagraph, textWidth, 12.8f * textScale, bodyColor, false, isRtl, lineMult = 1.2f)
                if (curY + pLayout.height < contentBottom) {
                    canvas.save(); canvas.translate(textX, curY); pLayout.draw(canvas); canvas.restore()
                    curY += pLayout.height + 10f
                }
            }

            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            slide.bullets.take(6).forEach { b ->
                val bLayout = buildLayout(b, textWidth - 18, 12.2f * textScale, bodyColor, false, isRtl, lineMult = 1.18f)
                if (curY + bLayout.height < contentBottom) {
                    val dotX = if (isRtl) textX + textWidth - 6f else textX + 6f
                    canvas.drawCircle(dotX, curY + 7f, 2.8f, dotPaint)
                    val bx = if (isRtl) textX else textX + 16f
                    canvas.save(); canvas.translate(bx, curY); bLayout.draw(canvas); canvas.restore()
                    curY += bLayout.height + 7f
                }
            }

            slide.processSteps.take(5).forEachIndexed { idx, step ->
                val sLayout = buildLayout("${toLocalizedNumber(idx + 1, isRtl)}. $step", textWidth - 14, 12f * textScale, titleColor, false, isRtl)
                if (curY + sLayout.height < contentBottom) {
                    val stepCard = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accentColor
                        alpha = 28
                    }
                    canvas.drawRoundRect(RectF(textX, curY - 2f, textX + textWidth, curY + sLayout.height + 6f), 6f, 6f, stepCard)
                    canvas.save(); canvas.translate(textX + 7f, curY + 2f); sLayout.draw(canvas); canvas.restore()
                    curY += sLayout.height + 10f
                }
            }

            if (slide.formulas.isNotEmpty()) {
                val formulaFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    alpha = 24
                }
                val formulaBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    alpha = 150
                    style = Paint.Style.STROKE
                    strokeWidth = 1f
                }
                slide.formulas.take(3).forEach { formula ->
                    val cleanF = formula.trim()
                    if (cleanF.isNotEmpty()) {
                        val fLayout = buildLayout(
                            text = cleanF,
                            widthPx = textWidth - 18,
                            spSize = 11.4f * textScale,
                            color = titleColor,
                            bold = true,
                            isRtl = false
                        )
                        val boxH = fLayout.height + 10f
                        if (curY + boxH < contentBottom) {
                            val boxRect = RectF(textX, curY, textX + textWidth, curY + boxH)
                            canvas.drawRoundRect(boxRect, 7f, 7f, formulaFill)
                            canvas.drawRoundRect(boxRect, 7f, 7f, formulaBorder)
                            canvas.save(); canvas.translate(textX + 9f, curY + 5f); fLayout.draw(canvas); canvas.restore()
                            curY += boxH + 6f
                        }
                    }
                }
            }

            if (slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty() && curY < contentBottom - 80f) {
                drawSlideTable(canvas, textX, curY + 4f, textWidth.toFloat(), contentBottom, slide.tableHeaders, slide.tableRows.take(5), isRtl)
            }

            if (activeImgPath != null) {
                val imgLeft = if (isRtl) 44f else (width - 44f - 364f)
                val imgTop = maxOf(122f, dividerY + 14f)
                val imgRect = RectF(imgLeft, imgTop, imgLeft + 364f, 412f)
                drawFramedBitmap(canvas, activeImgPath, imgRect, accentColor)
                if (slide.imageCaption.isNotBlank()) {
                    val capSuffix = if (slide.isAiGeneratedImage) " • AI Visual" else ""
                    val capLayout = buildLayout(
                        text = "${slide.imageCaption}$capSuffix",
                        widthPx = 364,
                        spSize = 9.8f,
                        color = accentColor,
                        bold = false,
                        isRtl = isRtl,
                        alignOverride = Layout.Alignment.ALIGN_CENTER
                    )
                    canvas.save(); canvas.translate(imgLeft, 420f); capLayout.draw(canvas); canvas.restore()
                }
            }
        }

        val footerText = buildString {
            append("HIRADIA • Science Deck AI")
            if (slide.sourcePageRef.isNotBlank()) append("  |  ${slide.sourcePageRef}")
            if (includePageNumber) append("  |  ${toLocalizedNumber(pageNum, isRtl)} / ${toLocalizedNumber(total, isRtl)}")
        }
        val footerLayout = buildLayout(footerText, width - 88, 9.5f, accentColor, false, isRtl)
        canvas.save(); canvas.translate(44f, height - 30f); footerLayout.draw(canvas); canvas.restore()
    }

    private fun drawNotesCoverHeader(canvas: Canvas, width: Float, project: HiradiaProject, isRtl: Boolean): Float {
        canvas.drawColor(Color.parseColor("#FBF8F1"))

        val badgeTxt = if (isRtl) "جزوه علمی و ساختاریافته • هیرادیا" else "HIRADIA • EDITORIAL STUDY NOTES"
        val badgeL = buildLayout(badgeTxt, (width - 84).toInt(), 9.5f, Color.parseColor("#F3D58A"), true, isRtl)
        val titleLayout = buildLayout(project.title, (width - 84).toInt(), 20f, Color.WHITE, true, isRtl, lineMult = 1.15f)

        val discipline = project.outline?.detectedDiscipline.orEmpty().ifBlank { if (isRtl) "سند دانشگاهی" else "Academic Document" }
        val sectionsCount = project.outline?.sections?.count { it.included } ?: project.slides.size
        val metaLine = if (isRtl) {
            "$discipline  •  ${toLocalizedNumber(sectionsCount, true)} بخش  •  ${toLocalizedNumber(project.slides.size, true)} اسلاید"
        } else {
            "$discipline  •  $sectionsCount sections  •  ${project.slides.size} slides"
        }
        val subLayout = buildLayout(metaLine, (width - 84).toInt(), 10.2f, Color.parseColor("#E3ECE6"), false, isRtl)

        val titleY = 22f + badgeL.height + 6f
        val subY = titleY + titleLayout.height + 8f
        val bannerH = maxOf(140f, subY + subLayout.height + 16f)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        canvas.drawRect(0f, 0f, width, bannerH, headerPaint)
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9A24D") }
        canvas.drawRect(0f, bannerH - 4f, width, bannerH + 1f, goldPaint)

        canvas.save(); canvas.translate(42f, 22f); badgeL.draw(canvas); canvas.restore()
        canvas.save(); canvas.translate(42f, titleY); titleLayout.draw(canvas); canvas.restore()
        canvas.save(); canvas.translate(42f, subY); subLayout.draw(canvas); canvas.restore()

        return bannerH + 18f
    }

    private fun drawNotesRunningHeader(canvas: Canvas, width: Float, project: HiradiaProject, isRtl: Boolean) {
        canvas.drawColor(Color.parseColor("#FBF8F1"))
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DAD2C0"); strokeWidth = 1f }
        canvas.drawLine(42f, 40f, width - 42f, 40f, linePaint)
        val hText = "${project.title}  •  HIRADIA"
        val hLayout = buildLayout(hText, (width - 84).toInt(), 8.8f, Color.parseColor("#4B5B52"), true, isRtl)
        canvas.save(); canvas.translate(42f, 22f); hLayout.draw(canvas); canvas.restore()
    }

    private fun drawNotesFooter(canvas: Canvas, width: Float, height: Float, pageNum: Int, title: String, isRtl: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DAD2C0") }
        canvas.drawLine(42f, height - 34f, width - 42f, height - 34f, paint)
        val pageLabel = if (isRtl) "صفحه ${toLocalizedNumber(pageNum, true)}" else "Page $pageNum"
        val footer = buildLayout("HIRADIA • $title  |  $pageLabel", (width - 84).toInt(), 8.8f, Color.parseColor("#4B5B52"), false, isRtl)
        canvas.save(); canvas.translate(42f, height - 26f); footer.draw(canvas); canvas.restore()
    }

    private fun drawCalloutBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        fillColor: Int,
        accentColor: Int,
        isRtl: Boolean
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 90
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val rect = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(rect, 10f, 10f, fill)
        canvas.drawRoundRect(rect, 10f, 10f, stroke)
        val barRect = if (isRtl) RectF(x + w - 4f, y + 8f, x + w, y + h - 8f) else RectF(x, y + 8f, x + 4f, y + h - 8f)
        canvas.drawRoundRect(barRect, 2f, 2f, bar)
    }

    private fun drawEditorialSectionHeading(
        canvas: Canvas,
        number: Int,
        title: String,
        pageRef: String,
        x: Float,
        y: Float,
        width: Int,
        isRtl: Boolean
    ): Float {
        val badgeSize = 22f
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        val badgeCx = if (isRtl) x + width - badgeSize / 2f else x + badgeSize / 2f
        val badgeCy = y + 12f
        canvas.drawCircle(badgeCx, badgeCy, badgeSize / 2f, badgePaint)

        val numStr = toLocalizedNumber(number, isRtl)
        val numL = buildLayout(numStr, 22, 9.2f, Color.WHITE, true, false, alignOverride = Layout.Alignment.ALIGN_CENTER)
        canvas.save(); canvas.translate(badgeCx - 11f, badgeCy - numL.height / 2f); numL.draw(canvas); canvas.restore()

        val headingText = if (pageRef.isNotBlank()) "$title  [$pageRef]" else title
        val titleW = (width - 34).coerceAtLeast(100)
        val titleLayout = buildLayout(headingText, titleW, 13.2f, Color.parseColor("#1B3C2B"), true, isRtl)
        val titleX = if (isRtl) x else x + 30f
        canvas.save(); canvas.translate(titleX, y + 2f); titleLayout.draw(canvas); canvas.restore()

        val bottomY = y + maxOf(badgeSize, titleLayout.height.toFloat()) + 4f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9A24D"); strokeWidth = 1.4f }
        canvas.drawLine(x, bottomY, x + width, bottomY, linePaint)
        return (bottomY - y) + 9f
    }

    private fun drawPaginatedPdfTable(
        canvasProvider: () -> Canvas,
        margin: Float,
        startY: Float,
        totalWidth: Float,
        bottomGuard: Float,
        headers: List<String>,
        rows: List<List<String>>,
        isRtl: Boolean,
        onNeedNewPage: () -> Float
    ): Float {
        var curY = startY
        val cols = headers.size.coerceAtLeast(1)
        val colW = totalWidth / cols
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C9A24D")
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }

        fun drawHeader(atY: Float): Float {
            val c = canvasProvider()
            val headerLayouts = headers.map {
                buildLayout(it, (colW - 12).toInt().coerceAtLeast(24), 9.4f, Color.WHITE, true, isRtl)
            }
            val headerH = ((headerLayouts.maxOfOrNull { it.height } ?: 16) + 14f).coerceAtLeast(26f)
            c.drawRoundRect(RectF(margin, atY, margin + totalWidth, atY + headerH), 6f, 6f, headerPaint)
            headerLayouts.forEachIndexed { idx, l ->
                val cellX = if (isRtl) margin + totalWidth - (idx + 1) * colW else margin + idx * colW
                c.save(); c.translate(cellX + 6f, atY + (headerH - l.height) / 2f); l.draw(c); c.restore()
            }
            return atY + headerH
        }

        val estimatedFirstRowH = 32f
        if (curY + 30f + estimatedFirstRowH > bottomGuard) {
            curY = onNeedNewPage()
        }
        curY = drawHeader(curY)

        rows.forEachIndexed { rIdx, row ->
            val cellLayouts = (0 until cols).map { colIdx ->
                buildLayout(row.getOrElse(colIdx) { "" }, (colW - 12).toInt().coerceAtLeast(24), 9f, Color.parseColor("#15201A"), false, isRtl)
            }
            val rowH = ((cellLayouts.maxOfOrNull { it.height } ?: 14) + 12f).coerceAtLeast(24f)
            if (curY + rowH > bottomGuard) {
                curY = onNeedNewPage()
                curY = drawHeader(curY)
            }
            val c = canvasProvider()
            val rowBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor(if (rIdx % 2 == 0) "#FFFFFF" else "#F2ECE0")
            }
            c.drawRect(margin, curY, margin + totalWidth, curY + rowH, rowBgPaint)
            c.drawRect(margin, curY, margin + totalWidth, curY + rowH, borderPaint)
            cellLayouts.forEachIndexed { colIdx, l ->
                val cellX = if (isRtl) margin + totalWidth - (colIdx + 1) * colW else margin + colIdx * colW
                c.save(); c.translate(cellX + 6f, curY + (rowH - l.height) / 2f); l.draw(c); c.restore()
            }
            curY += rowH
        }
        return curY
    }

    private fun drawSlideTable(
        canvas: Canvas,
        x: Float,
        y: Float,
        totalWidth: Float,
        bottomLimit: Float,
        headers: List<String>,
        rows: List<List<String>>,
        isRtl: Boolean
    ) {
        val cols = headers.size.coerceAtLeast(1)
        val colW = totalWidth / cols
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3C2B") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C9A24D")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }

        val hLayouts = headers.map { buildLayout(it, (colW - 10).toInt().coerceAtLeast(24), 9.5f, Color.WHITE, true, isRtl) }
        val hHeight = ((hLayouts.maxOfOrNull { it.height } ?: 14) + 10f).coerceAtLeast(24f)
        canvas.drawRoundRect(RectF(x, y, x + totalWidth, y + hHeight), 5f, 5f, headerPaint)
        hLayouts.forEachIndexed { idx, l ->
            val cellX = if (isRtl) x + totalWidth - (idx + 1) * colW else x + idx * colW
            canvas.save(); canvas.translate(cellX + 5f, y + (hHeight - l.height) / 2f); l.draw(canvas); canvas.restore()
        }

        var rowY = y + hHeight
        rows.forEachIndexed { rIdx, row ->
            val cellLayouts = (0 until cols).map { c ->
                buildLayout(row.getOrElse(c) { "" }, (colW - 10).toInt().coerceAtLeast(24), 9f, Color.parseColor("#15201A"), false, isRtl)
            }
            val rowH = ((cellLayouts.maxOfOrNull { it.height } ?: 14) + 10f).coerceAtLeast(22f)
            if (rowY + rowH > bottomLimit) return@forEachIndexed
            val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor(if (rIdx % 2 == 0) "#FFFFFF" else "#EEE8DA")
            }
            canvas.drawRect(x, rowY, x + totalWidth, rowY + rowH, rowPaint)
            canvas.drawRect(x, rowY, x + totalWidth, rowY + rowH, borderPaint)
            cellLayouts.forEachIndexed { c, l ->
                val cellX = if (isRtl) x + totalWidth - (c + 1) * colW else x + c * colW
                canvas.save(); canvas.translate(cellX + 5f, rowY + (rowH - l.height) / 2f); l.draw(canvas); canvas.restore()
            }
            rowY += rowH
        }
    }

    private fun drawFramedBitmap(canvas: Canvas, path: String, dest: RectF, accentColor: Int) {
        val frameBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val frameBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 140
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(dest, 12f, 12f, frameBg)
        canvas.drawRoundRect(dest, 12f, 12f, frameBorder)

        val padded = RectF(dest.left + 8f, dest.top + 8f, dest.right - 8f, dest.bottom - 8f)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sample = 1
        val reqW = padded.width().toInt().coerceAtLeast(320)
        val reqH = padded.height().toInt().coerceAtLeast(320)
        while ((bounds.outWidth / (sample * 2)) >= reqW && (bounds.outHeight / (sample * 2)) >= reqH) {
            sample *= 2
        }
        val bmp = try {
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
        } ?: return
        try {
            val scale = minOf(padded.width() / bmp.width.coerceAtLeast(1), padded.height() / bmp.height.coerceAtLeast(1))
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val left = padded.left + (padded.width() - drawW) / 2f
            val top = padded.top + (padded.height() - drawH) / 2f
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
        isRtl: Boolean,
        lineMult: Float = 1.18f,
        alignOverride: Layout.Alignment? = null
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = spSize
            typeface = if (bold) Typeface.create(vazirmatnTypeface, Typeface.BOLD) else vazirmatnTypeface
        }
        val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
        val alignment = alignOverride ?: Layout.Alignment.ALIGN_NORMAL
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(40))
            .setAlignment(alignment)
            .setTextDirection(dir)
            .setLineSpacing(2f, lineMult)
            .setIncludePad(false)
            .build()
    }

    private fun toLocalizedNumber(n: Int, isRtl: Boolean): String {
        val raw = n.toString()
        if (!isRtl) return raw
        val persianDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        return buildString(raw.length) {
            for (ch in raw) {
                if (ch in '0'..'9') append(persianDigits[ch - '0']) else append(ch)
            }
        }
    }

    internal fun renderPreviewToCanvases(
        project: HiradiaProject,
        slideCanvas: Canvas,
        notesCanvas: Canvas
    ) {
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH
        val firstSlide = project.slides.firstOrNull()
        if (firstSlide != null) {
            drawSlidePage(
                canvas = slideCanvas,
                width = 960,
                height = 540,
                slide = firstSlide,
                pageNum = 1,
                total = project.slides.size,
                theme = project.settings.presentationStyle,
                isRtl = isRtl,
                includePageNumber = project.settings.includePageNumbers
            )
        }
        var y = drawNotesCoverHeader(notesCanvas, 595f, project, isRtl)
        val contentWidth = 595 - 84
        project.outline?.let { outline ->
            if (outline.summary.isNotBlank()) {
                val headingTxt = if (isRtl) "چکیده علمی منبع" else "Scientific Abstract"
                val hLayout = buildLayout(headingTxt, contentWidth - 28, 11.5f, Color.parseColor("#1B3C2B"), true, isRtl)
                val sumLayout = buildLayout(outline.summary, contentWidth - 28, 10.8f, Color.parseColor("#15201A"), false, isRtl)
                drawCalloutBox(notesCanvas, 42f, y, contentWidth.toFloat(), sumLayout.height + 44f, Color.parseColor("#EDF3EE"), Color.parseColor("#1B3C2B"), isRtl)
                notesCanvas.save(); notesCanvas.translate(56f, y + 12f); hLayout.draw(notesCanvas); notesCanvas.restore()
                notesCanvas.save(); notesCanvas.translate(56f, y + 18f + hLayout.height); sumLayout.draw(notesCanvas); notesCanvas.restore()
                y += sumLayout.height + 58f
            }
        }
        project.slides.filterIndexed { idx, s -> !(idx == 0 && s.layoutType == SlideLayoutType.TITLE_COVER) }
            .forEachIndexed { idx, slide ->
                y += drawEditorialSectionHeading(notesCanvas, idx + 1, slide.title, slide.sourcePageRef, 42f, y, contentWidth, isRtl)
                if (slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty()) {
                    y = drawPaginatedPdfTable(
                        canvasProvider = { notesCanvas },
                        margin = 42f,
                        startY = y,
                        totalWidth = contentWidth.toFloat(),
                        bottomGuard = 794f,
                        headers = slide.tableHeaders,
                        rows = slide.tableRows,
                        isRtl = isRtl,
                        onNeedNewPage = { 58f }
                    ) + 10f
                }
            }
        drawNotesFooter(notesCanvas, 595f, 842f, 1, project.title, isRtl)
    }
}
