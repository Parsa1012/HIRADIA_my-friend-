package com.example.export

import android.content.Context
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
import com.example.model.ImageSourceType
import com.example.model.PdfCompressionLevel
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PdfSectionItem
import com.example.model.PdfSectionLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileOutputStream

data class PdfExportResult(
    val file: File,
    val originalSizeBytes: Long,
    val compressedSizeBytes: Long,
    val savedPercent: Int,
    val formatLabel: String
)

class PdfExporter(private val context: Context) {

    private val vazirmatnTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.vazirmatn) ?: Typeface.DEFAULT
    }

    private fun exportsDir(): File {
        val dir = File(context.filesDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun exportByLayoutMode(
        project: HiradiaProject,
        mode: PdfDocumentLayoutMode = project.settings.pdfLayoutMode
    ): PdfExportResult = when (mode) {
        PdfDocumentLayoutMode.EDITORIAL_HANDBOOK -> exportHandbookPdf(project)
        PdfDocumentLayoutMode.COMPACT_EXAM_NOTES -> exportCompactNotesPdf(project)
        PdfDocumentLayoutMode.ILLUSTRATED_REPORT -> exportIllustratedReportPdf(project)
    }

    suspend fun exportHandbookPdf(project: HiradiaProject): PdfExportResult =
        renderA4PdfDocument(
            project = project,
            fileSuffix = "handbook",
            formatLabel = "PDF آکادمیک (جزوه منسجم + فشرده‌سازی خودکار)",
            compactMode = false,
            illustratedForward = false
        )

    suspend fun exportCompactNotesPdf(project: HiradiaProject): PdfExportResult =
        renderA4PdfDocument(
            project = project,
            fileSuffix = "compact_notes",
            formatLabel = "PDF خلاصه امتحانی (فشرده‌سازی خودکار)",
            compactMode = true,
            illustratedForward = false
        )

    suspend fun exportIllustratedReportPdf(project: HiradiaProject): PdfExportResult =
        renderA4PdfDocument(
            project = project,
            fileSuffix = "illustrated_report",
            formatLabel = "PDF گزارش مصور علمی (تصاویر وب و هوش مصنوعی)",
            compactMode = false,
            illustratedForward = true
        )

    private suspend fun renderA4PdfDocument(
        project: HiradiaProject,
        fileSuffix: String,
        formatLabel: String,
        compactMode: Boolean,
        illustratedForward: Boolean
    ): PdfExportResult = withContext(Dispatchers.IO) {
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]+"), "_")
            .take(32)
            .ifBlank { "hiradia_pdf" }
        val outFile = File(exportsDir(), "${safeTitle}_${fileSuffix}_${System.currentTimeMillis()}.pdf")
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH
        val theme = project.settings.presentationStyle
        val compression = project.settings.pdfCompressionLevel

        val width = 595 // A4 portrait pt
        val height = 842
        val margin = if (compactMode) 34f else 42f
        val contentWidth = (width - margin * 2).toInt()
        val bottomGuard = height - 46f
        val baseFontScale = if (compactMode) 0.91f else 1.0f

        val primaryColor = Color.parseColor(theme.primaryHex)
        val accentColor = Color.parseColor(theme.accentHex)
        val pageBgColor = Color.parseColor(if (theme.bgHex.equals("#121E18", true)) "#FBF8F1" else theme.bgHex)
        val bodyTextColor = Color.parseColor("#18221D")

        var rawImageBytesBeforeCompression = 0L
        var compressedImageBytesEstimate = 0L
        val pdf = PdfDocument()

        try {
            var pageNum = 1
            var pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
            var page = pdf.startPage(pageInfo)
            var canvas = page.canvas
            var y = drawCoverHeader(
                canvas = canvas,
                width = width.toFloat(),
                project = project,
                primaryColor = primaryColor,
                accentColor = accentColor,
                pageBgColor = pageBgColor,
                isRtl = isRtl,
                compactMode = compactMode
            )

            fun startNextPage() {
                if (project.settings.includePageNumbers) {
                    drawFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title, isRtl)
                }
                pdf.finishPage(page)
                pageNum++
                pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
                page = pdf.startPage(pageInfo)
                canvas = page.canvas
                drawRunningHeader(canvas, width.toFloat(), project, pageBgColor, accentColor, isRtl)
                y = 56f
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > bottomGuard) {
                    startNextPage()
                }
            }

            // Abstract & Learning Objectives Callouts
            project.outline?.let { outline ->
                if (outline.summary.isNotBlank()) {
                    val headingTxt = if (isRtl) "چکیده علمی سند" else "Scientific Abstract"
                    val sumLayout = buildLayout(
                        outline.summary,
                        contentWidth - 28,
                        10.6f * baseFontScale,
                        bodyTextColor,
                        false,
                        isRtl
                    )
                    val boxH = sumLayout.height + 42f
                    ensureSpace(boxH + 10f)
                    drawCalloutBox(canvas, margin, y, contentWidth.toFloat(), boxH, Color.parseColor("#EDF3EE"), primaryColor, isRtl)
                    val hLayout = buildLayout(headingTxt, contentWidth - 28, 11.4f * baseFontScale, primaryColor, true, isRtl)
                    canvas.save(); canvas.translate(margin + 14f, y + 11f); hLayout.draw(canvas); canvas.restore()
                    canvas.save(); canvas.translate(margin + 14f, y + 17f + hLayout.height); sumLayout.draw(canvas); canvas.restore()
                    y += boxH + 12f
                }

                if (outline.learningObjectives.isNotEmpty() && project.settings.includeObjectives) {
                    val objTitle = if (isRtl) "اهداف کلیدی یادگیری" else "Learning Objectives"
                    val objText = outline.learningObjectives.take(6).mapIndexed { idx, obj ->
                        "${toLocalizedNumber(idx + 1, isRtl)}. $obj"
                    }.joinToString("\n")
                    val objLayout = buildLayout(objText, contentWidth - 28, 10.1f * baseFontScale, Color.parseColor("#2B2415"), false, isRtl)
                    val boxH = objLayout.height + 40f
                    ensureSpace(boxH + 10f)
                    drawCalloutBox(canvas, margin, y, contentWidth.toFloat(), boxH, Color.parseColor("#FBF4E2"), accentColor, isRtl)
                    val hLayout = buildLayout(objTitle, contentWidth - 28, 11f * baseFontScale, Color.parseColor("#8E6E24"), true, isRtl)
                    canvas.save(); canvas.translate(margin + 14f, y + 10f); hLayout.draw(canvas); canvas.restore()
                    canvas.save(); canvas.translate(margin + 14f, y + 15f + hLayout.height); objLayout.draw(canvas); canvas.restore()
                    y += boxH + 14f
                }
            }

            var sectionSeq = 0
            project.sections.forEachIndexed { idx, section ->
                currentCoroutineContext().ensureActive()
                if (idx > 0) yield()
                if (idx == 0 && section.layoutType == PdfSectionLayout.TITLE_COVER) return@forEachIndexed
                sectionSeq++

                val secAccent = section.customAccentHex?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: primaryColor
                val textScale = section.textScale.coerceIn(0.82f, 1.25f) * baseFontScale

                ensureSpace(92f)
                y += drawEditorialSectionHeading(
                    canvas = canvas,
                    number = sectionSeq,
                    title = section.title.ifBlank { if (isRtl) "بخش علمی" else "Scientific Section" },
                    pageRef = section.sourcePageRef,
                    x = margin,
                    y = y,
                    width = contentWidth,
                    primaryColor = secAccent,
                    accentColor = accentColor,
                    isRtl = isRtl
                )

                if (section.subtitle.isNotBlank()) {
                    val sub = buildLayout(section.subtitle, contentWidth - 8, 10.4f * textScale, Color.parseColor("#8E6E24"), true, isRtl)
                    ensureSpace(sub.height + 7f)
                    canvas.save(); canvas.translate(margin + 4f, y); sub.draw(canvas); canvas.restore()
                    y += sub.height + 7f
                }

                val activeImgPath = section.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
                    ?: section.originalImagePath?.takeIf { it.isNotBlank() && File(it).exists() }

                // In illustrated report mode, place prominent figure right beneath the heading
                if (illustratedForward && activeImgPath != null) {
                    val imgInfo = drawSectionImageBlock(
                        canvas = canvas,
                        path = activeImgPath,
                        section = section,
                        margin = margin,
                        startY = y,
                        contentWidth = contentWidth,
                        figureHeight = 204f,
                        accentColor = accentColor,
                        compression = compression,
                        isRtl = isRtl,
                        includeCaptions = project.settings.includeCaptions,
                        ensureSpace = ::ensureSpace,
                        currentY = { y }
                    )
                    y = imgInfo.nextY
                    rawImageBytesBeforeCompression += imgInfo.rawSourceFileBytes
                    compressedImageBytesEstimate += imgInfo.estimatedPlacedBytes
                }

                if (section.bodyParagraph.isNotBlank()) {
                    val body = buildLayout(section.bodyParagraph, contentWidth - 8, 10.6f * textScale, bodyTextColor, false, isRtl, lineMult = 1.25f)
                    ensureSpace(body.height + 9f)
                    canvas.save(); canvas.translate(margin + 4f, y); body.draw(canvas); canvas.restore()
                    y += body.height + 9f
                }

                section.bullets.forEach { b ->
                    val bLayout = buildLayout(b, contentWidth - 26, 10.3f * textScale, Color.parseColor("#1F2A24"), false, isRtl, lineMult = 1.2f)
                    ensureSpace(bLayout.height + 7f)
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secAccent }
                    val dotX = if (isRtl) margin + contentWidth - 8f else margin + 8f
                    canvas.drawCircle(dotX, y + 6.8f, 2.6f, dotPaint)
                    val textX = if (isRtl) margin + 4f else margin + 18f
                    canvas.save(); canvas.translate(textX, y); bLayout.draw(canvas); canvas.restore()
                    y += bLayout.height + 5f
                }

                if (section.processSteps.isNotEmpty()) {
                    val stepCardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1ECE0") }
                    val stepBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secAccent }
                    section.processSteps.forEachIndexed { sIdx, step ->
                        val sLayout = buildLayout(step, contentWidth - 46, 10f * textScale, bodyTextColor, false, isRtl)
                        val rowH = (sLayout.height + 12f).coerceAtLeast(26f)
                        ensureSpace(rowH + 5f)
                        canvas.drawRoundRect(RectF(margin, y, margin + contentWidth, y + rowH), 8f, 8f, stepCardFill)
                        val badgeCx = if (isRtl) margin + contentWidth - 16f else margin + 16f
                        val badgeCy = y + rowH / 2f
                        canvas.drawCircle(badgeCx, badgeCy, 8.8f, stepBadgePaint)
                        val numL = buildLayout(
                            text = toLocalizedNumber(sIdx + 1, isRtl),
                            widthPx = 18,
                            spSize = 8.4f,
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
                    y += 3f
                }

                if (section.formulas.isNotEmpty()) {
                    val fFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEF4F0") }
                    val fBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = secAccent
                        alpha = 140
                        style = Paint.Style.STROKE
                        strokeWidth = 1f
                    }
                    section.formulas.take(5).forEach { formula ->
                        val cleanF = formula.trim()
                        if (cleanF.isNotEmpty()) {
                            val fLayout = buildLayout(cleanF, contentWidth - 24, 10.1f * textScale, secAccent, true, false)
                            val boxH = (fLayout.height + 12f).coerceAtLeast(25f)
                            ensureSpace(boxH + 5f)
                            val rect = RectF(margin, y, margin + contentWidth, y + boxH)
                            canvas.drawRoundRect(rect, 8f, 8f, fFill)
                            canvas.drawRoundRect(rect, 8f, 8f, fBorder)
                            canvas.save(); canvas.translate(margin + 12f, y + (boxH - fLayout.height) / 2f); fLayout.draw(canvas); canvas.restore()
                            y += boxH + 5f
                        }
                    }
                    y += 3f
                }

                if (section.tableHeaders.isNotEmpty() && section.tableRows.isNotEmpty()) {
                    val tableResult = drawPaginatedPdfTable(
                        canvasProvider = { canvas },
                        margin = margin,
                        startY = y,
                        totalWidth = contentWidth.toFloat(),
                        bottomGuard = bottomGuard,
                        headers = section.tableHeaders,
                        rows = section.tableRows.take(10),
                        headerColor = secAccent,
                        accentColor = accentColor,
                        isRtl = isRtl,
                        onNeedNewPage = { startNextPage(); y }
                    )
                    y = tableResult + 9f
                }

                if (!illustratedForward && activeImgPath != null) {
                    val imgInfo = drawSectionImageBlock(
                        canvas = canvas,
                        path = activeImgPath,
                        section = section,
                        margin = margin,
                        startY = y,
                        contentWidth = contentWidth,
                        figureHeight = if (compactMode) 144f else 178f,
                        accentColor = accentColor,
                        compression = compression,
                        isRtl = isRtl,
                        includeCaptions = project.settings.includeCaptions,
                        ensureSpace = ::ensureSpace,
                        currentY = { y }
                    )
                    y = imgInfo.nextY
                    rawImageBytesBeforeCompression += imgInfo.rawSourceFileBytes
                    compressedImageBytesEstimate += imgInfo.estimatedPlacedBytes
                }

                if (section.studyNotes.isNotBlank() && !compactMode) {
                    val notePrefix = if (isRtl) "نکته کلیدی و امتحانی: " else "Study Tip: "
                    val noteLayout = buildLayout("$notePrefix${section.studyNotes}", contentWidth - 22, 9.6f * textScale, Color.parseColor("#3E3219"), false, isRtl)
                    val boxH = noteLayout.height + 16f
                    ensureSpace(boxH + 8f)
                    drawCalloutBox(canvas, margin, y, contentWidth.toFloat(), boxH, Color.parseColor("#FBF5E4"), accentColor, isRtl)
                    canvas.save(); canvas.translate(margin + 11f, y + 8f); noteLayout.draw(canvas); canvas.restore()
                    y += boxH + 8f
                }

                y += if (compactMode) 8f else 13f
            }

            // Terminology Glossary Section
            val terms = project.outline?.terminology.orEmpty()
            if (project.settings.includeGlossary && terms.isNotEmpty()) {
                ensureSpace(90f)
                y += drawEditorialSectionHeading(
                    canvas = canvas,
                    number = sectionSeq + 1,
                    title = if (isRtl) "واژه‌نامه علمی و اصطلاحات تخصصی" else "Scientific Terminology Glossary",
                    pageRef = "",
                    x = margin,
                    y = y,
                    width = contentWidth,
                    primaryColor = primaryColor,
                    accentColor = accentColor,
                    isRtl = isRtl
                )
                val termBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5F0E4") }
                val termBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#DAD2C0")
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f
                }
                terms.take(30).forEach { t ->
                    val titleLine = buildString {
                        if (t.persian.isNotBlank()) append(t.persian)
                        if (t.english.isNotBlank()) {
                            if (isNotEmpty()) append("  •  ")
                            append(t.english)
                        }
                        if (t.latin.isNotBlank()) append(" [").append(t.latin).append("]")
                    }
                    val headL = buildLayout(titleLine, contentWidth - 20, 9.8f * baseFontScale, primaryColor, true, isRtl)
                    val defL = if (t.definition.isNotBlank()) {
                        buildLayout(t.definition, contentWidth - 20, 9.2f * baseFontScale, Color.parseColor("#334139"), false, isRtl)
                    } else null
                    val boxH = headL.height + (defL?.height ?: 0) + if (defL != null) 16f else 11f
                    ensureSpace(boxH + 5f)
                    val rect = RectF(margin, y, margin + contentWidth, y + boxH)
                    canvas.drawRoundRect(rect, 8f, 8f, termBg)
                    canvas.drawRoundRect(rect, 8f, 8f, termBorder)
                    canvas.save(); canvas.translate(margin + 10f, y + 6f); headL.draw(canvas); canvas.restore()
                    if (defL != null) {
                        canvas.save(); canvas.translate(margin + 10f, y + 8f + headL.height); defL.draw(canvas); canvas.restore()
                    }
                    y += boxH + 5f
                }
            }

            if (project.settings.includePageNumbers) {
                drawFooter(canvas, width.toFloat(), height.toFloat(), pageNum, project.title, isRtl)
            }
            pdf.finishPage(page)
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
        } finally {
            pdf.close()
        }

        val writtenBytes = outFile.length()
        val preSavingsOverhead = (rawImageBytesBeforeCompression - compressedImageBytesEstimate).coerceAtLeast(0L)
        val compressionResult = PdfCompressor.autoCompressPdf(
            pdfFile = outFile,
            level = compression,
            preOptimizationEstimatedOriginalBytes = writtenBytes + preSavingsOverhead
        )

        PdfExportResult(
            file = compressionResult.file,
            originalSizeBytes = compressionResult.originalSizeBytes,
            compressedSizeBytes = compressionResult.compressedSizeBytes,
            savedPercent = compressionResult.savedPercent,
            formatLabel = formatLabel
        )
    }

    private data class ImageDrawInfo(
        val nextY: Float,
        val rawSourceFileBytes: Long,
        val estimatedPlacedBytes: Long
    )

    private fun drawSectionImageBlock(
        canvas: Canvas,
        path: String,
        section: PdfSectionItem,
        margin: Float,
        startY: Float,
        contentWidth: Int,
        figureHeight: Float,
        accentColor: Int,
        compression: PdfCompressionLevel,
        isRtl: Boolean,
        includeCaptions: Boolean,
        ensureSpace: (Float) -> Unit,
        currentY: () -> Float
    ): ImageDrawInfo {
        val sourceTag = when (section.imageSourceType) {
            ImageSourceType.WEB_FETCHED -> if (section.imageAttribution.isNotBlank()) " [${section.imageAttribution}]" else if (isRtl) " [تصویر وب]" else " [Web Photo]"
            ImageSourceType.AI_GENERATED -> if (isRtl) " [تصویرسازی هوش مصنوعی]" else " [AI Illustration]"
            ImageSourceType.SCIENTIFIC_SCHEMATIC -> if (isRtl) " [دیاگرام علمی برداری]" else " [Scientific Schematic]"
            ImageSourceType.SOURCE_DOC -> if (isRtl) " [از فایل منبع]" else " [Source Figure]"
            ImageSourceType.NONE -> ""
        }
        val capText = buildString {
            if (section.imageCaption.isNotBlank()) append(section.imageCaption)
            if (sourceTag.isNotBlank()) append(sourceTag)
        }.trim()

        val capLayout = if (includeCaptions && capText.isNotBlank()) {
            buildLayout(
                text = capText,
                widthPx = contentWidth,
                spSize = 8.9f,
                color = Color.parseColor("#4B5B52"),
                bold = false,
                isRtl = isRtl,
                alignOverride = Layout.Alignment.ALIGN_CENTER
            )
        } else null

        val needed = figureHeight + 8f + (capLayout?.height?.plus(12f) ?: 6f)
        ensureSpace(needed)
        val drawY = currentY()
        val frameRect = RectF(margin + 14f, drawY, margin + contentWidth - 14f, drawY + figureHeight)

        val fileLen = File(path).length().coerceAtLeast(0L)
        drawCompressedFramedBitmap(canvas, path, frameRect, accentColor, compression)
        var afterY = drawY + figureHeight + 6f
        if (capLayout != null) {
            canvas.save(); canvas.translate(margin, afterY); capLayout.draw(canvas); canvas.restore()
            afterY += capLayout.height + 9f
        }
        val estPlaced = (fileLen * (compression.jpegQuality / 100f)).toLong().coerceAtMost(fileLen)
        return ImageDrawInfo(
            nextY = afterY,
            rawSourceFileBytes = fileLen,
            estimatedPlacedBytes = estPlaced
        )
    }

    private fun drawCoverHeader(
        canvas: Canvas,
        width: Float,
        project: HiradiaProject,
        primaryColor: Int,
        accentColor: Int,
        pageBgColor: Int,
        isRtl: Boolean,
        compactMode: Boolean
    ): Float {
        canvas.drawColor(pageBgColor)
        val badgeTxt = if (isRtl) "جزوه علمی و پژوهشی • هیرادیا" else "HIRADIA • SCIENTIFIC PDF STUDIO"
        val badgeL = buildLayout(badgeTxt, (width - 84).toInt(), 9.3f, Color.parseColor("#F3D58A"), true, isRtl)
        val titleLayout = buildLayout(
            project.title,
            (width - 84).toInt(),
            if (compactMode) 17.5f else 19.5f,
            Color.WHITE,
            true,
            isRtl,
            lineMult = 1.15f
        )

        val discipline = project.outline?.detectedDiscipline.orEmpty().ifBlank { if (isRtl) "سند علمی" else "Academic Document" }
        val sectionsCount = project.sections.size
        val metaLine = if (isRtl) {
            "$discipline  •  ${toLocalizedNumber(sectionsCount, true)} بخش علمی  •  ${project.settings.pdfLayoutMode.titleFa}"
        } else {
            "$discipline  •  $sectionsCount sections  •  ${project.settings.pdfLayoutMode.titleEn}"
        }
        val subLayout = buildLayout(metaLine, (width - 84).toInt(), 9.8f, Color.parseColor("#E3ECE6"), false, isRtl)

        val titleY = 20f + badgeL.height + 5f
        val subY = titleY + titleLayout.height + 7f
        val bannerH = maxOf(if (compactMode) 118f else 134f, subY + subLayout.height + 14f)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
        canvas.drawRect(0f, 0f, width, bannerH, headerPaint)
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawRect(0f, bannerH - 4f, width, bannerH + 1f, goldPaint)

        canvas.save(); canvas.translate(42f, 20f); badgeL.draw(canvas); canvas.restore()
        canvas.save(); canvas.translate(42f, titleY); titleLayout.draw(canvas); canvas.restore()
        canvas.save(); canvas.translate(42f, subY); subLayout.draw(canvas); canvas.restore()

        return bannerH + 16f
    }

    private fun drawRunningHeader(
        canvas: Canvas,
        width: Float,
        project: HiradiaProject,
        pageBgColor: Int,
        accentColor: Int,
        isRtl: Boolean
    ) {
        canvas.drawColor(pageBgColor)
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 140
            strokeWidth = 1f
        }
        canvas.drawLine(42f, 39f, width - 42f, 39f, linePaint)
        val hText = "${project.title}  •  HIRADIA PDF"
        val hLayout = buildLayout(hText, (width - 84).toInt(), 8.6f, Color.parseColor("#4B5B52"), true, isRtl)
        canvas.save(); canvas.translate(42f, 21f); hLayout.draw(canvas); canvas.restore()
    }

    private fun drawFooter(canvas: Canvas, width: Float, height: Float, pageNum: Int, title: String, isRtl: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DAD2C0") }
        canvas.drawLine(42f, height - 34f, width - 42f, height - 34f, paint)
        val pageLabel = if (isRtl) "صفحه ${toLocalizedNumber(pageNum, true)}" else "Page $pageNum"
        val footer = buildLayout("HIRADIA • $title  |  $pageLabel", (width - 84).toInt(), 8.6f, Color.parseColor("#4B5B52"), false, isRtl)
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
        primaryColor: Int,
        accentColor: Int,
        isRtl: Boolean
    ): Float {
        val badgeSize = 22f
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
        val badgeCx = if (isRtl) x + width - badgeSize / 2f else x + badgeSize / 2f
        val badgeCy = y + 12f
        canvas.drawCircle(badgeCx, badgeCy, badgeSize / 2f, badgePaint)

        val numStr = toLocalizedNumber(number, isRtl)
        val numL = buildLayout(numStr, 22, 9f, Color.WHITE, true, false, alignOverride = Layout.Alignment.ALIGN_CENTER)
        canvas.save(); canvas.translate(badgeCx - 11f, badgeCy - numL.height / 2f); numL.draw(canvas); canvas.restore()

        val headingText = if (pageRef.isNotBlank()) "$title  [$pageRef]" else title
        val titleW = (width - 34).coerceAtLeast(100)
        val titleLayout = buildLayout(headingText, titleW, 13f, primaryColor, true, isRtl)
        val titleX = if (isRtl) x else x + 30f
        canvas.save(); canvas.translate(titleX, y + 2f); titleLayout.draw(canvas); canvas.restore()

        val bottomY = y + maxOf(badgeSize, titleLayout.height.toFloat()) + 4f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor; strokeWidth = 1.4f }
        canvas.drawLine(x, bottomY, x + width, bottomY, linePaint)
        return (bottomY - y) + 8f
    }

    private fun drawPaginatedPdfTable(
        canvasProvider: () -> Canvas,
        margin: Float,
        startY: Float,
        totalWidth: Float,
        bottomGuard: Float,
        headers: List<String>,
        rows: List<List<String>>,
        headerColor: Int,
        accentColor: Int,
        isRtl: Boolean,
        onNeedNewPage: () -> Float
    ): Float {
        var curY = startY
        val cols = headers.size.coerceAtLeast(1)
        val colW = totalWidth / cols
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = headerColor }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }

        fun drawHeader(atY: Float): Float {
            val c = canvasProvider()
            val headerLayouts = headers.map {
                buildLayout(it, (colW - 12).toInt().coerceAtLeast(24), 9.2f, Color.WHITE, true, isRtl)
            }
            val headerH = ((headerLayouts.maxOfOrNull { it.height } ?: 16) + 14f).coerceAtLeast(25f)
            c.drawRoundRect(RectF(margin, atY, margin + totalWidth, atY + headerH), 6f, 6f, headerPaint)
            headerLayouts.forEachIndexed { idx, l ->
                val cellX = if (isRtl) margin + totalWidth - (idx + 1) * colW else margin + idx * colW
                c.save(); c.translate(cellX + 6f, atY + (headerH - l.height) / 2f); l.draw(c); c.restore()
            }
            return atY + headerH
        }

        if (curY + 62f > bottomGuard) {
            curY = onNeedNewPage()
        }
        curY = drawHeader(curY)

        rows.forEachIndexed { rIdx, row ->
            val cellLayouts = (0 until cols).map { colIdx ->
                buildLayout(row.getOrElse(colIdx) { "" }, (colW - 12).toInt().coerceAtLeast(24), 8.9f, Color.parseColor("#15201A"), false, isRtl)
            }
            val rowH = ((cellLayouts.maxOfOrNull { it.height } ?: 14) + 12f).coerceAtLeast(23f)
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

    private fun drawCompressedFramedBitmap(
        canvas: Canvas,
        path: String,
        dest: RectF,
        accentColor: Int,
        compression: PdfCompressionLevel
    ) {
        val frameBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val frameBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 140
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        canvas.drawRoundRect(dest, 11f, 11f, frameBg)
        canvas.drawRoundRect(dest, 11f, 11f, frameBorder)

        val padded = RectF(dest.left + 8f, dest.top + 8f, dest.right - 8f, dest.bottom - 8f)
        val bmp = PdfCompressor.decodeCompressedBitmapForPdf(
            path = path,
            targetWidthPx = padded.width().toInt().coerceAtLeast(320),
            targetHeightPx = padded.height().toInt().coerceAtLeast(240),
            level = compression
        ) ?: return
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

    internal fun renderPreviewToCanvas(
        project: HiradiaProject,
        notesCanvas: Canvas
    ) {
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH
        val theme = project.settings.presentationStyle
        val primaryColor = Color.parseColor(theme.primaryHex)
        val accentColor = Color.parseColor(theme.accentHex)
        val pageBgColor = Color.parseColor(if (theme.bgHex.equals("#121E18", true)) "#FBF8F1" else theme.bgHex)

        var y = drawCoverHeader(notesCanvas, 595f, project, primaryColor, accentColor, pageBgColor, isRtl, compactMode = false)
        val contentWidth = 595 - 84
        project.outline?.let { outline ->
            if (outline.summary.isNotBlank()) {
                val headingTxt = if (isRtl) "چکیده علمی سند" else "Scientific Abstract"
                val hLayout = buildLayout(headingTxt, contentWidth - 28, 11.4f, primaryColor, true, isRtl)
                val sumLayout = buildLayout(outline.summary, contentWidth - 28, 10.6f, Color.parseColor("#15201A"), false, isRtl)
                drawCalloutBox(notesCanvas, 42f, y, contentWidth.toFloat(), sumLayout.height + 42f, Color.parseColor("#EDF3EE"), primaryColor, isRtl)
                notesCanvas.save(); notesCanvas.translate(56f, y + 11f); hLayout.draw(notesCanvas); notesCanvas.restore()
                notesCanvas.save(); notesCanvas.translate(56f, y + 17f + hLayout.height); sumLayout.draw(notesCanvas); notesCanvas.restore()
                y += sumLayout.height + 54f
            }
        }
        project.sections.filterIndexed { idx, s -> !(idx == 0 && s.layoutType == PdfSectionLayout.TITLE_COVER) }
            .forEachIndexed { idx, sec ->
                y += drawEditorialSectionHeading(notesCanvas, idx + 1, sec.title, sec.sourcePageRef, 42f, y, contentWidth, primaryColor, accentColor, isRtl)
                if (sec.tableHeaders.isNotEmpty() && sec.tableRows.isNotEmpty()) {
                    y = drawPaginatedPdfTable(
                        canvasProvider = { notesCanvas },
                        margin = 42f,
                        startY = y,
                        totalWidth = contentWidth.toFloat(),
                        bottomGuard = 794f,
                        headers = sec.tableHeaders,
                        rows = sec.tableRows,
                        headerColor = primaryColor,
                        accentColor = accentColor,
                        isRtl = isRtl,
                        onNeedNewPage = { 56f }
                    ) + 10f
                }
            }
        drawFooter(notesCanvas, 595f, 842f, 1, project.title, isRtl)
    }
}
