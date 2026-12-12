package com.aitech.weartak_civ.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlin.concurrent.thread

class LocalDiagnosticsServerTest {
    @Test fun servesOnlyOfferedPackageAndStopsWhenClosed() {
        val payload = "synthetic diagnostics".toByteArray()
        val server = LocalDiagnosticsServer(InetAddress.getByName("127.0.0.1"), payload)
        val worker = thread { server.serve() }
        try {
            val url = server.url.toString()
            val wrong = URL(url.replace("file=", "file=wrong")).openConnection() as HttpURLConnection
            assertEquals(404, wrong.responseCode)
            wrong.disconnect()
            val valid = URL(url).openConnection() as HttpURLConnection
            assertEquals(200, valid.responseCode)
            assertArrayEquals(payload, valid.inputStream.use { it.readBytes() })
            valid.disconnect()
        } finally {
            server.close()
            worker.join(5000)
        }
        assertEquals(false, worker.isAlive)
    }
}
