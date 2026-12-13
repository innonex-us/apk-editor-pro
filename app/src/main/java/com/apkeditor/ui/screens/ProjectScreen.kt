package com.apkeditor.ui.screens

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
                TextButton(onClick = {
                    context.graph().projects.remove(project.id)
                    items = context.graph().projects.list()
                    context.graph().ui.show("Project removed")
                }) { Text("Remove") }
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
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(200)
        debounced = query
    }
    LaunchedEffect(id, debounced) {
        files = withContext(Dispatchers.IO) {
            if (!dir.isDirectory) return@withContext emptyList()
            dir.walkTopDown().onEnter { folder ->
                val rel = if (folder == dir) "" else folder.relativeTo(dir).path
                "snapshots" !in rel && "build-dex" !in rel
            }.filter { file ->
                file.isFile && file.name !in setOf("apkeditor.json", "archive-info.json", "uncompressed-files.json", "path-map.json") &&
                    (debounced.isBlank() || file.name.contains(debounced, true))
            }.take(800).toList()
        }
    }
    var editor by remember { mutableStateOf<String?>(null) }
    if (editor != null) {
        Column(Modifier.fillMaxSize()) {
            com.apkeditor.ui.ScreenHeader(editor!!.replaceFirstChar { it.uppercase() }, dir.name) {
                com.apkeditor.ui.QuietButton("Files") { editor = null }
            }
            Column(Modifier.padding(horizontal = com.apkeditor.ui.pageGutter()).weight(1f)) {
                ResourceEditor(dir, editor!!)
            }
        }
        return
    }
    val tree = files.map { file ->
        val rel = file.relativeTo(dir).path
        com.apkeditor.ui.studio.TreeFile(file.name, rel, rel.count { it == '/' }, false)
    }
    val snaps = Snapshots.list(dir)
    com.apkeditor.ui.studio.ProjectBody(
        title = dir.name,
        query = query,
        onQuery = { query = it },
        note = note,
        onNote = { note = it },
        files = tree,
        selected = null,
        onOpen = { rel -> onEdit(id, rel) },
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
    val log = remember(info?.progress, info?.state) {
        File(context.filesDir, "logs/$entryId.log").takeIf { it.isFile }?.readText().orEmpty()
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
                com.apkeditor.system.ApkInstaller.install(context, listOf(File(path)))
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
