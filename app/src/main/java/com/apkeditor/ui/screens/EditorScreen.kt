package com.apkeditor.ui.screens

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.engine.EditableText
import com.apkeditor.engine.LineIndex
import com.apkeditor.ui.studio.EditorBody
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.apkeditor.ui.theme.CodeStyle
import com.apkeditor.ui.theme.LocalEditorPalette
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File

object EditorTabs {
    private val open = HashMap<String, MutableList<String>>()
    fun open(projectId: String, path: String): List<String> {
        val list = open.getOrPut(projectId) { mutableListOf() }
        if (path.isNotBlank() && path !in list) list.add(path)
        return list.toList()
    }
}

@OptIn(FlowPreview::class)
@Composable
fun EditorScreen(projectId: String, relativePath: String, settings: SettingsSnapshot) {
    val context = LocalContext.current
    var selected by remember(projectId, relativePath) { mutableStateOf(relativePath) }
    val tabs = remember(projectId, selected) { EditorTabs.open(projectId, selected) }
    val file = remember(projectId, selected) { File(context.filesDir, "projects/$projectId/$selected") }
    var doc by remember(file) { mutableStateOf<EditableText?>(null) }
    var index by remember(file) { mutableStateOf<LineIndex?>(null) }
    var windowStart by remember(file) { mutableIntStateOf(0) }
    var window by remember(file) { mutableStateOf<List<String>>(emptyList()) }
    var ready by remember(file) { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var wrap by remember(settings.wordWrap) { mutableStateOf(settings.wordWrap) }
    var findHit by remember(file) { mutableIntStateOf(-1) }
    var aiOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val horizontal = rememberScrollState()
    LaunchedEffect(file) {
        val loaded = withContext(Dispatchers.IO) {
            val text = EditableText(file)
            val lines = if (text.editable) null else LineIndex(file)
            text to lines
        }
        doc = loaded.first
        index = loaded.second
        window = withContext(Dispatchers.IO) { loaded.first.window(0, 160) }
        ready = true
    }
    LaunchedEffect(listState, doc, index) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .debounce(60)
            .collect { start ->
                val from = (start - 30).coerceAtLeast(0)
                windowStart = from
                window = withContext(Dispatchers.IO) {
                    doc?.window(from, 180) ?: index?.lines(from, 180).orEmpty()
                }
            }
    }
    LaunchedEffect(query, doc) {
        if (query.isBlank() || doc == null || !doc!!.editable) return@LaunchedEffect
        delay(220)
        val hit = withContext(Dispatchers.Default) { doc!!.find(query, findHit + 1) }
        findHit = hit
        if (hit >= 0) listState.scrollToItem(hit)
    }
    val lineCount = doc?.let { if (it.editable) it.lines.size else index?.lineCount ?: 0 } ?: 0
    val palette = LocalEditorPalette.current
    EditorBody(
        tabs = tabs.ifEmpty { listOf(file.name) },
        selectedTab = tabs.indexOf(selected).coerceAtLeast(0),
        path = selected.replace('/', ' ').let { selected.split('/').joinToString("  /  ") },
        find = query,
        onFind = { query = it },
        replace = replacement,
        onReplace = { replacement = it },
        onUndo = { doc?.undo() },
        onRedo = { doc?.redo() },
        onSave = {
            val current = doc ?: return@EditorBody
            if (!current.editable) {
                context.graph().ui.show("This file is larger than 512 KB and opens read-only.")
                return@EditorBody
            }
            scope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { current.save() } }
                context.graph().ui.show(if (saved.isSuccess) "File saved" else saved.exceptionOrNull()?.message ?: "Save failed")
            }
        },
        onNext = {
            val current = doc ?: return@EditorBody
            val hit = current.find(query, findHit + 1)
            findHit = hit
        },
        onReplaceAll = {
            val current = doc ?: return@EditorBody
            val count = current.replaceAll(query, replacement)
            context.graph().ui.show("Replaced $count lines")
        },
        javaToggle = if (!file.extension.equals("smali", true)) null else if (doc?.editable == false) null else "Lines",
        onJava = {},
        code = if (!ready) " " else if (doc?.editable == false) "Showing a window of a large file. It is not loaded as one string." else window.joinToString("\n"),
        language = if (file.extension.equals("xml", true)) "xml" else "smali",
        wrap = wrap,
        onToggleWrap = { wrap = !wrap },
        dirty = doc?.dirty == true,
        onTab = { indexTab -> tabs.getOrNull(indexTab)?.let { selected = it } },
        onAsk = { aiOpen = !aiOpen },
        assistant = if (aiOpen) {
            { EditorAiPanel(file, doc, windowStart, window) }
        } else null,
        codeSlot = {
            if (!ready) {
                com.apkeditor.ui.LoadingLine("Indexing lines")
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(lineCount) { line ->
                        val text = window.getOrNull(line - windowStart).orEmpty()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .then(if (wrap) Modifier else Modifier.horizontalScroll(horizontal))
                                .padding(horizontal = com.apkeditor.ui.theme.Space.x3),
                        ) {
                            Text(
                                (line + 1).toString().padStart(4, ' '),
                                style = CodeStyle.copy(color = palette.gutter),
                                modifier = Modifier.width(androidx.compose.ui.unit.Dp(44f)),
                            )
                            Text(
                                colorLine(text, file.extension, palette),
                                style = CodeStyle,
                                softWrap = wrap,
                                maxLines = if (wrap) 8 else 1,
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun EditorAiPanel(file: File, doc: EditableText?, windowStart: Int, window: List<String>) {
    val context = LocalContext.current
    val store = remember { com.apkeditor.assistant.NvidiaKeyStore(context) }
    val client = remember { com.apkeditor.assistant.NvidiaClient() }
    val scope = rememberCoroutineScope()
    var answer by remember { mutableStateOf(if (store.hasKey()) "" else "Add an NVIDIA API key in Settings.") }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun excerpt(): String = window.joinToString("\n").take(12_000)
    fun ask(action: String, extra: String) {
        if (!store.hasKey()) {
            answer = "Add an NVIDIA API key in Settings."
            return
        }
        if (window.isEmpty()) {
            answer = "The file window is still loading."
            return
        }
        answer = ""
        proposal = null
        busy = true
        scope.launch(Dispatchers.IO) {
            try {
                val messages = listOf(
                    com.apkeditor.assistant.ChatLine(
                        "system",
                        "You are inside the APK Editor code view. Do not claim a file was written. " +
                            "If you propose a replacement for the excerpt, end with a line ---PROPOSAL--- then the full replacement text, then a line ---END---.",
                    ),
                    com.apkeditor.assistant.ChatLine(
                        "user",
                        "Path: ${file.path}\nType: ${file.extension}\nAction: $action\n$extra\n\nExcerpt:\n${excerpt()}",
                    ),
                )
                val buffer = StringBuilder()
                client.complete(store, messages) { delta ->
                    buffer.append(delta)
                    val visible = buffer.toString().substringBefore("---PROPOSAL---")
                    scope.launch(Dispatchers.Main) { answer = visible }
                }
                val full = buffer.toString()
                val proposed = full.substringAfter("---PROPOSAL---", "").substringBefore("---END---").trim().ifBlank { null }
                withContext(Dispatchers.Main) {
                    proposal = proposed
                    busy = false
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    answer = t.message ?: "The assistant stopped."
                    busy = false
                    context.graph().ui.show(answer)
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(com.apkeditor.ui.theme.Space.x3)) {
        Text("Assistant", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(com.apkeditor.ui.theme.Space.x2)) {
            com.apkeditor.ui.Choice("Explain", false) { ask("Explain this code", "") }
            com.apkeditor.ui.Choice("Bugs", false) { ask("Find bugs and security issues", "") }
            com.apkeditor.ui.Choice("Suggest fix", false) { ask("Suggest a fix", "Propose a replacement only if one is justified.") }
        }
        com.apkeditor.ui.Field(prompt, { prompt = it }, "Ask about this file", Modifier.padding(top = com.apkeditor.ui.theme.Space.x2))
        com.apkeditor.ui.QuietButton("Ask", Modifier.padding(top = com.apkeditor.ui.theme.Space.x2)) { ask("Answer the question", prompt) }
        if (busy) com.apkeditor.ui.LoadingLine("Streaming")
        if (answer.isNotBlank()) {
            Text(answer.take(4000), style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = com.apkeditor.ui.theme.Space.x2))
        }
        proposal?.let { next ->
            Text("Proposed edit", style = androidx.compose.material3.MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = com.apkeditor.ui.theme.Space.x2))
            Text(next.take(1500), style = CodeStyle)
            com.apkeditor.ui.PrimaryButton("Apply", Modifier.padding(top = com.apkeditor.ui.theme.Space.x2)) {
                val current = doc
                if (current == null || !current.editable) {
                    context.graph().ui.show("This file is read-only. Nothing was written.")
                    return@PrimaryButton
                }
                current.replaceRange(windowStart, window.size, next.lines())
                context.graph().ui.show("Applied in the editor. Save to write the file.")
                proposal = null
            }
        }
    }
}

private fun colorLine(line: String, extension: String, palette: com.apkeditor.ui.theme.EditorPalette): androidx.compose.ui.text.AnnotatedString {
    if (line.startsWith("#") || line.trimStart().startsWith("//") || line.contains("<!--")) {
        return androidx.compose.ui.text.AnnotatedString(line, SpanStyle(color = palette.comment))
    }
    val xml = extension.equals("xml", true)
    return buildAnnotatedString {
        var i = 0
        while (i < line.length) {
            if (line[i] == '"') {
                val end = line.indexOf('"', i + 1).let { if (it < 0) line.lastIndex else it }
                withStyle(SpanStyle(color = palette.string)) {
                    append(line.substring(i, (end + 1).coerceAtMost(line.length)))
                }
                i = end + 1
                continue
            }
            if (xml && line[i] == '<') {
                val end = line.indexOf('>', i).let { if (it < 0) line.lastIndex else it }
                withStyle(SpanStyle(color = palette.keyword)) {
                    append(line.substring(i, (end + 1).coerceAtMost(line.length)))
                }
                i = end + 1
                continue
            }
            append(line[i])
            i++
        }
    }
}
