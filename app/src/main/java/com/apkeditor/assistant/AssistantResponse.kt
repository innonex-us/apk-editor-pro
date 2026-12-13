package com.apkeditor.assistant

import org.json.JSONObject

internal const val EDIT_START = "---EDIT---"
internal const val EDIT_END = "---END-EDIT---"

internal const val EXACT_EDIT_INSTRUCTION =
    "For a proposed code change, append one JSON object between standalone lines ---EDIT--- and ---END-EDIT---. " +
        "The object must contain before and after string fields. Copy before exactly from the supplied code and " +
        "include enough surrounding text to make it unique. An empty after string deletes that text. " +
        "Propose the smallest change that addresses the request. Leave the JSON out when answering without an edit."

internal data class ExactEdit(val before: String, val after: String)

internal data class AssistantResponse(val answer: String, val edit: ExactEdit? = null, val invalidEdit: Boolean = false)

internal fun visibleAssistantText(text: String): String =
    text.substringBefore(EDIT_START).substringBefore("---PROPOSAL---")

internal fun parseExactResponse(text: String): AssistantResponse {
    val start = Regex("(?m)^---EDIT---[ \\t]*\\r?$").find(text) ?: return AssistantResponse(text.trim())
    val answer = text.substring(0, start.range.first).trim()
    val end = Regex("(?m)^---END-EDIT---[ \\t]*\\r?$").find(text, start.range.last + 1)
        ?: return AssistantResponse(answer, invalidEdit = true)
    val payload = text.substring(start.range.last + 1, end.range.first).trim()
        .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val edit = runCatching {
        val json = JSONObject(payload)
        val before = json.opt("before") as? String ?: error("Missing original text")
        val after = json.opt("after") as? String ?: error("Missing replacement")
        require(before.isNotEmpty() && before != after && before.length <= 12_000 && after.length <= 12_000)
        ExactEdit(before, after)
    }.getOrNull()
    return AssistantResponse(answer, edit, invalidEdit = edit == null)
}

internal fun findEditorEdit(excerpt: String, edit: ExactEdit): Pair<Int, ExactEdit>? {
    val crlf = "\r\n" in excerpt && !Regex("(?<!\\r)\\n").containsMatchIn(excerpt)
    fun adapt(value: String) = if (crlf) value.replace("\r\n", "\n").replace("\n", "\r\n") else value
    val before = adapt(edit.before)
    val start = excerpt.indexOf(before)
    if (before.isEmpty() || start < 0 || excerpt.indexOf(before, start + 1) != -1) return null
    return start to ExactEdit(before, adapt(edit.after))
}
