package com.aitech.weartak_civ.integration.plugin

internal class PluginLogShareSessions(
    private val clock: () -> Long,
    private val lifetimeMs: Long,
) {
    enum class State {
        STAGING, READY, REVIEWING, SENDING, RECEIVED, REJECTED, UNCONFIRMED,
        FAILED, CANCELLED, EXPIRED
    }

    enum class ReserveResult { ACCEPTED, REPLAYED, BUSY, CLOSED }

    private class Entry(val expiresAt: Long) {
        var state = State.STAGING
        var bytes: ByteArray? = null
    }

    private val entries = LinkedHashMap<String, Entry>()
    private var closed = false

    @Synchronized
    fun reserve(id: String): ReserveResult {
        expire()
        if (closed) return ReserveResult.CLOSED
        if (id in entries) return ReserveResult.REPLAYED
        if (entries.size >= 128 || entries.values.any { it.state in activeStates }) return ReserveResult.BUSY
        entries[id] = Entry(clock() + lifetimeMs)
        return ReserveResult.ACCEPTED
    }

    @Synchronized
    fun staged(id: String, payload: ByteArray): Boolean {
        expire()
        val entry = entries[id]
        if (closed || entry?.state != State.STAGING) {
            payload.fill(0)
            return false
        }
        entry.bytes = payload
        entry.state = State.READY
        return true
    }

    @Synchronized
    fun startReview(id: String): Boolean {
        expire()
        val entry = entries[id] ?: return false
        if (closed || entry.state != State.READY) return false
        entry.state = State.REVIEWING
        return true
    }

    @Synchronized
    fun beginSend(id: String): ByteArray? {
        expire()
        val entry = entries[id] ?: return null
        if (closed || entry.state != State.REVIEWING) return null
        val payload = entry.bytes ?: return null
        entry.bytes = null
        entry.state = State.SENDING
        return payload
    }

    @Synchronized
    fun finish(id: String, state: State): Boolean {
        require(state in setOf(State.RECEIVED, State.REJECTED, State.UNCONFIRMED, State.FAILED))
        val entry = entries[id] ?: return false
        if (entry.state != State.SENDING && !(state == State.FAILED && entry.state == State.STAGING)) return false
        finish(entry, state)
        return true
    }

    @Synchronized
    fun cancel(id: String): Boolean {
        expire()
        val entry = entries[id] ?: return false
        if (entry.state !in cancellableStates) return false
        finish(entry, State.CANCELLED)
        return true
    }

    @Synchronized
    fun status(id: String): State? {
        expire()
        return entries[id]?.state
    }

    @Synchronized
    fun expiry(id: String): Long? {
        expire()
        return entries[id]?.takeIf { it.state == State.READY }?.expiresAt
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        entries.values.forEach {
            when (it.state) {
                in cancellableStates -> finish(it, State.CANCELLED)
                State.SENDING -> finish(it, State.UNCONFIRMED)
                else -> Unit
            }
        }
    }

    private fun expire() {
        val now = clock()
        entries.values.filter { it.state in cancellableStates && now >= it.expiresAt }
            .forEach { finish(it, State.EXPIRED) }
    }

    private fun finish(entry: Entry, state: State) {
        entry.bytes?.fill(0)
        entry.bytes = null
        entry.state = state
    }

    companion object {
        private val cancellableStates = setOf(State.STAGING, State.READY, State.REVIEWING)
        private val activeStates = cancellableStates + State.SENDING
    }
}
