package com.apkeditor.engine

import com.reandroid.apk.APKLogger
import com.reandroid.apk.ApkModule
import com.reandroid.apk.ApkModuleXmlDecoder
import com.reandroid.apk.ApkModuleXmlEncoder
import com.reandroid.json.JSONObject
import java.io.File

class ProjectCodec(
    private val log: (String) -> Unit = {},
) {
    fun decode(apk: File, projectDir: File, checkCancelled: () -> Unit = {}) {
        checkCancelled()
        val decodeLog: (String) -> Unit = { message ->
            checkCancelled()
            log(message)
        }
        if (projectDir.exists()) {
            projectDir.listFiles()?.forEach { child ->
                if (child.name != "snapshots") child.deleteRecursively()
            }
        } else {
            projectDir.mkdirs()
        }
        val module = ApkModule.loadApkFile(apk)
        try {
            module.setAPKLogger(logger(decodeLog, checkCancelled))
            val api = runCatching { prepareFramework(module) }.getOrDefault(34)
            val decoder = ApkModuleXmlDecoder(module)
            decoder.setApkLogger(logger(decodeLog, checkCancelled))
            var dexVersion: Int? = null
            decoder.setDexDecoder(SmaliDexDecoder(api, decodeLog, checkCancelled) { version ->
                dexVersion = maxOf(dexVersion ?: version, version)
            })
            decodeLog("Decoding ${apk.name}")
            decoder.decode(projectDir)
            checkCancelled()
            File(projectDir, "signatures").deleteRecursively()
            stripSignatureFiles(File(projectDir, "root"))
            val manifest = File(projectDir, "AndroidManifest.xml")
            val pkg = if (manifest.isFile) readPackageName(manifest.readText()) else module.packageName
            writeProjectMeta(
                projectDir,
                JSONObject()
                    .put("sourceName", apk.name)
                    .put("packageName", pkg ?: "")
                    .put("decodedAt", System.currentTimeMillis())
                    .apply { dexVersion?.let { put("dexVersion", it) } },
            )
            ManifestRecovery.captureOriginal(projectDir)
            decodeLog("Decoded project files")
        } finally {
            module.close()
        }
    }

    fun decodeManifest(apk: File): String {
        val module = ApkModule.loadApkFile(apk)
        try {
            require(module.hasAndroidManifest()) { "The selected APK has no Android manifest." }
            prepareFramework(module)
            val dir = kotlin.io.path.createTempDirectory("apk-manifest-").toFile()
            try {
                ApkModuleXmlDecoder(module).decodeAndroidManifest(dir)
                val file = File(dir, "AndroidManifest.xml")
                require(file.isFile && file.length() <= 4 * 1024 * 1024) { "The APK manifest could not be decoded." }
                return file.readText()
            } finally {
                dir.deleteRecursively()
            }
        } finally {
            module.close()
        }
    }

    fun build(projectDir: File, outputApk: File) {
        File(projectDir, "signatures").deleteRecursively()
        stripSignatureFiles(File(projectDir, "root"))
        val api = readApiLevel(File(projectDir, "AndroidManifest.xml"))
        val originalDex = listOfNotNull(DexVersions.highestIn(projectDir), readStoredDexVersion(projectDir)).maxOrNull()
        val encoder = ApkModuleXmlEncoder()
        encoder.setApkLogger(logger())
        encoder.setDexEncoder(SmaliDexEncoder(api, originalDex, log))
        log("Compiling project")
        encoder.scanDirectory(projectDir)
        val module = encoder.apkModule
        try {
            outputApk.parentFile?.mkdirs()
            if (outputApk.exists()) outputApk.delete()
            module.writeApk(outputApk)
            log("Wrote ${outputApk.name} (${outputApk.length()} bytes)")
        } finally {
            runCatching { module.close() }
        }
    }

    private fun prepareFramework(module: ApkModule): Int {
        val manifest = module.androidManifest
        val requested = manifest?.targetSdkVersion ?: manifest?.minSdkVersion
            ?: runCatching { module.androidFrameworkVersion }.getOrNull()
        val framework = DexVersions.frameworkApi(requested)
        if (requested != null && requested != framework) {
            log("Target API $requested has no bundled framework; loading android-$framework")
        }
        runCatching { module.initializeAndroidFramework(framework) }
            .onFailure { log("Framework note: ${it.message}") }
        return requested ?: framework
    }

    private fun logger(write: (String) -> Unit = log, checkCancelled: () -> Unit = {}) = object : APKLogger {
        override fun logMessage(msg: String) = write(msg)
        override fun logError(msg: String?, tr: Throwable?) {
            write(listOfNotNull(msg, tr?.message).joinToString(": "))
        }
        override fun logVerbose(msg: String) = checkCancelled()
    }
}

internal fun readStoredDexVersion(projectDir: File): Int? {
    val file = File(projectDir, "apkeditor.json")
    if (!file.isFile) return null
    val value = runCatching { JSONObject(file.readText()).optInt("dexVersion", -1) }.getOrDefault(-1)
    return value.takeIf { it > 0 }
}

internal fun writeProjectMeta(projectDir: File, extra: JSONObject) {
    val file = File(projectDir, "apkeditor.json")
    val base = if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() } else JSONObject()
    for (key in extra.keys()) base.put(key, extra.get(key))
    file.writeText(base.toString(2))
}

internal fun stripSignatureFiles(root: File) {
    val meta = File(root, "META-INF")
    if (!meta.isDirectory) return
    meta.listFiles()?.forEach { file ->
        val name = file.name.uppercase()
        if (name == "MANIFEST.MF" || name.endsWith(".SF") || name.endsWith(".RSA") ||
            name.endsWith(".DSA") || name.endsWith(".EC")
        ) {
            file.delete()
        }
    }
}
