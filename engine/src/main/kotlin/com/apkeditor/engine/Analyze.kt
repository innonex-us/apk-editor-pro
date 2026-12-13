package com.apkeditor.engine

import com.reandroid.apk.ApkBundle
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import java.io.File
import java.util.zip.ZipFile

object Analyzer {
    private val dangerous = mapOf(
        "android.permission.READ_SMS" to 18,
        "android.permission.SEND_SMS" to 16,
        "android.permission.RECEIVE_SMS" to 14,
        "android.permission.READ_CONTACTS" to 12,
        "android.permission.WRITE_CONTACTS" to 10,
        "android.permission.ACCESS_FINE_LOCATION" to 12,
        "android.permission.ACCESS_BACKGROUND_LOCATION" to 14,
        "android.permission.RECORD_AUDIO" to 14,
        "android.permission.CAMERA" to 10,
        "android.permission.READ_CALL_LOG" to 12,
        "android.permission.WRITE_CALL_LOG" to 10,
        "android.permission.CALL_PHONE" to 10,
        "android.permission.READ_EXTERNAL_STORAGE" to 6,
        "android.permission.WRITE_EXTERNAL_STORAGE" to 6,
        "android.permission.MANAGE_EXTERNAL_STORAGE" to 14,
        "android.permission.READ_PHONE_STATE" to 8,
        "android.permission.SYSTEM_ALERT_WINDOW" to 10,
        "android.permission.REQUEST_INSTALL_PACKAGES" to 8,
        "android.permission.QUERY_ALL_PACKAGES" to 6,
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to 16,
        "android.permission.PACKAGE_USAGE_STATS" to 8,
        "android.permission.READ_LOGS" to 6,
    )

    private val trackers = listOf(
        "com.google.android.gms.ads" to "Google Ads",
        "com.google.android.gms.measurement" to "Google Analytics",
        "com.google.firebase.analytics" to "Firebase Analytics",
        "com.google.firebase.crashlytics" to "Crashlytics",
        "com.facebook.ads" to "Facebook Ads",
        "com.facebook.appevents" to "Facebook App Events",
        "com.appsflyer" to "AppsFlyer",
        "com.adjust.sdk" to "Adjust",
        "io.branch" to "Branch",
        "com.onesignal" to "OneSignal",
        "com.mixpanel" to "Mixpanel",
        "com.amplitude" to "Amplitude",
        "com.applovin" to "AppLovin",
        "com.unity3d.ads" to "Unity Ads",
        "com.ironsource" to "ironSource",
        "com.vungle" to "Vungle",
        "com.inmobi" to "InMobi",
        "com.chartboost" to "Chartboost",
        "com.startapp" to "StartApp",
        "com.flurry" to "Flurry",
        "io.sentry" to "Sentry",
        "com.bugsnag" to "Bugsnag",
        "com.kochava" to "Kochava",
        "com.tapjoy" to "Tapjoy",
    )

