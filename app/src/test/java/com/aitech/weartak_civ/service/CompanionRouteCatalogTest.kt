package com.aitech.weartak_civ.service

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import com.aitech.weartak_civ.cot.CompanionGatewaySession
import com.aitech.weartak_civ.data.CompanionAppRepository
import com.aitech.weartak_civ.data.BloodhoundRepository
import com.aitech.weartak_civ.data.CompanionRouteCatalog
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.model.TakRoute
import com.aitech.weartak_civ.data.model.TakRoutePoint
import com.aitech.weartak_civ.presentation.MainActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CompanionRouteCatalogTest {
    private val repo by lazy { DataRepository(RuntimeEnvironment.getApplication()) }
    private val gateway = CompanionGatewaySession()
    private val service = CompanionAppService()
    private val bloodhound = mockk<BloodhoundRepository>(relaxed = true)
    private var bonded = true
    private var ready = true

    init {
        MainActivity.device_uid = "watch"
        val peer = mockk<BluetoothDevice>()
        every { peer.address } returns "AA:BB"
        every { peer.bondState } answers { if (bonded) BluetoothDevice.BOND_BONDED else BluetoothDevice.BOND_NONE }
        val cap = mockk<CompanionAppRepository>(relaxed = true)
        every { cap.gateway } returns gateway
        every { cap.companionAppReady } answers { MutableStateFlow(ready) }
        inject("repo\$delegate", lazyOf(repo))
        inject("capRepo\$delegate", lazyOf(cap))
        inject("bhRepo\$delegate", lazyOf(bloodhound))
        inject("connectedDevice", peer)
        inject("phoneRouteSessionId", "12345678-1234-1234-1234-123456789abc")
        inject("notificationsEnabled", true)
        inject("gattServer", mockk<BluetoothGattServer>())
        inject("txCharacteristic", mockk<BluetoothGattCharacteristic>())
    }

    @Test fun snapshotsReplaceOnlyPhoneRoutesAndRejectStaleOrInvalidUpdates() {
        val local = TakRoute("local", "Local", listOf(TakRoutePoint(1.0, 1.0)), "server")
        val collidingPrefix = local.copy(uid = "external", serverId = CompanionRouteCatalog.SOURCE_PREFIX + "untrusted")
        listOf(local, collidingPrefix).forEach(repo::upsertTakRoute)
        receive(snapshot(1, route("a"), route("b")))
        assertEquals(setOf("a", "b", "local", "external"), repo.takRouteCopies.map { it.uid }.toSet())
        assertTrue(repo.takRouteCopies.first { it.uid == "a" }.phoneMirror)
        receive(snapshot(0))
        receive(snapshot(2, route("bad").put("points", JSONArray().put(point(91.0)))))
        assertEquals(setOf("a", "b", "local", "external"), repo.takRouteCopies.map { it.uid }.toSet())
        receive(snapshot(2, route("a").put("name", "Edited")))
        assertEquals(setOf("a", "local", "external"), repo.takRouteCopies.map { it.uid }.toSet())
        assertEquals("Edited", repo.takRouteCopies.single { it.uid == "a" }.name)
        receive(snapshot(3))
        assertEquals(setOf(local, collidingPrefix), repo.takRouteCopies.toSet())
    }

    @Test fun gatewayAndConnectionGenerationFenceSnapshots() {
        receive(snapshot(4, route("a")))
        gateway.negotiate(JSONObject().put("version", 1).put("session", "gateway"))
        receive(snapshot(5, route("bad")))
        gateway.confirm("gateway")
        receive(snapshot(5, route("bad")).put("session", "old"))
        assertEquals("a", repo.takRouteCopies.single().uid)
        receive(snapshot(5, route("gateway")).put("session", "gateway"))
        assertEquals("gateway", repo.takRouteCopies.single().uid)
        service.beginCompanionSubscription()
        assertEquals("gateway", repo.takRouteCopies.single().uid)
        receive(snapshot(6, route("stale")).put("session", "12345678-1234-1234-1234-123456789abc"))
        assertEquals("gateway", repo.takRouteCopies.single().uid)
        bonded = false
        receive(snapshot(0))
        bonded = true
        ready = false
        receive(snapshot(0))
        ready = true
        assertEquals("gateway", repo.takRouteCopies.single().uid)
        receive(snapshot(0, route("new")))
        assertEquals("new", repo.takRouteCopies.single().uid)
    }

    @Test fun collisionWithNonPhoneRouteRejectsEntireSnapshotWithoutAdvancingSequence() {
        val local = TakRoute("conflict", "Local", listOf(TakRoutePoint(1.0, 1.0)),
            CompanionRouteCatalog.SOURCE_PREFIX + "phone")
        repo.upsertTakRoute(local)
        receive(snapshot(1, route("old")))

        receive(snapshot(2, route("conflict"), route("new")))
        assertEquals(setOf(local, repo.takRouteCopies.single { it.uid == "old" }),
            repo.takRouteCopies.toSet())
        assertFalse(repo.takRouteCopies.single { it.uid == "conflict" }.phoneMirror)

        receive(snapshot(2, route("new")))
        assertEquals(setOf("conflict", "new"), repo.takRouteCopies.map { it.uid }.toSet())
        assertEquals(local, repo.takRouteCopies.single { it.uid == "conflict" })
    }

    @Test fun partialUpdatesRetainOmittedRoutesAndShareSnapshotSequence() {
        val local = TakRoute("local", "Local", listOf(TakRoutePoint(1.0, 1.0)), "server")
        repo.upsertTakRoute(local)
        receive(snapshot(1, route("a"), route("b")))
        receive(partial(2, route("a").put("name", "Edited"), route("c")))
        assertEquals(setOf("a", "b", "c", "local"), repo.takRouteCopies.map { it.uid }.toSet())
        assertEquals("Edited", repo.takRouteCopies.single { it.uid == "a" }.name)
        receive(partial(3))
        receive(snapshot(2, route("stale")))
        assertEquals(setOf("a", "b", "c", "local"), repo.takRouteCopies.map { it.uid }.toSet())
        receive(snapshot(4, route("a")))
        assertEquals(setOf("a", "local"), repo.takRouteCopies.map { it.uid }.toSet())
    }

    @Test fun partialRejectionIsAtomicAndDoesNotAdvanceSequence() {
        val local = TakRoute("conflict", "Local", listOf(TakRoutePoint(1.0, 1.0)),
            CompanionRouteCatalog.SOURCE_PREFIX + "phone")
        repo.upsertTakRoute(local)
        receive(snapshot(0, route("a")))
        receive(partial(1, route("b"), route("conflict")))
        receive(partial(1, route("b").put("points", JSONArray().put(point(91.0)))))
        assertEquals(setOf("a", "conflict"), repo.takRouteCopies.map { it.uid }.toSet())
        receive(partial(1, route("b")))
        assertEquals(setOf("a", "b", "conflict"), repo.takRouteCopies.map { it.uid }.toSet())
        assertEquals(local, repo.takRouteCopies.single { it.uid == "conflict" })

        receive(partial(2, *Array(6) { route("r$it") }))
        receive(partial(3, route("overflow")))
        assertEquals(9, repo.takRouteCopies.size)
        assertFalse(repo.takRouteCopies.any { it.uid == "overflow" })
        receive(snapshot(3, route("after")))
        assertEquals(setOf("after", "conflict"), repo.takRouteCopies.map { it.uid }.toSet())
    }

    @Test fun partialGatewayRequiresNegotiationAndCurrentSession() {
        receive(snapshot(0, route("old")))
        gateway.negotiate(JSONObject().put("version", 1).put("session", "legacy"))
        gateway.confirm("legacy")
        receive(partial(1, route("blocked")))
        assertEquals("old", repo.takRouteCopies.single().uid)
        gateway.reset()
        val ack = gateway.negotiate(JSONObject().put("version", 1).put("session", "capable")
            .put("phoneRoutePartialVersion", 1))
        assertEquals(1, ack.getInt("phoneRoutePartialVersion"))
        receive(partial(1, route("not-ready")))
        gateway.confirm("capable")
        receive(partial(1, route("wrong-session")).put("session", "legacy"))
        assertEquals("old", repo.takRouteCopies.single().uid)
        receive(partial(1, route("new")))
        assertEquals(setOf("old", "new"), repo.takRouteCopies.map { it.uid }.toSet())
        receive(partial(0, route("stale")))
        assertEquals(setOf("old", "new"), repo.takRouteCopies.map { it.uid }.toSet())
    }

    @Test fun partialMergedPointLimitRejectsEntireUpdate() {
        val points = JSONArray().apply { repeat(64) { put(point(it.toDouble())) } }
        receive(snapshot(0, route("a").put("points", points), route("b").put("points", points)))
        receive(partial(1, route("c")))
        assertEquals(setOf("a", "b"), repo.takRouteCopies.map { it.uid }.toSet())
        receive(partial(1, route("a")))
        assertEquals(2, repo.takRouteCopies.single { it.uid == "a" }.points.size)
    }

    @Test fun redXRequiresBondedReadyTransportAndCurrentSessionInBothModes() {
        val token = "12345678-1234-1234-1234-123456789abc"
        inject("phoneRedXSessionId", token)
        fun redX(session: String, sequence: Int, visible: Boolean) = JSONObject()
            .put("msg_type", "phone_red_x_state").put("session", session)
            .put("payload", JSONObject().put("version", 1).put("sequence", sequence)
                .put("visible", visible).apply {
                    if (visible) put("lat", 38.5).put("lon", -77.2)
                })
        bonded = false
        receive(redX(token, 0, true))
        assertNull(gateway.phoneRedX.value)
        bonded = true
        ready = false
        receive(redX(token, 0, true))
        assertNull(gateway.phoneRedX.value)
        ready = true
        receive(redX(token, 0, true))
        assertEquals(CompanionGatewaySession.PhoneRedX(38.5, -77.2), gateway.phoneRedX.value)
        receive(redX(token, 1, false))
        assertNull(gateway.phoneRedX.value)
        receive(redX(token, 0, true))
        assertNull(gateway.phoneRedX.value)

        service.beginCompanionSubscription()
        receive(redX(token, 2, true))
        assertNull(gateway.phoneRedX.value)
        gateway.negotiate(JSONObject().put("version", 1).put("session", "gateway")
            .put("phoneRedXVersion", 1))
        receive(redX("gateway", 0, true))
        assertNull(gateway.phoneRedX.value)
        gateway.confirm("gateway")
        receive(redX("gateway", 0, true))
        assertEquals(CompanionGatewaySession.PhoneRedX(38.5, -77.2), gateway.phoneRedX.value)
        receive(redX("gateway", 1, false))
        assertNull(gateway.phoneRedX.value)
    }

    @Test fun rejectsOversizeDuplicateAndInvalidGeometryAsWholeSnapshot() {
        val invalids = listOf(
            snapshot(0, route("a"), route("a")),
            snapshot(0, *Array(9) { route("$it") }),
            snapshot(0, route("a").put("points", JSONArray().put(point(0.0)).put(point(91.0)))),
            snapshot(0, route("a").put("points", JSONArray().put(point(0.0)).put(point(0.0).put("lon", "1")))),
            snapshot(0, route("a").put("name", "x".repeat(6001)))
        )
        invalids.forEach { assertTrue(runCatching { CompanionRouteCatalog.parse(it) }.isFailure) }
    }

    @Test fun acceptsSharedWireFixturesWithoutAdvancingSequenceOnInvalidSnapshots() {
        val fixtures = listOf(
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":0,"routes":[{"routeVersion":1,"serverId":"local","uid":"route-1","name":"Route one","points":[{"lat":40.0,"lon":-88.0,"name":"Start","type":"b-m-p-w"},{"lat":40.01,"lon":-88.01,"name":"Finish"}]}]}}""",
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":1,"routes":[]}}""",
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":999,"routes":[{"routeVersion":1,"serverId":"local","uid":"route-1","name":"Invalid","points":[{"lat":100.0,"lon":-88.0},{"lat":40.01,"lon":-88.01}]}]}}""",
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":2,"routes":[{"routeVersion":1,"serverId":"local","uid":"route-1","name":"Route one","points":[{"lat":40.0,"lon":-88.0,"name":"Start","type":"b-m-p-w"},{"lat":40.01,"lon":-88.01,"name":"Finish"}]}]}}""",
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":3,"routes":[{"routeVersion":1,"serverId":"local","name":"Missing UID","points":[{"lat":40.0,"lon":-88.0},{"lat":40.01,"lon":-88.01}]}]}}""",
            """{"msg_type":"phone_routes_snapshot","session":"12345678-1234-1234-1234-123456789abc","payload":{"routeVersion":1,"sequence":4,"routes":[{"routeVersion":1,"serverId":"local","uid":"route-1","name":"One","points":[{"lat":40.0,"lon":-88.0},{"lat":40.01,"lon":-88.01}]},{"routeVersion":1,"serverId":"local","uid":"route-1","name":"Duplicate","points":[{"lat":40.0,"lon":-88.0},{"lat":40.01,"lon":-88.01}]}]}}"""
        )
        receive(JSONObject(fixtures[0]))
        assertEquals("route-1", repo.takRouteCopies.single().uid)
        receive(JSONObject(fixtures[1]))
        assertTrue(repo.takRouteCopies.isEmpty())
        receive(JSONObject(fixtures[2]))
        assertTrue(repo.takRouteCopies.isEmpty())
        receive(JSONObject(fixtures[3]))
        assertEquals("route-1", repo.takRouteCopies.single().uid)
        receive(JSONObject(fixtures[4]))
        receive(JSONObject(fixtures[5]))
        assertEquals("route-1", repo.takRouteCopies.single().uid)
    }

    @Test fun enforcesCatalogGeometryAndFrameBoundaries() {
        val sixtyFourPoints = JSONArray().apply { repeat(64) { put(point(it.toDouble())) } }
        assertEquals(2, CompanionRouteCatalog.parse(snapshot(
            1, route("a").put("points", sixtyFourPoints), route("b").put("points", sixtyFourPoints)
        )).routes.size)
        assertTrue(runCatching {
            CompanionRouteCatalog.parse(snapshot(2,
                route("a").put("points", sixtyFourPoints), route("b").put("points", sixtyFourPoints),
                route("c").put("points", JSONArray().put(point(0.0)).put(point(1.0))))
            )
        }.isFailure)
        assertTrue(runCatching {
            CompanionRouteCatalog.parse(snapshot(3,
                route("a").put("points", JSONArray().apply { repeat(65) { put(point(it.toDouble())) } })))
        }.isFailure)
        val eightRoutes = Array(8) { route("r$it") }
        assertEquals(8, CompanionRouteCatalog.parse(snapshot(4, *eightRoutes)).routes.size)
        val maxRoute = route("max")
        val routeEmptySize = maxRoute.put("padding", "").toString().toByteArray(Charsets.UTF_8).size
        maxRoute.put("padding", "x".repeat(6000 - routeEmptySize))
        assertEquals(6000, maxRoute.toString().toByteArray(Charsets.UTF_8).size)
        assertEquals(1, CompanionRouteCatalog.parse(snapshot(5, maxRoute)).routes.size)
        val revisedMaxRoute = JSONObject(maxRoute.toString()).put("revision", "a".repeat(64))
        assertTrue(revisedMaxRoute.toString().toByteArray(Charsets.UTF_8).size > 6000)
        assertEquals(1, CompanionRouteCatalog.parse(snapshot(5, revisedMaxRoute)).routes.size)
        val oversizedLegacyRoute = JSONObject(maxRoute.toString())
            .put("padding", "x".repeat(6000 - routeEmptySize + 1))
        assertTrue(runCatching {
            CompanionRouteCatalog.parse(snapshot(5, oversizedLegacyRoute))
        }.isFailure)
        val fullFrame = snapshot(6, route("frame"))
        val emptyFrameSize = fullFrame.put("padding", "").toString().toByteArray(Charsets.UTF_8).size
        fullFrame.put("padding", "x".repeat(CompanionRouteCatalog.MAX_FRAME_BYTES - emptyFrameSize))
        assertEquals(CompanionRouteCatalog.MAX_FRAME_BYTES,
            fullFrame.toString().toByteArray(Charsets.UTF_8).size)
        assertEquals(1, CompanionRouteCatalog.parse(fullFrame).routes.size)
        assertTrue(runCatching {
            CompanionRouteCatalog.parse(JSONObject(fullFrame.toString()).put("extra", "x"))
        }.isFailure)
    }

    @Test fun routeRevisionsAreOptionalAndDeletionFieldsAreStrict() {
        assertNull(CompanionRouteCatalog.parse(snapshot(0, route("legacy")))
            .records.single().revision)
        val revision = "a".repeat(64)
        assertEquals(revision, CompanionRouteCatalog.parse(snapshot(
            1, route("versioned").put("revision", revision)
        )).records.single().revision)

        listOf("A".repeat(64), "a".repeat(63), "g".repeat(64), 123).forEach { invalid ->
            assertTrue(runCatching {
                CompanionRouteCatalog.parse(snapshot(2, route("invalid").put("revision", invalid)))
            }.isFailure)
        }
        val invalidDeletes = listOf(
            deletion(0, "phone", "route", "A".repeat(64)),
            deletion(-1, "phone", "route", revision),
            deletion(0, "", "route", revision),
            deletion(0, "phone", "", revision),
            deletion(0, "phone", "route", "a".repeat(63))
        )
        invalidDeletes.forEach { assertTrue(runCatching {
            CompanionRouteCatalog.parseDeletion(it)
        }.isFailure) }
    }

    @Test fun explicitDeletionUsesSharedSequenceRevisionAndExactCurrentMirror() {
        val revision = "a".repeat(64)
        val foreign = TakRoute("same", "Network", listOf(TakRoutePoint(2.0, 2.0)), "tak-server")
        repo.upsertTakRoute(foreign)
        receive(snapshot(1, route("same").put("revision", revision)))

        receive(deletion(2, "phone", "same", "b".repeat(64)))
        assertTrue(repo.takRouteCopies.any { it.uid == "same" && it.phoneMirror })
        receive(deletion(2, "phone", "same", revision))
        assertFalse(repo.takRouteCopies.any { it.uid == "same" && it.phoneMirror })
        assertTrue(repo.takRouteCopies.contains(foreign))

        val secondRevision = "c".repeat(64)
        receive(partial(3, route("second").put("revision", secondRevision)))
        val mirror = repo.takRouteCopies.single { it.uid == "second" && it.phoneMirror }
        repo.upsertTakRoute(mirror.copy(name = "Watch edit"))
        receive(deletion(4, "phone", "second", secondRevision))
        assertEquals("Watch edit", repo.takRouteCopies.single { it.uid == "second" && it.phoneMirror }.name)
        assertTrue(repo.takRouteCopies.contains(foreign))
        verify(exactly = 1) { bloodhound.stopPhoneRouteIfMatches(any()) }
    }

    @Test fun gatewayDeletionRequiresNegotiatedCapabilityReadyStateAndCurrentSession() {
        val revision = "d".repeat(64)
        gateway.negotiate(JSONObject().put("version", 1).put("session", "legacy-gateway"))
        gateway.confirm("legacy-gateway")
        receive(snapshot(0, route("legacy").put("revision", revision)))
        receive(deletion(1, "phone", "legacy", revision))
        assertTrue(repo.takRouteCopies.any { it.uid == "legacy" && it.phoneMirror })

        gateway.reset()
        val ack = gateway.negotiate(JSONObject().put("version", 1).put("session", "delete-gateway")
            .put("phoneRoutePartialVersion", 1).put("phoneRouteDeleteVersion", 1))
        assertEquals(1, ack.getInt("phoneRouteDeleteVersion"))
        receive(snapshot(0, route("new").put("revision", revision)))
        assertFalse(gateway.ready)
        gateway.confirm("delete-gateway")
        receive(snapshot(0, route("new").put("revision", revision)))
        receive(deletion(1, "phone", "new", revision).put("session", "legacy-gateway"))
        assertTrue(repo.takRouteCopies.any { it.uid == "new" && it.phoneMirror })
        receive(deletion(1, "phone", "new", revision))
        assertFalse(repo.takRouteCopies.any { it.uid == "new" })
    }

    private fun route(uid: String) = JSONObject().put("routeVersion", 1).put("serverId", "phone")
        .put("uid", uid).put("name", uid).put("points", JSONArray().put(point(0.0)).put(point(1.0)))
    private fun point(lat: Double) = JSONObject().put("lat", lat).put("lon", 1.0).put("type", "b-m-p-w")
    private fun snapshot(sequence: Long, vararg routes: JSONObject) = JSONObject()
        .put("msg_type", "phone_routes_snapshot")
        .put("session", gateway.session ?: CompanionAppService::class.java.getDeclaredField("phoneRouteSessionId")
            .apply { isAccessible = true }.get(service))
        .put("payload", JSONObject().put("routeVersion", 1).put("sequence", sequence).put("routes", JSONArray(routes.toList())))

    private fun partial(sequence: Long, vararg routes: JSONObject) =
        snapshot(sequence, *routes).put("msg_type", "phone_routes_partial")

    private fun deletion(sequence: Long, serverId: String, uid: String, revision: String) = JSONObject()
        .put("msg_type", "phone_route_delete")
        .put("session", gateway.session ?: CompanionAppService::class.java.getDeclaredField("phoneRouteSessionId")
            .apply { isAccessible = true }.get(service))
        .put("payload", JSONObject().put("routeVersion", 1).put("sequence", sequence)
            .put("serverId", serverId).put("uid", uid).put("revision", revision))

    private fun receive(json: JSONObject) {
        CompanionAppService::class.java.getDeclaredMethod("handleCompanionLine", String::class.java)
            .apply { isAccessible = true }.invoke(service, json.toString())
    }

    private fun inject(name: String, value: Any) {
        CompanionAppService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }
}
