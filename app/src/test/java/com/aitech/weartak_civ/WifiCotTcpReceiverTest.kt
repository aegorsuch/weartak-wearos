/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ

import android.net.IpPrefix
import android.app.Application
import com.aitech.weartak_civ.cot.TakServerCotEnvelope
import com.aitech.weartak_civ.cot.CotMessageParser
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.BloodhoundRepository
import com.aitech.weartak_civ.presentation.MainActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WifiCotTcpReceiverTest {
    @Test
    fun acceptsOnlyIpv4PeersOnSelectedWifiSubnets() {
        val local = InetAddress.getByName("192.168.10.7")
        val prefixes = listOf(IpPrefix(local, 24))

        assertTrue(WifiCotTcpReceiver.isPeerOnLink(
            InetAddress.getByName("192.168.10.99"), prefixes, setOf(local)))
        assertFalse(WifiCotTcpReceiver.isPeerOnLink(local, prefixes, setOf(local)))
        assertFalse(WifiCotTcpReceiver.isPeerOnLink(InetAddress.getByName("192.168.11.99"), prefixes))
        assertFalse(WifiCotTcpReceiver.isPeerOnLink(InetAddress.getByName("2001:db8::1"), prefixes))
    }

    @Test
    fun repliesUseActualConnectionAndRejectOtherOrExpiredConnectionIds() = runBlocking {
        val fixture = ReceiverFixture()
        val envelope = CompletableDeferred<TakServerCotEnvelope>()
        val reader = launch(Dispatchers.IO) {
            fixture.receiver.receive("wifi-session") {
                envelope.complete(it)
                awaitCancellation()
            }
        }
        val source = withTimeout(3_000) { envelope.await() }
        try {
            assertEquals("192.168.10.99", source.sourcePeerAddress)
            assertEquals("wifi-session", source.sourceSessionId)
            assertTrue(source.sourceServerId.startsWith("tcp:"))
            assertFalse(fixture.receiver.sendReply("tcp:unknown", "<event/>"))
            assertFalse(fixture.receiver.sendReply(requireNotNull(source.sourceReplyConnectionId), "x".repeat(262_145)))
            assertTrue(fixture.receiver.sendReply(requireNotNull(source.sourceReplyConnectionId), "<event uid='reply'></event>"))
            assertEquals("<event uid='reply'></event>", fixture.output.toString("UTF-8"))
            verify(exactly = 0) { fixture.socket.connect(any()) }
        } finally {
            withTimeout(3_000) { reader.cancelAndJoin() }
        }
        assertTrue(fixture.closed.get())
        assertFalse(fixture.receiver.sendReply(requireNotNull(source.sourceReplyConnectionId), "<event/>"))
    }

    @Test
    fun writeFailureReturnsFalseAndClosesOriginatingConnection() = runBlocking {
        val fixture = ReceiverFixture()
        every { fixture.socket.getOutputStream() } throws IOException("peer disconnected")
        val envelope = CompletableDeferred<TakServerCotEnvelope>()
        val reader = launch(Dispatchers.IO) {
            fixture.receiver.receive("wifi-session") {
                envelope.complete(it)
                awaitCancellation()
            }
        }
        try {
            val source = withTimeout(3_000) { envelope.await() }
            assertFalse(fixture.receiver.sendReply(requireNotNull(source.sourceReplyConnectionId), "<event/>"))
            assertTrue(fixture.closed.get())
        } finally {
            withTimeout(3_000) { reader.cancelAndJoin() }
        }
    }

    @Test
    fun stalledWriteTimesOutAndClosesSocketWithoutClaimingConfirmedWrite() = runBlocking {
        val fixture = ReceiverFixture()
        every { fixture.socket.getOutputStream() } returns object : OutputStream() {
            override fun write(value: Int) {
                if (!fixture.closedLatch.await(8, TimeUnit.SECONDS)) {
                    throw IOException("watchdog did not close socket")
                }
                throw IOException("socket closed")
            }
        }
        val envelope = CompletableDeferred<TakServerCotEnvelope>()
        val reader = launch(Dispatchers.IO) {
            fixture.receiver.receive("wifi-session") {
                envelope.complete(it)
                awaitCancellation()
            }
        }
        try {
            val source = withTimeout(3_000) { envelope.await() }
            assertFalse(withTimeout(7_000) {
                fixture.receiver.sendReply(requireNotNull(source.sourceReplyConnectionId), "<event/>")
            })
            assertTrue(fixture.closed.get())
        } finally {
            withTimeout(3_000) { reader.cancelAndJoin() }
        }
    }

    @Test
    fun thirdConcurrentPeerIsClosedAndCancellationClosesAdmittedPeers() = runBlocking {
        val peers = List(3) { ReceiverFixture() }
        val accepted = AtomicInteger()
        val thirdRejected = CompletableDeferred<Unit>()
        val server = mockk<ServerSocket>()
        every { server.accept() } answers {
            val index = accepted.getAndIncrement()
            if (index < peers.size) peers[index].socket else {
                Thread.sleep(10)
                throw SocketTimeoutException()
            }
        }
        every { server.close() } returns Unit
        every { peers[2].socket.close() } answers {
            peers[2].closed.set(true)
            thirdRejected.complete(Unit)
        }
        val receiver = WifiCotTcpReceiver(
            server, listOf(IpPrefix(InetAddress.getByName("192.168.10.7"), 24)), emptySet())
        val admitted = Channel<Unit>(Channel.UNLIMITED)
        val reader = launch(Dispatchers.IO) {
            receiver.receive("wifi-session") {
                admitted.send(Unit)
                awaitCancellation()
            }
        }
        try {
            withTimeout(3_000) {
                repeat(2) { admitted.receive() }
                thirdRejected.await()
            }
            assertTrue(peers[2].closed.get())
            assertTrue(admitted.tryReceive().isFailure)
        } finally {
            withTimeout(3_000) { reader.cancelAndJoin() }
        }
        assertTrue(peers.all { it.closed.get() })
    }

    @Test
    fun reconnectUpdatesAndDeletesSamePeerUserAndMarkerCopiesWithoutReusingReplyIds() = runBlocking {
        MainActivity.device_uid = "test-watch"
        MainActivity.versionNumber = "test"
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        val bloodhounds = mockk<BloodhoundRepository>(relaxed = true)
        val now = System.currentTimeMillis()
        fun xml(uid: String, type: String, time: Long, latitude: Int): String {
            val timestamp = Instant.ofEpochMilli(time)
            val stale = Instant.ofEpochMilli(now + 60_000)
            return """<event version="2.0" uid="$uid" type="$type" time="$timestamp" start="$timestamp" stale="$stale" how="m-g"><point lat="$latitude" lon="-87" hae="0" ce="10" le="10"/><detail><contact callsign="PEER"/></detail></event>"""
        }
        suspend fun reconnect(rawXml: String, session: String): TakServerCotEnvelope {
            val fixture = ReceiverFixture(rawXml)
            val envelope = CompletableDeferred<TakServerCotEnvelope>()
            val reader = launch(Dispatchers.IO) {
                fixture.receiver.receive(session) {
                    envelope.complete(it)
                    awaitCancellation()
                }
            }
            try {
                return withTimeout(3_000) { envelope.await() }
            } finally {
                withTimeout(3_000) { reader.cancelAndJoin() }
            }
        }
        for (type in listOf("a-f-G-U-C", "a-h-G")) {
            val uid = "reconnect-$type"
            val original = reconnect(xml(uid, type, now, 41), "wifi-1")
            val update = reconnect(xml(uid, type, now + 100, 42), "wifi-2")
            val delete = reconnect(xml(uid, "t-x-d-d", now + 200, 42), "wifi-3")
            assertEquals("tcp:192.168.10.99:4242", original.sourceServerId)
            assertEquals(original.sourceServerId, update.sourceServerId)
            assertEquals(original.sourceServerId, delete.sourceServerId)
            assertNotEquals(original.sourceReplyConnectionId, update.sourceReplyConnectionId)
            assertNotEquals(update.sourceReplyConnectionId, delete.sourceReplyConnectionId)
            if (type == "a-f-G-U-C") {
                for (event in listOf(original, update)) {
                    repo.applyReceivedUserEvent(
                        requireNotNull(CotMessageParser.parseUserPositionOrNull(event.rawXml)),
                        event.sourceServerAddress, event.sourceServerId, event.receivedAt)
                }
                withTimeout(3_000) {
                    repo.receivedUserList.first { users -> users.single { it.uid == uid }.location!!.lat == 42.0 }
                }
            } else {
                for (event in listOf(original, update)) {
                    repo.receiveMarkerEvent(
                        requireNotNull(CotMessageParser.parseMarkerOrNull(event.rawXml)), bloodhounds,
                        event.sourceServerAddress, event.sourceServerId, event.receivedAt)
                }
                withTimeout(3_000) {
                    repo.receivedMarkerList.first { markers -> markers.single { it.uid == uid }.location!!.lat == 42.0 }
                }
            }
            repo.receiveCotDeletion(
                requireNotNull(CotMessageParser.parseDeletionOrNull(delete.rawXml)),
                delete.sourceServerId, bloodhounds, delete.receivedAt)
            assertTrue(repo.receivedUserList.value.none { it.uid == uid })
            assertTrue(repo.receivedMarkerList.value.none { it.uid == uid })
        }
    }

    @Test
    fun expiredReplyIdCannotRouteToReconnectedSocketFromSamePeer() = runBlocking {
        val old = ReceiverFixture()
        val replacement = ReceiverFixture()
        val accepted = AtomicInteger()
        val server = mockk<ServerSocket>()
        every { server.accept() } answers {
            when (accepted.getAndIncrement()) {
                0 -> old.socket
                1 -> {
                    check(old.closedLatch.await(3, TimeUnit.SECONDS))
                    replacement.socket
                }
                else -> {
                    Thread.sleep(10)
                    throw SocketTimeoutException()
                }
            }
        }
        every { server.close() } returns Unit
        val receiver = WifiCotTcpReceiver(
            server, listOf(IpPrefix(InetAddress.getByName("192.168.10.7"), 24)), emptySet())
        val envelopes = Channel<TakServerCotEnvelope>(Channel.UNLIMITED)
        val reader = launch(Dispatchers.IO) {
            receiver.receive("wifi-session") {
                envelopes.send(it)
                if (old.closed.get()) awaitCancellation()
            }
        }
        try {
            val first = withTimeout(3_000) { envelopes.receive() }
            val second = withTimeout(3_000) { envelopes.receive() }
            assertEquals(first.sourceServerId, second.sourceServerId)
            assertNotEquals(first.sourceReplyConnectionId, second.sourceReplyConnectionId)
            assertFalse(receiver.sendReply(requireNotNull(first.sourceReplyConnectionId), "<event/>"))
            assertTrue(receiver.sendReply(requireNotNull(second.sourceReplyConnectionId), "<reply/>"))
            assertEquals("", old.output.toString("UTF-8"))
            assertEquals("<reply/>", replacement.output.toString("UTF-8"))
        } finally {
            withTimeout(3_000) { reader.cancelAndJoin() }
        }
    }

    private class ReceiverFixture(xml: String = "<event uid='peer'></event>") {
        val closed = AtomicBoolean()
        val closedLatch = CountDownLatch(1)
        val output = ByteArrayOutputStream()
        val socket = mockk<Socket>()
        private val server = mockk<ServerSocket>()
        val receiver: WifiCotTcpReceiver

        init {
            val accepted = AtomicBoolean()
            every { socket.inetAddress } returns InetAddress.getByName("192.168.10.99")
            every { socket.soTimeout = any() } returns Unit
            every { socket.isClosed } answers { closed.get() }
            every { socket.close() } answers {
                closed.set(true)
                closedLatch.countDown()
            }
            every { socket.getInputStream() } returns ByteArrayInputStream(xml.toByteArray())
            every { socket.getOutputStream() } returns output
            every { server.accept() } answers {
                if (accepted.compareAndSet(false, true)) socket else {
                    Thread.sleep(10)
                    throw SocketTimeoutException()
                }
            }
            every { server.close() } returns Unit
            receiver = WifiCotTcpReceiver(
                server, listOf(IpPrefix(InetAddress.getByName("192.168.10.7"), 24)), emptySet())
        }
    }
}
