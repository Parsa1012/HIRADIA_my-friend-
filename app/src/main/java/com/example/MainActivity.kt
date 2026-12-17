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
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.BidiUtils
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PipelineLiveState
import com.example.model.PipelineStage
import com.example.security.configureAppCheck
import com.example.service.AnalysisLiveStatus
import com.example.ui.components.TaskStatusBanner
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HelpScreen
import com.example.ui.screens.PdfStudioScreen
import com.example.ui.screens.QualityAndExportScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UploadAndOutlineScreen
import com.example.ui.state.HiradiaViewModel
import com.example.ui.state.TaskUiState
import com.example.ui.theme.AntiqueGold
import com.example.ui.theme.HiradiaTheme
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning
import kotlinx.coroutines.delay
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
    val selectedSectionIndex by viewModel.selectedSectionIndex.collectAsStateWithLifecycle()
    val taskState by viewModel.taskState.collectAsStateWithLifecycle()
    val analysisStatus by viewModel.analysisStatus.collectAsStateWithLifecycle()
    val pipelineState by viewModel.pipelineState.collectAsStateWithLifecycle()
    val pdfJobQueue by viewModel.pdfJobQueue.collectAsStateWithLifecycle()
    val apiKeys by viewModel.apiKeys.collectAsStateWithLifecycle()
    val executionConfig by viewModel.executionConfig.collectAsStateWithLifecycle()
    val isTestingAllKeys by viewModel.isTestingAllKeys.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val failedPdfSectionIds by viewModel.failedPdfSectionIds.collectAsStateWithLifecycle()
    val webImageResults by viewModel.webImageResults.collectAsStateWithLifecycle()
    val isSearchingWebImages by viewModel.isSearchingWebImages.collectAsStateWithLifecycle()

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

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(HiradiaRoutes.DASHBOARD) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val openDocsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris) {
                navigateTo(HiradiaRoutes.ANALYZE)
            }
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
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
            NavDestination(HiradiaRoutes.STUDIO, Icons.Rounded.PictureAsPdf) { it.navStudio },
            NavDestination(HiradiaRoutes.EXPORT, Icons.AutoMirrored.Rounded.FactCheck) { it.navExport },
            NavDestination(HiradiaRoutes.SETTINGS, Icons.Rounded.Settings) { it.navSettings }
        )
    }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: HiradiaRoutes.DASHBOARD

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 640.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .animateContentSize()
                        .windowInsetsPadding(
                            WindowInsets.statusBars
                                .union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                ) {
                    HiradiaEditorialTopBar(
                        currentRoute = currentRoute,
                        uiLanguage = uiLanguage,
                        darkMode = darkMode,
                        onToggleLanguage = { viewModel.toggleUiLanguage() },
                        onToggleDarkMode = { viewModel.setDarkMode(!darkMode) },
                        onOpenHelp = { navigateTo(HiradiaRoutes.HELP) }
                    )
                    if (currentRoute != HiradiaRoutes.HELP && currentRoute != HiradiaRoutes.SETTINGS) {
                        AcademicPipelineStepper(
                            currentRoute = currentRoute,
                            project = currentProject,
                            isFa = uiLanguage == UiLanguage.FA,
                            onSelectStage = navigateTo
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TopToolbarAnalysisProgressStrip(
                        status = analysisStatus,
                        pipelineState = pipelineState,
                        taskState = taskState,
                        uiLanguage = uiLanguage,
                        onOpenAnalyze = {
                            navigateTo(
                                if (pipelineState.stage == PipelineStage.GENERATING_SECTIONS || pipelineState.stage == PipelineStage.FETCHING_DIAGRAMS) {
                                    HiradiaRoutes.STUDIO
                                } else {
                                    HiradiaRoutes.ANALYZE
                                }
                            )
                        },
                        onPause = { viewModel.pauseScientificAnalysis() },
                        onResume = { viewModel.resumeScientificAnalysis() },
                        onCancel = { viewModel.cancelActiveTask() },
                        onAutoCompleteDismiss = { viewModel.dismissCompletedProgressPopup() }
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    FloatingCapsuleBottomBar(
                        navItems = navItems,
                        currentRoute = currentRoute,
                        strings = strings,
                        onSelectRoute = navigateTo
                    )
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
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        navItems.forEach { item ->
                            NavigationRailItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateTo(item.route) },
                                icon = { Icon(item.icon, contentDescription = item.labelSelector(strings)) },
                                label = { Text(item.labelSelector(strings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("rail_${item.route}")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    // Suppress duplicate floating banner when the top toolbar strip already shows active/completed progress
                    TaskStatusBanner(
                        taskState = taskState,
                        suppressRunningBanner = true,
                        onCancel = { viewModel.cancelActiveTask() },
                        onDismiss = { viewModel.clearTaskState() }
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = HiradiaRoutes.DASHBOARD,
                            enterTransition = { fadeIn(animationSpec = tween(220)) },
                            exitTransition = { fadeOut(animationSpec = tween(180)) }
                        ) {
                            composable(HiradiaRoutes.DASHBOARD) {
                                DashboardScreen(
                                    uiLanguage = uiLanguage,
                                    currentProject = currentProject,
                                    recentProjects = recentProjects,
                                    exportHistory = exportHistory,
                                    pdfJobQueue = pdfJobQueue,
                                    readyApiKeysCount = apiKeys.count { it.isAvailableAt() },
                                    totalApiKeysCount = apiKeys.size,
                                    activeModelName = executionConfig.primaryModel,
                                    onToggleLanguage = { viewModel.toggleUiLanguage() },
                                    onNewProject = {
                                        viewModel.startNewProject()
                                        navigateTo(HiradiaRoutes.ANALYZE)
                                    },
                                    onPickDocuments = launchDocumentPicker,
                                    onOpenProject = { proj ->
                                        viewModel.openProject(proj)
                                        navigateTo(
                                            if (proj.sections.isNotEmpty()) HiradiaRoutes.STUDIO else HiradiaRoutes.ANALYZE
                                        )
                                    },
                                    onDeleteProject = { viewModel.deleteProject(it) },
                                    onSelectStudyProfile = { viewModel.applyStudyProfile(it) },
                                    onQuickStartGeneratePdf = { profile ->
                                        viewModel.quickStartGeneratePdf(profile) {
                                            navigateTo(HiradiaRoutes.STUDIO)
                                        }
                                    },
                                    onSaveRecordToDevice = { rec ->
                                        pendingSaveRecord = rec
                                        createDocLauncher.launch(rec.fileName)
                                    },
                                    onShareRecord = shareExportRecord,
                                    onRegenerateRecord = { rec ->
                                        viewModel.regenerateExportRecord(rec) {
                                            navigateTo(HiradiaRoutes.EXPORT)
                                        }
                                    },
                                    onNavigateSettings = { navigateTo(HiradiaRoutes.SETTINGS) },
                                    onNavigateStudio = { navigateTo(HiradiaRoutes.STUDIO) },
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
                                    pipelineState = pipelineState,
                                    onProjectTitleChange = { viewModel.updateProjectTitle(it) },
                                    onPickFiles = launchDocumentPicker,
                                    onRemoveDoc = { viewModel.removeDocument(it) },
                                    onAnalyzeDocuments = startAnalysisWithNotifPerm,
                                    onPauseAnalysis = { viewModel.pauseScientificAnalysis() },
                                    onResumeAnalysis = { viewModel.resumeScientificAnalysis() },
                                    onCancelAnalysis = { viewModel.cancelActiveTask() },
                                    onOpenApiKeysSettings = { navigateTo(HiradiaRoutes.SETTINGS) },
                                    onSelectStudyProfile = { viewModel.applyStudyProfile(it) },
                                    onUpdateSection = { viewModel.updateOutlineSection(it) },
                                    onAddSection = { viewModel.addOutlineSection() },
                                    onRemoveSection = { viewModel.removeOutlineSection(it) },
                                    onGeneratePdfSections = {
                                        viewModel.generatePdfSectionsAndVisuals {
                                            navigateTo(HiradiaRoutes.STUDIO)
                                        }
                                    },
                                    failedSectionCount = failedPdfSectionIds.size,
                                    onRetryFailedSections = {
                                        viewModel.retryFailedPdfSections {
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
                                    onSelectStudyProfile = { viewModel.applyStudyProfile(it) },
                                    onToggleUiLanguage = { viewModel.toggleUiLanguage() },
                                    onToggleDarkMode = { viewModel.setDarkMode(it) },
                                    onApplyPreset = { viewModel.applyEnginePreset(it) },
                                    onSelectPrimaryModel = { viewModel.selectPrimaryModel(it) },
                                    onSelectKeyMode = { viewModel.selectKeySelectionMode(it) },
                                    onAddApiKeys = { raw, label -> viewModel.addApiKeys(raw, label) },
                                    onUpdateApiKey = { id, lbl, key, prio -> viewModel.updateApiKey(id, lbl, key, prio) },
                                    onMoveKeyPriority = { id, delta -> viewModel.moveKeyPriority(id, delta) },
                                    onMoveKeyModelPriority = { id, modelId, delta -> viewModel.moveKeyModelPriority(id, modelId, delta) },
                                    onToggleApiKey = { id, en -> viewModel.toggleApiKey(id, en) },
                                    onRemoveApiKey = { viewModel.removeApiKey(it) },
                                    onTestApiKey = { viewModel.testApiKey(it) },
                                    onTestAllApiKeys = { viewModel.testAllApiKeys() },
                                    onClearCooldowns = { viewModel.clearKeyCooldowns() },
                                    onResetKeyCooldown = { viewModel.resetSingleKeyCooldown(it) }
                                )
                            }
                            composable(HiradiaRoutes.STUDIO) {
                                PdfStudioScreen(
                                    project = currentProject,
                                    selectedSectionIndex = selectedSectionIndex,
                                    uiLanguage = uiLanguage,
                                    canUndo = canUndo,
                                    canRedo = canRedo,
                                    webImageResults = webImageResults,
                                    isSearchingWebImages = isSearchingWebImages,
                                    onSelectSection = { viewModel.selectSection(it) },
                                    onUpdateSection = { viewModel.updateSection(it) },
                                    onAddSection = { viewModel.addBlankSection() },
                                    onDeleteSection = { viewModel.deleteSection(it) },
                                    onMoveSection = { idx, delta -> viewModel.moveSection(idx, delta) },
                                    onUndo = { viewModel.undoSections() },
                                    onRedo = { viewModel.redoSections() },
                                    onGeneratePdfSections = { viewModel.generatePdfSectionsAndVisuals() },
                                    onRegenerateSection = { idx, instr -> viewModel.regenerateSection(idx, instr) },
                                    onSearchWebImages = { q -> viewModel.searchWebImagesForSection(q) },
                                    onApplyWebImage = { idx, cand -> viewModel.applyWebImageCandidateToSection(idx, cand) },
                                    onGenerateIllustration = { idx, prompt -> viewModel.generateIllustrationForSection(idx, prompt) },
                                    onEnhanceDiagram = { idx -> viewModel.enhanceOriginalDiagram(idx) },
                                    onUseOriginalImage = { idx -> viewModel.useOriginalImageForSection(idx) },
                                    failedSectionCount = failedPdfSectionIds.size,
                                    onRetryFailedSections = { viewModel.retryFailedPdfSections() }
                                )
                            }
                            composable(HiradiaRoutes.EXPORT) {
                                QualityAndExportScreen(
                                    project = currentProject,
                                    uiLanguage = uiLanguage,
                                    exportHistory = exportHistory,
                                    pdfJobQueue = pdfJobQueue,
                                    documentProcessor = viewModel.documentProcessor,
                                    onRunQualityControl = { viewModel.runQualityControl() },
                                    onJumpToSection = { idx ->
                                        viewModel.selectSection(idx)
                                        navigateTo(HiradiaRoutes.STUDIO)
                                    },
                                    onUpdateSettings = { viewModel.updateSettings(it) },
                                    onExportHandbookPdf = { viewModel.exportPdf(PdfDocumentLayoutMode.EDITORIAL_HANDBOOK) },
                                    onExportCompactPdf = { viewModel.exportPdf(PdfDocumentLayoutMode.COMPACT_EXAM_NOTES) },
                                    onExportIllustratedPdf = { viewModel.exportPdf(PdfDocumentLayoutMode.ILLUSTRATED_REPORT) },
                                    onQueueBackgroundPdf = { mode -> viewModel.enqueuePdfBuildJob(mode) },
                                    onCancelPdfJob = { viewModel.cancelPdfQueueJob(it) },
                                    onDismissPdfJob = { viewModel.dismissPdfQueueJob(it) },
                                    onSaveRecordToDevice = { rec ->
                                        pendingSaveRecord = rec
                                        createDocLauncher.launch(rec.fileName)
                                    },
                                    onShareRecord = shareExportRecord,
                                    onRegenerateRecord = { rec -> viewModel.regenerateExportRecord(rec) },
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
private fun HiradiaEditorialTopBar(
    currentRoute: String,
    uiLanguage: UiLanguage,
    darkMode: Boolean,
    onToggleLanguage: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onOpenHelp: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.2.dp, AntiqueGold.copy(alpha = 0.75f))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_hiradia_logo),
                    contentDescription = strings.appName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("topbar_brand_logo")
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = if (currentRoute == HiradiaRoutes.HELP) strings.helpAndGuide else strings.persianBrand,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isFa) "استودیو PDF • ${BidiUtils.isolateLtr("v${BuildConfig.VERSION_NAME}")}" else "PDF Studio • v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onToggleLanguage)
                    .testTag("topbar_language_pill")
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = if (isFa) "EN" else "FA",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
            IconButton(
                onClick = onToggleDarkMode,
                modifier = Modifier.size(48.dp).testTag("topbar_theme_toggle")
            ) {
                Icon(
                    imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = strings.darkModeLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onOpenHelp,
                modifier = Modifier.size(48.dp).testTag("topbar_help_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = strings.helpAndGuide,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun AcademicPipelineStepper(
    currentRoute: String,
    project: HiradiaProject,
    isFa: Boolean,
    onSelectStage: (String) -> Unit
) {
    val hasDocs = project.documents.isNotEmpty()
    val hasOutline = project.outline?.sections?.isNotEmpty() == true
    val hasPdfSections = project.sections.isNotEmpty()
    val hasQc = project.qcReport != null

    val stages = listOf(
        Triple(HiradiaRoutes.DASHBOARD, if (isFa) "۱. شروع" else "1. Start", hasDocs),
        Triple(HiradiaRoutes.ANALYZE, if (isFa) "۲. ساختار" else "2. Outline", hasOutline),
        Triple(HiradiaRoutes.STUDIO, if (isFa) "۳. کارگاه PDF" else "3. PDF Studio", hasPdfSections),
        Triple(HiradiaRoutes.EXPORT, if (isFa) "۴. خروجی PDF" else "4. Export", hasQc)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        stages.forEach { (route, label, completed) ->
            val active = currentRoute == route
            val bg = when {
                active -> MaterialTheme.colorScheme.primary
                completed -> ScientificSuccess.copy(alpha = 0.13f)
                else -> MaterialTheme.colorScheme.surfaceContainer
            }
            val fg = when {
                active -> MaterialTheme.colorScheme.onPrimary
                completed -> ScientificSuccess
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectStage(route) }
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = bg,
                    border = if (active) BorderStroke(1.dp, AntiqueGold.copy(alpha = 0.65f)) else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (completed && !active) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingCapsuleBottomBar(
    navItems: List<NavDestination>,
    currentRoute: String,
    strings: com.example.localization.AppStrings,
    onSelectRoute: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                navItems.forEach { item ->
                    val selected = currentRoute == item.route
                    val pillColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                    val iconTint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    val labelColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillColor)
                            .clickable { onSelectRoute(item.route) }
                            .padding(vertical = 7.dp, horizontal = 4.dp)
                            .testTag("nav_${item.route}")
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.labelSelector(strings),
                            tint = if (selected) AntiqueGold else iconTint,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.labelSelector(strings),
                            color = labelColor,
                            fontSize = 10.2.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopToolbarAnalysisProgressStrip(
    status: AnalysisLiveStatus,
    pipelineState: PipelineLiveState,
    taskState: TaskUiState,
    uiLanguage: UiLanguage,
    onOpenAnalyze: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onAutoCompleteDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    val isPaused = status.isPausedByUser || pipelineState.isPaused
    val isPipelineMultiStage = pipelineState.stage != PipelineStage.IDLE &&
        pipelineState.stage != PipelineStage.EXTRACTING_OUTLINE &&
        pipelineState.stage != PipelineStage.CANCELLED &&
        pipelineState.stage != PipelineStage.FAILED

    val useAnalysisMetrics = (status.isRunning || status.isPausedByUser) && !isPipelineMultiStage
    val pct = when {
        pipelineState.stage == PipelineStage.COMPLETED -> 100
        isPipelineMultiStage -> (pipelineState.overallProgress * 100).toInt().coerceIn(0, 100)
        useAnalysisMetrics -> status.progressPercent.coerceIn(0, 100)
        taskState is TaskUiState.Running -> ((taskState.progress ?: 0f) * 100).toInt().coerceIn(0, 100)
        else -> 0
    }

    val isWorkActive = status.isRunning || isPaused || pipelineState.isActive || taskState is TaskUiState.Running
    val isDone100 = !isPaused && !status.isPausedRetrying && (
        pipelineState.stage == PipelineStage.COMPLETED ||
            (isWorkActive && pct >= 100)
        )

    var dismissedAfter100 by remember { mutableStateOf(false) }
    LaunchedEffect(isDone100, pct, isPaused, isWorkActive) {
        if (!isWorkActive && pipelineState.stage != PipelineStage.COMPLETED) {
            dismissedAfter100 = false
        } else if (pct < 100 || isPaused) {
            dismissedAfter100 = false
        } else if (isDone100) {
            delay(800L)
            dismissedAfter100 = true
            onAutoCompleteDismiss()
        }
    }

    val showStrip = !dismissedAfter100 && (isWorkActive || pipelineState.stage == PipelineStage.COMPLETED)

    AnimatedVisibility(
        visible = showStrip,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            color = when {
                isDone100 -> ScientificSuccess.copy(alpha = 0.14f)
                isPaused -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolbar_live_progress_strip")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val doneUnits = when {
                    useAnalysisMetrics -> status.completedUnits
                    pipelineState.totalUnits > 0 -> pipelineState.currentUnit
                    else -> 0
                }
                val totalUnits = when {
                    useAnalysisMetrics -> status.totalUnits
                    pipelineState.totalUnits > 0 -> pipelineState.totalUnits
                    else -> 0
                }
                val stageText = when {
                    isDone100 -> if (isFa) "تکمیل شد (۱۰۰٪)" else "Completed (100%)"
                    useAnalysisMetrics -> status.stage
                    pipelineState.headline.isNotBlank() -> pipelineState.headline
                    taskState is TaskUiState.Running -> taskState.message
                    else -> pipelineState.stage.name
                }
                val modelName = if (useAnalysisMetrics) status.currentModel else ""
                val etaSec = if (useAnalysisMetrics) status.estimatedRemainingSec else pipelineState.estimatedRemainingSec

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    // Isolated clickable area for navigating to outline/studio so inner action buttons never clash
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenAnalyze() }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isDone100 -> Icons.Rounded.CheckCircle
                                status.isPausedRetrying -> Icons.Rounded.Autorenew
                                isPaused -> Icons.Rounded.Pause
                                else -> Icons.Rounded.Speed
                            },
                            contentDescription = null,
                            tint = when {
                                isDone100 -> ScientificSuccess
                                status.isPausedRetrying || isPaused -> ScientificWarning
                                else -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val unitPart = if (totalUnits > 0 && !isDone100) " • $doneUnits/$totalUnits" else ""
                            Text(
                                text = "$pct%$unitPart • $stageText",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isDone100) ScientificSuccess else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val etaPart = if (!isPaused && !isDone100) etaSec?.takeIf { it > 0 }?.let { " • ~${it}s" }.orEmpty() else ""
                            val workerPart = if (useAnalysisMetrics && status.activeWorkersCount > 0 && !isPaused) " • ${status.activeWorkersCount}x" else ""
                            val keyPart = if (useAnalysisMetrics && status.currentKeyLabel.isNotBlank()) " • ${status.currentKeyLabel}" else ""
                            val isoModel = if (modelName.isNotBlank()) {
                                if (isFa) BidiUtils.isolateLtr(modelName) else modelName
                            } else if (isPaused) {
                                if (isFa) "متوقف‌شده — آماده ادامه" else "Paused — ready to resume"
                            } else ""
                            val subLine = "$isoModel$workerPart$keyPart$etaPart".trimStart(' ', '•')
                            if (subLine.isNotBlank()) {
                                Text(
                                    text = subLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (!isDone100) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (isPaused) {
                                IconButton(
                                    onClick = onResume,
                                    modifier = Modifier.size(48.dp).testTag("toolbar_resume_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = strings.resumeOperation,
                                        tint = ScientificSuccess,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = onPause,
                                    modifier = Modifier.size(48.dp).testTag("toolbar_pause_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Pause,
                                        contentDescription = strings.pauseOperation,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = onCancel,
                                modifier = Modifier.size(48.dp).testTag("toolbar_cancel_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cancel,
                                    contentDescription = strings.cancelOperation,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { (pct / 100f).coerceIn(0.03f, 1f) },
                    color = if (isDone100) ScientificSuccess else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clip(CircleShape)
                )
            }
        }
    }
}
