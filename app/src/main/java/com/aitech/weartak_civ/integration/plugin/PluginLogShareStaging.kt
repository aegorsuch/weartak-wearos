package com.aitech.weartak_civ.integration.plugin

import android.os.Handler
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore

internal class PluginLogShareStaging(
    private val authorized: () -> Boolean,
    private val handler: Handler,
) {
    enum class Result { ACCEPTED, INVALID, TOO_LARGE, REPLAYED, BUSY, INACTIVE, FAILED, TOO_LATE, NOT_FOUND }

    val sessions = PluginLogShareSessions(SystemClock::elapsedRealtime, LIFETIME_MS)
    private val lock = Any()
    private val descriptors = mutableMapOf<String, ParcelFileDescriptor>()
    private var closed = false

    fun isAuthorized(): Boolean = authorized()

    fun stage(id: String, length: Long, input: ParcelFileDescriptor?): Result {
        if (!authorized()) return Result.INACTIVE
        if (length < 1) return Result.INVALID
        if (length > PluginLogSnapshot.MAX_BYTES) return Result.TOO_LARGE
        if (!REQUEST_ID.matches(id)) return Result.INVALID
        if (sessions.status(id) != null) return Result.REPLAYED
        if (input == null) return Result.INVALID
        val duplicate = try {
            val fd = input.fileDescriptor
            val stat = Os.fstat(fd)
            val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
            if (!OsConstants.S_ISREG(stat.st_mode) || flags and OsConstants.O_ACCMODE != OsConstants.O_RDONLY)
                return Result.INVALID
            ParcelFileDescriptor.dup(fd)
        } catch (error: ErrnoException) {
            Log.w(TAG, "Plugin log descriptor rejected", error)
            return Result.INVALID
        } catch (error: IOException) {
            Log.w(TAG, "Plugin log descriptor unavailable", error)
            return Result.INVALID
        }
        if (!stagingSlot.tryAcquire()) {
            duplicate.close()
            return Result.BUSY
        }
        val reserved = sessions.reserve(id)
        if (reserved != PluginLogShareSessions.ReserveResult.ACCEPTED) {
            duplicate.close()
            stagingSlot.release()
            return when (reserved) {
                PluginLogShareSessions.ReserveResult.REPLAYED -> Result.REPLAYED
                PluginLogShareSessions.ReserveResult.BUSY -> Result.BUSY
                PluginLogShareSessions.ReserveResult.CLOSED -> Result.INACTIVE
                PluginLogShareSessions.ReserveResult.ACCEPTED -> error("Already handled")
            }
        }
        synchronized(lock) {
            if (closed) {
                duplicate.close()
                stagingSlot.release()
                sessions.cancel(id)
                return Result.INACTIVE
            }
            descriptors[id] = duplicate
        }
        handler.postDelayed({
            sessions.status(id)
            closeDescriptor(id)
        }, LIFETIME_MS)
        try {
            worker.execute {
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(duplicate).use { stream ->
                        val bytes = PluginLogSnapshot.read(stream, length.toInt())
                        if (!authorized()) {
                            bytes.fill(0)
                            sessions.cancel(id)
                        } else {
                            sessions.staged(id, bytes)
                        }
                    }
                } catch (error: IOException) {
                    Log.w(TAG, "Plugin log staging failed", error)
                    sessions.finish(id, PluginLogShareSessions.State.FAILED)
                } finally {
                    synchronized(lock) { descriptors.remove(id, duplicate) }
                    stagingSlot.release()
                }
            }
        } catch (error: RejectedExecutionException) {
            closeDescriptor(id)
            stagingSlot.release()
            sessions.finish(id, PluginLogShareSessions.State.FAILED)
            return Result.FAILED
        }
        return Result.ACCEPTED
    }

    fun cancel(id: String): Result {
        if (!authorized()) return Result.INACTIVE
        val state = sessions.status(id) ?: return Result.NOT_FOUND
        if (state == PluginLogShareSessions.State.SENDING) return Result.TOO_LATE
        if (sessions.cancel(id)) {
            closeDescriptor(id)
            return Result.ACCEPTED
        }
        return Result.TOO_LATE
    }

    fun close() {
        val open = synchronized(lock) {
            closed = true
            descriptors.values.toList().also { descriptors.clear() }
        }
        sessions.close()
        open.forEach {
            try { it.close() } catch (error: IOException) {
                Log.w(TAG, "Unable to close plugin log descriptor", error)
            }
        }
    }

    private fun closeDescriptor(id: String) {
        val descriptor = synchronized(lock) { descriptors.remove(id) } ?: return
        try { descriptor.close() } catch (error: IOException) {
            Log.w(TAG, "Unable to close plugin log descriptor", error)
        }
    }

    companion object {
        private const val TAG = "PluginLogShare"
        private const val LIFETIME_MS = 300_000L
        private val REQUEST_ID = Regex("[A-Za-z0-9._:/-]{1,128}")
        private val worker = Executors.newSingleThreadExecutor()
        private val stagingSlot = Semaphore(1)
    }
}
