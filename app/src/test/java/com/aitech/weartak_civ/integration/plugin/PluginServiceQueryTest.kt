package com.aitech.weartak_civ.integration.plugin

import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Bundle
import com.weartak.plugin.sdk.WearTakPluginContract
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginServiceQueryTest {

    private val component = ComponentName("com.weartak.plugin.sample", ".SamplePluginService")

    private fun metadataPackageManager(metadata: Bundle?): PackageManager = mockk {
        every {
            getServiceInfo(
                component,
                match<PackageManager.ComponentInfoFlags> {
                    it.value and PackageManager.GET_META_DATA.toLong() != 0L
                },
            )
        } returns ServiceInfo().apply { metaData = metadata }
    }

    @Test
    fun menuSubtitle_readsNonBlankServiceMetadata() {
        val metadata = Bundle().apply {
            putString("com.weartak.plugin.MENU_SUBTITLE", "Unfunded Request")
        }

        assertEquals(
            "Unfunded Request",
            PluginServiceQuery.menuSubtitle(metadataPackageManager(metadata), component),
        )
    }

    @Test
    fun menuSubtitle_ignoresMissingOrBlankMetadata() {
        val cases = listOf(null, Bundle()) + listOf("", " \n\t ").map { value ->
            Bundle().apply { putString(PluginServiceQuery.MENU_SUBTITLE, value) }
        }
        for (metadata in cases) {
            assertNull(PluginServiceQuery.menuSubtitle(metadataPackageManager(metadata), component))
        }
    }

    @Test
    fun menuSubtitle_fallsBackWhenServiceIsRemoved() {
        val pm = mockk<PackageManager> {
            every { getServiceInfo(component, any<PackageManager.ComponentInfoFlags>()) } throws
                PackageManager.NameNotFoundException("Removed")
        }

        assertNull(PluginServiceQuery.menuSubtitle(pm, component))
    }

    @Test
    fun menuSubtitle_fallsBackWhenMetadataAccessIsDenied() {
        val pm = mockk<PackageManager> {
            every { getServiceInfo(component, any<PackageManager.ComponentInfoFlags>()) } throws
                SecurityException("Denied")
        }

        assertNull(PluginServiceQuery.menuSubtitle(pm, component))
    }

    @Test
    fun displayName_readsOnlyNonBlankServiceMetadata() {
        for (name in listOf("MOPP", "MOPP Dev")) {
            val metadata = Bundle().apply { putString(PluginServiceQuery.DISPLAY_NAME, name) }
            assertEquals(name, PluginServiceQuery.displayName(metadataPackageManager(metadata), component))
        }
        for (metadata in listOf(null, Bundle(), Bundle().apply {
            putString(PluginServiceQuery.DISPLAY_NAME, " \n ")
        })) {
            assertNull(PluginServiceQuery.displayName(metadataPackageManager(metadata), component))
        }
    }

    @Test
    fun displayName_fallsBackWhenServiceIsRemovedOrAccessDenied() {
        for (error in listOf(PackageManager.NameNotFoundException("Removed"), SecurityException("Denied"))) {
            val pm = mockk<PackageManager> {
                every { getServiceInfo(component, any<PackageManager.ComponentInfoFlags>()) } throws error
            }
            assertNull(PluginServiceQuery.displayName(pm, component))
        }
    }

    private fun packageManager(vararg services: ResolveInfo): PackageManager = mockk {
        every {
            queryIntentServices(
                match<Intent> { it.action == WearTakPluginContract.ACTION_PLUGIN_SERVICE },
                any<PackageManager.ResolveInfoFlags>()
            )
        } returns services.toList()
    }

    private fun resolveInfo(
        packageName: String,
        className: String,
        permission: String? = WearTakPluginContract.PERMISSION_BIND_PLUGIN,
    ): ResolveInfo {
        val svc = ServiceInfo().apply {
            this.packageName = packageName
            name = className
            this.permission = permission
        }
        return ResolveInfo().apply { serviceInfo = svc }
    }

    @Test
    fun discover_includesMatchingService() {
        val pluginPkg = "com.weartak.plugin.sample"
        val ri = resolveInfo(pluginPkg, ".SamplePluginService")
        val hostPkg = "com.host.app"
        val found = PluginServiceQuery.discoverPluginComponents(packageManager(ri), hostPkg)
        assertTrue(found.any { it.packageName == pluginPkg })
    }

    @Test
    fun discover_excludesHostPackage() {
        val hostPkg = "com.host.app"
        val ri = resolveInfo(hostPkg, ".EchoService")
        val found = PluginServiceQuery.discoverPluginComponents(packageManager(ri), hostPkg)
        assertEquals(0, found.size)
    }

    @Test
    fun discover_excludesServicesWithoutBindPermission() {
        val pluginPkg = "com.weartak.plugin.noperm"
        val ri = resolveInfo(pluginPkg, ".NoPermService", permission = null)
        val found = PluginServiceQuery.discoverPluginComponents(packageManager(ri), "com.host.app")
        assertTrue(found.none { it.packageName == pluginPkg })
    }

    @Test
    fun discoverDevLaceOnlyForMatchingHostPermissionAndSigner() {
        val service = resolveInfo(LacePluginPolicy.DEV_PACKAGE, ".Service", DevPluginPolicy.PERMISSION)
        val pm = packageManager(service)
        val bytes = requireNotNull(javaClass.classLoader!!.getResourceAsStream("weartak-dev-public-cert.der"))
            .use { it.readBytes() }
        val signing = mockk<SigningInfo>()
        every { signing.apkContentsSigners } returns arrayOf(Signature(bytes))
        every { pm.checkSignatures(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE) } returns
            PackageManager.SIGNATURE_MATCH
        every { pm.getPackageInfo(LacePluginPolicy.DEV_PACKAGE, any<PackageManager.PackageInfoFlags>()) } returns
            PackageInfo().apply { signingInfo = signing }
        assertEquals(1, PluginServiceQuery.discoverPluginComponents(pm, LacePluginPolicy.DEV_HOST).size)
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, LacePluginPolicy.PRODUCTION_HOST).isEmpty())
        every { signing.apkContentsSigners } returns arrayOf(Signature(byteArrayOf(1, 2, 3)))
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, LacePluginPolicy.DEV_HOST).isEmpty())
    }

    @Test
    fun discoverDevPluginsRequiresMatchingDevHostPackageAndPinnedSigner() {
        val plugin = "com.weartak.plugin.mopp.dev"
        val service = resolveInfo(plugin, ".Service", DevPluginPolicy.PERMISSION)
        val pm = packageManager(service)
        val bytes = requireNotNull(javaClass.classLoader!!.getResourceAsStream("weartak-dev-public-cert.der"))
            .use { it.readBytes() }
        val signing = mockk<SigningInfo>()
        every { signing.apkContentsSigners } returns arrayOf(Signature(bytes))
        every { pm.checkSignatures(DevPluginPolicy.HOST, plugin) } returns PackageManager.SIGNATURE_MATCH
        every { pm.getPackageInfo(plugin, any<PackageManager.PackageInfoFlags>()) } returns
            PackageInfo().apply { signingInfo = signing }
        assertEquals(listOf(plugin),
            PluginServiceQuery.discoverPluginComponents(pm, DevPluginPolicy.HOST).map { it.packageName })
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, LacePluginPolicy.PRODUCTION_HOST).isEmpty())
        every { pm.checkSignatures(DevPluginPolicy.HOST, plugin) } returns PackageManager.SIGNATURE_NO_MATCH
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, DevPluginPolicy.HOST).isEmpty())
        every { pm.checkSignatures(DevPluginPolicy.HOST, plugin) } returns PackageManager.SIGNATURE_MATCH
        every { signing.apkContentsSigners } returns arrayOf(Signature(bytes), Signature(bytes))
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, DevPluginPolicy.HOST).isEmpty())
        every { signing.apkContentsSigners } returns arrayOf(Signature(byteArrayOf(1, 2, 3)))
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, DevPluginPolicy.HOST).isEmpty())
    }

    @Test
    fun discoverDevPermissionRejectsReleaseNamedPluginAndHost() {
        val service = resolveInfo("com.weartak.plugin.mopp", ".Service", DevPluginPolicy.PERMISSION)
        val pm = packageManager(service)
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, DevPluginPolicy.HOST).isEmpty())
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, LacePluginPolicy.PRODUCTION_HOST).isEmpty())
    }
}