    fun analyze(apk: File): ApkReport {
        val module = ApkModule.loadApkFile(apk)
        try {
            runCatching { module.initializeAndroidFramework(module.androidFrameworkVersion) }
            val manifest = module.androidManifest
            val permissions = manifest?.usesPermissions.orEmpty().distinct().map { name ->
                val weight = dangerous[name] ?: 0
                val level = when {
                    weight >= 14 -> "high"
                    weight >= 8 -> "medium"
                    weight > 0 -> "low"
                    else -> "normal"
                }
                PermissionNote(name, level, weight)
            }
            val activities = names(manifest?.listApplicationElementsByTag("activity"))
            val services = names(manifest?.listApplicationElementsByTag("service"))
            val receivers = names(manifest?.listApplicationElementsByTag("receiver"))
            val providers = names(manifest?.listApplicationElementsByTag("provider"))
            val verification = runCatching { ApkSigning.verify(apk) }
            val result = verification.getOrNull()
            val schemes = buildList {
                if (result?.isVerifiedUsingV1Scheme == true) add("v1")
                if (result?.isVerifiedUsingV2Scheme == true) add("v2")
                if (result?.isVerifiedUsingV3Scheme == true) add("v3")
                if (result?.isVerifiedUsingV31Scheme == true) add("v3.1")
                if (result?.isVerifiedUsingV4Scheme == true) add("v4")
            }
            val certs = result?.signerCertificates.orEmpty()
            val blob = scanBlob(apk)
            val foundTrackers = trackers.filter { (prefix, _) -> prefix in blob }.map { it.second }.distinct()
            val secrets = findSecrets(apk, blob)
            val urls = Regex("""https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]{8,120}""")
                .findAll(blob).map { it.value.trimEnd('.', ',', ')') }.distinct().take(40).toList()
            val abis = abiNotes(apk)
            val score = permissions.sumOf { it.weight }.coerceAtMost(100)
            return ApkReport(
                path = apk.absolutePath,
                packageName = manifest?.packageName,
                versionName = manifest?.versionName,
                versionCode = manifest?.versionCode,
                minSdk = manifest?.minSdkVersion,
                targetSdk = manifest?.targetSdkVersion,
                label = manifest?.applicationLabelString,
                debuggable = manifest?.isDebuggable == true,
                allowBackup = readBoolAttr(manifest?.applicationElement, ID_ALLOW_BACKUP),
                extractNativeLibs = manifest?.isExtractNativeLibs,
                permissions = permissions,
                activities = activities,
                services = services,
                receivers = receivers,
                providers = providers,
                abis = abis,
                schemes = schemes,
                verified = result?.isVerified == true,
                certSha256 = certs.map { Keystores.sha256(it) },
                certSubjects = certs.map { it.subjectX500Principal.name },
                verifyErrors = result?.allErrors?.map { it.toString() }.orEmpty(),
                fileCount = module.inputSources.size,
                sizeBytes = apk.length(),
                riskScore = score,
                trackers = foundTrackers,
                secrets = secrets,
                network = NetworkSurface(
                    usesCleartext = readBoolAttr(manifest?.applicationElement, 0x010104ec),
                    networkSecurityConfig = manifest?.applicationElement
                        ?.searchAttributeByResourceId(0x01010527)?.valueAsString,
                    urls = urls,
                ),
                obfuscatedResourceNames = 0,
            )
        } finally {
            module.close()
        }
    }

    private fun names(elements: List<ResXmlElement>?): List<String> =
        elements.orEmpty().mapNotNull { it.searchAttributeByResourceId(0x01010003)?.valueAsString }

    private fun readBoolAttr(element: ResXmlElement?, id: Int): Boolean? {
        val attr = element?.searchAttributeByResourceId(id) ?: return null
        return runCatching { attr.valueAsBoolean }.getOrNull()
    }

