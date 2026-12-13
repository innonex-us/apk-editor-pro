package com.apkeditor.core

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

object Access {
    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun telephonyPermissions(): Array<String> = arrayOf(
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_SMS,
    )

    fun storageRuntimePermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun notificationPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()

    fun missing(context: Context, permissions: Array<String>): Array<String> =
        permissions.filterNot { granted(context, it) }.toTypedArray()

    fun telephonyState(context: Context): String {
        fun bit(label: String, permission: String) = if (granted(context, permission)) "$label granted" else "$label missing"
        return listOf(
            bit("Call log", Manifest.permission.READ_CALL_LOG),
            bit("Write call log", Manifest.permission.WRITE_CALL_LOG),
            bit("SMS", Manifest.permission.READ_SMS),
        ).joinToString(". ") + "."
    }

    fun canReadSharedStorage(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }.getOrDefault(false)

    fun storageState(context: Context): String = when {
        canReadSharedStorage(context) -> "Storage access granted."
        Build.VERSION.SDK_INT >= 30 -> "All files access is off. A full scan needs that setting."
        else -> "Storage read permission is missing."
    }

    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun canInstallPackages(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    fun allFilesIntent(context: Context): Intent {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        if (Build.VERSION.SDK_INT < 30) return details
        val perApp = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        val general = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        return when {
            perApp.resolveActivity(context.packageManager) != null -> perApp
            general.resolveActivity(context.packageManager) != null -> general
            else -> details
        }
    }

    fun usageIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun unknownSourcesIntent(context: Context): Intent {
        val perApp = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
        return if (Build.VERSION.SDK_INT >= 26 && perApp.resolveActivity(context.packageManager) != null) perApp
        else Intent(Settings.ACTION_SECURITY_SETTINGS)
    }
}
