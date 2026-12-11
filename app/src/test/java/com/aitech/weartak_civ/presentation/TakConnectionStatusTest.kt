package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.service.TAKConnectService
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TakConnectionStatusTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)
    private val disconnected = TAKConnectService.TAK_SERVER_DISCONNECTED_STRING
    private val connected = TAKConnectService.TAK_SERVER_CONNECTED_STRING
    private val connecting = TAKConnectService.TAK_SERVER_CONNECTING_STRING
    private val failed = TAKConnectService.TAK_SERVER_CONNECTION_FAILED_STRING

    @Test fun serverSummaryCountsActualStatesAndRespondsToChanges() {
        val context = RuntimeEnvironment.getApplication()
        fun summary(master: Boolean, vararg servers: Pair<Boolean, String>, waiting: Boolean = false) =
            takServerCountSummary(context, takServerCounts(master, servers.toList(), waiting))
        assertEquals("No server configured", summary(true))
        assertEquals("3 Connected", summary(true, true to connected, true to connected, true to connected))
        assertEquals("1 Connected, 1 Disabled, 1 Disconnected",
            summary(true, true to connected, false to connected, true to disconnected))
        assertEquals("3 Disabled", summary(false, true to connected, false to connected, true to disconnected))
        assertEquals("1 Connecting, 1 Failed, 1 Off-Wrist",
            summary(true, true to connecting, true to failed, true to disconnected, waiting = true))
    }

    @Test fun serverSummariesFitOneLineInNetworkSettings() {
        val summary = "1 Connected, 1 Failed"
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    NetworkConnectivityChip(
                        NetworkConnectivityRow("tak", "Servers", summary, true, {}),
                        networkPreferencesLocked = false, phoneManagedSettings = false,
                        navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                        appIcon = {}, blockTakSettingsWhenNetworkLocked = false,
                    )
                    NetworkConnectivityChip(
                        NetworkConnectivityRow("tak", "Servers", summary, true, {}),
                        networkPreferencesLocked = false, phoneManagedSettings = false,
                        navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                    )
                }
            }
        }
        val nodes = compose.onAllNodes(androidx.compose.ui.test.hasText(summary), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals(2, nodes.size)
        nodes.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
            assertEquals(1, layouts.single().lineCount)
            assertFalse(layouts.single().hasVisualOverflow)
        }
        val titles = compose.onAllNodes(androidx.compose.ui.test.hasText("Servers"), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals(2, titles.size)
        titles.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
            assertEquals(1, layouts.single().lineCount)
            assertFalse(layouts.single().hasVisualOverflow)
        }
    }

    @Test fun selectorOpensDetailsTogglesAndKeepsDeleteWithoutEditAction() {
        var details = 0
        var deletes = 0
        var enabled by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                TakServerSelector("server", "Test server", "Disabled", enabled, {},
                    { enabled = it }, { details++ }, { deletes++ })
            }
        }
        compose.onNodeWithText("Test server").performClick()
        compose.runOnIdle { assertEquals(1, details) }
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertTrue(enabled); assertEquals(1, details) }
        compose.onNodeWithTag("server_edit").assertDoesNotExist()
        val actions = compose.onNodeWithTag("server").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle {
            assertEquals(listOf("Delete"), actions.map { it.label })
            assertTrue(actions.single().action())
            assertEquals(1, deletes)
        }
    }

    @Test fun onlyEnabledDisconnectedServersInBatchingGapShowOffWrist() {
        assertEquals(R.string.physio_not_worn, takServerStatusLabel(true, disconnected, true))
        assertEquals(R.string.tak_status_connected, takServerStatusLabel(true, connected, true))
        assertEquals(R.string.plugin_route_connecting, takServerStatusLabel(true, connecting, true))
        assertEquals(R.string.tak_status_failed, takServerStatusLabel(true, failed, true))
        assertEquals(R.string.tak_status_off, takServerStatusLabel(false, disconnected, true))
        assertEquals(R.string.tak_status_not_connected, takServerStatusLabel(true, disconnected, false))
    }

    @Test fun networkSubtitleRequiresEnabledServersAndErrorsBeatScheduledGaps() {
        assertEquals(R.string.physio_not_worn, takNetworkStatusOverride(true,
            listOf(disconnected, disconnected), true))
        assertNull(takNetworkStatusOverride(true, listOf(connected), false))
        assertNull(takNetworkStatusOverride(true, listOf(connecting), false))
        assertNull(takNetworkStatusOverride(true, listOf(disconnected), false))
        assertNull(takNetworkStatusOverride(false, listOf(disconnected), true))
        assertNull(takNetworkStatusOverride(true, emptyList(), true))
        assertNull(takNetworkStatusOverride(true, listOf(disconnected, connected), true))
        assertEquals(R.string.tak_status_failed, takNetworkStatusOverride(true,
            listOf(disconnected, failed, connected), true))
    }

    @Test fun disabledRowsHideStatusWithoutHidingMasterOffForEnabledServers() {
        assertNull(takServerRowStatusLabel(false, true, connected, false))
        assertNull(takServerRowStatusLabel(false, false, disconnected, false))
        assertEquals(R.string.tak_status_off, takServerRowStatusLabel(true, false, connected, false))
        assertEquals(R.string.tak_status_connected, takServerRowStatusLabel(true, true, connected, false))
        assertNull(sitxMainNetworkStatus(false))
        assertEquals(R.string.enabled, sitxMainNetworkStatus(true))
    }

    @Test fun renderedServerSubtitleUpdatesForWindowsChargingErrorsAndDisablement() {
        var waiting by mutableStateOf(true)
        var status by mutableStateOf(disconnected)
        var enabled by mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme {
                WearTAKSplitToggleChip(
                    title = "Test TAK",
                    label = takServerRowStatusLabel(enabled, true, status, waiting)?.let { stringResource(it) },
                    checked = enabled, onCheckedChange = {}, onClick = {},
                )
            }
        }
        compose.onNodeWithText("Off-Wrist").assertExists()
        compose.runOnIdle { waiting = false; status = connected }
        compose.onNodeWithText("Connected").assertExists()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
        compose.runOnIdle { status = disconnected }
        compose.onNodeWithText("Disconnected").assertExists()
        compose.runOnIdle { status = connecting }
        compose.onNodeWithText("Connecting").assertExists()
        compose.runOnIdle { waiting = true; status = failed }
        compose.onNodeWithText("Failed").assertExists()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
        compose.runOnIdle { enabled = false; status = disconnected }
        compose.onNodeWithText("Switched off").assertDoesNotExist()
        compose.onNodeWithText("Disconnected").assertDoesNotExist()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("Disconnected").assertExists()
    }

    @Test fun sitxSubtitleAppearsOnlyWhenEnabled() {
        var enabled by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                WearTAKTitleChipWithState(
                    route = "sitx_tak_screen", title = "Sit(x)",
                    state = sitxMainNetworkStatus(enabled)?.let { stringResource(it) }.orEmpty(),
                    navController = rememberNavController(),
                )
            }
        }
        compose.onNodeWithText("Disabled").assertDoesNotExist()
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("Enabled").assertExists()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithText("Enabled").assertDoesNotExist()
    }

    @Test fun serverNameFitsOneLineWithStatusAndIcon() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(178.dp)) {
                    WearTAKSplitToggleChip(
                        appIcon = { Box(Modifier.size(22.dp)) },
                        title = "ODIN-TAKX-SERVER",
                        label = "Disabled",
                        checked = false,
                        onCheckedChange = {},
                        onClick = {},
                        compactTitle = true,
                        iconInSecondaryLabel = true,
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText("ODIN-TAKX-SERVER", useUnmergedTree = true)
            .fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertEquals("layout=${layouts.single()}", 1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithText("Disabled").assertExists()
    }

    @Test fun networkRowRendersOffWristAndRetainsFailurePriority() {
        var statuses by mutableStateOf(listOf(disconnected))
        var waiting by mutableStateOf(true)
        compose.setContent {
            val override = takNetworkStatusOverride(true, statuses, waiting)
            val subtitle = override?.let { stringResource(it) } ?: "0/1"
            WearTAKCIVTheme {
                NetworkConnectivityChip(
                    NetworkConnectivityRow("tak", "TAK Servers", subtitle, true, {},
                        statusDescription = subtitle),
                    networkPreferencesLocked = false, phoneManagedSettings = false,
                    navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                )
            }
        }
        compose.onNodeWithText("Off-Wrist").assertExists()
        compose.runOnIdle { statuses = listOf(failed) }
        compose.onNodeWithText("Failed").assertExists()
        compose.runOnIdle { statuses = listOf(disconnected); waiting = false }
        compose.onNodeWithText("0/1").assertExists()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
    }
}
