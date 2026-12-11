package com.aitech.weartak_civ.cot

import android.os.Build
import com.aitech.weartak_civ.BuildConfig
import com.aitech.weartak_civ.data.DataRepository
import java.util.Locale

object CotDetailBuilder {
    data class DittoMetadata(val peerId: String, val deviceName: String, val version: String)

    fun ditto(metadata: DittoMetadata, ip: String = "0.0.0.0"): String =
        CotXml.element("ditto", listOf(
            "a" to CotXml.escape(metadata.peerId), "ip" to CotXml.escape(ip),
            "version" to CotXml.escape(metadata.version), "deviceName" to CotXml.escape(metadata.deviceName),
        ))

    fun takv(): String = CotXml.element("takv", listOf(
        "os" to Build.VERSION.SDK_INT,
        "version" to CotXml.escape(BuildConfig.VERSION_NAME),
        "device" to CotXml.escape("${Build.MANUFACTURER} ${Build.MODEL}"),
        "platform" to "WearTAK",
    ))

    fun status(battery: Int?, readiness: Boolean = false): String = CotXml.element("status", buildList {
        if (readiness) add("readiness" to "true")
        battery?.takeIf { it in 0..100 }?.let { add("battery" to it) }
    })

    // Keep device identity even without vitals: CoT consumers use it to identify WearTAK.
    fun physiology(uid: String, physio: DataRepository.PhysioData?, battery: Int?): String =
        deviceTelemetry("physiology", uid, physio, battery)

    fun biometrics(uid: String, physio: DataRepository.PhysioData?, battery: Int?): String =
        deviceTelemetry("biometrics", uid, physio, battery)

    private fun deviceTelemetry(tag: String, uid: String, physio: DataRepository.PhysioData?, battery: Int?): String {
        fun number(value: Number, format: String) =
            String.format(Locale.US, format, value.toDouble()).trimEnd('0').trimEnd('.')
        return "<$tag><device><model>WEAROS</model><uid>${CotXml.escape(uid)}</uid>" +
            buildString {
                physio?.heartRateBpm?.takeIf { it in 20..250 }?.let { append("<hr>$it</hr>") }
                physio?.skinTempF?.takeIf { it.isFinite() && it in 59f..113f }?.let {
                    append("<skt>${number(it, "%.1f")}</skt>")
                }
                physio?.exertion?.takeIf { it.isFinite() && it in 0.0..1.0 }?.let {
                    append("<exert>${number(it, "%.2f")}</exert>")
                }
                battery?.takeIf { it in 0..100 }?.let { append("<bat>$it</bat>") }
            } + "</device></$tag>"
    }

    fun dittoTrack(
        monitoredPhysio: DataRepository.PhysioData?,
        battery: Int,
        callsign: String,
        role: String,
        team: String,
        uid: String,
        course: Float,
        speed: Float,
        altitudeSource: String = "GPS",
        geopointSource: String = "GPS",
        dittoA: String?,
        dittoIp: String = "0.0.0.0",
        dittoVersion: String?,
        dittoDeviceName: String?,
        endpoint: String = "*:-1:stcp",
        remarks: String = "",
        observed: DataRepository.PhysioData? = null,
    ): String {
        require((dittoA == null && dittoVersion == null && dittoDeviceName == null) ||
            (dittoA != null && dittoVersion != null && dittoDeviceName != null))
        return CotXml.element("detail", content =
            takv() +
            CotXml.element("contact", listOf("endpoint" to CotXml.escape(endpoint), "callsign" to CotXml.escape(callsign))) +
            CotXml.element("uid", listOf("Droid" to CotXml.escape(uid))) +
            CotXml.element("precisionlocation", listOf(
                "altsrc" to CotXml.escape(altitudeSource), "geopointsrc" to CotXml.escape(geopointSource),
            )) +
            CotXml.element("__group", listOf("role" to CotXml.escape(role), "name" to CotXml.escape(team))) +
            status(battery) +
            "<remarks>${CotXml.escape(remarks)}</remarks>" +
            physiology(uid, observed ?: monitoredPhysio, battery) +
            biometrics(uid, observed ?: monitoredPhysio, battery) +
            CotXml.element("track", listOf("course" to course, "speed" to speed)) +
            (if (dittoA != null && dittoDeviceName != null && dittoVersion != null)
                ditto(DittoMetadata(dittoA, dittoDeviceName, dittoVersion), dittoIp) else ""),
        )
    }
}
