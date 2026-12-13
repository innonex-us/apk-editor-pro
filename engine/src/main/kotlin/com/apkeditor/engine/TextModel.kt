package com.apkeditor.engine

import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Line offsets for a text file. The file body is not retained; callers read a window.
 * A file that ends in a newline does not grow an extra empty line.
 */
class LineIndex(val file: File) {
    val size: Long = file.length()
    val starts: LongArray
    val lineCount: Int

    init {
        val found = ArrayList<Long>(1024)
        found.add(0L)
        if (file.isFile && size > 0L) {
            BufferedInputStream(file.inputStream(), 16384).use { input ->
                val buf = ByteArray(16384)
                var pos = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    for (i in 0 until n) {
                        if (buf[i] == '\n'.code.toByte()) found.add(pos + i + 1)
                    }
                    pos += n
                }
            }
        }
        if (found.size > 1 && found.last() == size) found.removeAt(found.lastIndex)
        starts = found.toLongArray()
        lineCount = starts.size
    }

    fun lines(from: Int, count: Int, maxLineBytes: Int = Int.MAX_VALUE): List<String> {
        if (count <= 0 || lineCount == 0) return emptyList()
        val start = from.coerceIn(0, lineCount)
        val end = (start + count).coerceAtMost(lineCount)
        if (start >= end) return emptyList()
        RandomAccessFile(file, "r").use { raf ->
            return List(end - start) { offset -> readLine(raf, start + offset, maxLineBytes) }
        }
    }

    private fun readLine(raf: RandomAccessFile, index: Int, maxLineBytes: Int): String {
        val at = starts[index]
        val next = if (index + 1 < starts.size) starts[index + 1] else size
        val truncated = next - at > maxLineBytes
        var len = (next - at).coerceAtMost(maxLineBytes.toLong()).toInt()
        if (len <= 0) return ""
        raf.seek(at)
        val buf = ByteArray(len)
        raf.readFully(buf)
        if (buf.last() == '\n'.code.toByte()) len--
        if (len > 0 && buf[len - 1] == '\r'.code.toByte()) len--
        return buf.copyOf(len).toString(Charsets.UTF_8) + if (truncated) "…" else ""
    }
}

class EditableText(val file: File) {
    val editable: Boolean = file.length() <= EDIT_LIMIT
    val lines: ArrayList<String> = ArrayList()
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    var dirty: Boolean = false
        private set

    init {
        if (editable && file.isFile) {
            file.bufferedReader().useLines { seq -> seq.forEach { lines.add(it) } }
        }
        if (lines.isEmpty()) lines.add("")
    }

    fun line(index: Int): String = lines.getOrElse(index) { "" }

    fun window(from: Int, count: Int): List<String> {
        if (!editable) return LineIndex(file).lines(from, count)
        val start = from.coerceIn(0, lines.size)
        val end = (start + count).coerceAtMost(lines.size)
        return lines.subList(start, end).toList()
    }

    fun replaceRange(start: Int, count: Int, replacement: List<String>) {
        if (!editable) return
        val from = start.coerceIn(0, lines.size)
        val to = (from + count).coerceAtMost(lines.size)
        val next = ArrayList<String>(lines.size - (to - from) + replacement.size)
        next.addAll(lines.subList(0, from))
        next.addAll(replacement.ifEmpty { listOf("") })
        next.addAll(lines.subList(to, lines.size))
        lines.clear()
        lines.addAll(next)
        undo.clear()
        redo.clear()
        dirty = true
    }

    fun replaceLine(index: Int, text: String) {
        if (!editable || index !in lines.indices) return
        val previous = lines[index]
        if (previous == text) return
        undo.addLast(Edit(index, previous, text))
        if (undo.size > 80) undo.removeFirst()
        redo.clear()
        lines[index] = text
        dirty = true
    }

    fun undo(): Boolean {
        val edit = undo.removeLastOrNull() ?: return false
        lines[edit.index] = edit.before
        redo.addLast(edit)
        dirty = true
        return true
    }

