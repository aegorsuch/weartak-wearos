/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ.cot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CotTcpStreamFramerTest {
    @Test
    fun framesEventsAcrossByteChunksAndKeepsUtf8Intact() {
        val framer = CotTcpStreamFramer()
        val first = "<event uid='a'>é</event>".toByteArray(Charsets.UTF_8)
        val second = "<event uid='b'></event>".toByteArray(Charsets.UTF_8)
        val split = first.indexOf(0xc3.toByte()) + 1

        assertTrue(framer.append(first, 0, split).isEmpty())
        assertEquals(
            listOf(String(first, Charsets.UTF_8), String(second, Charsets.UTF_8)),
            framer.append(first, split, first.size - split) + framer.append(second)
        )
    }

    @Test
    fun rejectsOversizedEventsAndContinuesWithNextEvent() {
        val discarded = mutableListOf<CotTcpStreamDiscardReason>()
        val framer = CotTcpStreamFramer(maxEventBytes = 32, onDiscard = { discarded += it })
        val oversized = "<event uid='large'>${"x".repeat(40)}</event>"
        val valid = "<event uid='ok'></event>"

        assertEquals(listOf(valid), framer.append((oversized + valid).toByteArray(Charsets.UTF_8)))
        assertEquals(listOf(CotTcpStreamDiscardReason.OVERSIZED_EVENT), discarded)
    }

    @Test
    fun rejectsMalformedUtf8WithoutBlockingFollowingEvents() {
        val discarded = mutableListOf<CotTcpStreamDiscardReason>()
        val framer = CotTcpStreamFramer(onDiscard = { discarded += it })
        val invalid = "<event>".toByteArray(Charsets.US_ASCII) + byteArrayOf(0xff.toByte()) +
            "</event>".toByteArray(Charsets.US_ASCII)
        val valid = "<event uid='ok'></event>"

        assertEquals(listOf(valid), framer.append(invalid + valid.toByteArray(Charsets.UTF_8)))
        assertEquals(listOf(CotTcpStreamDiscardReason.INVALID_UTF8), discarded)
    }

    @Test
    fun boundsIncompleteAndCompleteEventsByUtf8BytesAndRecoversSplitPrefix() {
        val discarded = mutableListOf<CotTcpStreamDiscardReason>()
        val framer = CotTcpStreamFramer(maxEventBytes = 32, onDiscard = { discarded += it })
        assertTrue(framer.append("<event>${"\u00e9".repeat(14)}".toByteArray(Charsets.UTF_8)).isEmpty())
        assertEquals(listOf(CotTcpStreamDiscardReason.OVERSIZED_EVENT), discarded)
        assertTrue(framer.append(("noise".repeat(1000) + "<ev").toByteArray()).isEmpty())
        assertEquals(listOf("<event></event>"), framer.append("ent></event>".toByteArray()))
        assertTrue(framer.append("<event>${"\u00e9".repeat(10)}</event>".toByteArray(Charsets.UTF_8)).isEmpty())
        assertEquals(2, discarded.size)
    }

}