    private fun abiNotes(apk: File): List<AbiNote> {
        val grouped = linkedMapOf<String, Pair<Int, Long>>()
        ZipFile(apk).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                if (!entry.name.startsWith("lib/") || entry.isDirectory) return@forEach
                val abi = entry.name.split('/').getOrNull(1) ?: return@forEach
                val current = grouped[abi] ?: (0 to 0L)
                grouped[abi] = (current.first + 1) to (current.second + entry.size)
            }
        }
        return grouped.map { AbiNote(it.key, it.value.first, it.value.second) }
    }

    private fun scanBlob(apk: File): String {
        val sb = StringBuilder()
        ZipFile(apk).use { zip ->
            zip.entries().asSequence().take(400).forEach { entry ->
                if (entry.isDirectory || entry.size > 2_000_000) return@forEach
                val lower = entry.name.lowercase()
                val interesting = lower.endsWith(".dex") || lower.endsWith(".xml") || lower.endsWith(".json") ||
                    lower.endsWith(".txt") || lower.endsWith(".properties") || lower == "androidmanifest.xml"
                if (!interesting) return@forEach
                zip.getInputStream(entry).buffered().use { input -> appendAscii(input, sb) }
                if (sb.length > 1_500_000) return@use
            }
        }
        return sb.toString()
    }

    private fun appendAscii(input: java.io.InputStream, sb: StringBuilder) {
        val buf = ByteArray(8192)
        val cur = StringBuilder()
        while (sb.length < 1_500_000) {
            val n = input.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val c = buf[i].toInt() and 0xff
                if (c in 32..126) cur.append(c.toChar()) else if (cur.length >= 8) {
                    sb.append(cur).append('\n')
                    cur.clear()
                } else cur.clear()
            }
        }
        if (cur.length >= 8 && sb.length < 1_500_000) sb.append(cur).append('\n')
    }

    private fun findSecrets(apk: File, blob: String): List<SecretHit> {
        val rules = listOf(
            "Google API key" to Regex("""AIza[0-9A-Za-z_\-]{35}"""),
            "AWS access key" to Regex("""AKIA[0-9A-Z]{16}"""),
            "Private key" to Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
            "Stripe live key" to Regex("""sk_live_[0-9a-zA-Z]{16,}"""),
            "Slack token" to Regex("""xox[baprs]-[0-9A-Za-z-]{10,}"""),
        )
        val hits = ArrayList<SecretHit>()
        for ((kind, regex) in rules) {
            regex.findAll(blob).take(8).forEach { match ->
                hits += SecretHit(kind, mask(match.value), apk.name)
            }
        }
        return hits
    }

    private fun mask(value: String): String {
        if (value.length <= 8) return "••••"
        return value.take(4) + "…" + value.takeLast(4)
    }
}

object ApkCompare {
    fun compare(left: File, right: File, smali: Boolean = false): CompareReport {
        val leftEntries = entries(left)
        val rightEntries = entries(right)
        val onlyLeft = (leftEntries.keys - rightEntries.keys).sorted()
        val onlyRight = (rightEntries.keys - leftEntries.keys).sorted()
        val changed = leftEntries.keys.intersect(rightEntries.keys)
            .filter { leftEntries[it] != rightEntries[it] }
            .sorted()
        val same = leftEntries.keys.intersect(rightEntries.keys).count { leftEntries[it] == rightEntries[it] }
        val lInfo = runCatching { Analyzer.analyze(left) }.getOrNull()
        val rInfo = runCatching { Analyzer.analyze(right) }.getOrNull()
        val diffs = ArrayList<String>()
        fun field(name: String, a: String?, b: String?) {
            if (a != b) diffs += "$name: ${a ?: "—"}  →  ${b ?: "—"}"
        }
        if (lInfo != null && rInfo != null) {
            field("package", lInfo.packageName, rInfo.packageName)
            field("versionName", lInfo.versionName, rInfo.versionName)
            field("versionCode", lInfo.versionCode?.toString(), rInfo.versionCode?.toString())
            field("minSdk", lInfo.minSdk?.toString(), rInfo.minSdk?.toString())
            field("targetSdk", lInfo.targetSdk?.toString(), rInfo.targetSdk?.toString())
            val perm = (lInfo.permissions.map { it.name }.toSet() - rInfo.permissions.map { it.name }.toSet())
            perm.forEach { diffs += "permission only in left: $it" }
            (rInfo.permissions.map { it.name }.toSet() - lInfo.permissions.map { it.name }.toSet())
                .forEach { diffs += "permission only in right: $it" }
        }
        val smaliChanged = if (smali) smaliDiff(left, right) else emptyList()
        return CompareReport(left.name, right.name, onlyLeft, onlyRight, changed, same, diffs, smaliChanged)
    }

