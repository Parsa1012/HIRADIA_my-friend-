package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PptxExporter(private val context: Context) {

    private val slideWidthEmu = 12192000L // 13.333 in (16:9)
    private val slideHeightEmu = 6858000L // 7.5 in

    private fun exportsDir(): File {
        val dir = File(context.filesDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun export(project: HiradiaProject): File = withContext(Dispatchers.IO) {
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]+"), "_").take(36).ifBlank { "hiradia_deck" }
        val outFile = File(exportsDir(), "${safeTitle}_${System.currentTimeMillis()}.pptx")
        val theme = project.settings.presentationStyle
        val isRtl = project.settings.deckLanguage != DeckLanguage.ENGLISH
        val slides = project.slides

        val mediaAssets = mutableListOf<Pair<String, ByteArray>>() // filename -> bytes
        val slideMediaMap = mutableMapOf<Int, String>() // 1-based slide index -> filename

        slides.forEachIndexed { idx, slide ->
            currentCoroutineContext().ensureActive()
            if (idx > 0) yield()
            val path = slide.imagePath ?: slide.originalImagePath
            if (!path.isNullOrBlank() && File(path).exists()) {
                val bytes = compressToJpegBytes(path)
                if (bytes != null) {
                    val mediaName = "image${idx + 1}.jpg"
                    mediaAssets += mediaName to bytes
                    slideMediaMap[idx + 1] = mediaName
                }
            }
        }

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            writeEntry(zip, "[Content_Types].xml", contentTypesXml(slides.size, mediaAssets.isNotEmpty()))
            writeEntry(zip, "_rels/.rels", rootRelsXml())
            writeEntry(zip, "ppt/presentation.xml", presentationXml(slides.size))
            writeEntry(zip, "ppt/_rels/presentation.xml.rels", presentationRelsXml(slides.size))
            writeEntry(zip, "ppt/theme/theme1.xml", themeXml(theme))
            writeEntry(zip, "ppt/slideMasters/slideMaster1.xml", slideMasterXml(theme))
            writeEntry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", slideMasterRelsXml())
            writeEntry(zip, "ppt/slideLayouts/slideLayout1.xml", slideLayoutXml())
            writeEntry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", slideLayoutRelsXml())

            mediaAssets.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry("ppt/media/$name"))
                zip.write(bytes)
                zip.closeEntry()
            }

            slides.forEachIndexed { idx, slide ->
                currentCoroutineContext().ensureActive()
                if (idx > 0 && idx % 3 == 0) yield()
                val slideNum = idx + 1
                val mediaName = slideMediaMap[slideNum]
                writeEntry(
                    zip,
                    "ppt/slides/slide$slideNum.xml",
                    buildSlideXml(slide, slideNum, slides.size, theme, isRtl, mediaName != null, project.settings.includePageNumbers)
                )
                writeEntry(zip, "ppt/slides/_rels/slide$slideNum.xml.rels", slideRelsXml(slideNum, mediaName))
                writeEntry(zip, "ppt/notesSlides/notesSlide$slideNum.xml", notesSlideXml(slide))
                writeEntry(zip, "ppt/notesSlides/_rels/notesSlide$slideNum.xml.rels", notesSlideRelsXml(slideNum))
            }
        }
        outFile
    }

    private fun compressToJpegBytes(path: String): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / (sample * 2)) >= 1280 && (bounds.outHeight / (sample * 2)) >= 960) {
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
        } ?: return null

        return try {
            val scaled = if (bmp.width > 1280 || bmp.height > 960) {
                val ratio = minOf(1280f / bmp.width, 960f / bmp.height)
                Bitmap.createScaledBitmap(bmp, (bmp.width * ratio).toInt().coerceAtLeast(1), (bmp.height * ratio).toInt().coerceAtLeast(1), true)
            } else bmp
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 84, out)
            if (scaled !== bmp) scaled.recycle()
            out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun hexClean(hex: String): String = hex.removePrefix("#").uppercase().padStart(6, '0')

    private fun escapeXml(text: String): String = buildString(text.length) {
        text.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\n' || ch == '\r' || ch == '\t') append(ch)
            }
        }
    }

    private fun contentTypesXml(slideCount: Int, hasImages: Boolean): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        appendLine("""  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        appendLine("""  <Default Extension="xml" ContentType="application/xml"/>""")
        if (hasImages) {
            appendLine("""  <Default Extension="jpg" ContentType="image/jpeg"/>""")
        }
        appendLine("""  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        appendLine("""  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        appendLine("""  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        appendLine("""  <Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        for (i in 1..slideCount) {
            appendLine("""  <Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
            appendLine("""  <Override PartName="/ppt/notesSlides/notesSlide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml"/>""")
        }
        appendLine("</Types>")
    }

    private fun rootRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

    private fun presentationXml(slideCount: Int): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" saveSubsetFonts="1">""")
        appendLine("""  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>""")
        appendLine("""  <p:sldIdLst>""")
        for (i in 1..slideCount) {
            appendLine("""    <p:sldId id="${255 + i}" r:id="rId${i + 1}"/>""")
        }
        appendLine("""  </p:sldIdLst>""")
        appendLine("""  <p:sldSz cx="$slideWidthEmu" cy="$slideHeightEmu"/>""")
        appendLine("""  <p:notesSz cx="6858000" cy="9144000"/>""")
        appendLine("""</p:presentation>""")
    }

    private fun presentationRelsXml(slideCount: Int): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        appendLine("""  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        for (i in 1..slideCount) {
            appendLine("""  <Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        appendLine("""  <Relationship Id="rId${slideCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>""")
        appendLine("""</Relationships>""")
    }

    private fun themeXml(theme: PresentationStyle): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="HIRADIA">
  <a:themeElements>
    <a:clrScheme name="HIRADIA">
      <a:dk1><a:srgbClr val="${hexClean(theme.textHex)}"/></a:dk1>
      <a:lt1><a:srgbClr val="${hexClean(theme.bgHex)}"/></a:lt1>
      <a:dk2><a:srgbClr val="${hexClean(theme.primaryHex)}"/></a:dk2>
      <a:lt2><a:srgbClr val="F6F2E9"/></a:lt2>
      <a:accent1><a:srgbClr val="${hexClean(theme.primaryHex)}"/></a:accent1>
      <a:accent2><a:srgbClr val="${hexClean(theme.accentHex)}"/></a:accent2>
      <a:accent3><a:srgbClr val="2D5A43"/></a:accent3>
      <a:accent4><a:srgbClr val="8E6E24"/></a:accent4>
      <a:accent5><a:srgbClr val="3F7A5B"/></a:accent5>
      <a:accent6><a:srgbClr val="4B5B52"/></a:accent6>
      <a:hlink><a:srgbClr val="1B3C2B"/></a:hlink>
      <a:folHlink><a:srgbClr val="8E6E24"/></a:folHlink>
    </a:clrScheme>
    <a:fontScheme name="HIRADIA">
      <a:majorFont><a:latin typeface="Vazirmatn"/><a:ea typeface=""/><a:cs typeface="Vazirmatn"/></a:majorFont>
      <a:minorFont><a:latin typeface="Vazirmatn"/><a:ea typeface=""/><a:cs typeface="Vazirmatn"/></a:minorFont>
    </a:fontScheme>
    <a:fmtScheme name="HIRADIA">
      <a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>
      <a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>
      <a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>
      <a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst>
    </a:fmtScheme>
  </a:themeElements>
