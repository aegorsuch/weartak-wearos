package com.aitech.weartak_civ.integration.plugin

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class PluginLogSnapshotTest {
    @Test fun acceptsExactUtf8Bytes() {
        val bytes = "log \u00e9".toByteArray(Charsets.UTF_8)
        assertArrayEquals(bytes, PluginLogSnapshot.read(bytes.inputStream(), bytes.size))
    }

    @Test fun rejectsShortLongAndInvalidUtf8() {
        for ((bytes, length) in listOf(
            byteArrayOf(1) to 2,
            byteArrayOf(1, 2) to 1,
            byteArrayOf(0xc3.toByte(), 0x28) to 2,
        )) {
            try {
                PluginLogSnapshot.read(bytes.inputStream(), length)
                fail("Expected invalid log to be rejected")
            } catch (_: IOException) {
                // Expected.
            }
        }
    }
}
