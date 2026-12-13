package com.apkeditor.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.isActive
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.monitor.ResourceMonitor
import com.apkeditor.monitor.UsageRow
import com.apkeditor.recovery.ScanHit
import com.apkeditor.recovery.StorageScan
import com.apkeditor.recovery.TelephonyBackup
import com.apkeditor.recovery.Trash
import com.apkeditor.recovery.TrashItem
import com.apkeditor.ui.EmptyState
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.Panel
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.ScreenHeader
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.pageGutter
import com.apkeditor.ui.theme.Mono
import com.apkeditor.ui.theme.Space
import com.apkeditor.work.TelephonyBackupWorker
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers.Main
import java.io.File

data class MonitorUi(val label: String, val packageName: String, val data: String, val time: String, val memory: String, val cpu: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorBody(
    rows: List<MonitorUi>,
    sort: String,
    note: String,
    refreshing: Boolean,
    onSort: (String) -> Unit,
    onRefresh: () -> Unit,
    onGrant: () -> Unit,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Resource monitor", note) {
            QuietButton("Refresh", onClick = onRefresh)
        }
        Row(Modifier.padding(horizontal = gutter, vertical = Space.x2), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
            listOf("Data", "Memory", "Time").forEach { key ->
                com.apkeditor.ui.Choice(key, sort == key) { onSort(key) }
            }
            QuietButton("Usage access", onClick = onGrant)
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.weight(1f)) {
            if (rows.isEmpty()) {
                EmptyState("No usage yet", "Pull to refresh after usage access is granted. Memory of this app is always available.", Icons.Outlined.Speed)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter)) {
                    Panel {
                        rows.forEachIndexed { index, row ->
                            if (index > 0) Hairline()
                            QuietRow(row.label, "${row.packageName}  ·  ${row.time}  ·  cpu ${row.cpu}", trailing = row.data.ifBlank { row.memory })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MonitorTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<com.apkeditor.monitor.MonitorSnapshot?>(null) }
    var sort by remember { mutableStateOf("Data") }
    var refreshing by remember { mutableStateOf(false) }
    fun reload() {
        scope.launch {
            refreshing = true
            snapshot = ResourceMonitor.load(context, context.graph().elevation)
            refreshing = false
        }
    }
    LaunchedEffect(Unit) { reload() }
    val rows = snapshot?.rows.orEmpty().sortedWith(
        when (sort) {
            "Memory" -> compareByDescending { it.memoryKb }
            "Time" -> compareByDescending { it.foregroundMs }
            else -> compareByDescending { it.dataBytes }
        },
    ).take(80).map {
        MonitorUi(
            it.label,
            it.packageName,
            if (it.dataBytes > 0) formatSize(it.dataBytes) else "",
            if (it.foregroundMs > 0) "${it.foregroundMs / 60000}m" else "—",
            if (it.memoryKb > 0) "${it.memoryKb} KB" else "—",
            it.cpuPercent,
        )
    }
    MonitorBody(
        rows = rows,
        sort = sort,
        note = snapshot?.note ?: "Reading usage",
        refreshing = refreshing,
        onSort = { sort = it },
        onRefresh = { reload() },
        onGrant = { context.startActivity(ResourceMonitor.usageSettings().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
    )
}

@Composable
fun TrashBody(
    items: List<TrashItem>,
    hits: List<ScanHit>,
    note: String,
    onRestore: (String) -> Unit,
    onPurge: (String) -> Unit,
    onScan: () -> Unit,
    onGrantFiles: () -> Unit,
    onRecover: (String) -> Unit,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Recycle bin", "Items this app deletes stay here, then purge after 14 days")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
            Row(Modifier.padding(top = Space.x3), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
                QuietButton("Quick scan", onClick = onScan)
                QuietButton("All files access", onClick = onGrantFiles)
            }
            SectionLabel("Bin")
            if (items.isEmpty()) {
                Panel { EmptyState("Bin is empty", "Deleting a project moves it here. Files other apps already removed are not in this bin.", Icons.Outlined.Delete) }
            } else {
                Panel {
                    items.forEachIndexed { index, item ->
                        if (index > 0) Hairline()
                        QuietRow(item.name, item.note, trailing = formatSize(item.bytes), onClick = { onRestore(item.id) })
                        QuietRow("Delete permanently", item.originalPath, onClick = { onPurge(item.id) })
                    }
                }
            }
            SectionLabel("Scan candidates")
            Text("Best effort. A scan cannot promise files that were deleted before this app was installed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hits.isEmpty()) {
                Text("No candidates yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Space.x2))
            } else {
                Panel(Modifier.padding(top = Space.x2)) {
                    hits.forEachIndexed { index, hit ->
                        if (index > 0) Hairline()
                        QuietRow(File(hit.path).name, "${hit.reason}  ·  ${hit.source}", trailing = if (hit.bytes > 0) formatSize(hit.bytes) else "", onClick = { onRecover(hit.path) })
                    }
                }
            }
        }
    }
}

data class DeepUi(val type: String, val path: String, val size: String, val whenLabel: String, val source: String)

@Composable
fun DeepScanBody(
    progress: String,
    filter: String,
    hits: List<DeepUi>,
    note: String,
    running: Boolean,
    onFilter: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSelect: (Int) -> Unit,
    onRestore: () -> Unit,
    onFolder: (Boolean) -> Unit,
    sharedFolder: Boolean,
    preview: (@Composable () -> Unit)? = null,
) {
    val gutter = pageGutter()
    val types = listOf("All", "JPEG", "PNG", "PDF", "MP4", "ZIP", "APK", "GIF", "WEBP", "MP3", "DOCX", "XLSX", "SQLite")
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Deep scan", progress)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
            Row(Modifier.padding(top = Space.x3), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
                if (running) QuietButton("Stop", onClick = onStop) else PrimaryButton("Start deep scan", onClick = onStart)
                QuietButton("Restore selected", onClick = onRestore)
                QuietButton(if (sharedFolder) "Folder: shared Recovered" else "Folder: app Recovered", onClick = { onFolder(!sharedFolder) })
            }
            Row(Modifier.padding(top = Space.x3).horizontalScroll(rememberScrollState()), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
                types.forEach { type -> com.apkeditor.ui.Choice(type, filter == type) { onFilter(type) } }
            }
            preview?.invoke()
            SectionLabel("Candidates")
            Text("Signature matches only. This is not a raw-disk undelete and it does not rebuild deleted SQLite rows.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hits.isEmpty()) {
                EmptyState("No candidates", "A deep scan walks accessible storage and checks file headers. Unallocated space is scanned only when a block device is readable.", Icons.Outlined.Delete)
            } else {
                Panel(Modifier.padding(top = Space.x2)) {
                    hits.forEachIndexed { index, hit ->
                        if (index > 0) Hairline()
                        QuietRow(hit.path.substringAfterLast('/'), "${hit.type}  ·  ${hit.source}  ·  ${hit.whenLabel}", trailing = hit.size, onClick = { onSelect(index) })
                    }
                }
            }
        }
    }
}

@Composable
fun DeepScanTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hits by remember { mutableStateOf<List<com.apkeditor.recovery.CarveHit>>(emptyList()) }
    var filter by remember { mutableStateOf("All") }
    var progress by remember { mutableStateOf("Idle") }
    var note by remember { mutableStateOf("Quick scan stays name-based. Deep scan checks magic bytes and can be stopped.") }
    var running by remember { mutableStateOf(false) }
    var shared by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<com.apkeditor.recovery.CarveHit?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val shown = hits.filter { filter == "All" || it.type == filter }.map {
        DeepUi(it.type, it.path, if (it.bytes > 0) formatSize(it.bytes) else "fragment", if (it.modified > 0) android.text.format.DateFormat.format("yyyy-MM-dd", it.modified).toString() else "unknown", it.source)
    }
    DeepScanBody(progress, filter, shown, note, running, { filter = it }, onStart = {
        job?.cancel()
        running = true
        job = scope.launch {
            val found = ArrayList<com.apkeditor.recovery.CarveHit>()
            val cancel = { !isActive }
            val storage = withContext(Dispatchers.IO) {
                com.apkeditor.recovery.DeepScan.scanStorage(cancel) { scanned, count ->
                    scope.launch(Dispatchers.Main) { progress = "Scanned $scanned · found $count" }
                }
            }
            found += storage
            val rooted = withContext(Dispatchers.IO) {
                com.apkeditor.recovery.DeepScan.scanElevated(context.graph().elevation, cancel) { scanned, count ->
                    scope.launch(Dispatchers.Main) { progress = "Root paths $scanned · found ${found.size + count}" }
                }
            }
            found += rooted
            val block = withContext(Dispatchers.IO) {
                com.apkeditor.recovery.DeepScan.scanBlock(cancel) { chunks, count ->
                    scope.launch(Dispatchers.Main) { progress = "Block chunks $chunks · fragments $count" }
                }
            }
            found += block.second
            hits = found.distinctBy { "${it.path}:${it.offset}" }
            note = block.first + " Name matches are the quick scan. Vendor dumpsys differences do not apply here."
            progress = "Scanned · found ${hits.size}"
            running = false
            context.graph().ui.show("Deep scan found ${hits.size}")
        }
    }, onStop = {
        job?.cancel()
        running = false
        progress = "Stopped · found ${hits.size}"
        context.graph().ui.show("Scan stopped")
    }, onSelect = { index ->
        val hit = hits.filter { filter == "All" || it.type == filter }.getOrNull(index) ?: return@DeepScanBody
        selected = hit
    }, onRestore = {
        val hit = selected ?: return@DeepScanBody
        scope.launch(Dispatchers.IO) {
            val result = runCatching { com.apkeditor.recovery.DeepScan.restore(hit, com.apkeditor.recovery.DeepScan.recoveredDir(context, shared)) }
            withContext(Dispatchers.Main) {
                context.graph().ui.show(if (result.isSuccess) "Restored to ${result.getOrNull()?.parentFile?.name}" else result.exceptionOrNull()?.message ?: "Restore failed")
            }
        }
    }, onFolder = { shared = it }, sharedFolder = shared, preview = {
        val hit = selected
        if (hit != null && hit.type in setOf("JPEG", "PNG", "WEBP", "GIF") && hit.source != "fragment") {
            val image = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, hit.path) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                        android.graphics.BitmapFactory.decodeFile(hit.path, opts)?.asImageBitmap()
                    }.getOrNull()
                }
            }.value
            if (image != null) {
                androidx.compose.foundation.Image(image, contentDescription = hit.type, modifier = Modifier.padding(top = Space.x3).height(96.dp))
            }
        }
    })
}

