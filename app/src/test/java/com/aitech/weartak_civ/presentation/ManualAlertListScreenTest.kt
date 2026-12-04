package com.aitech.weartak_civ.presentation

import org.junit.Assert.assertEquals
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.data.SavedCustomAlerts
import org.junit.Test

class ManualAlertListScreenTest {
    @Test
    fun fireDefaultsAndCustomAlertsRenderTogetherInAlphabeticalOrder() {
        val builtIns = ManualAlertTypes.options.map { it.displayName }
        val saved = listOf("Accountability", "vehicle accident")
        val codes = ManualAlertTypes.fireOptions.map { it.shortCode }.toSet() + "INJURY"
        val rows = firePresetRows(builtIns, saved, codes)

        assertEquals(
            listOf("Accountability", "FIRE", "GROUND EMERGENCY", "HAZMAT", "IFE", "Injury",
                "MEDICAL", "UXO", "VEHICLE ACCIDENT", "vehicle accident"),
            rows.map { it.text },
        )
        assertEquals(saved, rows.filter { it.custom }.map { it.text })
        assertEquals(listOf("Accountability", "Injury", "vehicle accident"),
            firePresetRows(builtIns, saved, setOf("INJURY")).map { it.text })
        assertEquals(saved, firePresetRows(builtIns, saved, emptySet()).map { it.text })
    }

    @Test
    fun firePresetNeverReplacesCustomSelectionOrDeletion() {
        val codes = setOf("VEHICLE_ACCIDENT")
        for (savedText in listOf("vehicle accident", "VEHICLE ACCIDENT")) {
            val saved = listOf(savedText)
            val rows = firePresetRows(emptyList(), saved, codes)
            val custom = rows.single { it.custom }
            assertEquals(savedText, custom.text)
            assertEquals(2, rows.map { it.key }.distinct().size)
            val remaining = SavedCustomAlerts.remove(saved, custom.text)
            assertEquals(listOf(PresetRow("VEHICLE ACCIDENT", false)),
                firePresetRows(emptyList(), remaining, codes))
        }
    }

    @Test
    fun profileFilteringPreservesCustomAlertsAndOnlyIncludesSelectedBuiltIns() {
        val builtIns = ManualAlertTypes.options.map { it.displayName }
        val shown = visibleBuiltInAlerts(builtIns, setOf("INJURY", "911"))
        assertEquals(listOf("911 Alert", "Injury"), shown)
        assertEquals(listOf("911 Alert", "Custom", "Injury"),
            sortedPresetRows(shown, listOf("Custom")).map { it.text })
        assertEquals(listOf("Custom"),
            sortedPresetRows(visibleBuiltInAlerts(builtIns, emptySet()), listOf("Custom")).map { it.text })
        assertEquals(builtIns, visibleBuiltInAlerts(builtIns, ManualAlertTypes.options.map { it.shortCode }.toSet()))
    }
    @Test
    fun presetsAndCustomEntriesSortTogetherWithoutChangingTheirTextOrDeletability() {
        val rows = sortedPresetRows(listOf("Zulu", "Bravo"), listOf("charlie", "alpha"))
        assertEquals(listOf("alpha", "Bravo", "charlie", "Zulu"), rows.map { it.text })
        assertEquals(listOf(true, false, true, false), rows.map { it.custom })
        assertEquals(emptyList<PresetRow>(), sortedPresetRows(emptyList(), emptyList()))
    }

    @Test
    fun existingCustomAlertRemainsDeletableWhenItBecomesBuiltIn() {
        val builtIns = listOf("Visual CBRN Exposure")
        val saved = listOf(" visual  cbrn exposure ")

        assertEquals(listOf(PresetRow(saved.single(), true)), sortedPresetRows(builtIns, saved))
        assertEquals(listOf(PresetRow(builtIns.single(), false)), sortedPresetRows(builtIns, emptyList()))
    }

    @Test
    fun labelFontShrinksUntilTheWholeLabelFits() {
        val size = chooseAlertFontSize("abcdef", availableWidthPx = 75) { fontSize -> fontSize * 6 }

        assertEquals(12, size)
    }

    @Test
    fun labelFontStopsAtSmallestSupportedSizeWhenTextStillDoesNotFit() {
        val size = chooseAlertFontSize("long custom label", availableWidthPx = 10) { fontSize -> fontSize * 8 }

        assertEquals(8, size)
    }
}