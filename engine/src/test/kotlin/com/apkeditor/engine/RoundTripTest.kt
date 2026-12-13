package com.apkeditor.engine

import com.reandroid.apk.ApkModule
import com.reandroid.archive.FileInputSource
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class RoundTripTest {
    @Test
    fun decodeEditRebuildSign() {
        val root = File("build/roundtrip").apply {
            deleteRecursively()
            mkdirs()
        }
        val sample = File(root, "sample.apk")
        createSample(sample)
        val project = File(root, "project")
        val log = ArrayList<String>()
        val codec = ProjectCodec { log += it }
        codec.decode(sample, project)

        val manifest = File(project, "AndroidManifest.xml")
        assertTrue(manifest.isFile, "manifest xml missing\n${log.joinToString("\n")}")
        val smali = project.walkTopDown().firstOrNull { it.name == "Hello.smali" }
        assertTrue(smali != null && smali.isFile, "smali missing\n${project.walkTopDown().map { it.relativeTo(project).path }.joinToString()}")
        manifest.writeText(manifest.readText().replace("1.0", "1.1-edited"))
        smali.writeText(smali.readText().replace("hello-from-smali", "edited-on-device"))
        project.walkTopDown().filter { it.name == "strings.xml" }.forEach { file ->
            if ("Sample" in file.readText()) {
                file.writeText(file.readText().replace(">Sample<", ">Edited Sample<"))
            }
        }

        val unsigned = File(root, "unsigned.apk")
        codec.build(project, unsigned)
        val aligned = File(root, "aligned.apk")
        ZipAligner.align(unsigned, aligned)
        assertAligned(aligned)

        val store = File(root, "test.p12")
        Keystores.generate(store, "android", "testkey", "CN=APK Editor Test", 5)
        val signed = File(root, "signed.apk")
        ApkSigning.sign(aligned, signed, SignRequest(store, "android", "testkey", "android"), 21)

        val result = ApkSigning.verify(signed)
        assertTrue(result.isVerified, "not verified: ${result.allErrors}")
        assertTrue(result.isVerifiedUsingV1Scheme, "v1 missing: ${result.errors}")
        assertTrue(result.isVerifiedUsingV2Scheme, "v2 missing")
        assertTrue(result.isVerifiedUsingV3Scheme, "v3 missing")
        assertAligned(signed)

        ZipFile(signed).use { zip ->
            val dex = zip.getInputStream(zip.getEntry("classes.dex")).use { it.readBytes() }
            assertTrue(
                String(dex, Charsets.ISO_8859_1).contains("edited-on-device"),
                "edited smali string missing from classes.dex",
            )
        }

        val reloaded = ApkModule.loadApkFile(signed)
        try {
            val version = reloaded.androidManifest?.versionName
            assertEquals("1.1-edited", version)
        } finally {
            reloaded.close()
        }

        val report = Analyzer.analyze(signed)
        assertEquals("com.example.sample", report.packageName)
        assertTrue(report.verified)
        assertTrue("v2" in report.schemes && "v3" in report.schemes)
    }

    @Test
    fun packageRenameRewritesSmaliAndManifest() {
        val root = File("build/rename").apply { deleteRecursively(); mkdirs() }
        val sample = File(root, "sample.apk")
        createSample(sample)
        val project = File(root, "project")
        ProjectCodec().decode(sample, project)
        PackageRenamer.rename(project, "com.example.cloned")
        val xml = File(project, "AndroidManifest.xml").readText()
        assertTrue(xml.contains("com.example.cloned"))
        val smali = project.walkTopDown().first { it.extension == "smali" }.readText()
        assertTrue(smali.contains("Lcom/example/cloned/"))
        val unsigned = File(root, "unsigned.apk")
        ProjectCodec().build(project, unsigned)
        val signed = File(root, "signed.apk")
        val store = File(root, "k.p12")
        Keystores.generate(store, "android", "testkey", "CN=APK Editor Test", 2)
        ZipAligner.align(unsigned, File(root, "aligned.apk"))
        ApkSigning.sign(File(root, "aligned.apk"), signed, SignRequest(store, "android", "testkey", "android"), 26)
        val module = ApkModule.loadApkFile(signed)
        try {
            assertEquals("com.example.cloned", module.packageName)
        } finally {
            module.close()
        }
    }

    @Test
    fun restoresManifestFromOriginalPreviousAndSourceApk() {
        val root = File("build/manifest-recovery").apply { deleteRecursively(); mkdirs() }
        val apk = File(root, "sample.apk")
        createSample(apk)
        val project = File(root, "project")
        ProjectCodec().decode(apk, project)
        val manifest = File(project, "AndroidManifest.xml")
        val original = ManifestRecovery.original(project)
        val edited = original.xml.replace("1.0", "1.1")
        manifest.writeText(edited)

        assertFailsWith<IllegalStateException> { ManifestRecovery.restore(project, original, original.xml) }
        val otherPackage = original.copy(xml = original.xml.replace("com.example.sample", "com.example.other"))
        assertFailsWith<IllegalArgumentException> { ManifestRecovery.restore(project, otherPackage, edited) }
        assertEquals(edited, manifest.readText())

        ManifestRecovery.restore(project, original, edited)
        assertEquals(original.xml, manifest.readText())
        ManifestRecovery.restore(project, ManifestRecovery.previous(project), original.xml)
        assertEquals(edited, manifest.readText())

        assertTrue(manifest.delete())
        val fromApk = ManifestRecovery.fromApk(apk)
        ManifestRecovery.restore(project, fromApk, null)
        assertEquals("com.example.sample", fromApk.packageName)
        assertTrue(manifest.readText().contains("android:versionName=\"1.0\""))
    }

    @Test
    fun replacesTheReferencedPngLauncherIcon() {
        val root = File("build/replace-icon").apply { deleteRecursively(); mkdirs() }
        val apk = File(root, "sample.apk")
        createSample(apk)
        val icon = File(root, "launcher.png")
        val image = java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, 0xffff0000.toInt())
        javax.imageio.ImageIO.write(image, "png", icon)
        val output = File(root, "edited.apk")
        QuickPatcher.apply(apk, output, QuickEdit(iconFile = icon))
        ZipFile(output).use { zip ->
            val entry = zip.entries().asSequence().single { it.name.endsWith("/icon.png") }
            assertContentEquals(icon.readBytes(), zip.getInputStream(entry).use { it.readBytes() })
        }
    }

    @Test
    fun cancelledDecodeDoesNotTouchExistingProject() {
        val root = kotlin.io.path.createTempDirectory("cancelled-decode-").toFile()
        try {
            val workspace = File(root, "workspace").apply { mkdirs() }
            val original = File(workspace, "notes.txt").apply { writeText("keep this") }
            assertFailsWith<java.util.concurrent.CancellationException> {
                ProjectCodec().decode(File(root, "unused.apk"), workspace) {
                    throw java.util.concurrent.CancellationException("Stopped")
                }
            }
            assertEquals("keep this", original.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun versionCompare() {
        assertTrue(Versions.isNewer("v1.2.0", "1.0.0"))
        assertTrue(!Versions.isNewer("1.0.0", "1.0.0"))
        assertTrue(!Versions.isNewer("v1.0", "1.0.1"))
    }

    private fun createSample(apk: File) {
        val dir = File(apk.parentFile, "fixture").apply { mkdirs() }
        val smali = File(dir, "Hello.smali")
        smali.writeText(
            """
            .class public Lcom/example/sample/Hello;
            .super Ljava/lang/Object;

            .method public constructor <init>()V
                .registers 1
                invoke-direct {p0}, Ljava/lang/Object;-><init>()V
                return-void
            .end method

            .method public static message()Ljava/lang/String;
                .registers 1
                const-string v0, "hello-from-smali"
                return-object v0
            .end method
            """.trimIndent() + "\n",
        )
        val dex = File(dir, "classes.dex")
        assertTrue(SmaliPipeline.assemble(listOf(smali.absolutePath), dex, 34), "smali assemble failed")

        val res = File(dir, "res/values").apply { mkdirs() }
        File(res, "strings.xml").writeText(
            """<?xml version="1.0" encoding="utf-8"?><resources><string name="app_name">Sample</string></resources>""",
        )
        val drawable = File(dir, "res/drawable").apply { mkdirs() }
        File(drawable, "icon.png").writeBytes(Base64.getDecoder().decode(PNG))
        File(dir, "AndroidManifest.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.example.sample"
                android:versionCode="1"
                android:versionName="1.0">
                <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="34"/>
                <application android:label="@string/app_name" android:icon="@drawable/icon"/>
            </manifest>
            """.trimIndent(),
        )
        val aapt2 = findAapt2()
        val androidJar = findAndroidJar()
        val compiled = File(dir, "compiled.zip")
        val linked = File(dir, "linked.apk")
        run(aapt2, "compile", "--dir", File(dir, "res").absolutePath, "-o", compiled.absolutePath)
        run(
            aapt2, "link", "-o", linked.absolutePath,
            "-I", androidJar.absolutePath,
            "--manifest", File(dir, "AndroidManifest.xml").absolutePath,
            "--min-sdk-version", "21",
            "--target-sdk-version", "34",
            compiled.absolutePath,
        )
        val module = ApkModule.loadApkFile(linked)
        try {
            val dexSource = FileInputSource(dex, "classes.dex")
            dexSource.method = ZipEntry.STORED
            module.add(dexSource)
            module.writeApk(apk)
        } finally {
            module.close()
        }
    }

    private fun run(vararg args: String) {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        val code = process.waitFor()
        if (code != 0) error("${args.first()} failed ($code): $text")
    }

    private fun findAapt2(): String {
        val home = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: "$/home/ubuntu/android-sdk".removePrefix("$")
        val tools = File(home, "build-tools")
        val exe = tools.listFiles().orEmpty().sortedDescending().firstNotNullOfOrNull { File(it, "aapt2").takeIf(File::exists) }
        return exe?.absolutePath ?: error("aapt2 not found under $home")
    }

    private fun findAndroidJar(): File {
        val home = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: "/home/ubuntu/android-sdk"
        val jar = File(home, "platforms").listFiles().orEmpty().sortedDescending()
            .firstNotNullOfOrNull { File(it, "android.jar").takeIf(File::exists) }
        return jar ?: error("android.jar not found under $home")
    }

    private fun assertAligned(apk: File) {
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry("resources.arsc")
            assertTrue(entry != null, "resources.arsc missing")
            assertEquals(ZipEntry.STORED, entry!!.method, "resources.arsc should be stored")
            assertTrue(entry.size > 0, "resources.arsc is empty")
        }
        val bytes = apk.readBytes()
        val name = "resources.arsc".toByteArray()
        var i = 0
        while (i < bytes.size - 30) {
            if (bytes[i] == 0x50.toByte() && bytes[i + 1] == 0x4b.toByte() && bytes[i + 2] == 0x03.toByte() && bytes[i + 3] == 0x04.toByte()) {
                val nameLen = u16(bytes, i + 26)
                val extraLen = u16(bytes, i + 28)
                val start = i + 30
                if (start + nameLen <= bytes.size && bytes.copyOfRange(start, start + nameLen).contentEquals(name)) {
                    val data = start + nameLen + extraLen
                    assertEquals(0, data % 4, "resources.arsc data offset $data is not 4-byte aligned")
                    return
                }
            }
            i++
        }
        error("resources.arsc local header not found")
    }

    private fun u16(bytes: ByteArray, at: Int) = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)

    companion object {
        private const val PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    }
}
