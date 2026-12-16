package com.aitech.weartak_civ.presentation

import android.app.Application
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import androidx.test.core.app.ApplicationProvider
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.Utils
import com.aitech.weartak_civ.data.TopDisplayMetric
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w300dp-h300dp-round-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeShortcutGridTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Before
    fun clear() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun importedGridUpdatesVisibleShortcuts() {
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "70", {}, false, false, false)
            }
        }
        compose.onNodeWithTag("home-shortcut-icon-map", useUnmergedTree = true).assertDoesNotExist()
        val json = """{"version":1,"layout":"quadrants","slot_layout":{"slot":0},"slots":["map"]}"""
        compose.runOnIdle {
            val preferences = ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE)
            HomeShortcutPreferences(preferences).importGrid(requireNotNull(HomeGridTransfer.parse(json.toByteArray())))
        }
        compose.onNodeWithTag("home-shortcut-icon-map", useUnmergedTree = true).assertExists()
    }

    @Test
    fun layoutToggleStartsOffAndPersistsBothChoices() {
        val preferences = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE)
        val store = HomeShortcutPreferences(preferences)
        compose.setContent {
            WearTAKCIVTheme { HomeShortcutLayoutToggle() }
        }

        compose.onNodeWithText("Home Experience").assertExists()
        compose.onNodeWithText("Dashboard").assertExists()
        compose.onNodeWithTag("settings_shortcut_grid").assertIsOff().performClick()
        compose.onNodeWithText("Grid").assertExists()
        compose.onNodeWithTag("settings_shortcut_grid").assertIsOn()
        compose.runOnIdle { org.junit.Assert.assertEquals(HomeLayout.QUADRANTS, store.layout()) }
        compose.onNodeWithTag("settings_shortcut_grid").performClick().assertIsOff()
        compose.onNodeWithText("Dashboard").assertExists()
        compose.runOnIdle { org.junit.Assert.assertEquals(HomeLayout.CLASSIC, store.layout()) }
    }

    @Test
    fun emptySlotCanBeAssignedAndChangedByLongPress() {
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
            }
        }
        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Map"))
        compose.onNodeWithText("Map").performClick()
        compose.onNodeWithText("Map").assertExists()
        compose.onNodeWithTag("home-shortcut-icon-map", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Chat"))
        compose.onNodeWithText("Chat").performClick()
        compose.onNodeWithText("Chat").assertExists()
        compose.onNodeWithTag("home-shortcut-icon-chat", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun gridIconsFillAvailableTileSpace() {
        val store = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        store.save(0, HomeShortcut.MAP)
        store.addSlot(0, SlotDirection.RIGHT, true)
        store.addSlot(1, SlotDirection.RIGHT, true)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        emptyList(), {}, "Connected", "72", {}, false, false, false,
                        devStatusBar = { Text("Status") },
                    )
                }
            }
        }

        listOf("home-shortcut-icon-map", "home-shortcut-add-icon-1", "home-shortcut-add-icon-2")
            .forEachIndexed { index, iconTag ->
                val tile = compose.onNodeWithTag("home-shortcut-$index").fetchSemanticsNode().boundsInRoot
                val icon = compose.onNodeWithTag(iconTag, useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot
                val tileSide = minOf(tile.width, tile.height)
                assertTrue("Icon should fill most of its tile", icon.width > tileSide * 0.7f)
                assertTrue("Icon must remain inside its tile", icon.width < tileSide)
            }
    }

    @Test
    fun shortcutAssignedToAnotherSlotIsDisabledInPicker() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = HomeShortcutPreferences(context.getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE))
        store.save(0, HomeShortcut.MAP)
        store.addSlot(0, SlotDirection.BELOW, true)
        store.save(1, HomeShortcut.CHAT)
        store.addSlot(1, SlotDirection.BELOW, true)
        store.save(2, HomeShortcut.ALERTS)
        store.addSlot(2, SlotDirection.BELOW, true)
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
            }
        }

        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Chat"))
        compose.onNodeWithTag("home-shortcut-option-chat").assertIsNotEnabled()
        compose.onNode(hasTestTag("home-shortcut-option-chat") and hasText("In Other Slot")).assertExists()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasTestTag("home-shortcut-option-map"))
        compose.onNode(hasTestTag("home-shortcut-option-map") and hasText("In This Slot")).assertIsNotEnabled()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasTestTag("home-shortcut-option-alerts"))
        compose.onNodeWithTag("home-shortcut-option-alerts").assertIsNotEnabled()
    }

    @Test
    fun localAndUtcTimeShortcutsCanBeSelectedAndRender() {
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
            }
        }

        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Time (Local)"))
        compose.onNodeWithTag("home-shortcut-option-time-local").assertIsEnabled().performClick()
        compose.onNodeWithTag("home-shortcut-icon-time-local", useUnmergedTree = true).assertDoesNotExist()
        assertClockTime("home-shortcut-time-local")
        compose.onNodeWithText("Local", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").assertContentDescriptionEquals("Time (Local)")

        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Below)").performClick()
        compose.onNodeWithTag("home-shortcut-1").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Time (UTC)"))
        compose.onNodeWithTag("home-shortcut-option-time-utc").assertIsEnabled().performClick()
        compose.onNodeWithTag("home-shortcut-icon-time-utc", useUnmergedTree = true).assertDoesNotExist()
        assertClockTime("home-shortcut-time-utc")
        compose.onNodeWithText("UTC", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-1").assertContentDescriptionEquals("Time (UTC)")
    }

    @Test
    fun devGridTimeShortcutsKeepAccessibleNamesWithoutVisibleLabels() {
        val store = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        store.save(0, HomeShortcut.TIME_LOCAL)
        store.addSlot(0, SlotDirection.BELOW, true)
        store.save(1, HomeShortcut.TIME_UTC)
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(
                    emptyList(), {}, "Connected", "70", {}, false, false, false,
                    devStatusBar = { Text("Status") },
                )
            }
        }

        assertClockTime("home-shortcut-time-local")
        assertClockTime("home-shortcut-time-utc")
        compose.onNodeWithText("Local", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("UTC", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").assertContentDescriptionEquals("Time (Local)")
        compose.onNodeWithTag("home-shortcut-1").assertContentDescriptionEquals("Time (UTC)")
    }

    @Test
    fun pickerOffersAlphabetizeAfterAddButtonAndSortsGrid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = HomeShortcutPreferences(context.getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE))
        store.addSlot(0, SlotDirection.BELOW, true)
        store.save(0, HomeShortcut.MAP)
        store.save(1, HomeShortcut.CHAT)
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "70", {}, false, false, false)
            }
        }
        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        val add = compose.onNodeWithText("Add Button").fetchSemanticsNode().boundsInRoot
        val alphabetize = compose.onNodeWithTag("home-shortcut-alphabetize").fetchSemanticsNode().boundsInRoot
        assertTrue(add.bottom <= alphabetize.top)
        compose.onNodeWithTag("home-shortcut-alphabetize").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(HomeShortcut.CHAT, HomeShortcut.MAP), store.readSlots())
        }
        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNodeWithTag("home-shortcut-alphabetize").assertIsNotEnabled()
    }

    @Test
    fun alphabetizeIsDisabledWhenAssignedShortcutsAreAlreadyOrdered() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = HomeShortcutPreferences(context.getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE))
        store.addSlot(0, SlotDirection.BELOW, true)
        store.addSlot(1, SlotDirection.BELOW, true)
        store.save(0, HomeShortcut.CHAT)
        store.save(2, HomeShortcut.MAP)
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "70", {}, false, false, false)
            }
        }

        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNodeWithTag("home-shortcut-alphabetize").assertIsNotEnabled()
    }

    @Test
    fun timeFormatterUsesRequestedTimeZone() {
        val instant = Instant.parse("2026-01-02T03:04:00Z")

        assertEquals("1904PT", formatHomeShortcutTime(instant, ZoneId.of("America/Los_Angeles")))
        assertEquals("0304Z", formatHomeShortcutTime(instant, ZoneOffset.UTC))
    }

    @Test
    fun zuluTimeHasFourDigitsAndZSuffixIncludingMidnight() {
        assertEquals("1700Z", formatHomeShortcutTime(
            Instant.parse("2026-01-02T17:00:00Z"), ZoneOffset.UTC,
        ))
        assertEquals("0000Z", formatHomeShortcutTime(
            Instant.parse("2026-01-02T00:00:00Z"), ZoneId.of("Etc/UTC"),
        ))
    }

    @Test
    fun centralLocalTimeUsesCtInBothStandardAndDaylightTime() {
        val chicago = ZoneId.of("America/Chicago")
        assertEquals("1700CT", formatHomeShortcutTime(
            Instant.parse("2026-01-02T23:00:00Z"), chicago,
        ))
        assertEquals("1700CT", formatHomeShortcutTime(
            Instant.parse("2026-07-02T22:00:00Z"), chicago,
        ))
        assertEquals("1700CT", formatHomeShortcutTime(
            Instant.parse("2026-01-02T23:00:00Z"), ZoneId.of("US/Central"),
        ))
    }

    @Test
    fun localZoneWithoutGenericShortNameRetainsItsRealZoneSuffix() {
        assertEquals("0304GMT", formatHomeShortcutTime(
            Instant.parse("2026-01-02T03:04:00Z"), ZoneId.of("Europe/London"),
        ))
        assertEquals("0404BST", formatHomeShortcutTime(
            Instant.parse("2026-07-02T03:04:00Z"), ZoneId.of("Europe/London"),
        ))
    }

    @Test
    fun easternLocalTimeUsesEtInBothStandardAndDaylightTime() {
        val eastern = ZoneId.of("America/New_York")
        assertEquals("1700ET", formatHomeShortcutTime(
            Instant.parse("2026-01-02T22:00:00Z"), eastern,
        ))
        assertEquals("1700ET", formatHomeShortcutTime(
            Instant.parse("2026-07-02T21:00:00Z"), eastern,
        ))
    }

    @Test
    fun pacificAndMountainLocalTimesUseGenericShortNamesAcrossDaylightSaving() {
        val pacific = ZoneId.of("America/Los_Angeles")
        assertEquals("1700PT", formatHomeShortcutTime(
            Instant.parse("2026-01-03T01:00:00Z"), pacific,
        ))
        assertEquals("1700PT", formatHomeShortcutTime(
            Instant.parse("2026-07-03T00:00:00Z"), pacific,
        ))
        val mountain = ZoneId.of("America/Denver")
        assertEquals("1700MT", formatHomeShortcutTime(
            Instant.parse("2026-01-03T00:00:00Z"), mountain,
        ))
        assertEquals("1700MT", formatHomeShortcutTime(
            Instant.parse("2026-07-02T23:00:00Z"), mountain,
        ))
        assertEquals("1700MT", formatHomeShortcutTime(
            Instant.parse("2026-07-03T00:00:00Z"), ZoneId.of("America/Phoenix"),
        ))
    }

    @Test
    fun internationalAndFractionalOffsetLocalZonesRemainTimezoneAccurate() {
        assertEquals("1700JST", formatHomeShortcutTime(
            Instant.parse("2026-01-02T08:00:00Z"), ZoneId.of("Asia/Tokyo"),
        ))
        assertEquals("1700IST", formatHomeShortcutTime(
            Instant.parse("2026-01-02T11:30:00Z"), ZoneId.of("Asia/Kolkata"),
        ))
        assertEquals("1700+0545", formatHomeShortcutTime(
            Instant.parse("2026-01-02T11:15:00Z"), ZoneOffset.of("+05:45"),
        ))
    }

    private fun assertClockTime(testTag: String) {
        val text = compose.onNodeWithTag(testTag, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertTrue(text.matches(Regex("[0-9]{4}\\S+")))
    }

    @Test
    fun everyAvailableLocalTimezoneHasCompactTimeAndANonemptySuffix() {
        val instants = listOf(
            Instant.parse("2026-01-02T17:00:00Z"),
            Instant.parse("2026-07-02T17:00:00Z"),
        )
        for (id in ZoneId.getAvailableZoneIds()) {
            val zone = ZoneId.of(id)
            for (instant in instants) {
                val local = instant.atZone(zone)
                val expectedTime = String.format(Locale.ROOT, "%02d%02d", local.hour, local.minute)
                val formatted = formatHomeShortcutTime(instant, zone)
                assertTrue("$id at $instant: $formatted", formatted.startsWith(expectedTime))
                assertTrue("$id at $instant: $formatted", formatted.matches(Regex("[0-9]{4}\\S+")))
            }
        }
    }

    @Test
    fun installedPluginCanBeAssignedAndShowsItsName() {
        val plugin = PluginUI(
            icon = null,
            title = "Example Plugin",
            desc = "",
            loadingStatus = PluginLoadingStatus.LOADED,
            pluginId = "example",
            versionName = "1",
            packageName = "example.plugin",
        )
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(
                    emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                    installedPlugins = listOf(plugin),
                )
            }
        }

        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Example Plugin"))
        compose.onNodeWithText("Example Plugin").performClick()
        compose.onNodeWithText("Example Plugin").assertExists()
        compose.onNodeWithTag("home-shortcut-icon-installed-plugin:example.plugin", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun directionalAddingCreatesOneSlotAtSelectedPosition() {
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
            }
        }

        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNodeWithText("Remove Slot").assertIsNotEnabled()
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Below)").performClick()
        compose.onNodeWithTag("home-shortcut-1").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-1").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Right)").performClick()
        repeat(3) { index -> compose.onNodeWithTag("home-shortcut-$index").assertIsDisplayed() }
        compose.onNodeWithTag("home-shortcut-3").assertDoesNotExist()
        val wide = compose.onNodeWithTag("home-shortcut-0").fetchSemanticsNode().boundsInRoot
        val left = compose.onNodeWithTag("home-shortcut-1").fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithTag("home-shortcut-2").fetchSemanticsNode().boundsInRoot
        assertTrue(wide.width > left.width * 1.8f)
        assertTrue(wide.bottom <= left.top && left.right <= right.left)
        compose.onNodeWithTag("home-shortcut-2").performTouchInput { longClick() }
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Remove Slot"))
        compose.onNodeWithText("Remove Slot").performClick()
        repeat(2) { index -> compose.onNodeWithTag("home-shortcut-$index").assertIsDisplayed() }
        compose.onNodeWithTag("home-shortcut-2").assertDoesNotExist()
    }

    @Test
    fun indicatorsAreSelectableInsteadOfPinnedAboveGrid() {
        var indicatorClicks = 0
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                        devStatusBar = { Text("Four indicators", Modifier.clickable { indicatorClicks++ }) },
                    )
                }
            }
        }

        compose.onNodeWithTag("home-status-bar").assertDoesNotExist()
        compose.onNodeWithText("Four indicators").assertDoesNotExist()
        compose.onNodeWithTag("home-settings").assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-1").assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Statuses"))
        compose.onNodeWithText("Statuses").performClick()
        compose.onNodeWithTag("home-shortcut-indicators", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Four indicators", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Four indicators", useUnmergedTree = true).performClick()
        assertEquals(1, indicatorClicks)
        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNodeWithTag("home-shortcut-picker").assertIsDisplayed()
    }

    @Test
    fun callsignSlotShowsUpdatedCallsign() {
        val callsign = mutableStateOf("ALPHA")
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(
                    emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                    devStatusBar = { Text("Status") },
                    callsign = callsign.value,
                )
            }
        }
        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Callsign"))
        compose.onNodeWithText("Callsign").performClick()
        compose.onNodeWithText("ALPHA").assertIsDisplayed()
        compose.runOnIdle { callsign.value = "BRAVO" }
        compose.onNodeWithText("BRAVO").assertIsDisplayed()
    }

    @Test
    fun statusSlotShowsSelectedMetricAndWarningSeverity() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.save(0, HomeShortcut.STATUS)
        val title = mutableStateOf("Heart rate")
        val value = mutableStateOf("72 bpm")
        val metric = mutableStateOf(TopDisplayMetric.HEART_RATE)
        val warnings = mutableStateOf<List<HomeStatusWarning>>(emptyList())
        var metricClicks = 0
        var warningClicks = 0
        val warning = HomeStatusWarning(
            "warning", TopMetricAlertSource.CRM, "Caution", Utils.AlertChipState.Warning, {},
        )
        val emergency = HomeStatusWarning(
            "emergency", TopMetricAlertSource.PHYSIO, "Emergency", Utils.AlertChipState.Emergency, {},
        )
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        warnings.value, { warningClicks++ }, title.value, value.value,
                        { metricClicks++ }, false, false, false,
                        devStatusBar = { Text("Status") },
                        metric = metric.value,
                    )
                }
            }
        }

        compose.onNodeWithText("Heart rate").assertDoesNotExist()
        compose.onNodeWithText("72 bpm").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-0")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Heart rate: 72 bpm")))
        compose.onNodeWithTag("home-shortcut-0").performClick()
        assertTrue(metricClicks == 1)
        compose.runOnIdle {
            title.value = "Steps"
            value.value = "1234"
            metric.value = TopDisplayMetric.STEPS
            warnings.value = listOf(warning)
        }
        compose.onNodeWithText("Steps").assertIsDisplayed()
        compose.onNodeWithText("1234").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-0")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Caution"))
            .performClick()
        assertTrue(warningClicks == 1)
        org.junit.Assert.assertEquals(Color.Yellow, alertChipColors(warning.chipState))

        compose.runOnIdle { warnings.value = listOf(warning, emergency) }
        compose.onNodeWithText("1234").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-0")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Emergency"))
        org.junit.Assert.assertEquals(Color.Red, alertChipColors(emergency.chipState))
    }

    @Test
    fun physiologicalMetricSlotsHideLabelsButKeepValues() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.save(0, HomeShortcut.STATUS)
        val metric = mutableStateOf(TopDisplayMetric.EXERTION)
        val title = mutableStateOf("Exertion")
        val value = mutableStateOf("50%")
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(
                    emptyList(), {}, title.value, value.value, {}, false, false, false,
                    metric = metric.value,
                )
            }
        }
        listOf(
            Triple(TopDisplayMetric.EXERTION, "Exertion", "50%"),
            Triple(TopDisplayMetric.HEART_RATE, "Heart rate", "72 bpm"),
            Triple(TopDisplayMetric.SKIN_TEMP, "Skin temp", "32°"),
        ).forEach { (nextMetric, nextTitle, nextValue) ->
            compose.runOnIdle { metric.value = nextMetric; title.value = nextTitle; value.value = nextValue }
            compose.onNodeWithText(nextTitle).assertDoesNotExist()
            compose.onNodeWithText(nextValue).assertIsDisplayed()
        }
    }

    @Test
    fun smallWatchShowsThreeColumnsAndAllowsHorizontalScrolling() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                        devStatusBar = { Text("Status") },
                    )
                }
            }
        }
        compose.onNodeWithTag("home-shortcut-0").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Right)").performClick()
        compose.onNodeWithTag("home-shortcut-1").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Right)").assertIsEnabled().performClick()
        val columns = (0..2).map {
            compose.onNodeWithTag("home-shortcut-$it").fetchSemanticsNode().boundsInRoot
        }
        assertTrue(columns.all { it.width >= 48 * compose.density.density })
        assertTrue(columns[0].right <= columns[1].left && columns[1].right <= columns[2].left)
        compose.onNodeWithTag("home-shortcut-2").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Right)").assertIsEnabled().performClick()
        (0..2).forEach { compose.onNodeWithTag("home-shortcut-$it").assertIsDisplayed() }
        compose.onNodeWithTag("home-shortcut-3").assertIsNotDisplayed()
        compose.onNodeWithTag("home-shortcut-grid-scroll").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("home-shortcut-3").assertIsDisplayed()
        compose.onNodeWithTag("home-shortcut-3").performTouchInput { longClick() }
        compose.onNodeWithText("Add Button").performClick()
        compose.onNodeWithText("Add Slot (Right)").assertIsEnabled().performClick()
        compose.onNodeWithTag("home-shortcut-grid-scroll").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("home-shortcut-4").assertIsDisplayed()
    }

    @Test
    fun existingThreeRowLayoutUsesEqualRowHeights() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.addSlot(0, SlotDirection.BELOW, true)
        prefs.addSlot(0, SlotDirection.BELOW, true)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
                }
            }
        }

        val heights = (0..2).map {
            compose.onNodeWithTag("home-shortcut-$it").fetchSemanticsNode().boundsInRoot.height
        }
        assertTrue("Three rows should have equal heights: $heights",
            heights.maxOrNull()!! - heights.minOrNull()!! <= 2f)
    }

    @Test
    fun gridIconsScaleToFillSmallTiles() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.save(0, HomeShortcut.CHAT)
        prefs.addSlot(0, SlotDirection.RIGHT, true)
        prefs.addSlot(1, SlotDirection.RIGHT, true)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                        devStatusBar = { Text("Status") },
                    )
                }
            }
        }

        val tile = compose.onNodeWithTag("home-shortcut-0").fetchSemanticsNode().boundsInRoot
        val icon = compose.onNodeWithTag("home-shortcut-icon-chat", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val emptyTile = compose.onNodeWithTag("home-shortcut-1").fetchSemanticsNode().boundsInRoot
        val addIcon = compose.onNodeWithTag("home-shortcut-add-icon-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(icon.width >= minOf(tile.width, tile.height) * 0.5f)
        assertTrue(icon.width < minOf(tile.width, tile.height))
        assertTrue(addIcon.width >= minOf(emptyTile.width, emptyTile.height) * 0.5f)
        assertTrue(addIcon.width < minOf(emptyTile.width, emptyTile.height))
    }

    @Test
    fun fourSlotDevGridHasNoFixedSettingsButton() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.addSlot(0, SlotDirection.BELOW, true)
        prefs.addSlot(0, SlotDirection.RIGHT, true)
        prefs.addSlot(1, SlotDirection.RIGHT, true)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(192.dp)) {
                    HomeShortcutGrid(
                        emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                        devStatusBar = { Text("Status") },
                    )
                }
            }
        }
        val topLeft = compose.onNodeWithTag("home-shortcut-0").fetchSemanticsNode().boundsInRoot
        val bottomRight = compose.onNodeWithTag("home-shortcut-3").fetchSemanticsNode().boundsInRoot
        assertTrue(topLeft.right <= bottomRight.left && topLeft.bottom <= bottomRight.top)
        compose.onNodeWithTag("home-settings").assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").performClick()
        compose.onNode(hasScrollAction() and hasTestTag("home-shortcut-picker"))
            .performScrollToNode(hasText("Settings"))
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithTag("home-shortcut-icon-settings", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun devShortcutHidesLabelAndCompassShowsActiveTarget() {
        val prefs = HomeShortcutPreferences(
            ApplicationProvider.getApplicationContext<Context>()
                .getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE),
        )
        prefs.save(0, HomeShortcut.MAP)
        val target = Utils.BloodhoundItem(
            target = "Target One", uid = "target", callsign = "Target One", timeReceived = 0,
            distance = 1.0, orientation = 45f, bloodhounding = true,
        )
        compose.setContent {
            WearTAKCIVTheme {
                HomeShortcutGrid(
                    emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false,
                    devStatusBar = { Text("Status") }, activeBloodhound = target,
                )
            }
        }
        compose.onNodeWithText("Map").assertDoesNotExist()
        compose.onNodeWithTag("home-shortcut-0").assertContentDescriptionEquals("Map")
        compose.onNodeWithTag("home-shortcut-icon-map", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { prefs.save(0, HomeShortcut.BLOODHOUND) }
        compose.onNodeWithTag("home-shortcut-compass", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Target One").assertIsDisplayed()
    }

    @Test fun initialSlotFitsSmallRoundScreen() = verifyBounds(192)
    @Test fun initialSlotFitsLargerRoundScreen() = verifyBounds(227)

    private fun verifyBounds(size: Int) {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(size.dp)) {
                    HomeShortcutGrid(emptyList(), {}, "Connected", "Heart rate: 70", {}, false, false, false)
                }
            }
        }
        val density = compose.density.density
        val radius = size * density / 2f
        repeat(INITIAL_HOME_SHORTCUT_COUNT) { index ->
            val bounds = compose.onNodeWithTag("home-shortcut-$index").fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width >= size * density * 0.39f)
            assertTrue(bounds.height >= size * density * 0.39f)
            val x = bounds.center.x - radius
            val y = bounds.center.y - radius
            assertTrue("Shortcut center outside round screen: $bounds", x * x + y * y <= radius * radius + 1)
        }
    }
}
