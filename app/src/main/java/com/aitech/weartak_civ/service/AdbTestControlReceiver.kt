package com.aitech.weartak_civ.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.RestrictionsManager
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.CAT_MANUAL_ALERT
import com.aitech.weartak_civ.cot.CotTestDispatch
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.takserver.TakServerCaTrust
import com.aitech.weartak_civ.presentation.MainActivity
import com.aitech.weartak_civ.presentation.HOME_SHORTCUT_PREFERENCES
import com.aitech.weartak_civ.presentation.HomeGridTransfer
import com.aitech.weartak_civ.presentation.HomeShortcutPreferences
import java.util.UUID
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import org.json.JSONObject

class AdbTestControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        var requestId = UUID.randomUUID().toString()
        if (sentFromUid != Process.SHELL_UID) {
            Log.w(TAG, "request=$requestId rejected=caller")
            return
        }
        if (!AdbTestControls.isEnabled(context)) {
            Log.w(TAG, "request=$requestId rejected=disabled")
            return
        }
        if (intent.action != ACTION) {
            Log.w(TAG, "request=$requestId rejected=action")
            return
        }
        val providedId = try {
            intent.getStringExtra("request_id")
        } catch (error: RuntimeException) {
            null
        }
        val validId = try {
            providedId != null && UUID.fromString(providedId).toString() == providedId
        } catch (error: IllegalArgumentException) {
            false
        }
        if (!validId) {
            Log.w(TAG, "request=$requestId rejected=request_id")
            return
        }
        requestId = requireNotNull(providedId)
        val generation = try {
            AdbTestControls.consumeRequest(context)
        } catch (error: IllegalStateException) {
            Log.e(TAG, "request=$requestId rejected=rate_store_failure")
            return
        }
        if (generation == null) {
            Log.w(TAG, "request=$requestId rejected=disabled_or_rate_limit")
            return
        }
        val deadline = SystemClock.elapsedRealtime() + 8_000
        val command = try {
            AdbTestCommandParser.parse(intent)
        } catch (error: RuntimeException) {
            Log.w(TAG, "request=$requestId rejected=malformed")
            return
        }
        if (command == null) {
            Log.w(TAG, "request=$requestId rejected=arguments")
            return
        }
        if (!isSupportedCommand(command.name)) {
            Log.w(TAG, "request=$requestId rejected=unsupported")
            return
        }
        val pending = goAsync()
        scope.launch {
            try {
                withTimeout(8_000) { execute(context.applicationContext, requestId, generation, deadline, command) }
            } catch (error: Exception) {
                Log.e(TAG, "request=$requestId result=error type=${error.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun execute(context: Context, id: String, generation: String, deadline: Long, command: AdbTestCommand) {
        if (!AdbTestControls.isActive(context, generation)) {
            Log.w(TAG, "request=$id rejected=disabled")
            return
        }
        val repo = (context as WearTakApplication).repo
        val name = command.name
        if (name in setOf("pli", "chat", "alert", "cancel-alert", "point-drop", "point-remove") &&
            !CotDispatchService.isRunning.get()) {
            Log.w(TAG, "request=$id rejected=service_unavailable")
            return
        }
        if (name == "chat" && (ChatService.getInstance() == null || !repo.isAdbChatPipelineReady() ||
                command.arguments.getValue("destination") == MainActivity.device_uid)) {
            Log.w(TAG, "request=$id rejected=destination_or_service")
            return
        }
        if (name in setOf("alert", "cancel-alert") && !repo.isAdbAlertPipelineReady(name == "cancel-alert")) {
            Log.w(TAG, "request=$id rejected=service_unavailable")
            return
        }
        if (name == "server-enroll" && !TAKConnectService.isRunning.get()) {
            Log.w(TAG, "request=$id rejected=service_unavailable")
            return
        }
        Log.i(TAG, "request=$id accepted=$name")
        when (name) {
            "status" -> Log.i(TAG, "request=$id result=status dispatch=${CotDispatchService.isRunning.get()} " +
                "chat=${ChatService.isRunning.get()} endpoints=${repo.endpointConnected.value.map { it.name }.sorted()}")
            "companion-status", "companion-enable", "companion-disable" -> {
                val test = CotTestDispatch(id, null, generation, deadline)
                if (name != "companion-status") {
                    val rejection = setCompanion(context, repo, test, name == "companion-enable")
                    if (rejection != null) {
                        Log.w(TAG, "request=$id rejected=$rejection")
                        return
                    }
                }
                val enabled = repo.getEnableCompanionAppService.first()
                val app = context as WearTakApplication
                val reported = AdbTestControls.whileActive(context, test) {
                    Log.i(TAG, JSONObject().put("requestId", id).put("command", name)
                        .put("enabled", enabled)
                        .put("serviceRunning", CompanionAppService.isRunning.get())
                        .put("companionConnected", repo.isCompanionConnected.value)
                        .put("gatewayReady", app.capRepo.gateway.ready).toString())
                    true
                } ?: false
                if (!reported) Log.w(TAG, "request=$id rejected=disabled_or_expired")
            }
            "companion-policy-status" -> {
                val test = CotTestDispatch(id, null, generation, deadline)
                val reported = AdbTestControls.whileActive(context, test) {
                    val restrictions = context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions
                    Log.i(TAG, companionPolicyStatusResult(id, restrictions).toString())
                    true
                } ?: false
                if (!reported) Log.w(TAG, "request=$id rejected=disabled_or_expired")
            }
            "pli-status" -> Log.i(TAG, "request=$id result=pli_status fix=${repo.snapshotPliLocation() != null}")
            "chat-received" -> {
                val chat = ChatService.getInstance()
                val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                if (chat == null || !ChatService.isRunning.get() || androidId.isNullOrBlank()) {
                    Log.w(TAG, "request=$id rejected=service_unavailable")
                    return
                }
                val test = CotTestDispatch(id, null, generation, deadline)
                val reported = AdbTestControls.whileActive(context, test) {
                    val received = chat.hasReceivedMessage(command.arguments.getValue("id"), "WEAROS_$androidId")
                    Log.i(TAG, JSONObject().put("requestId", id).put("command", name).put("received", received).toString())
                    true
                } ?: false
                if (!reported) Log.w(TAG, "request=$id rejected=disabled_or_expired")
            }
            "ca-stage", "ca-stage-clear" -> {
                val bytes = if (name == "ca-stage") Base64.getDecoder().decode(command.arguments.getValue("certificate")) else null
                if (bytes != null) TakServerCaTrust.parse(bytes)
                val test = CotTestDispatch(id, null, generation, deadline)
                val applied = AdbTestControls.whileActive(context, test) {
                    if (bytes != null) TakServerCaTrust.stageCandidate(context.filesDir, bytes)
                    else TakServerCaTrust.clearStagedCandidate(context.filesDir)
                    true
                } ?: false
                if (!applied) {
                    Log.w(TAG, "request=$id rejected=disabled_or_expired")
                    return
                }
                Log.i(TAG, "request=$id result=${if (bytes != null) "staged" else "cleared"}")
            }
            "pli" -> if (!CotDispatchService.sendAdbTestPliIfRunning(CotTestDispatch(id, command.route, generation, deadline))) {
                Log.w(TAG, "request=$id rejected=service_unavailable")
            }
            "chat" -> repo.requestAutomatedChatSend(command.arguments.getValue("destination"),
                command.arguments.getValue("title"), command.arguments.getValue("message"),
                System.currentTimeMillis(), CotTestDispatch(id, command.route, generation, deadline))
            "alert" -> repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT,
                command.arguments.getValue("description"), System.currentTimeMillis(),
                CotTestDispatch(id, command.route, generation, deadline))
            "cancel-alert" -> repo.clearManualAlertRequestUid(command.arguments.getValue("uid"),
                testDispatch = CotTestDispatch(id, command.route, generation, deadline))
            "point-drop" -> {
                val accepted = repo.requestMarkerDrop(
                    markerTypeRaw = command.arguments.getValue("type"),
                    title = command.arguments.getValue("title"),
                    remark = "",
                    timeMillis = System.currentTimeMillis(),
                    lat = command.arguments["latitude"]?.toDouble(),
                    lon = command.arguments["longitude"]?.toDouble(),
                    uid = id,
                    testDispatch = CotTestDispatch(id, command.route, generation, deadline),
                )
                if (!accepted) Log.w(TAG, "request=$id rejected=point_not_admitted")
            }
            "point-remove" -> {
                if (!repo.requestAdbClearSpecific(command.arguments.getValue("uid"),
                        CotTestDispatch(id, command.route, generation, deadline))) {
                    Log.w(TAG, "request=$id rejected=point_not_admitted")
                }
            }
            "tak-endpoint-status" -> {
                val setting = repo.getTakEndpointSettingSnapshot()
                if (!AdbTestControls.isActive(context, generation)) {
                    Log.w(TAG, "request=$id rejected=disabled")
                    return
                }
                Log.i(TAG, JSONObject()
                    .put("requestId", id)
                    .put("command", name)
                    .put("storedValue", setting.storedValue ?: JSONObject.NULL)
                    .put("effectiveValue", setting.effectiveValue)
                    .put("source", setting.source)
                    .toString())
            }
            "server-status" -> {
                val servers = repo.awaitTakServerList()
                val connectedIds = repo.outboundReadyRoutes.value
                    .filterValues { it.endpoint == DataRepository.Endpoint.TAK_SERVER }
                    .keys.map { it.removePrefix("${DataRepository.Endpoint.TAK_SERVER.name}:") }.toSet()
                val managed = repo.chatEnrollmentBlocked()
                if (!AdbTestControls.isActive(context, generation)) {
                    Log.w(TAG, "request=$id rejected=disabled")
                    return
                }
                Log.i(TAG, serverStatusResult(id, servers, connectedIds, managed).toString())
            }
            "profile-set", "profile-check" -> {
                val bytes = Base64.getDecoder().decode(command.arguments.getValue("profile"))
                val fields = requireNotNull(AdbProfile.parse(bytes))
                val values = AdbProfile.validate(fields, AdbProfile.options(context, repo))
                if (values == null) {
                    Log.w(TAG, "request=$id rejected=profile_values")
                    return
                }
                val test = CotTestDispatch(id, null, generation, deadline)
                if (name == "profile-set") {
                    val result = AdbTestControls.whileSettingsWriteActive(context, test) {
                        repo.applyAdbProfile(values) { AdbTestControls.isActive(context, test) }
                    }
                    when (result) {
                        DataRepository.AdbProfileWriteResult.APPLIED -> Log.i(TAG, "request=$id result=applied")
                        DataRepository.AdbProfileWriteResult.MANAGED -> Log.w(TAG, "request=$id rejected=managed")
                        else -> Log.w(TAG, "request=$id rejected=disabled_or_expired")
                    }
                } else {
                    val matches = repo.matchesAdbProfile(values)
                    val reported = AdbTestControls.whileActive(context, test) {
                        Log.i(TAG, JSONObject().put("requestId", id).put("command", name)
                            .put("matches", JSONObject(matches)).toString())
                        true
                    } ?: false
                    if (!reported) Log.w(TAG, "request=$id rejected=disabled_or_expired")
                }
            }
            "grid-import" -> {
                val grid = requireNotNull(HomeGridTransfer.parse(Base64.getDecoder().decode(command.arguments.getValue("grid"))))
                val test = CotTestDispatch(id, null, generation, deadline)
                val applied = AdbTestControls.whileSettingsWriteActive(context, test) {
                    val store = HomeShortcutPreferences(context.getSharedPreferences(HOME_SHORTCUT_PREFERENCES, Context.MODE_PRIVATE))
                    val available = (context as WearTakApplication).pluginRepository.plugins.value
                        .filter { it.loadingStatus != com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus.NOT_INSTALLED }
                        .map { it.packageName }.toSet()
                    if (!AdbTestControls.isActive(context, test)) return@whileSettingsWriteActive false
                    val unresolved = store.importGridIfAvailable(grid, available)
                    if (unresolved == 0) Log.i(TAG, "request=$id result=applied")
                    else Log.w(TAG, "request=$id rejected=grid_unresolved_plugins count=$unresolved")
                    true
                } ?: false
                if (!applied) Log.w(TAG, "request=$id rejected=disabled_or_expired")
            }
            "grid-export" -> {
                val test = CotTestDispatch(id, null, generation, deadline)
                if (AdbTestControls.grantGridExport(context, command.arguments.getValue("token"), test)) {
                    Log.i(TAG, "request=$id result=grid_ready")
                } else {
                    Log.w(TAG, "request=$id rejected=disabled_or_expired")
                }
            }
            "server-remove" -> {
                val result = repo.removeAdbTestServer(
                    command.arguments.getValue("name"), command.arguments.getValue("address"),
                    command.arguments.getValue("port").toInt(),
                ) { AdbTestControls.isActive(context, CotTestDispatch(id, null, generation, deadline)) }
                if (result != DataRepository.AdbServerRemoveResult.REMOVED) {
                    Log.w(TAG, "request=$id rejected=server_${result.name.lowercase()}")
                    return
                }
                val refresh = withContext(NonCancellable) { repo.requestTakServerConfigurationRefresh() }
                if (TAKConnectService.isRunning.get()) {
                    try {
                        refresh.result.await().getOrThrow()
                    } catch (error: Exception) {
                        Log.e(TAG, "request=$id result=error stage=runtime_refresh persisted=true")
                        throw error
                    }
                }
                Log.i(TAG, "request=$id result=removed")
            }
            "server-edit-stage" -> {
                if (repo.chatEnrollmentBlocked()) {
                    Log.w(TAG, "request=$id rejected=server_locked")
                    return
                }
                val args = command.arguments
                val proposal = AdbServerEditProposal.select(
                    repo.awaitTakServerList(), args.getValue("name"), args.getValue("address"),
                    args.getValue("port").toInt(), args.getValue("new_address"),
                    args.getValue("new_port").toInt(), generation,
                )
                if (proposal == null) {
                    Log.w(TAG, "request=$id rejected=server_not_found_or_conflict")
                    return
                }
                if (repo.chatEnrollmentBlocked()) {
                    Log.w(TAG, "request=$id rejected=server_locked")
                    return
                }
                val test = CotTestDispatch(id, null, generation, deadline)
                val staged = AdbTestControls.whileActive(context, test) {
                    AdbServerEditProposal.stage(proposal)
                    true
                } ?: false
                if (!staged) {
                    Log.w(TAG, "request=$id rejected=disabled_or_expired")
                    return
                }
                Log.i(TAG, "request=$id result=edit_staged")
            }
            "server-enroll" -> {
                val test = CotTestDispatch(id, null, generation, deadline)
                val eligible = { AdbTestControls.isActive(context, test) }
                val saved = repo.saveAdbTestEnrollment(
                    command.arguments.getValue("name"), command.arguments.getValue("address"),
                    command.arguments.getValue("port").toInt(), command.arguments.getValue("username"),
                    command.arguments.getValue("password"), eligible,
                )
                if (saved.status !in setOf(DataRepository.ChatEnrollmentStatus.ADDED, DataRepository.ChatEnrollmentStatus.UPDATED)) {
                    Log.w(TAG, "request=$id rejected=server_${saved.status.name.lowercase()}")
                    return
                }
                val serverId = requireNotNull(saved.serverId)
                val ticket = TAKConnectService.serverRegistration.prepare(serverId)
                try {
                    check(eligible() && TAKConnectService.registerAdbServerIfRunning(serverId, eligible)) {
                        "Server registration is no longer available"
                    }
                } catch (error: Exception) {
                    TAKConnectService.serverRegistration.failPending(ticket)
                    Log.e(TAG, "request=$id result=error stage=registration persisted=true")
                    throw error
                }
                Log.i(TAG, "request=$id result=saved registration=requested")
            }
        }
    }

    companion object {
        internal const val TAG = "WearTAK-AdbTest"
        internal const val ACTION = "com.aitech.weartak_civ.action.ADB_TEST_CONTROL"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal fun isSupportedCommand(name: String): Boolean =
            name in setOf("status", "companion-status", "companion-policy-status", "companion-enable", "companion-disable",
                "tak-endpoint-status", "server-status", "server-remove", "server-enroll", "server-edit-stage",
                "pli-status", "pli", "chat", "alert", "cancel-alert", "point-drop", "point-remove",
                "ca-stage", "ca-stage-clear", "chat-received", "profile-set", "profile-check",
                "grid-import", "grid-export")

        @Suppress("DEPRECATION")
        internal fun companionSettingAllowed(restrictions: Bundle?, enabled: Boolean): Boolean =
            restrictions != null && (!restrictions.containsKey("enable_companion_plugin") ||
                restrictions.get("enable_companion_plugin") == enabled)

        @Suppress("DEPRECATION")
        internal fun companionPolicyStatusResult(id: String, restrictions: Bundle?): JSONObject {
            val present = restrictions?.containsKey("enable_companion_plugin")
            val value = if (present == true) restrictions?.get("enable_companion_plugin") else null
            val type = when {
                present != true -> null
                value == null -> "null"
                value is Boolean -> "boolean"
                value is String -> "string"
                value is Int -> "integer"
                value is Long -> "long"
                value is Double -> "double"
                value is Bundle -> "bundle"
                value is Array<*> -> "array"
                else -> "other"
            }
            return JSONObject().put("requestId", id).put("command", "companion-policy-status")
                .put("available", restrictions != null)
                .put("present", present ?: JSONObject.NULL)
                .put("type", type ?: JSONObject.NULL)
                .put("value", if (value is Boolean) value else JSONObject.NULL)
        }

        internal suspend fun setCompanion(
            context: Context,
            repo: DataRepository,
            test: CotTestDispatch,
            enabled: Boolean,
        ): String? {
            val result = AdbTestControls.whileSettingsWriteActive(context, test) {
                repo.setAdbCompanion(enabled) {
                    if (!AdbTestControls.isActive(context, test)) "disabled_or_expired"
                    else if (!companionSettingAllowed(
                            context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions,
                            enabled
                        )) "managed_or_locked"
                    else null
                } ?: "applied"
            } ?: "disabled_or_expired"
            return when (result) {
                "applied" -> null
                "disabled_or_expired" -> result
                else -> "managed_or_locked"
            }
        }

        internal fun serverStatusResult(
            id: String,
            servers: List<DataRepository.TakServerItem>,
            connectedIds: Set<String>,
            managed: Boolean,
        ): JSONObject {
            return JSONObject().put("requestId", id).put("command", "server-status")
                .put("settingsLocked", managed).put("configuredCount", servers.size)
                .put("enabledCount", servers.count { it.isEnabled })
                .put("connectedCount", servers.count { it.isEnabled && it.serverId != null && it.serverId in connectedIds })
        }
    }
}
