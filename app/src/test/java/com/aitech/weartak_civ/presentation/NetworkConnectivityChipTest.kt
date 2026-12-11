package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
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
class NetworkConnectivityChipTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    private val key = mutableStateOf("tak")
    private val checked = mutableStateOf(true)
    private val networkLocked = mutableStateOf(false)
    private val phoneManaged = mutableStateOf(false)
    private val routes = mutableListOf<String>()
    private var toggles = 0
    private var phoneNotices = 0
    private var lockNotices = 0

    private fun render() {
        compose.setContent {
            WearTAKCIVTheme {
                NetworkConnectivityChip(
                    row = NetworkConnectivityRow(key.value, "Transport", "Subtitle", checked.value,
                        { checked.value = it; toggles++ }, statusDescription = "Connected"),
                    networkPreferencesLocked = networkLocked.value,
                    phoneManagedSettings = phoneManaged.value,
                    navigate = { routes += it },
                    showPhoneManagedNotice = { phoneNotices++ },
                    showNetworkLockedNotice = { lockNotices++ }
                )
            }

        }
    }

    @Test fun switchedOffTakAndSitxHideSubtitleButOtherRowsKeepTheirs() {
        render()
        for (transport in listOf("tak", "sitx")) {
            compose.runOnIdle { key.value = transport; checked.value = true; phoneManaged.value = false }
            compose.onNodeWithText("Subtitle").assertIsDisplayed()
            compose.runOnIdle { checked.value = false }
            compose.onNodeWithText("Subtitle").assertDoesNotExist()
            compose.runOnIdle { phoneManaged.value = true }
            compose.onNodeWithText("Subtitle").assertDoesNotExist()
            compose.onNodeWithText("Bonded").assertDoesNotExist()
        }
        compose.runOnIdle { key.value = "multicast"; phoneManaged.value = false }
        compose.onNodeWithText("Subtitle").assertIsDisplayed()
    }

    @Test fun sitxRowsShowUnconfiguredWhenEnabledIncludingWhenPhoneManaged() {
        var enabled by mutableStateOf(true)
        var configured by mutableStateOf(false)
        var hasGroup by mutableStateOf(false)
        var managed by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                val context = androidx.compose.ui.platform.LocalContext.current
                val checklistStatus = sitxNetworkStatus(enabled, configured, hasGroup, false, false)
                    ?.let(context::getString).orEmpty()
                val mainStatus = sitxMainNetworkStatus(enabled, configured, hasGroup)
                    ?.let(context::getString).orEmpty()
                androidx.compose.foundation.layout.Column {
                    for (status in listOf(checklistStatus, mainStatus)) {
                        NetworkConnectivityChip(
                            row = NetworkConnectivityRow("sitx", "Sit(x) TAK", status, enabled, {},
                                showSubtitleWhenPhoneManaged = enabled && (!configured || !hasGroup)),
                            networkPreferencesLocked = false,
                            phoneManagedSettings = managed,
                            navigate = {},
                            showPhoneManagedNotice = {},
                            showNetworkLockedNotice = {},
                        )
                    }
                }
            }
        }
        compose.onAllNodesWithText("Unconfigured").assertCountEquals(2)
        compose.runOnIdle { managed = true }
        compose.onAllNodesWithText("Unconfigured").assertCountEquals(2)
        compose.runOnIdle { configured = true }
        compose.onAllNodesWithText("Unconfigured").assertCountEquals(2)
        compose.runOnIdle { managed = false; hasGroup = true }
        compose.onAllNodesWithText("Unconfigured").assertCountEquals(0)
        compose.onNodeWithText("Enabled").assertExists()
        compose.runOnIdle { configured = false; enabled = false }
        compose.onAllNodesWithText("Unconfigured").assertCountEquals(0)
    }

    @Test fun everyBuiltInLabelRoutesWithoutTogglingAndSwitchOnlyToggles() {
        render()
        val expected = mapOf("tak" to "tak_servers", "companion" to COMPANION_DETAILS_ROUTE,
            "multicast" to "tak_sa_multicast", "sitx" to "sitx_tak_screen")
        expected.forEach { (transport, destination) ->
            compose.runOnIdle { key.value = transport; checked.value = true }
            val before = toggles
            compose.onNodeWithTag("network_${transport}_settings").performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(destination, routes.last())
                assertTrue(checked.value)
                assertEquals(before, toggles)
            }
            val navigations = routes.size
            compose.onNodeWithTag("network_${transport}_toggle").assertIsOn().performTouchInput { click() }
            compose.onNodeWithTag("network_${transport}_toggle").assertIsOff()
            compose.runOnIdle {
                assertEquals(navigations, routes.size)
                assertEquals(before + 1, toggles)
            }
        }
    }

    @Test fun separateActionsAnnounceSettingsAndToggleStateWithStatusAndHave48dpTargets() {
        render()
        compose.onNodeWithText("Subtitle").assertIsDisplayed()
        val label = compose.onNodeWithText("Transport")
        label.assert(SemanticsMatcher("named navigation action") {
            it.config[SemanticsActions.OnClick].label == "Open Transport settings"
        })
        val toggle = compose.onNode(isToggleable())
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On, Connected"))
        toggle.assertContentDescriptionEquals("Transport")
        for (target in listOf(label, toggle)) {
            val bounds = target.getUnclippedBoundsInRoot()
            assertTrue("bounds $bounds", (bounds.right - bounds.left).value >= 48f)
            assertTrue("bounds $bounds", (bounds.bottom - bounds.top).value >= 48f)
        }
        toggle.performClick().assertIsOff()
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off, Connected"))
    }

    @Test fun eitherLockDisablesTransportSwitchesButKeepsNonServerNavigation() {
        render()
        for (managed in listOf(false, true)) {
            for (transport in listOf("multicast", "sitx")) {
                compose.runOnIdle {
                    key.value = transport
                    phoneManaged.value = managed
                    networkLocked.value = !managed
                }
                compose.onNode(isToggleable()).assertIsNotEnabled().assertIsOn()
                    .performTouchInput { click() }
                compose.onNodeWithText("Transport").assertIsEnabled().performClick()
                compose.runOnIdle {
                    assertEquals(networkSettingsRoute(transport), routes.last())
                    assertEquals(0, toggles)
                    assertTrue(checked.value)
                }
            }
        }
    }

    @Test fun lockedServerLabelShowsExistingNoticeInsteadOfNavigating() {
        render()
        compose.runOnIdle { phoneManaged.value = true }
        compose.onNodeWithText("Transport").performClick()
        compose.onNode(isToggleable()).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, phoneNotices)
            assertTrue(routes.isEmpty())
            assertEquals(0, toggles)
            phoneManaged.value = false
            networkLocked.value = true
        }

        compose.onNodeWithText("Transport").performClick()
        compose.runOnIdle {
            assertEquals(1, lockNotices)
            assertTrue(routes.isEmpty())
            assertEquals(0, toggles)
        }
    }

    @Test fun outerServerControlKeepsDetailsAccessibleWhenNetworkIsLocked() {
        compose.setContent {
            WearTAKCIVTheme {
                NetworkConnectivityChip(
                    row = NetworkConnectivityRow("tak", "TAK Servers", "1 Connected", checked.value,
                        { checked.value = it; toggles++ }),
                    networkPreferencesLocked = networkLocked.value,
                    phoneManagedSettings = phoneManaged.value,
                    navigate = { routes += it },
                    showPhoneManagedNotice = { phoneNotices++ },
                    showNetworkLockedNotice = { lockNotices++ },
                    blockTakSettingsWhenNetworkLocked = false,
                )
            }
        }
        compose.onNode(hasContentDescription("TAK Servers") and !isToggleable(), useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithTag("network_tak_toggle").performClick().assertIsOff()
        compose.runOnIdle { assertEquals(1, toggles); networkLocked.value = true }
        compose.onNodeWithTag("network_tak_toggle").assertIsNotEnabled()
        compose.onNodeWithTag("network_tak_settings").performClick()
        compose.runOnIdle {
            assertEquals(listOf("tak_servers"), routes)
            assertEquals(0, lockNotices)
            networkLocked.value = false
            phoneManaged.value = true
        }

        compose.onNodeWithTag("network_tak_toggle").assertIsNotEnabled()
        compose.onNodeWithTag("network_tak_settings").performClick()
        compose.runOnIdle { assertEquals(1, phoneNotices); assertEquals(1, routes.size) }
    }

    @Test fun outerMulticastControlShowsChecklistIcon() {
        compose.setContent {
            WearTAKCIVTheme {
                MulticastNetworkPreference(
                    enabled = checked.value,
                    phoneManagedSettings = phoneManaged.value,
                    networkPreferencesLocked = false,
                    onCheckedChange = { checked.value = it },
                    navController = rememberNavController(),
                    showPhoneManagedNotice = {}
                )
            }
        }
        val title = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
            .getString(com.aitech.weartak_civ.R.string.tak_sa_multicast)
        compose.onNode(hasContentDescription(title) and !isToggleable(), useUnmergedTree = true)
            .assertExists()
    }

    @Test fun pluginWithoutDestinationRetainsToggleOnlyAndLocks() {
        key.value = "plugin:example"
        render()
        compose.onNodeWithText("Transport").performClick().assertIsOff()
        compose.runOnIdle {
            assertNull(networkSettingsRoute(key.value))
            assertTrue(routes.isEmpty())
            assertEquals(1, toggles)
            networkLocked.value = true
        }
        compose.onNode(isToggleable()).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, toggles); networkLocked.value = false; phoneManaged.value = true }
        compose.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test fun companionKeepsOriginalStatusDuringBondButRespectsPolicyLock() {
        key.value = "companion"
        phoneManaged.value = true
        render()
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.onNodeWithText("Subtitle").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsEnabled().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On, Connected"))
        compose.runOnIdle { networkLocked.value = true }
        compose.onNode(isToggleable()).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, toggles) }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
    }

    @Test fun companionNameFitsSmallRoundScreen() = verifyCompanionNameFits()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun companionNameFitsLargerRoundScreen() = verifyCompanionNameFits()

    @Test fun companionTitleFallsBackAndRecoversAsWidthChanges() {
        var width by mutableStateOf(192)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(width.dp)) {
                    NetworkConnectivityChip(
                        NetworkConnectivityRow("companion", "WearTAK Companion", "", false, {}),
                        networkPreferencesLocked = false, phoneManagedSettings = false,
                        navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                    )
                }
            }
        }
        fun assertLayout(singleLine: Boolean) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("WearTAK Companion").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(layouts)
            }
            compose.runOnIdle {
                assertEquals(singleLine, layouts.last().lineCount == 1)
                assertFalse(layouts.last().hasVisualOverflow)
            }
        }
        assertLayout(true)
        compose.runOnIdle { width = 178 }
        assertLayout(false)
        compose.runOnIdle { width = 192 }
        assertLayout(true)
    }

    @Test fun enlargedFontRetainsMultilineTitle() {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                WearTAKCIVTheme {
                    NetworkConnectivityChip(
                        NetworkConnectivityRow("companion", "WearTAK Companion", "", false, {}),
                        networkPreferencesLocked = false, phoneManagedSettings = false,
                        navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                    )
                }
            }
        }
        compose.onNodeWithText("WearTAK Companion").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        compose.runOnIdle {
            assertTrue(layouts.isNotEmpty())
            assertTrue(layouts.last().lineCount > 1)
            assertEquals(3, layouts.last().layoutInput.maxLines)
            assertTrue(layouts.last().layoutInput.softWrap)
        }
    }

    private fun verifyCompanionNameFits() {
        var toggles = 0
        val layouts = mutableListOf<TextLayoutResult>()
        compose.setContent {
            WearTAKCIVTheme {
                NetworkConnectivityChip(
                    NetworkConnectivityRow("companion", "WearTAK Companion", "", false, { toggles++ }),
                    networkPreferencesLocked = false, phoneManagedSettings = false,
                    navigate = {}, showPhoneManagedNotice = {}, showNetworkLockedNotice = {},
                )
            }
        }
        compose.onNodeWithText("WearTAK Companion").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        compose.runOnIdle {
            assertTrue(layouts.isNotEmpty())
            assertTrue(layouts.all { it.lineCount == 1 && !it.hasVisualOverflow })
            assertEquals(0, toggles)
        }
        compose.onNodeWithTag("network_companion_toggle").assertIsOff().performClick()
        compose.runOnIdle { assertEquals(1, toggles) }
    }

    @Test fun bondReplacesSubtitleAndAccessibleStatusOnLockedChecklistAndPluginEquivalent() {
        render()
        for (transport in listOf("tak", "multicast", "sitx", "plugin:example")) {
            compose.runOnIdle { key.value = transport; phoneManaged.value = true }
            compose.onNodeWithText("Bonded").assertIsDisplayed()
            compose.onNodeWithText("Subtitle").assertDoesNotExist()
            val toggle = compose.onNode(isToggleable()).assertIsNotEnabled().assertIsOn()
            if (transport.startsWith("plugin:")) {
                toggle.assert(hasText("Bonded"))
            } else {
                toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On, Bonded"))
            }
            compose.runOnIdle { phoneManaged.value = false; networkLocked.value = true }
            compose.onNodeWithText("Bonded").assertDoesNotExist()
            compose.onNodeWithText("Subtitle").assertIsDisplayed()
            compose.onNode(isToggleable()).assertIsNotEnabled()
            compose.runOnIdle { networkLocked.value = false }
            compose.onNode(isToggleable()).assertIsEnabled()
        }
    }

    @Test fun bondAddsSubtitleToEmptyRowsAndTakMasterEquivalentAndRestoresEmptyOnRelease() {
        var bonded by androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme {
                WearTAKToggleChip(true, {}, title = "TAK Servers",
                    description = networkControlSubtitle("", bonded), enabled = !bonded)
            }
        }
        compose.onNodeWithText("Bonded").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.runOnIdle { bonded = false }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsEnabled()
    }
}
