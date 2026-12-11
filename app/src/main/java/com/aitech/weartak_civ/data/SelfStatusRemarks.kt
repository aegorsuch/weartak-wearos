package com.aitech.weartak_civ.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val remarksClock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US).withZone(ZoneOffset.UTC)

// Matches Companion WatchSelfStatus.Contribution.remarksLine, including actual sample clocks.
internal fun SelfStatusSnapshot.remarksLine(
    now: Long, allowOlderSamples: Boolean = false, includeCaptureTimes: Boolean = true,
): String {
    fun eligible(time: Long?) = time != null && time > 0 &&
        (allowOlderSamples || time > now - 120_000L && time <= now + 30_000L)
    fun clock(time: Long) = if (allowOlderSamples && time <= now - 120_000L)
        Instant.ofEpochMilli(time).toString() else remarksClock.format(Instant.ofEpochMilli(time)) + "Z"
    fun timeSuffix(time: Long?) = if (includeCaptureTimes) " @ ${clock(requireNotNull(time))}" else ""
    return buildList {
        ppe?.status?.takeIf { it != MoppStatus.NONE }?.let { add("MOPP${it.key}") }
        lace?.let { add(it.remarksSegment()) }
        physio?.let { p ->
            p.hr?.takeIf { it in 20..250 && eligible(p.measuredAt) }?.let {
                add("HR: $it bpm${timeSuffix(p.measuredAt)}")
            }
            p.sktF?.takeIf { it.isFinite() && it in 59f..113f && eligible(p.sktFMeasuredAt) }?.let {
                add("Skin: ${String.format(Locale.US, "%.1f", it.toDouble())}F${timeSuffix(p.sktFMeasuredAt)}")
            }
            p.exert?.takeIf { it.isFinite() && it in 0.0..1.0 && eligible(p.exertMeasuredAt) }?.let {
                add("Exert: ${Math.round(it * 100)}%${timeSuffix(p.exertMeasuredAt)}")
            }
        }
    }.joinToString("; ")
}
