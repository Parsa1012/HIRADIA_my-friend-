package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.export.PptxExporter
import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.PresentationStyle
import com.example.model.ProjectJsonCodec
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.processing.DocumentProcessor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
