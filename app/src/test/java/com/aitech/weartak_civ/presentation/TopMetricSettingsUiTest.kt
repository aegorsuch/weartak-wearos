package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.data.TopDisplayMetric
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

    @Test fun passivityAlertSplitChipTogglesAndOpensEditor() =
        verifyPassivityControl()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun passivityAlertFitsOneLineOnLargeRoundWatch() = verifyPassivityControl()

    private fun verifyPassivityControl() {
        val label = RuntimeEnvironment.getApplication().getString(R.string.passivity_alert)
        val enabled = mutableStateOf(false)
        lateinit var navigation: androidx.navigation.NavHostController
        compose.setContent {
            val navController = rememberNavController()
            navigation = navController
            WearTAKCIVTheme {
                NavHost(navController, startDestination = "physiological_alerts") {
                    composable("physiological_alerts") {
                        Box(Modifier.width(150.dp)) {
                            PassivityAlertToggle(enabled.value, { enabled.value = it }) {
                                navController.navigate("passivity_alert")
                            }
                        }
                    }
                    composable("passivity_alert") { }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().isLineEllipsized(0))
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            assertTrue(enabled.value)
            assertEquals("passivity_alert", navigation.currentDestination?.route)
        }
    }

    @Test fun adminLocksUseCompactSwitchesAndKeepIndependentStates() {
        val network = mutableStateOf(false)
        val updates = mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    AdminLockToggle("Network Lock", network.value, { network.value = it }, "network")
                    AdminLockToggle("Update Lock", updates.value, { updates.value = it }, "updates")
                }
            }
        }
        compose.onNodeWithTag("network").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("updates").assertIsOn().performClick().assertIsOff()
        val maxWidth = with(compose.density) { 25.dp.toPx() }
        assertTrue(compose.onNodeWithTag("network_switch", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.width <= maxWidth)
        assertTrue(compose.onNodeWithTag("updates_switch", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.width <= maxWidth)
        compose.runOnIdle { assertTrue(network.value); assertFalse(updates.value) }
    }

    @Test fun compactSplitToggleKeepsIndependentTouchTargets() {
        val checked = mutableStateOf(false)
        var opens = 0
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(168.dp)) {
                    WearTAKSplitToggleChip(
                        title = "Logging", label = null, checked = checked.value,
                        onCheckedChange = { checked.value = it }, onClick = { opens++ },
                    )
                }

            }
        }
        val toggle = compose.onNode(isToggleable())
        val minTouch = with(compose.density) { 48.dp.toPx() }
        val bounds = toggle.fetchSemanticsNode().touchBoundsInRoot
        assertTrue(bounds.width >= minTouch)
        assertTrue(bounds.height >= minTouch)
        toggle.performClick().assertIsOn()
        compose.onNodeWithText("Logging").performClick()
        compose.runOnIdle { assertTrue(checked.value); assertEquals(1, opens) }
    }

    @Test fun batteryAlertSplitChipTogglesAndOpensEditorIndependently() {
        val enabled = mutableStateOf(false)
        var opens = 0
        val label = RuntimeEnvironment.getApplication().getString(R.string.battery_alerts)
        compose.setContent {
            WearTAKCIVTheme {
                BatteryAlertControl(enabled.value, 50, 25, { enabled.value = it }, { opens++ })
            }
        }
        compose.onNodeWithText("50% / 25%").assertExists()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(0, opens) }
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle { assertTrue(enabled.value); assertEquals(1, opens) }
    }

    @Test fun missionNameFitsAndSubscriptionRemainsAccessible() {
        val checked = mutableStateOf(false)
        val enabled = mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(168.dp)) {
                    MissionSubscriptionChip("ODIN-TAKX-MISSION", checked.value, enabled.value) {
                        checked.value = it
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("ODIN-TAKX-MISSION")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().isLineEllipsized(0))
        compose.onNodeWithText("Not subscribed").assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Subscribed").assertDoesNotExist()
        compose.runOnIdle { enabled.value = false }
        compose.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test fun callsignAndPressureLabelsFitSmallWatch() {
        val labels = listOf("Callsign and Device Prefs", "Low Pressure Alert", "High Pressure Alert")
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    Box(Modifier.width(168.dp)) {
                        WearTAKTitleChip(title = labels[0], route = "callsign_and_device_preferences",
                            navController = rememberNavController(), fitTitle = true)
                    }
                    Box(Modifier.width(168.dp)) {
                        PressureAlertSettingsChip("low", labels[1], "950 hPa", true, true, {}, {})
                    }
                    Box(Modifier.width(168.dp)) {
                        PressureAlertSettingsChip("high", labels[2], "2000 hPa", true, true, {}, {})
                    }
                }
            }
        }
        labels.forEach { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(label, 1, layouts.single().lineCount)
            assertFalse(label, layouts.single().hasVisualOverflow)
        }
    }

    @Test fun alertGroupDetailsDoNotRepeatMasterToggle() {
        val page = mutableStateOf("environmental_alerts")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            WearTAKCIVTheme {
                AlertGroupDetailsPage(page.value, rememberNavController(), true, false, {}, false, {})
            }
        }
        compose.onNodeWithTag("settings_environmental_alerts").assertDoesNotExist()
        compose.onNodeWithTag("settings_immersion_alerts").assertExists()
        compose.runOnIdle { page.value = "physiological_alerts" }
        compose.onNodeWithTag("settings_physiological_alerts").assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.heart_rate_alerts)).assertExists()
    }

    @Test fun metricsAndReportingMenusSortLocalizedLabelsWithoutChangingRoutes() {
        val app = RuntimeEnvironment.getApplication()
        val menus = listOf(
            ::userMetricsEntries to mapOf(
                "medical_profile_batdok" to R.string.medical_profile_batdok,
                "gait_tracking" to R.string.gait_tracking,
            ),
            ::medicalProfileEntries to mapOf(
                "birth_year" to R.string.birth_year, "height" to R.string.height,
                "weight" to R.string.weight, "sex" to R.string.sex,
                "blood_type" to R.string.blood_type, "allergies" to R.string.allergies,
                "user_type" to R.string.user_type,
            ),
            ::gaitTrackingEntries to mapOf(
                "uniform_waist_size" to R.string.gait_uniform_waist_short,
                "stride_length" to R.string.gait_stride_short,
                "uniform_pants_length" to R.string.gait_uniform_pants_short,
                "loadout_weight" to R.string.gait_loadout_short,
            ),
            ::reportingIntervalEntries to mapOf(
                "while_alerting_reporting_interval_screen" to R.string.while_alerting_reporting_interval,
                "on_foot_reporting_interval_screen" to R.string.on_foot_reporting_interval,
                "stationary_reporting_interval_screen" to R.string.stationary_reporting_interval,
                "vehicle_reporting_interval_screen" to R.string.vehicle_reporting_interval,
            ),
            ::bloodhoundPreferenceEntries to mapOf(
                "bloodhound_proximity_radius" to R.string.bloodhound_radius_short,
                "bloodhound_proximity_intensity" to R.string.bloodhound_intensity_short,
            ),
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val collator = java.text.Collator.getInstance(locale)
            menus.forEach { (entries, expected) ->
                val result = entries(localized)
                assertEquals(expected.mapValues { localized.getString(it.value) }, result.toMap())
                assertTrue(result.zipWithNext().all { (a, b) -> collator.compare(a.second, b.second) <= 0 })
            }
        }
        assertEquals(listOf("loadout_weight", "stride_length", "uniform_pants_length", "uniform_waist_size"),
            gaitTrackingEntries(app).map { it.first })
        assertEquals(listOf("while_alerting_reporting_interval_screen", "on_foot_reporting_interval_screen",
            "vehicle_reporting_interval_screen", "stationary_reporting_interval_screen"),
            reportingIntervalEntries(app).map { it.first })
        assertEquals(listOf("bloodhound_proximity_intensity", "bloodhound_proximity_radius"),
            bloodhoundPreferenceEntries(app).map { it.first })
    }

    @Test fun wifiIntervalSwitchAndNetworkSettingsAreIndependent() {
        val enabled = mutableStateOf(false)
        val all = mutableStateOf(false)
        var opened = 0
        compose.setContent {
            WearTAKCIVTheme {
                WifiBatteryOptimizationChip(enabled.value, all.value, listOf("Office", "Field"),
                    { enabled.value = it }, { opened++ })
            }
        }
        compose.onNodeWithText("Office, Field").assertExists()
        compose.onNodeWithText("Wi-Fi Interval (Up to 6x)").performClick()
        compose.runOnIdle { assertEquals(1, opened); assertFalse(enabled.value) }
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertTrue(enabled.value); assertEquals(1, opened); all.value = true }
        compose.onNodeWithText("All").assertExists()
    }

    @Test fun loggingSwitchAndDetailsAreIndependent() {
        val enabled = mutableStateOf(false)
        var opened = 0
        compose.setContent {
            WearTAKCIVTheme {
                LoggingDeveloperSetting(enabled.value, false, false, false,
                    { enabled.value = it }, { opened++ })
            }
        }
        compose.onNodeWithText("Logging").performClick()
        compose.runOnIdle { assertEquals(1, opened); assertFalse(enabled.value) }
        compose.onNode(isToggleable()).performClick()
        compose.runOnIdle { assertEquals(1, opened); assertTrue(enabled.value) }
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
        assertEquals(associations.map { it.first }, mainPreferenceEntries(app).map { it.first })
    }

    @Test fun alertMenusSortLocalizedLabelsWithoutChangingEntryAssociations() {
        val app = RuntimeEnvironment.getApplication()
        val expected = mapOf(
            "alerting_preferences" to listOf(
                "manual_alert_profiles" to R.string.manual_alert_list,
                "sms_alerts" to R.string.send_sms_over_alerts,
                "battery_alerts" to R.string.battery_alerts,
                "environmental_alerts" to R.string.environment_alerts_short,
                "physiological_alerts" to R.string.physiology_alerts_short,
                "incoming_alert_vibration" to R.string.alert_vibration_short),
            "environmental_alerts" to listOf(
                "high_pressure_threshold" to R.string.high_atm_pressure_alert,
                "low_pressure_threshold" to R.string.low_atm_pressure_alert,
                "immersion_alerts" to R.string.immersion_short),
            "physiological_alerts" to listOf(
                "exertion_alerts" to R.string.exertion_alerts,
                "heart_rate_alerts" to R.string.heart_rate_alerts,
                "passivity_alert" to R.string.passivity_alert)
        )
        for (locale in listOf(java.util.Locale.US, java.util.Locale.GERMAN, java.util.Locale.FRENCH)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
            val localized = app.createConfigurationContext(config)
            val collator = java.text.Collator.getInstance(locale)
            expected.forEach { (page, associations) ->
                val result = alertPreferenceEntries(localized, page)
                assertEquals(associations.associate { it.first to localized.getString(it.second) }, result.toMap())
                val sorted = if (page == "alerting_preferences") {
                    assertEquals("incoming_alert_vibration", result.first().first)
                    result.drop(1)
                } else result
                assertTrue(sorted.zipWithNext().all { (a, b) -> collator.compare(a.second, b.second) <= 0 })
            }
        }
        assertEquals(listOf("incoming_alert_vibration", "manual_alert_profiles", "sms_alerts", "battery_alerts", "environmental_alerts", "physiological_alerts"),
            alertPreferenceEntries(app, "alerting_preferences").map { it.first })
        assertEquals(listOf("exertion_alerts", "heart_rate_alerts", "passivity_alert"),
            alertPreferenceEntries(app, "physiological_alerts").map { it.first })
    }

    @Test fun alertGroupSwitchesAndDetailsAreIndependent() {
        val environment = mutableStateOf(false)
        val physiology = mutableStateOf(true)
        var opened = ""
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    SettingsGroupControl("Environment Alerts", "environmental_alerts", environment.value,
                        { environment.value = it }, { opened = "environmental_alerts" })
                    SettingsGroupControl("Physiology Alerts", "physiological_alerts", physiology.value,
                        { physiology.value = it }, { opened = "physiological_alerts" })
                }
            }
        }
        compose.onNodeWithText("Environment Alerts").performClick()
        compose.runOnIdle { assertEquals("environmental_alerts", opened); assertFalse(environment.value) }
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.runOnIdle { assertTrue(environment.value); assertTrue(physiology.value) }
        compose.onNodeWithText("Physiology Alerts").performClick()
        compose.onAllNodes(isToggleable())[1].performClick()
        compose.runOnIdle {
            assertEquals("physiological_alerts", opened)
            assertTrue(environment.value)
            assertFalse(physiology.value)
        }
    }

    @Test fun bloodhoundVibrationAndSettingsUseSeparateTargets() {
        val enabled = mutableStateOf(false)
        var opens = 0
        compose.setContent {
            WearTAKCIVTheme {
                SettingsGroupControl("Bloodhound Compass", "bloodhound_compass", enabled.value,
                    { enabled.value = it }, { opens++ }, "Bloodhound Vibration")
            }
        }
        compose.onNodeWithText("Bloodhound Compass").performClick()
        compose.runOnIdle { assertEquals(1, opens); assertFalse(enabled.value) }
        compose.onNodeWithContentDescription("Bloodhound Vibration", useUnmergedTree = true).assertExists()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(1, opens); assertTrue(enabled.value) }
        assertEquals(setOf("bloodhound_proximity_intensity", "bloodhound_proximity_radius"),
            bloodhoundPreferenceEntries(RuntimeEnvironment.getApplication()).map { it.first }.toSet())
    }

    @Test fun settingsToggleFitsOneLineAndKeepsFullTouchTarget() {
        val enabled = mutableStateOf(false)
        compose.setContent {
            WearTAKCIVTheme {
                Box(Modifier.width(168.dp)) {
                    WearTAKToggleChip(enabled.value, { enabled.value = it },
                        title = "Bloodhound Vibration", testTag = "compact_toggle", compactSwitch = true)
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Bloodhound Vibration")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().didOverflowHeight)
        val maxSwitchWidth = with(compose.density) { 25.dp.toPx() }
        assertTrue(compose.onNodeWithTag("compact_toggle_switch", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.width <= maxSwitchWidth)
        val minTouchHeight = with(compose.density) { 48.dp.toPx() }
        assertTrue(compose.onNodeWithTag("compact_toggle")
            .fetchSemanticsNode().touchBoundsInRoot.height >= minTouchHeight)
        compose.onNodeWithTag("compact_toggle").performClick().assertIsOn()
        compose.runOnIdle { assertTrue(enabled.value) }
    }

    @Test fun immersionSwitchRespectsEnvironmentalMasterSetting() {
        val environment = mutableStateOf(false)
        val immersion = mutableStateOf(true)
        compose.setContent {
            WearTAKCIVTheme {
                EnvironmentalAlertEntry("immersion_alerts", "Immersion", rememberNavController(),
                    environment.value, immersion.value, { immersion.value = it })
            }
        }
        compose.onNodeWithTag("settings_immersion_alerts").assertIsNotEnabled().assertIsOff()
        compose.runOnIdle { environment.value = true }
        compose.onNodeWithTag("settings_immersion_alerts").assertIsEnabled().assertIsOn().performClick()
        compose.runOnIdle { assertFalse(immersion.value); assertTrue(environment.value) }
    }

    @Test fun callsignDeviceHeaderFitsSmallWatchOnOneLine() {
        val title = RuntimeEnvironment.getApplication().getString(R.string.main_callsign_device_prefs)
        compose.setContent {
            WearTAKCIVTheme {
                WearTAKPageWithBackArrow(title, {}, rememberNavController(), singleLineTitle = true)
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        assertFalse(layouts.single().isLineEllipsized(0))
    }

    @Test fun alertThresholdNavigationAndSwitchAreIndependentEvenWhenOff() = verifyAlertControls()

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
        compose.setContent { WearTAKCIVTheme { ReportingRateLocationIcon(false) } }
        compose.onNodeWithContentDescription("Open Reporting").performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(WearTAKSettingsActivity::class.java.name, intent.component!!.className)
        assertEquals("reporting_strategy", settingsShortcutRoute(intent))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("physiological_alerts", settingsShortcutRoute(settingsShortcutIntent(app, "physiological_alerts")))
        assertEquals("environmental_alerts", settingsShortcutRoute(settingsShortcutIntent(app, "environmental_alerts")))
        assertEquals("alerting_preferences", settingsShortcutRoute(settingsShortcutIntent(app, "alerting_preferences")))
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
        compose.onNodeWithText("Physiological Monitoring").assertIsDisplayed()
        compose.onNodeWithText("Physiological Alerts").assertIsDisplayed()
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
