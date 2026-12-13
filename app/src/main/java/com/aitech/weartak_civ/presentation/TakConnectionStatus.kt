package com.aitech.weartak_civ.presentation

import android.content.Context
import androidx.annotation.StringRes
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.service.TAKConnectService
import java.text.NumberFormat

@StringRes
internal fun takServerSettingsTitle(serverCount: Int): Int =
    if (serverCount == 1) R.string.tak_server else R.string.tak_servers

@StringRes
internal fun takServerRowStatusLabel(checked: Boolean, masterEnabled: Boolean, status: String, offBodyWaiting: Boolean): Int? =
    if (checked) takServerStatusLabel(masterEnabled, status, offBodyWaiting)
        .takeUnless {
            it == R.string.tak_status_connected || it == R.string.plugin_route_connecting ||
                it == R.string.tak_status_not_connected
        }
    else null

@StringRes
internal fun takServerRowIconDescription(checked: Boolean, masterEnabled: Boolean, status: String, offBodyWaiting: Boolean): Int? {
    if (!checked || !masterEnabled) return null
    return takServerStatusLabel(masterEnabled, status, offBodyWaiting).takeIf {
        it == R.string.plugin_route_connecting || it == R.string.tak_status_not_connected
    }
}

@StringRes
internal fun sitxMainNetworkStatus(enabled: Boolean): Int? =
    if (enabled) R.string.enabled else null

@StringRes
internal fun takServerStatusLabel(enabled: Boolean, status: String, offBodyWaiting: Boolean): Int =
    when {
        !enabled -> R.string.tak_status_off
        status == TAKConnectService.TAK_SERVER_CONNECTION_FAILED_STRING -> R.string.tak_status_failed
        status == TAKConnectService.TAK_SERVER_CONNECTED_STRING -> R.string.tak_status_connected
        status == TAKConnectService.TAK_SERVER_CONNECTING_STRING -> R.string.plugin_route_connecting
        offBodyWaiting && status == TAKConnectService.TAK_SERVER_DISCONNECTED_STRING ->
            R.string.physio_not_worn
        else -> R.string.tak_status_not_connected
    }

@StringRes
internal fun takNetworkStatusOverride(
    masterEnabled: Boolean,
    enabledServerStatuses: List<String>,
    offBodyWaiting: Boolean,
): Int? = when {
    !masterEnabled || enabledServerStatuses.isEmpty() -> null
    TAKConnectService.TAK_SERVER_CONNECTION_FAILED_STRING in enabledServerStatuses ->
        R.string.tak_status_failed
    offBodyWaiting && enabledServerStatuses.all {
        it == TAKConnectService.TAK_SERVER_DISCONNECTED_STRING
    } -> R.string.physio_not_worn
    else -> null
}

internal fun takServerCounts(
    masterEnabled: Boolean,
    servers: List<Pair<Boolean, String>>,
    offBodyWaiting: Boolean,
): List<Pair<Int, Int>> {
    val labels = servers.map { (enabled, status) ->
        when {
            !masterEnabled || !enabled -> R.string.disabled
            status == TAKConnectService.TAK_SERVER_CONNECTED_STRING -> R.string.tak_status_connected
            status == TAKConnectService.TAK_SERVER_CONNECTING_STRING -> R.string.plugin_route_connecting
            status == TAKConnectService.TAK_SERVER_CONNECTION_FAILED_STRING -> R.string.tak_status_failed
            offBodyWaiting && status == TAKConnectService.TAK_SERVER_DISCONNECTED_STRING -> R.string.physio_not_worn
            else -> R.string.tak_status_not_connected
        }
    }
    return listOf(
        R.string.tak_status_connected, R.string.disabled, R.string.tak_status_not_connected,
        R.string.plugin_route_connecting, R.string.tak_status_failed, R.string.physio_not_worn,
    ).mapNotNull { label -> labels.count { it == label }.takeIf { it > 0 }?.let { label to it } }
}

internal fun takServerCountSummary(context: Context, counts: List<Pair<Int, Int>>, masterEnabled: Boolean): String {
    if (!masterEnabled) return ""
    if (counts.isEmpty()) return context.getString(R.string.unit_none)
    val numberFormat = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
    return counts.joinToString(", ") { (label, count) ->
        "${numberFormat.format(count)} ${context.getString(label)}"
    }
}
