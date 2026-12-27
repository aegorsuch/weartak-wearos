package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager
import com.weartak.plugin.sdk.openvpn.v1.OpenVpnHostContract

internal object OpenVpnPluginIdentity {
    private const val RELEASE_HOST_PACKAGE = "com.weartak.wearos"
    private const val DEV_HOST_PACKAGE = "com.weartak.wearos.dev"

    fun packageForHost(hostPackage: String): String? = when (hostPackage) {
        RELEASE_HOST_PACKAGE -> OpenVpnHostContract.PLUGIN_PACKAGE
        DEV_HOST_PACKAGE -> "${OpenVpnHostContract.PLUGIN_PACKAGE}.dev"
        else -> null
    }

    fun authorized(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean =
        pluginPackage == packageForHost(hostPackage) &&
            (hostPackage != DEV_HOST_PACKAGE || DevPluginPolicy.approvedPlugin(pm, hostPackage, pluginPackage))
}
