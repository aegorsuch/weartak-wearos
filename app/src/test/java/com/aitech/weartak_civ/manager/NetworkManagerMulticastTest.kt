package com.aitech.weartak_civ.manager

import android.app.Application
import android.net.Network
import android.net.NetworkCapabilities
import android.net.LinkProperties
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class NetworkManagerMulticastTest {
    private val monitor = MulticastWifiNetworkMonitor()
    private val radio = mockk<Network>(name = "radio")
    private val hotspot = mockk<Network>(name = "hotspot")

    @Test
    fun acceptsRadioWifiWithoutInternetOrValidation() {
        monitor.onAvailable(radio)
        monitor.onCapabilitiesChanged(radio, wifiCapabilities())
        assertEquals(radio, monitor.wifiNetwork.value)
    }

    @Test
    fun retainsWifiAcrossCapabilityUpdatesAndAdditionalNetworks() {
        monitor.onAvailable(radio)
        monitor.onAvailable(hotspot)
        monitor.onCapabilitiesChanged(
            radio, wifiCapabilities(internet = true)
        )
        monitor.onCapabilitiesChanged(radio, wifiCapabilities())
        monitor.onLost(hotspot)
        assertEquals(radio, monitor.wifiNetwork.value)
    }

    @Test
    fun switchesOnlyWhenSelectedWifiIsLost() {
        monitor.onAvailable(radio)
        monitor.onAvailable(hotspot)
        monitor.onLost(radio)
        assertEquals(hotspot, monitor.wifiNetwork.value)
        monitor.onLost(hotspot)
        assertNull(monitor.wifiNetwork.value)
    }

    @Test
    fun unrelatedCellularCallbacksCannotClearRadioWifi() {
        monitor.onAvailable(radio)
        val cellular = mockk<Network>(name = "cellular")
        val cellularCapabilities = mockk<NetworkCapabilities> {
            every { hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
        }
        monitor.onCapabilitiesChanged(
            cellular, cellularCapabilities
        )
        monitor.onLost(cellular)
        assertEquals(radio, monitor.wifiNetwork.value)
    }

    @Test
    fun clearReleasesSelectedWifi() {
        monitor.onAvailable(radio)
        monitor.clear()
        assertNull(monitor.wifiNetwork.value)
    }

    @Test
    fun selectedWifiLinksUpdateOnAddressChangeAndFollowNetworkReplacement() {
        fun links(address: String) = mockk<LinkProperties>(name = address)
        val original = links("192.168.1.10/24")
        val changed = links("192.168.1.20/24")
        val replacement = links("192.168.2.10/24")
        monitor.onAvailable(radio)
        monitor.onLinkPropertiesChanged(radio, original)
        assertEquals(original, monitor.wifiLinkProperties.value)
        monitor.onAvailable(hotspot)
        monitor.onLinkPropertiesChanged(hotspot, replacement)
        assertEquals(original, monitor.wifiLinkProperties.value)
        monitor.onLinkPropertiesChanged(radio, changed)
        assertEquals(changed, monitor.wifiLinkProperties.value)
        monitor.onLost(radio)
        assertEquals(replacement, monitor.wifiLinkProperties.value)
        monitor.clear()
        assertNull(monitor.wifiLinkProperties.value)
    }

    private fun wifiCapabilities(internet: Boolean = false) = mockk<NetworkCapabilities> {
        every { hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns true
        every { hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns internet
        every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns false
    }
}
