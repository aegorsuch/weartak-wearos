package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.cot.TakServerCotEnvelope
import com.aitech.weartak_civ.data.takserver.TakDataPackageRequest.PackageAcknowledgement
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsDeliveryCorrelationTest {
    private val hash = "a".repeat(64)
    private val ack = PackageAcknowledgement("request", "recipient", hash, true)
    private val serverEnvelope = TakServerCotEnvelope("server", "host", 1, "", "session")

    @Test fun serverAcknowledgementRequiresMatchingSessionRecipientAndHash() {
        val pending = PendingDiagnosticsDelivery("request", "server", "session", "recipient", hash)
        assertTrue(pending.matches(ack, serverEnvelope))
        assertFalse(pending.matches(ack.copy(senderUid = "other"), serverEnvelope))
        assertFalse(pending.matches(ack.copy(sha256 = "b".repeat(64)), serverEnvelope))
        assertFalse(pending.matches(ack, serverEnvelope.copy(sourceSessionId = "other")))
        assertFalse(pending.matches(ack, serverEnvelope.copy(sourcePeerAddress = "192.168.1.2")))
    }

    @Test fun localAcknowledgementRequiresMatchingPeerAndSession() {
        val pending = PendingLocalDiagnosticsDelivery("request", "session", "recipient", "192.168.1.2", hash)
        val envelope = serverEnvelope.copy(sourcePeerAddress = "192.168.1.2")
        assertTrue(pending.matches(ack, envelope))
        assertFalse(pending.matches(ack.copy(uid = "other"), envelope))
        assertFalse(pending.matches(ack, envelope.copy(sourcePeerAddress = "192.168.1.3")))
        assertFalse(pending.matches(ack, envelope.copy(sourceSessionId = "other")))
    }
}
