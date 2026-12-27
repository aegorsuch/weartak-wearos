package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager

internal object AudioDetectorPluginPolicy {
    fun selectedPackage(hostPackage: String, releasePackage: String): String? {
        if (releasePackage != PluginDetectionEventBridge.DART_PACKAGE &&
            releasePackage != PluginDetectionEventBridge.FALCON_PACKAGE
        ) return null
        return when (hostPackage) {
            "com.weartak.wearos" -> releasePackage
            DevPluginPolicy.HOST -> "$releasePackage.dev"
            else -> null
        }
    }

    fun authorized(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean {
        val selected = listOf(
            PluginDetectionEventBridge.DART_PACKAGE,
            PluginDetectionEventBridge.FALCON_PACKAGE,
        ).any { selectedPackage(hostPackage, it) == pluginPackage }
        return selected && (hostPackage != DevPluginPolicy.HOST ||
            DevPluginPolicy.approvedPlugin(pm, hostPackage, pluginPackage))
    }
}
