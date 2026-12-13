package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.rememberNavController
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

    @Test fun serverTitleUsesSingularOnlyForOneServer() {
        assertEquals(R.string.tak_servers, takServerSettingsTitle(0))
        assertEquals(R.string.tak_server, takServerSettingsTitle(1))
        assertEquals(R.string.tak_servers, takServerSettingsTitle(2))
    }

    @Test fun serverDeleteRequiresConfirmationAndRespectsLock() {
        var deleted = 0
        var enabled by mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme { TakServerDeleteAction("Example", enabled) { deleted++ } }
        }
        compose.onNodeWithTag("tak_server_delete").performClick()
        compose.onNodeWithTag("tak_server_delete_cancel").performClick()
        compose.onNodeWithTag("tak_server_delete_confirm").assertDoesNotExist()
        assertEquals(0, deleted)
        compose.onNodeWithTag("tak_server_delete").performClick()
        compose.onNodeWithTag("tak_server_delete_confirm").performClick()
        compose.runOnIdle { assertEquals(1, deleted); enabled = false }
        compose.onNodeWithTag("tak_server_delete").assertIsNotEnabled()
    }

    @Test fun serverNameAndSummaryFitAndServerOpensDirectly() {
        var opens = 0
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    Box(Modifier.width(168.dp)) {
                        WearTAKSplitToggleChip(
                            title = "ODIN-TAKX-SERVER", label = null, checked = true,
                            fitOrWrapTitle = true,
                            minTitleFontSize = 7.sp,
                            appIcon = {
                                Image(painterResource(R.drawable.tak_server_connected), null,
                                    modifier = Modifier.size(16.dp))
                            },
                            onCheckedChange = {}, onClick = { opens++ },
                        )
                    }
                    Box(Modifier.width(168.dp)) {
                        NetworkConnectivityChip(
                            NetworkConnectivityRow("tak", "TAK Servers", "1 Connected, 1 Disabled",
                                true, {}, iconRes = R.drawable.tak_server_connected),
                            false, false, {}, {}, {},
                        )
                    }
                }
            }
        }
        val overflows = mutableListOf<String>()
        listOf("ODIN-TAKX-SERVER", "1 Connected, 1 Disabled").forEach { text ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(layouts)
            }
            assertEquals(text, 1, layouts.single().lineCount)
            if (layouts.single().hasVisualOverflow) overflows += "$text: ${layouts.single()}"
        }
        assertTrue(overflows.joinToString("\n"), overflows.isEmpty())
        compose.onNodeWithText("ODIN-TAKX-SERVER").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun longServerNameWrapsInsteadOfBeingClipped() {
        val name = "ODIN-TAKX-SERVER-EXTRA"
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(168.dp)) {
                    WearTAKSplitToggleChip(
                        title = name, label = null, checked = true,
                        fitOrWrapTitle = true, minTitleFontSize = 7.sp,
                        appIcon = {
                            Image(painterResource(R.drawable.tak_server_connected), null,
                                modifier = Modifier.size(16.dp))
                        },
                        onCheckedChange = {}, onClick = {},
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(name, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun serverSummaryCountsAllStatesAndMasterDisablement() {
        val context = RuntimeEnvironment.getApplication()
        fun summary(master: Boolean, vararg servers: Pair<Boolean, String>, waiting: Boolean = false) =
            takServerCountSummary(context, takServerCounts(master, servers.toList(), waiting), master)
        assertEquals("None", summary(true))
        assertEquals("", summary(false))
        assertEquals("1 Connected, 1 Disabled, 1 Disconnected",
            summary(true, true to connected, false to connected, true to disconnected))
        assertEquals("", summary(false, true to connected, false to connected, true to disconnected))
        assertEquals("1 Connecting, 1 Failed, 1 Off-Wrist",
            summary(true, true to connecting, true to failed, true to disconnected, waiting = true))
    }

    @Test fun disabledTakServerSummaryHidesSubtitleEvenWhenPhoneManaged() {
        var enabled by mutableStateOf(true)
        var bonded by mutableStateOf(false)
        compose.setContent {
            val context = androidx.compose.ui.platform.LocalContext.current
            val summary = takServerCountSummary(
                context, takServerCounts(enabled, listOf(true to connected), false), enabled,
            )
            WearTAKCIVTheme {
                NetworkConnectivityChip(
                    NetworkConnectivityRow("tak", "TAK Servers", summary, enabled, {}),
                    networkPreferencesLocked = false, phoneManagedSettings = bonded,
                    navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                )
            }
        }
        compose.onNodeWithText("1 Connected").assertExists()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithText("1 Connected").assertDoesNotExist()
        compose.onNodeWithText("1 Disabled").assertDoesNotExist()
        compose.runOnIdle { bonded = true }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("Bonded").assertExists()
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
        assertNull(takServerRowStatusLabel(true, true, connected, false))
        assertNull(takServerRowStatusLabel(true, true, connecting, false))
        assertNull(takServerRowStatusLabel(true, true, disconnected, false))
        assertEquals(R.string.tak_status_not_connected, takServerRowIconDescription(true, true, disconnected, false))
        assertEquals(R.string.physio_not_worn, takServerRowStatusLabel(true, true, disconnected, true))
        assertEquals(R.string.tak_status_failed, takServerRowStatusLabel(true, true, failed, false))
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
                    appIcon = {
                        Image(
                            painterResource(R.drawable.tak_server_disconnected),
                            takServerRowIconDescription(enabled, true, status, waiting)?.let { stringResource(it) },
                        )
                    },
                    title = "Test TAK",
                    label = takServerRowStatusLabel(enabled, true, status, waiting)?.let { stringResource(it) },
                    checked = enabled, onCheckedChange = {}, onClick = {},
                )
            }
        }
        compose.onNodeWithText("Off-Wrist").assertExists()
        compose.runOnIdle { waiting = false; status = connected }
        compose.onNodeWithText("Connected").assertDoesNotExist()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
        compose.runOnIdle { status = connecting }
        compose.onNodeWithText("Connecting").assertDoesNotExist()
        compose.runOnIdle { status = disconnected }
        compose.onNodeWithText("Disconnected").assertDoesNotExist()
        compose.onNodeWithContentDescription("Disconnected").assertExists()
        compose.runOnIdle { waiting = true; status = failed }
        compose.onNodeWithText("Failed").assertExists()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
        compose.runOnIdle { enabled = false; status = disconnected }
        compose.onNodeWithText("Switched off").assertDoesNotExist()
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
