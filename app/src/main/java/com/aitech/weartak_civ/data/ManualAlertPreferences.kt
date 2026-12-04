package com.aitech.weartak_civ.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aitech.weartak_civ.cot.ManualAlertTypes
import kotlinx.coroutines.flow.map

private val Context.manualAlertPreferences by preferencesDataStore(name = "manual_alert_preferences")

enum class ManualAlertProfile {
    GENERAL, FIRE;

    val defaultOptions
        get() = if (this == GENERAL) ManualAlertTypes.options else ManualAlertTypes.fireOptions

    val editableOptions
        get() = if (this == GENERAL) defaultOptions else defaultOptions + ManualAlertTypes.options
}

data class ManualAlertPreferences(
    val profile: ManualAlertProfile,
    val generalCodes: Set<String>,
    val fireCodes: Set<String>?,
    val vibrateIncoming: Boolean,
) {
    val selectedCodes: Set<String>
        get() = if (profile == ManualAlertProfile.GENERAL) generalCodes else fireCodes.orEmpty()
}

class ManualAlertPreferencesStore(
    context: Context,
    private val store: DataStore<Preferences> = context.applicationContext.manualAlertPreferences,
) {
    private val allCodes = ManualAlertTypes.options.map { it.shortCode }.toSet()
    private val profileKey = stringPreferencesKey("profile")
    private val generalKey = stringSetPreferencesKey("general_codes")
    private val fireKey = stringSetPreferencesKey("fire_codes")
    private val vibrationKey = booleanPreferencesKey("vibrate_incoming")

    val preferences = store.data.map { prefs ->
        ManualAlertPreferences(
            profile = ManualAlertProfile.entries.firstOrNull { it.name == prefs[profileKey] }
                ?: ManualAlertProfile.GENERAL,
            generalCodes = prefs[generalKey] ?: allCodes,
            fireCodes = prefs[fireKey],
            vibrateIncoming = prefs[vibrationKey] ?: true,
        )
    }

    suspend fun selectProfile(profile: ManualAlertProfile) {
        store.edit { it[profileKey] = profile.name }
    }

    suspend fun saveProfile(profile: ManualAlertProfile, codes: Set<String>) {
        store.edit {
            it[if (profile == ManualAlertProfile.GENERAL) generalKey else fireKey] =
                codes.intersect(profile.editableOptions.map { option -> option.shortCode }.toSet())
            it[profileKey] = profile.name
        }
    }

    suspend fun setVibrateIncoming(enabled: Boolean) {
        store.edit { it[vibrationKey] = enabled }
    }
}
