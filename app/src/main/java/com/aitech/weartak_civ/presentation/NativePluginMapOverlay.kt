package com.aitech.weartak_civ.presentation

import android.graphics.PixelFormat
import android.os.Binder
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.integration.plugin.NativeMapControl
import com.aitech.weartak_civ.integration.plugin.NativeMapOverlay
import com.aitech.weartak_civ.integration.plugin.requireNativeOverlayCaller
import com.weartak.plugin.sdk.mapoverlay.v1.IPluginMapOverlayHost
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun NativePluginMapOverlay(
    overlay: NativeMapOverlay?,
    loading: Boolean,
    selecting: Boolean,
    onSelectDestination: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentSelect by rememberUpdatedState(onSelectDestination)
    var failed by remember(overlay) { mutableStateOf(false) }
    val session = remember(overlay) {
        overlay?.let {
            NativeOverlaySession(
                it,
                (context.applicationContext as WearTakApplication).pluginManager.settingsCoordinator,
                onSelect = { currentSelect() },
                onError = { failed = true },
                isResumed = { lifecycle.currentState == Lifecycle.State.RESUMED },
            )
        }
    }
    DisposableEffect(session) {
        onDispose { session?.close() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (overlay != null && session != null) {
            val diameter = minOf(maxWidth.value, maxHeight.value)
            overlay.controls.forEach { control ->
                val x = maxWidth / 2 + ((control.x - 0.5f) * diameter).dp - (control.sizeDp / 2f).dp
                val y = maxHeight / 2 + ((control.y - 0.5f) * diameter).dp - (control.sizeDp / 2f).dp
                key(overlay, control.id) {
                    AndroidView(
                        modifier = Modifier.offset(x, y).size(control.sizeDp.dp),
                        factory = { surfaceContext ->
                            SurfaceView(surfaceContext).apply {
                                setZOrderOnTop(true)
                                holder.setFormat(PixelFormat.TRANSLUCENT)
                                holder.addCallback(session.surfaceCallback(this, control))
                            }
                        },
                    )
                }
            }
        }
        val status = when {
            loading -> R.string.plugin_map_preview_loading
            overlay == null || failed -> R.string.plugin_map_preview_unavailable
            selecting -> R.string.plugin_map_preview_tap
            else -> null
        }
        if (status != null) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) {
                Text(stringResource(status), color = Color.White, fontSize = 10.sp,
                    modifier = Modifier.background(Color.Black).padding(horizontal = 4.dp, vertical = 2.dp))
            }
        }
    }
}

private class NativeOverlaySession(
    private val map: NativeMapOverlay,
    private val coordinator: com.aitech.weartak_civ.integration.plugin.PluginSettingsCoordinator,
    private val onSelect: () -> Unit,
    private val onError: () -> Unit,
    private val isResumed: () -> Boolean,
) {
    private val alive = AtomicBoolean(true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serial = Mutex()
    private val main = Handler(Looper.getMainLooper())
    private fun current() = alive.get() && !map.isClosed && isResumed() &&
        map.connection.asBinder().isBinderAlive && map.overlay.asBinder().isBinderAlive &&
        coordinator.connectionToken(map.pluginId) === map.connection
    private var deathLinked = false

    private val death = IBinder.DeathRecipient {
        main.post {
            if (alive.get()) {
                onError()
                close()
            }
        }
    }

    init {
        try {
            map.overlay.asBinder().linkToDeath(death, 0)
            deathLinked = true
        } catch (e: RemoteException) {
            Log.w(TAG, "Plugin overlay died before attachment", e)
            main.post {
                onError()
                close()
            }
        }
    }

    private val host = object : IPluginMapOverlayHost.Stub() {
        override fun requestPointSelection() {
            requireNativeOverlayCaller(Binder.getCallingUid(), map.pluginUid, current())
            main.post { if (current()) onSelect() }
        }
    }

    fun surfaceCallback(view: SurfaceView, control: NativeMapControl): SurfaceHolder.Callback =
        object : SurfaceHolder.Callback {
            private var generation = 0

            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                val token = view.hostToken
                val display = view.display
                if (token == null || display == null || width !in 1..512 || height !in 1..512) {
                    Log.w(TAG, "Overlay surface unavailable for ${control.id}")
                    onError()
                    return
                }
                val request = ++generation
                scope.launch {
                    serial.withLock {
                        if (!current() || request != generation) return@withLock
                        try {
                            val bundle = requireNotNull(withContext(Dispatchers.IO) {
                                map.overlay.createSurface(control.id, token, display.displayId, width, height, host)
                            })
                            val surface = bundle.getParcelable("surface", SurfaceControlViewHost.SurfacePackage::class.java)
                                ?: throw IllegalArgumentException("Plugin did not provide a surface")
                            var transferred = false
                            try {
                                if (current() && request == generation && holder.surface.isValid) {
                                    view.setChildSurfacePackage(surface)
                                    transferred = true
                                } else {
                                    withContext(Dispatchers.IO) { map.overlay.releaseSurface(control.id) }
                                }
                            } finally {
                                if (!transferred) surface.release()
                            }
                        } catch (e: RemoteException) {
                            Log.w(TAG, "Plugin surface creation failed", e)
                            if (current()) onError()
                        } catch (e: IllegalArgumentException) {
                            Log.w(TAG, "Invalid plugin surface", e)
                            if (current()) onError()
                        } catch (e: SecurityException) {
                            Log.w(TAG, "Plugin surface creation denied", e)
                            if (current()) onError()
                        } catch (e: IllegalStateException) {
                            Log.w(TAG, "Plugin overlay is no longer active", e)
                            if (current()) onError()
                        } catch (e: android.os.BadParcelableException) {
                            Log.w(TAG, "Plugin returned a malformed surface", e)
                            if (current()) onError()
                        }
                    }
                }
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                generation++
                scope.launch {
                    serial.withLock {
                        try {
                            withContext(Dispatchers.IO) { map.overlay.releaseSurface(control.id) }
                        } catch (e: RemoteException) {
                            Log.w(TAG, "Plugin surface release failed", e)
                        } catch (e: SecurityException) {
                            Log.w(TAG, "Plugin surface release denied", e)
                        } catch (e: IllegalStateException) {
                            Log.w(TAG, "Plugin overlay closed before surface release", e)
                        }
                    }
                }
            }
        }

    fun close() {
        if (!alive.compareAndSet(true, false)) return
        if (deathLinked) map.overlay.asBinder().unlinkToDeath(death, 0)
        scope.launch {
            serial.withLock {
                withContext(Dispatchers.IO) { map.close() }
            }
            scope.cancel()
        }
    }

    companion object {
        private const val TAG = "NativePluginMapOverlay"
    }
}
