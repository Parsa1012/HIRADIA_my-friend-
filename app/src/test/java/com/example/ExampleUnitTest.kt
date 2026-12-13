package com.example

import com.example.ai.AiCircuitBreaker
import com.example.ai.AiEventLogger
import com.example.ai.AiEventSeverity
import com.example.ai.AiSchemasAndParsers
import com.example.ai.AnalysisCheckpointStore
import com.example.ai.CircuitBreakerOpenException
import com.example.ai.CircuitState
import com.example.ai.ExponentialBackoffPolicy
import com.example.ai.ImageGenerationException
import com.example.ai.InvalidRequestException
import com.example.ai.RateLimitException
import com.example.ai.SlideCheckpointData
import com.example.ai.StaggeredRequestQueue
import com.example.ai.sanitizeSensitiveMessage
import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.IssueSeverity
import com.example.model.OutlineSection
import com.example.model.PresentationStyle
import com.example.model.ProjectJsonCodec
import com.example.model.ProjectSettings
import com.example.model.ScientificOutline
import com.example.model.ScientificTerm
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.processing.DocumentProcessor
import com.example.security.AiExecutionConfig
import com.example.security.ApiKeyPoolManager
import com.example.security.ApiKeyStatus
import com.example.security.EnginePreset
import com.example.security.GeminiModelCatalog
import com.example.security.KeySelectionMode
import com.example.security.KeyVaultStorage
import com.example.security.maskApiKey
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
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
        assertEquals("gemini-2.5-flash-image", GeminiModelCatalog.IMAGE_PRIMARY_MODEL)
        assertEquals("gemini-3.1-flash-image-preview", GeminiModelCatalog.IMAGE_FALLBACK_MODEL)
        assertEquals(
            listOf(GeminiModelCatalog.IMAGE_PRIMARY_MODEL, GeminiModelCatalog.IMAGE_FALLBACK_MODEL),
            GeminiModelCatalog.supportedImageModels
        )
        assertFalse(GeminiModelCatalog.supportedImageModels.contains("gemini-2.0-flash-exp-image-generation"))
        assertFalse(GeminiModelCatalog.supportedImageModels.contains("gemini-2.5-flash-lite"))

        val badReq = InvalidRequestException("gemini-2.5-flash-image", "bad payload")
        assertFalse(badReq.shouldRotateKey)
        assertEquals("HTTP_400_INVALID_REQUEST", badReq.errorCode)

        val imgErr = ImageGenerationException("gemini-2.5-flash-image", "text-only response")
        assertEquals("IMAGE_GEN_EMPTY", imgErr.errorCode)
        assertTrue(imgErr.isRetryable)
        assertFalse(imgErr.shouldRotateKey)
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

    @Test
    fun quotaTracking_pullsSaturatedKeyOutOfRotationAndRecoversAfterMinuteWindow() = runBlocking {
        var nowMs = 500_000L
        val pool = ApiKeyPoolManager(storage = InMemoryVaultStorage(), clockMs = { nowMs })
        pool.addKeys("AIzaSyQuotaKeyOne123456\nAIzaSyQuotaKeyTwo654321", "QuotaTest")
        pool.updateExecutionConfig { it.copy(perKeyRpmLimit = 3, keySelectionMode = KeySelectionMode.PRIORITY_QUEUE) }

        val firstKeyId = pool.acquireKey()!!.id
        assertEquals(firstKeyId, pool.acquireKey()!!.id)
        val thirdPick = pool.acquireKey()!!
        assertEquals(firstKeyId, thirdPick.id)
        // After 3 requests in the same minute, key 1 must be marked QUOTA_EXHAUSTED and skipped
        assertEquals(ApiKeyStatus.QUOTA_EXHAUSTED, thirdPick.status)
        assertEquals(100, thirdPick.quotaUsagePercent(nowMs))

        val rotatedPick = pool.acquireKey()!!
        assertNotEquals(firstKeyId, rotatedPick.id)
        assertEquals(1, pool.currentSummary(nowMs).quotaExhaustedCount)

        // Advance past 60s window -> saturated key recovers automatically
        nowMs += 61_000L
        val recoveredFirst = pool.acquireKey()!!
        assertEquals(firstKeyId, recoveredFirst.id)
        assertEquals(0, pool.currentSummary(nowMs).quotaExhaustedCount)
    }

    @Test
    fun circuitBreaker_tripsOnConsecutiveFailuresAndRecoversViaHalfOpen() = runBlocking {
        var nowMs = 1_000L
        val logger = AiEventLogger(clockMs = { nowMs })
        val cb = AiCircuitBreaker(
            failureThreshold = 3,
            openDurationMs = 10_000L,
            eventLogger = logger,
            clockMs = { nowMs }
        )

        cb.beforeRequest()
        assertEquals(CircuitState.CLOSED, cb.snapshot.value.state)

        val err = RateLimitException("k1", 10_000L, "429")
        cb.recordFailure(err)
        cb.recordFailure(err)
        assertEquals(CircuitState.CLOSED, cb.snapshot.value.state)

        cb.recordFailure(err)
        assertEquals(CircuitState.OPEN, cb.snapshot.value.state)

        var threwOpen = false
        try {
            cb.beforeRequest()
        } catch (_: CircuitBreakerOpenException) {
            threwOpen = true
        }
        assertTrue(threwOpen)

        // Advance clock past openDurationMs -> enters HALF_OPEN then closes on success
        nowMs += 11_000L
        cb.beforeRequest()
        assertEquals(CircuitState.HALF_OPEN, cb.snapshot.value.state)

        cb.recordSuccess()
        assertEquals(CircuitState.CLOSED, cb.snapshot.value.state)
        assertEquals(0, cb.snapshot.value.consecutiveFailures)
        assertTrue(logger.events.value.any { it.severity == AiEventSeverity.CRITICAL && it.exceptionType == "HTTP_429_RATE_LIMIT" })
    }

    @Test
    fun staggeredQueueAndExponentialBackoff_enforcePacingAndDelayGrowth() = runBlocking {
        var nowMs = 10_000L
        val sleeps = mutableListOf<Long>()
        val queue = StaggeredRequestQueue(
            clockMs = { nowMs },
            sleepFn = { ms ->
                sleeps += ms
                nowMs += ms
            }
        )

        val w1 = queue.awaitTurn(minSpacingMs = 800L, label = "req-1")
        val w2 = queue.awaitTurn(minSpacingMs = 800L, label = "req-2")
        val w3 = queue.awaitTurn(minSpacingMs = 800L, label = "req-3")

        assertEquals(0L, w1)
        assertEquals(800L, w2)
        assertEquals(800L, w3)
        assertEquals(listOf(800L, 800L), sleeps)

        // Concurrent arrivals at identical timestamp get staggered 0ms, 800ms, 1600ms
        val burstSleeps = mutableListOf<Long>()
        val burstQueue = StaggeredRequestQueue(
            clockMs = { 20_000L },
            sleepFn = { ms -> burstSleeps += ms }
        )
        assertEquals(0L, burstQueue.awaitTurn(800L, "b1"))
        assertEquals(800L, burstQueue.awaitTurn(800L, "b2"))
        assertEquals(1_600L, burstQueue.awaitTurn(800L, "b3"))
        assertEquals(listOf(800L, 1_600L), burstSleeps)

        assertEquals(1_500L, ExponentialBackoffPolicy.computeDelayMs(1, baseDelayMs = 1_500L))
        assertEquals(3_000L, ExponentialBackoffPolicy.computeDelayMs(2, baseDelayMs = 1_500L))
        assertEquals(6_000L, ExponentialBackoffPolicy.computeDelayMs(3, baseDelayMs = 1_500L))
        assertEquals(12_000L, ExponentialBackoffPolicy.computeDelayMs(4, baseDelayMs = 1_500L))
    }

    @Test
    fun parallelHighSpeed_distributesAcrossDistinctIdleKeysAndReleasesCleanly() = runBlocking {
        val pool = ApiKeyPoolManager(storage = InMemoryVaultStorage())
        pool.addKeys(
            "AIzaSyWorkerOne1234567890\nAIzaSyWorkerTwo1234567890\nAIzaSyWorkerThree1234567",
            "Worker"
        )
        pool.applyPreset(EnginePreset.HIGH_SPEED)
        assertEquals(3, pool.activeConcurrencyLimit())

        val k1 = pool.acquireKey(preferIdleKeys = true)!!
        val k2 = pool.acquireKey(preferIdleKeys = true)!!
        val k3 = pool.acquireKey(preferIdleKeys = true)!!
        assertEquals(setOf(k1.id, k2.id, k3.id).size, 3)
        assertEquals(3, pool.currentSummary().inUseCount)

        pool.releaseKey(k1.id)
        val released = pool.keys.value.first { it.id == k1.id }
        assertEquals(0, released.inFlightCount)
        assertEquals(ApiKeyStatus.READY, released.status)

        // Priority Queue with preferIdleKeys=true also spills concurrent workers to idle key #2
        pool.releaseAllInFlight()
        pool.setKeySelectionMode(KeySelectionMode.PRIORITY_QUEUE)
        val firstPrio = pool.acquireKey(preferIdleKeys = true)!!
        val secondPrio = pool.acquireKey(preferIdleKeys = true)!!
        assertEquals(1, firstPrio.priority)
        assertEquals(2, secondPrio.priority)
        assertNotEquals(firstPrio.id, secondPrio.id)
    }

    @Test
    fun defensiveVaultParsing_handlesCorruptDataDuplicatesAndValidation() = runBlocking {
        val vault = InMemoryVaultStorage().apply {
            saveConfigRaw("CORRUPTED_CONFIG\tBAD\t999")
            saveRaw(
                listOf(
                    "GARBAGE_ROW",
                    "V2\tzz\tnot_hex\tdeadbeef\t1\t99",
                    "V2\t6b31\t4b31\t41497a61537956616c69644b6579313233343536\t1\t1",
                    "V2\t6b32\t4b32\t41497a61537956616c69644b6579313233343536\t1\t2" // duplicate key hex
                ).joinToString("\n")
            )
        }
        val pool = ApiKeyPoolManager(storage = vault)
        assertEquals(1, pool.keys.value.size)
        assertEquals("AIzaSyValidKey123456", pool.keys.value.first().apiKey)
        assertEquals(GeminiModelCatalog.DEFAULT_TEXT_MODEL, pool.executionConfig.value.primaryModel)

        val report = pool.addKeysDetailed("short\nAIzaSyValidKey123456\nAIzaSyBrandNewKey9876543")
        assertEquals(1, report.addedCount)
        assertEquals(1, report.duplicateCount)
        assertEquals(1, report.invalidCount)
    }

    @Test
    fun sanitizeSensitiveMessage_redactsApiKeysAndStackTraces() {
        val logger = AiEventLogger()
        val raw = "HTTP 403 error with X-goog-api-key=AIzaSySecretTokenValue1234567890 and key AIzaSyAnotherLeak999999\n\tat com.example.ai.GeminiRestClient.executePost(GeminiRestClient.kt:196)\nCaused by: java.io.IOException: fail"
        val clean = sanitizeSensitiveMessage(raw)
        assertFalse(clean.contains("AIzaSySecretTokenValue1234567890"))
        assertFalse(clean.contains("AIzaSyAnotherLeak999999"))
        assertFalse(clean.contains("GeminiRestClient.kt"))
        assertFalse(clean.contains("Caused by:"))
        assertTrue(clean.contains("HTTP 403"))

        logger.log(AiEventSeverity.ERROR, "Auth", raw)
        val logged = logger.events.value.first().message
        assertFalse(logged.contains("AIzaSySecretTokenValue"))
        assertFalse(logged.contains("GeminiRestClient.kt"))
    }

    @Test
    fun outlineConsolidation_mergesOverlappingHeadingsAndFiltersGlossaryStubs() {
        val term = ScientificTerm(persian = "میتوز", english = "Mitosis", definition = "تقسیم هسته")
        val p1 = ScientificOutline(
            mainSubject = "رشد گیاهی",
            detectedDiscipline = "Botany",
            sections = listOf(
                OutlineSection(
                    title = "۱. مریستم‌های رأسی",
                    subtitle = "بررسی ساختار بخش انتهایی ساقه",
                    pageRef = "1",
                    keyConcepts = listOf("لایه تونیکا")
                ),
                OutlineSection(title = "میتوز") // fragmented glossary stub
            ),
            terminology = listOf(term)
        )
        val p2 = ScientificOutline(
            mainSubject = "رشد گیاهی",
            sections = listOf(
                OutlineSection(
                    title = "مریستم‌های رأسی",
                    pageRef = "2",
                    keyConcepts = listOf("لایه کورپوس"),
                    processes = listOf("تمایز بافتی")
                ),
                OutlineSection(
                    title = "۲. بافت‌های هادی اولیه",
                    subtitle = "آوند چوبی و آبکش",
                    pageRef = "3",
                    keyConcepts = listOf("پروتوگزیلم")
                )
            ),
            terminology = listOf(term)
        )

        val merged = AiSchemasAndParsers.mergePartialOutlines(listOf(p1, p2), "Fallback")
        assertEquals(2, merged.sections.size)
        assertEquals(listOf("لایه تونیکا", "لایه کورپوس"), merged.sections[0].keyConcepts)
        assertEquals("1, 2", merged.sections[0].pageRef)
        assertEquals(1, merged.terminology.size)
    }

    @Test
    fun perKeyModelPriorityChain_isolatesFailuresAndPersistsInV3Vault() = runBlocking {
        var nowMs = 200_000L
        val vault = InMemoryVaultStorage()
        val pool = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })

        pool.addKeysDetailed(
            rawInput = "AIzaSyCustomChainOne123456",
            customLabel = "KeyA",
            modelPriorityChain = listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.5-pro")
        )
        pool.addKeysDetailed(
            rawInput = "AIzaSyCustomChainTwo654321",
            customLabel = "KeyB",
            modelPriorityChain = listOf("gemini-3.5-flash-lite", "gemini-2.5-pro", "gemini-2.5-flash")
        )

        val keyA = pool.keys.value.first { it.label == "KeyA" }
        val keyB = pool.keys.value.first { it.label == "KeyB" }

        // Promote gemini-2.5-flash on KeyA only; KeyB chain must remain untouched
        pool.moveKeyModelPriority(keyA.id, "gemini-2.5-flash", -1)
        val updatedA = pool.keys.value.first { it.id == keyA.id }
        val unchangedB = pool.keys.value.first { it.id == keyB.id }
        assertEquals("gemini-2.5-flash", updatedA.effectiveModelChain().first())
        assertEquals("gemini-3.5-flash-lite", unchangedB.effectiveModelChain().first())

        // Acquire KeyA + gemini-2.5-flash, then fail that model on KeyA
        pool.setKeySelectionMode(KeySelectionMode.PRIORITY_QUEUE)
        val acquired1 = pool.acquireKeyAndModel(preferIdleKeys = false)!!
        assertEquals(keyA.id, acquired1.first.id)
        assertEquals("gemini-2.5-flash", acquired1.second)

        val hasFallback = pool.markModelFailure(
            id = keyA.id,
            modelName = "gemini-2.5-flash",
            cooldownMs = 25_000L,
            reason = "429 Model quota",
            isQuotaLimit = false
        )
        assertTrue(hasFallback)

        // KeyA switches to its next model while staying READY; KeyB remains clean on gemini-2.5-flash
        val afterFailA = pool.keys.value.first { it.id == keyA.id }
        val afterFailB = pool.keys.value.first { it.id == keyB.id }
        assertEquals(ApiKeyStatus.READY, afterFailA.status)
        assertEquals("gemini-3.5-flash-lite", afterFailA.nextAvailableModel(nowMs = nowMs))
        assertEquals(0L, afterFailB.remainingModelCooldownSec("gemini-2.5-flash", nowMs))

        // Vault reload preserves per-key chains
        val reloaded = ApiKeyPoolManager(storage = vault, clockMs = { nowMs })
        val reloadedA = reloaded.keys.value.first { it.label == "KeyA" }
        assertEquals(listOf("gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-2.5-pro"), reloadedA.modelPriorityChain)
    }

    @Test
    fun timeoutsAndQuarantine_raiseDefaultsAndExcludeInvalidKeys() = runBlocking {
        val defaultCfg = AiExecutionConfig()
        assertTrue(defaultCfg.requestTimeoutMs >= 45_000)
        EnginePreset.entries.forEach { preset ->
            assertTrue(AiExecutionConfig.fromPreset(preset).requestTimeoutMs >= 45_000)
        }

        val pool = ApiKeyPoolManager(storage = InMemoryVaultStorage())
        pool.addKeys("AIzaSyAuthFailKeyOne12345\nAIzaSyHealthyKeyTwo67890", "Pool")
        val k1 = pool.keys.value[0]
        val k2 = pool.keys.value[1]

        pool.markInvalid(k1.id, "401 Unauthorized API Key")
        val acquired = pool.acquireKeyAndModel(preferIdleKeys = false)
        assertNotNull(acquired)
        assertEquals(k2.id, acquired!!.first.id)
        assertEquals(1, pool.currentSummary().invalidCount)
    }

    @Test
    fun scientificFormulasAndSlideModel_formatCleanUnicodeNotation() {
        val formatted = AiSchemasAndParsers.formatScientificNotation(
            "\$\\Delta G = \\Delta H - T \\cdot \\Delta S\$, H_{2}O \\rightarrow H^{+} + OH^{-}, \\frac{a}{b}"
        )
        assertTrue(formatted.contains("ΔG"))
        assertTrue(formatted.contains("·"))
        assertTrue(formatted.contains("H₂O"))
        assertTrue(formatted.contains("→"))
        assertTrue(formatted.contains("H⁺"))
        assertTrue(formatted.contains("(a)/(b)"))

        val slide = SlideItem(
            index = 0,
            layoutType = SlideLayoutType.CONCEPT_EXPLANATION,
            title = "ترمودینامیک زیستی",
            formulas = listOf("ΔG = ΔH - T·ΔS", "H₂O ⇌ H⁺ + OH⁻"),
            bullets = listOf("پایداری واکنش خودبه‌خودی")
        )
        val ckpt = SlideCheckpointData(
            projectId = "proj-ckpt-1",
            signature = "sig-123",
            totalBatches = 2,
            completedBatches = mapOf(0 to listOf(slide))
        )
        assertEquals(listOf("ΔG = ΔH - T·ΔS", "H₂O ⇌ H⁺ + OH⁻"), ckpt.completedBatches[0]?.first()?.formulas)
        assertEquals(2, ckpt.totalBatches)

        EnginePreset.entries.forEach { preset ->
            assertTrue(preset.descFa.isNotBlank() && preset.descEn.isNotBlank())
        }
        KeySelectionMode.entries.forEach { mode ->
            assertTrue(mode.descFa.isNotBlank() && mode.descEn.isNotBlank())
        }
    }
}
