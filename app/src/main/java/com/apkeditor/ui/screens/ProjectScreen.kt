package com.apkeditor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.apkeditor.core.graph
import com.apkeditor.system.installApks
import com.apkeditor.engine.Snapshots
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.QuietRow
import com.apkeditor.work.pipelineRequest
import java.io.File

@Composable
fun ProjectsScreen(wide: Boolean, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(context.graph().projects.list()) }
    Column(Modifier.fillMaxSize()) {
        com.apkeditor.ui.ScreenHeader("Projects", "Decoded workspaces stay on this device")
        if (items.isEmpty()) {
            com.apkeditor.ui.EmptyState("No projects yet", "Decompile a package from Home or Applications.", Icons.Outlined.Folder)
            return@Column
        }
        LazyColumn(Modifier.padding(horizontal = com.apkeditor.ui.pageGutter())) {
            items(items, key = { it.id }) { project ->
                QuietRow(project.name, project.packageName, onClick = { onOpen(project.id) })
                com.apkeditor.ui.QuietButton("Remove", Modifier.padding(start = 16.dp)) {
                    val removed = runCatching { context.graph().projects.remove(project.id) }
                    items = context.graph().projects.list()
                    context.graph().ui.show(if (removed.isSuccess) "Project moved to the recycle bin" else removed.exceptionOrNull()?.message ?: "Could not remove the project")
                }
                Hairline()
            }
        }
    }
}

@Composable
fun ProjectScreen(id: String, wide: Boolean, onEdit: (String, String) -> Unit, onJob: (java.util.UUID) -> Unit, onAssistant: () -> Unit = {}) {
    val context = LocalContext.current
    val dir = remember(id) { File(context.filesDir, "projects/$id") }
    var query by remember { mutableStateOf("") }
    var debounced by remember { mutableStateOf("") }
    var nodes by remember { mutableStateOf<List<com.apkeditor.engine.ProjectFiles.Node>>(emptyList()) }
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(200)
        debounced = query
    }
    var indexRevision by remember(id) { mutableStateOf(0) }
    LaunchedEffect(id, indexRevision) {
        val indexed = withContext(Dispatchers.IO) { com.apkeditor.engine.ProjectFiles.index(dir) }
        nodes = indexed
        if (indexRevision == 0) collapsed = indexed.filter { it.directory && it.path.contains('/') }.map { it.path }.toSet()
    }
    var editor by remember { mutableStateOf<String?>(null) }
    if (editor != null) {
        BackHandler { editor = null }
        Column(Modifier.fillMaxSize()) {
            com.apkeditor.ui.ScreenHeader(editor!!.replaceFirstChar { it.uppercase() }, dir.name) {
                com.apkeditor.ui.QuietButton("Files") { editor = null }
            }
            Column(Modifier.padding(horizontal = com.apkeditor.ui.pageGutter()).weight(1f)) {
                ResourceEditor(dir, editor!!,
                    onManifestRestored = { indexRevision++ },
                    onOpenManifest = { onEdit(id, "AndroidManifest.xml") })
            }
        }
        return
    }
    val visible = remember(nodes, collapsed, debounced) {
        com.apkeditor.engine.ProjectFiles.visible(nodes, collapsed, debounced)
    }
    val tree = visible.map { node ->
        com.apkeditor.ui.studio.TreeFile(
            name = node.name,
            path = node.path,
            depth = node.path.count { it == '/' },
            directory = node.directory,
            hint = if (node.directory) node.children.toString() else com.apkeditor.core.formatSize(node.size),
            expanded = node.path !in collapsed,
        )
    }
    val snaps = Snapshots.list(dir)
    com.apkeditor.ui.studio.ProjectBody(
        title = dir.name,
        query = query,
        onQuery = { query = it },
        note = note,
        onNote = { note = it },
        files = tree,
        selected = selected,
        onOpen = { rel ->
            selected = rel
            onEdit(id, rel)
        },
        onRebuild = {
            val request = pipelineRequest(workDataOf("op" to "build", "projectId" to id, "name" to id))
            WorkManager.getInstance(context).enqueue(request)
            onJob(request.id)
        },
        onSnapshot = {
            Snapshots.take(dir, note.ifBlank { "Manual snapshot" })
            context.graph().ui.show("Snapshot taken")
        },
        onKind = { kind ->
            when (kind) {
                "files" -> editor = null
                "strings", "colors", "manifest" -> editor = kind
                else -> Unit
            }
        },
        onAssistant = onAssistant,
        snapshots = snaps.take(6).map { it.name },
        onToggle = { path ->
            collapsed = if (path in collapsed) collapsed - path else collapsed + path
            selected = path
        },
        crumb = selected?.split('/')?.joinToString("  /  ") ?: "AndroidManifest  ·  res  ·  smali  ·  lib  ·  assets  ·  META-INF",
        onRestore = { name ->
            snaps.firstOrNull { it.name == name }?.let {
                Snapshots.restore(dir, it)
                context.graph().ui.show("Snapshot restored")
            }
        },
    )
}

@Composable
fun JobScreen(entryId: String, onProject: (String) -> Unit) {
    val context = LocalContext.current
    val id = remember(entryId) { runCatching { java.util.UUID.fromString(entryId) }.getOrNull() }
    val info by androidx.compose.runtime.produceState<androidx.work.WorkInfo?>(null, id) {
        if (id == null) return@produceState
        WorkManager.getInstance(context).getWorkInfoByIdFlow(id).collect { value = it }
    }
    val tail = remember(entryId) { com.apkeditor.work.LogTail(File(context.filesDir, "logs/$entryId.log")) }
    var log by remember(entryId) { mutableStateOf("") }
    LaunchedEffect(info?.progress, info?.state, entryId) {
        log = withContext(Dispatchers.IO) { tail.poll() }
    }
    val running = info == null || info?.state == androidx.work.WorkInfo.State.RUNNING || info?.state == androidx.work.WorkInfo.State.ENQUEUED
    LaunchedEffect(info?.state) {
        when (info?.state) {
            androidx.work.WorkInfo.State.SUCCEEDED -> context.graph().ui.show(info?.outputData?.getString("message") ?: "Build finished")
            androidx.work.WorkInfo.State.FAILED -> context.graph().ui.show(info?.outputData?.getString("error") ?: "Build failed")
            else -> Unit
        }
    }
    com.apkeditor.ui.studio.JobBody(
        ui = com.apkeditor.ui.studio.JobUi(
            state = info?.state?.name ?: "Waiting",
            stage = info?.progress?.getString("stage") ?: info?.outputData?.getString("message").orEmpty(),
            running = running,
            log = log.takeLast(4000),
            error = info?.outputData?.getString("error"),
            hasApk = info?.outputData?.getString("apk") != null,
            hasProject = info?.outputData?.getString("projectId") != null,
        ),
        onInstall = {
            info?.outputData?.getString("apk")?.let { path ->
                context.installApks(listOf(File(path)))
            }
        },
        onShare = {
            val path = info?.outputData?.getString("apk") ?: return@JobBody
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("application/vnd.android.package-archive")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(android.content.Intent.createChooser(send, "Share package"))
        },
        onProject = { info?.outputData?.getString("projectId")?.let(onProject) },
        onCopy = {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("build log", log))
        },
    )
}
