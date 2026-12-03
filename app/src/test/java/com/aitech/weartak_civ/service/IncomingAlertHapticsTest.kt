package com.aitech.weartak_civ.service

import android.app.Application
import android.media.AudioAttributes
import com.aitech.weartak_civ.data.ManualAlertPreferences
import com.aitech.weartak_civ.data.ManualAlertProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class IncomingAlertHapticsTest {
    @Test fun enabledFreshAlertsUseNotificationPolicyAndDisabledOrStaleAlertsDoNotVibrate() = runBlocking {
        val settings = MutableStateFlow(ManualAlertPreferences(ManualAlertProfile.GENERAL, emptySet(), null, true))
        val attributes = mutableListOf<AudioAttributes>()
        val haptics = IncomingAlertHaptics(settings, { attributes += it }, now = { 100L })
        haptics.onNewAlert(101L)
        haptics.onNewAlert(100L)
        settings.value = settings.value.copy(vibrateIncoming = false)
        haptics.onNewAlert(101L)
        assertEquals(1, attributes.size)
        assertEquals(AudioAttributes.USAGE_NOTIFICATION, attributes.single().usage)
        assertEquals(0, attributes.single().flags)
    }
}
