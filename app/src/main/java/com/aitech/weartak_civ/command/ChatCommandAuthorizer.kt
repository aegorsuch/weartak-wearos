/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */
package com.aitech.weartak_civ.command

enum class ChatCommandDecision { ALLOWED, STALE, DUPLICATE }

/**
 * Rejects stale and repeated commands. This does not authenticate the sender.
 */
class ChatCommandAuthorizer(
    private val maxAgeMs: Long = 5 * 60_000L,
    private val maxRemembered: Int = 128
) {
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun authorize(
        messageKey: String,
        sentAtMs: Long,
        nowMs: Long
    ): ChatCommandDecision {
        if (sentAtMs <= 0 || nowMs - sentAtMs > maxAgeMs || sentAtMs - nowMs > maxAgeMs) {
            return ChatCommandDecision.STALE
        }
        if (!seen.add(messageKey)) return ChatCommandDecision.DUPLICATE
        while (seen.size > maxRemembered) seen.remove(seen.first())
        return ChatCommandDecision.ALLOWED
    }

}