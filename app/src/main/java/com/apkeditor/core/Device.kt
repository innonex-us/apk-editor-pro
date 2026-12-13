package com.apkeditor.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.apkeditor.engine.Bundles
import java.io.File

data class DeviceApp(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val system: Boolean,
    val size: Long,
    val source: String,
    val splits: List<String>,
)

fun Context.installedApps(includeSystem: Boolean, query: String): List<DeviceApp> {
    val pm = packageManager
    @Suppress("DEPRECATION")
    val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
    return apps.mapNotNull { info ->
        val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        if (system && !includeSystem) return@mapNotNull null
        val label = info.loadLabel(pm).toString()
        if (query.isNotBlank() && !label.contains(query, true) && !info.packageName.contains(query, true)) return@mapNotNull null
        val pkgInfo = runCatching { pm.getPackageInfo(info.packageName, 0) }.getOrNull()
        val versionCode = if (Build.VERSION.SDK_INT >= 28) pkgInfo?.longVersionCode ?: 0 else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: 0
        }
        val source = info.sourceDir ?: return@mapNotNull null
        val splits = info.splitSourceDirs?.toList().orEmpty()
        val size = runCatching { File(source).length() }.getOrDefault(0L) + splits.sumOf { runCatching { File(it).length() }.getOrDefault(0) }
        DeviceApp(label, info.packageName, pkgInfo?.versionName ?: "", versionCode, system, size, source, splits)
    }.sortedBy { it.label.lowercase() }
}

fun Context.materializePackage(app: DeviceApp): File {
    val dest = File(graph().importDir, app.packageName).apply { mkdirs() }
    val base = copyReadable(File(app.source), File(dest, "base.apk"))
    val parts = app.splits.mapIndexed { index, path -> copyReadable(File(path), File(dest, "split-$index.apk")) }
    if (parts.isEmpty()) return base
    val merged = File(dest, "merged.apk")
    Bundles.merge(listOf(base) + parts, merged)
    return merged
}

private fun Context.copyReadable(source: File, dest: File): File {
    try {
        source.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
        return dest
    } catch (_: Exception) {
        // Fall through to an elevated copy when the package file is not readable.
    }
    error("Could not read ${source.absolutePath}. Open it from a file, or use Shizuku or root and try again.")
}

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1024
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format("%.1f %s", value, units[unit])
}
