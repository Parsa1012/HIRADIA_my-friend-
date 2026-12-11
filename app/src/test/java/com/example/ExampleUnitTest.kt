package com.example

import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.IssueSeverity
import com.example.model.PresentationStyle
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun domainModels_preserveBilingualScientificMetadata() {
        val term = ScientificTerm(
            persian = "مریستم رأسی",
            english = "Apical Meristem",
            latin = "Meristema apicale",
            definition = "بافت زاینده در نوک ساقه و ریشه"
        )
        val project = HiradiaProject(
            title = "آناتومی گیاهی",
            settings = ProjectSettings(
                presentationStyle = PresentationStyle.BOTANICAL_GREEN,
                deckLanguage = DeckLanguage.BILINGUAL_PERSIAN_ENGLISH
            ),
            outline = ScientificOutline(
                mainSubject = "مریستم رأسی (Apical Meristem)",
                detectedDiscipline = "Botany",
                terminology = listOf(term)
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
        assertEquals("آناتومی گیاهی", project.title)
        assertEquals(PresentationStyle.BOTANICAL_GREEN, project.settings.presentationStyle)
        assertEquals("Apical Meristem", project.outline?.terminology?.first()?.english)
        assertTrue(project.slides.first().sourcePageRef.contains("14"))
        assertEquals(IssueSeverity.CRITICAL.name, "CRITICAL")
    }
}
