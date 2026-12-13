package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkeditor.BuildConfig
import com.apkeditor.core.FirebaseSupport
import com.apkeditor.core.RemotePolicy
import com.apkeditor.core.graph
import com.apkeditor.system.ApkInstaller
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.Panel
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.Wordmark
import com.apkeditor.work.UpdateCenter
import com.apkeditor.work.UpdateOffer
import com.apkeditor.work.UpdateStatus
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    wide: Boolean,
    onOpenApps: () -> Unit,
    onOpenFile: () -> Unit,
    onProject: (String) -> Unit,
    onSettings: () -> Unit,
    onPalette: () -> Unit,
    onTools: () -> Unit,
    onAssistant: () -> Unit = {},
    checkUpdates: Boolean = true,
) {
    val context = LocalContext.current
    var projects by remember { mutableStateOf(context.graph().projects.list()) }
    var update by remember { mutableStateOf<UpdateOffer?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(-1) }
    var policy by remember { mutableStateOf(RemotePolicy()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        projects = runCatching { context.graph().projects.list() }.getOrDefault(emptyList())
        if (!checkUpdates) return@LaunchedEffect
        policy = FirebaseSupport.policy(context)
        FirebaseSupport.event(context, "home_open")
        when (val status = UpdateCenter.check(context)) {
            is UpdateStatus.Available -> update = status.offer
            is UpdateStatus.Failed -> if (!status.message.startsWith("No release")) updateError = status.message
            UpdateStatus.Current -> Unit
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Wordmark(Modifier.weight(1f))
            IconButton(onPalette) { Icon(Icons.Outlined.Search, contentDescription = "Command palette") }
            if (!wide) IconButton(onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
        }
        Text(
            "On-device package workbench  ·  ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
        )
        if (policy.maintenanceMessage.isNotBlank() || policy.forceUpdate || policy.minVersionCode > BuildConfig.VERSION_CODE) {
            Panel {
                QuietRow(
                    if (policy.forceUpdate || policy.minVersionCode > BuildConfig.VERSION_CODE) "Update required" else "Notice",
                    policy.maintenanceMessage.ifBlank { "This build is below the minimum supported version." },
                    Icons.Outlined.SystemUpdate,
                )
            }
        }
        update?.let { offer ->
            Panel {
                QuietRow("Update ${offer.tag}", offer.name, Icons.Outlined.SystemUpdate)
                Markdown(offer.body.take(900))
                if (progress >= 0) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                Row {
                    TextButton(onClick = {
                        if (offer.apkUrl == null) {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offer.htmlUrl)))
                        } else scope.launch {
                            progress = 0
                            val file = UpdateCenter.download(context, offer) { progress = it.coerceAtLeast(0) }
                            ApkInstaller.install(context, listOf(file))
                        }
                    }) { Text(if (offer.apkUrl == null) "Open release" else "Download and install") }
                    TextButton(onClick = { update = null }) { Text("Dismiss") }
                }
            }
        }
        updateError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        SectionLabel("Start")
        Panel {
            QuietRow("Installed applications", "Search, inspect, and open a package", onClick = onOpenApps)
            Hairline()
            QuietRow("Open a file", "APK, APKS, XAPK, or APKM", onClick = onOpenFile)
            Hairline()
            QuietRow("Tools", "Analyze, compare, patch, terminal", onClick = onTools)
            Hairline()
            QuietRow("Assistant", "NVIDIA model with project tools", onClick = onAssistant)
        }
        SectionLabel("Recent projects")
        if (projects.isEmpty()) {
            Text("Projects you decompile will stay on this device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Panel {
                projects.take(if (wide) 12 else 8).forEachIndexed { index, project ->
                    if (index > 0) Hairline()
                    QuietRow(project.name, project.packageName.ifBlank { "Package unknown" }, Icons.Outlined.Folder, onClick = { onProject(project.id) })
                }
            }
        }
    }
}

@Composable
fun Markdown(text: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("### ") -> Text(line.removePrefix("### "), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                line.startsWith("## ") -> Text(line.removePrefix("## "), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                line.startsWith("# ") -> Text(line.removePrefix("# "), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                line.startsWith("- ") || line.startsWith("* ") -> Text(line.drop(2), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                line.isBlank() -> Text(" ")
                else -> Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
