package com.apkeditor.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkeditor.engine.ManifestRecovery
import com.apkeditor.ui.LoadingLine
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.theme.Space
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ManifestRecoveryDialog(project: File, onDismiss: () -> Unit, onRestored: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf<ManifestRecovery.Candidate?>(null) }
    var current by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun load(action: () -> ManifestRecovery.Candidate) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val (candidate, before) = withContext(Dispatchers.IO) { action() to ManifestRecovery.current(project) }
                review = candidate
                current = before
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not load this manifest."
            } finally {
                busy = false
            }
        }
    }
    val chooseApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) load {
            val apk = File.createTempFile("manifest-source-", ".apk", context.cacheDir)
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error("Could not open the APK.")
                input.use { source -> apk.outputStream().use { source.copyTo(it) } }
                ManifestRecovery.fromApk(apk)
            } finally {
                apk.delete()
            }
        }
    }
    val candidate = review
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Manifest Recovery") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.x2),
            ) {
                if (candidate == null) {
                    Text("Choose a source to restore AndroidManifest.xml. Other project files stay as they are.")
                    if (!busy) {
                        if (ManifestRecovery.hasOriginal(project)) QuietButton("Use original manifest") { load { ManifestRecovery.original(project) } }
                        if (ManifestRecovery.hasPrevious(project)) QuietButton("Undo last recovery") { load { ManifestRecovery.previous(project) } }
                        QuietButton("Choose source APK") { chooseApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/zip")) }
                    }
                } else {
                    Text(candidate.source, style = MaterialTheme.typography.titleSmall)
                    Text(candidate.packageName, style = MaterialTheme.typography.bodySmall)
                    Text(if (current == candidate.xml) "This is the current manifest." else "Review the manifest before replacing the project copy.")
                    MonoBlock(candidate.xml.take(48_000) + if (candidate.xml.length > 48_000) "\n…" else "")
                }
                if (busy) LoadingLine(if (candidate == null) "Reading manifest" else "Restoring manifest")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (candidate != null && current != candidate.xml && !busy) PrimaryButton("Restore manifest") {
                busy = true
                error = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { ManifestRecovery.restore(project, candidate, current) }
                        onRestored(candidate.xml)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = failure.message ?: "Could not restore the manifest."
                    } finally {
                        busy = false
                    }
                }
            }
        },
        dismissButton = {
            if (!busy) QuietButton(if (candidate == null) "Close" else "Back") {
                if (candidate == null) onDismiss() else {
                    review = null
                    error = null
                }
            }
        },
    )
}
