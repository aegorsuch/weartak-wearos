package com.aitech.weartak_civ.presentation

import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.service.DittoPowerSuppression
import java.text.Collator
import java.util.Locale

internal data class NetworkConnectivityRow(
    val key: String,
    val title: String,
    val subtitle: String,
    val checked: Boolean,
    val toggle: (Boolean) -> Unit,
    val statusDescription: String = subtitle,
    val settingsRoute: String? = networkSettingsRoute(key),
    @DrawableRes val iconRes: Int? = networkConnectivityIcon(key),
    val pluginIcon: Drawable? = null,
    val suppressed: Boolean = false,
    @StringRes val suppressionLabel: Int = R.string.connection_route_suppressed,
    val toggleAvailable: Boolean = true,
    val showSubtitleWhenPhoneManaged: Boolean = false,
)

internal fun visibleNetworkSubtitle(row: NetworkConnectivityRow, subtitle: String): String =
    if (!row.checked && row.key in setOf("tak", "sitx")) "" else subtitle

@DrawableRes
internal fun networkConnectivityIcon(key: String): Int? = when (key) {
    "tak" -> R.drawable.tak_server_connected
    "companion" -> R.drawable.weartak_companion_plugin
    "multicast" -> R.drawable.multicast_connected
    "sitx" -> R.drawable.ic_connection_sitx_logo
    "ditto" -> R.drawable.ic_integration_ditto
    else -> null
}

internal fun networkSettingsRoute(key: String): String? = when (key) {
    "tak" -> "tak_servers"
    "companion" -> COMPANION_DETAILS_ROUTE
    "multicast" -> "tak_sa_multicast"
    "sitx" -> "sitx_tak_screen"
    else -> null
}

@StringRes
internal fun sitxNetworkStatus(enabled: Boolean, configured: Boolean, hasGroup: Boolean, connected: Boolean, authorized: Boolean?): Int? = when {
    !enabled -> null
    !configured || !hasGroup -> R.string.network_unconfigured
    authorized == false -> R.string.network_unauthorized
    connected -> R.string.network_connected_group
    else -> R.string.network_disconnected_group
}

@StringRes
internal fun sitxMainNetworkStatus(enabled: Boolean, configured: Boolean, hasGroup: Boolean): Int? = when {
    !enabled -> null
    !configured || !hasGroup -> R.string.network_unconfigured
    else -> R.string.enabled
}

internal fun sitxTokenAuthorized(token: String?, expiresAt: Long, now: Long): Boolean =
    !token.isNullOrBlank() && expiresAt > now + 30L

internal fun List<NetworkConnectivityRow>.alphabetizedConnections(locale: Locale): List<NetworkConnectivityRow> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
    return sortedWith { a, b ->
        collator.compare(a.title, b.title).takeIf { it != 0 } ?: a.key.compareTo(b.key)
    }
}

internal fun <T> List<T>.serversBeforeSitx(key: (T) -> String): List<T> {
    val server = firstOrNull { key(it) == "tak" } ?: return this
    if (none { key(it) == "sitx" }) return this
    return filterNot { key(it) == "tak" }.toMutableList().apply {
        add(indexOfFirst { key(it) == "sitx" }, server)
    }
}

internal fun pluginNetworkSubtitle(
    enabled: Boolean,
    disabledLabel: String,
    enabledLabel: String,
    dittoSubtitle: String?,
    routeSummary: String?,
): String = when {
    !enabled -> disabledLabel
    dittoSubtitle != null -> dittoSubtitle
    routeSummary != null -> routeSummary
    else -> enabledLabel
}

internal fun toggleStateAnnouncement(
    checked: Boolean,
    onLabel: String,
    offLabel: String,
    status: String,
    visibleDescription: String
): String? {
    if (status.isEmpty() || status == visibleDescription) return null
    return "${if (checked) onLabel else offLabel}, $status"
}
@StringRes
internal fun dittoSuppressionLabel(enabled: Boolean, reason: DittoPowerSuppression?): Int? = when {
    !enabled || reason == null -> null
    reason == DittoPowerSuppression.OFF_WRIST -> R.string.physio_not_worn
    else -> R.string.connection_route_suppressed
}
