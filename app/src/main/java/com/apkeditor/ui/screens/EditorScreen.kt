package com.apkeditor.ui.screens

import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.viewinterop.AndroidView
import com.apkeditor.assistant.ChatLine
import com.apkeditor.assistant.NvidiaClient
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.engine.LineIndex
import com.apkeditor.engine.ProjectTextFiles
import com.apkeditor.ui.EmptyState
import com.apkeditor.ui.Field
import com.apkeditor.ui.LoadingLine
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.Panel
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.studio.EditorBody
import com.apkeditor.ui.theme.CodeStyle
import com.apkeditor.ui.theme.LocalEditorPalette
import com.apkeditor.ui.theme.Space
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class CodeDraft(initial: String) {
    var saved = initial
    var text = initial
    var cursor = 0
    var dirty by mutableStateOf(false)
}

private object RecentEditorFiles {
    private val projects = mutableMapOf<String, List<String>>()
    fun open(project: String, path: String): List<String> =
        (projects[project].orEmpty().filterNot { it == path } + path).takeLast(24).also { projects[project] = it }
}

@Composable
fun EditorScreen(projectId: String, relativePath: String, settings: SettingsSnapshot, onBack: () -> Unit) {
    val context = LocalContext.current
    val project = remember(projectId) { File(context.filesDir, "projects/$projectId") }
    var selected by rememberSaveable(projectId, relativePath) { mutableStateOf(relativePath) }
    val tabs = remember(projectId, relativePath) { RecentEditorFiles.open(projectId, relativePath) }
    val drafts = remember(project) { mutableStateMapOf<String, CodeDraft>() }
    val file = remember(project, selected) { runCatching { ProjectTextFiles.resolve(project, selected) }.getOrNull() }
    var viewer by remember(file) { mutableStateOf<LineIndex?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var liveEditor by remember { mutableStateOf<CodeEditor?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var replacement by rememberSaveable { mutableStateOf("") }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var wrap by rememberSaveable(settings.wordWrap) { mutableStateOf(settings.wordWrap) }
    var assistantOpen by rememberSaveable { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(file) {
        if (file == null) {
            error = "This file is outside the project."
            return@LaunchedEffect
        }
        if (selected in drafts) return@LaunchedEffect
        val path = selected
        try {
            withContext(Dispatchers.IO) {
                require(file.isFile) { "This file is missing from the project." }
                if (file.length() > ProjectTextFiles.MAX_EDIT_BYTES) {
                    require(ProjectTextFiles.canPreview(file)) { "This file cannot be read as text." }
                    null to LineIndex(file)
                } else {
                    ProjectTextFiles.read(file) to null
                }
            }.let { (text, index) ->
                if (text != null) drafts[path] = CodeDraft(text)
                viewer = index
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "This file cannot be read as text."
        }
    }

    val draft = drafts[selected]
    val exit = {
        keyboard?.hide()
        if (!saving) {
            if (drafts.values.any { it.dirty }) confirmExit = true else onBack()
        }
    }
    BackHandler(enabled = !confirmExit, onBack = exit)

    fun findNext() {
        val editor = liveEditor ?: return
        if (query.isEmpty()) return
        val text = editor.text.toString()
        val index = text.indexOf(query, editor.cursor.right, ignoreCase = true)
            .takeIf { it >= 0 } ?: text.indexOf(query, ignoreCase = true)
        if (index < 0) {
            context.graph().ui.show("No matches")
            return
        }
        val start = editor.text.indexer.getCharPosition(index)
        val end = editor.text.indexer.getCharPosition(index + query.length)
        editor.setSelectionRegion(start.line, start.column, end.line, end.column)
        editor.ensureSelectionVisible()
    }

    EditorBody(
        tabs = tabs, selectedTab = tabs.indexOf(selected).coerceAtLeast(0), path = selected,
        find = query, onFind = { query = it }, replace = replacement, onReplace = { replacement = it },
        onUndo = { liveEditor?.undo() }, onRedo = { liveEditor?.redo() },
        onSave = save@{
            val editor = liveEditor ?: return@save
            if (draft == null || file == null || saving || !draft.dirty) return@save
            val submitted = editor.text.toString()
            val expected = draft.saved
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { ProjectTextFiles.save(file, expected, submitted) }
                    draft.saved = submitted
                    draft.dirty = if (liveEditor === editor) !editor.text.contentEquals(submitted) else draft.text != submitted
                    context.graph().ui.show("File saved")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    context.graph().ui.show(failure.message ?: "Could not save the file.")
                } finally {
                    saving = false
                }
            }
        },
        onNext = ::findNext,
        onReplaceAll = replace@{
            val editor = liveEditor ?: return@replace
            if (query.isEmpty()) return@replace
            val old = editor.text.toString()
            val updated = old.replace(query, replacement, ignoreCase = true)
            if (old != updated) editor.text.replace(0, old.length, updated)
            else context.graph().ui.show("No matches to replace")
        },
        javaToggle = null, onJava = {}, code = "", language = file?.extension.orEmpty(),
        dirty = draft?.dirty == true,
        wrap = wrap, onToggleWrap = { wrap = !wrap }, showSearch = showSearch,
        onToggleSearch = { showSearch = !showSearch }, onBack = exit,
        onTab = { index ->
            tabs.getOrNull(index)?.let { target ->
                if (target != selected && !saving) {
                    liveEditor = null
                    selected = target
                }
            }
        },
        onAsk = if (draft != null) { { assistantOpen = !assistantOpen; keyboard?.hide() } } else null,
        assistant = if (assistantOpen && draft != null && file != null) {
            { key(file) { EditorAssistant(selected) { liveEditor } } }
        } else null,
        codeSlot = {
            when {
                draft != null -> key(file) {
                    NativeEditor(draft, file?.extension.orEmpty(), settings, wrap, onAttach = { liveEditor = it }, onDetach = {
                        if (liveEditor === it) liveEditor = null
                    })
                }
                viewer != null -> LargeFileViewer(viewer!!, wrap)
                error != null -> EmptyState("Unable to open file", error.orEmpty(), Icons.Outlined.Code)
                else -> LoadingLine("Opening file")
            }
        },
    )
    if (confirmExit) {
        AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("Discard unsaved edits?") },
            text = { Text("Save your work in each edited tab before leaving.") },
            confirmButton = { PrimaryButton("Discard edits", onClick = onBack) },
            dismissButton = { QuietButton("Keep editing") { confirmExit = false } })
    }
}

