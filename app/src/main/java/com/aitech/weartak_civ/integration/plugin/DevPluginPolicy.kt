package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.security.MessageDigest

internal object DevPluginPolicy {
    const val HOST = "com.weartak.wearos.dev"
    const val PERMISSION = "com.weartak.wearos.dev.permission.BIND_PLUGIN"
    private const val SIGNER = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"

    internal fun approvedIdentity(
        hostPackage: String, pluginPackage: String, signaturesMatch: Boolean, digest: String,
    ): Boolean = hostPackage == HOST && pluginPackage != hostPackage &&
        pluginPackage.endsWith(".dev") && signaturesMatch && digest == SIGNER

    fun approvedPlugin(pm: PackageManager, hostPackage: String, pluginPackage: String): Boolean {
        if (hostPackage != HOST || pluginPackage == hostPackage || !pluginPackage.endsWith(".dev")) return false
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
            approvedIdentity(hostPackage, pluginPackage, true, digest)
        } catch (error: PackageManager.NameNotFoundException) {
            Log.w("WearTAK-DevPlugin", "Dev package or host unavailable", error)
            false
        } catch (error: SecurityException) {
            Log.w("WearTAK-DevPlugin", "Dev signer unavailable", error)
            false
        }
    }
}
