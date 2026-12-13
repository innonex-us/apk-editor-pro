package com.apkeditor.ui.screens

import android.content.Intent
import androidx.work.WorkManager
import com.apkeditor.work.RecoveryScan
import com.apkeditor.work.startRecoveryScan
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    scanStatus: ScanStatus? = null,
    onStopScan: (() -> Unit)? = null,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Recycle bin", "Items this app deletes stay here, then purge after 14 days", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = gutter, end = gutter, top = Space.x3, bottom = Space.x8),
            verticalArrangement = Arrangement.spacedBy(Space.x2),
        ) {
            item {
                ScanPanel(
                    scanStatus ?: ScanStatus(if (scanning) "Scanning storage" else "Quick scan", note),
                    scanning,
                ) {
                    if (needsGrant && !scanning) {
                        if (accessState.isNotBlank()) Text(accessState, style = MaterialTheme.typography.bodySmall)
                        QuietButton("Grant storage access", onClick = onGrantFiles)
                    }
                    if (scanning && onStopScan != null) QuietButton("Stop scan", onClick = onStopScan)
                    if (!scanning) PrimaryButton("Start quick scan", onClick = onScan)
                }
            }
            item { SectionLabel("Bin") }
            if (items.isEmpty()) {
                item {
                    Panel { QuietRow("Bin is empty", "Projects and files moved here stay for 14 days.", Icons.Outlined.Delete) }
                }
            } else {
                items(items, key = { "bin-${it.id}" }) { item ->
                    Panel {
                        QuietRow(item.name, item.note, trailing = formatSize(item.bytes), onClick = { onRestore(item.id) })
                        Hairline()
                        QuietRow("Delete permanently", item.originalPath, onClick = { onPurge(item.id) })
                    }
                }
            }
            item { SectionLabel(if (scanning) "Live candidates" else "Scan candidates") }
            if (hits.isEmpty()) {
                item { Text(if (scanning) "Looking for files…" else "No candidates yet.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(hits, key = { it.path }) { hit ->
                    Panel {
                        QuietRow(File(hit.path).name, "${hit.reason}  ·  ${hit.source}",
                            trailing = if (hit.bytes > 0) formatSize(hit.bytes) else "", onClick = { onRecover(hit.path) })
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
    val work by rememberRecoveryWork(RecoveryScan.Quick)
    val results by rememberRecoveryResults(work)
    val hits = results.quick.filterNot { hit -> items.any { it.originalPath == hit.path } }
    val ready = ScanStatus("Quick scan", "Looks for temporary files and trash items in common folders.")
    val status = work.recoveryStatus(ready, hits.size)
    val scanning = work?.state?.isFinished == false
    var storage by remember { mutableStateOf(Access.canReadSharedStorage(context)) }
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
    TrashBody(items, hits, ready.detail, onRestore = { id ->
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
        startRecoveryScan(context, RecoveryScan.Quick)
    }, onGrantFiles = grant, onRecover = { path -> selected = hits.firstOrNull { it.path == path } },
        onBack = onBack, accessState = Access.storageState(context), needsGrant = !storage, scanning = scanning, scanStatus = status,
        onStopScan = { WorkManager.getInstance(context).cancelUniqueWork(RecoveryScan.Quick.workName) })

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
