package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.HiradiaProject
import com.example.model.SlideItem
import com.example.model.SlideLayoutType
import com.example.ui.components.BeforeAfterImageDialog
import com.example.ui.components.SlideCanvasPreview
import com.example.ui.components.parseHexColor
import com.example.ui.theme.ScientificWarning

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlideStudioScreen(
    project: HiradiaProject,
    selectedSlideIndex: Int,
    uiLanguage: UiLanguage,
    canUndo: Boolean,
    canRedo: Boolean,
    onSelectSlide: (Int) -> Unit,
    onUpdateSlide: (SlideItem) -> Unit,
    onAddSlide: () -> Unit,
    onDeleteSlide: (Int) -> Unit,
    onMoveSlide: (Int, Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onGenerateDeck: () -> Unit,
    onRegenerateSlide: (Int, String) -> Unit,
    onGenerateIllustration: (Int, String) -> Unit,
    onEnhanceDiagram: (Int) -> Unit,
    onUseOriginalImage: (Int) -> Unit,
    failedSlideSectionCount: Int = 0,
    onRetryFailedSections: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    val slides = project.slides
    var showRegenDialog by remember { mutableStateOf(false) }
    var showIllustrationDialog by remember { mutableStateOf(false) }
    var showCompareDialog by remember { mutableStateOf(false) }
    var inspectorTab by remember { mutableIntStateOf(0) } // 0 = Content & Notes, 1 = Layout & Visuals

    if (slides.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.slideStudioTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (project.outline == null) strings.noProjectsSubtitle else strings.editOutlineHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onGenerateDeck,
                        enabled = project.outline != null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("studio_generate_deck_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.generateDeckBtn)
                    }
                }
            }
        }
        return
    }

    val safeIndex = selectedSlideIndex.coerceIn(0, slides.lastIndex)
    val activeSlide = slides[safeIndex]

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (failedSlideSectionCount > 0) {
                item {
                    Surface(
                        color = ScientificWarning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, ScientificWarning.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isFa) "$failedSlideSectionCount بخش در تولید اخیر کامل نشد" else "$failedSlideSectionCount section(s) failed in last run",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScientificWarning,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRetryFailedSections,
                                modifier = Modifier.testTag("studio_retry_failed_sections_button")
                            ) {
                                Text(strings.retryFailedSections)
                            }
                        }
                    }
                }
            }

            // Studio Top Command Strip
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onUndo,
                                enabled = canUndo,
                                modifier = Modifier.size(48.dp).testTag("undo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = strings.undoAction)
                            }
                            IconButton(
                                onClick = onRedo,
                                enabled = canRedo,
                                modifier = Modifier.size(48.dp).testTag("redo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = strings.redoAction)
                            }
                            IconButton(
                                onClick = { onMoveSlide(safeIndex, -1) },
                                enabled = safeIndex > 0,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = strings.moveUpLabel)
                            }
                            IconButton(
                                onClick = { onMoveSlide(safeIndex, 1) },
                                enabled = safeIndex < slides.lastIndex,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = strings.moveDownLabel)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "${safeIndex + 1} / ${slides.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            FilledTonalButton(
                                onClick = onAddSlide,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("add_slide_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.addSlideAction, maxLines = 1)
                            }
                            IconButton(
                                onClick = { onDeleteSlide(safeIndex) },
                                enabled = slides.size > 1,
                                modifier = Modifier.size(48.dp).testTag("delete_slide_button")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = strings.deleteLabel,
                                    tint = if (slides.size > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                )
                            }
                        }
                    }
                }
            }

            // Live 16:9 Slide Preview
            item {
                SlideCanvasPreview(
                    slide = activeSlide,
                    slideNumber = safeIndex + 1,
                    totalSlides = slides.size,
                    presentationStyle = project.settings.presentationStyle,
                    deckLanguage = project.settings.deckLanguage,
                    includePageNumbers = project.settings.includePageNumbers
                )
            }

            // Visual Diagnostic Banner when AI image fell back to local schematic
            if (!activeSlide.imageWarning.isNullOrBlank()) {
                item {
                    Surface(
                        color = ScientificWarning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ScientificWarning.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = ScientificWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = activeSlide.imageWarning.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ScientificWarning,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Enhanced Thumbnail Strip with visual type badges
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(slides, key = { _, s -> s.id }) { idx, sl ->
                        val selected = idx == safeIndex
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .width(156.dp)
                                .clickable { onSelectSlide(idx) }
                                .testTag("slide_thumb_$idx")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    val badgeLabel = when {
                                        !sl.imagePath.isNullOrBlank() && sl.isAiGeneratedImage -> "AI"
                                        !sl.imagePath.isNullOrBlank() -> "FIG"
                                        sl.tableHeaders.isNotEmpty() -> "TBL"
                                        sl.processSteps.isNotEmpty() -> "FLOW"
                                        else -> null
                                    }
                                    if (badgeLabel != null) {
                                        Surface(
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)
                                            else MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = badgeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = sl.title.ifBlank { "Slide ${idx + 1}" },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Always-accessible AI Slide & Visual Generation Action Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isFa) "ابزارهای بازتولید و تصویرسازی علمی" else "AI Regeneration & Visual Synthesis",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { showRegenDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("regenerate_slide_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.regenerateSlideAction)
                            }
                            Button(
                                onClick = { showIllustrationDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("generate_illustration_button")
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.generateIllustrationAction)
                            }
                            if (!activeSlide.originalImagePath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { onEnhanceDiagram(safeIndex) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("enhance_diagram_button")
                                ) {
                                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.enhanceDiagramAction)
                                }
                            }
                            if (!activeSlide.imagePath.isNullOrBlank() || !activeSlide.originalImagePath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { showCompareDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("compare_images_button")
                                ) {
                                    Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.compareImagesAction)
                                }
                            }
                        }
                    }
                }
            }

            // Segmented Inspector Tabs: 0 = Content & Notes | 1 = Layout & Visual Style
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StudioInspectorTab(
                            selected = inspectorTab == 0,
                            label = if (isFa) "محتوا و نکات اسلاید" else "Content & Notes",
                            icon = Icons.Rounded.EditNote,
                            onClick = { inspectorTab = 0 },
                            modifier = Modifier.weight(1f)
                        )
                        StudioInspectorTab(
                            selected = inspectorTab == 1,
                            label = if (isFa) "چیدمان و استایل" else "Layout & Styling",
                            icon = Icons.Rounded.Palette,
                            onClick = { inspectorTab = 1 },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (inspectorTab == 0) {
                            OutlinedTextField(
                                value = activeSlide.title,
                                onValueChange = { onUpdateSlide(activeSlide.copy(title = it)) },
                                label = { Text(strings.editSlideTitle) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("edit_slide_title_input")
                            )
                            OutlinedTextField(
                                value = activeSlide.subtitle,
                                onValueChange = { onUpdateSlide(activeSlide.copy(subtitle = it)) },
                                label = { Text(strings.editSlideSubtitle) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = activeSlide.bodyParagraph,
                                onValueChange = { onUpdateSlide(activeSlide.copy(bodyParagraph = it)) },
                                label = { Text(strings.editSlideParagraph) },
                                shape = RoundedCornerShape(12.dp),
                                minLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = activeSlide.bullets.joinToString("\n"),
                                onValueChange = { raw ->
                                    val list = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                                    onUpdateSlide(activeSlide.copy(bullets = list))
                                },
                                label = { Text(strings.editSlideBullets) },
                                shape = RoundedCornerShape(12.dp),
                                minLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = activeSlide.formulas.joinToString("\n"),
                                onValueChange = { raw ->
                                    val list = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                                    onUpdateSlide(activeSlide.copy(formulas = list))
                                },
                                label = { Text(if (isFa) "فرمول‌ها و معادلات علمی (هر خط یک فرمول)" else "Formulas & Equations (one per line)") },
                                shape = RoundedCornerShape(12.dp),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth().testTag("edit_slide_formulas_input")
                            )
                            OutlinedTextField(
                                value = activeSlide.speakerNotes,
                                onValueChange = { onUpdateSlide(activeSlide.copy(speakerNotes = it)) },
                                label = { Text(if (isFa) "یادداشت سخنران / نکات تدریس" else "Speaker & Teaching Notes") },
                                shape = RoundedCornerShape(12.dp),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = activeSlide.sourcePageRef,
                                    onValueChange = { onUpdateSlide(activeSlide.copy(sourcePageRef = it)) },
                                    label = { Text(strings.sourcePagePrefix) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(0.35f)
                                )
                                OutlinedTextField(
                                    value = activeSlide.imageCaption,
                                    onValueChange = { onUpdateSlide(activeSlide.copy(imageCaption = it)) },
                                    label = { Text(strings.editSlideCaption) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(0.65f)
                                )
                            }
                        } else {
                            Text(strings.slideLayoutLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SlideLayoutType.entries.forEach { layout ->
                                    FilterChip(
                                        selected = activeSlide.layoutType == layout,
                                        onClick = { onUpdateSlide(activeSlide.copy(layoutType = layout)) },
                                        label = { Text(if (isFa) layout.titleFa else layout.titleEn) }
                                    )
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                var sliderScale by remember(activeSlide.id, activeSlide.textScale) {
                                    mutableFloatStateOf(activeSlide.textScale)
                                }
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "${strings.textScaleLabel}: ${(sliderScale * 100).toInt()}%",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Slider(
                                        value = sliderScale,
                                        onValueChange = { sliderScale = it },
                                        onValueChangeFinished = {
                                            if (sliderScale != activeSlide.textScale) {
                                                onUpdateSlide(activeSlide.copy(textScale = sliderScale))
                                            }
                                        },
                                        valueRange = 0.8f..1.25f
                                    )
                                }
                            }

                            Text(
                                text = if (isFa) "رنگ تاکیدی اسلاید" else "Slide Accent Swatch",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val swatches = listOf("#1B3C2B", "#2D5A43", "#0F4C5C", "#8E6E24", "#5C2D2D")
                                swatches.forEach { hex ->
                                    val selected = activeSlide.customAccentHex == hex
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable { onUpdateSlide(activeSlide.copy(customAccentHex = hex)) }
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(parseHexColor(hex))
                                                .border(
                                                    width = if (selected) 3.dp else 1.dp,
                                                    color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                }
                            }

                            if (!activeSlide.imagePath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { onUpdateSlide(activeSlide.copy(imagePath = null, imageWarning = null)) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isFa) "حذف تصویر از این اسلاید" else "Remove Visual from Slide")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRegenDialog) {
        var instruction by remember(activeSlide.id, showRegenDialog) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRegenDialog = false },
            title = { Text(strings.regenerateSlideAction) },
            text = {
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text(if (isFa) "دستور اختیاری برای اصلاح اسلاید" else "Optional refinement instruction") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRegenDialog = false
                    onRegenerateSlide(safeIndex, instruction)
                }) {
                    Text(strings.regenerateSlideAction)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegenDialog = false }) { Text(strings.closeLabel) }
            }
        )
    }

    if (showIllustrationDialog) {
        var prompt by remember(activeSlide.id, showIllustrationDialog) {
            mutableStateOf(activeSlide.imagePrompt.ifBlank { "${activeSlide.title} scientific educational diagram" })
        }
        AlertDialog(
            onDismissRequest = { showIllustrationDialog = false },
            title = { Text(strings.generateIllustrationAction) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text(if (isFa) "شرح تصویر یا دیاگرام علمی (انگلیسی بهتر است)" else "Diagram / Illustration prompt") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(strings.aiImageDisclaimer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showIllustrationDialog = false
                    onGenerateIllustration(safeIndex, prompt)
                }) {
                    Text(strings.generateIllustrationAction)
                }
            },
            dismissButton = {
                TextButton(onClick = { showIllustrationDialog = false }) { Text(strings.closeLabel) }
            }
        )
    }

    if (showCompareDialog) {
        BeforeAfterImageDialog(
            originalPath = activeSlide.originalImagePath,
            improvedPath = activeSlide.imagePath,
            caption = activeSlide.imageCaption,
            isAiGenerated = activeSlide.isAiGeneratedImage,
            onUseOriginal = { onUseOriginalImage(safeIndex) },
            onDismiss = { showCompareDialog = false }
        )
    }
}

@Composable
private fun StudioInspectorTab(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
