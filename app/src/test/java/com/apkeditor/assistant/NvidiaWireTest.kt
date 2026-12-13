package com.apkeditor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NvidiaWireTest {
    @Test
    fun catalogAndRetiredModel() {
        val body = """{"data":[{"id":"meta/llama-3.3-70b-instruct"},{"id":"qwen/qwen2.5-coder-32b-instruct"},{"id":"meta/llama-3.3-70b-instruct"}]}"""
        assertEquals(
            listOf("meta/llama-3.3-70b-instruct", "qwen/qwen2.5-coder-32b-instruct"),
            NvidiaWire.parseCatalog(body),
        )
        assertEquals(NvidiaWire.DEFAULT, NvidiaWire.resolveModel(null))
        assertEquals(NvidiaWire.DEFAULT, NvidiaWire.resolveModel("nvidia/llama-3.1-nemotron-70b-instruct"))
        assertEquals("qwen/qwen2.5-coder-32b-instruct", NvidiaWire.resolveModel("qwen/qwen2.5-coder-32b-instruct"))
        assertTrue(NvidiaWire.FALLBACK.first() == NvidiaWire.DEFAULT)
    }

    @Test
    fun sseDeltasAndErrors() {
        assertEquals("Hello", NvidiaWire.deltaText("""{"choices":[{"delta":{"content":"Hello"}}]}"""))
        assertEquals("", NvidiaWire.deltaText("""{"choices":[{"delta":{"content":null}}]}"""))
        assertNull(NvidiaWire.deltaText("[DONE]"))
        val denied = NvidiaWire.explain(401, """{"error":{"message":"invalid key"}}""")
        assertTrue(denied.contains("401"))
        assertTrue(denied.contains("invalid key"))
        val missing = NvidiaWire.explain(404, """{"error":{"message":"model not found"}}""")
        assertTrue(missing.contains("404"))
        assertTrue(missing.contains("model not found"))
        assertTrue(NvidiaWire.explain(429, "").contains("429"))
        try {
            NvidiaWire.deltaText("""{"error":{"message":"rate limit","code":429}}""")
            throw AssertionError("expected NvidiaException")
        } catch (error: NvidiaException) {
            assertEquals(429, error.code)
            assertEquals("rate limit", error.message)
        }
    }
}
