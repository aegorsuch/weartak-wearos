package com.aitech.weartak_civ.service

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.PowerManager
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.DataRepository.PassivityStatus
import io.mockk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSensorManager

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PassivityMonitorTest {
    private class Fixture(private val test: TestScope, wakeUp: Boolean = true, available: Boolean = true) {
        val repo = mockk<DataRepository>(relaxed = true)
        val enabled = MutableStateFlow(false)
        val physio = MutableStateFlow(true)
        val alerts = MutableStateFlow(true)
        val timeouts = MutableStateFlow(DataRepository.PassivityTimeouts())
        val worn = MutableStateFlow<Boolean?>(null)
        val manager = mockk<SensorManager>(relaxed = true)
        val sensor = mockk<Sensor>()
        val listener = slot<SensorEventListener>()
        val power = RuntimeEnvironment.getApplication().getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock get() = requireNotNull(ShadowPowerManager.getLatestWakeLock())
        var status = PassivityStatus.OFF
        var vibrations = 0
        val held get() = ShadowPowerManager.getLatestWakeLock()?.isHeld == true
        var dispatcherReady = true
        private var lastSampleTime: Long? = null
        val monitor: PassivityMonitor

        init {
            val context = mockk<Context>()
            every { context.getSystemService(Context.SENSOR_SERVICE) } returns manager
            every { context.getSystemService(Context.POWER_SERVICE) } returns power
            every { repo.getEnablePassivityAlert } returns enabled
            every { repo.getEnablePhysiologicalServices } returns physio
            every { repo.getEnablePhysiologicalAlerts } returns alerts
            every { repo.getPassivityTimeouts } returns timeouts
            every { repo.latestDeviceWornObservation } returns worn
            every { repo.setPassivityStatus(any()) } answers { status = firstArg() }
            every { repo.isPhysioAlertDispatchReady } answers { dispatcherReady }
            excludeRecords {
                repo.setPassivityStatus(any())
                repo.latestDeviceWornObservation
                repo.isPhysioAlertDispatchReady
            }
            every { sensor.isWakeUpSensor } returns wakeUp
            every { manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true) } returns
                if (available && wakeUp) sensor else null
            every { manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns if (available) sensor else null
            every { manager.registerListener(capture(listener), any<Sensor>(), any<Int>(), any<Int>(), any<Handler>()) } returns true
            monitor = PassivityMonitor(
                context, repo, CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(test.testScheduler)),
                now = { test.testScheduler.currentTime }, vibrate = { vibrations++ }
            )
            monitor.start()
        }

        @Test fun timeoutUpdatesAffectActiveMonitoringWithoutClearingAnEmergency() = runTest {
            val f = Fixture(this)
            try {
                f.timeouts.value = DataRepository.PassivityTimeouts(2, 4)
                f.arm()
                f.stillFor(60_000)
                assertEquals(PassivityStatus.MONITORING, f.status)
                f.stillFor(60_000)
                assertEquals(PassivityStatus.WARNING, f.status)
                f.stillFor(59_900)
                assertEquals(PassivityStatus.WARNING, f.status)
                f.timeouts.value = DataRepository.PassivityTimeouts(1, 3)
                f.stillFor(100)
                assertEquals(PassivityStatus.ALERT, f.status)
                f.timeouts.value = DataRepository.PassivityTimeouts(2, 4)
                f.stillFor(100)
                assertEquals(PassivityStatus.ALERT, f.status)
            } finally { f.close() }
        }

        fun arm() {
            enabled.value = true
            worn.value = true
        }

        fun sample(x: Float = 0f) {
            lastSampleTime = test.testScheduler.currentTime
            val event = ShadowSensorManager.createSensorEvent(3, Sensor.TYPE_ACCELEROMETER).apply {
                timestamp = test.testScheduler.currentTime * 1_000_000L
                values[0] = x
                values[2] = 9.81f
            }
            listener.captured.onSensorChanged(event)
            test.runCurrent()
        }

        fun stillFor(duration: Long) {
            if (lastSampleTime != test.testScheduler.currentTime) sample()
            repeat((duration / 100).toInt()) {
                test.advanceTimeBy(100)
                sample()
            }
        }

        fun move() {
            for (x in listOf(3f, -3f, 3f)) {
                test.advanceTimeBy(100)
                sample(x)
            }
        }

        fun close() {
            monitor.close()
            test.runCurrent()
        }
    }

    @Test fun statusDiagnosticsAreRateLimitedAndExplainRejectedSamplesWithoutRawValues() = runTest {
        ShadowLog.clear()
        val f = Fixture(this)
        try {
            f.arm()
            repeat(100) {
                advanceTimeBy(100)
                f.sample(123.456f)
                val future = ShadowSensorManager.createSensorEvent(3, Sensor.TYPE_ACCELEROMETER).apply {
                    timestamp = (testScheduler.currentTime + 1) * 1_000_000L
                    values[0] = 123.456f
                    values[2] = 9.81f
                }
                f.listener.captured.onSensorChanged(future)
                runCurrent()
            }
            fun diagnostics() = ShadowLog.getLogsForTag("WearTAK-Passivity")
                .filter { it.msg.startsWith("Passivity state=") }
            assertEquals(1, diagnostics().size)
            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(2, diagnostics().size)
            val latest = diagnostics().last().msg
            assertTrue(latest.contains("rejected=100"))
            assertTrue(latest.contains("last_rejection=future_timestamp"))
            assertFalse(diagnostics().any { it.msg.contains("123.456") || it.msg.contains("9.81") })
        } finally { f.close() }
    }

    @Test fun offByDefaultAndOffWristUnknownOrDisabledParentsNeverRegister() = runTest {
        val f = Fixture(this)
        try {
            f.enabled.value = true
            assertFalse(f.listener.isCaptured)
            f.worn.value = false
            assertFalse(f.listener.isCaptured)
            f.physio.value = false
            f.worn.value = true
            assertFalse(f.listener.isCaptured)
            f.physio.value = true
            assertTrue(f.listener.isCaptured)
            f.enabled.value = false
            verify(exactly = 1) { f.manager.unregisterListener(f.listener.captured) }
            assertEquals(PassivityStatus.OFF, f.status)
        } finally { f.close() }
    }

    @Test fun normalPipelineGetsOneWarningOneEmergencyAndMovementCancellation() = runTest {
        val f = Fixture(this)
        try {
            f.arm()
            f.stillFor(60_000)
            coVerify(exactly = 1) { f.repo.appendPhysioAndAutoGenAlert(match { it.priority == 2 && !it.enqueuedToBeSent }) }
            assertEquals(1, f.vibrations)
            f.stillFor(120_000)
            coVerify(exactly = 1) {
                f.repo.addPhysioAndAutoGenAlertRequest(any(), PassivityMonitor.CATEGORY, any(), 1, false, any())
            }
            f.stillFor(10_000)
            assertEquals(2, f.vibrations)
            f.move()
            coVerify(exactly = 1) { f.repo.clearPhysioAndAutoGenAlertRequestUid(any()) }
            assertEquals(PassivityStatus.MONITORING, f.status)
        } finally { f.close() }
    }

    @Test fun removalClearsWarningAndRewearingCannotCountRemovedOrMissingSensorTime() = runTest {
        val f = Fixture(this)
        try {
            f.arm()
            f.stillFor(60_000)
            f.worn.value = false
            assertEquals(PassivityStatus.OFF_BODY, f.status)
            coVerify { f.repo.removePhysioAndAutoGenAlertByUid(any()) }
            advanceTimeBy(180_000)
            f.worn.value = true
            advanceTimeBy(180_000)
            runCurrent()
            assertEquals(PassivityStatus.WAITING_SENSOR, f.status)
            coVerify(exactly = 0) { f.repo.addPhysioAndAutoGenAlertRequest(any(), any(), any(), any(), any(), any()) }
            f.stillFor(59_900)
            assertEquals(1, f.vibrations)
        } finally { f.close() }
    }

    @Test fun unavailableSensorIsVisibleAndNeverStartsMonitoring() = runTest {
        val f = Fixture(this, available = false)
        try {
            f.arm()
            assertEquals(PassivityStatus.SENSOR_UNAVAILABLE, f.status)
            assertFalse(f.listener.isCaptured)
            assertFalse(f.held)
        } finally { f.close() }
    }

    @Test fun nonWakeUpSensorUsesBoundedRenewedCpuLockOnlyWhileWornAndEnabled() = runTest {
        val f = Fixture(this, wakeUp = false)
        try {
            f.arm()
            assertTrue(f.held)
            advanceTimeBy(301_000)
            runCurrent()
            assertTrue(shadowOf(f.lock).timesHeld >= 2)
            f.worn.value = null
            assertFalse(f.held)
        } finally { f.close() }
    }

    @Test fun dispatcherAbsenceRetainsPendingAlarmAndOffBodyCancellationUntilServiceReturns() = runTest {
        val f = Fixture(this)
        try {
            f.dispatcherReady = false
            f.arm()
            f.stillFor(180_000)
            coVerify(exactly = 0) { f.repo.addPhysioAndAutoGenAlertRequest(any(), any(), any(), any(), any(), any()) }
            assertEquals(PassivityStatus.WAITING_DISPATCH, f.status)
            f.dispatcherReady = true
            advanceTimeBy(1_100)
            runCurrent()
            coVerify(exactly = 1) { f.repo.addPhysioAndAutoGenAlertRequest(any(), any(), any(), 1, false, any()) }
            f.dispatcherReady = false
            f.worn.value = false
            coVerify(exactly = 0) { f.repo.clearPhysioAndAutoGenAlertRequestUid(any()) }
            f.dispatcherReady = true
            advanceTimeBy(1_100)
            runCurrent()
            coVerify(exactly = 1) { f.repo.clearPhysioAndAutoGenAlertRequestUid(any()) }
        } finally { f.close() }
    }
}
