package com.aitech.weartak_civ.integration.plugin

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.cep.plugin.PluginTrust
import com.weartak.plugin.sdk.model.PluginInfoParcel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Duration

/**
 * Bind / unbind / discovery orchestration for [PluginManager] without a real plugin APK.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginManagerLifecycleMockTest {

    private val pluginPkg = "com.weartak.fake.plugin"
    private val hostPkg = "com.aitech.weartak_civ"

    @Before
    fun setup() {
        PluginDiagnostics.resetForTest()
        PluginIngressLocator.clearTestOverride()
    }

    @After
    fun tearDown() {
        PluginIngressLocator.clearTestOverride()
        LacePluginAvailability.setUsable(false)
    }

    private fun noopPluginTrust(): PluginTrust = mockk(relaxed = true)

    private fun stubIngressSenderPackages(ingress: PluginIngressPort, pkgs: Set<String>) {
        every { ingress.packagesForUid(any(), any()) } returns pkgs
    }

    private fun resolveInfoFor(
        pkg: String,
        className: String,
        permission: String? = com.weartak.plugin.sdk.WearTakPluginContract.PERMISSION_BIND_PLUGIN,
    ): ResolveInfo {
        val si = ServiceInfo().apply {
            packageName = pkg
            name = className
            this.permission = permission
        }
        return ResolveInfo().apply { serviceInfo = si }
    }

    private fun mockHostApp(
        resolveList: List<ResolveInfo>,
        onBind: (Intent, ServiceConnection) -> Unit = { _, _ -> },
    ): WearTakApplication {
        val pm = mockk<PackageManager>(relaxed = true)
        @Suppress("DEPRECATION")
        every { pm.queryIntentServices(any<Intent>(), any<Int>()) } returns resolveList
        every { pm.queryIntentServices(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns resolveList
        @Suppress("DEPRECATION")
        every { pm.getApplicationInfo(any<String>(), any<Int>()) } returns ApplicationInfo().apply {
            uid = 10_001
        }

        val app = mockk<WearTakApplication>(relaxed = true)
        every { app.packageName } returns hostPkg
        every { app.packageManager } returns pm
        every {
            app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>())
        } answers {
            val intent = invocation.args[0] as Intent
            val conn = invocation.args[1] as ServiceConnection
            onBind(intent, conn)
            true
        }
        every { app.unbindService(any<ServiceConnection>()) } answers { }
        return app
    }

    @Test
    fun disablingOrRemovingLaceClearsAvailabilityEvenWithoutBinding() {
        val app = mockHostApp(emptyList())
        every { app.packageName } returns LacePluginPolicy.PRODUCTION_HOST
        val manager = PluginManager(app, mockk(relaxed = true), noopPluginTrust())
        LacePluginAvailability.setUsable(true)
        manager.unbindPackage(LacePluginAvailability.PACKAGE)
        assertFalse(LacePluginAvailability.usable.value)
        LacePluginAvailability.setUsable(true)
        manager.onPackageRemoved(LacePluginAvailability.PACKAGE)
        assertFalse(LacePluginAvailability.usable.value)
        LacePluginAvailability.setUsable(true)
        manager.refreshBindings()
        assertFalse(LacePluginAvailability.usable.value)
    }

    @Test
    fun discoveredEnabledDittoRemainsSelectedBeforeBindingButDisabledOrAbsentDoesNot() {
        val packageName = TrustedCommunityPlugin.PACKAGE
        val state = mockk<PluginStateStore>()
        every { state.isEnabled(packageName) } returns true
        val app = mockHostApp(listOf(resolveInfoFor(packageName, ".Service")))
        val manager = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = state)
        assertTrue(manager.dittoCotSelected())
        every { state.isEnabled(packageName) } returns false
        assertFalse(manager.dittoCotSelected())
        val absent = PluginManager(mockHostApp(emptyList()), mockk(relaxed = true), noopPluginTrust(),
            pluginStateStore = state)
        every { state.isEnabled(packageName) } returns true
        assertFalse(absent.dittoCotSelected())
    }

    @Test
    fun discoveredPackageRemainsInstalledBeforeDiagnosticsRefresh() {
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc")))
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        val manager = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, manager, store)
        try {
            PluginDiagnostics.resetForTest()
            repository.refresh()
            val plugin = repository.plugins.value.single()
            assertEquals(pluginPkg, plugin.packageName)
            assertEquals(PluginLoadingStatus.NOT_LOADED, plugin.loadingStatus)
        } finally {
            repository.close()
            manager.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun pluginTitlePrefersConnectedNameThenOptInMetadataThenApplicationLabel() {
        val component = ComponentName(pluginPkg, ".FakeSvc")
        val app = mockHostApp(emptyList())
        val pm = app.packageManager
        val service = ServiceInfo().apply {
            metaData = Bundle().apply { putString(PluginServiceQuery.DISPLAY_NAME, "MOPP") }
        }
        every { pm.getServiceInfo(component, any<PackageManager.ComponentInfoFlags>()) } returns service
        every { pm.getPackageInfo(pluginPkg, any<PackageManager.PackageInfoFlags>()) } returns
            PackageInfo().apply {
                applicationInfo = ApplicationInfo().apply { nonLocalizedLabel = "WearTAK Plugin MOPP" }
            }
        val manager = mockk<PluginManager>(relaxed = true)
        val connection = mockk<PluginConnection>()
        every { manager.discoverPluginComponents() } returns listOf(component)
        every { manager.connectionFor(pluginPkg) } returns null
        val repository = HostPluginRepository(app, manager, mockk(relaxed = true))
        try {
            assertEquals("MOPP", repository.plugins.value.single().title)
            assertFalse(repository.plugins.value.single().isEnabled)
            assertFalse(repository.plugins.value.single().isLoaded)
            service.metaData.putString(PluginServiceQuery.DISPLAY_NAME, "MOPP Dev")
            repository.refresh()
            assertEquals("MOPP Dev", repository.plugins.value.single().title)
            every { manager.connectionFor(pluginPkg) } returns connection
            every { connection.pluginInfoSnapshot() } returns PluginInfoParcel(
                pluginId = pluginPkg, displayName = "Connected", versionName = "1", packageName = pluginPkg,
            )
            repository.refresh()
            assertEquals("Connected", repository.plugins.value.single().title)
            every { manager.connectionFor(pluginPkg) } returns null
            service.metaData.clear()
            repository.refresh()
            assertEquals("WearTAK Plugin MOPP", repository.plugins.value.single().title)
        } finally {
            repository.close()
        }
    }

    @Test
    fun installEnablesPluginUpdatePreservesDisableAndUninstallRemovesEntry() {
        val context = RuntimeEnvironment.getApplication()
        val store = PluginStateStore(context)
        store.remove(pluginPkg)
        val app = mockHostApp(emptyList())
        every { app.getSharedPreferences("plugin_loading", any()) } returns
            context.getSharedPreferences("plugin_loading", android.content.Context.MODE_PRIVATE)
        val manager = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, manager, store)
        try {
            assertTrue(repository.plugins.value.isEmpty())
            every { app.packageManager.queryIntentServices(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns
                listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))
            repository.onPackageChanged(pluginPkg)
            assertTrue(store.isEnabled(pluginPkg))
            assertTrue(manager.hasConnectionForTest(pluginPkg))
            assertEquals(pluginPkg, repository.plugins.value.single().packageName)

            repository.unloadPlugin(pluginPkg)
            assertFalse(PluginStateStore(context).isEnabled(pluginPkg))
            repository.onPackageChanged(pluginPkg)
            assertFalse(store.isEnabled(pluginPkg))
            assertFalse(manager.hasConnectionForTest(pluginPkg))
            assertEquals(pluginPkg, repository.plugins.value.single().packageName)

            every { app.packageManager.queryIntentServices(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns emptyList()
            PluginDiagnostics.markDiscovered(listOf(pluginPkg))
            repository.onPackageRemoved(pluginPkg)
            assertTrue(repository.plugins.value.isEmpty())
            assertTrue(store.isEnabled(pluginPkg))
        } finally {
            repository.close()
            manager.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun refreshBindings_bindsDiscoveredPluginsOnce() {
        val ri = resolveInfoFor(pluginPkg, ".FakeSvc")
        val captured = mutableListOf<ServiceConnection>()
        val app = mockHostApp(listOf(ri)) { intent, conn ->
            if (conn !in captured) captured.add(conn)
            val cn = intent.component!!
            conn.onServiceConnected(cn, FakeWearTakPlugin(pluginPkg).asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        awaitPluginLifecycle(pluginPkg)
        mgr.refreshBindings()
        assertTrue(mgr.hasConnectionForTest(pluginPkg))
        assertEquals(1, mgr.activeConnectionCountForTest())
        assertEquals(1, captured.size)
        val snap = PluginDiagnostics.snapshot()
        assertTrue(snap.discovered.contains(pluginPkg))
        assertTrue(snap.bound.contains(pluginPkg))
        assertTrue(snap.connected.contains(pluginPkg))
    }

    @Test
    fun initializedConnectionNotifiesRepositoryOfLoadedState() {
        val packageName = TrustedCommunityPlugin.PACKAGE
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(packageName, true)
        val app = mockHostApp(listOf(resolveInfoFor(packageName, ".FakeSvc")))
        val manager = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, manager, store)
        try {
            manager.refreshBindings()
            val before = repository.plugins.value
            assertFalse(before.single().isLoaded)
            val first = manager.connectionForTest(packageName)!!
            assertEquals(null, manager.dittoReadyConnection.value)
            PluginDiagnostics.markConnected(packageName)
            manager.onConnectionInitialized(first)
            val after = repository.plugins.value
            assertTrue(after.single().isLoaded)
            assertEquals(PluginLoadingStatus.LOADED, after.single().loadingStatus)
            assertTrue(before != after)
            assertTrue(manager.dittoReadyConnection.value === first)

            manager.detachPackage(packageName)
            assertEquals(null, manager.dittoReadyConnection.value)
            manager.refreshBindings()
            val replacement = manager.connectionForTest(packageName)!!
            PluginDiagnostics.markConnected(packageName)
            manager.onConnectionInitialized(replacement)
            assertTrue(manager.dittoReadyConnection.value === replacement)
            manager.onConnectionInitialized(first)
            assertTrue(manager.dittoReadyConnection.value === replacement)
        } finally {
            repository.close()
            manager.shutdownAll()
            store.remove(packageName)
        }
    }

    @Test
    fun refreshBindings_skipsPersistedDisabledPlugin() {
        val ri = resolveInfoFor(pluginPkg, ".FakeSvc")
        val app = mockHostApp(listOf(ri))
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val stateStore = mockk<PluginStateStore>()
        every { stateStore.isEnabled(pluginPkg) } returns false
        val mgr = PluginManager(
            app,
            ingress,
            noopPluginTrust(),
            pluginStateStore = stateStore,
        )

        mgr.refreshBindings()

        assertFalse(mgr.hasConnectionForTest(pluginPkg))
        verify(exactly = 0) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun packageReplacement_preservesDisabledStateAcrossDiscoveryRetry() {
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(pluginPkg, false)
        store.setHidden(pluginPkg, true)
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc")))
        val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, mgr, store)
        try {
            repository.onPackageChanged(pluginPkg)
            repository.retryPackageDiscovery(pluginPkg)

            assertFalse(PluginStateStore(RuntimeEnvironment.getApplication()).isEnabled(pluginPkg))
            assertFalse(store.isHidden(pluginPkg))
            assertEquals(pluginPkg, repository.plugins.value.single().packageName)
            assertFalse(mgr.hasConnectionForTest(pluginPkg))
            verify(exactly = 0) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
        } finally {
            repository.close()
            mgr.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun packageReplacement_preservesEnabledStateAndRebinds() {
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(pluginPkg, true)
        val captured = mutableListOf<ServiceConnection>()
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))) { _, conn ->
            captured.add(conn)
        }
        val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, mgr, store)
        try {
            mgr.refreshBindings()
            repository.onPackageChanged(pluginPkg)
            val replacement = mgr.connectionForTest(pluginPkg)
            repository.retryPackageDiscovery(pluginPkg)

            assertTrue(PluginStateStore(RuntimeEnvironment.getApplication()).isEnabled(pluginPkg))
            assertTrue(mgr.hasConnectionForTest(pluginPkg))
            assertTrue(mgr.connectionForTest(pluginPkg) === replacement)
            assertEquals(2, captured.size)
            verify(exactly = 1) { app.unbindService(captured[0]) }
            verify(exactly = 0) { app.unbindService(captured[1]) }
        } finally {
            repository.close()
            mgr.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun packageDiscoveryRetry_keepsInitializedReplacementRunning() {
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(pluginPkg, true)
        val plugin = FakeWearTakPlugin(pluginPkg)
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))) { intent, conn ->
            conn.onServiceConnected(intent.component, plugin.asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, mgr, store)
        try {
            repository.onPackageChanged(pluginPkg)
            awaitPluginLifecycle(pluginPkg)
            val replacement = mgr.connectionForTest(pluginPkg)
            assertTrue(pluginPkg in PluginDiagnostics.snapshot().connected)
            assertEquals(1, plugin.initializePluginV2Calls)

            repository.retryPackageDiscovery(pluginPkg)
            awaitPluginLifecycle(pluginPkg)

            assertTrue(mgr.connectionForTest(pluginPkg) === replacement)
            assertEquals(1, plugin.initializePluginV2Calls)
            assertEquals(0, plugin.stopCalls)
            assertEquals(0, plugin.shutdownCalls)
            verify(exactly = 0) { app.unbindService(any<ServiceConnection>()) }
        } finally {
            repository.close()
            mgr.shutdownAll()
            awaitPluginLifecycle(pluginPkg)
            store.remove(pluginPkg)
        }
    }

    @Test
    fun actualRemoval_clearsDisabledStateAndReinstallBindsByDefault() {
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(pluginPkg, false)
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc")))
        val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        val repository = HostPluginRepository(app, mgr, store)
        try {
            mgr.unbindPackage(pluginPkg)
            repository.onPackageRemoved(pluginPkg)
            repository.onPackageChanged(pluginPkg)

            assertTrue(store.isEnabled(pluginPkg))
            assertTrue(mgr.hasConnectionForTest(pluginPkg))
            verify(exactly = 1) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
        } finally {
            repository.close()
            mgr.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun packageDiscoveryRetry_bindsPublishedServiceWithoutChangingEnabledChoice() {
        for (enabled in listOf(false, true)) {
            val store = PluginStateStore(RuntimeEnvironment.getApplication())
            store.setEnabled(pluginPkg, enabled)
            val app = mockHostApp(emptyList())
            val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
            val repository = HostPluginRepository(app, mgr, store)
            try {
                repository.onPackageChanged(pluginPkg)
                assertFalse(mgr.hasConnectionForTest(pluginPkg))
                every {
                    app.packageManager.queryIntentServices(any<Intent>(), any<PackageManager.ResolveInfoFlags>())
                } returns listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))
                repository.retryPackageDiscovery(pluginPkg)

                assertEquals(enabled, mgr.hasConnectionForTest(pluginPkg))
                assertEquals(enabled, PluginStateStore(RuntimeEnvironment.getApplication()).isEnabled(pluginPkg))
                assertEquals(pluginPkg, repository.plugins.value.single().packageName)
            } finally {
                repository.close()
                mgr.shutdownAll()
                store.remove(pluginPkg)
            }
        }
    }

    @Test
    fun pendingRecovery_respectsPersistedDisableWithoutDiscoveryRefresh() {
        val store = PluginStateStore(RuntimeEnvironment.getApplication())
        store.setEnabled(pluginPkg, true)
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc")))
        val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust(), pluginStateStore = store)
        try {
            mgr.refreshBindings()
            mgr.connectionForTest(pluginPkg)!!.onBindingDied(null)
            store.setEnabled(pluginPkg, false)
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))

            assertFalse(mgr.hasConnectionForTest(pluginPkg))
            verify(exactly = 1) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
        } finally {
            mgr.shutdownAll()
            store.remove(pluginPkg)
        }
    }

    @Test
    fun unbindPackage_removesConnectionAndRecordsUnbind() {
        val ri = resolveInfoFor(pluginPkg, ".FakeSvc")
        val app = mockHostApp(listOf(ri)) { intent, conn ->
            conn.onServiceConnected(intent.component!!, FakeWearTakPlugin(pluginPkg).asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        awaitPluginLifecycle(pluginPkg)
        assertTrue(mgr.hasConnectionForTest(pluginPkg))
        mgr.unbindPackage(pluginPkg)
        assertFalse(mgr.hasConnectionForTest(pluginPkg))
        assertTrue(PluginDiagnostics.snapshot().unbindEvents >= 1)
        awaitPluginLifecycle(pluginPkg)
        verify(atLeast = 1) { app.unbindService(any<ServiceConnection>()) }
    }

    @Test
    fun onServiceDisconnected_clearsConnectionFromManager() {
        val ri = resolveInfoFor(pluginPkg, ".FakeSvc")
        lateinit var sc: ServiceConnection
        val app = mockHostApp(listOf(ri)) { intent, conn ->
            sc = conn
            conn.onServiceConnected(intent.component!!, FakeWearTakPlugin(pluginPkg).asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        awaitPluginLifecycle(pluginPkg)
        assertTrue(mgr.hasConnectionForTest(pluginPkg))
        sc.onServiceDisconnected(ComponentName(pluginPkg, ".FakeSvc"))
        assertFalse(mgr.hasConnectionForTest(pluginPkg))
        assertEquals(
            PluginLoadingStatus.NOT_LOADED,
            PluginStatusMapper.mapLoadingStatus(pluginPkg, PluginDiagnostics.snapshot())
        )
        assertTrue(
            (PluginDiagnostics.snapshot().categoryCounts[PluginDiagnostics.AdmissionCategory.LIFECYCLE_DISCONNECT]
                ?: 0) >= 1
        )
    }

    @Test
    fun lostConnections_rebindOnceForDisconnectDeathAndPackageUpdate() {
        for (event in listOf("disconnect", "death", "update")) {
            val captured = mutableListOf<ServiceConnection>()
            val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))) { intent, conn ->
                if (conn !in captured) captured.add(conn)
                conn.onServiceConnected(intent.component, FakeWearTakPlugin(pluginPkg).asBinder())
            }
            val ingress = mockk<PluginIngressPort>(relaxed = true)
            stubIngressSenderPackages(ingress, setOf(pluginPkg))
            val mgr = PluginManager(app, ingress, noopPluginTrust())
            mgr.refreshBindings()
            awaitPluginLifecycle(pluginPkg)
            val old = captured.single() as PluginConnection
            when (event) {
                "disconnect" -> old.onServiceDisconnected(null)
                "death" -> old.triggerBinderDeathSyncForTest()
                "update" -> old.onBindingDied(null)
            }
            // Android can report both service disconnect and binder death for one loss.
            old.triggerBinderDeathSyncForTest()
            assertFalse(mgr.hasConnectionForTest(pluginPkg))
            awaitPluginLifecycle(pluginPkg)
            verify(exactly = 1) { app.unbindService(old) }
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
            awaitPluginLifecycle(pluginPkg)
            assertTrue(mgr.hasConnectionForTest(pluginPkg))
            assertEquals(2, captured.size)
            // Late callbacks from the old binder cannot evict its replacement.
            old.onServiceDisconnected(null)
            assertTrue(mgr.hasConnectionForTest(pluginPkg))
            mgr.shutdownAll()
            awaitPluginLifecycle(pluginPkg)
        }
    }

    @Test
    fun explicitUnbindAndShutdown_cancelPendingRecovery() {
        for (shutdown in listOf(false, true)) {
            val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))) { intent, conn ->
                conn.onServiceConnected(intent.component, FakeWearTakPlugin(pluginPkg).asBinder())
            }
            val ingress = mockk<PluginIngressPort>(relaxed = true)
            stubIngressSenderPackages(ingress, setOf(pluginPkg))
            val mgr = PluginManager(app, ingress, noopPluginTrust())
            mgr.refreshBindings()
            awaitPluginLifecycle(pluginPkg)
            mgr.connectionForTest(pluginPkg)!!.onBindingDied(null)
            if (shutdown) mgr.shutdownAll() else mgr.unbindPackage(pluginPkg)
            // Finish remote cleanup before the next iteration reuses the same package.
            awaitPluginLifecycle(pluginPkg)
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMinutes(1))
            assertFalse(mgr.hasConnectionForTest(pluginPkg))
            verify(exactly = 2) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
        }
    }

    @Test
    fun failedRecovery_usesBoundedExponentialBackoff() {
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc"))) { intent, conn ->
            conn.onServiceConnected(intent.component, FakeWearTakPlugin(pluginPkg).asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        awaitPluginLifecycle(pluginPkg)
        every { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns false
        mgr.connectionForTest(pluginPkg)!!.onBindingDied(null)
        awaitPluginLifecycle(pluginPkg)
        for (seconds in listOf(1L, 2L, 4L, 8L, 16L)) {
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(seconds))
        }
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMinutes(1))
        verify(exactly = 7) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
        assertFalse(mgr.hasConnectionForTest(pluginPkg))
    }

    @Test
    fun nullBinding_isRejectedWithoutRetry() {
        val app = mockHostApp(listOf(resolveInfoFor(pluginPkg, ".FakeSvc")))
        val mgr = PluginManager(app, mockk(relaxed = true), noopPluginTrust())
        mgr.refreshBindings()
        mgr.connectionForTest(pluginPkg)!!.onNullBinding(null)
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMinutes(1))
        assertFalse(mgr.hasConnectionForTest(pluginPkg))
        verify(exactly = 1) { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun onConnectionFailed_fromNullBinder_recordsDiagnosticsAndEvicts() {
        val ri = resolveInfoFor(pluginPkg, ".FakeSvc")
        val app = mockHostApp(listOf(ri)) { intent, conn ->
            conn.onServiceConnected(intent.component!!, null)
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf(pluginPkg))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        assertFalse(mgr.hasConnectionForTest(pluginPkg))
        assertTrue(PluginDiagnostics.snapshot().bindFailures >= 1)
        assertTrue(PluginDiagnostics.snapshot().deniedAdmission >= 1)
        assertEquals(
            1,
            PluginDiagnostics.snapshot().categoryCounts[PluginDiagnostics.AdmissionCategory.BINDER_PROTOCOL] ?: 0
        )
    }

    @Test
    fun shutdownAll_unbindsEveryActiveConnection() {
        val r1 = resolveInfoFor("com.plugin.one", ".A")
        val r2 = resolveInfoFor("com.plugin.two", ".B")
        val app = mockHostApp(listOf(r1, r2)) { intent, conn ->
            val pkg = intent.component!!.packageName
            conn.onServiceConnected(intent.component!!, FakeWearTakPlugin(pkg).asBinder())
        }
        val ingress = mockk<PluginIngressPort>(relaxed = true)
        stubIngressSenderPackages(ingress, setOf("com.plugin.one", "com.plugin.two"))
        val mgr = PluginManager(app, ingress, noopPluginTrust())
        mgr.refreshBindings()
        awaitPluginLifecycle("com.plugin.one")
        awaitPluginLifecycle("com.plugin.two")
        assertEquals(2, mgr.activeConnectionCountForTest())
        mgr.shutdownAll()
        awaitPluginLifecycle("com.plugin.one")
        awaitPluginLifecycle("com.plugin.two")
        assertEquals(0, mgr.activeConnectionCountForTest())
        verify(atLeast = 2) { app.unbindService(any<ServiceConnection>()) }
    }
}