@Composable
fun TrashTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val trash = remember { Trash(context) }
    var items by remember { mutableStateOf(trash.list()) }
    var hits by remember { mutableStateOf<List<ScanHit>>(emptyList()) }
    var note by remember { mutableStateOf("Project deletes from this app land in the bin.") }
    fun refresh() { items = trash.list() }
    LaunchedEffect(Unit) {
        val purged = withContext(Dispatchers.IO) { trash.purgeExpired() }
        if (purged > 0) context.graph().ui.show("Purged $purged expired bin items")
        refresh()
    }
    TrashBody(items, hits, note, onRestore = { id ->
        scope.launch(Dispatchers.IO) {
            val result = runCatching { trash.restore(id) }
            withContext(Dispatchers.Main) {
                refresh()
                context.graph().ui.show(if (result.isSuccess) "Restored ${result.getOrNull()?.name}" else result.exceptionOrNull()?.message ?: "Restore failed")
            }
        }
    }, onPurge = { id ->
        scope.launch(Dispatchers.IO) {
            trash.purge(id)
            withContext(Dispatchers.Main) {
                refresh()
                context.graph().ui.show("Deleted permanently")
            }
        }
    }, onScan = {
        scope.launch {
            val visible = withContext(Dispatchers.IO) { StorageScan.scanVisible() }
            val rooted = withContext(Dispatchers.IO) { StorageScan.scanRoot(context.graph().elevation) }
            hits = (visible + rooted).distinctBy { it.path }.take(200)
            note = when {
                !StorageScan.hasAllFiles() && rooted.isEmpty() -> "Grant all-files access for a storage scan. Root adds a deeper search."
                rooted.isNotEmpty() -> "Storage scan plus a root search. These are candidates, not guaranteed recoveries."
                else -> "Visible temp and trashed names only. Files deleted by other apps before install are not guaranteed."
            }
            context.graph().ui.show("Scan found ${hits.size} candidates")
        }
    }, onGrantFiles = {
        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }, onRecover = { path ->
        scope.launch(Dispatchers.IO) {
            val result = runCatching { trash.archive(File(path), "Recovered candidate") }
            withContext(Dispatchers.Main) {
                refresh()
                context.graph().ui.show(if (result.isSuccess) "Moved into the bin" else result.exceptionOrNull()?.message ?: "Could not move the file")
            }
        }
    })
}

