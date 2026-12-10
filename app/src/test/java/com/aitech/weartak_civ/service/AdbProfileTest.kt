package com.aitech.weartak_civ.service

import android.app.Application
import androidx.datastore.preferences.core.edit
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.command.ProfileOptions
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.events.InteractionPliRefresh
import com.aitech.weartak_civ.events.PliRefreshReason
import com.aitech.weartak_civ.presentation.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import java.time.Year

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AdbProfileTest {
    class RefreshObserver {
        val reasons = mutableListOf<PliRefreshReason>()
        @Subscribe fun onRefresh(event: InteractionPliRefresh) { reasons += event.reason }
    }

    private val context: Application = RuntimeEnvironment.getApplication()
    private lateinit var repo: DataRepository
    private val options = ProfileOptions(
        teams = { listOf("Red", "Cyan") },
        roles = { listOf("MIL" to "Medic") },
        sexes = { listOf("Male", "Female") },
        userTypes = { listOf(context.getString(R.string.unit_civilian)) }
    )

    @Before fun setup() = runBlocking {
        MainActivity.device_uid = "test-watch"
        MainActivity.versionNumber = "test"
        repo = DataRepository(context)
        repo.legacyDataStore().edit { it.clear() }
        Unit
    }

    private suspend fun validated(text: String): AdbProfileValues =
        requireNotNull(AdbProfile.validate(requireNotNull(AdbProfile.parse(text.toByteArray())), options))

    @Test fun inputIsBoundedAndStrict() {
        assertNull(AdbProfile.parse(byteArrayOf()))
        assertNull(AdbProfile.parse(ByteArray(2049) { 65 }))
        assertNull(AdbProfile.parse(byteArrayOf(-1)))
        assertNull(AdbProfile.parse("team=Red\nteam=Cyan".toByteArray()))
        assertNull(AdbProfile.parse("unknown=x".toByteArray()))
        assertNull(AdbProfile.parse("team=Red\n\nrole=Medic".toByteArray()))
        assertNull(AdbProfile.parse("callsign=${"x".repeat(129)}".toByteArray()))
        assertEquals(mapOf("team" to "Red", "role" to "Medic"),
            AdbProfile.parse("team=Red\r\nrole=Medic\r\n".toByteArray()))
    }

    @Test fun optionsUseStoredSettingsWithoutMainActivityInitialization() = runBlocking {
        repo.storeTeamNames("Red,Cyan")
        repo.storeTeamColors("Red")
        repo.storeCategoryRolesList(listOf(
            com.aitech.weartak_civ.Utils.SettingsUtils.CategoryRolesEntry("MIL", listOf("Medic"))
        ))
        val previous = MainActivity.categoryRolesEntryLists
        try {
            MainActivity.categoryRolesEntryLists = emptyList()
            val actual = AdbProfile.options(context, repo)
            assertEquals(listOf("Red"), actual.teams())
            assertEquals(listOf("MIL" to "Medic"), actual.roles())
            assertNotNull(AdbProfile.validate(mapOf("team" to "Red", "role" to "Medic"), actual))
            assertNull(AdbProfile.validate(mapOf("team" to "Cyan"), actual))
        } finally {
            MainActivity.categoryRolesEntryLists = previous
        }
    }

    @Test fun emptyStoredRolesUseApplicationDefaults() = runBlocking {
        val actual = AdbProfile.options(context, repo)
        assertTrue(actual.roles().any { it.second == "K9" })
    }

    @Test fun invalidValueRejectsEntireProfileAndValuesAreRedacted() = runBlocking {
        val fields = requireNotNull(AdbProfile.parse("team=Red\nweight=1001".toByteArray()))
        assertNull(AdbProfile.validate(fields, options))
        val valid = validated("callsign=PRIVATE\nweight=200")
        assertFalse(valid.toString().contains("PRIVATE"))
        assertFalse(valid.toString().contains("200"))
    }

    @Test fun writesAndComparesOneAtomicSnapshot() = runBlocking {
        val unit = context.getString(R.string.unit_civilian)
        val values = validated("callsign=TEST\nteam=Red\nrole=Medic\nheight=6-1\nweight=200\n" +
            "birthyear=2000\nsex=Male\nusertype=$unit\npants=32\nwaist=34")
        assertEquals(DataRepository.AdbProfileWriteResult.APPLIED, repo.applyAdbProfile(values) { true })
        val matches = repo.matchesAdbProfile(values)
        assertEquals(10, matches.size)
        assertTrue(matches.values.all { it })
        assertEquals(Year.now().value - 2000, repo.getPhysiologicalMetricAge.first())
        assertEquals(2000, repo.confirmedBirthYear.first())
        assertEquals("civilian", repo.getPhysiologicalMetricUserType.first())
        assertFalse(repo.matchesAdbProfile(validated("weight=201")).getValue("weight"))
    }

    @Test fun inactiveOrManagedIdentityChangesNothing() = runBlocking {
        repo.storeCallsign("BEFORE")
        repo.storePhysiologicalMetricWeight(100)
        val values = validated("callsign=AFTER\nweight=200")
        assertEquals(DataRepository.AdbProfileWriteResult.INACTIVE, repo.applyAdbProfile(values) { false })
        assertEquals("BEFORE", repo.getCallsign.first())
        assertEquals(100, repo.getPhysiologicalMetricWeight.first())
        repo.enablePhoneManagedSettings("AA:BB")
        repo.setPhoneManagementSessionActive(true)
        assertEquals(DataRepository.AdbProfileWriteResult.MANAGED, repo.applyAdbProfile(values) { true })
        assertEquals("BEFORE", repo.getCallsign.first())
        assertEquals(100, repo.getPhysiologicalMetricWeight.first())
        assertEquals(DataRepository.AdbProfileWriteResult.APPLIED,
            repo.applyAdbProfile(validated("weight=200")) { true })
        assertEquals(200, repo.getPhysiologicalMetricWeight.first())
    }

    @Test fun pendingManagementSnapshotBlocksIdentityUntilRestored() = runBlocking {
        repo.storeCallsign("BEFORE")
        repo.enablePhoneManagedSettings("AA:BB")
        repo.applyPhoneManagedSettings("PHONE", "Cyan", "Medic", 15)
        assertEquals(DataRepository.AdbProfileWriteResult.MANAGED,
            repo.applyAdbProfile(validated("callsign=WATCH\nteam=Red\nrole=Medic")) { true })
        repo.restorePhoneManagedSnapshot()
        assertEquals(DataRepository.AdbProfileWriteResult.APPLIED,
            repo.applyAdbProfile(validated("callsign=WATCH\nteam=Red\nrole=Medic")) { true })
        assertEquals("WATCH", repo.getCallsign.first())
        assertEquals("Red", repo.getTeam.first())
        assertEquals("Medic", repo.getRole.first())
    }

    @Test fun identityChangesRequestNormalPliRefresh() = runBlocking {
        val observer = RefreshObserver()
        EventBus.getDefault().register(observer)
        try {
            val values = validated("callsign=NEW\nteam=Red\nrole=Medic")
            assertEquals(DataRepository.AdbProfileWriteResult.APPLIED, repo.applyAdbProfile(values) { true })
            assertEquals(listOf(PliRefreshReason.CALLSIGN_CHANGED, PliRefreshReason.TEAM_CHANGED,
                PliRefreshReason.ROLE_CHANGED), observer.reasons)
            observer.reasons.clear()
            repo.applyAdbProfile(values) { true }
            assertTrue(observer.reasons.isEmpty())
        } finally {
            EventBus.getDefault().unregister(observer)
        }
    }
}
