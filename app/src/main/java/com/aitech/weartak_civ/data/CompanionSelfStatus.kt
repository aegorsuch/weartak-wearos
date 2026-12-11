package com.aitech.weartak_civ.data

import com.aitech.weartak_civ.Utils
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

data class PhysioSample<T>(val value: T, val measuredAtMillis: Long)
data class SavedMoppStatus(val status: MoppStatus, val savedAtMillis: Long?)

data class SelfStatusPolicy(
    val moppEnabled: Boolean,
    val savedMopp: SavedMoppStatus?,
    val monitoring: Boolean,
    val heartRateEnabled: Boolean,
    val skinTemperatureEnabled: Boolean,
    val worn: Boolean,
    val age: Int,
    val restingHeartRate: Int,
    val lace: SavedLaceStatus? = null
)

data class SelfStatusInputs(
    val policy: SelfStatusPolicy,
    val heartRate: PhysioSample<Int>?,
    val skinTemperature: PhysioSample<Float>?,
    val laceGeneration: Long? = null,
)

internal data class SelfStatusPhysio(
    val hr: Int? = null, val measuredAt: Long? = null,
    val sktF: Float? = null, val sktFMeasuredAt: Long? = null,
    val exert: Double? = null, val exertMeasuredAt: Long? = null
)

internal data class SelfStatusSnapshot(
    val ppe: SavedMoppStatus?,
    val physio: SelfStatusPhysio?,
    val lace: SavedLaceStatus? = null
)

internal fun selfStatusSnapshot(input: SelfStatusInputs, now: Long, allowOlderSamples: Boolean = false): SelfStatusSnapshot {
    fun eligible(time: Long) = time > 0 && time <= now + 30_000L &&
        (allowOlderSamples || time >= now - 120_000L)
    val policy = input.policy
    val mayMeasure = policy.monitoring && policy.worn
    val hr = input.heartRate?.takeIf {
        mayMeasure && policy.heartRateEnabled && it.value in 20..250 && eligible(it.measuredAtMillis)
    }
    val skin = input.skinTemperature?.takeIf {
        mayMeasure && policy.skinTemperatureEnabled && it.value.isFinite() &&
            it.value in 59f..113f && eligible(it.measuredAtMillis)
    }
    val exertion = hr?.let {
        Utils.PhysioUtils.calculateExertion(it.value, policy.age, policy.restingHeartRate)
    }?.takeIf { it.isFinite() && it in 0.0..1.0 }
    return SelfStatusSnapshot(
        ppe = policy.savedMopp.takeIf { policy.moppEnabled },
        lace = policy.lace,
        physio = if (hr == null && skin == null) null else SelfStatusPhysio(
            hr?.value, hr?.measuredAtMillis, skin?.value, skin?.measuredAtMillis,
            exertion, hr?.measuredAtMillis.takeIf { exertion != null }
        )
    )
}

internal class CompanionSelfStatus {
    private var generation: Long? = null
    private var session: String? = null
    private var sequence = 0L
    private var lastSentAt: Long? = null
    private var lastPolicy: SelfStatusPolicy? = null
    private var lastSnapshot: SelfStatusSnapshot? = null

    @Synchronized fun reset() {
        generation = null
        session = null
        sequence = 0
        lastSentAt = null
        lastPolicy = null
        lastSnapshot = null
    }

    @Synchronized fun negotiate(currentGeneration: Long) {
        if (generation == currentGeneration) return
        reset()
        generation = currentGeneration
        session = UUID.randomUUID().toString()
    }

    @Synchronized fun active(currentGeneration: Long): Boolean =
        generation == currentGeneration && lastSentAt != null

    @Synchronized fun invalidateSentSnapshot() {
        lastSentAt = null
        lastPolicy = null
        lastSnapshot = null
    }

    @Synchronized fun acceptsSession(currentGeneration: Long, token: String?): Boolean =
        generation == currentGeneration && session != null && session == token

    @Synchronized fun sendIfDue(
        currentGeneration: Long,
        deviceUid: String,
        input: SelfStatusInputs,
        nowMillis: Long,
        elapsedMillis: Long,
        send: (String) -> Boolean
    ): Boolean? {
        if (generation != currentGeneration) return null
        require(deviceUid.isNotBlank() && deviceUid.length <= 512 && deviceUid.none(Char::isISOControl))
        val snapshot = selfStatusSnapshot(input, nowMillis)
        val previous = lastSnapshot
        val removed = previous != null && (
            (previous.ppe != null && snapshot.ppe == null) ||
                (previous.lace != null && snapshot.lace == null) ||
                (previous.physio?.hr != null && snapshot.physio?.hr == null) ||
                (previous.physio?.sktF != null && snapshot.physio?.sktF == null) ||
                (previous.physio?.exert != null && snapshot.physio?.exert == null))
        val since = lastSentAt?.let { elapsedMillis - it }
        val urgent = since == null || lastPolicy != input.policy || removed
        if (!urgent && since != null && since < 55_000 &&
            (snapshot == previous || since < 15_000)) return null

        fun iso(time: Long) = Instant.ofEpochMilli(time).toString()
        val ppe = snapshot.ppe?.let {
            JSONObject().put("level", if (it.status == MoppStatus.NONE) "None" else "MOPP ${it.status.key}")
                .put("savedAt", it.savedAtMillis?.let(::iso) ?: JSONObject.NULL)
        }
        val lace = snapshot.lace?.let { s ->
            val r = s.report
            JSONObject().put("liquid", r.liquid.name).put("ammo", r.ammo.name)
                .put("casualty", r.casualties.name).put("equipment", r.equipment.name)
                .put("urgentWia", r.wiaUrgent).put("priorityWia", r.wiaPriority)
                .put("routineWia", r.wiaRoutine).put("kia", r.kia).apply {
                    r.liquidNeeds?.let { put("liquidNeeds", it) }
                    r.ammoDetails?.let { put("ammoDetails", it) }
                    r.equipmentNotes?.let { put("equipmentNotes", it) }
                }.put("savedAt", iso(s.savedAtMillis))
        }
        val physio = snapshot.physio?.let {
            JSONObject().apply {
                it.hr?.let { hr -> put("hr", hr); put("measuredAt", iso(requireNotNull(it.measuredAt))) }
                it.sktF?.let { skin -> put("sktF", skin.toDouble()); put("sktFMeasuredAt", iso(requireNotNull(it.sktFMeasuredAt))) }
                it.exert?.let { exert -> put("exert", exert); put("exertMeasuredAt", iso(requireNotNull(it.exertMeasuredAt))) }
            }
        }
        val payload = JSONObject().put("version", 1).put("session", session).put("seq", sequence)
            .put("deviceUid", deviceUid).put("model", "WEAROS")
            .put("ppe", ppe ?: JSONObject.NULL).put("lace", lace ?: JSONObject.NULL).put("physio", physio ?: JSONObject.NULL)
        val envelope = JSONObject().put("vers", 1).put("msgType", "self_status")
            .put("msgUid", deviceUid).put("src", "wearos").put("payload", payload).toString()
        if (!send(envelope)) return false
        sequence++
        lastSentAt = elapsedMillis
        lastPolicy = input.policy
        lastSnapshot = snapshot
        return true
    }
}
