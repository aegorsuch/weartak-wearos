package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.datastore.preferences.core.edit
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.MaterialTheme
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.manager.NetworkManager.NetworkTransport
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetworkChecklistPreferenceTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun wifiTransportUsesWifiLabelWithoutChangingOtherTransports() {
        val wifi = app.getString(com.aitech.weartak_civ.R.string.debug_transport_wifi)
        assertEquals("Wi-Fi", debugTransportLabel(NetworkTransport.WIFI, wifi))
        assertEquals("CELL", debugTransportLabel(NetworkTransport.CELL, wifi))
        assertEquals("NONE", debugTransportLabel(NetworkTransport.NONE, wifi))
    }

    @Before fun reset() = runBlocking {
        MainActivity.device_uid = "checklist-preference-test"
        DataRepository(app).legacyDataStore().edit { it.clear() }
        Unit
    }

    @Test fun defaultsOffAndBothChoicesSurviveRepositoryRecreation() = runBlocking {
        val repository = DataRepository(app)
        assertFalse(repository.networkPreferencesChecklistEnabled.first())
        repository.storeNetworkPreferencesChecklistEnabled(true)
        assertTrue(DataRepository(app).networkPreferencesChecklistEnabled.first())
        assertTrue(repository.legacyDataStore().data.first().asMap().any {
            it.key.name == "network_preferences_checklist_enabled" && it.value == true
        })
        repository.storeNetworkPreferencesChecklistEnabled(false)
        assertFalse(DataRepository(app).networkPreferencesChecklistEnabled.first())
    }

    @Test fun developerPriorityEntryOpensWithoutChecklistToggle() {
        var priorityOpens = 0
        compose.setContent {
            WearTAKCIVTheme {
                NetworkChecklistDeveloperSetting(
                    onShowConnectionPriority = { priorityOpens++ },
                )
            }
        }
        compose.onNodeWithText("Network Prefs List").performClick()
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, priorityOpens) }
    }

    @Test fun developerOptionsOpensLoggingDetails() {
        var opens = 0
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "test", "test", "WIFI", "test", "N/A", 8000),
                {}, {}, {}, onShowDiagnostics = { opens++ })
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Logging"))
        compose.onNodeWithText("Logging").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun checklistLabelFitsTypicalRoundWatchWidth() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(156.dp)) {
                    NetworkChecklistDeveloperSetting({})
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText("Network Prefs List", useUnmergedTree = true)
            .fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertTrue(layouts.isNotEmpty())
        assertFalse("Checklist label is truncated", layouts.any { it.hasVisualOverflow })
        assertEquals(1, layouts.single().lineCount)
    }

    @Test fun longDeveloperTitleWrapsInsteadOfShrinkingBelowReadableSize() {
        val title = "An exceptionally long translated developer setting"
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    Box(Modifier.width(100.dp)) {
                        DeveloperMenuTitle(title)
                    }
                    BasicText("Reference", style = MaterialTheme.typography.body1.copy(fontSize = 12.sp))
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(title).fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertTrue(layouts.single().lineCount > 1)
        val reference = mutableListOf<TextLayoutResult>()
        val referenceNode = compose.onNodeWithText("Reference").fetchSemanticsNode()
        assertTrue(referenceNode.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(reference))
        assertEquals(reference.single().getBoundingBox(0).height, layouts.single().getBoundingBox(0).height, 0.1f)
    }

    @Test fun developerTitleRespectsLargerSystemFontScale() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                WearTAKCIVTheme {
                    Box(Modifier.width(100.dp)) {
                        DeveloperMenuTitle("Network Prefs List")
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText("Network Prefs List").fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertEquals(14.sp, layouts.single().layoutInput.style.fontSize)
        assertTrue(layouts.single().lineCount > 1)
    }

    @Test fun developerPageOpensPriorityFromChecklist() {
        var priorityOpens = 0
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "test", "test", "WIFI", "test", "N/A", 8000),
                {}, {}, {}, onShowConnectionPriority = { priorityOpens++ })
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Network Prefs List"))
        compose.onNodeWithText("Network Preferences Checklist").assertDoesNotExist()
        compose.onNodeWithText("Network Prefs List").performClick()
        compose.runOnIdle { assertEquals(1, priorityOpens) }
    }

    @Test fun developerPageTitleFitsOneLine() {
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "test", "test", "WIFI", "test", "N/A", 8000),
                {}, {}, {})
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Developer Prefs", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun developerPageShowsSimplifiedAdbLabel() {
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "test", "test", "WIFI", "test", "N/A", 8000),
                {}, {}, {})
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("ADB Controls"))
        compose.onNodeWithText("ADB Controls").assertExists()
        compose.onNodeWithText("ADB Test Controls").assertDoesNotExist()
        compose.onNodeWithText(app.getString(com.aitech.weartak_civ.R.string.adb_test_controls_description))
            .assertDoesNotExist()
    }

    @Test fun developerPageOmitsDuplicatedVersionAndDeviceInfoHeading() {
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "branch", "commit", "WIFI", "test", "N/A", 8000),
                {}, {}, {})
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Build"))
        compose.onNodeWithText("Build").assertExists()
        compose.onNodeWithText("Device & Build Info").assertDoesNotExist()
        compose.onNodeWithText("Version").assertDoesNotExist()
        compose.onNodeWithText("Version code").assertDoesNotExist()
    }
}
