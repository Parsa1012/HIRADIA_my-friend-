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
import com.example.processing.DocumentProcessor
import com.example.security.ApiKeyPoolManager
import com.example.security.ApiKeyStatus
import com.example.security.EnginePreset
import com.example.security.GeminiModelCatalog
import com.example.security.KeySelectionMode
import com.example.security.KeyVaultStorage
import com.example.security.maskApiKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryVaultStorage : KeyVaultStorage {
    private var data: String? = null
    private var configData: String? = null
    override fun loadRaw(): String? = data
    override fun saveRaw(payload: String) {
        data = payload
    }

    override fun loadConfigRaw(): String? = configData
    override fun saveConfigRaw(payload: String) {
        configData = payload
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
        assertTrue(DocumentProcessor.MAX_PDF_RENDER_PAGES >= 70)
    }

    @Test
    fun modelCatalog_usesGemini35FlashLiteWithoutDeprecatedModels() {
        assertEquals("gemini-3.5-flash-lite", GeminiModelCatalog.DEFAULT_TEXT_MODEL)
        assertFalse(GeminiModelCatalog.supportedTextModels.any { it.id == "gemini-2.5-flash-lite" })
        val chain = GeminiModelCatalog.fallbackChainFor(GeminiModelCatalog.DEFAULT_TEXT_MODEL)
        assertEquals("gemini-3.5-flash-lite", chain.first())
        assertFalse(chain.contains("gemini-2.5-flash-lite"))
        assertEquals("gemini-3.5-flash-lite", GeminiModelCatalog.normalizeModel("gemini-2.5-flash-lite"))
    }

    @Test
    fun apiKeyPool_priorityQueuePresetsRoundRobinAndPersistenceWork() = runBlocking {
        var nowMs = 100_000L
        val vault = InMemoryVaultStorage()
        val pool = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })

        val added = pool.addKeys(
            rawInput = "AIzaSyExampleKeyOne12345\nAIzaSyExampleKeyTwo67890\nAIzaSyExampleKeyOne12345",
            customLabel = "Lab"
        )
        assertEquals(2, added)
        assertEquals(2, pool.currentSummary().readyCount)
        assertEquals("AIza••••2345", maskApiKey("AIzaSyExampleKeyOne12345"))

        // Default config uses gemini-3.5-flash-lite & Priority Queue
        assertEquals("gemini-3.5-flash-lite", pool.executionConfig.value.primaryModel)

        // Priority Queue always chooses priority 1 first until it enters cooldown
        pool.setKeySelectionMode(KeySelectionMode.PRIORITY_QUEUE)
        val p1 = pool.acquireKey()
        val p1Again = pool.acquireKey()
        assertNotNull(p1)
        assertEquals(1, p1!!.priority)
        assertEquals(p1.id, p1Again!!.id)

        // Cool down Priority 1 -> Priority Queue automatically switches to Priority 2
        pool.markCooldown(p1.id, 30_000L, "HTTP 429 rate limit")
        val p2 = pool.acquireKey()
        assertNotNull(p2)
        assertEquals(2, p2!!.priority)
        assertNotEquals(p1.id, p2.id)

        // Move Priority 2 up -> becomes Priority 1
        pool.moveKeyPriority(p2.id, -1)
        assertEquals(1, pool.keys.value.first { it.id == p2.id }.priority)

        // Apply High Speed preset and select gemini-2.5-flash -> confirm config persistence
        pool.applyPreset(EnginePreset.HIGH_SPEED)
        pool.setPrimaryModel("gemini-2.5-flash")
        assertEquals(KeySelectionMode.CONTROLLED_CONCURRENT, pool.executionConfig.value.keySelectionMode)
        assertEquals("gemini-2.5-flash", pool.executionConfig.value.primaryModel)

        // Cool down remaining key -> no key available until clock advances
        pool.markCooldown(p2.id, 15_000L, "Timeout")
        assertNull(pool.acquireKey())
        assertEquals(15_000L, pool.earliestCooldownRemainingMs())

        nowMs += 16_000L
        val recovered = pool.acquireKey()
        assertNotNull(recovered)

        // Mark invalid and confirm vault round-trip reloads keys + config cleanly
        pool.markInvalid(p1.id, "401 Unauthorized")
        assertEquals(ApiKeyStatus.INVALID, pool.keys.value.first { it.id == p1.id }.status)

        val reloaded = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })
        assertEquals(2, reloaded.keys.value.size)
        assertEquals("gemini-2.5-flash", reloaded.executionConfig.value.primaryModel)
        assertEquals(KeySelectionMode.CONTROLLED_CONCURRENT, reloaded.executionConfig.value.keySelectionMode)
    }
}
