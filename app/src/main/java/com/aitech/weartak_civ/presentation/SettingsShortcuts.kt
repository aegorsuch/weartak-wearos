package com.aitech.weartak_civ.presentation

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavController
import androidx.wear.compose.material.Icon
import com.aitech.weartak_civ.R

private val settingsShortcutPages = setOf(
    "alerting_preferences", "environmental_alerts", "physiological_alerts", "reporting_strategy", "takwerx_market", "plugins"
)

private fun isHostedPluginMainUiRoute(route: String): Boolean {
    val encodedPluginId = route.takeIf { it.startsWith("plugin_main_ui/") }
        ?.removePrefix("plugin_main_ui/")
        ?: return false
    val pluginId = android.net.Uri.decode(encodedPluginId)
    return encodedPluginId.isNotBlank() &&
        '/' !in pluginId && '?' !in pluginId && '#' !in pluginId
}

internal fun settingsShortcutIntent(context: Context, route: String): Intent {
    require(route in settingsShortcutPages || isHostedPluginMainUiRoute(route))
    return Intent(context, WearTAKSettingsActivity::class.java)
        .putExtra(WearTAKSettingsActivity.EXTRA_OPEN_SETTINGS_PAGE, route)
}

internal fun settingsShortcutRoute(intent: Intent): String? =
    intent.getStringExtra(WearTAKSettingsActivity.EXTRA_OPEN_SETTINGS_PAGE)
        ?.takeIf { it in settingsShortcutPages || isHostedPluginMainUiRoute(it) }

internal fun openMarketUpdates(context: Context, onReviewed: () -> Unit) {
    context.startActivity(settingsShortcutIntent(context, "takwerx_market"))
    onReviewed()
}

internal fun homeMetricIntent(context: Context): Intent =
    Intent(context, PhysioAlertsActivity::class.java)

internal fun mainPreferenceEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "admin_preferences" to R.string.main_admin_prefs,
        "alerting_preferences" to R.string.main_alerting_prefs,
        "callsign_and_device_preferences" to R.string.main_callsign_device_prefs,
        "debug_tools" to R.string.main_dev_prefs,
        "network_preferences" to R.string.main_network_prefs,
        "tool_preferences" to R.string.main_tool_prefs,
    ))

internal fun alertPreferenceEntries(context: Context, page: String): List<Pair<String, String>> {
    val entries = when (page) {
        "alerting_preferences" -> listOf(
            "manual_alert_profiles" to R.string.manual_alert_list,
            "sms_alerts" to R.string.send_sms_over_alerts,
            "battery_alerts" to R.string.battery_alerts,
            "environmental_alerts" to R.string.environmental_alerts,
            "physiological_alerts" to R.string.physiological_alerts,
            "incoming_alert_vibration" to R.string.vibrate_incoming_alerts
        )
        "environmental_alerts" -> listOf(
            "atm_pressure_alerts" to R.string.atm_pressure_alerts,
            "immersion_alerts" to R.string.immersion
        )
        "physiological_alerts" -> listOf(
            "exertion_alerts" to R.string.exertion_alerts,
            "heart_rate_alerts" to R.string.heart_rate_alerts
        )
        else -> error("Unsupported alert preference page: $page")
    }
    val sorted = localizedPreferenceEntries(context, entries)
    return if (page == "alerting_preferences") {
        sorted.filter { it.first == "incoming_alert_vibration" } +
            sorted.filterNot { it.first == "incoming_alert_vibration" }
    } else sorted
}

@Composable
internal fun AlertPreferenceToggle(
    title: String, testTag: String, enabled: Boolean,
    available: Boolean = true, onToggle: (Boolean) -> Unit
) {
    WearTAKToggleChip(
        testTag = testTag,
        checkedLive = enabled,
        enabled = available,
        onCheckedChange = onToggle,
        title = title,
        description = "",
        singleLineTitle = true,
    )
}

@Composable
internal fun EnvironmentalAlertEntry(
    route: String,
    title: String,
    navController: NavController,
    environmentalEnabled: Boolean,
    immersionEnabled: Boolean,
    onImmersionToggle: (Boolean) -> Unit,
) {
    if (route == "immersion_alerts") {
        AlertPreferenceToggle(
            title = title,
            testTag = "settings_immersion_alerts",
            enabled = environmentalEnabled && immersionEnabled,
            available = environmentalEnabled,
            onToggle = onImmersionToggle,
        )
    } else {
        WearTAKTitleChip(route = route, title = title, navController = navController, singleLineTitle = true)
    }
}

