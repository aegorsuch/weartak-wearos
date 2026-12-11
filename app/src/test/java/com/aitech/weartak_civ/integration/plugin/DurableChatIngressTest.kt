package com.aitech.weartak_civ.integration.plugin

import android.app.Application
import android.database.sqlite.SQLiteException
import com.aitech.weartak_civ.cot.ChatInboxMerge
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.presentation.MainActivity
import com.aitech.weartak_civ.service.ChatService
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DurableChatIngressTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        MainActivity.device_uid = "watch"
        app.deleteDatabase(DurableIngressJournal.DATABASE_NAME)
    }

    @After fun cleanup() {
        app.deleteDatabase(DurableIngressJournal.DATABASE_NAME)
    }

    private fun xml(text: String = "Hello") = """
        <event version="2.0" uid="chat-event" type="b-t-f"
          time="2026-01-01T00:00:00Z" start="2026-01-01T00:00:00Z" stale="2026-01-02T00:00:00Z">
          <detail>
            <__chat id="watch" chatroom="Remote" senderCallsign="REMOTE" messageId="original">
              <chatgrp id="watch" uid0="remote" uid1="watch"/>
            </__chat>
            <remarks to="watch">$text</remarks>
          </detail>
        </event>
    """.trimIndent()

    private fun request(
        id: String = "message",
        xml: String = xml(),
        namespace: String = "plugin:example",
        wireFingerprint: String = "a".repeat(64),
    ) = DurableChatIngress.Request(
        DurableIngressJournal.Key(namespace, id), xml, wireFingerprint,
        "plugin:example", "watch", "WATCH"
    )

    private fun service(ingress: DurableChatIngress): ChatService =
        Robolectric.buildService(ChatService::class.java).get().also {
            ChatService::class.java.getDeclaredField("dataRepository").apply {
                isAccessible = true
                set(it, mockk<DataRepository>(relaxed = true))
            }
            it.durableIngressProvider = { ingress }
        }

    @Test fun receiptAndReplaySurviveReopenAndRejectChangedRequest() {
        val firstJournal = DurableIngressJournal(app)
        val first = DurableChatIngress(firstJournal) { 1234L }
        val committed = first.receive(request()) as DurableChatIngress.Result.Committed
        assertTrue(committed.newlyInserted)
        firstJournal.close()

        val journal = DurableIngressJournal(app)
        try {
            val ingress = DurableChatIngress(journal) { 9999L }
            val retry = ingress.receive(request()) as DurableChatIngress.Result.Committed
            assertEquals(committed.messageId, retry.messageId)
            assertEquals(committed.fingerprint, retry.fingerprint)
            assertFalse(retry.newlyInserted)
            assertEquals(retry, ingress.getReceipt(request().key, "a".repeat(64)))
            assertEquals(DurableChatIngress.Result.Conflict, ingress.getReceipt(request().key, "b".repeat(64)))
            assertEquals(DurableChatIngress.Result.Unknown,
                ingress.getReceipt(request(id = "missing").key, "a".repeat(64)))
            assertEquals(DurableChatIngress.Result.Conflict, ingress.receive(request(xml = xml("changed"))))
            assertEquals(DurableChatIngress.Result.Conflict, ingress.receive(request(wireFingerprint = "b".repeat(64))))
            val other = ingress.receive(request(namespace = "plugin:other"))
                as DurableChatIngress.Result.Committed
            assertEquals(committed.messageId, other.messageId)
            assertNotEquals(journal.lookup(request().key)!!.receipt,
                journal.lookup(request(namespace = "plugin:other").key)!!.receipt)
            val events = ingress.replay()
            assertEquals(2, events.size)
            assertEquals(1234L, events.first().receivedAt)
            val room = events.first().parsedRooms!!.single()
            assertEquals("message", room.messageList.single().transportMessageId)
            assertEquals("original", room.messageList.single().messageId)
            assertEquals(room, ChatInboxMerge.merge(room, room))
        } finally {
            journal.close()
        }
    }

    @Test fun failureBeforeCommitRollsBackReceiptAndContent() {
        val shouldFail = AtomicBoolean(true)
        val journal = DurableIngressJournal(app, afterInsert = {
            if (shouldFail.getAndSet(false)) throw IllegalStateException("injected failure")
        })
        try {
            val ingress = DurableChatIngress(journal)
            try {
                ingress.receive(request())
                fail("Expected transaction failure")
            } catch (_: IllegalStateException) {
            }
            assertNull(journal.lookup(request().key))
            assertTrue(ingress.replay().isEmpty())
            assertTrue(ingress.receive(request()) is DurableChatIngress.Result.Committed)
        } finally {
            journal.close()
        }
    }

    @Test fun concurrentDuplicatesReturnOneCommittedReceipt() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val journal = DurableIngressJournal(app, afterInsert = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        })
        val executor = Executors.newFixedThreadPool(2)
        try {
            val ingress = DurableChatIngress(journal)
            val first = executor.submit<DurableChatIngress.Result> { ingress.receive(request()) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = executor.submit<DurableChatIngress.Result> { ingress.receive(request()) }
            release.countDown()
            val a = first.get(5, TimeUnit.SECONDS) as DurableChatIngress.Result.Committed
            val b = second.get(5, TimeUnit.SECONDS) as DurableChatIngress.Result.Committed
            assertEquals(a.messageId, b.messageId)
            assertEquals(a.fingerprint, b.fingerprint)
            assertTrue(a.newlyInserted)
            assertFalse(b.newlyInserted)
            assertEquals(1, ingress.replay().size)
        } finally {
            release.countDown()
            executor.shutdownNow()
            journal.close()
        }
    }

    @Test fun concurrentChangedPayloadConflictsAfterCommit() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val journal = DurableIngressJournal(app, afterInsert = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        })
        val executor = Executors.newFixedThreadPool(2)
        try {
            val ingress = DurableChatIngress(journal)
            val first = executor.submit<DurableChatIngress.Result> { ingress.receive(request()) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val changed = executor.submit<DurableChatIngress.Result> {
                ingress.receive(request(xml = xml("changed"), wireFingerprint = "b".repeat(64)))
            }
            release.countDown()
            assertTrue(first.get(5, TimeUnit.SECONDS) is DurableChatIngress.Result.Committed)
            assertEquals(DurableChatIngress.Result.Conflict, changed.get(5, TimeUnit.SECONDS))
            assertEquals(1, ingress.replay().size)
        } finally {
            release.countDown()
            executor.shutdownNow()
            journal.close()
        }
    }

    @Test fun unsupportedInvalidAndFullNeverCreateReceipts() {
        val journal = DurableIngressJournal(app, maxRecords = 1)
        try {
            val ingress = DurableChatIngress(journal)
            assertEquals(DurableChatIngress.Result.Unsupported,
                ingress.receive(request(xml = "<event></event>")))
            assertEquals(DurableChatIngress.Result.Invalid,
                ingress.receive(request(xml = xml("#weartakcommand enrollserver redacted"))))
            assertEquals(DurableChatIngress.Result.Invalid,
                ingress.receive(request(xml = xml().replace("uid1=\"watch\"", "uid1=\"other\"")
                    .replace("to=\"watch\"", "to=\"other\""))))
            assertEquals(DurableChatIngress.Result.Invalid, ingress.receive(request(id = "bad\u0000id")))
            assertEquals(DurableChatIngress.Result.Invalid, ingress.receive(request(id = "\uD800")))
            assertEquals(DurableChatIngress.Result.Invalid, ingress.receive(request(xml = xml("\uD800"))))
            assertEquals(DurableChatIngress.Result.Invalid,
                ingress.getReceipt(request(id = "bad\u0000id").key, "a".repeat(64)))
            assertNull(journal.lookup(request().key))
            assertTrue(ingress.receive(request()) is DurableChatIngress.Result.Committed)
            assertEquals(DurableChatIngress.Result.Full, ingress.receive(request(id = "overflow")))
            assertNull(journal.lookup(request(id = "overflow").key))
            assertTrue(ingress.getReceipt(request().key, "a".repeat(64)) is DurableChatIngress.Result.Committed)
            assertFalse((ingress.receive(request()) as DurableChatIngress.Result.Committed).newlyInserted)
        } finally {
            journal.close()
        }
    }

    @Test fun clearingRoomRemovesContentButRetainsReceipt() {
        val journal = DurableIngressJournal(app)
        val committed: DurableChatIngress.Result.Committed
        try {
            val ingress = DurableChatIngress(journal)
            committed = ingress.receive(request()) as DurableChatIngress.Result.Committed
            journal.discardRoom("remote")
            assertTrue(ingress.replay().isEmpty())
        } finally {
            journal.close()
        }
        val reopened = DurableIngressJournal(app)
        try {
            val ingress = DurableChatIngress(reopened)
            val retry = ingress.receive(request()) as DurableChatIngress.Result.Committed
            assertEquals(committed.messageId, retry.messageId)
            assertEquals(committed.fingerprint, retry.fingerprint)
            assertFalse(retry.newlyInserted)
            assertTrue(ingress.replay().isEmpty())
        } finally {
            reopened.close()
        }
    }

    @Test fun serviceRestartReplaysOnceAndRoomDeletionDoesNotResurrect() = runBlocking {
        val firstJournal = DurableIngressJournal(app)
        val ingress = DurableChatIngress(firstJournal) { 1234L }
        assertTrue(ingress.receive(request()) is DurableChatIngress.Result.Committed)
        val firstService = service(ingress)
        firstService.replayDurableChat(ingress)
        firstService.replayDurableChat(ingress)
        assertEquals(1, firstService.getInbox().single().messageList.size)
        firstService.markRoomRead("remote")
        firstJournal.close()

        val reopened = DurableIngressJournal(app)
        try {
            val recovered = DurableChatIngress(reopened)
            val restartedService = service(recovered)
            restartedService.replayDurableChat(recovered)
            assertEquals(1, restartedService.getInbox().single().messageList.size)
            assertFalse(restartedService.getInbox().single().newMessagesPresent)
            assertTrue(restartedService.deleteChatRoom("remote"))
            val again = service(recovered)
            again.replayDurableChat(recovered)
            assertTrue(again.getInbox().isEmpty())
            assertTrue(recovered.getReceipt(request().key, "a".repeat(64)) is DurableChatIngress.Result.Committed)
            assertTrue(recovered.receive(request(id = "next")) is DurableChatIngress.Result.Committed)
            again.replayDurableChat(recovered)
            again.clearAllChatRooms()
            val afterClearAll = service(recovered)
            afterClearAll.replayDurableChat(recovered)
            assertTrue(afterClearAll.getInbox().isEmpty())
            assertTrue(recovered.getReceipt(request(id = "next").key, "a".repeat(64))
                is DurableChatIngress.Result.Committed)
        } finally {
            reopened.close()
        }
    }

    @Test fun slowReadPersistenceDoesNotHoldInboxLock() = runBlocking {
        val journal = DurableIngressJournal(app)
        val executor = Executors.newFixedThreadPool(2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val ingress = DurableChatIngress(journal) { 1234L }
            assertTrue(ingress.receive(request()) is DurableChatIngress.Result.Committed)
            val chat = service(ingress)
            chat.replayDurableChat(ingress)
            chat.durableIngressProvider = {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ingress
            }
            val read = executor.submit { runBlocking { chat.markRoomRead("remote") } }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val inbox = executor.submit<Int> { chat.getInbox().size }
            assertEquals(1, inbox.get(2, TimeUnit.SECONDS).toInt())
            release.countDown()
            read.get(5, TimeUnit.SECONDS)
        } finally {
            release.countDown()
            executor.shutdownNow()
            journal.close()
        }
        Unit
    }

    @Test fun databaseWriteContentionDoesNotHoldInboxLock() = runBlocking {
        val journal = DurableIngressJournal(app)
        val executor = Executors.newFixedThreadPool(2)
        val readStarted = CountDownLatch(1)
        val db = journal.writableDatabase
        var transactionOpen = false
        try {
            val ingress = DurableChatIngress(journal) { 1234L }
            assertTrue(ingress.receive(request()) is DurableChatIngress.Result.Committed)
            val chat = service(ingress)
            chat.replayDurableChat(ingress)
            chat.durableIngressProvider = {
                readStarted.countDown()
                ingress
            }

            db.beginTransaction()
            transactionOpen = true
            val read = executor.submit { runBlocking { chat.markRoomRead("remote") } }
            assertTrue(readStarted.await(5, TimeUnit.SECONDS))
            try {
                read.get(200, TimeUnit.MILLISECONDS)
                fail("Read persistence should wait for the database write lock")
            } catch (_: TimeoutException) {
            }
            val inbox = executor.submit<Int> { chat.getInbox().size }
            assertEquals(1, inbox.get(2, TimeUnit.SECONDS).toInt())

            db.setTransactionSuccessful()
            db.endTransaction()
            transactionOpen = false
            read.get(5, TimeUnit.SECONDS)
            assertNotNull(journal.lookup(request().key)!!.chat.readAt)
        } finally {
            if (transactionOpen) db.endTransaction()
            executor.shutdownNow()
            journal.close()
        }
    }

    @Test fun lookupDuringCommitIsUncertainThenFindsReceipt() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val journal = DurableIngressJournal(app, afterInsert = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        })
        val executor = Executors.newSingleThreadExecutor()
        try {
            val ingress = DurableChatIngress(journal)
            val coordinator = DurableIngressCoordinator(ingress, storeIntact = { true })
            val write = executor.submit<DurableChatIngress.Result> { coordinator.receive(request()) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertEquals(DurableChatIngress.Result.Uncertain,
                coordinator.getReceipt(request().key, "a".repeat(64)))
            release.countDown()
            assertTrue(write.get(5, TimeUnit.SECONDS) is DurableChatIngress.Result.Committed)
            assertTrue(coordinator.getReceipt(request().key, "a".repeat(64))
                is DurableChatIngress.Result.Committed)
        } finally {
            release.countDown()
            executor.shutdownNow()
            journal.close()
        }
    }

    @Test fun unverifiedOrFailedStorageNeverReturnsUnknown() {
        val journal = DurableIngressJournal(app)
        try {
            val ingress = DurableChatIngress(journal)
            val defaultClosed = DurableIngressCoordinator(ingress)
            assertEquals(DurableChatIngress.Result.Uncertain,
                defaultClosed.getReceipt(request().key, "a".repeat(64)))
            assertEquals(DurableChatIngress.Result.Uncertain, defaultClosed.receive(request()))
            assertNull(journal.lookup(request().key))

            var fail = true
            val coordinator = DurableIngressCoordinator(ingress, storeIntact = {
                if (fail) {
                    fail = false
                    throw SQLiteException("injected failure")
                }
                true
            })
            assertEquals(DurableChatIngress.Result.Uncertain,
                coordinator.getReceipt(request().key, "a".repeat(64)))
            assertEquals(DurableChatIngress.Result.Uncertain,
                coordinator.getReceipt(request().key, "a".repeat(64)))
            assertEquals(DurableChatIngress.Result.Uncertain, coordinator.receive(request()))
        } finally {
            journal.close()
        }
    }
}
