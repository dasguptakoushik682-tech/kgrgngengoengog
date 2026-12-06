package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun resolveDroppedIsPdf(mimeType: String?, uriString: String): Boolean {
    val mime = mimeType?.lowercase().orEmpty()
    val path = uriString.lowercase()
    return mime == "application/pdf" || path.endsWith(".pdf") || path.contains(".pdf?")
}

internal fun copyDroppedUriToCache(
    context: Context,
    sourceUri: Uri,
    isPdf: Boolean
): Result<Uri> {
    return try {
        val ext = if (isPdf) "pdf" else "png"
        val outFile = File(context.cacheDir, "dropped_paper_${System.nanoTime()}.$ext")
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: return Result.failure(IllegalStateException("Could not read dropped file stream."))
        input.use { src ->
            outFile.outputStream().use { dst ->
                src.copyTo(dst)
            }
        }
        if (!outFile.exists() || outFile.length() == 0L) {
            return Result.failure(IllegalStateException("Dropped file was empty."))
        }
        Result.success(Uri.fromFile(outFile))
    } catch (e: Exception) {
        Result.failure(e)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuestionPaperDropZone(
    title: String = "Drag & Drop Question Paper(s)",
    subtitle: String = "Drag 1 or unlimited JPG/JPEG/PNG page images or a multi-page PDF directly from your folder — processed locally on device with zero API quota limits.",
    testTag: String = "question_paper_dropzone",
    onFilesReady: (imageUris: List<Uri>, pdfUri: Uri?) -> Unit,
    onError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isDraggingOver by remember { mutableStateOf(false) }

    val imageFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onFilesReady(uris, null)
        }
    }

    val pdfFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onFilesReady(emptyList(), uri)
        }
    }

    val dragTarget = remember(context) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                isDraggingOver = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDraggingOver = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isDraggingOver = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDraggingOver = false
                val nativeEvent = event.toAndroidDragEvent()
                val clip = nativeEvent.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { idx -> clip.getItemAt(idx).uri }
                if (uris.isEmpty()) {
                    onError("Dropped item does not contain a readable file or image.")
                    return false
                }

                val dragPermissions = if (uris.any { it.scheme == "content" }) {
                    (context as? Activity)?.requestDragAndDropPermissions(nativeEvent)
                } else null

                scope.launch {
                    val cachedImages = mutableListOf<Uri>()
                    var cachedPdf: Uri? = null
                    var lastErr: Throwable? = null

                    withContext(Dispatchers.IO) {
                        try {
                            uris.forEach { rawUri ->
                                val mimeType = context.contentResolver.getType(rawUri)
                                    ?: clip.description?.let { desc ->
                                        if (desc.mimeTypeCount > 0) desc.getMimeType(0) else null
                                    }
                                val isPdf = resolveDroppedIsPdf(mimeType, rawUri.toString())
                                copyDroppedUriToCache(context, rawUri, isPdf)
                                    .onSuccess { cached ->
                                        if (isPdf && cachedPdf == null) {
                                            cachedPdf = cached
                                        } else if (!isPdf) {
                                            cachedImages.add(cached)
                                        }
                                    }
                                    .onFailure { err -> lastErr = err }
                            }
                        } finally {
                            runCatching { dragPermissions?.release() }
                        }
                    }

                    if (cachedImages.isEmpty() && cachedPdf == null) {
                        onError(lastErr?.localizedMessage ?: "Failed to read dropped question file.")
                    } else {
                        onFilesReady(cachedImages, cachedPdf)
                    }
                }
                return true
            }
        }
    }

    val containerBg by animateColorAsState(
        targetValue = if (isDraggingOver) SkyBlueMuted.copy(alpha = 0.85f) else ObsidianCard,
        label = "dropzone_bg"
    )
    val dashColor by animateColorAsState(
        targetValue = if (isDraggingOver) SkyBluePrimary else ObsidianBorder,
        label = "dropzone_border"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerBg,
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
            .dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    val mimes = event.mimeTypes()
                    mimes.isEmpty() || mimes.any { m ->
                        val lower = m.lowercase()
                        lower.startsWith("image/") ||
                            lower == "application/pdf" ||
                            lower == "application/octet-stream" ||
                            lower == "*/*"
                    }
                },
                target = dragTarget
            )
            .drawBehind {
                val strokeWidth = if (isDraggingOver) 2.5.dp.toPx() else 1.5.dp.toPx()
                val dash = if (isDraggingOver) null else PathEffect.dashPathEffect(floatArrayOf(16f, 12f), 0f)
                drawRoundRect(
                    color = dashColor,
                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                    style = Stroke(width = strokeWidth, pathEffect = dash)
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isDraggingOver) SkyBluePrimary else SkyBlueMuted),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudUpload,
                    contentDescription = "Drop Question Paper",
                    tint = if (isDraggingOver) Color.Black else SkyBluePrimary,
                    modifier = Modifier.size(26.dp)
                )
            }

            Text(
                text = if (isDraggingOver) "Drop File(s) to Extract Questions!" else title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isDraggingOver) SkyBlueBright else TextPrimary,
                textAlign = TextAlign.Center
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        imageFolderPicker.launch(
                            arrayOf("image/jpeg", "image/jpg", "image/png", "image/*")
                        )
                    },
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${testTag}_browse_image")
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = SkyBluePrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Image(s) Folder", color = SkyBlueBright, maxLines = 1)
                }

                OutlinedButton(
                    onClick = { pdfFolderPicker.launch(arrayOf("application/pdf")) },
                    border = BorderStroke(1.dp, ObsidianBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${testTag}_browse_pdf")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = null,
                        tint = SkyBlueBright,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("PDF Folder", color = TextPrimary, maxLines = 1)
                }
            }
        }
    }
}
