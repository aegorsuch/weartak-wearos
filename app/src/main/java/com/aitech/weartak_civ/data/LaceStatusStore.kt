package com.aitech.weartak_civ.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import com.aitech.weartak_civ.integration.plugin.LacePluginAvailability
import org.json.JSONObject

enum class LaceLevel { GREEN, YELLOW, RED, BLACK }

data class LaceReport(
    val liquid: LaceLevel,
    val ammo: LaceLevel,
    val casualties: LaceLevel,
    val equipment: LaceLevel,
    val wiaUrgent: Int,
    val wiaPriority: Int,
    val wiaRoutine: Int,
    val kia: Int,
    val liquidNeeds: String? = null,
    val ammoDetails: String? = null,
    val equipmentNotes: String? = null,
) {
    fun isValid(): Boolean =
        listOf(wiaUrgent, wiaPriority, wiaRoutine, kia).all { it in 0..MAX_COUNT } &&
            listOf(liquidNeeds, ammoDetails, equipmentNotes).all {
                it == null || (it.length <= MAX_NOTE && wellFormed(it) && it.none(Char::isISOControl))
            }

    fun toJson(): String = JSONObject().put("l", liquid.name).put("a", ammo.name)
        .put("c", casualties.name).put("e", equipment.name)
        .put("wu", wiaUrgent).put("wp", wiaPriority).put("wr", wiaRoutine).put("k", kia)
        .put("ln", liquidNeeds ?: JSONObject.NULL)
        .put("an", ammoDetails ?: JSONObject.NULL)
        .put("en", equipmentNotes ?: JSONObject.NULL).toString()

    companion object {
        const val MAX_COUNT = 99
        const val MAX_NOTE = 512

        private fun wellFormed(s: String): Boolean {
            var i = 0
            while (i < s.length) {
                val ch = s[i]
                if (Character.isHighSurrogate(ch)) {
                    if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return false
                    i++
                } else if (Character.isLowSurrogate(ch) || ch == '\uFFFE' || ch == '\uFFFF') return false
                i++
            }
            return true
        }

        private fun level(o: JSONObject, key: String) =
            LaceLevel.entries.firstOrNull { it.name == o.optString(key) }

        fun fromJson(raw: String?): LaceReport? = runCatching {
            val o = JSONObject(requireNotNull(raw))
            LaceReport(
                level(o, "l") ?: return null, level(o, "a") ?: return null,
                level(o, "c") ?: return null, level(o, "e") ?: return null,
                o.getInt("wu"), o.getInt("wp"), o.getInt("wr"), o.getInt("k"),
                if (o.isNull("ln")) null else o.getString("ln"),
                if (o.isNull("an")) null else o.getString("an"),
                if (o.isNull("en")) null else o.getString("en"),
            ).takeIf { it.isValid() }
        }.getOrNull()
    }
}

data class SavedLaceStatus(val report: LaceReport, val savedAtMillis: Long) {
    // Keeps the existing readable LACE format; notes are user text and stay verbatim.
    fun remarksSegment(): String {
        fun LaceLevel.remarksLabel() = if (this == LaceLevel.YELLOW) "AMBER" else name
        val notes = listOf(
            "Liquid" to report.liquidNeeds, "Ammo" to report.ammoDetails,
            "Equipment" to report.equipmentNotes,
        ).mapNotNull { (label, text) ->
            text?.takeIf { it.isNotBlank() }?.let { "$label: ${it.trim()}" }
        }.joinToString("; ")
        return "LACE: L:${report.liquid.remarksLabel()} A:${report.ammo.remarksLabel()} " +
            "C:${report.casualties.remarksLabel()} E:${report.equipment.remarksLabel()} " +
            "(WIA U:${report.wiaUrgent} P:${report.wiaPriority} R:${report.wiaRoutine} KIA:${report.kia})" +
            if (notes.isEmpty()) "" else " - $notes"
    }
}

data class LaceState(
    val revision: Long,
    val report: LaceReport?,
    val savedAtMillis: Long?,
    val active: Boolean,
    val contributing: Boolean,
    val lastMutationId: String?,
)

enum class LaceResultCode { OK, INVALID_REQUEST, REVISION_CONFLICT }

