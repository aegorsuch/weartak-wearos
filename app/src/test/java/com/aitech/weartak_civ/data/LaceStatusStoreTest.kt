package com.aitech.weartak_civ.data

import android.app.Application
import androidx.datastore.preferences.core.edit
import com.aitech.weartak_civ.presentation.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LaceStatusStoreTest {
    private val report = LaceReport(
        LaceLevel.YELLOW, LaceLevel.GREEN, LaceLevel.RED, LaceLevel.GREEN, 1, 0, 2, 0,
        liquidNeeds = "water; 2 cases", equipmentNotes = " radio down ",
    )
    private var usable = true
    private lateinit var store: LaceStatusStore

    @Before fun setUp(): Unit = runBlocking {
        MainActivity.device_uid = "test-watch"
        val ds = DataRepository(RuntimeEnvironment.getApplication()).legacyDataStore()
        ds.edit { it.clear() }
        usable = true
        store = LaceStatusStore(ds, { usable })
    }

    @Test fun remarksKeepExistingFormatAndPrecedeVitals() {
        val saved = SavedLaceStatus(report, 1L)
        assertEquals(
            "LACE: L:AMBER A:GREEN C:RED E:GREEN (WIA U:1 P:0 R:2 KIA:0) - Liquid: water; 2 cases; Equipment: radio down",
            saved.remarksSegment())
        val now = 1_000_000L
        val line = SelfStatusSnapshot(
            SavedMoppStatus(MoppStatus.LEVEL_1, null),
            SelfStatusPhysio(79, now), saved,
        ).remarksLine(now)
        assertTrue(line.startsWith("MOPP1; LACE: L:AMBER"))
        assertTrue(line.endsWith("HR: 79 bpm @ 00:16:40Z"))
        assertEquals("LACE: L:GREEN A:GREEN C:GREEN E:GREEN (WIA U:0 P:0 R:0 KIA:0)",
            SavedLaceStatus(LaceReport(LaceLevel.GREEN, LaceLevel.GREEN, LaceLevel.GREEN, LaceLevel.GREEN, 0, 0, 0, 0), 1L)
                .remarksSegment())
    }

    @Test fun legacyYellowValuesRenderAmberInEveryPositionWithoutChangingWireValues() {
        val yellow = report.copy(
            liquid = LaceLevel.YELLOW, ammo = LaceLevel.YELLOW,
            casualties = LaceLevel.YELLOW, equipment = LaceLevel.YELLOW,
            liquidNeeds = null, equipmentNotes = null,
        )
        val json = yellow.toJson()
        assertEquals("YELLOW", org.json.JSONObject(json).getString("l"))
        assertEquals(yellow, LaceReport.fromJson(json))
        assertEquals(
            "LACE: L:AMBER A:AMBER C:AMBER E:AMBER (WIA U:1 P:0 R:2 KIA:0)",
            SavedLaceStatus(requireNotNull(LaceReport.fromJson(json)), 1L).remarksSegment(),
        )
    }

    @Test fun saveActivatesDisableRetainsAndResetClears() = runBlocking {
        assertFalse(store.read().active)
        assertTrue(store.save(0, "m1", report).ok)
        var state = store.read()
        assertTrue(state.active && state.contributing)
        assertEquals(report, state.report)

        assertTrue(store.setActive(1, "m2", false).ok)
        state = store.read()
        assertFalse(state.active || state.contributing)
        assertEquals(report, state.report)

        assertTrue(store.setActive(2, "m3", true).ok)
        assertTrue(store.read().contributing)
        assertTrue(store.reset(3, "m4").ok)
        state = store.read()
        assertNull(state.report)
        assertFalse(state.active)
    }

    @Test fun packageUnusableStopsContributionButKeepsSavedValue() = runBlocking {
        store.save(0, "m1", report)
        usable = false
        val state = store.read()
        assertTrue(state.active)
        assertFalse(state.contributing)
        assertEquals(report, state.report)
    }

    @Test fun persistedReportRecoversWhenPackageBecomesUsableAfterStoreRecreation() = runBlocking {
        assertTrue(store.save(0, "m1", report).ok)
        usable = false
        val recreated = LaceStatusStore(DataRepository(RuntimeEnvironment.getApplication()).legacyDataStore(), { usable })
        assertTrue(recreated.read().active)
        assertFalse(recreated.read().contributing)
        usable = true
        assertTrue(recreated.read().contributing)
        assertEquals(report, recreated.read().report)
    }

    @Test fun casAndIdempotencyAndBounds() = runBlocking {
        assertTrue(store.save(0, "m1", report).ok)
        assertTrue(store.save(0, "m1", report).ok)
        assertEquals(1L, store.read().revision)
        assertEquals(LaceResultCode.INVALID_REQUEST, store.save(0, "m1", report.copy(kia = 3)).code)
        assertEquals(LaceResultCode.REVISION_CONFLICT, store.save(0, "m2", report).code)
        assertEquals(LaceResultCode.INVALID_REQUEST, store.save(1, "m3", report.copy(kia = 100)).code)
        assertEquals(LaceResultCode.INVALID_REQUEST, store.save(1, "m3", report.copy(ammoDetails = "a\nb")).code)
        assertEquals(LaceResultCode.INVALID_REQUEST, store.save(1, "m3", report.copy(ammoDetails = "\uD800")).code)
        assertEquals(LaceResultCode.INVALID_REQUEST, store.save(1, "bad id", report).code)
        assertEquals(LaceResultCode.INVALID_REQUEST,
            store.save(1, "m3", report.copy(liquidNeeds = "x".repeat(513))).code)
        assertEquals(1L, store.read().revision)
        assertTrue(store.save(1, "m3", report.copy(liquidNeeds = "x".repeat(512))).ok)
    }
}
