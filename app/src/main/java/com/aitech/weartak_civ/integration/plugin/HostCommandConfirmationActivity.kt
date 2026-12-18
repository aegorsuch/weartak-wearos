package com.aitech.weartak_civ.integration.plugin

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aitech.weartak_civ.R
import java.util.UUID
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object HostCommandConfirmations {
    private const val CHANNEL = "host_voice_command_confirmation"
    private const val EXPIRY_MS = 60_000L
    private const val MAX_PENDING = 32
    private val nextNotification = AtomicInteger(37000)
    private val pending = ConcurrentHashMap<String, Pending>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class Pending(
        val owner: Any,
        val notificationId: Int,
        val expiresAt: Long,
        val title: String,
        val details: String,
        val execute: suspend () -> HostCommandResult,
    )

    fun available(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, context.getString(R.string.host_command_confirmation_channel),
            NotificationManager.IMPORTANCE_HIGH,
        ))
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED && manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @Synchronized
    fun hasPending(owner: Any): Boolean =
        pending.values.any { it.owner === owner && it.expiresAt > SystemClock.elapsedRealtime() }

    @Synchronized
    fun enqueue(
        context: Context,
        owner: Any,
        title: String,
        details: String,
        execute: suspend () -> HostCommandResult,
    ): Boolean {
        purge(context)
        if (!available(context) || pending.size >= MAX_PENDING) return false
        val token = UUID.randomUUID().toString()
        val notificationId = nextNotification.incrementAndGet()
        val item = Pending(owner, notificationId, SystemClock.elapsedRealtime() + EXPIRY_MS, title, details, execute)
        pending[token] = item
        val intent = Intent(context, HostCommandConfirmationActivity::class.java).apply {
            data = Uri.Builder().scheme("weartak-confirm").authority("command").appendPath(token).build()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val action = PendingIntent.getActivity(
            context, notificationId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.weartak_app_icon)
            .setContentTitle(context.getString(R.string.host_command_confirmation_title))
            .setContentText(title)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(action)
            .setAutoCancel(true)
            .setTimeoutAfter(EXPIRY_MS)
            .build()
        return try {
            context.getSystemService(NotificationManager::class.java).notify(notificationId, notification)
            true
        } catch (error: SecurityException) {
            Log.w("HostVoiceConfirmation", "Unable to post confirmation", error)
            pending.remove(token)
            false
        }
    }

    @Synchronized
    fun cancelOwner(context: Context, owner: Any) {
        val owned = pending.entries.filter { it.value.owner === owner }
        if (owned.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        owned.forEach {
            if (pending.remove(it.key, it.value)) manager.cancel(it.value.notificationId)
        }
    }

    private fun purge(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        pending.entries.filter { it.value.expiresAt <= SystemClock.elapsedRealtime() }.forEach {
            if (pending.remove(it.key, it.value)) manager.cancel(it.value.notificationId)
        }
    }

    fun show(activity: Activity, token: String?) {
        val item = token?.let(pending::get)
        if (item == null || item.expiresAt <= SystemClock.elapsedRealtime()) {
            Toast.makeText(activity, R.string.host_command_confirmation_expired, Toast.LENGTH_LONG).show()
            activity.finish()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(item.title)
            .setMessage(item.details)
            .setPositiveButton(R.string.confirm) { _, _ ->
                if (pending.remove(token, item) && item.expiresAt > SystemClock.elapsedRealtime()) {
                    scope.launch {
                        val result = try {
                            item.execute()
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
            .setNegativeButton(android.R.string.cancel) { _, _ -> pending.remove(token, item); activity.finish() }
            .setOnCancelListener { pending.remove(token, item); activity.finish() }
            .show()
    }
}

class HostCommandConfirmationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HostCommandConfirmations.show(this, intent?.data?.lastPathSegment)
    }
}
