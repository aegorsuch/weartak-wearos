package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDetectorPluginPolicyTest {
    @Test
    fun detectorIdentityMustMatchHostChannelAndDevSigner() {
        val pm = mockk<PackageManager>()
        val dart = PluginDetectionEventBridge.DART_PACKAGE
        val dartDev = PluginDetectionEventBridge.DART_DEV_PACKAGE
        val falcon = PluginDetectionEventBridge.FALCON_PACKAGE
        val falconDev = PluginDetectionEventBridge.FALCON_DEV_PACKAGE
        assertEquals(dart, AudioDetectorPluginPolicy.selectedPackage("com.weartak.wearos", dart))
        assertEquals(falconDev, AudioDetectorPluginPolicy.selectedPackage(DevPluginPolicy.HOST, falcon))
        assertEquals(null, AudioDetectorPluginPolicy.selectedPackage("org.example.host", dart))
        assertTrue(AudioDetectorPluginPolicy.authorized(pm, "com.weartak.wearos", dart))
        assertFalse(AudioDetectorPluginPolicy.authorized(pm, "com.weartak.wearos", dartDev))
        assertFalse(AudioDetectorPluginPolicy.authorized(pm, DevPluginPolicy.HOST, falcon))
        assertFalse(AudioDetectorPluginPolicy.authorized(pm, DevPluginPolicy.HOST, "org.example.dev"))
        mockkObject(DevPluginPolicy)
        try {
            every { DevPluginPolicy.approvedPlugin(pm, DevPluginPolicy.HOST, dartDev) } returns false
            every { DevPluginPolicy.approvedPlugin(pm, DevPluginPolicy.HOST, falconDev) } returns true
            assertFalse(AudioDetectorPluginPolicy.authorized(pm, DevPluginPolicy.HOST, dartDev))
            assertTrue(AudioDetectorPluginPolicy.authorized(pm, DevPluginPolicy.HOST, falconDev))
        } finally {
            unmockkObject(DevPluginPolicy)
        }
    }
}
