/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ.cot

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

enum class CotTcpStreamDiscardReason {
    MALFORMED_PREFIX,
    OVERSIZED_EVENT,
    INVALID_UTF8
}

/** Frames byte-bounded CoT events from TCP chunks. */
internal class CotTcpStreamFramer(
    private val maxEventBytes: Int = DEFAULT_MAX_EVENT_BYTES,
    private val onDiscard: (CotTcpStreamDiscardReason) -> Unit = {}
) {
    private var buffer = ByteArray(0)

    init {
        require(maxEventBytes >= EVENT_OPEN.size) { "Maximum CoT event size is too small" }
    }

    val hasPendingEvent: Boolean
        get() = buffer.size >= EVENT_OPEN.size &&
            EVENT_OPEN.indices.all { buffer[it] == EVENT_OPEN[it] }

    fun append(chunk: ByteArray, offset: Int = 0, length: Int = chunk.size): List<String> {
        require(offset >= 0 && length >= 0 && offset <= chunk.size - length) {
            "Invalid TCP chunk range"
        }
        val data = ByteArray(buffer.size + length)
        buffer.copyInto(data)
        chunk.copyInto(data, buffer.size, offset, offset + length)
        buffer = ByteArray(0)

        val events = mutableListOf<String>()
        var cursor = 0
        while (cursor < data.size) {
            val start = data.indexOf(EVENT_OPEN, cursor)
            if (start < 0) {
                buffer = data.copyOfRange(data.size - partialOpenLength(data), data.size)
                break
            }

            val end = data.indexOf(EVENT_CLOSE, start + EVENT_OPEN.size)
            val nestedStart = data.indexOf(EVENT_OPEN, start + EVENT_OPEN.size)
            if (nestedStart >= 0 && (end < 0 || nestedStart < end)) {
                onDiscard(CotTcpStreamDiscardReason.MALFORMED_PREFIX)
                cursor = nestedStart
                continue
            }

            if (end < 0) {
                if (data.size - start > maxEventBytes) {
                    onDiscard(CotTcpStreamDiscardReason.OVERSIZED_EVENT)
                    val retained = partialOpenLength(data)
                    buffer = data.copyOfRange(data.size - retained, data.size)
                    break
                }
                buffer = data.copyOfRange(start, data.size)
                break
            }

            val eventEnd = end + EVENT_CLOSE.size
            if (eventEnd - start > maxEventBytes) {
                onDiscard(CotTcpStreamDiscardReason.OVERSIZED_EVENT)
                cursor = eventEnd
                continue
            }

            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            try {
                events += decoder.decode(ByteBuffer.wrap(data, start, eventEnd - start)).toString()
            } catch (_: java.nio.charset.CharacterCodingException) {
                onDiscard(CotTcpStreamDiscardReason.INVALID_UTF8)
            }
            cursor = eventEnd
        }
        return events
    }

    private fun partialOpenLength(data: ByteArray): Int {
        val maxLength = minOf(data.size, EVENT_OPEN.size - 1)
        for (length in maxLength downTo 1) {
            if ((0 until length).all { index ->
                    data[data.size - length + index] == EVENT_OPEN[index]
                }) return length
        }
        return 0
    }

    private fun ByteArray.indexOf(pattern: ByteArray, fromIndex: Int): Int {
        val start = fromIndex.coerceAtLeast(0)
        for (index in start..size - pattern.size) {
            if (pattern.indices.all { offset -> this[index + offset] == pattern[offset] }) return index
        }
        return -1
    }

    private companion object {
        val EVENT_OPEN = "<event".toByteArray(StandardCharsets.US_ASCII)
        val EVENT_CLOSE = "</event>".toByteArray(StandardCharsets.US_ASCII)
        const val DEFAULT_MAX_EVENT_BYTES = 262_144
    }
}
