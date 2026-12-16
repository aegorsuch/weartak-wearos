package com.aitech.weartak_civ.presentation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HomeGridTransferTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val source = context.getSharedPreferences("grid_source", Context.MODE_PRIVATE)
    private val target = context.getSharedPreferences("grid_target", Context.MODE_PRIVATE)
    private val store = HomeShortcutPreferences(source)
    private fun parse(json: String) = HomeGridTransfer.parse(json.toByteArray())

    @Before fun clear() {
        source.edit().clear().commit()
        target.edit().clear().commit()
    }

    @Test fun roundTripPreservesGridAndUnrelatedPreferences() {
        store.saveLayout(HomeLayout.QUADRANTS)
        store.save(0, HomeShortcut.MAP)
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(1, SlotDirection.BELOW, true)
        source.edit().putString("slot_1", "installed-plugin:example.plugin").commit()
        target.edit().putString("unrelated", "keep").putString("slot_5", "chat").commit()
        val json = HomeGridTransfer.encode(store.layout(), store.slotLayout(true),
            listOf("map", "installed-plugin:example.plugin", null))
        val imported = requireNotNull(parse(json))
        val destination = HomeShortcutPreferences(target)
        assertEquals(0, destination.importGridIfAvailable(imported, setOf("example.plugin")))
        assertEquals(store.layout(), destination.layout())
        assertEquals(store.slotLayout(true), destination.slotLayout(true))
        assertEquals("keep", target.getString("unrelated", null))
        assertFalse(target.contains("slot_5"))
        assertEquals("installed-plugin:example.plugin", target.getString("slot_1", null))
    }

    @Test fun rejectsMalformedUnknownDuplicateAndOversizedInputWithoutChangingTarget() {
        target.edit().putString("slot_0", "map").commit()
        val valid = """{"version":1,"layout":"quadrants","slot_layout":{"slot":0},"slots":["map"]}"""
        val invalid = listOf(
            valid.replace(""""version":1""", """"version":2"""),
            valid.replace(""""map"""", """"unknown""""),
            valid.replace(""""map"""", """"installed-plugin:../bad""""),
            valid.replace(""""map"""", """"installed-plugin:single""""),
            valid.replace(""""slot":0""", """"slot":1"""),
            valid.replace(""""layout":"quadrants"""", """"layout":"quadrants","layout":"classic""""),
            valid.replace(""""slots":["map"]""", """"slots":["map"],"identity":"private""""),
            valid + "{}",
            "x".repeat(HomeGridTransfer.MAX_BYTES + 1),
            """{"version":1,"layout":"classic","slot_layout":{"direction":"RIGHT","fraction":0.5,"first":{"slot":0},"second":{"slot":0}},"slots":["alerts","sos"]}""",
            """{"version":1,"layout":"classic","slot_layout":{"direction":"RIGHT","fraction":0,"first":{"slot":0},"second":{"slot":1}},"slots":["map","chat"]}""",
        )
        invalid.forEach { assertNull("accepted $it", parse(it)) }
        assertNull(HomeGridTransfer.parse(byteArrayOf(0xc3.toByte(), 0x28)))
        assertEquals("map", target.getString("slot_0", null))
    }

    @Test fun listenerSeesWholeImportedGrid() {
        val payload = """{"version":1,"layout":"quadrants","slot_layout":{"direction":"RIGHT","fraction":0.5,"first":{"slot":0},"second":{"slot":1}},"slots":["map","chat"]}"""
        var notifications = 0
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            notifications++
            assertEquals(2, target.getInt("slot_count", 0))
            assertEquals("map", target.getString("slot_0", null))
            assertEquals("chat", target.getString("slot_1", null))
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        HomeShortcutPreferences(target).importGrid(requireNotNull(parse(payload)))
        assertTrue(notifications > 0)
        target.unregisterOnSharedPreferenceChangeListener(listener)
    }

    @Test fun largeSupportedGridRoundTripsAndInvalidGridDoesNotWrite() {
        repeat(39) { store.addSlot(it, SlotDirection.RIGHT, true) }
        val json = HomeGridTransfer.encode(store.layout(), store.slotLayout(true), List(40) { null })
        assertTrue(json.length > 1024)
        val destination = HomeShortcutPreferences(target)
        destination.importGrid(requireNotNull(parse(json)))
        assertEquals(store.slotLayout(true), destination.slotLayout(true))
        assertEquals(40, destination.slotCount())
        val before = target.all
        val bad = HomeGridTransfer.Grid(HomeLayout.CLASSIC,
            SlotLayout.Split(SlotDirection.RIGHT, SlotLayout.Slot(0), SlotLayout.Slot(0)),
            listOf("map", "chat"))
        assertThrows(IllegalArgumentException::class.java) { destination.importGrid(bad) }
        assertEquals(before, target.all)
    }

    @Test fun pluginAssignmentsRequireExactDiscoveredPackage() {
        val json = """{"version":1,"layout":"classic","slot_layout":{"slot":0},"slots":["installed-plugin:example.plugin.dev"]}"""
        val grid = requireNotNull(parse(json))
        assertEquals(1, HomeGridTransfer.unresolvedPlugins(grid, setOf("example.plugin")))
        assertEquals(0, HomeGridTransfer.unresolvedPlugins(grid, setOf("example.plugin.dev")))
        assertEquals(1, HomeGridTransfer.unresolvedPlugins(grid, emptySet()))
        target.edit().putString("slot_0", "map").putString("other", "keep").commit()
        val before = target.all
        val destination = HomeShortcutPreferences(target)
        assertEquals(1, destination.importGridIfAvailable(grid, setOf("example.plugin")))
        assertEquals(before, target.all)
        assertEquals(0, destination.importGridIfAvailable(grid, setOf("example.plugin.dev")))
        assertEquals("installed-plugin:example.plugin.dev", target.getString("slot_0", null))
    }

    @Test fun legacyGridUsesTheSelectedArrangement() {
        source.edit().putInt("slot_count", 5).commit()
        assertEquals(legacySlotLayout(5, 3), store.slotLayout(true))
        assertEquals(legacySlotLayout(5, 2), store.slotLayout(false))
        assertEquals(legacySlotLayout(5, 3), HomeGridTransfer.parse(store.exportGrid(true))!!.slotLayout)
        assertEquals(legacySlotLayout(5, 2), HomeGridTransfer.parse(store.exportGrid(false))!!.slotLayout)
    }

    @Test fun exportContainsOnlyGridDataAndPreservesPluginKeys() {
        source.edit().putString("slot_0", "installed-plugin:example.plugin")
            .putString("identity", "private").commit()
        val bytes = store.exportGrid(true)
        assertFalse(bytes.toString(Charsets.UTF_8).contains("private"))
        assertEquals(listOf("installed-plugin:example.plugin"), HomeGridTransfer.parse(bytes)!!.slots)
    }

    @Test fun exportDoesNotLogMalformedSavedLayoutContents() {
        val privateValue = "private-layout-content"
        source.edit().putString("slot_layout", privateValue).commit()
        org.robolectric.shadows.ShadowLog.clear()
        assertNotNull(HomeGridTransfer.parse(store.exportGrid(true)))
        val logs = org.robolectric.shadows.ShadowLog.getLogsForTag("HomeShortcuts")
        assertTrue(logs.any { it.msg.contains("Invalid saved slot layout") })
        assertFalse(logs.any { it.msg.contains(privateValue) || it.throwable != null })
    }
}
