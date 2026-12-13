package com.apkeditor.assistant

import android.content.Context
import com.apkeditor.engine.Analyzer
import com.apkeditor.engine.DexSearch
import com.apkeditor.engine.ManifestFiles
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

class NvidiaException(val code: Int, message: String) : Exception(message)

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
        onText: (String) -> Unit,
    ): List<ToolCall> {
        stop.set(false)
        val key = store.apiKey()
        if (key.isBlank()) throw NvidiaException(0, "Add an NVIDIA API key in Settings.")
        val body = JSONObject()
            .put("model", store.model())
            .put("temperature", store.temperature().toDouble())
            .put("max_tokens", store.maxTokens())
            .put("stream", true)
            .put("messages", messages.toJson())
            .put("tools", toolSchemas())
            .put("tool_choice", "auto")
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
                throw NvidiaException(code, NvidiaWire.explain(code, err))
            }
            val calls = mutableMapOf<Int, ToolCallBuilder>()
            conn.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (stop.get()) break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    val text = NvidiaWire.deltaText(data) ?: break
                    if (text.isNotEmpty()) onText(text)
                    val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val delta = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                    val toolDeltas = delta.optJSONArray("tool_calls") ?: continue
                    for (i in 0 until toolDeltas.length()) {
                        val part = toolDeltas.getJSONObject(i)
                        val index = part.optInt("index", i)
                        val builder = calls.getOrPut(index) { ToolCallBuilder() }
                        if (part.has("id")) builder.id = part.optString("id")
                        val fn = part.optJSONObject("function") ?: continue
                        if (fn.has("name")) builder.name += fn.optString("name")
                        if (fn.has("arguments")) builder.args += fn.optString("arguments")
                    }
                }
            }
            return calls.values.map { it.build() }
        } catch (e: NvidiaException) {
            throw e
        } catch (e: UnknownHostException) {
            throw NvidiaException(0, "No network. The assistant needs a connection to NVIDIA.")
        } catch (t: Throwable) {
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
    tool("analyze_apk", "Analyze an APK file or the open project. Read-only.", JSONObject().put("path", str("path", "Optional APK path")), emptyList())
    tool("read_project_file", "Read a text file from the open project.", JSONObject().put("path", str("path", "Path relative to the project")), listOf("path"))
    tool("search_project", "Search smali and xml in the open project.", JSONObject().put("query", str("query", "Text or regex")), listOf("query"))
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
                "analyze_apk" -> analyze(args.optString("path"), projectDir)
                "read_project_file" -> readFile(projectDir, args.optString("path"))
                "search_project" -> search(projectDir, args.optString("query"))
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
            "patch" -> {
                val count = PatchEngine.apply(dir, PatchRecipe("ai", "ai", "", payload.optString("glob", "*.smali"), payload.getString("find"), payload.optString("replace"), false))
                "Updated $count files."
            }
            "string" -> {
                val name = payload.getString("name")
                val locale = payload.optString("locale").ifBlank { "values" }
                val rows = ValueDocuments.strings(dir)[locale].orEmpty()
                val file = rows.firstOrNull { it.name == name }?.let { File(it.file) }
                    ?: File(dir, "resources/package_1/res/$locale/strings.xml")
                ValueDocuments.writeValue(file, "string", name, payload.optString("value"))
                "Wrote $name."
            }
            "manifest" -> applyManifest(dir, payload)
            "method" -> {
                val file = resolve(dir, payload.getString("path"))
                file.parentFile?.mkdirs()
                file.appendText("\n${payload.getString("method").trim()}\n")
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

    private fun analyze(path: String, projectDir: File?): String {
        if (path.isNotBlank() && File(path).isFile) {
            val report = Analyzer.analyze(File(path))
            return buildString {
                appendLine("package ${report.packageName} ${report.versionName}")
                appendLine("sdk ${report.minSdk}-${report.targetSdk} debuggable=${report.debuggable}")
                appendLine("schemes ${report.schemes} verified=${report.verified}")
                appendLine("risk ${report.riskScore}")
                appendLine("trackers ${report.trackers.joinToString().ifBlank { "none" }}")
                appendLine("permissions ${report.permissions.take(20).joinToString { it.name }}")
            }
        }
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

    private fun readFile(projectDir: File?, path: String): String {
        val file = resolve(projectDir ?: return "No project is open.", path)
        if (!file.isFile) return "File not found."
        return file.readText().take(12_000)
    }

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

    private fun resolve(root: File, path: String): File {
        val clean = path.removePrefix("./")
        if (clean.contains("..")) error("Path is not allowed.")
        return File(root, clean)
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
        if (!file.isFile) return emptyList()
        val array = JSONArray(file.readText())
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            ChatLine(
                o.getString("role"),
                o.optString("content"),
                o.optString("toolCallId").ifBlank { null },
                o.optJSONArray("toolCalls"),
            )
        }
    }

    fun save(context: Context, projectId: String?, lines: List<ChatLine>) {
        val file = file(context, projectId)
        file.parentFile?.mkdirs()
        val array = JSONArray()
        lines.takeLast(40).forEach { line ->
            array.put(JSONObject()
                .put("role", line.role)
                .put("content", line.content)
                .put("toolCallId", line.toolCallId ?: "")
                .put("toolCalls", line.toolCalls ?: JSONArray()))
        }
        file.writeText(array.toString())
    }
}
