package com.aitech.weartak_civ.integration.plugin

import android.database.sqlite.SQLiteException
import android.util.Log
import java.io.IOException
import java.util.concurrent.Semaphore

/**
 * Serializes durable ingress across bindings for one host store. The owner must use one
 * coordinator per store and supply independently verified, non-rollbackable integrity.
 * The default is closed: a readable SQLite database alone is not proof of intact history.
 */
internal class DurableIngressCoordinator(
    private val ingress: DurableChatIngress,
    private val storeIntact: () -> Boolean = { false },
) {
    private val gate = Semaphore(1)
    private var uncertain = false

    fun receive(request: DurableChatIngress.Request): DurableChatIngress.Result =
        execute { ingress.receive(request) }

    fun getReceipt(key: DurableIngressJournal.Key, fingerprint: String): DurableChatIngress.Result =
        execute { ingress.getReceipt(key, fingerprint) }

    private fun execute(operation: () -> DurableChatIngress.Result): DurableChatIngress.Result {
        if (!gate.tryAcquire()) return DurableChatIngress.Result.Uncertain
        try {
            if (uncertain) return DurableChatIngress.Result.Uncertain
            return try {
                if (!storeIntact()) DurableChatIngress.Result.Uncertain else operation()
            } catch (_: SQLiteException) {
                uncertain = true
                Log.e(TAG, "Durable ingress storage outcome uncertain")
                DurableChatIngress.Result.Uncertain
            } catch (_: IllegalStateException) {
                uncertain = true
                Log.e(TAG, "Durable ingress outcome uncertain")
                DurableChatIngress.Result.Uncertain
            } catch (_: IOException) {
                uncertain = true
                Log.e(TAG, "Durable ingress storage unavailable")
                DurableChatIngress.Result.Uncertain
            } catch (_: SecurityException) {
                uncertain = true
                Log.e(TAG, "Durable ingress storage access denied")
                DurableChatIngress.Result.Uncertain
            }
        } finally {
            gate.release()
        }
    }

    private companion object {
        const val TAG = "WearTAK-DurableIngress"
    }
}
