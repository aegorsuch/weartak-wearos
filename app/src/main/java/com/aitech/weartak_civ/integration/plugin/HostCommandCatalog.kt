package com.aitech.weartak_civ.integration.plugin

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.CAT_MANUAL_ALERT
import com.aitech.weartak_civ.DESC_SOS_ALERT
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.command.SensitiveEnrollment
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.ManualAlertProfile
import com.aitech.weartak_civ.data.RouteFollow
import com.aitech.weartak_civ.data.SavedCustomAlerts
import com.aitech.weartak_civ.data.model.TakRoutePoint
import com.aitech.weartak_civ.presentation.HomeShortcut
import com.aitech.weartak_civ.presentation.MainActivity
import com.aitech.weartak_civ.presentation.MapActivity
import com.aitech.weartak_civ.presentation.MapVoiceActions
import com.aitech.weartak_civ.presentation.formatHomeShortcutTime
import com.aitech.weartak_civ.presentation.homeShortcutIntent
import com.aitech.weartak_civ.presentation.hostedPluginMainUiRoute
import com.aitech.weartak_civ.presentation.requestBloodhoundComplicationUpdate
import com.aitech.weartak_civ.presentation.settingsShortcutIntent
import com.aitech.weartak_civ.service.AdbProfile
import com.aitech.weartak_civ.service.BloodhoundService
import com.aitech.weartak_civ.service.LicenseManager
import com.weartak.plugin.sdk.aidl.IWearTakPlugin
import com.weartak.plugin.sdk.validation.PluginStringPolicy
import androidx.core.content.ContextCompat
import android.util.Log
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal sealed interface HostCommandId {
    data class BuiltIn(val key: String) : HostCommandId
    data class PluginAction(val pluginId: String, val cardId: String) : HostCommandId
    data class PluginOpen(val packageName: String) : HostCommandId
}

internal data class HostCommand(
    val id: HostCommandId,
    val label: String,
    val readOnly: Boolean,
    val enabled: Boolean = true,
    val confirmationRequired: Boolean = false,
    val arguments: List<HostCommandArgument> = emptyList(),
    val actionSnapshot: HostedPluginActionSnapshot? = null,
    val connection: IWearTakPlugin? = null,
    val markerSnapshot: DataRepository.DroppedMarker? = null,
    val manualAlerts: ManualAlertSnapshot? = null,
    val manualAlert: ManualAlertChoice? = null,
)

internal data class ManualAlertChoice(val label: String, val code: String?)
internal data class ManualAlertSnapshot(
    val profile: ManualAlertProfile,
    val selectedCodes: Set<String>,
    val choices: List<ManualAlertChoice>,
) {
    fun resolve(input: String): ManualAlertChoice? {
        val normalized = SavedCustomAlerts.normalize(input) ?: return null
        return choices.singleOrNull {
            it.label.equals(normalized, ignoreCase = true) || it.code?.equals(normalized, ignoreCase = true) == true
        }
    }
}

internal data class HostCommandArgument(val name: String, val label: String)

internal data class HostCommandCatalogResult(
    val commands: List<HostCommand>,
    val unavailablePlugins: Map<String, String>,
)

internal sealed interface HostCommandResult {
    data object Completed : HostCommandResult
    data class TextValue(val value: String) : HostCommandResult
    data class IntegerValue(val value: Int) : HostCommandResult
    data class Unavailable(val reason: String) : HostCommandResult
    data object Cancelled : HostCommandResult
    data object OutcomeUnknown : HostCommandResult
}

/** Implemented by host UI, never by the requesting plugin. */
internal fun interface HostCommandConfirmation {
    suspend fun confirm(pluginName: String, cardTitle: String, actionLabel: String): Boolean
}

/**
 * SDK-independent command adapter. Call catalog and dispatch off the main thread: plugin calls
 * cross process boundaries. Confirmation must be provided by the host, not by an IPC request.
 */
