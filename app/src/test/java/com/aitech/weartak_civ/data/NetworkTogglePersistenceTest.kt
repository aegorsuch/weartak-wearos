package com.aitech.weartak_civ.data

import android.app.Application
import android.content.RestrictionsManager
import android.os.Bundle
import androidx.datastore.preferences.core.edit
import com.aitech.weartak_civ.presentation.MainActivity
import com.aitech.weartak_civ.presentation.ManagedNetworkToggles
import com.aitech.weartak_civ.cot.CotTestDispatch
import com.aitech.weartak_civ.service.AdbTestControlReceiver
import com.aitech.weartak_civ.service.AdbTestControls
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class NetworkTogglePersistenceTest {
    @Test fun passivityTimeoutsDefaultPersistAndRejectInvalidOrder() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        assertEquals(DataRepository.PassivityTimeouts(), repo.getPassivityTimeouts.first())
        assertTrue(repo.updatePassivityTimeout(warning = false, minutes = 5))
        assertTrue(repo.updatePassivityTimeout(warning = true, minutes = 2))
        assertEquals(DataRepository.PassivityTimeouts(2, 5),
            DataRepository(RuntimeEnvironment.getApplication()).getPassivityTimeouts.first())
        assertFalse(repo.updatePassivityTimeout(warning = true, minutes = 5))
        assertFalse(repo.updatePassivityTimeout(warning = false, minutes = 2))
        assertFalse(repo.updatePassivityTimeout(warning = true, minutes = 0))
        assertFalse(repo.updatePassivityTimeout(warning = false, minutes = 1441))
        assertEquals(DataRepository.PassivityTimeouts(2, 5), repo.getPassivityTimeouts.first())
    }

    @Test fun batteryThresholdEditsPersistAndRespectOrderingAndManagedValues() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val repo = DataRepository(app)
        val restrictions = shadowOf(app.getSystemService(RestrictionsManager::class.java))
        try {
            restrictions.setApplicationRestrictions(Bundle())
            assertEquals(DataRepository.BatteryThresholdResult.SAVED, repo.updateBatteryThreshold(true, 60))
            assertEquals(DataRepository.BatteryThresholdResult.SAVED, repo.updateBatteryThreshold(false, 20))
            val recreated = DataRepository(app)
            assertEquals(60, recreated.getBatteryWarnPercentage.first())
            assertEquals(20, recreated.getBatteryAlertPercentage.first())
            assertEquals(DataRepository.BatteryThresholdResult.INVALID, repo.updateBatteryThreshold(true, 20))
            assertEquals(DataRepository.BatteryThresholdResult.INVALID, repo.updateBatteryThreshold(false, 60))
            assertEquals(DataRepository.BatteryThresholdResult.INVALID, repo.updateBatteryThreshold(true, 101))
            assertEquals(DataRepository.BatteryThresholdResult.INVALID, repo.updateBatteryThreshold(false, -1))
            restrictions.setApplicationRestrictions(Bundle().apply {
                putInt("batt_warn_percent", 70)
                putInt("batt_alert_percent", 15)
            })
            assertEquals(DataRepository.BatteryThresholdResult.MANAGED, repo.updateBatteryThreshold(true, 70))
            assertEquals(DataRepository.BatteryThresholdResult.MANAGED, repo.updateBatteryThreshold(false, 15))
            assertEquals(60, recreated.getBatteryWarnPercentage.first())
            assertEquals(20, recreated.getBatteryAlertPercentage.first())
        } finally {
            restrictions.setApplicationRestrictions(Bundle())
        }
    }

    @Test fun adbCompanionSettingRespectsAuthorizationAndNetworkLocks() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repo = DataRepository(context)
        val restrictions = shadowOf(context.getSystemService(RestrictionsManager::class.java))
        restrictions.setApplicationRestrictions(Bundle())
        try {
            for (enabled in listOf(true, false)) {
                repo.storeEnableCompanionAppService(!enabled)
                AdbTestControls.setEnabled(context, true)
                val generation = requireNotNull(AdbTestControls.consumeRequest(context))
                val request = CotTestDispatch("id", null, generation, android.os.SystemClock.elapsedRealtime() + 60_000)
                repo.storeNetworkPreferencesLocked(true)
                assertEquals("managed_or_locked", AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
                repo.storeNetworkPreferencesLocked(false)
                repo.enablePhoneManagedSettings("AA:BB")
                repo.setPhoneManagementSessionActive(true)
                assertEquals("managed_or_locked", AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
                repo.setPhoneManagementSessionActive(false)
                repo.clearPhoneManagedSettingsForPeer("AA:BB")
                restrictions.setApplicationRestrictions(Bundle().apply {
                    putBoolean("enable_companion_plugin", !enabled)
                })
                assertEquals("managed_or_locked", AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
                restrictions.setApplicationRestrictions(Bundle())
                val otherSettings = listOf(repo.getEnableTakEndpoint.first(), repo.getEnableMulticast.first())
                assertNull(AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(enabled, repo.getEnableCompanionAppService.first())
                assertEquals(otherSettings, listOf(repo.getEnableTakEndpoint.first(), repo.getEnableMulticast.first()))
                assertNull(AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                repo.storeEnableCompanionAppService(!enabled)
                val expired = request.copy(deadlineElapsedMillis = android.os.SystemClock.elapsedRealtime())
                assertEquals("disabled_or_expired", AdbTestControlReceiver.setCompanion(context, repo, expired, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
                AdbTestControls.setEnabled(context, false)
                assertEquals("disabled_or_expired", AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
                AdbTestControls.setEnabled(context, true)
                assertEquals("disabled_or_expired", AdbTestControlReceiver.setCompanion(context, repo, request, enabled))
                assertEquals(!enabled, repo.getEnableCompanionAppService.first())
            }
        } finally {
            repo.setPhoneManagementSessionActive(false)
            repo.clearPhoneManagedSettingsForPeer("AA:BB")
            repo.storeNetworkPreferencesLocked(false)
            restrictions.setApplicationRestrictions(Bundle())
            AdbTestControls.setEnabled(context, false)
        }
    }

    @Test fun adbCompanionPolicyRejectionIsAtomic() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        for (enabled in listOf(true, false)) {
            repo.storeEnableCompanionAppService(!enabled)
            assertEquals("revoked", repo.setAdbCompanion(enabled) { "revoked" })
            assertEquals(!enabled, repo.getEnableCompanionAppService.first())
        }
    }

    @Test fun takEndpointDiagnosticReportsStoredValuesAndDefaultWithoutWriting() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        val before = repo.legacyDataStore().data.first()
        val unset = repo.getTakEndpointSettingSnapshot()
        assertNull(unset.storedValue)
        assertEquals(com.aitech.weartak_civ.DEFAULT_ENABLE_TAK_ENDPOINT, unset.effectiveValue)
        assertEquals("default", unset.source)
        assertEquals(before, repo.legacyDataStore().data.first())
        for (value in listOf(true, false)) {
            repo.storeEnableTakEndpoint(value)
            val saved = repo.legacyDataStore().data.first()
            val snapshot = DataRepository(RuntimeEnvironment.getApplication()).getTakEndpointSettingSnapshot()
            assertEquals(value, snapshot.storedValue)
            assertEquals(repo.getEnableTakEndpoint.first(), snapshot.effectiveValue)
            assertEquals("stored", snapshot.source)
            assertEquals(saved, repo.legacyDataStore().data.first())
        }
    }

    @Test fun multicastBondRejectsWritesWithoutChangingSavedChoiceAndReleaseRestoresControl() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.storeEnableMulticast(true)
        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        repo.storeEnableMulticast(false)
        assertTrue(repo.getEnableMulticast.first())
        repo.setPhoneManagementSessionActive(false)
        assertTrue(repo.getEnableMulticast.first())
        repo.storeEnableMulticast(false)
        assertFalse(repo.getEnableMulticast.first())
    }

    @Test fun bondLockRequiresBothSavedManagementAndLiveManagedSessionNotJustCompanionReadiness() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        assertFalse(repo.phoneManagedSettingsLocked.first())
        repo.setCompanionAppConnected()
        assertFalse(repo.phoneManagedSettingsLocked.first())
        repo.enablePhoneManagedSettings("AA:BB")
        assertFalse(repo.phoneManagedSettingsLocked.first())
        repo.setPhoneManagementSessionActive(true)
        assertTrue(repo.phoneManagedSettingsLocked.first())
        repo.setPhoneManagementSessionActive(false)
        assertFalse(repo.phoneManagedSettingsLocked.first())
        repo.storeNetworkPreferencesLocked(true)
        assertTrue(repo.networkSettingsLocked.first())
        assertFalse(repo.phoneManagedSettingsLocked.first())
    }

    @Before fun clearPreferences() = runBlocking {
        MainActivity.device_uid = "network-toggle-test"
        DataRepository(RuntimeEnvironment.getApplication()).legacyDataStore().edit { it.clear() }
        Unit
    }

    @Test fun acceptedLocalChoiceIsAtomicAndManagedPolicyDoesNotEraseIt() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.storeEnableTakEndpoint(false)
        val local = repo.legacyDataStore().data.first()
        assertEquals(false, local[TAK_ENDPOINT_ENABLED])
        assertEquals(false, local[TAK_ENDPOINT_USER_CHOICE])
        repo.storeManagedNetworkToggles(tak = true)
        assertTrue(repo.getEnableTakEndpoint.first())
        assertEquals(false, repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        repo.storeManagedNetworkToggles()
        assertTrue(repo.getEnableTakEndpoint.first())
        repo.storeEnableTakEndpoint(true)
        val enabled = repo.legacyDataStore().data.first()
        assertEquals(true, enabled[TAK_ENDPOINT_ENABLED])
        assertEquals(true, enabled[TAK_ENDPOINT_USER_CHOICE])
    }

    @Test fun absentManagedFieldsPreserveEveryOtherMasterAndDoNotMarkUserChoice() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.storeEnableMulticast(true)
        repo.storeEnableSitxService(true)
        repo.storeEnableDittoService(true)
        repo.storeEnableCompanionAppService(true)
        repo.storeManagedNetworkToggles(tak = false)
        assertFalse(repo.getEnableTakEndpoint.first())
        assertTrue(repo.getEnableMulticast.first())
        assertTrue(repo.getEnableSitxService.first())
        assertTrue(repo.getEnableDittoService.first())
        assertTrue(repo.getEnableCompanionAppService.first())
        assertNull(repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        repo.storeManagedNetworkToggles()
        assertFalse(DataRepository(RuntimeEnvironment.getApplication()).getEnableTakEndpoint.first())
    }

    @Test fun rejectedLocalToggleDoesNotInventExplicitChoice() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.storeNetworkPreferencesLocked(true)
        repo.storeEnableTakEndpoint(false)
        assertTrue(repo.getEnableTakEndpoint.first())
        assertNull(repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        repo.storeNetworkPreferencesLocked(false)
        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        try {
            repo.storeEnableTakEndpoint(false)
            assertTrue(repo.getEnableTakEndpoint.first())
            assertNull(repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        } finally {
            repo.setPhoneManagementSessionActive(false)
            repo.clearPhoneManagedSettingsForPeer("AA:BB")
        }
    }

    @Test fun emptyManagedBundleCannotReproduceUpgradeOffRegressionButSuppliedPolicyWins() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        suspend fun apply(bundle: Bundle) {
            val parsed = ManagedNetworkToggles.parse(bundle)
            repo.storeManagedNetworkToggles(parsed.tak, parsed.multicast, parsed.sitx,
                parsed.ditto, parsed.companion)
        }
        apply(Bundle())
        assertTrue(repo.getEnableTakEndpoint.first())
        assertNull(repo.legacyDataStore().data.first()[TAK_ENDPOINT_ENABLED])
        repo.storeEnableTakEndpoint(false)
        apply(Bundle().apply { putString("license_key", "unrelated") })
        assertFalse(repo.getEnableTakEndpoint.first())
        assertEquals(false, repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        repo.storeNetworkPreferencesLocked(true)
        apply(Bundle().apply { putStringArray("select_data_endpoints", arrayOf("TAK")) })
        assertTrue(repo.getEnableTakEndpoint.first())
        assertEquals(false, repo.legacyDataStore().data.first()[TAK_ENDPOINT_USER_CHOICE])
        apply(Bundle().apply { putStringArray("select_data_endpoints", emptyArray()) })
        assertFalse(repo.getEnableTakEndpoint.first())
        apply(Bundle())
        assertFalse(repo.getEnableTakEndpoint.first())
    }

    @Test fun masterDefaultsOnAndNetworkLockRejectsAlternateToggleWriters() = runBlocking {
        MainActivity.device_uid = "network-toggle-test"
        val app = RuntimeEnvironment.getApplication()
        val repo = DataRepository(app)
        assertTrue(repo.getEnableTakEndpoint.first())
        repo.storeEnableTakEndpoint(false)
        assertFalse(DataRepository(app).getEnableTakEndpoint.first())
        val before = listOf(repo.getEnableMulticast.first(), repo.getEnableSitxService.first(),
            repo.getEnableDittoService.first(), repo.getEnableCompanionAppService.first())
        repo.storeNetworkPreferencesLocked(true)
        try {
            repo.storeEnableTakEndpoint(true)
            repo.storeEnableMulticast(!before[0])
            repo.storeEnableSitxService(!before[1])
            repo.storeEnableDittoService(!before[2])
            repo.storeEnableCompanionAppService(!before[3])
            assertFalse(repo.getEnableTakEndpoint.first())
            assertEquals(before, listOf(repo.getEnableMulticast.first(), repo.getEnableSitxService.first(),
                repo.getEnableDittoService.first(), repo.getEnableCompanionAppService.first()))
        } finally {
            repo.storeNetworkPreferencesLocked(false)
            repo.storeEnableTakEndpoint(true)
        }
    }

    @Test fun activePhoneManagementBlocksLocalWritersButNotTrustedManagedConfiguration() = runBlocking {
        MainActivity.device_uid = "network-managed-toggle-test"
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        repo.storeEnableTakEndpoint(true)
        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        try {
            repo.storeEnableTakEndpoint(false)
            assertTrue(repo.getEnableTakEndpoint.first())
            repo.storeNetworkPreferencesLocked(true)
            assertNull(repo.clearPhoneManagedSettingsFromNetworkSettings("AA:BB"))
            assertTrue(repo.phoneManagedSettingsEnabled.first())
            repo.storeManagedNetworkToggles(false, false, false, false, false)
            assertFalse(repo.getEnableTakEndpoint.first())
            assertFalse(repo.getEnableMulticast.first())
            assertFalse(repo.getEnableSitxService.first())
            assertFalse(repo.getEnableDittoService.first())
            assertFalse(repo.getDittoPluginNetworkEnabled.first())
            assertFalse(repo.getEnableCompanionAppService.first())
        } finally {
            repo.setPhoneManagementSessionActive(false)
            repo.clearPhoneManagedSettingsForPeer("AA:BB")
            repo.storeNetworkPreferencesLocked(false)
            repo.storeEnableTakEndpoint(true)
        }
    }

    @Test fun dittoPluginNetworkPolicyPersistsAndHonorsBothNetworkLocks() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        assertTrue(repo.getDittoPluginNetworkEnabled.first())
        assertNull(repo.storeDittoPluginNetworkEnabled(false))
        assertFalse(DataRepository(RuntimeEnvironment.getApplication())
            .getDittoPluginNetworkEnabled.first())

        repo.storeNetworkPreferencesLocked(true)
        assertNotNull(repo.storeDittoPluginNetworkEnabled(true))
        assertFalse(repo.getDittoPluginNetworkEnabled.first())
        repo.storeNetworkPreferencesLocked(false)

        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        try {
            assertNotNull(repo.storeDittoPluginNetworkEnabled(true))
            assertFalse(repo.getDittoPluginNetworkEnabled.first())
            repo.storeManagedNetworkToggles(ditto = true)
            assertTrue(repo.getDittoPluginNetworkEnabled.first())
        } finally {
            repo.setPhoneManagementSessionActive(false)
            repo.clearPhoneManagedSettingsForPeer("AA:BB")
        }
    }

    @Test fun legacyDittoForwardingChoiceMigratesOnceAndManagedPolicyWins() = runBlocking {
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        assertNull(repo.storeDittoPluginNetworkEnabled(true))
        assertTrue(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = false))
        assertNull(repo.storeDittoPluginNetworkEnabled(false))
        assertFalse(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = true))

        repo.legacyDataStore().edit { it.clear() }
        assertFalse(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = false))
        assertFalse(repo.getDittoPluginNetworkEnabled.first())

        repo.legacyDataStore().edit { it.clear() }
        assertTrue(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = true))
        assertTrue(repo.getDittoPluginNetworkEnabled.first())

        repo.legacyDataStore().edit { it.clear() }
        repo.storeNetworkPreferencesLocked(true)
        assertFalse(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = false))
        assertNotNull(repo.storeDittoPluginNetworkEnabled(true))
        assertFalse(repo.getDittoPluginNetworkEnabled.first())
        repo.storeManagedNetworkToggles(ditto = true)
        assertTrue(repo.initializeDittoPluginNetworkPolicy(legacyEnabled = false))
        assertTrue(repo.getDittoPluginNetworkEnabled.first())
        repo.storeNetworkPreferencesLocked(false)
    }
}
