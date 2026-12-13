package com.apkeditor.engine

import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import com.reandroid.apk.ApkModuleEncoder
import com.reandroid.apk.DexDecoder
import com.reandroid.apk.DexEncoder
import com.reandroid.apk.DexFileInputSource
import com.reandroid.archive.FileInputSource
import com.reandroid.archive.InputSource
import java.io.File
import java.util.zip.ZipEntry

internal class SmaliDexDecoder(
    private val apiLevel: Int,
    private val log: (String) -> Unit,
    private val checkCancelled: () -> Unit = {},
    private val onDexVersion: (Int) -> Unit = {},
) : DexDecoder {
    override fun decodeDex(source: DexFileInputSource, mainDirectory: File) {
        checkCancelled()
        val name = source.alias.substringAfterLast('/')
        val tmp = File.createTempFile("dex-", ".dex")
        try {
            source.write(tmp)
            checkCancelled()
            DexVersions.readHeader(tmp)?.let(onDexVersion)
            val outDir = File(mainDirectory, smaliDirForDex(name))
            outDir.mkdirs()
            val ok = SmaliPipeline.disassemble(tmp, outDir, apiLevel)
            if (!ok) error("baksmali returned false for $name")
            log("Disassembled $name into ${outDir.name}")
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (t: Exception) {
            checkCancelled()
            log("Could not disassemble $name (${t.message}). Keeping the original dex.")
            val raw = File(mainDirectory, "dex")
            raw.mkdirs()
            source.write(File(raw, name))
        } finally {
            tmp.delete()
        }
    }
}

internal class SmaliDexEncoder(
    private val apiLevel: Int,
    private val originalDexVersion: Int?,
    private val log: (String) -> Unit,
) : DexEncoder {
    override fun buildDexFiles(encoder: ApkModuleEncoder, mainDirectory: File): List<InputSource> {
        val dirs = mainDirectory.listFiles().orEmpty()
            .filter { it.isDirectory && (it.name == "smali" || it.name.startsWith("smali_classes")) }
            .sortedBy { smaliSort(it.name) }
        if (dirs.isEmpty()) return emptyList()
        val built = File(mainDirectory, "build-dex")
        built.mkdirs()
        val results = ArrayList<InputSource>()
        for (dir in dirs) {
            val dexName = dexNameForSmaliDir(dir.name)
            val out = File(built, dexName)
            val files = dir.walkTopDown().filter { it.isFile && it.extension == "smali" }.map { it.absolutePath }.toList()
            if (files.isEmpty()) continue
            log("Assembling ${files.size} smali files into $dexName")
            if (!SmaliPipeline.assemble(files, out, apiLevel, originalDexVersion, log)) {
                throw java.io.IOException("smali assemble failed for ${dir.name}")
            }
            val input = FileInputSource(out, dexName)
            input.method = ZipEntry.STORED
            results.add(input)
        }
        return results
    }
}

object SmaliPipeline {
    fun disassemble(dex: File, outDir: File, apiLevel: Int): Boolean {
        outDir.mkdirs()
        val header = DexVersions.readHeader(dex)
        val opcodes = if (header != null) {
            Opcodes.forDexVersion(header)
        } else {
            Opcodes.forApi(DexVersions.resolve(apiLevel, null).apiLevel)
        }
        val options = BaksmaliOptions().apply {
            this.apiLevel = opcodes.api
            debugInfo = true
            localsDirective = true
        }
        val file = DexFileFactory.loadDexFile(dex, opcodes)
        return Baksmali.disassembleDexFile(file, outDir, 1, options)
    }

    fun assemble(
        smaliFiles: List<String>,
        outDex: File,
        apiLevel: Int,
        originalDexVersion: Int? = null,
        log: (String) -> Unit = {},
    ): Boolean {
        val target = DexVersions.resolve(apiLevel, originalDexVersion)
        if (target.fallback) log(DexVersions.fallbackLine(target))
        return try {
            writeDex(smaliFiles, outDex, target.dexVersion)
        } catch (error: IllegalArgumentException) {
            if (target.dexVersion == DexVersions.DEFAULT_DEX || "dexVersion" !in (error.message ?: "")) throw error
            val fallback = DexVersions.resolve(DexVersions.DEFAULT_API, null)
            log("Target API $apiLevel unsupported by bundled smali; building dex as version ${DexVersions.dexLabel(fallback.dexVersion)}")
            writeDex(smaliFiles, outDex, fallback.dexVersion)
        }
    }

    private fun writeDex(smaliFiles: List<String>, outDex: File, dexVersion: Int): Boolean {
        outDex.parentFile?.mkdirs()
        if (outDex.exists()) outDex.delete()
        val opcodes = Opcodes.forDexVersion(dexVersion)
        val options = SmaliOptions().apply {
            this.apiLevel = opcodes.api
            outputDexFile = outDex.absolutePath
            jobs = 1
            verboseErrors = true
        }
        return Smali.assemble(options, smaliFiles)
    }
}

internal fun smaliDirForDex(dexName: String): String {
    val base = dexName.removeSuffix(".dex")
    return if (base == "classes") "smali" else "smali_$base"
}

internal fun dexNameForSmaliDir(dir: String): String {
    return if (dir == "smali") "classes.dex" else dir.removePrefix("smali_") + ".dex"
}

private fun smaliSort(name: String): Int = when {
    name == "smali" -> 1
    name.startsWith("smali_classes") -> name.removePrefix("smali_classes").toIntOrNull() ?: 50
    else -> 100
}
