package com.aitech.weartak_civ.data

import android.app.Application
import com.aitech.weartak_civ.data.DataRepository.SmsNumber
import com.aitech.weartak_civ.presentation.MainActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SmsRecipientPersistenceTest {
    private lateinit var repository: DataRepository

    @Before fun setUp(): Unit = runBlocking {
        MainActivity.device_uid = "sms-recipient-test"
        repository = DataRepository(RuntimeEnvironment.getApplication())
        repository.storeSmsNumbersList(emptyList())
    }

    @Test fun staleSnapshotCannotOverwriteExistingRecipients() = runBlocking {
        val existing = listOf(SmsNumber("555-0100"))
        repository.storeSmsNumbersList(existing)
        assertFalse(repository.replaceSmsNumbersIfUnchanged(emptyList(), listOf(SmsNumber("555-0101"))))
        assertEquals(existing, repository.getSmsNumbersList.first())
    }

    @Test fun concurrentChangesCannotOverwriteEachOther() = runBlocking {
        val original = listOf(SmsNumber("555-0100"))
        repository.storeSmsNumbersList(original)
        val candidates = listOf(listOf(SmsNumber("555-0101")), listOf(SmsNumber("555-0102")))
        val results = candidates.map { candidate ->
            async { repository.replaceSmsNumbersIfUnchanged(original, candidate) }
        }.awaitAll()
        assertEquals(1, results.count { it })
        assertTrue(repository.getSmsNumbersList.first() in candidates)
    }
}
