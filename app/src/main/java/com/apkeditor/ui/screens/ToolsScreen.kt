package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import com.apkeditor.ui.Field
import com.apkeditor.ui.ScreenHeader
import com.apkeditor.ui.pageGutter
import com.apkeditor.ui.theme.Space
import com.apkeditor.work.RecoveryScan
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.engine.Analyzer
import com.apkeditor.engine.ApkCompare
import com.apkeditor.engine.ApkReport
import com.apkeditor.engine.DexSearch
import com.apkeditor.engine.NativeLib
import com.apkeditor.engine.NativeLibs
import com.apkeditor.engine.PatchEngine
import com.apkeditor.engine.PatchRecipe
import com.apkeditor.engine.ResourceMap
import com.apkeditor.ui.BarChart
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.Panel
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private data class ToolEntry(val id: String, val name: String, val description: String, val icon: ImageVector)

private val toolGroups = listOf(
    "Recovery" to listOf(
        ToolEntry("deep", "Deep scan", "Hidden, trashed, and lost files", Icons.Outlined.Search),
        ToolEntry("trash", "Recycle bin", "Deleted projects and quick storage scan", Icons.Outlined.Delete),
        ToolEntry("calls", "Calls and messages", "Preview and back up available records", Icons.Outlined.Phone),
    ),
    "APK workbench" to listOf(
        ToolEntry("analyze", "Analyze a package", "Manifest, signatures, and permissions", Icons.Outlined.Analytics),
        ToolEntry("compare", "Compare two packages", "Compare files and manifest changes", Icons.Outlined.Compare),
        ToolEntry("patches", "Patch recipes", "Review and apply saved changes", Icons.Outlined.Build),
        ToolEntry("native", "Native libraries", "Inspect included native binaries", Icons.Outlined.Memory),
        ToolEntry("optimize", "Optimize a package", "Choose architectures and align files", Icons.Outlined.Tune),
    ),
    "Device" to listOf(
        ToolEntry("monitor", "Resource monitor", "Memory, CPU, and network usage", Icons.Outlined.Speed),
        ToolEntry("intents", "Intent tester", "Open a component or send an intent", Icons.Outlined.FolderOpen),
        ToolEntry("terminal", "Terminal", "Run a command through Shizuku or root", Icons.Outlined.Terminal),
        ToolEntry("logcat", "Logcat", "View recent Android logs", Icons.Outlined.Terminal),
        ToolEntry("processes", "Processes", "List processes on this device", Icons.Outlined.Memory),
        ToolEntry("debloat", "Optional system packages", "Inspect optional preinstalled apps", Icons.Outlined.Tune),
    ),
)

private val optionalPackages = listOf(
    "com.facebook.system" to "Facebook system companion",
    "com.facebook.appmanager" to "Facebook app manager",
    "com.microsoft.skydrive" to "Microsoft OneDrive stub",
    "com.netflix.partner.activation" to "Netflix activation",
    "com.android.bookmarkprovider" to "Bookmark provider",
    "com.android.egg" to "Android easter egg",
    "com.google.android.apps.tachyon" to "Google Meet",
    "com.google.android.videos" to "Google TV",
)

@Composable
fun ToolsScreen(wide: Boolean, initialTool: String = "") {
    var selected by rememberSaveable(initialTool) { mutableStateOf(initialTool) }
    var query by rememberSaveable { mutableStateOf("") }
    val deep by rememberRecoveryWork(RecoveryScan.Deep)
    val quick by rememberRecoveryWork(RecoveryScan.Quick)
    val running = buildSet {
        if (deep?.state?.isFinished == false) add("deep")
        if (quick?.state?.isFinished == false) add("trash")
    }
    BackHandler(enabled = selected.isNotEmpty()) { selected = "" }
    if (selected.isBlank()) {
        ToolsDirectory(query, { query = it }, running, onOpen = { selected = it })
    } else if (wide) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.36f).fillMaxHeight()) {
                ToolsDirectory(query, { query = it }, running, onOpen = { selected = it })
            }
            Box(Modifier.weight(0.64f).fillMaxHeight()) {
                ToolHost(selected, onBack = { selected = "" })
            }
        }
    } else {
        ToolHost(selected, onBack = { selected = "" })
    }
}

