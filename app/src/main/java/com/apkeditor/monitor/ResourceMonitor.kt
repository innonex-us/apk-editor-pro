package com.apkeditor.monitor

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Process
import android.provider.Settings
import com.apkeditor.core.Elevation
import com.apkeditor.core.installedApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsageRow(
    val label: String,
    val packageName: String,
    val dataBytes: Long,
    val foregroundMs: Long,
    val memoryKb: Long,
    val cpuPercent: String,
    val elevated: Boolean,
)

data class MonitorSnapshot(
    val usageAccess: Boolean,
    val elevated: Boolean,
    val rows: List<UsageRow>,
    val note: String,
)

object ResourceMonitor {
    suspend fun load(context: Context, elevation: Elevation): MonitorSnapshot = withContext(Dispatchers.IO) {
        val usage = hasUsageAccess(context)
        val elevated = elevation.shizukuGranted() || elevation.rootCached()
        val apps = runCatching { context.installedApps(includeSystem = false, query = "") }.getOrDefault(emptyList())
        val data = if (usage) dataByUid(context) else emptyMap()
        val time = if (usage) timeByPackage(context) else emptyMap()
        val mem = if (elevated) parseMem(elevation.exec("dumpsys meminfo").out) else emptyMap()
        val cpu = if (elevated) parseCpu(elevation.exec("dumpsys cpuinfo").out) else emptyMap()
        val ownKb = ownPssKb()
        val rows = apps.map { app ->
            val uid = runCatching {
                context.packageManager.getApplicationInfo(app.packageName, 0).uid
            }.getOrDefault(-1)
            UsageRow(
                label = app.label,
                packageName = app.packageName,
                dataBytes = data[uid] ?: 0L,
                foregroundMs = time[app.packageName] ?: 0L,
                memoryKb = if (app.packageName == context.packageName) ownKb else mem[app.packageName] ?: 0L,
                cpuPercent = cpu[app.packageName] ?: if (elevated) "0" else "—",
                elevated = elevated,
            )
        }.sortedByDescending { it.dataBytes }
        val note = when {
            !usage && !elevated -> "Grant usage access for data and screen time. Grant Shizuku or root for other apps' memory and CPU."
            !usage -> "Usage access is off, so data and screen time are empty. Memory and CPU use Shizuku or root."
            !elevated -> "Own-process memory is live. Other apps' memory and CPU need Shizuku or root."
            else -> "Data and screen time cover the last 30 days. Memory and CPU come from dumpsys."
        }
        MonitorSnapshot(usage, elevated, rows, note)
    }

    fun usageSettings(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun dataByUid(context: Context): Map<Int, Long> {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return emptyMap()
        val end = System.currentTimeMillis()
        val start = end - 30L * 24L * 60L * 60L * 1000L
        val totals = HashMap<Int, Long>()
        listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE).forEach { type ->
            runCatching {
                val stats = manager.querySummary(type, null, start, end)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    totals[bucket.uid] = (totals[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
                }
                stats.close()
            }
        }
        return totals
    }

    private fun timeByPackage(context: Context): Map<String, Long> {
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val end = System.currentTimeMillis()
        val start = end - 30L * 24L * 60L * 60L * 1000L
        val stats = manager.queryUsageStats(UsageStatsManager.INTERVAL_BEST, start, end).orEmpty()
        return stats.groupBy { it.packageName }.mapValues { (_, items) -> items.sumOf { it.totalTimeInForeground } }
    }

    private fun ownPssKb(): Long {
        val runtime = Runtime.getRuntime()
        return ((runtime.totalMemory() - runtime.freeMemory()) / 1024L).coerceAtLeast(0L)
    }

    private fun parseMem(text: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        text.lineSequence().forEach { line ->
            val matcher = Regex("""Total PSS:\s+(\d+)""").find(line) ?: return@forEach
            val pkg = Regex("""([a-zA-Z][\w.]*)""").find(line)?.groupValues?.get(1)
            if (pkg != null && pkg.contains('.')) out[pkg] = matcher.groupValues[1].toLong()
        }
        return out
    }

    private fun parseCpu(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        text.lineSequence().forEach { line ->
            val match = Regex("""([\d.]+)%\s+\d+/([\w.]+):""").find(line) ?: return@forEach
            val name = match.groupValues[2]
            if (name.contains('.')) out[name] = match.groupValues[1]
        }
        return out
    }
}
