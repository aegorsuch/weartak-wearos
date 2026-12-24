package com.aitech.weartak_civ.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdbTestControlLauncherTest {
    @Test fun launcherAcceptsCompanionButNotUnrestrictedOrImplicitRoutes() {
        assertTrue(AdbTestControlLauncher.isSupportedRoute("companion"))
        org.junit.Assert.assertFalse(AdbTestControlLauncher.isSupportedRoute("all"))
        org.junit.Assert.assertFalse(AdbTestControlLauncher.isSupportedRoute("plugin"))
        org.junit.Assert.assertFalse(AdbTestControlLauncher.isSupportedRoute(""))
    }

    @Test fun mutationCommandsAreAvailable() {
        assertTrue(AdbTestControlLauncher.isSupportedCommand("chat"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("alert"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("cancel-alert"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("server-remove"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("server-edit-stage"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("point-drop"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("point-remove"))
        assertTrue(AdbTestControlLauncher.isSupportedCommand("server-enroll"))
    }

    @Test fun launcherAndReceiverAgreeOnAvailableCommands() {
        listOf("status", "companion-enable", "companion-status", "companion-policy-status", "companion-disable",
            "tak-endpoint-status", "server-status", "server-remove", "server-edit-stage", "pli-status",
            "pli", "chat", "alert", "cancel-alert", "server-enroll", "point-drop", "point-remove", "ca-stage", "ca-stage-clear",
            "chat-received", "profile-set", "profile-check", "grid-import", "grid-export", "unknown").forEach { command ->
            assertEquals(command, AdbTestControlReceiver.isSupportedCommand(command),
                AdbTestControlLauncher.isSupportedCommand(command))
        }
    }

    @Test fun companionResultsAreCorrelatedAndRejectionsAreErrors() {
        for (command in listOf("companion-status", "companion-enable", "companion-disable")) {
            val enabled = command != "companion-disable"
            val result = """{"requestId":"request-1","command":"$command","enabled":$enabled,"serviceRunning":false,"companionConnected":false,"gatewayReady":false}"""
            assertEquals(result, AdbTestControlLauncher.matchingResult("request-1", command, result))
            assertNull(AdbTestControlLauncher.matchingResult("other", command, result))
            assertNull(AdbTestControlLauncher.matchingResult("request-1", "server-status", result))
            assertThrows(IllegalStateException::class.java) {
                AdbTestControlLauncher.matchingResult("request-1", command,
                    "request=request-1 rejected=managed_or_locked")
            }
        }
    }

    @Test fun companionPolicyResultIsRequestScoped() {
        val result = """{"requestId":"request-1","command":"companion-policy-status","available":true,"present":true,"type":"boolean","value":false}"""
        assertEquals(result, AdbTestControlLauncher.matchingResult("request-1", "companion-policy-status", result))
        assertNull(AdbTestControlLauncher.matchingResult("other", "companion-policy-status", result))
        assertNull(AdbTestControlLauncher.matchingResult("request-1", "companion-status", result))
    }

    @Test fun gridInputIsBounded() {
        val bytes = "{}".toByteArray()
        org.junit.Assert.assertArrayEquals(bytes, AdbTestControlLauncher.readGrid(ByteArrayInputStream(bytes)))
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readGrid(ByteArrayInputStream(ByteArray(16385)))
        }
    }

    @Test fun exportIsValidatedBeforeItCanBeReturned() {
        val valid = """{"version":1,"layout":"classic","slot_layout":{"slot":0},"slots":["map"]}""".toByteArray()
        org.junit.Assert.assertArrayEquals(valid, AdbTestControlLauncher.validateGridExport(valid))
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.validateGridExport(valid.copyOf(valid.size - 1))
        }
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.validateGridExport(ByteArray(16385))
        }
    }

    @Test fun unavailablePluginsReportAnActionableRejection() {
        assertThrows(AdbTestControlLauncher.GridUnresolvedException::class.java) {
            AdbTestControlLauncher.matchingResult("id", "grid-import",
                "request=id rejected=grid_unresolved_plugins count=1")
        }
    }

    @Test fun chatReceiptResultMatchesRequestAndCommand() {
        val result = """{"requestId":"request-1","command":"chat-received","received":true}"""
        assertEquals(result, AdbTestControlLauncher.matchingResult("request-1", "chat-received", result))
        assertNull(AdbTestControlLauncher.matchingResult("other", "chat-received", result))
        assertNull(AdbTestControlLauncher.matchingResult("request-1", "server-status", result))
    }

    @Test fun profileInputIsBoundedAndResultIsRequestScoped() {
        val data = "team=Red\n".toByteArray()
        org.junit.Assert.assertArrayEquals(data, AdbTestControlLauncher.readProfile(ByteArrayInputStream(data)))
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readProfile(ByteArrayInputStream(ByteArray(2049)))
        }
        val result = """{"requestId":"request-1","command":"profile-check","matches":{"team":true}}"""
        assertEquals(result, AdbTestControlLauncher.matchingResult("request-1", "profile-check", result))
        assertNull(AdbTestControlLauncher.matchingResult("other", "profile-check", result))
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult("request-1", "profile-set", "request=request-1 result=other")
        }
    }

    @Test fun certificateInputIsBoundedAndBinarySafe() {
        val bytes = byteArrayOf(0, -1, 42)
        org.junit.Assert.assertArrayEquals(bytes, AdbTestControlLauncher.readCertificate(ByteArrayInputStream(bytes)))
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readCertificate(ByteArrayInputStream(byteArrayOf()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readCertificate(ByteArrayInputStream(ByteArray(65537)))
        }
    }

    @Test fun enrollmentCredentialsReadFromBoundedInput() {
        val credentials = AdbTestControlLauncher.readCredentials(
            StringReader("""{"username":"operator","password":"example-secret"}""" + "\n"))
        assertEquals("operator", credentials.getString("username"))
        assertEquals("example-secret", credentials.getString("password"))
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readCredentials(StringReader("""{"username":"operator"}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AdbTestControlLauncher.readCredentials(StringReader("x".repeat(1025)))
        }
    }

    @Test fun waitsForMatchingExecutionResultRatherThanEnqueue() {
        val requestId = "request-1"
        assertNull(AdbTestControlLauncher.matchingResult(requestId, "status",
            "request=$requestId result=broadcast_enqueued"))
        assertNull(AdbTestControlLauncher.matchingResult(requestId, "status",
            "request=other result=status"))
        val result = "request=$requestId result=status dispatch=true"
        assertEquals(result, AdbTestControlLauncher.matchingResult(requestId, "status", result))
    }

    @Test fun rejectsFailedRequestsAndMatchesDiagnosticIdentity() {
        val requestId = "request-1"
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "status",
                "request=$requestId rejected=disabled")
        }
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "status",
                "request=$requestId result=error type=IllegalStateException")
        }
        val result = """{"requestId":"$requestId","command":"tak-endpoint-status","effectiveValue":true}"""
        assertEquals(result, AdbTestControlLauncher.matchingResult(requestId, "tak-endpoint-status", result))
        assertNull(AdbTestControlLauncher.matchingResult("other", "tak-endpoint-status", result))
        val servers = """{"requestId":"$requestId","command":"server-status","configuredCount":0}"""
        assertEquals(servers, AdbTestControlLauncher.matchingResult(requestId, "server-status", servers))
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "pli", "request=$requestId result=no_valid_fix")
        }
        val offered = "request=$requestId result=route_offered delivery=unconfirmed"
        assertEquals(offered, AdbTestControlLauncher.matchingResult(requestId, "pli", offered))
        val removed = "request=$requestId result=removed"
        assertEquals(removed, AdbTestControlLauncher.matchingResult(requestId, "server-remove", removed))
        val staged = "request=$requestId result=edit_staged"
        assertEquals(staged, AdbTestControlLauncher.matchingResult(requestId, "server-edit-stage", staged))
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "server-edit-stage", removed)
        }
        val saved = "request=$requestId result=saved registration=requested"
        assertEquals(saved, AdbTestControlLauncher.matchingResult(requestId, "server-enroll", saved))
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "server-enroll",
                "request=$requestId result=error stage=registration persisted=true")
        }
        assertThrows(IllegalStateException::class.java) {
            AdbTestControlLauncher.matchingResult(requestId, "server-remove",
                "request=$requestId result=error stage=runtime_refresh persisted=true")
        }
    }
}