@Composable
internal fun ToolsDirectory(
    query: String,
    onQuery: (String) -> Unit,
    running: Set<String>,
    onOpen: (String) -> Unit,
) {
    val gutter = pageGutter()
    val term = query.trim()
    val groups = remember(term) {
        toolGroups.map { (label, tools) ->
            label to tools.filter { it.name.contains(term, true) || it.description.contains(term, true) || label.contains(term, true) }
        }.filter { it.second.isNotEmpty() }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Tools", if (running.isEmpty()) null else "${running.size} active ${if (running.size == 1) "scan" else "scans"}")
        Field(query, onQuery, "Find a tool", Modifier.padding(horizontal = gutter, vertical = Space.x3),
            clearable = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = {})
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = if (maxWidth >= 620.dp) 2 else 1
            LazyColumn(
                contentPadding = PaddingValues(start = gutter, end = gutter, bottom = Space.x8),
                verticalArrangement = Arrangement.spacedBy(Space.x2),
            ) {
                if (groups.isEmpty()) item {
                    com.apkeditor.ui.EmptyState("No matching tools", "Try a tool name or search for recovery, APK, or device.", Icons.Outlined.Search)
                }
                groups.forEach { (label, entries) ->
                    item { SectionLabel(label) }
                    items(entries.chunked(columns)) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                            row.forEach { tool ->
                                Panel(Modifier.weight(1f)) {
                                    QuietRow(tool.name, tool.description, tool.icon, trailing = if (tool.id in running) "Scanning" else null,
                                        onClick = { onOpen(tool.id) })
                                }
                            }
                            if (row.size < columns) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolHost(id: String, onBack: (() -> Unit)?) {
    when (id) {
        "monitor" -> MonitorTool(onBack)
        "trash" -> TrashTool(onBack)
        "deep" -> DeepScanTool(onBack)
        "calls" -> CallsTool(onBack)
        else -> Column(Modifier.fillMaxSize()) {
            com.apkeditor.ui.ScreenHeader(toolGroups.asSequence().flatMap { it.second.asSequence() }.firstOrNull { it.id == id }?.name ?: "Tool", onBack = onBack)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = com.apkeditor.ui.pageGutter())
                    .padding(bottom = com.apkeditor.ui.theme.Space.x8),
            ) {
                ToolBody(id)
            }
        }
    }
}

@Composable
private fun ToolBody(id: String) {
    when (id) {
        "analyze" -> AnalyzeTool()
        "compare" -> CompareTool()
        "patches" -> PatchTool()
        "native" -> NativeTool()
        "optimize" -> OptimizeTool()
        "intents" -> IntentTool()
        "terminal" -> ShellTool("Terminal", "")
        "logcat" -> ShellTool("Logcat", "logcat -d -t 200")
        "processes" -> ShellTool("Processes", "ps -A")
        "debloat" -> DebloatTool()
    }
}

@Composable
private fun AnalyzeTool() {
    val context = LocalContext.current
    var report by remember { mutableStateOf<ApkReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = copyToCache(context, uri)
            val result = withContext(Dispatchers.IO) { runCatching { Analyzer.analyze(file) } }
            result.onSuccess { report = it }.onFailure { error = it.message }
        }
    }
    Text("Analyzer", style = MaterialTheme.typography.titleMedium)
    com.apkeditor.ui.QuietButton("Choose package") { pick.launch(arrayOf("*/*")) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    report?.let { item ->
        Text("${item.packageName}  ·  risk ${item.riskScore}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text("Schemes ${item.schemes.joinToString().ifBlank { "none" }}  ·  verified ${item.verified}", style = MaterialTheme.typography.bodySmall)
        item.certSha256.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        SectionLabel("Permission weight")
        BarChart(item.permissions.filter { it.weight > 0 }.map { it.name.substringAfterLast('.') to it.weight.toFloat() })
        SectionLabel("ABIs")
        item.abis.forEach { Text("${it.abi}  ${it.files} files  ${formatSize(it.bytes)}", style = MaterialTheme.typography.bodyMedium) }
        SectionLabel("Trackers")
        Text(item.trackers.joinToString().ifBlank { "None of the known SDK names were found." }, style = MaterialTheme.typography.bodyMedium)
        SectionLabel("Secrets")
        Text(if (item.secrets.isEmpty()) "No matched key patterns." else item.secrets.joinToString("\n") { "${it.kind}: ${it.value}" }, style = MaterialTheme.typography.bodySmall)
        SectionLabel("Network surface")
        Text("Cleartext ${item.network.usesCleartext ?: "unset"}", style = MaterialTheme.typography.bodyMedium)
        item.network.urls.take(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("${item.activities.size} activities, ${item.services.size} services, ${item.receivers.size} receivers, ${item.providers.size} providers", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun CompareTool() {
    val context = LocalContext.current
    var left by remember { mutableStateOf<File?>(null) }
    var right by remember { mutableStateOf<File?>(null) }
    var which by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val file = copyToCache(context, uri)
        if (which) left = file else right = file
    }
    Text("Compare", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        com.apkeditor.ui.QuietButton(left?.name ?: "Left package") { which = true; pick.launch(arrayOf("*/*")) }
        com.apkeditor.ui.QuietButton(right?.name ?: "Right package") { which = false; pick.launch(arrayOf("*/*")) }
    }
    com.apkeditor.ui.PrimaryButton("Compare files", Modifier.padding(top = 8.dp)) {
        val a = left ?: return@PrimaryButton
        val b = right ?: return@PrimaryButton
        scope.launch {
            text = withContext(Dispatchers.IO) {
                val report = ApkCompare.compare(a, b, smali = false)
                buildString {
                    appendLine("Only left: ${report.onlyLeft.size}")
                    report.onlyLeft.take(30).forEach { appendLine("  $it") }
                    appendLine("Only right: ${report.onlyRight.size}")
                    report.onlyRight.take(30).forEach { appendLine("  $it") }
                    appendLine("Changed: ${report.changed.size}, unchanged ${report.same}")
                    report.changed.take(40).forEach { appendLine("  $it") }
                    report.manifestDiffs.forEach { appendLine(it) }
                }
            }
        }
    }
    if (text.isNotBlank()) MonoBlock(text, Modifier.padding(top = 8.dp))
}

@Composable
private fun PatchTool() {
    val context = LocalContext.current
    val file = remember { File(context.filesDir, "recipes.json") }
    var recipes by remember { mutableStateOf(readRecipes(file)) }
    var name by remember { mutableStateOf("") }
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var glob by remember { mutableStateOf("*.smali") }
    var message by remember { mutableStateOf("Recipes are your own find-and-replace scripts. License bypass and signature spoof presets are not included.") }
    Text("Patches", style = MaterialTheme.typography.titleMedium)
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    recipes.forEach { recipe ->
        QuietRow(recipe.name, "${recipe.glob}  ${recipe.find}", onClick = {
            val project = context.graph().projects.list().firstOrNull()
            if (project == null) message = "Open a project first."
            else message = "Updated ${PatchEngine.apply(project.dir(context), recipe)} files in ${project.name}."
        })
    }
    com.apkeditor.ui.Field(name, { name = it }, "Recipe name")
    com.apkeditor.ui.Field(glob, { glob = it }, "File match", Modifier.padding(top = 8.dp))
    com.apkeditor.ui.Field(find, { find = it }, "Find", Modifier.padding(top = 8.dp), singleLine = false)
    com.apkeditor.ui.Field(replace, { replace = it }, "Replace", Modifier.padding(top = 8.dp), singleLine = false)
    com.apkeditor.ui.PrimaryButton("Save recipe", Modifier.padding(top = 8.dp)) {
        if (name.isBlank() || find.isBlank()) return@PrimaryButton
        val recipe = PatchRecipe(UUID.randomUUID().toString().take(8), name, "", glob, find, replace, false)
        recipes = recipes + recipe
        writeRecipes(file, recipes)
        name = ""; find = ""; replace = ""
    }
    SectionLabel("Search smali")
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    com.apkeditor.ui.Field(query, { query = it }, "Class, method, or text")
    com.apkeditor.ui.QuietButton("Search newest project", Modifier.padding(top = 8.dp)) {
        scope.launch {
            val project = context.graph().projects.list().firstOrNull()
            if (project == null) {
                hits = "Open a project first."
                return@launch
            }
            hits = withContext(Dispatchers.IO) {
                val found = DexSearch.search(project.dir(context), query, regex = false, declarationsOnly = false)
                found.take(40).joinToString("\n") { "${File(it.file).name}:${it.line}  ${it.text}" }.ifBlank { "No matches." }
            }
        }
    }
    if (hits.isNotBlank()) MonoBlock(hits)
}

@Composable
private fun NativeTool() {
    val context = LocalContext.current
    var libs by remember { mutableStateOf<List<NativeLib>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = copyToCache(context, uri)
            libs = withContext(Dispatchers.IO) { NativeLibs.inspect(file) }
        }
    }
    Text("Native libraries", style = MaterialTheme.typography.titleMedium)
    com.apkeditor.ui.QuietButton("Choose package") { pick.launch(arrayOf("*/*")) }
    libs.groupBy { it.abi }.forEach { (abi, group) ->
        SectionLabel("$abi  ·  ${formatSize(group.sumOf { it.bytes })}")
        group.forEach { lib ->
            Text(lib.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium)
            Text(lib.symbols.take(6).joinToString { it.name }.ifBlank { lib.note ?: "No exported symbols read" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    var drop by remember { mutableStateOf(setOf<String>()) }
    libs.map { it.abi }.distinct().forEach { abi ->
        com.apkeditor.ui.QuietButton(if (abi in drop) "Keep $abi out" else "Drop $abi", Modifier.padding(top = 4.dp)) {
            drop = if (abi in drop) drop - abi else drop + abi
        }
    }
    com.apkeditor.ui.QuietButton("Remove dropped ABIs", Modifier.padding(top = 8.dp)) {
        val project = context.graph().projects.list().firstOrNull()
        if (project == null || drop.isEmpty()) return@QuietButton
        var removed = 0
        drop.forEach { abi ->
            project.dir(context).walkTopDown().filter { it.isDirectory && it.name == abi && it.parentFile?.name == "lib" }.forEach {
                it.deleteRecursively()
                removed++
            }
        }
        libs = emptyList()
    }
}

@Composable
private fun IntentTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf(Intent.ACTION_VIEW) }
    var data by remember { mutableStateOf("https://example.com") }
    var component by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    Text("Intent tester", style = MaterialTheme.typography.titleMedium)
    com.apkeditor.ui.Field(action, { action = it }, "Action")
    com.apkeditor.ui.Field(data, { data = it }, "Data", Modifier.padding(top = 8.dp))
    com.apkeditor.ui.Field(component, { component = it }, "Component pkg/class", Modifier.padding(top = 8.dp))
    com.apkeditor.ui.PrimaryButton("Send", Modifier.padding(top = 8.dp)) {
        runCatching {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (data.isNotBlank()) intent.data = Uri.parse(data)
            if (component.contains("/")) {
                val pkg = component.substringBefore("/")
                val cls = component.substringAfter("/")
                intent.component = android.content.ComponentName(pkg, if (cls.startsWith(".")) pkg + cls else cls)
            }
            context.startActivity(intent)
        }.onFailure { message = it.message ?: "Could not send the intent" }
    }
    com.apkeditor.ui.QuietButton("Send with Shizuku or root", Modifier.padding(top = 8.dp)) {
        val cmd = buildString {
            append("am start -a ").append(action)
            if (data.isNotBlank()) append(" -d ").append(data)
            if (component.isNotBlank()) append(" -n ").append(component)
        }
        scope.launch {
            val result = context.graph().elevation.exec(cmd)
            message = listOf(result.out, result.err).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Exit ${result.code}" }
        }
    }
    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun OptimizeTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("Recompresses entries, keeps resources.arsc stored and aligned, then signs.") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val input = copyToCache(context, uri)
            val out = withContext(Dispatchers.IO) {
                val aligned = File(context.cacheDir, "optimized-aligned.apk")
                com.apkeditor.engine.ZipAligner.align(input, aligned, recompress = true)
                val key = context.graph().keys.active()
                val signed = File(context.graph().outputDir, "${input.nameWithoutExtension}-optimized.apk")
                com.apkeditor.engine.ApkSigning.sign(
                    aligned,
                    signed,
                    com.apkeditor.engine.SignRequest(key.file, key.password, key.alias, key.password),
                    26,
                )
                signed
            }
            message = "Wrote ${out.absolutePath} (${out.length()} bytes)"
        }
    }
    Text("Optimizer", style = MaterialTheme.typography.titleMedium)
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    com.apkeditor.ui.PrimaryButton("Optimize and sign") { pick.launch(arrayOf("*/*")) }
}

@Composable
private fun ShellTool(title: String, preset: String) {
    val context = LocalContext.current
    var command by remember { mutableStateOf(preset) }
    var output by remember { mutableStateOf("Shizuku or root runs the command. Nothing here is sent off the device.") }
    val scope = rememberCoroutineScope()
    Text(title, style = MaterialTheme.typography.titleMedium)
    com.apkeditor.ui.Field(command, { command = it }, "Command", Modifier.padding(top = 8.dp), singleLine = false)
    com.apkeditor.ui.PrimaryButton("Run", Modifier.padding(top = 8.dp)) {
        scope.launch {
            val result = context.graph().elevation.exec(command)
            output = listOf(result.out, result.err).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Exit ${result.code}" }
        }
    }
    MonoBlock(output, Modifier.padding(top = 8.dp))
}

@Composable
private fun DebloatTool() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    var output by remember { mutableStateOf("Disable is reversible with pm enable. Nothing is selected until you choose it.") }
    val scope = rememberCoroutineScope()
    Text("Optional packages", style = MaterialTheme.typography.titleMedium)
    Text(output, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    optionalPackages.forEach { (pkg, label) ->
        QuietRow(label, pkg, trailing = if (pkg in selected) "Selected" else "", onClick = {
            selected = if (pkg in selected) selected - pkg else selected + pkg
        })
    }
    com.apkeditor.ui.QuietButton("Disable selected", Modifier.padding(top = 8.dp)) {
        scope.launch {
            val lines = selected.map { pkg ->
                val result = context.graph().elevation.exec("pm disable-user --user 0 $pkg")
                "$pkg ${if (result.ok) "disabled" else result.err.ifBlank { "failed" }}"
            }
            output = lines.joinToString("\n").ifBlank { "Nothing selected." }
        }
    }
}

private fun copyToCache(context: android.content.Context, uri: android.net.Uri): File {
    val dest = File(context.cacheDir, "picked-${System.currentTimeMillis()}.apk")
    context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
    return dest
}

private fun readRecipes(file: File): List<PatchRecipe> {
    if (!file.isFile) return emptyList()
    val array = JSONArray(file.readText())
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        PatchRecipe(o.getString("id"), o.getString("name"), "", o.optString("glob"), o.optString("find"), o.optString("replace"), false)
    }
}

private fun writeRecipes(file: File, recipes: List<PatchRecipe>) {
    val array = JSONArray()
    recipes.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("glob", it.glob).put("find", it.find).put("replace", it.replace)) }
    file.writeText(array.toString())
}
