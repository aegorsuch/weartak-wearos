package com.aitech.weartak_civ.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val remarksClock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US).withZone(ZoneOffset.UTC)

// Sample clocks match Companion WatchSelfStatus.Contribution.remarksLine.
internal fun SelfStatusSnapshot.remarksLine(now: Long, allowOlderSamples: Boolean = false): String {
    fun eligible(time: Long?) = time != null && time > 0 && time <= now + 30_000L &&
        (allowOlderSamples || time > now - 120_000L)
    fun clock(time: Long) = if (allowOlderSamples && time <= now - 120_000L)
        Instant.ofEpochMilli(time).toString() else remarksClock.format(Instant.ofEpochMilli(time)) + "Z"
    return buildList {
        ppe?.status?.let {
            add(if (it == MoppStatus.NONE) "MOPP:None" else "MOPP${it.key}")
        }
        lace?.let { add(it.remarksSegment()) }
        physio?.let { p ->
            p.hr?.takeIf { it in 20..250 && eligible(p.measuredAt) }?.let {
                add("HR: $it bpm @ ${clock(requireNotNull(p.measuredAt))}")
            }
            p.sktF?.takeIf { it.isFinite() && it in 59f..113f && eligible(p.sktFMeasuredAt) }?.let {
                add("Skin: ${String.format(Locale.US, "%.1f", it.toDouble())}F @ ${clock(requireNotNull(p.sktFMeasuredAt))}")
            }
            p.exert?.takeIf { it.isFinite() && it in 0.0..1.0 && eligible(p.exertMeasuredAt) }?.let {
                add("Exert: ${Math.round(it * 100)}% @ ${clock(requireNotNull(p.exertMeasuredAt))}")
            }
        }
    }.joinToString("; ")
}
