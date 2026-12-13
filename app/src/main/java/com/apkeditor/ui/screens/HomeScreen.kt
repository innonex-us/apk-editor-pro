package com.apkeditor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.apkeditor.core.formatSize
import com.apkeditor.core.graph
import com.apkeditor.system.installApks
import com.apkeditor.ui.studio.HomeProject
import com.apkeditor.ui.studio.HomeUi
import com.apkeditor.ui.studio.HomeBody
import com.apkeditor.ui.studio.ImportBody
import com.apkeditor.ui.studio.UpdateOverlay
import com.apkeditor.work.UpdateCenter
import com.apkeditor.work.UpdateOffer
import com.apkeditor.work.UpdateStatus
import kotlinx.coroutines.launch
import java.io.File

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
    var projects by remember { mutableStateOf(emptyList<HomeProject>()) }
    var update by remember { mutableStateOf<UpdateOffer?>(null) }
    var progress by remember { mutableIntStateOf(-1) }
    var policy by remember { mutableStateOf(RemotePolicy()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        projects = runCatching { context.graph().projects.list() }.getOrDefault(emptyList()).map {
            HomeProject(it.id, it.name, it.packageName)
        }
        if (!checkUpdates) return@LaunchedEffect
        policy = FirebaseSupport.policy(context)
        FirebaseSupport.event(context, "home_open")
        when (val status = UpdateCenter.check(context)) {
            is UpdateStatus.Available -> update = status.offer
            is UpdateStatus.Failed -> Unit
            UpdateStatus.Current -> Unit
        }
    }
    val notice = when {
        policy.maintenanceMessage.isNotBlank() -> policy.maintenanceMessage
        policy.forceUpdate || policy.minVersionCode > BuildConfig.VERSION_CODE -> "This build is below the minimum supported version."
        else -> null
    }
    Box(Modifier.fillMaxSize()) {
        HomeBody(
            HomeUi("Version ${BuildConfig.VERSION_NAME}", projects, notice),
            onOpenApps, onOpenFile, onProject, onSettings, onPalette, onTools, onAssistant,
        )
        update?.let { offer ->
            UpdateOverlay(offer.tag, offer.body.ifBlank { offer.name }, onInstall = {
                if (offer.apkUrl == null) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offer.htmlUrl)))
                } else scope.launch {
                    progress = 0
                    val file = UpdateCenter.download(context, offer) { progress = it.coerceAtLeast(0) }
                    context.installApks(listOf(file))
                }
            }, onDismiss = { update = null })
        }
    }
}

@Composable
fun ImportScreen(onChoose: () -> Unit, onApps: () -> Unit, onOpen: (String) -> Unit, busy: Boolean = false) {
    val context = LocalContext.current
    val recent = remember {
        context.graph().importDir.listFiles().orEmpty()
            .filter { it.isFile && !it.name.startsWith(".import-") }
            .sortedByDescending { it.lastModified() }
            .take(8)
            .map { it.name to formatSize(it.length()) }
    }
    ImportBody(recent, onChoose, onApps, busy = busy, onRecent = { name ->
        val file = File(context.graph().importDir, name)
        if (file.isFile) onOpen(file.absolutePath)
    })
}

@Composable
fun Markdown(text: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#") -> Text(line.trimStart('#').trim(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                line.startsWith("- ") || line.startsWith("* ") -> Text(line.drop(2), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                line.isBlank() -> Text(" ")
                else -> Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