internal class HostCommandCatalog(
    private val app: WearTakApplication,
    private val coordinator: PluginSettingsCoordinator,
    private val confirmation: HostCommandConfirmation,
    private val eligible: () -> Boolean = { true },
) {
    private val navigation = listOf(
        HomeShortcut.MAP, HomeShortcut.CHAT, HomeShortcut.ALERTS, HomeShortcut.MARKER,
        HomeShortcut.BLOODHOUND, HomeShortcut.SETTINGS, HomeShortcut.PLUGINS,
    ).associateBy { it.key }

    suspend fun catalog(includePluginActions: Boolean = true): HostCommandCatalogResult = withContext(Dispatchers.IO) {
        val manualAlerts = try {
            loadManualAlerts()
        } catch (_: IOException) {
            Log.w("HostVoiceCommand", "Unable to load alert options")
            return@withContext HostCommandCatalogResult(emptyList(), mapOf("host_alerts" to "Alert options unavailable"))
        } catch (_: IllegalStateException) {
            Log.w("HostVoiceCommand", "Unable to load alert options")
            return@withContext HostCommandCatalogResult(emptyList(), mapOf("host_alerts" to "Alert options unavailable"))
        }
        val commands = navigation.values.map {
            val label = if (it == HomeShortcut.MAP) R.string.host_command_open_map else it.title
            HostCommand(HostCommandId.BuiltIn("open.${it.key}"), app.getString(label), false)
        }.toMutableList()
        commands += listOf(
            HostCommand(HostCommandId.BuiltIn("query.callsign"), app.getString(R.string.callsign), true),
            HostCommand(HostCommandId.BuiltIn("query.team"), app.getString(R.string.team), true),
            HostCommand(HostCommandId.BuiltIn("query.role"), app.getString(R.string.role), true),
            HostCommand(HostCommandId.BuiltIn("query.battery"), app.getString(R.string.host_command_battery), true),
            HostCommand(HostCommandId.BuiltIn("query.time_local"),
                app.getString(R.string.home_shortcut_time_local), true),
            HostCommand(HostCommandId.BuiltIn("query.time_utc"),
                app.getString(R.string.home_shortcut_time_utc), true),
            HostCommand(HostCommandId.BuiltIn("query.route_point"),
                app.getString(R.string.host_command_route_current_point), true),
            HostCommand(HostCommandId.BuiltIn("query.route_point_count"),
                app.getString(R.string.host_command_route_point_count), true),
            HostCommand(HostCommandId.BuiltIn("marker.drop_friendly_at_location"),
                app.getString(R.string.host_command_drop_friendly), false),
            HostCommand(HostCommandId.BuiltIn("marker.drop_at_location"),
                app.getString(R.string.host_command_drop_marker), false,
                arguments = listOf(
                    HostCommandArgument("type", app.getString(R.string.host_command_type)),
                    HostCommandArgument("title", app.getString(R.string.host_command_title)),
                )),
            HostCommand(HostCommandId.BuiltIn("chat.send"), app.getString(R.string.host_command_send_chat),
                false, arguments = listOf(
                    HostCommandArgument("room_id", app.getString(R.string.host_command_room_id)),
                    HostCommandArgument("message", app.getString(R.string.host_command_message)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.change_title"), app.getString(R.string.host_command_marker_title),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                    HostCommandArgument("title", app.getString(R.string.host_command_title)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.delete"), app.getString(R.string.host_command_marker_delete),
                false, confirmationRequired = true, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.clear_last"), app.getString(R.string.host_command_clear_last_point),
                false, confirmationRequired = true),
            HostCommand(HostCommandId.BuiltIn("marker.clear_by_title"), app.getString(R.string.host_command_clear_point_by_title),
                false, confirmationRequired = true, arguments = listOf(
                    HostCommandArgument("title", app.getString(R.string.host_command_title)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.target"), app.getString(R.string.host_command_marker_target),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("bloodhound.start_marker"), app.getString(R.string.host_command_bloodhound_start),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("bloodhound.stop_marker"), app.getString(R.string.host_command_bloodhound_stop),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("map.clear"), app.getString(R.string.host_command_clear_map),
                false, confirmationRequired = true),
            HostCommand(HostCommandId.BuiltIn("alerts.send_sos"), app.getString(R.string.host_command_send_sos),
                false, confirmationRequired = true),
            HostCommand(HostCommandId.BuiltIn("alerts.sos"), app.getString(R.string.host_command_sos),
                false, confirmationRequired = true),
            HostCommand(HostCommandId.BuiltIn("alerts.sos_gate_runner"), app.getString(R.string.host_command_sos_gate_runner),
                false, confirmationRequired = true),
            HostCommand(HostCommandId.BuiltIn("alerts.start_manual"), app.getString(R.string.host_command_start_manual),
                false, confirmationRequired = true, arguments = listOf(
                    HostCommandArgument("type", app.getString(R.string.host_command_type)),
                ), manualAlerts = manualAlerts),
            HostCommand(HostCommandId.BuiltIn("alerts.cancel"), app.getString(R.string.host_command_cancel_alert),
                false, confirmationRequired = true, arguments = listOf(
                    HostCommandArgument("alert_id", app.getString(R.string.host_command_alert_id)),
                    HostCommandArgument("activation_id", app.getString(R.string.host_command_activation_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("chat.send_preset"), app.getString(R.string.host_command_send_preset),
                false, arguments = listOf(
                    HostCommandArgument("room_id", app.getString(R.string.host_command_room_id)),
                    HostCommandArgument("preset", app.getString(R.string.host_command_preset)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.change_remark"), app.getString(R.string.host_command_marker_remark),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                    HostCommandArgument("remark", app.getString(R.string.host_command_remark)),
                )),
            HostCommand(HostCommandId.BuiltIn("marker.change_type"), app.getString(R.string.host_command_marker_type),
                false, arguments = listOf(
                    HostCommandArgument("marker_id", app.getString(R.string.host_command_marker_id)),
                    HostCommandArgument("type", app.getString(R.string.host_command_type)),
                )),
            HostCommand(HostCommandId.BuiltIn("route.start"), app.getString(R.string.host_command_route_start),
                false, arguments = listOf(
                    HostCommandArgument("server_id", app.getString(R.string.host_command_server_id)),
                    HostCommandArgument("route_id", app.getString(R.string.host_command_route_id)),
                    HostCommandArgument("mode", app.getString(R.string.host_command_route_mode)),
                )),
            HostCommand(HostCommandId.BuiltIn("route.stop"), app.getString(R.string.host_command_route_stop),
                false, arguments = listOf(
                    HostCommandArgument("session_id", app.getString(R.string.host_command_session_id)),
                )),
            HostCommand(HostCommandId.BuiltIn("query.route_session"), app.getString(R.string.host_command_session_id), true),
        )
        manualAlerts.choices.filter { manualAlerts.resolve(it.label) == it }.forEach { option ->
            val key = option.code?.let { "alerts.start_manual.${it.lowercase(Locale.ROOT)}" }
                ?: "alerts.start_saved.${digestAlertLabel(option.label)}"
            commands += HostCommand(
                HostCommandId.BuiltIn(key),
                app.getString(R.string.host_command_start_manual_type, option.label),
                false, confirmationRequired = true,
                manualAlerts = manualAlerts, manualAlert = option,
            )
        }
        listOf("callsign", "team", "role").forEach { key ->
            commands += HostCommand(HostCommandId.BuiltIn("settings.$key"),
                app.getString(R.string.host_command_set_setting, key), false,
                arguments = listOf(HostCommandArgument("value", app.getString(R.string.host_command_value))))
        }
        listOf("zoom_in", "zoom_out", "center", "pitch").forEach { action ->
            val label = when (action) {
                "zoom_in" -> R.string.host_command_zoom_in
                "zoom_out" -> R.string.host_command_zoom_out
                "center" -> R.string.host_command_center
                else -> R.string.host_command_pitch
            }
            commands += HostCommand(HostCommandId.BuiltIn("map.$action"), app.getString(label), false)
        }
        listOf("layer", "team", "role", "leo_role", "channel").forEach { kind ->
            val name = if (kind == "leo_role") "role" else kind
            val arguments = if (kind == "channel") listOf(
                HostCommandArgument("server_id", app.getString(R.string.host_command_server_id)),
                HostCommandArgument("channel", app.getString(R.string.host_command_channel)),
                HostCommandArgument("enabled", app.getString(R.string.host_command_enabled)),
            ) else listOf(
                HostCommandArgument(name, app.getString(R.string.host_command_value)),
                HostCommandArgument("visible", app.getString(R.string.host_command_visible)),
            )
            commands += HostCommand(HostCommandId.BuiltIn("map.$kind.set"),
                app.getString(R.string.host_command_map_filter, kind), false,
                arguments = arguments)
        }
        val plugins = app.pluginRepository.plugins.value
        plugins.sortedBy { it.packageName }.forEach { plugin ->
            val connection = coordinator.connectionToken(plugin.packageName)
            if (connection != null && isOpenablePlugin(plugin.packageName, connection)) {
                commands += HostCommand(
                    HostCommandId.PluginOpen(plugin.packageName),
                    PluginStringPolicy.truncateUtf8(
                        app.getString(R.string.host_command_open_plugin, plugin.title), 256,
                    ),
                    readOnly = false,
                    connection = connection,
                )
            }
        }
        val unavailable = mutableMapOf<String, String>()
        if (includePluginActions) coordinator.pluginConnections.value.keys.sorted().forEach { pluginId ->
            val connection = coordinator.connectionToken(pluginId)
            when (val result = coordinator.getHostedMainUi(pluginId)) {
                is HostedPluginMainUiResult.Ready -> result.cards.forEach { card ->
                    card.action?.let { action ->
                        commands += HostCommand(
                            HostCommandId.PluginAction(pluginId, card.cardId),
                            "${pluginName(pluginId)}: ${card.title} - ${action.actionLabel}",
                            readOnly = false,
                            enabled = action.enabled,
                            confirmationRequired = true,
                            actionSnapshot = card.actionSnapshot(),
                            connection = connection,
                        )
                    }
                }
                is HostedPluginMainUiResult.Failed -> unavailable[pluginId] = result.message
                HostedPluginMainUiResult.NotConnected -> unavailable[pluginId] = "Plugin disconnected"
                HostedPluginMainUiResult.Unsupported -> Unit
            }
        }
        HostCommandCatalogResult(commands, unavailable)
    }

    suspend fun dispatch(id: HostCommandId): HostCommandResult = withContext(Dispatchers.IO) {
        when (id) {
            is HostCommandId.BuiltIn -> dispatchBuiltIn(id.key)
            is HostCommandId.PluginAction -> dispatchPlugin(id)
            is HostCommandId.PluginOpen -> HostCommandResult.Unavailable("Plugin snapshot required")
        }
    }

    internal suspend fun dispatchPluginOpen(command: HostCommand): HostCommandResult = withContext(Dispatchers.IO) {
        val id = command.id as? HostCommandId.PluginOpen
            ?: return@withContext HostCommandResult.Unavailable("Invalid plugin command")
        val connection = command.connection
            ?: return@withContext HostCommandResult.Unavailable("Plugin disconnected")
        if (!eligible() || !LicenseManager.isLicenseValid() || !isOpenablePlugin(id.packageName, connection))
            return@withContext HostCommandResult.Unavailable("Plugin unavailable")
        val hosted = coordinator.supportsHostedMainUi(id.packageName)
        if (!eligible() || !LicenseManager.isLicenseValid() || !isOpenablePlugin(id.packageName, connection))
            return@withContext HostCommandResult.Unavailable("Plugin changed")
        if (hosted) {
            try {
                app.startActivity(settingsShortcutIntent(app, hostedPluginMainUiRoute(id.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                HostCommandResult.Completed
            } catch (error: ActivityNotFoundException) {
                HostCommandResult.Unavailable("Plugin screen unavailable")
            } catch (error: SecurityException) {
                HostCommandResult.Unavailable("Plugin screen launch denied")
            }
        } else if (PluginActivityLauncher.launch(app, id.packageName, allowWearerReview = false)) {
            HostCommandResult.Completed
        } else {
            HostCommandResult.Unavailable("Plugin screen unavailable")
        }
    }

    private fun isOpenablePlugin(packageName: String, connection: IWearTakPlugin): Boolean {
        val plugin = app.pluginRepository.plugins.value.singleOrNull { it.packageName == packageName }
            ?: return false
        return plugin.isEnabled && plugin.isLoaded &&
            plugin.compatibility != PluginCompatibilityStatus.INCOMPATIBLE &&
            plugin.title.isNotBlank() && coordinator.connectionToken(packageName) === connection &&
            connection.asBinder().isBinderAlive &&
            app.pluginManager.connectionFor(packageName)?.isVerifiedReadyTarget(connection) == true
    }

    suspend fun dispatchApproved(command: HostCommand, arguments: Map<String, String> = emptyMap()): HostCommandResult =
        withContext(Dispatchers.IO) {
        if (!eligible()) return@withContext HostCommandResult.Unavailable("Session inactive")
        if (arguments.keys != command.arguments.map { it.name }.toSet() ||
            arguments.values.any(String::isBlank)) return@withContext HostCommandResult.Unavailable("Invalid arguments")
        if (!LicenseManager.isLicenseValid()) return@withContext HostCommandResult.Unavailable("License unavailable")
        when (val id = command.id) {
            is HostCommandId.PluginOpen -> dispatchPluginOpen(command)
            is HostCommandId.PluginAction -> {
                val connection = command.connection ?: return@withContext HostCommandResult.Unavailable("Plugin disconnected")
                val snapshot = command.actionSnapshot
                    ?: return@withContext HostCommandResult.Unavailable("Plugin action unavailable")
                when (val result = coordinator.invokeHostedMainUiAction(id.pluginId, id.cardId, connection, snapshot)) {
                    is HostedPluginMainUiResult.Ready -> HostCommandResult.Completed
                    else -> HostCommandResult.OutcomeUnknown
                }
            }
            is HostCommandId.BuiltIn -> when {
                id.key.startsWith("alerts.start_manual.") || id.key.startsWith("alerts.start_saved.") -> {
                    val option = currentManualAlert(command, command.manualAlert?.label)
                        ?: return@withContext HostCommandResult.Unavailable("Alert options changed or unavailable")
                    if (!eligible() || !LicenseManager.isLicenseValid())
                        return@withContext HostCommandResult.Unavailable("Session or license unavailable")
                    startManualAlert(option)
                }
                else -> when (id.key) {
                "marker.drop_friendly_at_location" -> dropMarkerAtLocation(DataRepository.MarkerType.FRIENDLY, "")
                "marker.drop_at_location" -> {
                    val type = DataRepository.MarkerType.parse(arguments.getValue("type"))
                        ?: return@withContext HostCommandResult.Unavailable("Invalid marker type")
                    dropMarkerAtLocation(type, arguments.getValue("title"))
                }
                "chat.send" -> {
                    val room = app.repo.chatRoomsFlow.value.firstOrNull { it.uid == arguments["room_id"] }
                        ?: return@withContext HostCommandResult.Unavailable("Conversation unavailable")
                    val message = arguments.getValue("message")
                    if (SensitiveEnrollment.isSensitiveText(message) || !app.repo.isVoiceChatPipelineReady()) {
                        return@withContext HostCommandResult.Unavailable("Chat message or service unavailable")
                    }
                    app.repo.requestChatMessageSendFromUI(room.uid, room.title, message, System.currentTimeMillis())
                    HostCommandResult.Completed
                }
                "chat.send_preset" -> {
                    val preset = arguments.getValue("preset")
                    val options = MainActivity.quickReplyOptions.map { it.longText } + app.savedChatPresets.presets.first()
                    val message = options.singleOrNull { it.equals(preset, ignoreCase = true) }
                        ?: return@withContext HostCommandResult.Unavailable("Preset unavailable or ambiguous")
                    val room = app.repo.chatRoomsFlow.value.firstOrNull { it.uid == arguments["room_id"] }
                        ?: return@withContext HostCommandResult.Unavailable("Conversation unavailable")
                    if (SensitiveEnrollment.isSensitiveText(message) || !app.repo.isVoiceChatPipelineReady()) {
                        return@withContext HostCommandResult.Unavailable("Chat message or service unavailable")
                    }
                    app.repo.requestChatMessageSendFromUI(room.uid, room.title, message, System.currentTimeMillis())
                    HostCommandResult.Completed
                }
                "marker.change_title" ->
                    if (app.repo.requestChangeMarkerTitle(arguments.getValue("marker_id"), arguments.getValue("title")))
                        HostCommandResult.Completed else HostCommandResult.Unavailable("Marker unavailable")
                "marker.delete" ->
                    if (app.repo.requestMarkerClear(arguments.getValue("marker_id")))
                        HostCommandResult.Completed else HostCommandResult.Unavailable("Marker unavailable")
                "marker.clear_last" -> {
                    val marker = command.markerSnapshot
                        ?: return@withContext HostCommandResult.Unavailable("Marker unavailable")
                    if (app.repo.requestVoiceClearLastIfUnchanged(marker, eligible)) HostCommandResult.Completed
                    else HostCommandResult.Unavailable("Last marker changed")
                }
                "marker.clear_by_title" -> {
                    val marker = command.markerSnapshot
                        ?: return@withContext HostCommandResult.Unavailable("Marker unavailable")
                    if (app.repo.requestVoiceClearTitleIfUnchanged(arguments.getValue("title"), marker, eligible))
                        HostCommandResult.Completed
                    else HostCommandResult.Unavailable("Marker changed or unavailable")
                }
                "marker.target", "bloodhound.start_marker", "bloodhound.stop_marker" -> {
                    val marker = localMarker(arguments.getValue("marker_id"))
                        ?: return@withContext HostCommandResult.Unavailable("Marker unavailable")
                    when (id.key) {
                        "marker.target" -> targetLocalMarker(marker)
                        "bloodhound.start_marker" -> {
                            if (!BloodhoundService.isRunning.get() ||
                                !app.bhRepo.startLocalMarkerIfAvailable(marker) {
                                    eligible() && BloodhoundService.isRunning.get() && localMarker(marker.uid) == marker
                                }
                            ) return@withContext HostCommandResult.Unavailable("Marker or Bloodhound unavailable")
                            requestBloodhoundComplicationUpdate(app)
                            HostCommandResult.Completed
                        }
                        else -> {
                            if (!app.bhRepo.stopLocalMarkerIfActive(marker.uid, marker.timeDropped)) {
                                return@withContext HostCommandResult.Unavailable("Marker is not actively tracked")
                            }
                            requestBloodhoundComplicationUpdate(app)
                            HostCommandResult.Completed
                        }
                    }
                }
                "marker.change_remark" ->
                    if (app.repo.requestChangeMarkerRemark(arguments.getValue("marker_id"), arguments.getValue("remark")))
                        HostCommandResult.Completed else HostCommandResult.Unavailable("Marker unavailable")
                "marker.change_type" -> {
                    val type = DataRepository.MarkerType.parse(arguments.getValue("type"))
                        ?: return@withContext HostCommandResult.Unavailable("Invalid marker type")
                    if (app.repo.requestChangeMarkerType(arguments.getValue("marker_id"), type))
                        HostCommandResult.Completed else HostCommandResult.Unavailable("Marker unavailable")
                }
                "map.clear" -> {
                    app.repo.clearMapLocally(app.bhRepo)
                    HostCommandResult.Completed
                }
                "alerts.send_sos", "alerts.sos" -> startManualAlert(DESC_SOS_ALERT)
                "alerts.sos_gate_runner" -> {
                    val option = manualAlertOption("GATERU")
                        ?: return@withContext HostCommandResult.Unavailable("Alert type unavailable")
                    startManualAlert(option)
                }
                "alerts.start_manual" -> {
                    val option = currentManualAlert(command, arguments.getValue("type"))
                        ?: return@withContext HostCommandResult.Unavailable("Alert options changed or unavailable")
                    if (!eligible() || !LicenseManager.isLicenseValid())
                        return@withContext HostCommandResult.Unavailable("Session or license unavailable")
                    startManualAlert(option)
                }
                "alerts.cancel" -> {
                    val alert = app.repo.manualAlertList.value.singleOrNull {
                        it.uuid == arguments["alert_id"] && it.activationId == arguments["activation_id"] &&
                            it.alertState == DataRepository.AlertState.ALERT
                    } ?: return@withContext HostCommandResult.Unavailable("Alert changed or unavailable")
                    if (!app.repo.isAdbAlertPipelineReady(true)) {
                        return@withContext HostCommandResult.Unavailable("Alert service unavailable")
                    }
                    app.repo.clearManualAlertRequestUid(alert.uuid, alert.activationId)
                    HostCommandResult.Completed
                }
                "route.start" -> {
                    val route = app.repo.takRoutes.value.singleOrNull {
                        it.serverId == arguments["server_id"] && it.uid == arguments["route_id"]
                    } ?: return@withContext HostCommandResult.Unavailable("Route unavailable or ambiguous")
                    val mode = RouteFollow.StartMode.entries.firstOrNull {
                        it.name.equals(arguments["mode"], ignoreCase = true)
                    } ?: return@withContext HostCommandResult.Unavailable("Invalid route start mode")
                    val fix = app.repo.bestKnownLocation()
                    val location = if (mode == RouteFollow.StartMode.NEAREST) {
                        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                            fix == null || System.currentTimeMillis() - fix.time !in 0..3_000
                        ) return@withContext HostCommandResult.Unavailable("Current location unavailable")
                        TakRoutePoint(fix.latitude, fix.longitude)
                    } else null
                    if (!app.bhRepo.startRouteIfNone(route, mode, location)) {
                        return@withContext HostCommandResult.Unavailable("Route could not start")
                    }
                    requestBloodhoundComplicationUpdate(app)
                    HostCommandResult.Completed
                }
                "route.stop" -> {
                    if (!app.bhRepo.stopRouteIfSession(arguments.getValue("session_id"))) {
                        return@withContext HostCommandResult.Unavailable("Route session changed")
                    }
                    requestBloodhoundComplicationUpdate(app)
                    HostCommandResult.Completed
                }
                "settings.callsign", "settings.team", "settings.role" -> {
                    val key = id.key.substringAfter("settings.")
                    val profile = AdbProfile.validate(mapOf(key to arguments.getValue("value")),
                        AdbProfile.options(app, app.repo))
                        ?: return@withContext HostCommandResult.Unavailable("Invalid setting")
                    if (app.repo.applyAdbProfile(profile, eligible) != DataRepository.AdbProfileWriteResult.APPLIED) {
                        return@withContext HostCommandResult.Unavailable("Settings managed or session inactive")
                    }
                    HostCommandResult.Completed
                }
                "map.pitch", "map.layer.set", "map.team.set", "map.role.set",
                "map.leo_role.set", "map.channel.set" -> mapAction(id.key, arguments)
                else -> HostCommandResult.Unavailable("Unknown confirmed command")
                }
            }
        }
    }

    private suspend fun startManualAlert(description: String): HostCommandResult {
        if (!app.repo.isAdbAlertPipelineReady(false) ||
            app.repo.manualAlertList.value.any { it.alertState == DataRepository.AlertState.ALERT }
        ) return HostCommandResult.Unavailable("Alert service unavailable or alert already active")
        app.repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT,
            description, System.currentTimeMillis())
        return HostCommandResult.Completed
    }

    private fun localMarker(uid: String): DataRepository.DroppedMarker? =
        app.repo.droppedMarkerList.value.singleOrNull { marker ->
            val location = marker.location
            marker.uid == uid && marker.cotType != DataRepository.MarkerCotType.CLEAR &&
                !marker.waitingForUpdatedLocation && location != null &&
                location.lat.isFinite() && location.lon.isFinite() &&
                location.lat in -90.0..90.0 && location.lon in -180.0..180.0
        }

    private suspend fun targetLocalMarker(marker: DataRepository.DroppedMarker): HostCommandResult =
        withContext(Dispatchers.Main.immediate) {
            if (!eligible() || localMarker(marker.uid) != marker) {
                return@withContext HostCommandResult.Unavailable("Marker changed")
            }
            val location = requireNotNull(marker.location)
            try {
                app.startActivity(Intent(app, MapActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MapActivity.EXTRA_FOCUS_LAT, location.lat)
                    putExtra(MapActivity.EXTRA_FOCUS_LON, location.lon)
                })
                HostCommandResult.Completed
            } catch (error: ActivityNotFoundException) {
                HostCommandResult.Unavailable("Map unavailable")
            } catch (error: SecurityException) {
                HostCommandResult.Unavailable("Map launch denied")
            }
        }

    private suspend fun dropMarkerAtLocation(type: DataRepository.MarkerType, title: String): HostCommandResult {
        if (!LicenseManager.isLicenseValid()) return HostCommandResult.Unavailable("License unavailable")
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return HostCommandResult.Unavailable("Location permission unavailable")
        if (!eligible()) return HostCommandResult.Unavailable("Session inactive")
        return if (app.repo.requestMarkerDrop(
                type.displayName, title, "", System.currentTimeMillis(),
            )) HostCommandResult.Completed else HostCommandResult.Unavailable("Marker drop rejected")
    }

    private suspend fun dispatchBuiltIn(key: String): HostCommandResult {
        val shortcut = key.removePrefix("open.").takeIf { key.startsWith("open.") }
            ?.let(navigation::get)
        if (shortcut != null) {
            return try {
                app.startActivity(homeShortcutIntent(app, shortcut).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                HostCommandResult.Completed
            } catch (error: ActivityNotFoundException) {
                HostCommandResult.Unavailable("Screen unavailable")
            } catch (error: SecurityException) {
                HostCommandResult.Unavailable("Screen launch denied")
            }
        }
        return when (key) {
            "query.callsign" -> textValue(app.repo.getCallsign.first())
            "query.team" -> textValue(app.repo.getTeam.first())
            "query.role" -> textValue(app.repo.getRole.first())
            "query.battery" -> app.repo.latestBatteryPercentage.value
                ?.takeIf { it in 0..100 }?.let(HostCommandResult::IntegerValue)
                ?: HostCommandResult.Unavailable("Battery level unavailable")
            "query.time_local" -> HostCommandResult.TextValue(formatHomeShortcutTime(Instant.now(), ZoneId.systemDefault()))
            "query.time_utc" -> HostCommandResult.TextValue(formatHomeShortcutTime(Instant.now(), ZoneOffset.UTC))
            "query.route_point", "query.route_point_count" -> {
                val navigation = app.bhRepo.routeFollow.value?.navigation?.takeUnless { it.completed }
                    ?: return HostCommandResult.Unavailable("No active route")
                HostCommandResult.IntegerValue(
                    if (key == "query.route_point") navigation.pointNumber else navigation.points.size,
                )
            }
            "query.route_session" -> app.bhRepo.routeFollow.value?.localSessionId?.let(HostCommandResult::TextValue)
                ?: HostCommandResult.Unavailable("No active route")
            "map.zoom_in", "map.zoom_out", "map.center" -> mapAction(key, emptyMap())
            else -> HostCommandResult.Unavailable("Unknown command")
        }
    }

    private suspend fun mapAction(key: String, arguments: Map<String, String>): HostCommandResult {
        val attempts = if (key in setOf("map.zoom_in", "map.zoom_out", "map.center")) 1 else 30
        repeat(attempts) { attempt ->
            if (!eligible()) return HostCommandResult.Unavailable("Session inactive")
            val accepted = withContext(Dispatchers.Main.immediate) { MapVoiceActions.execute(key, arguments) }
            if (accepted) return if (key == "map.channel.set") HostCommandResult.OutcomeUnknown else HostCommandResult.Completed
            if (attempt + 1 < attempts) delay(100)
        }
        return HostCommandResult.Unavailable("Map action unavailable")
    }

    private fun textValue(value: String): HostCommandResult =
        value.takeIf(String::isNotBlank)?.let(HostCommandResult::TextValue)
            ?: HostCommandResult.Unavailable("Value unavailable")

    internal fun validArguments(command: HostCommand, arguments: Map<String, String>): Boolean =
        when ((command.id as? HostCommandId.BuiltIn)?.key) {
            "alerts.start_manual" -> arguments["type"]?.let { command.manualAlerts?.resolve(it) } != null
            "marker.drop_at_location" -> arguments["type"]?.let(DataRepository.MarkerType::parse) != null
            else -> true
        }

    internal fun prepareConfirmation(command: HostCommand, arguments: Map<String, String>): HostCommand? =
        when (command.id) {
            HostCommandId.BuiltIn("marker.clear_last") ->
                app.repo.latestVoiceClearMarker()?.let { command.copy(markerSnapshot = it) }
            HostCommandId.BuiltIn("marker.clear_by_title") ->
                arguments["title"]?.let(app.repo::voiceMarkerByTitle)?.let { command.copy(markerSnapshot = it) }
            else -> command
        }

    internal fun confirmationTargetCurrent(command: HostCommand, arguments: Map<String, String>): Boolean =
        if (command.id == HostCommandId.BuiltIn("marker.clear_by_title")) {
            command.markerSnapshot != null &&
                arguments["title"]?.let(app.repo::voiceMarkerByTitle) == command.markerSnapshot
        } else true

    private fun manualAlertOption(input: String): String? =
        ManualAlertTypes.options.singleOrNull {
            it.displayName.equals(input, ignoreCase = true) || it.shortCode.equals(input, ignoreCase = true)
        }?.displayName

    private suspend fun loadManualAlerts(): ManualAlertSnapshot {
        val preferences = app.manualAlertPreferences.preferences.first()
        val saved = app.savedCustomAlerts.alerts.first()
        val general = ManualAlertTypes.options.filter { option ->
            option.shortCode in preferences.selectedCodes &&
                saved.none { SavedCustomAlerts.normalize(it)?.equals(option.displayName, ignoreCase = true) == true }
        }
        val fire = if (preferences.profile == ManualAlertProfile.FIRE) {
            ManualAlertTypes.fireOptions.filter { it.shortCode in preferences.selectedCodes }
        } else emptyList()
        val choices = (fire + general).map { ManualAlertChoice(it.displayName, it.shortCode) } +
            saved.map { ManualAlertChoice(
                SavedCustomAlerts.normalize(it) ?: throw IllegalStateException("Invalid saved alert"),
                null,
            ) }
        return ManualAlertSnapshot(preferences.profile, preferences.selectedCodes.toSet(), choices)
    }

    private suspend fun currentManualAlert(command: HostCommand, input: String?): String? {
        val expected = command.manualAlerts ?: return null
        val current = try {
            loadManualAlerts()
        } catch (_: IOException) {
            Log.w("HostVoiceCommand", "Unable to load alert options")
            return null
        } catch (_: IllegalStateException) {
            Log.w("HostVoiceCommand", "Unable to load alert options")
            return null
        }
        if (current != expected || input == null) return null
        val choice = current.resolve(input) ?: return null
        if (command.manualAlert != null && command.manualAlert != choice) return null
        return choice.label
    }

    private fun digestAlertLabel(label: String): String =
        MessageDigest.getInstance("SHA-256").digest(label.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private suspend fun dispatchPlugin(id: HostCommandId.PluginAction): HostCommandResult {
        val connection = coordinator.connectionToken(id.pluginId)
            ?: return HostCommandResult.Unavailable("Plugin disconnected")
        val result = coordinator.getHostedMainUi(id.pluginId)
        if (result !is HostedPluginMainUiResult.Ready) return unavailable(result)
        val card = result.cards.firstOrNull { it.cardId == id.cardId }
            ?: return HostCommandResult.Unavailable("Plugin action unavailable")
        val snapshot = card.actionSnapshot()
            ?: return HostCommandResult.Unavailable("Plugin action disabled")
        if (!snapshot.enabled) return HostCommandResult.Unavailable("Plugin action disabled")
        if (!confirmation.confirm(pluginName(id.pluginId), snapshot.title, snapshot.actionLabel)) {
            return HostCommandResult.Cancelled
        }
        return when (val dispatched = coordinator.invokeHostedMainUiAction(
            id.pluginId, id.cardId, connection, snapshot,
        )) {
            is HostedPluginMainUiResult.Ready -> HostCommandResult.Completed
            else -> unavailable(dispatched)
        }
    }

    private fun pluginName(pluginId: String): String =
        app.pluginRepository.plugins.value.firstOrNull { it.pluginId == pluginId }
            ?.title?.takeIf(String::isNotBlank) ?: pluginId

    private fun unavailable(result: HostedPluginMainUiResult): HostCommandResult.Unavailable =
        HostCommandResult.Unavailable(when (result) {
            HostedPluginMainUiResult.NotConnected -> "Plugin disconnected"
            HostedPluginMainUiResult.Unsupported -> "Plugin page unsupported"
            is HostedPluginMainUiResult.Failed -> result.message
            is HostedPluginMainUiResult.Ready -> "Plugin action unavailable"
        })
}
