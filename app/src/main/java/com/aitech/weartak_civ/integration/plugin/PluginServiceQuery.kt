package com.aitech.weartak_civ.integration.plugin

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.aitech.weartak_civ.BuildConfig
import com.weartak.plugin.sdk.WearTakPluginContract

/**
 * PackageManager query for plugin services — extracted for unit tests without booting
 * [com.aitech.weartak_civ.WearTakApplication].
 */
internal object PluginServiceQuery {
    const val MENU_SUBTITLE = "com.weartak.plugin.MENU_SUBTITLE"
    internal val DEV_HOST_PACKAGE = BuildConfig.APPLICATION_ID
    internal val DEV_BIND_PERMISSION = "$DEV_HOST_PACKAGE.permission.BIND_PLUGIN"

    internal fun acceptsPermission(
        pm: PackageManager,
        hostPackage: String,
        pluginPackage: String,
        permission: String?,
        devHostEnabled: Boolean,
    ): Boolean {
        if (permission == WearTakPluginContract.PERMISSION_BIND_PLUGIN) {
            if (!devHostEnabled || hostPackage != DEV_HOST_PACKAGE) return true
            return try {
                pm.checkPermission(permission, hostPackage) == PackageManager.PERMISSION_GRANTED
            } catch (e: SecurityException) {
                Log.w("PluginServiceQuery", "Cannot verify host plugin permission", e)
                false
            }
        }
        if (!devHostEnabled || hostPackage != DEV_HOST_PACKAGE || permission != DEV_BIND_PERMISSION) {
            return false
        }
        return try {
            pm.checkSignatures(hostPackage, pluginPackage) == PackageManager.SIGNATURE_MATCH
        } catch (e: SecurityException) {
            Log.w("PluginServiceQuery", "Cannot verify plugin signer: $pluginPackage", e)
            false
        }
    }

    fun menuSubtitle(pm: PackageManager, component: ComponentName): String? {
        return try {
            val service = pm.getServiceInfo(
                component,
                PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
            )
            service.metaData?.getString(MENU_SUBTITLE)?.takeIf { it.isNotBlank() }
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w("PluginServiceQuery", "Plugin service unavailable: $component", e)
            null
        } catch (e: SecurityException) {
            Log.w("PluginServiceQuery", "Plugin service metadata denied: $component", e)
            null
        }
    }

    fun discoverPluginComponents(pm: PackageManager, hostPackage: String): List<ComponentName> {
        val intent = Intent(WearTakPluginContract.ACTION_PLUGIN_SERVICE)
        val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = PackageManager.ResolveInfoFlags.of(
                (PackageManager.GET_META_DATA or PackageManager.MATCH_DEFAULT_ONLY).toLong()
            )
            pm.queryIntentServices(intent, flags)
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        }
        val out = LinkedHashMap<String, ComponentName>()
        for (ri in resolves) {
            val si = ri.serviceInfo ?: continue
            val pkg = si.packageName
            if (pkg == hostPackage) continue
            val accepted = if (pkg == LacePluginPolicy.DEV_PACKAGE &&
                si.permission == LacePluginPolicy.DEV_PERMISSION
            ) {
                LacePluginPolicy.approvedDevPlugin(pm, hostPackage, pkg)
            } else {
                acceptsPermission(
                    pm, hostPackage, pkg, si.permission,
                    BuildConfig.DEBUG && BuildConfig.APPLICATION_ID.endsWith(".dev"),
                )
            }
            if (!accepted) continue
            out.putIfAbsent(pkg, ComponentName(si.packageName, si.name))
        }
        return out.values.toList()
    }
}
