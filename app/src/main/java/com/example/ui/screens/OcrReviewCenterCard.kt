package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ai.ExtractedExamOutput
import com.example.data.model.QuestionDraft
import com.example.data.model.UiState
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.OcrProgressState

@Composable
fun OcrReviewCenterCard(
    ocrBitmaps: List<Bitmap>,
    ocrState: UiState<ExtractedExamOutput>?,
    ocrProgress: OcrProgressState,
    drafts: List<QuestionDraft>,
    rawOcrText: String,
    showRawOcr: Boolean,
    isPolishingWithAi: Boolean,
    denseMode: Boolean,
    canRetry: Boolean,
    onToggleRawOcr: () -> Unit,
    onCancelOcr: () -> Unit,
    onRetryDenseMode: () -> Unit,
    onPolishWithAi: () -> Unit
) {
    var inspectedPageIdx by remember { mutableIntStateOf(-1) }

    val ocrDrafts = drafts.filter { it.origin == "ocr" || it.sourcePage > 0 }
    val avgConfidence = when {
        ocrDrafts.isNotEmpty() -> ocrDrafts.map { it.ocrConfidence }.average().toFloat()
        ocrState is UiState.Success -> ocrState.data.averageConfidence
        else -> ocrProgress.averageConfidence
    }.coerceIn(0f, 1f)
    val confPct = (avgConfidence * 100).toInt()
    val engineText = when {
        ocrState is UiState.Success && ocrState.data.engineUsed.isNotBlank() -> ocrState.data.engineUsed
        ocrProgress.engineLabel.isNotBlank() -> ocrProgress.engineLabel
        else -> "ML Kit (On-Device)"
    }

    ObsidianCardContainer(highlighted = true) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = SkyBluePrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "OCR Review Center",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (rawOcrText.isNotBlank()) {
                    TextButton(
                        onClick = onToggleRawOcr,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (showRawOcr) "Hide OCR" else "OCR Output")
                    }
                }
            }

            // Engine & Confidence Status Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBadge(
                    text = "$engineText • Unlimited",
                    color = SkyBlueBright,
                    containerColor = SkyBlueMuted
                )
                if (ocrDrafts.isNotEmpty() || ocrProgress.extractedCount > 0) {
                    val isHighConf = confPct >= 80
                    StatusBadge(
                        text = "$confPct% Confidence",
                        color = if (isHighConf) EmeraldPass else AmberWarn,
                        containerColor = if (isHighConf) EmeraldContainer else AmberContainer
                    )
                }
                if (ocrProgress.totalPages > 0) {
                    StatusBadge(
                        text = "${ocrProgress.currentPage}/${ocrProgress.totalPages} Pages • ${drafts.size} Qs",
                        color = TextPrimary,
                        containerColor = ObsidianCard
                    )
                }
            }

            // Page Thumbnails Strip (Tap any thumbnail to inspect zoomed page)
            if (ocrBitmaps.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ocrBitmaps.forEachIndexed { idx, bmp ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { inspectedPageIdx = idx }
                        ) {
                            Box {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Inspect uploaded page ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(92.dp, 120.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ObsidianBlack.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ZoomIn,
                                        contentDescription = "Zoom page ${idx + 1}",
                                        tint = SkyBlueBright,
                                        modifier = Modifier
                                            .padding(3.dp)
                                            .size(14.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Page ${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }

            if (ocrProgress.isScanning) {
                if (ocrProgress.totalPages > 0) {
                    val fraction = (ocrProgress.currentPage.toFloat() / ocrProgress.totalPages.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = SkyBluePrimary,
                        trackColor = ObsidianBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = SkyBluePrimary,
                        trackColor = ObsidianBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (ocrProgress.totalChunks > 0) {
                            Text(
                                text = "Chunk ${ocrProgress.currentChunk}/${ocrProgress.totalChunks} • Page ${ocrProgress.currentPage}/${ocrProgress.totalPages}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = ocrProgress.stageLabel.ifBlank { "Scanning question paper..." },
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyBlueBright
                        )
                        if (ocrProgress.extractedCount > 0) {
                            Text(
                                text = "${ocrProgress.extractedCount} question(s) detected",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldPass
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onCancelOcr,
                        border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("stop_ocr_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop Scan", tint = RoseAlert, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = RoseAlert)
                    }
                }
            } else when (ocrState) {
                is UiState.Loading -> {
                    LinearProgressIndicator(
                        color = SkyBluePrimary,
                        trackColor = ObsidianBorder,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Running on-device OCR across pages...",
                        style = MaterialTheme.typography.bodySmall,
                        color = SkyBlueBright
                    )
                }
                is UiState.Error -> {
                    Text(ocrState.message, color = RoseAlert, style = MaterialTheme.typography.bodySmall)
                    if (!denseMode && canRetry) {
                        OutlinedButton(
                            onClick = onRetryDenseMode,
                            border = BorderStroke(1.dp, SkyBluePrimary),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Retry in Dense 3-Band Mode", color = SkyBlueBright)
                        }
                    }
                }
                is UiState.Success -> {
                    Text(
                        text = ocrProgress.stageLabel.ifBlank {
                            "Ready: ${drafts.size} question(s) detected. Review below, select Answer Keys, or merge split lines."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldPass
                    )
                }
                null -> Unit
            }

            // Optional On-Demand Gemini Cleanup & Format Action (never blocks offline OCR)
            if (drafts.isNotEmpty() && !ocrProgress.isScanning) {
                OutlinedButton(
                    onClick = onPolishWithAi,
                    enabled = !isPolishingWithAi,
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SkyBlueBright),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("ocr_ai_cleanup_button")
                ) {
                    if (isPolishingWithAi) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = SkyBlueBright,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Polishing OCR Formatting with AI...")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CleaningServices,
                            contentDescription = "AI Cleanup and Format",
                            modifier = Modifier.size(18.dp),
                            tint = SkyBluePrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("AI Cleanup & Format (Optional Gemini Assist)")
                    }
                }
            }

            if (showRawOcr && rawOcrText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianBlack,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = rawOcrText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }

    if (inspectedPageIdx in ocrBitmaps.indices) {
        val pageBmp = ocrBitmaps[inspectedPageIdx]
        Dialog(
            onDismissRequest = { inspectedPageIdx = -1 },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = ObsidianBlack,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Uploaded Page ${inspectedPageIdx + 1} Preview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = { inspectedPageIdx = -1 },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close preview", tint = TextPrimary)
                        }
                    }
                    Image(
                        bitmap = pageBmp.asImageBitmap(),
                        contentDescription = "Full uploaded page ${inspectedPageIdx + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    )
                }
            }
        }
    }
}
