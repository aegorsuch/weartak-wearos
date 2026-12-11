package com.aitech.weartak_civ.presentation

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.runtime.State
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PluginMapPreviewActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun preview(plugin: String) = Intent(app, PluginMapPreviewActivity::class.java)
        .putExtra(MapActivity.EXTRA_PLUGIN_MAP_PREVIEW, plugin)

    @Test fun previewIsPrivateAndOrdinaryMapRemainsPublic() {
        fun info(type: Class<*>) = app.packageManager.getActivityInfo(ComponentName(app, type), 0)
        assertFalse(info(PluginMapPreviewActivity::class.java).exported)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info(PluginMapPreviewActivity::class.java).launchMode)
        assertTrue(info(MapActivity::class.java).exported)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info(MapActivity::class.java).launchMode)
        assertFalse(info(ChatContactPickerActivity::class.java).exported)
    }

    @Test fun publicMapIgnoresPreviewEvenWithSpoofedInternalComponent() {
        val controller = Robolectric.buildActivity(MapActivity::class.java)
        val map = controller.get()
        val injected = preview("connected.plugin")
        assertNull(map.readPreviewPlugin(injected))
        controller.newIntent(injected)
        assertNull(previewState(map))
        controller.newIntent(preview("other.plugin"))
        assertNull(previewState(map))
    }

    @Test fun internalPreviewAcceptsSelectionAndClearsItOnPlainWarmLaunch() {
        val controller = Robolectric.buildActivity(PluginMapPreviewActivity::class.java)
        val map = controller.get()
        assertEquals("connected.plugin", map.readPreviewPlugin(preview("connected.plugin")))
        controller.newIntent(preview("connected.plugin"))
        assertEquals("connected.plugin", previewState(map))
        controller.newIntent(preview("other.plugin"))
        assertEquals("other.plugin", previewState(map))
        controller.newIntent(Intent())
        assertNull(previewState(map))
    }

    private fun previewState(map: MapActivity): Any? {
        val field = MapActivity::class.java.getDeclaredField("previewPlugin")
        field.isAccessible = true
        return (field.get(map) as State<*>).value
    }
}
