package com.aitech.weartak_civ.service

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aitech.weartak_civ.cot.CotTestDispatch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AdbGridTransferInstrumentedTest {
    private var started = false
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packageName get() = context.packageName
    private val launcher get() =
        "CLASSPATH=\$(pm path $packageName | cut -d: -f2) app_process /system/bin " +
            "com.aitech.weartak_civ.service.AdbTestControlLauncher $packageName"

    private fun shell(command: String): String {
        val pipes = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("sh")
        ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).bufferedWriter().use {
            it.write("exec 2>&1\n$command\nexit\n")
        }
        return ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).bufferedReader().use { it.readText() }
    }

    @Before fun enable() {
        assumeTrue("Requires a disposable emulator", InstrumentationRegistry.getArguments()
            .getString("weartakIsolatedGridTest") == "true")
        started = true
        runBlocking { AdbTestControls.setEnabled(context, true) }
    }

    @After fun disable() {
        if (started) runBlocking { AdbTestControls.setEnabled(context, false) }
    }

    @Test fun shellRoundTripAndGrantRevocation() = runBlocking {
        val json = """{"version":1,"layout":"quadrants","slot_layout":{"direction":"RIGHT","fraction":0.5,"first":{"slot":0},"second":{"slot":1}},"slots":["map","chat"]}"""
        assertTrue(shell("printf '%s' '$json' | $launcher grid-import").contains("result=applied"))
        val exported = JSONObject(shell("$launcher grid-export"))
        assertEquals("quadrants", exported.getString("layout"))
        assertEquals("map", exported.getJSONArray("slots").getString(0))
        assertEquals("chat", exported.getJSONArray("slots").getString(1))

        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = CotTestDispatch(UUID.randomUUID().toString(), null, generation, SystemClock.elapsedRealtime() + 20_000)
        val token = UUID.randomUUID().toString()
        val uri = "content://$packageName.adb-grid/grid?token=$token"
        assertTrue(AdbTestControls.grantGridExport(context, token, test))
        assertFalse(shell("content read --uri 'content://$packageName.adb-grid/wrong?token=$token'").contains("\"slots\""))
        assertFalse(shell("content write --uri '$uri' </dev/null").contains("\"slots\""))
        val concurrent = shell("content read --uri '$uri' & content read --uri '$uri' & wait")
        assertEquals(1, "\"version\"".toRegex().findAll(concurrent).count())
        assertFalse(shell("content read --uri '$uri'").contains("\"slots\""))
        assertTrue(AdbTestControls.grantGridExport(context, token, test))
        AdbTestControls.setEnabled(context, false)
        AdbTestControls.setEnabled(context, true)
        assertFalse(shell("content read --uri '$uri'").contains("\"slots\""))
        assertFalse(AdbTestControls.grantGridExport(context, token, test))
    }

    @Test fun appCallerCannotReadShellGrant() {
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = CotTestDispatch(UUID.randomUUID().toString(), null, generation, SystemClock.elapsedRealtime() + 8_000)
        val token = UUID.randomUUID().toString()
        assertTrue(AdbTestControls.grantGridExport(context, token, test))
        val uri = Uri.parse("content://$packageName.adb-grid/grid?token=$token")
        val error = assertThrows(Exception::class.java) { context.contentResolver.openFileDescriptor(uri, "r") }
        assertTrue(error is SecurityException || error is java.io.FileNotFoundException)
        assertNotNull(AdbTestControls.consumeGridExport(context, token))
    }
}
