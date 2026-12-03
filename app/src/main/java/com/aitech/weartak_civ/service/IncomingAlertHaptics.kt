package com.aitech.weartak_civ.service

import android.media.AudioAttributes
import com.aitech.weartak_civ.data.ManualAlertPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

internal class IncomingAlertHaptics(
    private val preferences: Flow<ManualAlertPreferences>,
    private val vibrate: (AudioAttributes) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun onNewAlert(staleAt: Long) {
        if (preferences.first().vibrateIncoming && staleAt > now()) {
            vibrate(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        }
    }
}
