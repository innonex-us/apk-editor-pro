package com.apkeditor.system

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import com.apkeditor.core.Access
import com.apkeditor.core.graph
import java.io.File

sealed class InstallGate {
    data object Started : InstallGate()
    data class NeedsSources(val intent: Intent) : InstallGate()
    data class Failed(val message: String) : InstallGate()
}

object ApkInstaller {
    fun install(context: Context, apks: List<File>): InstallGate {
        if (!Access.canInstallPackages(context)) {
            return InstallGate.NeedsSources(Access.unknownSourcesIntent(context))
        }
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            apks.forEachIndexed { index, file ->
                session.openWrite("split-$index", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pending.intentSender)
            session.close()
            InstallGate.Started
        } catch (t: Throwable) {
            InstallGate.Failed(t.message ?: "Could not start the installer")
        }
    }

    fun uninstall(context: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

fun Context.installApks(files: List<File>) {
    when (val gate = ApkInstaller.install(this, files)) {
        InstallGate.Started -> graph().ui.show("Installer opened")
        is InstallGate.NeedsSources -> {
            graph().ui.show("Allow this app to install packages, then try again.")
            runCatching { startActivity(gate.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        is InstallGate.Failed -> graph().ui.show(gate.message)
    }
}
