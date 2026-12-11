package com.aitech.weartak_civ.presentation

import com.aitech.weartak_civ.R
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class NetworkConnectivityRowTest {
    @Test fun sitxAuthorizationRequiresUnexpiredToken() {
        assertFalse(sitxTokenAuthorized(null, 200, 100))
        assertFalse(sitxTokenAuthorized(" ", 200, 100))
        assertFalse(sitxTokenAuthorized("token", 130, 100))
        assertTrue(sitxTokenAuthorized("token", 131, 100))
    }

    @Test fun serversPrecedeSitxWithoutReorderingOtherEntries() {
        val keys = listOf("multicast", "sitx", "plugin", "tak", "other")
        assertEquals(listOf("multicast", "tak", "sitx", "plugin", "other"),
            keys.serversBeforeSitx { it })
        assertEquals(listOf("tak"), listOf("tak").serversBeforeSitx { it })
    }

    @Test fun sitxStatusPrioritizesDisabledAndPreservesEnabledGroupStates() {
        assertNull(sitxNetworkStatus(false, false, false, false, false))
        assertNull(sitxNetworkStatus(false, true, true, true, true))
        assertEquals(R.string.network_unconfigured, sitxNetworkStatus(true, false, false, false, false))
        assertEquals(R.string.network_unconfigured, sitxNetworkStatus(true, false, true, true, true))
        assertEquals(R.string.network_unconfigured, sitxNetworkStatus(true, true, false, false, false))
        assertEquals(R.string.network_unauthorized, sitxNetworkStatus(true, true, true, false, false))
        assertEquals(R.string.network_unconfigured, sitxNetworkStatus(true, true, false, false, true))
        assertEquals(R.string.network_unconfigured, sitxNetworkStatus(true, true, false, false, null))
        assertEquals(R.string.network_disconnected_group, sitxNetworkStatus(true, true, true, false, true))
        assertEquals(R.string.network_connected_group, sitxNetworkStatus(true, true, true, true, true))
    }

    @Test fun sitxMainStatusShowsUnconfiguredWhenUrlOrGroupIsMissing() {
        assertNull(sitxMainNetworkStatus(false, false, false))
        assertNull(sitxMainNetworkStatus(false, true, true))
        assertEquals(R.string.network_unconfigured, sitxMainNetworkStatus(true, false, false))
        assertEquals(R.string.network_unconfigured, sitxMainNetworkStatus(true, true, false))
        assertEquals(R.string.enabled, sitxMainNetworkStatus(true, true, true))
    }

    @Test fun disabledPluginRouteTakesPriorityOverDittoMode() {
        assertEquals("Disabled", pluginNetworkSubtitle(false, "Disabled", "Enabled", "Community PDL", "Connected"))
        assertEquals("Community PDL", pluginNetworkSubtitle(true, "Disabled", "Enabled", "Community PDL", "Connected"))
        assertEquals("Connected", pluginNetworkSubtitle(true, "Disabled", "Enabled", null, "Connected"))
        assertEquals("Enabled", pluginNetworkSubtitle(true, "Disabled", "Enabled", null, null))
    }

    @Test fun nativeAndDynamicRowsShareLocalizedOrderingRegardlessOfToggleState() {
        val names = listOf("WearTAK Companion", "TAK Servers", "Somewear", "Ditto Edge Sync", "Sit(x) TAK", "Multicast")
        val rows = names.mapIndexed { index, name ->
            NetworkConnectivityRow(index.toString(), name, "", index % 2 == 0, {})
        }
        assertEquals(listOf("Ditto Edge Sync", "Multicast", "Sit(x) TAK", "Somewear", "TAK Servers", "WearTAK Companion"),
            rows.alphabetizedConnections(Locale.US).map { it.title })
        assertEquals(listOf("Äther", "Zulu"),
            listOf("Zulu", "Äther").map { NetworkConnectivityRow(it, it, "", false, {}) }
                .alphabetizedConnections(Locale.GERMAN).map { it.title })
    }
}
