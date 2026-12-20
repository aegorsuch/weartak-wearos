package com.aitech.weartak_civ.integration.plugin

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal object PluginLogSnapshot {
    const val MAX_BYTES = 1_048_576

    fun read(input: InputStream, declaredLength: Int): ByteArray {
        require(declaredLength in 1..MAX_BYTES)
        val bytes = ByteArray(declaredLength)
        try {
            var offset = 0
            while (offset < bytes.size) {
                val count = input.read(bytes, offset, bytes.size - offset)
                if (count < 0) throw EOFException("Plugin log ended before declared length")
                if (count == 0) throw IOException("Plugin log read made no progress")
                offset += count
            }
            if (input.read() != -1) throw IOException("Plugin log exceeds declared length")
            val decoded = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            if (decoded.hasArray()) decoded.array().fill('\u0000')
            return bytes
        } catch (error: IOException) {
            bytes.fill(0)
            throw error
        }
    }
}
