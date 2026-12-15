package com.aitech.weartak_civ.service

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothProfile
import com.aitech.weartak_civ.data.CompanionAppRepository
import com.aitech.weartak_civ.data.DataRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CompanionTransportRoutingTest {
    @Test fun gatewayNotificationsRecheckOptInAndExpiryAfterQueueingAndBetweenChunks() = kotlinx.coroutines.runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(CompanionAppService::class.java).get()
        val gateway = com.aitech.weartak_civ.cot.CompanionGatewaySession()
        gateway.negotiate(org.json.JSONObject("""{"version":1,"session":"test-session"}"""))
        gateway.confirm("test-session")
        val cap = mockk<CompanionAppRepository>()
        every { cap.gateway } returns gateway
        val repo = mockk<DataRepository>(relaxed = true)
        every { repo.androidDeviceUid } returns "watch"
        val server = mockk<BluetoothGattServer>()
        val peer = mockk<BluetoothDevice>()
        val tx = mockk<BluetoothGattCharacteristic>(relaxed = true)
        var writes = 0
        var revokeAfterWrite = false
        var afterWrite: (() -> Unit)? = null
        every { server.notifyCharacteristicChanged(peer, tx, false) } answers {
            writes++
            afterWrite?.invoke()
            if (revokeAfterWrite) kotlinx.coroutines.runBlocking { AdbTestControls.setEnabled(app, false) }
            true
        }
        every { server.cancelConnection(peer) } returns Unit
        fun inject(name: String, value: Any) {
            CompanionAppService::class.java.getDeclaredField(name).apply {
                isAccessible = true
                set(service, value)
            }
        }
        inject("repo\$delegate", lazyOf(repo))
        inject("capRepo\$delegate", lazyOf(cap))
        inject("connectedDevice", peer)
        inject("gattServer", server)
        inject("txCharacteristic", tx)
        inject("notificationsEnabled", true)
        val generation = CompanionAppService::class.java.getDeclaredField("bloodhoundConnectionGeneration")
            .apply { isAccessible = true }.get(service) as java.util.concurrent.atomic.AtomicLong
        val initialGeneration = generation.get()
        val bytes = ("""{"msgType":"gateway_cot","session":"test-session","cot":"<event uid='point' type='b-m-p-s-p-i'/>"}""" + "\n")
            .toByteArray()
        suspend fun notify(test: com.aitech.weartak_civ.cot.CotTestDispatch?, chunkSize: Int = 4096) {
            kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Unit> { continuation ->
                CompanionAppService::class.java.declaredMethods.single { it.name == "sendChunkedNotify" }
                    .apply { isAccessible = true }
                    .invoke(service, bytes, chunkSize, null, null, false, null, null, test, continuation)
            }
        }
        try {
            AdbTestControls.setEnabled(app, true)
            val test = com.aitech.weartak_civ.cot.CotTestDispatch("gateway-test",
                com.aitech.weartak_civ.cot.CotRoute.COMPANION,
                requireNotNull(AdbTestControls.consumeRequest(app)),
                android.os.SystemClock.elapsedRealtime() + 8_000)
            notify(test)
            assertEquals(1, writes)
            AdbTestControls.setEnabled(app, false)
            notify(test)
            AdbTestControls.setEnabled(app, true)
            notify(test)
            val current = test.copy(generation = requireNotNull(AdbTestControls.consumeRequest(app)))
            notify(current.copy(deadlineElapsedMillis = android.os.SystemClock.elapsedRealtime()))
            assertEquals("Revoked and expired queued frames must not write", 1, writes)
            revokeAfterWrite = true
            notify(current)
            assertEquals(2, writes)
            verify(exactly = 0) { server.cancelConnection(peer) }
            assertTrue("A completed frame must not interrupt normal Gateway traffic", gateway.ready)
            AdbTestControls.setEnabled(app, true)
            val renewed = current.copy(generation = requireNotNull(AdbTestControls.consumeRequest(app)),
                deadlineElapsedMillis = android.os.SystemClock.elapsedRealtime() + 8_000)
            afterWrite = { generation.incrementAndGet() }
            notify(renewed, chunkSize = 20)
            assertEquals(3, writes)
            verify(exactly = 0) { server.cancelConnection(peer) }
            assertTrue("An old partial frame must not disconnect a newer BLE stream", gateway.ready)
            afterWrite = null
            AdbTestControls.setEnabled(app, true)
            val latest = renewed.copy(generation = requireNotNull(AdbTestControls.consumeRequest(app)),
                deadlineElapsedMillis = android.os.SystemClock.elapsedRealtime() + 8_000)
            notify(latest, chunkSize = 20)
            assertEquals("Revocation must stop remaining queued chunks", 4, writes)
            verify(exactly = 1) { server.cancelConnection(peer) }
            verify(exactly = 1) { repo.setCompanionAppDisconnected() }
            assertFalse(gateway.ready)
            assertNull(gateway.session)
            assertTrue("Partial frames must fence the old BLE stream", generation.get() > initialGeneration)
            notify(null)
            assertEquals("Old normal traffic must not append to a truncated test frame", 4, writes)
            gateway.negotiate(org.json.JSONObject("""{"version":1,"session":"test-session"}"""))
            gateway.confirm("test-session")
            inject("notificationsEnabled", true)
            AdbTestControls.setEnabled(app, true)
            val finalNewline = latest.copy(generation = requireNotNull(AdbTestControls.consumeRequest(app)),
                deadlineElapsedMillis = android.os.SystemClock.elapsedRealtime() + 8_000)
            notify(finalNewline, chunkSize = bytes.size - 1)
            assertEquals("A revoked trailing newline must not be sent", 5, writes)
            verify(exactly = 2) { server.cancelConnection(peer) }
            assertFalse("Complete JSON without its delimiter still requires disconnect", gateway.ready)
        } finally { AdbTestControls.setEnabled(app, false) }
    }

    @Test fun selfPliClassificationDoesNotSuppressMarkersOrOtherUsers() {
        val parser = org.json.JSONObject()
        assertTrue(isCompanionSelfPli(parser.put("msgType", "pli"), "watch"))
        parser.put("msgType", "gateway_cot")
        parser.put("cot", """<event uid="watch" type="a-f-G-U-C"/>""")
        assertTrue(isCompanionSelfPli(parser, "watch"))
        parser.put("cot", """<event uid="peer" type="a-f-G-U-C"/>""")
        assertFalse(isCompanionSelfPli(parser, "watch"))
        parser.put("cot", """<event uid="watch" type="b-m-p-s-p-i"/>""")
        assertFalse(isCompanionSelfPli(parser, "watch"))
    }

    @Test fun repositoryConnectionStateChangesSynchronouslyWithoutCollectorLag() {
        com.aitech.weartak_civ.presentation.MainActivity.device_uid = "test-watch"
        val repo = DataRepository(RuntimeEnvironment.getApplication())
        assertFalse(repo.isCompanionConnected.value)
        repeat(3) {
            repo.setCompanionAppConnected()
            assertTrue(repo.isCompanionConnected.value)
            repo.setCompanionAppDisconnected()
            assertFalse(repo.isCompanionConnected.value)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun onlyBondedSubscribedPeerActivatesPhoneRoutingAndDisconnectImmediatelyRestoresFallback() = runTest {
        val service = Robolectric.buildService(CompanionAppService::class.java).get()
        val connected = MutableStateFlow(false)
        val repo = mockk<DataRepository>(relaxed = true)
        every { repo.isCompanionConnected } returns connected
        every { repo.setCompanionAppConnected() } answers { connected.value = true }
        every { repo.setCompanionAppDisconnected() } answers { connected.value = false }
        val cap = mockk<CompanionAppRepository>(relaxed = true)
        val tx = UUID.fromString("0000a11b-0000-1000-8000-00805f9b34fb")
        val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        every { cap.TX_TO_COMPANION_UUID } returns tx
        every { cap.CLIENT_CHARACTERISTIC_CONFIG_UUID } returns cccd
        every { cap.companionAppReady } returns MutableStateFlow(false)
        val server = mockk<BluetoothGattServer>(relaxed = true)
        fun inject(name: String, value: Any?) {
            CompanionAppService::class.java.getDeclaredField(name).apply {
                isAccessible = true
                set(service, value)
            }
        }
        inject("repo\$delegate", lazyOf(repo))
        inject("capRepo\$delegate", lazyOf(cap))
        inject("serviceScope", backgroundScope)
        inject("gattServer", server)
        val callback = CompanionAppService::class.java.getDeclaredField("gattServerCallback").run {
            isAccessible = true
            get(service) as BluetoothGattServerCallback
        }
        val peer = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:01")
        val other = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:02")
        val descriptor = BluetoothGattDescriptor(cccd, BluetoothGattDescriptor.PERMISSION_WRITE)
        BluetoothGattCharacteristic(tx, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0).addDescriptor(descriptor)
        fun subscribe(enable: Boolean) {
            callback.onDescriptorWriteRequest(
                peer, 1, descriptor, false, true, 0,
                if (enable) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            )
            if (enable) runCurrent()
        }

        shadowOf(peer).setBondState(BluetoothDevice.BOND_NONE)
        callback.onConnectionStateChange(peer, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        subscribe(true)
        assertFalse(connected.value)
        verify { server.sendResponse(peer, 1, BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, 0, null) }

        shadowOf(peer).setBondState(BluetoothDevice.BOND_BONDED)
        assertFalse("Bond alone must not suppress direct traffic", connected.value)
        subscribe(true)
        assertTrue(connected.value)
        callback.onConnectionStateChange(other, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
        assertTrue("Stale peer must not disable current transport", connected.value)
        subscribe(false)
        assertFalse(connected.value)
        subscribe(true)
        assertTrue(connected.value)
        callback.onConnectionStateChange(peer, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
        assertFalse("Bonded but disconnected must use watch networking", connected.value)
        assertEquals(BluetoothDevice.BOND_BONDED, peer.bondState)

        callback.onConnectionStateChange(peer, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertFalse(connected.value)
        subscribe(true)
        assertTrue("Reconnection resumes phone-only transport", connected.value)
        callback.onConnectionStateChange(peer, 133, BluetoothProfile.STATE_DISCONNECTED)
        assertFalse(connected.value)
    }
}
