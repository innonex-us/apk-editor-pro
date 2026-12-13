package com.apkeditor.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ScanGuardTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun deepScanSkipsStorageWithoutPermission() {
        val hits = DeepScan.scanStorage(allowed = false, cancel = { false }) { _, _, _ -> }
        assertTrue(hits.isEmpty())
    }

    @Test
    fun deepScanOnlyListsHiddenTrashedAndLostFiles() {
        val root = temporary.newFolder()
        val visible = write(root, "Download/visible.pdf")
        write(root, "Download/export.tmp")
        write(root, "Download/LOST.DIR-notes.pdf")
        write(root, "DCIM/.trashed-123-photo.jpg")
        write(root, ".trash/old.pdf")
        write(root, "LOST.DIR/001")
        write(root, "Documents/.hidden/report.pdf")
        File(root, ".private").writeText("Hidden text")
        Files.createSymbolicLink(File(root, ".visible-link.pdf").toPath(), visible.toPath())
        val progress = mutableListOf<Triple<Int, Int, Int>>()

        val hits = DeepScan.scanDirectory(root, cancel = { false }) { done, total, count ->
            progress += Triple(done, total, count)
        }

        assertEquals(
            mapOf(
                "DCIM/.trashed-123-photo.jpg" to "Trash",
                ".trash/old.pdf" to "Trash",
                "LOST.DIR/001" to "Lost file",
                "Documents/.hidden/report.pdf" to "Hidden",
                ".private" to "Hidden",
            ),
            hits.associate { File(it.path).relativeTo(root.canonicalFile).path to it.source },
        )
        assertEquals(Triple(5, 5, 5), progress.last())
    }

    @Test
    fun deepScanStopsBeforeReadingDiscoveredFilesWhenCancelled() {
        val root = temporary.newFolder()
        write(root, ".hidden.pdf")
        var cancelled = false

        val hits = DeepScan.scanDirectory(root, cancel = { cancelled }) { _, total, _ ->
            if (total > 0) cancelled = true
        }

        assertTrue(hits.isEmpty())
    }

    @Test
    fun deepScanPublishesEachResultBeforeTheScanFinishes() {
        val root = temporary.newFolder()
        write(root, ".first.pdf")
        write(root, ".second.pdf")
        val published = mutableListOf<CarveHit>()
        val hits = DeepScan.scanDirectory(root, cancel = { published.isNotEmpty() }, onHit = published::add) { _, _, _ -> }
        assertEquals(1, published.size)
        assertEquals(published, hits)
    }

    private fun write(root: File, relative: String): File = File(root, relative).apply {
        parentFile!!.mkdirs()
        writeText("%PDF-1.7")
    }
}
