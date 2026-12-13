package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiSchemasAndParsers
import com.example.ai.AnalysisCheckpointStore
import com.example.ai.ScientificDiagramRenderer
import com.example.ai.SlideCheckpointData
import com.example.export.PdfExporter
import com.example.export.PptxExporter
import com.example.model.ContentLevel
import com.example.model.DeckLanguage
import com.example.model.DocFormat
import com.example.model.HiradiaProject
import com.example.model.OutlineSection
import com.example.model.PresentationStyle
import com.example.model.ProjectJsonCodec
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.model.UploadedDocItem
import com.example.model.WritingStyle
import com.example.processing.DocumentProcessor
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
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("HIRADIA", context.getString(R.string.app_name))
        assertEquals("1.0.9", BuildConfig.VERSION_NAME)
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_hiradia_logo))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_notification_hiradia))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
    }

    @Test
    fun `project json codec round trip preserves persian and latin terms`() {
        val project = HiradiaProject(
            title = "آناتومی گیاهی",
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
            slides = listOf(
                SlideItem(
                    index = 0,
                    layoutType = SlideLayoutType.CONCEPT_EXPLANATION,
                    title = "ساختار مریستم",
                    formulas = listOf("ΔG = ΔH - T·ΔS"),
                    bullets = listOf("تقسیم میتوزی فعال", "تولید بافت‌های اولیه"),
                    sourcePageRef = "p. 14"
                )
            )
        )
        val encoded = ProjectJsonCodec.encodeProject(project)
        val decoded = ProjectJsonCodec.decodeProject(encoded)
        assertEquals(project.title, decoded.title)
        assertEquals("Apical Meristem", decoded.outline?.terminology?.first()?.english)
        assertEquals(1, decoded.slides.size)
        assertEquals(listOf("ΔG = ΔH - T·ΔS"), decoded.slides.first().formulas)
        assertEquals("p. 14", decoded.slides.first().sourcePageRef)
    }

    @Test
    fun `pptx exporter creates valid OpenXML presentation readable by DocumentProcessor`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val project = HiradiaProject(
            title = "Plant Anatomy Deck",
            settings = ProjectSettings(
                presentationStyle = PresentationStyle.BOTANICAL_GREEN,
                deckLanguage = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH
            ),
            outline = ScientificOutline(
                mainSubject = "مریستم رأسی (Apical Meristem)",
                detectedDiscipline = "Plant Anatomy",
                summary = "بررسی ساختار سلول‌های مریستمی در گیاهان آوندی",
                terminology = listOf(
                    ScientificTerm("آوند چوبی", "Xylem", "Xylum", "بافت هدایت‌کننده آب و املاح")
                )
            ),
            slides = listOf(
                SlideItem(
                    index = 0,
                    layoutType = SlideLayoutType.TITLE_COVER,
                    title = "مریستم رأسی (Apical Meristem)",
                    subtitle = "فصل اول • آناتومی گیاهی",
                    sourcePageRef = "p. 1"
                ),
                SlideItem(
                    index = 1,
                    layoutType = SlideLayoutType.COMPARISON_TABLE,
                    title = "مقایسه بافت‌های آوندی",
                    tableHeaders = listOf("ویژگی", "آوند چوبی (Xylem)", "آوند آبکش (Phloem)"),
                    tableRows = listOf(listOf("عملکرد", "انتقال آب", "انتقال مواد آلی")),
                    sourcePageRef = "p. 8"
                )
            )
        )

        val pptxFile = PptxExporter(context).export(project)
        assertTrue(pptxFile.exists() && pptxFile.length() > 1000)
        ZipFile(pptxFile).use { zip ->
            assertTrue(zip.getEntry("[Content_Types].xml") != null)
            assertTrue(zip.getEntry("ppt/presentation.xml") != null)
            assertTrue(zip.getEntry("ppt/slides/slide1.xml") != null)
            assertTrue(zip.getEntry("ppt/slides/slide2.xml") != null)
            assertTrue(zip.getEntry("ppt/notesSlides/notesSlide1.xml") != null)
            val slide2Xml = zip.getInputStream(zip.getEntry("ppt/slides/slide2.xml")).bufferedReader().readText()
            assertTrue(slide2Xml.contains("Apical") || slide2Xml.contains("Xylem"))
        }

        val parsedResult = DocumentProcessor(context).processUri(Uri.fromFile(pptxFile))
        assertTrue(parsedResult.isSuccess)
        val parsed = parsedResult.getOrThrow()
        assertEquals(2, parsed.pageCount)
        assertTrue(parsed.extractedText.contains("مریستم رأسی"))
        assertTrue(parsed.extractedText.contains("Xylem"))
    }

    @Test
    fun `schema repair handles markdown wrapped and truncated slide json`() {
        val wrappedAndTruncated = """
            Here is your structured output:
            ```json
            {
              "slides": [
                {
                  "layoutType": "TITLE_COVER",
                  "title": "مریستم رأسی (Apical Meristem)",
                  "subtitle": "ساختار و رشد اولیه گیاه",
                  "bullets": ["تقسیم میتوزی فعال", "تولید بافت‌های اولیه",],
                  "sourcePageRef": "p. 1",
                },
                {
                  "layoutType": "CONCEPT_EXPLANATION",
                  "title": "لایه تونیکا و کورپوس",
                  "bullets": ["لایه بیرونی تونیکا", "کورپوس داخلی"],
                  "bodyParagraph": "متن ناتمام به دلیل محدودیت توکن
        """.trimIndent()

        val slides = AiSchemasAndParsers.parseDeckJson(wrappedAndTruncated)
        assertTrue(slides.isNotEmpty())
        assertEquals(SlideLayoutType.TITLE_COVER, slides[0].layoutType)
        assertEquals("مریستم رأسی (Apical Meristem)", slides[0].title)
        assertEquals(2, slides[0].bullets.size)
        if (slides.size >= 2) {
            assertEquals("لایه تونیکا و کورپوس", slides[1].title)
        }
    }

    @Test
    fun `checkpoint store caches outline by docs and settings signature`() {
        val tempDir = java.nio.file.Files.createTempDirectory("hiradia_ckpt_test").toFile()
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

            val slide = SlideItem(
                index = 0,
                layoutType = SlideLayoutType.CONCEPT_EXPLANATION,
                title = "ترمودینامیک زیستی",
                formulas = listOf("ΔG = ΔH - T·ΔS")
            )
            val deckSig = store.computeDeckSignature(outline, ProjectSettings())
            store.saveSlideCheckpoint(
                SlideCheckpointData(
                    projectId = "proj-slide-1",
                    signature = deckSig,
                    totalBatches = 2,
                    completedBatches = mapOf(0 to listOf(slide))
                )
            )
            assertTrue(store.hasSlideCheckpoint("proj-slide-1"))
            val loadedSlideCkpt = store.loadSlideCheckpoint("proj-slide-1", deckSig)
            assertNotNull(loadedSlideCkpt)
            assertEquals(listOf("ΔG = ΔH - T·ΔS"), loadedSlideCkpt!!.completedBatches[0]?.first()?.formulas)
            store.clearAll("proj-slide-1")
            assertFalse(store.hasSlideCheckpoint("proj-slide-1"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `scientific diagram renderer creates non-empty PNG schematics for process and concept slides`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val renderer = ScientificDiagramRenderer(context)

        val processSlide = SlideItem(
            index = 1,
            layoutType = SlideLayoutType.PROCESS_STEPS,
            title = "چرخه فتوسنتز و تثبیت کربن",
            processSteps = listOf(
                "جذب نور در فتوسیستم II و تجزیه آب",
                "زنجیره انتقال الکترون و ساخت ATP",
                "تثبیت CO2 در چرخه کالوین (Calvin Cycle)"
            )
        )
        val processPngPath = renderer.renderSlideSchematic(
            slide = processSlide,
            style = PresentationStyle.BOTANICAL_GREEN,
            language = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH
        )
        assertNotNull(processPngPath)
        val processFile = java.io.File(processPngPath!!)
        assertTrue(processFile.exists() && processFile.length() > 1500)

        val conceptSlide = SlideItem(
            index = 2,
            layoutType = SlideLayoutType.CONCEPT_EXPLANATION,
            title = "ساختار آوند چوبی (Xylem)",
            subtitle = "انتقال شیره خام",
            bullets = listOf(
                "تراکئیدها: سلول‌های کشیده با دیواره لیگنینی",
                "عناصر آوندی: کانال‌های پیوسته انتقال آب"
            )
        )
        val conceptPngPath = renderer.renderSlideSchematic(
            slide = conceptSlide,
            style = PresentationStyle.DARK_SCIENTIFIC,
            language = DeckLanguage.PERSIAN
        )
        assertNotNull(conceptPngPath)
        val conceptFile = java.io.File(conceptPngPath!!)
        assertTrue(conceptFile.exists() && conceptFile.length() > 1500)
    }

    @Test
    fun `pdf exporter renders presentation slide and editorial study notes RTL layout cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val project = HiradiaProject(
            title = "آناتومی گیاهی پیشرفته: بررسی تخصصی مریستم‌های رأسی، تمایز بافت‌های آوندی و ساختار سلولی گیاهان آوندی",
            settings = ProjectSettings(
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
                    ScientificTerm("آوند چوبی", "Xylem", "Xylum", "انتقال آب و املاح معدنی از ریشه به ساقه"),
                    ScientificTerm("آوند آبکش", "Phloem", "Phloema", "انتقال مواد آلی فتوسنتزی به اندام‌های مصرف‌کننده")
                )
            ),
            slides = listOf(
                SlideItem(
                    index = 0,
                    layoutType = SlideLayoutType.TITLE_COVER,
                    title = "بافت‌های آوندی و رشد اولیه در گیاهان دو‌لپه و تک‌لپه با بررسی میکروسکوپی",
                    subtitle = "فصل دوم • آناتومی گیاهی",
                    sourcePageRef = "p. 1"
                ),
                SlideItem(
                    index = 1,
                    layoutType = SlideLayoutType.COMPARISON_TABLE,
                    title = "جدول مقایسه ساختاری و عملکردی Xylem و Phloem در ساقه‌های چوبی و علفی",
                    tableHeaders = listOf("شاخص", "آوند چوبی (Xylem)", "آوند آبکش (Phloem)"),
                    tableRows = listOf(
                        listOf("جهت حرکت", "یک‌طرفه به سمت بالا", "دوطرفه (Source به Sink)"),
                        listOf("وضعیت سلول", "مرده در بلوغ", "زنده (لوله‌های غربالی)"),
                        listOf("ماده انتقالی", "آب و یون‌های معدنی", "ساکارز و اسیدهای آمینه")
                    ),
                    sourcePageRef = "p. 9"
                )
            )
        )

        val schematicPath = ScientificDiagramRenderer(context).renderSlideSchematic(
            slide = project.slides[1],
            style = project.settings.presentationStyle,
            language = project.settings.deckLanguage
        )
        val projectWithVisual = if (schematicPath != null) {
            project.copy(
                slides = project.slides.mapIndexed { idx, s ->
                    if (idx == 1) s.copy(imagePath = schematicPath, imageCaption = "شکل ۱: مقایسه ساختار و انتقال مواد در آوند چوبی و آبکش") else s
                }
            )
        } else {
            project
        }

        val exporter = PdfExporter(context)
        val slideBmp = android.graphics.Bitmap.createBitmap(960, 540, android.graphics.Bitmap.Config.ARGB_8888)
        val notesBmp = android.graphics.Bitmap.createBitmap(595, 842, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            exporter.renderPreviewToCanvases(
                project = projectWithVisual.copy(slides = listOf(projectWithVisual.slides[1], projectWithVisual.slides[0])),
                slideCanvas = android.graphics.Canvas(slideBmp),
                notesCanvas = android.graphics.Canvas(notesBmp)
            )
            val slidePng = java.io.ByteArrayOutputStream().also {
                slideBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
            }.toByteArray()
            val notesPng = java.io.ByteArrayOutputStream().also {
                notesBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
            }.toByteArray()
            assertTrue(slidePng.size > 1000)
            assertTrue(notesPng.size > 1000)
        } finally {
            slideBmp.recycle()
            notesBmp.recycle()
        }
    }
}
