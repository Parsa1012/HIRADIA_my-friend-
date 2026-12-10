package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.localization.LocalAppStrings
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.IssueSeverity
import com.example.processing.DocumentProcessor
import com.example.ui.theme.ScientificError
import com.example.ui.theme.ScientificErrorBg
import com.example.ui.theme.ScientificSuccess
import com.example.ui.theme.ScientificWarning
import com.example.ui.theme.ScientificWarningBg

@Composable
fun QualityAndExportScreen(
    project: HiradiaProject,
    exportHistory: List<ExportRecord>,
    documentProcessor: DocumentProcessor,
    onRunQualityControl: () -> Unit,
    onJumpToSlide: (Int) -> Unit,
    onExportPptx: () -> Unit,
    onExportPresentationPdf: () -> Unit,
    onExportStudyNotesPdf: () -> Unit,
    onSaveRecordToDevice: (ExportRecord) -> Unit,
    onShareRecord: (ExportRecord) -> Unit,
    onDeleteExportRecord: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val qc = project.qcReport

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Quality Control Header & Button
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FactCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.qualityControlTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = strings.qcDisclaimer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onRunQualityControl,
                            enabled = project.slides.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("run_qc_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.runQualityControlBtn)
                        }
                    }
                }
            }

            if (qc != null) {
                item {
                    val criticalCount = qc.issues.count { it.severity == IssueSeverity.CRITICAL }
                    val warnCount = qc.issues.count { it.severity == IssueSeverity.WARNING }
                    val sugCount = qc.issues.count { it.severity == IssueSeverity.SUGGESTION }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SeverityCounterChip(strings.criticalLabel, criticalCount, ScientificError, Modifier.weight(1f))
                        SeverityCounterChip(strings.warningLabel, warnCount, ScientificWarning, Modifier.weight(1f))
                        SeverityCounterChip(strings.suggestionLabel, sugCount, ScientificSuccess, Modifier.weight(1f))
                    }
                }

                if (qc.summary.isNotBlank()) {
                    item {
                        Text(qc.summary, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                items(qc.issues, key = { it.id }) { issue ->
                    val bg = when (issue.severity) {
                        IssueSeverity.CRITICAL -> ScientificErrorBg
                        IssueSeverity.WARNING -> ScientificWarningBg
                        IssueSeverity.SUGGESTION -> MaterialTheme.colorScheme.surface
                    }
                    val accent = when (issue.severity) {
                        IssueSeverity.CRITICAL -> ScientificError
                        IssueSeverity.WARNING -> ScientificWarning
                        IssueSeverity.SUGGESTION -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${issue.category} • Slide ${issue.slideIndex + 1}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = accent
                                )
                                TextButton(onClick = { onJumpToSlide(issue.slideIndex) }) {
                                    Text("Slide ${issue.slideIndex + 1}")
                                }
                            }
                            Text(issue.message, style = MaterialTheme.typography.bodySmall)
                            if (issue.recommendation.isNotBlank()) {
                                Text(
                                    text = issue.recommendation,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Export Actions
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onExportPptx,
                            enabled = project.slides.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("export_pptx_button")
                        ) {
                            Icon(Icons.Rounded.Slideshow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.exportPptxBtn)
                        }
                        FilledTonalButton(
                            onClick = onExportPresentationPdf,
                            enabled = project.slides.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("export_slides_pdf_button")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.exportPresentationPdfBtn)
                        }
                        OutlinedButton(
                            onClick = onExportStudyNotesPdf,
                            enabled = project.slides.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("export_notes_pdf_button")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.exportStudyNotesPdfBtn)
                        }
                    }
                }
            }

            // Export History
            item {
                Text(strings.exportHistoryTitle, style = MaterialTheme.typography.titleLarge)
            }

            if (exportHistory.isEmpty()) {
                item {
                    Text(
                        text = strings.noExportsYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(exportHistory, key = { it.id }) { rec ->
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
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = rec.formatLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${rec.projectTitle} • ${documentProcessor.formatSize(rec.fileSizeBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteExportRecord(rec.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteLabel, tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { onSaveRecordToDevice(rec) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_export_${rec.id}")
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.saveToDeviceBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onShareRecord(rec) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_export_${rec.id}")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.shareFileBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeverityCounterChip(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}
