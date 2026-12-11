package com.aitech.weartak_civ.integration.plugin

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * Package-level state of the LACE plugin (installed, enabled, signature verified).
 * Transient binder disconnects do not change it; disable/uninstall/verification failure clears it.
 */
internal object LacePluginAvailability {
    const val PACKAGE = "com.weartak.plugin.lace"
    private val mutableUsable = MutableStateFlow(false)
    val usable = mutableUsable.asStateFlow()
    private val mutableUpdates = MutableStateFlow(0L)
    val updates = mutableUpdates.asStateFlow()
    val mutationLock = Mutex()
    private var generation = 0L
    private var revision: Long? = null
    private var mutationInProgress = false
    private var persistenceUncertain = false
    private val ownershipLock = Any()
    private var owner: Any? = null

    fun <T> withOwnership(action: () -> T): T = synchronized(ownershipLock, action)
    fun acquire(token: Any) = withOwnership { owner = token }
    fun owns(token: Any): Boolean = withOwnership { owner === token }
    fun release(token: Any) {
        withOwnership { if (owner === token) owner = null }
    }
    fun activate(token: Any): Boolean = withOwnership {
        if (owner !== token) return@withOwnership false
        setUsable(true)
        true
    }
    fun reject(token: Any) {
        withOwnership {
            if (owner === token) {
                setUsable(false)
                owner = null
            }
        }
    }

    fun setUsable(value: Boolean) = withOwnership {
        synchronized(this) {
            if (mutableUsable.value != value) {
                generation++
                mutableUsable.value = value
                mutableUpdates.value = generation
            }
        }
    }

    @Synchronized fun beginMutation() {
        check(!mutationInProgress)
        mutationInProgress = true
        generation++
        mutableUpdates.value = generation
    }

    @Synchronized fun finishMutation(persistedRevision: Long?) {
        revision = persistedRevision
        persistenceUncertain = persistedRevision == null
        mutationInProgress = false
        generation++
        mutableUpdates.value = generation
    }

    @Synchronized fun capture(persistedRevision: Long, packageUsable: Boolean): Long {
        if (mutationInProgress || persistenceUncertain || mutableUsable.value != packageUsable) return -1L
        if (revision == null) revision = persistedRevision
        if (revision != persistedRevision) return -1L
        return generation
    }

    @Synchronized fun isCurrent(token: Long?): Boolean =
        token == null || (!mutationInProgress && !persistenceUncertain && token == generation)

    @Synchronized fun isSettled(): Boolean = !mutationInProgress && !persistenceUncertain
}
