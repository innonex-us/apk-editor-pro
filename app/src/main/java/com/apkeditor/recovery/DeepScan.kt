package com.apkeditor.recovery

import android.content.Context
import android.os.Environment
import com.apkeditor.core.Elevation
import com.apkeditor.engine.Magic
import java.io.File
import java.io.RandomAccessFile

data class CarveHit(
    val id: String,
    val path: String,
    val type: String,
    val extension: String,
    val bytes: Long,
    val modified: Long,
    val source: String,
    val offset: Long = 0L,
)

object DeepScan {
    private const val HEADER = 96
    private const val BUFFER = 64 * 1024
    private const val MAX_FILES = 40_000
    private const val MAX_HITS = 400
    private const val BLOCK_CAP = 64L * 1024L * 1024L

    fun recoveredDir(context: Context, shared: Boolean): File {
        val dir = if (shared && StorageScan.hasAllFiles()) {
            File(Environment.getExternalStorageDirectory(), "Recovered")
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "Recovered")
        }
        dir.mkdirs()
        return dir
    }

    fun scanStorage(allowed: Boolean, cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): List<CarveHit> {
        if (!allowed) return emptyList()
        return try {
            val root = Environment.getExternalStorageDirectory() ?: return emptyList()
            walk(listOf(root), "storage", cancel, onProgress)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun scanElevated(elevation: Elevation, cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): List<CarveHit> {
        if (!elevation.shizukuGranted() && !elevation.rootCached()) return emptyList()
        val listed = try {
            elevation.exec(
            "find /data/local/tmp /sdcard /storage/emulated/0 /sdcard/LOST.DIR /sdcard/.trash /data/media/0 -type d \\( -name cache -o -name .trash -o -name LOST.DIR -o -name tmp \\) -o -type f 2>/dev/null | head -n 8000",
            )
        } catch (_: Throwable) {
            return emptyList()
        }
        val files = listed.out.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.map { File(it) }.filter { runCatching { it.isFile && it.canRead() }.getOrDefault(false) }.toList()
        return peekFiles(files, "root", cancel, onProgress)
    }

    fun scanBlock(cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): Pair<String, List<CarveHit>> = try {
        scanBlockUnsafe(cancel, onProgress)
    } catch (t: Throwable) {
        (t.message ?: "Block scan failed.") to emptyList()
    }

    private fun scanBlockUnsafe(cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): Pair<String, List<CarveHit>> {
        val candidates = listOf(
            File("/dev/block/by-name/userdata"),
            File("/dev/block/mmcblk0"),
            File("/data/local/tmp"),
        )
        val device = candidates.firstOrNull { it.isFile && it.canRead() }
        if (device == null) {
            return "Unallocated space is not readable by this process. Trash, tmp, LOST.DIR, and cache scans still run. This is not a raw-disk undelete." to emptyList()
        }
        val hits = ArrayList<CarveHit>()
        device.inputStream().buffered(BUFFER).use { input ->
            val buf = ByteArray(BUFFER)
            var overlap = ByteArray(0)
            var offset = 0L
            var chunks = 0
            while (offset < BLOCK_CAP && hits.size < 80) {
                if (cancel()) break
                val n = input.read(buf)
                if (n < 0) break
                val window = ByteArray(overlap.size + n)
                overlap.copyInto(window)
                buf.copyInto(window, overlap.size, 0, n)
                var i = 0
                while (i < window.size - 16 && hits.size < 80) {
                    val kind = Magic.identify(window.copyOfRange(i, (i + HEADER).coerceAtMost(window.size)))
                    if (kind != null) {
                        hits += CarveHit(
                            id = "blk-${offset + i}",
                            path = device.absolutePath,
                            type = kind.name,
                            extension = kind.extension,
                            bytes = 0L,
                            modified = 0L,
                            source = "fragment",
                            offset = offset + i - overlap.size.coerceAtMost(i),
                        )
                        i += 4096
                    } else i += 512
                }
                overlap = window.copyOfRange((window.size - HEADER).coerceAtLeast(0), window.size)
                offset += n
                chunks++
                if (chunks % 8 == 0) onProgress(chunks, hits.size)
            }
        }
        return "Block scan read ${device.name} in a stream. Fragments are header matches, not reconstructed files." to hits
    }

    fun restore(hit: CarveHit, destDir: File): File {
        destDir.mkdirs()
        val out = File(destDir, "${hit.type.lowercase()}-${hit.id.takeLast(8)}.${hit.extension}")
        if (hit.source == "fragment") {
            RandomAccessFile(hit.path, "r").use { raf ->
                raf.seek(hit.offset.coerceAtLeast(0L))
                out.outputStream().buffered().use { output ->
                    val buf = ByteArray(BUFFER)
                    var left = 4L * 1024L * 1024L
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) break
                        output.write(buf, 0, n)
                        left -= n
                        if (hit.type == "JPEG" && n >= 2 && buf[n - 2] == 0xFF.toByte() && buf[n - 1] == 0xD9.toByte()) break
                    }
                }
            }
        } else {
            File(hit.path).inputStream().buffered().use { input ->
                out.outputStream().buffered().use { output -> input.copyTo(output) }
            }
        }
        return out
    }

    private fun walk(roots: List<File>, source: String, cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): List<CarveHit> {
        val hits = ArrayList<CarveHit>()
        var scanned = 0
        val stack = ArrayDeque<File>()
        roots.forEach { if (it.isDirectory) stack.add(it) }
        while (stack.isNotEmpty() && scanned < MAX_FILES && hits.size < MAX_HITS) {
            if (cancel()) break
            val dir = stack.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (cancel() || scanned >= MAX_FILES || hits.size >= MAX_HITS) break
                if (child.isDirectory) {
                    if (child.name != "proc" && child.name != "sys") stack.add(child)
                } else {
                    scanned++
                    peek(child, source)?.let { hits += it }
                    if (scanned % 40 == 0) onProgress(scanned, hits.size)
                }
            }
        }
        onProgress(scanned, hits.size)
        return hits
    }

    private fun peekFiles(files: List<File>, source: String, cancel: () -> Boolean, onProgress: (Int, Int) -> Unit): List<CarveHit> {
        val hits = ArrayList<CarveHit>()
        files.forEachIndexed { index, file ->
            if (cancel() || hits.size >= MAX_HITS) return hits
            peek(file, source)?.let { hits += it }
            if (index % 40 == 0) onProgress(index + 1, hits.size)
        }
        onProgress(files.size, hits.size)
        return hits
    }

    private fun peek(file: File, source: String): CarveHit? = try { peekUnsafe(file, source) } catch (_: Throwable) { null }

    private fun peekUnsafe(file: File, source: String): CarveHit? {
        if (!file.isFile || file.length() < 4L || file.length() > 512L * 1024L * 1024L) return null
        val header = ByteArray(HEADER)
        val read = file.inputStream().buffered().use { it.read(header) }
        if (read < 3) return null
        val kind = Magic.identify(header.copyOf(read)) ?: return null
        return CarveHit(
            id = "${file.absolutePath.hashCode().toUInt()}",
            path = file.absolutePath,
            type = kind.name,
            extension = kind.extension,
            bytes = file.length(),
            modified = file.lastModified(),
            source = source,
        )
    }
}
