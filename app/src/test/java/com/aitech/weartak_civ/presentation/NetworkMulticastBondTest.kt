package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import io.mockk.mockk
import io.mockk.verify
import androidx.datastore.preferences.core.edit
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.presentation.viewmodel.updateCompanionServiceSetting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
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
class NetworkMulticastBondTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun companionOffReleasesBondAndUnlocksMulticastWithoutSubtitle() {
        MainActivity.device_uid = "network-companion-exit-test"
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        runBlocking {
            repo.legacyDataStore().edit { it.clear() }
            repo.storeEnableCompanionAppService(true)
            repo.storeEnableMulticast(true)
            repo.enablePhoneManagedSettings("AA:BB")
            repo.setPhoneManagementSessionActive(true)
        }
        var showCompanion by mutableStateOf(false)
        val navigation = mockk<NavController>(relaxed = true)
        compose.setContent {
            val bonded by repo.phoneManagedSettingsLocked.collectAsState(initial = true)
            val enabled by repo.getEnableCompanionAppService.collectAsState(initial = true)
            val scope = rememberCoroutineScope()
            WearTAKCIVTheme {
                if (showCompanion) NetworkConnectivityChip(
                    NetworkConnectivityRow("companion", "WearTAK Companion", "Connected", enabled,
                        { scope.launch { updateCompanionServiceSetting(repo, it) } }),
                    false, bonded, {}, {}, {})
                else MulticastNetworkPreference(true, bonded, false, {}, navigation) {}
            }
        }
        compose.onNodeWithText("Bonded").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsNotEnabled().assertIsOn()
        compose.runOnIdle { showCompanion = true }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.onNodeWithText("Connected").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsEnabled().assertIsOn().performClick()
        compose.waitUntil { runBlocking { !repo.getEnableCompanionAppService.first() } }
        runBlocking {
            assertFalse(repo.phoneManagedSettingsLocked.first())
            assertFalse(repo.phoneManagedSettingsEnabled.first())
            assertNull(repo.phoneManagedCompanionAddress.first())
            assertTrue(repo.getEnableMulticast.first())
        }
        compose.runOnIdle { showCompanion = false }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.onNodeWithText("Service ON/OFF").assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsEnabled().assertIsOn()
    }

    @Test fun independentPolicyLockStillBlocksCompanionRelease() = runBlocking {
        MainActivity.device_uid = "network-companion-policy-test"
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.legacyDataStore().edit { it.clear() }
        repo.storeEnableCompanionAppService(true)
        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        repo.storeNetworkPreferencesLocked(true)
        updateCompanionServiceSetting(repo, false)
        assertTrue(repo.getEnableCompanionAppService.first())
        assertTrue(repo.phoneManagedSettingsLocked.first())
        repo.setPhoneManagementSessionActive(false)
    }

    @Test fun bondedEntryBlocksNavigationAndRestoresOriginalStateOnRelease() {
        var bonded by mutableStateOf(true)
        var locked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var notices = 0
        var changes = 0
        val navigation = mockk<NavController>(relaxed = true)
        compose.setContent {
            WearTAKCIVTheme {
                MulticastNetworkPreference(enabled, bonded, locked, { enabled = it; changes++ }, navigation) { notices++ }
            }
        }
        compose.onNodeWithText("Bonded").assertIsDisplayed()
        compose.onNodeWithText("Multicast").performClick()
        compose.onNode(isToggleable()).assertIsOn().assertIsNotEnabled()
        assertEquals(1, notices)
        verify(exactly = 0) { navigation.navigate(any<String>()) }
        compose.runOnIdle { bonded = false; locked = true }
        compose.onNodeWithText("Bonded").assertDoesNotExist()
        compose.onNodeWithText("Enabled").assertDoesNotExist()
        compose.onNodeWithText("Multicast").performClick()
        verify(exactly = 1) { navigation.navigate("tak_sa_multicast") }
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.runOnIdle { locked = false }
        compose.onNode(isToggleable()).assertIsOn().performClick().assertIsOff()
        compose.runOnIdle { assertEquals(1, changes) }
        compose.runOnIdle { enabled = false; bonded = true }
        compose.onNodeWithText("Bonded").assertIsDisplayed()
        compose.runOnIdle { bonded = false }
        compose.onNodeWithText("Disabled").assertDoesNotExist()
    }

    @Test fun resetButtonRespectsLocks() {
        var available by mutableStateOf(false)
        var resets = 0
        compose.setContent {
            WearTAKCIVTheme {
                MulticastEndpointResetButton(available) { resets++ }
            }
        }
        compose.onNodeWithTag("multicast_reset").assertIsNotEnabled()
        compose.runOnIdle { available = true }
        compose.onNodeWithTag("multicast_reset").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, resets) }
    }

    @Test fun multicastResetSharesTitleRowAndKeepsTouchTarget() {
        val navigation = mockk<NavController>(relaxed = true)
        compose.setContent {
            WearTAKPageWithBackArrow(
                title = "Multicast",
                columnContent = {},
                navController = navigation,
                titleAction = { MulticastEndpointResetButton(true) {} },
            )
        }
        val title = compose.onNodeWithText("Multicast").assertIsDisplayed().getUnclippedBoundsInRoot()
        val button = compose.onNodeWithTag("multicast_reset").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(title.top < button.bottom && button.top < title.bottom)
        assertTrue(title.right <= button.left)
        assertTrue((button.right - button.left).value >= 48f && (button.bottom - button.top).value >= 48f)
    }

    @Test fun bondedMulticastControlsFit192dpRound() = verifyRound(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun bondedMulticastControlsFit227dpRound() = verifyRound(227)

    private fun verifyRound(size: Int) {
        var density = 1f
        val navigation = mockk<NavController>(relaxed = true)
        compose.setContent {
            density = LocalDensity.current.density
            WearTAKCIVTheme {
                Box(Modifier.requiredSize(size.dp).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center) {
                    MulticastNetworkPreference(true, true, false, {}, navigation) {}
                }
            }
        }
            for (label in listOf("Multicast", "Bonded")) {
                val node = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertFalse("$label overflow at $size", layouts.single().hasVisualOverflow)
                val bounds = node.fetchSemanticsNode().boundsInRoot
                val radius = size * density / 2
                for (corner in listOf(bounds.topLeft, bounds.topRight, bounds.bottomLeft, bounds.bottomRight)) {
                    val dx = corner.x - radius
                    val dy = corner.y - radius
                    assertTrue("$label outside round face: $bounds", dx * dx + dy * dy <= radius * radius + 1)
            }
        }
    }
}
