package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.data.ManualAlertPreferences
import com.aitech.weartak_civ.data.ManualAlertProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresetRowsUiTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun profileLoadingAndFailureOfferBackAndRetry() {
        var retries = 0
        var backs = 0
        compose.setContent {
            WearTAKCIVTheme { AlertPreferencesStatus(true, { retries++ }, { backs++ }) }
        }
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("Retry"))
        compose.onNodeWithText("Retry").performClick()
        list.performScrollToNode(hasText("Back"))
        compose.onNodeWithText("Back").performClick()
        compose.runOnIdle { assertEquals(1, retries); assertEquals(1, backs) }
    }

    @Test fun fireSetupKeepsCustomAlertsAndOnlyShowsChosenBuiltIns() {
        val selected = mutableListOf<String>()
        var closed = 0
        val prefs = mutableStateOf(ManualAlertPreferences(
            ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet(), null, true
        ))
        val profilesOnly = mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                androidx.compose.runtime.key(profilesOnly.value) {
                ManualAlertListScreen(
                    ManualAlertTypes.options.map { it.displayName }, listOf("Custom"),
                    selected::add, { true }, {}, { profilesOnly.value = false; closed++ },
                    profilePreferences = prefs.value,
                    onSelectProfile = { prefs.value = prefs.value.copy(profile = it) },
                    onSaveProfile = { profile, codes ->
                        prefs.value = prefs.value.copy(profile = profile, fireCodes = codes)
                    },
                    profilesOnly = profilesOnly.value,
                    onOpenAlertPreferences = { profilesOnly.value = true },
                )
                }
            }
        }
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("Manual Alert"))
        compose.onNodeWithText("Manual Alert").assertIsDisplayed()
        list.performScrollToNode(hasContentDescription("Alerting Preferences"))
        compose.onNodeWithContentDescription("Alerting Preferences").assertIsDisplayed().performClick()
        list.performScrollToNode(hasText("Default (selected)"))
        compose.onNodeWithText("Default (selected)").assertExists()
        list.performScrollToNode(hasText("FES"))
        compose.onNodeWithText("FES").performClick()
        list.performScrollToNode(hasText("Injury: hidden"))
        compose.onNodeWithText("Injury: hidden").performClick()
        list.performScrollToNode(hasText("Save profile"))
        compose.onNodeWithText("Save profile").performClick()
        compose.runOnIdle {
            assertEquals(1, closed)
            assertEquals(ManualAlertProfile.FIRE, prefs.value.profile)
            assertTrue(selected.isEmpty())
        }
    }

    @Test fun manualAlertGearOpensAlertPreferencesWithoutSending() {
        var opened = 0
        val selected = mutableListOf<String>()
        val prefs = ManualAlertPreferences(
            ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet(), null, true
        )
        compose.setContent {
            WearTAKCIVTheme {
                ManualAlertListScreen(emptyList(), emptyList(), selected::add, { true }, {}, {},
                    profilePreferences = prefs, onOpenAlertPreferences = { opened++ })
            }
        }
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasContentDescription("Alert Prefs"))
        compose.onNodeWithContentDescription("Alert Prefs").performClick()
        compose.runOnIdle { assertEquals(1, opened); assertTrue(selected.isEmpty()) }
    }

    @Test fun profileSettingsBackReturnsWithoutSending() {
        var backs = 0
        var sends = 0
        val prefs = ManualAlertPreferences(
            ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet(), null, true
        )
        compose.setContent {
            WearTAKCIVTheme {
                ManualAlertListScreen(
                    emptyList(), emptyList(), { sends++ }, { true }, {}, { backs++ },
                    profilePreferences = prefs, profilesOnly = true,
                )
            }
        }
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("FES"))
        compose.onNodeWithText("FES").performClick()
        list.performScrollToNode(hasText("Back"))
        compose.onNodeWithText("Back").performClick()
        list.performScrollToNode(hasText("Default (selected)"))
        list.performScrollToNode(hasText("Back"))
        compose.onNodeWithText("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs); assertEquals(0, sends) }
    }

    @Test fun visualCbrnBuiltInLabelFitsWithoutSendingUntilSelected() {
        val text = "Visual CBRN Exposure"
        val layouts = mutableListOf<TextLayoutResult>()
        val selected = mutableListOf<String>()
        compose.setContent {
            WearTAKCIVTheme {
                ManualAlertListScreen(listOf(text), emptyList(), selected::add,
                    onAddAlert = { true }, onDeleteAlert = {}, onCancel = {})
            }
        }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        compose.runOnIdle {
            assertTrue(layouts.isNotEmpty())
            assertTrue(layouts.none { it.hasVisualOverflow })
            assertTrue(selected.isEmpty())
        }
        compose.onNodeWithText(text).performClick()
        compose.runOnIdle { assertEquals(listOf(text), selected) }
    }

    @Test fun trashIsSeparateFromSelectionAndOnlyAppearsForCustomRows() {
        val selected = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    ManualAlertActionRow("Built in", { selected += "Built in" })
                    ManualAlertActionRow("Custom", { selected += "Custom" },
                        onDelete = { deleted += "Custom" }, allowLongLabel = true)
                }
            }
        }
        compose.onNodeWithContentDescription("Delete Built in").assertDoesNotExist()
        compose.onNodeWithContentDescription("Delete Custom").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Custom"), deleted)
            assertEquals(emptyList<String>(), selected)
        }
        compose.onNodeWithText("Custom").performClick()
        compose.runOnIdle { assertEquals(listOf("Custom"), selected) }
    }

    @Test fun chatTrashOpensConfirmationAndDoesNotSend() {
        val selected = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        compose.setContent {
            WearTAKCIVTheme {
                ChatPresetRows(listOf("Bravo"), listOf("alpha"), selected::add,
                    onAdd = { true }, onDelete = { deleted += it })
            }
        }
        val alpha = compose.onNodeWithText("alpha").fetchSemanticsNode().boundsInRoot
        val bravo = compose.onNodeWithText("Bravo").fetchSemanticsNode().boundsInRoot
        assertTrue(alpha.top < bravo.top)
        compose.onNodeWithContentDescription("Delete alpha").performClick()
        compose.onNodeWithText("Delete saved message?").assertExists()
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertEquals(listOf("alpha"), deleted)
            assertEquals(emptyList<String>(), selected)
        }
    }

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largerRoundScreenKeepsLongCustomTextAndTrashIndependentlyAccessible() {
        val text = "Check the north perimeter and report to the command post"
        var selected = false
        var deleted = false
        compose.setContent {
            WearTAKCIVTheme {
                ManualAlertActionRow(text, { selected = true },
                    onDelete = { deleted = true }, allowLongLabel = true)
            }
        }
        compose.onNodeWithText(text).assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete $text").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(deleted)
            assertEquals(false, selected)
        }
    }

    @Test fun alertTrashOpensConfirmationWithoutSendingOrLongPress() {
        val selected = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        compose.setContent {
            WearTAKCIVTheme {
                ManualAlertListScreen(listOf("Bravo"), listOf("alpha"), selected::add,
                    onAddAlert = { true }, onDeleteAlert = { deleted += it }, onCancel = {})
            }

        }
        compose.onNodeWithText("Hold a saved alert", substring = true).assertDoesNotExist()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasContentDescription("Delete alpha"))
        compose.onNodeWithContentDescription("Delete alpha").performClick()
        compose.onNodeWithText("Delete saved alert?").assertExists()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Delete"))
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertEquals(listOf("alpha"), deleted)
            assertEquals(emptyList<String>(), selected)
        }
    }

    @Test fun scrolledRoomPickerRevealsNewSaveAndDeleteDestinations() = verifyScrolledEditors(false)

    @Test fun scrolledNewChatPickerRevealsNewSaveAndDeleteDestinations() = verifyScrolledEditors(true)

    private fun verifyScrolledEditors(scaling: Boolean) {
        var sent = 0
        var removed = 0
        compose.setContent {
            WearTAKCIVTheme {
                val rows: @Composable () -> Unit = {
                    ChatPresetRows((1..20).map { "Reply %02d".format(it) }, listOf("Zulu custom"),
                        { sent++ }, onAdd = { true }, onDelete = { removed++ })
                }
                if (scaling) {
                    ScalingLazyColumn(Modifier.fillMaxSize()) {
                        item { Spacer(Modifier.height(60.dp)) }
                        item { rows() }
                        item { Spacer(Modifier.height(120.dp)) }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item { Spacer(Modifier.height(60.dp)) }
                        item { rows() }
                        item { Spacer(Modifier.height(120.dp)) }
                    }
                }
            }
        }
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasContentDescription("Type Custom Message"))
        compose.onNodeWithContentDescription("Type Custom Message").performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        assertTrue(compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot.top >= 0)
        compose.onNodeWithText("Save message").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        list.performScrollToNode(hasContentDescription("Delete Zulu custom"))
        compose.onNodeWithContentDescription("Delete Zulu custom").performClick()
        compose.onNodeWithText("Delete saved message?").assertIsDisplayed()
        assertTrue(compose.onNodeWithText("Delete saved message?").fetchSemanticsNode().boundsInRoot.top >= 0)
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, sent); assertEquals(0, removed) }
    }
}
