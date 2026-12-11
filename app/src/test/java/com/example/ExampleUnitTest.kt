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
import com.example.security.ApiKeyPoolManager
import com.example.security.ApiKeyStatus
import com.example.security.KeyVaultStorage
import com.example.security.maskApiKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryVaultStorage : KeyVaultStorage {
    private var data: String? = null
    override fun loadRaw(): String? = data
    override fun saveRaw(payload: String) {
        data = payload
    }
}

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

    @Test
    fun apiKeyPool_roundRobinCooldownAndPersistenceWork() = runBlocking {
        var nowMs = 100_000L
        val vault = InMemoryVaultStorage()
        val pool = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })

        val added = pool.addKeys(
            rawInput = "AIzaSyExampleKeyOne12345\nAIzaSyExampleKeyTwo67890\nAIzaSyExampleKeyOne12345",
            customLabel = "Lab"
        )
        assertEquals(2, added)
        assertEquals(2, pool.currentSummary().readyCount)
        assertEquals(2, pool.activeConcurrencyLimit())
        assertEquals("AIza••••2345", maskApiKey("AIzaSyExampleKeyOne12345"))

        val first = pool.acquireKey()
        val second = pool.acquireKey()
        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first!!.id, second!!.id)

        // Put first key in 30s cooldown on 429 and confirm immediate rotation to second key
        pool.markCooldown(first.id, 30_000L, "HTTP 429 rate limit")
        assertEquals(1, pool.currentSummary().cooldownCount)
        assertEquals(1, pool.currentSummary().readyCount)

        val rotated = pool.acquireKey()
        assertNotNull(rotated)
        assertEquals(second.id, rotated!!.id)
        assertEquals(30_000L, pool.earliestCooldownRemainingMs())

        // Put second key in cooldown too -> no key available until cooldown expires
        pool.markCooldown(second.id, 15_000L, "Quota exceeded")
        assertNull(pool.acquireKey())
        assertEquals(15_000L, pool.earliestCooldownRemainingMs())

        // Advance clock 16 seconds -> second key automatically recovers
        nowMs += 16_000L
        val recovered = pool.acquireKey()
        assertNotNull(recovered)
        assertEquals(second.id, recovered!!.id)

        // Mark invalid and confirm vault round-trip reloads persisted keys cleanly
        pool.markInvalid(first.id, "401 Unauthorized")
        assertEquals(ApiKeyStatus.INVALID, pool.keys.value.first { it.id == first.id }.status)

        val reloaded = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })
        assertEquals(2, reloaded.keys.value.size)
        assertTrue(reloaded.keys.value.any { it.apiKey == "AIzaSyExampleKeyTwo67890" })
    }
}
