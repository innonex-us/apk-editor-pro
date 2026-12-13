package com.apkeditor.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.engine.PseudoJava
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.theme.ThemeMode
import io.github.rosemoe.sora.langs.java.JavaLanguage
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.io.File

@Composable
fun EditorScreen(projectId: String, relativePath: String, settings: SettingsSnapshot) {
    val context = LocalContext.current
    val file = remember(projectId, relativePath) { File(context.filesDir, "projects/$projectId/$relativePath") }
    val initial = remember(file) { if (file.isFile) file.readText() else "" }
    var editor by remember { mutableStateOf<CodeEditor?>(null) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var line by remember { mutableStateOf("") }
    var regex by remember { mutableStateOf(false) }
    var javaView by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Text(file.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = { editor?.undo() }) { Text("Undo") }
            TextButton(onClick = { editor?.redo() }) { Text("Redo") }
            TextButton(onClick = {
                val text = editor?.text?.toString().orEmpty()
                file.parentFile?.mkdirs()
                file.writeText(text)
                Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
            if (file.extension == "smali") {
                TextButton(onClick = { javaView = !javaView }) { Text(if (javaView) "Smali" else "Simplified Java") }
            }
        }
        if (javaView && file.extension == "smali") {
            MonoBlock(PseudoJava.render(file.readText()), Modifier.padding(16.dp).weight(1f))
            return@Column
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("Find") }, singleLine = true)
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = {
                val type = if (regex) EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION else EditorSearcher.SearchOptions.TYPE_NORMAL
                editor?.searcher?.search(query, EditorSearcher.SearchOptions(type, true))
                editor?.searcher?.gotoNext()
            }) { Text("Next") }
            TextButton(onClick = { regex = !regex }) { Text(if (regex) "Regex on" else "Regex off") }
        }
        OutlinedTextField(replacement, { replacement = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("Replace") }, singleLine = true)
        TextButton(onClick = { editor?.searcher?.replaceAll(replacement) }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Replace all") }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(line, { line = it }, Modifier.weight(1f), label = { Text("Line") }, singleLine = true)
            TextButton(onClick = {
                val n = (line.toIntOrNull() ?: 1) - 1
                editor?.cursor?.set(n.coerceAtLeast(0), 0)
            }) { Text("Go") }
        }
        AndroidView(
            factory = { ctx ->
                CodeEditor(ctx).apply {
                    setEditorLanguage(JavaLanguage())
                    setText(initial)
                    setLineNumberEnabled(settings.lineNumbers)
                    setWordwrap(settings.wordWrap)
                    setTextSize(settings.fontSize)
                    colorScheme = editorScheme(settings.theme)
                    editor = this
                }
            },
            modifier = Modifier.fillMaxSize().padding(top = 8.dp),
            update = { view ->
                view.setLineNumberEnabled(settings.lineNumbers)
                view.setWordwrap(settings.wordWrap)
                view.setTextSize(settings.fontSize)
            },
        )
    }
}

private fun editorScheme(mode: ThemeMode): EditorColorScheme {
    val dark = mode != ThemeMode.Light
    val bg = if (mode == ThemeMode.Terminal) 0xFF101614.toInt() else if (dark) 0xFF121416.toInt() else 0xFFF6F5F3.toInt()
    val fg = if (dark) 0xFFE7E4DF.toInt() else 0xFF1C1B19.toInt()
    val accent = if (mode == ThemeMode.Terminal) 0xFF8FCBB0.toInt() else if (dark) 0xFFA9C7D4.toInt() else 0xFF1B3A4B.toInt()
    return EditorColorScheme().apply {
        setColor(EditorColorScheme.WHOLE_BACKGROUND, bg)
        setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, bg)
        setColor(EditorColorScheme.TEXT_NORMAL, fg)
        setColor(EditorColorScheme.LINE_NUMBER, if (dark) 0xFF8A8680.toInt() else 0xFF6E6A64.toInt())
        setColor(EditorColorScheme.CURRENT_LINE, if (dark) 0xFF1E2428.toInt() else 0xFFE7E4DE.toInt())
        setColor(EditorColorScheme.SELECTION_INSERT, accent)
        setColor(EditorColorScheme.SELECTION_HANDLE, accent)
        setColor(EditorColorScheme.KEYWORD, accent)
        setColor(EditorColorScheme.LITERAL, if (dark) 0xFFE0C2B2.toInt() else 0xFF6E4B3A.toInt())
        setColor(EditorColorScheme.COMMENT, if (dark) 0xFF8A9A90.toInt() else 0xFF6D746E.toInt())
    }
}
