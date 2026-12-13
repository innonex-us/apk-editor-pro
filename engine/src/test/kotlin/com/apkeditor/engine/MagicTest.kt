package com.apkeditor.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MagicTest {
    @Test
    fun headersMatchKnownTypes() {
        assertEquals("JPEG", Magic.identify(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))?.name)
        assertEquals("PNG", Magic.identify(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))?.name)
        assertEquals("PDF", Magic.identify("%PDF-1.7".toByteArray())?.name)
        assertEquals("SQLite", Magic.identify("SQLite format 3\u0000".toByteArray())?.name)
        assertEquals("MP4", Magic.identify(ByteArray(4) + "ftypisom".toByteArray())?.name)
        val docx = zipHeader("word/document.xml")
        assertEquals("DOCX", Magic.identify(docx)?.name)
        assertNull(Magic.identify("plain text".toByteArray()))
    }

    private fun zipHeader(name: String): ByteArray {
        val bytes = ByteArray(30 + name.length)
        bytes[0] = 0x50
        bytes[1] = 0x4B
        bytes[2] = 0x03
        bytes[3] = 0x04
        bytes[26] = (name.length and 0xff).toByte()
        bytes[27] = ((name.length shr 8) and 0xff).toByte()
        name.toByteArray().copyInto(bytes, 30)
        return bytes
    }
}
