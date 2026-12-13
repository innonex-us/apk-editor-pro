package com.apkeditor.engine

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.io.File

class TextModelTest {
    @Test
    fun exactEditsPreserveCrLfAndRejectAmbiguousMatches() {
        val source = "before\r\nline one\r\nline two\r\nafter\r\n"
        assertEquals(
            "before\r\nnew one\r\nnew two\r\nafter\r\n",
            ProjectTextFiles.replaceUnique(source, "line one\nline two", "new one\nnew two"),
        )
        assertFailsWith<IllegalArgumentException> {
            ProjectTextFiles.replaceUnique(source + source, "line one", "new")
        }
    }

    @Test
    fun indexDoesNotRetainTheFileBody() {
        val dir = java.nio.file.Files.createTempDirectory("lines").toFile()
        val file = File(dir, "Huge.smali")
        file.bufferedWriter().use { out ->
            repeat(4_000) { line ->
                out.write(".method public m$line()V\n")
                out.write("    const-string v0, \"value-$line-padding-padding\"\n")
                out.write(".end method\n")
            }
        }
        val started = System.nanoTime()
        val index = LineIndex(file)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(12_000, index.lineCount)
        val window = index.lines(9_000, 3)
        assertEquals(".method public m3000()V", window[0])
        assertEquals(3, window.size)
        assertTrue(elapsedMs < 2_000, "indexing ${file.length()} bytes took ${elapsedMs}ms")
        val retained = index.starts.size * 8L
        assertTrue(retained < file.length(), "offset table $retained vs file ${file.length()}")
        file.delete()
        dir.delete()
    }

    @Test
    fun editsStayOnLinesAndRoundTrip() {
        val dir = java.nio.file.Files.createTempDirectory("edit").toFile()
        val file = File(dir, "A.xml")
        file.writeText("<resources>\n    <string name=\"a\">one</string>\n</resources>\n")
        val doc = EditableText(file)
        assertTrue(doc.editable)
        assertEquals(3, doc.lines.size)
        val hit = doc.find("one", 0)
        assertEquals(1, hit)
        doc.replaceLine(1, "    <string name=\"a\">two</string>")
        assertTrue(doc.dirty)
        assertEquals(listOf("    <string name=\"a\">two</string>"), doc.window(1, 1))
        doc.save()
        assertFalse(doc.dirty)
        assertTrue(file.readText().contains(">two<"))
        assertTrue(doc.undo())
        doc.save()
        assertTrue(file.readText().contains(">one<"))
        file.delete()
        dir.delete()
    }

    @Test
    fun treeOrdersRootsAndCountsChildren() {
        val root = java.nio.file.Files.createTempDirectory("tree").toFile()
        File(root, "smali/com").mkdirs()
        File(root, "res/values").mkdirs()
        File(root, "lib/arm64-v8a").mkdirs()
        File(root, "AndroidManifest.xml").writeText("<manifest/>")
        File(root, "res/values/strings.xml").writeText("<resources/>")
        File(root, "smali/com/A.smali").writeText(".class")
        File(root, "lib/arm64-v8a/liba.so").writeBytes(byteArrayOf(1, 2, 3))
        val nodes = ProjectFiles.index(root)
        assertEquals("AndroidManifest.xml", nodes.first().path)
        val res = nodes.first { it.path == "res" }
        assertTrue(res.directory)
        assertTrue(res.children >= 1)
        val so = nodes.first { it.path.endsWith(".so") }
        assertEquals(3L, so.size)
        val collapsed = setOf("smali", "smali/com")
        assertFalse(ProjectFiles.visible(nodes, collapsed, "").any { it.path.endsWith("/A.smali") })
        assertTrue(ProjectFiles.visible(nodes, collapsed, "A.smali").any { it.path.endsWith("/A.smali") })
        root.deleteRecursively()
    }
}