    fun redo(): Boolean {
        val edit = redo.removeLastOrNull() ?: return false
        lines[edit.index] = edit.after
        undo.addLast(edit)
        dirty = true
        return true
    }

    fun find(query: String, fromLine: Int, ignoreCase: Boolean = true): Int {
        if (query.isEmpty()) return -1
        val start = fromLine.coerceAtLeast(0)
        for (i in start until lines.size) {
            if (lines[i].contains(query, ignoreCase)) return i
        }
        for (i in 0 until start) {
            if (lines[i].contains(query, ignoreCase)) return i
        }
        return -1
    }

    fun replaceAll(find: String, replacement: String): Int {
        if (!editable || find.isEmpty()) return 0
        var count = 0
        for (i in lines.indices) {
            if (find in lines[i]) {
                val next = lines[i].replace(find, replacement)
                replaceLine(i, next)
                count++
            }
        }
        return count
    }

    fun save() {
        if (!editable) return
        file.parentFile?.mkdirs()
        file.bufferedWriter().use { out ->
            lines.forEachIndexed { index, line ->
                if (index > 0) out.write("\n")
                out.write(line)
            }
            out.write("\n")
        }
        dirty = false
    }

    private data class Edit(val index: Int, val before: String, val after: String)

    companion object {
        const val EDIT_LIMIT = 512L * 1024L
    }
}

object ProjectFiles {
    data class Node(val path: String, val name: String, val directory: Boolean, val size: Long, val children: Int)

    private val skipNames = setOf("apkeditor.json", "archive-info.json", "uncompressed-files.json", "path-map.json")

    fun index(root: File): List<Node> {
        if (!root.isDirectory) return emptyList()
        val nodes = ArrayList<Node>()
        val childCount = HashMap<String, Int>()
        root.walkTopDown().onEnter { dir ->
            val rel = if (dir == root) "" else dir.relativeTo(root).path
            "snapshots" !in rel && "build-dex" !in rel && dir.name != ManifestRecovery.DIRECTORY
        }.forEach { file ->
            if (file == root) return@forEach
            val rel = file.relativeTo(root).path.replace('\\', '/')
            if (file.name in skipNames) return@forEach
            val parent = rel.substringBeforeLast('/', "")
            childCount[parent] = (childCount[parent] ?: 0) + 1
            if (file.isDirectory) nodes += Node(rel, file.name, true, 0L, 0)
            else nodes += Node(rel, file.name, false, file.length(), 0)
        }
        val withCounts = nodes.map { node ->
            if (node.directory) node.copy(children = childCount[node.path] ?: 0) else node
        }
        return withCounts.sortedWith(
            compareBy<Node>({ rank(it.path.substringBefore('/')) }, { it.path.count { ch -> ch == '/' } }, { if (it.directory) 0 else 1 }, { it.name.lowercase() }),
        )
    }

    fun rank(path: String): Int = when {
        path == "AndroidManifest.xml" -> 0
        path == "res" || path.startsWith("res/") -> 1
        path.startsWith("smali") -> 2
        path == "lib" || path.startsWith("lib/") -> 3
        path == "assets" || path.startsWith("assets/") -> 4
        path.startsWith("kotlin") -> 5
        path == "META-INF" || path.startsWith("META-INF/") -> 6
        path.endsWith(".arsc") || path.endsWith(".dex") -> 7
        else -> 8
    }

    fun ancestors(path: String): List<String> {
        val parts = path.split('/').dropLast(1)
        return parts.indices.map { index -> parts.take(index + 1).joinToString("/") }
    }

    fun visible(nodes: List<Node>, collapsed: Set<String>, query: String): List<Node> {
        val base = if (query.isBlank()) nodes else {
            val hits = nodes.filter { !it.directory && it.name.contains(query, true) }.map { it.path }
            val keep = hits.flatMap { ancestors(it) + it }.toSet()
            nodes.filter { it.path in keep }
        }
        return if (query.isBlank()) base.filter { node -> ancestors(node.path).none { it in collapsed } } else base
    }
}
