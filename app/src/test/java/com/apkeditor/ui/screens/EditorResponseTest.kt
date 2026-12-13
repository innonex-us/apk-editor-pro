package com.apkeditor.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorResponseTest {
    @Test
    fun preservesReplacementWhitespace() {
        assertEquals(
            "Explanation" to "    const/4 v0, 0x1\n",
            parseEditorResponse("Explanation\n---PROPOSAL---\n    const/4 v0, 0x1\n\n---END---"),
        )
    }

    @Test
    fun allowsDeletionAndRejectsAnIncompleteProposal() {
        assertEquals("Delete it" to "", parseEditorResponse("Delete it\n---PROPOSAL---\n---END---"))
        assertEquals("Change" to null, parseEditorResponse("Change\n---PROPOSAL---\npartial"))
    }
}
