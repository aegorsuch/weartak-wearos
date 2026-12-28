package com.aitech.weartak_civ.integration.plugin

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import com.aitech.weartak_civ.presentation.PluginLogShareActivity
import com.aitech.weartak_civ.presentation.PluginLogShareReviewRegistry
import com.weartak.plugin.sdk.logshare.v1.IPluginLogShareHostV1
import com.weartak.plugin.sdk.logshare.v1.LogShareContractV1 as C
import com.weartak.plugin.sdk.logshare.v1.LogShareRequestV1
import com.weartak.plugin.sdk.logshare.v1.LogShareReviewV1
import com.weartak.plugin.sdk.logshare.v1.LogShareStatusV1
import com.weartak.plugin.sdk.logshare.v1.LogShareValidatorV1
import com.weartak.plugin.sdk.validation.ContractValidationResult
import java.util.UUID

internal class HostPluginLogShareV1(
    private val context: Context,
    private val expectedUid: Int,
    private val sessionActive: () -> Boolean,
    private val callerUid: () -> Int = Binder::getCallingUid,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : IPluginLogShareHostV1.Stub() {
    private val lock = Any()
    @Volatile private var closed = false
    @VisibleForTesting
    internal val staging = PluginLogShareStaging({ active() }, handler)
    private data class Capability(val token: String, val intent: PendingIntent, val expires: Long)
    private val capabilities = mutableMapOf<String, Capability>()

    override fun stage(request: LogShareRequestV1?, payload: ParcelFileDescriptor?): Int {
        accessError()?.let { return it }
        if (Build.VERSION.SDK_INT < C.MIN_REVIEW_API) return C.UNSUPPORTED
        if (request == null) return C.INVALID_REQUEST
        if (request.payloadLengthBytes > C.MAX_LOG_BYTES) return C.TOO_LARGE
        if (LogShareValidatorV1.validateRequest(request) is ContractValidationResult.Err) return C.INVALID_REQUEST
        val identity = Binder.clearCallingIdentity()
        return try {
            when (staging.stage(request.requestId, request.payloadLengthBytes, payload)) {
                PluginLogShareStaging.Result.ACCEPTED -> C.ACCEPTED
                PluginLogShareStaging.Result.INVALID -> C.INVALID_REQUEST
                PluginLogShareStaging.Result.TOO_LARGE -> C.TOO_LARGE
                PluginLogShareStaging.Result.REPLAYED -> C.REPLAYED_REQUEST
                PluginLogShareStaging.Result.BUSY -> C.BUSY
                PluginLogShareStaging.Result.INACTIVE -> C.INACTIVE
                else -> C.FAILED
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun getStatus(requestId: String?): LogShareStatusV1 {
        val id = requestId.orEmpty()
        accessError()?.let { return LogShareStatusV1(id, it) }
        if (!validId(id)) return LogShareStatusV1(id, C.INVALID_REQUEST)
        val state = staging.sessions.status(id) ?: return LogShareStatusV1(id, C.NOT_FOUND)
        return LogShareStatusV1(id, C.OK, when (state) {
            PluginLogShareSessions.State.STAGING -> C.STAGING
            PluginLogShareSessions.State.READY -> C.READY
            PluginLogShareSessions.State.REVIEWING -> C.REVIEWING
            PluginLogShareSessions.State.SENDING -> C.SENDING
            PluginLogShareSessions.State.RECEIVED -> C.RECEIVED
            PluginLogShareSessions.State.REJECTED -> C.REJECTED
            PluginLogShareSessions.State.UNCONFIRMED -> C.UNCONFIRMED
            PluginLogShareSessions.State.FAILED -> C.TRANSFER_FAILED
            PluginLogShareSessions.State.CANCELLED -> C.CANCELLED
            PluginLogShareSessions.State.EXPIRED -> C.STAGE_EXPIRED
        })
    }

    override fun getReview(requestId: String?): LogShareReviewV1 {
        val id = requestId.orEmpty()
        accessError()?.let { return LogShareReviewV1(id, it) }
        if (Build.VERSION.SDK_INT < C.MIN_REVIEW_API) return LogShareReviewV1(id, C.UNSUPPORTED)
        if (!validId(id)) return LogShareReviewV1(id, C.INVALID_REQUEST)
        val identity = Binder.clearCallingIdentity()
        try {
            synchronized(lock) {
                if (!active()) return LogShareReviewV1(id, C.INACTIVE)
                val state = staging.sessions.status(id) ?: return LogShareReviewV1(id, C.NOT_FOUND)
                if (state == PluginLogShareSessions.State.EXPIRED) {
                    removeCapability(id)
                    return LogShareReviewV1(id, C.EXPIRED)
                }
                if (state != PluginLogShareSessions.State.READY) return LogShareReviewV1(id, C.NOT_READY)
                capabilities[id]?.let { return LogShareReviewV1(id, C.OK, it.intent, it.expires) }
                val expires = staging.sessions.expiry(id) ?: return LogShareReviewV1(id, C.EXPIRED)
                val token = UUID.randomUUID().toString()
                val intent = Intent(context, PluginLogShareActivity::class.java).apply {
                    data = Uri.Builder().scheme("weartak-logshare").authority("review").appendPath(token).build()
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val pending = try {
                    PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                } catch (error: SecurityException) {
                    android.util.Log.w("PluginLogShare", "Unable to create review capability", error)
                    return LogShareReviewV1(id, C.UNAVAILABLE)
                } catch (error: IllegalStateException) {
                    android.util.Log.w("PluginLogShare", "Unable to create review capability", error)
                    return LogShareReviewV1(id, C.UNAVAILABLE)
                }
                val capability = Capability(token, pending, expires)
                capabilities[id] = capability
                PluginLogShareReviewRegistry.put(token, PluginLogShareReviewRegistry.Entry(staging, id))
                handler.postDelayed({
                    synchronized(lock) {
                        if (capabilities[id] === capability) removeCapability(id)
                    }
                }, (expires - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                return LogShareReviewV1(id, C.OK, pending, expires)
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun cancel(requestId: String?): Int {
        val id = requestId.orEmpty()
        accessError()?.let { return it }
        if (!validId(id)) return C.INVALID_REQUEST
        val identity = Binder.clearCallingIdentity()
        try {
            synchronized(lock) {
                val result = staging.cancel(id)
                if (result == PluginLogShareStaging.Result.ACCEPTED) removeCapability(id)
                return when (result) {
                    PluginLogShareStaging.Result.ACCEPTED -> C.OK
                    PluginLogShareStaging.Result.NOT_FOUND -> C.NOT_FOUND
                    PluginLogShareStaging.Result.INACTIVE -> C.INACTIVE
                    PluginLogShareStaging.Result.TOO_LATE -> C.TOO_LATE
                    else -> C.FAILED
                }
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            capabilities.keys.toList().forEach(::removeCapability)
            staging.close()
        }
    }

    private fun removeCapability(id: String) {
        capabilities.remove(id)?.let {
            it.intent.cancel()
            PluginLogShareReviewRegistry.remove(it.token)
        }
    }

    private fun active() = !closed && sessionActive()
    private fun accessError(): Int? = when {
        callerUid() != expectedUid -> C.UNAUTHORIZED
        !active() -> C.INACTIVE
        else -> null
    }
    private fun validId(id: String) = REQUEST_ID.matches(id)

    companion object {
        private val REQUEST_ID = Regex("[A-Za-z0-9._:/-]{1,128}")
    }
}
