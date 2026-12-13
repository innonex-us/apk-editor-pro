package com.apkeditor.engine

import com.reandroid.app.AndroidManifest
import com.reandroid.apk.ApkModule
import com.reandroid.archive.FileInputSource
import com.reandroid.arsc.chunk.xml.ResXmlElement
import java.io.File
import java.util.zip.ZipEntry

private const val ID_ALLOW_BACKUP = 0x01010280

object QuickPatcher {
    fun apply(input: File, output: File, edit: QuickEdit, log: (String) -> Unit = {}) {
        val module = ApkModule.loadApkFile(input)
        try {
            module.setAPKLogger(object : com.reandroid.apk.APKLogger {
                override fun logMessage(msg: String) = log(msg)
                override fun logError(msg: String?, tr: Throwable?) = log(listOfNotNull(msg, tr?.message).joinToString(": "))
                override fun logVerbose(msg: String) = Unit
            })
            runCatching { module.initializeAndroidFramework(module.androidFrameworkVersion) }
            val manifest = module.androidManifest ?: error("This package has no AndroidManifest.xml")
            edit.versionName?.let { manifest.versionName = it }
            edit.versionCode?.let { manifest.versionCode = it }
            edit.minSdk?.let { manifest.setMinSdkVersion(it) }
            edit.targetSdk?.let { manifest.setTargetSdkVersion(it) }
            edit.label?.let { manifest.setApplicationLabel(it) }
            if (edit.debuggable != null || edit.allowBackup != null || edit.extractNativeLibs != null) {
                manifest.orCreateApplicationElement
            }
            edit.debuggable?.let { manifest.setDebuggable(it) }
            edit.extractNativeLibs?.let { manifest.setExtractNativeLibs(it) }
            edit.allowBackup?.let { setAllowBackup(manifest.orCreateApplicationElement, it) }
            edit.addPermissions.forEach { name ->
                if (name.isNotBlank()) manifest.addUsesPermission(name.trim())
            }
            if (edit.removePermissions.isNotEmpty() || edit.removeActivityNameContains.isNotEmpty()) {
                removeMatching(manifest, edit)
            }
            edit.packageName?.takeIf { it.isNotBlank() && it != manifest.packageName }?.let { name ->
                module.setPackageName(name.trim())
                log("Package attribute set to $name. Smali types are updated only by a full project rebuild.")
            }
            edit.iconFile?.let { icon ->
                require(icon.isFile) { "The replacement icon is missing." }
                val replaced = replaceIconEntries(module, icon)
                require(replaced > 0) { "This APK has no directly referenced PNG launcher icons." }
                log("Replaced $replaced icon file(s).")
            }
            output.parentFile?.mkdirs()
            if (output.exists()) output.delete()
            module.writeApk(output)
        } finally {
            module.close()
        }
    }

    private fun setAllowBackup(application: ResXmlElement, value: Boolean) {
        val attr = application.getOrCreateAndroidAttribute("allowBackup", ID_ALLOW_BACKUP)
        attr.setValueAsBoolean(value)
    }

    private fun removeMatching(manifest: com.reandroid.arsc.chunk.xml.AndroidManifestBlock, edit: QuickEdit) {
        val removePerms = edit.removePermissions.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val needles = edit.removeActivityNameContains.map { it.trim() }.filter { it.isNotEmpty() }
        manifest.manifestElement?.removeElementsIf { element ->
            val name = element.searchAttributeByResourceId(AndroidManifest.ID_name)?.valueAsString.orEmpty()
            element.equalsName(AndroidManifest.TAG_uses_permission) && name in removePerms
        }
        if (needles.isEmpty()) return
        manifest.applicationElement?.removeElementsIf { element ->
            val name = element.searchAttributeByResourceId(AndroidManifest.ID_name)?.valueAsString.orEmpty()
            (element.equalsName(AndroidManifest.TAG_activity) || element.equalsName(AndroidManifest.TAG_activity_alias)) &&
                needles.any { name.contains(it, ignoreCase = true) }
        }
    }

    private fun replaceIconEntries(module: ApkModule, icon: File): Int {
        val manifest = module.androidManifest
        val paths = listOf(manifest.iconResourceId, manifest.roundIconResourceId)
            .filter { it != 0 }.distinct()
            .flatMap { module.listResFiles(it, null) }
            .map { it.filePath }
            .filter { it.endsWith(".png", ignoreCase = true) && !it.endsWith(".9.png", ignoreCase = true) }
            .toSet()
        val sources = module.inputSources.filter { it.alias in paths }.toList()
        for (source in sources) {
            val replacement = FileInputSource(icon, source.alias)
            replacement.method = source.method
            module.add(replacement)
        }
        return sources.size
    }
}

