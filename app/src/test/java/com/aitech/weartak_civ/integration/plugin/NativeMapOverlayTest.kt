package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NativeMapOverlayTest {
    private fun control(id: String = "go", x: Float = 0.5f, y: Float = 0.2f, size: Int = 32) =
        Bundle().apply {
            putString("id", id)
            putFloat("x", x)
            putFloat("y", y)
            putInt("sizeDp", size)
        }

    private fun layout(vararg controls: Bundle) = Bundle().apply {
        putParcelableArrayList("controls", ArrayList(controls.toList()))
    }

    @Test fun acceptsValidPluginLayout() {
        assertEquals(
            listOf(NativeMapControl("go", 0.5f, 0.2f, 32)),
            parseNativeMapControls(layout(control())),
        )
    }

    @Test fun rejectsMalformedLayouts() {
        listOf(
            layout(),
            layout(control(), control()),
            layout(control("../go")),
            layout(control(x = Float.NaN)),
            layout(control(y = 1.1f)),
            layout(control(size = 65)),
            layout(control().apply { putString("unknown", "value") }),
            layout(*Array(6) { control("id$it") }),
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { parseNativeMapControls(invalid) }
        }
    }

    @Test fun callbackRequiresBoundPluginUidAndActiveConnection() {
        requireNativeOverlayCaller(1001, 1001, true)
        assertThrows(SecurityException::class.java) { requireNativeOverlayCaller(1002, 1001, true) }
        assertThrows(SecurityException::class.java) { requireNativeOverlayCaller(1001, 1001, false) }
    }

    @Test fun nativeOverlayRequiresExplicitStatusMarker() {
        fun result(id: String, type: String) = HostedPluginMainUiResult.Ready(
            listOf(HostedPluginMainUiCard(id, type, "Plugin", null)),
        )
        org.junit.Assert.assertTrue(advertisesNativeMapOverlay(result(NATIVE_MAP_OVERLAY_CARD, "STATUS")))
        org.junit.Assert.assertFalse(advertisesNativeMapOverlay(result(NATIVE_MAP_OVERLAY_CARD, "ACTION")))
        org.junit.Assert.assertFalse(advertisesNativeMapOverlay(result("host.map.preview.v1", "STATUS")))
    }
}
