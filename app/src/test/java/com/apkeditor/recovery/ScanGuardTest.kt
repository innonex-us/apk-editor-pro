package com.apkeditor.recovery

import org.junit.Assert.assertTrue
import org.junit.Test

class ScanGuardTest {
    @Test
    fun deepScanSkipsStorageWithoutPermission() {
        val hits = DeepScan.scanStorage(allowed = false, cancel = { false }) { _, _ -> }
        assertTrue(hits.isEmpty())
    }

    @Test
    fun blockScanDoesNotThrow() {
        val (note, hits) = DeepScan.scanBlock(cancel = { false }) { _, _ -> }
        assertTrue(note.isNotBlank())
        assertTrue(hits.size < 100)
    }
}
