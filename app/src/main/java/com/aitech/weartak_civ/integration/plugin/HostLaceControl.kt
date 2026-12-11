package com.aitech.weartak_civ.integration.plugin

import android.os.Binder
import android.util.Log
import com.aitech.weartak_civ.data.LaceLevel
import com.aitech.weartak_civ.data.LaceReport
import com.aitech.weartak_civ.data.LaceResult
import com.aitech.weartak_civ.data.LaceResultCode
import com.aitech.weartak_civ.data.LaceState
import com.aitech.weartak_civ.data.LaceStatusStore
import com.weartak.plugin.sdk.lace.LaceContract
import com.weartak.plugin.sdk.lace.aidl.ILaceControlV1
import com.weartak.plugin.sdk.lace.model.LaceReportParcel
import com.weartak.plugin.sdk.lace.model.LaceResultCode as WireCode
import com.weartak.plugin.sdk.lace.model.LaceResultParcel
import com.weartak.plugin.sdk.lace.model.LaceStateParcel
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Host side of the LACE plugin control binder. Each call re-authorizes the caller; a successful
 * authorized call marks the package usable, a failed authorization or [close] on stop clears it.
 * A transient rebind keeps the saved report contributing; intentional detach in PluginManager
 * (disable/uninstall/discovery loss) or failed authorization clears usability.
 */
internal class HostLaceControl(
    private val store: LaceStatusStore,
    private val expectedUid: Int,
    private val authorize: () -> Boolean,
    private val callingUid: () -> Int = Binder::getCallingUid,
) : ILaceControlV1.Stub() {
    private val lock = Any()
    private var active = true

    init { LacePluginAvailability.acquire(this) }

    /** Binder lost or session stopped; package-level state is unchanged. */
    fun close() = synchronized(lock) {
        active = false
        LacePluginAvailability.release(this)
    }

    fun ready(): Boolean = synchronized(lock) {
        LacePluginAvailability.withOwnership {
            active && LacePluginAvailability.owns(this) && authorizeAndActivate()
        }
    }

    override fun read(): LaceResultParcel = call { store.read().let { LaceResult(LaceResultCode.OK, it) } }

    override fun save(revision: Long, mutationId: String?, report: LaceReportParcel?): LaceResultParcel =
        call {
            val domain = report?.takeIf { LaceContract.isValidReport(it) }?.toDomain()
            store.save(revision, mutationId.takeIf { LaceContract.isValidMutationId(it) }, domain)
        }

    override fun reset(revision: Long, mutationId: String?): LaceResultParcel =
        call { store.reset(revision, mutationId.takeIf { LaceContract.isValidMutationId(it) }) }

    override fun setActive(revision: Long, mutationId: String?, active: Boolean): LaceResultParcel =
        call { store.setActive(revision, mutationId.takeIf { LaceContract.isValidMutationId(it) }, active) }

    private fun call(action: suspend () -> LaceResult): LaceResultParcel = synchronized(lock) {
        if (callingUid() != expectedUid) return@synchronized rejected(WireCode.UNAUTHORIZED)
        LacePluginAvailability.withOwnership {
            if (!active || !LacePluginAvailability.owns(this)) return@withOwnership rejected(WireCode.INACTIVE_SESSION)
            try {
                if (!authorizeAndActivate()) return@withOwnership rejected(WireCode.UNAUTHORIZED)
                runBlocking { action() }.toWire()
            } catch (error: IOException) {
                Log.e(TAG, "Could not persist or read LACE state", error)
                rejected(WireCode.PERSISTENCE_FAILED)
            }
        }
    }

    private fun authorizeAndActivate(): Boolean {
        if (!authorize()) {
            active = false
            LacePluginAvailability.reject(this)
            return false
        }
        return LacePluginAvailability.activate(this)
    }

    private fun rejected(code: Int): LaceResultParcel {
        Log.w(TAG, "LACE control rejected code=$code")
        return LaceResultParcel(false, code, null)
    }

    private companion object {
        const val TAG = "WearTAK-LACE"
    }
}

internal fun LaceReportParcel.toDomain(): LaceReport? {
    fun level(s: String) = LaceLevel.entries.firstOrNull { it.name == s }
    return LaceReport(
        level(liquid) ?: return null, level(ammo) ?: return null,
        level(casualty) ?: return null, level(equipment) ?: return null,
        urgentWia, priorityWia, routineWia, kia,
        liquidNeeds, ammoDetails, equipmentNotes,
    ).takeIf { it.isValid() }
}

private fun LaceReport.toWire() = LaceReportParcel(
    liquid.name, ammo.name, casualties.name, equipment.name,
    wiaUrgent, wiaPriority, wiaRoutine, kia,
    liquidNeeds, ammoDetails, equipmentNotes,
)

private fun LaceState.toWire() = LaceStateParcel(
    revision, report?.toWire(), savedAtMillis, active, contributing, lastMutationId,
)

private fun LaceResult.toWire() = LaceResultParcel(
    ok,
    when (code) {
        LaceResultCode.OK -> WireCode.OK
        LaceResultCode.INVALID_REQUEST -> WireCode.INVALID_REQUEST
        LaceResultCode.REVISION_CONFLICT -> WireCode.REVISION_CONFLICT
    },
    state?.toWire(),
)
