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
        AdbServerEditProposal.clear()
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

    @Test fun stagedServerEditIsSingleUseBoundToIdentityAndRevoked() {
        val server = com.aitech.weartak_civ.data.DataRepository.TakServerItem(
            true, "Ops", "old.example", 8089, true, "", "", "", "", serverId = "id")
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        fun proposal() = requireNotNull(AdbServerEditProposal.select(listOf(server), "Ops",
            "old.example", 8089, "new.example", 8089, generation))
        assertNull(AdbServerEditProposal.select(listOf(server), "wrong", "old.example", 8089,
            "new.example", 8089, generation))
        assertNull(AdbServerEditProposal.select(listOf(server), "Ops", "old.example", 8089,
            "OLD.EXAMPLE", 8089, generation))
        assertNull(AdbServerEditProposal.select(listOf(server, server), "Ops", "old.example", 8089,
            "new.example", 8089, generation))
        assertNull(AdbServerEditProposal.select(listOf(server, server.copy(serverId = "id2",
            address = "new.example")), "Ops", "old.example", 8089, "new.example", 8089, generation))
        AdbServerEditProposal.stage(proposal())
        assertNull(AdbServerEditProposal.take(context, server.copy(serverId = "other")))
        assertNull(AdbServerEditProposal.take(context, server.copy(address = "changed.example")))
        assertEquals("new.example", AdbServerEditProposal.take(context, server)?.address)
        assertNull(AdbServerEditProposal.take(context, server))
        AdbServerEditProposal.stage(proposal())
        setEnabled(false)
        setEnabled(true)
        assertNull(AdbServerEditProposal.take(context, server))
        AdbServerEditProposal.stage(AdbServerEditProposal.Proposal("id", "old.example:8089",
            "new.example", 8089, requireNotNull(AdbTestControls.consumeRequest(context)),
            android.os.SystemClock.elapsedRealtime()))
        assertNull(AdbServerEditProposal.take(context, server))
    }

    @Test fun serverEditStageRejectsDisabledAndNonShellCallers() {
        val receiver = spyk(AdbTestControlReceiver())
        val intent = Intent(AdbTestControlReceiver.ACTION)
            .putExtra("request_id", java.util.UUID.randomUUID().toString())
            .putExtra("command", "server-edit-stage")
            .putExtra("name", "Ops").putExtra("address", "old.example").putExtra("port", "8089")
            .putExtra("new_address", "new.example").putExtra("new_port", "8089")
        every { receiver.sentFromUid } returns Process.SHELL_UID
        receiver.onReceive(context, intent)
        setEnabled(true)
        every { receiver.sentFromUid } returns 10001
        receiver.onReceive(context, intent)
        val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
        assertTrue(logs.any { it.msg.contains("rejected=disabled") })
        assertTrue(logs.any { it.msg.contains("rejected=caller") })
        assertFalse(logs.any { it.msg.contains("result=edit_staged") })
    }

    @Test fun expiredRequestIsNotActive() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime())
        assertFalse(AdbTestControls.isActive(context, test))
    }

    @Test fun gridExportGrantsAreSingleUseAndRevokedAcrossOptOut() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        assertTrue(AdbTestControls.grantGridExport(context, "one", test))
        assertNull(AdbTestControls.consumeGridExport(context, "wrong"))
        assertEquals(test, AdbTestControls.consumeGridExport(context, "one"))
        assertNull(AdbTestControls.consumeGridExport(context, "one"))
        assertTrue(AdbTestControls.grantGridExport(context, "two", test))
        setEnabled(false)
        setEnabled(true)
        assertNull(AdbTestControls.consumeGridExport(context, "two"))
        assertFalse(AdbTestControls.grantGridExport(context, "three", test))
    }

    @Test fun expiredGridExportGrantCannotBeIssued() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime())
        assertFalse(AdbTestControls.grantGridExport(context, "expired", test))
        assertNull(AdbTestControls.consumeGridExport(context, "expired"))
    }

    @Test fun gridProviderIsPermissionProtectedAndRejectsAppCaller() {
        val info = context.packageManager.getProviderInfo(
            ComponentName(context, AdbGridExportProvider::class.java), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertTrue(info.exported)
        assertEquals("android.permission.DUMP", info.readPermission)
        assertEquals("android.permission.DUMP", info.writePermission)
        val provider = org.robolectric.Robolectric.buildContentProvider(AdbGridExportProvider::class.java)
            .create().get()
        val token = java.util.UUID.randomUUID().toString()
        val uri = android.net.Uri.parse("content://${context.packageName}.adb-grid/grid?token=$token")
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        assertTrue(AdbTestControls.grantGridExport(context, token, test))
        org.junit.Assert.assertThrows(java.io.FileNotFoundException::class.java) {
            provider.openFile(uri, "r")
        }
        assertEquals(test, AdbTestControls.consumeGridExport(context, token))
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

    @Test fun companionCommandsRejectDisabledAndNonShellCallers() {
        for (command in listOf("companion-enable", "companion-disable", "companion-status", "companion-policy-status")) {
            setEnabled(false)
            ShadowLog.clear()
            val receiver = spyk(AdbTestControlReceiver())
            val intent = Intent(AdbTestControlReceiver.ACTION)
                .putExtra("request_id", java.util.UUID.randomUUID().toString())
                .putExtra("command", command)
            every { receiver.sentFromUid } returns Process.SHELL_UID
            receiver.onReceive(context, intent)
            setEnabled(true)
            every { receiver.sentFromUid } returns 10001
            receiver.onReceive(context, intent)
            val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
            assertTrue(logs.any { it.msg.contains("rejected=disabled") })
            assertTrue(logs.any { it.msg.contains("rejected=caller") })
            assertFalse(logs.any { it.msg.contains("\"command\":\"$command\"") })
        }
    }

    @Test fun companionSettingFailsClosedForConflictingOrMalformedRestrictions() {
        for (enabled in listOf(true, false)) {
            assertFalse(AdbTestControlReceiver.companionSettingAllowed(null, enabled))
            assertTrue(AdbTestControlReceiver.companionSettingAllowed(android.os.Bundle(), enabled))
            assertTrue(AdbTestControlReceiver.companionSettingAllowed(
                android.os.Bundle().apply { putBoolean("enable_companion_plugin", enabled) }, enabled))
            assertFalse(AdbTestControlReceiver.companionSettingAllowed(
                android.os.Bundle().apply { putBoolean("enable_companion_plugin", !enabled) }, enabled))
            assertFalse(AdbTestControlReceiver.companionSettingAllowed(
                android.os.Bundle().apply { putString("enable_companion_plugin", "true") }, enabled))
        }
    }

    @Test fun companionPolicyDiagnosticReportsOnlyTheRequestedRestriction() {
        val missing = AdbTestControlReceiver.companionPolicyStatusResult("id", null)
        assertEquals(6, missing.length())
        assertEquals("id", missing.getString("requestId"))
        assertEquals("companion-policy-status", missing.getString("command"))
        assertFalse(missing.getBoolean("available"))
        assertTrue(missing.isNull("present"))
        assertTrue(missing.isNull("type"))
        assertTrue(missing.isNull("value"))

        val empty = AdbTestControlReceiver.companionPolicyStatusResult("id", android.os.Bundle())
        assertTrue(empty.getBoolean("available"))
        assertFalse(empty.getBoolean("present"))
        assertTrue(empty.isNull("type"))
        assertTrue(empty.isNull("value"))

        for (value in listOf(false, true)) {
            val bundle = android.os.Bundle().apply {
                putBoolean("enable_companion_plugin", value)
                putString("unrelated", "private-value")
            }
            val result = AdbTestControlReceiver.companionPolicyStatusResult("id", bundle)
            assertTrue(result.getBoolean("present"))
            assertEquals("boolean", result.getString("type"))
            assertEquals(value, result.getBoolean("value"))
            assertFalse(result.toString().contains("private-value"))
        }

        val malformed = AdbTestControlReceiver.companionPolicyStatusResult("id", android.os.Bundle().apply {
            putString("enable_companion_plugin", "private-value")
        })
        assertEquals("string", malformed.getString("type"))
        assertTrue(malformed.isNull("value"))
        assertFalse(malformed.toString().contains("private-value"))

        val nullValue = AdbTestControlReceiver.companionPolicyStatusResult("id", android.os.Bundle().apply {
            putString("enable_companion_plugin", null)
        })
        assertTrue(nullValue.getBoolean("present"))
        assertEquals("null", nullValue.getString("type"))
        assertTrue(nullValue.isNull("value"))
    }

    @Test fun disablingRejectsImmediatelyAndWaitsForAnAdmittedWrite() = runBlocking {
        AdbTestControls.setEnabled(context, true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val write = async(Dispatchers.Default) {
            AdbTestControls.whileSettingsWriteActive(context, test) {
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
        assertNull(AdbTestControls.whileSettingsWriteActive(context, test) { true })
        AdbTestControls.setEnabled(context, true)
        assertFalse(AdbTestControls.isActive(context, test))
    }

    @Test fun disablingRejectsWhileAnAdmittedGridWriteFinishes() = runBlocking {
        AdbTestControls.setEnabled(context, true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val write = async(Dispatchers.Default) {
            AdbTestControls.whileSettingsWriteActive(context, test) {
                entered.complete(Unit)
                finish.await()
                AdbTestControls.isActive(context, test)
            }
        }
        entered.await()
        val disable = async(start = CoroutineStart.UNDISPATCHED) { AdbTestControls.setEnabled(context, false) }
        try {
            assertFalse(AdbTestControls.isEnabled(context))
            assertFalse(AdbTestControls.isActive(context, test))
            assertFalse(disable.isCompleted)
        } finally {
            finish.complete(Unit)
        }
        assertEquals(false, write.await())
        disable.await()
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

    @Test fun gridCommandsRejectDisabledAndNonShellWithoutChangingGrid() {
        val preferences = context.getSharedPreferences("home_shortcuts", Context.MODE_PRIVATE)
        preferences.edit().putString("slot_0", "map").commit()
        val receiver = spyk(AdbTestControlReceiver())
        val payload = java.util.Base64.getEncoder().encodeToString(
            """{"version":1,"layout":"classic","slot_layout":{"slot":0},"slots":["chat"]}""".toByteArray())
        for (command in listOf("grid-import", "grid-export")) {
            val intent = Intent(AdbTestControlReceiver.ACTION)
                .putExtra("request_id", java.util.UUID.randomUUID().toString()).putExtra("command", command)
            if (command == "grid-import") intent.putExtra("grid", payload)
            setEnabled(false)
            every { receiver.sentFromUid } returns Process.SHELL_UID
            receiver.onReceive(context, intent)
            setEnabled(true)
            every { receiver.sentFromUid } returns 10001
            receiver.onReceive(context, intent)
        }
        val logs = ShadowLog.getLogsForTag(AdbTestControlReceiver.TAG)
        assertTrue(logs.any { it.msg.contains("rejected=disabled") })
        assertTrue(logs.any { it.msg.contains("rejected=caller") })
        assertFalse(logs.any { it.msg.contains(payload) || it.msg.contains("\"data\"") })
        assertEquals("map", preferences.getString("slot_0", null))
    }

    @Test fun revokedGridRequestCannotWriteAfterReenable() {
        setEnabled(true)
        val generation = requireNotNull(AdbTestControls.consumeRequest(context))
        val test = com.aitech.weartak_civ.cot.CotTestDispatch("id", null, generation,
            android.os.SystemClock.elapsedRealtime() + 10_000)
        val preferences = context.getSharedPreferences("grid_revocation_test", Context.MODE_PRIVATE)
        preferences.edit().clear().putString("slot_0", "map").commit()
        val json = """{"version":1,"layout":"classic","slot_layout":{"slot":0},"slots":["chat"]}"""
        val grid = requireNotNull(com.aitech.weartak_civ.presentation.HomeGridTransfer.parse(json.toByteArray()))
        setEnabled(false)
        setEnabled(true)
        assertNull(AdbTestControls.whileActive(context, test) {
            com.aitech.weartak_civ.presentation.HomeShortcutPreferences(preferences).importGrid(grid)
        })
        assertEquals("map", preferences.getString("slot_0", null))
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
