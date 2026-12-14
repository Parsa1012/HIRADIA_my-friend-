package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiSchemasAndParsers
import com.example.ai.AnalysisCheckpointStore
import com.example.ai.PdfSectionCheckpointData
import com.example.ai.ScientificDiagramRenderer
import com.example.ai.WebImageFetcher
import com.example.export.PdfExporter
import com.example.model.ContentLevel
import com.example.model.DeckLanguage
import com.example.model.DocFormat
import com.example.model.HiradiaProject
import com.example.model.ImageSourceType
import com.example.model.OutlineSection
import com.example.model.PdfCompressionLevel
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PdfSectionItem
import com.example.model.PdfSectionLayout
import com.example.model.PresentationStyle
import com.example.model.ProjectJsonCodec
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.UploadedDocItem
import com.example.model.WritingStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("HIRADIA", context.getString(R.string.app_name))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_hiradia_logo))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_notification_hiradia))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
    }

    @Test
    fun `project json codec round trip preserves persian pdf sections and web visual metadata`() {
        val project = HiradiaProject(
            title = "آناتومی گیاهی",
            settings = ProjectSettings(
                pdfLayoutMode = PdfDocumentLayoutMode.ILLUSTRATED_REPORT,
                pdfCompressionLevel = PdfCompressionLevel.HIGH_COMPRESSION
            ),
            outline = ScientificOutline(
                mainSubject = "مریستم رأسی",
                detectedDiscipline = "Botany",
                terminology = listOf(
                    ScientificTerm(
                        persian = "مریستم رأسی",
                        english = "Apical Meristem",
                        latin = "Meristema apicale",
                        definition = "بافت زاینده در نوک ساقه و ریشه"
                    )
                )
            ),
            sections = listOf(
                PdfSectionItem(
                    index = 0,
                    layoutType = PdfSectionLayout.CONCEPT_EXPLANATION,
                    title = "ساختار مریستم",
                    formulas = listOf("ΔG = ΔH - T·ΔS"),
                    bullets = listOf("تقسیم میتوزی فعال", "تولید بافت‌های اولیه"),
                    webImageQuery = "apical meristem plant tissue",
                    imageSourceType = ImageSourceType.WEB_FETCHED,
                    imageAttribution = "Wikimedia Commons",
                    sourcePageRef = "p. 14"
                )
            )
        )
        val encoded = ProjectJsonCodec.encodeProject(project)
        val decoded = ProjectJsonCodec.decodeProject(encoded)
        assertEquals(project.title, decoded.title)
        assertEquals(PdfDocumentLayoutMode.ILLUSTRATED_REPORT, decoded.settings.pdfLayoutMode)
        assertEquals(PdfCompressionLevel.HIGH_COMPRESSION, decoded.settings.pdfCompressionLevel)
        assertEquals("Apical Meristem", decoded.outline?.terminology?.first()?.english)
        assertEquals(1, decoded.sections.size)
        assertEquals(listOf("ΔG = ΔH - T·ΔS"), decoded.sections.first().formulas)
        assertEquals(ImageSourceType.WEB_FETCHED, decoded.sections.first().imageSourceType)
        assertEquals("Wikimedia Commons", decoded.sections.first().imageAttribution)
        assertEquals("p. 14", decoded.sections.first().sourcePageRef)
    }

    @Test
    fun `schema repair handles markdown wrapped and truncated pdf section json`() {
        val wrappedAndTruncated = """
            Here is your structured output:
            ```json
            {
              "sections": [
                {
                  "layoutType": "TITLE_COVER",
                  "title": "مریستم رأسی (Apical Meristem)",
                  "subtitle": "ساختار و رشد اولیه گیاه",
                  "bullets": ["تقسیم میتوزی فعال", "تولید بافت‌های اولیه",],
                  "webImageQuery": "apical meristem plant stem",
                  "sourcePageRef": "p. 1",
                },
                {
                  "layoutType": "CONCEPT_EXPLANATION",
                  "title": "لایه تونیکا و کورپوس",
                  "bullets": ["لایه بیرونی تونیکا", "کورپوس داخلی"],
                  "bodyParagraph": "متن ناتمام به دلیل محدودیت توکن
        """.trimIndent()

        val sections = AiSchemasAndParsers.parsePdfSectionsJson(wrappedAndTruncated)
        assertTrue(sections.isNotEmpty())
        assertEquals(PdfSectionLayout.TITLE_COVER, sections[0].layoutType)
        assertEquals("مریستم رأسی (Apical Meristem)", sections[0].title)
        assertEquals("apical meristem plant stem", sections[0].webImageQuery)
        assertEquals(2, sections[0].bullets.size)
        if (sections.size >= 2) {
            assertEquals("لایه تونیکا و کورپوس", sections[1].title)
        }
    }

    @Test
    fun `checkpoint store caches outline and pdf sections by signature`() {
        val tempDir = Files.createTempDirectory("hiradia_ckpt_test").toFile()
        try {
            val store = AnalysisCheckpointStore(tempDir)
            val doc = UploadedDocItem(
                id = "doc-1",
                uriString = "file:///sample.pdf",
                name = "botany.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                format = DocFormat.PDF,
                pageCount = 6,
                extractedText = "Sample botany text"
            )
            val sigStandard = store.computeSignature(listOf(doc), DeckLanguage.PERSIAN, ContentLevel.STANDARD, WritingStyle.ACADEMIC)
            val sigDetailed = store.computeSignature(listOf(doc), DeckLanguage.PERSIAN, ContentLevel.DETAILED, WritingStyle.EXAM_ORIENTED)
            assertNotEquals(sigStandard, sigDetailed)

            val outline = ScientificOutline(
                mainSubject = "آناتومی گیاهی",
                sections = listOf(OutlineSection(title = "مریستم", keyConcepts = listOf("تقسیم")))
            )
            store.saveCachedOutline(sigStandard, outline)
            val loaded = store.loadCachedOutline(sigStandard)
            assertNotNull(loaded)
            assertEquals("آناتومی گیاهی", loaded?.mainSubject)
            assertNull(store.loadCachedOutline(sigDetailed))

            val sec = PdfSectionItem(
                index = 0,
                layoutType = PdfSectionLayout.CONCEPT_EXPLANATION,
                title = "ترمودینامیک زیستی",
                formulas = listOf("ΔG = ΔH - T·ΔS")
            )
            val pdfSig = store.computePdfSignature(outline, ProjectSettings())
            store.savePdfCheckpoint(
                PdfSectionCheckpointData(
                    projectId = "proj-pdf-1",
                    signature = pdfSig,
                    totalBatches = 2,
                    completedBatches = mapOf(0 to listOf(sec))
                )
            )
            assertTrue(store.hasPdfCheckpoint("proj-pdf-1"))
            val loadedCkpt = store.loadPdfCheckpoint("proj-pdf-1", pdfSig)
            assertNotNull(loadedCkpt)
            assertEquals(listOf("ΔG = ΔH - T·ΔS"), loadedCkpt!!.completedBatches[0]?.first()?.formulas)
            store.clearAll("proj-pdf-1")
            assertFalse(store.hasPdfCheckpoint("proj-pdf-1"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `scientific diagram renderer creates non-empty schematics for process and concept pdf sections`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val renderer = ScientificDiagramRenderer(context)

        val processSec = PdfSectionItem(
            index = 1,
            layoutType = PdfSectionLayout.PROCESS_STEPS,
            title = "چرخه فتوسنتز و تثبیت کربن",
            processSteps = listOf(
                "جذب نور در فتوسیستم II و تجزیه آب",
                "زنجیره انتقال الکترون و ساخت ATP",
                "تثبیت CO2 در چرخه کالوین (Calvin Cycle)"
            )
        )
        val processPath = renderer.renderSectionSchematic(
            section = processSec,
            style = PresentationStyle.BOTANICAL_GREEN,
            language = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH
        )
        assertNotNull(processPath)
        val processFile = File(processPath!!)
        assertTrue(processFile.exists() && processFile.length() > 1500)

        val conceptSec = PdfSectionItem(
            index = 2,
            layoutType = PdfSectionLayout.CONCEPT_EXPLANATION,
            title = "ساختار آوند چوبی (Xylem)",
            subtitle = "انتقال شیره خام",
            bullets = listOf(
                "تراکئیدها: سلول‌های کشیده با دیواره لیگنینی",
                "عناصر آوندی: کانال‌های پیوسته انتقال آب"
            )
        )
        val conceptPath = renderer.renderSectionSchematic(
            section = conceptSec,
            style = PresentationStyle.DARK_SCIENTIFIC,
            language = DeckLanguage.PERSIAN
        )
        assertNotNull(conceptPath)
        val conceptFile = File(conceptPath!!)
        assertTrue(conceptFile.exists() && conceptFile.length() > 1500)
    }

    @Test
    fun `pdf exporter renders compressed A4 scientific handbook cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val project = HiradiaProject(
            title = "آناتومی گیاهی پیشرفته",
            settings = ProjectSettings(
                pdfLayoutMode = PdfDocumentLayoutMode.EDITORIAL_HANDBOOK,
                pdfCompressionLevel = PdfCompressionLevel.AUTO_BALANCED,
                presentationStyle = PresentationStyle.BOTANICAL_GREEN,
                deckLanguage = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH
            ),
            outline = ScientificOutline(
                mainSubject = "مریستم رأسی و بافت‌های آوندی",
                detectedDiscipline = "Botany",
                summary = "بررسی ساختار سلولی مریستم‌های اولیه و تمایز آوند چوبی و آبکش در گیاهان آوندی.",
                learningObjectives = listOf(
                    "شناخت لایه‌های تونیکا و کورپوس در مریستم رأسی",
                    "مقایسه ساختاری و عملکردی Xylem و Phloem"
                ),
                terminology = listOf(
                    ScientificTerm("آوند چوبی", "Xylem", "Xylum", "انتقال آب و املاح معدنی از ریشه به ساقه")
                )
            ),
            sections = listOf(
                PdfSectionItem(
                    index = 0,
                    layoutType = PdfSectionLayout.TITLE_COVER,
                    title = "بافت‌های آوندی و رشد اولیه",
                    subtitle = "فصل دوم • آناتومی گیاهی",
                    sourcePageRef = "p. 1"
                ),
                PdfSectionItem(
                    index = 1,
                    layoutType = PdfSectionLayout.COMPARISON_TABLE,
                    title = "جدول مقایسه ساختاری Xylem و Phloem",
                    tableHeaders = listOf("شاخص", "آوند چوبی (Xylem)", "آوند آبکش (Phloem)"),
                    tableRows = listOf(
                        listOf("جهت حرکت", "یک‌طرفه به سمت بالا", "دوطرفه"),
                        listOf("وضعیت سلول", "مرده در بلوغ", "زنده")
                    ),
                    sourcePageRef = "p. 9"
                )
            )
        )

        val schematicPath = ScientificDiagramRenderer(context).renderSectionSchematic(
            section = project.sections[1],
            style = project.settings.presentationStyle,
            language = project.settings.deckLanguage
        )
        val projectWithVisual = if (schematicPath != null) {
            project.copy(
                sections = project.sections.mapIndexed { idx, s ->
                    if (idx == 1) {
                        s.copy(
                            imagePath = schematicPath,
                            imageSourceType = ImageSourceType.SCIENTIFIC_SCHEMATIC,
                            imageCaption = "شکل ۱: مقایسه آوند چوبی و آبکش"
                        )
                    } else s
                }
            )
        } else project

        val exporter = PdfExporter(context)
        val result = exporter.exportHandbookPdf(projectWithVisual)
        assertTrue(result.file.exists() && result.compressedSizeBytes > 1000L)

        val previewBmp = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888)
        try {
            exporter.renderPreviewToCanvas(projectWithVisual, Canvas(previewBmp))
            val pngBytes = ByteArrayOutputStream().also {
                previewBmp.compress(Bitmap.CompressFormat.PNG, 90, it)
            }.toByteArray()
            assertTrue(pngBytes.size > 1000)
        } finally {
            previewBmp.recycle()
        }
    }

    @Test
    fun `wikimedia and wikipedia json parsers extract open license web figures`() {
        val wikimediaSample = """
            {
              "query": {
                "pages": {
                  "101": {
                    "title": "File:Plant_cell_chloroplast.png",
                    "imageinfo": [{
                      "mime": "image/png",
                      "width": 1200,
                      "height": 800,
                      "thumburl": "https://upload.wikimedia.org/thumb/chloroplast.png",
                      "url": "https://upload.wikimedia.org/chloroplast.png",
                      "descriptionurl": "https://commons.wikimedia.org/wiki/File:Plant_cell_chloroplast.png",
                      "extmetadata": {
                        "Artist": { "value": "<span>Mariana Ruiz Villarreal</span>" },
                        "LicenseShortName": { "value": "CC BY-SA 4.0" }
                      }
                    }]
                  },
                  "102": {
                    "title": "File:TooSmall.png",
                    "imageinfo": [{
                      "mime": "image/png",
                      "width": 80,
                      "height": 80,
                      "thumburl": "https://upload.wikimedia.org/small.png"
                    }]
                  }
                }
              }
            }
        """.trimIndent()
        val parsedWiki = WebImageFetcher.parseWikimediaSearchJson(wikimediaSample)
        assertEquals(1, parsedWiki.size)
        assertEquals("Plant cell chloroplast", parsedWiki.first().title)
        assertTrue(parsedWiki.first().attribution.contains("CC BY-SA 4.0"))

        val wpSample = """
            {
              "title": "Photosynthesis",
              "thumbnail": { "source": "https://upload.wikimedia.org/photosynthesis.jpg", "width": 640, "height": 480 },
              "originalimage": { "source": "https://upload.wikimedia.org/photosynthesis_orig.jpg", "width": 1400, "height": 1000 },
              "content_urls": { "desktop": { "page": "https://en.wikipedia.org/wiki/Photosynthesis" } }
            }
        """.trimIndent()
        val wpParsed = WebImageFetcher.parseWikipediaSummaryJson(wpSample)
        assertNotNull(wpParsed)
        assertEquals("Photosynthesis", wpParsed?.title)
        assertEquals("https://upload.wikimedia.org/photosynthesis_orig.jpg", wpParsed?.imageUrl)
    }
}
