package com.aitech.weartak_civ.presentation

import android.app.Application
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.service.AppDiagnostics
import com.aitech.weartak_civ.service.PositionLog
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CombinedLoggingTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var diagnostics: AppDiagnostics
    private lateinit var positions: PositionLog
    private lateinit var repository: DataRepository

    @Before fun setup() {
        app.getSharedPreferences("app_diagnostics", Application.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("position_log", Application.MODE_PRIVATE).edit().clear().commit()
        diagnostics = AppDiagnostics(app)
        positions = PositionLog(app)
        MainActivity.device_uid = "test-watch"
        repository = DataRepository(app)
        runBlocking { repository.storeBondedLocationDiagnosticsEnabled(false) }
    }

    @After fun cleanup() = runBlocking {
        positions.setEnabled(false)
        diagnostics.setEnabled(false)
        repository.storeBondedLocationDiagnosticsEnabled(false)
        diagnostics.close()
    }

    @Test fun switchControlsRecordersAndBondedDiagnostics() = runBlocking {
        assertFalse(diagnostics.enabled.value)
        assertFalse(positions.enabled.value)
        assertFalse(repository.getBondedLocationDiagnosticsEnabled.first())
        setCombinedLogging(true, positions::setEnabled, diagnostics::setEnabled, repository::storeBondedLocationDiagnosticsEnabled)
        assertTrue(diagnostics.enabled.value)
        assertTrue(positions.enabled.value)
        assertTrue(PositionLog(app).enabled.value)
        assertTrue(repository.getBondedLocationDiagnosticsEnabled.first())
        setCombinedLogging(false, positions::setEnabled, diagnostics::setEnabled, repository::storeBondedLocationDiagnosticsEnabled)
        assertFalse(diagnostics.enabled.value)
        assertFalse(positions.enabled.value)
        assertFalse(PositionLog(app).enabled.value)
        assertFalse(repository.getBondedLocationDiagnosticsEnabled.first())
    }

    @Test fun failureStillAttemptsAllAndReportsAllFailures() = runBlocking {
        var diagnosticsAttempted = false
        var bondedAttempted = false
        val error = try {
            setCombinedLogging(false,
                { throw IOException("position failure") },
                { diagnosticsAttempted = true; throw SecurityException("diagnostics failure") },
                { bondedAttempted = true })
            fail("Expected failure")
            return@runBlocking
        } catch (error: IOException) {
            error
        }
        assertTrue(diagnosticsAttempted)
        assertTrue(bondedAttempted)
        assertEquals("position failure", error.cause?.message)
        assertEquals("diagnostics failure", error.cause?.suppressed?.single()?.message)
    }
}
