package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HostedMapPreviewTest {
    private val marker = HostedPluginMainUiCard(MAP_PREVIEW_CARD, "STATUS", "Preview", null)
    private fun action(id: String, enabled: Boolean = false, actionId: String = id) =
        HostedPluginMainUiCard(id, "ACTION", id, null,
            HostedPluginMainUiAction(actionId, id, enabled, Bundle()))
    private fun result(vararg cards: HostedPluginMainUiCard) =
        HostedPluginMainUiResult.Ready(cards.toList())

    @Test fun acceptsDisabledPreviewActions() {
        val actions = listOf(action("go"), action("flyto", actionId = MAP_PREVIEW_DESTINATION))
        assertEquals(actions, hostedMapPreview(result(marker, *actions.toTypedArray())))
    }

    @Test fun rejectsEnabledOrInvalidPreviewActions() {
        assertNull(hostedMapPreview(result(marker, action("go", enabled = true))))
        assertNull(hostedMapPreview(result(marker, action("../icon"))))
        assertNull(hostedMapPreview(result(marker, action("go"), action("go"))))
        assertNull(hostedMapPreview(result(action("go"))))
        assertNull(hostedMapPreview(result(marker,
            action("one", actionId = MAP_PREVIEW_DESTINATION),
            action("two", actionId = MAP_PREVIEW_DESTINATION))))
    }
}
