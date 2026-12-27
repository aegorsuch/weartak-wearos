package com.aitech.weartak_civ.integration.plugin

import android.graphics.drawable.Drawable

enum class PluginLoadingStatus {
    NOT_LOADED,
    BINDING,
    LOADED,
    NOT_INSTALLED,
    ERROR,
}

enum class PluginCompatibilityStatus {
    COMPATIBLE,
    INCOMPATIBLE,
    UNKNOWN,
}

data class PluginUI(
    val icon: Drawable?,
    val title: String,
    val desc: String,
    val loadingStatus: PluginLoadingStatus,
    val errorMessage: String = "None",
    val pluginId: String,
    val versionName: String,
    val packageName: String,
    val compatibility: PluginCompatibilityStatus = PluginCompatibilityStatus.UNKNOWN,
    val isLoaded: Boolean = false,
    val menuSubtitle: String? = null,
    val isEnabled: Boolean = isLoaded || loadingStatus == PluginLoadingStatus.BINDING,
) {
    val menuLabel: String?
        get() = when {
            packageName in setOf(
                "com.weartak.plugin.jumpmaster.dev",
                "com.weartak.plugin.omniblast",
                "com.weartak.plugin.omniblast.dev",
                "com.weartak.plugin.takcad",
                "com.weartak.plugin.takcad.dev",
                "com.weartak.plugin.uastool",
                "com.weartak.plugin.uastool.dev",
            ) -> null
            pluginId in setOf(
                "com.weartak.plugin.gotenna",
                "com.weartak.plugin.gotenna.dev",
                "com.weartak.plugin.takcad",
            ) -> null
            else -> menuSubtitle?.takeIf { it.isNotBlank() } ?: loadingStatus.toString()
        }
}
