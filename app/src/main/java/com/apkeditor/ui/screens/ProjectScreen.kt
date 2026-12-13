package com.apkeditor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.apkeditor.core.graph
import com.apkeditor.core.ProjectRecord
import com.apkeditor.ui.theme.Space
import com.apkeditor.ui.Field
import com.apkeditor.ui.Panel
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.pageGutter
import com.apkeditor.system.installApks
import com.apkeditor.engine.Snapshots
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.QuietRow
import com.apkeditor.work.pipelineRequest
import java.io.File

@Composable
fun ProjectsScreen(wide: Boolean, onJob: (java.util.UUID) -> Unit = {}, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ProjectRecord>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ProjectRecord?>(null) }
    val manager = remember(context) { WorkManager.getInstance(context) }
    val decodes by remember(manager) { manager.getWorkInfosByTagFlow("pipeline-decode") }.collectAsState(emptyList())
    val active = decodes.filterNot { it.state.isFinished }
    var refresh by remember { mutableStateOf(0) }
    com.apkeditor.ui.OnResume { refresh++ }
    LaunchedEffect(refresh, active.map { it.id }) {
        items = withContext(Dispatchers.IO) { runCatching { context.graph().projects.list() }.getOrDefault(emptyList()) }
        loaded = true
    }
    ProjectsBody(items, active.map { it.id to (it.progress.getString("label") ?: "Decoding package") }, wide, onOpen, onJob, loaded) {
        selected = it
    }
    selected?.let { project ->
        AlertDialog(
            onDismissRequest = { if (!removing) selected = null },
            title = { Text("Move ${project.name} to the bin?") },
            text = { Text("You can restore the workspace from Recycle Bin within 14 days.") },
            confirmButton = {
                PrimaryButton("Move to bin", enabled = !removing) {
                    removing = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { context.graph().projects.remove(project.id) } }
                        removing = false
                        if (result.isSuccess) {
                            refresh++
                            selected = null
                        }
                        context.graph().ui.show(result.exceptionOrNull()?.message ?: "Project moved to Recycle Bin")
                    }
                }
            },
            dismissButton = { if (!removing) QuietButton("Cancel") { selected = null } },
        )
    }
}

