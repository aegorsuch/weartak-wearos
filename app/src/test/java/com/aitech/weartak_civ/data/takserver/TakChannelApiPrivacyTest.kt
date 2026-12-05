package com.aitech.weartak_civ.data.takserver

import io.mockk.mockk
import java.io.IOException
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TakChannelApiPrivacyTest {
    @Test fun channelDiagnosticsDoNotExposeServerOrPayloads() {
        ShadowLog.clear()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("""{"data":[{"name":"private-channel","direction":"IN","active":true,"bitpos":1}]}"""
                    .toResponseBody())
                .build()
        }.build()
        val api = api(client)
        api.loadGroups(sendLatestSa = false, checkSupport = false, traceId = "trace")
        api.updateChannel(1, false, "private-device", "trace")
        val logs = ShadowLog.getLogs()
        assertTrue(logs.any { it.msg.contains("Channel API response") })
        assertFalse(logs.any { it.msg.contains("private") })
    }

    @Test fun channelFailuresDoNotExposeExceptionDetails() {
        ShadowLog.clear()
        val client = OkHttpClient.Builder().addInterceptor { throw IOException("private-host") }.build()
        assertThrows(IOException::class.java) {
            api(client).loadGroups(sendLatestSa = false, checkSupport = false, traceId = "trace")
        }
        val logs = ShadowLog.getLogs()
        assertTrue(logs.any { it.msg.contains("Channel API failure") })
        assertFalse(logs.any { it.msg.contains("private") || it.throwable?.message?.contains("private") == true })
    }

    private fun api(client: OkHttpClient) = TakChannelApi(
        address = "private.example",
        sslContext = SSLContext.getDefault(),
        trustManager = mockk<X509TrustManager>(),
        serverId = "server-id",
        hostnameVerifier = { _, _ -> true },
        client = client,
    )
}
