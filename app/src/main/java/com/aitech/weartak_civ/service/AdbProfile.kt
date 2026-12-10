package com.aitech.weartak_civ.service

import android.content.Context
import com.aitech.weartak_civ.Utils
import com.aitech.weartak_civ.Utils.SettingsUtils.defaultRoleCategoryEntriesFromRaw
import com.aitech.weartak_civ.command.ChatCommand
import com.aitech.weartak_civ.command.ChatCommandRequest
import com.aitech.weartak_civ.command.ProfileHandler
import com.aitech.weartak_civ.command.ProfileOptions
import com.aitech.weartak_civ.command.ProfileStore
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.ProfileUnit
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.sexOptionsList
import kotlinx.coroutines.flow.first
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal class AdbProfileValues : ProfileStore {
    var callsign: String? = null
        private set
    var team: String? = null
        private set
    var role: Pair<String, String>? = null
        private set
    var height: Pair<Int, Int>? = null
        private set
    var weight: Int? = null
        private set
    var birthYear: Int? = null
        private set
    var sex: String? = null
        private set
    var userType: String? = null
        private set
    var pants: Int? = null
        private set
    var waist: Int? = null
        private set

    override suspend fun setCallsign(value: String) { callsign = value }
    override suspend fun setTeam(value: String) { team = value }
    override suspend fun setRole(category: String, role: String) { this.role = category to role }
    override suspend fun setHeight(feet: Int, inches: Int) { height = feet to inches }
    override suspend fun setWeight(pounds: Int) { weight = pounds }
    override suspend fun setBirthYear(year: Int) { birthYear = year }
    override suspend fun setSex(value: String) { sex = value }
    override suspend fun setUserType(value: String) { userType = value }
    override suspend fun setPantsLength(value: Int) { pants = value }
    override suspend fun setWaistSize(value: Int) { waist = value }

    val includesIdentity: Boolean get() = callsign != null || team != null || role != null
    override fun toString(): String = "AdbProfileValues(redacted)"
}

internal object AdbProfile {
    const val MAX_INPUT_BYTES = 2048
    private val keys = ProfileHandler.COMMAND_KEYS.getValue("setprofile")

    suspend fun options(context: Context, repo: DataRepository): ProfileOptions {
        val names = repo.getTeamNames.first().split(',')
        val colors = repo.getTeamColors.first().split(',')
        val teams = names.take(colors.size)
        val stored = Utils.SettingsUtils.selectableRoleCategories(repo.getCategoryRolesList.first())
        val roles = (stored.ifEmpty { context.defaultRoleCategoryEntriesFromRaw() })
            .flatMap { category -> category.roles.map { category.category to it } }
        return ProfileOptions(
            teams = { teams },
            roles = { roles },
            sexes = { sexOptionsList.map(context::getString) },
            userTypes = { ProfileUnit.entries.map { context.getString(it.labelRes) } }
        )
    }

    fun parse(input: ByteArray): Map<String, String>? {
        if (input.isEmpty() || input.size > MAX_INPUT_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(input)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            return null
        }
        val lines = text.split('\n').let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        if (lines.isEmpty() || lines.size > keys.size) return null
        val values = linkedMapOf<String, String>()
        for (raw in lines) {
            val line = raw.removeSuffix("\r")
            val separator = line.indexOf('=')
            if (separator <= 0) return null
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1)
            if (key !in keys || key in values || value.isBlank() ||
                value.toByteArray(StandardCharsets.UTF_8).size > 128 ||
                value.any { it.isISOControl() }) return null
            values[key] = value
        }
        return values
    }

    suspend fun validate(values: Map<String, String>, options: ProfileOptions): AdbProfileValues? {
        val result = AdbProfileValues()
        val request = ChatCommandRequest("", "", "", null, 0, 0, "")
        val validated = ProfileHandler(keys, { false }, options, result)
            .execute(ChatCommand("setprofile", values), request)
        return result.takeIf { validated.ok }
    }
}
