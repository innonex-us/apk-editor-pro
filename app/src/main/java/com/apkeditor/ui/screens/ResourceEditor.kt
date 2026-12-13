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
fun ResourceEditor(projectDir: File, kind: String) {
    when (kind) {
        "manifest" -> ManifestPane(projectDir)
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
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            when (kind) {
                "colors" -> "Colors"
                "dimens" -> "Dimensions"
                else -> "Strings"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        FlowRow(Modifier.padding(vertical = 8.dp)) {
            grouped.keys.forEach { key ->
                FilterChip(selected = key == locale, onClick = { locale = key; rows = grouped[key].orEmpty() }, label = { Text(key) }, modifier = Modifier.padding(end = 6.dp))
            }
        }
        rows.take(80).forEachIndexed { index, row ->
            OutlinedTextField(
                value = row.value,
                onValueChange = { value -> rows = rows.toMutableList().also { it[index] = row.copy(value = value) } },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                label = { Text(row.name) },
                singleLine = kind != "strings",
            )
        }
        TextButton(onClick = {
            rows.forEach { row -> ValueDocuments.writeValue(File(row.file), tag, row.name, row.value) }
        }) { Text("Save values") }
        if (kind == "strings") {
            OutlinedTextField(localeName, { localeName = it }, Modifier.fillMaxWidth(), label = { Text("New locale, such as fr") }, singleLine = true)
            TextButton(onClick = { runCatching { ValueDocuments.addLocale(projectDir, localeName) } }) { Text("Add locale") }
        }
    }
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
private fun ManifestPane(projectDir: File) {
    val file = File(projectDir, "AndroidManifest.xml")
    var xml by remember { mutableStateOf(if (file.isFile) file.readText() else "") }
    var name by remember { mutableStateOf("") }
    val parts = ManifestFiles.components(xml)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text("Manifest", style = MaterialTheme.typography.titleMedium)
        parts.forEach { (tag, items) ->
            if (items.isEmpty()) return@forEach
            Text(tag, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 10.dp))
            items.take(20).forEach { item ->
                TextButton(onClick = { xml = ManifestFiles.removeComponent(xml, tag, item); file.writeText(xml) }) {
                    Text("Remove $item")
                }
            }
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Activity name to add") }, singleLine = true)
        TextButton(onClick = {
            xml = ManifestFiles.upsertComponent(xml, "activity", name)
            file.writeText(xml)
            name = ""
        }) { Text("Add activity") }
        Text("Permissions: ${ManifestFiles.permissions(xml).size}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
}
