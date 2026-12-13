package com.aitech.weartak_civ.integration.plugin

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.PowerManager
import android.os.RemoteException
import androidx.test.core.app.ApplicationProvider
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.cep.plugin.PluginTrust
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.service.TAKConnectService
import com.weartak.plugin.sdk.aidl.IWearTakHostCallback
import com.weartak.plugin.sdk.host.v1.HostServicesContract as C
import com.weartak.plugin.sdk.transport.TransportContract
import com.weartak.plugin.sdk.transport.TransportPayloadKind
import com.weartak.plugin.sdk.transport.TransportResultCode
import com.weartak.plugin.sdk.transport.aidl.IPluginTransportCallbackV1
import com.weartak.plugin.sdk.transport.aidl.IPluginTransportHostV1
import com.weartak.plugin.sdk.transport.model.TransportCapabilitiesParcel
import com.weartak.plugin.sdk.transport.model.TransportResultParcel
import com.weartak.plugin.sdk.transport.model.TransportSendRequestParcel
import io.mockk.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PluginLifecycleIsolationTest {
    private var pkg = "com.example.isolation"
    private val app = mockk<WearTakApplication>(relaxed = true)
    private val ingress = mockk<PluginIngressPort>(relaxed = true)
    private val settings = mockk<PluginSettingsCoordinator>(relaxed = true)
    private val trust = mockk<PluginTrust>(relaxed = true)
    private val captured = mutableListOf<PluginConnection>()
    private var nextPlugin: FakeWearTakPlugin? = null
    private lateinit var discoveredService: ResolveInfo
    private fun manager(repository: DataRepository? = null) = PluginManager(
        app, ingress, trust, settings, dittoNetworkPolicyRepository = repository,
    )

    @Before fun setup() {
        com.aitech.weartak_civ.presentation.MainActivity.device_uid = "test-watch"
        PluginDiagnostics.resetForTest()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefs = context.getSharedPreferences("isolation-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        every { app.getSharedPreferences(any(), any()) } returns prefs
        every { app.packageName } returns "host"
        val pm = mockk<PackageManager>(relaxed = true)
        discoveredService = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = pkg
                name = ".Service"
                permission = com.weartak.plugin.sdk.WearTakPluginContract.PERMISSION_BIND_PLUGIN
            }
        }
        every { pm.queryIntentServices(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns listOf(discoveredService)
        every { pm.getPackageUid(any(), any<PackageManager.PackageInfoFlags>()) } returns android.os.Process.myUid()
        every { app.packageManager } returns pm
        every { ingress.packagesForUid(any(), any()) } answers { setOf(pkg) }
        every { app.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } answers {
            val connection = secondArg<PluginConnection>()
            if (connection !in captured) captured += connection
            nextPlugin?.let { connection.onServiceConnected(ComponentName(pkg, ".Service"), it.asBinder()) }
            true
        }
    }

    @Test fun blockedCleanupCannotDelayUnloadOrOverlapRapidReload() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var cleanupOnMain = true
        var oldCallback: IWearTakHostCallback? = null
        val old = object : FakeWearTakPlugin(pkg) {
            override fun registerHostCallback(callback: IWearTakHostCallback?) {
                oldCallback = callback
                super.registerHostCallback(callback)
            }

            override fun unregisterHostCallback(callback: IWearTakHostCallback?) {
                cleanupOnMain = Looper.myLooper() == Looper.getMainLooper()
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                super.unregisterHostCallback(callback)
            }
        }
        nextPlugin = old
        val manager = manager()
        try {
            manager.refreshBindings()
            awaitPluginLifecycle(pkg)
            val oldConnection = captured.single()
            val services = C.fromHostExtras(old.lastInit!!.hostExtras)!!
            manager.unbindPackage(pkg)
            assertFalse(manager.hasConnectionForTest(pkg))
            assertFalse(manager.isEnabled(pkg))
            assertEquals(PluginLoadingStatus.NOT_LOADED,
                PluginStatusMapper.mapLoadingStatus(pkg, PluginDiagnostics.snapshot()))
            assertEquals(C.CLOSED, services.capabilities.getString(C.KEY_STATUS))
            oldCallback!!.onPluginMainUiStateChanged()
            assertNull(PluginDiagnostics.hostCallbackState.value.mainUiStateChangeCountByPlugin[pkg])
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(cleanupOnMain)
            var mainResponsive = false
            android.os.Handler(Looper.getMainLooper()).post { mainResponsive = true }
            ShadowLooper.shadowMainLooper().idle()
            assertTrue(mainResponsive)

            nextPlugin = FakeWearTakPlugin(pkg)
            assertTrue(manager.bindPackage(pkg))
            assertEquals(1, captured.size)
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            release.countDown()
            awaitPluginLifecycle(pkg)
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
            awaitPluginLifecycle(pkg)
            assertEquals(2, captured.size)
            assertTrue(pkg in PluginDiagnostics.snapshot().connected)
            oldConnection.onServiceDisconnected(null)
            oldConnection.onServiceConnected(null, old.asBinder())
            assertTrue(manager.hasConnectionForTest(pkg))
            assertEquals(1, old.startCount())
        } finally {
            release.countDown()
            manager.shutdownAll()
            awaitPluginLifecycle(pkg)
        }
    }

    @Test fun pendingCleanupBlocksReplacementEvenBeforeWorkerAdmission() {
        val workers = List(4) { "cleanup-saturation-$it" }
        val entered = CountDownLatch(workers.size)
        val release = CountDownLatch(1)
        val first = PluginLifecycleWork.reserveCleanup(pkg)
        val second = PluginLifecycleWork.reserveCleanup(pkg)
        nextPlugin = FakeWearTakPlugin(pkg)
        val manager = manager()
        try {
            workers.forEach { id ->
                assertTrue(PluginLifecycleWork.execute(id) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                })
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(PluginLifecycleWork.execute(pkg) {})
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            manager.refreshBindings()
            assertFalse(manager.hasConnectionForTest(pkg))
            assertTrue(captured.isEmpty())

            PluginLifecycleWork.finishCleanup(pkg, first)
            PluginLifecycleWork.finishCleanup(pkg, first)
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            PluginLifecycleWork.finishCleanup(pkg, second)
            assertFalse(PluginLifecycleWork.isBusy(pkg))
            release.countDown()
            workers.forEach(::awaitPluginLifecycle)
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
            awaitPluginLifecycle(pkg)
            assertEquals(1, captured.size)
        } finally {
            release.countDown()
            manager.shutdownAll()
            PluginLifecycleWork.finishCleanup(pkg, first)
            PluginLifecycleWork.finishCleanup(pkg, second)
            workers.forEach(::awaitPluginLifecycle)
            awaitPluginLifecycle(pkg)
        }
    }

    @Test fun uncertainCleanupReleasesOnlyAfterBinderDeath() {
        val binder = mockk<IBinder>()
        val recipient = slot<IBinder.DeathRecipient>()
        var alive = true
        var finished = 0
        every { binder.isBinderAlive } answers { alive }
        every { binder.linkToDeath(capture(recipient), 0) } answers { }
        every { binder.unlinkToDeath(any(), 0) } returns true
        val reservation = PluginLifecycleWork.reserveCleanup(pkg)
        try {
            PluginLifecycleWork.finishCleanupWhenBinderDies(pkg, reservation, binder) { finished++ }
            recipient.captured.binderDied()
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            assertEquals(0, finished)
            alive = false
            recipient.captured.binderDied()
            recipient.captured.binderDied()
            assertFalse(PluginLifecycleWork.isBusy(pkg))
            assertEquals(1, finished)
        } finally {
            PluginLifecycleWork.finishCleanup(pkg, reservation)
        }
    }

    @Test fun failedDeathWatchDoesNotReleaseLiveBinderFence() {
        val binder = mockk<IBinder>()
        every { binder.isBinderAlive } returns true
        every { binder.linkToDeath(any(), 0) } throws RemoteException("registration failed")
        every { binder.unlinkToDeath(any(), 0) } returns false
        val reservation = PluginLifecycleWork.reserveCleanup(pkg)
        try {
            PluginLifecycleWork.finishCleanupWhenBinderDies(pkg, reservation, binder) {
                fail("Live binder must remain fenced")
            }
            assertTrue(PluginLifecycleWork.isBusy(pkg))
        } finally {
            PluginLifecycleWork.finishCleanup(pkg, reservation)
        }
    }

    @Test fun deadBinderDuringDeathWatchRegistrationReleasesFence() {
        val binder = mockk<IBinder>()
        every { binder.isBinderAlive } returns false
        every { binder.linkToDeath(any(), 0) } throws RemoteException("binder died")
        val reservation = PluginLifecycleWork.reserveCleanup(pkg)
        var finished = 0
        try {
            PluginLifecycleWork.finishCleanupWhenBinderDies(pkg, reservation, binder) { finished++ }
            assertFalse(PluginLifecycleWork.isBusy(pkg))
            assertEquals(1, finished)
        } finally {
            PluginLifecycleWork.finishCleanup(pkg, reservation)
        }
    }

    @Test fun cleanupAfterExhaustedRetriesAutomaticallyRebinds() {
        val reservation = PluginLifecycleWork.reserveCleanup(pkg)
        nextPlugin = FakeWearTakPlugin(pkg)
        val manager = manager()
        try {
            manager.refreshBindings()
            listOf(1L, 2L, 4L, 8L, 16L).forEach {
                ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(it))
            }
            manager.refreshBindings()
            assertTrue(captured.isEmpty())
            assertTrue(PluginLifecycleWork.finishCleanup(pkg, reservation))
            manager.onCleanupFenceReleased(pkg)
            ShadowLooper.shadowMainLooper().idle()
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
            awaitPluginLifecycle(pkg)
            assertEquals(1, captured.size)
        } finally {
            manager.shutdownAll()
            PluginLifecycleWork.finishCleanup(pkg, reservation)
            awaitPluginLifecycle(pkg)
        }
    }

    @Test fun networkTeardownStopsRuntimeWithoutRetiringPluginLifecycle() {
        val plugin = FakeWearTakPlugin(pkg)
        nextPlugin = plugin
        val manager = manager()
        try {
            manager.refreshBindings()
            awaitPluginLifecycle(pkg)
            manager.detachPackage(pkg, shutdownRemotePlugin = false)
            awaitPluginLifecycle(pkg)
            assertTrue(plugin.lifecycleCalls.contains("stopPlugin"))
            assertFalse(plugin.lifecycleCalls.contains("shutdownPlugin"))
            assertTrue(manager.isEnabled(pkg))
        } finally {
            manager.shutdownAll()
            awaitPluginLifecycle(pkg)
        }
    }

    @Test fun disablingDittoQuiescesTransportUntilStopAndFencesReenableDuringCleanup() = runBlocking {
        pkg = TrustedCommunityPlugin.PACKAGE
        discoveredService.serviceInfo.packageName = pkg
        val repository = DataRepository(ApplicationProvider.getApplicationContext<Application>())
        repository.storeNetworkPreferencesLocked(false)
        assertNull(repository.storeDittoPluginNetworkEnabled(true))
        val context = ApplicationProvider.getApplicationContext<Application>()
        every { app.repo } returns repository
        every { app.getSystemService(PowerManager::class.java) } returns
            context.getSystemService(PowerManager::class.java)
        every { app.contentResolver } returns context.contentResolver
        val startEntered = CountDownLatch(1)
        val replacementStarted = CountDownLatch(1)
        val stopEntered = CountDownLatch(1)
        val releaseStop = CountDownLatch(1)
        var oldHostCallback: IWearTakHostCallback? = null
        var oldSessionId: String? = null
        var staleUnregister: TransportResultParcel? = null
        var currentUnregister: TransportResultParcel? = null
        var registrationWhileStopping: TransportResultParcel? = null
        val capabilities = TransportCapabilitiesParcel(
            channelIds = listOf(DittoPliTransportSession.GENERAL_CHANNEL),
            outboundPayloadKinds = listOf(TransportPayloadKind.COT_XML_UTF8),
            inboundPayloadKinds = listOf(TransportPayloadKind.COT_XML_UTF8),
            runtimeAvailable = true,
        )
        val callback = object : IPluginTransportCallbackV1.Stub() {
            override fun sendMessage(request: TransportSendRequestParcel?) =
                TransportResultParcel(TransportResultCode.ACCEPTED, request?.sessionId)
            override fun cancelMessage(sessionId: String?, messageId: String?) =
                TransportResultParcel(TransportResultCode.ACCEPTED, sessionId)
            override fun onSessionClosed(sessionId: String?, reason: Int) = Unit
        }
        fun dittoPlugin(): FakeWearTakPlugin {
            return object : FakeWearTakPlugin(pkg, apiVersion = 2) {
                private var transport: IPluginTransportHostV1? = null
                private var sessionId: String? = null

                override fun getPluginInfo() = com.weartak.plugin.sdk.model.PluginInfoParcel(
                    pluginId = pkg,
                    displayName = "Fake Ditto",
                    versionName = TrustedCommunityPlugin.GATE_VERSION_NAME,
                    packageName = pkg,
                )

                override fun registerHostCallback(callback: IWearTakHostCallback?) {
                    oldHostCallback = callback
                    super.registerHostCallback(callback)
                }

                override fun startPlugin() {
                    val extras = requireNotNull(lastInit).hostExtras
                    val host = IPluginTransportHostV1.Stub.asInterface(
                        extras.getBinder(TransportContract.EXTRA_CONTROL),
                    )
                    transport = host
                    val registration = host.registerTransport(capabilities, callback)
                    check(registration.code == TransportResultCode.ACCEPTED)
                    sessionId = requireNotNull(registration.sessionId)
                    oldSessionId = sessionId
                    super.startPlugin()
                    startEntered.countDown()
                }

                override fun stopPlugin() {
                    stopEntered.countDown()
                    releaseStop.await(10, TimeUnit.SECONDS)
                    transport?.let { host ->
                        registrationWhileStopping = host.registerTransport(capabilities, callback)
                        sessionId?.let { activeSession ->
                            staleUnregister = host.unregisterTransport("stale-session")
                            currentUnregister = host.unregisterTransport(activeSession)
                            if (currentUnregister?.code == TransportResultCode.ACCEPTED) {
                                sessionId = null
                            }
                        }
                    }
                    super.stopPlugin()
                }
            }
        }
        val oldPlugin = dittoPlugin()
        nextPlugin = oldPlugin
        mockkObject(TrustedCommunityPlugin)
        mockkObject(TAKConnectService.Companion)
        every { TAKConnectService.isAnyTakConnected } returns false
        every { TrustedCommunityPlugin.verify(app, Process.myUid()) } returns true
        every { TrustedCommunityPlugin.supportsQuiescentReplacement(app, Process.myUid(), TrustedCommunityPlugin.GATE_VERSION_NAME) } returns true
        val manager = manager(repository)
        fun awaitStart(latch: CountDownLatch) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (latch.count > 0 && System.nanoTime() < deadline) {
                ShadowLooper.shadowMainLooper().idle()
                Thread.sleep(5)
            }
            assertEquals("Ditto runtime did not start", 0L, latch.count)
            awaitPluginLifecycle(pkg)
        }
        suspend fun setNetworkEnabled(enabled: Boolean): Boolean {
            val change = async(Dispatchers.IO) { manager.setDittoNetworkEnabled(enabled) }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (!change.isCompleted && System.nanoTime() < deadline) {
                ShadowLooper.shadowMainLooper().idle()
                Thread.sleep(5)
            }
            if (!change.isCompleted) {
                change.cancel()
                ShadowLooper.shadowMainLooper().idle()
                fail("Ditto network policy update did not finish: enabled=$enabled")
            }
            return change.await()
        }
        var failure: Throwable? = null
        try {
            withTimeout(5_000) { manager.dittoNetworkPolicyLoaded.first { it } }
            manager.refreshBindings()
            awaitPluginLifecycle(pkg)
            awaitStart(startEntered)
            assertEquals(1, captured.size)
            assertEquals(1, oldPlugin.startCount())
            val extras = requireNotNull(oldPlugin.lastInit).hostExtras
            val oldTransport = IPluginTransportHostV1.Stub.asInterface(
                extras.getBinder(TransportContract.EXTRA_CONTROL),
            )
            val oldSession = requireNotNull(oldSessionId)

            assertTrue(setNetworkEnabled(false))
            assertTrue(stopEntered.await(5, TimeUnit.SECONDS))
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            oldHostCallback!!.onPluginMainUiStateChanged()
            assertNull(PluginDiagnostics.hostCallbackState.value.mainUiStateChangeCountByPlugin[pkg])

            val replacement = object : FakeWearTakPlugin(pkg, apiVersion = 2) {
                override fun getPluginInfo() = com.weartak.plugin.sdk.model.PluginInfoParcel(
                    pluginId = pkg,
                    displayName = "Fake Ditto replacement",
                    versionName = TrustedCommunityPlugin.GATE_VERSION_NAME,
                    packageName = pkg,
                )

                override fun startPlugin() {
                    super.startPlugin()
                    replacementStarted.countDown()
                }
            }
            nextPlugin = replacement
            assertTrue(setNetworkEnabled(true))
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            assertEquals("Cleanup must fence replacement binding", 1, captured.size)

            releaseStop.countDown()
            awaitPluginLifecycle(pkg)
            oldPlugin.stopPlugin()
            assertEquals(TransportResultCode.INACTIVE_SESSION, registrationWhileStopping?.code)
            assertEquals(TransportResultCode.INACTIVE_SESSION, staleUnregister?.code)
            assertEquals(TransportResultCode.ACCEPTED, currentUnregister?.code)
            assertEquals(TransportResultCode.INACTIVE_SESSION,
                oldTransport.unregisterTransport(oldSession).code)
            assertFalse(oldTransport.getHostCapabilities().runtimeAvailable)
            assertNull(PluginDiagnostics.hostCallbackState.value.mainUiStateChangeCountByPlugin[pkg])

            manager.refreshBindings()
            awaitPluginLifecycle(pkg)
            awaitStart(replacementStarted)
            assertEquals(2, captured.size)
            assertEquals(1, replacement.startCount())
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            releaseStop.countDown()
            var cleanupFailure: Throwable? = null
            suspend fun cleanup(block: suspend () -> Unit) {
                try {
                    block()
                } catch (error: Throwable) {
                    val prior = failure ?: cleanupFailure
                    if (prior == null) cleanupFailure = error else prior.addSuppressed(error)
                }
            }
            cleanup {
                manager.shutdownAll()
                awaitPluginLifecycle(pkg)
            }
            cleanup { repository.storeNetworkPreferencesLocked(false) }
            cleanup { repository.storeDittoPluginNetworkEnabled(true) }
            cleanup { unmockkObject(TrustedCommunityPlugin) }
            cleanup { unmockkObject(TAKConnectService.Companion) }
            cleanupFailure?.let { throw it }
        }
    }

    @Test fun dittoPolicyChangesDoNotRestartShutdownManager() = runBlocking {
        pkg = TrustedCommunityPlugin.PACKAGE
        discoveredService.serviceInfo.packageName = pkg
        val repository = DataRepository(ApplicationProvider.getApplicationContext<Application>())
        repository.storeNetworkPreferencesLocked(false)
        assertNull(repository.storeDittoPluginNetworkEnabled(true))
        val manager = manager(repository)
        try {
            awaitCondition("Initial Ditto bind did not occur") { captured.size == 1 }
            manager.shutdownAll()
            assertFalse(manager.hasConnectionForTest(pkg))
            assertNull(repository.storeDittoPluginNetworkEnabled(false))
            awaitCondition("Disabled policy was not observed") { !manager.dittoNetworkEnabled.value }
            assertNull(repository.storeDittoPluginNetworkEnabled(true))
            awaitCondition("Enabled policy was not observed") { manager.dittoNetworkEnabled.value }
            assertTrue(setDittoNetwork(manager, true))
            assertEquals("Policy updates must not restart a shut-down manager", 1, captured.size)
            assertFalse(manager.hasConnectionForTest(pkg))
            manager.refreshBindings()
            assertEquals("Explicit refresh may restart the manager", 2, captured.size)
        } finally {
            manager.shutdownAll()
            awaitPluginLifecycle(pkg)
            repository.storeNetworkPreferencesLocked(false)
            repository.storeDittoPluginNetworkEnabled(true)
        }
    }

    @Test fun dittoTeardownStopsBeforeUnbindAndReleasesFenceForReenable() = runBlocking {
        dittoUnbindScenario(DittoStopOutcome.SUCCEEDS)
    }

    @Test fun dittoCleanupFailureOnLiveBinderKeepsReplacementFenced() = runBlocking {
        dittoUnbindScenario(DittoStopOutcome.FAILS_ALIVE)
    }

    @Test fun dittoBinderDeathDoesNotRestartDisabledNetwork() = runBlocking {
        dittoUnbindScenario(DittoStopOutcome.FAILS_ALIVE, leaveNetworkDisabled = true)
    }

    @Test fun dittoCleanupFailureOnDeadBinderReleasesReplacementFence() = runBlocking {
        dittoUnbindScenario(DittoStopOutcome.FAILS_DEAD)
    }

    private suspend fun dittoUnbindScenario(outcome: DittoStopOutcome, leaveNetworkDisabled: Boolean = false) {
        pkg = TrustedCommunityPlugin.PACKAGE
        discoveredService.serviceInfo.packageName = pkg
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repository = DataRepository(context)
        repository.storeNetworkPreferencesLocked(false)
        assertNull(repository.storeDittoPluginNetworkEnabled(true))
        every { app.repo } returns repository
        every { app.getSystemService(PowerManager::class.java) } returns
            context.getSystemService(PowerManager::class.java)
        every { app.contentResolver } returns context.contentResolver
        val events = java.util.concurrent.CopyOnWriteArrayList<String>()
        val old = ClosingDittoPlugin(pkg, events, outcome)
        nextPlugin = old
        every { app.unbindService(any<ServiceConnection>()) } answers {
            if (firstArg<ServiceConnection>() === captured.firstOrNull()) {
                events += "unbind"
                old.bindingClosed = true
            }
        }
        mockkObject(TrustedCommunityPlugin)
        mockkObject(TAKConnectService.Companion)
        every { TAKConnectService.isAnyTakConnected } returns false
        every { TrustedCommunityPlugin.verify(app, Process.myUid()) } returns true
        every { TrustedCommunityPlugin.supportsQuiescentReplacement(app, Process.myUid(), TrustedCommunityPlugin.GATE_VERSION_NAME) } returns true
        val manager = manager(repository)
        try {
            withTimeout(5_000) { manager.dittoNetworkPolicyLoaded.first { it } }
            manager.refreshBindings()
            awaitCondition("Ditto runtime did not start") { old.started.count == 0L }
            awaitPluginLifecycle(pkg)

            assertTrue(setDittoNetwork(manager, false))
            awaitCondition("Old Ditto binding was not released") { "unbind" in events }
            val unbindAt = events.indexOf("unbind")
            assertEquals(unbindAt, events.lastIndexOf("unbind"))
            assertTrue(events.lastIndexOf("unregisterHostCallback") in 0 until unbindAt)
            assertTrue(events.lastIndexOf("stopPlugin") in 0 until unbindAt)
            assertEquals("No remote cleanup may follow the unbind", unbindAt, events.lastIndex)

            val replacement = ClosingDittoPlugin(pkg, java.util.concurrent.CopyOnWriteArrayList(),
                DittoStopOutcome.SUCCEEDS)
            nextPlugin = replacement
            if (outcome == DittoStopOutcome.FAILS_ALIVE) {
                assertTrue(PluginLifecycleWork.isBusy(pkg))
                awaitCondition("Cleanup death watch was not registered") { old.hasDeathWatch() }
                if (!leaveNetworkDisabled) {
                    assertTrue(setDittoNetwork(manager, true))
                    listOf(1L, 2L, 4L, 8L, 16L).forEach {
                        ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(it))
                    }
                }
                assertTrue("Uncertain cleanup must keep replacement fenced", PluginLifecycleWork.isBusy(pkg))
                assertEquals(1, captured.size)
                old.die()
                ShadowLooper.shadowMainLooper().idle()
                ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
                if (leaveNetworkDisabled) {
                    assertFalse(manager.dittoNetworkEnabled.value)
                    assertEquals(1, captured.size)
                } else {
                    awaitCondition("Replacement did not start after old binder died") { replacement.started.count == 0L }
                    awaitPluginLifecycle(pkg)
                    assertEquals(2, captured.size)
                }
            } else {
                awaitPluginLifecycle(pkg)
                assertTrue(setDittoNetwork(manager, true))
                awaitPluginLifecycle(pkg)
                manager.refreshBindings()
                awaitCondition("Replacement Ditto runtime did not start") { replacement.started.count == 0L }
                awaitPluginLifecycle(pkg)
                assertEquals(2, captured.size)
                assertTrue(manager.hasConnectionForTest(pkg))
            }
        } finally {
            manager.shutdownAll()
            PluginLifecycleWork.clearCleanupReservationsForTest(pkg)
            awaitPluginLifecycle(pkg)
            repository.storeNetworkPreferencesLocked(false)
            repository.storeDittoPluginNetworkEnabled(true)
            unmockkObject(TrustedCommunityPlugin)
            unmockkObject(TAKConnectService.Companion)
        }
    }

    private suspend fun setDittoNetwork(manager: PluginManager, enabled: Boolean): Boolean = coroutineScope {
        val change = async(Dispatchers.IO) { manager.setDittoNetworkEnabled(enabled) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!change.isCompleted && System.nanoTime() < deadline) {
            ShadowLooper.shadowMainLooper().idle()
            Thread.sleep(5)
        }
        if (!change.isCompleted) {
            change.cancel()
            ShadowLooper.shadowMainLooper().idle()
            fail("Ditto network policy update did not finish: enabled=$enabled")
        }
        change.await()
    }

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition() && System.nanoTime() < deadline) {
            ShadowLooper.shadowMainLooper().idle()
            Thread.sleep(5)
        }
        assertTrue(message, condition())
    }

    private enum class DittoStopOutcome { SUCCEEDS, FAILS_ALIVE, FAILS_DEAD }

    /** Mirrors DittoPluginService: onUnbind closes the binder, and later calls throw. */
    private class ClosingDittoPlugin(
        private val dittoPkg: String,
        private val events: MutableList<String>,
        private val outcome: DittoStopOutcome,
    ) : FakeWearTakPlugin(dittoPkg, apiVersion = 2) {
        @Volatile var bindingClosed = false
        @Volatile private var dead = false
        private val deathRecipients = java.util.concurrent.CopyOnWriteArrayList<IBinder.DeathRecipient>()
        val started = CountDownLatch(1)

        override fun getPluginInfo() = com.weartak.plugin.sdk.model.PluginInfoParcel(
            pluginId = dittoPkg,
            displayName = "Fake Ditto",
            versionName = TrustedCommunityPlugin.GATE_VERSION_NAME,
            packageName = dittoPkg,
        )

        override fun isBinderAlive(): Boolean = !dead

        override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {
            deathRecipients.add(recipient)
        }

        override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean =
            deathRecipients.remove(recipient)

        fun hasDeathWatch(): Boolean = deathRecipients.isNotEmpty()

        fun die() {
            dead = true
            deathRecipients.toList().forEach { it.binderDied() }
        }

        override fun startPlugin() {
            super.startPlugin()
            started.countDown()
        }

        override fun unregisterHostCallback(callback: IWearTakHostCallback?) {
            remote("unregisterHostCallback")
            super.unregisterHostCallback(callback)
        }

        override fun stopPlugin() {
            remote("stopPlugin")
            when (outcome) {
                DittoStopOutcome.SUCCEEDS -> super.stopPlugin()
                DittoStopOutcome.FAILS_ALIVE -> throw IllegalStateException("stop failed")
                DittoStopOutcome.FAILS_DEAD -> {
                    dead = true
                    throw IllegalStateException("plugin process died")
                }
            }
        }

        override fun shutdownPlugin() {
            remote("shutdownPlugin")
            super.shutdownPlugin()
        }

        private fun remote(method: String) {
            events += method
            if (bindingClosed) throw SecurityException("Plugin binding closed")
        }
    }

    @Test fun persistedDittoOffPreventsStartupBindingWithoutDisablingPlugin() = runBlocking {
        pkg = TrustedCommunityPlugin.PACKAGE
        discoveredService.serviceInfo.packageName = pkg
        val repository = DataRepository(ApplicationProvider.getApplicationContext<Application>())
        repository.storeNetworkPreferencesLocked(false)
        assertNull(repository.storeDittoPluginNetworkEnabled(true))
        assertTrue(repository.getDittoPluginNetworkEnabled.first())
        assertNull(repository.storeDittoPluginNetworkEnabled(false))
        val manager = manager(repository)
        try {
            withTimeout(5_000) { manager.dittoNetworkPolicyLoaded.first { it } }
            manager.refreshBindings()
            assertTrue(manager.isEnabled(pkg))
            assertFalse(manager.dittoNetworkEnabled.first())
            assertFalse(manager.hasConnectionForTest(pkg))
            assertTrue(captured.isEmpty())
            assertFalse(manager.dittoCotSelected())
        } finally {
            manager.shutdownAll()
        }
    }

    @Test fun frozenInitializationTimesOutLocallyWithoutAllocatingReplacementWorker() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var initializedOnMain = true
        val plugin = object : FakeWearTakPlugin(pkg) {
            override fun getPluginInfo(): com.weartak.plugin.sdk.model.PluginInfoParcel {
                initializedOnMain = Looper.myLooper() == Looper.getMainLooper()
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                return super.getPluginInfo()
            }
        }
        nextPlugin = plugin
        val manager = manager()
        try {
            manager.refreshBindings()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(initializedOnMain)
            assertEquals(PluginLoadingStatus.BINDING,
                PluginStatusMapper.mapLoadingStatus(pkg, PluginDiagnostics.snapshot()))
            assertFalse(PluginStatusMapper.isLoaded(PluginLoadingStatus.BINDING))
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(10))
            assertFalse(manager.hasConnectionForTest(pkg))
            assertTrue(PluginLifecycleWork.isBusy(pkg))
            assertEquals("lifecycle_timeout", PluginDiagnostics.snapshot().lastAdmissionDetailByPackage[pkg])
            assertTrue(manager.bindPackage(pkg))
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1))
            assertEquals(1, captured.size)
            manager.unbindPackage(pkg)
            release.countDown()
            awaitPluginLifecycle(pkg)
            assertEquals(0, plugin.startCount())
            assertFalse(pkg in PluginDiagnostics.snapshot().connected)
            verify(exactly = 0) { settings.onPluginConnected(any(), any(), any()) }
        } finally {
            release.countDown()
            manager.shutdownAll()
            awaitPluginLifecycle(pkg)
        }
    }

    @Test fun disabledChoiceSurvivesDiscoveryRefreshNewManagerAndLateCallbacks() {
        val manager = manager()
        manager.refreshBindings()
        assertEquals(1, captured.size)
        val old = captured.single()
        manager.unbindPackage(pkg)
        awaitPluginLifecycle(pkg)
        manager.refreshBindings()
        val restored = manager()
        restored.refreshBindings()
        assertFalse(restored.isEnabled(pkg))
        assertEquals(1, captured.size)
        old.onBindingDied(null)
        old.onServiceConnected(null, FakeWearTakPlugin(pkg).asBinder())
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMinutes(1))
        assertEquals(1, captured.size)
        nextPlugin = FakeWearTakPlugin(pkg)
        assertTrue(restored.bindPackage(pkg))
        awaitPluginLifecycle(pkg)
        assertTrue(restored.isEnabled(pkg))
        assertTrue(pkg in PluginDiagnostics.snapshot().connected)
        restored.shutdownAll()
        awaitPluginLifecycle(pkg)
        assertTrue(manager().isEnabled(pkg)) // service shutdown is not a user disable
    }

    @Test fun bindingWithoutServiceCallbackTimesOutAndCanBeDisabled() {
        val manager = manager()
        manager.refreshBindings()
        assertEquals(PluginLoadingStatus.BINDING,
            PluginStatusMapper.mapLoadingStatus(pkg, PluginDiagnostics.snapshot()))
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(10))
        assertFalse(manager.hasConnectionForTest(pkg))
        manager.unbindPackage(pkg)
        manager.refreshBindings()
        assertEquals(1, captured.size)
    }

    @Test fun lifecycleCapacityHasNoQueueAndRetainsSlotsUntilCallsReallyReturn() {
        val entered = CountDownLatch(4)
        val release = CountDownLatch(1)
        val packages = (1..4).map { "blocked-$it" }
        try {
            packages.forEach { id ->
                assertTrue(PluginLifecycleWork.execute(id) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                })
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(PluginLifecycleWork.execute("overflow") { fail("Unexpected extra worker") })
            assertFalse(PluginLifecycleWork.execute(packages.first()) { fail("Overlapping package") })
            packages.forEach { assertTrue(PluginLifecycleWork.isBusy(it)) }
            assertFalse(PluginLifecycleWork.isBusy("overflow"))
        } finally {
            release.countDown()
            packages.forEach(::awaitPluginLifecycle)
        }
        assertTrue(PluginLifecycleWork.execute("recovered") {})
        awaitPluginLifecycle("recovered")
    }

    private fun FakeWearTakPlugin.startCount() = lifecycleCalls.count { it == "startPlugin" }
}
