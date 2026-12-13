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
) : DexDecoder {
    override fun decodeDex(source: DexFileInputSource, mainDirectory: File) {
        val name = source.alias.substringAfterLast('/')
        val tmp = File.createTempFile("dex-", ".dex")
        try {
            source.write(tmp)
            val outDir = File(mainDirectory, smaliDirForDex(name))
            outDir.mkdirs()
            val ok = SmaliPipeline.disassemble(tmp, outDir, apiLevel)
            if (!ok) error("baksmali returned false for $name")
            log("Disassembled $name into ${outDir.name}")
        } catch (t: Throwable) {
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
            if (!SmaliPipeline.assemble(files, out, apiLevel)) {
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
        val options = BaksmaliOptions().apply {
            this.apiLevel = apiLevel
            debugInfo = true
            localsDirective = true
        }
        val file = DexFileFactory.loadDexFile(dex, Opcodes.forApi(apiLevel))
        return Baksmali.disassembleDexFile(file, outDir, 1, options)
    }

    fun assemble(smaliFiles: List<String>, outDex: File, apiLevel: Int): Boolean {
        outDex.parentFile?.mkdirs()
        if (outDex.exists()) outDex.delete()
        val options = SmaliOptions().apply {
            this.apiLevel = apiLevel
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
