package com.aitech.weartak_civ.service

import android.app.Application
import android.location.Location
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.StringReader
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagnosticsPackageTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        app.deleteDatabase("position-log.db")
        app.getSharedPreferences("position_log", Application.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("app_diagnostics", Application.MODE_PRIVATE).edit().clear().commit()
        BondedLocationDiagnostics(app).clear()
    }

    @After fun cleanup() {
        app.deleteDatabase("position-log.db")
    }

    @Test fun packageContainsOneCombinedLog() = runBlocking {
        val positions = PositionLog(app)
        positions.setEnabled(true)
        val uid = "watch,\"quoted\\path\n位置"
        positions.record(uid, Location("gps").apply {
            time = 1_700_000_000_000
            elapsedRealtimeNanos = 123_000_000
            latitude = 41.5
            longitude = -87.25
        })
        val diagnostics = AppDiagnostics(app)
        val bonded = BondedLocationDiagnostics(app)
        try {
            diagnostics.setEnabled(true)
            bonded.eventMarker("entry")
            val output = ByteArrayOutputStream()
            DiagnosticsPackage.write(output, positions, diagnostics, bonded)
            val entries = mutableMapOf<String, String>()
            ZipInputStream(output.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                    zip.closeEntry()
                }
            }
            assertEquals(setOf("MANIFEST/manifest.xml", "FILES/log.json",
                "FILES/README.txt"), entries.keys)
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(entries.getValue("MANIFEST/manifest.xml")))
            parser.nextTag()
            assertEquals("MissionPackageManifest", parser.name)
            assertEquals("2", parser.getAttributeValue(null, "version"))
            assertTrue(entries.getValue("MANIFEST/manifest.xml").contains("FILES/log.json"))
            val log = JsonParser.parseString(entries.getValue("FILES/log.json")).asJsonObject
            assertTrue(log["positionsCsv"].asString.contains("\"watch,\"\"quoted\\path\n位置\""))
            assertTrue(log["positionsCsv"].asString.contains("2023-11-14T22:13:20Z,41.5,-87.25"))
            assertTrue(log["appDiagnostics"].asJsonObject["events"].asJsonArray.size() > 0)
            val events = log["bondedLocationDiagnostics"].asJsonObject["events"].asJsonArray
            assertEquals(1, events.count { it.asJsonObject["kind"].asString == "entry" })
            assertFalse(log["positionLogIncomplete"].asBoolean)
            assertTrue(entries.getValue("FILES/README.txt").contains("68%"))
        } finally {
            diagnostics.setEnabled(false)
            diagnostics.close()
        }
    }

    @Test fun combinedLogIncludesIncompleteState() = runBlocking {
        app.getSharedPreferences("position_log", Application.MODE_PRIVATE).edit()
            .putBoolean("incomplete", true).commit()
        val diagnostics = AppDiagnostics(app)
        try {
            val output = ByteArrayOutputStream()
            CombinedDiagnosticsLog.write(output, PositionLog(app), diagnostics, BondedLocationDiagnostics(app))
            val log = JsonParser.parseString(output.toString("UTF-8")).asJsonObject
            assertTrue(log["positionLogIncomplete"].asBoolean)
        } finally {
            diagnostics.close()
        }
    }

    @Test fun corruptBondedDataAndOutputErrorsFailExport() = runBlocking {
        val diagnostics = AppDiagnostics(app)
        val bonded = BondedLocationDiagnostics(app)
        val directory = app.filesDir.resolve("location-diagnostics")
        try {
            directory.mkdirs()
            val file = directory.resolve("location-2026-01-01.jsonl")
            file.writeText("{invalid")
            try {
                CombinedDiagnosticsLog.write(ByteArrayOutputStream(), PositionLog(app), diagnostics, bonded)
                fail("Corrupt data must fail export")
            } catch (_: IOException) { }
            assertTrue(file.delete())
            try {
                CombinedDiagnosticsLog.write(object : OutputStream() {
                    override fun write(value: Int) { throw IOException("write failed") }
                }, PositionLog(app), diagnostics, bonded)
                fail("Output failure must fail export")
            } catch (_: IOException) { }
        } finally {
            diagnostics.close()
        }
    }
}
