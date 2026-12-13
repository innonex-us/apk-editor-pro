package com.apkeditor.work

import java.io.File
import java.io.RandomAccessFile

/** Reads only the bytes appended since the last call. The full log is never loaded. */
class LogTail(private val file: File) {
    private var offset = 0L
    private val text = StringBuilder()

    fun poll(): String {
        if (!file.isFile) return text.toString()
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < offset) {
                offset = 0L
                text.clear()
            }
            if (len == offset) return text.toString()
            val start = if (offset == 0L && len > MAX) len - MAX else offset
            raf.seek(start)
            val count = (len - start).toInt()
            val bytes = ByteArray(count)
            raf.readFully(bytes)
            offset = len
            text.append(bytes.toString(Charsets.UTF_8))
            if (text.length > MAX) text.delete(0, text.length - MAX)
        }
        return text.toString()
    }

    private companion object {
        const val MAX = 8_000
    }
}
