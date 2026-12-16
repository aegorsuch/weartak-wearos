package com.aitech.weartak_civ.presentation

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class DeveloperPreferencesOrderTest {
    @Test fun optionsSortByLabelWithoutLosingActions() {
        val entries = listOf(
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE, "Wi-Fi Awake"),
            DeveloperEntry(DeveloperEntryId.CONNECTION_PRIORITY, "Network Icon Priority"),
            DeveloperEntry(DeveloperEntryId.ADB, "ADB Controls"),
            DeveloperEntry(DeveloperEntryId.WHILE_CHARGING, "Charging Debug"),
            DeveloperEntry(DeveloperEntryId.DIAGNOSTICS, "Logging"),
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE_SCREEN, "Screen Awake"),
            DeveloperEntry(DeveloperEntryId.STAY_CONNECTED_OFF_WRIST, "Off-Wrist Connect"),
            DeveloperEntry(DeveloperEntryId.QR, "Show QR"),
        )
        val sorted = sortedDeveloperEntries(entries, Locale.ENGLISH)
        assertEquals(listOf(DeveloperEntryId.ADB, DeveloperEntryId.WHILE_CHARGING,
            DeveloperEntryId.DIAGNOSTICS, DeveloperEntryId.CONNECTION_PRIORITY,
            DeveloperEntryId.STAY_CONNECTED_OFF_WRIST, DeveloperEntryId.STAY_AWAKE_SCREEN,
            DeveloperEntryId.QR, DeveloperEntryId.STAY_AWAKE), sorted.map { it.id })
        assertEquals(entries.toSet(), sorted.toSet())
    }

    @Test fun orderUsesCurrentLocale() {
        val entries = listOf(
            DeveloperEntry(DeveloperEntryId.DIAGNOSTICS, "\u00c4"),
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE, "Z"),
            DeveloperEntry(DeveloperEntryId.ADB, "A"),
        )
        assertEquals(listOf("A", "Z", "\u00c4"),
            sortedDeveloperEntries(entries, Locale.forLanguageTag("sv")).map { it.label })
        assertEquals(listOf("A", "\u00c4", "Z"),
            sortedDeveloperEntries(entries, Locale.GERMAN).map { it.label })
    }
}
