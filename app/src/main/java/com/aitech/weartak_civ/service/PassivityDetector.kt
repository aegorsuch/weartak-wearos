package com.aitech.weartak_civ.service

import kotlin.math.exp
import kotlin.math.sqrt

internal class PassivityDetector {
    enum class Level { NONE, WARNING, ALERT }

    var level = Level.NONE
        private set
    private var tracking = false
    private var lastSampleMs: Long? = null
    private var stillSinceMs: Long? = null
    private var gravity: DoubleArray? = null
    private var motionSamples = 0
    private var acceptedSamples = 0L
    private var rejectedSamples = 0L
    private var inputResets = 0L
    private var motionResets = 0L
    private var lastResetReason = "none"
    private var lastRejection = "none"
    private var warnAfterMs = WARN_AFTER_MS
    private var alertAfterMs = ALERT_AFTER_MS

    fun setTimeouts(warningMinutes: Int, alertMinutes: Int) {
        require(warningMinutes in 1..1439 && alertMinutes in 2..1440 && warningMinutes < alertMinutes)
        warnAfterMs = warningMinutes * 60_000L
        alertAfterMs = alertMinutes * 60_000L
    }

    fun setTracking(enabled: Boolean, worn: Boolean?) {
        tracking = enabled && worn == true
        if (!tracking) {
            level = Level.NONE
            lastSampleMs = null
            resetInput("tracking_disabled")
        }
    }

    fun sample(timestampMs: Long, nowMs: Long, x: Float, y: Float, z: Float) {
        if (!tracking) return
        val previous = lastSampleMs
        val rejection = when {
            !x.isFinite() || !y.isFinite() || !z.isFinite() -> "non_finite_sample"
            timestampMs < 0 -> "negative_timestamp"
            timestampMs > nowMs -> "future_timestamp"
            nowMs - timestampMs > MAX_SAMPLE_GAP_MS -> "stale_sample"
            previous != null && timestampMs <= previous -> "out_of_order_sample"
            else -> null
        }
        if (rejection != null) {
            rejectedSamples++
            lastRejection = rejection
            resetInput(rejection)
            return
        }
        if (previous != null && timestampMs - previous > MAX_SAMPLE_GAP_MS) resetInput("sample_gap")
        acceptedSamples++
        lastSampleMs = timestampMs
        val baseline = gravity
        if (baseline == null) {
            gravity = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())
            stillSinceMs = timestampMs
            return
        }
        val alpha = exp(-(timestampMs - requireNotNull(previous)).toDouble() / 800.0)
        val values = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())
        var energy = 0.0
        for (axis in 0..2) {
            baseline[axis] = alpha * baseline[axis] + (1 - alpha) * values[axis]
            val linear = values[axis] - baseline[axis]
            energy += linear * linear
        }
        motionSamples = if (sqrt(energy) >= MOTION_THRESHOLD_MPS2) motionSamples + 1 else 0
        if (motionSamples >= 3) {
            motionResets++
            stillSinceMs = timestampMs
            level = Level.NONE
            motionSamples = 0
        }
        if (level != Level.ALERT) {
            val elapsed = timestampMs - requireNotNull(stillSinceMs)
            level = when {
                elapsed >= alertAfterMs -> Level.ALERT
                elapsed >= warnAfterMs -> Level.WARNING
                else -> Level.NONE
            }
        }
    }

    fun expire(nowMs: Long) {
        if (!hasFreshSamples(nowMs)) resetInput("sample_timeout")
    }

    fun hasFreshSamples(nowMs: Long): Boolean =
        tracking && gravity != null && lastSampleMs?.let { nowMs - it in 0..MAX_SAMPLE_GAP_MS } == true

    fun diagnosticState(nowMs: Long): String {
        val ageMs = lastSampleMs?.let { nowMs - it }
        val stillMs = stillSinceMs?.let { since -> lastSampleMs?.let { it - since } }
        return "tracking=$tracking accepted=$acceptedSamples rejected=$rejectedSamples " +
            "input_resets=$inputResets motion_resets=$motionResets " +
            "sample_age_ms=$ageMs still_ms=$stillMs last_reset=$lastResetReason " +
            "last_rejection=$lastRejection"
    }

    fun resetInput(reason: String = "input_reset") {
        inputResets++
        lastResetReason = reason
        gravity = null
        stillSinceMs = null
        motionSamples = 0
        // Missing data cannot prove recovery from an already-issued emergency.
        if (level != Level.ALERT) level = Level.NONE
    }

    companion object {
        const val WARN_AFTER_MS = 60_000L
        const val ALERT_AFTER_MS = 180_000L
        const val MAX_SAMPLE_GAP_MS = 5_000L
        const val MOTION_THRESHOLD_MPS2 = 0.8
    }
}
