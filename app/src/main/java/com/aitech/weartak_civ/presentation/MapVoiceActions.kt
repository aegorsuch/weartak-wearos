package com.aitech.weartak_civ.presentation

internal object MapVoiceActions {
    private var handler: ((String, Map<String, String>) -> Boolean)? = null

    @Synchronized
    fun register(action: (String, Map<String, String>) -> Boolean): AutoCloseable {
        handler = action
        return AutoCloseable {
            synchronized(this) {
                if (handler === action) handler = null
            }
        }
    }

    @Synchronized
    fun execute(command: String, arguments: Map<String, String>): Boolean =
        handler?.invoke(command, arguments) ?: false
}
