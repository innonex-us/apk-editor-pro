package com.apkeditor.recovery

import android.content.Context
import android.os.Environment
import com.apkeditor.core.Elevation
import com.apkeditor.engine.Magic
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class CarveHit(
    val id: String,
    val path: String,
    val type: String,
    val extension: String,
    val bytes: Long,
    val modified: Long,
    val source: String,
)

object DeepScan {
    private const val HEADER = 96
    private const val MAX_ENTRIES = 40_000
    private const val MAX_HITS = 400

    fun recoveredDir(context: Context, shared: Boolean): File {
        val root = if (shared) {
            check(StorageScan.hasAllFiles()) { "Shared storage access is needed to save here." }
            Environment.getExternalStorageDirectory()
        } else {
            context.getExternalFilesDir(null) ?: context.filesDir
        }
        return File(root, "Recovered")
    }

    fun scanStorage(
        allowed: Boolean,
        cancel: () -> Boolean,
        onHit: (CarveHit) -> Unit = {},
        onProgress: (Int, Int, Int) -> Unit,
    ): List<CarveHit> {
        if (!allowed) return emptyList()
        val root = Environment.getExternalStorageDirectory()?.canonicalFile ?: return emptyList()
        return scanDirectory(root, cancel, onHit, onProgress)
    }

    internal fun scanDirectory(
        root: File,
        cancel: () -> Boolean,
        onHit: (CarveHit) -> Unit = {},
        onProgress: (Int, Int, Int) -> Unit,
    ): List<CarveHit> {
        val candidates = ArrayList<File>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        var visited = 0
        onProgress(0, 0, 0)
        while (stack.isNotEmpty() && !cancel() && visited < MAX_ENTRIES) {
            val directory = stack.removeFirst()
            for (file in directory.listFiles().orEmpty()) {
                if (cancel() || visited >= MAX_ENTRIES) return peekFiles(root, candidates, cancel, onHit, onProgress)
                visited++
                if (Files.isSymbolicLink(file.toPath())) continue
                if (file.isDirectory) {
                    stack.add(file)
                } else if (candidateSource(file.relativeTo(root).path) != null) {
                    candidates += file
                }
                if (visited % 200 == 0) onProgress(visited, 0, 0)
            }
        }
        return peekFiles(root, candidates, cancel, onHit, onProgress)
    }

    suspend fun scanElevated(
        elevation: Elevation,
        storageScanned: Boolean,
        cancel: () -> Boolean,
        onHit: (CarveHit) -> Unit = {},
        onProgress: (Int, Int, Int) -> Unit,
    ): List<CarveHit> {
        if (cancel() || (!elevation.shizukuGranted() && !elevation.rootCached())) return emptyList()
        val paths = if (storageScanned) "/data/local/tmp" else "/data/local/tmp /data/media/0 /storage/emulated/0"
        onProgress(0, 0, 0)
        val listed = try {
            elevation.exec("find $paths -type f \\( -name '.*' -o -path '*/.*/*' -o -path '*/LOST.DIR/*' \\) 2>/dev/null | head -n 8000")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return emptyList()
        }
        return paths.split(' ').flatMap { path ->
            if (cancel()) return emptyList()
            val root = File(path)
            val files = listed.out.lineSequence().filter { it.startsWith("$path/") }.map(::File).toList()
            peekFiles(root, files, cancel, onHit, onProgress)
        }.take(MAX_HITS)
    }

    internal fun candidateSource(relativePath: String): String? {
        val segments = relativePath.split(File.separatorChar)
        return when {
            segments.any { it == ".trash" || it.startsWith(".trashed-") } -> "Trash"
            "LOST.DIR" in segments.dropLast(1) -> "Lost file"
            segments.any { it.startsWith('.') && it != "." && it != ".." } -> "Hidden"
            else -> null
        }
    }

    fun restore(hit: CarveHit, destDir: File): File {
        check(destDir.isDirectory || destDir.mkdirs()) { "Could not create the recovery folder." }
        val out = File(destDir, "${hit.type.lowercase()}-${hit.id.takeLast(8)}.${hit.extension}")
        val temporary = File.createTempFile("restore-", ".tmp", destDir)
        try {
            File(hit.path).copyTo(temporary, overwrite = true)
            Files.move(temporary.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
        return out
    }

    private fun peekFiles(
        root: File,
        files: List<File>,
        cancel: () -> Boolean,
        onHit: (CarveHit) -> Unit = {},
        onProgress: (Int, Int, Int) -> Unit,
    ): List<CarveHit> {
        val hits = ArrayList<CarveHit>()
        if (cancel()) return hits
        onProgress(0, files.size, 0)
        files.forEachIndexed { index, file ->
            if (cancel() || hits.size >= MAX_HITS) return hits
            runCatching { peek(root, file) }.getOrNull()?.let { hit ->
                hits += hit
                onHit(hit)
            }
            if ((index + 1) % 20 == 0) onProgress(index + 1, files.size, hits.size)
        }
        onProgress(files.size, files.size, hits.size)
        return hits
    }

    private fun peek(root: File, file: File): CarveHit? {
        val path = file.canonicalFile
        val relative = path.relativeTo(root.canonicalFile).path
        if (relative == ".." || relative.startsWith("../")) return null
        val source = candidateSource(relative) ?: return null
        if (!path.isFile || path.length() < 4L) return null
        val header = path.inputStream().use {
            val bytes = ByteArray(HEADER)
            val count = it.read(bytes)
            if (count < 0) return null
            bytes.copyOf(count)
        }
        val kind = Magic.identify(header)
        return CarveHit(
            id = path.absolutePath.hashCode().toUInt().toString(),
            path = path.absolutePath,
            type = kind?.name ?: "Other",
            extension = kind?.extension ?: path.extension.ifBlank { "bin" },
            bytes = path.length(),
            modified = path.lastModified(),
            source = source,
        )
    }
}
