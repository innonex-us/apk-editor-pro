package com.apkeditor.engine

/** Identifies a file from the first bytes of a header. It does not read the rest of the file. */
object Magic {
    data class Kind(val name: String, val extension: String)

    fun identify(header: ByteArray): Kind? {
        if (header.size < 3) return null
        if (header.startsWith(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))) return Kind("JPEG", "jpg")
        if (header.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))) return Kind("PNG", "png")
        if (header.startsWith("GIF8".toByteArray())) return Kind("GIF", "gif")
        if (header.startsWith("%PDF".toByteArray())) return Kind("PDF", "pdf")
        if (header.startsWith("SQLite format 3".toByteArray())) return Kind("SQLite", "db")
        if (header.size >= 12 && header.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
            header.copyOfRange(8, 12).contentEquals("WEBP".toByteArray())
        ) return Kind("WEBP", "webp")
        if (header.size >= 8 && header.copyOfRange(4, 8).contentEquals("ftyp".toByteArray())) return Kind("MP4", "mp4")
        if (header.size >= 3 && header.startsWith("ID3".toByteArray())) return Kind("MP3", "mp3")
        if (header.size >= 2 && header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0) return Kind("MP3", "mp3")
        if (header.startsWith(byteArrayOf(0x50, 0x4B, 0x03, 0x04))) {
            val name = zipName(header)
            return when {
                name.startsWith("word/") -> Kind("DOCX", "docx")
                name.startsWith("xl/") -> Kind("XLSX", "xlsx")
                name.startsWith("ppt/") -> Kind("PPTX", "pptx")
                name.endsWith(".apk") || name == "AndroidManifest.xml" -> Kind("APK", "apk")
                else -> Kind("ZIP", "zip")
            }
        }
        return null
    }

    private fun zipName(header: ByteArray): String {
        if (header.size < 30) return ""
        val nameLen = (header[26].toInt() and 0xff) or ((header[27].toInt() and 0xff) shl 8)
        val start = 30
        val end = (start + nameLen).coerceAtMost(header.size)
        if (end <= start) return ""
        return header.copyOfRange(start, end).toString(Charsets.UTF_8)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }
}