@Composable
internal fun ProjectsBody(
    projects: List<ProjectRecord>,
    decoding: List<Pair<java.util.UUID, String>>,
    wide: Boolean,
    onOpen: (String) -> Unit,
    onJob: (java.util.UUID) -> Unit,
    loaded: Boolean = true,
    onRemove: (ProjectRecord) -> Unit,
) {
    val gutter = pageGutter()
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = projects.filter { it.name.contains(query.trim(), true) || it.packageName.contains(query.trim(), true) }
    Column(Modifier.fillMaxSize()) {
        com.apkeditor.ui.ScreenHeader("Projects", "${projects.size} ${if (projects.size == 1) "workspace" else "workspaces"}")
        Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
            Field(query, { query = it }, "Search projects", Modifier.padding(top = Space.x3), clearable = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = {})
            LazyColumn(contentPadding = PaddingValues(top = Space.x3, bottom = Space.x8),
                verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                if (decoding.isNotEmpty()) item {
                    SectionLabel("Decoding")
                    Panel {
                        decoding.forEach { (id, name) ->
                            QuietRow(name, "Open progress and cancellation controls", Icons.Outlined.Description, onClick = { onJob(id) })
                        }
                    }
                }
                if (!loaded) item { com.apkeditor.ui.LoadingLine("Loading projects") }
                else if (filtered.isEmpty()) item {
                    Panel {
                        com.apkeditor.ui.EmptyState(
                            if (projects.isEmpty()) "No projects yet" else "No projects match",
                            if (projects.isEmpty()) "Open an APK and choose Decompile project." else "Search by project or package name.",
                            Icons.Outlined.Folder,
                        )
                    }
                } else {
                    item { SectionLabel("Workspaces") }
                    if (wide) {
                        items(filtered.chunked(2)) { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                                pair.forEach { project ->
                                    ProjectCard(project, Modifier.weight(1f), onOpen, onRemove)
                                }
                                if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(filtered, key = ProjectRecord::id) { project -> ProjectCard(project, Modifier, onOpen, onRemove) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(project: ProjectRecord, modifier: Modifier, onOpen: (String) -> Unit, onRemove: (ProjectRecord) -> Unit) {
    Panel(modifier) {
        QuietRow(project.name, project.packageName.ifBlank { "Package name unavailable" }, Icons.Outlined.Folder, trailing = "Open",
            onClick = { onOpen(project.id) })
        Row(Modifier.padding(start = Space.x3, bottom = Space.x2), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            androidx.compose.material3.TextButton(onClick = { onRemove(project) }) { Text("Move to bin") }
        }
    }
}

@Composable
fun ProjectScreen(
    id: String,
    wide: Boolean,
    onEdit: (String, String) -> Unit,
    onJob: (java.util.UUID) -> Unit,
    onAssistant: (String?) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val dir = remember(id) { File(context.filesDir, "projects/$id") }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable(id) { mutableStateOf("") }
    var debounced by remember { mutableStateOf("") }
    var nodes by remember { mutableStateOf<List<com.apkeditor.engine.ProjectFiles.Node>>(emptyList()) }
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    var selected by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var note by rememberSaveable(id) { mutableStateOf("") }
    var record by remember(id) { mutableStateOf<ProjectRecord?>(null) }
    var snaps by remember(id) { mutableStateOf<List<File>>(emptyList()) }
    var indexRevision by remember(id) { mutableStateOf(0) }
    var indexedOnce by remember(id) { mutableStateOf(false) }
    var snapshotBusy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<File?>(null) }
    var editor by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val title = record?.name ?: "Project"
    com.apkeditor.ui.OnResume { indexRevision++ }
    LaunchedEffect(query) {
        delay(150)
        debounced = query.trim()
    }
    LaunchedEffect(id, indexRevision) {
        val (indexed, snapshots, project) = withContext(Dispatchers.IO) {
            Triple(com.apkeditor.engine.ProjectFiles.index(dir), Snapshots.list(dir),
                context.graph().projects.list().firstOrNull { it.id == id })
        }
        nodes = indexed
        snaps = snapshots
        record = project
        if (!indexedOnce) {
            indexedOnce = true
            collapsed = indexed.filter { it.directory && it.path.contains('/') }.map { it.path }.toSet()
        }
    }

    fun snapshotAction(action: () -> Unit, message: String) {
        if (snapshotBusy) return
        snapshotBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(action) }
            snapshotBusy = false
            indexRevision++
            context.graph().ui.show(result.exceptionOrNull()?.message ?: message)
        }
    }

    pendingRestore?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore this snapshot?") },
            text = { Text("The snapshot will replace the current project files.") },
            confirmButton = {
                PrimaryButton("Restore") {
                    pendingRestore = null
                    snapshotAction({ Snapshots.restore(dir, snapshot) }, "Snapshot restored")
                }
            },
            dismissButton = { QuietButton("Cancel") { pendingRestore = null } },
        )
    }
    val activeEditor = editor
    if (activeEditor != null) {
        BackHandler { editor = null }
        Column(Modifier.fillMaxSize()) {
            com.apkeditor.ui.ScreenHeader(activeEditor.replaceFirstChar { it.uppercase() }, title,
                onBack = { editor = null })
            Column(Modifier.padding(horizontal = pageGutter()).weight(1f)) {
                if (activeEditor == "snapshots") {
                    com.apkeditor.ui.studio.ProjectSnapshots(note, { note = it }, snaps.map { it.name },
                        onSnapshot = { snapshotAction({ Snapshots.take(dir, note.ifBlank { "Manual snapshot" }); Unit }, "Snapshot taken") },
                        onRestore = { name -> pendingRestore = snaps.firstOrNull { it.name == name } },
                        busy = snapshotBusy)
                } else {
                    ResourceEditor(dir, activeEditor,
                        onManifestRestored = { indexRevision++ },
                        onOpenManifest = { onEdit(id, "AndroidManifest.xml") })
                }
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
            expanded = debounced.isNotBlank() || node.path !in collapsed,
        )
    }
    com.apkeditor.ui.studio.ProjectBody(
        title = title,
        query = query,
        onQuery = { query = it },
        note = note,
        onNote = { note = it },
        files = tree,
        selected = selected,
        onOpen = open@{ rel ->
            if (snapshotBusy) return@open
            selected = rel
            onEdit(id, rel)
        },
        onRebuild = {
            val request = pipelineRequest(workDataOf("op" to "build", "projectId" to id, "name" to id))
            WorkManager.getInstance(context).enqueue(request)
            onJob(request.id)
        },
        onSnapshot = { snapshotAction({ Snapshots.take(dir, note.ifBlank { "Manual snapshot" }); Unit }, "Snapshot taken") },
        onKind = kind@{ kind ->
            if (snapshotBusy) return@kind
            when (kind) {
                "files" -> editor = null
                "strings", "colors", "manifest", "snapshots" -> editor = kind
                else -> Unit
            }
        },
        onAssistant = { if (!snapshotBusy) onAssistant(selected?.takeIf { path -> nodes.any { it.path == path && !it.directory } }) },
        snapshots = snaps.map { it.name },
        onToggle = { path ->
            collapsed = if (path in collapsed) collapsed - path else collapsed + path
            selected = path
        },
        crumb = record?.packageName?.ifBlank { null } ?: "${nodes.count { !it.directory }} files",
        onRestore = { name -> pendingRestore = snaps.firstOrNull { it.name == name } },
        onBack = onBack, snapshotsBusy = snapshotBusy, wideLayout = wide,
    )
}

@Composable
fun JobScreen(entryId: String, onProject: (String) -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val id = remember(entryId) { runCatching { java.util.UUID.fromString(entryId) }.getOrNull() }
    val info by androidx.compose.runtime.produceState<androidx.work.WorkInfo?>(null, id) {
        if (id == null) return@produceState
        WorkManager.getInstance(context).getWorkInfoByIdFlow(id).collect { value = it }
    }
    val tail = remember(entryId) { com.apkeditor.work.LogTail(File(context.filesDir, "logs/$entryId.log")) }
    var log by remember(entryId) { mutableStateOf("") }
    val running = info?.state?.isFinished == false
    val decoding = info?.tags?.contains("pipeline-decode") == true ||
        info?.progress?.getString("stage")?.startsWith("Decoding") == true
    LaunchedEffect(info?.state, entryId) {
        do {
            log = withContext(Dispatchers.IO) { tail.poll() }
            if (running) delay(500)
        } while (running)
    }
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
            stage = if (info?.state == WorkInfo.State.CANCELLED) {
                if (decoding) "Decoding cancelled" else "Job cancelled"
            }
                else info?.progress?.getString("stage") ?: info?.outputData?.getString("message").orEmpty(),
            running = running,
            log = log.takeLast(4000),
            error = info?.outputData?.getString("error"),
            hasApk = info?.outputData?.getString("apk") != null,
            hasProject = info?.outputData?.getString("projectId") != null,
        ),
        decoding = decoding,
        onBack = onBack,
        onCancel = if (decoding && running && id != null) { { WorkManager.getInstance(context).cancelWorkById(id) } } else null,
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