@Composable
private fun NativeEditor(
    draft: CodeDraft,
    extension: String,
    settings: SettingsSnapshot,
    wrap: Boolean,
    onAttach: (CodeEditor) -> Unit,
    onDetach: (CodeEditor) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val palette = LocalEditorPalette.current
    val scheme = remember(colors, palette) {
        EditorColorScheme().apply {
            setColor(EditorColorScheme.WHOLE_BACKGROUND, colors.background.toArgb())
            setColor(EditorColorScheme.TEXT_NORMAL, colors.onBackground.toArgb())
            setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, colors.surface.toArgb())
            setColor(EditorColorScheme.LINE_NUMBER, colors.onSurfaceVariant.toArgb())
            setColor(EditorColorScheme.LINE_NUMBER_CURRENT, colors.primary.toArgb())
            setColor(EditorColorScheme.CURRENT_LINE, colors.surfaceVariant.copy(alpha = 0.55f).toArgb())
            setColor(EditorColorScheme.SELECTION_INSERT, colors.primary.toArgb())
            setColor(EditorColorScheme.SELECTION_HANDLE, colors.primary.toArgb())
            setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND, colors.primaryContainer.toArgb())
            setColor(EditorColorScheme.TEXT_SELECTED, colors.onPrimaryContainer.toArgb())
            setColor(EditorColorScheme.LINE_DIVIDER, colors.outlineVariant.toArgb())
            setColor(EditorColorScheme.KEYWORD, palette.keyword.toArgb())
            setColor(EditorColorScheme.LITERAL, palette.string.toArgb())
            setColor(EditorColorScheme.COMMENT, palette.comment.toArgb())
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            CodeEditor(context).apply {
                contentDescription = "Code editor"
                typefaceText = Typeface.MONOSPACE
                typefaceLineNumber = Typeface.MONOSPACE
                if (extension.equals("xml", true) || extension.equals("smali", true)) {
                    setEditorLanguage(ProjectCodeLanguage(extension.equals("xml", true)))
                }
                setText(draft.text)
                val position = text.indexer.getCharPosition(draft.cursor.coerceIn(0, text.length))
                setSelection(position.line, position.column)
                subscribeAlways(ContentChangeEvent::class.java) { draft.dirty = !text.contentEquals(draft.saved) }
                onAttach(this)
            }
        },
        update = { editor ->
            if (editor.colorScheme !== scheme) editor.colorScheme = scheme
            if (editor.isWordwrap != wrap) editor.setWordwrap(wrap)
            if (editor.isLineNumberEnabled != settings.lineNumbers) editor.isLineNumberEnabled = settings.lineNumbers
            editor.setTextSize(settings.fontSize)
        },
        onRelease = { editor ->
            draft.text = editor.text.toString()
            draft.cursor = editor.cursor.right
            onDetach(editor)
            editor.release()
        },
    )
}

