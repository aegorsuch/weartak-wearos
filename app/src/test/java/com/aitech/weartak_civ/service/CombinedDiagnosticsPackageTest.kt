package com.aitech.weartak_civ.service

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CombinedDiagnosticsPackageTest {
    @Test fun deliveryPackageContainsAllThreeLogsAndMatchingManifest() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val diagnostics = AppDiagnostics(app)
        try {
            val bytes = DiagnosticsPackage.bytes(
                PositionLog(app), diagnostics, BondedLocationDiagnostics(app),
            )
            val entries = mutableMapOf<String, String>()
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
            val manifest = entries.getValue("MANIFEST/manifest.xml")
            assertTrue(manifest.contains("FILES/log.json"))
            assertFalse(manifest.contains("FILES/positions.csv"))
            val log = JSONObject(entries.getValue("FILES/log.json"))
            assertTrue(log.getJSONObject("appDiagnostics").has("events"))
            assertTrue(log.has("bondedLocationDiagnostics"))
            assertTrue(log.getString("positionsCsv").isNotEmpty())
            assertTrue(log.has("positionLogIncomplete"))
        } finally {
            diagnostics.close()
        }
    }
}
