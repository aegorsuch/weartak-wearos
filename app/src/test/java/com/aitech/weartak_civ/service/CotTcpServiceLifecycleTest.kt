/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ.service

import android.app.Application
import android.net.Network
import com.aitech.weartak_civ.CotTcpReceiver
import com.aitech.weartak_civ.cot.TakServerCotEnvelope
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CotTcpServiceLifecycleTest {
    @Test
    fun receiverRunsOnlyOnEnabledUnsuppressedWifiAndClosesOnChangesAndShutdown() = runBlocking {
        val service = TAKConnectService()
        val configs = Channel<TAKConnectService.CotTcpConfig>(Channel.UNLIMITED)
        val opened = Channel<Pair<Network, BlockingReceiver>>(Channel.UNLIMITED)
        val network = mockk<Network>(name = "wifi")
        val otherNetwork = mockk<Network>(name = "other-wifi")
        val enabled = TAKConnectService.CotTcpConfig(network, true, false)
        val collector = launch {
            service.collectCotTcpReceivers(configs.receiveAsFlow(), openReceiver = { selected ->
                BlockingReceiver().also { opened.trySend(selected to it).getOrThrow() }
            })
        }

        try {
            configs.send(enabled.copy(network = null))
            configs.send(enabled.copy(enabled = false))
            configs.send(enabled.copy(watchTransportSuppressed = true))
            yield()
            assertTrue(opened.tryReceive().isFailure)

            configs.send(enabled)
            val (firstNetwork, first) = withTimeout(3_000) { opened.receive() }
            assertEquals(network, firstNetwork)
            withTimeout(3_000) { first.started.await() }

            configs.send(enabled.copy(watchTransportSuppressed = true))
            withTimeout(3_000) { first.closed.await() }
            assertNull(activeTcpSource())

            configs.send(enabled)
            val (secondNetwork, second) = withTimeout(3_000) { opened.receive() }
            assertEquals(network, secondNetwork)
            second.started.await()

            configs.send(enabled.copy(network = otherNetwork))
            withTimeout(3_000) { second.closed.await() }
            val (thirdNetwork, third) = withTimeout(3_000) { opened.receive() }
            assertEquals(otherNetwork, thirdNetwork)
            third.started.await()

            configs.send(enabled.copy(network = otherNetwork,
                linkProperties = mockk<android.net.LinkProperties>(name = "changed Wi-Fi address")))
            withTimeout(3_000) { third.closed.await() }
            val (_, fourth) = withTimeout(3_000) { opened.receive() }
            fourth.started.await()
            collector.cancelAndJoin()
            withTimeout(3_000) { fourth.closed.await() }
            assertNull(activeTcpSource())
            assertFalse(collector.isActive)
        } finally {
            collector.cancelAndJoin()
        }
    }

    private fun activeTcpSource(): Pair<*, *>? =
        TAKConnectService::class.java.getDeclaredField("activeTcpSource").let {
            it.isAccessible = true
            it.get(null) as Pair<*, *>?
        }

    private class BlockingReceiver : CotTcpReceiver {
        val started = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        private val isClosed = AtomicBoolean()

        override suspend fun receive(
            sourceSessionId: String,
            onCot: suspend (TakServerCotEnvelope) -> Unit
        ) {
            started.complete(Unit)
            awaitCancellation()
        }

        override fun close() {
            if (isClosed.compareAndSet(false, true)) closed.complete(Unit)
        }
    }
}
