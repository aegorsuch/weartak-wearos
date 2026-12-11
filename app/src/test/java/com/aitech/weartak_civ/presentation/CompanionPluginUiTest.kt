package com.aitech.weartak_civ.presentation

import android.app.Application
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.CompanionAppRepository.BleConnectionState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionPluginUiTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun offOverridesEveryTransportState() {
        for (bluetooth in CompanionBluetoothState.entries)
            for (connection in BleConnectionState.entries)
                assertEquals(R.string.companion_status_off, companionStatusLabel(false, bluetooth, connection))
    }

    @Test fun bluetoothFailuresCannotLookConnected() {
        val expected = mapOf(
            CompanionBluetoothState.OFF to R.string.companion_status_bluetooth_off,
            CompanionBluetoothState.PERMISSION_REQUIRED to R.string.companion_status_permission,
            CompanionBluetoothState.UNAVAILABLE to R.string.companion_status_unavailable
        )
        expected.forEach { (bluetooth, label) ->
            for (connection in BleConnectionState.entries)
                assertEquals(label, companionStatusLabel(true, bluetooth, connection))
        }
    }

    @Test fun onlyReadySubscriptionIsConnectedAndErrorsRemainExplicit() {
        val labels = mapOf(
            BleConnectionState.NOT_CONNECTED to R.string.tak_status_not_connected,
            BleConnectionState.ADVERTISING to R.string.tak_status_not_connected,
            BleConnectionState.DISCONNECTED to R.string.tak_status_not_connected,
            BleConnectionState.CONNECTING to R.string.companion_status_connecting,
            BleConnectionState.CONNECTED to R.string.companion_status_connecting,
            BleConnectionState.DISCONNECTING to R.string.companion_status_disconnecting,
            BleConnectionState.SERVICES_READY to R.string.companion_status_connected,
            BleConnectionState.CONNECTION_FAILED to R.string.companion_status_failed,
            BleConnectionState.ERROR to R.string.companion_status_error
        )
        assertEquals(BleConnectionState.entries.toSet(), labels.keys)
        labels.forEach { (connection, label) ->
            assertEquals(label, companionStatusLabel(true, CompanionBluetoothState.ON, connection))
        }
    }

    @Test fun splitBodyNavigatesWithoutTogglingAndSwitchDoesNotNavigate() {
        val enabled = mutableStateOf(false)
        val toggles = mutableListOf<Boolean>()
        compose.setContent {
            val nav = rememberNavController()
            NavHost(nav, startDestination = "plugins") {
                composable("plugins") {
                    CompanionPluginChip(enabled.value, if (enabled.value) "Waiting for phone" else "Off",
                        onToggle = { toggles += it; enabled.value = it },
                        onDetails = { nav.navigate(COMPANION_DETAILS_ROUTE) })
                }

                composable(COMPANION_DETAILS_ROUTE) { CompanionDetailsPage("Waiting for phone", nav) }
            }
        }
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.onNode(isToggleable()).assertIsOn()
        compose.runOnIdle { assertEquals(listOf(true), toggles) }
        compose.onNodeWithText("Waiting for phone").assertIsDisplayed()
        compose.onNode(isToggleable()).performClick().assertIsOff()
        compose.onNodeWithText("Off").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(true, false), toggles) }
        compose.onNodeWithText("WearTAK Companion").assertIsDisplayed().performClick()
        compose.onNodeWithText("Choose connection method in the phone companion app.").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(true, false), toggles) }
    }

    @Test fun companionStatusFitsOnOneLine() {
        val status = mutableStateOf("Waiting for phone")
        compose.setContent {
            Box(Modifier.width(156.dp)) {
                CompanionPluginChip(true, status.value, onToggle = {}, onDetails = {})
            }

        }
        for (text in listOf("Waiting for phone", "Permissions required", "Bluetooth unavailable")) {
            compose.runOnIdle { status.value = text }
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            assertFalse("$text overflows", layouts.single().hasVisualOverflow)
        }
    }

    @Test fun companionNameFitsOnOneLine() {
        val width = mutableStateOf(156.dp)
        compose.setContent {
            Box(Modifier.width(width.value)) {
                CompanionPluginChip(false, "Off", onToggle = {}, onDetails = {})
            }
        }
        for (size in listOf(156.dp, 170.dp, 191.dp, 192.dp)) {
            compose.runOnIdle { width.value = size }
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("WearTAK Companion", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            assertFalse("Companion title overflows at $size", layouts.single().hasVisualOverflow)
        }
        compose.onNodeWithText("Off").assertDoesNotExist()
    }

    @Test fun detailsHasDisabledPriorityAndNormalBluetoothSettingsLink() {
        compose.setContent { CompanionDetailsPage("Connected", rememberNavController()) }
        compose.onNodeWithText("Connected").assertExists()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText("Team Lead EUD"))
        compose.onNodeWithText("Team Lead EUD").assertIsNotEnabled()
        compose.onNodeWithText("Not available yet").assertExists()
        compose.onNodeWithText("Not available yet").assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText("Bluetooth Settings"))
        compose.onNodeWithText("Bluetooth Settings").assertIsEnabled().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Bluetooth Settings", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun bluetoothLinkOpensSettingsWithoutRequestingBondOrEnablingAdapter() {
        val context = mockk<Context>()
        every { context.startActivity(any()) } returns Unit
        openCompanionBluetoothSettings(context)
        verify(exactly = 1) { context.startActivity(match {
            it.action == Settings.ACTION_BLUETOOTH_SETTINGS && it.extras == null
        }) }
    }

    @Test fun adapterStateDistinguishesDeniedPermissionOffAndOn() {
        val context = RuntimeEnvironment.getApplication()
        val app = shadowOf(context)
        app.denyPermissions(Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
        assertEquals(CompanionBluetoothState.PERMISSION_REQUIRED, readCompanionBluetoothState(context))
        app.grantPermissions(Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(adapter).setEnabled(false)
        assertEquals(CompanionBluetoothState.OFF, readCompanionBluetoothState(context))
        shadowOf(adapter).setEnabled(true)
        assertEquals(CompanionBluetoothState.ON, readCompanionBluetoothState(context))
    }

    @Test fun absentAdapterIsUnavailableNotOffOrConnected() {
        val context = mockk<Context>(relaxed = true)
        every { context.checkPermission(any(), any(), any()) } returns android.content.pm.PackageManager.PERMISSION_GRANTED
        every { context.getSystemService(BluetoothManager::class.java) } returns null
        assertEquals(CompanionBluetoothState.UNAVAILABLE, readCompanionBluetoothState(context))
    }

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largerRoundChipShowsCompanionNameAndToggle() {
        compose.setContent {
            CompanionPluginChip(true, "Waiting for phone", onToggle = {}, onDetails = {})
        }
        compose.onNodeWithText("WearTAK Companion").assertIsDisplayed()
        compose.onNodeWithText("Waiting for phone").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsOn()
    }

    @Test fun smallRoundCompanionNameFitsOnOneLine() = verifyCompanionNameFits()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largerRoundCompanionNameFitsOnOneLine() = verifyCompanionNameFits()

    @Test fun enlargedFontRetainsMultilineTitle() {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                CompanionPluginChip(true, "Waiting for phone", onToggle = {}, onDetails = {})
            }
        }
        compose.onNodeWithText("WearTAK Companion").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        compose.runOnIdle {
            assertTrue(layouts.isNotEmpty())
            assertTrue(layouts.last().lineCount > 1)
            assertEquals(14.sp, layouts.last().layoutInput.style.fontSize)
            assertEquals(2, layouts.last().layoutInput.maxLines)
        }
    }

    private fun verifyCompanionNameFits() {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.setContent {
            CompanionPluginChip(true, "Waiting for phone", onToggle = {}, onDetails = {})
        }
        compose.onNodeWithText("WearTAK Companion").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        compose.runOnIdle {
            assertTrue(layouts.isNotEmpty())
            assertTrue(layouts.all { it.lineCount == 1 && !it.hasVisualOverflow })
        }
    }

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largerRoundDetailsCanReachBothActions() {
        compose.setContent { CompanionDetailsPage("Connection failed", rememberNavController()) }
        compose.onNodeWithText("Connection failed").assertExists()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText("Team Lead EUD"))
        compose.onNodeWithText("Team Lead EUD").assertIsDisplayed().assertIsNotEnabled()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText("Bluetooth Settings"))
        compose.onNodeWithText("Bluetooth Settings").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun detailsDoesNotExposeSeparateBondedDiagnosticsToggle() {
        compose.setContent { CompanionDetailsPage("Off", rememberNavController()) }
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
        compose.onNodeWithText("Off").assertDoesNotExist()
    }
}
