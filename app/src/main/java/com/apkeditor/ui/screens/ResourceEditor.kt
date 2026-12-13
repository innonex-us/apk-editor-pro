package com.apkeditor.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.apkeditor.engine.ManifestFiles
import com.apkeditor.engine.ValueDocuments
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResourceEditor(
    projectDir: File,
    kind: String,
    onManifestRestored: () -> Unit = {},
    onOpenManifest: (() -> Unit)? = null,
) {
    when (kind) {
        "manifest" -> ManifestPane(projectDir, onManifestRestored, onOpenManifest)
        "images" -> ImagePane(projectDir)
        "dimens" -> ValuePane(projectDir, "dimens")
        else -> ValuePane(projectDir, kind)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValuePane(projectDir: File, kind: String) {
    val tag = when (kind) {
        "colors" -> "color"
        "dimens" -> "dimen"
        else -> "string"
    }
    val grouped = remember(kind) {
        when (kind) {
            "colors" -> mapOf("colors" to ValueDocuments.colors(projectDir))
            "dimens" -> mapOf("dimens" to ValueDocuments.dimens(projectDir))
            else -> ValueDocuments.strings(projectDir)
        }
    }
    var locale by remember { mutableStateOf(grouped.keys.firstOrNull() ?: "values") }
    var rows by remember { mutableStateOf(grouped[locale].orEmpty()) }
    var localeName by remember { mutableStateOf("") }
    com.apkeditor.ui.studio.StringsBody(
        locales = grouped.keys.toList(),
        locale = locale,
        rows = rows.take(40).map { com.apkeditor.ui.studio.StringRowUi(it.name, it.value) },
        newLocale = localeName,
        onLocale = { key -> locale = key; rows = grouped[key].orEmpty() },
        onValue = { index, value -> rows = rows.toMutableList().also { if (index < it.size) it[index] = it[index].copy(value = value) } },
        onNewLocale = { localeName = it },
        onAddLocale = { runCatching { ValueDocuments.addLocale(projectDir, localeName) } },
        onSave = { rows.forEach { row -> ValueDocuments.writeValue(File(row.file), tag, row.name, row.value) } },
        embedded = true,
    )
}

@Composable
private fun ImagePane(projectDir: File) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val images = remember {
        projectDir.walkTopDown().filter { file ->
            file.isFile && file.extension.lowercase() in setOf("png", "webp", "jpg", "jpeg") &&
                "snapshots" !in file.path
        }.take(60).toList()
    }
    var picked by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf("Choose a drawable, then pick a replacement image.") }
    val replace = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = picked
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        message = "Replaced ${target.relativeTo(projectDir).path}"
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text("Images", style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        images.forEach { image ->
            TextButton(onClick = {
                picked = image
                replace.launch(arrayOf("image/*"))
            }) { Text(image.relativeTo(projectDir).path) }
        }
    }
}

@Composable
private fun ManifestPane(projectDir: File, onRestored: () -> Unit, onOpenManifest: (() -> Unit)?) {
    val file = File(projectDir, "AndroidManifest.xml")
    var xml by remember { mutableStateOf(runCatching { com.apkeditor.engine.ManifestRecovery.current(projectDir) }.getOrNull().orEmpty()) }
    var name by remember { mutableStateOf("") }
    var recoveryOpen by remember(projectDir) { mutableStateOf(false) }
    val parts = ManifestFiles.components(xml)
    com.apkeditor.ui.studio.ManifestBody(
        groups = parts.map { (tag, items) -> tag to items.take(20) },
        permissionCount = ManifestFiles.permissions(xml).size,
        draft = name,
        onDraft = { name = it },
        onRemove = { tag, item ->
            xml = ManifestFiles.removeComponent(xml, tag, item)
            file.writeText(xml)
        },
        onAdd = {
            if (name.isBlank() || xml.isBlank()) return@ManifestBody
            xml = ManifestFiles.upsertComponent(xml, "activity", name.trim())
            file.writeText(xml)
            name = ""
        },
        embedded = true,
        onRecover = { recoveryOpen = true },
        onOpenXml = onOpenManifest?.takeIf { file.isFile },
    )
    if (recoveryOpen) ManifestRecoveryDialog(projectDir, { recoveryOpen = false }) { restored ->
        xml = restored
        recoveryOpen = false
        onRestored()
    }
}
