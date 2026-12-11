package com.aitech.weartak_civ.presentation

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class DeveloperPreferencesOrderTest {
    @Test fun loggingActionsSortByLocalizedLabel() {
        assertEquals(listOf(LoggingAction.CLEAR, LoggingAction.UPLOAD),
            sortedLoggingActions("Clear Logs", "Send Logs", Locale.ENGLISH))
        assertEquals(listOf(LoggingAction.UPLOAD, LoggingAction.CLEAR),
            sortedLoggingActions("Z", "A", Locale.ENGLISH))
    }

    @Test fun actionsSortAlphabeticallyWithoutLosingTheirIds() {
        val entries = listOf(
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE, "Wi-Fi Awake"),
            DeveloperEntry(DeveloperEntryId.DIAGNOSTICS, "Logging"),
            DeveloperEntry(DeveloperEntryId.ADB, "ADB Controls"),
            DeveloperEntry(DeveloperEntryId.CHARGING, "Charging Debug"),
            DeveloperEntry(DeveloperEntryId.NETWORK_CHECKLIST, "Network Prefs List"),
            DeveloperEntry(DeveloperEntryId.SCREEN_AWAKE, "Screen Awake"),
            DeveloperEntry(DeveloperEntryId.QR, "Show QR"),
            DeveloperEntry(DeveloperEntryId.STAY_CONNECTED_OFF_WRIST, "Off-Wrist Connect")
        )
        val sorted = sortedDeveloperEntries(entries, Locale.ENGLISH)
        assertEquals(listOf(
            DeveloperEntryId.ADB, DeveloperEntryId.CHARGING,
            DeveloperEntryId.DIAGNOSTICS, DeveloperEntryId.NETWORK_CHECKLIST, DeveloperEntryId.STAY_CONNECTED_OFF_WRIST,
            DeveloperEntryId.SCREEN_AWAKE, DeveloperEntryId.QR, DeveloperEntryId.STAY_AWAKE
        ), sorted.map { it.id })
        assertEquals(entries.toSet(), sorted.toSet())
    }

    @Test fun sortUsesLocaleRatherThanEnumOrder() {
        val entries = listOf(
            DeveloperEntry(DeveloperEntryId.DIAGNOSTICS, "Ä"),
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE, "Z"),
            DeveloperEntry(DeveloperEntryId.ADB, "A")
        )
        assertEquals(listOf("A", "Z", "Ä"),
            sortedDeveloperEntries(entries, Locale.forLanguageTag("sv")).map { it.label })
        assertEquals(listOf("A", "Ä", "Z"),
            sortedDeveloperEntries(entries, Locale.GERMAN).map { it.label })
    }
}
