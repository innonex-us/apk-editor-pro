package com.apkeditor.work

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.apkeditor.MainActivity
import com.apkeditor.R
import com.apkeditor.core.Access
import com.apkeditor.core.Notifier
import com.apkeditor.core.graph
import com.apkeditor.recovery.CarveHit
import com.apkeditor.recovery.DeepScan
import com.apkeditor.recovery.ScanHit
import com.apkeditor.recovery.StorageScan
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class RecoveryScan(val tool: String, val title: String) {
    Deep("deep", "Deep scan"),
    Quick("trash", "Recycle Bin scan");

    val workName get() = "recovery-$tool"
}

internal data class RecoveryResults(
    val deep: List<CarveHit> = emptyList(),
    val quick: List<ScanHit> = emptyList(),
) {
    val count get() = deep.size + quick.size
}

class RecoveryWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val mode = RecoveryScan.entries.firstOrNull { it.tool == inputData.getString("tool") }
            ?: return@withContext Result.failure()
        val context = applicationContext
        val elevation = context.graph().elevation
        val allowed = Access.canReadSharedStorage(context)
        if (!allowed && !elevation.shizukuGranted() && !elevation.rootCached()) {
            return@withContext Result.failure(workDataOf("message" to Access.storageState(context)))
        }
        val deep = LinkedHashMap<String, CarveHit>()
        val quick = LinkedHashMap<String, ScanHit>()
        var lastUpdate = 0L
        var revision = 0
        var stage = "Looking through storage"
        var detail = ""
        var percent = -1
        val cache = resultFile(context, id)
        cache.baseFile.parentFile?.mkdirs()
        fun publish(force: Boolean = false) {
            ensureActive()
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastUpdate < 300) return
            lastUpdate = now
            saveResults(cache, RecoveryResults(deep.values.toList(), quick.values.toList()))
            setProgressAsync(workDataOf(
                "stage" to stage, "detail" to detail, "percent" to percent, "revision" to ++revision,
            ))
        }

        try {
            // Some devices deny a foreground start. WorkManager can still run a short scan.
            try {
                setForeground(notification(mode))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
            }
            cache.baseFile.parentFile?.listFiles().orEmpty()
                .filter { it.lastModified() < System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000 }
                .forEach { it.delete() }
            publish(force = true)
            val cancelled = { !isActive || isStopped }
            if (mode == RecoveryScan.Deep) {
                fun onHit(hit: CarveHit) {
                    if (deep.size < 800 && deep.putIfAbsent(hit.path, hit) == null) {
                        publish(force = deep.size == 1)
                    }
                }
                fun report(phase: String, checked: Int, total: Int) {
                    stage = if (total > 0) phase else "Looking for hidden and trash files"
                    detail = if (total > 0) "$checked of $total checked" else if (checked > 0) "$checked entries checked" else ""
                    percent = if (total > 0) checked * 100 / total else -1
                    publish()
                }
                DeepScan.scanStorage(allowed, cancelled, ::onHit) { checked, total, _ ->
                    report("Checking storage candidates", checked, total)
                }
                DeepScan.scanElevated(elevation, allowed, cancelled, ::onHit) { checked, total, _ ->
                    report("Checking additional paths", checked, total)
                }
            } else {
                fun onHit(hit: ScanHit) {
                    if (quick.size < 200 && quick.putIfAbsent(hit.path, hit) == null) publish(force = quick.size == 1)
                }
                StorageScan.scanVisible(context, cancel = cancelled, onHit = ::onHit)
                if (!cancelled() && quick.size < 200) {
                    stage = "Checking additional paths"
                    publish(force = true)
                    StorageScan.scanRoot(elevation).forEach(::onHit)
                }
            }
            ensureActive()
            val results = RecoveryResults(deep.values.toList(), quick.values.toList())
            saveResults(cache, results)
            val summary = when {
                results.count == 0 -> "No matching files found."
                results.count == 1 -> "1 file found. Tap it to preview."
                else -> "${results.count} files found. Tap one to preview."
            }
            if (Access.missing(context, Access.notificationPermissions()).isEmpty()) {
                runCatching {
                    context.getSystemService(NotificationManager::class.java).notify(
                        82 + mode.ordinal,
                        notificationBuilder(mode).setContentTitle("${mode.title} complete")
                            .setContentText(summary).setAutoCancel(true).build(),
                    )
                }
            }
            Result.success(workDataOf("message" to summary))
        } catch (cancelled: CancellationException) {
            // Keep the last published batch available when a scan is stopped.
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(workDataOf("message" to (failure.message ?: "Could not scan storage.")))
        }
    }

    private fun notification(mode: RecoveryScan): ForegroundInfo {
        val notification = notificationBuilder(mode)
            .setContentText("Scanning storage")
            .setOngoing(true)
            .setProgress(0, 0, true)
            .addAction(0, "Stop scan", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(80 + mode.ordinal, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(80 + mode.ordinal, notification)
        }
    }

    private fun notificationBuilder(mode: RecoveryScan): NotificationCompat.Builder {
        val context = applicationContext
        val open = PendingIntent.getActivity(
            context, mode.ordinal + 80,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.OPEN_TOOL, mode.tool),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, Notifier.CHANNEL_RECOVERY)
            .setSmallIcon(R.drawable.ic_stat_build)
            .setContentTitle(mode.title)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
    }
}

internal fun startRecoveryScan(context: Context, scan: RecoveryScan) {
    val work = OneTimeWorkRequestBuilder<RecoveryWorker>()
        .setInputData(workDataOf("tool" to scan.tool)).keepResultsForAtLeast(7, TimeUnit.DAYS).build()
    WorkManager.getInstance(context).enqueueUniqueWork(scan.workName, ExistingWorkPolicy.KEEP, work)
}

private fun resultFile(context: Context, id: UUID) =
    AtomicFile(File(context.filesDir, "scan-results/$id.json"))

private fun saveResults(file: AtomicFile, results: RecoveryResults) {
    val json = JSONObject()
        .put("deep", JSONArray().apply {
            results.deep.forEach { hit ->
                put(JSONObject().put("id", hit.id).put("path", hit.path).put("type", hit.type)
                    .put("extension", hit.extension).put("bytes", hit.bytes).put("modified", hit.modified)
                    .put("source", hit.source))
            }
        })
        .put("quick", JSONArray().apply {
            results.quick.forEach { hit ->
                put(JSONObject().put("path", hit.path).put("bytes", hit.bytes)
                    .put("reason", hit.reason).put("source", hit.source))
            }
        })
    val output = file.startWrite()
    try {
        output.write(json.toString().toByteArray())
        file.finishWrite(output)
    } catch (failure: Exception) {
        file.failWrite(output)
        throw failure
    }
}

internal fun readRecoveryResults(context: Context, id: UUID): RecoveryResults = runCatching {
    val json = JSONObject(resultFile(context, id).readFully().decodeToString())
    val deep = json.getJSONArray("deep")
    val quick = json.getJSONArray("quick")
    RecoveryResults(
        deep = List(deep.length()) { i ->
            val hit = deep.getJSONObject(i)
            CarveHit(hit.getString("id"), hit.getString("path"), hit.getString("type"), hit.getString("extension"),
                hit.getLong("bytes"), hit.getLong("modified"), hit.getString("source"))
        },
        quick = List(quick.length()) { i ->
            val hit = quick.getJSONObject(i)
            ScanHit(hit.getString("path"), hit.getLong("bytes"), hit.getString("reason"), hit.getString("source"))
        },
    )
}.getOrDefault(RecoveryResults())
