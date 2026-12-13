package com.apkeditor.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.apkeditor.core.DeviceApp
import com.apkeditor.core.ProjectRecord
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.core.installedApps
import com.apkeditor.core.materializePackage
import com.apkeditor.engine.Analyzer
import com.apkeditor.engine.ApkReport
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.Panel
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.SectionLabel
import com.apkeditor.work.pipelineRequest
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

@Composable
fun AppsScreen(wide: Boolean, onQuick: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var system by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<DeviceApp>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, system) {
        apps = withContext(Dispatchers.IO) { context.installedApps(system, query) }
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Applications", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true, placeholder = { Text("Name or package") })
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !system, onClick = { system = false }, label = { Text("User") })
            FilterChip(selected = system, onClick = { system = true }, label = { Text("Include system") }, modifier = Modifier.padding(start = 8.dp))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        Text("${apps.size} packages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(apps, key = { it.packageName }) { app ->
                AppRow(app) {
                    scope.launch {
                        busy = true
                        val file = withContext(Dispatchers.IO) { runCatching { context.materializePackage(app) }.getOrNull() }
                        busy = false
                        if (file != null) onQuick(file.absolutePath)
                    }
                }
                Hairline()
            }
        }
    }
}

@Composable
private fun AppRow(app: DeviceApp, onClick: () -> Unit) {
    val context = LocalContext.current
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, app.packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName).toBitmap(48, 48, Bitmap.Config.ARGB_8888).asImageBitmap()
            }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (image != null) Image(image!!, null, Modifier.size(36.dp)) else Icon(Icons.Outlined.Android, null, Modifier.size(36.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text("${app.packageName}  ·  ${app.versionName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(formatSize(app.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick) { Text("Open") }
    }
}

@Composable
fun QuickScreen(path: String, wide: Boolean, onJob: (UUID) -> Unit) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    var report by remember { mutableStateOf<ApkReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var versionName by remember { mutableStateOf("") }
    var versionCode by remember { mutableStateOf("") }
    var minSdk by remember { mutableStateOf("") }
    var targetSdk by remember { mutableStateOf("") }
    var debuggable by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf(true) }
    var extract by remember { mutableStateOf(true) }
    var removePerm by remember { mutableStateOf("") }
    var addPerm by remember { mutableStateOf("") }
    var activityFilter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(path) {
        val loaded = withContext(Dispatchers.IO) { runCatching { Analyzer.analyze(file) } }
        loaded.onSuccess {
            report = it
            label = it.label.orEmpty()
            pkg = it.packageName.orEmpty()
            versionName = it.versionName.orEmpty()
            versionCode = it.versionCode?.toString().orEmpty()
            minSdk = it.minSdk?.toString().orEmpty()
            targetSdk = it.targetSdk?.toString().orEmpty()
            debuggable = it.debuggable
            backup = it.allowBackup ?: true
            extract = it.extractNativeLibs ?: true
        }.onFailure { error = it.message }
    }
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScrollSafe()) {
        Text(file.name, style = MaterialTheme.typography.headlineSmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        report?.let {
            Text("${it.packageName}  ·  ${formatSize(it.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionLabel("Identity")
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Application label") }, singleLine = true)
        OutlinedTextField(pkg, { pkg = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Package name") }, singleLine = true)
        OutlinedTextField(versionName, { versionName = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Version name") }, singleLine = true)
        OutlinedTextField(versionCode, { versionCode = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Version code") }, singleLine = true)
        Row {
            OutlinedTextField(minSdk, { minSdk = it }, Modifier.weight(1f).padding(top = 8.dp, end = 8.dp), label = { Text("Min SDK") }, singleLine = true)
            OutlinedTextField(targetSdk, { targetSdk = it }, Modifier.weight(1f).padding(top = 8.dp), label = { Text("Target SDK") }, singleLine = true)
        }
        SectionLabel("Flags")
        Flag("Debuggable", debuggable) { debuggable = it }
        Flag("Allow backup", backup) { backup = it }
        Flag("Extract native libs", extract) { extract = it }
        SectionLabel("Permissions and components")
        OutlinedTextField(addPerm, { addPerm = it }, Modifier.fillMaxWidth(), label = { Text("Add permission") }, singleLine = true)
        OutlinedTextField(removePerm, { removePerm = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Remove permission") }, singleLine = true)
        OutlinedTextField(activityFilter, { activityFilter = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Remove activities whose name contains") }, singleLine = true)
        report?.permissions?.take(12)?.let { perms ->
            Text(perms.joinToString { it.name.substringAfterLast('.') }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.padding(top = 16.dp)) {
            TextButton(onClick = {
                val spec = JSONObject()
                    .put("label", label)
                    .put("packageName", pkg)
                    .put("versionName", versionName)
                    .put("debuggable", debuggable)
                    .put("allowBackup", backup)
                    .put("extractNativeLibs", extract)
                versionCode.toIntOrNull()?.let { spec.put("versionCode", it) }
                minSdk.toIntOrNull()?.let { spec.put("minSdk", it) }
                targetSdk.toIntOrNull()?.let { spec.put("targetSdk", it) }
                spec.put("addPermissions", if (addPerm.isBlank()) JSONArray() else JSONArray().put(addPerm))
                spec.put("removePermissions", if (removePerm.isBlank()) JSONArray() else JSONArray().put(removePerm))
                spec.put("removeActivityNameContains", if (activityFilter.isBlank()) JSONArray() else JSONArray().put(activityFilter))
                val specFile = File(context.cacheDir, "quick-spec.json").apply { writeText(spec.toString()) }
                val projectId = context.graph().projects.create(file.nameWithoutExtension, pkg).id
                val request = pipelineRequest(workDataOf("op" to "quick", "apk" to file.absolutePath, "spec" to specFile.absolutePath, "projectId" to projectId))
                WorkManager.getInstance(context).enqueue(request)
                onJob(request.id)
            }) { Text("Apply and sign") }
            TextButton(onClick = {
                val record = context.graph().projects.create(file.nameWithoutExtension, pkg)
                val request = pipelineRequest(workDataOf("op" to "decode", "apk" to file.absolutePath, "projectId" to record.id))
                WorkManager.getInstance(context).enqueue(request)
                onJob(request.id)
            }) { Text("Decompile project") }
            val splits = file.parentFile?.listFiles { child ->
                child.isFile && child.extension == "apk" && child.name != file.name &&
                    (child.name == "base.apk" || child.name.startsWith("split-"))
            }.orEmpty()
            if (splits.isNotEmpty()) {
                TextButton(onClick = {
                    scope.launch {
                        val signed = withContext(Dispatchers.IO) {
                            val key = context.graph().keys.active()
                            splits.map { part ->
                                val out = File(context.graph().outputDir, part.name)
                                val aligned = File(context.cacheDir, "align-${part.name}")
                                com.apkeditor.engine.ZipAligner.align(part, aligned)
                                com.apkeditor.engine.ApkSigning.sign(
                                    aligned,
                                    out,
                                    com.apkeditor.engine.SignRequest(key.file, key.password, key.alias, key.password),
                                    26,
                                )
                                out
                            }
                        }
                        com.apkeditor.system.ApkInstaller.install(context, signed)
                    }
                }) { Text("Sign and install splits") }
            }
        }
        SectionLabel("On this device")
        DeviceActions(pkg)
    }
}

@Composable
private fun Flag(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(value, onChange)
    }
}

@Composable
private fun DeviceActions(packageName: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var output by remember { mutableStateOf("PackageInstaller is used for installs. The actions below need Shizuku or root.") }
    if (packageName.isBlank()) return
    Panel {
        listOf(
            "Force stop" to "am force-stop $packageName",
            "Disable" to "pm disable-user --user 0 $packageName",
            "Enable" to "pm enable $packageName",
            "Clear data" to "pm clear $packageName",
            "Backup private data" to "mkdir -p /data/local/tmp && tar -C /data/data -czf /data/local/tmp/$packageName-data.tar.gz $packageName",
            "App ops" to "cmd appops get $packageName",
            "Restrict background" to "cmd appops set $packageName RUN_IN_BACKGROUND ignore",
            "Allow background" to "cmd appops set $packageName RUN_IN_BACKGROUND allow",
        ).forEach { (label, cmd) ->
            QuietRow(label, onClick = { scope.launch { val r = context.graph().elevation.exec(cmd); output = (r.out + "\n" + r.err).trim() } })
            Hairline()
        }
    }
    Text(output, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Modifier.verticalScrollSafe(): Modifier = this.then(Modifier.verticalScroll(rememberScrollState()))
