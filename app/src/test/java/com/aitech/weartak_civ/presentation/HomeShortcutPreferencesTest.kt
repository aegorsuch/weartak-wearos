package com.aitech.weartak_civ.presentation

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aitech.weartak_civ.integration.plugin.PluginActivityLauncher
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.integration.plugin.PluginViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class HomeShortcutPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("home_shortcut_test", Context.MODE_PRIVATE)
    private val store = HomeShortcutPreferences(preferences)

    @Before
    fun clear() {
        preferences.edit().clear().commit()
    }

    @Test
    fun oneEmptySlotCanBeAssignedAndPersisted() {
        assertEquals(listOf(null), store.readSlots())
        store.save(0, HomeShortcut.MAP)
        assertEquals(listOf(HomeShortcut.MAP),
            HomeShortcutPreferences(preferences).readSlots())
        store.save(0, null)
        assertEquals(listOf(null), store.readSlots())
    }

    @Test
    fun everyBuiltInShortcutCannotBeAssignedTwice() {
        val shortcuts = HomeShortcut.entries
        shortcuts.forEachIndexed { index, shortcut ->
            if (index > 0) store.addSlot(index - 1, SlotDirection.BELOW, true)
            assertTrue(store.save(index, shortcut))
        }
        store.addSlot(shortcuts.lastIndex, SlotDirection.BELOW, true)

        shortcuts.forEach { shortcut ->
            assertFalse("Duplicate assignment accepted for ${shortcut.key}",
                store.save(shortcuts.size, shortcut))
        }
        assertEquals(shortcuts + null, store.readSlots())
    }

    @Test
    fun legacySosAliasCannotDuplicateManualAlert() {
        store.addSlot(0, SlotDirection.BELOW, true)
        preferences.edit().putString("slot_1", "sos").commit()

        assertFalse(store.save(0, HomeShortcut.ALERTS))
        assertEquals(HomeShortcut.ALERTS, store.readSlots()[1])
    }

    @Test
    fun unknownValuesAndInvalidSlotIndicesDoNotOpenAnAction() {
        preferences.edit().putString("slot_0", "unknown").commit()
        assertNull(store.readSlots()[0])
        assertThrows(IllegalArgumentException::class.java) { store.save(-1, HomeShortcut.ALERTS) }
        assertThrows(IllegalArgumentException::class.java) { store.save(1, HomeShortcut.ALERTS) }
    }

    @Test
    fun directionalSplitsAddOneSlotAndPersistLayout() {
        assertEquals(1, store.slotCount())
        store.save(0, HomeShortcut.MAP)
        assertEquals(2, store.addSlot(0, SlotDirection.BELOW, true))
        store.save(1, HomeShortcut.CHAT)
        assertEquals(3, store.addSlot(1, SlotDirection.RIGHT, true))
        val expected = SlotLayout.Split(
            SlotDirection.BELOW, SlotLayout.Slot(0),
            SlotLayout.Split(SlotDirection.RIGHT, SlotLayout.Slot(1), SlotLayout.Slot(2)),
        )
        val reloaded = HomeShortcutPreferences(preferences)
        assertEquals(expected, reloaded.slotLayout(true))
        assertEquals(listOf(HomeShortcut.MAP, HomeShortcut.CHAT, null), reloaded.readSlots())
    }

    @Test
    fun addingThirdColumnBalancesRowAndPreservesAssignments() {
        store.save(0, HomeShortcut.MAP)
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.save(1, HomeShortcut.CHAT)
        store.addSlot(1, SlotDirection.RIGHT, true)
        val layout = HomeShortcutPreferences(preferences).slotLayout(true)
        assertEquals(1f / 3f, layout.widthFraction(0)!!, 0.0001f)
        assertEquals(1f / 3f, layout.widthFraction(1)!!, 0.0001f)
        assertEquals(1f / 3f, layout.widthFraction(2)!!, 0.0001f)
        assertEquals(listOf(HomeShortcut.MAP, HomeShortcut.CHAT, null), store.readSlots())
    }

    @Test
    fun addingColumnsHasNoFixedCountLimit() {
        repeat(39) { index -> store.addSlot(index, SlotDirection.RIGHT, true) }

        assertEquals(40, store.slotCount())
        val layout = store.slotLayout(true)
        assertEquals(40, layout.maxColumns())
        repeat(40) { index ->
            assertEquals(1f / 40f, layout.widthFraction(index)!!, 0.0001f)
        }
    }

    @Test
    fun threeRowsOfThreePersistOnSmallWatch() {
        store.addSlot(0, SlotDirection.BELOW, true)
        store.addSlot(1, SlotDirection.BELOW, true)
        listOf(0 to 3, 1 to 5, 2 to 7).forEach { (row, next) ->
            store.addSlot(row, SlotDirection.RIGHT, true)
            store.addSlot(next, SlotDirection.RIGHT, true)
        }
        val layout = HomeShortcutPreferences(preferences).slotLayout(true)
        assertEquals(9, store.slotCount())
        repeat(9) { assertEquals(1f / 3f, layout.widthFraction(it)!!, 0.0001f) }
        assertEquals(152, layout.minimumHeight())
        org.junit.Assert.assertTrue(layout.minimumWidth() <= 192f * 0.84f)
    }

    @Test
    fun removingSlotCompactsAssignmentsAndKeepsOneSlot() {
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(0, SlotDirection.BELOW, true)
        store.addSlot(1, SlotDirection.BELOW, true)
        store.save(0, HomeShortcut.MAP)
        store.save(1, HomeShortcut.CHAT)
        store.save(2, HomeShortcut.ALERTS)
        store.save(3, HomeShortcut.STATUS)

        assertEquals(3, store.removeSlot(1, true))
        assertEquals(listOf(HomeShortcut.MAP, HomeShortcut.ALERTS, HomeShortcut.STATUS), store.readSlots())
        assertEquals(2, store.removeSlot(0, true))
        assertEquals(listOf(HomeShortcut.ALERTS, HomeShortcut.STATUS), store.readSlots())
        assertEquals(1, store.removeSlot(0, true))
        assertEquals(listOf(HomeShortcut.STATUS), store.readSlots())
        assertEquals(1, store.removeSlot(0, true))
        assertEquals(listOf(HomeShortcut.STATUS), store.readSlots())
    }

    @Test
    fun legacySosShortcutResolvesToSingleManualAlertChoice() {
        preferences.edit().putString("slot_0", "sos").commit()
        assertEquals(HomeShortcut.ALERTS, store.readSlots()[0])
        assertEquals(1, HomeShortcut.options(emptyList()).count { it == HomeShortcut.ALERTS })
    }

    @Test
    fun pluginShortcutPersistsByPackageName() {
        val plugin = PluginUI(
            icon = null,
            title = "Example",
            desc = "",
            loadingStatus = PluginLoadingStatus.LOADED,
            pluginId = "example",
            versionName = "1",
            packageName = "example.plugin",
        )
        val shortcut = HomeShortcut.InstalledPlugin(plugin)
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(0, SlotDirection.BELOW, true)

        store.save(2, shortcut)

        assertEquals(shortcut, store.readSlots(listOf(plugin))[2])
        assertEquals(1, HomeShortcut.options(listOf(plugin)).count { it.key == shortcut.key })
        assertNull(store.readSlots()[2])
    }

    @Test
    fun legacyGridKeepsAssignmentsAndPositionsWhenEdited() {
        preferences.edit().putInt("slot_count", 4)
            .putString("slot_0", "map").putString("slot_3", "chat").commit()
        val oldLayout = legacySlotLayout(4, 2)
        assertEquals(oldLayout, store.slotLayout(true))
        store.addSlot(3, SlotDirection.BELOW, true)
        assertEquals(oldLayout.split(3, SlotDirection.BELOW, 4), store.slotLayout(true))
        assertEquals(listOf(HomeShortcut.MAP, null, null, HomeShortcut.CHAT, null), store.readSlots())
        store.removeSlot(4, true)
        assertEquals(oldLayout, store.slotLayout(true))
    }

    @Test
    fun removingNestedSlotPreservesOtherAssignmentsAndLayout() {
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(0, SlotDirection.BELOW, true)
        store.save(0, HomeShortcut.MAP)
        store.save(1, HomeShortcut.CHAT)
        store.save(2, HomeShortcut.ALERTS)
        store.removeSlot(0, true)
        assertEquals(listOf(HomeShortcut.CHAT, HomeShortcut.ALERTS), store.readSlots())
        assertEquals(
            SlotLayout.Split(SlotDirection.RIGHT, SlotLayout.Slot(1), SlotLayout.Slot(0)),
            store.slotLayout(true),
        )
    }

    @Test
    fun repeatedlyAddingBelowRequiresOnlyOneAdditionalRowEachTime() {
        repeat(5) { index -> store.addSlot(index, SlotDirection.BELOW, true) }
        assertEquals(6 * 48 + 5 * 4, store.slotLayout(true).minimumHeight())
    }

    @Test
    fun pickerSortsBuiltInsAndPluginsTogetherByDisplayedName() {
        val plugin = PluginUI(
            icon = null, title = "Alpha Plugin", desc = "",
            loadingStatus = PluginLoadingStatus.LOADED, pluginId = "alpha",
            versionName = "1", packageName = "example.alpha",
        )
        val sorted = sortHomeShortcuts(
            context,
            listOf(HomeShortcut.MAP, HomeShortcut.BLOODHOUND, HomeShortcut.CHAT,
                HomeShortcut.InstalledPlugin(plugin)),
        )
        assertEquals(
            listOf(HomeShortcut.InstalledPlugin(plugin), HomeShortcut.CHAT,
                HomeShortcut.BLOODHOUND, HomeShortcut.MAP),
            sorted,
        )
    }

    @Test
    fun alphabetizeUsesVisualReadingOrderAndPreservesLayout() {
        store.addSlot(0, SlotDirection.BELOW, true)
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(1, SlotDirection.RIGHT, true)
        store.save(0, HomeShortcut.MAP)
        store.save(1, HomeShortcut.CHAT)
        store.save(2, HomeShortcut.BLOODHOUND)
        store.save(3, HomeShortcut.STATUS)
        val layout = store.slotLayout(true)
        assertEquals(listOf(0, 2, 1, 3), layout.readingOrder())

        store.alphabetize(context, emptyList(), true)

        val reloaded = HomeShortcutPreferences(preferences)
        assertEquals(layout, reloaded.slotLayout(true))
        assertEquals(
            listOf(HomeShortcut.CHAT, HomeShortcut.MAP, HomeShortcut.BLOODHOUND, HomeShortcut.STATUS),
            reloaded.readSlots(),
        )
    }

    @Test
    fun alphabetizeKeepsUnavailablePluginAndMovesEmptySlotsLast() {
        repeat(3) { store.addSlot(it, SlotDirection.BELOW, true) }
        store.save(0, HomeShortcut.MAP)
        preferences.edit().putString("slot_1", "installed-plugin:missing.plugin").commit()
        store.save(3, HomeShortcut.CHAT)
        store.alphabetize(context, emptyList(), true)
        assertEquals("installed-plugin:missing.plugin", preferences.getString("slot_1", null))
        assertEquals(listOf(HomeShortcut.CHAT, null, HomeShortcut.MAP, null), store.readSlots())
        assertEquals(4, store.slotCount())
    }

    @Test
    fun pluginsShortcutTargetsExistingSettingsPage() {
        val intent = settingsShortcutIntent(context, "plugins")
        assertEquals("plugins", settingsShortcutRoute(intent))
    }

    @Test
    fun hostedPluginShortcutRequiresOneSafeRouteSegment() {
        val intent = settingsShortcutIntent(context, "plugin_main_ui/example.plugin")
        assertEquals("plugin_main_ui/example.plugin", settingsShortcutRoute(intent))
        assertThrows(IllegalArgumentException::class.java) {
            settingsShortcutIntent(context, "plugin_main_ui/../plugins")
        }
    }

    @Test
    fun nativeMapPluginShortcutOpensMapBeforeHostedUi() = runBlocking {
        val plugin = PluginUI(
            icon = null, title = "UAS Tool", desc = "",
            loadingStatus = PluginLoadingStatus.LOADED, pluginId = "example.uas",
            versionName = "1", packageName = "example.uas",
        )
        val viewModel = mockk<PluginViewModel>()
        coEvery { viewModel.supportsNativeMapOverlay(plugin.pluginId) } returns true
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        openInstalledHomeShortcut(activity, plugin, viewModel)

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(MapActivity::class.java.name, intent.component?.className)
        assertEquals(plugin.pluginId, intent.getStringExtra(MapActivity.EXTRA_PLUGIN_MAP_PREVIEW))
        coVerify(exactly = 0) { viewModel.supportsHostedMainUi(any()) }
    }

    @Test
    fun hostedPluginShortcutStillOpensHostedUi() = runBlocking {
        val plugin = PluginUI(
            icon = null, title = "Example", desc = "",
            loadingStatus = PluginLoadingStatus.LOADED, pluginId = "example.plugin",
            versionName = "1", packageName = "example.plugin",
        )
        val viewModel = mockk<PluginViewModel>()
        coEvery { viewModel.supportsNativeMapOverlay(plugin.pluginId) } returns false
        coEvery { viewModel.supportsHostedMainUi(plugin.pluginId) } returns true
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        openInstalledHomeShortcut(activity, plugin, viewModel)

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals("plugin_main_ui/example.plugin", settingsShortcutRoute(intent))
    }

    @Test
    fun pluginWithoutHostedUiStillLaunchesItsActivity() = runBlocking {
        val plugin = PluginUI(
            icon = null, title = "Example", desc = "",
            loadingStatus = PluginLoadingStatus.LOADED, pluginId = "example.plugin",
            versionName = "1", packageName = "example.plugin",
        )
        val viewModel = mockk<PluginViewModel>()
        coEvery { viewModel.supportsNativeMapOverlay(plugin.pluginId) } returns false
        coEvery { viewModel.supportsHostedMainUi(plugin.pluginId) } returns false
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        mockkObject(PluginActivityLauncher)
        try {
            every { PluginActivityLauncher.launch(activity, plugin.packageName) } returns true

            openInstalledHomeShortcut(activity, plugin, viewModel)

            verify(exactly = 1) { PluginActivityLauncher.launch(activity, plugin.packageName) }
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            unmockkObject(PluginActivityLauncher)
        }
    }

    @Test
    fun changingLayoutKeepsAssignmentsAndRestoresSelection() {
        assertEquals(HomeLayout.CLASSIC, store.layout())
        store.save(0, HomeShortcut.MAP)
        store.saveLayout(HomeLayout.QUADRANTS)
        assertEquals(HomeLayout.QUADRANTS, HomeShortcutPreferences(preferences).layout())
        assertEquals(HomeShortcut.MAP, store.readSlots()[0])
        store.saveLayout(HomeLayout.CLASSIC)
        assertEquals(HomeLayout.CLASSIC, HomeShortcutPreferences(preferences).layout())
        assertEquals(HomeShortcut.MAP, store.readSlots()[0])
    }

    @Test
    fun unknownLayoutFallsBackToClassic() {
        preferences.edit().putString("layout", "unknown").commit()
        assertEquals(HomeLayout.CLASSIC, store.layout())
    }
}
