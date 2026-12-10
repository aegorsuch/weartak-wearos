package com.aitech.weartak_civ.debug

import android.app.Activity
import android.app.Application
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DevBadgeInitializerTest {
    @Test fun emulatorDevActivityShowsRedBadgeAtBottom() {
        val originalHardware = Build.HARDWARE
        ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", "ranchu")
        try {
            Robolectric.setupContentProvider(DevBadgeInitializer::class.java)
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            val badge = requireNotNull(activity.window.decorView.findViewWithTag<TextView>("dev_badge"))
            assertEquals("DEV", badge.text.toString())
            assertEquals(Color.RED, badge.currentTextColor)
            assertEquals(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, (badge.layoutParams as FrameLayout.LayoutParams).gravity)
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", originalHardware)
        }
    }
}
