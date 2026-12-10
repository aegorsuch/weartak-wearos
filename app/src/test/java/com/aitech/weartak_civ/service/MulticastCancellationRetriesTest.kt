package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.cot.CotOutboundMessage
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MulticastCancellationRetriesTest {
    @Test
    fun lostFirstPacketGetsBoundedRetriesWithoutRestartingForDuplicateSchedule() = runTest {
        val message = mockk<CotOutboundMessage>()
        val sent = mutableListOf<CotOutboundMessage>()
        val retries = MulticastCancellationRetries(backgroundScope, Mutex()) { sent += it; true }
        retries.schedule("alert", "first", message)
        retries.schedule("alert", "first", message)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(message), sent)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf(message, message), sent)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(2, sent.size)
    }

    @Test
    fun reactivationInvalidatesOldRetryEvenWhileItWaitsForAlertLock() = runTest {
        val mutex = Mutex()
        val sent = mutableListOf<CotOutboundMessage>()
        val old = mockk<CotOutboundMessage>()
        val next = mockk<CotOutboundMessage>()
        val retries = MulticastCancellationRetries(backgroundScope, mutex) { sent += it; true }
        mutex.lock()
        retries.schedule("alert", "old", old)
        advanceTimeBy(1_000)
        runCurrent()
        retries.invalidate("alert")
        retries.schedule("alert", "new", next)
        mutex.unlock()
        advanceTimeBy(3_001)
        runCurrent()
        assertEquals(listOf(next, next), sent)
    }

    @Test
    fun disabledAuthorizationStopsFurtherAttemptsAndScopeShutdownStopsWork() = runTest {
        val message = mockk<CotOutboundMessage>()
        var active = true
        var writes = 0
        val scope = backgroundScope
        val retries = MulticastCancellationRetries(scope, Mutex()) {
            if (active) writes++
            active
        }
        retries.schedule("first", "one", message)
        advanceTimeBy(1_000)
        runCurrent()
        active = false
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, writes)

        val job = Job()
        val child = kotlinx.coroutines.CoroutineScope(scope.coroutineContext + job)
        val stopped = MulticastCancellationRetries(child, Mutex()) { writes++; true }
        stopped.schedule("second", "two", message)
        job.cancel()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, writes)
        assertTrue(job.isCancelled)
    }
}
