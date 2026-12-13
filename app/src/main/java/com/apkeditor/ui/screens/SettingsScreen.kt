package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.BuildConfig
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.core.FirebaseSupport
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.ui.studio.SettingsBody
import com.apkeditor.ui.theme.ThemeMode
import com.apkeditor.work.UpdateCenter
import com.apkeditor.work.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(settings: SettingsSnapshot) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var owner by remember(settings.updateOwner) { mutableStateOf(settings.updateOwner) }
    var repo by remember(settings.updateRepo) { mutableStateOf(settings.updateRepo) }
    var alias by remember { mutableStateOf("apkeditor") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var crashLog by remember { mutableStateOf(FirebaseSupport.readLog(context)) }
    val nvidia = remember { NvidiaKeyStore(context) }
    var apiKey by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(nvidia.baseUrl()) }
    var hasKey by remember { mutableStateOf(nvidia.hasKey()) }
    val importKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || password.isBlank()) return@rememberLauncherForActivityResult
        val dest = java.io.File(context.cacheDir, "import.p12")
        context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        runCatching { context.graph().keys.importCopy(dest, password, alias) }
            .onSuccess { status = "Key imported." }
            .onFailure { status = it.message ?: "Import failed" }
    }
    SettingsBody(
        version = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        theme = settings.theme,
        onTheme = { mode -> scope.launch { context.graph().settings.update { it.copy(theme = mode) } } },
        dynamic = settings.dynamicColor,
        onDynamic = { value -> scope.launch { context.graph().settings.update { it.copy(dynamicColor = value) } } },
        lineNumbers = settings.lineNumbers,
        onLines = { value -> scope.launch { context.graph().settings.update { it.copy(lineNumbers = value) } } },
        wrap = settings.wordWrap,
        onWrap = { value -> scope.launch { context.graph().settings.update { it.copy(wordWrap = value) } } },
        fontLabel = "Larger type (${settings.fontSize.toInt()})",
        onLarger = { scope.launch { context.graph().settings.update { it.copy(fontSize = (it.fontSize + 1f).coerceAtMost(22f)) } } },
        onSmaller = { scope.launch { context.graph().settings.update { it.copy(fontSize = (it.fontSize - 1f).coerceAtLeast(11f)) } } },
        alias = alias,
        onAlias = { alias = it },
        password = password,
        onPassword = { password = it },
        onGenerate = {
            scope.launch(Dispatchers.IO) {
                runCatching { context.graph().keys.generate(alias.ifBlank { "apkeditor" }, password.ifBlank { "apkeditor" }, "CN=APK Editor") }
                withContext(Dispatchers.Main) { status = "New key stored in app-private storage." }
            }
        },
        onImport = { importKey.launch(arrayOf("*/*")) },
        source = "Release source ${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}",
        owner = owner,
        onOwner = { owner = it },
        repo = repo,
        onRepo = { repo = it },
        onSaveSource = { scope.launch { context.graph().settings.update { it.copy(updateOwner = owner.trim(), updateRepo = repo.trim()) } } },
        periodic = settings.periodicUpdates,
        onPeriodic = { value -> scope.launch { context.graph().settings.update { it.copy(periodicUpdates = value) } } },
        onCheck = {
            scope.launch {
                status = when (val result = UpdateCenter.check(context)) {
                    UpdateStatus.Current -> "This install is current."
                    is UpdateStatus.Available -> "Available: ${result.offer.tag}"
                    is UpdateStatus.Failed -> result.message
                }
            }
        },
        onShizuku = { context.graph().elevation.requestShizuku(4101) },
        onRoot = { scope.launch { val ok = context.graph().elevation.requestRoot(); status = if (ok) "Root shell is available." else "Root was not granted." } },
        hasKey = hasKey,
        apiKey = apiKey,
        onApiKey = { apiKey = it },
        baseUrl = baseUrl,
        onBaseUrl = { baseUrl = it },
        onSaveNvidia = {
            if (apiKey.isNotBlank()) nvidia.setApiKey(apiKey)
            nvidia.setBaseUrl(baseUrl)
            apiKey = ""
            hasKey = nvidia.hasKey()
            status = "NVIDIA settings saved on this device."
        },
        firebase = FirebaseSupport.configured(context),
        crash = settings.crashReports,
        onCrash = { value -> scope.launch { context.graph().settings.update { it.copy(crashReports = value) } } },
        analytics = settings.analytics,
        onAnalytics = { value -> scope.launch { context.graph().settings.update { it.copy(analytics = value) } } },
        crashLog = crashLog,
        status = status,
        footer = {
            androidx.compose.foundation.layout.Row(
                modifier = androidx.compose.ui.Modifier.padding(top = com.apkeditor.ui.theme.Space.x4),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(com.apkeditor.ui.theme.Space.x2),
            ) {
                com.apkeditor.ui.QuietButton("Test report") {
                    FirebaseSupport.recordNonFatal(context, IllegalStateException("APK Editor test report"))
                    crashLog = FirebaseSupport.readLog(context)
                    status = "Test report saved on this device."
                }
                com.apkeditor.ui.QuietButton("Clear log") {
                    FirebaseSupport.clearLog(context)
                    crashLog = ""
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    val granted = runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
                    com.apkeditor.ui.QuietButton(if (granted) "All files on" else "All files") {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                }
                com.apkeditor.ui.QuietButton("Allow installs") {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                }
            }
        },
    )
}
