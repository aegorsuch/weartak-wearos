package com.aitech.weartak_civ.service

import org.json.JSONObject
import java.util.UUID

/** Mirrors the phone's one native Bloodhound session without coupling it to route navigation. */
internal class GatewayBloodhoundSync(
    private val activeTarget: () -> Target?,
    private val applyTarget: (Target) -> Boolean,
    private val stopTarget: (String) -> Boolean,
    private val send: (String) -> Boolean,
    private val reportError: (String) -> Unit,
    private val newCommandId: () -> String = { UUID.randomUUID().toString() },
    private val now: () -> Long = System::currentTimeMillis
) {
    data class Target(
        val uid: String,
        val callsign: String,
        val latitude: Double,
        val longitude: Double,
        val hae: Double = 0.0
    ) {
        fun valid(): Boolean = uid.isNotBlank() && callsign.isNotBlank() &&
            uid.length <= 512 && callsign.length <= 512 &&
            !uid.any(Char::isISOControl) && !callsign.any(Char::isISOControl) &&
            latitude.isFinite() && latitude in -90.0..90.0 &&
            longitude.isFinite() && longitude in -180.0..180.0 && hae.isFinite()
    }

    data class State(
        val revision: Long,
        val active: Boolean,
        val trackId: String?,
        val target: Target?
    )

    private data class Pending(val action: String, val expectedRevision: Long, val deadline: Long)
    private var session: String? = null
    private var enabled = false
    private var state: State? = null
    private var observedLocal: Target? = null
    private val pending = linkedMapOf<String, Pending>()

    fun connectionChanged(ready: Boolean, token: String?, peerSupports: Boolean) {
        val nextEnabled = ready && token != null && peerSupports
        if (session == token && enabled == nextEnabled) return
        session = token
        enabled = nextEnabled
        state = null
        pending.clear()
        observedLocal = activeTarget()
    }

    fun localTargetChanged() {
        val current = activeTarget()
        if (!enabled || current == observedLocal) return
        val known = state ?: return
        if (pending.isNotEmpty()) return
        observedLocal = current
        val action = when {
            current == null && known.active -> "stop"
            current == null -> return
            known.active && known.target?.uid == current.uid ->
                if (known.target == current) return else "update"
            else -> "start"
        }
        command(action, known, current)
    }

    fun receiveState(message: JSONObject): Boolean {
        val token = session ?: return false
        if (!enabled || message.optInt("version", -1) != VERSION ||
            message.optString("session") != token) return false
        val next = parseState(message.optJSONObject("payload") ?: return false)
        val previous = state
        if (previous != null && next.revision <= previous.revision) {
            if (next.revision == previous.revision && next == previous) return true
            return false
        }

        val applied = if (!next.active) {
            val prior = previous?.takeIf { it.active }
            val priorTarget = prior?.target
            if (priorTarget != null && activeTarget()?.uid == priorTarget.uid) {
                if (!stopTarget(priorTarget.uid)) return false
            }
            true
        } else {
            val target = requireNotNull(next.target)
            val previousTarget = previous?.target
            when {
                previous != null && previous.trackId == next.trackId && previousTarget?.uid == target.uid ->
                    activeTarget() == target || applyTarget(target)
                else -> applyTarget(target)
            }
        }
        if (!applied) return false
        state = next
        pending.entries.removeAll { it.value.expectedRevision < next.revision }
        observedLocal = if (next.active) activeTarget() else null
        if (!next.active) localTargetChanged()
        return true
    }

    fun receiveResult(message: JSONObject): Boolean {
        val token = session ?: return false
        if (!enabled || message.optInt("version", -1) != VERSION ||
            message.optString("session") != token) return false
        val commandId = message.optString("commandId")
        val request = pending[commandId] ?: return false
        val ok = message.opt("ok") as? Boolean
        val revision = message.opt("revision")
        if (ok == null || revision !is Int && revision !is Long ||
            (revision as Number).toLong() < request.expectedRevision) {
            reportError("Invalid Gateway Bloodhound result")
            return false
        }
        pending.remove(commandId)
        if (!ok) reportError(message.optString("error").ifBlank { "Phone rejected Bloodhound ${request.action}" })
        else localTargetChanged()
        return true
    }

    private fun command(action: String, known: State, target: Target?) {
        val token = session ?: return
        if (action != "stop" && (target == null || !target.valid())) {
            reportError("Invalid Gateway Bloodhound target")
            return
        }
        val commandId = newCommandId()
        val payload = JSONObject().put("action", action)
            .put("expectedRevision", known.revision)
            .put("trackId", if (action == "start") JSONObject.NULL else known.trackId)
            .put("target", target?.toJson() ?: JSONObject.NULL)
        val message = JSONObject().put("msgType", COMMAND)
            .put("version", VERSION).put("session", token).put("commandId", commandId)
            .put("payload", payload)
        if (message.toString().toByteArray(Charsets.UTF_8).size > MAX_MESSAGE_BYTES ||
            !send(message.toString())) {
            reportError("Could not send Gateway Bloodhound $action")
            return
        }
        pending[commandId] = Pending(action, known.revision, now() + COMMAND_TIMEOUT_MS)
        while (pending.size > MAX_PENDING_COMMANDS) pending.remove(pending.keys.first())
    }

    fun checkTimeouts() {
        val expired = pending.filterValues { it.deadline <= now() }
        expired.forEach { (id, request) ->
            pending.remove(id)
            reportError("Phone did not confirm Gateway Bloodhound ${request.action}")
        }
    }

    private fun parseState(payload: JSONObject): State {
        val revisionValue = payload.opt("revision")
        require(revisionValue is Int || revisionValue is Long) { "Invalid Gateway Bloodhound revision" }
        val revision = (revisionValue as Number).toLong()
        require(revision >= 0) { "Invalid Gateway Bloodhound revision" }
        val active = payload.opt("active") as? Boolean
            ?: throw IllegalArgumentException("Invalid Gateway Bloodhound active state")
        require(payload.has("trackId")) { "Missing Gateway Bloodhound track ID" }
        val trackValue = payload.opt("trackId")
        val trackId = if (trackValue == null || trackValue == JSONObject.NULL) null else
            (trackValue as? String)?.takeIf(String::isNotBlank)
                ?: throw IllegalArgumentException("Invalid Gateway Bloodhound track ID")
        val target = payload.optJSONObject("target")?.let(::parseTarget)
        if (active) {
            require(trackId.isUuid() && target != null && target.valid()) { "Invalid active Gateway Bloodhound state" }
        } else {
            require(trackId == null && target == null) { "Invalid inactive Gateway Bloodhound state" }
        }
        return State(revision, active, trackId, target)
    }

    private fun Target.toJson() = JSONObject()
        .put("uid", uid).put("callsign", callsign).put("lat", latitude)
        .put("lon", longitude).put("hae", hae)

    companion object {
        const val VERSION = 1
        const val COMMAND = "gateway_bloodhound_command"
        const val STATE = "gateway_bloodhound_state"
        const val RESULT = "gateway_bloodhound_result"
        const val MAX_MESSAGE_BYTES = 16 * 1024
        private const val MAX_PENDING_COMMANDS = 32
        private const val COMMAND_TIMEOUT_MS = 10_000L

        private fun parseTarget(json: JSONObject): Target {
            fun text(name: String): String = json.optString(name).also {
                require(it.isNotBlank() && it.length <= 512 && !it.any(Char::isISOControl)) {
                    "Invalid target $name"
                }
            }
            fun number(name: String, optional: Boolean = false): Double {
                if (optional && (!json.has(name) || json.isNull(name))) return 0.0
                return (json.opt(name) as? Number)?.toDouble()
                    ?.also { require(it.isFinite()) { "Invalid target $name" } }
                    ?: throw IllegalArgumentException("Invalid target $name")
            }
            return Target(text("uid"), text("callsign"), number("lat"), number("lon"), number("hae", optional = true))
        }

        private fun String?.isUuid(): Boolean =
            this != null && runCatching { UUID.fromString(this).toString().equals(this, ignoreCase = true) }.getOrDefault(false)
    }
}
