package com.aitech.weartak_civ.service

import android.app.Application
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.integration.plugin.LacePluginAvailability
import com.aitech.weartak_civ.service.sitx.SitxServiceCommand
import com.aitech.weartak_civ.service.sitx.SitxServiceCommandBus
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SitxLaceQueueTest {
    @Test fun queuedPliIsRejectedAfterReportingChangesWhileOtherTrafficContinues() = runBlocking {
        val service = SitxTakService()
        val repo = DataRepository(org.robolectric.RuntimeEnvironment.getApplication())
        val socket = mockk<WebSocket>()
        every { socket.send(any<String>()) } returns true
        fun field(name: String) = SitxTakService::class.java.getDeclaredField(name).apply { isAccessible = true }
        field("dataRepo\$delegate").set(service, lazyOf(repo))
        @Suppress("UNCHECKED_CAST")
        val sockets = field("sockets").get(service) as MutableMap<String, WebSocket>
        sockets["flow"] = socket
        val scope = field("serviceScope").get(service) as CoroutineScope
        val before = SitxServiceCommandBus.commands.subscriptionCount.value
        val initial = repo.selfPliReportingState.first().generation
        try {
            SitxTakService::class.java.getDeclaredMethod("startSitxCommandBusCollector").apply {
                isAccessible = true
                invoke(service)
            }
            withTimeout(5_000) { SitxServiceCommandBus.commands.subscriptionCount.first { it > before } }
            val checking = CountDownLatch(1)
            val release = CountDownLatch(1)
            val rejected = CompletableDeferred<Boolean>()
            assertTrue(SitxServiceCommandBus.trySend(SitxServiceCommand.SendCot(
                "old", "flow", { rejected.complete(it) }, {
                    checking.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    runBlocking { repo.selfPliReportingState.first().permits(initial) }
                }
            )))
            assertTrue(checking.await(5, TimeUnit.SECONDS))
            repo.storeReportingStrategy(null)
            repo.storeReportingStrategy(true)
            release.countDown()
            assertFalse(withTimeout(5_000) { rejected.await() })
            verify(exactly = 0) { socket.send("old") }
            val accepted = CompletableDeferred<Boolean>()
            assertTrue(SitxServiceCommandBus.trySend(SitxServiceCommand.SendCot(
                "alert", "flow", { accepted.complete(it) }
            )))
            assertTrue(withTimeout(5_000) { accepted.await() })
            verify(exactly = 1) { socket.send("alert") }
        } finally {
            scope.cancel()
        }
    }

    @Test fun queuedPliIsRejectedAfterLaceChangesAndCurrentPliCanSend() = runBlocking {
        val service = SitxTakService()
        val repo = mockk<DataRepository>()
        every { repo.shouldSuppressWatchTransportNow() } returns false
        val socket = mockk<WebSocket>()
        every { socket.send(any<String>()) } returns true
        fun field(name: String) = SitxTakService::class.java.getDeclaredField(name).apply { isAccessible = true }
        field("dataRepo\$delegate").set(service, lazy { repo })
        @Suppress("UNCHECKED_CAST")
        val sockets = field("sockets").get(service) as MutableMap<String, WebSocket>
        sockets["flow"] = socket
        val scope = field("serviceScope").get(service) as CoroutineScope
        val before = SitxServiceCommandBus.commands.subscriptionCount.value
        LacePluginAvailability.beginMutation()
        LacePluginAvailability.finishMutation(0)
        LacePluginAvailability.setUsable(true)
        val oldToken = LacePluginAvailability.capture(0, true)
        try {
            SitxTakService::class.java.getDeclaredMethod("startSitxCommandBusCollector").apply {
                isAccessible = true
                invoke(service)
            }
            withTimeout(5_000) { SitxServiceCommandBus.commands.subscriptionCount.first { it > before } }
            val checking = CountDownLatch(1)
            val release = CountDownLatch(1)
            val rejected = CompletableDeferred<Boolean>()
            assertTrue(SitxServiceCommandBus.trySend(SitxServiceCommand.SendCot(
                "old", "flow", { rejected.complete(it) }, {
                    checking.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    LacePluginAvailability.isCurrent(oldToken)
                }
            )))
            assertTrue(checking.await(5, TimeUnit.SECONDS))
            LacePluginAvailability.setUsable(false)
            release.countDown()
            assertFalse(withTimeout(5_000) { rejected.await() })
            verify(exactly = 0) { socket.send("old") }
            val current = LacePluginAvailability.capture(0, false)
            val accepted = CompletableDeferred<Boolean>()
            assertTrue(SitxServiceCommandBus.trySend(SitxServiceCommand.SendCot(
                "new", "flow", { accepted.complete(it) }, { LacePluginAvailability.isCurrent(current) }
            )))
            assertTrue(withTimeout(5_000) { accepted.await() })
            verify(exactly = 1) { socket.send("new") }
        } finally {
            scope.cancel()
            LacePluginAvailability.setUsable(false)
        }
    }
}
