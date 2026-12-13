package com.apkeditor.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.apkeditor.BuildConfig
import com.apkeditor.ElevatedShellService
import com.apkeditor.IElevatedShell
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

data class ExecResult(val ok: Boolean, val out: String, val err: String, val code: Int)

class Elevation(private val context: Context) {
    @Volatile private var shell: IElevatedShell? = null

    fun shizukuAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun shizukuGranted(): Boolean = shizukuAlive() &&
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun shizukuUid(): Int = if (shizukuGranted()) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1

    fun requestShizuku(code: Int) {
        if (shizukuAlive()) runCatching { Shizuku.requestPermission(code) }
    }

    fun rootCached(): Boolean = runCatching { Shell.isAppGrantedRoot() == true }.getOrDefault(false)

    suspend fun requestRoot(): Boolean = withContext(Dispatchers.IO) {
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
    }

    suspend fun exec(command: String): ExecResult {
        if (shizukuGranted()) {
            val remote = bind()
            if (remote != null) return parse(remote.exec(command), "shizuku")
        }
        if (rootCached() || requestRoot()) {
            val result = withContext(Dispatchers.IO) { Shell.cmd(command).exec() }
            return ExecResult(result.isSuccess, result.out.joinToString("\n"), result.err.joinToString("\n"), result.code)
        }
        return ExecResult(false, "", "This action needs Shizuku or root. Core editing, signing, and install prompts do not.", -1)
    }

    private suspend fun bind(): IElevatedShell? {
        shell?.let { if (it.asBinder().isBinderAlive) return it }
        if (!shizukuGranted()) return null
        return suspendCancellableCoroutine { cont ->
            val args = Shizuku.UserServiceArgs(ComponentName(context, ElevatedShellService::class.java))
                .daemon(false)
                .processNameSuffix("shell")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE)
                .tag("apkeditor")
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val service = IElevatedShell.Stub.asInterface(binder)
                    shell = service
                    if (cont.isActive) cont.resume(service)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    shell = null
                }
            }
            runCatching { Shizuku.bindUserService(args, connection) }
                .onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    private fun parse(payload: String, source: String): ExecResult {
        val code = payload.lineSequence().firstOrNull()?.toIntOrNull() ?: 1
        val body = payload.substringAfter('\n')
        val out = body.substringBefore("\n---ERR---\n")
        val err = body.substringAfter("\n---ERR---\n", "")
        return ExecResult(code == 0, out, if (err.isBlank()) source else err, code)
    }
}