    private fun entries(apk: File): Map<String, Long> {
        val map = linkedMapOf<String, Long>()
        ZipFile(apk).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                if (!entry.isDirectory) map[entry.name] = entry.crc
            }
        }
        return map
    }

    private fun smaliDiff(left: File, right: File): List<String> {
        val tmp = java.nio.file.Files.createTempDirectory("apk-diff").toFile()
        return try {
            val lDir = File(tmp, "l")
            val rDir = File(tmp, "r")
            disassembleAll(left, lDir)
            disassembleAll(right, rDir)
            val lFiles = lDir.walkTopDown().filter { it.extension == "smali" }.associate { it.relativeTo(lDir).path to hashFile(it) }
            val rFiles = rDir.walkTopDown().filter { it.extension == "smali" }.associate { it.relativeTo(rDir).path to hashFile(it) }
            ((lFiles.keys + rFiles.keys)).filter { lFiles[it] != rFiles[it] }.sorted().take(200)
        } catch (t: Throwable) {
            listOf("Smali diff stopped: ${t.message}")
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun hashFile(file: File): Int {
        val crc = java.util.zip.CRC32()
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                crc.update(buf, 0, n)
            }
        }
        return crc.value.toInt()
    }

    private fun disassembleAll(apk: File, out: File) {
        ZipFile(apk).use { zip ->
            zip.entries().asSequence().filter { it.name.matches(Regex("classes\\d*\\.dex")) }.forEach { entry ->
                val dex = File(out, entry.name)
                dex.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> dex.outputStream().use { output -> input.copyTo(output) } }
                SmaliPipeline.disassemble(dex, File(out, smaliDirForDex(entry.name)), 35)
                dex.delete()
            }
        }
    }
}

object NativeLibs {
    fun inspect(apk: File): List<NativeLib> {
        val libs = ArrayList<NativeLib>()
        ZipFile(apk).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                .forEach { entry ->
                    val abi = entry.name.split('/').getOrNull(1) ?: "?"
                    val temp = File.createTempFile("elf-", ".so")
                    try {
                        zip.getInputStream(entry).buffered().use { input ->
                            temp.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                        val parsed = java.io.RandomAccessFile(temp, "r").use { Elf.symbols(it) }
                        libs += NativeLib(entry.name, abi, entry.size, parsed.first, parsed.second)
                    } finally {
                        temp.delete()
                    }
                }
        }
        return libs.sortedWith(compareBy({ it.abi }, { it.path }))
    }
}

object Elf {
    fun symbols(bytes: ByteArray): Pair<List<ElfSymbol>, String?> {
        val file = File.createTempFile("elf-", ".bin")
        return try {
            file.writeBytes(bytes)
            java.io.RandomAccessFile(file, "r").use { symbols(it) }
        } finally {
            file.delete()
        }
    }

    fun symbols(raf: java.io.RandomAccessFile): Pair<List<ElfSymbol>, String?> {
        if (raf.length() < 64) return emptyList<ElfSymbol>() to "Not an ELF file"
        val magic = ByteArray(4)
        raf.seek(0)
        raf.readFully(magic)
        if (magic[0] != 0x7f.toByte() || magic[1] != 'E'.code.toByte()) {
            return emptyList<ElfSymbol>() to "Not an ELF file"
        }
        val head = ByteArray(64)
        raf.seek(0)
        raf.readFully(head)
        return symbols(head, raf)
    }

