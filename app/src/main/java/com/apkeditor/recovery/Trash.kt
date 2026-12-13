package com.apkeditor.recovery

import android.content.Context
import org.json.JSONObject
import java.io.File

data class TrashItem(
    val id: String,
    val name: String,
    val originalPath: String,
    val deletedAt: Long,
    val bytes: Long,
    val note: String,
)

class Trash(context: Context, val keepDays: Int = 14) {
    private val root = File(context.filesDir, "trash").apply { mkdirs() }

    fun archive(source: File, note: String): TrashItem {
        if (!source.exists()) error("Nothing to move into the bin")
        val id = "${System.currentTimeMillis()}-${source.name.hashCode().toUInt()}"
        val dir = File(root, id).apply { mkdirs() }
        val payload = File(dir, "payload")
        if (!source.renameTo(payload)) {
            source.copyRecursively(payload, overwrite = true)
            source.deleteRecursively()
        }
        val item = TrashItem(id, source.name, source.absolutePath, System.currentTimeMillis(), bytesOf(payload), note)
        File(dir, "meta.json").writeText(
            JSONObject()
                .put("id", item.id)
                .put("name", item.name)
                .put("originalPath", item.originalPath)
                .put("deletedAt", item.deletedAt)
                .put("bytes", item.bytes)
                .put("note", item.note)
                .toString(),
        )
        return item
    }

    fun list(): List<TrashItem> = root.listFiles().orEmpty()
        .filter { File(it, "meta.json").isFile }
        .mapNotNull { dir ->
            runCatching {
                val json = JSONObject(File(dir, "meta.json").readText())
                TrashItem(
                    json.getString("id"),
                    json.optString("name"),
                    json.optString("originalPath"),
                    json.optLong("deletedAt"),
                    json.optLong("bytes"),
                    json.optString("note"),
                )
            }.getOrNull()
        }
        .sortedByDescending { it.deletedAt }

    fun restore(id: String): File {
        val dir = File(root, id)
        val meta = JSONObject(File(dir, "meta.json").readText())
        val payload = File(dir, "payload")
        val original = File(meta.getString("originalPath"))
        val dest = if (original.parentFile?.let { it.exists() || it.mkdirs() } == true) original else File(root.parentFile, "recovered/${original.name}")
        dest.parentFile?.mkdirs()
        if (dest.exists()) error("Restore target already exists")
        if (!payload.renameTo(dest)) payload.copyRecursively(dest, overwrite = false)
        dir.deleteRecursively()
        return dest
    }

    fun purge(id: String) {
        File(root, id).deleteRecursively()
    }

    fun purgeExpired(now: Long = System.currentTimeMillis()): Int {
        val cutoff = now - keepDays * 24L * 60L * 60L * 1000L
        var removed = 0
        list().filter { it.deletedAt < cutoff }.forEach {
            purge(it.id)
            removed++
        }
        return removed
    }

    private fun bytesOf(file: File): Long {
        if (file.isFile) return file.length()
        var total = 0L
        file.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        return total
    }
}
