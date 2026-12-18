package com.aitech.weartak_civ.service

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GatewayBloodhoundSyncTest {
    private var active: GatewayBloodhoundSync.Target? = null
    private var time = 0L
    private val commandIds = mutableListOf(
        "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
        "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
    )
    private val sent = mutableListOf<JSONObject>()
    private val errors = mutableListOf<String>()
    private val sync = GatewayBloodhoundSync(
        activeTarget = { active },
        applyTarget = { active = it; true },
        stopTarget = { uid -> (active?.uid == uid).also { if (it) active = null } },
        send = { sent += JSONObject(it); true },
        reportError = errors::add,
        newCommandId = { if (commandIds.isEmpty()) "00000000-0000-0000-0000-000000000001" else commandIds.removeAt(0) },
        now = { time }
    )

    @Test fun gatewayNegotiationIsRequiredAndLocalStartUsesRevisionCas() {
        sync.connectionChanged(ready = true, token = "gateway-1", peerSupports = false)
        active = target()
        sync.localTargetChanged()
        assertTrue(sent.isEmpty())
        sync.connectionChanged(ready = true, token = "gateway-1", peerSupports = true)
        sync.receiveState(state(4, active = false))
        val command = sent.single()
        assertEquals(GatewayBloodhoundSync.COMMAND, command.getString("msgType"))
        assertEquals("gateway-1", command.getString("session"))
        assertEquals("start", command.getJSONObject("payload").getString("action"))
        assertEquals(4, command.getJSONObject("payload").getLong("expectedRevision"))
        assertTrue(command.getJSONObject("payload").isNull("trackId"))
        assertEquals("target-1", command.getJSONObject("payload").getJSONObject("target").getString("uid"))
    }

    @Test fun authoritativeStateAppliesStartMovementAndScopedStopWithoutEcho() {
        sync.connectionChanged(true, "gateway-1", true)
        assertTrue(sync.receiveState(state(1, active = true, target = target())))
        assertEquals(target(), active)
        val moved = target(latitude = 39.0)
        assertTrue(sync.receiveState(state(2, active = true, target = moved)))
        assertEquals(moved, active)
        assertFalse(sync.receiveState(state(2, active = true, target = moved.copy(latitude = 38.0))))
        assertTrue(sync.receiveState(state(3, active = false)))
        assertNull(active)
        assertTrue(sent.isEmpty())
    }

    @Test fun staleGatewaySessionAndInvalidStateCannotAffectTracking() {
        sync.connectionChanged(true, "gateway-1", true)
        assertFalse(sync.receiveState(state(1, true, target()).put("session", "old")))
        val noSession = state(1, true, target()).apply { remove("session") }
        assertFalse(sync.receiveState(noSession))
        assertTrue(runCatching {
            sync.receiveState(state(1, true, target()).put("payload",
                JSONObject().put("revision", 1).put("active", true).put("trackId", "not-a-uuid")
                    .put("target", targetJson(target()))))
        }.isFailure)
        assertNull(active)
        assertTrue(sync.receiveState(state(1, true, target())))
        sync.connectionChanged(true, "gateway-2", true)
        assertFalse(sync.receiveState(state(2, false).put("session", "gateway-1")))
        assertEquals("target-1", active?.uid)
        assertTrue(sync.receiveState(state(5, false).put("session", "gateway-2")))
        assertFalse(sync.receiveState(state(4, false).put("session", "gateway-2")))
        assertEquals("target-1", active?.uid)
    }

    @Test fun resultsAreBoundToPendingCommandAndGatewaySession() {
        sync.connectionChanged(true, "gateway-1", true)
        sync.receiveState(state(7, false))
        active = target()
        sync.localTargetChanged()
        val command = sent.single()
        val commandId = command.getString("commandId")
        val result = JSONObject().put("version", 1).put("session", "gateway-1")
            .put("commandId", commandId).put("revision", 7).put("ok", false).put("error", "conflict")
        assertFalse(sync.receiveResult(JSONObject(result.toString()).put("session", "other")))
        assertTrue(sync.receiveResult(result))
        assertEquals(listOf("conflict"), errors)
        assertFalse(sync.receiveResult(result))
    }

    @Test fun localStopNamesExistingTrackAndDoesNotStopAfterDisconnect() {
        sync.connectionChanged(true, "gateway-1", true)
        sync.receiveState(state(3, true, target()))
        active = null
        sync.localTargetChanged()
        val stop = sent.single().getJSONObject("payload")
        assertEquals("stop", stop.getString("action"))
        assertEquals("00000000-0000-0000-0000-000000000010", stop.getString("trackId"))
        sync.connectionChanged(false, null, false)
        assertNull(active)
    }

    @Test fun pendingCommandTimesOutButLaterNativeStateStillWins() {
        sync.connectionChanged(true, "gateway-1", true)
        sync.receiveState(state(1, false))
        active = target()
        sync.localTargetChanged()
        val result = JSONObject().put("version", 1).put("session", "gateway-1")
            .put("commandId", sent.single().getString("commandId")).put("revision", 1).put("ok", true)
        val noSession = JSONObject(result.toString()).apply { remove("session") }
        assertFalse(sync.receiveResult(noSession))
        time = 10_001
        sync.checkTimeouts()
        assertTrue(errors.single().contains("did not confirm"))
        assertFalse(sync.receiveResult(result))
        val confirmed = state(2, true, target())
        assertTrue(sync.receiveState(confirmed))
        assertEquals(target(), active)
    }

    @Test fun phoneGeneratedWireFixturesConfirmStartAndRejectTimedOutStopUntilAuthoritativeState() {
        val inactive = JSONObject(
            """{"payload":{"trackId":null,"active":false,"revision":1,"target":null},"session":"12345678-1234-1234-1234-123456789abc","msg_type":"gateway_bloodhound_state","version":1}"""
        )
        val expectedStart = JSONObject(
            """{"msgType":"gateway_bloodhound_command","payload":{"trackId":null,"action":"start","expectedRevision":1,"target":{"uid":"point-1","callsign":"Target","lon":-88,"lat":40}},"session":"12345678-1234-1234-1234-123456789abc","version":1,"commandId":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"}"""
        )
        val startResult = JSONObject(
            """{"session":"12345678-1234-1234-1234-123456789abc","msg_type":"gateway_bloodhound_result","ok":true,"version":1,"commandId":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa","revision":2}"""
        )
        val activeState = JSONObject(
            """{"payload":{"trackId":"9ab6c413-3f0f-4236-88e3-df777d5dcfa3","active":true,"revision":2,"target":{"uid":"point-1","callsign":"Target","lon":-88,"lat":40}},"session":"12345678-1234-1234-1234-123456789abc","msg_type":"gateway_bloodhound_state","version":1}"""
        )
        val expectedStop = JSONObject(
            """{"msgType":"gateway_bloodhound_command","payload":{"trackId":"9ab6c413-3f0f-4236-88e3-df777d5dcfa3","action":"stop","expectedRevision":2,"target":null},"session":"12345678-1234-1234-1234-123456789abc","version":1,"commandId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"}"""
        )
        val stopResult = JSONObject(
            """{"session":"12345678-1234-1234-1234-123456789abc","msg_type":"gateway_bloodhound_result","ok":false,"error":"ATAK did not confirm Bloodhound stop","version":1,"commandId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb","revision":2}"""
        )
        val inactiveAfterTimeout = JSONObject(
            """{"payload":{"trackId":null,"active":false,"revision":3,"target":null},"session":"12345678-1234-1234-1234-123456789abc","msg_type":"gateway_bloodhound_state","version":1}"""
        )
        sync.connectionChanged(true, "12345678-1234-1234-1234-123456789abc", true)
        assertTrue(sync.receiveState(inactive))
        active = GatewayBloodhoundSync.Target("point-1", "Target", 40.0, -88.0)
        sync.localTargetChanged()
        val start = sent.single()
        assertEquals(expectedStart.getString("msgType"), start.getString("msgType"))
        assertEquals(expectedStart.getString("session"), start.getString("session"))
        assertEquals(expectedStart.getString("commandId"), start.getString("commandId"))
        assertStartPayload(expectedStart.getJSONObject("payload"), start.getJSONObject("payload"))
        assertTrue(sync.receiveResult(startResult))
        assertTrue(sync.receiveState(activeState))
        active = null
        sync.localTargetChanged()
        val stop = sent.last()
        assertEquals(expectedStop.getString("msgType"), stop.getString("msgType"))
        assertEquals(expectedStop.getString("session"), stop.getString("session"))
        assertEquals(expectedStop.getString("commandId"), stop.getString("commandId"))
        assertEquals(expectedStop.getJSONObject("payload").getString("action"),
            stop.getJSONObject("payload").getString("action"))
        assertEquals(expectedStop.getJSONObject("payload").getLong("expectedRevision"),
            stop.getJSONObject("payload").getLong("expectedRevision"))
        assertEquals(expectedStop.getJSONObject("payload").getString("trackId"),
            stop.getJSONObject("payload").getString("trackId"))
        assertTrue(stop.getJSONObject("payload").isNull("target"))
        assertTrue(sync.receiveResult(stopResult))
        assertTrue(errors.any { it.contains("did not confirm Bloodhound stop") })
        assertTrue(sync.receiveState(inactiveAfterTimeout))
        assertNull(active)
    }

    private fun target(latitude: Double = 38.0) =
        GatewayBloodhoundSync.Target("target-1", "Target", latitude, -77.0)

    private fun state(revision: Long, active: Boolean, target: GatewayBloodhoundSync.Target? = null) =
        JSONObject().put("version", 1).put("session", "gateway-1")
            .put("payload", JSONObject().put("revision", revision).put("active", active)
                .put("trackId", if (active) "00000000-0000-0000-0000-000000000010" else JSONObject.NULL)
                .put("target", if (target != null) targetJson(target) else JSONObject.NULL))

    private fun targetJson(target: GatewayBloodhoundSync.Target) = JSONObject()
        .put("uid", target.uid).put("callsign", target.callsign)
        .put("lat", target.latitude).put("lon", target.longitude)

    private fun assertStartPayload(expected: JSONObject, actual: JSONObject) {
        assertEquals(expected.getString("action"), actual.getString("action"))
        assertEquals(expected.getLong("expectedRevision"), actual.getLong("expectedRevision"))
        assertTrue(actual.isNull("trackId"))
        val expectedTarget = expected.getJSONObject("target")
        val actualTarget = actual.getJSONObject("target")
        listOf("uid", "callsign").forEach { assertEquals(expectedTarget.getString(it), actualTarget.getString(it)) }
        listOf("lat", "lon").forEach { assertEquals(expectedTarget.getDouble(it), actualTarget.getDouble(it), 0.0) }
    }
}
