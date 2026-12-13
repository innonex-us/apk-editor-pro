package com.apkeditor.engine

import com.reandroid.json.JSONObject
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

object ManifestRecovery {
    data class Candidate(val source: String, val packageName: String, val xml: String)

    internal const val DIRECTORY = ".apkeditor"
    private const val MANIFEST = "AndroidManifest.xml"
    private const val ORIGINAL = "original-manifest"
    private const val PREVIOUS = "previous-manifest"
    private const val MAX_BYTES = 4 * 1024 * 1024

    fun current(project: File): String? =
        File(project, MANIFEST).takeIf { it.isFile && it.length() <= MAX_BYTES }?.readText()

    fun hasOriginal(project: File): Boolean = stored(project, ORIGINAL).isFile
    fun hasPrevious(project: File): Boolean = stored(project, PREVIOUS).isFile

    internal fun captureOriginal(project: File) {
        val file = File(project, MANIFEST)
        if (file.isFile && file.length() <= MAX_BYTES) {
            ProjectTextFiles.writeAtomically(stored(project, ORIGINAL), file.readBytes())
        }
    }

    fun original(project: File): Candidate =
        candidate("Original project manifest", stored(project, ORIGINAL))

    fun previous(project: File): Candidate =
        candidate("Manifest before the last recovery", stored(project, PREVIOUS))

    fun fromApk(apk: File): Candidate =
        parse("Manifest from APK", ProjectCodec().decodeManifest(apk))

    fun restore(project: File, reviewed: Candidate, expectedCurrent: String?) = synchronized(ProjectTextFiles) {
        val candidate = parse(reviewed.source, reviewed.xml)
        val file = ProjectTextFiles.resolve(project, MANIFEST)
        val before = current(project)
        check(before == expectedCurrent) { "The manifest changed. Reopen Manifest Recovery and review again." }
        val knownPackage = before?.let { runCatching { parse("Current manifest", it).packageName }.getOrNull() }
            ?: runCatching { JSONObject(File(project, "apkeditor.json").readText()).optString("packageName") }
                .getOrNull()?.ifBlank { null }
        require(knownPackage == null || knownPackage == candidate.packageName) {
            "This manifest belongs to ${candidate.packageName}. The project uses $knownPackage."
        }
        if (before == candidate.xml) return@synchronized
        if (file.isFile) {
            require(file.length() <= MAX_BYTES) { "The current manifest is too large to back up." }
            ProjectTextFiles.writeAtomically(stored(project, PREVIOUS), file.readBytes())
        }
        ProjectTextFiles.writeAtomically(file, candidate.xml.toByteArray())
    }

    private fun stored(project: File, name: String) = File(project, "$DIRECTORY/$name")

    private fun candidate(source: String, file: File): Candidate {
        require(file.isFile && file.length() <= MAX_BYTES) { "No readable manifest is available from this source." }
        return parse(source, file.readText())
    }

    private fun parse(source: String, xml: String): Candidate {
        require(xml.length <= MAX_BYTES && !xml.contains("<!DOCTYPE")) { "Unsupported manifest XML." }
        val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        parser.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        val root = parser.parse(InputSource(StringReader(xml))).documentElement
        require(root.tagName == "manifest") { "The selected file has no Android manifest." }
        return Candidate(source, root.getAttribute("package").also {
            require(it.isNotBlank()) { "The manifest has no package name." }
        }, xml)
    }
}
