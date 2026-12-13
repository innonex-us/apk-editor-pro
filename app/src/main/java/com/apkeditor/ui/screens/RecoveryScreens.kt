package com.apkeditor.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.apkeditor.core.Access
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.recovery.CarveHit
import com.apkeditor.recovery.DeepScan
import com.apkeditor.recovery.StorageScan
import com.apkeditor.ui.Choice
import com.apkeditor.ui.EmptyState
import com.apkeditor.ui.OnResume
import com.apkeditor.ui.Panel
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.ScreenHeader
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.ToggleRow
import com.apkeditor.ui.pageGutter
import com.apkeditor.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ScanStatus(val title: String, val detail: String = "", val fraction: Float? = null)

@Composable
internal fun ScanPanel(
    status: ScanStatus,
    running: Boolean,
    content: @Composable () -> Unit,
) {
    Panel {
        Column(
            Modifier.padding(Space.x4),
            verticalArrangement = Arrangement.spacedBy(Space.x2),
        ) {
            Text(status.title, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (status.detail.isNotBlank()) {
                Text(status.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (running) {
                if (status.fraction == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { status.fraction }, modifier = Modifier.fillMaxWidth())
                }
            }
            content()
        }
    }
}

@Composable
internal fun rememberStorageGrant(onRefresh: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onRefresh() }
    return {
        if (!Access.canReadSharedStorage(context)) {
            if (Build.VERSION.SDK_INT >= 30) {
                runCatching {
                    context.startActivity(Access.allFilesIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { context.graph().ui.show("Could not open storage settings") }
            } else {
                val missing = Access.missing(context, Access.storageRuntimePermissions())
                if (missing.isNotEmpty()) launcher.launch(missing)
            }
        }
    }
}

@Composable
fun DeepScanBody(
    status: ScanStatus,
    filter: String,
    hits: List<CarveHit>,
    running: Boolean,
    needsGrant: Boolean,
    onFilter: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSelect: (CarveHit) -> Unit,
    onGrant: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val gutter = pageGutter()
    val types = remember(hits) { listOf("All") + hits.map { it.type }.distinct().sorted() }
    val shown = remember(hits, filter) { if (filter == "All") hits else hits.filter { it.type == filter } }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Deep scan", "Find hidden, trashed, and lost files", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = gutter, end = gutter, top = Space.x3, bottom = Space.x8),
            verticalArrangement = Arrangement.spacedBy(Space.x2),
        ) {
            item {
                ScanPanel(status, running) {
                    if (needsGrant) QuietButton("Grant storage access", onClick = onGrant)
                    if (running) QuietButton("Stop scan", onClick = onStop)
                    else PrimaryButton("Start deep scan", onClick = onStart)
                }
            }
            if (hits.isNotEmpty()) {
                item { SectionLabel("Results · ${shown.size}") }
                if (types.size > 2) {
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                            types.forEach { type -> Choice(type, filter == type) { onFilter(type) } }
                        }
                    }
                }
                items(shown, key = { it.path }) { hit ->
                    Panel {
                        QuietRow(File(hit.path).name, "${hit.source}  ·  ${hit.type}  ·  ${recordDate(context, hit.modified)}",
                            trailing = formatSize(hit.bytes), onClick = { onSelect(hit) })
                    }
                }
            }
        }
    }
}

