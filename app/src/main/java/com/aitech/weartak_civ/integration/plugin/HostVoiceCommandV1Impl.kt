package com.aitech.weartak_civ.integration.plugin

import android.os.Binder
import com.aitech.weartak_civ.WearTakApplication
import com.weartak.plugin.sdk.commands.v1.IVoiceCommandHostV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandArgumentSpecV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandArgumentV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandCatalogV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as C
import com.weartak.plugin.sdk.commands.v1.VoiceCommandProvenanceV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandResultV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandValidatorV1 as Validator
import com.weartak.plugin.sdk.validation.ContractValidationResult
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal class HostVoiceCommandV1Impl(
    private val app: WearTakApplication,
    private val coordinator: PluginSettingsCoordinator,
    private val expectedUid: Int,
    private val sessionActive: () -> Boolean,
    private val confirmationsAvailable: () -> Boolean = { HostCommandConfirmations.available(app) },
    private val queueConfirmation: (Any, String, String, suspend () -> HostCommandResult) -> Boolean =
        { owner, title, details, execute -> HostCommandConfirmations.enqueue(app, owner, title, details, execute) },
    private val cancelConfirmations: (Any) -> Unit = { HostCommandConfirmations.cancelOwner(app, it) },
) : IVoiceCommandHostV1.Stub() {
    private val adapter = HostCommandCatalog(app, coordinator, HostCommandConfirmation { _, _, _ -> false }) { active() }
    private val lock = Any()
    @Volatile private var closed = false
    private var snapshot: Snapshot? = null
    private val requests = mutableMapOf<String, Pair<VoiceCommandRequestV1, VoiceCommandResultV1>>()

    private data class Entry(val local: HostCommand, val wire: VoiceCommandV1)
    private data class Snapshot(
        val revision: String,
        val entries: List<Entry>,
        val cursors: Map<String, Int>,
    )

    override fun getCatalog(cursor: String?): VoiceCommandCatalogV1 = synchronized(lock) {
        if (!authorized()) return@synchronized VoiceCommandCatalogV1(C.UNAUTHORIZED)
        if (!active()) return@synchronized VoiceCommandCatalogV1(C.INACTIVE)
        val identity = Binder.clearCallingIdentity()
        try {
            val entries = readEntries() ?: return@synchronized VoiceCommandCatalogV1(C.FAILED)
            if (!active()) return@synchronized VoiceCommandCatalogV1(C.INACTIVE)
            val current = if (cursor == null) {
                val offsets = (C.MAX_COMMANDS_PER_PAGE until entries.size step C.MAX_COMMANDS_PER_PAGE)
                    .associateBy({ UUID.randomUUID().toString() }, { it })
                Snapshot(UUID.randomUUID().toString(), entries, offsets).also { snapshot = it }
            } else {
                val previous = snapshot ?: return@synchronized VoiceCommandCatalogV1(C.STALE_CATALOG)
                if (previous.entries != entries || cursor !in previous.cursors) {
                    snapshot = null
                    return@synchronized VoiceCommandCatalogV1(C.STALE_CATALOG)
                }
                previous
            }
            val offset = if (cursor == null) 0 else current.cursors.getValue(cursor)
            val end = minOf(offset + C.MAX_COMMANDS_PER_PAGE, current.entries.size)
            val page = VoiceCommandCatalogV1(C.OK, current.revision,
                current.entries.subList(offset, end).map { it.wire },
                current.cursors.entries.firstOrNull { it.value == end }?.key)
            if (Validator.validateCatalog(page) is ContractValidationResult.Err) {
                snapshot = null
                VoiceCommandCatalogV1(C.FAILED)
            } else page
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun invoke(request: VoiceCommandRequestV1): VoiceCommandResultV1 = synchronized(lock) {
        fun result(code: Int) = VoiceCommandResultV1(request.requestId, request.commandId, code)
        if (!authorized()) return@synchronized result(C.UNAUTHORIZED)
        if (!active()) return@synchronized result(C.INACTIVE)
        if (Validator.validateRequest(request) is ContractValidationResult.Err) {
            return@synchronized result(C.INVALID_REQUEST)
        }
        requests[request.requestId]?.let { (prior, response) ->
            return@synchronized if (prior == request) response else result(C.INVALID_REQUEST)
        }
        if (requests.size >= MAX_REQUESTS) return@synchronized result(C.BUSY)
        requests[request.requestId] = request to result(C.OUTCOME_UNKNOWN)
        fun record(code: Int): VoiceCommandResultV1 =
            result(code).also { requests[request.requestId] = request to it }
        val identity = Binder.clearCallingIdentity()
        try {
            val current = snapshot ?: return@synchronized record(C.STALE_CATALOG)
            val entries = readEntries() ?: return@synchronized record(C.FAILED)
            if (!active()) return@synchronized record(C.INACTIVE)
            if (current.revision != request.catalogRevision || current.entries != entries) {
                snapshot = null
                return@synchronized record(C.STALE_CATALOG)
            }
            val entry = current.entries.firstOrNull { it.wire.commandId == request.commandId }
                ?: return@synchronized record(C.NOT_FOUND)
            if (!entry.wire.enabled) return@synchronized record(C.DISABLED)
            if (Validator.validateInvocation(request, entry.wire.copy(confirmationRequired = false),
                    current.revision) is ContractValidationResult.Err) {
                return@synchronized record(C.INVALID_REQUEST)
            }
            val response = if (entry.wire.confirmationRequired) {
                val arguments = request.arguments.associate { it.name to requireNotNull(it.stringValue) }
                if (!adapter.validArguments(entry.local, arguments)) return@synchronized record(C.INVALID_REQUEST)
                val prepared = adapter.prepareConfirmation(entry.local) ?: return@synchronized record(C.NOT_FOUND)
                val details = confirmationDetails(prepared, arguments)
                val queued = queueConfirmation(this, entry.wire.label, details) {
                    synchronized(lock) {
                        if (!active() || readEntries() != current.entries) {
                            HostCommandResult.Unavailable("Command or session changed")
                        } else {
                            runBlocking { adapter.dispatchApproved(prepared, arguments) }
                        }
                    }
                }
                result(if (queued) C.CONFIRMATION_REQUIRED else C.FAILED)
            } else {
                resultFor(request, entry, runBlocking { adapter.dispatch(entry.local.id) })
            }
            val checked = if (Validator.validateResult(response, request, entry.wire) is ContractValidationResult.Ok)
                response else result(C.OUTCOME_UNKNOWN)
            requests[request.requestId] = request to checked
            checked
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun readEntries(): List<Entry>? {
        val catalog = runBlocking { adapter.catalog() }
        if (catalog.unavailablePlugins.isNotEmpty()) return null
        val canConfirm = confirmationsAvailable()
        val entries = catalog.commands.filter { !it.confirmationRequired || canConfirm }.map { command ->
            val id = when (val localId = command.id) {
                is HostCommandId.BuiltIn ->
                    if (localId.key == "open.map") "builtin.map.open" else "builtin.${localId.key}"
                is HostCommandId.PluginAction -> "plugin.${digest("${localId.pluginId}\u0000${localId.cardId}")}"
            }
            val pluginId = (command.id as? HostCommandId.PluginAction)?.pluginId
            val output = when ((command.id as? HostCommandId.BuiltIn)?.key) {
                "query.callsign", "query.team", "query.role", "query.route_session" -> C.TYPE_STRING
                "query.battery" -> C.TYPE_LONG
                else -> null
            }
            val wire = VoiceCommandV1(
                commandId = id,
                source = if (pluginId == null) C.SOURCE_BUILT_IN else C.SOURCE_PLUGIN,
                sourcePluginId = pluginId,
                sourceLabel = pluginId ?: "WearTAK",
                label = command.label,
                arguments = command.arguments.map {
                    VoiceCommandArgumentSpecV1(it.name, it.label, C.TYPE_STRING, true)
                },
                confirmationRequired = command.confirmationRequired,
                enabled = command.enabled,
                readOnly = command.readOnly,
                outputs = output?.let { listOf(VoiceCommandArgumentSpecV1("value", command.label, it, true)) }
                    ?: emptyList(),
            )
            Entry(command, wire)
        }
        if (entries.map { it.wire.commandId }.toSet().size != entries.size ||
            entries.any { Validator.validateCommand(it.wire) is ContractValidationResult.Err }
        ) return null
        return entries
    }

    private fun resultFor(request: VoiceCommandRequestV1, entry: Entry, result: HostCommandResult): VoiceCommandResultV1 {
        val value = when (result) {
            is HostCommandResult.TextValue -> VoiceCommandArgumentV1("value", C.TYPE_STRING, stringValue = result.value)
            is HostCommandResult.IntegerValue -> VoiceCommandArgumentV1("value", C.TYPE_LONG, longValue = result.value.toLong())
            else -> null
        }
        val code = when {
            value != null -> C.OK
            result == HostCommandResult.Completed -> C.ACCEPTED
            else -> C.FAILED
        }
        val provenance = if (value == null) emptyList() else listOf(
            VoiceCommandProvenanceV1(entry.wire.commandId, entry.wire.label,
                digest("${entry.wire.commandId}\u0000${value.stringValue ?: value.longValue}")),
        )
        return VoiceCommandResultV1(request.requestId, request.commandId, code,
            values = listOfNotNull(value), provenance = provenance)
    }

    private fun confirmationDetails(command: HostCommand, arguments: Map<String, String>): String {
        val snapshot = command.actionSnapshot
        return buildString {
            append(snapshot?.title ?: command.label)
            snapshot?.let { append("\n").append(it.actionLabel) }
            snapshot?.subtitle?.takeIf(String::isNotBlank)?.let { append("\n").append(it) }
            snapshot?.args?.toSortedMap()?.forEach { (key, value) ->
                append("\n").append(key).append(": ").append(value.orEmpty())
            }
            command.markerSnapshot?.let { append("\n").append(it.title).append("\n").append(it.uid) }
            command.arguments.forEach { append("\n").append(it.label).append(": ").append(arguments.getValue(it.name)) }
        }
    }

    private fun authorized() = Binder.getCallingUid() == expectedUid
    private fun active() = !closed && sessionActive()

    fun close() {
        closed = true
        cancelConfirmations(this)
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_REQUESTS = 1024
    }
}
