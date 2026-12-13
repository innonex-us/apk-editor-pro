package com.apkeditor.engine

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
object ZipAligner {
    fun align(
        input: File,
        output: File,
        keepAbis: Set<String>? = null,
        recompress: Boolean = true,
    ) {
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()
        ZipFile(input).use { zip ->
            val entries = zip.entries().toList()
                .filter { entry ->
                    val abi = abiOf(entry.name)
                    abi == null || keepAbis == null || abi in keepAbis
                }
                .sortedBy { entry ->
                    when (entry.name) {
                        "AndroidManifest.xml" -> 0
                        "resources.arsc" -> 1
                        else -> 2
                    }
                }
            RandomAccessFile(output, "rw").use { raf ->
                val central = ArrayList<ByteArray>()
                for (entry in entries) {
                    val nameBytes = entry.name.toByteArray(Charsets.UTF_8)
                    val raw = zip.getInputStream(entry).use { it.readBytes() }
                    val forceStored = entry.name == "resources.arsc" ||
                        (entry.name.endsWith(".so") && entry.method == ZipEntry.STORED) ||
                        entry.method == ZipEntry.STORED && !recompress
                    val stored = forceStored || entry.method == ZipEntry.STORED
                    val payload = if (stored) raw else deflate(raw)
                    val crc = CRC32().apply { update(raw) }.value.toInt()
                    val alignTo = when {
                        !stored -> 1
                        entry.name.endsWith(".so") -> 4096
                        else -> 4
                    }
                    val offset = raf.filePointer.toInt()
                    val base = 30 + nameBytes.size
                    val extra = if (alignTo > 1) alignmentExtra(offset + base, alignTo) else ByteArray(0)
                    writeLocal(raf, nameBytes, extra, stored, crc, payload.size, raw.size)
                    raf.write(payload)
                    central += centralRecord(nameBytes, extra, stored, crc, payload.size, raw.size, offset)
                }
                val cdOffset = raf.filePointer
                var cdSize = 0
                for (record in central) {
                    raf.write(record)
                    cdSize += record.size
                }
                writeEocd(raf, central.size, cdSize, cdOffset.toInt())
            }
        }
    }

