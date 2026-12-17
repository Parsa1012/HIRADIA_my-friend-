package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.HiradiaApplication
import com.example.MainActivity
import com.example.R
import com.example.ai.CircuitState
import com.example.ai.ExponentialBackoffPolicy
import com.example.ai.HiradiaAiException
import com.example.ai.RecoverableAnalysisException
import com.example.ai.sanitizeSensitiveMessage
import com.example.model.ScientificOutline
import com.example.security.GeminiModelCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "AnalysisFgService"
private const val CHANNEL_ID = "hiradia_analysis_progress"
private const val NOTIFICATION_ID = 1042
private const val MAX_AUTO_RESUME_ATTEMPTS = 24

data class AnalysisLiveStatus(
    val projectId: String = "",
    val projectTitle: String = "",
    val isRunning: Boolean = false,
    val isPausedRetrying: Boolean = false,
    val isPausedByUser: Boolean = false,
    val stage: String = "",
    val currentPageLabel: String = "",
    val currentKeyLabel: String = "",
    val currentModel: String = GeminiModelCatalog.DEFAULT_TEXT_MODEL,
    val activeWorkersCount: Int = 0,
    val completedUnits: Int = 0,
    val totalUnits: Int = 0,
    val activeKeysCount: Int = 0,
    val coolingKeysCount: Int = 0,
    val exhaustedKeysCount: Int = 0,
    val circuitState: CircuitState = CircuitState.CLOSED,
    val circuitFailures: Int = 0,
    val retryCount: Int = 0,
    val estimatedRemainingSec: Int? = null,
    val lastError: String? = null,
    val lastExceptionType: String? = null,
    val completedOutline: ScientificOutline? = null,
    val logs: List<String> = emptyList()
) {
    val progressPercent: Int
        get() = if (totalUnits > 0) ((completedUnits * 100) / totalUnits).coerceIn(0, 100) else 0
}

enum class AnalysisControlSignal {
    NONE,
    PAUSED,
    CANCELLED
}

class AnalysisCoordinator {
    private val _status = MutableStateFlow(AnalysisLiveStatus())
    val status: StateFlow<AnalysisLiveStatus> = _status.asStateFlow()

    private val _controlSignal = MutableStateFlow(AnalysisControlSignal.NONE)
    val controlSignal: StateFlow<AnalysisControlSignal> = _controlSignal.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun currentSignal(): AnalysisControlSignal = _controlSignal.value

    fun clearSignal() {
        _controlSignal.value = AnalysisControlSignal.NONE
    }

    fun requestPauseSignal() {
        _controlSignal.value = AnalysisControlSignal.PAUSED
        _status.update { cur ->
            if (!cur.isRunning && !cur.isPausedRetrying) {
                cur.copy(isPausedByUser = cur.isPausedByUser)
            } else {
                cur.copy(
                    isRunning = false,
                    isPausedRetrying = false,
                    isPausedByUser = true,
                    activeWorkersCount = 0,
                    estimatedRemainingSec = null,
                    stage = "مکث موقت (${cur.completedUnits}/${cur.totalUnits.coerceAtLeast(1)})",
                    lastError = null
                )
            }
        }
    }

    fun requestCancelSignal() {
        _controlSignal.value = AnalysisControlSignal.CANCELLED
        _status.update { cur ->
            cur.copy(
                isRunning = false,
                isPausedRetrying = false,
                isPausedByUser = false,
                activeWorkersCount = 0,
                estimatedRemainingSec = null,
                completedOutline = null,
                stage = "لغو شد",
                lastError = null
            )
        }
    }

    fun update(transform: (AnalysisLiveStatus) -> AnalysisLiveStatus) {
        _status.update(transform)
    }

    fun updateIfNotSignalled(transform: (AnalysisLiveStatus) -> AnalysisLiveStatus) {
        if (_controlSignal.value != AnalysisControlSignal.NONE) return
        _status.update { cur ->
            if (_controlSignal.value != AnalysisControlSignal.NONE) cur else transform(cur)
        }
    }

    fun appendLog(
        message: String,
        activeKeys: Int? = null,
        coolingKeys: Int? = null,
        exhaustedKeys: Int? = null
    ) {
        val clean = sanitizeSensitiveMessage(message, 220)
        if (clean.isBlank()) return
        val stamp = timeFmt.format(Date())
        val line = if (clean.startsWith("[")) clean else "[$stamp] $clean"
        _status.update { cur ->
            cur.copy(
                activeKeysCount = activeKeys ?: cur.activeKeysCount,
                coolingKeysCount = coolingKeys ?: cur.coolingKeysCount,
                exhaustedKeysCount = exhaustedKeys ?: cur.exhaustedKeysCount,
                logs = (listOf(line) + cur.logs).take(24)
            )
        }
    }
}

class AnalysisForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_ANALYSIS"
        const val ACTION_PAUSE = "com.example.action.PAUSE_ANALYSIS"
        const val ACTION_RESUME = "com.example.action.RESUME_ANALYSIS"
        const val ACTION_CANCEL = "com.example.action.CANCEL_ANALYSIS"
        const val EXTRA_PROJECT_ID = "extra_project_id"

        fun startForProject(context: Context, projectId: String) {
            val intent = Intent(context, AnalysisForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECT_ID, projectId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun resumeProject(context: Context, projectId: String) {
            val intent = Intent(context, AnalysisForegroundService::class.java).apply {
                action = ACTION_RESUME
                putExtra(EXTRA_PROJECT_ID, projectId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestPause(context: Context) {
            val intent = Intent(context, AnalysisForegroundService::class.java).apply {
                action = ACTION_PAUSE
            }
            runCatching { context.startService(intent) }
        }

        fun requestCancel(context: Context) {
            val intent = Intent(context, AnalysisForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runningJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val app = application as HiradiaApplication
        serviceScope.launch {
            app.analysisCoordinator.controlSignal.collect { signal ->
                if (signal == AnalysisControlSignal.PAUSED || signal == AnalysisControlSignal.CANCELLED) {
                    runningJob?.cancel()
                    runningJob = null
                    app.apiKeyPool.releaseAllInFlight()
                    if (signal == AnalysisControlSignal.CANCELLED) {
                        val curProjId = app.analysisCoordinator.status.value.projectId
                        if (curProjId.isNotBlank()) app.checkpointStore.clear(curProjId)
                    }
                    ServiceCompat.stopForeground(this@AnalysisForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                runningJob?.cancel()
                runningJob = null
                val app = application as HiradiaApplication
                app.analysisCoordinator.requestPauseSignal()
                serviceScope.launch { app.apiKeyPool.releaseAllInFlight() }
                val summary = app.apiKeyPool.currentSummary()
                app.analysisCoordinator.update { cur ->
                    cur.copy(
                        isRunning = false,
                        isPausedRetrying = false,
                        isPausedByUser = true,
                        activeWorkersCount = 0,
                        estimatedRemainingSec = null,
                        stage = "مکث موقت توسط کاربر (${cur.completedUnits}/${cur.totalUnits.coerceAtLeast(1)} بخش ذخیره شد)",
                        activeKeysCount = summary.readyCount,
                        coolingKeysCount = summary.cooldownCount,
                        exhaustedKeysCount = summary.quotaExhaustedCount,
                        lastError = null
                    )
                }
                app.analysisCoordinator.appendLog("توقف موقت پردازش — با زدن «ادامه» دقیقاً از بخش بعدی ادامه می‌یابد.")
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                runningJob?.cancel()
                runningJob = null
                val app = application as HiradiaApplication
                val curProjId = app.analysisCoordinator.status.value.projectId
                app.analysisCoordinator.requestCancelSignal()
                serviceScope.launch {
                    app.apiKeyPool.releaseAllInFlight()
                    if (curProjId.isNotBlank()) app.checkpointStore.clear(curProjId)
                }
                val summary = app.apiKeyPool.currentSummary()
                app.analysisCoordinator.update {
                    it.copy(
                        isRunning = false,
                        isPausedRetrying = false,
                        isPausedByUser = false,
                        activeWorkersCount = 0,
                        estimatedRemainingSec = null,
                        completedOutline = null,
                        stage = "عملیات توسط کاربر لغو شد",
                        activeKeysCount = summary.readyCount,
                        coolingKeysCount = summary.cooldownCount,
                        exhaustedKeysCount = summary.quotaExhaustedCount,
                        lastError = null
                    )
                }
                app.analysisCoordinator.appendLog("لغو عملیات توسط کاربر — صف پردازش متوقف شد.")
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_RESUME -> {
                val app = application as HiradiaApplication
                app.analysisCoordinator.clearSignal()
                val projectId = intent.getStringExtra(EXTRA_PROJECT_ID).orEmpty()
                    .ifBlank { app.analysisCoordinator.status.value.projectId }
                if (projectId.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification(
                    title = "تحلیل علمی و ساخت PDF هیرادیا",
                    content = if (intent.action == ACTION_RESUME) "در حال ازسرگیری پردازش..." else "در حال آماده‌سازی پردازش پس‌زمینه...",
                    percent = app.analysisCoordinator.status.value.progressPercent,
                    indeterminate = true,
                    ongoing = true
                )
                launchCheckpointedAnalysis(projectId)
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun launchCheckpointedAnalysis(projectId: String) {
        val app = application as HiradiaApplication
        val coordinator = app.analysisCoordinator
        val repository = app.repository
        val keyPool = app.apiKeyPool

        runningJob?.cancel()
        runningJob = serviceScope.launch {
            val initialProject = repository.loadProject(projectId)
            if (initialProject == null) {
                coordinator.update {
                    it.copy(
                        isRunning = false,
                        isPausedRetrying = false,
                        isPausedByUser = false,
                        lastError = "پروژه برای پردازش پس‌زمینه یافت نشد."
                    )
                }
                stopSelfCleanly()
                return@launch
            }

            val totalDocsPages = initialProject.documents.sumOf {
                if (it.pageImagePaths.isNotEmpty()) it.pageImagePaths.size else 1
            }
            val initSummary = keyPool.currentSummary()
            coordinator.update { cur ->
                cur.copy(
                    projectId = initialProject.id,
                    projectTitle = initialProject.title,
                    isRunning = true,
                    isPausedRetrying = false,
                    isPausedByUser = false,
                    activeWorkersCount = 0,
                    stage = "آماده‌سازی پردازش تا $totalDocsPages صفحه...",
                    currentModel = keyPool.executionConfig.value.primaryModel,
                    currentKeyLabel = "",
                    completedUnits = 0,
                    totalUnits = totalDocsPages,
                    activeKeysCount = initSummary.readyCount,
                    coolingKeysCount = initSummary.cooldownCount,
                    exhaustedKeysCount = initSummary.quotaExhaustedCount,
                    circuitState = app.aiEngine.circuitBreaker.snapshot.value.state,
                    circuitFailures = app.aiEngine.circuitBreaker.snapshot.value.consecutiveFailures,
                    retryCount = 0,
                    estimatedRemainingSec = null,
                    lastError = null,
                    lastExceptionType = null,
                    completedOutline = initialProject.outline
                )
            }

            var retryAttempt = 0
            var completedSuccessfully = false
            var accumulatedInnerRetries = 0
            var lastBatchInnerRetries = 0

            try {
                while (retryAttempt <= MAX_AUTO_RESUME_ATTEMPTS) {
                    val curProj = repository.loadProject(projectId) ?: initialProject
                    lastBatchInnerRetries = 0
                    try {
                        val finalOutline = app.aiEngine.analyzeDocumentsWithCheckpoints(
                            projectId = curProj.id,
                            docs = curProj.documents,
                            outputLanguage = curProj.settings.deckLanguage,
                            checkpointStore = app.checkpointStore,
                            settings = curProj.settings,
                            onProgress = { upd ->
                                if (coordinator.currentSignal() != AnalysisControlSignal.NONE) {
                                    return@analyzeDocumentsWithCheckpoints
                                }
                                lastBatchInnerRetries = upd.totalRetries
                                val sum = keyPool.currentSummary()
                                val cb = app.aiEngine.circuitBreaker.snapshot.value
                                val pct = if (upd.totalUnits > 0) ((upd.completedUnits * 100) / upd.totalUnits).coerceIn(0, 100) else 0
                                coordinator.updateIfNotSignalled { cur ->
                                    cur.copy(
                                        isRunning = true,
                                        isPausedRetrying = false,
                                        isPausedByUser = false,
                                        stage = upd.stage,
                                        currentPageLabel = upd.currentPageLabel.ifBlank { cur.currentPageLabel },
                                        currentKeyLabel = upd.currentKeyLabel.ifBlank { cur.currentKeyLabel },
                                        currentModel = upd.currentModel,
                                        activeWorkersCount = upd.activeWorkersCount,
                                        completedUnits = upd.completedUnits,
                                        totalUnits = upd.totalUnits,
                                        activeKeysCount = sum.readyCount,
                                        coolingKeysCount = sum.cooldownCount,
                                        exhaustedKeysCount = sum.quotaExhaustedCount,
                                        circuitState = cb.state,
                                        circuitFailures = cb.consecutiveFailures,
                                        retryCount = retryAttempt + accumulatedInnerRetries + upd.totalRetries,
                                        estimatedRemainingSec = upd.estimatedRemainingSec ?: cur.estimatedRemainingSec,
                                        lastExceptionType = upd.exceptionType ?: cur.lastExceptionType
                                    )
                                }
                                if (!upd.logMessage.isNullOrBlank()) {
                                    coordinator.appendLog(upd.logMessage, sum.readyCount, sum.cooldownCount, sum.quotaExhaustedCount)
                                }
                                updateNotification(
                                    title = "هیرادیا • تحلیل علمی ($pct٪)",
                                    content = "${upd.stage} (${upd.completedUnits}/${upd.totalUnits}) • کلید سالم: ${sum.readyCount}",
                                    percent = pct,
                                    indeterminate = upd.totalUnits <= 0,
                                    ongoing = true
                                )
                            },
                            onPartialOutline = { partial, _, _ ->
                                if (coordinator.currentSignal() != AnalysisControlSignal.NONE) {
                                    return@analyzeDocumentsWithCheckpoints
                                }
                                val latest = repository.loadProject(projectId) ?: curProj
                                val savedProj = latest.copy(outline = partial)
                                repository.saveProject(savedProj)
                                coordinator.updateIfNotSignalled { it.copy(completedOutline = partial) }
                            }
                        )

                        if (coordinator.currentSignal() != AnalysisControlSignal.NONE) {
                            break
                        }
                        val latest = repository.loadProject(projectId) ?: curProj
                        val nextTitle = finalOutline.mainSubject.takeIf { it.isNotBlank() } ?: latest.title
                        repository.saveProject(latest.copy(title = nextTitle, outline = finalOutline))
                        val endSum = keyPool.currentSummary()
                        val endCb = app.aiEngine.circuitBreaker.snapshot.value
                        coordinator.updateIfNotSignalled {
                            it.copy(
                                isRunning = false,
                                isPausedRetrying = false,
                                isPausedByUser = false,
                                activeWorkersCount = 0,
                                estimatedRemainingSec = 0,
                                stage = "تحلیل علمی کامل شد (${finalOutline.sections.size} سرفصل)",
                                completedUnits = it.totalUnits.coerceAtLeast(1),
                                totalUnits = it.totalUnits.coerceAtLeast(1),
                                activeKeysCount = endSum.readyCount,
                                coolingKeysCount = endSum.cooldownCount,
                                exhaustedKeysCount = endSum.quotaExhaustedCount,
                                circuitState = endCb.state,
                                circuitFailures = endCb.consecutiveFailures,
                                lastError = null,
                                lastExceptionType = null,
                                completedOutline = finalOutline
                            )
                        }
                        coordinator.appendLog("تحلیل کل فایل با موفقیت کامل و ذخیره شد.", endSum.readyCount, endSum.cooldownCount, endSum.quotaExhaustedCount)
                        postFinalNotification(
                            title = "تحلیل علمی کامل شد (۱۰۰٪)",
                            content = "${nextTitle.take(36)} • ${finalOutline.sections.size} سرفصل استخراج شد."
                        )
                        completedSuccessfully = true
                        break
                    } catch (e: RecoverableAnalysisException) {
                        accumulatedInnerRetries += lastBatchInnerRetries
                        retryAttempt++
                        if (retryAttempt > MAX_AUTO_RESUME_ATTEMPTS) {
                            throw e
                        }
                        val expBackoff = ExponentialBackoffPolicy.computeDelayMs(
                            attempt = retryAttempt,
                            baseDelayMs = 2_000L,
                            maxDelayMs = 30_000L
                        )
                        val waitMs = maxOf(e.suggestedDelayMs, expBackoff).coerceIn(5_000L, 45_000L)
                        val waitSec = (waitMs / 1000L).toInt()
                        val sum = keyPool.currentSummary()
                        val cb = app.aiEngine.circuitBreaker.snapshot.value
                        val st = coordinator.status.value
                        val resumeStage = "توقف موقت (تلاش خودکار $retryAttempt/$MAX_AUTO_RESUME_ATTEMPTS) • ادامه در ${waitSec}s"
                        val cleanErr = sanitizeSensitiveMessage(e.userMessage, 180)
                        coordinator.updateIfNotSignalled {
                            it.copy(
                                isRunning = true,
                                isPausedRetrying = true,
                                isPausedByUser = false,
                                activeWorkersCount = 0,
                                retryCount = retryAttempt + accumulatedInnerRetries,
                                stage = resumeStage,
                                lastError = cleanErr,
                                lastExceptionType = e.exceptionType,
                                activeKeysCount = sum.readyCount,
                                coolingKeysCount = sum.cooldownCount,
                                exhaustedKeysCount = sum.quotaExhaustedCount,
                                circuitState = cb.state,
                                circuitFailures = cb.consecutiveFailures
                            )
                        }
                        coordinator.appendLog(
                            "$cleanErr — ادامه خودکار تا ${waitSec}s با الگوی بازگشت نمایی",
                            sum.readyCount,
                            sum.cooldownCount,
                            sum.quotaExhaustedCount
                        )
                        updateNotification(
                            title = "انتظار برای ادامه خودکار (${st.progressPercent}٪)",
                            content = "ادامه از بخش ${st.completedUnits + 1}/${st.totalUnits.coerceAtLeast(1)} تا ${waitSec} ثانیه دیگر...",
                            percent = st.progressPercent,
                            indeterminate = false,
                            ongoing = true
                        )
                        delay(waitMs)
                        coordinator.updateIfNotSignalled { it.copy(isPausedRetrying = false, lastError = null) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Analysis failed in service", e)
                val msg = sanitizeSensitiveMessage(e.localizedMessage, 180).ifBlank { "خطا در تحلیل علمی فایل" }
                val exType = if (e is HiradiaAiException) e.errorCode else e::class.java.simpleName
                val sum = keyPool.currentSummary()
                val cb = app.aiEngine.circuitBreaker.snapshot.value
                coordinator.updateIfNotSignalled {
                    it.copy(
                        isRunning = false,
                        isPausedRetrying = false,
                        isPausedByUser = false,
                        activeWorkersCount = 0,
                        estimatedRemainingSec = null,
                        stage = "متوقف شد (پیشرفت قبلی ذخیره شده است)",
                        lastError = msg,
                        lastExceptionType = exType,
                        activeKeysCount = sum.readyCount,
                        coolingKeysCount = sum.cooldownCount,
                        exhaustedKeysCount = sum.quotaExhaustedCount,
                        circuitState = cb.state,
                        circuitFailures = cb.consecutiveFailures
                    )
                }
                if (coordinator.currentSignal() == AnalysisControlSignal.NONE) {
                    coordinator.appendLog("توقف پردازش [$exType]: $msg", sum.readyCount, sum.cooldownCount, sum.quotaExhaustedCount)
                    postFinalNotification(
                        title = "نیاز به بررسی در تحلیل هیرادیا",
                        content = msg
                    )
                }
            } finally {
                val endSum = keyPool.currentSummary()
                val endCb = app.aiEngine.circuitBreaker.snapshot.value
                coordinator.update { cur ->
                    cur.copy(
                        isRunning = false,
                        isPausedRetrying = false,
                        activeWorkersCount = 0,
                        activeKeysCount = endSum.readyCount,
                        coolingKeysCount = endSum.cooldownCount,
                        exhaustedKeysCount = endSum.quotaExhaustedCount,
                        circuitState = endCb.state,
                        circuitFailures = endCb.consecutiveFailures
                    )
                }
                if (completedSuccessfully) {
                    stopSelfCleanly(keepNotification = true)
                } else {
                    stopSelfCleanly(keepNotification = !coordinator.status.value.isPausedByUser)
                }
            }
        }
    }

    private fun stopSelfCleanly(keepNotification: Boolean = true) {
        if (keepNotification) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        } else {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun startForegroundWithNotification(
        title: String,
        content: String,
        percent: Int,
        indeterminate: Boolean,
        ongoing: Boolean
    ) {
        val notification = buildNotification(title, content, percent, indeterminate, ongoing)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(
        title: String,
        content: String,
        percent: Int,
        indeterminate: Boolean,
        ongoing: Boolean
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, content, percent, indeterminate, ongoing))
    }

    private fun postFinalNotification(title: String, content: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_hiradia)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        nm.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun buildNotification(
        title: String,
        content: String,
        percent: Int,
        indeterminate: Boolean,
        ongoing: Boolean
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AnalysisForegroundService::class.java).apply { action = ACTION_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AnalysisForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_hiradia)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setContentIntent(openIntent)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .addAction(0, "مکث", pauseIntent)
            .addAction(0, "لغو", cancelIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "تحلیل اسناد علمی (HIRADIA)",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "نمایش درصد و پیشرفت تحلیل PDF تا ۷۰ صفحه در پس‌زمینه"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
