package com.apkeditor.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object ProjectTextFiles {
    const val MAX_EDIT_BYTES = 512 * 1024

    fun resolve(project: File, path: String): File {
        require(!File(path).isAbsolute) { "Use a path relative to the project." }
        val root = project.canonicalFile
        val file = File(root, path).canonicalFile
        require(file != root && file.toPath().startsWith(root.toPath())) { "Choose a file inside the project." }
        require(file.relativeTo(root).path.substringBefore(File.separatorChar) !in setOf("snapshots", ".apkeditor")) {
            "Choose a file in the working project."
        }
        return file
    }

    fun read(file: File): String {
        require(file.isFile) { "File not found." }
        require(file.length() <= MAX_EDIT_BYTES) { "This file is larger than 512 KB." }
        val bytes = file.readBytes()
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        require('\u0000' !in text) { "This file is binary." }
        return text
    }

    fun canPreview(file: File): Boolean = runCatching {
        val bytes = ByteArray(8192)
        val count = file.inputStream().use { it.read(bytes) }.coerceAtLeast(0)
        val decoder = Charsets.UTF_8.newDecoder()
        val output = java.nio.CharBuffer.allocate(count)
        val decoded = decoder.decode(ByteBuffer.wrap(bytes, 0, count), output, false)
        output.flip()
        !decoded.isError && '\u0000' !in output
    }.getOrDefault(false)

    fun replaceUnique(text: String, before: String, after: String): String {
        require(before.isNotEmpty()) { "Provide the exact text to replace." }
        val crlf = "\r\n" in text && !Regex("(?<!\r)\n").containsMatchIn(text)
        fun lineEndings(value: String): String =
            if (crlf) value.replace("\r\n", "\n").replace("\n", "\r\n") else value
        val original = lineEndings(before)
        val at = text.indexOf(original)
        require(at >= 0 && text.indexOf(original, at + 1) < 0) {
            "The original text must match exactly once. Read the file and include more surrounding text."
        }
        return text.replaceRange(at, at + original.length, lineEndings(after))
    }

    @Synchronized
    fun save(file: File, expected: String, replacement: String) {
        check(read(file) == expected) { "The file changed on disk. Reload it before applying edits." }
        val bytes = replacement.toByteArray()
        require(bytes.size <= MAX_EDIT_BYTES) { "The edited file is larger than 512 KB." }
        writeAtomically(file, bytes)
    }

    internal fun writeAtomically(file: File, bytes: ByteArray) {
        val dir = file.absoluteFile.parentFile
        check(dir.isDirectory || dir.mkdirs()) { "Could not create the project folder." }
        val temp = File.createTempFile(".edit-", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }
}
