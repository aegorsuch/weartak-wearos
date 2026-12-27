package com.aitech.weartak_civ.presentation

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.MoppStatus
import com.aitech.weartak_civ.data.model.TakMissionStatus
import com.aitech.weartak_civ.data.model.TakServerMissions
import com.aitech.weartak_civ.integration.plugin.HandlerExertion
import com.aitech.weartak_civ.integration.plugin.CRM_PLUGIN_PACKAGE
import com.aitech.weartak_civ.integration.plugin.CrmPluginPolicy
import com.aitech.weartak_civ.integration.plugin.MoppPluginAvailability
import com.aitech.weartak_civ.integration.plugin.PluginDetectionEventBridge
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.integration.plugin.TrustedCommunityPlugin
import com.aitech.weartak_civ.integration.plugin.OpenVpnPluginIdentity
import com.aitech.weartak_civ.integration.plugin.AudioDetectorPluginPolicy
import com.weartak.plugin.sdk.openvpn.v1.OpenVpnHostContract

internal enum class BuiltInPlugin(@DrawableRes val brandIconRes: Int? = null) {
    COMMANDS(R.drawable.ic_commands_megaphone),
    COMPANION(R.drawable.weartak_companion_plugin),
    DART(R.drawable.ic_integration_certus),
    DATA_SYNC(R.drawable.ic_data_sync),
    DITTO(R.drawable.ic_integration_ditto),
    EVERYWHERE_COMMS(R.drawable.ic_integration_everywhere),
    FALCON(R.drawable.ic_integration_certus),
    OPENVPN,
    SENSOR_MANAGER(R.drawable.ic_sensor_manager),
    SOMEWEAR_LABS(R.drawable.ic_integration_somewear);

    val locksDuringPhoneManagement: Boolean
        get() = when (this) {
            DATA_SYNC, DITTO, EVERYWHERE_COMMS, SOMEWEAR_LABS -> true
            else -> false
        }
}

internal fun builtInMenuTitle(title: String, hostPackage: String): String =
    if (hostPackage == "com.weartak.wearos.dev" && !title.endsWith(" Dev", ignoreCase = true)) {
        "$title Dev"
    } else {
        title
    }

@Composable
internal fun BuiltInPluginToggleChip(
    kind: BuiltInPlugin,
    phoneManagedSettings: Boolean,
    title: String,
    label: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    val bonded = phoneManagedSettings && kind.locksDuringPhoneManagement
    WearTAKSplitToggleChip(
        modifier = Modifier.testTag("settings_plugin_${kind.name.lowercase(java.util.Locale.ROOT)}"),
        appIcon = { BuiltInPluginBrandIcon(kind) },
        title = title,
        fitOrWrapTitle = true,
        label = when {
            !checked && kind == BuiltInPlugin.DATA_SYNC -> null
            bonded -> stringResource(R.string.network_control_bonded)
            else -> label
        },
        checked = checked,
        onCheckedChange = onCheckedChange,
        onClick = onClick,
        enabled = !bonded
    )
}

internal fun knownSubscribedCount(servers: List<TakServerMissions>): Int? {
    if (servers.isEmpty() || servers.any { it.status !in setOf(TakMissionStatus.READY, TakMissionStatus.EMPTY) }) {
        return null
    }
    return servers.sumOf { server -> server.missions.count { it.subscribed } }
}

@Composable
internal fun DataSyncPluginChip(
    servers: List<TakServerMissions>,
    configuredServerIds: Set<String?>,
    phoneManagedSettings: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    title: String? = null,
) {
    val configuredServers = servers.filter { it.serverId in configuredServerIds }
    val count = if (configuredServerIds.isNotEmpty() &&
        configuredServers.map { it.serverId }.toSet() == configuredServerIds
    ) knownSubscribedCount(configuredServers) else null
    val label = when {
        !enabled -> null
        count == null -> null
        else -> pluralStringResource(R.plurals.data_sync_mission_count, count, count)
    }
    BuiltInPluginToggleChip(
        kind = BuiltInPlugin.DATA_SYNC,
        phoneManagedSettings = phoneManagedSettings,
        title = title ?: stringResource(R.string.data_sync),
        label = label,
        checked = enabled,
        onCheckedChange = onCheckedChange,
        onClick = onClick,
    )
}

@Composable
internal fun dataSyncServerHeading(server: TakServerMissions): String {
    val count = knownSubscribedCount(listOf(server))
    return if (count == null) server.serverName else
        stringResource(R.string.data_sync_server_subscribed_count, server.serverName, count)
}

