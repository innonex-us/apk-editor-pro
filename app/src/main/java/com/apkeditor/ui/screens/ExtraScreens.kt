package com.apkeditor.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.core.Access
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.monitor.ResourceMonitor
import com.apkeditor.monitor.UsageRow
import com.apkeditor.recovery.ScanHit
import com.apkeditor.recovery.StorageScan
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
import com.apkeditor.ui.theme.Space
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    onBack: (() -> Unit)? = null,
    accessGranted: Boolean = true,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Resource monitor", note, onBack = onBack) {
            QuietButton("Refresh", onClick = onRefresh)
        }
        Row(Modifier.padding(horizontal = gutter, vertical = Space.x2), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.x2)) {
            listOf("Data", "Memory", "Time").forEach { key ->
                com.apkeditor.ui.Choice(key, sort == key) { onSort(key) }
            }
            if (!accessGranted) QuietButton("Grant usage access", onClick = onGrant)
        }
        if (!accessGranted) {
            Text(
                "Usage access is off. Data and screen time stay empty until you grant it. This screen does not query usage stats without that access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = gutter),
            )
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
fun MonitorTool(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<com.apkeditor.monitor.MonitorSnapshot?>(null) }
    var sort by remember { mutableStateOf("Data") }
    var refreshing by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    fun reload() {
        scope.launch {
            refreshing = true
            granted = com.apkeditor.core.Access.hasUsageAccess(context)
            snapshot = runCatching { ResourceMonitor.load(context, context.graph().elevation) }.getOrElse { error ->
                com.apkeditor.monitor.MonitorSnapshot(granted, false, emptyList(), error.message ?: "Could not read usage.")
            }
            refreshing = false
        }
    }
    LaunchedEffect(Unit) { reload() }
    com.apkeditor.ui.OnResume { reload() }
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
        onGrant = {
            runCatching {
                context.startActivity(com.apkeditor.core.Access.usageIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { context.graph().ui.show(it.message ?: "Could not open usage access settings") }
        },
        onBack = onBack,
        accessGranted = granted,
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
    onBack: (() -> Unit)? = null,
    accessState: String = "",
    needsGrant: Boolean = false,
    scanning: Boolean = false,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Recycle bin", "Items this app deletes stay here, then purge after 14 days", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Box(Modifier.padding(top = Space.x3)) {
                ScanPanel(
                    ScanStatus(if (scanning) "Scanning storage" else "Quick scan", listOf(note, accessState.takeIf { needsGrant }.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")),
                    scanning,
                ) {
                    if (needsGrant && !scanning) QuietButton("Grant storage access", onClick = onGrantFiles)
                    if (!scanning) PrimaryButton("Start quick scan", onClick = onScan)
                }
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

@Composable
fun TrashTool(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val trash = remember { Trash(context) }
    var items by remember { mutableStateOf(emptyList<TrashItem>()) }
    var hits by remember { mutableStateOf<List<ScanHit>>(emptyList()) }
    var note by remember { mutableStateOf("Looks for temporary files and trash items in common folders.") }
    var storage by remember { mutableStateOf(Access.canReadSharedStorage(context)) }
    var scanning by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ScanHit?>(null) }
    val grant = rememberStorageGrant { storage = Access.canReadSharedStorage(context) }
    fun refresh() { items = runCatching { trash.list() }.getOrDefault(emptyList()) }
    LaunchedEffect(Unit) {
        val purged = withContext(Dispatchers.IO) { runCatching { trash.purgeExpired() }.getOrDefault(0) }
        if (purged > 0) context.graph().ui.show("Purged $purged expired bin items")
        refresh()
    }
    com.apkeditor.ui.OnResume { storage = Access.canReadSharedStorage(context) }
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
    }, onScan = start@{
        if (scanning || moving) return@start
        val elevation = context.graph().elevation
        storage = Access.canReadSharedStorage(context)
        if (!storage && !elevation.shizukuGranted() && !elevation.rootCached()) {
            context.graph().ui.show("Grant storage access to start a quick scan.")
            return@start
        }
        scanning = true
        scope.launch {
            try {
                hits = withContext(Dispatchers.IO) {
                    val visible = StorageScan.scanVisible(context)
                    val rooted = StorageScan.scanRoot(elevation)
                    (visible + rooted).distinctBy { it.path }.take(200)
                }
                note = if (hits.isEmpty()) "No scan candidates found." else "${hits.size} candidates found. Tap a result to preview it."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                note = failure.message ?: "Quick scan failed."
            } finally {
                scanning = false
            }
        }
    }, onGrantFiles = grant, onRecover = { path -> selected = hits.firstOrNull { it.path == path } },
        onBack = onBack, accessState = Access.storageState(context), needsGrant = !storage, scanning = scanning)

    selected?.let { hit ->
        val file = File(hit.path)
        FilePreviewDialog(
            file, file.extension, "${hit.reason}  ·  ${hit.source}",
            if (moving) null else "Move to bin",
            onDismiss = { if (!moving) selected = null },
            onAction = move@{
                if (moving) return@move
                moving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { trash.archive(file, "Recovered candidate") }
                        hits = hits.filterNot { it.path == hit.path }
                        refresh()
                        selected = null
                        context.graph().ui.show("Moved into the bin")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        context.graph().ui.show(failure.message ?: "Could not move the file")
                    } finally {
                        moving = false
                    }
                }
            },
        )
    }
}
