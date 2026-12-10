package com.aitech.weartak_civ.integration.plugin

import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

/**
 * Synchronous Binder calls cannot be interrupted safely. Retain their slots until they
 * actually return: no timeout-driven replacement threads, queues, or overlapping generations.
 */
internal object PluginLifecycleWork {
    class CleanupReservation {
        var deathWatch: Pair<IBinder, IBinder.DeathRecipient>? = null
    }

    private val packages = ConcurrentHashMap.newKeySet<String>()
    private val cleanupLock = Any()
    private val pendingCleanup = mutableMapOf<String, MutableSet<CleanupReservation>>()
    private val workers = ThreadPoolExecutor(0, 4, 30, TimeUnit.SECONDS, SynchronousQueue(), { task ->
        Thread(task, "WearTAK-PluginLifecycle").apply { isDaemon = true }
    })

    fun isBusy(packageName: String): Boolean =
        packageName in packages || synchronized(cleanupLock) { !pendingCleanup[packageName].isNullOrEmpty() }

    fun reserveCleanup(packageName: String): CleanupReservation = synchronized(cleanupLock) {
        CleanupReservation().also { pendingCleanup.getOrPut(packageName) { mutableSetOf() }.add(it) }
    }

    fun finishCleanup(packageName: String, reservation: CleanupReservation): Boolean {
        val watch = synchronized(cleanupLock) {
            val pending = pendingCleanup[packageName] ?: return false
            if (!pending.remove(reservation)) return false
            if (pending.isEmpty()) pendingCleanup.remove(packageName)
            reservation.deathWatch.also { reservation.deathWatch = null }
        }
        if (watch != null && watch.first.isBinderAlive) {
            runCatching { watch.first.unlinkToDeath(watch.second, 0) }
                .onFailure { Log.w("PluginLifecycle", "Cleanup death watch removal failed pkg=$packageName", it) }
        }
        return true
    }

    fun finishCleanupWhenBinderDies(
        packageName: String,
        reservation: CleanupReservation,
        binder: IBinder,
        onFinished: () -> Unit,
    ) {
        val recipient = IBinder.DeathRecipient {
            if (!binder.isBinderAlive && finishCleanup(packageName, reservation)) onFinished()
        }
        var registrationError: RemoteException? = null
        synchronized(cleanupLock) {
            if (pendingCleanup[packageName]?.contains(reservation) != true) return
            reservation.deathWatch = binder to recipient
            try {
                binder.linkToDeath(recipient, 0)
            } catch (error: RemoteException) {
                registrationError = error
            }
        }
        if (!binder.isBinderAlive) {
            recipient.binderDied()
        } else if (registrationError != null) {
            Log.e("PluginLifecycle", "Cleanup death watch registration failed pkg=$packageName", registrationError)
        }
    }

    internal fun clearCleanupReservationsForTest(packageName: String) {
        val reservations = synchronized(cleanupLock) { pendingCleanup[packageName]?.toList().orEmpty() }
        reservations.forEach { finishCleanup(packageName, it) }
    }

    fun execute(packageName: String, work: () -> Unit): Boolean {
        if (!packages.add(packageName)) return false
        try {
            workers.execute {
                try {
                    work()
                } finally {
                    packages.remove(packageName)
                }
            }
            return true
        } catch (_: RejectedExecutionException) {
            packages.remove(packageName)
            Log.w("PluginLifecycle", "Lifecycle workers busy; rejected pkg=$packageName")
            return false
        }
    }
}
