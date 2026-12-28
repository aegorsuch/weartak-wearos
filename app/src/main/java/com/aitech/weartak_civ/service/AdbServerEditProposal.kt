package com.aitech.weartak_civ.service

import android.content.Context
import android.os.SystemClock
import com.aitech.weartak_civ.data.DataRepository.TakServerItem
import com.aitech.weartak_civ.data.takserver.TakServerEndpointIdentity

internal object AdbServerEditProposal {
    private const val LIFETIME_MS = 5 * 60_000L
    private val lock = Any()
    private var pending: Proposal? = null

    internal class Proposal(
        val serverId: String,
        val originalEndpoint: String,
        val address: String,
        val port: Int,
        val generation: String,
        val expiresAt: Long,
    )

    fun select(
        servers: List<TakServerItem>,
        name: String,
        address: String,
        port: Int,
        newAddress: String,
        newPort: Int,
        generation: String,
    ): Proposal? {
        val original = TakServerEndpointIdentity.key(address, port)
        val destination = TakServerEndpointIdentity.key(newAddress, newPort)
        if (original == destination || servers.any { TakServerEndpointIdentity.key(it) == destination }) return null
        val server = servers.singleOrNull {
            it.name.trim().equals(name.trim(), ignoreCase = true) &&
                TakServerEndpointIdentity.key(it) == original
        } ?: return null
        val id = server.serverId?.takeIf { it.isNotBlank() } ?: return null
        if (servers.count { it.serverId == id } != 1) return null
        return Proposal(id, original, newAddress.trim(), newPort, generation,
            SystemClock.elapsedRealtime() + LIFETIME_MS)
    }

    fun stage(proposal: Proposal) = synchronized(lock) {
        pending = proposal
    }

    fun take(context: Context, server: TakServerItem): Proposal? = synchronized(lock) {
        val proposal = pending ?: return@synchronized null
        if (SystemClock.elapsedRealtime() >= proposal.expiresAt ||
            !AdbTestControls.isActive(context, proposal.generation)) {
            pending = null
            return@synchronized null
        }
        if (server.serverId != proposal.serverId ||
            TakServerEndpointIdentity.key(server) != proposal.originalEndpoint) return@synchronized null
        pending = null
        proposal
    }

    fun clear() = synchronized(lock) { pending = null }
}
