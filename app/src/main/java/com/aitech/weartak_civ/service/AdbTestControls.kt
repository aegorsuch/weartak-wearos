package com.aitech.weartak_civ.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object AdbTestControls {
    private const val PREFERENCES = "adb_test_controls"
    private const val ENABLED = "enabled"
    private const val GENERATION = "generation"
    private val lock = Any()
    private val profileWrite = Mutex()
    @Volatile private var revoking = false

    fun isEnabled(context: Context): Boolean =
        !revoking && context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    fun isAvailable(context: Context): Boolean =
        isEnabled(context) && context.packageManager.getComponentEnabledSetting(
            ComponentName(context, AdbTestControlReceiver::class.java)
        ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun isActive(context: Context, generation: String): Boolean {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return !revoking && preferences.getBoolean(ENABLED, false) &&
            preferences.getString(GENERATION, null) == generation
    }

    fun isActive(context: Context, test: com.aitech.weartak_civ.cot.CotTestDispatch): Boolean =
        test.processToken == com.aitech.weartak_civ.cot.CotTestDispatch.currentProcessToken &&
            SystemClock.elapsedRealtime() < test.deadlineElapsedMillis && isActive(context, test.generation)

    fun <T> whileActive(context: Context, test: com.aitech.weartak_civ.cot.CotTestDispatch, action: () -> T): T? =
        synchronized(lock) { if (isActive(context, test)) action() else null }

    fun consumeRequest(context: Context): String? = synchronized(lock) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (revoking || !preferences.getBoolean(ENABLED, false)) return@synchronized null
        val now = SystemClock.elapsedRealtime()
        val start = preferences.getLong("rate_start", -1)
        val reset = start < 0 || now < start || now - start >= 60_000
        val count = if (reset) 0 else preferences.getInt("rate_count", 0)
        if (count >= 10) return@synchronized null
        val generation = preferences.getString(GENERATION, null) ?: UUID.randomUUID().toString()
        check(preferences.edit().putLong("rate_start", if (reset) now else start)
            .putInt("rate_count", count + 1).putString(GENERATION, generation).commit()) {
            "Unable to save rate limit"
        }
        generation
    }

    suspend fun <T> whileProfileActive(
        context: Context,
        test: com.aitech.weartak_civ.cot.CotTestDispatch,
        action: suspend () -> T
    ): T? = profileWrite.withLock {
        if (!isActive(context, test)) null else withContext(NonCancellable) { action() }
    }

    suspend fun setEnabled(context: Context, enabled: Boolean) = withContext(NonCancellable) {
        if (!enabled) synchronized(lock) {
            revoking = true
            check(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(ENABLED, false).putString(GENERATION, UUID.randomUUID().toString()).commit()) {
                "Unable to revoke ADB Test Controls"
            }
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, AdbTestControlReceiver::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        try {
            profileWrite.withLock {
                synchronized(lock) {
                    val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    check(preferences.edit().putBoolean(ENABLED, enabled)
                        .putString(GENERATION, UUID.randomUUID().toString()).commit()) {
                        "Unable to save ADB Test Controls setting"
                    }
                    try {
                        context.packageManager.setComponentEnabledSetting(
                            ComponentName(context, AdbTestControlReceiver::class.java),
                            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    } catch (error: RuntimeException) {
                        if (enabled) {
                            check(preferences.edit().putBoolean(ENABLED, false).commit()) {
                                "Unable to roll back ADB Test Controls setting"
                            }
                        }
                        throw error
                    }
                    revoking = false
                }
            }
        } catch (error: RuntimeException) {
            if (!enabled) synchronized(lock) {
                val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                if (!preferences.getBoolean(ENABLED, false)) revoking = false
            }
            throw error
        }
    }
}
