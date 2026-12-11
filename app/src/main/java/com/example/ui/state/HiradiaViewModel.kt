package com.example.ui.state

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiRestClient
import com.example.ai.ScientificAiEngine
import com.example.data.HiradiaDatabase
import com.example.data.HiradiaRepository
import com.example.export.PdfExporter
import com.example.export.PptxExporter
import com.example.localization.UiLanguage
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.OutlineSection
import com.example.model.ProjectSettings
import com.example.model.QualityControlReport
import com.example.model.ScientificOutline
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.processing.DocumentProcessor
import com.example.security.ApiKeyEntry
import com.example.security.ApiKeyPoolManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "HiradiaViewModel"

sealed interface TaskUiState {
    data object Idle : TaskUiState
    data class Running(val message: String, val progress: Float? = null) : TaskUiState
    data class Success(val message: String) : TaskUiState
    data class Error(val message: String) : TaskUiState
}

data class AnalysisLiveStatus(
    val isRunning: Boolean = false,
    val stage: String = "",
    val completedUnits: Int = 0,
    val totalUnits: Int = 0,
    val activeKeysCount: Int = 0,
    val coolingKeysCount: Int = 0,
    val lastError: String? = null,
    val logs: List<String> = emptyList()
)

class HiradiaViewModel @JvmOverloads constructor(
    application: Application
) : AndroidViewModel(application) {

    private val db = HiradiaDatabase.getInstance(application)
    private val repository = HiradiaRepository(application, db.hiradiaDao())
    val documentProcessor = DocumentProcessor(application)
    val apiKeyPool = ApiKeyPoolManager(application)
    private val restClient = GeminiRestClient()
    private val aiEngine = ScientificAiEngine(application, documentProcessor, apiKeyPool, restClient)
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

    private val _currentProject = MutableStateFlow(HiradiaProject())
    val currentProject: StateFlow<HiradiaProject> = _currentProject.asStateFlow()

    private val _selectedSlideIndex = MutableStateFlow(0)
    val selectedSlideIndex: StateFlow<Int> = _selectedSlideIndex.asStateFlow()

    private val _taskState = MutableStateFlow<TaskUiState>(TaskUiState.Idle)
    val taskState: StateFlow<TaskUiState> = _taskState.asStateFlow()

    private val _analysisStatus = MutableStateFlow(AnalysisLiveStatus())
    val analysisStatus: StateFlow<AnalysisLiveStatus> = _analysisStatus.asStateFlow()

    private val undoStack = ArrayDeque<List<SlideItem>>()
    private val redoStack = ArrayDeque<List<SlideItem>>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private var activeJob: Job? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    init {
        refreshPoolCountsInStatus()
    }

    private fun refreshPoolCountsInStatus() {
        val summary = apiKeyPool.currentSummary()
        _analysisStatus.update {
            it.copy(
                activeKeysCount = summary.readyCount,
                coolingKeysCount = summary.cooldownCount
            )
        }
    }

    private fun appendLiveLog(message: String) {
        val stamp = timeFmt.format(Date())
        val line = "[$stamp] $message"
        val summary = apiKeyPool.currentSummary()
        _analysisStatus.update { cur ->
            cur.copy(
                activeKeysCount = summary.readyCount,
                coolingKeysCount = summary.cooldownCount,
                logs = (listOf(line) + cur.logs).take(14)
            )
        }
    }

    fun addApiKeys(rawInput: String, customLabel: String = "") {
        viewModelScope.launch {
            val count = apiKeyPool.addKeys(rawInput, customLabel)
            refreshPoolCountsInStatus()
            if (count > 0) {
                appendLiveLog("افزودن $count کلید API جدید به استخر")
                _taskState.value = TaskUiState.Success(
                    if (uiLanguage.value == UiLanguage.FA) "$count کلید API با امنیت ذخیره شد." else "Saved $count API key(s) securely."
                )
            } else {
                _taskState.value = TaskUiState.Error(
                    if (uiLanguage.value == UiLanguage.FA) "کلید معتبری یافت نشد (حداقل ۱۶ کاراکتر)." else "No valid new API key found (min 16 chars)."
                )
            }
        }
    }

    fun updateApiKey(id: String, newLabel: String, newKey: String) {
        viewModelScope.launch {
            if (apiKeyPool.updateKey(id, newLabel, newKey)) {
                refreshPoolCountsInStatus()
                appendLiveLog("به‌روزرسانی تنظیمات کلید API")
            }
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
        viewModelScope.launch {
            apiKeyPool.setKeyTesting(id)
            val result = restClient.validateApiKey(target.apiKey)
            result.onSuccess { msg ->
                apiKeyPool.recordTestResult(id, true, msg)
                refreshPoolCountsInStatus()
                appendLiveLog("تست ${target.label} (${target.maskedKey()}) موفق بود: $msg")
                _taskState.value = TaskUiState.Success("${target.label}: $msg")
            }.onFailure { err ->
                val reason = err.localizedMessage ?: "Test failed"
                apiKeyPool.recordTestResult(id, false, reason)
                refreshPoolCountsInStatus()
                appendLiveLog("تست ${target.label} (${target.maskedKey()}) ناموفق: $reason")
                _taskState.value = TaskUiState.Error("${target.label}: $reason")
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

    fun cancelActiveTask() {
        activeJob?.cancel()
        activeJob = null
        _analysisStatus.update {
            it.copy(
                isRunning = false,
                stage = if (uiLanguage.value == UiLanguage.FA) "لغو شد (آماده تحلیل مجدد)" else "Cancelled (ready to retry)",
                lastError = null
            )
        }
        appendLiveLog("عملیات توسط کاربر لغو شد — دکمه تحلیل آماده استفاده است.")
        _taskState.value = TaskUiState.Idle
    }

    fun startNewProject() {
        undoStack.clear()
        redoStack.clear()
        refreshUndoFlags()
        _selectedSlideIndex.value = 0
        val defaultTitle = if (uiLanguage.value == UiLanguage.FA) "پروژه علمی جدید" else "New Academic Project"
        _currentProject.value = HiradiaProject(title = defaultTitle)
        _taskState.value = TaskUiState.Idle
    }

    fun openProject(project: HiradiaProject) {
        undoStack.clear()
        redoStack.clear()
        refreshUndoFlags()
        _selectedSlideIndex.value = 0
        _currentProject.value = project
        _taskState.value = TaskUiState.Idle
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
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

                if (added.isNotEmpty()) {
                    val proj = _currentProject.value
                    val firstTitle = added.first().name.substringBeforeLast('.')
                    val nextTitle = if (proj.documents.isEmpty() && firstTitle.isNotBlank()) firstTitle else proj.title
                    updateAndPersist(proj.copy(title = nextTitle, documents = proj.documents + added))
                    appendLiveLog("بارگذاری ${added.size} فایل (${added.sumOf { it.pageCount }} صفحه)")
                }

                if (errors.isNotEmpty()) {
                    _taskState.value = TaskUiState.Error(errors.joinToString("\n"))
                } else {
                    _taskState.value = TaskUiState.Success("Imported ${added.size} file(s).")
                    onDone()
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
            _analysisStatus.update { it.copy(isRunning = false, lastError = msg) }
            _taskState.value = TaskUiState.Error(msg)
            return
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val summary = apiKeyPool.currentSummary()
            _analysisStatus.value = AnalysisLiveStatus(
                isRunning = true,
                stage = if (uiLanguage.value == UiLanguage.FA) "شروع تحلیل ساختار علمی..." else "Starting scientific analysis...",
                completedUnits = 0,
                totalUnits = proj.documents.sumOf { it.pageImagePaths.size.coerceAtLeast(1) },
                activeKeysCount = summary.readyCount,
                coolingKeysCount = summary.cooldownCount,
                lastError = null,
                logs = _analysisStatus.value.logs
            )
            _taskState.value = TaskUiState.Running(
                if (uiLanguage.value == UiLanguage.FA) "در حال تحلیل علمی با استخر کلیدها..." else "Analyzing documents...",
                0.08f
            )

            try {
                val outline = aiEngine.analyzeDocuments(proj.documents, proj.settings.deckLanguage) { update ->
                    val poolNow = apiKeyPool.currentSummary()
                    val progressFrac = if (update.totalUnits > 0) {
                        (update.completedUnits.toFloat() / update.totalUnits.toFloat()).coerceIn(0.05f, 0.98f)
                    } else 0.35f
                    _taskState.value = TaskUiState.Running(
                        "${update.stage} (${update.completedUnits}/${update.totalUnits})",
                        progressFrac
                    )
                    _analysisStatus.update { cur ->
                        val nextLogs = if (!update.logMessage.isNullOrBlank()) {
                            val stamp = timeFmt.format(Date())
                            (listOf("[$stamp] ${update.logMessage}") + cur.logs).take(14)
                        } else cur.logs
                        cur.copy(
                            isRunning = true,
                            stage = update.stage,
                            completedUnits = update.completedUnits,
                            totalUnits = update.totalUnits,
                            activeKeysCount = poolNow.readyCount,
                            coolingKeysCount = poolNow.cooldownCount,
                            logs = nextLogs
                        )
                    }
                }
                val updatedTitle = outline.mainSubject.takeIf { it.isNotBlank() } ?: proj.title
                updateAndPersist(proj.copy(title = updatedTitle, outline = outline))
                _taskState.value = TaskUiState.Success(
                    if (uiLanguage.value == UiLanguage.FA) {
                        "رئوس علمی استخراج شد (${outline.sections.size} بخش)."
                    } else "Scientific outline extracted (${outline.sections.size} sections)."
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Analysis timed out", e)
                val msg = "زمان تحلیل به پایان رسید. لطفاً دوباره امتحان کنید یا کلیدهای بیشتری فعال کنید."
                appendLiveLog("خطای وقفه (Timeout): $msg")
                _analysisStatus.update { it.copy(lastError = msg) }
                _taskState.value = TaskUiState.Error(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scientific analysis failed", e)
                val msg = e.localizedMessage ?: "Scientific analysis failed."
                appendLiveLog("خطا در تحلیل: $msg")
                _analysisStatus.update { it.copy(lastError = msg) }
                _taskState.value = TaskUiState.Error(msg)
            } finally {
                // Guarantee button & UI never remain locked under any failure or cancellation
                val poolEnd = apiKeyPool.currentSummary()
                _analysisStatus.update {
                    it.copy(
                        isRunning = false,
                        activeKeysCount = poolEnd.readyCount,
                        coolingKeysCount = poolEnd.cooldownCount
                    )
                }
            }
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

    fun generateSlidesAndIllustrations(onComplete: () -> Unit = {}) {
        val proj = _currentProject.value
        val outline = proj.outline
        if (outline == null || outline.sections.none { it.included }) {
            _taskState.value = TaskUiState.Error("Analyze a document and keep at least one outline section.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Rewriting scientific content & assembling slides...", 0.35f)
            try {
                var slides = aiEngine.generateSlidesFromOutline(outline, proj.settings, proj.documents)

                val strategyName = proj.settings.imageStrategy.name
                if (strategyName == "GENERATE_NEW" || strategyName == "COMBINATION") {
                    val candidates = slides.withIndex()
                        .filter { it.value.imagePrompt.isNotBlank() && it.value.imagePath == null }
                        .take(2)
                    if (candidates.isNotEmpty()) {
                        val mutable = slides.toMutableList()
                        candidates.forEachIndexed { cIdx, indexedSlide ->
                            _taskState.value = TaskUiState.Running(
                                "Generating scientific illustration ${cIdx + 1}/${candidates.size}...",
                                0.65f + cIdx * 0.15f
                            )
                            runCatching {
                                aiEngine.generateScientificIllustration(
                                    subjectPrompt = indexedSlide.value.imagePrompt,
                                    discipline = outline.detectedDiscipline.ifBlank { outline.mainSubject },
                                    deckLanguage = proj.settings.deckLanguage
                                )
                            }.onSuccess { imgPath ->
                                mutable[indexedSlide.index] = indexedSlide.value.copy(
                                    imagePath = imgPath,
                                    isAiGeneratedImage = true
                                )
                            }.onFailure { err ->
                                Log.w(TAG, "Optional auto-illustration failed: ${err.message}")
                            }
                        }
                        slides = mutable
                    }
                }

                pushUndoSnapshot(proj.slides)
                _selectedSlideIndex.value = 0
                updateAndPersist(proj.copy(slides = slides, qcReport = null))
                _taskState.value = TaskUiState.Success("Generated ${slides.size} academic slides.")
                onComplete()
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Deck generation timed out", e)
                _taskState.value = TaskUiState.Error("Slide generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Slide generation failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Slide generation failed.")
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
        if (recordUndo) pushUndoSnapshot(proj.slides)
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
        refreshUndoFlags()
        updateAndPersist(proj.copy(slides = prev))
        _selectedSlideIndex.value = _selectedSlideIndex.value.coerceIn(0, (prev.size - 1).coerceAtLeast(0))
    }

    fun redoSlides() {
        if (redoStack.isEmpty()) return
        val proj = _currentProject.value
        undoStack.addLast(proj.slides)
        val next = redoStack.removeLast()
        refreshUndoFlags()
        updateAndPersist(proj.copy(slides = next))
        _selectedSlideIndex.value = _selectedSlideIndex.value.coerceIn(0, (next.size - 1).coerceAtLeast(0))
    }

    fun regenerateSlide(index: Int, instruction: String) {
        val proj = _currentProject.value
        val target = proj.slides.getOrNull(index) ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Regenerating slide ${index + 1}...", 0.5f)
            try {
                val regenerated = aiEngine.regenerateSingleSlide(target, proj.outline, proj.settings, instruction)
                pushUndoSnapshot(proj.slides)
                val next = proj.slides.toMutableList().apply { set(index, regenerated) }
                updateAndPersist(proj.copy(slides = next))
                _taskState.value = TaskUiState.Success("Slide ${index + 1} updated.")
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error("Slide regeneration timed out.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Single slide regeneration failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Failed to regenerate slide.")
            }
        }
    }

    fun generateIllustrationForSlide(index: Int, customPrompt: String) {
        val proj = _currentProject.value
        val slide = proj.slides.getOrNull(index) ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Synthesizing scientific illustration (30-60s)...", 0.5f)
            try {
                val promptToUse = customPrompt.ifBlank { slide.imagePrompt.ifBlank { "${slide.title}: ${slide.bodyParagraph.take(180)}" } }
                val discipline = proj.outline?.detectedDiscipline.orEmpty().ifBlank { "Biological & Academic Sciences" }
                val path = aiEngine.generateScientificIllustration(promptToUse, discipline, proj.settings.deckLanguage)
                pushUndoSnapshot(proj.slides)
                val updated = slide.copy(
                    imagePath = path,
                    imagePrompt = promptToUse,
                    imageCaption = slide.imageCaption.ifBlank { slide.title },
                    isAiGeneratedImage = true
                )
                val next = proj.slides.toMutableList().apply { set(index, updated) }
                updateAndPersist(proj.copy(slides = next))
                _taskState.value = TaskUiState.Success("Scientific illustration generated.")
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error("Image generation timed out after 60s.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Image generation failed.")
            }
        }
    }

    fun enhanceOriginalDiagram(index: Int) {
        val proj = _currentProject.value
        val slide = proj.slides.getOrNull(index) ?: return
        val orig = slide.originalImagePath ?: slide.imagePath
        if (orig.isNullOrBlank()) {
            _taskState.value = TaskUiState.Error("No original diagram attached to this slide.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Reconstructing scientific diagram with accuracy preservation...", 0.5f)
            try {
                val path = aiEngine.enhanceOrRecreateDiagram(orig, slide.title, slide.imageCaption, proj.settings.deckLanguage)
                pushUndoSnapshot(proj.slides)
                val updated = slide.copy(
                    originalImagePath = orig,
                    imagePath = path,
                    isAiGeneratedImage = true
                )
                val next = proj.slides.toMutableList().apply { set(index, updated) }
                updateAndPersist(proj.copy(slides = next))
                _taskState.value = TaskUiState.Success("Diagram reconstructed. Use Compare to inspect Original vs Improved.")
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error("Diagram enhancement timed out.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Diagram enhancement failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Diagram enhancement failed.")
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
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error("Generate slides before running Quality Control.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Auditing scientific consistency & source fidelity...", 0.5f)
            try {
                val report: QualityControlReport = aiEngine.runQualityControl(proj.slides, proj.outline, proj.documents)
                updateAndPersist(proj.copy(qcReport = report))
                _taskState.value = TaskUiState.Success("Quality Control complete (${report.issues.size} finding(s)).")
            } catch (e: TimeoutCancellationException) {
                _taskState.value = TaskUiState.Error("Quality Control timed out.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "QC audit failed", e)
                _taskState.value = TaskUiState.Error(e.localizedMessage ?: "Quality Control failed.")
            }
        }
    }

    fun exportPptx(onExported: (ExportRecord) -> Unit = {}) {
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error("No slides to export.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running("Building editable 16:9 PPTX presentation...", 0.6f)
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
                _taskState.value = TaskUiState.Success("Exported ${file.name}")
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
        val proj = _currentProject.value
        if (proj.slides.isEmpty()) {
            _taskState.value = TaskUiState.Error("No slides to export.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _taskState.value = TaskUiState.Running(
                if (studyNotesMode) "Rendering Study Notes PDF..." else "Rendering Presentation PDF...",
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
                _taskState.value = TaskUiState.Success("Exported ${file.name}")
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

    private fun pushUndoSnapshot(snapshot: List<SlideItem>) {
        if (undoStack.size >= 20) undoStack.removeFirst()
        undoStack.addLast(snapshot)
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
