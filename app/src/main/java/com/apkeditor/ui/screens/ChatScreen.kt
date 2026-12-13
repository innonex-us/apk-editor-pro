package com.apkeditor.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.apkeditor.assistant.AssistantTools
import com.apkeditor.assistant.ChatHistory
import com.apkeditor.assistant.ChatLine
import com.apkeditor.assistant.NvidiaClient
import com.apkeditor.assistant.NvidiaKeyStore
import com.apkeditor.assistant.Proposal
import com.apkeditor.core.graph
import com.apkeditor.ui.studio.ChatBody
import com.apkeditor.ui.studio.ChatMessage
import com.apkeditor.ui.studio.ProposalUi
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun ChatScreen(projectId: String?, focusFile: String, onBack: () -> Unit, onJob: (UUID) -> Unit) {
    val context = LocalContext.current
    val store = remember { NvidiaKeyStore(context) }
    val projectDir = remember(projectId) { projectId?.let { File(context.filesDir, "projects/$it") }?.takeIf { it.isDirectory } }
    val lines = remember(projectId) { mutableStateListOf<ChatLine>() }
    val proposals = remember(projectId) { mutableStateListOf<Proposal>() }
    var input by rememberSaveable(projectId) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var projectName by remember(projectId) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val client = remember { NvidiaClient() }
    val scope = rememberCoroutineScope()
    val streamed = remember { MutableStateFlow("") }
    val streamedText by streamed.collectAsState()
    DisposableEffect(client) { onDispose { client.cancel() } }

    LaunchedEffect(projectId) {
        val (history, name) = withContext(Dispatchers.IO) {
            val title = if (projectDir == null) null else runCatching {
                context.graph().projects.list().firstOrNull { it.id == projectId }?.name
            }.getOrNull()
            ChatHistory.load(context, projectId) to title
        }
        projectName = name
        lines.addAll(history)
        ready = true
    }

    fun send(text: String) {
        if (text.isBlank() || busy || applying || !ready || !store.hasKey()) return
        input = ""
        error = null
        busy = true
        lines += ChatLine("user", text.trim())
        job = scope.launch {
            try {
                val instruction = ChatLine("system", buildString {
                    append("You are the coding assistant in APK Editor. ")
                    if (projectDir == null) append("There is no open project. Answer general development questions. ")
                    else append("Use the project tools to read code and propose exact edits. Use propose_file_edit for a concrete edit. A proposal requires user confirmation. ")
                    if (focusFile.isNotBlank()) append("The active project file is $focusFile.")
                })
                repeat(4) {
                    val snapshot = lines.toList()
                    val firstTurn = snapshot.indices.filter { snapshot[it].role == "user" }.takeLast(6).firstOrNull() ?: 0
                    val transcript = listOf(instruction) + snapshot.drop(firstTurn)
                    val buffer = StringBuilder()
                    val calls = withContext(Dispatchers.IO) {
                        client.complete(store, transcript, enableTools = projectDir != null) { delta ->
                            ensureActive()
                            buffer.append(delta)
                            streamed.value = buffer.toString()
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val response = buffer.toString()
                    if (calls.isEmpty()) {
                        streamed.value = ""
                        if (response.isNotBlank()) lines += ChatLine("assistant", response)
                        return@launch
                    }
                    val results = withContext(Dispatchers.IO) {
                        calls.map { call ->
                            ensureActive()
                            val local = mutableListOf<Proposal>()
                            AssistantTools.run(context, projectDir, call, local) to local
                        }
                    }
                    val encoded = JSONArray()
                    calls.forEach { call ->
                        encoded.put(JSONObject().put("id", call.id).put("type", "function")
                            .put("function", JSONObject().put("name", call.name).put("arguments", call.arguments)))
                    }
                    lines += ChatLine("assistant", response, toolCalls = encoded)
                    calls.zip(results).forEach { (call, result) ->
                        proposals.addAll(result.second)
                        lines += ChatLine("tool", result.first, toolCallId = call.id)
                    }
                    streamed.value = ""
                }
                lines += ChatLine("assistant", "Review the proposed changes or ask a follow-up.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "The assistant stopped."
            } finally {
                streamed.value = ""
                val snapshot = lines.toList()
                val saved = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    runCatching { ChatHistory.save(context, projectId, snapshot) }
                }
                if (saved.isFailure && error == null) error = "Could not save this conversation."
                busy = false
            }
        }
    }

    val proposal = proposals.firstOrNull()
    val visible = lines.filter { it.role != "tool" && it.content.isNotBlank() }
        .map { ChatMessage(it.role, it.content) }
    ChatBody(
        titled = projectDir != null,
        model = store.model().substringAfterLast('/'),
        hasKey = store.hasKey(),
        busy = busy,
        error = error,
        messages = if (streamedText.isNotBlank()) visible + ChatMessage("assistant", streamedText) else visible,
        proposal = proposal?.let { ProposalUi(it.title, it.diff) },
        input = input,
        onInput = { input = it },
        onSend = { send(input) },
        onStop = { job?.cancel(); client.cancel() },
        canSend = ready && !applying,
        applying = applying,
        projectName = projectName,
        onBack = onBack,
        onSuggest = { label ->
            val prompt = when (label) {
                "Explain this APK" -> "Explain the open project's structure and key components."
                "Review code" -> "Review code in this project for correctness issues. Explain where you found each issue."
                "Suggest an edit" -> "Find a small correctness improvement and propose an exact edit for review."
                else -> label
            }
            send(prompt)
        },
        onApply = apply@{
            val edit = proposal ?: return@apply
            if (busy || applying) return@apply
            applying = true
            error = null
            scope.launch {
                try {
                    var rebuild: String? = null
                    val result = withContext(Dispatchers.IO) {
                        AssistantTools.apply(context, projectDir, edit) { rebuild = it }
                    }
                    proposals.remove(edit)
                    lines += ChatLine("assistant", result)
                    val snapshot = lines.toList()
                    withContext(Dispatchers.IO) { ChatHistory.save(context, projectId, snapshot) }
                    rebuild?.let { id ->
                        val request = com.apkeditor.work.pipelineRequest(androidx.work.workDataOf("op" to "build", "projectId" to id, "name" to id))
                        androidx.work.WorkManager.getInstance(context).enqueue(request)
                        onJob(request.id)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not apply this edit."
                } finally {
                    applying = false
                }
            }
        },
        onDismissProposal = { if (!applying) proposal?.let { proposals.remove(it) } },
    )
}
