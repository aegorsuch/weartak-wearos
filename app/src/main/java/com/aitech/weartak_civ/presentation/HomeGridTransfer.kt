package com.aitech.weartak_civ.presentation

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONArray
import org.json.JSONObject

internal object HomeGridTransfer {
    const val MAX_BYTES = 16 * 1024
    const val MAX_SLOTS = 64
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    data class Grid(val layout: HomeLayout, val slotLayout: SlotLayout, val slots: List<String?>)

    fun unresolvedPlugins(grid: Grid, availablePackages: Set<String>): Int =
        grid.slots.count { key ->
            key != null && key.startsWith("installed-plugin:") &&
                key.removePrefix("installed-plugin:") !in availablePackages
        }

    fun encode(layout: HomeLayout, slotLayout: SlotLayout, slots: List<String?>): String {
        val json = JSONObject().put("version", 1).put("layout", layout.key)
            .put("slot_layout", JSONObject(slotLayout.serialize()))
            .put("slots", JSONArray().apply { slots.forEach { put(it ?: JSONObject.NULL) } })
            .toString()
        require(parse(json.toByteArray(Charsets.UTF_8)) != null) { "Grid cannot be exported" }
        return json
    }

    fun parse(bytes: ByteArray): Grid? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return try {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            JsonReader(StringReader(text)).use { reader ->
                reader.isLenient = false
                var version: Int? = null
                var layout: HomeLayout? = null
                var slotLayout: SlotLayout? = null
                var slots: List<String?>? = null
                val fields = mutableSetOf<String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(fields.add(name))
                    when (name) {
                        "version" -> { require(reader.peek() == JsonToken.NUMBER); version = reader.nextInt() }
                        "layout" -> {
                            require(reader.peek() == JsonToken.STRING)
                            val key = reader.nextString()
                            layout = requireNotNull(HomeLayout.entries.firstOrNull { it.key == key })
                        }
                        "slot_layout" -> slotLayout = readLayout(reader, 0)
                        "slots" -> {
                            val values = mutableListOf<String?>()
                            reader.beginArray()
                            while (reader.hasNext()) {
                                require(values.size < MAX_SLOTS)
                                values.add(if (reader.peek() == JsonToken.NULL) {
                                    reader.nextNull(); null
                                } else {
                                    require(reader.peek() == JsonToken.STRING)
                                    reader.nextString()
                                })
                            }
                            reader.endArray()
                            slots = values
                        }
                        else -> error("Unknown grid field")
                    }
                }
                reader.endObject()
                require(reader.peek() == JsonToken.END_DOCUMENT && fields.size == 4 && version == 1)
                val values = requireNotNull(slots)
                require(values.size in 1..MAX_SLOTS)
                val normalized = values.filterNotNull().map { key ->
                    when {
                        key == "sos" -> "alerts"
                        HomeShortcut.entries.any { it.key == key } -> key
                        key.startsWith("installed-plugin:") -> {
                            val pkg = key.removePrefix("installed-plugin:")
                            require(pkg.length <= 200 && packageName.matches(pkg))
                            key
                        }
                        else -> error("Unknown shortcut")
                    }
                }
                require(normalized.size == normalized.toSet().size)
                val parsedLayout = requireNotNull(slotLayout)
                require(indices(parsedLayout).sorted() == values.indices.toList())
                Grid(requireNotNull(layout), parsedLayout, values)
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: java.io.IOException) {
            null
        }
    }

    private fun readLayout(reader: JsonReader, depth: Int): SlotLayout {
        require(depth < MAX_SLOTS)
        var index: Int? = null
        var direction: SlotDirection? = null
        var fraction: Float? = null
        var first: SlotLayout? = null
        var second: SlotLayout? = null
        val fields = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(fields.add(name))
            when (name) {
                "slot" -> { require(reader.peek() == JsonToken.NUMBER); index = reader.nextInt() }
                "direction" -> {
                    require(reader.peek() == JsonToken.STRING)
                    direction = SlotDirection.valueOf(reader.nextString())
                }
                "fraction" -> {
                    require(reader.peek() == JsonToken.NUMBER)
                    fraction = reader.nextDouble().toFloat().also { require(it.isFinite() && it > 0f && it < 1f) }
                }
                "first" -> first = readLayout(reader, depth + 1)
                "second" -> second = readLayout(reader, depth + 1)
                else -> error("Unknown layout field")
            }
        }
        reader.endObject()
        return if (fields == setOf("slot")) SlotLayout.Slot(requireNotNull(index))
        else {
            require(fields == setOf("direction", "fraction", "first", "second"))
            SlotLayout.Split(requireNotNull(direction), requireNotNull(first), requireNotNull(second), requireNotNull(fraction))
        }
    }

    private fun indices(layout: SlotLayout): List<Int> = when (layout) {
        is SlotLayout.Slot -> listOf(layout.index)
        is SlotLayout.Split -> indices(layout.first) + indices(layout.second)
    }
}
