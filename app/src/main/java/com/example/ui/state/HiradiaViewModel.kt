package com.example.ui.state

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.HiradiaApplication
import com.example.ai.ScientificDiagramRenderer
import com.example.ai.sanitizeSensitiveMessage
import com.example.export.PdfExporter
import com.example.export.PptxExporter
import com.example.localization.UiLanguage
import com.example.model.ImageStrategy
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.OutlineSection
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.ScientificOutline
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.security.AiExecutionConfig
import com.example.security.ApiKeyEntry
import com.example.security.EnginePreset
import com.example.security.KeySelectionMode
import com.example.security.isFirebaseReady
import com.example.service.AnalysisForegroundService
import com.example.service.AnalysisLiveStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "HiradiaViewModel"

sealed interface TaskUiState {
    data object Idle : TaskUiState
    data class Running(val message: String, val progress: Float? = null) : TaskUiState
    data class Success(val message: String) : TaskUiState
    data class Error(val message: String) : TaskUiState
}

class HiradiaViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val app = application as HiradiaApplication
    private val repository = app.repository
    val documentProcessor = app.documentProcessor
    val apiKeyPool = app.apiKeyPool
    private val restClient = app.restClient
    private val aiEngine = app.aiEngine
    private val analysisCoordinator = app.analysisCoordinator
    private val diagramRenderer = ScientificDiagramRenderer(application)
    private val pptxExporter = PptxExporter(application)
    private val pdfExporter = PdfExporter(application)

    val uiLanguage: StateFlow<UiLanguage> = repository.uiLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiLanguage.FA)

    val darkMode: StateFlow<Boolean> = repository.darkMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val recentProjects: StateFlow<List<HiradiaProject>> = repository.recentProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val exportHistory: StateFlow<List<ExportRecord>> = repository.exportHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val apiKeys: StateFlow<List<ApiKeyEntry>> = apiKeyPool.keys
    val executionConfig: StateFlow<AiExecutionConfig> = apiKeyPool.executionConfig
    val analysisStatus: StateFlow<AnalysisLiveStatus> = analysisCoordinator.status

    private val _currentProject = MutableStateFlow(HiradiaProject())
    val currentProject: StateFlow<HiradiaProject> = _currentProject.asStateFlow()

    private val _selectedSlideIndex = MutableStateFlow(0)
    val selectedSlideIndex: StateFlow<Int> = _selectedSlideIndex.asStateFlow()

    private val _taskState = MutableStateFlow<TaskUiState>(TaskUiState.Idle)
    val taskState: StateFlow<TaskUiState> = _taskState.asStateFlow()

    private val _isTestingAllKeys = MutableStateFlow(false)
    val isTestingAllKeys: StateFlow<Boolean> = _isTestingAllKeys.asStateFlow()

    private val undoStack = ArrayDeque<List<SlideItem>>()
    private val redoStack = ArrayDeque<List<SlideItem>>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _failedSlideSectionIds = MutableStateFlow<List<String>>(emptyList())
    val failedSlideSectionIds: StateFlow<List<String>> = _failedSlideSectionIds.asStateFlow()

    private var activeJob: Job? = null
    private var visualBatchJob: Job? = null
    private var lastUndoSlideId: String? = null
    private var lastUndoTimestampMs: Long = 0L

    init {
        refreshPoolCountsInStatus()
        viewModelScope.launch {
            analysisCoordinator.status.collect { live ->
                val cur = _currentProject.value
                if (live.projectId == cur.id && live.completedOutline != null) {
                    val nextTitle = live.completedOutline.mainSubject.takeIf { it.isNotBlank() } ?: cur.title
                    if (cur.outline != live.completedOutline || cur.title != nextTitle) {
                        _currentProject.value = cur.copy(title = nextTitle, outline = live.completedOutline)
                    }
                }
            }
        }
    }

    private fun refreshPoolCountsInStatus() {
        val summary = apiKeyPool.currentSummary()
        analysisCoordinator.update {
            it.copy(
                activeKeysCount = summary.readyCount,
                coolingKeysCount = summary.cooldownCount,
                exhaustedKeysCount = summary.quotaExhaustedCount
            )
        }
    }

    private fun appendLiveLog(message: String) {
        val summary = apiKeyPool.currentSummary()
        analysisCoordinator.appendLog(
            sanitizeSensitiveMessage(message),
            summary.readyCount,
            summary.cooldownCount,
            summary.quotaExhaustedCount
        )
    }

    fun applyEnginePreset(preset: EnginePreset) {
        viewModelScope.launch {
            apiKeyPool.applyPreset(preset)
            appendLiveLog("اعمال پیش‌فرض «${preset.titleFa}»")
            _taskState.value = TaskUiState.Success(
                if (uiLanguage.value == UiLanguage.FA) "پیش‌فرض «${preset.titleFa}» فعال شد." else "${preset.titleEn} preset applied."
            )
        }
    }

    fun selectPrimaryModel(modelId: String) {
        viewModelScope.launch {
            apiKeyPool.setPrimaryModel(modelId)
            analysisCoordinator.update { it.copy(currentModel = apiKeyPool.executionConfig.value.primaryModel) }
            appendLiveLog("مدل اصلی روی $modelId تنظیم شد")
        }
    }

    fun selectKeySelectionMode(mode: KeySelectionMode) {
        viewModelScope.launch {
            apiKeyPool.setKeySelectionMode(mode)
            appendLiveLog("نحوه استفاده از کلیدها: ${mode.titleFa}")
        }
    }

    fun addApiKeys(rawInput: String, customLabel: String = "") {
        viewModelScope.launch {
            val report = apiKeyPool.addKeysDetailed(rawInput, customLabel)
            refreshPoolCountsInStatus()
            val isFa = uiLanguage.value == UiLanguage.FA
            if (report.addedCount > 0) {
                val extra = buildList {
                    if (report.duplicateCount > 0) add(if (isFa) "${report.duplicateCount} تکراری نادیده گرفته شد" else "${report.duplicateCount} duplicate(s) skipped")
                    if (report.invalidCount > 0) add(if (isFa) "${report.invalidCount} نامعتبر" else "${report.invalidCount} invalid")
                }.joinToString(" • ")
                val msg = if (isFa) {
                    "${report.addedCount} کلید API با امنیت ذخیره شد" + if (extra.isNotBlank()) " ($extra)." else "."
                } else {
                    "Saved ${report.addedCount} API key(s) securely" + if (extra.isNotBlank()) " ($extra)." else "."
                }
                appendLiveLog("افزودن ${report.addedCount} کلید API جدید به استخر")
                _taskState.value = TaskUiState.Success(msg)
            } else if (report.duplicateCount > 0) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "این کلید(ها) قبلاً در استخر ثبت شده‌اند (تکراری)." else "Key(s) already exist in the pool (duplicate)."
                )
            } else {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "کلید معتبری یافت نشد (حداقل ۱۶ کاراکتر بدون فاصله)." else "No valid new API key found (min 16 chars)."
                )
            }
        }
    }

    fun updateApiKey(id: String, newLabel: String, newKey: String, newPriority: Int) {
        viewModelScope.launch {
            if (apiKeyPool.updateKey(id, newLabel, newKey, newPriority)) {
                refreshPoolCountsInStatus()
                appendLiveLog("به‌روزرسانی کلید و اولویت ($newPriority)")
            } else {
                _taskState.value = TaskUiState.Error(
                    if (uiLanguage.value == UiLanguage.FA) "کلید نامعتبر یا تکراری است." else "API key is invalid or duplicates an existing entry."
                )
            }
        }
    }

    fun moveKeyPriority(id: String, delta: Int) {
        viewModelScope.launch {
            apiKeyPool.moveKeyPriority(id, delta)
            refreshPoolCountsInStatus()
        }
    }

    fun moveKeyModelPriority(id: String, modelId: String, delta: Int) {
        viewModelScope.launch {
            apiKeyPool.moveKeyModelPriority(id, modelId, delta)
            appendLiveLog("تغییر اولویت مدل ($modelId) برای کلید انتخاب‌شده")
        }
    }

    fun toggleApiKey(id: String, enabled: Boolean) {
        viewModelScope.launch {
            apiKeyPool.toggleKey(id, enabled)
            refreshPoolCountsInStatus()
        }
    }

    fun removeApiKey(id: String) {
        viewModelScope.launch {
            apiKeyPool.removeKey(id)
            refreshPoolCountsInStatus()
        }
    }

    fun clearKeyCooldowns() {
        viewModelScope.launch {
            apiKeyPool.clearAllCooldowns()
            refreshPoolCountsInStatus()
            appendLiveLog("وضعیت خنک‌سازی کلیدها بازنشانی شد.")
        }
    }

    fun testApiKey(id: String) {
        val target = apiKeys.value.firstOrNull { it.id == id } ?: return
        val testModel = executionConfig.value.primaryModel
        viewModelScope.launch {
            apiKeyPool.setKeyTesting(id)
            val result = restClient.validateApiKey(target.apiKey, testModel)
            result.onSuccess { msg ->
                apiKeyPool.recordTestResult(id, true, msg)
                refreshPoolCountsInStatus()
                appendLiveLog("تست ${target.label} (${target.maskedKey()}) با $testModel موفق بود")
                _taskState.value = TaskUiState.Success("${target.label}: $msg")
            }.onFailure { err ->
                val reason = sanitizeSensitiveMessage(err.localizedMessage, 140).ifBlank { "Test failed" }
                apiKeyPool.recordTestResult(id, false, reason)
                refreshPoolCountsInStatus()
                appendLiveLog("تست ${target.label} (${target.maskedKey()}) ناموفق: $reason")
                _taskState.value = TaskUiState.Error("${target.label}: $reason")
            }
        }
    }

    fun testAllApiKeys() {
        if (_isTestingAllKeys.value) return
        val targets = apiKeys.value.filter { it.isEnabled }.ifEmpty { apiKeys.value }
        if (targets.isEmpty()) return
        val testModel = executionConfig.value.primaryModel
        viewModelScope.launch {
            _isTestingAllKeys.value = true
            val okCount = AtomicInteger(0)
            val failCount = AtomicInteger(0)
            val sem = Semaphore(3)
            try {
                coroutineScope {
                    targets.map { entry ->
                        async {
                            sem.withPermit {
                                apiKeyPool.setKeyTesting(entry.id)
                                val result = restClient.validateApiKey(entry.apiKey, testModel)
                                result.onSuccess { msg ->
                                    okCount.incrementAndGet()
                                    apiKeyPool.recordTestResult(entry.id, true, msg)
                                    appendLiveLog("تست ${entry.label} (${entry.maskedKey()}) موفق بود")
                                }.onFailure { err ->
                                    failCount.incrementAndGet()
                                    val reason = sanitizeSensitiveMessage(err.localizedMessage, 140).ifBlank { "Test failed" }
                                    apiKeyPool.recordTestResult(entry.id, false, reason)
                                    appendLiveLog("تست ${entry.label} (${entry.maskedKey()}) ناموفق: $reason")
                                }
                            }
                        }
                    }.awaitAll()
                }
                refreshPoolCountsInStatus()
                val ok = okCount.get()
                val fail = failCount.get()
                val summaryMsg = if (uiLanguage.value == UiLanguage.FA) {
                    "تست همه کلیدها ($testModel): $ok سالم، $fail نامعتبر"
                } else {
                    "Batch key test ($testModel): $ok healthy, $fail invalid"
                }
                if (fail == 0) {
                    _taskState.value = TaskUiState.Success(summaryMsg)
                } else {
                    _taskState.value = TaskUiState.Error(summaryMsg)
                }
            } finally {
                _isTestingAllKeys.value = false
            }
        }
    }

    fun setUiLanguage(language: UiLanguage) {
        viewModelScope.launch { repository.setUiLanguage(language) }
    }

    fun toggleUiLanguage() {
        val next = if (uiLanguage.value == UiLanguage.FA) UiLanguage.EN else UiLanguage.FA
        setUiLanguage(next)
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { repository.setDarkMode(enabled) }
    }

    fun clearTaskState() {
        _taskState.value = TaskUiState.Idle
    }

    fun pauseScientificAnalysis() {
        AnalysisForegroundService.requestPause(getApplication())
        viewModelScope.launch {
            apiKeyPool.releaseAllInFlight()
            refreshPoolCountsInStatus()
        }
    }

    fun resumeScientificAnalysis() {
        val targetProjectId = analysisStatus.value.projectId.ifBlank { _currentProject.value.id }
        if (targetProjectId == _currentProject.value.id) {
            analyzeDocuments()
        } else if (targetProjectId.isNotBlank()) {
            AnalysisForegroundService.resumeProject(getApplication(), targetProjectId)
        }
    }

    fun cancelActiveTask() {
        activeJob?.cancel()
        activeJob = null
        visualBatchJob?.cancel()
        visualBatchJob = null
        AnalysisForegroundService.requestCancel(getApplication())
        viewModelScope.launch {
            apiKeyPool.releaseAllInFlight()
            refreshPoolCountsInStatus()
        }
        val sum = apiKeyPool.currentSummary()
        analysisCoordinator.update {
            it.copy(
                isRunning = false,
                isPausedRetrying = false,
                isPausedByUser = false,
                activeWorkersCount = 0,
                estimatedRemainingSec = null,
                stage = if (uiLanguage.value == UiLanguage.FA) "لغو شد" else "Cancelled",
                activeKeysCount = sum.readyCount,
                coolingKeysCount = sum.cooldownCount,
                exhaustedKeysCount = sum.quotaExhaustedCount,
                lastError = null
            )
        }
        appendLiveLog("عملیات توسط کاربر لغو شد.")
        _taskState.value = TaskUiState.Idle
    }

    fun startNewProject() {
        activeJob?.cancel()
        activeJob = null
        visualBatchJob?.cancel()
        visualBatchJob = null
        undoStack.clear()
        redoStack.clear()
        lastUndoSlideId = null
        refreshUndoFlags()
        _failedSlideSectionIds.value = emptyList()
        _selectedSlideIndex.value = 0
        val defaultTitle = if (uiLanguage.value == UiLanguage.FA) "پروژه علمی جدید" else "New Academic Project"
        _currentProject.value = HiradiaProject(title = defaultTitle)
        _taskState.value = TaskUiState.Idle
    }

    fun openProject(project: HiradiaProject) {
        activeJob?.cancel()
        activeJob = null
        visualBatchJob?.cancel()
        visualBatchJob = null
        undoStack.clear()
        redoStack.clear()
        lastUndoSlideId = null
        refreshUndoFlags()
        _failedSlideSectionIds.value = emptyList()
        _selectedSlideIndex.value = 0
        _currentProject.value = project
        _taskState.value = TaskUiState.Idle
    }

    fun deleteProject(projectId: String) {
        if (analysisStatus.value.projectId == projectId &&
            (analysisStatus.value.isRunning || analysisStatus.value.isPausedByUser)
        ) {
            AnalysisForegroundService.requestCancel(getApplication())
        }
        viewModelScope.launch {
            repository.deleteProject(projectId)
            app.checkpointStore.clearAll(projectId)
            if (_currentProject.value.id == projectId) {
                startNewProject()
            }
        }
    }

    fun updateProjectTitle(title: String) {
        updateAndPersist(_currentProject.value.copy(title = title))
    }

    fun updateSettings(settings: ProjectSettings) {
        updateAndPersist(_currentProject.value.copy(settings = settings))
    }

    fun importFiles(uris: List<Uri>, onDone: () -> Unit = {}) {
        if (uris.isEmpty()) return
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        val targetProjectId = _currentProject.value.id
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Extracting documents...", 0.1f)
            try {
                val added = mutableListOf<com.example.model.UploadedDocItem>()
                val errors = mutableListOf<String>()
                uris.forEachIndexed { idx, uri ->
                    val frac = (idx + 1).toFloat() / uris.size.toFloat()
                    val result = documentProcessor.processUri(uri) { msg ->
                        _taskState.value = TaskUiState.Running(msg, frac)
                    }
                    result.onSuccess { added += it }
                    result.onFailure { errors += (it.localizedMessage ?: "Failed to read file.") }
                }

                if (added.isNotEmpty() && _currentProject.value.id == targetProjectId) {
                    val proj = _currentProject.value
                    val firstTitle = added.first().name.substringBeforeLast('.')
                    val nextTitle = if (proj.documents.isEmpty() && firstTitle.isNotBlank()) firstTitle else proj.title
                    updateAndPersist(proj.copy(title = nextTitle, documents = proj.documents + added))
                    appendLiveLog("بارگذاری ${added.size} فایل (${added.sumOf { it.pageCount }} صفحه)")
                    onDone()
                }

                if (errors.isNotEmpty()) {
                    _taskState.value = TaskUiState.Error(errors.joinToString("\n"))
                } else if (added.isNotEmpty()) {
                    _taskState.value = TaskUiState.Success("Imported ${added.size} file(s).")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Import failed.")
            }
        }
    }

    fun removeDocument(docId: String) {
        val proj = _currentProject.value
        updateAndPersist(proj.copy(documents = proj.documents.filterNot { it.id == docId }))
    }

    fun analyzeDocuments() {
        val proj = _currentProject.value
        if (proj.documents.isEmpty()) {
            val msg = if (uiLanguage.value == UiLanguage.FA) {
                "ابتدا حداقل یک فایل PDF، DOCX، PPTX یا تصویر بارگذاری کنید."
            } else "Upload at least one PDF, DOCX, PPTX, or image first."
            analysisCoordinator.update { it.copy(isRunning = false, lastError = msg) }
            _taskState.value = TaskUiState.Error(msg)
            return
        }

        if (!apiKeyPool.hasAnyEnabledKey() && !isFirebaseReady(getApplication())) {
            val msg = if (uiLanguage.value == UiLanguage.FA) {
                "هیچ کلید API فعالی ثبت نشده است. در تنظیمات حداقل یک کلید Gemini API اضافه و فعال کنید."
            } else "No active API key found. Add at least one Gemini API key in Settings."
            analysisCoordinator.update { it.copy(isRunning = false, lastError = msg) }
            _taskState.value = TaskUiState.Error(msg)
            return
        }

        viewModelScope.launch {
            val stamped = proj.copy(updatedAt = System.currentTimeMillis())
            _currentProject.value = stamped
            repository.saveProject(stamped)
            AnalysisForegroundService.startForProject(getApplication(), stamped.id)
        }
    }

    fun updateOutline(outline: ScientificOutline) {
        updateAndPersist(_currentProject.value.copy(outline = outline))
    }

    fun updateOutlineSection(updated: OutlineSection) {
        val outline = _currentProject.value.outline ?: return
        val next = outline.copy(
            sections = outline.sections.map { if (it.id == updated.id) updated else it }
        )
        updateOutline(next)
    }

    fun addOutlineSection() {
        val outline = _currentProject.value.outline ?: ScientificOutline(mainSubject = _currentProject.value.title)
        val newSec = OutlineSection(
            title = if (uiLanguage.value == UiLanguage.FA) "بخش علمی جدید" else "New Scientific Section",
            pageRef = "1"
        )
        updateOutline(outline.copy(sections = outline.sections + newSec))
    }

    fun removeOutlineSection(sectionId: String) {
        val outline = _currentProject.value.outline ?: return
        updateOutline(outline.copy(sections = outline.sections.filterNot { it.id == sectionId }))
    }

    fun generateSlidesAndIllustrations(
        forceRefresh: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val outline = proj.outline
        if (outline == null || outline.sections.none { it.included }) {
            _taskState.value = TaskUiState.Error(
                if (isFa) "ابتدا سند را تحلیل کنید و حداقل یک سرفصل فعال نگه دارید."
                else "Analyze a document and keep at least one outline section."
            )
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        _failedSlideSectionIds.value = emptyList()
        val initialSlidesSnapshot = proj.slides
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال بازنویسی علمی و آماده‌سازی اسلایدها..."
                else "Rewriting scientific content & assembling slides...",
                0.08f
            )
            try {
                pushUndoSnapshot(initialSlidesSnapshot)
                var hasNavigated = false

                val result = aiEngine.generateSlidesFromOutline(
                    outline = outline,
                    settings = proj.settings,
                    docs = proj.documents,
                    projectId = proj.id,
                    checkpointStore = app.checkpointStore,
                    forceRefresh = forceRefresh,
                    onProgress = { prog ->
                        val frac = if (prog.totalBatches > 0) {
                            (0.10f + 0.72f * (prog.completedBatches.toFloat() / prog.totalBatches.toFloat())).coerceIn(0.10f, 0.85f)
                        } else 0.25f
                        _taskState.value = TaskUiState.Running(
                            message = if (isFa) prog.stageFa else prog.stageEn,
                            progress = frac
                        )
                    },
                    onBatchSlidesReady = { orderedSlidesSoFar, _, _ ->
                        val latestProj = _currentProject.value
                        if (latestProj.id != proj.id) return@generateSlidesFromOutline
                        updateAndPersist(latestProj.copy(slides = orderedSlidesSoFar, qcReport = null))
                        if (!hasNavigated && orderedSlidesSoFar.isNotEmpty()) {
                            hasNavigated = true
                            _selectedSlideIndex.value = 0
                        }
                    }
                )

                val slides = result.slides
                if (_currentProject.value.id != proj.id) return@launch
                if (slides.isEmpty()) {
                    val errMsg = result.errorSummary ?: if (isFa) {
                        "تولید اسلاید ناموفق بود. وضعیت کلیدهای API یا اتصال شبکه را بررسی کنید."
                    } else {
                        "Slide generation failed. Check API keys or network connectivity."
                    }
                    _failedSlideSectionIds.value = result.failedSectionIds
                    _taskState.value = TaskUiState.Error(errMsg)
                    return@launch
                }

                // Persist text slides immediately so Slide Studio & Export are ready right away
                _selectedSlideIndex.value = 0
                updateAndPersist(_currentProject.value.copy(slides = slides, qcReport = null))
                _failedSlideSectionIds.value = result.failedSectionIds
                onComplete()

                val strategy = proj.settings.imageStrategy
                val visualTargets = slides.filter { s ->
                    s.layoutType != SlideLayoutType.TITLE_COVER &&
                        s.layoutType != SlideLayoutType.SUMMARY_TAKEAWAYS &&
                        s.layoutType != SlideLayoutType.GLOSSARY_REFERENCES &&
                        (strategy == ImageStrategy.GENERATE_NEW ||
                            s.imagePrompt.isNotBlank() ||
                            s.layoutType == SlideLayoutType.DIAGRAM_FOCUS ||
                            s.layoutType == SlideLayoutType.PROCESS_STEPS ||
                            s.layoutType == SlideLayoutType.COMPARISON_TABLE ||
                            !s.originalImagePath.isNullOrBlank())
                }.take(5)

                if (visualTargets.isEmpty()) {
                    if (result.failedSectionIds.isEmpty()) {
                        _taskState.value = TaskUiState.Success(
                            if (isFa) "${slides.size} اسلاید علمی ساخته شد."
                            else "Generated ${slides.size} academic slides."
                        )
                    } else {
                        val failedNames = result.failedSectionTitles.take(2).joinToString("، ")
                        _taskState.value = TaskUiState.Error(
                            if (isFa) "${slides.size} اسلاید ساخته شد؛ اما ${result.failedSectionIds.size} بخش ($failedNames) کامل نشد. می‌توانید مجدداً تلاش کنید."
                            else "Generated ${slides.size} slides; ${result.failedSectionIds.size} section(s) failed ($failedNames). You can retry failed sections."
                        )
                    }
                    return@launch
                }

                val discipline = outline.detectedDiscipline.ifBlank { outline.mainSubject }
                visualBatchJob = viewModelScope.launch {
                    var aiVisualCount = 0
                    var schematicCount = 0
                    var lastVisualWarning: String? = null
                    try {
                        visualTargets.forEachIndexed { cIdx, targetSlide ->
                            val stepFrac = 0.85f + 0.14f * ((cIdx + 1).toFloat() / visualTargets.size.toFloat())
                            _taskState.value = TaskUiState.Running(
                                if (isFa) "تولید و آماده‌سازی گرافیک علمی اسلاید ${targetSlide.index + 1} (${cIdx + 1} از ${visualTargets.size})..."
                                else "Synthesizing scientific visual ${cIdx + 1}/${visualTargets.size}...",
                                stepFrac
                            )

                            val latestSlide = _currentProject.value.slides.firstOrNull { it.id == targetSlide.id }
                                ?: targetSlide
                            var attachedPath: String? = latestSlide.imagePath
                            var markedAi = latestSlide.isAiGeneratedImage
                            var slideWarning: String? = null

                            val shouldTryEnhance = (strategy == ImageStrategy.IMPROVE_EXISTING ||
                                strategy == ImageStrategy.RECREATE_DIAGRAMS ||
                                (strategy == ImageStrategy.COMBINATION && latestSlide.layoutType == SlideLayoutType.DIAGRAM_FOCUS)) &&
                                !latestSlide.originalImagePath.isNullOrBlank()

                            val shouldTryGenerate = (strategy == ImageStrategy.GENERATE_NEW ||
                                strategy == ImageStrategy.COMBINATION ||
                                strategy == ImageStrategy.RECREATE_DIAGRAMS) &&
                                !shouldTryEnhance

                            if (shouldTryEnhance && !latestSlide.originalImagePath.isNullOrBlank()) {
                                runCatching {
                                    aiEngine.enhanceOrRecreateDiagram(
                                        originalPath = latestSlide.originalImagePath,
                                        slideTitle = latestSlide.title,
                                        caption = latestSlide.imageCaption.ifBlank { latestSlide.title },
                                        deckLanguage = proj.settings.deckLanguage
                                    )
                                }.onSuccess { path ->
                                    attachedPath = path
                                    markedAi = true
                                    aiVisualCount++
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    val cleanErr = sanitizeSensitiveMessage(err.localizedMessage, 110)
                                    lastVisualWarning = cleanErr
                                    appendLiveLog("بهبود تصویر اسلاید ${latestSlide.index + 1} انجام نشد ($cleanErr)؛ رسم دیاگرام شماتیک جایگزین...")
                                }
                            } else if (shouldTryGenerate) {
                                val effectivePrompt = latestSlide.imagePrompt.ifBlank {
                                    "${latestSlide.title}: ${latestSlide.subtitle}. ${latestSlide.bullets.take(3).joinToString("; ")}"
                                }
                                runCatching {
                                    aiEngine.generateScientificIllustration(
                                        subjectPrompt = effectivePrompt,
                                        discipline = discipline,
                                        deckLanguage = proj.settings.deckLanguage
                                    )
                                }.onSuccess { path ->
                                    attachedPath = path
                                    markedAi = true
                                    aiVisualCount++
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    val cleanErr = sanitizeSensitiveMessage(err.localizedMessage, 110)
                                    lastVisualWarning = cleanErr
                                    appendLiveLog("تصویرسازی ابری اسلاید ${latestSlide.index + 1} ناموفق بود ($cleanErr)؛ تولید نمودار شماتیک محلی...")
                                }
                            }

                            // Deterministic high-resolution schematic fallback whenever no image was produced (except PRESERVE_ORIGINAL)
                            if (attachedPath.isNullOrBlank() && strategy != ImageStrategy.PRESERVE_ORIGINAL) {
                                val schematicPath = runCatching {
                                    diagramRenderer.renderSlideSchematic(
                                        slide = latestSlide,
                                        style = proj.settings.presentationStyle,
                                        language = proj.settings.deckLanguage
                                    )
                                }.getOrNull()
                                if (!schematicPath.isNullOrBlank()) {
                                    attachedPath = schematicPath
                                    markedAi = false
                                    schematicCount++
                                    if (lastVisualWarning != null) {
                                        slideWarning = if (isFa) {
                                            "نمودار شماتیک علمی ساخته شد (تولید ابری در این کلید در دسترس نبود: $lastVisualWarning)"
                                        } else {
                                            "Structured scientific schematic rendered (cloud image unavailable: $lastVisualWarning)"
                                        }
                                    }
                                }
                            }

                            if (!attachedPath.isNullOrBlank()) {
                                val current = _currentProject.value
                                if (current.id != proj.id) return@launch
                                val mergedSlides = current.slides.map { existing ->
                                    if (existing.id == targetSlide.id) {
                                        existing.copy(
                                            imagePath = attachedPath,
                                            imageCaption = existing.imageCaption.ifBlank { existing.title },
                                            isAiGeneratedImage = markedAi,
                                            imageWarning = slideWarning
                                        )
                                    } else existing
                                }
                                updateAndPersist(current.copy(slides = mergedSlides))
                            }
                        }

                        if (_currentProject.value.id != proj.id) return@launch
                        val totalCount = _currentProject.value.slides.size
                        if (result.failedSectionIds.isEmpty()) {
                            val visualSummaryFa = when {
                                aiVisualCount > 0 && schematicCount > 0 -> "$aiVisualCount تصویر هوش مصنوعی و $schematicCount دیاگرام شماتیک"
                                aiVisualCount > 0 -> "$aiVisualCount تصویر علمی هوش مصنوعی"
                                schematicCount > 0 -> "$schematicCount نمودار شماتیک علمی"
                                else -> ""
                            }
                            val visualSummaryEn = when {
                                aiVisualCount > 0 && schematicCount > 0 -> "$aiVisualCount AI visuals + $schematicCount schematics"
                                aiVisualCount > 0 -> "$aiVisualCount AI visuals"
                                schematicCount > 0 -> "$schematicCount scientific schematics"
                                else -> ""
                            }
                            _taskState.value = TaskUiState.Success(
                                if (isFa) {
                                    "$totalCount اسلاید علمی ساخته شد" + if (visualSummaryFa.isNotBlank()) " ($visualSummaryFa)." else "."
                                } else {
                                    "Generated $totalCount academic slides" + if (visualSummaryEn.isNotBlank()) " ($visualSummaryEn)." else "."
                                }
                            )
                        } else {
                            val failedNames = result.failedSectionTitles.take(2).joinToString("، ")
                            _taskState.value = TaskUiState.Error(
                                if (isFa) "$totalCount اسلاید ساخته شد؛ اما ${result.failedSectionIds.size} بخش ($failedNames) کامل نشد. می‌توانید مجدداً تلاش کنید."
                                else "Generated $totalCount slides; ${result.failedSectionIds.size} section(s) failed ($failedNames). You can retry failed sections."
                            )
                        }
                    } catch (e: CancellationException) {
                        apiKeyPool.releaseAllInFlight()
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Background visual synthesis failed", e)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Deck generation timed out", e)
                _taskState.value = TaskUiState.Error(
                    if (isFa) "مهلت پاسخگویی ساخت اسلاید به پایان رسید. دوباره تلاش کنید."
                    else "Slide generation timed out. Please try again."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Slide generation failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "خطا در بازنویسی و ساخت اسلایدها." else "Slide generation failed."
                    }
                )
            }
        }
    }

    fun retryFailedSlideSections(onComplete: () -> Unit = {}) {
        val failedIds = _failedSlideSectionIds.value.toSet()
        if (failedIds.isEmpty()) {
            generateSlidesAndIllustrations(forceRefresh = true, onComplete = onComplete)
            return
        }
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val outline = proj.outline ?: return

        activeJob?.cancel()
        visualBatchJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "تلاش مجدد برای ${failedIds.size} بخش ناموفق..."
                else "Retrying ${failedIds.size} failed section(s)...",
                0.2f
            )
            try {
                val retryRes = aiEngine.generateSlidesFromOutline(
                    outline = outline,
                    settings = proj.settings,
                    docs = proj.documents,
                    projectId = proj.id,
                    checkpointStore = app.checkpointStore,
                    sectionIdsFilter = failedIds,
                    forceRefresh = true,
                    onProgress = { prog ->
                        _taskState.value = TaskUiState.Running(
                            message = if (isFa) prog.stageFa else prog.stageEn,
                            progress = 0.25f + 0.65f * (prog.completedBatches.toFloat() / prog.totalBatches.coerceAtLeast(1))
                        )
                    }
                )
                if (_currentProject.value.id != proj.id) return@launch
                if (retryRes.slides.isNotEmpty()) {
                    val recoveredWithSchematics = if (proj.settings.imageStrategy != ImageStrategy.PRESERVE_ORIGINAL) {
                        retryRes.slides.map { s ->
                            if (s.imagePath.isNullOrBlank() &&
                                s.layoutType != SlideLayoutType.TITLE_COVER &&
                                s.layoutType != SlideLayoutType.SUMMARY_TAKEAWAYS &&
                                s.layoutType != SlideLayoutType.GLOSSARY_REFERENCES
                            ) {
                                val sch = runCatching {
                                    diagramRenderer.renderSlideSchematic(s, proj.settings.presentationStyle, proj.settings.deckLanguage)
                                }.getOrNull()
                                if (!sch.isNullOrBlank()) s.copy(imagePath = sch, imageCaption = s.imageCaption.ifBlank { s.title }) else s
                            } else s
                        }
                    } else retryRes.slides
                    val latestProj = _currentProject.value
                    pushUndoSnapshot(latestProj.slides)
                    val combined = (latestProj.slides + recoveredWithSchematics).mapIndexed { i, s -> s.copy(index = i) }
                    updateAndPersist(latestProj.copy(slides = combined, qcReport = null))
                }
                _failedSlideSectionIds.value = retryRes.failedSectionIds
                if (retryRes.failedSectionIds.isEmpty()) {
                    _taskState.value = TaskUiState.Success(
                        if (isFa) "بخش‌های ناموفق با موفقیت بازسازی و اضافه شدند."
                        else "Failed sections recovered and added to Slide Studio."
                    )
                    onComplete()
                } else {
                    _taskState.value = TaskUiState.Error(
                        retryRes.errorSummary ?: if (isFa) "برخی بخش‌ها هنوز با خطا مواجه هستند." else "Some sections still failed."
                    )
                }
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "تلاش مجدد ناموفق بود." else "Retry failed."
                    }
                )
            }
        }
    }

    fun selectSlide(index: Int) {
        val count = _currentProject.value.slides.size
        if (count > 0) {
            _selectedSlideIndex.value = index.coerceIn(0, count - 1)
        }
    }

    fun updateSlide(updated: SlideItem, recordUndo: Boolean = true) {
        val proj = _currentProject.value
        if (recordUndo) pushUndoSnapshot(proj.slides, coalesceSlideId = updated.id)
        val nextSlides = proj.slides.map { if (it.id == updated.id) updated else it }
        updateAndPersist(proj.copy(slides = nextSlides))
    }

    fun addBlankSlide() {
        val proj = _currentProject.value
        pushUndoSnapshot(proj.slides)
        val newIdx = proj.slides.size
        val blank = SlideItem(
            index = newIdx,
            layoutType = SlideLayoutType.CONCEPT_EXPLANATION,
            title = if (uiLanguage.value == UiLanguage.FA) "اسلاید علمی جدید" else "New Scientific Slide",
            bullets = listOf(if (uiLanguage.value == UiLanguage.FA) "نکته علمی اول" else "First key scientific point")
        )
        updateAndPersist(proj.copy(slides = proj.slides + blank))
        _selectedSlideIndex.value = newIdx
    }

    fun deleteSlide(index: Int) {
        val proj = _currentProject.value
        if (index !in proj.slides.indices) return
        pushUndoSnapshot(proj.slides)
        val next = proj.slides.filterIndexed { i, _ -> i != index }
            .mapIndexed { i, s -> s.copy(index = i) }
        updateAndPersist(proj.copy(slides = next))
        _selectedSlideIndex.value = (_selectedSlideIndex.value).coerceAtMost((next.size - 1).coerceAtLeast(0))
    }

    fun moveSlide(index: Int, delta: Int) {
        val proj = _currentProject.value
        val target = index + delta
        if (index !in proj.slides.indices || target !in proj.slides.indices) return
        pushUndoSnapshot(proj.slides)
        val list = proj.slides.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        val reindexed = list.mapIndexed { i, s -> s.copy(index = i) }
        updateAndPersist(proj.copy(slides = reindexed))
        _selectedSlideIndex.value = target
    }

    fun undoSlides() {
        if (undoStack.isEmpty()) return
        val proj = _currentProject.value
        redoStack.addLast(proj.slides)
        val prev = undoStack.removeLast()
        lastUndoSlideId = null
        refreshUndoFlags()
        updateAndPersist(proj.copy(slides = prev))
        _selectedSlideIndex.value = _selectedSlideIndex.value.coerceIn(0, (prev.size - 1).coerceAtLeast(0))
    }

    fun redoSlides() {
        if (redoStack.isEmpty()) return
        val proj = _currentProject.value
        undoStack.addLast(proj.slides)
        val next = redoStack.removeLast()
        lastUndoSlideId = null
        refreshUndoFlags()
        updateAndPersist(proj.copy(slides = next))
        _selectedSlideIndex.value = _selectedSlideIndex.value.coerceIn(0, (next.size - 1).coerceAtLeast(0))
    }

    fun regenerateSlide(index: Int, instruction: String) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val target = proj.slides.getOrNull(index) ?: return
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال بازتولید اسلاید ${index + 1}..." else "Regenerating slide ${index + 1}...",
                0.5f
            )
            try {
                val regenerated = aiEngine.regenerateSingleSlide(target, proj.outline, proj.settings, instruction)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.slides)
                val targetPos = latestProj.slides.indexOfFirst { it.id == target.id }
                    .takeIf { it >= 0 } ?: index.coerceIn(0, latestProj.slides.lastIndex)
                val next = latestProj.slides.toMutableList().apply {
                    if (targetPos in indices) {
                        val currentSlide = this[targetPos]
                        set(
                            targetPos,
                            regenerated.copy(
                                imagePath = currentSlide.imagePath ?: regenerated.imagePath,
                                originalImagePath = currentSlide.originalImagePath ?: regenerated.originalImagePath,
                                isAiGeneratedImage = currentSlide.isAiGeneratedImage
                            )
                        )
                    }
                }
                updateAndPersist(latestProj.copy(slides = next))
                _taskState.value = TaskUiState.Success(
                    if (isFa) "اسلاید ${index + 1} با موفقیت به‌روزرسانی شد." else "Slide ${index + 1} updated."
                )
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "مهلت پاسخگویی بازتولید اسلاید به پایان رسید." else "Slide regeneration timed out."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Single slide regeneration failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "بازتولید اسلاید ناموفق بود." else "Failed to regenerate slide."
                    }
                )
            }
        }
    }

    fun generateIllustrationForSlide(index: Int, customPrompt: String) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val slide = proj.slides.getOrNull(index) ?: return
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال تولید تصویرسازی علمی (۳۰ تا ۶۰ ثانیه)..." else "Synthesizing scientific illustration (30-60s)...",
                0.5f
            )
            try {
                val promptToUse = customPrompt.ifBlank { slide.imagePrompt.ifBlank { "${slide.title}: ${slide.bodyParagraph.take(180)}" } }
                val discipline = proj.outline?.detectedDiscipline.orEmpty().ifBlank { "Biological & Academic Sciences" }
                val path = aiEngine.generateScientificIllustration(promptToUse, discipline, proj.settings.deckLanguage)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.slides)
                val next = latestProj.slides.mapIndexed { idxPos, existing ->
                    if (existing.id == slide.id || (latestProj.slides.none { it.id == slide.id } && idxPos == index)) {
                        existing.copy(
                            imagePath = path,
                            imagePrompt = promptToUse,
                            imageCaption = existing.imageCaption.ifBlank { existing.title },
                            isAiGeneratedImage = true,
                            imageWarning = null
                        )
                    } else existing
                }
                updateAndPersist(latestProj.copy(slides = next))
                appendLiveLog("تصویر علمی اسلاید ${index + 1} تولید شد.")
                _taskState.value = TaskUiState.Success(
                    if (isFa) "تصویرسازی علمی با موفقیت تولید شد." else "Scientific illustration generated."
                )
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "تولید تصویر پس از ۶۰ ثانیه منقضی شد." else "Image generation timed out after 60s."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                val errMsg = sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                    if (isFa) "تولید تصویر ناموفق بود." else "Image generation failed."
                }
                appendLiveLog("خطای تولید تصویر اسلاید ${index + 1}: $errMsg")
                _taskState.value = TaskUiState.Error(errMsg)
            }
        }
    }

    fun enhanceOriginalDiagram(index: Int) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val slide = proj.slides.getOrNull(index) ?: return
        val orig = slide.originalImagePath ?: slide.imagePath
        if (orig.isNullOrBlank()) {
            _taskState.value = TaskUiState.Error(
                if (isFa) "تصویر اصلی به این اسلاید متصل نیست." else "No original diagram attached to this slide."
            )
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال بازسازی دیاگرام علمی با حفظ دقت ساختار..." else "Reconstructing scientific diagram with accuracy preservation...",
                0.5f
            )
            try {
                val path = aiEngine.enhanceOrRecreateDiagram(orig, slide.title, slide.imageCaption, proj.settings.deckLanguage)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.slides)
                val next = latestProj.slides.mapIndexed { idxPos, existing ->
                    if (existing.id == slide.id || (latestProj.slides.none { it.id == slide.id } && idxPos == index)) {
                        existing.copy(
                            originalImagePath = orig,
                            imagePath = path,
                            isAiGeneratedImage = true,
                            imageWarning = null
                        )
                    } else existing
                }
                updateAndPersist(latestProj.copy(slides = next))
                appendLiveLog("دیاگرام اسلاید ${index + 1} بازسازی شد.")
                _taskState.value = TaskUiState.Success(
                    if (isFa) "دیاگرام بازسازی شد؛ از گزینه مقایسه برای بررسی قبل و بعد استفاده کنید."
                    else "Diagram reconstructed. Use Compare to inspect Original vs Improved."
                )
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "بازسازی دیاگرام منقضی شد." else "Diagram enhancement timed out."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Diagram enhancement failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "بهبود دیاگرام ناموفق بود." else "Diagram enhancement failed."
                    }
                )
            }
        }
    }

    fun useOriginalImageForSlide(index: Int) {
        val proj = _currentProject.value
        val slide = proj.slides.getOrNull(index) ?: return
        val orig = slide.originalImagePath ?: return
        pushUndoSnapshot(proj.slides)
        val updated = slide.copy(imagePath = orig, isAiGeneratedImage = false)
        updateAndPersist(proj.copy(slides = proj.slides.toMutableList().apply { set(index, updated) }))
    }

    fun runQualityControl() {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error(
                if (isFa) "ابتدا اسلایدها را تولید کنید." else "Generate slides before running Quality Control."
            )
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال ممیزی دقت علمی و تطبیق با منبع..." else "Auditing scientific consistency & source fidelity...",
                0.5f
            )
            try {
                val report: QualityControlReport = aiEngine.runQualityControl(proj.slides, proj.outline, proj.documents)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                updateAndPersist(latestProj.copy(qcReport = report))
                _taskState.value = TaskUiState.Success(
                    if (isFa) "بررسی کنترل کیفیت کامل شد (${report.issues.size} مورد)." else "Quality Control complete (${report.issues.size} finding(s))."
                )
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "بررسی کنترل کیفیت منقضی شد." else "Quality Control timed out."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "QC audit failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "بررسی کنترل کیفیت ناموفق بود." else "Quality Control failed."
                    }
                )
            }
        }
    }

    fun exportPptx(onExported: (ExportRecord) -> Unit = {}) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error(if (isFa) "اسلایدی برای خروجی وجود ندارد." else "No slides to export.")
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال ساخت فایل پاورپوینت قابل ویرایش (16:9 PPTX)..." else "Building editable 16:9 PPTX presentation...",
                0.6f
            )
            try {
                val file = pptxExporter.export(proj)
                val record = ExportRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = proj.id,
                    projectTitle = proj.title,
                    formatLabel = "PPTX",
                    mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    filePath = file.absolutePath,
                    fileName = file.name,
                    fileSizeBytes = file.length()
                )
                repository.saveExportRecord(record)
                _taskState.value = TaskUiState.Success(if (isFa) "فایل ${file.name} ساخته شد." else "Exported ${file.name}")
                onExported(record)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "PPTX export failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "PPTX export failed.")
            }
        }
    }

    fun exportPdf(studyNotesMode: Boolean, onExported: (ExportRecord) -> Unit = {}) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error(if (isFa) "اسلایدی برای خروجی وجود ندارد." else "No slides to export.")
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) {
                    if (studyNotesMode) "در حال رندر PDF جزوه مطالعاتی..." else "در حال رندر PDF اسلایدها..."
                } else {
                    if (studyNotesMode) "Rendering Study Notes PDF..." else "Rendering Presentation PDF..."
                },
                0.6f
            )
            try {
                val file: File = if (studyNotesMode) {
                    pdfExporter.exportStudyNotesPdf(proj)
                } else {
                    pdfExporter.exportPresentationPdf(proj)
                }
                val record = ExportRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = proj.id,
                    projectTitle = proj.title,
                    formatLabel = if (studyNotesMode) "PDF (Notes)" else "PDF (Slides)",
                    mimeType = "application/pdf",
                    filePath = file.absolutePath,
                    fileName = file.name,
                    fileSizeBytes = file.length()
                )
                repository.saveExportRecord(record)
                _taskState.value = TaskUiState.Success(if (isFa) "فایل ${file.name} ساخته شد." else "Exported ${file.name}")
                onExported(record)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "PDF export failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "PDF export failed.")
            }
        }
    }

    fun deleteExportRecord(id: String) {
        viewModelScope.launch { repository.deleteExportRecord(id) }
    }

    private fun pushUndoSnapshot(snapshot: List<SlideItem>, coalesceSlideId: String? = null) {
        val now = System.currentTimeMillis()
        if (coalesceSlideId != null &&
            coalesceSlideId == lastUndoSlideId &&
            (now - lastUndoTimestampMs) < 1_200L &&
            undoStack.isNotEmpty()
        ) {
            lastUndoTimestampMs = now
            redoStack.clear()
            refreshUndoFlags()
            return
        }
        if (undoStack.size >= 20) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        lastUndoSlideId = coalesceSlideId
        lastUndoTimestampMs = now
        redoStack.clear()
        refreshUndoFlags()
    }

    private fun refreshUndoFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    private fun updateAndPersist(project: HiradiaProject) {
        val stamped = project.copy(updatedAt = System.currentTimeMillis())
        _currentProject.value = stamped
        viewModelScope.launch {
            repository.saveProject(stamped)
        }
    }
}