    private fun symbols(bytes: ByteArray, raf: java.io.RandomAccessFile): Pair<List<ElfSymbol>, String?> {
        return try {
            val elf64 = bytes[4].toInt() == 2
            val little = bytes[5].toInt() == 1
            val limit = raf.length()
            fun readAt(at: Long, size: Int): Long {
                if (at < 0 || at >= limit) return 0
                val buf = ByteArray(size)
                raf.seek(at)
                val n = raf.read(buf)
                var value = 0L
                for (i in 0 until size) {
                    val b = (if (i < n) buf[i].toLong() else 0L) and 0xff
                    value = value or (b shl (if (little) 8 * i else 8 * (size - 1 - i)))
                }
                return value
            }
            fun u16(at: Long) = readAt(at, 2).toInt()
            fun u32(at: Long) = readAt(at, 4)
            fun uOff(at: Long) = readAt(at, if (elf64) 8 else 4)
            val shOff = uOff(if (elf64) 40 else 32L)
            val shEnt = u16(if (elf64) 58 else 46L)
            val shNum = u16(if (elf64) 60 else 48L).coerceAtMost(512)
            val shStr = u16(if (elf64) 62 else 50L)
            if (shOff <= 0 || shNum <= 0 || shEnt <= 0) return emptyList<ElfSymbol>() to "No section headers"
            fun cString(at: Long): String {
                if (at < 0 || at >= limit) return ""
                val out = ByteArray(180)
                raf.seek(at)
                val n = raf.read(out)
                var end = 0
                while (end < n && out[end] != 0.toByte()) end++
                return out.copyOf(end).toString(Charsets.UTF_8)
            }
            fun sectionName(index: Int): String {
                val strOff = shOff + shStr.toLong() * shEnt
                val table = uOff(strOff + if (elf64) 24 else 16)
                return cString(table + index)
            }
            var dynsym = -1
            var dynstr = -1
            for (i in 0 until shNum) {
                val off = shOff + i.toLong() * shEnt
                val nameOff = u32(off).toInt()
                val type = u32(off + 4).toInt()
                val name = sectionName(nameOff)
                if (name == ".dynsym" || type == 11) dynsym = i
                if (name == ".dynstr") dynstr = i
            }
            if (dynsym < 0 || dynstr < 0) return emptyList<ElfSymbol>() to "No dynamic symbol table"
            val symBase = shOff + dynsym.toLong() * shEnt
            val strBase = shOff + dynstr.toLong() * shEnt
            val symOff = uOff(symBase + if (elf64) 24 else 16)
            val symSize = uOff(symBase + if (elf64) 32 else 20)
            val ent = if (elf64) 24 else 16
            val strOff = uOff(strBase + if (elf64) 24 else 16)
            val count = (symSize / ent).toInt().coerceAtMost(400)
            val symbols = ArrayList<ElfSymbol>()
            for (i in 0 until count) {
                val at = symOff + i.toLong() * ent
                val nameIndex = u32(at).toInt()
                if (nameIndex <= 0) continue
                val name = cString(strOff + nameIndex)
                if (name.isBlank()) continue
                val info = readAt(at + if (elf64) 4 else 12, 1).toInt() and 0xff
                val bind = when (info shr 4) {
                    1 -> "global"
                    2 -> "weak"
                    else -> "local"
                }
                if (bind != "local") symbols += ElfSymbol(name, bind)
                if (symbols.size >= 80) break
            }
            symbols to null
        } catch (t: Throwable) {
            emptyList<ElfSymbol>() to (t.message ?: "ELF parse failed")
        }
    }
}

object Bundles {
    fun extractBundle(file: File, destDir: File): List<File> {
        destDir.mkdirs()
        val apks = ArrayList<File>()
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList().filter { !it.isDirectory && it.name.endsWith(".apk", true) }
            if (entries.isEmpty() && file.name.endsWith(".apk", true)) return listOf(file)
            entries.forEach { entry ->
                val out = File(destDir, File(entry.name).name)
                zip.getInputStream(entry).use { input -> out.outputStream().use { output -> input.copyTo(output) } }
                apks += out
            }
        }
        if (apks.isEmpty()) error("No APK entries were found in ${file.name}")
        return apks
    }

    fun merge(apks: List<File>, output: File, log: (String) -> Unit = {}) {
        val dir = java.nio.file.Files.createTempDirectory("apk-merge").toFile()
        try {
            apks.forEachIndexed { index, file ->
                file.copyTo(File(dir, "${index}-${file.name}"), overwrite = true)
            }
            val bundle = ApkBundle()
            bundle.loadApkDirectory(dir)
            log("Merging ${apks.size} split packages")
            val merged = bundle.mergeModules(true)
            try {
                output.parentFile?.mkdirs()
                merged.writeApk(output)
            } finally {
                runCatching { merged.close() }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}

private const val ID_ALLOW_BACKUP = 0x01010280
