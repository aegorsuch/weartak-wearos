package com.aitech.weartak_civ.presentation

import android.app.Application
import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.aitech.weartak_civ.integration.plugin.HostedPluginMainUiAction
import com.aitech.weartak_civ.integration.plugin.HostedPluginMainUiCard
import com.aitech.weartak_civ.integration.plugin.MAP_PREVIEW_DESTINATION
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
class HostedMapPreviewOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyDestinationPreviewIsInteractive() {
        fun card(id: String, title: String, action: String) = HostedPluginMainUiCard(
            id, "ACTION", title, null, HostedPluginMainUiAction(action, title, false, Bundle()),
        )
        val actions = listOf(
            card("go", "Go", "operator.go"),
            card("pause", "Pause", "operator.pause"),
            card("home", "Return home", "operator.home"),
            card("flyto", "Quick fly to", MAP_PREVIEW_DESTINATION),
            card("follow", "Follow me", "operator.follow"),
        )
        val selecting = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(192.dp)) {
                HostedMapPreviewOverlay("missing.plugin", actions, selecting.value,
                    onSelectDestination = { selecting.value = true })
            }
        }
        compose.onNodeWithText("Preview only - controls unavailable").assertDoesNotExist()
        val positions = listOf(
            "Go unavailable", "Pause unavailable", "Return home unavailable",
            "Preview Quick fly to destination; no command sent", "Follow me unavailable",
        ).map { compose.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot.center }
        assertTrue(positions.zipWithNext().all { (left, right) -> left.x < right.x })
        assertTrue(positions[2].y < positions[0].y && positions[2].y < positions[4].y)
        listOf("Go", "Pause", "Return home", "Follow me").forEach {
            compose.onNodeWithContentDescription("$it unavailable").assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("Preview Quick fly to destination; no command sent")
            .assertIsEnabled().performClick()
        compose.onNodeWithText("Preview only - tap map").assertExists()
        compose.runOnIdle { assertTrue(selecting.value) }
        compose.runOnIdle { selecting.value = false }
        compose.onNodeWithText("Preview point selected - no command sent").assertDoesNotExist()
        compose.onNodeWithText("Preview only - tap map").assertDoesNotExist()
    }
}
