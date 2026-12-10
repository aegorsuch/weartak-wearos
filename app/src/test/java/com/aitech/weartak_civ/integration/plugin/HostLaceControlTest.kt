package com.aitech.weartak_civ.integration.plugin

import android.app.Application
import androidx.datastore.preferences.core.edit
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.LaceStatusStore
import com.aitech.weartak_civ.presentation.MainActivity
import com.weartak.plugin.sdk.lace.model.LaceReportParcel
import com.weartak.plugin.sdk.lace.model.LaceResultCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HostLaceControlTest {
    private val parcel = LaceReportParcel("YELLOW", "GREEN", "RED", "GREEN", 1, 0, 2, 0, "water", null, null)
    private var trusted = true
    private var uid = 10
    private lateinit var store: LaceStatusStore

    @Before fun setUp(): Unit = runBlocking {
        MainActivity.device_uid = "test-watch"
        val ds = DataRepository(RuntimeEnvironment.getApplication()).legacyDataStore()
        ds.edit { it.clear() }
        LacePluginAvailability.setUsable(false)
        store = LaceStatusStore(ds, { LacePluginAvailability.usable.value })
        trusted = true
        uid = 10
    }

    private fun control() = HostLaceControl(store, 10, { trusted }, { uid })

    @Test fun authorizedCallRestoresUsabilityAndSaveActivates() {
        val c = control()
        val r = c.save(0, "m1", parcel)
        assertTrue(r.accepted)
        assertEquals(LaceResultCode.OK, r.code)
        assertTrue(LacePluginAvailability.usable.value)
        assertTrue(r.state!!.contributing)
    }

    @Test fun controlCanReadBeforeHandshakeReady() {
        val control = control()
        val initial = control.read()
        assertTrue(initial.accepted)
        assertEquals(0L, initial.state!!.revision)
        assertFalse(initial.state!!.active)
        assertTrue(control.ready())
    }

    @Test fun savedReportSurvivesRebindWhileUsable() {
        control().save(0, "m1", parcel)
        val first = control()
        first.close()
        val rebound = control().read()
        assertTrue(rebound.state!!.active)
        assertTrue(rebound.state!!.contributing)
        assertEquals(LaceResultCode.INACTIVE_SESSION, first.read().code)
        assertTrue(LacePluginAvailability.usable.value)
    }

    @Test fun failedTrustClearsContributionButKeepsSavedReport() {
        control().save(0, "m1", parcel)
        trusted = false
        assertEquals(LaceResultCode.UNAUTHORIZED, control().read().code)
        assertFalse(LacePluginAvailability.usable.value)
        trusted = true
        val state = control().read().state!!
        assertTrue(state.report != null && state.active)
    }

    @Test fun wrongUidAndInvalidPayloadRejected() {
        uid = 99
        assertEquals(LaceResultCode.UNAUTHORIZED, control().read().code)
        uid = 10
        val bad = LaceReportParcel("PURPLE", "GREEN", "RED", "GREEN", 0, 0, 0, 0, null, null, null)
        assertEquals(LaceResultCode.INVALID_REQUEST, control().save(0, "m2", bad).code)
    }

    @Test fun nullAndEmptyNotesRoundTripAndHaveDistinctMutationFingerprints() {
        val c = control()
        val withEmpty = parcel.copy(liquidNeeds = "", ammoDetails = null, equipmentNotes = " ")
        val saved = c.save(0, "notes", withEmpty)
        assertTrue(saved.accepted)
        assertEquals(withEmpty, saved.state!!.report)
        assertEquals(withEmpty, c.read().state!!.report)
        assertTrue(c.save(0, "notes", withEmpty).accepted)
        assertEquals(LaceResultCode.INVALID_REQUEST,
            c.save(0, "notes", withEmpty.copy(liquidNeeds = null)).code)
        assertEquals(withEmpty, c.read().state!!.report)
    }

    @Test fun mutationsAndAvailabilityInvalidatePreviouslyCapturedSnapshots() {
        val c = control()
        assertTrue(c.save(0, "first", parcel).accepted)
        val beforeSave = LacePluginAvailability.capture(1, true)
        assertTrue(LacePluginAvailability.isCurrent(beforeSave))
        assertTrue(c.save(1, "second", parcel.copy(kia = 1)).accepted)
        assertFalse(LacePluginAvailability.isCurrent(beforeSave))
        assertFalse(LacePluginAvailability.isCurrent(LacePluginAvailability.capture(1, true)))
        val beforeDisable = LacePluginAvailability.capture(2, true)
        LacePluginAvailability.setUsable(false)
        assertFalse(LacePluginAvailability.isCurrent(beforeDisable))
        LacePluginAvailability.setUsable(true)
        val beforeReset = LacePluginAvailability.capture(2, true)
        assertTrue(c.reset(2, "reset").accepted)
        assertFalse(LacePluginAvailability.isCurrent(beforeReset))
    }

    @Test fun noSnapshotCanBeCapturedWhileMutationIsInProgress() {
        val c = control()
        assertTrue(c.save(0, "initial", parcel).accepted)
        val old = LacePluginAvailability.capture(1, true)
        LacePluginAvailability.beginMutation()
        try {
            assertFalse(LacePluginAvailability.isCurrent(old))
            assertFalse(LacePluginAvailability.isCurrent(LacePluginAvailability.capture(1, true)))
        } finally {
            LacePluginAvailability.finishMutation(1)
        }
        assertFalse(LacePluginAvailability.isCurrent(old))
        assertTrue(LacePluginAvailability.isCurrent(LacePluginAvailability.capture(1, true)))
    }

    @Test fun newerBindingRevokesOldControlWithoutLosingContribution() {
        val first = control()
        assertTrue(first.save(0, "first", parcel).accepted)
        val second = control()
        assertEquals(LaceResultCode.INACTIVE_SESSION, first.save(1, "stale", parcel).code)
        first.close()
        assertTrue(LacePluginAvailability.usable.value)
        assertTrue(second.read().state!!.contributing)
    }

    @Test fun handshakeRechecksTrustAndRestoresPersistedStateAfterDisconnect() {
        val first = control()
        assertTrue(first.save(0, "saved", parcel).accepted)
        first.close()
        val rebound = control()
        assertTrue(rebound.ready())
        assertTrue(rebound.read().state!!.contributing)
        val token = LacePluginAvailability.capture(1, true)
        trusted = false
        assertFalse(rebound.ready())
        assertFalse(LacePluginAvailability.isCurrent(token))
        trusted = true
        val next = control()
        assertTrue(next.ready())
        assertTrue(next.read().state!!.contributing)
    }

    @Test fun newOwnerWaitsForInFlightMutationBeforeRevokingOldControl() {
        val authorized = CountDownLatch(1)
        val constructing = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val first = HostLaceControl(store, 10, { authorized.countDown(); true }, { 10 })
        runBlocking { LacePluginAvailability.mutationLock.lock() }
        var locked = true
        try {
            val saved = executor.submit<Boolean> { first.save(0, "in-flight", parcel).accepted }
            assertTrue(authorized.await(5, TimeUnit.SECONDS))
            val replacement = executor.submit<HostLaceControl> {
                constructing.countDown()
                control()
            }
            assertTrue(constructing.await(5, TimeUnit.SECONDS))
            try {
                replacement.get(200, TimeUnit.MILLISECONDS)
                throw AssertionError("Replacement acquired ownership during mutation")
            } catch (_: TimeoutException) {
            }
            LacePluginAvailability.mutationLock.unlock()
            locked = false
            assertTrue(saved.get(5, TimeUnit.SECONDS))
            val second = replacement.get(5, TimeUnit.SECONDS)
            assertEquals(LaceResultCode.INACTIVE_SESSION, first.read().code)
            assertTrue(second.read().state!!.contributing)
        } finally {
            if (locked) LacePluginAvailability.mutationLock.unlock()
            executor.shutdownNow()
        }
    }
}
