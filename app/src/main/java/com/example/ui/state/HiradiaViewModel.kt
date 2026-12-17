package com.example.ui.state

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.HiradiaApplication
import com.example.ai.ScientificDiagramRenderer
import com.example.ai.WebImageCandidate
import com.example.ai.sanitizeSensitiveMessage
import com.example.export.PdfExporter
import com.example.localization.UiLanguage
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.ImageSourceType
import com.example.model.ImageStrategy
import com.example.model.OutlineSection
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PdfSectionItem
import com.example.model.PdfSectionLayout
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.ScientificOutline
import com.example.model.UploadedDocItem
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

    private val _selectedSectionIndex = MutableStateFlow(0)
    val selectedSectionIndex: StateFlow<Int> = _selectedSectionIndex.asStateFlow()

    private val _taskState = MutableStateFlow<TaskUiState>(TaskUiState.Idle)
    val taskState: StateFlow<TaskUiState> = _taskState.asStateFlow()

    private val _isTestingAllKeys = MutableStateFlow(false)
    val isTestingAllKeys: StateFlow<Boolean> = _isTestingAllKeys.asStateFlow()

    private val undoStack = ArrayDeque<List<PdfSectionItem>>()
    private val redoStack = ArrayDeque<List<PdfSectionItem>>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _failedPdfSectionIds = MutableStateFlow<List<String>>(emptyList())
    val failedPdfSectionIds: StateFlow<List<String>> = _failedPdfSectionIds.asStateFlow()

    private val _webImageResults = MutableStateFlow<List<WebImageCandidate>>(emptyList())
    val webImageResults: StateFlow<List<WebImageCandidate>> = _webImageResults.asStateFlow()

    private val _isSearchingWebImages = MutableStateFlow(false)
    val isSearchingWebImages: StateFlow<Boolean> = _isSearchingWebImages.asStateFlow()

    private var activeJob: Job? = null
    private var visualBatchJob: Job? = null
    private var webSearchJob: Job? = null
    private var lastUndoSectionId: String? = null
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
        webSearchJob?.cancel()
        webSearchJob = null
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
        webSearchJob?.cancel()
        webSearchJob = null
        undoStack.clear()
        redoStack.clear()
        lastUndoSectionId = null
        refreshUndoFlags()
        _failedPdfSectionIds.value = emptyList()
        _webImageResults.value = emptyList()
        _selectedSectionIndex.value = 0
        val defaultTitle = if (uiLanguage.value == UiLanguage.FA) "جزوه علمی جدید" else "New Academic PDF Project"
        _currentProject.value = HiradiaProject(title = defaultTitle)
        _taskState.value = TaskUiState.Idle
    }

    fun openProject(project: HiradiaProject) {
        activeJob?.cancel()
        activeJob = null
        visualBatchJob?.cancel()
        visualBatchJob = null
        webSearchJob?.cancel()
        webSearchJob = null
        undoStack.clear()
        redoStack.clear()
        lastUndoSectionId = null
        refreshUndoFlags()
        _failedPdfSectionIds.value = emptyList()
        _webImageResults.value = emptyList()
        _selectedSectionIndex.value = 0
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
            val isFa = uiLanguage.value == UiLanguage.FA
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال استخراج متن و صفحات اسناد..." else "Extracting documents...",
                0.1f
            )
            try {
                val added = mutableListOf<UploadedDocItem>()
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
                    _taskState.value = TaskUiState.Success(
                        if (isFa) "${added.size} فایل آماده تحلیل علمی شد." else "Imported ${added.size} file(s)."
                    )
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
                "ابتدا حداقل یک فایل PDF، DOCX یا تصویر صفحه کتاب بارگذاری کنید."
            } else "Upload at least one PDF, DOCX, or image first."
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

    fun generatePdfSectionsAndVisuals(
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
        _failedPdfSectionIds.value = emptyList()
        val initialSectionsSnapshot = proj.sections

        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال بازنویسی علمی و تدوین بخش‌های PDF..."
                else "Rewriting scientific content & structuring PDF sections...",
                0.08f
            )
            try {
                pushUndoSnapshot(initialSectionsSnapshot)
                var hasNavigated = false

                val result = aiEngine.generatePdfSectionsFromOutline(
                    outline = outline,
                    settings = proj.settings,
                    docs = proj.documents,
                    projectId = proj.id,
                    checkpointStore = app.checkpointStore,
                    forceRefresh = forceRefresh,
                    onProgress = { prog ->
                        val frac = if (prog.totalBatches > 0) {
                            (0.10f + 0.68f * (prog.completedBatches.toFloat() / prog.totalBatches.toFloat())).coerceIn(0.10f, 0.80f)
                        } else 0.25f
                        _taskState.value = TaskUiState.Running(
                            message = if (isFa) prog.stageFa else prog.stageEn,
                            progress = frac
                        )
                    },
                    onBatchSectionsReady = { orderedSectionsSoFar, _, _ ->
                        val latestProj = _currentProject.value
                        if (latestProj.id != proj.id) return@generatePdfSectionsFromOutline
                        updateAndPersist(latestProj.copy(sections = orderedSectionsSoFar, qcReport = null))
                        if (!hasNavigated && orderedSectionsSoFar.isNotEmpty()) {
                            hasNavigated = true
                            _selectedSectionIndex.value = 0
                        }
                    }
                )

                val sections = result.sections
                if (_currentProject.value.id != proj.id) return@launch
                if (sections.isEmpty()) {
                    val errMsg = result.errorSummary ?: if (isFa) {
                        "تولید بخش‌های PDF ناموفق بود. وضعیت کلیدهای API یا اتصال شبکه را بررسی کنید."
                    } else {
                        "PDF section generation failed. Check API keys or network connectivity."
                    }
                    _failedPdfSectionIds.value = result.failedSectionIds
                    _taskState.value = TaskUiState.Error(errMsg)
                    return@launch
                }

                _selectedSectionIndex.value = 0
                updateAndPersist(_currentProject.value.copy(sections = sections, qcReport = null))
                _failedPdfSectionIds.value = result.failedSectionIds
                onComplete()

                val strategy = proj.settings.imageStrategy
                val visualTargets = sections.filter { s ->
                    s.layoutType != PdfSectionLayout.TITLE_COVER &&
                        s.layoutType != PdfSectionLayout.SUMMARY_TAKEAWAYS &&
                        s.layoutType != PdfSectionLayout.GLOSSARY_REFERENCES &&
                        (strategy != ImageStrategy.PRESERVE_ORIGINAL || !s.originalImagePath.isNullOrBlank())
                }.take(6)

                if (visualTargets.isEmpty() || strategy == ImageStrategy.PRESERVE_ORIGINAL) {
                    if (result.failedSectionIds.isEmpty()) {
                        _taskState.value = TaskUiState.Success(
                            if (isFa) "${sections.size} بخش علمی برای PDF ساخته شد."
                            else "Generated ${sections.size} academic PDF sections."
                        )
                    } else {
                        val failedNames = result.failedSectionTitles.take(2).joinToString("، ")
                        _taskState.value = TaskUiState.Error(
                            if (isFa) "${sections.size} بخش ساخته شد؛ اما ${result.failedSectionIds.size} سرفصل ($failedNames) کامل نشد."
                            else "Generated ${sections.size} sections; ${result.failedSectionIds.size} failed ($failedNames)."
                        )
                    }
                    return@launch
                }

                val discipline = outline.detectedDiscipline.ifBlank { outline.mainSubject }
                visualBatchJob = viewModelScope.launch {
                    var webCount = 0
                    var aiVisualCount = 0
                    var schematicCount = 0
                    var lastVisualWarning: String? = null
                    try {
                        visualTargets.forEachIndexed { cIdx, targetSec ->
                            val stepFrac = 0.80f + 0.19f * ((cIdx + 1).toFloat() / visualTargets.size.toFloat())
                            _taskState.value = TaskUiState.Running(
                                if (isFa) "تامین تصویر علمی (وب / هوش مصنوعی) برای بخش ${targetSec.index + 1} (${cIdx + 1} از ${visualTargets.size})..."
                                else "Sourcing scientific visual (Web / AI) ${cIdx + 1}/${visualTargets.size}...",
                                stepFrac
                            )

                            val latestSec = _currentProject.value.sections.firstOrNull { it.id == targetSec.id } ?: targetSec
                            var attachedPath: String? = latestSec.imagePath
                            var markedAi = latestSec.isAiGeneratedImage
                            var srcType = latestSec.imageSourceType
                            var attribution = latestSec.imageAttribution
                            var secWarning: String? = null

                            val webQuery = latestSec.webImageQuery.ifBlank {
                                "${latestSec.title} $discipline".trim()
                            }

                            val preferEnhance = (strategy == ImageStrategy.IMPROVE_EXISTING ||
                                (strategy == ImageStrategy.WEB_AND_AI_HYBRID && latestSec.layoutType == PdfSectionLayout.DIAGRAM_FOCUS)) &&
                                !latestSec.originalImagePath.isNullOrBlank()

                            val preferWebFirst = strategy == ImageStrategy.WEB_IMAGES_ONLY ||
                                (strategy == ImageStrategy.WEB_AND_AI_HYBRID && !preferEnhance && (cIdx % 2 == 0 || latestSec.webImageQuery.isNotBlank()))

                            if (preferEnhance && !latestSec.originalImagePath.isNullOrBlank()) {
                                runCatching {
                                    aiEngine.enhanceOrRecreateDiagram(
                                        originalPath = latestSec.originalImagePath,
                                        slideTitle = latestSec.title,
                                        caption = latestSec.imageCaption.ifBlank { latestSec.title },
                                        deckLanguage = proj.settings.deckLanguage
                                    )
                                }.onSuccess { path ->
                                    attachedPath = path
                                    markedAi = true
                                    srcType = ImageSourceType.AI_GENERATED
                                    aiVisualCount++
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    lastVisualWarning = sanitizeSensitiveMessage(err.localizedMessage, 110)
                                    appendLiveLog("بهبود تصویر بخش ${latestSec.index + 1} ناموفق بود؛ بررسی جایگزین...")
                                }
                            } else if (preferWebFirst && webQuery.isNotBlank()) {
                                val webImg = runCatching {
                                    aiEngine.fetchBestWebImageForQuery(webQuery)
                                }.getOrNull()
                                if (webImg != null) {
                                    attachedPath = webImg.localPath
                                    markedAi = false
                                    srcType = ImageSourceType.WEB_FETCHED
                                    attribution = webImg.attribution
                                    webCount++
                                    appendLiveLog("تصویر علمی وب برای بخش ${latestSec.index + 1} دریافت شد (${webImg.attribution})")
                                }
                            }

                            // AI generation when strategy asks for AI or hybrid still lacks an image
                            val shouldTryAiGen = attachedPath.isNullOrBlank() &&
                                (strategy == ImageStrategy.AI_GENERATED_ONLY || strategy == ImageStrategy.WEB_AND_AI_HYBRID)
                            if (shouldTryAiGen) {
                                val effectivePrompt = latestSec.imagePrompt.ifBlank {
                                    "${latestSec.title}: ${latestSec.subtitle}. ${latestSec.bullets.take(3).joinToString("; ")}"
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
                                    srcType = ImageSourceType.AI_GENERATED
                                    aiVisualCount++
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    lastVisualWarning = sanitizeSensitiveMessage(err.localizedMessage, 110)
                                    appendLiveLog("تصویرسازی هوش مصنوعی بخش ${latestSec.index + 1} ناموفق بود ($lastVisualWarning)")
                                }
                            }

                            // If AI-only or Improve failed, try Web image before schematic if hybrid
                            if (attachedPath.isNullOrBlank() && strategy == ImageStrategy.WEB_AND_AI_HYBRID && webQuery.isNotBlank()) {
                                val webFallback = runCatching { aiEngine.fetchBestWebImageForQuery(webQuery) }.getOrNull()
                                if (webFallback != null) {
                                    attachedPath = webFallback.localPath
                                    markedAi = false
                                    srcType = ImageSourceType.WEB_FETCHED
                                    attribution = webFallback.attribution
                                    webCount++
                                }
                            }

                            // Deterministic high-resolution schematic fallback whenever no image was produced
                            if (attachedPath.isNullOrBlank()) {
                                val schematicPath = runCatching {
                                    diagramRenderer.renderSectionSchematic(
                                        section = latestSec,
                                        style = proj.settings.presentationStyle,
                                        language = proj.settings.deckLanguage
                                    )
                                }.getOrNull()
                                if (!schematicPath.isNullOrBlank()) {
                                    attachedPath = schematicPath
                                    markedAi = false
                                    srcType = ImageSourceType.SCIENTIFIC_SCHEMATIC
                                    schematicCount++
                                    if (lastVisualWarning != null) {
                                        secWarning = if (isFa) {
                                            "دیاگرام شماتیک برداری ساخته شد (تصویرسازی ابری در این کلید در دسترس نبود)."
                                        } else {
                                            "Structured scientific schematic rendered (cloud visual unavailable)."
                                        }
                                    }
                                }
                            }

                            if (!attachedPath.isNullOrBlank()) {
                                val current = _currentProject.value
                                if (current.id != proj.id) return@launch
                                val merged = current.sections.map { existing ->
                                    if (existing.id == targetSec.id) {
                                        existing.copy(
                                            imagePath = attachedPath,
                                            imageCaption = existing.imageCaption.ifBlank { existing.title },
                                            imageSourceType = srcType,
                                            imageAttribution = attribution,
                                            isAiGeneratedImage = markedAi,
                                            imageWarning = secWarning
                                        )
                                    } else existing
                                }
                                updateAndPersist(current.copy(sections = merged))
                            }
                        }

                        if (_currentProject.value.id != proj.id) return@launch
                        val totalCount = _currentProject.value.sections.size
                        if (result.failedSectionIds.isEmpty()) {
                            val partsFa = buildList {
                                if (webCount > 0) add("$webCount تصویر وب")
                                if (aiVisualCount > 0) add("$aiVisualCount تصویر AI")
                                if (schematicCount > 0) add("$schematicCount دیاگرام علمی")
                            }.joinToString(" + ")
                            val partsEn = buildList {
                                if (webCount > 0) add("$webCount web")
                                if (aiVisualCount > 0) add("$aiVisualCount AI")
                                if (schematicCount > 0) add("$schematicCount schematic")
                            }.joinToString(" + ")
                            _taskState.value = TaskUiState.Success(
                                if (isFa) {
                                    "$totalCount بخش PDF ساخته شد" + if (partsFa.isNotBlank()) " ($partsFa)." else "."
                                } else {
                                    "Built $totalCount PDF sections" + if (partsEn.isNotBlank()) " ($partsEn visuals)." else "."
                                }
                            )
                        } else {
                            val failedNames = result.failedSectionTitles.take(2).joinToString("، ")
                            _taskState.value = TaskUiState.Error(
                                if (isFa) "$totalCount بخش ساخته شد؛ اما ${result.failedSectionIds.size} سرفصل ($failedNames) کامل نشد."
                                else "Built $totalCount sections; ${result.failedSectionIds.size} failed ($failedNames)."
                            )
                        }
                    } catch (e: CancellationException) {
                        apiKeyPool.releaseAllInFlight()
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Background PDF visual synthesis failed", e)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "PDF generation timed out", e)
                _taskState.value = TaskUiState.Error(
                    if (isFa) "مهلت پاسخگویی ساخت بخش‌های PDF به پایان رسید. دوباره تلاش کنید."
                    else "PDF section generation timed out. Please try again."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "PDF section generation failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "خطا در بازنویسی و ساخت بخش‌های PDF." else "PDF generation failed."
                    }
                )
            }
        }
    }

    fun retryFailedPdfSections(onComplete: () -> Unit = {}) {
        val failedIds = _failedPdfSectionIds.value.toSet()
        if (failedIds.isEmpty()) {
            generatePdfSectionsAndVisuals(forceRefresh = true, onComplete = onComplete)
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
                val retryRes = aiEngine.generatePdfSectionsFromOutline(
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
                if (retryRes.sections.isNotEmpty()) {
                    val recoveredWithSchematics = if (proj.settings.imageStrategy != ImageStrategy.PRESERVE_ORIGINAL) {
                        retryRes.sections.map { s ->
                            if (s.imagePath.isNullOrBlank() &&
                                s.layoutType != PdfSectionLayout.TITLE_COVER &&
                                s.layoutType != PdfSectionLayout.SUMMARY_TAKEAWAYS &&
                                s.layoutType != PdfSectionLayout.GLOSSARY_REFERENCES
                            ) {
                                val sch = runCatching {
                                    diagramRenderer.renderSectionSchematic(s, proj.settings.presentationStyle, proj.settings.deckLanguage)
                                }.getOrNull()
                                if (!sch.isNullOrBlank()) {
                                    s.copy(
                                        imagePath = sch,
                                        imageCaption = s.imageCaption.ifBlank { s.title },
                                        imageSourceType = ImageSourceType.SCIENTIFIC_SCHEMATIC
                                    )
                                } else s
                            } else s
                        }
                    } else retryRes.sections

                    val latestProj = _currentProject.value
                    pushUndoSnapshot(latestProj.sections)
                    val combined = (latestProj.sections + recoveredWithSchematics)
                        .distinctBy { it.id }
                        .mapIndexed { i, s -> s.copy(index = i) }
                    updateAndPersist(latestProj.copy(sections = combined, qcReport = null))
                }
                _failedPdfSectionIds.value = retryRes.failedSectionIds
                if (retryRes.failedSectionIds.isEmpty()) {
                    _taskState.value = TaskUiState.Success(
                        if (isFa) "بخش‌های ناموفق با موفقیت بازسازی و به کارگاه PDF اضافه شدند."
                        else "Failed sections recovered and added to PDF Studio."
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

    fun selectSection(index: Int) {
        val count = _currentProject.value.sections.size
        if (count > 0) {
            _selectedSectionIndex.value = index.coerceIn(0, count - 1)
        }
    }

    fun updateSection(updated: PdfSectionItem, recordUndo: Boolean = true) {
        val proj = _currentProject.value
        if (recordUndo) pushUndoSnapshot(proj.sections, coalesceSectionId = updated.id)
        val nextSections = proj.sections.map { if (it.id == updated.id) updated else it }
        updateAndPersist(proj.copy(sections = nextSections))
    }

    fun addBlankSection() {
        val proj = _currentProject.value
        pushUndoSnapshot(proj.sections)
        val newIdx = proj.sections.size
        val blank = PdfSectionItem(
            index = newIdx,
            layoutType = PdfSectionLayout.CONCEPT_EXPLANATION,
            title = if (uiLanguage.value == UiLanguage.FA) "بخش علمی جدید" else "New Scientific Section",
            bullets = listOf(if (uiLanguage.value == UiLanguage.FA) "نکته علمی کلیدی اول" else "First key scientific point")
        )
        updateAndPersist(proj.copy(sections = proj.sections + blank))
        _selectedSectionIndex.value = newIdx
    }

    fun deleteSection(index: Int) {
        val proj = _currentProject.value
        if (index !in proj.sections.indices) return
        pushUndoSnapshot(proj.sections)
        val next = proj.sections.filterIndexed { i, _ -> i != index }
            .mapIndexed { i, s -> s.copy(index = i) }
        updateAndPersist(proj.copy(sections = next))
        _selectedSectionIndex.value = (_selectedSectionIndex.value).coerceAtMost((next.size - 1).coerceAtLeast(0))
    }

    fun moveSection(index: Int, delta: Int) {
        val proj = _currentProject.value
        val target = index + delta
        if (index !in proj.sections.indices || target !in proj.sections.indices) return
        pushUndoSnapshot(proj.sections)
        val list = proj.sections.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        val reindexed = list.mapIndexed { i, s -> s.copy(index = i) }
        updateAndPersist(proj.copy(sections = reindexed))
        _selectedSectionIndex.value = target
    }

    fun undoSections() {
        if (undoStack.isEmpty()) return
        val proj = _currentProject.value
        redoStack.addLast(proj.sections)
        val prev = undoStack.removeLast()
        lastUndoSectionId = null
        refreshUndoFlags()
        updateAndPersist(proj.copy(sections = prev))
        _selectedSectionIndex.value = _selectedSectionIndex.value.coerceIn(0, (prev.size - 1).coerceAtLeast(0))
    }

    fun redoSections() {
        if (redoStack.isEmpty()) return
        val proj = _currentProject.value
        undoStack.addLast(proj.sections)
        val next = redoStack.removeLast()
        lastUndoSectionId = null
        refreshUndoFlags()
        updateAndPersist(proj.copy(sections = next))
        _selectedSectionIndex.value = _selectedSectionIndex.value.coerceIn(0, (next.size - 1).coerceAtLeast(0))
    }

    fun regenerateSection(index: Int, instruction: String) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val target = proj.sections.getOrNull(index) ?: return
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال بازتولید بخش ${index + 1}..." else "Regenerating section ${index + 1}...",
                0.5f
            )
            try {
                val regenerated = aiEngine.regenerateSinglePdfSection(target, proj.outline, proj.settings, instruction)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.sections)
                val targetPos = latestProj.sections.indexOfFirst { it.id == target.id }
                    .takeIf { it >= 0 } ?: index.coerceIn(0, latestProj.sections.lastIndex)
                val next = latestProj.sections.toMutableList().apply {
                    if (targetPos in indices) {
                        val currentSec = this[targetPos]
                        set(
                            targetPos,
                            regenerated.copy(
                                imagePath = currentSec.imagePath ?: regenerated.imagePath,
                                originalImagePath = currentSec.originalImagePath ?: regenerated.originalImagePath,
                                imageSourceType = currentSec.imageSourceType,
                                imageAttribution = currentSec.imageAttribution,
                                isAiGeneratedImage = currentSec.isAiGeneratedImage
                            )
                        )
                    }
                }
                updateAndPersist(latestProj.copy(sections = next))
                _taskState.value = TaskUiState.Success(
                    if (isFa) "بخش ${index + 1} با موفقیت بازنویسی و به‌روزرسانی شد." else "Section ${index + 1} updated."
                )
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error(
                    if (isFa) "مهلت پاسخگویی بازتولید بخش به پایان رسید." else "Section regeneration timed out."
                )
            } catch (e: CancellationException) {
                apiKeyPool.releaseAllInFlight()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Single section regeneration failed", e)
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank {
                        if (isFa) "بازتولید بخش ناموفق بود." else "Failed to regenerate section."
                    }
                )
            }
        }
    }

    fun searchWebImagesForSection(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        webSearchJob?.cancel()
        webSearchJob = viewModelScope.launch {
            _isSearchingWebImages.value = true
            try {
                _webImageResults.value = aiEngine.searchWebImagesForSection(clean, limit = 8)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Web image search error", e)
                _webImageResults.value = emptyList()
            } finally {
                _isSearchingWebImages.value = false
            }
        }
    }

    fun applyWebImageCandidateToSection(index: Int, candidate: WebImageCandidate) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val sec = proj.sections.getOrNull(index) ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال دریافت تصویر علمی از وب..." else "Downloading scientific web photo...",
                0.45f
            )
            try {
                val downloaded = aiEngine.downloadWebImageCandidate(candidate)
                    ?: error(if (isFa) "دانلود تصویر از وب ناموفق بود." else "Failed to download web image.")
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.sections)
                val next = latestProj.sections.mapIndexed { idxPos, existing ->
                    if (existing.id == sec.id || (latestProj.sections.none { it.id == sec.id } && idxPos == index)) {
                        existing.copy(
                            imagePath = downloaded.localPath,
                            imageCaption = existing.imageCaption.ifBlank { downloaded.title },
                            imageSourceType = ImageSourceType.WEB_FETCHED,
                            imageAttribution = downloaded.attribution,
                            isAiGeneratedImage = false,
                            imageWarning = null
                        )
                    } else existing
                }
                updateAndPersist(latestProj.copy(sections = next))
                appendLiveLog("تصویر علمی وب برای بخش ${index + 1} ثبت شد (${downloaded.attribution})")
                _taskState.value = TaskUiState.Success(
                    if (isFa) "تصویر علمی وب روی بخش ${index + 1} قرار گرفت." else "Web image attached to section ${index + 1}."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _taskState.value = TaskUiState.Error(
                    sanitizeSensitiveMessage(e.localizedMessage, 160).ifBlank {
                        if (isFa) "دریافت تصویر وب ناموفق بود." else "Web image download failed."
                    }
                )
            }
        }
    }

    fun generateIllustrationForSection(index: Int, customPrompt: String) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val sec = proj.sections.getOrNull(index) ?: return
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال تولید تصویرسازی علمی با AI (۳۰ تا ۶۰ ثانیه)..." else "Synthesizing AI scientific illustration (30-60s)...",
                0.5f
            )
            try {
                val promptToUse = customPrompt.ifBlank { sec.imagePrompt.ifBlank { "${sec.title}: ${sec.bodyParagraph.take(180)}" } }
                val discipline = proj.outline?.detectedDiscipline.orEmpty().ifBlank { "Biological & Academic Sciences" }
                val path = aiEngine.generateScientificIllustration(promptToUse, discipline, proj.settings.deckLanguage)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.sections)
                val next = latestProj.sections.mapIndexed { idxPos, existing ->
                    if (existing.id == sec.id || (latestProj.sections.none { it.id == sec.id } && idxPos == index)) {
                        existing.copy(
                            imagePath = path,
                            imagePrompt = promptToUse,
                            imageCaption = existing.imageCaption.ifBlank { existing.title },
                            imageSourceType = ImageSourceType.AI_GENERATED,
                            imageAttribution = "",
                            isAiGeneratedImage = true,
                            imageWarning = null
                        )
                    } else existing
                }
                updateAndPersist(latestProj.copy(sections = next))
                appendLiveLog("تصویر علمی هوش مصنوعی برای بخش ${index + 1} ساخته شد.")
                _taskState.value = TaskUiState.Success(
                    if (isFa) "تصویرسازی علمی AI با موفقیت ساخته شد." else "AI scientific illustration generated."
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
                appendLiveLog("خطای تولید تصویر بخش ${index + 1}: $errMsg")
                _taskState.value = TaskUiState.Error(errMsg)
            }
        }
    }

    fun enhanceOriginalDiagram(index: Int) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        val sec = proj.sections.getOrNull(index) ?: return
        val orig = sec.originalImagePath ?: sec.imagePath
        if (orig.isNullOrBlank()) {
            _taskState.value = TaskUiState.Error(
                if (isFa) "تصویر اصلی به این بخش متصل نیست." else "No original diagram attached to this section."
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
                val path = aiEngine.enhanceOrRecreateDiagram(orig, sec.title, sec.imageCaption, proj.settings.deckLanguage)
                val latestProj = _currentProject.value
                if (latestProj.id != proj.id) return@launch
                pushUndoSnapshot(latestProj.sections)
                val next = latestProj.sections.mapIndexed { idxPos, existing ->
                    if (existing.id == sec.id || (latestProj.sections.none { it.id == sec.id } && idxPos == index)) {
                        existing.copy(
                            originalImagePath = orig,
                            imagePath = path,
                            imageSourceType = ImageSourceType.AI_GENERATED,
                            imageAttribution = "",
                            isAiGeneratedImage = true,
                            imageWarning = null
                        )
                    } else existing
                }
                updateAndPersist(latestProj.copy(sections = next))
                appendLiveLog("دیاگرام بخش ${index + 1} بازسازی شد.")
                _taskState.value = TaskUiState.Success(
                    if (isFa) "دیاگرام بازسازی شد؛ از مقایسه قبل و بعد برای بررسی استفاده کنید."
                    else "Diagram reconstructed. Use Compare to inspect Original vs Processed."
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

    fun useOriginalImageForSection(index: Int) {
        val proj = _currentProject.value
        val sec = proj.sections.getOrNull(index) ?: return
        val orig = sec.originalImagePath ?: return
        pushUndoSnapshot(proj.sections)
        val updated = sec.copy(
            imagePath = orig,
            imageSourceType = ImageSourceType.SOURCE_DOC,
            imageAttribution = "",
            isAiGeneratedImage = false
        )
        updateAndPersist(proj.copy(sections = proj.sections.toMutableList().apply { set(index, updated) }))
    }

    fun runQualityControl() {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        if (proj.sections.isEmpty()) {
            _taskState.value = TaskUiState.Error(
                if (isFa) "ابتدا بخش‌های PDF را بسازید." else "Generate PDF sections before running Quality Control."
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
                val report: QualityControlReport = aiEngine.runQualityControl(proj.sections, proj.outline, proj.documents)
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

    fun exportPdf(mode: PdfDocumentLayoutMode, onExported: (ExportRecord) -> Unit = {}) {
        val isFa = uiLanguage.value == UiLanguage.FA
        val proj = _currentProject.value
        if (proj.sections.isEmpty()) {
            _taskState.value = TaskUiState.Error(if (isFa) "بخشی برای خروجی PDF وجود ندارد." else "No PDF sections to export.")
            return
        }
        activeJob?.cancel()
        visualBatchJob?.cancel()
        visualBatchJob = null
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (isFa) "در حال رندر و فشرده‌سازی خودکار ${mode.titleFa}..." else "Rendering & auto-compressing ${mode.titleEn}...",
                0.65f
            )
            try {
                val res = pdfExporter.exportByLayoutMode(proj, mode)
                val shortBadge = when (mode) {
                    PdfDocumentLayoutMode.EDITORIAL_HANDBOOK -> if (isFa) "PDF • جزوه" else "PDF • Handbook"
                    PdfDocumentLayoutMode.COMPACT_EXAM_NOTES -> if (isFa) "PDF • خلاصه" else "PDF • Compact"
                    PdfDocumentLayoutMode.ILLUSTRATED_REPORT -> if (isFa) "PDF • مصور" else "PDF • Illustrated"
                }
                val record = ExportRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = proj.id,
                    projectTitle = proj.title,
                    formatLabel = shortBadge,
                    mimeType = "application/pdf",
                    filePath = res.file.absolutePath,
                    fileName = res.file.name,
                    fileSizeBytes = res.compressedSizeBytes,
                    originalSizeBytes = res.originalSizeBytes,
                    compressionSavedPercent = res.savedPercent
                )
                repository.saveExportRecord(record)
                val sizeStr = documentProcessor.formatSize(res.compressedSizeBytes)
                val savingsPart = if (res.savedPercent > 0) {
                    if (isFa) " • فشرده‌سازی خودکار: ${res.savedPercent}% کاهش حجم" else " • Auto-compressed -${res.savedPercent}%"
                } else {
                    if (isFa) " • بهینه‌شده ($sizeStr)" else " • Optimized ($sizeStr)"
                }
                _taskState.value = TaskUiState.Success(
                    if (isFa) "فایل ${res.file.name} ساخته شد$savingsPart" else "Exported ${res.file.name}$savingsPart"
                )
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

    private fun pushUndoSnapshot(snapshot: List<PdfSectionItem>, coalesceSectionId: String? = null) {
        val now = System.currentTimeMillis()
        if (coalesceSectionId != null &&
            coalesceSectionId == lastUndoSectionId &&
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
        lastUndoSectionId = coalesceSectionId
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
