/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ

import android.content.Context
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.aitech.weartak_civ.cot.CotTcpStreamFramer
import com.aitech.weartak_civ.cot.TakServerCotEnvelope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

internal interface CotTcpReceiver : Closeable {
    suspend fun receive(sourceSessionId: String, onCot: suspend (TakServerCotEnvelope) -> Unit)
    suspend fun sendReply(connectionId: String, xml: String): Boolean = false
}

internal class WifiCotTcpReceiver internal constructor(
    private val serverSocket: ServerSocket,
    private val allowedPrefixes: List<IpPrefix>,
    private val localAddresses: Set<InetAddress>
) : CotTcpReceiver {
    private val clients = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())
    private class ReplyConnection(val socket: Socket) {
        val outputMutex = Mutex()
    }
    private val replyConnections = ConcurrentHashMap<String, ReplyConnection>()

    override suspend fun receive(
        sourceSessionId: String,
        onCot: suspend (TakServerCotEnvelope) -> Unit
    ) = coroutineScope {
        val activeClients = AtomicInteger()
        try {
            while (currentCoroutineContext().isActive) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (error: SocketException) {
                    currentCoroutineContext().ensureActive()
                    throw IOException("TCP/4242 listener stopped unexpectedly", error)
                }
                if (!isPeerOnLink(socket.inetAddress, allowedPrefixes, localAddresses)) {
                    closeSocket(socket)
                    continue
                }
                if (activeClients.incrementAndGet() > MAX_CONNECTIONS) {
                    activeClients.decrementAndGet()
                    closeSocket(socket)
                    continue
                }
                try {
                    socket.soTimeout = SOCKET_POLL_TIMEOUT_MS
                    clients += socket
                } catch (error: Exception) {
                    activeClients.decrementAndGet()
                    closeSocket(socket)
                    if (error is IOException) {
                        Log.w(TAG, "TCP peer setup failed", error)
                        continue
                    }
                    throw error
                }
                launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
                    val connectionId = UUID.randomUUID().toString()
                    val connection = ReplyConnection(socket)
                    replyConnections[connectionId] = connection
                    try {
                        receiveConnection(socket, sourceSessionId, connectionId, onCot)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        Log.w(TAG, "TCP/4242 peer connection ended")
                    } finally {
                        replyConnections.remove(connectionId, connection)
                        clients -= socket
                        closeSocket(socket)
                        activeClients.decrementAndGet()
                    }
                }
            }
        } finally {
            close()
        }
    }

    private suspend fun receiveConnection(
        socket: Socket,
        sourceSessionId: String,
        connectionId: String,
        onCot: suspend (TakServerCotEnvelope) -> Unit
    ) {
        val peerAddress = socket.inetAddress.hostAddress ?: return
        val framer = CotTcpStreamFramer { reason ->
            Log.w(TAG, "Discarding TCP CoT data reason=$reason")
        }
        val chunk = ByteArray(8_192)
        var lastReceivedAt = System.nanoTime()
        val connectedAt = lastReceivedAt
        var receivedBytes = 0
        var eventStartedAt: Long? = null
        val input = socket.getInputStream()
        while (currentCoroutineContext().isActive) {
            if (System.nanoTime() - connectedAt >= MAX_CONNECTION_DURATION_NANOS) {
                Log.w(TAG, "TCP peer closed: connection lifetime exceeded")
                return
            }
            if (eventStartedAt?.let { System.nanoTime() - it >= MAX_EVENT_DURATION_NANOS } == true) return
            val count = try {
                input.read(chunk)
            } catch (_: SocketTimeoutException) {
                val now = System.nanoTime()
                if (now - lastReceivedAt >= IDLE_TIMEOUT_NANOS ||
                    eventStartedAt?.let { now - it >= MAX_EVENT_DURATION_NANOS } == true) return
                continue
            }
            if (count < 0) return
            receivedBytes += count
            if (receivedBytes > MAX_CONNECTION_BYTES) {
                Log.w(TAG, "TCP peer closed: connection byte limit exceeded")
                return
            }
            lastReceivedAt = System.nanoTime()
            for (xml in framer.append(chunk, 0, count)) {
                currentCoroutineContext().ensureActive()
                onCot(
                    TakServerCotEnvelope(
                        sourceServerId = "tcp:$peerAddress:$PORT",
                        sourceServerAddress = peerAddress,
                        receivedAt = System.currentTimeMillis(),
                        rawXml = xml,
                        sourceSessionId = sourceSessionId,
                        sourcePeerAddress = peerAddress,
                        sourceReplyConnectionId = connectionId
                    )
                )
            }
            eventStartedAt = if (framer.hasPendingEvent) eventStartedAt ?: lastReceivedAt else null
        }
    }

    override suspend fun sendReply(connectionId: String, xml: String): Boolean {
        val connection = replyConnections[connectionId]
        if (connection == null) {
            Log.w(TAG, "TCP reply unavailable: originating peer disconnected")
            return false
        }
        val bytes = xml.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_REPLY_BYTES) {
            Log.w(TAG, "TCP reply rejected: response too large")
            return false
        }
        return withTimeoutOrNull(REPLY_TIMEOUT_MS) {
            connection.outputMutex.withLock {
                coroutineScope {
                    val watchdog = CoroutineScope(Dispatchers.Default).launch {
                        delay(REPLY_TIMEOUT_MS)
                        closeSocket(connection.socket)
                    }
                    var written = false
                    try {
                        withContext(Dispatchers.IO) {
                            if (replyConnections[connectionId] !== connection || connection.socket.isClosed) {
                                Log.w(TAG, "TCP reply unavailable: originating connection changed")
                                return@withContext false
                            }
                            connection.socket.getOutputStream().apply {
                                write(bytes)
                                flush()
                            }
                            written = true
                            true
                        }
                    } catch (error: IOException) {
                        Log.w(TAG, "TCP reply write failed", error)
                        false
                    } finally {
                        watchdog.cancel()
                        if (!written) closeSocket(connection.socket)
                    }
                }
            }
        } ?: run {
            Log.w(TAG, "TCP reply write timed out")
            closeSocket(connection.socket)
            false
        }
    }

    private fun closeSocket(socket: Socket) {
        try {
            socket.close()
        } catch (error: IOException) {
            Log.w(TAG, "TCP socket close failed", error)
        }
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch (error: IOException) {
            Log.w(TAG, "TCP listener close failed", error)
        }
        synchronized(clients) {
            clients.forEach(::closeSocket)
            clients.clear()
        }
    }

    companion object {
        const val PORT = 4242
        private const val TAG = "WearTAK-TcpCotReceiver"
        private const val MAX_CONNECTIONS = 2
        private const val SOCKET_POLL_TIMEOUT_MS = 1_000
        private const val IDLE_TIMEOUT_NANOS = 30_000_000_000L
        private const val MAX_EVENT_DURATION_NANOS = 30_000_000_000L
        private const val MAX_CONNECTION_DURATION_NANOS = 60_000_000_000L
        private const val MAX_CONNECTION_BYTES = 1_048_576
        private const val MAX_REPLY_BYTES = 262_144
        private const val REPLY_TIMEOUT_MS = 5_000L

        fun open(context: Context, network: Network): WifiCotTcpReceiver {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
                ?: throw IOException("ConnectivityManager unavailable")
            val capabilities = connectivity.getNetworkCapabilities(network)
                ?: throw IOException("Selected Wi-Fi network unavailable")
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                throw IOException("TCP/4242 listener requires Wi-Fi")
            }
            val links = connectivity.getLinkProperties(network)
                ?: throw IOException("Selected Wi-Fi network has no link properties")
            val addresses = links.linkAddresses.filter { link ->
                val address = link.address
                address is Inet4Address && !address.isAnyLocalAddress &&
                    !address.isLoopbackAddress && !address.isMulticastAddress
            }
            val local = addresses.firstOrNull()
                ?: throw IOException("Selected Wi-Fi network has no usable IPv4 address")
            val listener = ServerSocket()
            try {
                listener.reuseAddress = false
                listener.soTimeout = SOCKET_POLL_TIMEOUT_MS
                listener.bind(InetSocketAddress(local.address, PORT), MAX_CONNECTIONS)
                return WifiCotTcpReceiver(
                    listener,
                    addresses.map { IpPrefix(it.address, it.prefixLength) },
                    addresses.map { it.address }.toSet()
                )
            } catch (error: Exception) {
                runCatching { listener.close() }
                throw error
            }
        }

        internal fun isPeerOnLink(
            address: InetAddress,
            prefixes: List<IpPrefix>,
            localAddresses: Set<InetAddress> = emptySet()
        ): Boolean = address is Inet4Address && address !in localAddresses &&
            prefixes.any { it.contains(address) }
    }
}
