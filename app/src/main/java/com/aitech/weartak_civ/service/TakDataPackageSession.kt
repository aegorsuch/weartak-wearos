package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.cot.TakServerCotEnvelope
import com.aitech.weartak_civ.data.takserver.TakDataPackageRequest.PackageAcknowledgement
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException

internal data class PendingDiagnosticsDelivery(
    val ackUid: String,
    val serverId: String,
    val sessionId: String,
    val recipientUid: String,
    val hash: String,
    val result: CompletableDeferred<Boolean> = CompletableDeferred(),
) {
    fun matches(ack: PackageAcknowledgement, envelope: TakServerCotEnvelope): Boolean =
        envelope.sourcePeerAddress == null && envelope.sourceServerId == serverId &&
            envelope.sourceSessionId == sessionId && ack.uid == ackUid &&
            ack.senderUid == recipientUid && ack.sha256 == hash
}

internal data class PendingLocalDiagnosticsDelivery(
    val ackUid: String,
    val sessionId: String,
    val recipientUid: String,
    val peerAddress: String,
    val hash: String,
    val result: CompletableDeferred<Boolean> = CompletableDeferred(),
) {
    fun matchesAcknowledgement(ack: PackageAcknowledgement): Boolean =
        ack.uid == ackUid && ack.senderUid == recipientUid && ack.sha256 == hash

    fun matches(ack: PackageAcknowledgement, envelope: TakServerCotEnvelope): Boolean =
        envelope.sourcePeerAddress == peerAddress && envelope.sourceSessionId == sessionId &&
            matchesAcknowledgement(ack)
}

internal fun requireDataPackageSession(
    detail: TAKConnectService.TakServerDetail,
    envelope: TakServerCotEnvelope,
    serviceStopping: Boolean
): TAKConnectService.ConnectionAttempt {
    val runtime = detail.runtime
    val attempt = runtime.currentAttempt
    val socket = detail.secureSocket
    if (serviceStopping || runtime.terminated || !detail.isEnabled ||
        detail.serverId != envelope.sourceServerId || detail.address != envelope.sourceServerAddress ||
        attempt == null || envelope.sourceSessionId != attempt.sessionId ||
        runtime.generation != attempt.generation ||
        socket == null || socket !== attempt.socket || socket.isClosed || !socket.isConnected
    ) {
        throw IOException("Package source session is no longer active; resend after reconnecting")
    }
    return attempt
}
