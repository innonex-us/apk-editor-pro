package com.apkeditor

import java.io.InputStream
import java.util.concurrent.FutureTask

class ElevatedShellService : IElevatedShell.Stub() {
    override fun exec(command: String?): String {
        if (command.isNullOrBlank()) return pack(1, "", "Empty command")
        return try {
            val process = ProcessBuilder("sh", "-c", command).start()
            val out = readAsync(process.inputStream)
            val err = readAsync(process.errorStream)
            val code = process.waitFor()
            pack(code, out.get(), err.get())
        } catch (t: Throwable) {
            pack(1, "", t.message ?: "Command failed")
        }
    }

    override fun destroy() {
        System.exit(0)
    }

    private fun readAsync(stream: InputStream): FutureTask<String> {
        val task = FutureTask {
            stream.bufferedReader().use { it.readText() }.take(180_000)
        }
        Thread(task, "apkeditor-shell").start()
        return task
    }

    private fun pack(code: Int, out: String, err: String) = "$code\n$out\n---ERR---\n$err"
}
