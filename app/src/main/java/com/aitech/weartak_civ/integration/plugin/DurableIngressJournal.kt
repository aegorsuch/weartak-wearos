package com.aitech.weartak_civ.integration.plugin

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.util.UUID

/**
 * Stores accepted chat and its receipt in the same row. The caller must validate the
 * chat and construct a stable, authenticated producer namespace before invoking this journal.
 * Session, channel, and workspace must not be part of the namespace.
 */
internal class DurableIngressJournal(
    context: Context,
    private val maxRecords: Int = 10_000,
    private val maxContentBytes: Long = 4L * 1024 * 1024,
    private val afterInsert: () -> Unit = {},
) : SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, 1) {
    init {
        require(maxRecords > 0 && maxContentBytes > 0)
    }

    data class Key(val namespace: String, val messageId: String)

    data class Chat(
        val key: Key,
        val wireFingerprint: String,
        val fingerprint: ByteArray,
        val rawXml: String?,
        val source: String,
        val receivedAt: Long,
        val recipientUid: String,
        val recipientCallsign: String,
        val roomUid: String,
        val readAt: Long? = null,
    )

    data class Record(val receipt: String, val chat: Chat)

    sealed class Result {
        data class Committed(val receipt: String, val newlyInserted: Boolean) : Result()
        object Conflict : Result()
        object Full : Result()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE inbound_chat (
                sequence INTEGER PRIMARY KEY AUTOINCREMENT,
                namespace TEXT NOT NULL, message_id TEXT NOT NULL,
                wire_fingerprint TEXT NOT NULL, fingerprint BLOB NOT NULL, receipt TEXT NOT NULL UNIQUE,
                raw_xml TEXT, source TEXT NOT NULL, received_at INTEGER NOT NULL,
                recipient_uid TEXT NOT NULL, recipient_callsign TEXT NOT NULL,
                room_uid TEXT NOT NULL, read_at INTEGER,
                UNIQUE(namespace, message_id)
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw SQLiteException("Unsupported durable ingress journal upgrade")
    }

    fun accept(chat: Chat): Result {
        require(chat.key.namespace.isNotBlank() && chat.key.messageId.isNotBlank())
        require(chat.wireFingerprint.isNotBlank() && chat.fingerprint.size == 32)
        require(chat.rawXml != null && chat.roomUid.isNotBlank())
        val db = writableDatabase
        db.beginTransaction()
        val outcome: Result
        try {
            val existing = find(db, chat.key)
            outcome = if (existing != null) {
                if (existing.chat.wireFingerprint == chat.wireFingerprint &&
                    MessageDigest.isEqual(existing.chat.fingerprint, chat.fingerprint)) {
                    Result.Committed(existing.receipt, newlyInserted = false)
                } else {
                    Result.Conflict
                }
            } else if (count(db) >= maxRecords ||
                contentBytes(db) + chat.rawXml.toByteArray(Charsets.UTF_8).size > maxContentBytes
            ) {
                Result.Full
            } else {
                val receipt = UUID.randomUUID().toString()
                val values = ContentValues().apply {
                    put("namespace", chat.key.namespace)
                    put("message_id", chat.key.messageId)
                    put("wire_fingerprint", chat.wireFingerprint)
                    put("fingerprint", chat.fingerprint)
                    put("receipt", receipt)
                    put("raw_xml", chat.rawXml)
                    put("source", chat.source)
                    put("received_at", chat.receivedAt)
                    put("recipient_uid", chat.recipientUid)
                    put("recipient_callsign", chat.recipientCallsign)
                    put("room_uid", chat.roomUid)
                }
                db.insertOrThrow("inbound_chat", null, values)
                afterInsert()
                Result.Committed(receipt, newlyInserted = true)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return outcome
    }

    fun lookup(key: Key): Record? = find(readableDatabase, key)

    fun replay(): List<Record> {
        val records = mutableListOf<Record>()
        readableDatabase.query(
            "inbound_chat", COLUMNS, "raw_xml IS NOT NULL", null, null, null, "sequence ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) records.add(readRecord(cursor))
        }
        return records
    }

    fun discardRoom(roomUid: String) {
        require(roomUid.isNotBlank())
        writableDatabase.execSQL("UPDATE inbound_chat SET raw_xml = NULL WHERE room_uid = ?", arrayOf(roomUid))
    }

    fun discardAll() {
        writableDatabase.execSQL("UPDATE inbound_chat SET raw_xml = NULL WHERE raw_xml IS NOT NULL")
    }

    fun markRoomRead(roomUid: String, readAt: Long) {
        require(roomUid.isNotBlank())
        writableDatabase.execSQL(
            "UPDATE inbound_chat SET read_at = ? WHERE room_uid = ? AND raw_xml IS NOT NULL AND received_at <= ?",
            arrayOf(readAt, roomUid, readAt),
        )
    }

    private fun find(db: SQLiteDatabase, key: Key): Record? =
        db.query("inbound_chat", COLUMNS, "namespace = ? AND message_id = ?",
            arrayOf(key.namespace, key.messageId), null, null, null).use { cursor ->
            if (cursor.moveToFirst()) readRecord(cursor) else null
        }

    private fun count(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT COUNT(*) FROM inbound_chat", null).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getInt(0)
        }

    private fun contentBytes(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT COALESCE(SUM(length(CAST(raw_xml AS BLOB))), 0) FROM inbound_chat", null).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun readRecord(cursor: android.database.Cursor): Record = Record(
        receipt = cursor.getString(4),
        chat = Chat(
            key = Key(cursor.getString(0), cursor.getString(1)),
            wireFingerprint = cursor.getString(2),
            fingerprint = cursor.getBlob(3),
            rawXml = if (cursor.isNull(5)) null else cursor.getString(5),
            source = cursor.getString(6),
            receivedAt = cursor.getLong(7),
            recipientUid = cursor.getString(8),
            recipientCallsign = cursor.getString(9),
            roomUid = cursor.getString(10),
            readAt = if (cursor.isNull(11)) null else cursor.getLong(11),
        ),
    )

    companion object {
        const val DATABASE_NAME = "durable-ingress.db"
        private val COLUMNS = arrayOf(
            "namespace", "message_id", "wire_fingerprint", "fingerprint", "receipt", "raw_xml",
            "source", "received_at", "recipient_uid", "recipient_callsign", "room_uid", "read_at",
        )
    }
}
