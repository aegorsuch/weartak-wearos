package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.model.TakMission
import com.aitech.weartak_civ.data.model.TakMissionState
import com.aitech.weartak_civ.data.model.TakMissionStatus
import com.aitech.weartak_civ.data.model.TakServerMissions
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PluginBondLockTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    private val lockedKinds = setOf(BuiltInPlugin.DITTO, BuiltInPlugin.EVERYWHERE_COMMS,
        BuiltInPlugin.SOMEWEAR_LABS, BuiltInPlugin.DATA_SYNC)

    @Test fun onlyFourStableBuiltInIdsAreBondLocked() {
        assertEquals(lockedKinds, BuiltInPlugin.entries.filter { it.locksDuringPhoneManagement }.toSet())
    }

    @Test fun dataSyncCountUpdatesWithoutMistakingUnloadedServersForZero() {
        fun server(id: String, status: TakMissionStatus, vararg subscribed: Boolean) =
            TakServerMissions(id, id, "$id.example", subscribed.mapIndexed { index, joined ->
                TakMissionState(TakMission("mission-$index"), subscribed = joined)
            }, status)
        var servers by mutableStateOf(emptyList<TakServerMissions>())
        var configuredServerIds by mutableStateOf<Set<String?>>(setOf("one", "two"))
        var enabled by mutableStateOf(true)
        var bonded by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                DataSyncPluginChip(servers, configuredServerIds, bonded, enabled, { enabled = it }, {})
            }
        }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.runOnIdle {
            servers = listOf(server("one", TakMissionStatus.READY, true, false),
                server("two", TakMissionStatus.READY, true))
        }
        compose.onNodeWithText("2 Missions").assertExists()
        compose.runOnIdle { servers = listOf(server("one", TakMissionStatus.READY, true)) }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.onNodeWithText("1 Mission").assertDoesNotExist()
        compose.runOnIdle { configuredServerIds = setOf("one") }
        compose.onNodeWithText("1 Mission").assertExists()
        compose.runOnIdle { configuredServerIds = setOf("one", null) }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.runOnIdle { configuredServerIds = setOf("one") }
        compose.runOnIdle { servers = listOf(server("one", TakMissionStatus.LOADING)) }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.onNodeWithText("0 Missions").assertDoesNotExist()
        compose.runOnIdle {
            configuredServerIds = setOf("one", "two")
            servers = listOf(server("one", TakMissionStatus.READY, true),
                server("two", TakMissionStatus.ERROR))
        }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.onNodeWithText("1 Mission").assertDoesNotExist()
        compose.runOnIdle {
            configuredServerIds = setOf("one")
            servers = listOf(server("one", TakMissionStatus.EMPTY))
        }
        compose.onNodeWithText("0 Missions").assertExists()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithText("0 Missions").assertDoesNotExist()
        compose.onNodeWithText("Paused; subscriptions and content retained").assertDoesNotExist()
        compose.runOnIdle { enabled = true; bonded = true }
        compose.onNodeWithText("Bonded").assertExists()
        compose.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test fun esriAndTabletCommandAlwaysHideSubtitlesAndRemainToggleable() {
        var kind by mutableStateOf(BuiltInPlugin.ESRI)
        var enabled by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                BuiltInPluginToggleChip(kind, false, "Integration", "Status", enabled,
                    { enabled = it }, {})
            }
        }
        for (next in listOf(BuiltInPlugin.ESRI, BuiltInPlugin.TABLET_COMMAND)) {
            compose.runOnIdle { kind = next; enabled = false }
            compose.onNodeWithText("Status").assertDoesNotExist()
            compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
            compose.onNodeWithText("Status").assertDoesNotExist()
            compose.onNode(isToggleable()).performClick().assertIsOff()
        }
    }

    @Test fun dataSyncServerHeadingOmitsUnknownCount() {
        var server by mutableStateOf(TakServerMissions("one", "Server", "host",
            listOf(TakMissionState(TakMission("one"), subscribed = true)), TakMissionStatus.READY))
        compose.setContent { Text(dataSyncServerHeading(server)) }
        compose.onNodeWithText("Server (1)").assertExists()
        compose.runOnIdle { server = server.copy(status = TakMissionStatus.ERROR) }
        compose.onNodeWithText("Server").assertExists()
        compose.onNodeWithText("Server (1)").assertDoesNotExist()
    }

    @Test fun commandsWithoutSubtitleRemainToggleableAndOpenDetails() {
        var checked by mutableStateOf(false)
        var details = 0
        compose.setContent {
            WearTAKCIVTheme {
                BuiltInPluginToggleChip(BuiltInPlugin.COMMANDS, false, "Commands", null, checked,
                    { checked = it }, { details++ })
            }
        }
        compose.onNodeWithText("Commands").assertIsDisplayed().performClick()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(1, details) }
    }

    @Test fun installedPluginNameFitsOneLineOnRoundWatch() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(168.dp)) {
                    WearTAKSplitToggleChip(
                        appIcon = { Box(Modifier.size(25.dp)) },
                        title = "Jumpmaster Dev", label = null, checked = true,
                        onCheckedChange = {}, onClick = {}, fitOrWrapTitle = true,
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Jumpmaster Dev", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun pluginNamesWrapAtLargerFontScales() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                WearTAKCIVTheme {
                    Box(Modifier.width(168.dp)) {
                        WearTAKSplitToggleChip(
                            appIcon = { Box(Modifier.size(25.dp)) },
                            title = "Jumpmaster Dev", label = null, checked = true,
                            onCheckedChange = {}, onClick = {}, fitOrWrapTitle = true,
                        )
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Jumpmaster Dev", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount > 1)
        assertEquals(14.sp, layouts.single().layoutInput.style.fontSize)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun bondDisablesBothActionsReplacesAccessibleSubtitleAndReleaseRestoresIt() {
        var kind by mutableStateOf(BuiltInPlugin.DITTO)
        var bonded by mutableStateOf(false)
        var original by mutableStateOf("Original status")
        var checked by mutableStateOf(true)
        var toggles = 0
        var details = 0
        compose.setContent {
            WearTAKCIVTheme {
                BuiltInPluginToggleChip(kind, bonded, "Transport", original, checked,
                    { checked = it; toggles++ }, { details++ })
            }
        }
        for (next in lockedKinds) {
            for (subtitle in listOf("Original status", "")) {
                compose.runOnIdle { kind = next; original = subtitle; bonded = true; checked = true }
                compose.onNodeWithText("Bonded").assertIsDisplayed()
                if (subtitle.isNotEmpty()) compose.onNodeWithText(subtitle).assertDoesNotExist()
                compose.onNode(isToggleable()).assertIsOn().assertIsNotEnabled()
                    .performTouchInput { click() }
                compose.onNodeWithText("Transport").assertIsNotEnabled().performTouchInput { click() }
                compose.runOnIdle { assertEquals(0, toggles); assertEquals(0, details) }
                compose.onAllNodes(hasText("Bonded")).assertCountEquals(1)
                compose.runOnIdle { bonded = false }
                compose.onNodeWithText("Bonded").assertDoesNotExist()
                if (subtitle.isNotEmpty()) compose.onNodeWithText(subtitle).assertIsDisplayed()
                compose.onNodeWithText("Transport").assertIsEnabled()
                compose.onNode(isToggleable()).assertIsEnabled().assertIsOn()
            }
        }
        compose.onNode(isToggleable()).performClick().assertIsOff()
        compose.onNodeWithText("Transport").performClick()
        compose.runOnIdle { assertEquals(1, toggles); assertEquals(1, details) }
    }

    @Test fun otherBuiltInsAndCompanionRemainToggleableWithOriginalSubtitles() {
        var kind by mutableStateOf(BuiltInPlugin.COMMANDS)
        var checked by mutableStateOf(true)
        var toggles = 0
        var details = 0
        compose.setContent {
            WearTAKCIVTheme {
                if (kind == BuiltInPlugin.COMPANION) {
                    CompanionPluginChip(checked, "Original status", { checked = it; toggles++ }, { details++ })
                } else BuiltInPluginToggleChip(kind, true, "Other entry", "Original status", checked,
                    { checked = it; toggles++ }, { details++ })
            }
        }
        for (next in BuiltInPlugin.entries.filterNot { it in lockedKinds }) {
            compose.runOnIdle { kind = next; checked = true }
            compose.onNodeWithText("Bonded").assertDoesNotExist()
            if (next == BuiltInPlugin.ESRI || next == BuiltInPlugin.TABLET_COMMAND) {
                compose.onNodeWithText("Original status").assertDoesNotExist()
                compose.onNodeWithText("Other entry").assertIsEnabled().performClick()
            } else {
                compose.onNodeWithText("Original status").assertIsDisplayed().assertIsEnabled().performClick()
            }
            compose.onNode(isToggleable()).assertIsEnabled().performClick().assertIsOff()
        }
        compose.runOnIdle {
            assertEquals(BuiltInPlugin.entries.size - lockedKinds.size, toggles)
            assertEquals(toggles, details)
        }
    }

    @Test fun audioDetectorRowsKeepPrimaryActionsAndInstalledPluginManagement() {
        var kind by mutableStateOf(BuiltInPlugin.DART)
        var installed by mutableStateOf(false)
        var checked by mutableStateOf(false)
        var toggles = 0
        var details = 0
        var uninstalls = 0
        var infos = 0
        compose.setContent {
            WearTAKCIVTheme {
                AudioDetectorPluginChip(
                    kind = kind,
                    title = kind.name,
                    phoneManagedSettings = false,
                    checked = checked,
                    installed = installed,
                    onCheckedChange = { checked = it; toggles++ },
                    onDetails = { details++ },
                    onUninstall = { uninstalls++ },
                    onInfo = { infos++ },
                )
            }
        }
        for (next in listOf(BuiltInPlugin.DART, BuiltInPlugin.FALCON)) {
            compose.runOnIdle { kind = next; installed = false; checked = false }
            val tag = "settings_plugin_${next.name.lowercase(Locale.ROOT)}_management"
            compose.onNodeWithTag(tag).assertDoesNotExist()
            compose.onNodeWithText(next.name).performClick()
            compose.onNode(isToggleable()).performClick().assertIsOn()
            compose.runOnIdle { installed = true }
            val actions = compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle {
                assertEquals(listOf("Delete", "Edit"), actions.map { it.label })
                assertTrue(actions[0].action())
                assertTrue(actions[1].action())
            }
        }
        compose.runOnIdle {
            assertEquals(2, toggles)
            assertEquals(2, details)
            assertEquals(2, uninstalls)
            assertEquals(2, infos)
        }
    }

    @Test fun bloodhoundMenuLabelIsRenamedInEverySupportedLocale() {
        val context = RuntimeEnvironment.getApplication()
        for (language in listOf("en", "ar", "de", "es", "fr", "ja", "ko", "tr", "vi", "zh")) {
            val configuration = android.content.res.Configuration(context.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(language))
            val localized = context.createConfigurationContext(configuration)
            assertEquals(language, "Bloodhound", localized.getString(R.string.bloodhound_compass))
        }
    }

    @Test fun bondedPluginLabelsFit192dpRound() = verifyFit(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun bondedPluginLabelsFit227dpRound() = verifyFit(227)

    private fun verifyFit(size: Int) {
        val names = mapOf(BuiltInPlugin.DITTO to "Ditto Edge Sync",
            BuiltInPlugin.EVERYWHERE_COMMS to "Everywhere",
            BuiltInPlugin.SOMEWEAR_LABS to "Somewear Labs", BuiltInPlugin.DATA_SYNC to "Data Sync")
        var kind by mutableStateOf(BuiltInPlugin.DITTO)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(size.dp).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center) {
                    BuiltInPluginToggleChip(kind, true, names.getValue(kind), "Original status",
                        true, {}, {})
                }
            }
        }
        for (next in lockedKinds) {
            compose.runOnIdle { kind = next }
            compose.onNodeWithText(names.getValue(next), useUnmergedTree = true).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("Bonded", useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("Bonded overflows at $size", layouts.single().hasVisualOverflow)
        }
    }
}
