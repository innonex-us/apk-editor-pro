package com.apkeditor.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DexVersionTest {
    @Test
    fun highTargetApiAssemblesAndKeepsOriginalDex040() {
        val dir = File("build/dex-version-test").apply { deleteRecursively(); mkdirs() }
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
            """.trimIndent() + "\n",
        )

        val original = File(dir, "classes.dex")
        assertTrue(SmaliPipeline.assemble(listOf(smali.absolutePath), original, 34), "baseline assemble failed")
        assertEquals(40, DexVersions.readHeader(original))

        val high = File(dir, "classes-api37.dex")
        val highLog = ArrayList<String>()
        assertTrue(
            SmaliPipeline.assemble(listOf(smali.absolutePath), high, 37, log = { highLog += it }),
            "api 37 assemble failed",
        )
        val highVersion = DexVersions.readHeader(high)
        assertTrue(highVersion != null && highVersion in 35..41 && highVersion != 36, "api 37 produced $highVersion")
        assertTrue(highLog.any { it == "Target API 37 unsupported by bundled smali; building dex as version ${DexVersions.dexLabel(highVersion!!)}" })

        val extreme = File(dir, "classes-api99.dex")
        val extremeLog = ArrayList<String>()
        assertTrue(
            SmaliPipeline.assemble(listOf(smali.absolutePath), extreme, 99, log = { extremeLog += it }),
            "api 99 assemble failed",
        )
        assertTrue(DexVersions.readHeader(extreme) in 35..41)

        val preserved = File(dir, "classes-from-040.dex")
        val preservedLog = ArrayList<String>()
        assertTrue(
            SmaliPipeline.assemble(
                listOf(smali.absolutePath),
                preserved,
                37,
                originalDexVersion = 40,
                log = { preservedLog += it },
            ),
            "dex 040 assemble failed",
        )
        assertEquals(40, DexVersions.readHeader(preserved))
        assertTrue(preservedLog.any { it == "Target API 37 unsupported by bundled smali; building dex as version 040" })

        File(dir, "classes2.dex").writeBytes(original.readBytes())
        assertEquals(40, DexVersions.highestIn(dir))
    }
}
