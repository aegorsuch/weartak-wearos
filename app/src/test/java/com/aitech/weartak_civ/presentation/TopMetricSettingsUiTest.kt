package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.wear.compose.material.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavController
import io.mockk.mockk
import io.mockk.verify
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.data.TopDisplayMetric
import com.aitech.weartak_civ.data.model.TakMission
import com.aitech.weartak_civ.data.model.TakMissionState
import com.aitech.weartak_civ.data.model.TakServerMissions
import com.aitech.weartak_civ.Utils
import com.aitech.weartak_civ.R
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopMetricSettingsUiTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun networkTransportsPlaceServersBeforeSitxInEachLocale() {
        val app = RuntimeEnvironment.getApplication()
        val expected = mapOf("multicast" to R.string.tak_sa_multicast,
            "sitx" to R.string.sitx_tak, "tak" to R.string.network_servers,
            "companion" to R.string.companion_app)
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val entries = networkTransportEntries(localized)
            assertEquals(expected.mapValues { localized.getString(it.value) }, entries.toMap())
            assertEquals(entries.indexOfFirst { it.first == "sitx" } - 1,
                entries.indexOfFirst { it.first == "tak" })
            assertEquals("companion", entries.last().first)
        }
        assertEquals(listOf("multicast", "tak", "sitx", "companion"), networkTransportEntries(app).map { it.first })
    }

    @Test fun medicalProfileSortsLocalizedLabelsWithoutChangingRoutes() {
        val app = RuntimeEnvironment.getApplication()
        val expected = mapOf(
            "allergies" to R.string.allergies, "birth_year" to R.string.birth_year,
            "blood_type" to R.string.blood_type, "height" to R.string.height,
            "sex" to R.string.sex, "user_type" to R.string.user_type, "weight" to R.string.weight,
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val entries = medicalProfileEntries(localized)
            assertEquals(expected.mapValues { localized.getString(it.value) }, entries.toMap())
            val collator = java.text.Collator.getInstance(locale)
            assertTrue(entries.zipWithNext().all { (a, b) -> collator.compare(a.second, b.second) <= 0 })
        }
        assertEquals(expected.keys.toList(), medicalProfileEntries(app).map { it.first })
    }

    @Test fun physiologyMonitoringSettingsFitsOneLineAndToggles() {
        var enabled by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(156.dp)) {
                    WearTAKToggleChip(
                        checkedLive = enabled, onCheckedChange = { enabled = it },
                        title = "Physiology Monitoring", singleLineTitle = true,
                        testTag = "settings_physiological_services",
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Physiology Monitoring", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        val title = compose.onNodeWithText("Physiology Monitoring", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val indicator = compose.onNodeWithTag("settings_physiological_services_indicator", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("indicator overlaps label", title.right <= indicator.left)
        assertTrue("indicator is too wide", (indicator.right - indicator.left).value <= 32f)
        val toggle = compose.onNode(isToggleable()).getUnclippedBoundsInRoot()
        assertTrue("toggle touch target too short", (toggle.bottom - toggle.top).value >= 48f)
        compose.onNode(isToggleable()).performClick().assertIsOn()
    }

    @Test fun proximityVibrationFitsOneLine() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(156.dp)) {
                    WearTAKToggleChip(true, {}, title = "Proximity Vibration", singleLineTitle = true)
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Proximity Vibration", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun dataSyncCountsUpdateAcrossServersAndSubscriptions() {
        fun mission(name: String, subscribed: Boolean) =
            TakMissionState(TakMission(name = name), subscribed = subscribed)
        var servers by mutableStateOf(listOf(
            TakServerMissions("one", "ODIN-TAKX-SERVER", "", listOf(mission("a", true), mission("b", false)),
                status = com.aitech.weartak_civ.data.model.TakMissionStatus.READY),
            TakServerMissions("two", "Other server", "", listOf(mission("c", true)),
                status = com.aitech.weartak_civ.data.model.TakMissionStatus.READY),
        ))
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    DataSyncPluginChip(servers, servers.map { it.serverId }.toSet(), false, true, {}, {})
                    servers.forEach { Text(dataSyncServerHeading(it)) }
                }

            }
        }
        compose.onNodeWithText("2 Subscribed").assertExists()
        compose.onNodeWithText("ODIN-TAKX-SERVER (1)").assertExists()
        compose.onNodeWithText("Other server (1)").assertExists()
        compose.runOnIdle {
            servers = listOf(servers[0].copy(missions = listOf(mission("a", false), mission("b", false))))
        }
        compose.onNodeWithText("0 Subscribed").assertExists()
        compose.onNodeWithText("ODIN-TAKX-SERVER (0)").assertExists()
    }

    @Test fun missionSelectorFitsLongNameOnOneLine() {
        var subscribed by mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                WearTAKSplitToggleChip(
                    title = "ODIN-TAKX-MISSION", label = null,
                    singleLineTitle = true, checked = subscribed,
                    onCheckedChange = { subscribed = it }, onClick = {},
                )
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("ODIN-TAKX-MISSION", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNode(isToggleable()).performClick().assertIsOn()
    }

    @Test fun wifiBatteryChipKeepsSelectionWhenToggledAndOpensDetails() {
        var enabled by mutableStateOf(true)
        var all by mutableStateOf(true)
        var networks by mutableStateOf(listOf("ODIN-ATAK", "Other"))
        var opens = 0
        compose.setContent {
            WearTAKCIVTheme {
                WifiBatteryOptimizationChip(enabled, all, networks, { enabled = it }, { opens++ })
            }
        }
        compose.onNodeWithText("All").assertExists()
        compose.onNodeWithText("Wi-Fi Interval (Up to 6x)").performClick()
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertFalse(enabled); assertTrue(all); assertEquals(1, opens); all = false }
        compose.onNodeWithText("ODIN-ATAK, Other").assertExists()
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertTrue(enabled); assertFalse(all) }
        compose.runOnIdle { networks = listOf("ODIN-ATAK") }
        compose.onNodeWithText("ODIN-ATAK").assertExists()
        compose.runOnIdle { networks = emptyList() }
        compose.onNodeWithText("None").assertExists()
    }

    @Test fun mainPreferencesSortDisplayedLabelsWithoutChangingRoutes() {
        val app = RuntimeEnvironment.getApplication()
        val associations = listOf(
            "admin_preferences" to R.string.main_admin_prefs,
            "alerting_preferences" to R.string.main_alerting_prefs,
            "callsign_and_device_preferences" to R.string.main_callsign_device_prefs,
            "debug_tools" to R.string.main_dev_prefs,
            "network_preferences" to R.string.main_network_prefs,
            "tool_preferences" to R.string.main_tool_prefs,
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val entries = mainPreferenceEntries(localized)
            val collator = java.text.Collator.getInstance(locale)
            assertEquals(associations.associate { it.first to localized.getString(it.second) }, entries.toMap())
            assertTrue(entries.zipWithNext().all { (left, right) -> collator.compare(left.second, right.second) <= 0 })
        }
        assertEquals("Network Prefs", mainPreferenceEntries(app).toMap()["network_preferences"])
        assertEquals("Developer Prefs", mainPreferenceEntries(app).toMap()["debug_tools"])
        assertEquals("Alert Prefs", mainPreferenceEntries(app).toMap()["alerting_preferences"])
    }

    @Test fun alertMenusSortLocalizedLabelsWithoutChangingEntryAssociations() {
        val app = RuntimeEnvironment.getApplication()
        val expected = mapOf(
            "alerting_preferences" to listOf(
                "manual_alert_profiles" to R.string.manual_alert_list,
                "sms_alerts" to R.string.send_sms_over_alerts,
                "battery_alerts" to R.string.battery_alerts,
                "environmental_alerts" to R.string.environmental_alerts,
                "physiological_alerts" to R.string.physiological_alerts,
                "incoming_alert_vibration" to R.string.vibrate_incoming_alerts),
            "environmental_alerts" to listOf(
                "atm_pressure_alerts" to R.string.atm_pressure_alerts,
                "immersion_alerts" to R.string.immersion),
            "physiological_alerts" to listOf(
                "exertion_alerts" to R.string.exertion_alerts,
                "heart_rate_alerts" to R.string.heart_rate_alerts)
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val collator = java.text.Collator.getInstance(locale)
            expected.forEach { (page, associations) ->
                val result = alertPreferenceEntries(localized, page)
                assertEquals(associations.associate { it.first to localized.getString(it.second) }, result.toMap())
                val alphabetical = if (page == "alerting_preferences") {
                    assertEquals("incoming_alert_vibration", result.first().first)
                    result.drop(1)
                } else result
                assertTrue(alphabetical.zipWithNext().all { (a, b) -> collator.compare(a.second, b.second) <= 0 })
            }
        }
        assertEquals("incoming_alert_vibration", alertPreferenceEntries(app, "alerting_preferences").first().first)
        assertFalse(alertPreferenceEntries(app, "alerting_preferences").any { it.first == "sms_number_list" })
        assertEquals(listOf("exertion_alerts", "heart_rate_alerts"),
            alertPreferenceEntries(app, "physiological_alerts").map { it.first })
    }

    @Test fun alertThresholdNavigationAndSwitchAreIndependentEvenWhenOff() = verifyAlertControls()

    @Test fun bloodhoundPreferencesSortLabelsAndKeepRoutes() {
        val entries = bloodhoundPreferenceEntries(RuntimeEnvironment.getApplication())
        assertEquals(listOf(
            "bloodhound_proximity_intensity" to "Proximity Intensity",
            "bloodhound_proximity_radius" to "Proximity Radius",
            "bloodhound_proximity_vibration" to "Proximity Vibration",
        ), entries)
    }

    @Test fun alertPreferenceTogglesHaveNoHelperText() {
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    AlertPreferenceToggle("Alert Vibration", "vibration", true) {}
                    AlertPreferenceToggle("Battery Alerts", "battery", false) {}
                    AlertPreferenceToggle("Environment Alerts", "environment", true) {}
                }
            }
        }
        compose.onNodeWithText("Alert Vibration").assertExists()
        compose.onNodeWithText("Battery Alerts").assertExists()
        compose.onNodeWithText("Environment Alerts").assertExists()
        compose.onNodeWithText("ON/OFF").assertDoesNotExist()
        compose.onNodeWithTag("vibration").assertIsOn()
        compose.onNodeWithTag("battery").assertIsOff()
        compose.onNodeWithTag("environment").assertIsOn()
    }

    @Test fun userMetricsEntriesAreAlphabetizedAndKeepRoutes() {
        val entries = userMetricsEntries(RuntimeEnvironment.getApplication())
        assertEquals(listOf("gait_tracking", "medical_profile_batdok"), entries.map { it.first })
        assertEquals("Medical Profile", entries.toMap()["medical_profile_batdok"])
        assertEquals(listOf(R.string.gait_tracking, R.string.medical_profile_batdok).map {
            RuntimeEnvironment.getApplication().getString(it)
        }, entries.map { it.second })
    }

    @Test fun gaitTrackingLabelsAreAlphabetizedWithoutUnitsAndKeepRoutes() {
        val entries = gaitTrackingEntries(RuntimeEnvironment.getApplication())
        assertEquals(
            listOf(
                "loadout_weight" to "Loadout Weight",
                "stride_length" to "Stride Length",
                "uniform_pants_length" to "Uniform Pants Length",
                "uniform_waist_size" to "Uniform Waist Size",
            ),
            entries,
        )
    }

    @Test fun reportingIntervalsAreLocalizedAndAlphabetized() {
        val app = RuntimeEnvironment.getApplication()
        val associations = listOf(
            "while_alerting_reporting_interval_screen" to R.string.while_alerting_reporting_interval,
            "on_foot_reporting_interval_screen" to R.string.on_foot_reporting_interval,
            "stationary_reporting_interval_screen" to R.string.stationary_reporting_interval,
            "vehicle_reporting_interval_screen" to R.string.vehicle_reporting_interval,
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val entries = reportingIntervalEntries(localized)
            val collator = java.text.Collator.getInstance(locale)
            assertEquals(associations.associate { it.first to localized.getString(it.second) }, entries.toMap())
            assertEquals(entries.map { it.second }.sortedWith(collator), entries.map { it.second })
        }
        val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(java.util.Locale.US) }
        assertEquals(
            listOf("Alerting Interval", "Dismounted Interval", "Mounted Interval", "Stationary Interval"),
            reportingIntervalEntries(app.createConfigurationContext(config)).map { it.second },
        )
    }

    @Test fun reportingIntervalsUseReadableUnitsWithoutLosingSeconds() {
        val locale = java.util.Locale.US
        assertEquals("1 second", formatReportingInterval(1, locale))
        assertEquals("2 seconds", formatReportingInterval(2, locale))
        assertEquals("1 minute", formatReportingInterval(60, locale))
        assertEquals("2 minutes", formatReportingInterval(120, locale))
        assertEquals("1 hour", formatReportingInterval(3600, locale))
        assertEquals("2 hours", formatReportingInterval(7200, locale))
        assertEquals("1 day", formatReportingInterval(86400, locale))
        val mixed = formatReportingInterval(3661, locale)
        assertTrue(mixed.contains("1 hour"))
        assertTrue(mixed.contains("1 minute"))
        assertTrue(mixed.contains("1 second"))
    }

    @Test fun reportingIntervalEditingConvertsWithoutRoundingOrOverflow() {
        val seconds = ReportingIntervalUnit.SECONDS
        val minutes = ReportingIntervalUnit.MINUTES
        val hours = ReportingIntervalUnit.HOURS
        assertEquals(3600, reportingIntervalSeconds("1", hours))
        assertEquals(90, reportingIntervalSeconds("90", seconds))
        assertEquals("60", reportingIntervalValueInUnit("1", hours, minutes))
        assertEquals("1", reportingIntervalValueInUnit("60", minutes, hours))
        assertEquals("", reportingIntervalValueInUnit("90", seconds, minutes))
        assertEquals(999600, reportingIntervalSeconds("16660", minutes))
        assertNull(reportingIntervalSeconds("16667", minutes))
        assertNull(reportingIntervalSeconds("0", seconds))
        assertNull(reportingIntervalSeconds("", seconds))
        assertNull(reportingIntervalSeconds("99999999999999999999", hours))
        assertNull(reportingIntervalSeconds("1.5", hours))
    }

    @Test fun environmentalAlertLabelsHaveNoHelperAndRespectAvailability() {
        val app = RuntimeEnvironment.getApplication()
        var changes = 0
        val available = mutableStateOf(false)
        val low = mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    AlertPreferenceToggle(app.getString(R.string.low_atm_pressure_alert), "low", low.value,
                        available.value) { low.value = it; changes++ }
                    AlertPreferenceToggle(app.getString(R.string.high_atm_pressure_alert), "high", false,
                        available.value) { changes++ }
                    AlertPreferenceToggle(app.getString(R.string.immersion), "immersion", false,
                        available.value) { changes++ }
                }
            }
        }
        listOf("Low Pressure", "High Pressure", "Immersion").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("ON/OFF").assertDoesNotExist()
        compose.onNodeWithText("Service On/Off").assertDoesNotExist()
        compose.onNodeWithTag("low").assertIsNotEnabled()
        compose.runOnIdle { available.value = true }
        compose.onNodeWithTag("low").assertIsEnabled().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun immersionTogglesInEnvironmentalMenuWithoutNavigation() {
        val nav = mockk<NavController>(relaxed = true)
        val immersion = mutableStateOf(false)
        val environmental = mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                EnvironmentalAlertEntry("immersion_alerts", "Immersion", nav, environmental.value,
                    immersion.value) { immersion.value = it }
            }
        }
        compose.onNodeWithTag("settings_immersion_alerts").assertIsNotEnabled()
        compose.runOnIdle { environmental.value = true }
        compose.onNodeWithTag("settings_immersion_alerts").assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertTrue(immersion.value) }
        verify(exactly = 0) { nav.navigate(any<String>()) }
        compose.onNodeWithText("ON/OFF").assertDoesNotExist()
    }

    @Test fun callsignDeviceMenuLabelFitsOneLine() {
        val label = "Callsign and Device Prefs"
        compose.setContent {
            WearTAKCIVTheme {
                Column(Modifier.width(178.dp)) {
                    WearTAKTitleChip(
                        route = "callsign_and_device_preferences",
                        title = label,
                        navController = mockk(relaxed = true),
                        singleLineTitle = true,
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun callsignDevicePageTitleFitsOneLine() {
        val label = "Callsign and Device Prefs"
        compose.setContent {
            WearTAKPageWithBackArrow(
                title = label,
                columnContent = {},
                navController = mockk(relaxed = true),
                singleLineTitle = true,
            )
        }

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun developerPrefsMenuLabelFitsOneLine() {
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(178.dp)) {
                    WearTAKTitleChip(title = "Developer Prefs", route = "debug_tools",
                        navController = mockk(relaxed = true), singleLineTitle = true)
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Developer Prefs", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun alertPreferenceLabelsFitOneLineOnSmallWatch() = verifyAlertLabelsFit(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun alertPreferenceLabelsFitOneLineOnLargeWatch() = verifyAlertLabelsFit(227)

    private fun verifyAlertLabelsFit(width: Int) {
        compose.setContent {
            WearTAKCIVTheme {
                Column(Modifier.width((width - 14).dp).verticalScroll(rememberScrollState())) {
                    AlertPreferenceToggle("Alert Vibration", "vibration", true) {}
                    AlertPreferenceToggle("Battery Alerts", "battery", true) {}
                    SmsAlertControl(false, emptyList(), {}, {})
                    AlertGroupControl("Environment Alerts", "environmental_alerts", true, {}, {})
                    AlertGroupControl("Physiology Alerts", "physiological_alerts", true, {}, {})
                }
            }
        }
        for (label in listOf("Alert Vibration", "Battery Alerts", "Alert over SMS", "Environment Alerts", "Physiology Alerts")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(label, 1, layouts.single().lineCount)
            assertFalse(label, layouts.single().hasVisualOverflow)
        }
    }

    @Test fun alertGroupSwitchesAndDetailsAreIndependent() {
        val environment = mutableStateOf(false)
        val physiology = mutableStateOf(true)
        var opened = ""
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    AlertGroupControl("Environment Alerts", "environmental_alerts", environment.value,
                        { environment.value = it }, { opened = "environmental_alerts" })
                    AlertGroupControl("Physiology Alerts", "physiological_alerts", physiology.value,
                        { physiology.value = it }, { opened = "physiological_alerts" })
                }
            }
        }
        compose.onNodeWithText("Environment Alerts").performClick()
        compose.runOnIdle { assertEquals("environmental_alerts", opened); assertFalse(environment.value) }
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.runOnIdle { assertTrue(environment.value); assertTrue(physiology.value); assertEquals("environmental_alerts", opened) }
        compose.onNodeWithText("Physiology Alerts").performClick()
        compose.onAllNodes(isToggleable())[1].performClick()
        compose.runOnIdle { assertEquals("physiological_alerts", opened); assertTrue(environment.value); assertFalse(physiology.value) }
    }

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largeRoundPreservesIndependentTargets() = verifyAlertControls()

    private fun verifyAlertControls() {
        var enabled = false
        var navigation = 0
        compose.setContent {
            WearTAKCIVTheme { MetricAlertControls(enabled, { enabled = it }, { navigation++ }) }
        }
        compose.onNodeWithContentDescription("Change alert thresholds").assertIsDisplayed().performClick()
        compose.onNodeWithText("Change alert thresholds").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, navigation); assertFalse(enabled) }
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertEquals(1, navigation); assertTrue(enabled) }
    }

    @Test fun selectedMetricRowsKeepNameAndLiveValueInlineAndRemainRadioSelectable() {
        var selections = 0
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    TopMetricChoice("Heart Rate", "Disabled", true) { selections++ }
                    TopMetricChoice("Lat/Long", "No fix", false) { selections++ }
                }
            }
        }
        compose.onNodeWithText("Heart Rate Disabled").assertIsSelected()
        compose.onNodeWithText("Disabled").assertDoesNotExist()
        compose.onNodeWithText("Off-Wrist").assertDoesNotExist()
        compose.onNodeWithText("No fix").assertDoesNotExist()
        compose.onNodeWithText("Lat/Long No fix").performClick()
        compose.runOnIdle { assertEquals(1, selections) }
    }

    @Test fun fullPrecisionCoordinatesFitNarrowReadoutOnOneLine() {
        val values = listOf("-79.12345/-179.98765", "60XWU1234598765",
            "Lat/Long -79.12345/-179.98765", "MGRS 60XWU1234598765", "Exertion 45%",
            "Heart Rate Off-Wrist", "Skin Temp Disabled")
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    values.forEach { value ->
                        Box(Modifier.width(96.dp)) { FittedTopMetricText(value) }
                    }
                }
            }
        }
        values.forEach { value ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(value).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            assertFalse(layouts.single().didOverflowWidth)
            assertFalse(layouts.single().isLineEllipsized(0))
        }
    }

    @Test fun locationStatusIconOpensExistingReportingRatePageWithoutTogglingLocation() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent { WearTAKCIVTheme { ReportingRateLocationIcon(false, true) } }
        compose.onNodeWithContentDescription("Open Reporting").performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(WearTAKSettingsActivity::class.java.name, intent.component!!.className)
        assertEquals("reporting_strategy", settingsShortcutRoute(intent))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("physiological_alerts", settingsShortcutRoute(settingsShortcutIntent(app, "physiological_alerts")))
        assertEquals("environmental_alerts", settingsShortcutRoute(settingsShortcutIntent(app, "environmental_alerts")))
        assertEquals("alerting_preferences", settingsShortcutRoute(settingsShortcutIntent(app, "alerting_preferences")))
    }

    @Test fun reportingDisabledSlashesHomeLocationIconWithoutDisablingLocation() {
        var reportingEnabled by mutableStateOf(true)
        var locationEnabled by mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme { ReportingRateLocationIcon(locationEnabled, reportingEnabled) }
        }
        compose.onNodeWithTag("reporting_location_on", useUnmergedTree = true).assertExists()
        compose.runOnIdle { reportingEnabled = false }
        compose.onNodeWithTag("reporting_location_off", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Open Reporting")
            .assert(SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                "Reporting Strategy: Disabled",
            ))
        compose.runOnIdle { assertTrue(locationEnabled); reportingEnabled = true }
        compose.onNodeWithTag("reporting_location_on", useUnmergedTree = true).assertExists()
        compose.runOnIdle { locationEnabled = false }
        compose.onNodeWithTag("reporting_location_off", useUnmergedTree = true).assertExists()
    }

    @Test fun everyMetricAndAlertStateKeepsThePickerDestination() {
        val app = RuntimeEnvironment.getApplication()
        val selected = mutableStateOf(TopDisplayMetric.MGRS)
        val hasAlert = mutableStateOf(false)
        compose.setContent {
            val context = LocalContext.current
            HomeTopMetricCard(
                selected.value.name, "No fix", selected.value, R.drawable.heart_rate,
                Utils.AlertChipState.None, if (hasAlert.value) "Alert" else null,
                { context.startActivity(homeMetricIntent(context)) }
            )
        }
        for (metric in TopDisplayMetric.entries) {
            for (alert in listOf(false, true)) {
                compose.runOnIdle { selected.value = metric; hasAlert.value = alert }
                compose.onNode(hasClickAction()).performClick()
                val intent = shadowOf(app).nextStartedActivity
                assertEquals(PhysioAlertsActivity::class.java.name, intent.component!!.className)
                assertNull(settingsShortcutRoute(intent))
            }
        }
    }

    @Test fun mgrsCanReturnToHeartRateAndReachMonitoringControls() = verifyCoordinateEscape(TopDisplayMetric.MGRS)
    @Test fun latLongCanReturnToHeartRateAndReachMonitoringControls() = verifyCoordinateEscape(TopDisplayMetric.LAT_LONG)

    private fun verifyCoordinateEscape(initial: TopDisplayMetric) {
        val app = RuntimeEnvironment.getApplication()
        val selected = mutableStateOf(initial)
        val pickerOpen = mutableStateOf(false)
        var thresholds = 0
        var monitoringChanges = 0
        var alertChanges = 0
        compose.setContent {
            WearTAKCIVTheme {
                if (pickerOpen.value) {
                    Column {
                        MetricMonitoringControls(false, false, false,
                            { monitoringChanges++ }, { alertChanges++ }, {}, { thresholds++ }, {})
                        TopMetricChoice("Heart Rate", "Disabled", selected.value == TopDisplayMetric.HEART_RATE) {
                            selected.value = TopDisplayMetric.HEART_RATE
                        }
                    }
                } else {
                    HomeTopMetricCard(initial.name, "No fix", initial, R.drawable.heart_rate,
                        Utils.AlertChipState.None, null, {
                            assertEquals(PhysioAlertsActivity::class.java.name,
                                homeMetricIntent(app).component!!.className)
                            pickerOpen.value = true
                        })
                }
            }
        }
        compose.onNode(hasClickAction()).performClick()
        compose.onNodeWithText("Physiology Monitoring").assertIsDisplayed()
        compose.onNodeWithText("Physiology Alerts").assertIsDisplayed()
        compose.onNodeWithContentDescription("Change alert thresholds").performClick()
        compose.onNodeWithText("Heart Rate Disabled").performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(TopDisplayMetric.HEART_RATE, selected.value)
            assertEquals(1, thresholds)
            assertEquals(0, monitoringChanges)
            assertEquals(0, alertChanges)
        }
    }
}