object PackageRenamer {
    fun rename(projectDir: File, newPackage: String, log: (String) -> Unit = {}) {
        val manifestFile = File(projectDir, "AndroidManifest.xml")
        if (!manifestFile.isFile) error("AndroidManifest.xml is missing from the project.")
        val xml = manifestFile.readText()
        val old = readPackageName(xml) ?: error("The manifest has no package attribute.")
        val target = newPackage.trim()
        if (!target.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+"))) {
            error("Package name must look like com.example.app")
        }
        if (old == target) return
        log("Renaming $old to $target")
        manifestFile.writeText(rewriteManifestPackage(xml, old, target))
        val oldType = "L" + old.replace('.', '/')
        val newType = "L" + target.replace('.', '/')
        projectDir.walkTopDown()
            .filter { it.isFile && (it.extension == "smali" || it.extension == "xml" || it.extension == "json") }
            .forEach { file ->
                val text = file.readText()
                if (oldType !in text && old !in text) return@forEach
                file.writeText(text.replace(oldType, newType).replace(old, target))
            }
        projectDir.listFiles().orEmpty()
            .filter { it.isDirectory && (it.name == "smali" || it.name.startsWith("smali_")) }
            .forEach { dir -> moveTree(File(dir, old.replace('.', '/')), File(dir, target.replace('.', '/'))) }
        log("Package references updated. Rebuild and sign before installing the clone.")
    }

    private fun moveTree(from: File, to: File) {
        if (!from.exists()) return
        to.parentFile?.mkdirs()
        from.copyRecursively(to, overwrite = true)
        from.deleteRecursively()
    }
}