@Composable
fun CallsBody(
    calls: Int,
    messages: Int,
    note: String,
    carve: List<String>,
    daily: Boolean,
    onExport: () -> Unit,
    onRestoreCalls: () -> Unit,
    onRestoreSms: () -> Unit,
    onPermissions: () -> Unit,
    onCarve: () -> Unit,
    onDaily: (Boolean) -> Unit,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Calls and messages", "$calls calls  ·  $messages messages")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
            Row(Modifier.padding(top = Space.x3), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
                PrimaryButton("Export backup", onClick = onExport)
                QuietButton("Permissions", onClick = onPermissions)
            }
            Row(Modifier.padding(top = Space.x2), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
                QuietButton("Restore calls", onClick = onRestoreCalls)
                QuietButton("Restore messages", onClick = onRestoreSms)
            }
            com.apkeditor.ui.Panel(Modifier.padding(top = Space.x3)) {
                com.apkeditor.ui.ToggleRow("Daily backup", daily, onDaily)
            }
            SectionLabel("Root carve")
            Text(
                "Best effort. With Shizuku or root this copies the telephony and call-log databases, including wal files, and lists leftover text. It is not a guaranteed undelete.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            QuietButton("Carve databases", Modifier.padding(top = Space.x3), onCarve)
            if (carve.isEmpty()) {
                EmptyState("No carved text", "Grant read permissions for a normal backup. Root carve is separate and labeled as best effort.", Icons.Outlined.Phone)
            } else {
                Panel(Modifier.padding(top = Space.x3)) {
                    carve.take(30).forEachIndexed { index, line ->
                        if (index > 0) Hairline()
                        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), modifier = Modifier.padding(Space.x3))
                    }
                }
            }
        }
    }
}

