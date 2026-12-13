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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Projects", style = MaterialTheme.typography.headlineSmall)
        Text("Decoded workspaces stay in app storage.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        LazyColumn {
            items(items, key = { it.id }) { project ->
                QuietRow(project.name, project.packageName, onClick = { onOpen(project.id) })
                TextButton(onClick = {
                    context.graph().projects.remove(project.id)
                    items = context.graph().projects.list()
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
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(id, query) {
        files = dir.walkTopDown().filter { file ->
            file.isFile && "snapshots" !in file.path && "build-dex" !in file.path &&
                file.name !in setOf("apkeditor.json", "archive-info.json", "uncompressed-files.json", "path-map.json") &&
                (query.isBlank() || file.name.contains(query, true))
        }.take(400).toList()
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text(dir.name, style = MaterialTheme.typography.headlineSmall)
        var editor by remember { mutableStateOf<String?>(null) }
        Row {
            TextButton(onClick = {
                val request = pipelineRequest(workDataOf("op" to "build", "projectId" to id, "name" to id))
                WorkManager.getInstance(context).enqueue(request)
                onJob(request.id)
            }) { Text("Rebuild and sign") }
            TextButton(onClick = { Snapshots.take(dir, note.ifBlank { "Manual snapshot" }) }) { Text("Snapshot") }
            TextButton(onClick = { editor = "strings" }) { Text("Strings") }
            TextButton(onClick = { editor = "colors" }) { Text("Colors") }
            TextButton(onClick = { editor = "dimens" }) { Text("Dimens") }
            TextButton(onClick = { editor = "images" }) { Text("Images") }
            TextButton(onClick = { editor = "manifest" }) { Text("Manifest") }
            TextButton(onClick = { editor = null }) { Text("Files") }
            TextButton(onClick = onAssistant) { Text("Assistant") }
        }
        if (editor != null) {
            ResourceEditor(dir, editor!!)
            return@Column
        }
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Snapshot note") }, singleLine = true)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Filter files") }, singleLine = true)
        val snaps = remember(files) { Snapshots.list(dir) }
        if (snaps.isNotEmpty()) {
            Text("Snapshots", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
            snaps.take(6).forEach { snap ->
                TextButton(onClick = { Snapshots.restore(dir, snap) }) { Text("Restore ${snap.name}") }
            }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(files, key = { it.absolutePath }) { file ->
                val rel = file.relativeTo(dir).path
                QuietRow(file.name, rel, Icons.Outlined.Description, onClick = { onEdit(id, rel) })
                Hairline()
            }
        }
    }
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
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Build", style = MaterialTheme.typography.headlineSmall)
        val state = info?.state?.name ?: "Waiting"
        Text(state, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(info?.progress?.getString("stage") ?: info?.outputData?.getString("message").orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (info?.state == androidx.work.WorkInfo.State.RUNNING || info == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
        }
        info?.outputData?.getString("apk")?.let { path ->
            TextButton(onClick = { com.apkeditor.system.ApkInstaller.install(context, listOf(File(path))) }) { Text("Install") }
            TextButton(onClick = {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("application/vnd.android.package-archive")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(android.content.Intent.createChooser(send, "Share package"))
            }) { Text("Share") }
        }
        info?.outputData?.getString("projectId")?.let { project ->
            TextButton(onClick = { onProject(project) }) { Text("Open project") }
        }
        info?.outputData?.getString("error")?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(log.takeLast(4000), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        TextButton(onClick = {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("build log", log))
        }) { Text("Copy log") }
    }
}
