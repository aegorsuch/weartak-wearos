package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.presentation.MainActivity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompanionTransportStartupTest {
    @Test
    fun enabledCompanionWithoutLiveConnectionNeverSuppressesDirectTransports() = runBlocking {
        MainActivity.device_uid = "startup-watch"
        val repository = DataRepository(RuntimeEnvironment.getApplication())
        repository.awaitCompanionHistoryLoaded()
        repository.clearCompanionAppReadinessHistory()
        val previouslyEnabled = repository.getEnableCompanionAppService.first()
        val previousReportingInterval = CotDispatchService.actualReportingIntervalSecs
        CotDispatchService.actualReportingIntervalSecs = 15

        try {
            repository.storeEnableCompanionAppService(true)
            assertFalse(repository.hasCompanionEverBeenReady())
            assertFalse(repository.shouldSuppressWatchTransportNow())
            assertFalse(repository.watchTransportSuppressed.first())
            val standalonePli = repository.snapshotPli()
            assertTrue(standalonePli.time.stale - standalonePli.time.time > 45_000L)

            repository.setCompanionAppConnected()
            assertTrue(repository.shouldSuppressWatchTransportNow())
            repository.setCompanionAppDisconnected()
            assertTrue(repository.companionEverReady.value == true)
            assertTrue(repository.getEnableCompanionAppService.first())
            assertFalse(repository.shouldSuppressWatchTransportNow())
            assertFalse(repository.watchTransportSuppressed.first())
            val restartedRepository = DataRepository(RuntimeEnvironment.getApplication())
            restartedRepository.awaitCompanionHistoryLoaded()
            assertTrue(restartedRepository.getEnableCompanionAppService.first())
            assertFalse(restartedRepository.shouldSuppressWatchTransportNow())
            assertFalse(restartedRepository.watchTransportSuppressed.first())
            val companionPli = repository.snapshotPli()
            assertEquals(45_000L, companionPli.time.stale - companionPli.time.time)
        } finally {
            CotDispatchService.actualReportingIntervalSecs = previousReportingInterval
            repository.clearCompanionAppReadinessHistory()
            repository.storeEnableCompanionAppService(previouslyEnabled)
        }
    }
}
