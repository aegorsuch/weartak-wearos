package com.aitech.weartak_civ.integration.plugin

internal const val MAP_PREVIEW_CARD = "host.map.preview.v1"
internal const val MAP_PREVIEW_DESTINATION = "map.preview.destination"

internal fun hostedMapPreview(result: HostedPluginMainUiResult): List<HostedPluginMainUiCard>? {
    val cards = (result as? HostedPluginMainUiResult.Ready)?.cards ?: return null
    val marker = cards.firstOrNull() ?: return null
    if (marker.cardId != MAP_PREVIEW_CARD || marker.cardType != "STATUS") return null
    val actions = cards.drop(1)
    if (actions.isEmpty() || actions.size > 5 || actions.any {
            it.cardType != "ACTION" || it.action == null || it.action.enabled ||
                !it.cardId.matches(Regex("[a-z][a-z0-9_]{0,23}"))
        } || actions.map { it.cardId }.distinct().size != actions.size ||
        actions.count { it.action?.actionId == MAP_PREVIEW_DESTINATION } > 1) return null
    return actions
}
