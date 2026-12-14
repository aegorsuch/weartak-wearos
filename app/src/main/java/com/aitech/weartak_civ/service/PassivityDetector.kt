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

    fun setTracking(enabled: Boolean, worn: Boolean?) {
        tracking = enabled && worn == true
        if (!tracking) {
            level = Level.NONE
            lastSampleMs = null
            resetInput()
        }
    }

    fun sample(timestampMs: Long, nowMs: Long, x: Float, y: Float, z: Float) {
        if (!tracking) return
        val previous = lastSampleMs
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() ||
            timestampMs < 0 || timestampMs > nowMs || nowMs - timestampMs > MAX_SAMPLE_GAP_MS ||
            (previous != null && timestampMs <= previous)
        ) {
            resetInput()
            return
        }
        if (previous != null && timestampMs - previous > MAX_SAMPLE_GAP_MS) resetInput()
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
            stillSinceMs = timestampMs
            level = Level.NONE
            motionSamples = 0
        }
        if (level != Level.ALERT) {
            val elapsed = timestampMs - requireNotNull(stillSinceMs)
            level = when {
                elapsed >= ALERT_AFTER_MS -> Level.ALERT
                elapsed >= WARN_AFTER_MS -> Level.WARNING
                else -> Level.NONE
            }
        }
    }

    fun expire(nowMs: Long) {
        if (!hasFreshSamples(nowMs)) resetInput()
    }

    fun hasFreshSamples(nowMs: Long): Boolean =
        tracking && gravity != null && lastSampleMs?.let { nowMs - it in 0..MAX_SAMPLE_GAP_MS } == true

    fun resetInput() {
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
