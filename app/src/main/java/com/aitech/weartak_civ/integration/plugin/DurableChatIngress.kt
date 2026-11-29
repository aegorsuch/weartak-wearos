package com.aitech.weartak_civ.integration.plugin

import com.aitech.weartak_civ.command.ChatCommandParser
import com.aitech.weartak_civ.command.SensitiveEnrollment
import com.aitech.weartak_civ.cot.CotMessageParser
import com.aitech.weartak_civ.events.TakChatEvent
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/**
 * Storage and replay for opt-in durable chat. The caller must compute wireFingerprint from
 * the validated SDK envelope and verify its payload digest before calling receive.
 */
internal class DurableChatIngress(
    private val journal: DurableIngressJournal,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Request(
        val key: DurableIngressJournal.Key,
        val rawXml: String,
        val wireFingerprint: String,
        val source: String,
        val recipientUid: String,
        val recipientCallsign: String,
    )

    sealed class Result {
        data class Committed(val messageId: String, val fingerprint: String, val newlyInserted: Boolean) : Result()
        object Conflict : Result()
        object Invalid : Result()
        object Unsupported : Result()
        object Full : Result()
        object Unknown : Result()
        object Uncertain : Result()
    }

    fun receive(request: Request): Result {
        if (!validKey(request.key) ||
            !validIdentifier(request.recipientUid, MAX_NAMESPACE_BYTES) ||
            !validIdentifier(request.source, MAX_NAMESPACE_BYTES) ||
            (request.recipientCallsign.isNotEmpty() &&
                !validIdentifier(request.recipientCallsign, MAX_NAMESPACE_BYTES)) ||
            !request.wireFingerprint.matches(Regex("[0-9a-f]{64}"))
        ) return Result.Invalid
        if (request.rawXml.length > MAX_PAYLOAD_BYTES) return Result.Invalid
        val xmlBytes = encodeUtf8(request.rawXml) ?: return Result.Invalid
        if (xmlBytes.size !in 1..MAX_PAYLOAD_BYTES) return Result.Invalid
        val fingerprint = fingerprint(xmlBytes, request.source.toByteArray(Charsets.UTF_8))
        val previous = journal.lookup(request.key)
        if (previous != null) {
            return if (previous.chat.wireFingerprint == request.wireFingerprint &&
                MessageDigest.isEqual(previous.chat.fingerprint, fingerprint))
                Result.Committed(request.key.messageId, previous.chat.wireFingerprint, newlyInserted = false)
            else Result.Conflict
        }
        if (!CotMessageParser.isChatMessage(request.rawXml)) return Result.Unsupported
        if (SensitiveEnrollment.containsSensitiveXml(request.rawXml) ||
            !CotMessageParser.isValidGatewayChat(request.rawXml)
        ) return Result.Invalid
        val document = CotMessageParser.parseDocumentOrNull(request.rawXml) ?: return Result.Invalid
        if (document.getElementsByTagName("__chat").length != 1 ||
            document.getElementsByTagName("remarks").length != 1 ||
            document.documentElement.textContent.orEmpty().contains(ChatCommandParser.PREFIX, ignoreCase = true)
        ) return Result.Invalid
        val receivedAt = clock()
        val rooms = CotMessageParser.parseChatRooms(
            request.rawXml, request.recipientUid, request.recipientCallsign, request.source, receivedAt
        )
        if (rooms.size != 1 || rooms.single().messageList.size != 1 || rooms.any { room ->
                room.messageList.any { it.message.trimStart().startsWith(ChatCommandParser.PREFIX, ignoreCase = true) }
            }
        ) return Result.Invalid
        val chat = DurableIngressJournal.Chat(
            request.key, request.wireFingerprint, fingerprint, request.rawXml, request.source, receivedAt,
            request.recipientUid, request.recipientCallsign, rooms.single().uid,
        )
        return when (val result = journal.accept(chat)) {
            is DurableIngressJournal.Result.Committed ->
                Result.Committed(request.key.messageId, request.wireFingerprint, result.newlyInserted)
            DurableIngressJournal.Result.Conflict -> Result.Conflict
            DurableIngressJournal.Result.Full -> Result.Full
        }
    }

    fun getReceipt(key: DurableIngressJournal.Key, wireFingerprint: String): Result {
        if (!validKey(key) || !wireFingerprint.matches(Regex("[0-9a-f]{64}"))) return Result.Invalid
        val record = journal.lookup(key) ?: return Result.Unknown
        return if (record.chat.wireFingerprint == wireFingerprint) {
            Result.Committed(key.messageId, record.chat.wireFingerprint, newlyInserted = false)
        } else Result.Conflict
    }

    fun replay(): List<TakChatEvent> = journal.replay().map(::event)

    fun discardRoom(roomUid: String) = journal.discardRoom(roomUid)

    fun discardAll() = journal.discardAll()

    fun markRoomRead(roomUid: String, readAt: Long) = journal.markRoomRead(roomUid, readAt)

    private fun event(record: DurableIngressJournal.Record): TakChatEvent {
        val chat = record.chat
        val rawXml = requireNotNull(chat.rawXml)
        val rooms = CotMessageParser.parseChatRooms(
            rawXml, chat.recipientUid, chat.recipientCallsign, chat.source, chat.receivedAt
        ).map { room ->
            room.copy(
                messageList = room.messageList.map { message ->
                    message.copy(
                        durableReceiptId = record.receipt,
                        transportMessageId = chat.key.messageId,
                    )
                },
                timeLastClosed = chat.readAt ?: 0L,
                newMessagesPresent = chat.readAt == null,
            )
        }
        check(rooms.isNotEmpty()) { "Stored durable chat cannot be replayed" }
        return TakChatEvent(rawXml, chat.source, chat.receivedAt, rooms)
    }

    private fun fingerprint(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(part.size).array())
            digest.update(part)
        }
        return digest.digest()
    }

    private fun validKey(key: DurableIngressJournal.Key): Boolean =
        validIdentifier(key.namespace, MAX_NAMESPACE_BYTES) && validIdentifier(key.messageId, MAX_ID_BYTES)

    private fun validIdentifier(value: String, maxBytes: Int): Boolean {
        if (value.isBlank() || value.any(Char::isISOControl)) return false
        return (encodeUtf8(value)?.size ?: return false) <= maxBytes
    }

    private fun encodeUtf8(value: String): ByteArray? {
        return try {
            val encoder = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val encoded = encoder.encode(CharBuffer.wrap(value))
            ByteArray(encoded.remaining()).also { encoded.get(it) }
        } catch (_: CharacterCodingException) {
            null
        }
    }

    companion object {
        private const val MAX_PAYLOAD_BYTES = 48 * 1024
        private const val MAX_NAMESPACE_BYTES = 512
        private const val MAX_ID_BYTES = 128
    }
}
