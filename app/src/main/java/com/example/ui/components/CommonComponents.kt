package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.BidiUtils
import com.example.model.DeckLanguage
import com.example.model.HiradiaProject
import com.example.model.ImageSourceType
import com.example.model.PdfCompressionLevel
import com.example.model.PdfDocumentLayoutMode
import com.example.model.PdfSectionItem
import com.example.model.PdfSectionLayout
import com.example.model.PipelineLiveState
import com.example.model.PipelineStage
import com.example.model.PresentationStyle
import com.example.model.StudyProfile
import com.example.ui.state.TaskUiState
import com.example.ui.theme.AntiqueGold
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun TaskStatusBanner(
    taskState: TaskUiState,
    suppressRunningBanner: Boolean = false,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current

    // Automatically dismiss non-error popups so they never linger or overlap content
    LaunchedEffect(taskState) {
        if (taskState is TaskUiState.Success) {
            delay(1_800L)
            onDismiss()
        } else if (taskState is TaskUiState.Running && (taskState.progress ?: 0f) >= 0.999f) {
            delay(850L)
            onDismiss()
        }
    }

    val isVisible = when (taskState) {
        is TaskUiState.Idle -> false
        is TaskUiState.Running -> !suppressRunningBanner
        is TaskUiState.Success, is TaskUiState.Error -> true
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier.animateContentSize()
    ) {
        when (taskState) {
            is TaskUiState.Running -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = taskState.message,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = onCancel,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_task_button")
                            ) {
                                Icon(Icons.Rounded.Cancel, contentDescription = strings.cancelOperation, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.cancelOperation)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (taskState.progress != null) {
                            LinearProgressIndicator(
                                progress = { taskState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().clip(CircleShape)
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
                        }
                    }
                }
            }
            is TaskUiState.Success -> {
                Surface(
                    color = ScientificSuccess.copy(alpha = 0.13f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ScientificSuccess.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ScientificSuccess)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = taskState.message,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = strings.closeLabel)
                        }
                    }
                }
            }
            is TaskUiState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = taskState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = strings.closeLabel,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
            TaskUiState.Idle -> Unit
        }
    }
}

