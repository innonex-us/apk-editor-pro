package com.apkeditor.assistant

import android.content.Context
import com.apkeditor.engine.DexSearch
import com.apkeditor.engine.ManifestFiles
import com.apkeditor.engine.ProjectTextFiles
import com.apkeditor.engine.PackageRenamer
import com.apkeditor.engine.PatchEngine
import com.apkeditor.engine.PatchRecipe
import com.apkeditor.engine.ValueDocuments
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class ChatLine(
    val role: String,
    val content: String,
    val toolCallId: String? = null,
    val toolCalls: JSONArray? = null,
)

data class Proposal(
    val id: String,
    val title: String,
    val diff: String,
    val kind: String,
    val payload: JSONObject,
)

class NvidiaException(val code: Int, message: String, val toolSupportError: Boolean = false) : Exception(message)

class NvidiaClient {
    @Volatile var connection: HttpURLConnection? = null
    private val stop = AtomicBoolean(false)

    fun cancel() {
        stop.set(true)
        connection?.disconnect()
    }

    data class ModelCatalog(val ids: List<String>, val warning: String?)

    fun listModels(store: NvidiaKeyStore): ModelCatalog {
        val key = store.apiKey()
        if (key.isBlank()) return ModelCatalog(NvidiaWire.FALLBACK, null)
        val url = store.baseUrl().trimEnd('/') + "/models"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Accept", "application/json")
            connectTimeout = 15_000
            readTimeout = 20_000
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return ModelCatalog(store.cachedModels(), NvidiaWire.explain(code, body))
            }
            val ids = NvidiaWire.parseCatalog(body)
            if (ids.isEmpty()) return ModelCatalog(NvidiaWire.FALLBACK, "NVIDIA returned no models. Using the built-in list.")
            store.setCachedModels(ids)
            return ModelCatalog(ids, null)
        } catch (e: NvidiaException) {
            return ModelCatalog(store.cachedModels(), e.message)
        } catch (e: UnknownHostException) {
            return ModelCatalog(store.cachedModels(), "No network. Showing saved models.")
        } catch (t: Throwable) {
            return ModelCatalog(store.cachedModels().ifEmpty { NvidiaWire.FALLBACK }, t.message ?: "Could not load the model list.")
        } finally {
            conn.disconnect()
        }
    }

    fun complete(
        store: NvidiaKeyStore,
        messages: List<ChatLine>,
        enableTools: Boolean = true,
        model: String = store.model(),
        onText: (String) -> Unit,
    ): List<ToolCall> {
        stop.set(false)
        val key = store.apiKey()
        if (key.isBlank()) throw NvidiaException(0, "Add an NVIDIA API key in Settings.")
        val body = JSONObject()
            .put("model", model)
            .put("temperature", store.temperature().toDouble())
            .put("max_tokens", store.maxTokens())
            .put("stream", true)
            .put("messages", messages.toJson())
            .apply { if (enableTools) put("tools", toolSchemas()).put("tool_choice", "auto") }
        val url = store.baseUrl().trimEnd('/') + "/chat/completions"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 120_000
        }
        connection = conn
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw NvidiaException(code, NvidiaWire.explain(code, err), enableTools && NvidiaWire.rejectsTools(code, err))
            }
            val calls = sortedMapOf<Int, ToolCallBuilder>()
            fun accept(data: String) {
                val json = JSONObject(data)
                val failure = json.optJSONObject("error")
                if (failure != null) {
                    val detail = failure.optString("message")
                    throw NvidiaException(failure.optInt("code", 0), detail.ifBlank { "NVIDIA returned an error." },
                        enableTools && NvidiaWire.rejectsTools(400, detail))
                }
                val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return
                val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message")
                val text = delta?.opt("content") as? String
                if (!text.isNullOrEmpty()) onText(text)
                val toolDeltas = delta?.optJSONArray("tool_calls")
                if (toolDeltas != null) for (i in 0 until toolDeltas.length()) {
                    val part = toolDeltas.getJSONObject(i)
                    val index = part.optInt("index", i)
                    val builder = calls.getOrPut(index) { ToolCallBuilder() }
                    if (part.has("id")) builder.id = part.optString("id")
                    val fn = part.optJSONObject("function") ?: continue
                    if (fn.has("name")) builder.name += fn.optString("name")
                    if (fn.has("arguments")) builder.args += fn.optString("arguments")
                }
                if (choice.optString("finish_reason") == "length") {
                    throw NvidiaException(0, "The response reached the token limit. Try a smaller request or raise Max tokens in Settings.")
                }
            }
            conn.inputStream.bufferedReader().use { reader ->
                if (conn.contentType?.contains("application/json", true) == true) {
                    if (!stop.get()) accept(reader.readText())
                } else {
                    reader.lineSequence().forEach { line ->
                        if (stop.get()) return@use
                        if (!line.startsWith("data:")) return@forEach
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") return@use
                        if (data.isNotBlank()) accept(data)
                    }
                }
            }
            return calls.values.map { it.build() }
        } catch (e: NvidiaException) {
            throw e
        } catch (e: UnknownHostException) {
            throw NvidiaException(0, "No network. The assistant needs a connection to NVIDIA.")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (t: Exception) {
            throw NvidiaException(0, t.message ?: "The assistant stopped.")
        } finally {
            conn.disconnect()
            connection = null
        }
    }
}

