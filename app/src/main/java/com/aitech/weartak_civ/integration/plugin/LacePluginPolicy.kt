package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager

internal object LacePluginPolicy {
    const val PRODUCTION_PACKAGE = "com.weartak.plugin.lace"
    const val DEV_PACKAGE = "com.weartak.plugin.lace.dev"
    const val PRODUCTION_HOST = "com.weartak.wearos"
    const val DEV_HOST = DevPluginPolicy.HOST

    fun selectedPackage(hostPackage: String): String? = when (hostPackage) {
        DEV_HOST -> DEV_PACKAGE
        PRODUCTION_HOST -> PRODUCTION_PACKAGE
        else -> null
    }

    fun isSelected(hostPackage: String, pluginPackage: String): Boolean =
        pluginPackage == selectedPackage(hostPackage)

    internal fun approvedDevIdentity(
        hostPackage: String, pluginPackage: String, signaturesMatch: Boolean, digest: String,
    ): Boolean = pluginPackage == DEV_PACKAGE &&
        DevPluginPolicy.approvedIdentity(hostPackage, pluginPackage, signaturesMatch, digest)

    fun approvedDevPlugin(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean =
        pluginPackage == DEV_PACKAGE && DevPluginPolicy.approvedPlugin(pm, hostPackage, pluginPackage)

    fun authorized(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean =
        isSelected(hostPackage, pluginPackage) &&
            (pluginPackage != DEV_PACKAGE || approvedDevPlugin(pm, hostPackage, pluginPackage))
}
