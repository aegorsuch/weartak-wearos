package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.aitech.weartak_civ.WearTakApplication
import com.weartak.plugin.sdk.mapoverlay.v1.IPluginMapOverlay
import com.weartak.plugin.sdk.model.MainUiCardParcel
import com.weartak.plugin.sdk.model.PluginCapabilitiesParcel
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun acceptsAllFiveUasControlsInPluginOrder() {
        val ids = listOf("go", "pause", "home", "flyto", "follow")
        assertEquals(ids, parseNativeMapControls(layout(*ids.map { control(it) }.toTypedArray())).map { it.id })
    }

    @Test fun rejectsMalformedLayouts() {
        listOf(
            layout(),
            Bundle(),
            layout(control()).apply { putString("unexpected", "value") },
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

    private fun coordinator(): PluginSettingsCoordinator {
        val app = mockk<WearTakApplication>(relaxed = true)
        val pm = mockk<PackageManager>()
        every { app.packageManager } returns pm
        every { pm.getApplicationInfo("uas.dev", 0) } returns ApplicationInfo().apply { uid = 1001 }
        return PluginSettingsCoordinator(app)
    }

    private fun plugin(overlay: IPluginMapOverlay, onState: () -> Unit = {}) =
        object : FakeWearTakPlugin("uas.dev") {
            override fun getMainUiState(): Bundle {
                onState()
                return Bundle().apply { putBinder(NATIVE_MAP_OVERLAY_KEY, overlay.asBinder()) }
            }
        }.apply {
            pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
            setMainUiSchemaForTest(PluginMainUiSchemaParcel(cards = listOf(
                MainUiCardParcel(cardType = "STATUS", cardId = NATIVE_MAP_OVERLAY_CARD, title = "UAS"),
            )))
        }

    @Test fun acquiresBoundOverlayAndClosesOnlyOnce() {
        val coordinator = coordinator()
        val remote = mockk<IPluginMapOverlay>(relaxed = true)
        val binder = mockk<android.os.IBinder>()
        every { binder.queryLocalInterface(any()) } returns remote
        every { remote.asBinder() } returns binder
        every { remote.layout } returns layout(control())
        val plugin = plugin(remote)
        coordinator.registerPlugin("uas.dev", plugin)
        val acquired = requireNotNull(coordinator.getNativeMapOverlay("uas.dev"))
        assertEquals(1001, acquired.pluginUid)
        assertEquals(listOf("go"), acquired.controls.map { it.id })
        assertEquals(plugin, coordinator.pluginConnections.value["uas.dev"])
        acquired.close()
        acquired.close()
        verify(exactly = 1) { remote.close() }
        assertTrue(acquired.isClosed)
        coordinator.unregisterPlugin("uas.dev")
        assertFalse(coordinator.pluginConnections.value.containsKey("uas.dev"))
        assertNull(coordinator.getNativeMapOverlay("uas.dev"))
    }

    @Test fun discardsAndClosesOverlayIfPluginDisconnectsDuringLoad() {
        val coordinator = coordinator()
        val remote = mockk<IPluginMapOverlay>(relaxed = true)
        val binder = mockk<android.os.IBinder>()
        every { binder.queryLocalInterface(any()) } returns remote
        every { remote.asBinder() } returns binder
        every { remote.layout } returns layout(control())
        coordinator.registerPlugin("uas.dev", plugin(remote) { coordinator.unregisterPlugin("uas.dev") })
        assertNull(coordinator.getNativeMapOverlay("uas.dev"))
        verify(exactly = 1) { remote.close() }
    }

    @Test fun invalidLayoutClosesAcquiredBinder() {
        val coordinator = coordinator()
        val remote = mockk<IPluginMapOverlay>(relaxed = true)
        val binder = mockk<android.os.IBinder>()
        every { binder.queryLocalInterface(any()) } returns remote
        every { remote.asBinder() } returns binder
        every { remote.layout } returns layout(control(), control())
        coordinator.registerPlugin("uas.dev", plugin(remote))
        assertNull(coordinator.getNativeMapOverlay("uas.dev"))
        verify(exactly = 1) { remote.close() }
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
