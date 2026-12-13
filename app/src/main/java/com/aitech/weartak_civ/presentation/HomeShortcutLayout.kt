/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.aitech.weartak_civ.presentation

import org.json.JSONObject

internal enum class SlotDirection { RIGHT, BELOW }

internal sealed interface SlotLayout {
    data class Slot(val index: Int) : SlotLayout
    data class Split(
        val direction: SlotDirection,
        val first: SlotLayout,
        val second: SlotLayout,
        val firstFraction: Float = 0.5f,
    ) : SlotLayout
}

internal fun SlotLayout.split(index: Int, direction: SlotDirection, newIndex: Int): SlotLayout {
    if (direction == SlotDirection.RIGHT && this is SlotLayout.Split && this.direction == direction) {
        fun SlotLayout.rowItems(): List<SlotLayout> =
            if (this is SlotLayout.Split && this.direction == SlotDirection.RIGHT) {
                first.rowItems() + second.rowItems()
            } else listOf(this)

        fun combine(items: List<SlotLayout>): SlotLayout =
            if (items.size == 1) items.single()
            else SlotLayout.Split(SlotDirection.RIGHT, items.first(), combine(items.drop(1)), 1f / items.size)

        val items = rowItems()
        val position = items.indexOfFirst { it is SlotLayout.Slot && it.index == index }
        if (position >= 0) {
            return combine(items.toMutableList().apply { add(position + 1, SlotLayout.Slot(newIndex)) })
        }
    }
    return when (this) {
        is SlotLayout.Slot -> if (this.index == index) {
            SlotLayout.Split(direction, this, SlotLayout.Slot(newIndex))
        } else this
        is SlotLayout.Split -> copy(
            first = first.split(index, direction, newIndex),
            second = second.split(index, direction, newIndex),
        )
    }
}

internal fun SlotLayout.remove(index: Int): SlotLayout? = when (this) {
    is SlotLayout.Slot -> if (this.index == index) null else copy(index = if (this.index > index) this.index - 1 else this.index)
    is SlotLayout.Split -> {
        val remainingFirst = first.remove(index)
        val remainingSecond = second.remove(index)
        when {
            remainingFirst == null -> remainingSecond
            remainingSecond == null -> remainingFirst
            else -> copy(first = remainingFirst, second = remainingSecond)
        }
    }
}

internal fun SlotLayout.widthFraction(index: Int, width: Float = 1f): Float? = when (this) {
    is SlotLayout.Slot -> width.takeIf { this.index == index }
    is SlotLayout.Split -> {
        val firstWidth = if (direction == SlotDirection.RIGHT) width * firstFraction else width
        val secondWidth = if (direction == SlotDirection.RIGHT) width * (1f - firstFraction) else width
        first.widthFraction(index, firstWidth) ?: second.widthFraction(index, secondWidth)
    }
}

internal fun SlotLayout.maxColumns(): Int = when (this) {
    is SlotLayout.Slot -> 1
    is SlotLayout.Split -> if (direction == SlotDirection.RIGHT) {
        first.maxColumns() + second.maxColumns()
    } else {
        maxOf(first.maxColumns(), second.maxColumns())
    }
}

internal fun SlotLayout.rowUnits(): Int = when (this) {
    is SlotLayout.Slot -> 1
    is SlotLayout.Split -> if (direction == SlotDirection.BELOW) {
        first.rowUnits() + second.rowUnits()
    } else {
        maxOf(first.rowUnits(), second.rowUnits())
    }
}

internal fun SlotLayout.minimumHeight(): Int = when (this) {
    is SlotLayout.Slot -> 48
    is SlotLayout.Split -> if (direction == SlotDirection.BELOW) {
        first.minimumHeight() + second.minimumHeight() + 4
    } else {
        maxOf(first.minimumHeight(), second.minimumHeight())
    }
}

internal fun SlotLayout.readingOrder(): List<Int> {
    data class Position(val index: Int, val top: Double, val left: Double)

    fun collect(layout: SlotLayout, left: Double, top: Double, width: Double, height: Double): List<Position> =
        when (layout) {
            is SlotLayout.Slot -> listOf(Position(layout.index, top, left))
            is SlotLayout.Split -> if (layout.direction == SlotDirection.RIGHT) {
                val firstWidth = width * layout.firstFraction
                collect(layout.first, left, top, firstWidth, height) +
                    collect(layout.second, left + firstWidth, top, width - firstWidth, height)
            } else {
                val firstHeight = height * layout.first.rowUnits() /
                    (layout.first.rowUnits() + layout.second.rowUnits())
                collect(layout.first, left, top, width, firstHeight) +
                    collect(layout.second, left, top + firstHeight, width, height - firstHeight)
            }
        }

    return collect(this, 0.0, 0.0, 1.0, 1.0)
        .sortedWith(compareBy<Position> { kotlin.math.round(it.top * 1_000_000) }.thenBy { it.left })
        .map { it.index }
}

internal fun SlotLayout.minimumWidth(): Float = when (this) {
    is SlotLayout.Slot -> 48f
    is SlotLayout.Split -> if (direction == SlotDirection.RIGHT) {
        maxOf(first.minimumWidth() / firstFraction, second.minimumWidth() / (1f - firstFraction)) + 4f
    } else {
        maxOf(first.minimumWidth(), second.minimumWidth())
    }
}

private fun SlotLayout.toJson(): JSONObject = when (this) {
    is SlotLayout.Slot -> JSONObject().put("slot", index)
    is SlotLayout.Split -> JSONObject().put("direction", direction.name)
        .put("fraction", firstFraction.toDouble())
        .put("first", first.toJson()).put("second", second.toJson())
}

internal fun SlotLayout.serialize(): String = toJson().toString()

internal fun parseSlotLayout(value: String, count: Int): SlotLayout {
    fun parse(json: JSONObject): SlotLayout {
        if (json.has("slot")) return SlotLayout.Slot(json.getInt("slot"))
        val fraction = json.getDouble("fraction").toFloat()
        require(fraction > 0f && fraction < 1f)
        return SlotLayout.Split(
            SlotDirection.valueOf(json.getString("direction")),
            parse(json.getJSONObject("first")),
            parse(json.getJSONObject("second")),
            fraction,
        )
    }
    val result = parse(JSONObject(value))
    fun indices(layout: SlotLayout): List<Int> = when (layout) {
        is SlotLayout.Slot -> listOf(layout.index)
        is SlotLayout.Split -> indices(layout.first) + indices(layout.second)
    }
    require(indices(result).sorted() == (0 until count).toList())
    return result
}

internal fun legacySlotLayout(count: Int, columns: Int): SlotLayout {
    fun combine(items: List<SlotLayout>, direction: SlotDirection): SlotLayout {
        if (items.size == 1) return items.single()
        return SlotLayout.Split(direction, items.first(), combine(items.drop(1), direction), 1f / items.size)
    }
    return combine(
        (0 until count).chunked(columns).map { row ->
            combine(row.map(SlotLayout::Slot), SlotDirection.RIGHT)
        },
        SlotDirection.BELOW,
    )
}
