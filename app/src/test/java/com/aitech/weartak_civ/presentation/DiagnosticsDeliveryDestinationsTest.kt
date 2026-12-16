package com.aitech.weartak_civ.presentation

import com.aitech.weartak_civ.integration.plugin.PluginTakServer
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsDeliveryDestinationsTest {
    @Test fun destinationsSortWithoutLosingTheirRoutes() {
        val result = sortedDiagnosticsDestinations(
            listOf(PluginTakServer("z-id", "Zulu"), PluginTakServer("a-id", "Alpha")),
            "Local", Locale.ENGLISH
        )
        assertEquals(listOf("Alpha", "Local", "Zulu"), result.map { it.name })
        assertEquals(listOf("a-id", null, "z-id"), result.map { it.serverId })
    }

    @Test fun unavailableLocalRouteIsNotOffered() {
        assertEquals(emptyList<DiagnosticsDestination>(), sortedDiagnosticsDestinations(emptyList(), null, Locale.ENGLISH))
    }
}
