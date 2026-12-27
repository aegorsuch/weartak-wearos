package com.aitech.weartak_civ.service

import android.content.Intent
import com.aitech.weartak_civ.cot.CotRoute
import com.aitech.weartak_civ.data.DataRepository

internal data class AdbTestCommand(
    val name: String,
    val arguments: Map<String, String>,
    val route: CotRoute?,
) {
    override fun toString(): String = "AdbTestCommand(name=$name)"
}

internal object AdbTestCommandParser {
    private val schemas = mapOf(
        "status" to (emptySet<String>() to emptySet()),
        "companion-status" to (emptySet<String>() to emptySet()),
        "companion-policy-status" to (emptySet<String>() to emptySet()),
        "companion-enable" to (emptySet<String>() to emptySet()),
        "companion-disable" to (emptySet<String>() to emptySet()),
        "tak-endpoint-status" to (emptySet<String>() to emptySet()),
        "server-status" to (emptySet<String>() to emptySet()),
        "server-remove" to (setOf("name", "address", "port") to emptySet()),
        "server-edit-stage" to (setOf("name", "address", "port", "new_address", "new_port") to emptySet()),
        "server-enroll" to (setOf("name", "address", "port", "username", "password") to emptySet()),
        "profile-set" to (setOf("profile") to emptySet()),
        "profile-check" to (setOf("profile") to emptySet()),
        "grid-import" to (setOf("grid") to emptySet()),
        "grid-export" to (setOf("token") to emptySet()),
        "ca-stage" to (setOf("certificate") to emptySet()),
        "ca-stage-clear" to (emptySet<String>() to emptySet()),
        "pli-status" to (emptySet<String>() to emptySet()),
        "chat-received" to (setOf("id") to emptySet()),
        "pli" to (emptySet<String>() to setOf("route")),
        "chat" to (setOf("destination", "title", "message") to setOf("route")),
        "alert" to (setOf("description") to setOf("route")),
        "cancel-alert" to (setOf("uid") to setOf("route")),
        "point-drop" to (setOf("type", "title") to setOf("latitude", "longitude", "route")),
        "point-remove" to (setOf("uid") to setOf("route")),
    )

    fun parse(intent: Intent): AdbTestCommand? {
        val extras = intent.extras ?: return null
        val keys = extras.keySet()
        if (keys.size > 10 || "command" !in keys) return null
        val name = extras.get("command") as? String ?: return null
        val (required, optional) = schemas[name] ?: return null
        if (!keys.containsAll(required) || keys.any {
                it != "command" && it != "request_id" && it !in required && it !in optional
            }) return null
        val arguments = (keys - "command" - "request_id").associateWith { key ->
            extras.get(key) as? String ?: return null
        }
        if (arguments.any { (key, value) ->
                val max = if (key == "certificate") 87384 else if (key == "grid") 21848 else if (key == "profile") 2732
                    else if (key == "message") 512 else if (key == "description") 256 else 128
                value.isBlank() || value.toByteArray(Charsets.UTF_8).size > max ||
                    value.any { it.isISOControl() }
            }) return null
        if (name == "chat-received" || name == "grid-export") {
            val id = arguments.getValue(if (name == "grid-export") "token" else "id")
            try {
                if (java.util.UUID.fromString(id).toString() != id) return null
            } catch (_: IllegalArgumentException) {
                return null
            }
        }
        if (name == "profile-set" || name == "profile-check") {
            val bytes = try {
                java.util.Base64.getDecoder().decode(arguments.getValue("profile"))
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (AdbProfile.parse(bytes) == null) return null
        }
        if (name == "grid-import") {
            val bytes = try {
                java.util.Base64.getDecoder().decode(arguments.getValue("grid"))
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (com.aitech.weartak_civ.presentation.HomeGridTransfer.parse(bytes) == null) return null
        }
        val route = when (arguments["route"] ?: "all") {
            "all" -> null
            "tak" -> CotRoute.TAK
            "sitx" -> CotRoute.SITX
            "ditto" -> CotRoute.DITTO
            "multicast" -> CotRoute.MULTICAST
            "companion" -> CotRoute.COMPANION
            "plugin" -> CotRoute.PLUGIN
            else -> return null
        }
        if (name in setOf("pli", "chat", "alert", "cancel-alert", "point-drop", "point-remove") &&
            route !in setOf(CotRoute.TAK, CotRoute.MULTICAST, CotRoute.COMPANION)) return null
        if (name == "chat" && com.aitech.weartak_civ.command.SensitiveEnrollment
                .isSensitiveText(arguments.getValue("message"))) return null
        if (name in setOf("server-remove", "server-enroll", "server-edit-stage")) {
            val validation = com.aitech.weartak_civ.command.ChatCommandValidation
            if (validation.serverName(arguments["name"]) == null ||
                validation.serverAddress(arguments["address"]) == null ||
                validation.port(arguments["port"]) == null) return null
            if (name == "server-edit-stage" &&
                (validation.serverAddress(arguments["new_address"]) == null ||
                    validation.port(arguments["new_port"]) == null)) return null
        }
        if (name == "point-drop") {
            if (DataRepository.MarkerType.parse(arguments.getValue("type")) == null) return null
            val lat = arguments["latitude"]
            val lon = arguments["longitude"]
            if ((lat == null) != (lon == null)) return null
            if (lat != null && lon != null) {
                val latitude = lat.toDoubleOrNull() ?: return null
                val longitude = lon.toDoubleOrNull() ?: return null
                if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
                    !longitude.isFinite() || longitude !in -180.0..180.0) return null
            }
        }
        return AdbTestCommand(name, arguments, route)
    }
}