@Composable
fun PdfSectionCanvasPreview(
    section: PdfSectionItem,
    sectionNumber: Int,
    totalSections: Int,
    presentationStyle: PresentationStyle,
    deckLanguage: DeckLanguage,
    includePageNumbers: Boolean,
    modifier: Modifier = Modifier
) {
    val isCover = section.layoutType == PdfSectionLayout.TITLE_COVER
    val bg = parseHexColor(if (isCover) presentationStyle.primaryHex else presentationStyle.bgHex)
    val titleColor = parseHexColor(if (isCover) "#FFFFFF" else (section.customAccentHex ?: presentationStyle.primaryHex))
    val textColor = parseHexColor(if (isCover) "#F6F2E9" else presentationStyle.textHex)
    val accentColor = parseHexColor(presentationStyle.accentHex)
    val docDir = if (deckLanguage == DeckLanguage.ENGLISH) LayoutDirection.Ltr else LayoutDirection.Rtl

    CompositionLocalProvider(LocalLayoutDirection provides docDir) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.55f)),
            shadowElevation = 6.dp,
            modifier = modifier.fillMaxWidth().aspectRatio(595f / 720f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top A4 editorial band
                Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(accentColor))

                Column(
                    modifier = Modifier.fillMaxSize().padding(15.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (isCover) {
                        Spacer(modifier = Modifier.weight(0.25f))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = accentColor.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "HIRADIA • ACADEMIC PDF",
                                    color = accentColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = section.title.ifBlank { "Untitled Section" },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                lineHeight = 25.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (section.subtitle.isNotBlank()) {
                                Text(
                                    text = section.subtitle,
                                    color = accentColor,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (section.bodyParagraph.isNotBlank()) {
                                Text(
                                    text = section.bodyParagraph,
                                    color = textColor.copy(alpha = 0.9f),
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(modifier = Modifier.width(68.dp).height(2.dp).background(accentColor))
                        }
                        Spacer(modifier = Modifier.weight(0.45f))
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "HIRADIA ACADEMIC PDF • ${section.layoutType.titleEn}",
                                    color = accentColor,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = titleColor.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "#$sectionNumber",
                                        color = titleColor,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = section.title.ifBlank { "Untitled Section" },
                                color = titleColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = (14.6f * section.textScale).sp,
                                lineHeight = (19f * section.textScale).sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (section.subtitle.isNotBlank()) {
                                Text(
                                    text = section.subtitle,
                                    color = accentColor,
                                    fontSize = (10.2f * section.textScale).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(modifier = Modifier.fillMaxWidth().height(1.6.dp).background(accentColor.copy(alpha = 0.7f)))
                        }

                        val activeImg = section.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
                            ?: section.originalImagePath?.takeIf { it.isNotBlank() && File(it).exists() }

                        Column(
                            modifier = Modifier.weight(1f).padding(vertical = 7.dp).clipToBounds(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (section.bodyParagraph.isNotBlank()) {
                                Text(
                                    text = section.bodyParagraph,
                                    color = textColor,
                                    fontSize = (9.8f * section.textScale).sp,
                                    lineHeight = (13.4f * section.textScale).sp,
                                    maxLines = if (activeImg != null) 3 else 5,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (activeImg != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(112.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                ) {
                                    AsyncImage(
                                        model = File(activeImg),
                                        contentDescription = section.imageCaption.ifBlank { section.title },
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                    val badgeTag = when (section.imageSourceType) {
                                        ImageSourceType.WEB_FETCHED -> "WEB"
                                        ImageSourceType.AI_GENERATED -> "AI"
                                        ImageSourceType.SCIENTIFIC_SCHEMATIC -> "SVG"
                                        ImageSourceType.SOURCE_DOC -> "DOC"
                                        ImageSourceType.NONE -> if (section.isAiGeneratedImage) "AI" else "FIG"
                                    }
                                    Surface(
                                        color = if (section.imageSourceType == ImageSourceType.WEB_FETCHED) {
                                            Color(0xFF0F4C5C)
                                        } else titleColor.copy(alpha = 0.88f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        ) {
                                            if (section.imageSourceType == ImageSourceType.WEB_FETCHED) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Public,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(9.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                            }
                                            Text(
                                                text = badgeTag,
                                                color = Color.White,
                                                fontSize = 7.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                if (section.imageCaption.isNotBlank() || section.imageAttribution.isNotBlank()) {
                                    val capLine = buildString {
                                        if (section.imageCaption.isNotBlank()) append(section.imageCaption)
                                        if (section.imageAttribution.isNotBlank()) {
                                            if (isNotEmpty()) append(" • ")
                                            append(section.imageAttribution)
                                        }
                                    }
                                    Text(
                                        text = capLine,
                                        color = accentColor,
                                        fontSize = 7.8.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            section.bullets.take(if (activeImg != null) 3 else 5).forEach { b ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 5.dp)
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(accentColor)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = b,
                                        color = textColor,
                                        fontSize = (9.3f * section.textScale).sp,
                                        lineHeight = (12.5f * section.textScale).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            section.processSteps.take(3).forEachIndexed { idx, step ->
                                Surface(
                                    color = titleColor.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${idx + 1}. $step",
                                        color = titleColor,
                                        fontSize = (8.8f * section.textScale).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (section.formulas.isNotEmpty()) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        section.formulas.take(2).forEach { formula ->
                                            val cleanFormula = formula.trim()
                                            if (cleanFormula.isNotEmpty()) {
                                                Surface(
                                                    color = accentColor.copy(alpha = 0.14f),
                                                    border = BorderStroke(0.6.dp, accentColor.copy(alpha = 0.45f)),
                                                    shape = RoundedCornerShape(6.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        text = cleanFormula,
                                                        color = titleColor,
                                                        fontSize = (8.7f * section.textScale).sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (section.tableHeaders.isNotEmpty()) {
                                Surface(
                                    color = titleColor.copy(alpha = 0.07f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.6.dp, accentColor.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(titleColor.copy(alpha = 0.88f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        ) {
                                            section.tableHeaders.take(3).forEach { hdr ->
                                                Text(
                                                    text = hdr,
                                                    color = Color.White,
                                                    fontSize = 7.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        section.tableRows.take(2).forEach { r ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            ) {
                                                r.take(3).forEach { cell ->
                                                    Text(
                                                        text = cell,
                                                        color = textColor,
                                                        fontSize = 7.5.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (section.studyNotes.isNotBlank()) {
                                Surface(
                                    color = accentColor.copy(alpha = 0.13f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = section.studyNotes,
                                        color = titleColor,
                                        fontSize = 8.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = buildString {
                                append("HIRADIA PDF")
                                if (section.sourcePageRef.isNotBlank()) append(" • ${section.sourcePageRef}")
                                when (section.imageSourceType) {
                                    ImageSourceType.WEB_FETCHED -> append(" • Web Figure")
                                    ImageSourceType.AI_GENERATED -> append(" • AI Visual")
                                    ImageSourceType.SCIENTIFIC_SCHEMATIC -> append(" • Schematic")
                                    ImageSourceType.SOURCE_DOC -> append(" • Source Doc")
                                    ImageSourceType.NONE -> Unit
                                }
                            },
                            color = accentColor,
                            fontSize = 8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (includePageNumbers) {
                            Text(
                                text = "$sectionNumber / $totalSections",
                                color = accentColor,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BeforeAfterImageDialog(
    originalPath: String?,
    improvedPath: String?,
    caption: String,
    isAiGenerated: Boolean,
    onUseOriginal: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var sliderFraction by remember { mutableFloatStateOf(0.5f) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.compareImagesAction,
                        style = MaterialTheme.typography.titleMedium
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.closeLabel)
                    }
                }

                if (!originalPath.isNullOrBlank() && !improvedPath.isNullOrBlank()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.originalImageLabel, style = MaterialTheme.typography.labelMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            AsyncImage(
                                model = File(originalPath),
                                contentDescription = strings.originalImageLabel,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.improvedImageLabel, style = MaterialTheme.typography.labelMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            AsyncImage(
                                model = File(improvedPath),
                                contentDescription = strings.improvedImageLabel,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clipToBounds()
                            .background(Color.White)
                    ) {
                        AsyncImage(
                            model = File(originalPath),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        AsyncImage(
                            model = File(improvedPath),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            alpha = sliderFraction,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Slider(
                        value = sliderFraction,
                        onValueChange = { sliderFraction = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val active = improvedPath ?: originalPath
                    if (!active.isNullOrBlank()) {
                        AsyncImage(
                            model = File(active),
                            contentDescription = caption,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                        )
                    }
                }

                if (caption.isNotBlank()) {
                    Text(text = caption, style = MaterialTheme.typography.bodySmall)
                }

                if (isAiGenerated) {
                    Surface(
                        color = ScientificWarning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ScientificWarning)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = strings.aiImageDisclaimer,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScientificWarning
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!originalPath.isNullOrBlank() && originalPath != improvedPath) {
                        TextButton(onClick = {
                            onUseOriginal()
                            onDismiss()
                        }) {
                            Text(strings.originalImageLabel)
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text(strings.closeLabel)
                    }
                }
            }
        }
    }
}

fun parseHexColor(hex: String): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    AntiqueGold
}

@Composable
fun StudyProfileSelectorCard(
    activeProfile: StudyProfile?,
    uiLanguage: UiLanguage,
    onSelectProfile: (StudyProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(
                    text = strings.studyProfilesTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyProfile.entries.forEach { profile ->
                    val selected = activeProfile == profile
                    val icon = when (profile) {
                        StudyProfile.FAST_EXAM_CRAM -> Icons.Rounded.Bolt
                        StudyProfile.DEEP_LECTURE_NOTES -> Icons.Rounded.AutoStories
                        StudyProfile.VISUAL_DIAGRAM_SHEET -> Icons.Rounded.Image
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectProfile(profile) }
                            .testTag("study_profile_${profile.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isFa) profile.titleFa else profile.titleEn,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = BidiUtils.isolateLtr(profile.recommendedModel),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (isFa) profile.subtitleFa else profile.subtitleEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PipelineStageStepperCard(
    pipelineState: PipelineLiveState,
    uiLanguage: UiLanguage,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    val pct = (pipelineState.overallProgress * 100).toInt().coerceIn(0, 100)
    val shouldShow = pipelineState.isActive && !(pct >= 100 && !pipelineState.isPaused)

    AnimatedVisibility(
        visible = shouldShow,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        val orderedStages = listOf(
            PipelineStage.EXTRACTING_OUTLINE to strings.stageExtractOutline,
            PipelineStage.GENERATING_SECTIONS to strings.stageGenerateSections,
            PipelineStage.FETCHING_DIAGRAMS to strings.stageFetchDiagrams,
            PipelineStage.BUILDING_PDF to strings.stageBuildPdf
        )
        val activeIdx = orderedStages.indexOfFirst { it.first == pipelineState.stage }.coerceAtLeast(0)

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("pipeline_stage_stepper_card")
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = pipelineState.headline.ifBlank { orderedStages[activeIdx].second },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val countText = if (pipelineState.totalUnits > 0) {
                            "${pipelineState.currentUnit}/${pipelineState.totalUnits}"
                        } else ""
                        val etaText = pipelineState.estimatedRemainingSec?.takeIf { it > 0 && !pipelineState.isPaused }?.let { sec ->
                            if (isFa) " • ~${sec}ث باقی‌مانده" else " • ~${sec}s left"
                        }.orEmpty()
                        val detailText = pipelineState.detail.takeIf { it.isNotBlank() }?.let {
                            " • ${BidiUtils.formatMixedForRtl(it)}"
                        }.orEmpty()
                        Text(
                            text = "$pct%${if (countText.isNotEmpty()) " • $countText" else ""}$etaText$detailText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (pipelineState.isPaused && onResume != null) {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.size(48.dp).testTag("pipeline_resume_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = strings.resumeOperation, tint = ScientificSuccess)
                            }
                        } else if (!pipelineState.isPaused && onPause != null) {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier.size(48.dp).testTag("pipeline_pause_button")
                            ) {
                                Icon(Icons.Rounded.Pause, contentDescription = strings.pauseOperation, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_cancel_button")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.cancelOperation, color = MaterialTheme.colorScheme.error, maxLines = 1)
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { pipelineState.overallProgress.coerceIn(0.03f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(CircleShape)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    orderedStages.forEachIndexed { idx, (_, label) ->
                        val isDone = idx < activeIdx || pipelineState.stage == PipelineStage.COMPLETED
                        val isCurrent = idx == activeIdx
                        val chipBg = when {
                            isCurrent -> MaterialTheme.colorScheme.primary
                            isDone -> ScientificSuccess.copy(alpha = 0.18f)
                            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        }
                        val chipFg = when {
                            isCurrent -> MaterialTheme.colorScheme.onPrimary
                            isDone -> ScientificSuccess
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = chipBg,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isDone) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = chipFg, modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                }
                                Text(
                                    text = "${idx + 1}. $label",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = chipFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePdfDensityPreviewCard(
    project: HiradiaProject,
    uiLanguage: UiLanguage,
    onChangeLayout: (PdfDocumentLayoutMode) -> Unit,
    onChangeTheme: (PresentationStyle) -> Unit,
    onChangeCompression: (PdfCompressionLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isFa = uiLanguage == UiLanguage.FA
    val settings = project.settings
    val style = settings.presentationStyle
    val layoutMode = settings.pdfLayoutMode
    val compression = settings.pdfCompressionLevel

    val sectionCount = project.sections.size.coerceAtLeast(project.outline?.sections?.count { it.included } ?: 4)
    val estPages = when (layoutMode) {
        PdfDocumentLayoutMode.COMPACT_EXAM_NOTES -> (sectionCount * 0.65f).toInt().coerceAtLeast(1) + 1
        PdfDocumentLayoutMode.ILLUSTRATED_REPORT -> sectionCount + 2
        PdfDocumentLayoutMode.EDITORIAL_HANDBOOK -> sectionCount + 2
    }
    val estKb = estPages * (compression.targetMaxKbPerPage.coerceAtMost(240))

    val sampleSection = project.sections.firstOrNull() ?: PdfSectionItem(
        id = "preview_sample",
        title = project.title.ifBlank { if (isFa) "مرور ساختار و متابولیسم سلولی" else "Cellular Structure & Bioenergetics" },
        subtitle = if (isFa) "پیش‌نمایش زنده تراکم صفحه و رنگ‌بندی A4" else "Live A4 page density & palette preview",
        bodyParagraph = if (isFa) "فرآیند تبدیل انرژی در میتوکندری و کلروپلاست بر پایه گرادیان پروتون غشایی و سنتز آنزیمی ATP استوار است."
        else "Cellular bioenergetics depends on transmembrane proton gradients coupled to ATP synthase catalysis.",
        bullets = if (isFa) listOf(
            "واکنش‌های نوری در تیلاکوئید و چرخه کالوین در استروما",
            "نسبت بازده ATP و کنترل آلوستریک آنزیم‌ها"
        ) else listOf(
            "Thylakoid photophosphorylation & stromal carbon fixation",
            "Chemiosmotic coupling and allosteric enzyme control"
        ),
        formulas = listOf("ATP + H₂O → ADP + Pi  (ΔG°′ = −30.5 kJ/mol)"),
        studyNotes = if (isFa) "نکته کلیدی: تغییر تم یا فشرده‌سازی بدون فراخوانی مجدد AI اعمال می‌شود."
        else "Tip: Theme & compression switch locally in seconds.",
        sourcePageRef = "p. 1–3"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("live_pdf_preview_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = strings.livePreviewTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = BidiUtils.isolateLtr("~$estPages p • ~${estKb}KB"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Interactive Layout Density Tabs
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PdfDocumentLayoutMode.entries.forEach { mode ->
                    FilterChip(
                        selected = layoutMode == mode,
                        onClick = { onChangeLayout(mode) },
                        label = {
                            Text(
                                text = if (isFa) mode.titleFa else mode.titleEn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("preview_layout_${mode.name.lowercase()}")
                    )
                }
            }

            // Compact Live A4 Page Miniature
            val docDir = if (settings.deckLanguage == DeckLanguage.ENGLISH) LayoutDirection.Ltr else LayoutDirection.Rtl
            val pageBg = parseHexColor(style.bgHex)
            val pagePrimary = parseHexColor(style.primaryHex)
            val pageAccent = parseHexColor(style.accentHex)
            val pageText = parseHexColor(style.textHex)

            CompositionLocalProvider(LocalLayoutDirection provides docDir) {
                Surface(
                    color = pageBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.2.dp, pageAccent.copy(alpha = 0.65f)),
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(pageAccent))
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = sampleSection.title,
                                    color = pagePrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (layoutMode == PdfDocumentLayoutMode.COMPACT_EXAM_NOTES) 12.sp else 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(color = pageAccent.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        text = BidiUtils.isolateLtr(layoutMode.name.take(7)),
                                        color = pagePrimary,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (layoutMode == PdfDocumentLayoutMode.ILLUSTRATED_REPORT) {
                                Surface(
                                    color = pagePrimary.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(0.8.dp, pageAccent.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth().height(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.Image, contentDescription = null, tint = pagePrimary, modifier = Modifier.size(18.dp))
                                            Text(
                                                text = if (isFa) "جایگاه تصویر علمی و دیاگرام" else "Prominent Web / AI Figure Block",
                                                color = pagePrimary,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                            if (layoutMode != PdfDocumentLayoutMode.COMPACT_EXAM_NOTES && sampleSection.bodyParagraph.isNotBlank()) {
                                Text(
                                    text = sampleSection.bodyParagraph,
                                    color = pageText,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val bulletLimit = if (layoutMode == PdfDocumentLayoutMode.COMPACT_EXAM_NOTES) 2 else 1
                            sampleSection.bullets.take(bulletLimit).forEach { b ->
                                Text(
                                    text = "• $b",
                                    color = pageText,
                                    fontSize = if (layoutMode == PdfDocumentLayoutMode.COMPACT_EXAM_NOTES) 9.5.sp else 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (sampleSection.formulas.isNotEmpty()) {
                                Surface(
                                    color = pagePrimary.copy(alpha = 0.07f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = BidiUtils.isolateLtr(sampleSection.formulas.first()),
                                        color = pagePrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Quick Color Theme Swatches & Compression Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.presentationThemeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    PresentationStyle.entries.forEach { presetStyle ->
                        val selected = style == presetStyle
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onChangeTheme(presetStyle) }
                                .testTag("quick_theme_${presetStyle.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColor(presetStyle.primaryHex))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) parseHexColor(presetStyle.accentHex) else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PdfCompressionLevel.entries.forEach { level ->
                    FilterChip(
                        selected = compression == level,
                        onClick = { onChangeCompression(level) },
                        label = {
                            Text(
                                text = if (isFa) level.titleFa else level.titleEn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("quick_comp_${level.name.lowercase()}")
                    )
                }
            }
        }
    }
}
