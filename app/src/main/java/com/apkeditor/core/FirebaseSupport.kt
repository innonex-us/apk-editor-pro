package com.apkeditor.core

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.apkeditor.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RemotePolicy(
    val minVersionCode: Int = 0,
    val forceUpdate: Boolean = false,
    val maintenanceMessage: String = "",
)

object FirebaseSupport {
    private const val PREFS = "firebase-flags"
    private const val KEY_CRASH = "crash"
    private const val KEY_ANALYTICS = "analytics"

    fun configured(context: Context): Boolean {
        if (!BuildConfig.FIREBASE_CONFIGURED) return false
        return context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
    }

    fun crashReportsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CRASH, true)

    fun analyticsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ANALYTICS, false)

    fun writeFlags(context: Context, crashReports: Boolean, analytics: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_CRASH, crashReports)
            .putBoolean(KEY_ANALYTICS, analytics)
            .apply()
        if (configured(context)) {
            runCatching {
                start(context)
                FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled =
                    crashReports
                FirebaseAnalytics.getInstance(context).setAnalyticsCollectionEnabled(analytics)
            }
        }
    }

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            append(app, error, fatal = true)
            if (crashReportsEnabled(app) && configured(app)) {
                runCatching {
                    start(app)
                    FirebaseCrashlytics.getInstance().recordException(error)
                }
            }
            val message = error.message ?: "Something went wrong"
            Handler(Looper.getMainLooper()).post {
                runCatching { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
            }
            if (thread == Looper.getMainLooper().thread) {
                previous?.uncaughtException(thread, error)
            }
        }
        if (configured(app)) {
            runCatching { start(app) }
            writeFlags(app, crashReportsEnabled(app), analyticsEnabled(app))
        }
    }

    fun recordNonFatal(context: Context, error: Throwable) {
        append(context, error, fatal = false)
        if (!crashReportsEnabled(context) || !configured(context)) return
        runCatching {
            start(context)
            FirebaseCrashlytics.getInstance().recordException(error)
        }
    }

    fun event(context: Context, name: String) {
        if (!analyticsEnabled(context) || !configured(context)) return
        val safe = name.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_").take(40)
        runCatching {
            start(context)
            FirebaseAnalytics.getInstance(context).logEvent(safe, null)
        }
    }

    suspend fun policy(context: Context): RemotePolicy {
        if (!configured(context)) return RemotePolicy()
        return try {
            start(context)
            val remote = FirebaseRemoteConfig.getInstance()
            remote.setConfigSettingsAsync(
                FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(3600).build(),
            ).await()
            remote.setDefaultsAsync(
                mapOf(
                    "min_version_code" to BuildConfig.VERSION_CODE.toLong(),
                    "force_update" to false,
                    "maintenance_message" to "",
                ),
            ).await()
            remote.fetchAndActivate().await()
            RemotePolicy(
                minVersionCode = remote.getLong("min_version_code").toInt(),
                forceUpdate = remote.getBoolean("force_update"),
                maintenanceMessage = remote.getString("maintenance_message").trim(),
            )
        } catch (_: Throwable) {
            RemotePolicy()
        }
    }

    fun logFile(context: Context) = File(context.filesDir, "crashes/log.txt")

    fun readLog(context: Context): String {
        val file = logFile(context)
        if (!file.isFile) return ""
        return file.readText().takeLast(12_000)
    }

    fun clearLog(context: Context) {
        logFile(context).delete()
    }

    private fun start(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
    }

    private fun append(context: Context, error: Throwable, fatal: Boolean) {
        val file = logFile(context)
        file.parentFile?.mkdirs()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().take(4000)
        file.appendText("$stamp  ${if (fatal) "fatal" else "error"}\n${error.message ?: error.javaClass.simpleName}\n$trace\n")
    }
}
