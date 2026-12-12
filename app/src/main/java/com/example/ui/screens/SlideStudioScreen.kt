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
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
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

    if (slides.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(strings.slideStudioTitle, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (project.outline == null) strings.noProjectsSubtitle else strings.editOutlineHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onGenerateDeck,
                        enabled = project.outline != null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("studio_generate_deck_button")
                    ) {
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
            modifier = Modifier.widthIn(max = 820.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (failedSlideSectionCount > 0) {
                item {
                    Surface(
                        color = com.example.ui.theme.ScientificWarningBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, com.example.ui.theme.ScientificWarning.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isFa) "$failedSlideSectionCount بخش در تولید اخیر کامل نشد" else "$failedSlideSectionCount section(s) failed in last run",
                                style = MaterialTheme.typography.bodySmall,
                                color = com.example.ui.theme.ScientificWarning,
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

            // Toolbar: Undo, Redo, Add, Move, Delete
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(48.dp).testTag("undo_button")) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = strings.undoAction)
                        }
                        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(48.dp).testTag("redo_button")) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onAddSlide,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("add_slide_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.addSlideAction)
                        }
                        IconButton(
                            onClick = { onDeleteSlide(safeIndex) },
                            enabled = slides.size > 1,
                            modifier = Modifier.size(48.dp).testTag("delete_slide_button")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteLabel, tint = MaterialTheme.colorScheme.error)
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

            // Slide Strip
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(slides, key = { _, s -> s.id }) { idx, sl ->
                        val selected = idx == safeIndex
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .width(142.dp)
                                .clickable { onSelectSlide(idx) }
                                .testTag("slide_thumb_$idx")
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${idx + 1}. ${sl.title.ifBlank { "Slide" }}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // AI Slide & Image Engine Actions
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { showRegenDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("regenerate_slide_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.regenerateSlideAction)
                            }
                            Button(
                                onClick = { showIllustrationDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("generate_illustration_button")
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.generateIllustrationAction)
                            }
                            if (!activeSlide.originalImagePath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { onEnhanceDiagram(safeIndex) },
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

            // Slide Content & Style Editor
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = activeSlide.title,
                            onValueChange = { onUpdateSlide(activeSlide.copy(title = it)) },
                            label = { Text(strings.editSlideTitle) },
                            modifier = Modifier.fillMaxWidth().testTag("edit_slide_title_input")
                        )
                        OutlinedTextField(
                            value = activeSlide.subtitle,
                            onValueChange = { onUpdateSlide(activeSlide.copy(subtitle = it)) },
                            label = { Text(strings.editSlideSubtitle) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = activeSlide.bodyParagraph,
                            onValueChange = { onUpdateSlide(activeSlide.copy(bodyParagraph = it)) },
                            label = { Text(strings.editSlideParagraph) },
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
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = activeSlide.sourcePageRef,
                                onValueChange = { onUpdateSlide(activeSlide.copy(sourcePageRef = it)) },
                                label = { Text(strings.sourcePagePrefix) },
                                singleLine = true,
                                modifier = Modifier.weight(0.35f)
                            )
                            OutlinedTextField(
                                value = activeSlide.imageCaption,
                                onValueChange = { onUpdateSlide(activeSlide.copy(imageCaption = it)) },
                                label = { Text(strings.editSlideCaption) },
                                modifier = Modifier.weight(0.65f)
                            )
                        }

                        Text(strings.slideLayoutLabel, style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SlideLayoutType.entries.forEach { layout ->
                                FilterChip(
                                    selected = activeSlide.layoutType == layout,
                                    onClick = { onUpdateSlide(activeSlide.copy(layoutType = layout)) },
                                    label = { Text(if (isFa) layout.titleFa else layout.titleEn) }
                                )
                            }
                        }

                        Text("${strings.textScaleLabel}: ${(activeSlide.textScale * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = activeSlide.textScale,
                            onValueChange = { onUpdateSlide(activeSlide.copy(textScale = it)) },
                            valueRange = 0.8f..1.25f
                        )

                        // Accent color swatches
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val swatches = listOf("#1B3C2B", "#2D5A43", "#0F4C5C", "#8E6E24", "#5C2D2D")
                            swatches.forEach { hex ->
                                val selected = activeSlide.customAccentHex == hex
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
                                        .clickable { onUpdateSlide(activeSlide.copy(customAccentHex = hex)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRegenDialog) {
        var instruction by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRegenDialog = false },
            title = { Text(strings.regenerateSlideAction) },
            text = {
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Optional refinement instruction") },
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
        var prompt by remember {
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
                        label = { Text("Diagram / Illustration prompt") },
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
