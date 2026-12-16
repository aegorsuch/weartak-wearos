package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import android.os.RemoteException
import android.util.Log
import com.weartak.plugin.sdk.mapoverlay.v1.IPluginMapOverlay
import java.util.concurrent.atomic.AtomicBoolean

internal const val NATIVE_MAP_OVERLAY_KEY = "com.weartak.plugin.mapoverlay.v1"
internal const val NATIVE_MAP_OVERLAY_CARD = "host.map.overlay.v1"
internal val nativeMapOverlaySessionMutex = kotlinx.coroutines.sync.Mutex()

internal data class NativeMapControl(val id: String, val x: Float, val y: Float, val sizeDp: Int)

internal data class NativeMapOverlay(
    val pluginId: String,
    val pluginUid: Int,
    val connection: com.weartak.plugin.sdk.aidl.IWearTakPlugin,
    val overlay: IPluginMapOverlay,
    val controls: List<NativeMapControl>,
    private val closed: AtomicBoolean = AtomicBoolean(),
) {
    val isClosed: Boolean get() = closed.get()

    @Synchronized fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            overlay.close()
        } catch (e: RemoteException) {
            Log.w("NativeMapOverlay", "Plugin overlay close failed", e)
        } catch (e: SecurityException) {
            Log.w("NativeMapOverlay", "Plugin overlay close denied", e)
        } catch (e: IllegalStateException) {
            Log.w("NativeMapOverlay", "Plugin overlay already closed", e)
        }
    }
}

internal sealed interface NativeMapOverlayLoad {
    data object Loading : NativeMapOverlayLoad
    data object Unavailable : NativeMapOverlayLoad
    data class Ready(val overlay: NativeMapOverlay) : NativeMapOverlayLoad
}

internal fun requireNativeOverlayCaller(callingUid: Int, pluginUid: Int, active: Boolean) {
    if (callingUid != pluginUid || !active) throw SecurityException("Inactive or unauthorized map overlay")
}

internal fun advertisesNativeMapOverlay(result: HostedPluginMainUiResult): Boolean {
    val card = (result as? HostedPluginMainUiResult.Ready)?.cards?.firstOrNull()
    return card?.cardId == NATIVE_MAP_OVERLAY_CARD && card.cardType == "STATUS"
}

internal fun parseNativeMapControls(layout: Bundle): List<NativeMapControl> {
    require(layout.keySet() == setOf("controls"))
    val controls = requireNotNull(layout.getParcelableArrayList("controls", Bundle::class.java))
    require(controls.size in 1..5)
    return controls.map { card ->
        require(card.keySet() == setOf("id", "x", "y", "sizeDp"))
        val id = requireNotNull(card.getString("id"))
        val x = card.getFloat("x", Float.NaN)
        val y = card.getFloat("y", Float.NaN)
        val size = card.getInt("sizeDp", -1)
        require(id.matches(Regex("[a-z][a-z0-9_]{0,23}")))
        require(x.isFinite() && x in 0f..1f && y.isFinite() && y in 0f..1f)
        require(size in 24..64)
        NativeMapControl(id, x, y, size)
    }.also { require(it.map(NativeMapControl::id).distinct().size == it.size) }
}