@Composable
internal fun AudioDetectorPluginChip(
    kind: BuiltInPlugin,
    title: String,
    phoneManagedSettings: Boolean,
    checked: Boolean,
    installed: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onDetails: () -> Unit,
    onUninstall: () -> Unit,
    onInfo: () -> Unit,
) {
    val chip: @Composable () -> Unit = {
        BuiltInPluginToggleChip(
            kind = kind,
            phoneManagedSettings = phoneManagedSettings,
            title = title,
            label = stringResource(R.string.unfunded_request),
            checked = checked,
            onCheckedChange = onCheckedChange,
            onClick = onDetails,
        )
    }
    if (installed) {
        WearTAKSwipeToRevealChip(
            onPrimaryActionClick = onUninstall,
            onSecondaryActionClick = onInfo,
            chipType = { chip() },
            testTag = "settings_plugin_${kind.name.lowercase(java.util.Locale.ROOT)}_management",
        )
    } else {
        chip()
    }
}

internal sealed interface PluginMenuEntry {
    val key: String
    val title: String

    data class BuiltIn(val kind: BuiltInPlugin, override val title: String) : PluginMenuEntry {
        override val key = "builtin:${kind.name}"
    }

    data class Market(override val title: String) : PluginMenuEntry {
        override val key = "market"
    }

    data class Installed(val plugin: PluginUI) : PluginMenuEntry {
        override val key = "installed:${plugin.pluginId}"
        override val title = when (plugin.packageName) {
            HandlerExertion.PACKAGE -> "Handler"
            HandlerExertion.DEV_PACKAGE -> "Handler Dev"
            CRM_PLUGIN_PACKAGE -> "CRM"
            CrmPluginPolicy.DEV_PACKAGE -> "CRM Dev"
            else -> plugin.title
        }
    }
}

internal fun List<PluginMenuEntry>.alphabetizedPluginEntries(): List<PluginMenuEntry> =
    sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

internal fun List<PluginMenuEntry>.withoutSomewearPlaceholder(): List<PluginMenuEntry> =
    filterNot { it is PluginMenuEntry.BuiltIn && it.kind == BuiltInPlugin.SOMEWEAR_LABS }

internal fun List<PluginUI>.forPluginMenu(hostPackage: String): List<PluginUI> = filter { plugin ->
    val wearTakPlugin = plugin.packageName.startsWith("com.weartak.plugin.") ||
        plugin.packageName == OpenVpnHostContract.PLUGIN_PACKAGE ||
        plugin.packageName == "${OpenVpnHostContract.PLUGIN_PACKAGE}.dev"
    plugin.loadingStatus != PluginLoadingStatus.NOT_INSTALLED &&
        (!wearTakPlugin || when (hostPackage) {
            "com.weartak.wearos.dev" -> plugin.packageName.endsWith(".dev")
            "com.weartak.wearos" -> !plugin.packageName.endsWith(".dev")
            else -> true
        })
}

internal fun List<PluginMenuEntry>.withoutUninstalledPlaceholders(
    plugins: List<PluginUI>,
    hostPackage: String = "com.weartak.wearos",
): List<PluginMenuEntry> =
    filter { entry ->
        if (entry !is PluginMenuEntry.BuiltIn) return@filter true
        when (entry.kind) {
            BuiltInPlugin.DART -> plugins.any {
                it.packageName == AudioDetectorPluginPolicy.selectedPackage(hostPackage, PluginDetectionEventBridge.DART_PACKAGE)
            }
            BuiltInPlugin.FALCON -> plugins.any {
                it.packageName == AudioDetectorPluginPolicy.selectedPackage(hostPackage, PluginDetectionEventBridge.FALCON_PACKAGE)
            }
            BuiltInPlugin.OPENVPN -> plugins.any {
                it.packageName == OpenVpnPluginIdentity.packageForHost(hostPackage)
            }
            BuiltInPlugin.EVERYWHERE_COMMS, BuiltInPlugin.SENSOR_MANAGER -> false
            else -> true
        }
    }

internal fun List<PluginUI>.installedPluginMenuEntries(
    hostPackage: String = "com.weartak.wearos",
): List<PluginMenuEntry> =
    filterNot {
        it.packageName == AudioDetectorPluginPolicy.selectedPackage(hostPackage, PluginDetectionEventBridge.DART_PACKAGE) ||
            it.packageName == AudioDetectorPluginPolicy.selectedPackage(hostPackage, PluginDetectionEventBridge.FALCON_PACKAGE) ||
            it.packageName == OpenVpnPluginIdentity.packageForHost(hostPackage)
    }
        .map { PluginMenuEntry.Installed(it) }

internal fun PluginUI.menuLabel(moppStatus: MoppStatus?, noneLabel: String): String? =
    if (packageName == MoppPluginAvailability.PACKAGE && moppStatus != null) {
        if (moppStatus == MoppStatus.NONE) noneLabel else "MOPP${moppStatus.key}"
    } else {
        menuLabel
    }

internal fun PluginUI.dittoMenuLabel(dittoSubtitle: String?, fallback: String?): String? =
    if (packageName == TrustedCommunityPlugin.PACKAGE && isLoaded) dittoSubtitle ?: fallback else fallback

internal const val HOSTED_PLUGIN_MAIN_UI_ROUTE_PATTERN = "plugin_main_ui/{pluginId}"

internal fun hostedPluginMainUiRoute(pluginId: String): String =
    "plugin_main_ui/${android.net.Uri.encode(pluginId)}"
