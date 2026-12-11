package com.aitech.weartak_civ.service

import android.app.Application
import com.aitech.weartak_civ.NetworkUtils
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.integration.plugin.LacePluginAvailability
import com.aitech.weartak_civ.presentation.MainActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class MulticastLaceGuardTest {
    @Test fun invalidatedLaceIsNotWrittenToSocket() {
        val publisher = NetworkUtils.MulticastPublisher
        val fields = listOf("running", "socket", "group").associateWith {
            publisher.javaClass.getDeclaredField(it).apply { isAccessible = true }
        }
        val previous = fields.mapValues { it.value.get(null) }
        val repositoryField = MainActivity::class.java.getDeclaredField("dataRepository")
        val previousRepo = repositoryField.get(null)
        val previousEnabled = MainActivity.enableMulticastOnWifi
        val repo = mockk<DataRepository>()
        every { repo.shouldSuppressWatchTransportNow() } returns false
        val socket = mockk<MulticastSocket>(relaxed = true)
        try {
            MainActivity.dataRepository = repo
            MainActivity.enableMulticastOnWifi = true
            fields.getValue("running").set(null, true)
            fields.getValue("socket").set(null, socket)
            fields.getValue("group").set(null, InetAddress.getByName("239.2.3.1"))
            LacePluginAvailability.beginMutation()
            LacePluginAvailability.finishMutation(0)
            LacePluginAvailability.setUsable(true)
            val old = LacePluginAvailability.capture(0, true)
            assertFalse(publisher.sendPliWithResult("<event/>") {
                LacePluginAvailability.setUsable(false)
                LacePluginAvailability.isCurrent(old)
            })
            verify(exactly = 0) { socket.send(any<DatagramPacket>()) }
            val current = LacePluginAvailability.capture(0, false)
            assertTrue(publisher.sendPliWithResult("<event/>") {
                LacePluginAvailability.isCurrent(current)
            })
            verify(exactly = 1) { socket.send(any<DatagramPacket>()) }
        } finally {
            fields.forEach { (name, field) -> field.set(null, previous[name]) }
            repositoryField.set(null, previousRepo)
            MainActivity.enableMulticastOnWifi = previousEnabled
            LacePluginAvailability.setUsable(false)
        }
    }
}
