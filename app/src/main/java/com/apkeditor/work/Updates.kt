package com.apkeditor.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.apkeditor.BuildConfig
import com.apkeditor.MainActivity
import com.apkeditor.R
import com.apkeditor.core.Notifier
import com.apkeditor.core.graph
import com.apkeditor.engine.Versions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class UpdateOffer(
    val name: String,
    val tag: String,
    val body: String,
    val apkUrl: String?,
    val htmlUrl: String,
)

sealed class UpdateStatus {
    data object Current : UpdateStatus()
    data class Available(val offer: UpdateOffer) : UpdateStatus()
    data class Failed(val message: String) : UpdateStatus()
}

object UpdateCenter {
    suspend fun check(context: Context): UpdateStatus = withContext(Dispatchers.IO) {
        val settings = context.graph().settings.flow.first()
        val url = "https://api.github.com/repos/${settings.updateOwner}/${settings.updateRepo}/releases/latest"
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "APKEditor")
                connectTimeout = 12_000
                readTimeout = 20_000
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            when (code) {
                200 -> {
                    val json = JSONObject(text)
                    val tag = json.optString("tag_name")
                    if (!Versions.isNewer(tag, BuildConfig.VERSION_NAME)) return@withContext UpdateStatus.Current
                    val assets = json.optJSONArray("assets")
                    var apk: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            if (asset.optString("name").endsWith(".apk")) {
                                apk = asset.optString("browser_download_url")
                                break
                            }
                        }
                    }
                    UpdateStatus.Available(
                        UpdateOffer(
                            name = json.optString("name").ifBlank { tag },
                            tag = tag,
                            body = json.optString("body"),
                            apkUrl = apk,
                            htmlUrl = json.optString("html_url"),
                        ),
                    )
                }
                403, 429 -> UpdateStatus.Failed("GitHub rate limit reached. Try again later.")
                404 -> UpdateStatus.Failed("No release was published for ${settings.updateOwner}/${settings.updateRepo}.")
                else -> UpdateStatus.Failed("GitHub returned $code.")
            }
        } catch (t: Throwable) {
            UpdateStatus.Failed(if (t.message?.contains("Unable to resolve host") == true || t is java.net.UnknownHostException) {
                "No network. Update check needs a connection."
            } else t.message ?: "Update check failed.")
        }
    }

    suspend fun download(context: Context, offer: UpdateOffer, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val url = offer.apkUrl ?: error("This release has no APK asset.")
        val dest = File(context.cacheDir, "update-${offer.tag.removePrefix("v")}.apk")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "APKEditor")
            setRequestProperty("Accept", "application/octet-stream")
            instanceFollowRedirects = true
        }
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            dest.outputStream().use { output ->
                val buffer = ByteArray(16 * 1024)
                var readTotal = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    readTotal += n
                    val percent = if (total > 0) ((readTotal * 100) / total).toInt() else -1
                    onProgress(percent)
                    postDownload(context, offer.tag, percent)
                }
            }
        }
        postDownload(context, offer.tag, 100)
        dest
    }

    fun schedule(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(UNIQUE)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun postDownload(context: Context, tag: String, percent: Int) {
        val open = PendingIntent.getActivity(
            context, 2, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, Notifier.CHANNEL_BUILDS)
            .setSmallIcon(R.drawable.ic_stat_build)
            .setContentTitle("Downloading $tag")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(percent in 0..99)
        if (percent < 0) builder.setProgress(0, 0, true)
        else builder.setProgress(100, percent.coerceIn(0, 100), false).setContentText("$percent percent")
        context.getSystemService(android.app.NotificationManager::class.java).notify(44, builder.build())
    }

    private const val UNIQUE = "apkeditor-update-check"
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return when (val status = UpdateCenter.check(applicationContext)) {
            is UpdateStatus.Available -> {
                val open = PendingIntent.getActivity(
                    applicationContext, 3, Intent(applicationContext, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(applicationContext, Notifier.CHANNEL_UPDATES)
                    .setSmallIcon(R.drawable.ic_stat_build)
                    .setContentTitle(applicationContext.getString(R.string.notify_update_title))
                    .setContentText("${status.offer.name} (${status.offer.tag})")
                    .setStyle(NotificationCompat.BigTextStyle().bigText(status.offer.body.take(400)))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                applicationContext.getSystemService(android.app.NotificationManager::class.java).notify(45, notification)
                Result.success()
            }
            else -> Result.success()
        }
    }
}
