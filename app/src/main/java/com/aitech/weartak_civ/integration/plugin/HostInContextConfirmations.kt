package com.aitech.weartak_civ.integration.plugin

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.aitech.weartak_civ.R
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object HostInContextConfirmations {
    private const val EXPIRY_MS = 60_000L
    private const val MAX_PENDING = 32
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val records = mutableListOf<Record>()

    internal sealed interface Lookup {
        data class Ready(val intent: PendingIntent, val expiresAt: Long) : Lookup
        data object NotFound : Lookup
        data object Expired : Lookup
        data object Consumed : Lookup
    }

    private data class Record(
        val owner: Any,
        val requestId: String,
        val token: String,
        val title: String,
        val details: String,
        val expiresAt: Long,
        val intent: PendingIntent,
        val isCurrent: suspend () -> Boolean,
        val execute: suspend () -> HostCommandResult,
        var presented: Boolean = false,
        var consumed: Boolean = false,
        var activity: WeakReference<Activity>? = null,
    )

    @Synchronized
    fun stage(
        context: Context,
        owner: Any,
        requestId: String,
        title: String,
        details: String,
        isCurrent: suspend () -> Boolean,
        execute: suspend () -> HostCommandResult,
    ): Boolean {
        expire()
        if (records.any { it.owner === owner && it.requestId == requestId } ||
            records.count { !it.consumed && it.expiresAt > SystemClock.elapsedRealtime() } >= MAX_PENDING
        ) return false
        val token = UUID.randomUUID().toString()
        val intent = Intent(context, HostInContextConfirmationActivity::class.java).apply {
            data = Uri.Builder().scheme("weartak-confirm").authority("in-context").appendPath(token).build()
        }
        val pending = try {
            PendingIntent.getActivity(
                context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
            )
        } catch (error: SecurityException) {
            Log.w("HostVoiceConfirmation", "Cannot create confirmation capability", error)
            return false
        } catch (error: IllegalStateException) {
            Log.w("HostVoiceConfirmation", "Cannot create confirmation capability", error)
            return false
        }
        val record = Record(owner, requestId, token, title, details, SystemClock.elapsedRealtime() + EXPIRY_MS,
            pending, isCurrent, execute)
        records += record
        mainHandler.postDelayed({ expireRecord(record) }, EXPIRY_MS)
        return true
    }

    @Synchronized
    fun lookup(owner: Any, requestId: String): Lookup {
        val record = records.firstOrNull { it.owner === owner && it.requestId == requestId } ?: return Lookup.NotFound
        if (record.expiresAt <= SystemClock.elapsedRealtime()) {
            record.intent.cancel()
            return Lookup.Expired
        }
        return if (record.consumed || record.presented) Lookup.Consumed
            else Lookup.Ready(record.intent, record.expiresAt)
    }

    @Synchronized
    fun cancelOwner(owner: Any) {
        records.filter { it.owner === owner }.forEach {
            it.consumed = true
            it.intent.cancel()
            finishActivity(it)
        }
        records.removeAll { it.owner === owner }
    }

    @Synchronized
    private fun expire() {
        records.filter { it.expiresAt <= SystemClock.elapsedRealtime() }.forEach(::expireRecord)
    }

    @Synchronized
    private fun expireRecord(record: Record) {
        if (records.none { it === record } || record.expiresAt > SystemClock.elapsedRealtime()) return
        record.intent.cancel()
        finishActivity(record)
    }

    private fun finishActivity(record: Record) {
        record.activity?.get()?.let { activity ->
            mainHandler.post { if (!activity.isFinishing && !activity.isDestroyed) activity.finish() }
        }
    }

    @Synchronized
    private fun present(token: String?, activity: Activity): Record? {
        val record = records.firstOrNull { it.token == token } ?: return null
        if (record.consumed || record.presented || record.expiresAt <= SystemClock.elapsedRealtime()) return null
        record.presented = true
        record.activity = WeakReference(activity)
        return record
    }

    @Synchronized
    private fun consume(record: Record): Boolean {
        if (records.none { it === record } || record.consumed ||
            record.expiresAt <= SystemClock.elapsedRealtime()
        ) return false
        record.consumed = true
        record.intent.cancel()
        return true
    }

    fun show(activity: Activity, token: String?) {
        val record = present(token, activity)
        if (record == null) {
            Toast.makeText(activity, R.string.host_command_confirmation_expired, Toast.LENGTH_LONG).show()
            activity.finish()
            return
        }
        scope.launch {
            val current = try {
                record.isCurrent()
            } catch (error: IOException) {
                Log.w("HostVoiceConfirmation", "Cannot validate confirmation", error)
                false
            } catch (error: IllegalStateException) {
                Log.w("HostVoiceConfirmation", "Cannot validate confirmation", error)
                false
            } catch (error: SecurityException) {
                Log.w("HostVoiceConfirmation", "Cannot validate confirmation", error)
                false
            }
            withContext(Dispatchers.Main) {
                if (!current || activity.isFinishing || activity.isDestroyed ||
                    !canDisplay(record)
                ) {
                    consume(record)
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        Toast.makeText(activity, R.string.host_command_confirmation_expired, Toast.LENGTH_LONG).show()
                        activity.finish()
                    }
                } else {
                    showDialog(activity, record)
                }
            }
        }
    }

    @Synchronized
    private fun canDisplay(record: Record) =
        records.any { it === record } && !record.consumed && record.expiresAt > SystemClock.elapsedRealtime()

    private fun showDialog(activity: Activity, record: Record) {
        AlertDialog.Builder(activity)
            .setTitle(record.title)
            .setMessage(record.details)
            .setPositiveButton(R.string.confirm) { _, _ ->
                if (consume(record)) {
                    scope.launch {
                        val result = try {
                            record.execute()
                        } catch (error: IOException) {
                            Log.e("HostVoiceConfirmation", "Action outcome unknown", error)
                            HostCommandResult.OutcomeUnknown
                        } catch (error: IllegalStateException) {
                            Log.e("HostVoiceConfirmation", "Action outcome unknown", error)
                            HostCommandResult.OutcomeUnknown
                        } catch (error: SecurityException) {
                            Log.e("HostVoiceConfirmation", "Action outcome unknown", error)
                            HostCommandResult.OutcomeUnknown
                        }
                        withContext(Dispatchers.Main) {
                            val message = when (result) {
                                HostCommandResult.Completed -> R.string.host_command_requested
                                HostCommandResult.OutcomeUnknown -> R.string.host_command_outcome_unknown
                                else -> R.string.host_command_failed
                            }
                            Toast.makeText(activity.applicationContext, message, Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    Toast.makeText(activity, R.string.host_command_confirmation_expired, Toast.LENGTH_LONG).show()
                }
                activity.finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> consume(record); activity.finish() }
            .setOnCancelListener { consume(record); activity.finish() }
            .show()
    }
}

class HostInContextConfirmationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HostInContextConfirmations.show(this, intent?.data?.lastPathSegment)
    }
}