    private fun abiOf(name: String): String? {
        if (!name.startsWith("lib/")) return null
        val parts = name.split('/')
        return if (parts.size >= 3) parts[1] else null
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        deflater.setInput(raw)
        deflater.finish()
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun writeLocal(
        raf: RandomAccessFile,
        name: ByteArray,
        extra: ByteArray,
        stored: Boolean,
        crc: Int,
        compSize: Int,
        uncompSize: Int,
    ) {
        val out = ByteArray(30 + name.size + extra.size)
        var p = 0
        p = putInt(out, p, 0x04034b50)
        p = putShort(out, p, if (stored) 10 else 20)
        p = putShort(out, p, 0x800)
        p = putShort(out, p, if (stored) 0 else 8)
        p = putShort(out, p, 0)
        p = putShort(out, p, 0x21)
        p = putInt(out, p, crc)
        p = putInt(out, p, compSize)
        p = putInt(out, p, uncompSize)
        p = putShort(out, p, name.size)
        p = putShort(out, p, extra.size)
        name.copyInto(out, p)
        extra.copyInto(out, p + name.size)
        raf.write(out)
    }

    private fun centralRecord(
        name: ByteArray,
        extra: ByteArray,
        stored: Boolean,
        crc: Int,
        compSize: Int,
        uncompSize: Int,
        offset: Int,
    ): ByteArray {
        val out = ByteArray(46 + name.size + extra.size)
        var p = 0
        p = putInt(out, p, 0x02014b50)
        p = putShort(out, p, 20)
        p = putShort(out, p, if (stored) 10 else 20)
        p = putShort(out, p, 0x800)
        p = putShort(out, p, if (stored) 0 else 8)
        p = putShort(out, p, 0)
        p = putShort(out, p, 0x21)
        p = putInt(out, p, crc)
        p = putInt(out, p, compSize)
        p = putInt(out, p, uncompSize)
        p = putShort(out, p, name.size)
        p = putShort(out, p, extra.size)
        p = putShort(out, p, 0)
        p = putShort(out, p, 0)
        p = putShort(out, p, 0)
        p = putInt(out, p, 0)
        p = putInt(out, p, offset)
        name.copyInto(out, p)
        extra.copyInto(out, p + name.size)
        return out
    }

    private fun writeEocd(raf: RandomAccessFile, count: Int, cdSize: Int, cdOffset: Int) {
        val out = ByteArray(22)
        var p = 0
        p = putInt(out, p, 0x06054b50)
        p = putShort(out, p, 0)
        p = putShort(out, p, 0)
        p = putShort(out, p, count)
        p = putShort(out, p, count)
        p = putInt(out, p, cdSize)
        p = putInt(out, p, cdOffset)
        putShort(out, p, 0)
        raf.write(out)
    }

    private fun alignmentExtra(dataAtWithoutExtra: Int, alignTo: Int): ByteArray {
        var extraLen = (alignTo - (dataAtWithoutExtra % alignTo)) % alignTo
        if (extraLen in 1..3) extraLen += alignTo
        if (extraLen == 0) return ByteArray(0)
        val extra = ByteArray(extraLen)
        extra[0] = 0x00
        extra[1] = 0x00
        val payload = extraLen - 4
        extra[2] = (payload and 0xff).toByte()
        extra[3] = ((payload ushr 8) and 0xff).toByte()
        return extra
    }

    private fun putInt(buf: ByteArray, at: Int, value: Int): Int {
        buf[at] = value.toByte()
        buf[at + 1] = (value ushr 8).toByte()
        buf[at + 2] = (value ushr 16).toByte()
        buf[at + 3] = (value ushr 24).toByte()
        return at + 4
    }

    private fun putShort(buf: ByteArray, at: Int, value: Int): Int {
        buf[at] = value.toByte()
        buf[at + 1] = (value ushr 8).toByte()
        return at + 2
    }
}

data class SignRequest(
    val store: File,
    val storePassword: String,
    val alias: String,
    val keyPassword: String,
)

object ApkSigning {
    fun sign(input: File, output: File, request: SignRequest, minSdk: Int) {
        val loaded = loadKey(request)
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()
        val config = ApkSigner.SignerConfig.Builder(request.alias, loaded.first, listOf(loaded.second)).build()
        ApkSigner.Builder(listOf(config))
            .setInputApk(input)
            .setOutputApk(output)
            .setMinSdkVersion(minSdk.coerceAtLeast(1))
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setV4SigningEnabled(false)
            .setAlignmentPreserved(true)
            .setCreatedBy("APK Editor")
            .build()
            .sign()
    }

    fun verify(apk: File): ApkVerifier.Result = ApkVerifier.Builder(apk).build().verify()

    fun loadKey(request: SignRequest): Pair<PrivateKey, X509Certificate> {
        val type = when (request.store.extension.lowercase()) {
            "jks" -> "JKS"
            else -> "PKCS12"
        }
        val ks = KeyStore.getInstance(type)
        request.store.inputStream().use { ks.load(it, request.storePassword.toCharArray()) }
        val key = ks.getKey(request.alias, request.keyPassword.toCharArray()) as PrivateKey
        val cert = ks.getCertificate(request.alias) as X509Certificate
        return key to cert
    }
}

object Keystores {
    fun generate(file: File, password: String, alias: String, dn: String, years: Int) {
        val provider = bouncyCastle()
        val generator = java.security.KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val pair = generator.generateKeyPair()
        val now = Date()
        val later = Date(now.time + years.coerceAtLeast(1).toLong() * 365L * 24L * 3600L * 1000L)
        val name = X500Name(dn.ifBlank { "CN=APK Editor" })
        val serial = BigInteger.valueOf(System.currentTimeMillis())
        val holder = JcaX509v3CertificateBuilder(name, serial, now, later, name, pair.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(pair.private))
        val cert = JcaX509CertificateConverter().setProvider(provider).getCertificate(holder)
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, password.toCharArray())
        ks.setKeyEntry(alias, pair.private, password.toCharArray(), arrayOf(cert))
        file.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(file)).use { ks.store(it, password.toCharArray()) }
    }

    fun sha256(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun bouncyCastle(): java.security.Provider {
        val current = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (current is BouncyCastleProvider) return current
        if (current != null) Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        val created = BouncyCastleProvider()
        Security.insertProviderAt(created, 1)
        return created
    }
}
