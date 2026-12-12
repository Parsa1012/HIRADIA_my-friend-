package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.model.HiradiaProject
import com.example.model.OutlineSection
import com.example.model.UploadedDocItem
import com.example.processing.DocumentProcessor
import com.example.service.AnalysisLiveStatus
import com.example.ui.components.LiveAnalysisStatusCard
import com.example.ui.theme.ScientificWarning
import com.example.ui.theme.ScientificWarningBg
import java.io.File

@Composable
fun UploadAndOutlineScreen(
    project: HiradiaProject,
    documentProcessor: DocumentProcessor,
    uiLanguage: UiLanguage,
    analysisStatus: AnalysisLiveStatus,
    onProjectTitleChange: (String) -> Unit,
    onPickFiles: () -> Unit,
    onRemoveDoc: (String) -> Unit,
    onAnalyzeDocuments: () -> Unit,
    onPauseAnalysis: () -> Unit = {},
    onResumeAnalysis: () -> Unit = {},
    onCancelAnalysis: () -> Unit,
    onOpenApiKeysSettings: () -> Unit,
    onUpdateSection: (OutlineSection) -> Unit,
    onAddSection: () -> Unit,
    onRemoveSection: (String) -> Unit,
    onGenerateDeck: () -> Unit,
    failedSlideSectionCount: Int = 0,
    onRetryFailedSections: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    var previewDoc by remember { mutableStateOf<UploadedDocItem?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = project.title,
                    onValueChange = onProjectTitleChange,
                    label = { Text(strings.projectTitleLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("project_title_input")
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.extractedDocumentsTitle, style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(
                        onClick = onPickFiles,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("add_more_files_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.pickFilesButton)
                    }
                }
            }

            items(project.documents, key = { it.id }) { doc ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = doc.format.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = doc.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${documentProcessor.formatSize(doc.sizeBytes)} • ${doc.pageCount} page(s) • ${doc.pageImagePaths.size} visual(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { previewDoc = doc }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.Preview, contentDescription = "Preview document")
                            }
                            IconButton(onClick = { onRemoveDoc(doc.id) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteLabel, tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        if (doc.qualityWarning != null) {
                            Surface(
                                color = ScientificWarningBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ScientificWarning, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(doc.qualityWarning, style = MaterialTheme.typography.bodySmall, color = ScientificWarning)
                                }
                            }
                        }

                        if (doc.pageImagePaths.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(doc.pageImagePaths.take(6)) { imgPath ->
                                    AsyncImage(
                                        model = File(imgPath),
                                        contentDescription = doc.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(64.dp, 84.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { previewDoc = doc }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                LiveAnalysisStatusCard(
                    status = analysisStatus,
                    uiLanguage = uiLanguage,
                    onManageKeysClick = onOpenApiKeysSettings,
                    onPauseClick = onPauseAnalysis,
                    onResumeClick = onResumeAnalysis,
                    onCancelClick = onCancelAnalysis
                )
            }

            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = if (analysisStatus.isPausedByUser) onResumeAnalysis else onAnalyzeDocuments,
                        enabled = project.documents.isNotEmpty() && !analysisStatus.isRunning,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("analyze_documents_button")
                    ) {
                        Icon(Icons.Rounded.Science, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (analysisStatus.isPausedByUser) strings.resumeOperation else strings.analyzeDocumentBtn
                        )
                    }
                    if (analysisStatus.isRunning) {
                        FilledTonalButton(
                            onClick = onPauseAnalysis,
                            modifier = Modifier.heightIn(min = 52.dp).testTag("pause_analysis_inline_button")
                        ) {
                            Text(strings.pauseOperation)
                        }
                    }
                    if (analysisStatus.isRunning || analysisStatus.isPausedByUser) {
                        OutlinedButton(
                            onClick = onCancelAnalysis,
                            modifier = Modifier.heightIn(min = 52.dp).testTag("cancel_analysis_inline_button")
                        ) {
                            Text(strings.cancelOperation, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Editable Scientific Outline
            val outline = project.outline
            if (outline != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "${outline.mainSubject} (${outline.detectedDiscipline})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(outline.summary, style = MaterialTheme.typography.bodySmall)
                            if (outline.visualElementsDetected.isNotEmpty()) {
                                Text(
                                    text = "Diagrams/Tables: ${outline.visualElementsDetected.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.outlineSectionTitle, style = MaterialTheme.typography.titleMedium)
                            Text(strings.editOutlineHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = onAddSection,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("add_outline_section_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.addOutlineSection)
                        }
                    }
                }

                items(outline.sections, key = { it.id }) { section ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = section.included,
                                    onCheckedChange = { onUpdateSection(section.copy(included = it)) }
                                )
                                OutlinedTextField(
                                    value = section.title,
                                    onValueChange = { onUpdateSection(section.copy(title = it)) },
                                    label = { Text(strings.editSlideTitle) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onRemoveSection(section.id) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteLabel, tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            if (section.subtitle.isNotBlank()) {
                                Text(
                                    text = section.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = section.pageRef,
                                    onValueChange = { onUpdateSection(section.copy(pageRef = it)) },
                                    label = { Text(strings.sourcePagePrefix) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.35f)
                                )
                                OutlinedTextField(
                                    value = section.keyConcepts.joinToString(", "),
                                    onValueChange = { raw ->
                                        onUpdateSection(section.copy(keyConcepts = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                                    },
                                    label = { Text(if (uiLanguage == UiLanguage.FA) "مفاهیم کلیدی" else "Concepts") },
                                    modifier = Modifier.weight(0.65f)
                                )
                            }
                            if (section.isUncertain) {
                                Surface(
                                    color = ScientificWarningBg,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${strings.uncertainBadge}: ${section.uncertaintyNote}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScientificWarning,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (outline.terminology.isNotEmpty()) {
                    item {
                        Text(strings.keyTermsTitle, style = MaterialTheme.typography.titleMedium)
                    }
                    items(outline.terminology.take(12)) { term ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = listOfNotNull(
                                        term.persian.takeIf { it.isNotBlank() },
                                        term.english.takeIf { it.isNotBlank() }?.let { "($it)" },
                                        term.latin.takeIf { it.isNotBlank() }?.let { "[$it]" }
                                    ).joinToString(" "),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (term.definition.isNotBlank()) {
                                    Text(term.definition, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                if (failedSlideSectionCount > 0) {
                    item {
                        FilledTonalButton(
                            onClick = onRetryFailedSections,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("retry_failed_sections_button")
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ScientificWarning)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${strings.retryFailedSections} ($failedSlideSectionCount)")
                        }
                    }
                }

                item {
                    Button(
                        onClick = onGenerateDeck,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("generate_deck_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.generateDeckBtn)
                    }
                }
            }
        }
    }

    previewDoc?.let { doc ->
        Dialog(onDismissRequest = { previewDoc = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(doc.name, style = MaterialTheme.typography.titleMedium)
                    if (doc.pageImagePaths.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(doc.pageImagePaths) { p ->
                                AsyncImage(
                                    model = File(p),
                                    contentDescription = doc.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(220.dp, 280.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                        }
                    }
                    Text(
                        text = doc.extractedText.take(1200),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 12,
                        overflow = TextOverflow.Ellipsis
                    )
                    Button(onClick = { previewDoc = null }, modifier = Modifier.align(Alignment.End)) {
                        Text(strings.closeLabel)
                    }
                }
            }
        }
    }
}