fun readPackageName(xml: String): String? =
    Regex("""package\s*=\s*"([^"]+)"""").find(xml)?.groupValues?.get(1)

fun readApiLevel(manifest: File): Int {
    if (!manifest.isFile) return 34
    val xml = manifest.readText()
    val target = Regex("""android:targetSdkVersion\s*=\s*"(\d+)"""").find(xml)?.groupValues?.get(1)?.toIntOrNull()
    val min = Regex("""android:minSdkVersion\s*=\s*"(\d+)"""").find(xml)?.groupValues?.get(1)?.toIntOrNull()
    return (target ?: min ?: 34).coerceAtLeast(1)
}

private fun rewriteManifestPackage(xml: String, old: String, newPackage: String): String {
    var text = xml.replaceFirst(Regex("""package\s*=\s*"[^"]+""""), """package="$newPackage"""")
    text = text.replace("$old.", "$newPackage.")
    text = text.replace("\"$old\"", "\"$newPackage\"")
    return text
}

object ValueDocuments {
    data class Row(val name: String, val value: String, val file: String)

    fun strings(projectDir: File): Map<String, List<Row>> = collect(projectDir, "strings.xml", "string")
    fun colors(projectDir: File): List<Row> = collect(projectDir, "colors.xml", "color").values.flatten()
    fun dimens(projectDir: File): List<Row> = collect(projectDir, "dimens.xml", "dimen").values.flatten()

    fun writeValue(file: File, tag: String, name: String, value: String) {
        val text = if (file.isFile) file.readText() else """<?xml version="1.0" encoding="utf-8"?>${"\n"}<resources></resources>"""
        val pattern = Regex("""<$tag\s+name\s*=\s*"${Regex.escape(name)}"\s*>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
        val encoded = xmlEscape(value)
        val updated = if (pattern.containsMatchIn(text)) {
            pattern.replace(text) { """<$tag name="$name">${encoded}</$tag>""" }
        } else {
            text.replace("</resources>", """    <$tag name="$name">$encoded</$tag>${"\n"}</resources>""")
        }
        file.parentFile?.mkdirs()
        file.writeText(updated)
    }

    fun addLocale(projectDir: File, locale: String) {
        val clean = locale.trim().removePrefix("values-")
        if (!clean.matches(Regex("[a-zA-Z]{2,3}(-[a-zA-Z0-9]+)*"))) error("Locale should look like fr or zh-rCN")
        val values = findValuesDirs(projectDir).firstOrNull { it.name == "values" }
            ?: File(projectDir, "resources/package_1/res/values")
        val dest = File(values.parentFile, "values-$clean/strings.xml")
        if (!dest.exists()) {
            dest.parentFile?.mkdirs()
            dest.writeText("""<?xml version="1.0" encoding="utf-8"?>${"\n"}<resources></resources>${"\n"}""")
        }
    }

    private fun collect(projectDir: File, fileName: String, tag: String): Map<String, List<Row>> {
        val grouped = linkedMapOf<String, MutableList<Row>>()
        projectDir.walkTopDown()
            .filter { it.isFile && it.name == fileName && it.parentFile?.name?.startsWith("values") == true }
            .forEach { file ->
                val locale = file.parentFile?.name ?: "values"
                val pattern = Regex("""<$tag\s+name\s*=\s*"([^"]+)"\s*>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
                pattern.findAll(file.readText()).forEach { match ->
                    val row = Row(match.groupValues[1], xmlUnescape(match.groupValues[2].trim()), file.absolutePath)
                    grouped.getOrPut(locale) { mutableListOf() }.add(row)
                }
            }
        return grouped
    }

    private fun findValuesDirs(projectDir: File): List<File> =
        projectDir.walkTopDown().filter { it.isDirectory && it.name == "values" }.toList()
}

fun xmlEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")

fun xmlUnescape(value: String): String = value
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&amp;", "&")

object ManifestFiles {
    fun read(projectDir: File): String = File(projectDir, "AndroidManifest.xml").readText()

    fun components(xml: String): Map<String, List<String>> {
        val tags = listOf("activity", "activity-alias", "service", "receiver", "provider")
        return tags.associateWith { tag ->
            Regex("""<$tag\b[^>]*android:name\s*=\s*"([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        }
    }

    fun permissions(xml: String): List<String> =
        Regex("""<uses-permission\b[^>]*android:name\s*=\s*"([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()

    fun setPermission(xml: String, name: String, present: Boolean): String {
        val current = permissions(xml)
        if (present && name !in current) {
            return xml.replace("</manifest>", """    <uses-permission android:name="$name"/>${"\n"}</manifest>""")
        }
        if (!present) {
            return xml.replace(Regex("""\s*<uses-permission\b[^>]*android:name\s*=\s*"${Regex.escape(name)}"[^>]*/>"""), "")
        }
        return xml
    }

    fun upsertComponent(xml: String, tag: String, name: String): String {
        if (name.isBlank()) return xml
        val exists = Regex("""<$tag\b[^>]*android:name\s*=\s*"${Regex.escape(name)}"""").containsMatchIn(xml)
        if (exists) return xml
        val block = """        <$tag android:name="$name" android:exported="false"/>${"\n"}"""
        return if (xml.contains("</application>")) {
            xml.replace("</application>", block + "    </application>")
        } else xml
    }

    fun removeComponent(xml: String, tag: String, name: String): String =
        xml.replace(
            Regex("""\s*<$tag\b[^>]*android:name\s*=\s*"${Regex.escape(name)}"[^>]*/>"""),
            "",
        )
}

object Snapshots {
    fun list(projectDir: File): List<File> {
        val dir = File(projectDir, "snapshots")
        return dir.listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.name }
    }

    fun take(projectDir: File, note: String): File {
        val dest = File(projectDir, "snapshots/${System.currentTimeMillis()}")
        dest.mkdirs()
        copyFiltered(projectDir, dest)
        File(dest, "snapshot-note.txt").writeText(note.ifBlank { "Snapshot" })
        return dest
    }

    fun restore(projectDir: File, snapshot: File) {
        val keep = File(projectDir, "snapshots")
        projectDir.listFiles()?.forEach { if (it.absolutePath != keep.absolutePath && it.name != ManifestRecovery.DIRECTORY) it.deleteRecursively() }
        copyFiltered(snapshot, projectDir)
    }

    private fun copyFiltered(from: File, to: File) {
        from.walkTopDown().forEach { file ->
            val rel = file.relativeTo(from).path
            if (rel == "" || rel == "snapshots" || rel.startsWith("snapshots/") || rel.startsWith("build-dex") || rel.substringBefore(File.separatorChar) == ManifestRecovery.DIRECTORY) return@forEach
            val dest = File(to, rel)
            if (file.isDirectory) dest.mkdirs() else {
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
        }
    }
}

object PatchEngine {
    fun apply(projectDir: File, recipe: PatchRecipe): Int {
        val regex = if (recipe.regex) Regex(recipe.find) else null
        var files = 0
        projectDir.walkTopDown()
            .filter { it.isFile && !it.path.contains("${File.separator}snapshots${File.separator}") && glob(it, recipe.glob) }
            .forEach { file ->
                val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
                val updated = if (regex != null) regex.replace(text, recipe.replace) else text.replace(recipe.find, recipe.replace)
                if (updated != text) {
                    file.writeText(updated)
                    files++
                }
            }
        return files
    }

    private fun glob(file: File, pattern: String): Boolean {
        val glob = pattern.ifBlank { "*" }
        if (glob == "*" || glob == "*.*") return true
        val suffix = glob.removePrefix("*")
        return file.name.endsWith(suffix.removePrefix(".")) || file.name.endsWith(suffix)
    }
}

object DexSearch {
    fun search(projectDir: File, query: String, regex: Boolean, declarationsOnly: Boolean): List<SmaliHit> {
        if (query.isBlank()) return emptyList()
        val pattern = if (regex) Regex(query) else null
        val hits = ArrayList<SmaliHit>()
        projectDir.walkTopDown()
            .filter { it.isFile && it.extension == "smali" && "snapshots" !in it.path }
            .forEach { file ->
                file.useLines { lines ->
                    lines.forEachIndexed { index, line ->
                        if (hits.size >= 400) return@forEach
                        val trimmed = line.trim()
                        if (declarationsOnly && !trimmed.startsWith(".class") && !trimmed.startsWith(".method") && !trimmed.startsWith(".field")) {
                            return@forEachIndexed
                        }
                        val match = if (pattern != null) pattern.containsMatchIn(line) else line.contains(query, ignoreCase = true)
                        if (match) {
                            hits += SmaliHit(file.absolutePath, index + 1, trimmed.take(180))
                        }
                    }
                }
            }
        return hits
    }
}

object PseudoJava {
    fun render(smali: String): String {
        val out = StringBuilder()
        out.append("// Simplified read-only view. It is a reading aid, not a javac round-trip.\n\n")
        var className = "Unknown"
        smali.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith(".class") -> {
                    className = line.substringAfterLast(' ').removePrefix("L").removeSuffix(";").replace('/', '.')
                    val kind = when {
                        " interface " in " $line " -> "interface"
                        " enum " in " $line " -> "enum"
                        else -> "class"
                    }
                    out.append("$kind $className {\n")
                }
                line.startsWith(".super") -> out.append("  // extends ${typeName(line.substringAfter(' '))}\n")
                line.startsWith(".field") -> out.append("  // field ${line.substringAfterLast(' ')}\n")
                line.startsWith(".method") -> out.append("\n  ${methodSignature(line)} {\n")
                line.startsWith(".end method") -> out.append("  }\n")
                line.startsWith("const-string") -> out.append("    // ${line.substringAfter(", ").trim()}\n")
                line.startsWith("invoke-") -> out.append("    // $line\n")
                line.startsWith("return") -> out.append("    // $line\n")
                line.startsWith("if-") -> out.append("    // $line\n")
                line.startsWith("new-instance") -> out.append("    // $line\n")
                line.startsWith("iget") || line.startsWith("iput") || line.startsWith("sget") || line.startsWith("sput") ->
                    out.append("    // $line\n")
            }
        }
        if (!out.contains("class ")) out.append("class $className {\n")
        out.append("}\n")
        return out.toString()
    }

    private fun methodSignature(line: String): String {
        val sig = line.substringAfterLast(' ')
        val name = sig.substringBefore('(')
        return "void $name(...)"
    }

    private fun typeName(type: String): String =
        type.removePrefix("L").removeSuffix(";").replace('/', '.')
}

object ResourceMap {
    fun obfuscatedCount(projectDir: File): Int {
        var count = 0
        projectDir.walkTopDown()
            .filter { it.isDirectory && it.parentFile?.name == "res" }
            .forEach { typeDir ->
                typeDir.listFiles().orEmpty().forEach { file ->
                    val name = file.nameWithoutExtension
                    if (name.length in 1..2 && name.all { it.isLetterOrDigit() }) count++
                }
            }
        return count
    }

    fun applyMapping(projectDir: File, mapping: File): Int {
        var renamed = 0
        mapping.readLines().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) return@forEach
            val from = parts[0]
            val to = parts[1]
            projectDir.walkTopDown().filter { it.isFile }.forEach { file ->
                if (file.nameWithoutExtension == from.substringAfterLast('/')) {
                    val dest = File(file.parentFile, to.substringAfterLast('/') + if ('.' in to) "" else ".${file.extension}")
                    if (dest.name != file.name) {
                        file.copyTo(dest, overwrite = true)
                        file.delete()
                        renamed++
                    }
                }
                if (file.extension == "xml" || file.extension == "smali") {
                    val text = file.readText()
                    if (from in text) file.writeText(text.replace(from, to))
                }
            }
        }
        return renamed
    }
}
