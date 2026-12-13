package com.apkeditor.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkeditor.assistant.AssistantTools
import com.apkeditor.assistant.ChatHistory
import com.apkeditor.assistant.ChatLine
import com.apkeditor.assistant.NvidiaClient
import com.apkeditor.assistant.NvidiaException
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.assistant.Proposal
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.Panel
import com.apkeditor.ui.theme.Mono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Composable
fun ChatScreen(projectId: String?, focusFile: String, onJob: (java.util.UUID) -> Unit) {
    val context = LocalContext.current
    val store = remember { NvidiaKeyStore(context) }
    val projectDir = remember(projectId) { projectId?.let { File(context.filesDir, "projects/$it") }?.takeIf { it.isDirectory } }
    val lines = remember { mutableStateListOf<ChatLine>() }
    val proposals = remember { mutableStateListOf<Proposal>() }
    var input by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(store.model()) }
    var customModel by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf(store.temperature().toString()) }
    var maxTokens by remember { mutableStateOf(store.maxTokens().toString()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val client = remember { NvidiaClient() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    LaunchedEffect(projectId) {
        lines.clear()
        lines.addAll(ChatHistory.load(context, projectId))
    }
    fun persist() {
        ChatHistory.save(context, projectId, lines.toList())
    }
    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isBlank() || busy) return
        store.setModel(if (customModel.isNotBlank()) customModel else model)
        temperature.toFloatOrNull()?.let { store.setTemperature(it) }
        maxTokens.toIntOrNull()?.let { store.setMaxTokens(it) }
        lines += ChatLine("user", prompt)
        lines += ChatLine("assistant", "")
        input = ""
        error = null
        busy = true
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    runAgent(context, store, client, projectDir, lines, proposals) { persist() }
                }
            } catch (e: NvidiaException) {
                error = e.message
                if (lines.lastOrNull()?.content?.isBlank() == true && lines.lastOrNull()?.role == "assistant") lines.removeAt(lines.lastIndex)
            } catch (t: Throwable) {
                error = t.message ?: "The assistant stopped."
            } finally {
                busy = false
                persist()
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(if (projectId == null) "Assistant" else "Assistant · project", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            NvidiaKeyStore.MODELS.forEach { item ->
                FilterChip(
                    selected = model == item && customModel.isBlank(),
                    onClick = { model = item; customModel = ""; store.setModel(item) },
                    label = { Text(item.substringAfterLast('/').take(18), style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        OutlinedTextField(customModel, { customModel = it }, Modifier.fillMaxWidth(), label = { Text("Model id") }, singleLine = true, placeholder = { Text(model) })
        Row {
            OutlinedTextField(temperature, { temperature = it }, Modifier.weight(1f).padding(end = 8.dp), label = { Text("Temperature") }, singleLine = true)
            OutlinedTextField(maxTokens, { maxTokens = it }, Modifier.weight(1f), label = { Text("Max tokens") }, singleLine = true)
        }
        if (!store.hasKey()) Text("Add an NVIDIA API key in Settings before sending.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(lines.filter { it.role != "tool" && it.toolCalls == null && it.content.isNotBlank() }) { line ->
                MessageBlock(line.role, line.content)
            }
            items(proposals, key = { it.id }) { proposal ->
                Panel {
                    Text(proposal.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    MonoBlock(proposal.diff.take(2000), Modifier.padding(vertical = 8.dp))
                    Row {
                        TextButton(onClick = {
                            val result = AssistantTools.apply(context, projectDir, proposal) { id ->
                                val request = com.apkeditor.work.pipelineRequest(
                                    androidx.work.workDataOf("op" to "build", "projectId" to id, "name" to id),
                                )
                                androidx.work.WorkManager.getInstance(context).enqueue(request)
                                onJob(request.id)
                            }
                            proposals.remove(proposal)
                            lines += ChatLine("assistant", result)
                            persist()
                        }) { Text("Apply") }
                        TextButton(onClick = { proposals.remove(proposal) }) { Text("Dismiss") }
                    }
                }
            }
        }
        Row(Modifier.padding(vertical = 6.dp)) {
            listOf(
                "Explain this APK" to "Analyze the open project and explain its package, permissions, and components. Do not modify files.",
                "Find trackers" to "Analyze and list ad and tracker SDKs. Do not modify files.",
                "Make it debuggable" to "Propose setting android:debuggable to true. Wait for confirmation.",
                "Translate strings" to "Read strings and propose French translations with propose_string_edit. Do not apply them.",
            ).forEach { (label, prompt) ->
                TextButton(onClick = { send(if (focusFile.isBlank()) prompt else "$prompt\nFocus file: $focusFile") }) { Text(label) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), label = { Text("Message") })
            if (busy) {
                IconButton(onClick = { client.cancel(); job?.cancel(); busy = false }) { Icon(Icons.Outlined.Stop, contentDescription = "Stop") }
            } else {
                TextButton(onClick = { send(input) }) { Text("Send") }
                TextButton(onClick = {
                    val last = lines.lastOrNull { it.role == "user" }?.content ?: return@TextButton
                    send(last)
                }) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun MessageBlock(role: String, content: String) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Text(if (role == "user") "You" else "Assistant", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val parts = splitMarkdown(content)
        parts.forEach { part ->
            if (part.code) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(part.lang.ifBlank { "code" }, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard.setPrimaryClip(ClipData.newPlainText("code", part.text))
                    }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy code") }
                }
                Text(part.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
                Hairline()
            } else {
                Text(part.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

private data class Md(val code: Boolean, val lang: String, val text: String)

private fun splitMarkdown(source: String): List<Md> {
    val out = ArrayList<Md>()
    val lines = source.split('\n')
    val buf = StringBuilder()
    var code = false
    var lang = ""
    fun flush(isCode: Boolean) {
        if (buf.isNotEmpty()) {
            out += Md(isCode, lang, buf.toString().trimEnd())
            buf.clear()
        }
    }
    for (line in lines) {
        if (line.startsWith("```")) {
            if (code) {
                flush(true)
                code = false
                lang = ""
            } else {
                flush(false)
                code = true
                lang = line.removePrefix("```").trim()
            }
        } else buf.append(line).append('\n')
    }
    flush(code)
    return out.ifEmpty { listOf(Md(false, "", source)) }
}

private suspend fun runAgent(
    context: android.content.Context,
    store: NvidiaKeyStore,
    client: NvidiaClient,
    projectDir: File?,
    lines: androidx.compose.runtime.snapshots.SnapshotStateList<ChatLine>,
    proposals: androidx.compose.runtime.snapshots.SnapshotStateList<Proposal>,
    persist: () -> Unit,
) {
    val system = ChatLine(
        "system",
        "You are the on-device assistant inside APK Editor. The open project is ${projectDir?.absolutePath ?: "none"}. " +
            "Use tools to inspect it. Mutating tools only record a proposal. Never say a file changed until the tool result says the user confirmed. Be concise. Do not use emoji.",
    )
    fun ui(block: () -> Unit) = kotlinx.coroutines.runBlocking(Dispatchers.Main) { block() }
    repeat(3) {
        val transcript = listOf(system) + lines.filter { it.content.isNotBlank() || it.toolCalls != null }
        val buffer = StringBuilder()
        val calls = client.complete(store, transcript) { delta ->
            buffer.append(delta)
            ui {
                val index = lines.indexOfLast { it.role == "assistant" && it.toolCalls == null }
                if (index >= 0) lines[index] = ChatLine("assistant", buffer.toString())
            }
        }
        if (calls.isEmpty()) return
        val encoded = JSONArray()
        calls.forEach { call ->
            encoded.put(JSONObject()
                .put("id", call.id)
                .put("type", "function")
                .put("function", JSONObject().put("name", call.name).put("arguments", call.arguments)))
        }
        ui { lines += ChatLine("assistant", buffer.toString(), toolCalls = encoded) }
        for (call in calls) {
            val local = mutableListOf<Proposal>()
            val result = AssistantTools.run(context, projectDir, call, local)
            ui {
                proposals.addAll(local)
                lines += ChatLine("tool", result, toolCallId = call.id)
            }
        }
        ui { lines += ChatLine("assistant", "") }
        persist()
    }
}
