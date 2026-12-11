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
import com.aitech.weartak_civ.BuildConfig
import com.weartak.plugin.sdk.WearTakPluginContract
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
        val service = resolveInfo(LacePluginPolicy.DEV_PACKAGE, ".Service", LacePluginPolicy.DEV_PERMISSION)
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
    fun devPermission_rejectedInReleaseWithoutCheckingSigner() {
        val pm = mockk<PackageManager>()
        assertEquals(false, PluginServiceQuery.acceptsPermission(
            pm, PluginServiceQuery.DEV_HOST_PACKAGE, component.packageName,
            PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = false,
        ))
        verify(exactly = 0) { pm.checkSignatures(any<String>(), any<String>()) }
    }

    @Test
    fun devHostOnlyDiscoversProductionServicesWhenPermissionGranted() {
        val host = PluginServiceQuery.DEV_HOST_PACKAGE
        val permission = WearTakPluginContract.PERMISSION_BIND_PLUGIN
        val pm = mockk<PackageManager>()
        every { pm.checkPermission(permission, host) } returns PackageManager.PERMISSION_DENIED
        assertEquals(false, PluginServiceQuery.acceptsPermission(pm, host, component.packageName, permission, true))
        every { pm.checkPermission(permission, host) } returns PackageManager.PERMISSION_GRANTED
        assertTrue(PluginServiceQuery.acceptsPermission(pm, host, component.packageName, permission, true))
        every { pm.checkPermission(permission, host) } throws SecurityException("Denied")
        assertEquals(false, PluginServiceQuery.acceptsPermission(pm, host, component.packageName, permission, true))
        assertTrue(PluginServiceQuery.acceptsPermission(pm, host, component.packageName, permission, false))
    }

    @Test
    fun discover_filtersInaccessibleProductionServiceForDevHost() {
        val host = PluginServiceQuery.DEV_HOST_PACKAGE
        val pm = packageManager(resolveInfo(component.packageName, component.className))
        every {
            pm.checkPermission(WearTakPluginContract.PERMISSION_BIND_PLUGIN, host)
        } returns PackageManager.PERMISSION_DENIED
        val found = PluginServiceQuery.discoverPluginComponents(pm, host)
        assertEquals(!(BuildConfig.DEBUG && BuildConfig.APPLICATION_ID.endsWith(".dev")), found.isNotEmpty())
    }

    @Test
    fun devPermission_requiresMatchingHostSigner() {
        val host = PluginServiceQuery.DEV_HOST_PACKAGE
        val plugin = component.packageName
        val pm = mockk<PackageManager>()
        every { pm.checkSignatures(host, plugin) } returns PackageManager.SIGNATURE_MATCH
        assertTrue(PluginServiceQuery.acceptsPermission(
            pm, host, plugin, PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = true,
        ))
        every { pm.checkSignatures(host, plugin) } returns PackageManager.SIGNATURE_NO_MATCH
        assertEquals(false, PluginServiceQuery.acceptsPermission(
            pm, host, plugin, PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = true,
        ))
        every { pm.checkSignatures(host, plugin) } returns PackageManager.SIGNATURE_UNKNOWN_PACKAGE
        assertEquals(false, PluginServiceQuery.acceptsPermission(
            pm, host, plugin, PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = true,
        ))
        every { pm.checkSignatures(host, plugin) } throws SecurityException("Denied")
        assertEquals(false, PluginServiceQuery.acceptsPermission(
            pm, host, plugin, PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = true,
        ))
        assertEquals(false, PluginServiceQuery.acceptsPermission(
            pm, "com.aitech.weartak_civ", plugin,
            PluginServiceQuery.DEV_BIND_PERMISSION, devHostEnabled = true,
        ))
    }

    @Test
    fun discover_devPermissionUsesBuildVariantAndHostSigner() {
        val host = PluginServiceQuery.DEV_HOST_PACKAGE
        val ri = resolveInfo(component.packageName, component.className, PluginServiceQuery.DEV_BIND_PERMISSION)
        val pm = packageManager(ri)
        every { pm.checkSignatures(host, component.packageName) } returns PackageManager.SIGNATURE_MATCH
        val found = PluginServiceQuery.discoverPluginComponents(pm, host)
        val expected = BuildConfig.DEBUG && BuildConfig.APPLICATION_ID.endsWith(".dev")
        assertEquals(expected, found.isNotEmpty())
        every { pm.checkSignatures(host, component.packageName) } returns PackageManager.SIGNATURE_NO_MATCH
        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, host).isEmpty())
    }

    @Test
    fun discover_rejectsDevPermissionForOtherHostPackage() {
        val host = BuildConfig.APPLICATION_ID
        val otherHost = if (host == "com.weartak.wearos.dev") {
            "com.aitech.weartak_civ.dev"
        } else {
            "com.weartak.wearos.dev"
        }
        val ri = resolveInfo(component.packageName, component.className, "$otherHost.permission.BIND_PLUGIN")
        val pm = packageManager(ri)

        assertTrue(PluginServiceQuery.discoverPluginComponents(pm, host).isEmpty())
        verify(exactly = 0) { pm.checkSignatures(any<String>(), any<String>()) }
    }
}
