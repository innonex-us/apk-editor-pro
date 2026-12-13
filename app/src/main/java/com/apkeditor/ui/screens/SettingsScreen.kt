package com.apkeditor.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.BuildConfig
import com.apkeditor.assistant.NvidiaClient
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.core.FirebaseSupport
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.ui.Field
import com.apkeditor.ui.OverlayCard
import com.apkeditor.ui.studio.SettingsBody
import com.apkeditor.ui.theme.Space
import com.apkeditor.work.UpdateCenter
import com.apkeditor.work.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier

@Composable
fun SettingsScreen(settings: SettingsSnapshot) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nvidia = remember { NvidiaKeyStore(context) }
    var apiKey by remember { mutableStateOf("") }
    var keySet by remember { mutableStateOf(nvidia.hasKey()) }
    var model by remember { mutableStateOf(nvidia.model()) }
    var models by remember { mutableStateOf(nvidia.cachedModels()) }
    var temperature by remember { mutableStateOf(nvidia.temperature()) }
    var maxTokens by remember { mutableStateOf(nvidia.maxTokens()) }
    var keyStatus by remember { mutableStateOf(runCatching { context.graph().keys.describe() }.getOrDefault("No key")) }
    var access by remember { mutableStateOf(accessLine(context)) }
    var generate by remember { mutableStateOf(false) }
    var importOpen by remember { mutableStateOf(false) }
    var alias by remember { mutableStateOf("apkeditor") }
    var password by remember { mutableStateOf("") }
    val ui = context.graph().ui
    LaunchedEffect(keySet) {
        val catalog = withContext(Dispatchers.IO) { runCatching { NvidiaClient().listModels(nvidia) }.getOrNull() }
        if (catalog != null) {
            models = if (model in catalog.ids) catalog.ids else listOf(model) + catalog.ids
            catalog.warning?.let { ui.show(it) }
        }
    }
    val importKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val dest = java.io.File(context.cacheDir, "import.p12")
            context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
            val result = runCatching { context.graph().keys.importCopy(dest, password, alias.ifBlank { "apkeditor" }) }
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    keyStatus = context.graph().keys.describe()
                    ui.show("Signing key imported")
                } else {
                    ui.show(result.exceptionOrNull()?.message ?: "Import failed")
                }
                importOpen = false
            }
        }
    }
    BoxOrSettings(
        settings, keyStatus, access, keySet, apiKey, { apiKey = it }, model, temperature, maxTokens,
        onTheme = { mode ->
            scope.launch {
                context.graph().settings.update { it.copy(theme = mode) }
                ui.show("Theme set to ${mode.name}")
            }
        },
        onDynamic = { value -> scope.launch { context.graph().settings.update { it.copy(dynamicColor = value) }; ui.show(if (value) "Dynamic color on" else "Dynamic color off") } },
        onLines = { value -> scope.launch { context.graph().settings.update { it.copy(lineNumbers = value) }; ui.show(if (value) "Line numbers on" else "Line numbers off") } },
        onWrap = { value -> scope.launch { context.graph().settings.update { it.copy(wordWrap = value) }; ui.show(if (value) "Word wrap on" else "Word wrap off") } },
        onFont = { value -> scope.launch { context.graph().settings.update { it.copy(fontSize = value) } } },
        onGenerate = { generate = true },
        onImport = { importOpen = true },
        onPeriodic = { value -> scope.launch { context.graph().settings.update { it.copy(periodicUpdates = value) }; ui.show(if (value) "Daily update check on" else "Daily update check off") } },
        onCheck = {
            scope.launch {
                val message = when (val result = UpdateCenter.check(context)) {
                    UpdateStatus.Current -> "This install is current."
                    is UpdateStatus.Available -> "Update available: ${result.offer.tag}"
                    is UpdateStatus.Failed -> result.message
                }
                ui.show(message)
            }
        },
        onShizuku = {
            context.graph().elevation.requestShizuku(4101)
            access = accessLine(context)
            ui.show(if (context.graph().elevation.shizukuGranted()) "Shizuku granted" else "Shizuku permission requested")
        },
        onRoot = {
            scope.launch {
                val ok = context.graph().elevation.requestRoot()
                access = accessLine(context)
                ui.show(if (ok) "Root granted" else "Root was not granted")
            }
        },
        onSaveKey = {
            if (apiKey.isBlank()) {
                ui.show("Enter a key before saving")
                return@BoxOrSettings
            }
            nvidia.setApiKey(apiKey)
            apiKey = ""
            keySet = nvidia.hasKey()
            ui.show("Key saved")
        },
        onClearKey = {
            nvidia.setApiKey("")
            apiKey = ""
            keySet = false
            ui.show("Key cleared")
        },
        models = models,
        onModel = { id ->
            model = id
            nvidia.setModel(id)
            ui.show("Model set to ${id.substringAfterLast('/')}")
        },
        onTemperature = { value ->
            temperature = value
            nvidia.setTemperature(value)
        },
        onMaxTokens = { value ->
            maxTokens = value
            nvidia.setMaxTokens(value)
        },
        onCrash = { value -> scope.launch { context.graph().settings.update { it.copy(crashReports = value) }; ui.show(if (value) "Crash reports on" else "Crash reports off") } },
        onAnalytics = { value -> scope.launch { context.graph().settings.update { it.copy(analytics = value) }; ui.show(if (value) "Analytics on" else "Analytics off") } },
    )
    if (generate) {
        OverlayCard(
            title = "Generate key",
            body = "The key stays in app-private storage.",
            confirm = "Generate",
            onConfirm = {
                scope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        context.graph().keys.generate(alias.ifBlank { "apkeditor" }, password.ifBlank { "apkeditor" }, "CN=APK Editor")
                    }
                    withContext(Dispatchers.Main) {
                        generate = false
                        if (result.isSuccess) {
                            keyStatus = context.graph().keys.describe()
                            ui.show("Signing key generated")
                        } else ui.show(result.exceptionOrNull()?.message ?: "Could not generate a key")
                    }
                }
            },
            onDismiss = { generate = false },
        ) {
            Column(Modifier.padding(top = Space.x3)) {
                Field(alias, { alias = it }, "Alias")
                Field(password, { password = it }, "Password", Modifier.padding(top = Space.x3), masked = true)
            }
        }
    }
    if (importOpen) {
        OverlayCard(
            title = "Import key",
            body = "Choose a PKCS12 file after you set the alias and password.",
            confirm = "Choose file",
            onConfirm = { importKey.launch(arrayOf("*/*")) },
            onDismiss = { importOpen = false },
        ) {
            Column(Modifier.padding(top = Space.x3)) {
                Field(alias, { alias = it }, "Alias")
                Field(password, { password = it }, "Password", Modifier.padding(top = Space.x3), masked = true)
            }
        }
    }
}

