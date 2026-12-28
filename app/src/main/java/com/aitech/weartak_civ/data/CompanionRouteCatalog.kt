package com.aitech.weartak_civ.data

import com.aitech.weartak_civ.data.model.TakRoute
import com.aitech.weartak_civ.data.model.TakRoutePoint
import org.json.JSONObject

internal object CompanionRouteCatalog {
    const val SOURCE_PREFIX = "companion-phone-map:"
    const val MAX_FRAME_BYTES = 65536

    data class RouteRecord(
        val serverId: String,
        val uid: String,
        val route: TakRoute,
        val revision: String?
    )

    data class Snapshot(val sequence: Long, val records: List<RouteRecord>) {
        val routes: List<TakRoute> get() = records.map { it.route }
    }

    data class Deletion(val sequence: Long, val serverId: String, val uid: String, val revision: String)

    fun parse(message: JSONObject): Snapshot {
        require(message.toString().toByteArray(Charsets.UTF_8).size <= MAX_FRAME_BYTES) {
            "Phone route snapshot too large"
        }
        val payload = message.getJSONObject("payload")
        require(payload.opt("routeVersion") == 1) { "Unsupported phone route version" }
        val sequence = payload.get("sequence")
        require(sequence is Int || sequence is Long) { "Invalid phone route sequence" }
        val version = (sequence as Number).toLong()
        require(version >= 0) { "Invalid phone route sequence" }
        val records = payload.getJSONArray("routes")
        require(records.length() <= 8) { "Too many phone routes" }
        var pointsTotal = 0
        val identities = mutableSetOf<Pair<String, String>>()
        val routes = (0 until records.length()).map { index ->
            val record = records.getJSONObject(index)
            val legacyRecord = if (record.has("revision")) {
                JSONObject(record.toString()).apply { remove("revision") }
            } else {
                record
            }
            require(legacyRecord.toString().toByteArray(Charsets.UTF_8).size <= 6000) {
                "Phone route too large"
            }
            require(record.opt("routeVersion") == 1) { "Unsupported route record version" }
            val server = record.requiredText("serverId")
            val uid = record.requiredText("uid")
            val name = record.requiredText("name")
            require(identities.add(server to uid)) { "Duplicate phone route" }
            val method = record.optionalText("method") ?: "Walking"
            require(method in setOf("Walking", "Swimming", "Driving", "Watercraft", "Flying")) {
                "Invalid phone route method"
            }
            val vertices = record.getJSONArray("points")
            require(vertices.length() in 2..64) { "Invalid phone route point count" }
            pointsTotal += vertices.length()
            require(pointsTotal <= 128) { "Too many phone route points" }
            val points = (0 until vertices.length()).map { pointIndex ->
                val point = vertices.getJSONObject(pointIndex)
                val lat = point.number("lat")
                val lon = point.number("lon")
                require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Invalid phone route coordinates" }
                val type = point.optionalText("type")
                require(type == null || type.toByteArray(Charsets.UTF_8).size <= 32) { "Invalid point type" }
                TakRoutePoint(lat, lon, name = point.optionalText("name"),
                    isCheckpoint = type == null || type != "b-m-p-c")
            }
            val route = TakRoute(uid, name, points, SOURCE_PREFIX + server,
                missionName = record.optionalText("missionName"),
                sender = record.optionalText("senderUid"), method = method, phoneMirror = true)
            RouteRecord(server, uid, route, record.optionalRevision())
        }
        return Snapshot(version, routes)
    }

    fun parseDeletion(message: JSONObject): Deletion {
        require(message.toString().toByteArray(Charsets.UTF_8).size <= MAX_FRAME_BYTES) {
            "Phone route deletion too large"
        }
        val payload = message.getJSONObject("payload")
        require(payload.opt("routeVersion") == 1) { "Unsupported phone route version" }
        val sequence = payload.opt("sequence")
        require(sequence is Int || sequence is Long) { "Invalid phone route sequence" }
        val version = (sequence as Number).toLong()
        require(version >= 0) { "Invalid phone route sequence" }
        val serverId = payload.requiredText("serverId")
        val uid = payload.requiredText("uid")
        val revision = payload.requiredText("revision")
        require(REVISION_PATTERN.matches(revision)) { "Invalid phone route revision" }
        return Deletion(version, serverId, uid, revision)
    }

    private fun JSONObject.requiredText(key: String): String =
        (opt(key) as? String)?.also {
            require(it.isNotBlank() && it.length <= 512 && !it.any(Char::isISOControl)) { "Invalid $key" }
        } ?: throw IllegalArgumentException("Invalid $key")

    private fun JSONObject.optionalText(key: String): String? =
        if (!has(key) || isNull(key)) null else requiredText(key)

    private fun JSONObject.optionalRevision(): String? {
        if (!has("revision")) return null
        val revision = opt("revision") as? String
            ?: throw IllegalArgumentException("Invalid phone route revision")
        require(REVISION_PATTERN.matches(revision)) { "Invalid phone route revision" }
        return revision
    }

    private fun JSONObject.number(key: String): Double =
        (opt(key) as? Number)?.toDouble()?.also {
            require(it.isFinite()) { "Invalid $key" }
        } ?: throw IllegalArgumentException("Invalid $key")

    private val REVISION_PATTERN = Regex("[0-9a-f]{64}")
}
