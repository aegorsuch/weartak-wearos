package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.security.MessageDigest

internal object LacePluginPolicy {
    const val PRODUCTION_PACKAGE = "com.weartak.plugin.lace"
    const val DEV_PACKAGE = "com.weartak.plugin.lace.dev"
    const val PRODUCTION_HOST = "com.weartak.wearos"
    const val DEV_HOST = "com.weartak.wearos.dev"
    const val DEV_PERMISSION = "com.weartak.wearos.dev.permission.BIND_PLUGIN"
    private const val DEV_SIGNER = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"

    fun selectedPackage(hostPackage: String): String? = when (hostPackage) {
        DEV_HOST -> DEV_PACKAGE
        PRODUCTION_HOST -> PRODUCTION_PACKAGE
        else -> null
    }

    fun isSelected(hostPackage: String, pluginPackage: String): Boolean =
        pluginPackage == selectedPackage(hostPackage)

    internal fun approvedDevIdentity(
        hostPackage: String, pluginPackage: String, signaturesMatch: Boolean, digest: String,
    ): Boolean = hostPackage == DEV_HOST && pluginPackage == DEV_PACKAGE &&
        signaturesMatch && digest == DEV_SIGNER

    fun approvedDevPlugin(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean {
        if (hostPackage != DEV_HOST || pluginPackage != DEV_PACKAGE) return false
        return try {
            if (pm.checkSignatures(hostPackage, pluginPackage) != PackageManager.SIGNATURE_MATCH) return false
            val info = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(pluginPackage,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pluginPackage, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val signatures = info.signingInfo?.apkContentsSigners ?: return false
            if (signatures.size != 1) return false
            val digest = MessageDigest.getInstance("SHA-256").digest(signatures.single().toByteArray())
                .joinToString("") { "%02x".format(it) }
            approvedDevIdentity(hostPackage, pluginPackage, true, digest)
        } catch (error: PackageManager.NameNotFoundException) {
            Log.w("WearTAK-LACE", "Dev package or host unavailable", error)
            false
        } catch (error: SecurityException) {
            Log.w("WearTAK-LACE", "Dev signer unavailable", error)
            false
        }
    }

    fun authorized(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean =
        isSelected(hostPackage, pluginPackage) &&
            (pluginPackage != DEV_PACKAGE || approvedDevPlugin(pm, hostPackage, pluginPackage))
}
