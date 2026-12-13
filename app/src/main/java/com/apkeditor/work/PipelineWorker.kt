package com.apkeditor.work

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.apkeditor.MainActivity
import com.apkeditor.R
import com.apkeditor.core.FirebaseSupport
import com.apkeditor.core.Notifier
import com.apkeditor.core.ProjectRecord
import com.apkeditor.core.graph
import com.apkeditor.engine.ApkSigning
import com.apkeditor.engine.PackageRenamer
import com.apkeditor.engine.ProjectCodec
import com.apkeditor.engine.QuickEdit
import com.apkeditor.engine.QuickPatcher
import com.apkeditor.engine.SignRequest
import com.apkeditor.engine.ZipAligner
import com.apkeditor.engine.readPackageName
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class PipelineWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val logFile = File(context.filesDir, "logs/${params.id}.log").apply { parentFile?.mkdirs() }

    override suspend fun doWork(): Result {
        val op = inputData.getString("op") ?: return Result.failure()
        try {
            setForeground(info("Preparing"))
        } catch (_: Exception) {
        }
        return try {
            when (op) {
                "decode" -> decode()
                "build" -> build()
                "quick" -> quick()
                else -> Result.failure(workDataOf("error" to "Unknown job"))
            }
        } catch (t: Throwable) {
            note("Failed: ${t.message}")
            FirebaseSupport.recordNonFatal(applicationContext, t)
            notifyDone("Could not finish", t.message ?: "Unknown error", ongoing = false)
            Result.failure(workDataOf("error" to (t.message ?: "failed")))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = info("Working")

    private suspend fun decode(): Result {
        val apk = File(inputData.getString("apk")!!)
        val id = inputData.getString("projectId")!!
        val dir = File(applicationContext.filesDir, "projects/$id")
        stage("Decoding resources")
        ProjectCodec { note(it) }.decode(apk, dir)
        val manifest = File(dir, "AndroidManifest.xml")
        val pkg = if (manifest.isFile) readPackageName(manifest.readText()).orEmpty() else ""
        applicationContext.graph().projects.upsert(ProjectRecord(id, apk.nameWithoutExtension, pkg, System.currentTimeMillis()))
        FirebaseSupport.event(applicationContext, "decode")
        notifyDone("Project ready", apk.name, ongoing = false)
        return Result.success(workDataOf("projectId" to id, "message" to "Decoded"))
    }

    private suspend fun build(): Result {
        val id = inputData.getString("projectId")!!
        val dir = File(applicationContext.filesDir, "projects/$id")
        val name = inputData.getString("name") ?: id
        val out = signedBuild(dir, name)
        applicationContext.graph().projects.upsert(
            ProjectRecord(id, name, readPackageName(File(dir, "AndroidManifest.xml").readText()).orEmpty(), System.currentTimeMillis()),
        )
        FirebaseSupport.event(applicationContext, "build")
        notifyDone("Build signed", out.name, ongoing = false)
        return Result.success(workDataOf("apk" to out.absolutePath, "message" to "Signed ${out.name}"))
    }

    private suspend fun quick(): Result {
        val apk = File(inputData.getString("apk")!!)
        val spec = JSONObject(File(inputData.getString("spec")!!).readText())
        val edit = spec.toEdit()
        val renamed = edit.packageName?.takeIf { it.isNotBlank() }
        val out = if (renamed != null) {
            val id = inputData.getString("projectId") ?: "quick"
            val dir = File(applicationContext.filesDir, "projects/$id")
            val patched = File.createTempFile("quick-rename-", ".apk", applicationContext.cacheDir)
            try {
                stage("Applying edits before package rename")
                QuickPatcher.apply(apk, patched, edit.copy(packageName = null)) { note(it) }
                stage("Decoding for package rename")
                ProjectCodec { note(it) }.decode(patched, dir)
            } finally {
                patched.delete()
            }
            stage("Renaming package")
            PackageRenamer.rename(dir, renamed) { note(it) }
            applicationContext.graph().projects.upsert(ProjectRecord(id, renamed, renamed, System.currentTimeMillis()))
            signedBuild(dir, renamed.substringAfterLast('.'))
        } else {
            stage("Applying edits")
            val unsigned = File(applicationContext.cacheDir, "quick-${this.id}-unsigned.apk")
            QuickPatcher.apply(apk, unsigned, edit) { note(it) }
            stage("Aligning and signing")
            finishSign(unsigned, File(applicationContext.graph().outputDir, "${apk.nameWithoutExtension}-edited.apk"))
        }
        notifyDone("Package signed", out.name, ongoing = false)
        return Result.success(workDataOf("apk" to out.absolutePath, "message" to "Signed ${out.name}"))
    }

    private suspend fun signedBuild(project: File, name: String): File {
        stage("Assembling smali and resources")
        val unsigned = File(applicationContext.cacheDir, "$name-unsigned.apk")
        ProjectCodec { note(it) }.build(project, unsigned)
        return finishSign(unsigned, File(applicationContext.graph().outputDir, "$name.apk"))
    }

    private suspend fun finishSign(unsigned: File, dest: File): File {
        stage("Aligning")
        val aligned = File(applicationContext.cacheDir, dest.name + ".aligned")
        val keep = inputData.getString("abis")?.split(',')?.filter { it.isNotBlank() }?.toSet()
        ZipAligner.align(unsigned, aligned, keepAbis = keep, recompress = true)
        stage("Signing v1, v2, v3")
        val key = applicationContext.graph().keys.active()
        ApkSigning.sign(aligned, dest, SignRequest(key.file, key.password, key.alias, key.password), 26)
        note("Wrote ${dest.absolutePath}")
        return dest
    }

    private suspend fun stage(text: String) {
        note(text)
        setProgress(workDataOf("stage" to text))
        runCatching { setForeground(info(text)) }
    }

    private fun note(line: String) {
        logFile.appendText(line + "\n")
    }

    private fun info(text: String): ForegroundInfo {
        val notification = base(text, ongoing = true).setProgress(0, 0, true).build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(42, notification)
        }
    }

    private fun notifyDone(title: String, text: String, ongoing: Boolean) {
        val manager = applicationContext.getSystemService(android.app.NotificationManager::class.java)
        manager.notify(43, base(text, ongoing).setContentTitle(title).setProgress(0, 0, false).build())
    }

    private fun base(text: String, ongoing: Boolean): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(applicationContext, Notifier.CHANNEL_BUILDS)
            .setSmallIcon(R.drawable.ic_stat_build)
            .setContentTitle(applicationContext.getString(R.string.notify_build_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    }
}

private fun JSONObject.toEdit(): QuickEdit = QuickEdit(
    label = optString("label").ifBlank { null },
    packageName = optString("packageName").ifBlank { null },
    versionName = optString("versionName").ifBlank { null },
    versionCode = if (has("versionCode")) optInt("versionCode") else null,
    minSdk = if (has("minSdk")) optInt("minSdk") else null,
    targetSdk = if (has("targetSdk")) optInt("targetSdk") else null,
    debuggable = if (has("debuggable")) optBoolean("debuggable") else null,
    allowBackup = if (has("allowBackup")) optBoolean("allowBackup") else null,
    extractNativeLibs = if (has("extractNativeLibs")) optBoolean("extractNativeLibs") else null,
    addPermissions = optJSONArray("addPermissions").toList(),
    removePermissions = optJSONArray("removePermissions").toList(),
    removeActivityNameContains = optJSONArray("removeActivityNameContains").toList(),
    iconFile = optString("icon").takeIf { it.isNotBlank() }?.let { File(it) },
)

private fun JSONArray?.toList(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }

fun enqueuePipeline(context: Context, data: Data) =
    WorkManager.getInstance(context).enqueue(
        OneTimeWorkRequestBuilder<PipelineWorker>().setInputData(data).build(),
    ).let { Unit }

fun pipelineRequest(data: Data) = OneTimeWorkRequestBuilder<PipelineWorker>().setInputData(data).build()
