package com.aitech.weartak_civ.presentation

import android.app.Application
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.defaultConnectionPriority
import com.aitech.weartak_civ.data.moveConnectionPriority
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectionStatusPriorityUiTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun reorderAndResetWorkOn192dpRound() = verifyOrdering()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun reorderAndResetWorkOn227dpRound() = verifyOrdering()

    private fun verifyOrdering() {
        var priority by mutableStateOf(defaultConnectionPriority)
        val pluginKey = pluginRoutePriorityKey("atom", "mesh")
        val pluginName = "ATOM: Meshtastic"
        compose.setContent {
            ConnectionStatusPriorityPage(priority, mapOf(pluginKey to pluginName),
                onMove = { available, key, offset ->
                    priority = moveConnectionPriority(priority, available, key, offset)
                }, onReset = { priority = defaultConnectionPriority }, onBack = {})
        }
        compose.onNodeWithText("Network Prefs List").assertExists()
        val layouts = mutableListOf<TextLayoutResult>()
        val title = compose.onNodeWithText("Network Prefs List").fetchSemanticsNode()
        assertTrue(title.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertEquals("layout=${layouts.single()}", 1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithContentDescription("Reset priority").assertExists().assertIsEnabled()
        compose.onNodeWithText("First active entry supplies the home icon. Connected and connecting entries can be moved separately. Disconnected is always the fallback.").assertDoesNotExist()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToKey("tak")
        compose.onNodeWithText("2. TAK Servers").assertExists()
        list.performScrollToKey("sitx")
        compose.onNodeWithText("3. Sit(x) TAK").assertExists()
        list.performScrollToKey("companion")
        compose.onNodeWithContentDescription("Move WearTAK Companion up").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move WearTAK Companion down").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals("tak", priority.first())
            assertEquals("companion", priority[1])
        }
        list.performScrollToKey("ditto")
        compose.onNodeWithContentDescription("Move Ditto Edge Sync up").assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(priority.indexOf("ditto") < priority.indexOf("multicast")) }
        list.performScrollToKey(pluginKey)
        compose.onNodeWithContentDescription("Move $pluginName down").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move $pluginName up").performClick()
        compose.runOnIdle { assertTrue(priority.indexOf(pluginKey) < priority.indexOf("multicast")) }
        list.performScrollToIndex(0)
        compose.onNodeWithContentDescription("Reset priority").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(defaultConnectionPriority, priority) }
    }

    @Test fun homePluginIconAnnouncesSelectedRouteInsteadOfCompanionAndChangesLive() {
        var status by mutableStateOf(HomeConnectionStatus(
            "plugin:atom:mesh", R.drawable.tak_server_connected, R.string.main_network_prefs,
            R.string.plugin_route_connected, "ATOM: Meshtastic", ColorDrawable(Color.RED)))
        compose.setContent { WearTAKCIVTheme { HomeConnectionIcon(status, Modifier.size(25.dp)) } }
        compose.onNodeWithContentDescription("ATOM: Meshtastic, Connected. Open Network Prefs")
            .assertIsDisplayed()
        compose.runOnIdle {
            status = HomeConnectionStatus("ditto", R.drawable.ic_integration_ditto,
                R.string.ditto, R.string.ditto_sync_active)
        }
        compose.onNodeWithContentDescription("Ditto Edge Sync, Sync active. Open Network Prefs")
            .assertIsDisplayed()
        compose.onNodeWithContentDescription("ATOM: Meshtastic, Connected. Open Network Prefs")
            .assertDoesNotExist()
    }

    @Test fun reportingPluginWithoutToggleShowsReadOnlyLiveStatus() {
        var subtitle by mutableStateOf("Meshtastic: Connecting")
        compose.setContent { WearTAKCIVTheme {
            NetworkConnectivityChip(
                NetworkConnectivityRow("plugin:atom", "ATOM", subtitle, true, {},
                    toggleAvailable = false),
                false, false, {}, {}, {})
        } }
        compose.onNodeWithText("Meshtastic: Connecting").assertIsDisplayed()
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
        compose.runOnIdle { subtitle = "Meshtastic: Connected" }
        compose.onNodeWithText("Meshtastic: Connected").assertIsDisplayed()
    }
}
