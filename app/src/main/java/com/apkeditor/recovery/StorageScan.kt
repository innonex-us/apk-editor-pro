package com.apkeditor.recovery

import android.content.Context
import android.os.Environment
import com.apkeditor.core.Access
import com.apkeditor.core.Elevation
import java.io.File

data class ScanHit(val path: String, val bytes: Long, val reason: String, val source: String)

object StorageScan {
    fun hasAllFiles(): Boolean = runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    fun scanVisible(context: Context, limit: Int = 200): List<ScanHit> {
        if (!Access.canReadSharedStorage(context)) return emptyList()
        return try {
            scanRoots(limit)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun scanRoots(limit: Int): List<ScanHit> {
        val roots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            File(Environment.getExternalStorageDirectory(), "Android/data"),
            File(Environment.getExternalStorageDirectory(), ".trash"),
            File(Environment.getExternalStorageDirectory(), "LOST.DIR"),
        )
        val hits = ArrayList<ScanHit>()
        roots.filter { runCatching { it.exists() }.getOrDefault(false) }.forEach { root ->
            runCatching {
                root.walkTopDown().maxDepth(3).forEach { file ->
                    if (hits.size >= limit || !file.isFile) return@forEach
                    val reason = reasonFor(file.name, file.path) ?: return@forEach
                    hits += ScanHit(file.absolutePath, runCatching { file.length() }.getOrDefault(0L), reason, "storage")
                }
            }
        }
        return hits
    }

    suspend fun scanRoot(elevation: Elevation, limit: Int = 80): List<ScanHit> {
        if (!elevation.shizukuGranted() && !elevation.rootCached()) return emptyList()
        val result = try {
            elevation.exec(
                "find /sdcard /storage/emulated/0 /data/local/tmp -type f \\( -name '*.trashed*' -o -name '*.tmp' -o -name '*.temp' -o -name '*~' \\) 2>/dev/null | head -n $limit",
            )
        } catch (_: Throwable) {
            return emptyList()
        }
        return result.out.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.map { path ->
            ScanHit(path, 0L, reasonFor(File(path).name, path) ?: "root candidate", "root")
        }.toList()
    }

    private fun reasonFor(name: String, path: String): String? = when {
        ".trashed" in path || name.startsWith(".trashed") -> "trashed name"
        name.endsWith(".tmp") || name.endsWith(".temp") -> "temp file"
        "LOST.DIR" in path -> "lost directory"
        name.endsWith("~") -> "editor backup"
        else -> null
    }
}
