package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.aitech.weartak_civ.data.model.TakChannel
import com.aitech.weartak_civ.data.model.TakChannelStatus
import com.aitech.weartak_civ.data.model.TakServerChannels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w227dp-h227dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapChannelsButtonTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun lockDisablesChannelEntryAndUnlockRestoresItLive() {
        val locked = mutableStateOf(true)
        var opens = 0
        compose.setContent {
            MapChannelsButton(enabled = !locked.value, onClick = { opens++ })
        }
        val button = compose.onNodeWithContentDescription("Channels")
        button.assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(0, opens); locked.value = false }
        button.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opens); locked.value = true }
        button.assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun serverHeadingCountsOnlyKnownActiveChannels() {
        val server = mutableStateOf(TakServerChannels(
            "id", "ODIN-TAKX-SERVER", TakChannelStatus.READY,
            listOf(TakChannel("one", "in", true, 0), TakChannel("two", "in", true, 1),
                TakChannel("three", "in", false, 2)),
        ))
        val expanded = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.width(126.dp)) {
                ServerDropdown(channelServerHeading(server.value), expanded, {})
            }
        }
        val text = "ODIN-TAKX-SERVER (2)"
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().isLineEllipsized(0))
        compose.runOnIdle { server.value = server.value.copy(status = TakChannelStatus.LOADING) }
        compose.onNodeWithText("ODIN-TAKX-SERVER").assertExists()
    }

    @Test fun channelNameFitsAndToggleKeepsItsAccessibleState() {
        val active = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.width(116.dp)) {
                ToggleRow("ODIN-TAKX-CHANNEL", active.value, { active.value = !active.value },
                    fitOrWrapLabel = true)
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("ODIN-TAKX-CHANNEL")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().isLineEllipsized(0))
        compose.onNodeWithContentDescription("Hidden").performClick()
        compose.onNodeWithContentDescription("Visible").assertExists()
    }
}
