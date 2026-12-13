package com.apkeditor.assistant

import org.json.JSONObject

object NvidiaWire {
    const val DEFAULT = "meta/llama-3.3-70b-instruct"
    val FALLBACK = listOf(
        DEFAULT,
        "nvidia/llama-3.3-nemotron-super-49b-v1",
        "meta/llama-3.1-8b-instruct",
        "qwen/qwen2.5-coder-32b-instruct",
        "deepseek-ai/deepseek-r1",
    )
    val RETIRED = setOf("nvidia/llama-3.1-nemotron-70b-instruct")

    fun resolveModel(saved: String?): String {
        val id = saved?.trim().orEmpty()
        if (id.isBlank() || id in RETIRED) return DEFAULT
        return id
    }

    fun parseCatalog(body: String): List<String> {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val ids = ArrayList<String>()
        for (i in 0 until data.length()) {
            val id = data.optJSONObject(i)?.optString("id").orEmpty().trim()
            if (id.isNotBlank()) ids += id
        }
        return ids.distinct()
    }

    /** One SSE `data:` payload. Null means the stream is finished. Blank means no text in this chunk. */
    fun deltaText(data: String): String? {
        val payload = data.trim()
        if (payload.isBlank()) return ""
        if (payload == "[DONE]") return null
        val json = runCatching { JSONObject(payload) }.getOrElse { return "" }
        val error = json.optJSONObject("error")
        if (error != null) {
            throw NvidiaException(error.optInt("code", 0), error.optString("message").ifBlank { "NVIDIA returned an error." })
        }
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return ""
        val text = when {
            !delta.has("content") || delta.isNull("content") -> ""
            else -> delta.optString("content")
        }
        if (text == "null") return ""
        return text
    }

    internal fun rejectsTools(code: Int, message: String): Boolean {
        if (code != 400 && code != 422) return false
        val lower = message.lowercase()
        val mentionsTools = listOf("tool", "function calling", "function_call").any { it in lower }
        val rejected = listOf("not support", "doesn't support", "unsupported", "not allowed", "not enabled", "only support").any { it in lower }
        return mentionsTools && rejected
    }

    fun explain(code: Int, body: String): String {
        val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty().ifBlank { body }
        val detail = message.trim().take(240)
        return when (code) {
            401, 403 -> "NVIDIA rejected the API key ($code). ${detail.ifBlank { "Check the key in Settings." }}"
            404 -> "That model was not found (404). ${detail.ifBlank { "Choose another model in Settings." }}"
            429 -> "NVIDIA rate limit (429). ${detail.ifBlank { "Wait a moment and retry." }}"
            0 -> detail.ifBlank { "The assistant could not reach NVIDIA." }
            else -> "NVIDIA returned $code. ${detail.ifBlank { "No error body." }}"
        }
    }
}
