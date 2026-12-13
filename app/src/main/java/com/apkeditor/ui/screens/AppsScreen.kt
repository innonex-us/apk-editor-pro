package com.apkeditor.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.apkeditor.core.DeviceApp
import com.apkeditor.core.formatSize
import com.apkeditor.system.installApks
import com.apkeditor.core.graph
import com.apkeditor.core.installedApps
import com.apkeditor.core.materializePackage
import com.apkeditor.engine.Analyzer
import com.apkeditor.engine.ApkReport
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
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var catalog by remember { mutableStateOf<List<DeviceApp>>(emptyList()) }
    val iconCache = remember { android.util.LruCache<String, ImageBitmap>(100) }
    val appIcon: @Composable (com.apkeditor.ui.studio.AppRowUi) -> Unit = { row ->
        PackageIcon(row.packageName, iconCache, row.label) { context.packageManager.getApplicationIcon(row.packageName) }
    }
    val apps = remember(catalog, query, system) {
        val term = query.trim()
        catalog.filter { (system || !it.system) && (it.label.contains(term, true) || it.packageName.contains(term, true)) }
    }
    var busy by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("PackageInstaller is used for installs. Device actions need Shizuku or root.") }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    com.apkeditor.ui.OnResume {
        scope.launch {
            loading = true
            try {
                catalog = withContext(Dispatchers.IO) { context.installedApps(includeSystem = true, query = "") }
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(apps) {
        if (apps.none { it.packageName == selected }) selected = apps.firstOrNull()?.packageName
    }
    fun open(pkg: String) {
        if (busy) return
        val app = apps.firstOrNull { it.packageName == pkg } ?: return
        scope.launch {
            busy = true
            val file = withContext(Dispatchers.IO) { runCatching { context.materializePackage(app) }.getOrNull() }
            busy = false
            if (file != null) onQuick(file.absolutePath) else context.graph().ui.show("Could not open this package.")
        }
    }
    val rows = apps.map { com.apkeditor.ui.studio.AppRowUi(it.label, it.packageName, it.versionName.ifBlank { "unknown" }, formatSize(it.size), it.system) }
    com.apkeditor.ui.studio.AppsBody(
        query = query,
        onQuery = { query = it },
        system = system,
        onSystem = { system = it },
        busy = busy || loading,
        apps = rows,
        selected = selected,
        onSelect = { pkg -> if (wide) selected = pkg else open(pkg) },
        appIcon = appIcon,
    ) {
        com.apkeditor.ui.studio.AppDetail(
            app = rows.firstOrNull { it.packageName == selected },
            note = note,
            onOpen = { selected?.let(::open) },
            appIcon = appIcon,
            onAction = { label ->
                val pkg = selected ?: return@AppDetail
                val cmd = when (label) {
                    "Force stop" -> "am force-stop $pkg"
                    "Disable" -> "pm disable-user --user 0 $pkg"
                    "Enable" -> "pm enable $pkg"
                    "Clear data" -> "pm clear $pkg"
                    else -> "cmd appops get $pkg"
                }
                scope.launch {
                    val result = context.graph().elevation.exec(cmd)
                    note = (result.out + "\n" + result.err).trim().ifBlank { "Exit ${result.code}" }
                }
            },
        )
    }
}

@Composable
private fun PackageIcon(
    key: String,
    cache: android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>,
    fallback: String,
    load: () -> android.graphics.drawable.Drawable?,
) {
    val image by produceState(cache.get(key), key, cache) {
        value = cache.get(key) ?: withContext(Dispatchers.IO) {
            runCatching { load()?.toBitmap(96, 96, Bitmap.Config.ARGB_8888)?.asImageBitmap() }
                .getOrNull()?.also { cache.put(key, it) }
        }
    }
    val bitmap = image
    if (bitmap != null) Image(bitmap, null, Modifier.size(40.dp))
    else com.apkeditor.ui.Monogram(fallback)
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
    var replacementIcon by remember(path) { mutableStateOf<File?>(null) }
    var loadingIcon by remember(path) { mutableStateOf(false) }
    var inputError by remember(path) { mutableStateOf<String?>(null) }
    val iconCache = remember { android.util.LruCache<String, ImageBitmap>(4) }
    val scope = rememberCoroutineScope()
    val chooseIcon = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !loadingIcon) {
            loadingIcon = true
            scope.launch {
                try {
                    replacementIcon = withContext(Dispatchers.IO) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Choose a readable image." }
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                            ?: error("Could not open the image.")
                        try {
                            val target = File.createTempFile("launcher-", ".png", context.cacheDir)
                            try {
                                target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                                target
                            } catch (failure: Exception) {
                                target.delete()
                                throw failure
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    inputError = null
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    inputError = failure.message ?: "Could not read the icon."
                } finally {
                    loadingIcon = false
                }
            }
        }
    }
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
    val splits = file.parentFile?.listFiles { child ->
        child.isFile && child.extension == "apk" && child.name != file.name &&
            (child.name == "base.apk" || child.name.startsWith("split-"))
    }.orEmpty()
    com.apkeditor.ui.studio.QuickBody(
        ui = com.apkeditor.ui.studio.QuickUi(
            fileName = file.name,
            summary = report?.let { "${it.packageName ?: "Unknown package"}  ·  ${formatSize(it.sizeBytes)}" } ?: "Reading package",
            error = error ?: inputError,
            label = label,
            packageName = pkg,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            debuggable = debuggable,
            backup = backup,
            extract = extract,
            addPermission = addPerm,
            removePermission = removePerm,
            activityFilter = activityFilter,
            permissions = report?.permissions?.take(12)?.joinToString("   ") { it.name.substringAfterLast('.') }.orEmpty(),
            deviceNote = "Installs use the system package installer. Force-stop and app ops live on the Applications screen and need Shizuku or root.",
        ),
        onLabel = { label = it },
        onPackage = { pkg = it },
        onVersionName = { versionName = it },
        onVersionCode = { versionCode = it },
        onMin = { minSdk = it },
        onTarget = { targetSdk = it },
        onDebuggable = { debuggable = it },
        onBackup = { backup = it },
        onExtract = { extract = it },
        onAdd = { addPerm = it },
        onRemove = { removePerm = it },
        onFilter = { activityFilter = it },
        canApply = report != null && !loadingIcon,
        onApply = apply@{
            val loaded = report ?: return@apply
            val name = pkg.trim()
            val min = minSdk.toIntOrNull()
            val target = targetSdk.toIntOrNull()
            val code = versionCode.toIntOrNull()
            inputError = when {
                name.isNotEmpty() && name != loaded.packageName && !name.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")) -> "Enter a package name such as com.example.app."
                versionCode.isNotBlank() && (code == null || code < 1) -> "Version code must be a positive whole number."
                minSdk.isNotBlank() && (min == null || min < 1) -> "Min SDK must be a positive whole number."
                targetSdk.isNotBlank() && (target == null || target < 1) -> "Target SDK must be a positive whole number."
                min != null && target != null && min > target -> "Min SDK must be less than or equal to Target SDK."
                else -> null
            }
            if (inputError != null) {
                context.graph().ui.show(inputError!!)
                return@apply
            }
            val spec = JSONObject()
            if (label.isNotBlank() && label != loaded.label) spec.put("label", label)
            if (versionName.isNotBlank() && versionName != loaded.versionName) spec.put("versionName", versionName)
            if (debuggable != loaded.debuggable) spec.put("debuggable", debuggable)
            if (backup != (loaded.allowBackup ?: true)) spec.put("allowBackup", backup)
            if (extract != (loaded.extractNativeLibs ?: true)) spec.put("extractNativeLibs", extract)
            if (name.isNotEmpty() && name != loaded.packageName) spec.put("packageName", name)
            code?.takeIf { it != loaded.versionCode }?.let { spec.put("versionCode", it) }
            min?.takeIf { it != loaded.minSdk }?.let { spec.put("minSdk", it) }
            target?.takeIf { it != loaded.targetSdk }?.let { spec.put("targetSdk", it) }
            replacementIcon?.let { spec.put("icon", it.absolutePath) }
            spec.put("addPermissions", if (addPerm.isBlank()) JSONArray() else JSONArray().put(addPerm))
            spec.put("removePermissions", if (removePerm.isBlank()) JSONArray() else JSONArray().put(removePerm))
            spec.put("removeActivityNameContains", if (activityFilter.isBlank()) JSONArray() else JSONArray().put(activityFilter))
            val specFile = File.createTempFile("quick-spec-", ".json", context.cacheDir).apply { writeText(spec.toString()) }
            val projectId = context.graph().projects.create(file.nameWithoutExtension, pkg).id
            val request = pipelineRequest(workDataOf("op" to "quick", "apk" to file.absolutePath, "spec" to specFile.absolutePath, "projectId" to projectId))
            WorkManager.getInstance(context).enqueue(request)
            onJob(request.id)
        },
        onDecompile = {
            val record = context.graph().projects.create(file.nameWithoutExtension, pkg)
            val request = pipelineRequest(workDataOf("op" to "decode", "apk" to file.absolutePath, "projectId" to record.id))
            WorkManager.getInstance(context).enqueue(request)
            onJob(request.id)
        },
        iconContent = if (report != null) {
            {
                val replacement = replacementIcon
                PackageIcon(replacement?.absolutePath ?: file.absolutePath, iconCache, report?.label ?: file.name) {
                    if (replacement != null) android.graphics.drawable.Drawable.createFromPath(replacement.absolutePath)
                    else context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.applicationInfo?.apply {
                        sourceDir = file.absolutePath
                        publicSourceDir = file.absolutePath
                    }?.loadIcon(context.packageManager)
                }
                if (loadingIcon) com.apkeditor.ui.LoadingLine("Loading icon")
                else androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    com.apkeditor.ui.QuietButton("Choose icon") { chooseIcon.launch(arrayOf("image/*")) }
                    if (replacement != null) com.apkeditor.ui.QuietButton("Keep original") { replacementIcon = null }
                }
                Text("Applies to PNG launcher images referenced by the APK.", style = MaterialTheme.typography.bodySmall)
            }
        } else null,
        extra = {
            if (splits.isNotEmpty()) {
                com.apkeditor.ui.QuietButton("Sign and install splits", Modifier.padding(top = 12.dp)) {
                    scope.launch {
                        val signed = withContext(Dispatchers.IO) {
                            val key = context.graph().keys.active()
                            splits.map { part ->
                                val out = File(context.graph().outputDir, part.name)
                                val aligned = File(context.cacheDir, "align-${part.name}")
                                com.apkeditor.engine.ZipAligner.align(part, aligned)
                                com.apkeditor.engine.ApkSigning.sign(
                                    aligned, out,
                                    com.apkeditor.engine.SignRequest(key.file, key.password, key.alias, key.password),
                                    26,
                                )
                                out
                            }
                        }
                        context.installApks(signed)
                    }
                }
            }
        },
    )
}
