package com.apkeditor.core

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.apkeditor.R
import java.io.File

class ApkEditorApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        if (com.apkeditor.BuildConfig.DEBUG) {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
            )
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().penaltyLog().build(),
            )
        }
        graph = AppGraph(this)
        graph.notifier.ensureChannels()
        FirebaseSupport.install(this)
    }
}

class AppGraph(val app: Application) {
    val ui = com.apkeditor.ui.UiBus()
    val projects = ProjectIndex(app)
    val settings = SettingsStore(app)
    val notifier = Notifier(app)
    val elevation = Elevation(app)
    val keys = KeystoreStore(app)
    val outputDir: File = File(app.getExternalFilesDir(null), "output").apply { mkdirs() }
    val importDir: File = File(app.filesDir, "imports").apply { mkdirs() }
}

fun Context.graph(): AppGraph = (applicationContext as ApkEditorApp).graph

class Notifier(private val context: Context) {
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_BUILDS, context.getString(R.string.channel_builds), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_builds_desc)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RECOVERY, "Recovery scans", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress and results for background recovery scans"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_updates_desc)
            },
        )
    }

    companion object {
        const val CHANNEL_BUILDS = "builds"
        const val CHANNEL_RECOVERY = "recovery"
        const val CHANNEL_UPDATES = "updates"
    }
}
