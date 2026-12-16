package com.aitech.weartak_civ.service

import okhttp3.HttpUrl
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.UUID

internal class LocalDiagnosticsServer(address: InetAddress, private val bytes: ByteArray) : Closeable {
    private val token = UUID.randomUUID().toString()
    private val server = ServerSocket().apply { bind(InetSocketAddress(address, 0)) }
    @Volatile private var activeClient: Socket? = null
    val url: HttpUrl = HttpUrl.Builder().scheme("http").host(address.hostAddress!!)
        .port(server.localPort).addPathSegment("getfile").addQueryParameter("file", token).build()

    fun serve() {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (error: SocketException) {
                if (server.isClosed) {
                    activeClient = null
                    return
                }
                throw error
            }
            client.use { socket ->
                activeClient = socket
                if (server.isClosed) return
                socket.soTimeout = 15_000
                try {
                    val input = socket.getInputStream()
                    val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n") && header.length < 8192) {
                        val next = input.read()
                        if (next < 0) break
                        header.append(next.toChar())
                    }
                    val expected = "GET ${url.encodedPath}?${url.encodedQuery} HTTP/"
                    val valid = header.endsWith("\r\n\r\n") && header.startsWith(expected)
                    val output = socket.getOutputStream()
                    if (valid) {
                        output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                        output.write(bytes)
                    } else {
                        output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII))
                    }
                    output.flush()
                } catch (error: IOException) {
                    if (!server.isClosed)
                        android.util.Log.w("LocalDiagnosticsServer", "Local package request failed; recipient may retry", error)
                } finally {
                    activeClient = null
                }
            }
        }
    }

    override fun close() {
        server.close()
        activeClient?.close()
    }
}
