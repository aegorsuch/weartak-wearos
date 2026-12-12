package com.aitech.weartak_civ.service

import java.io.OutputStream
import java.io.Writer

internal object CombinedDiagnosticsLog {
    suspend fun write(
        output: OutputStream,
        positions: PositionLog,
        diagnostics: AppDiagnostics,
        bonded: BondedLocationDiagnostics,
    ) {
        val events = diagnostics.exportJson()
        val bondedEvents = bonded.exportJson()
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.write("{\"schemaVersion\":1,\"appDiagnostics\":")
        writer.write(events)
        writer.write(",\"bondedLocationDiagnostics\":")
        writer.write(bondedEvents)
        writer.write(",\"positionsCsv\":\"")
        positions.export(JsonStringWriter(writer))
        writer.write("\",\"positionLogIncomplete\":${positions.storageFailed.value}}")
        writer.flush()
    }

    private class JsonStringWriter(private val output: Writer) : Writer() {
        override fun write(chars: CharArray, offset: Int, length: Int) {
            for (index in offset until offset + length) {
                when (val char = chars[index]) {
                    '"' -> output.write("\\\"")
                    '\\' -> output.write("\\\\")
                    '\b' -> output.write("\\b")
                    '\u000c' -> output.write("\\f")
                    '\n' -> output.write("\\n")
                    '\r' -> output.write("\\r")
                    '\t' -> output.write("\\t")
                    else -> if (char < ' ') {
                        output.write("\\u")
                        output.write(char.code.toString(16).padStart(4, '0'))
                    } else {
                        output.write(char.code)
                    }
                }
            }
        }

        override fun flush() = output.flush()
        override fun close() = flush()
    }
}