@Composable
fun CallsTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var calls by remember { mutableStateOf(0) }
    var messages by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf("Export needs call log and SMS read permission. Messages other apps deleted before a backup are not in that export.") }
    var carve by remember { mutableStateOf<List<String>>(emptyList()) }
    var daily by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        calls = TelephonyBackup.readCalls(context).size
        messages = TelephonyBackup.readSms(context).size
        context.graph().ui.show("Permissions updated")
    }
    LaunchedEffect(Unit) {
        calls = withContext(Dispatchers.IO) { TelephonyBackup.readCalls(context).size }
        messages = withContext(Dispatchers.IO) { TelephonyBackup.readSms(context).size }
    }
    CallsBody(calls, messages, note, carve, daily, onExport = {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                val c = TelephonyBackup.readCalls(context)
                val s = TelephonyBackup.readSms(context)
                calls = c.size
                messages = s.size
                if (c.isEmpty() && s.isEmpty()) null else TelephonyBackup.export(context, c, s)
            }
            context.graph().ui.show(if (file == null) "Nothing to export. Grant read permissions first." else "Backup saved")
            if (file != null) note = "Last backup ${file.name}. A readable copy sits beside it."
        }
    }, onRestoreCalls = {
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                val file = TelephonyBackup.latestBackup(context) ?: return@withContext "No backup yet."
                runCatching { "Restored ${TelephonyBackup.restoreCalls(context, file)} calls." }.getOrElse { it.message ?: "Restore failed" }
            }
            context.graph().ui.show(message)
        }
    }, onRestoreSms = {
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                val file = TelephonyBackup.latestBackup(context) ?: return@withContext "No backup yet."
                runCatching { TelephonyBackup.restoreSms(context, file) }.getOrElse { it.message ?: "Restore failed" }
            }
            context.graph().ui.show(message)
        }
    }, onPermissions = {
        ask.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG, Manifest.permission.READ_SMS))
    }, onCarve = {
        scope.launch {
            val notes = withContext(Dispatchers.IO) { TelephonyBackup.carve(context, context.graph().elevation) }
            carve = notes.map { "${it.source}: ${it.text}" }
            note = if (notes.isEmpty()) "No database copy was readable. Grant Shizuku or root, then try again. This does not recover messages deleted before those files still exist." else "Carved text is leftover bytes, not restored messages."
            context.graph().ui.show(if (notes.isEmpty()) "Carve found nothing readable" else "Carve listed ${notes.size} fragments")
        }
    }, onDaily = { enabled ->
        daily = enabled
        TelephonyBackupWorker.schedule(context, enabled)
        context.graph().ui.show(if (enabled) "Daily backup scheduled" else "Daily backup stopped")
    })
}
