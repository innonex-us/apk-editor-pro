package com.apkeditor.engine

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.VersionMap
import com.reandroid.apk.framework.InternalFrameworks
import java.io.File

/**
 * smali 3.0.10's VersionMap only knows dex versions 035 and 037–041.
 * API levels above 35 map to -1, and DexWriter then throws
 * "dexVersion must be within [0, 999]".
 */
object DexVersions {
    const val DEFAULT_DEX = 39
    const val DEFAULT_API = 28

    data class Target(
        val requestedApi: Int,
        val dexVersion: Int,
        val apiLevel: Int,
        val fallback: Boolean,
    )

    fun readHeader(file: File): Int? {
        if (!file.isFile || file.length() < 8) return null
        val magic = ByteArray(8)
        file.inputStream().use { input ->
            if (input.read(magic) < 8) return null
        }
        if (magic[0] != 'd'.code.toByte() || magic[1] != 'e'.code.toByte() ||
            magic[2] != 'x'.code.toByte() || magic[3] != '\n'.code.toByte()
        ) {
            return null
        }
        val text = String(magic, 4, 3, Charsets.US_ASCII)
        return text.toIntOrNull()?.takeIf { supportedDex(it) }
    }

    /** Highest valid classes*.dex header under the project, ignoring rebuilt output. */
    fun highestIn(projectDir: File): Int? {
        if (!projectDir.isDirectory) return null
        var best: Int? = null
        projectDir.walkTopDown()
            .onEnter { dir -> dir.name != "build-dex" && dir.name != "snapshots" }
            .filter { it.isFile && it.name.matches(Regex("classes\\d*\\.dex")) }
            .forEach { file ->
                val version = readHeader(file) ?: return@forEach
                if (best == null || version > best!!) best = version
            }
        return best
    }

    fun resolve(requestedApi: Int, originalDex: Int?): Target {
        val fromDex = originalDex?.takeIf { supportedDex(it) }
        if (fromDex != null) {
            val opcodes = Opcodes.forDexVersion(fromDex)
            return Target(
                requestedApi = requestedApi,
                dexVersion = fromDex,
                apiLevel = opcodes.api,
                fallback = !supportedApi(requestedApi),
            )
        }
        if (supportedApi(requestedApi)) {
            val dex = VersionMap.mapApiToDexVersion(requestedApi)
            val opcodes = Opcodes.forDexVersion(dex)
            return Target(requestedApi, dex, opcodes.api, fallback = false)
        }
        val maxApi = (1..64).lastOrNull { supportedApi(it) }
        if (maxApi != null) {
            val dex = VersionMap.mapApiToDexVersion(maxApi)
            val opcodes = Opcodes.forDexVersion(dex)
            return Target(requestedApi, dex, opcodes.api, fallback = true)
        }
        val opcodes = Opcodes.forDexVersion(DEFAULT_DEX)
        return Target(requestedApi, DEFAULT_DEX, opcodes.api.takeIf { it > 0 } ?: DEFAULT_API, fallback = true)
    }

    fun fallbackLine(target: Target): String {
        return "Target API ${target.requestedApi} unsupported by bundled smali; building dex as version ${dexLabel(target.dexVersion)}"
    }

    fun dexLabel(version: Int): String = "%03d".format(version)

    /** Latest framework jar ARSCLib actually ships, never an unknown API such as 37. */
    fun frameworkApi(requested: Int?): Int {
        val manager = InternalFrameworks.INSTANCE
        val latest = manager.latestVersion ?: 36
        if (requested == null || requested <= 0) return latest
        return manager.getNearestVersion(requested) ?: latest
    }

    private fun supportedDex(version: Int): Boolean =
        version in 0..999 && VersionMap.mapDexVersionToApi(version) != VersionMap.NO_VERSION

    private fun supportedApi(api: Int): Boolean =
        VersionMap.mapApiToDexVersion(api) != VersionMap.NO_VERSION
}
