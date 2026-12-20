package com.aitech.weartak_civ.integration.plugin

import android.app.Application
import android.content.Intent
import com.weartak.plugin.sdk.logshare.v1.LogShareContractV1 as C
import com.weartak.plugin.sdk.logshare.v1.LogShareRequestV1
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HostPluginLogShareV1Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private var active = true
    private var caller = 123
    private val host by lazy { HostPluginLogShareV1(app, 123, { active }, { caller }) }

    @After fun close() { host.close() }

    @Test fun rejectsUnauthorizedAndInactiveBeforeReading() {
        caller = 124
        assertEquals(C.UNAUTHORIZED, host.stage(LogShareRequestV1("one", 4), null))
        caller = 123
        active = false
        assertEquals(C.INACTIVE, host.getStatus("one").code)
    }

    @Test fun revokesReviewOnCancel() {
        assertEquals(PluginLogShareSessions.ReserveResult.ACCEPTED, host.staging.sessions.reserve("one"))
        assertTrue(host.staging.sessions.staged("one", "test".toByteArray()))
        assertEquals(C.READY, host.getStatus("one").state)
        val first = host.getReview("one")
        val second = host.getReview("one")
        assertEquals(C.OK, first.code)
        assertTrue(shadowOf(requireNotNull(first.reviewIntent)).savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(first.reviewIntent, second.reviewIntent)
        assertEquals(first.expiresAtElapsedRealtimeMillis, second.expiresAtElapsedRealtimeMillis)
        assertEquals(C.REPLAYED_REQUEST, host.stage(LogShareRequestV1("one", 4), null))
        assertEquals(C.OK, host.cancel("one"))
        assertEquals(C.CANCELLED, host.getStatus("one").state)
        assertEquals(C.NOT_READY, host.getReview("one").code)
    }

    @Test fun rejectsInvalidRequestBeforeAdmission() {
        assertEquals(C.INVALID_REQUEST, host.stage(LogShareRequestV1("missing", 1), null))
        assertEquals(C.NOT_FOUND, host.getStatus("missing").code)
        assertEquals(C.TOO_LARGE, host.stage(LogShareRequestV1("large", C.MAX_LOG_BYTES + 1), null))
        assertEquals(C.NOT_FOUND, host.getStatus("large").code)
    }
}