@Composable
fun DeepScanTool(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hits by remember { mutableStateOf(emptyList<CarveHit>()) }
    var filter by remember { mutableStateOf("All") }
    val progress = remember { MutableStateFlow(ScanStatus("Ready to scan", "Checks accessible storage for hidden and trash items. Fully erased files are outside this scan.")) }
    val status by progress.collectAsState()
    var running by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<CarveHit?>(null) }
    var scan by remember { mutableStateOf<Job?>(null) }
    var storage by remember { mutableStateOf(Access.canReadSharedStorage(context)) }
    var shared by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    val grant = rememberStorageGrant { storage = Access.canReadSharedStorage(context) }
    OnResume { storage = Access.canReadSharedStorage(context) }

    DeepScanBody(status, filter, hits, running, !storage, { filter = it }, onStart = start@{
        if (running || restoring) return@start
        val allowed = Access.canReadSharedStorage(context)
        storage = allowed
        val elevation = context.graph().elevation
        if (!allowed && !elevation.shizukuGranted() && !elevation.rootCached()) {
            progress.value = ScanStatus("Storage access needed", Access.storageState(context))
            return@start
        }
        running = true
        selected = null
        filter = "All"
        hits = emptyList()
        progress.value = ScanStatus("Looking for hidden and trash items")
        scan = scope.launch {
            try {
                hits = withContext(Dispatchers.IO) {
                    fun report(stage: String, checked: Int, total: Int, found: Int) {
                        progress.value = if (total > 0) {
                            ScanStatus(stage, "$checked of $total checked · $found found", checked.toFloat() / total)
                        } else {
                            ScanStatus("Looking for hidden and trash items", if (checked > 0) "$checked entries checked" else "")
                        }
                    }
                    val local = DeepScan.scanStorage(allowed, { !isActive }) { checked, total, found ->
                        report("Checking storage candidates", checked, total, found)
                    }
                    val elevated = DeepScan.scanElevated(elevation, allowed, { !isActive }) { checked, total, found ->
                        report("Checking additional paths", checked, total, found)
                    }
                    (local + elevated).distinctBy { it.path }
                }
                val summary = if (hits.isEmpty()) "No hidden, trashed, or lost files found." else "${hits.size} files found. Tap a result to preview it."
                progress.value = ScanStatus("Scan complete", summary + if (allowed) "" else " Shared storage access was unavailable.")
            } catch (cancelled: CancellationException) {
                progress.value = ScanStatus("Scan stopped")
                throw cancelled
            } catch (failure: Exception) {
                progress.value = ScanStatus("Scan failed", failure.message ?: "Could not read storage.")
            } finally {
                running = false
            }
        }
    }, onStop = { scan?.cancel() }, onSelect = { selected = it }, onGrant = grant, onBack = onBack)

    selected?.let { hit ->
        FilePreviewDialog(
            File(hit.path), hit.extension,
            "${hit.source}  ·  ${hit.type}  ·  ${formatSize(hit.bytes)}\n${recordDate(context, hit.modified)}",
            if (restoring) null else "Restore copy",
            onDismiss = { if (!restoring) selected = null },
            onAction = restore@{
                if (restoring) return@restore
                restoring = true
                val useShared = shared && storage
                scope.launch {
                    try {
                        val restored = withContext(Dispatchers.IO) { DeepScan.restore(hit, DeepScan.recoveredDir(context, useShared)) }
                        context.graph().ui.show("Restored ${restored.name} to Recovered")
                        selected = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        context.graph().ui.show(failure.message ?: "Restore failed")
                    } finally {
                        restoring = false
                    }
                }
            },
        ) {
            if (storage && StorageScan.hasAllFiles() && !restoring) {
                ToggleRow("Save to shared Recovered folder", shared) { shared = it }
            }
            if (restoring) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

private data class FilePreview(val image: Bitmap? = null, val text: String? = null)

@Composable
internal fun FilePreviewDialog(
    file: File,
    extension: String,
    details: String,
    action: String?,
    onDismiss: () -> Unit,
    onAction: () -> Unit,
    options: @Composable () -> Unit = {},
) {
    val preview by produceState<FilePreview?>(null, file, extension) {
        value = withContext(Dispatchers.IO) { runCatching { loadPreview(file, extension) }.getOrDefault(FilePreview()) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.x2),
            ) {
                Text(details, style = MaterialTheme.typography.labelMedium)
                Text(file.path, style = MaterialTheme.typography.bodySmall)
                val content = preview
                when {
                    content == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    content.image != null -> Image(content.image.asImageBitmap(), "File preview",
                        Modifier.fillMaxWidth().heightIn(max = 260.dp))
                    content.text != null -> Text(content.text, style = MaterialTheme.typography.bodyMedium)
                    else -> Text("Preview unavailable for this file.", style = MaterialTheme.typography.bodyMedium)
                }
                options()
            }
        },
        confirmButton = { if (action != null) PrimaryButton(action, onClick = onAction) },
        dismissButton = { QuietButton("Close", onClick = onDismiss) },
    )
}

private fun loadPreview(file: File, extension: String): FilePreview = when (extension.lowercase()) {
    "jpg", "jpeg", "png", "webp", "gif", "bmp" -> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        FilePreview(image = BitmapFactory.decodeFile(file.path, options))
    }
    "pdf" -> ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { pdf ->
            if (pdf.pageCount == 0) FilePreview() else pdf.openPage(0).use { page ->
                val scale = minOf(1f, 900f / maxOf(page.width, page.height))
                val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                FilePreview(image = bitmap)
            }
        }
    }
    "mp4", "m4v", "3gp", "webm" -> {
        val media = MediaMetadataRetriever()
        try {
            media.setDataSource(file.path)
            val image = if (Build.VERSION.SDK_INT >= 27) {
                media.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 640)
            } else {
                null
            }
            FilePreview(image = image)
        } finally {
            media.release()
        }
    }
    "txt", "log", "md", "csv", "json", "xml", "html" -> file.bufferedReader().use { reader ->
        val buffer = CharArray(4096)
        val text = buildString {
            while (length < buffer.size) {
                val count = reader.read(buffer, 0, buffer.size - length)
                if (count < 0) break
                append(buffer, 0, count)
            }
            if (reader.read() != -1) append("\n…")
        }
        FilePreview(text = text.ifEmpty { "Empty file" })
    }
    else -> FilePreview()
}

internal fun recordDate(context: Context, timestamp: Long): String =
    if (timestamp > 0) {
        val date = java.util.Date(timestamp)
        "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
    } else {
        "Date unavailable"
    }
