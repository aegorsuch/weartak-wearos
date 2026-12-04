package com.aitech.weartak_civ.data

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.aitech.weartak_civ.cot.ManualAlertTypes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ManualAlertPreferencesTest {
    private val dataStore = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    @Test fun defaultsAndChangesSurviveStoreRecreation() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = ManualAlertPreferencesStore(context, dataStore)
        val initial = store.preferences.first()
        assertTrue(initial.vibrateIncoming)
        assertEquals(ManualAlertProfile.GENERAL, initial.profile)
        assertEquals(ManualAlertTypes.options.map { it.shortCode }.toSet(), initial.selectedCodes)
        assertNull(initial.fireCodes)

        store.setVibrateIncoming(false)
        store.saveProfile(ManualAlertProfile.GENERAL, setOf("911"))
        store.saveProfile(ManualAlertProfile.FIRE, setOf("INJURY", "unknown"))
        val restored = ManualAlertPreferencesStore(context, dataStore)
        assertFalse(restored.preferences.first().vibrateIncoming)
        assertEquals(setOf("INJURY"), restored.preferences.first().selectedCodes)
        restored.selectProfile(ManualAlertProfile.GENERAL)
        assertEquals(setOf("911"), restored.preferences.first().selectedCodes)
        restored.saveProfile(ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet())
        assertEquals(initial.generalCodes, restored.preferences.first().selectedCodes)
        restored.selectProfile(ManualAlertProfile.FIRE)
        assertEquals(setOf("INJURY"), restored.preferences.first().selectedCodes)
        restored.saveProfile(ManualAlertProfile.FIRE, emptySet())
        assertEquals(emptySet<String>(), restored.preferences.first().selectedCodes)
    }

    @Test fun fireDefaultsAreScopedWithoutReplacingSavedChoices() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = ManualAlertPreferencesStore(context, dataStore)
        val defaults = ManualAlertProfile.FIRE.defaultOptions.map { it.shortCode }.toSet()
        assertNull(store.preferences.first().fireCodes)
        store.saveProfile(ManualAlertProfile.FIRE, defaults + "INJURY")
        store.saveProfile(ManualAlertProfile.GENERAL, defaults + "911")
        assertEquals(setOf("911"), store.preferences.first().selectedCodes)
        store.selectProfile(ManualAlertProfile.FIRE)
        assertEquals(defaults + "INJURY", store.preferences.first().selectedCodes)
        store.saveProfile(ManualAlertProfile.FIRE, emptySet())
        val restored = ManualAlertPreferencesStore(context, dataStore)
        assertEquals(emptySet<String>(), restored.preferences.first().fireCodes)
    }
}
