package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.localization.LocalAppStrings
import com.example.model.ExportRecord
import com.example.security.configureAppCheck
import com.example.service.AnalysisLiveStatus
import com.example.ui.components.TaskStatusBanner
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HelpScreen
import com.example.ui.screens.QualityAndExportScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SlideStudioScreen
import com.example.ui.screens.UploadAndOutlineScreen
import com.example.ui.state.HiradiaViewModel
import com.example.ui.theme.HiradiaTheme
import com.example.ui.theme.ScientificWarning
import java.io.File

object HiradiaRoutes {
    const val DASHBOARD = "dashboard"
    const val ANALYZE = "analyze"
    const val SETTINGS = "settings"
    const val STUDIO = "studio"
    const val EXPORT = "export"
    const val HELP = "help"
}

private data class NavDestination(
    val route: String,
    val icon: ImageVector,
    val labelSelector: (com.example.localization.AppStrings) -> String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check with launch intent before UI or ViewModels.
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            val viewModel: HiradiaViewModel = viewModel()
            val uiLanguage by viewModel.uiLanguage.collectAsStateWithLifecycle()
            val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()

            HiradiaTheme(language = uiLanguage, darkTheme = darkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    HiradiaAppShell(viewModel = viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HiradiaAppShell(viewModel: HiradiaViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val strings = LocalAppStrings.current

    val uiLanguage by viewModel.uiLanguage.collectAsStateWithLifecycle()
    val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()
    val currentProject by viewModel.currentProject.collectAsStateWithLifecycle()
    val recentProjects by viewModel.recentProjects.collectAsStateWithLifecycle()
    val exportHistory by viewModel.exportHistory.collectAsStateWithLifecycle()
    val selectedSlideIndex by viewModel.selectedSlideIndex.collectAsStateWithLifecycle()
    val taskState by viewModel.taskState.collectAsStateWithLifecycle()
    val analysisStatus by viewModel.analysisStatus.collectAsStateWithLifecycle()
    val apiKeys by viewModel.apiKeys.collectAsStateWithLifecycle()
    val executionConfig by viewModel.executionConfig.collectAsStateWithLifecycle()
    val isTestingAllKeys by viewModel.isTestingAllKeys.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val failedSlideSectionIds by viewModel.failedSlideSectionIds.collectAsStateWithLifecycle()

    var pendingSaveRecord by remember { mutableStateOf<ExportRecord?>(null) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.analyzeDocuments()
    }

    val startAnalysisWithNotifPerm: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.analyzeDocuments()
        }
    }

    val openDocsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris) {
                navController.navigate(HiradiaRoutes.ANALYZE) { launchSingleTop = true }
            }
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { targetUri ->
        val record = pendingSaveRecord
        if (targetUri != null && record != null) {
            runCatching {
                val srcFile = File(record.filePath)
                if (srcFile.exists()) {
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        srcFile.inputStream().use { inp -> inp.copyTo(out) }
                    }
                }
            }
        }
        pendingSaveRecord = null
    }

    val launchDocumentPicker = {
        openDocsLauncher.launch(
            arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "image/jpeg",
                "image/png"
            )
        )
    }

    val shareExportRecord: (ExportRecord) -> Unit = { rec ->
        val file = File(rec.filePath)
        if (file.exists()) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = rec.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, rec.fileName))
        }
    }

    val navItems = remember {
        listOf(
            NavDestination(HiradiaRoutes.DASHBOARD, Icons.Rounded.Home) { it.navDashboard },
            NavDestination(HiradiaRoutes.ANALYZE, Icons.Rounded.Description) { it.navAnalyze },
            NavDestination(HiradiaRoutes.SETTINGS, Icons.Rounded.Settings) { it.navSettings },
            NavDestination(HiradiaRoutes.STUDIO, Icons.Rounded.Slideshow) { it.navStudio },
            NavDestination(HiradiaRoutes.EXPORT, Icons.Rounded.FactCheck) { it.navExport }
        )
    }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: HiradiaRoutes.DASHBOARD

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(HiradiaRoutes.DASHBOARD) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 640.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = if (currentRoute == HiradiaRoutes.HELP) strings.helpAndGuide else strings.persianBrand,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            IconButton(
                                onClick = { navigateTo(HiradiaRoutes.HELP) },
                                modifier = Modifier.testTag("topbar_help_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = strings.helpAndGuide)
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    TopToolbarAnalysisProgressStrip(
                        status = analysisStatus,
                        onOpenAnalyze = { navigateTo(HiradiaRoutes.ANALYZE) },
                        onPause = { viewModel.pauseScientificAnalysis() },
                        onResume = { viewModel.resumeScientificAnalysis() },
                        onCancel = { viewModel.cancelActiveTask() }
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = { Icon(item.icon, contentDescription = item.labelSelector(strings)) },
                                label = {
                                    Text(
                                        text = item.labelSelector(strings),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("nav_${item.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        navItems.forEach { item ->
                            NavigationRailItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateTo(item.route) },
                                icon = { Icon(item.icon, contentDescription = item.labelSelector(strings)) },
                                label = { Text(item.labelSelector(strings)) },
                                modifier = Modifier.testTag("rail_${item.route}")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    TaskStatusBanner(
                        taskState = taskState,
                        onCancel = { viewModel.cancelActiveTask() },
                        onDismiss = { viewModel.clearTaskState() }
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = HiradiaRoutes.DASHBOARD
                        ) {
                            composable(HiradiaRoutes.DASHBOARD) {
                                DashboardScreen(
                                    uiLanguage = uiLanguage,
                                    recentProjects = recentProjects,
                                    exportHistory = exportHistory,
                                    onToggleLanguage = { viewModel.toggleUiLanguage() },
                                    onNewProject = {
                                        viewModel.startNewProject()
                                        navigateTo(HiradiaRoutes.ANALYZE)
                                    },
                                    onPickDocuments = launchDocumentPicker,
                                    onOpenProject = { proj ->
                                        viewModel.openProject(proj)
                                        navigateTo(
                                            if (proj.slides.isNotEmpty()) HiradiaRoutes.STUDIO else HiradiaRoutes.ANALYZE
                                        )
                                    },
                                    onDeleteProject = { viewModel.deleteProject(it) },
                                    onNavigateSettings = { navigateTo(HiradiaRoutes.SETTINGS) },
                                    onNavigateExport = { navigateTo(HiradiaRoutes.EXPORT) },
                                    onNavigateHelp = { navigateTo(HiradiaRoutes.HELP) }
                                )
                            }
                            composable(HiradiaRoutes.ANALYZE) {
                                UploadAndOutlineScreen(
                                    project = currentProject,
                                    documentProcessor = viewModel.documentProcessor,
                                    uiLanguage = uiLanguage,
                                    analysisStatus = analysisStatus,
                                    onProjectTitleChange = { viewModel.updateProjectTitle(it) },
                                    onPickFiles = launchDocumentPicker,
                                    onRemoveDoc = { viewModel.removeDocument(it) },
                                    onAnalyzeDocuments = startAnalysisWithNotifPerm,
                                    onPauseAnalysis = { viewModel.pauseScientificAnalysis() },
                                    onResumeAnalysis = { viewModel.resumeScientificAnalysis() },
                                    onCancelAnalysis = { viewModel.cancelActiveTask() },
                                    onOpenApiKeysSettings = { navigateTo(HiradiaRoutes.SETTINGS) },
                                    onUpdateSection = { viewModel.updateOutlineSection(it) },
                                    onAddSection = { viewModel.addOutlineSection() },
                                    onRemoveSection = { viewModel.removeOutlineSection(it) },
                                    onGenerateDeck = {
                                        viewModel.generateSlidesAndIllustrations {
                                            navigateTo(HiradiaRoutes.STUDIO)
                                        }
                                    },
                                    failedSlideSectionCount = failedSlideSectionIds.size,
                                    onRetryFailedSections = {
                                        viewModel.retryFailedSlideSections {
                                            navigateTo(HiradiaRoutes.STUDIO)
                                        }
                                    }
                                )
                            }
                            composable(HiradiaRoutes.SETTINGS) {
                                SettingsScreen(
                                    settings = currentProject.settings,
                                    uiLanguage = uiLanguage,
                                    darkMode = darkMode,
                                    apiKeys = apiKeys,
                                    executionConfig = executionConfig,
                                    isTestingAllKeys = isTestingAllKeys,
                                    onUpdateSettings = { viewModel.updateSettings(it) },
                                    onToggleUiLanguage = { viewModel.toggleUiLanguage() },
                                    onToggleDarkMode = { viewModel.setDarkMode(it) },
                                    onApplyPreset = { viewModel.applyEnginePreset(it) },
                                    onSelectPrimaryModel = { viewModel.selectPrimaryModel(it) },
                                    onSelectKeyMode = { viewModel.selectKeySelectionMode(it) },
                                    onAddApiKeys = { raw, label -> viewModel.addApiKeys(raw, label) },
                                    onUpdateApiKey = { id, lbl, key, prio -> viewModel.updateApiKey(id, lbl, key, prio) },
                                    onMoveKeyPriority = { id, delta -> viewModel.moveKeyPriority(id, delta) },
                                    onToggleApiKey = { id, en -> viewModel.toggleApiKey(id, en) },
                                    onRemoveApiKey = { viewModel.removeApiKey(it) },
                                    onTestApiKey = { viewModel.testApiKey(it) },
                                    onTestAllApiKeys = { viewModel.testAllApiKeys() },
                                    onClearCooldowns = { viewModel.clearKeyCooldowns() }
                                )
                            }
                            composable(HiradiaRoutes.STUDIO) {
                                SlideStudioScreen(
                                    project = currentProject,
                                    selectedSlideIndex = selectedSlideIndex,
                                    uiLanguage = uiLanguage,
                                    canUndo = canUndo,
                                    canRedo = canRedo,
                                    onSelectSlide = { viewModel.selectSlide(it) },
                                    onUpdateSlide = { viewModel.updateSlide(it) },
                                    onAddSlide = { viewModel.addBlankSlide() },
                                    onDeleteSlide = { viewModel.deleteSlide(it) },
                                    onMoveSlide = { idx, delta -> viewModel.moveSlide(idx, delta) },
                                    onUndo = { viewModel.undoSlides() },
                                    onRedo = { viewModel.redoSlides() },
                                    onGenerateDeck = { viewModel.generateSlidesAndIllustrations() },
                                    onRegenerateSlide = { idx, instr -> viewModel.regenerateSlide(idx, instr) },
                                    onGenerateIllustration = { idx, prompt -> viewModel.generateIllustrationForSlide(idx, prompt) },
                                    onEnhanceDiagram = { idx -> viewModel.enhanceOriginalDiagram(idx) },
                                    onUseOriginalImage = { idx -> viewModel.useOriginalImageForSlide(idx) },
                                    failedSlideSectionCount = failedSlideSectionIds.size,
                                    onRetryFailedSections = { viewModel.retryFailedSlideSections() }
                                )
                            }
                            composable(HiradiaRoutes.EXPORT) {
                                QualityAndExportScreen(
                                    project = currentProject,
                                    exportHistory = exportHistory,
                                    documentProcessor = viewModel.documentProcessor,
                                    onRunQualityControl = { viewModel.runQualityControl() },
                                    onJumpToSlide = { idx ->
                                        viewModel.selectSlide(idx)
                                        navigateTo(HiradiaRoutes.STUDIO)
                                    },
                                    onExportPptx = { viewModel.exportPptx() },
                                    onExportPresentationPdf = { viewModel.exportPdf(studyNotesMode = false) },
                                    onExportStudyNotesPdf = { viewModel.exportPdf(studyNotesMode = true) },
                                    onSaveRecordToDevice = { rec ->
                                        pendingSaveRecord = rec
                                        createDocLauncher.launch(rec.fileName)
                                    },
                                    onShareRecord = shareExportRecord,
                                    onDeleteExportRecord = { viewModel.deleteExportRecord(it) }
                                )
                            }
                            composable(HiradiaRoutes.HELP) {
                                HelpScreen(uiLanguage = uiLanguage)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopToolbarAnalysisProgressStrip(
    status: AnalysisLiveStatus,
    onOpenAnalyze: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    AnimatedVisibility(visible = status.isRunning || status.isPausedByUser) {
        Surface(
            color = if (status.isPausedByUser) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenAnalyze() }
                .testTag("toolbar_live_progress_strip")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = when {
                                status.isPausedRetrying -> Icons.Rounded.Autorenew
                                status.isPausedByUser -> Icons.Rounded.Pause
                                else -> Icons.Rounded.Speed
                            },
                            contentDescription = null,
                            tint = if (status.isPausedRetrying || status.isPausedByUser) ScientificWarning else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${status.progressPercent}% • ${status.completedUnits}/${status.totalUnits.coerceAtLeast(1)} • ${status.stage}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val etaPart = status.estimatedRemainingSec?.takeIf { status.isRunning && it > 0 }?.let { " • ~${it}s" }.orEmpty()
                            val workerPart = if (status.activeWorkersCount > 0) " • ${status.activeWorkersCount}x" else ""
                            val keyPart = if (status.currentKeyLabel.isNotBlank()) " • ${status.currentKeyLabel}" else ""
                            Text(
                                text = "${status.currentModel}$workerPart$keyPart$etaPart",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (status.isRunning) {
                            IconButton(onClick = onPause, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = "Pause",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else if (status.isPausedByUser) {
                            IconButton(onClick = onResume, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Resume",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Cancel",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                if (status.totalUnits > 0) {
                    LinearProgressIndicator(
                        progress = { (status.completedUnits.toFloat() / status.totalUnits.toFloat()).coerceIn(0.03f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