private class ToolCallBuilder {
    var id: String = ""
    var name: String = ""
    var args: String = ""
    fun build() = ToolCall(id.ifBlank { UUID.randomUUID().toString() }, name, args.ifBlank { "{}" })
}

data class ToolCall(val id: String, val name: String, val arguments: String)

private fun List<ChatLine>.toJson(): JSONArray {
    val array = JSONArray()
    for (line in this) {
        val obj = JSONObject().put("role", line.role)
        if (line.toolCalls != null) {
            obj.put("content", if (line.content.isBlank()) JSONObject.NULL else line.content)
            obj.put("tool_calls", line.toolCalls)
        } else {
            obj.put("content", line.content)
        }
        if (line.toolCallId != null) obj.put("tool_call_id", line.toolCallId)
        array.put(obj)
    }
    return array
}

private fun toolSchemas(): JSONArray = JSONArray().apply {
    fun tool(name: String, description: String, props: JSONObject, required: List<String>) {
        put(JSONObject()
            .put("type", "function")
            .put("function", JSONObject()
                .put("name", name)
                .put("description", description)
                .put("parameters", JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", JSONArray(required)))))
    }
    val str = { name: String, desc: String -> JSONObject().put("type", "string").put("description", desc) }
    tool("analyze_apk", "Analyze the open project. Read-only.", JSONObject(), emptyList())
    tool("read_project_file", "Read up to 12,000 characters of text from the open project.", JSONObject()
        .put("path", str("path", "Path relative to the project"))
        .put("start_line", JSONObject().put("type", "integer").put("description", "One-based first line")), listOf("path"))
    tool("list_project_files", "Find project files by filename.", JSONObject()
        .put("query", str("query", "Filename or relative path fragment")), emptyList())
    tool("search_project", "Search smali and xml in the open project.", JSONObject().put("query", str("query", "Text or regex")), listOf("query"))
    tool("propose_file_edit", "Propose an exact edit in one existing text file. The user reviews and applies it.", JSONObject()
        .put("path", str("path", "Path relative to the project"))
        .put("before", str("before", "Exact unmodified text that appears once in the file"))
        .put("after", str("after", "Replacement text. An empty value deletes the original text"))
        .put("reason", str("reason", "Short explanation of the edit")), listOf("path", "before", "after"))
    tool("propose_patch", "Propose a find/replace. Does not apply it.", JSONObject()
        .put("glob", str("glob", "Such as *.smali"))
        .put("find", str("find", "Text to find"))
        .put("replace", str("replace", "Replacement"))
        .put("reason", str("reason", "Why")), listOf("find", "replace"))
    tool("propose_string_edit", "Propose a string resource change.", JSONObject()
        .put("name", str("name", "Resource name"))
        .put("value", str("value", "New value"))
        .put("locale", str("locale", "values or values-fr")), listOf("name", "value"))
    tool("propose_manifest_change", "Propose a manifest edit.", JSONObject()
        .put("op", str("op", "set_debuggable, add_permission, remove_permission, add_activity, remove_activity"))
        .put("name", str("name", "Permission or component name")), listOf("op"))
    tool("propose_smali_method", "Propose appending a smali method to a file.", JSONObject()
        .put("path", str("path", "Relative smali path"))
        .put("method", str("method", "Full .method block")), listOf("path", "method"))
    tool("propose_package_rename", "Propose a package rename.", JSONObject().put("package_name", str("package_name", "New package id")), listOf("package_name"))
    tool("request_rebuild", "Ask to rebuild and sign the open project.", JSONObject(), emptyList())
}

object AssistantTools {
    fun run(context: Context, projectDir: File?, call: ToolCall, proposals: MutableList<Proposal>): String {
        val args = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
        return try {
            when (call.name) {
                "analyze_apk" -> analyze(projectDir)
                "read_project_file" -> readFile(projectDir, args.optString("path"), args.optInt("start_line", 1))
                "list_project_files" -> listFiles(projectDir, args.optString("query"))
                "search_project" -> search(projectDir, args.optString("query"))
                "propose_file_edit" -> proposeFileEdit(projectDir, args, proposals)
                "propose_patch" -> propose(proposals, "Patch", diffPatch(args), "patch", args)
                "propose_string_edit" -> propose(proposals, "String ${args.optString("name")}", diffString(args), "string", args)
                "propose_manifest_change" -> propose(proposals, "Manifest ${args.optString("op")}", diffManifest(args), "manifest", args)
                "propose_smali_method" -> propose(proposals, "Smali method", diffMethod(args), "method", args)
                "propose_package_rename" -> propose(proposals, "Rename package", "package -> ${args.optString("package_name")}", "rename", args)
                "request_rebuild" -> propose(proposals, "Rebuild and sign", "Rebuild the open project and sign the APK.", "rebuild", args)
                else -> "Unknown tool ${call.name}"
            }
        } catch (t: Throwable) {
            "Tool failed: ${t.message}"
        }
    }

    fun apply(context: Context, projectDir: File?, proposal: Proposal, onRebuild: (String) -> Unit): String {
        val dir = projectDir ?: return "No project is open."
        val payload = proposal.payload
        return when (proposal.kind) {
            "file_edit" -> {
                val path = payload.getString("path")
                val file = ProjectTextFiles.resolve(dir, path)
                val current = ProjectTextFiles.read(file)
                check(digest(current) == payload.getString("digest")) { "The file changed. Request a new proposal before applying it." }
                val updated = ProjectTextFiles.replaceUnique(current, payload.getString("before"), payload.getString("after"))
                ProjectTextFiles.save(file, current, updated)
                "Saved $path."
            }
            "patch" -> {
                val count = PatchEngine.apply(dir, PatchRecipe("ai", "ai", "", payload.optString("glob", "*.smali"), payload.getString("find"), payload.optString("replace"), false))
                "Updated $count files."
            }
            "string" -> {
                val name = payload.getString("name")
                val locale = payload.optString("locale").ifBlank { "values" }
                require(locale.matches(Regex("values(?:-[A-Za-z0-9+]+)*"))) { "Invalid resource locale." }
                val rows = ValueDocuments.strings(dir)[locale].orEmpty()
                val file = rows.firstOrNull { it.name == name }?.let { File(it.file) }
                    ?: File(dir, "resources/package_1/res/$locale/strings.xml")
                ValueDocuments.writeValue(file, "string", name, payload.optString("value"))
                "Wrote $name."
            }
            "manifest" -> applyManifest(dir, payload)
            "method" -> {
                val file = ProjectTextFiles.resolve(dir, payload.getString("path"))
                require(file.extension == "smali") { "Choose an existing smali file." }
                val before = ProjectTextFiles.read(file)
                ProjectTextFiles.save(file, before, before + "\n${payload.getString("method").trim()}\n")
                "Appended method to ${file.name}."
            }
            "rename" -> {
                PackageRenamer.rename(dir, payload.getString("package_name"))
                "Package renamed. Rebuild before installing."
            }
            "rebuild" -> {
                val id = dir.name
                onRebuild(id)
                "Rebuild started."
            }
            else -> "Nothing to apply."
        }
    }

    private fun propose(list: MutableList<Proposal>, title: String, diff: String, kind: String, payload: JSONObject): String {
        list += Proposal(UUID.randomUUID().toString().take(8), title, diff, kind, payload)
        return "Proposal recorded. The user must confirm before anything changes."
    }

    private fun analyze(projectDir: File?): String {
        val dir = projectDir ?: return "No APK path and no open project."
        val manifest = File(dir, "AndroidManifest.xml").takeIf { it.isFile }?.readText().orEmpty()
        val perms = ManifestFiles.permissions(manifest)
        val parts = ManifestFiles.components(manifest)
        return buildString {
            appendLine("Project ${dir.name}")
            appendLine("package ${com.apkeditor.engine.readPackageName(manifest)}")
            appendLine("permissions ${perms.joinToString()}")
            parts.forEach { (tag, items) -> if (items.isNotEmpty()) appendLine("$tag ${items.take(12).joinToString()}") }
            appendLine("smali files ${dir.walkTopDown().count { it.extension == "smali" }}")
        }
    }

    private fun readFile(projectDir: File?, path: String, startLine: Int): String {
        val dir = projectDir ?: return "No project is open."
        val file = ProjectTextFiles.resolve(dir, path)
        val text = ProjectTextFiles.read(file)
        val start = startLine.coerceAtLeast(1)
        val excerpt = text.lineSequence().drop(start - 1).take(160).joinToString("\n").take(12_000)
        return "$path · starting at line $start\n$excerpt"
    }

    internal fun attachedText(dir: File, path: String): String =
        ProjectTextFiles.read(ProjectTextFiles.resolve(dir, path)).take(7_000)

    internal fun attachmentProposal(dir: File, path: String, edit: ExactEdit): Proposal? {
        val proposals = mutableListOf<Proposal>()
        proposeFileEdit(dir, JSONObject().put("path", path).put("before", edit.before).put("after", edit.after), proposals)
        return proposals.firstOrNull()
    }

    private fun listFiles(dir: File?, query: String): String {
        if (dir == null) return "No project is open."
        val nodes = com.apkeditor.engine.ProjectFiles.index(dir)
        return nodes.asSequence().filter { !it.directory && it.path.contains(query.trim(), true) }
            .take(50).joinToString("\n") { it.path }.ifBlank { "No matching files." }
    }

    private fun proposeFileEdit(projectDir: File?, args: JSONObject, proposals: MutableList<Proposal>): String {
        val dir = projectDir ?: return "Open a project to edit its code."
        val file = ProjectTextFiles.resolve(dir, args.getString("path"))
        val path = file.relativeTo(dir.canonicalFile).path
        val before = args.getString("before")
        val after = args.getString("after")
        require(before.length <= 12_000 && after.length <= 12_000 && before != after) { "Propose a smaller, changed section." }
        val current = ProjectTextFiles.read(file)
        ProjectTextFiles.replaceUnique(current, before, after)
        args.put("path", path).put("digest", digest(current))
        val reason = args.optString("reason").take(300)
        return propose(proposals, path, "$reason\n\nBefore\n$before\n\nAfter\n$after".trim(), "file_edit", args)
    }

    private fun digest(text: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun search(projectDir: File?, query: String): String {
        val dir = projectDir ?: return "No project is open."
        if (query.isBlank()) return "Empty query."
        val hits = DexSearch.search(dir, query, regex = false, declarationsOnly = false)
        return hits.take(30).joinToString("\n") { "${File(it.file).relativeTo(dir).path}:${it.line} ${it.text}" }.ifBlank { "No matches." }
    }

    private fun applyManifest(dir: File, payload: JSONObject): String {
        val file = File(dir, "AndroidManifest.xml")
        var xml = file.readText()
        when (payload.optString("op")) {
            "set_debuggable" -> {
                xml = if (xml.contains("android:debuggable")) {
                    xml.replace(Regex("""android:debuggable\s*=\s*"[^"]*""""), """android:debuggable="true"""")
                } else xml.replace("<application", """<application android:debuggable="true"""")
            }
            "add_permission" -> xml = ManifestFiles.setPermission(xml, payload.optString("name"), true)
            "remove_permission" -> xml = ManifestFiles.setPermission(xml, payload.optString("name"), false)
            "add_activity" -> xml = ManifestFiles.upsertComponent(xml, "activity", payload.optString("name"))
            "remove_activity" -> xml = ManifestFiles.removeComponent(xml, "activity", payload.optString("name"))
            else -> return "Unknown manifest operation."
        }
        file.writeText(xml)
        return "Manifest updated."
    }

    private fun diffPatch(args: JSONObject) = "find: ${args.optString("find")}\nreplace: ${args.optString("replace")}\nglob: ${args.optString("glob", "*.smali")}\n${args.optString("reason")}"
    private fun diffString(args: JSONObject) = "${args.optString("name")} = ${args.optString("value")}"
    private fun diffManifest(args: JSONObject) = "${args.optString("op")} ${args.optString("name")}"
    private fun diffMethod(args: JSONObject) = "${args.optString("path")}\n${args.optString("method").take(1500)}"
}

object ChatHistory {
    fun file(context: Context, projectId: String?) = File(context.filesDir, "assistant/${projectId ?: "global"}.json")

    fun load(context: Context, projectId: String?): List<ChatLine> {
        val file = file(context, projectId)
        return runCatching {
            val array = JSONArray(file.readText())
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                ChatLine(item.optString("role"), item.optString("content"))
            }.filter { it.role in setOf("user", "assistant") && it.content.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(context: Context, projectId: String?, lines: List<ChatLine>) {
        val file = file(context, projectId)
        val array = JSONArray()
        lines.filter { it.role in setOf("user", "assistant") && it.content.isNotBlank() }.takeLast(40).forEach { line ->
            array.put(JSONObject().put("role", line.role).put("content", line.content))
        }
        val atomic = android.util.AtomicFile(file)
        file.parentFile?.mkdirs()
        val out = atomic.startWrite()
        try {
            out.write(array.toString().toByteArray())
            atomic.finishWrite(out)
        } catch (failure: Exception) {
            atomic.failWrite(out)
            throw failure
        }
    }
}
