package com.apkeditor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantResponseTest {
    @Test
    fun matchesOnlyAnUnambiguousEditAndKeepsLineEndings() {
        val response = parseExactResponse(
            "Update the label\n---EDIT---\n" +
                """{"before":"    line 1\n    line 2","after":"    updated"}""" + "\n---END-EDIT---",
        )
        assertEquals("Update the label", response.answer)
        val edit = requireNotNull(response.edit)
        val excerpt = "header\r\n    line 1\r\n    line 2\r\n"
        assertEquals(8 to ExactEdit("    line 1\r\n    line 2", "    updated"), findEditorEdit(excerpt, edit))
        assertNull(findEditorEdit(excerpt + excerpt, edit))
    }

    @Test
    fun refusesIncompleteEditsAndRecognizesToolCapabilityErrors() {
        val response = parseExactResponse("Edit the label\n---EDIT---\n{")
        assertNull(response.edit)
        assertTrue(response.invalidEdit)
        assertEquals("Edit the label\n", visibleAssistantText("Edit the label\n---EDIT---\n{"))
        assertTrue(NvidiaWire.rejectsTools(400, "This model doesn't support function calling"))
        assertFalse(NvidiaWire.rejectsTools(401, "Tools are not allowed without a valid API key"))
    }
}
