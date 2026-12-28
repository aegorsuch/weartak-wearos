package com.aitech.weartak_civ.integration.plugin

import org.junit.Assert.*
import org.junit.Test

class PluginLogShareSessionsTest {
    private var now = 0L
    private fun sessions() = PluginLogShareSessions({ now }, 100)

    @Test fun cancellingBeforeSendWipesSnapshotAndPreventsReplay() {
        val sessions = sessions()
        val payload = byteArrayOf(1, 2)
        assertEquals(PluginLogShareSessions.ReserveResult.ACCEPTED, sessions.reserve("one"))
        assertTrue(sessions.staged("one", payload))
        assertTrue(sessions.startReview("one"))
        assertTrue(sessions.cancel("one"))
        assertArrayEquals(byteArrayOf(0, 0), payload)
        assertNull(sessions.beginSend("one"))
        assertEquals(PluginLogShareSessions.ReserveResult.REPLAYED, sessions.reserve("one"))
    }

    @Test fun sendingCannotBeCancelledOrExpiredAndRequiresAckOutcome() {
        val sessions = sessions()
        assertEquals(PluginLogShareSessions.ReserveResult.ACCEPTED, sessions.reserve("one"))
        assertTrue(sessions.staged("one", byteArrayOf(1)))
        assertTrue(sessions.startReview("one"))
        assertNotNull(sessions.beginSend("one"))
        now = 101
        assertFalse(sessions.cancel("one"))
        assertEquals(PluginLogShareSessions.State.SENDING, sessions.status("one"))
        assertTrue(sessions.finish("one", PluginLogShareSessions.State.UNCONFIRMED))
        assertEquals(PluginLogShareSessions.State.UNCONFIRMED, sessions.status("one"))
    }

    @Test fun expirationAndClosePreventLateStaging() {
        val sessions = sessions()
        assertEquals(PluginLogShareSessions.ReserveResult.ACCEPTED, sessions.reserve("one"))
        now = 100
        val payload = byteArrayOf(3)
        assertFalse(sessions.staged("one", payload))
        assertArrayEquals(byteArrayOf(0), payload)
        assertEquals(PluginLogShareSessions.State.EXPIRED, sessions.status("one"))
        sessions.close()
        assertEquals(PluginLogShareSessions.ReserveResult.CLOSED, sessions.reserve("two"))
    }

    @Test fun expiryDuringReviewPreventsSendAndWipesSnapshot() {
        val sessions = sessions()
        val payload = byteArrayOf(9)
        sessions.reserve("one")
        sessions.staged("one", payload)
        assertTrue(sessions.startReview("one"))
        now = 100
        assertNull(sessions.beginSend("one"))
        assertArrayEquals(byteArrayOf(0), payload)
        assertEquals(PluginLogShareSessions.State.EXPIRED, sessions.status("one"))
    }

    @Test fun disconnectAfterSendNeverClaimsCancellation() {
        val sessions = sessions()
        sessions.reserve("one")
        sessions.staged("one", byteArrayOf(1))
        sessions.startReview("one")
        assertNotNull(sessions.beginSend("one"))
        sessions.close()
        assertEquals(PluginLogShareSessions.State.UNCONFIRMED, sessions.status("one"))
        assertFalse(sessions.cancel("one"))
    }
}