</a:theme>"""

    private fun slideMasterXml(theme: PresentationStyle): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="${hexClean(theme.bgHex)}"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
    </p:spTree>
  </p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

    private fun slideMasterRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
</Relationships>"""

    private fun slideLayoutXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank" preserve="1">
  <p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""

    private fun slideLayoutRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

    private fun slideRelsXml(slideNum: Int, mediaName: String?): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        appendLine("""  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>""")
        appendLine("""  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide$slideNum.xml"/>""")
        if (mediaName != null) {
            appendLine("""  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/$mediaName"/>""")
        }
        appendLine("</Relationships>")
    }

    private fun notesSlideRelsXml(slideNum: Int): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="../slides/slide$slideNum.xml"/>
</Relationships>"""

    private fun notesSlideXml(slide: SlideItem): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:notes xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Notes"/><p:cNvSpPr/><p:nvPr><p:ph type="body" idx="1"/></p:nvPr></p:nvSpPr>
        <p:spPr/>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>${escapeXml(slide.speakerNotes.ifBlank { slide.bodyParagraph })}</a:t></a:r></a:p></p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:notes>"""

    private fun buildSlideXml(
        slide: SlideItem,
        slideNum: Int,
        totalSlides: Int,
        theme: PresentationStyle,
        isRtl: Boolean,
        hasImage: Boolean,
        includePageNumber: Boolean
    ): String {
        val bgHex = hexClean(if (slide.layoutType == SlideLayoutType.TITLE_COVER) theme.primaryHex else theme.bgHex)
        val titleHex = hexClean(if (slide.layoutType == SlideLayoutType.TITLE_COVER) "FFFFFF" else (slide.customAccentHex ?: theme.primaryHex))
        val bodyHex = hexClean(if (slide.layoutType == SlideLayoutType.TITLE_COVER) "F6F2E9" else theme.textHex)
        val accentHex = hexClean(theme.accentHex)

        val algn = if (isRtl) "r" else "l"
        val rtlAttr = if (isRtl) "1" else "0"
        val scalePts = (slide.textScale.coerceIn(0.8f, 1.3f))

        val contentX = if (hasImage) (if (isRtl) 5400000L else 600000L) else 600000L
        val contentW = if (hasImage) 6150000L else 10992000L
        val imgX = if (isRtl) 600000L else 6950000L

        val paragraphs = mutableListOf<String>()
        if (slide.bodyParagraph.isNotBlank()) {
            paragraphs += paragraphXml(slide.bodyParagraph, bodyHex, (16 * scalePts).toInt() * 100, false, algn, rtlAttr)
        }
        slide.bullets.forEach { b ->
            paragraphs += paragraphXml("• $b", bodyHex, (15 * scalePts).toInt() * 100, false, algn, rtlAttr)
        }
        slide.processSteps.forEachIndexed { i, step ->
            paragraphs += paragraphXml("${i + 1}. $step", bodyHex, (14.5 * scalePts).toInt() * 100, false, algn, rtlAttr)
        }
        slide.formulas.take(4).forEach { formula ->
            val cleanF = formula.trim()
            if (cleanF.isNotEmpty()) {
                paragraphs += paragraphXml("∑ $cleanF", titleHex, (14 * scalePts).toInt() * 100, true, "l", "0")
            }
        }
        slide.bilingualTerms.take(5).forEach { term ->
            val label = listOfNotNull(
                term.persian.takeIf { it.isNotBlank() },
                term.english.takeIf { it.isNotBlank() }?.let { "($it)" },
                term.latin.takeIf { it.isNotBlank() }?.let { "[$it]" }
            ).joinToString(" ")
            val line = if (term.definition.isNotBlank()) "$label: ${term.definition}" else label
            paragraphs += paragraphXml(line, bodyHex, (13.5 * scalePts).toInt() * 100, false, algn, rtlAttr)
        }

        val hasTable = slide.tableHeaders.isNotEmpty() && slide.tableRows.isNotEmpty()

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            appendLine("""<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
            appendLine("""  <p:cSld>""")
            appendLine("""    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="$bgHex"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>""")
            appendLine("""    <p:spTree>""")
            appendLine("""      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>""")
            appendLine("""      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>""")

            // Gold accent divider bar
            appendLine(rectShapeXml(2, "AccentBar", 600000L, 1280000L, 10992000L, 38000L, accentHex))

            // Title text box
            appendLine(
                textShapeXml(
                    id = 3,
                    name = "Title",
                    x = 600000L,
                    y = 260000L,
                    cx = 10992000L,
                    cy = 620000L,
                    paragraphsXml = paragraphXml(slide.title, titleHex, if (slide.layoutType == SlideLayoutType.TITLE_COVER) 3400 else 2600, true, algn, rtlAttr)
                )
            )

            // Subtitle text box
            if (slide.subtitle.isNotBlank()) {
                appendLine(
                    textShapeXml(
                        id = 4,
                        name = "Subtitle",
                        x = 600000L,
                        y = 910000L,
                        cx = 10992000L,
                        cy = 330000L,
                        paragraphsXml = paragraphXml(slide.subtitle, accentHex, 1500, false, algn, rtlAttr)
                    )
                )
            }

            // Main content box
            val bodyY = 1480000L
            val bodyH = if (hasTable) 2100000L else 4500000L
            if (paragraphs.isNotEmpty()) {
                appendLine(
                    textShapeXml(
                        id = 5,
                        name = "Content",
                        x = contentX,
                        y = bodyY,
                        cx = contentW,
                        cy = bodyH,
                        paragraphsXml = paragraphs.joinToString("\n")
                    )
                )
            }

            // Native PowerPoint comparison table if present
            if (hasTable) {
                appendLine(
                    tableShapeXml(
                        id = 6,
                        x = contentX,
                        y = if (paragraphs.isEmpty()) 1550000L else 3750000L,
                        cx = contentW,
                        cy = 2250000L,
                        headers = slide.tableHeaders,
                        rows = slide.tableRows,
                        headerFillHex = hexClean(theme.primaryHex),
                        textHex = bodyHex,
                        algn = algn,
                        rtlAttr = rtlAttr
                    )
                )
            }

            // Embedded scientific illustration
            if (hasImage) {
                appendLine(
                    pictureXml(
                        id = 7,
                        name = "ScientificIllustration",
                        rId = "rId3",
                        x = imgX,
                        y = 1520000L,
                        cx = 4600000L,
                        cy = 3500000L
                    )
                )
                if (slide.imageCaption.isNotBlank()) {
                    val captionText = if (slide.isAiGeneratedImage) {
                        "${slide.imageCaption} (AI Educational Illustration)"
                    } else slide.imageCaption
                    appendLine(
                        textShapeXml(
                            id = 8,
                            name = "Caption",
                            x = imgX,
                            y = 5100000L,
                            cx = 4600000L,
                            cy = 850000L,
                            paragraphsXml = paragraphXml(captionText, accentHex, 1100, false, algn, rtlAttr)
                        )
                    )
                }
            }

            // Footer: Source reference & slide number
            val footerLeft = buildString {
                append("HIRADIA • Science Deck AI")
                if (slide.sourcePageRef.isNotBlank()) append("  |  Source: ${slide.sourcePageRef}")
                if (includePageNumber) append("  |  $slideNum / $totalSlides")
            }
            appendLine(
                textShapeXml(
                    id = 9,
                    name = "Footer",
                    x = 600000L,
                    y = 6260000L,
                    cx = 10992000L,
                    cy = 350000L,
                    paragraphsXml = paragraphXml(footerLeft, accentHex, 1050, false, algn, rtlAttr)
                )
            )

            appendLine("""    </p:spTree>""")
            appendLine("""  </p:cSld>""")
            appendLine("""</p:sld>""")
        }
    }

    private fun paragraphXml(
        text: String,
        colorHex: String,
        szHundredthsPt: Int,
        bold: Boolean,
        algn: String,
        rtl: String
    ): String {
        val boldAttr = if (bold) " b=\"1\"" else ""
        return """<a:p><a:pPr algn="$algn" rtl="$rtl"/><a:r><a:rPr lang="fa-IR" sz="$szHundredthsPt"$boldAttr dirty="0"><a:solidFill><a:srgbClr val="$colorHex"/></a:solidFill><a:latin typeface="Vazirmatn"/><a:cs typeface="Vazirmatn"/></a:rPr><a:t>${escapeXml(text)}</a:t></a:r></a:p>"""
    }

    private fun textShapeXml(
        id: Int,
        name: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        paragraphsXml: String
    ): String = """      <p:sp>
        <p:nvSpPr><p:cNvPr id="$id" name="${escapeXml(name)}"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>
        <p:txBody><a:bodyPr wrap="square" rtlCol="0" anchor="t"/><a:lstStyle/>$paragraphsXml</p:txBody>
      </p:sp>"""

    private fun rectShapeXml(
        id: Int,
        name: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        fillHex: String
    ): String = """      <p:sp>
        <p:nvSpPr><p:cNvPr id="$id" name="$name"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val="$fillHex"/></a:solidFill><a:ln><a:noFill/></a:ln></p:spPr>
      </p:sp>"""

    private fun pictureXml(
        id: Int,
        name: String,
        rId: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long
    ): String = """      <p:pic>
        <p:nvPicPr><p:cNvPr id="$id" name="$name"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>
        <p:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>
        <p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="roundRect"><a:avLst/></a:prstGeom></p:spPr>
      </p:pic>"""

    private fun tableShapeXml(
        id: Int,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        headers: List<String>,
        rows: List<List<String>>,
        headerFillHex: String,
        textHex: String,
        algn: String,
        rtlAttr: String
    ): String {
        val cols = headers.size.coerceAtLeast(1)
        val colW = cx / cols
        return buildString {
            appendLine("""      <p:graphicFrame>""")
            appendLine("""        <p:nvGraphicFramePr><p:cNvPr id="$id" name="ComparisonTable"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>""")
            appendLine("""        <p:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>""")
            appendLine("""        <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table">""")
            appendLine("""          <a:tbl><a:tblPr firstRow="1" bandRow="1"/><a:tblGrid>""")
            repeat(cols) { appendLine("""            <a:gridCol w="$colW"/>""") }
            appendLine("""          </a:tblGrid>""")
            appendLine("""          <a:tr h="380000">""")
            headers.forEach { h ->
                appendLine("""            <a:tc><a:txBody><a:bodyPr/><a:lstStyle/>${paragraphXml(h, "FFFFFF", 1200, true, algn, rtlAttr)}</a:txBody><a:tcPr><a:solidFill><a:srgbClr val="$headerFillHex"/></a:solidFill></a:tcPr></a:tc>""")
            }
            appendLine("""          </a:tr>""")
            rows.take(5).forEach { row ->
                appendLine("""          <a:tr h="340000">""")
                for (c in 0 until cols) {
                    val cell = row.getOrElse(c) { "" }
                    appendLine("""            <a:tc><a:txBody><a:bodyPr/><a:lstStyle/>${paragraphXml(cell, textHex, 1100, false, algn, rtlAttr)}</a:txBody><a:tcPr><a:solidFill><a:srgbClr val="F6F2E9"/></a:solidFill></a:tcPr></a:tc>""")
                }
                appendLine("""          </a:tr>""")
            }
            appendLine("""          </a:tbl>""")
            appendLine("""        </a:graphicData></a:graphic>""")
            appendLine("""      </p:graphicFrame>""")
        }
    }
}
