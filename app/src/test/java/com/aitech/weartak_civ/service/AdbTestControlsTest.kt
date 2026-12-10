package com.aitech.weartak_civ.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.spyk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdbTestControlsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val component get() = ComponentName(context, AdbTestControlReceiver::class.java)
    private fun setEnabled(enabled: Boolean) = runBlocking { AdbTestControls.setEnabled(context, enabled) }

    @Before fun reset() {
        context.getSharedPreferences("adb_test_controls", Context.MODE_PRIVATE).edit().clear().commit()
        context.packageManager.setComponentEnabledSetting(component,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        ShadowLog.clear()
    }

    @After fun cleanup() = reset()

    @Test fun defaultsOffAndToggleChangesComponent() {
        assertFalse(AdbTestControls.isEnabled(context))
        assertFalse(AdbTestControls.isAvailable(context))
        assertFalse(context.packageManager.getReceiverInfo(component,
            PackageManager.MATCH_DISABLED_COMPONENTS).enabled)
        setEnabled(true)
        assertTrue(AdbTestControls.isEnabled(context))
        assertTrue(AdbTestControls.isAvailable(context))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            context.packageManager.getComponentEnabledSetting(component))
        setEnabled(false)
        assertFalse(AdbTestControls.isEnabled(context))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            context.packageManager.getComponentEnabledSetting(component))
        assertNull(AdbTestControls.consumeRequest(context))
    }

    @Test fun interruptedEnableIsShownAsUnavailable() {
        context.getSharedPreferences("adb_test_controls", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", true).commit()
        assertTrue(AdbTestControls.isEnabled(context))
        assertFalse(AdbTestControls.isAvailable(context))
        setEnabled(true)
        assertTrue(AdbTestControls.isAvailable(context))
    }

    @Test fun rateLimitRejectsEleventhRequest() {
        setEnabled(true)
        repeat(10) { assertNotNull(AdbTestControls.consumeRequest(context)) }
        assertNull(AdbTestControls.consumeRequest(context))
    }

    @Test fun oldRequestStaysInvalidAfterDisableAndReenable() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        assertTrue(AdbTestControls.isActive(context, generation))
        setEnabled(false)
        assertFalse(AdbTestControls.isActive(context, generation))
        setEnabled(true)
        assertFalse(AdbTestControls.isActive(context, generation))
        assertTrue(AdbTestControls.isActive(context, requireNotNull(AdbTestControls.consumeRequest(context))))
    }

    @Test fun expiredRequestIsNotActive() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime())
        assertFalse(AdbTestControls.isActive(context, test))
    }

    @Test fun chatReceiptRejectsDisabledAndNonShellCallers() {
        val receiver = spyk(AdbTestControlReceiver())
        val intent = Intent(AdbTestControlReceiver.ACTION)
            .putExtra("request_id", java.util.UUID.randomUUID().toString())
            .putExtra("command", "chat-received")
            .putExtra("id", java.util.UUID.randomUUID().toString())
        every { receiver.sentFromUid } returns Process.SHELL_UID
        receiver.onReceive(context, intent)
        setEnabled(true)
        every { receiver.sentFromUid } returns 10001
        receiver.onReceive(context, intent)
        val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
        assertTrue(logs.any { it.msg.contains("rejected=disabled") })
        assertTrue(logs.any { it.msg.contains("rejected=caller") })
        assertFalse(logs.any { it.msg.contains("\"received\"") })
    }

    @Test fun disablingRejectsImmediatelyAndWaitsForAnAdmittedWrite() = runBlocking {
        AdbTestControls.setEnabled(context, true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val write = async(Dispatchers.Default) {
            AdbTestControls.whileProfileActive(context, test) {
                entered.complete(Unit)
                finish.await()
                true
            }
        }
        entered.await()
        val disable = async(start = CoroutineStart.UNDISPATCHED) { AdbTestControls.setEnabled(context, false) }
        assertFalse(AdbTestControls.isEnabled(context))
        assertNull(AdbTestControls.consumeRequest(context))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            context.packageManager.getComponentEnabledSetting(component))
        assertFalse(disable.isCompleted)
        finish.complete(Unit)
        assertEquals(true, write.await())
        disable.await()
        assertNull(AdbTestControls.whileProfileActive(context, test) { true })
        AdbTestControls.setEnabled(context, true)
        assertFalse(AdbTestControls.isActive(context, test))
    }

    @Test fun profileCommandsRejectNonShellAndDisabledCallersWithoutPayloadLogs() {
        val receiver = spyk(AdbTestControlReceiver())
        val payload = java.util.Base64.getEncoder().encodeToString("callsign=PRIVATE".toByteArray())
        val intent = Intent(AdbTestControlReceiver.ACTION)
            .putExtra("request_id", java.util.UUID.randomUUID().toString())
            .putExtra("command", "profile-set").putExtra("profile", payload)
        every { receiver.sentFromUid } returns Process.SHELL_UID
        receiver.onReceive(context, intent)
        setEnabled(true)
        every { receiver.sentFromUid } returns 10001
        receiver.onReceive(context, intent)
        val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
        assertTrue(logs.any { it.msg.contains("rejected=disabled") })
        assertTrue(logs.any { it.msg.contains("rejected=caller") })
        assertFalse(logs.any { it.msg.contains(payload) || it.msg.contains("PRIVATE") })
    }

    @Test fun serverStatusExposesOnlyIdentityAndReadiness() {
        val id = "b9e016c2-9fd9-49d5-9541-37bef9c0eb40"
        val server = com.aitech.weartak_civ.data.DataRepository.TakServerItem(
            true, "private-name", "private-host", 8089, true,
            "private-user", "private-password", "private-certificate", "private-key-password", id)
        val result = AdbTestControlReceiver.serverStatusResult("request-1", listOf(server), setOf(id), true)
        assertEquals(1, result.getInt("configuredCount"))
        assertEquals(1, result.getInt("enabledCount"))
        assertEquals(1, result.getInt("connectedCount"))
        assertTrue(result.getBoolean("settingsLocked"))
        assertFalse(result.toString().contains("private-"))
        assertEquals(0, AdbTestControlReceiver.serverStatusResult("request-2", listOf(server), emptySet(), false)
            .getInt("connectedCount"))
        assertEquals(1, AdbTestControlReceiver.serverStatusResult("request-3", listOf(server),
            setOf(id, "stale-server"), false).getInt("connectedCount"))
        assertEquals(0, AdbTestControlReceiver.serverStatusResult("request-4",
            listOf(server.copy(isEnabled = false)), setOf(id), false).getInt("connectedCount"))
    }

    @Test fun unknownSenderIsRejectedEvenWhenEnabled() {
        setEnabled(true)
        AdbTestControlReceiver().onReceive(context, Intent(AdbTestControlReceiver.ACTION)
            .putExtra("command", "tak-endpoint-status"))
        assertTrue(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("rejected=caller") })
        assertFalse(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("\"effectiveValue\"") })
    }

    @Test fun appSenderIsRejectedEvenWhenEnabled() {
        setEnabled(true)
        val receiver = spyk(AdbTestControlReceiver())
        every { receiver.sentFromUid } returns 10001
        receiver.onReceive(context, Intent(AdbTestControlReceiver.ACTION)
            .putExtra("command", "tak-endpoint-status"))
        assertTrue(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("rejected=caller") })
        assertFalse(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("\"effectiveValue\"") })
    }

    @Test fun shellRequestIsRejectedByRuntimeCheckWhenDisabled() {
        val receiver = spyk(AdbTestControlReceiver())
        every { receiver.sentFromUid } returns Process.SHELL_UID
        val intent = Intent(AdbTestControlReceiver.ACTION).putExtra("command", "tak-endpoint-status")
        receiver.onReceive(context, intent)
        setEnabled(true)
        setEnabled(false)
        receiver.onReceive(context, intent)
        assertEquals(2, ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .count { it.msg.contains("rejected=disabled") })
        assertFalse(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("\"effectiveValue\"") })
    }

    @Test fun disabledShellEnrollmentIsRejectedWithoutLoggingCredentials() {
        val receiver = spyk(AdbTestControlReceiver())
        every { receiver.sentFromUid } returns Process.SHELL_UID
        receiver.onReceive(context, Intent(AdbTestControlReceiver.ACTION)
            .putExtra("request_id", java.util.UUID.randomUUID().toString())
            .putExtra("command", "server-enroll")
            .putExtra("name", "private-name")
            .putExtra("address", "private.example")
            .putExtra("port", "8089")
            .putExtra("username", "private-user")
            .putExtra("password", "private-password"))
        val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
        assertTrue(logs.any { it.msg.contains("rejected=disabled") })
        assertFalse(logs.any { it.msg.contains("private-") || it.msg.contains("private.example") })
    }

    @Test fun enabledEnrollmentRejectsNonShellSender() {
        setEnabled(true)
        val receiver = spyk(AdbTestControlReceiver())
        every { receiver.sentFromUid } returns 10001
        receiver.onReceive(context, Intent(AdbTestControlReceiver.ACTION)
            .putExtra("request_id", java.util.UUID.randomUUID().toString())
            .putExtra("command", "server-enroll")
            .putExtra("name", "Ops")
            .putExtra("address", "example.invalid")
            .putExtra("port", "8089")
            .putExtra("username", "operator")
            .putExtra("password", "example-secret"))
        assertTrue(ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            .any { it.msg.contains("rejected=caller") })
    }

    @Test fun chatDiagnosticsDoNotLogTestRoomOrMessageDetails() {
        val room = com.aitech.weartak_civ.cot.ChatRoom(
            "private-recipient", "private-title",
            listOf(com.aitech.weartak_civ.cot.ChatMessage(
                "private-message", "private-sender", "private-callsign", 1L)),
            false, 0L, 0L)
        ChatService().logChatRooms(listOf(room))
        val logs = ShadowLog.getLogs()
        assertTrue(logs.any { it.msg.contains("Chat rooms=1 messages=1") })
        assertFalse(logs.any { it.msg.contains("private-") })
    }

    @Test fun pointDiagnosticsDoNotLogTitleOrLocation() {
        com.aitech.weartak_civ.presentation.MainActivity.mainActivity = io.mockk.mockk {
            every { applicationContext } returns context
        }
        val location = com.aitech.weartak_civ.data.DataRepository.LocationSnapshot(
            1L, 41.234567, -87.765432, null, null, null, null, null)
        val marker = com.aitech.weartak_civ.data.DataRepository.DroppedMarker(
            com.aitech.weartak_civ.data.DataRepository.MarkerCotType.DROP, "private-uid",
            com.aitech.weartak_civ.data.DataRepository.MarkerType.FRIENDLY, "private-title",
            "private-remark", 1L, location, true, false)
        CotDispatchService().logMarkerDropList(listOf(marker))
        val logs = ShadowLog.getLogs()
        assertTrue(logs.any { it.msg.contains("Dropped markers=1") })
        assertFalse(logs.any { it.msg.contains("private-") || it.msg.contains("41.234567") })
    }
}