@Composable
internal fun AlertGroupControl(
    title: String,
    route: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    WearTAKSplitToggleChip(
        title = title,
        label = null,
        checked = enabled,
        onCheckedChange = onToggle,
        onClick = onClick,
        modifier = Modifier.testTag("settings_open_$route"),
        singleLineTitle = true,
    )
}

private fun localizedPreferenceEntries(context: Context, entries: List<Pair<String, Int>>): List<Pair<String, String>> {
    val collator = java.text.Collator.getInstance(context.resources.configuration.locales[0])
    return entries.map { (route, label) -> route to context.getString(label) }
        .sortedWith { left, right -> collator.compare(left.second, right.second) }
}

internal fun reportingIntervalEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "while_alerting_reporting_interval_screen" to R.string.while_alerting_reporting_interval,
        "on_foot_reporting_interval_screen" to R.string.on_foot_reporting_interval,
        "stationary_reporting_interval_screen" to R.string.stationary_reporting_interval,
        "vehicle_reporting_interval_screen" to R.string.vehicle_reporting_interval,
    ))

internal fun gaitTrackingEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "uniform_waist_size" to R.string.uniform_waist_size_label,
        "stride_length" to R.string.stride_length_label,
        "uniform_pants_length" to R.string.uniform_pants_length_label,
        "loadout_weight" to R.string.loadout_weight_label,
    ))

internal fun userMetricsEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "medical_profile_batdok" to R.string.medical_profile_batdok,
        "gait_tracking" to R.string.gait_tracking,
    ))

internal fun medicalProfileEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "birth_year" to R.string.birth_year,
        "height" to R.string.height,
        "weight" to R.string.weight,
        "sex" to R.string.sex,
        "blood_type" to R.string.blood_type,
        "allergies" to R.string.allergies,
        "user_type" to R.string.user_type,
    ))

internal fun networkTransportEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "tak" to R.string.network_servers,
        "multicast" to R.string.tak_sa_multicast,
        "sitx" to R.string.sitx_tak,
    )).serversBeforeSitx { it.first } + ("companion" to context.getString(R.string.companion_app))

@Composable
internal fun WifiBatteryOptimizationChip(
    enabled: Boolean,
    allNetworks: Boolean,
    networkNames: List<String>,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    WearTAKSplitToggleChip(
        title = stringResource(R.string.save_battery_on_wifi),
        label = if (allNetworks) stringResource(R.string.wifi_battery_all)
            else networkNames.joinToString(", ").ifEmpty { stringResource(R.string.mopp_none) },
        checked = enabled,
        onCheckedChange = onCheckedChange,
        onClick = onClick,
        singleLineTitle = true,
        secondaryMaxLines = Int.MAX_VALUE,
    )
}

internal fun bloodhoundPreferenceEntries(context: Context): List<Pair<String, String>> =
    localizedPreferenceEntries(context, listOf(
        "bloodhound_proximity_radius" to R.string.bloodhound_proximity_radius,
        "bloodhound_proximity_vibration" to R.string.bloodhound_proximity_vibration,
        "bloodhound_proximity_intensity" to R.string.bloodhound_proximity_intensity,
    ))

@Composable
internal fun ReportingRateLocationIcon(
    locationEnabled: Boolean,
    reportingEnabled: Boolean,
    modifier: Modifier = Modifier,
    targetSize: Dp = 48.dp,
    iconSize: Dp = 20.dp,
) {
    val context = LocalContext.current
    val label = stringResource(R.string.open_reporting_rate)
    val reportingDisabled = "${stringResource(R.string.reporting_strategy_choice)}: ${stringResource(R.string.disabled)}"
    val slashed = !locationEnabled || !reportingEnabled
    Box(modifier.size(targetSize).semantics {
        if (!reportingEnabled) stateDescription = reportingDisabled
    }.clickable(onClickLabel = label, role = Role.Button) {
        context.startActivity(settingsShortcutIntent(context, "reporting_strategy"))
    }, contentAlignment = Alignment.Center) {
        Icon(painterResource(if (slashed) R.drawable.location_off else R.drawable.location_on),
            contentDescription = label,
            modifier = Modifier.size(iconSize).testTag(if (slashed) "reporting_location_off" else "reporting_location_on"),
            tint = if (locationEnabled) Color.White else Color.DarkGray)
    }
}
