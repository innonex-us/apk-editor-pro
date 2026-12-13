package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkeditor.BuildConfig
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.core.FirebaseSupport
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.ui.SectionLabel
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
    val importKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || password.isBlank()) return@rememberLauncherForActivityResult
        val dest = java.io.File(context.cacheDir, "import.p12")
        context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        runCatching { context.graph().keys.importCopy(dest, password, alias) }
            .onSuccess { status = "Key imported." }
            .onFailure { status = it.message ?: "Import failed" }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionLabel("Appearance")
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.theme == mode,
                    onClick = { scope.launch { context.graph().settings.update { it.copy(theme = mode) } } },
                    label = { Text(mode.name) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        SettingSwitch("Dynamic color", settings.dynamicColor) { value ->
            scope.launch { context.graph().settings.update { it.copy(dynamicColor = value) } }
        }
        SectionLabel("Editor")
        SettingSwitch("Line numbers", settings.lineNumbers) { value ->
            scope.launch { context.graph().settings.update { it.copy(lineNumbers = value) } }
        }
        SettingSwitch("Word wrap", settings.wordWrap) { value ->
            scope.launch { context.graph().settings.update { it.copy(wordWrap = value) } }
        }
        TextButton(onClick = { scope.launch { context.graph().settings.update { it.copy(fontSize = (it.fontSize + 1f).coerceAtMost(22f)) } } }) {
            Text("Larger type (${settings.fontSize.toInt()})")
        }
        TextButton(onClick = { scope.launch { context.graph().settings.update { it.copy(fontSize = (it.fontSize - 1f).coerceAtLeast(11f)) } } }) {
            Text("Smaller type")
        }
        SectionLabel("Signing key")
        OutlinedTextField(alias, { alias = it }, Modifier.fillMaxWidth(), label = { Text("Alias") }, singleLine = true)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Password") }, singleLine = true)
        Row {
            TextButton(onClick = {
                scope.launch(Dispatchers.IO) {
                    runCatching { context.graph().keys.generate(alias.ifBlank { "apkeditor" }, password.ifBlank { "apkeditor" }, "CN=APK Editor") }
                    withContext(Dispatchers.Main) { status = "New key stored in app-private storage." }
                }
            }) { Text("Generate") }
            TextButton(onClick = { importKey.launch(arrayOf("*/*")) }) { Text("Import") }
        }
        SectionLabel("Updates")
        Text("Release source ${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(owner, { owner = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("GitHub owner") }, singleLine = true)
        OutlinedTextField(repo, { repo = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Repository") }, singleLine = true)
        TextButton(onClick = { scope.launch { context.graph().settings.update { it.copy(updateOwner = owner.trim(), updateRepo = repo.trim()) } } }) { Text("Save source") }
        SettingSwitch("Daily check", settings.periodicUpdates) { value ->
            scope.launch { context.graph().settings.update { it.copy(periodicUpdates = value) } }
        }
        TextButton(onClick = {
            scope.launch {
                status = when (val result = UpdateCenter.check(context)) {
                    UpdateStatus.Current -> "This install is current."
                    is UpdateStatus.Available -> "Available: ${result.offer.tag}"
                    is UpdateStatus.Failed -> result.message
                }
            }
        }) { Text("Check for updates") }
        SectionLabel("Access")
        TextButton(onClick = { context.graph().elevation.requestShizuku(4101) }) { Text("Request Shizuku") }
        TextButton(onClick = { scope.launch { val ok = context.graph().elevation.requestRoot(); status = if (ok) "Root shell is available." else "Root was not granted." } }) { Text("Request root") }
        if (Build.VERSION.SDK_INT >= 30) {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
            }) {
                val granted = runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
                Text(if (granted) "All files access is on" else "Optional all-files access")
            }
        }
        TextButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        }) { Text("Allow installs from this app") }
        SectionLabel("NVIDIA assistant")
        val nvidia = remember { NvidiaKeyStore(context) }
        var apiKey by remember { mutableStateOf("") }
        var baseUrl by remember { mutableStateOf(nvidia.baseUrl()) }
        Text(
            if (nvidia.hasKey()) "A key is saved${if (nvidia.encrypted()) "" else " without hardware encryption"}." else "No API key saved.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("NVIDIA API key") }, singleLine = true)
        OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("API base URL") }, singleLine = true)
        TextButton(onClick = {
            if (apiKey.isNotBlank()) nvidia.setApiKey(apiKey)
            nvidia.setBaseUrl(baseUrl)
            apiKey = ""
            status = "NVIDIA settings saved on this device."
        }) { Text("Save NVIDIA settings") }
        TextButton(onClick = { nvidia.setApiKey(""); status = "NVIDIA API key removed." }) { Text("Remove key") }
        SectionLabel("Diagnostics")
        val firebase = FirebaseSupport.configured(context)
        Text(
            if (firebase) "Firebase is configured." else "Firebase is not configured. Add app/google-services.json and rebuild. Crash reports stay on this device until then.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingSwitch("Send crash reports", settings.crashReports) { value ->
            scope.launch { context.graph().settings.update { it.copy(crashReports = value) } }
        }
        SettingSwitch("Usage analytics", settings.analytics) { value ->
            scope.launch { context.graph().settings.update { it.copy(analytics = value) } }
        }
        Text("Analytics is off until you turn it on. It records feature names only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            FirebaseSupport.recordNonFatal(context, IllegalStateException("APK Editor test report"))
            crashLog = FirebaseSupport.readLog(context)
            status = if (firebase && settings.crashReports) "Test report saved and sent." else "Test report saved on this device."
        }) { Text("Record a test report") }
        TextButton(onClick = { FirebaseSupport.clearLog(context); crashLog = "" }) { Text("Clear crash log") }
        if (crashLog.isNotBlank()) {
            com.apkeditor.ui.MonoBlock(crashLog, Modifier.padding(top = 8.dp))
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(value, onChange)
    }
}