@Composable
private fun BoxOrSettings(
    settings: SettingsSnapshot,
    keyStatus: String,
    access: String,
    keySet: Boolean,
    apiKey: String,
    onApiKey: (String) -> Unit,
    model: String,
    temperature: Float,
    maxTokens: Int,
    onTheme: (com.apkeditor.ui.theme.ThemeMode) -> Unit,
    onDynamic: (Boolean) -> Unit,
    onLines: (Boolean) -> Unit,
    onWrap: (Boolean) -> Unit,
    onFont: (Float) -> Unit,
    onGenerate: () -> Unit,
    onImport: () -> Unit,
    onPeriodic: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onShizuku: () -> Unit,
    onRoot: () -> Unit,
    onSaveKey: () -> Unit,
    onClearKey: () -> Unit,
    models: List<String>,
    onModel: (String) -> Unit,
    onTemperature: (Float) -> Unit,
    onMaxTokens: (Int) -> Unit,
    onCrash: (Boolean) -> Unit,
    onAnalytics: (Boolean) -> Unit,
) {
    SettingsBody(
        version = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        theme = settings.theme,
        onTheme = onTheme,
        dynamic = settings.dynamicColor,
        onDynamic = onDynamic,
        lineNumbers = settings.lineNumbers,
        onLines = onLines,
        wrap = settings.wordWrap,
        onWrap = onWrap,
        fontSize = settings.fontSize,
        onFont = onFont,
        keyStatus = keyStatus,
        onGenerate = onGenerate,
        onImport = onImport,
        releaseSource = "${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}",
        periodic = settings.periodicUpdates,
        onPeriodic = onPeriodic,
        onCheck = onCheck,
        accessStatus = access,
        onShizuku = onShizuku,
        onRoot = onRoot,
        keySet = keySet,
        apiKey = apiKey,
        onApiKey = onApiKey,
        onSaveKey = onSaveKey,
        onClearKey = onClearKey,
        models = models,
        model = model,
        onModel = onModel,
        temperature = temperature,
        onTemperature = onTemperature,
        maxTokens = maxTokens,
        onMaxTokens = onMaxTokens,
        crash = settings.crashReports,
        onCrash = onCrash,
        analytics = settings.analytics,
        onAnalytics = onAnalytics,
        firebaseNote = if (FirebaseSupport.configured(LocalContext.current)) "Firebase is configured." else "Firebase is not configured. Crash reports stay on this device.",
    )
}

private fun accessLine(context: android.content.Context): String {
    val elevation = context.graph().elevation
    val shizuku = if (elevation.shizukuGranted()) "Shizuku granted" else "Shizuku not granted"
    val root = if (elevation.rootCached()) "Root granted" else "Root not granted"
    return "$shizuku. $root."
}
