package com.aitech.weartak_civ.presentation

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CombinedLoggingTest {
    @Test fun updatesAllSourcesInSafeOrder() = runBlocking {
        val calls = mutableListOf<String>()
        suspend fun position(value: Boolean) { calls += "position:$value" }
        suspend fun diagnostics(value: Boolean) { calls += "diagnostics:$value" }
        suspend fun bonded(value: Boolean) { calls += "bonded:$value" }

        setCombinedLogging(true, ::position, ::diagnostics, ::bonded)
        assertEquals(listOf("diagnostics:true", "position:true", "bonded:true"), calls)
        calls.clear()
        setCombinedLogging(false, ::position, ::diagnostics, ::bonded)
        assertEquals(listOf("bonded:false", "position:false", "diagnostics:false"), calls)
    }

    @Test fun disablingAttemptsEverySourceEvenWhenSomeFail() = runBlocking {
        val calls = mutableListOf<String>()
        val error = assertThrows(IOException::class.java) {
            runBlocking {
                setCombinedLogging(false,
                    { calls += "position"; throw SecurityException("position") },
                    { calls += "diagnostics" },
                    { calls += "bonded"; throw IOException("bonded") })
            }
        }
        assertEquals(listOf("bonded", "position", "diagnostics"), calls)
        assertEquals("bonded", error.cause?.message)
        assertEquals("position", error.cause?.suppressed?.single()?.message)
    }
}