private class ProjectCodeLanguage(xml: Boolean) : EmptyLanguage() {
    private val tokens = if (xml) {
        Regex("""<!--.*|</?[A-Za-z_:][\w:.-]*|"[^"]*"""")
    } else {
        Regex("""^\s*\.[\w-]+|"[^"]*"|#.*""")
    }
    private val analyzer = object : SimpleAnalyzeManager<Unit>() {
        override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
            val spans = MappedSpans.Builder()
            for ((line, content) in text.lineSequence().withIndex()) {
                if (delegate.isCancelled) break
                spans.addIfNeeded(line, 0, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                for (match in tokens.findAll(content)) {
                    val first = match.value.firstOrNull()
                    val color = when {
                        first == '"' -> EditorColorScheme.LITERAL
                        first == '#' || match.value.startsWith("<!--") -> EditorColorScheme.COMMENT
                        else -> EditorColorScheme.KEYWORD
                    }
                    spans.addIfNeeded(line, match.range.first, TextStyle.makeStyle(color))
                    spans.addIfNeeded(line, match.range.last + 1, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                }
            }
            return Styles(spans.build())
        }
    }

    override fun getAnalyzeManager() = analyzer
}

@Composable
private fun LargeFileViewer(index: LineIndex, wrap: Boolean) {
    val scroll = rememberLazyListState()
    var window by remember(index) { mutableStateOf(0 to emptyList<String>()) }
    LaunchedEffect(index, scroll) {
        snapshotFlow { (scroll.firstVisibleItemIndex / 64 * 64 - 64).coerceAtLeast(0) }.collect { start ->
            window = start to withContext(Dispatchers.IO) { index.lines(start, 192, maxLineBytes = 8192) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Read-only · Files over 512 KB open in a preview", style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(Space.x3))
        LazyColumn(state = scroll, modifier = Modifier.weight(1f)) {
            items(index.lineCount) { line ->
                Text("${line + 1}  ${window.second.getOrNull(line - window.first).orEmpty()}",
                    modifier = Modifier.padding(horizontal = Space.x3), style = CodeStyle,
                    softWrap = wrap, maxLines = if (wrap) Int.MAX_VALUE else 1)
            }
        }
    }
}

private data class EditorEdit(val start: Int, val before: String, val after: String, val expected: String)

@Composable
private fun EditorAssistant(path: String, currentEditor: () -> CodeEditor?) {
    val context = LocalContext.current
    val store = remember { NvidiaKeyStore(context) }
    val scope = rememberCoroutineScope()
    val client = remember { NvidiaClient() }
    var prompt by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    val streamed = remember { MutableStateFlow("") }
    val liveAnswer by streamed.collectAsState()
    var proposal by remember { mutableStateOf<EditorEdit?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    DisposableEffect(client) { onDispose { client.cancel() } }

    fun send(request: String) {
        if (busy || request.isBlank() || !store.hasKey()) return
        val editor = currentEditor() ?: return
        val text = editor.text.toString()
        val selected = editor.cursor.left != editor.cursor.right
        val cursor = editor.cursor.left
        val start = if (selected || cursor == 0) cursor else text.lastIndexOf('\n', cursor - 1) + 1
        val limit = (start + 6000).coerceAtMost(text.length)
        val end = if (selected) editor.cursor.right else if (limit == text.length) limit else {
            (text.lastIndexOf('\n', limit - 1) + 1).takeIf { it > start } ?: limit
        }
        if (end - start > 12_000) {
            answer = "Select a smaller section to edit."
            return
        }
        val excerpt = text.substring(start, end)
        val messages = listOf(
            ChatLine("system", "You are a coding assistant. Explain your answer for the file excerpt. " +
                "For an edit, put the complete replacement for exactly the supplied excerpt between standalone lines ---PROPOSAL--- and ---END---. " +
                "Keep all unchanged code within that range. An empty replacement deletes the excerpt. The user reviews edits before applying them."),
            ChatLine("user", "File: $path\nRequest: $request\n\nExcerpt:\n$excerpt"),
        )
        focus.clearFocus()
        prompt = ""
        answer = ""
        proposal = null
        busy = true
        job = scope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    val buffer = StringBuilder()
                    client.complete(store, messages, enableTools = false) { delta ->
                        ensureActive()
                        buffer.append(delta)
                        streamed.value = buffer.toString().substringBefore("---PROPOSAL---")
                    }
                    buffer.toString()
                }
                val parsed = parseEditorResponse(response)
                answer = parsed.first.ifBlank { if (parsed.second == null) "No answer received." else "" }
                parsed.second?.takeIf { it != excerpt }?.let { proposal = EditorEdit(start, excerpt, it, text) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                answer = failure.message ?: "The assistant stopped."
            } finally {
                streamed.value = ""
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        Text("Code assistant", style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            item {
                Text(if (store.hasKey()) "Select code to focus the request. Changes apply to your draft." else "Add an NVIDIA API key in Settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) item { LoadingLine("Reviewing code") }
            val display = if (busy) liveAnswer else answer
            if (display.isNotBlank()) item { Text(display, style = MaterialTheme.typography.bodyMedium) }
            proposal?.let { edit ->
                item {
                    Panel {
                        Column(Modifier.padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                            Text("Proposed edit", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                                PrimaryButton("Apply to draft") {
                                    val editor = currentEditor()
                                    val end = edit.start + edit.before.length
                                    if (editor == null || !editor.text.contentEquals(edit.expected)) {
                                        answer = "The code changed. Request a new edit for the updated draft."
                                    } else {
                                        editor.text.replace(edit.start, end, edit.after)
                                        val start = editor.text.indexer.getCharPosition(edit.start)
                                        val stop = editor.text.indexer.getCharPosition(edit.start + edit.after.length)
                                        editor.setSelectionRegion(start.line, start.column, stop.line, stop.column)
                                        editor.ensureSelectionVisible()
                                        answer = "Applied to draft. Save to write the file."
                                    }
                                    proposal = null
                                }
                                QuietButton("Dismiss") { proposal = null }
                            }
                            Text("Before", style = MaterialTheme.typography.labelMedium)
                            MonoBlock(edit.before.ifEmpty { "Empty selection" })
                            Text("After", style = MaterialTheme.typography.labelMedium)
                            MonoBlock(edit.after.ifEmpty { "Delete this section" })
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            Field(prompt, { prompt = it }, "Ask or request an edit", Modifier.weight(1f), singleLine = false,
                maxLines = 3, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default))
            if (busy) QuietButton("Stop") { job?.cancel(); client.cancel() }
            else PrimaryButton("Send", enabled = store.hasKey() && prompt.isNotBlank()) { send(prompt) }
        }
    }
}

internal fun parseEditorResponse(response: String): Pair<String, String?> {
    val start = Regex("(?m)^---PROPOSAL---[ \\t]*\\r?$").find(response) ?: return response.trim() to null
    val end = Regex("(?m)^---END---[ \\t]*\\r?$").find(response, start.range.last + 1)
        ?: return response.substring(0, start.range.first).trim() to null
    val replacement = response.substring(start.range.last + 1, end.range.first)
        .removePrefix("\n").removeSuffix("\n").removeSuffix("\r")
    return response.substring(0, start.range.first).trim() to replacement
}
