package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

private val tools = listOf(
    "analyze" to "Analyze a package",
    "compare" to "Compare two packages",
    "patches" to "Patch recipes",
        "native" to "Native libraries",
        "optimize" to "Optimize a package",
    "intents" to "Intent tester",
    "terminal" to "Terminal",
    "logcat" to "Logcat",
    "processes" to "Processes",
    "debloat" to "Optional system packages",
    "monitor" to "Resource monitor",
    "trash" to "Recycle bin",
    "calls" to "Calls and messages",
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
fun ToolsScreen(wide: Boolean) {
    var selected by remember { mutableStateOf("") }
    if (!wide) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("Tools", style = MaterialTheme.typography.headlineSmall)
            Panel(Modifier.padding(top = 12.dp)) {
                tools.forEachIndexed { index, tool ->
                    if (index > 0) Hairline()
                    QuietRow(tool.second, onClick = { selected = if (selected == tool.first) "" else tool.first })
                    if (selected == tool.first) ToolBody(tool.first)
                }
            }
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(0.34f).verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Tools", style = MaterialTheme.typography.headlineSmall)
                tools.forEach { tool ->
                    QuietRow(tool.second, onClick = { selected = tool.first })
                    Hairline()
                }
            }
            Column(Modifier.weight(0.66f).verticalScroll(rememberScrollState()).padding(20.dp)) {
                ToolBody(selected)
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
        "monitor" -> MonitorTool()
        "trash" -> TrashTool()
        "calls" -> CallsTool()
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
    Text("Analyzer", style = MaterialTheme.typography.titleLarge)
    TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Choose package") }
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
    Text("Compare", style = MaterialTheme.typography.titleLarge)
    Row {
        TextButton(onClick = { which = true; pick.launch(arrayOf("*/*")) }) { Text(left?.name ?: "Left package") }
        TextButton(onClick = { which = false; pick.launch(arrayOf("*/*")) }) { Text(right?.name ?: "Right package") }
    }
    TextButton(onClick = {
        val a = left ?: return@TextButton
        val b = right ?: return@TextButton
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
    }) { Text("Compare files") }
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
    Text("Patches", style = MaterialTheme.typography.titleLarge)
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    recipes.forEach { recipe ->
        QuietRow(recipe.name, "${recipe.glob}  ${recipe.find}", onClick = {
            val project = context.graph().projects.list().firstOrNull()
            if (project == null) message = "Open a project first."
            else message = "Updated ${PatchEngine.apply(project.dir(context), recipe)} files in ${project.name}."
        })
    }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Recipe name") }, singleLine = true)
    OutlinedTextField(glob, { glob = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("File match") }, singleLine = true)
    OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Find") })
    OutlinedTextField(replace, { replace = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Replace") })
    TextButton(onClick = {
        if (name.isBlank() || find.isBlank()) return@TextButton
        val recipe = PatchRecipe(UUID.randomUUID().toString().take(8), name, "", glob, find, replace, false)
        recipes = recipes + recipe
        writeRecipes(file, recipes)
        name = ""; find = ""; replace = ""
    }) { Text("Save recipe") }
    SectionLabel("Search smali")
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf("") }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Class, method, or text") }, singleLine = true)
    TextButton(onClick = {
        val project = context.graph().projects.list().firstOrNull() ?: return@TextButton
        val found = DexSearch.search(project.dir(context), query, regex = false, declarationsOnly = false)
        hits = found.take(40).joinToString("\n") { "${File(it.file).name}:${it.line}  ${it.text}" }.ifBlank { "No matches." }
    }) { Text("Search newest project") }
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
    Text("Native libraries", style = MaterialTheme.typography.titleLarge)
    TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Choose package") }
    libs.groupBy { it.abi }.forEach { (abi, group) ->
        SectionLabel("$abi  ·  ${formatSize(group.sumOf { it.bytes })}")
        group.forEach { lib ->
            Text(lib.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium)
            Text(lib.symbols.take(6).joinToString { it.name }.ifBlank { lib.note ?: "No exported symbols read" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    var drop by remember { mutableStateOf(setOf<String>()) }
    libs.map { it.abi }.distinct().forEach { abi ->
        TextButton(onClick = { drop = if (abi in drop) drop - abi else drop + abi }) {
            Text(if (abi in drop) "Keep $abi out" else "Drop $abi")
        }
    }
    TextButton(onClick = {
        val project = context.graph().projects.list().firstOrNull()
        if (project == null || drop.isEmpty()) return@TextButton
        var removed = 0
        drop.forEach { abi ->
            project.dir(context).walkTopDown().filter { it.isDirectory && it.name == abi && it.parentFile?.name == "lib" }.forEach {
                it.deleteRecursively()
                removed++
            }
        }
        libs = emptyList()
    }) { Text("Remove dropped ABIs from the newest project") }
}

@Composable
private fun IntentTool() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf(Intent.ACTION_VIEW) }
    var data by remember { mutableStateOf("https://example.com") }
    var component by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    Text("Intent tester", style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(action, { action = it }, Modifier.fillMaxWidth(), label = { Text("Action") }, singleLine = true)
    OutlinedTextField(data, { data = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Data") }, singleLine = true)
    OutlinedTextField(component, { component = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Component pkg/class") }, singleLine = true)
    TextButton(onClick = {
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
    }) { Text("Send") }
    TextButton(onClick = {
        val cmd = buildString {
            append("am start -a ").append(action)
            if (data.isNotBlank()) append(" -d ").append(data)
            if (component.isNotBlank()) append(" -n ").append(component)
        }
        scope.launch {
            val result = context.graph().elevation.exec(cmd)
            message = listOf(result.out, result.err).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Exit ${result.code}" }
        }
    }) { Text("Send with Shizuku or root") }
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
    Text("Optimizer", style = MaterialTheme.typography.titleLarge)
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Optimize and sign") }
}

@Composable
private fun ShellTool(title: String, preset: String) {
    val context = LocalContext.current
    var command by remember { mutableStateOf(preset) }
    var output by remember { mutableStateOf("Shizuku or root runs the command. Nothing here is sent off the device.") }
    val scope = rememberCoroutineScope()
    Text(title, style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(command, { command = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Command") })
    TextButton(onClick = {
        scope.launch {
            val result = context.graph().elevation.exec(command)
            output = listOf(result.out, result.err).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Exit ${result.code}" }
        }
    }) { Text("Run") }
    MonoBlock(output, Modifier.padding(top = 8.dp))
}

@Composable
private fun DebloatTool() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    var output by remember { mutableStateOf("Disable is reversible with pm enable. Nothing is selected until you choose it.") }
    val scope = rememberCoroutineScope()
    Text("Optional packages", style = MaterialTheme.typography.titleLarge)
    Text(output, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    optionalPackages.forEach { (pkg, label) ->
        QuietRow(label, pkg, trailing = if (pkg in selected) "Selected" else "", onClick = {
            selected = if (pkg in selected) selected - pkg else selected + pkg
        })
    }
    TextButton(onClick = {
        scope.launch {
            val lines = selected.map { pkg ->
                val result = context.graph().elevation.exec("pm disable-user --user 0 $pkg")
                "$pkg ${if (result.ok) "disabled" else result.err.ifBlank { "failed" }}"
            }
            output = lines.joinToString("\n").ifBlank { "Nothing selected." }
        }
    }) { Text("Disable selected") }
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
