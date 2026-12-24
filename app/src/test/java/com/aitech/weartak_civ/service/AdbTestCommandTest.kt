package com.aitech.weartak_civ.service

import android.content.Intent
import com.aitech.weartak_civ.cot.CotRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdbTestCommandTest {
    private fun command(name: String, vararg fields: Pair<String, String>): Intent =
        Intent().putExtra("command", name).apply {
            fields.forEach { (key, value) -> putExtra(key, value) }
        }

    @Test fun acceptsValidChatAndTransport() {
        val result = AdbTestCommandParser.parse(command("chat", "destination" to "UID",
            "title" to "Callsign", "message" to "test", "route" to "multicast"))
        assertNotNull(result)
        assertEquals(CotRoute.MULTICAST, result?.route)
        assertNull(AdbTestCommandParser.parse(command("chat", "destination" to "UID",
            "title" to "Callsign", "message" to "test")))
    }

    @Test fun takEndpointDiagnosticAcceptsNoArguments() {
        assertNotNull(AdbTestCommandParser.parse(command("tak-endpoint-status")))
        assertNotNull(AdbTestCommandParser.parse(command("server-status")))
        assertNull(AdbTestCommandParser.parse(command("server-status", "uid" to "other")))
        assertNull(AdbTestCommandParser.parse(command("tak-endpoint-status", "uid" to "other")))
        assertNull(AdbTestCommandParser.parse(command("tak-endpoint-status", "route" to "tak")))
    }

    @Test fun companionControlAcceptsNoArguments() {
        for (name in listOf("companion-enable", "companion-disable", "companion-status", "companion-policy-status")) {
            assertNotNull(AdbTestCommandParser.parse(command(name)))
            assertNull(AdbTestCommandParser.parse(command(name, "enabled" to "false")))
            assertNull(AdbTestCommandParser.parse(command(name, "route" to "companion")))
        }
    }

    @Test fun chatReceiptRequiresCanonicalUuidAndNoExtraFields() {
        val id = "2805a41a-232b-4777-9d6f-d02395e6307f"
        assertNotNull(AdbTestCommandParser.parse(command("chat-received", "id" to id)))
        assertNull(AdbTestCommandParser.parse(command("chat-received")))
        assertNull(AdbTestCommandParser.parse(command("chat-received", "id" to "1-1-1-1-1")))
        assertNull(AdbTestCommandParser.parse(command("chat-received", "id" to id.uppercase())))
        assertNull(AdbTestCommandParser.parse(command("chat-received", "id" to id, "route" to "tak")))
    }

    @Test fun profileRequiresBoundedValidInputAndRedactsIt() {
        val encoded = java.util.Base64.getEncoder().encodeToString("team=Red\n".toByteArray())
        val result = AdbTestCommandParser.parse(command("profile-set", "profile" to encoded))
        assertNotNull(result)
        assertFalse(result.toString().contains(encoded))
        assertNotNull(AdbTestCommandParser.parse(command("profile-check", "profile" to encoded)))
        assertNull(AdbTestCommandParser.parse(command("profile-set")))
        assertNull(AdbTestCommandParser.parse(command("profile-set", "profile" to "%%%")))
        val duplicate = java.util.Base64.getEncoder().encodeToString("team=Red\nteam=Cyan".toByteArray())
        assertNull(AdbTestCommandParser.parse(command("profile-check", "profile" to duplicate)))
        assertNull(AdbTestCommandParser.parse(command("profile-set", "profile" to "x".repeat(2733))))
    }

    @Test fun gridRequiresValidBoundedPayloadAndNoExtraFields() {
        val json = """{"version":1,"layout":"classic","slot_layout":{"slot":0},"slots":["map"]}"""
        val payload = java.util.Base64.getEncoder().encodeToString(json.toByteArray())
        assertNotNull(AdbTestCommandParser.parse(command("grid-import", "grid" to payload)))
        assertNull(AdbTestCommandParser.parse(command("grid-export")))
        assertNull(AdbTestCommandParser.parse(command("grid-import", "grid" to "%%%")))
        assertNull(AdbTestCommandParser.parse(command("grid-import", "grid" to "x".repeat(21849))))
        assertNull(AdbTestCommandParser.parse(command("grid-export", "grid" to payload)))
    }

    @Test fun gridExportRequiresCanonicalRequestToken() {
        val token = java.util.UUID.randomUUID().toString()
        assertNotNull(AdbTestCommandParser.parse(command("grid-export", "token" to token)))
        assertNull(AdbTestCommandParser.parse(command("grid-export", "token" to token.uppercase())))
        assertNull(AdbTestCommandParser.parse(command("grid-export", "token" to "invalid")))
        assertNull(AdbTestCommandParser.parse(command("grid-export", "token" to token, "other" to "value")))
    }

    @Test fun pliRequiresSupportedExplicitRoute() {
        assertNotNull(AdbTestCommandParser.parse(command("pli", "route" to "tak")))
        assertNotNull(AdbTestCommandParser.parse(command("pli", "route" to "multicast")))
        assertNull(AdbTestCommandParser.parse(command("pli")))
        assertNull(AdbTestCommandParser.parse(command("pli", "route" to "plugin")))
    }

    @Test fun companionRouteAcceptsEveryGatewayWorkflowButStillRequiresExplicitSelection() {
        val commands = listOf(
            "pli" to emptyArray(),
            "chat" to arrayOf("destination" to "UID", "title" to "Test", "message" to "TEST"),
            "alert" to arrayOf("description" to "TEST"),
            "cancel-alert" to arrayOf("uid" to "alert-id"),
            "point-drop" to arrayOf("type" to "friendly", "title" to "TEST"),
            "point-remove" to arrayOf("uid" to "point-id"),
        )
        for ((name, fields) in commands) {
            assertEquals(name, CotRoute.COMPANION,
                AdbTestCommandParser.parse(command(name, *fields, "route" to "companion"))?.route)
            assertNull(name, AdbTestCommandParser.parse(command(name, *fields)))
            assertNull(name, AdbTestCommandParser.parse(command(name, *fields, "route" to "all")))
        }
    }

    @Test fun rejectsUnknownMissingExtraAndOversizedInput() {
        assertNull(AdbTestCommandParser.parse(command("unknown")))
        assertNull(AdbTestCommandParser.parse(command("chat", "destination" to "UID")))
        assertNull(AdbTestCommandParser.parse(command("status", "uid" to "unexpected")))
        assertNull(AdbTestCommandParser.parse(command("alert", "description" to "x".repeat(257), "route" to "tak")))
        assertNull(AdbTestCommandParser.parse(command("pli", "route" to "unknown")))
    }

    @Test fun caStagingRequiresOnlyBoundedCertificate() {
        assertNotNull(AdbTestCommandParser.parse(command("ca-stage", "certificate" to "YQ==")))
        assertNull(AdbTestCommandParser.parse(command("ca-stage")))
        assertNull(AdbTestCommandParser.parse(command("ca-stage", "certificate" to "x".repeat(87385))))
        assertNull(AdbTestCommandParser.parse(command("ca-stage-clear", "certificate" to "YQ==")))
        assertNotNull(AdbTestCommandParser.parse(command("ca-stage-clear")))
    }

    @Test fun alertCommandsRequireExplicitRouteAndValidArguments() {
        assertNotNull(AdbTestCommandParser.parse(command("alert", "description" to "Test", "route" to "tak")))
        assertNotNull(AdbTestCommandParser.parse(command("cancel-alert", "uid" to "alert-id", "route" to "multicast")))
        assertNull(AdbTestCommandParser.parse(command("alert", "description" to "Test")))
        assertNull(AdbTestCommandParser.parse(command("cancel-alert", "uid" to "alert-id", "route" to "plugin")))
    }

    @Test fun serverRemovalRequiresExactValidatedTarget() {
        assertNotNull(AdbTestCommandParser.parse(command("server-remove", "name" to "Ops",
            "address" to "host.example", "port" to "8089")))
        assertNull(AdbTestCommandParser.parse(command("server-remove", "name" to "Ops",
            "address" to "https://host.example", "port" to "8089")))
        assertNull(AdbTestCommandParser.parse(command("server-remove", "name" to "Ops",
            "address" to "host.example", "port" to "65536")))
        assertNull(AdbTestCommandParser.parse(command("server-remove", "name" to "Ops",
            "address" to "host.example", "port" to "8089", "password" to "secret")))
    }

    @Test fun serverEditStageRequiresBothValidEndpoints() {
        val fields = arrayOf("name" to "Ops", "address" to "old.example", "port" to "8089",
            "new_address" to "new.example", "new_port" to "8089")
        assertNotNull(AdbTestCommandParser.parse(command("server-edit-stage", *fields)))
        assertNull(AdbTestCommandParser.parse(command("server-edit-stage", *fields.dropLast(1).toTypedArray())))
        assertNull(AdbTestCommandParser.parse(command("server-edit-stage", *fields, "route" to "tak")))
        assertNull(AdbTestCommandParser.parse(command("server-edit-stage", *fields.copyOfRange(0, 3),
            "new_address" to "https://new.example", "new_port" to "8089")))
        assertNull(AdbTestCommandParser.parse(command("server-edit-stage", *fields.copyOfRange(0, 4),
            "new_port" to "65536")))
    }

    @Test fun serverEnrollmentRequiresBoundedCredentialsAndRedactsCommand() {
        val result = AdbTestCommandParser.parse(command("server-enroll", "name" to "Ops",
            "address" to "host.example", "port" to "8089", "username" to "operator",
            "password" to "example-secret"))
        assertNotNull(result)
        assertFalse(result.toString().contains("example-secret"))
        assertNull(AdbTestCommandParser.parse(command("server-enroll", "name" to "Ops",
            "address" to "host.example", "port" to "8089", "username" to "operator")))
        assertNull(AdbTestCommandParser.parse(command("server-enroll", "name" to "Ops",
            "address" to "host.example", "port" to "8089", "username" to "operator",
            "password" to "x".repeat(129))))
    }

    @Test fun pointRequiresValidPairedCoordinatesAndType() {
        assertNotNull(AdbTestCommandParser.parse(command("point-drop", "type" to "friendly",
            "title" to "Test", "latitude" to "10", "longitude" to "-20", "route" to "tak")))
        assertNotNull(AdbTestCommandParser.parse(command("point-drop", "type" to "friendly",
            "title" to "Test", "route" to "multicast")))
        assertNull(AdbTestCommandParser.parse(command("point-drop", "type" to "friendly",
            "title" to "Test", "latitude" to "10", "route" to "tak")))
        assertNull(AdbTestCommandParser.parse(command("point-drop", "type" to "friendly",
            "title" to "Test", "latitude" to "NaN", "longitude" to "0", "route" to "tak")))
        assertNull(AdbTestCommandParser.parse(command("point-drop", "type" to "other", "title" to "Test", "route" to "tak")))
        assertNotNull(AdbTestCommandParser.parse(command("point-remove", "uid" to "x", "route" to "tak")))
        assertNull(AdbTestCommandParser.parse(command("point-remove", "uid" to "x")))
        assertNull(AdbTestCommandParser.parse(command("point-remove", "uid" to "x", "route" to "plugin")))
    }
}