data class LaceResult(val code: LaceResultCode, val state: LaceState?) {
    val ok get() = code == LaceResultCode.OK
}

/** Persists the LACE report saved by the LACE plugin; active only after an explicit save. */
internal class LaceStatusStore(
    private val store: DataStore<Preferences>,
    private val available: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun read(): LaceState = snapshot(store.data.first())

    suspend fun save(revision: Long, mutationId: String?, report: LaceReport?): LaceResult {
        if (report == null || !report.isValid()) return invalid()
        val json = report.toJson()
        return mutate(revision, mutationId, "save:$revision:$json") {
            it[REPORT] = json
            it[SAVED_AT] = now()
            it[ACTIVE] = true
        }
    }

    suspend fun setActive(revision: Long, mutationId: String?, active: Boolean): LaceResult =
        mutate(revision, mutationId, "active:$revision:$active", requireSaved = active) { it[ACTIVE] = active }

    suspend fun reset(revision: Long, mutationId: String?): LaceResult =
        mutate(revision, mutationId, "reset:$revision") {
            it.remove(REPORT)
            it.remove(SAVED_AT)
            it[ACTIVE] = false
        }

    private suspend fun mutate(
        revision: Long,
        mutationId: String?,
        fingerprint: String,
        requireSaved: Boolean = false,
        change: (MutablePreferences) -> Unit,
    ): LaceResult = LacePluginAvailability.mutationLock.withLock {
        if (revision < 0 || mutationId == null || !MUTATION_ID.matches(mutationId)) return invalid()
        var code = LaceResultCode.OK
        LacePluginAvailability.beginMutation()
        var persistedRevision: Long? = null
        try {
        val persisted = store.edit { prefs ->
            code = when {
                prefs[LAST_MUTATION] == mutationId ->
                    if (prefs[LAST_REQUEST] == fingerprint) LaceResultCode.OK else LaceResultCode.INVALID_REQUEST
                (prefs[REVISION] ?: 0L) != revision -> LaceResultCode.REVISION_CONFLICT
                revision == Long.MAX_VALUE -> LaceResultCode.INVALID_REQUEST
                requireSaved && LaceReport.fromJson(prefs[REPORT]) == null -> LaceResultCode.INVALID_REQUEST
                else -> {
                    change(prefs)
                    prefs[REVISION] = revision + 1
                    prefs[LAST_MUTATION] = mutationId
                    prefs[LAST_REQUEST] = fingerprint
                    LaceResultCode.OK
                }
            }
        }
        persistedRevision = persisted[REVISION] ?: 0L
        LaceResult(code, snapshot(persisted))
        } finally {
            LacePluginAvailability.finishMutation(persistedRevision)
        }
    }

    private fun invalid() = LaceResult(LaceResultCode.INVALID_REQUEST, null)

    private fun snapshot(prefs: Preferences): LaceState {
        val report = LaceReport.fromJson(prefs[REPORT])
        return LaceState(
            revision = prefs[REVISION] ?: 0L,
            report = report,
            savedAtMillis = prefs[SAVED_AT].takeIf { report != null },
            active = prefs[ACTIVE] == true && report != null,
            contributing = savedFrom(prefs, available()) != null,
            lastMutationId = prefs[LAST_MUTATION],
        )
    }

    companion object {
        val REPORT = stringPreferencesKey("lace_report")
        val SAVED_AT = longPreferencesKey("lace_saved_at")
        val ACTIVE = booleanPreferencesKey("lace_active")
        val REVISION = longPreferencesKey("lace_revision")
        val LAST_MUTATION = stringPreferencesKey("lace_last_mutation")
        private val MUTATION_ID = Regex("[A-Za-z0-9._-]{1,128}")
        val LAST_REQUEST = stringPreferencesKey("lace_last_request")

        fun savedFrom(prefs: Preferences, packageUsable: Boolean): SavedLaceStatus? {
            val report = LaceReport.fromJson(prefs[REPORT]) ?: return null
            val savedAt = prefs[SAVED_AT] ?: return null
            return SavedLaceStatus(report, savedAt).takeIf { prefs[ACTIVE] == true && packageUsable }
        }
    }
}
