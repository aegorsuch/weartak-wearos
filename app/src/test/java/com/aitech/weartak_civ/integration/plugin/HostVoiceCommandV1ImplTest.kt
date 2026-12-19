package com.aitech.weartak_civ.integration.plugin

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.os.Process
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.BloodhoundRepository
import com.aitech.weartak_civ.data.ManualAlertPreferences
import com.aitech.weartak_civ.data.ManualAlertPreferencesStore
import com.aitech.weartak_civ.data.ManualAlertProfile
import com.aitech.weartak_civ.data.RouteFollow
import com.aitech.weartak_civ.data.RouteFollowSession
import com.aitech.weartak_civ.data.SavedCustomAlertsStore
import com.aitech.weartak_civ.data.model.TakRoute
import com.aitech.weartak_civ.data.model.TakRoutePoint
import com.aitech.weartak_civ.cot.ChatRoom
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.CAT_MANUAL_ALERT
import com.aitech.weartak_civ.DESC_SOS_ALERT
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.service.LicenseManager
import com.aitech.weartak_civ.service.BloodhoundService
import com.aitech.weartak_civ.presentation.MapActivity
import com.aitech.weartak_civ.presentation.MainActivity
import com.aitech.weartak_civ.presentation.formatHomeShortcutTime
import com.aitech.weartak_civ.presentation.hostedPluginMainUiRoute
import com.aitech.weartak_civ.presentation.settingsShortcutRoute
import com.aitech.weartak_civ.presentation.requestBloodhoundComplicationUpdate
import com.weartak.plugin.sdk.commands.v1.VoiceCommandArgumentV1
import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandConfirmationContractV1 as Confirmation
import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandConfirmationValidatorV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandCatalogV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as C
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1
import com.weartak.plugin.sdk.model.MainUiCardParcel
import com.weartak.plugin.sdk.model.PluginCapabilitiesParcel
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import com.weartak.plugin.sdk.validation.ContractValidationResult
import io.mockk.every
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import io.mockk.just
import io.mockk.Runs
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLog
import java.util.UUID
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class HostVoiceCommandV1ImplTest {
    private val app = mockk<WearTakApplication>(relaxed = true)
    private val repo = mockk<DataRepository>(relaxed = true)
    private val pluginRepository = mockk<HostPluginRepository>()
    private val pluginManager = mockk<PluginManager>()
    private val installedPlugins = MutableStateFlow<List<PluginUI>>(emptyList())
    private lateinit var coordinator: PluginSettingsCoordinator
    private lateinit var plugin: FakeWearTakPlugin
    private var active = true
    private var available = true
    private var pending: (suspend () -> HostCommandResult)? = null
    private var confirmationDetails: String? = null
    private val pluginId = "org.example.plugin"
    private val alertPreferences = MutableStateFlow(ManualAlertPreferences(
        ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet(), null, true,
    ))
    private val savedAlerts = MutableStateFlow<List<String>>(emptyList())

    @Before fun setUp() {
        every { app.repo } returns repo
        val preferences = mockk<ManualAlertPreferencesStore>()
        val saved = mockk<SavedCustomAlertsStore>()
        every { app.manualAlertPreferences } returns preferences
        every { app.savedCustomAlerts } returns saved
        every { preferences.preferences } returns alertPreferences
        every { saved.alerts } returns savedAlerts
        every { app.pluginRepository } returns pluginRepository
        every { app.pluginManager } returns pluginManager
        every { pluginManager.connectionFor(any()) } returns null
        every { app.getString(any()) } returns "Command"
        every { app.getString(any(), any()) } returns "Command"
        every { app.getString(R.string.host_command_start_manual_type, any()) } answers {
            "Start Alert ${secondArg<Array<out Any>>()[0]}"
        }
        every { app.getString(R.string.host_command_open_plugin, any()) } answers {
            "Open ${secondArg<Array<out Any>>()[0]}"
        }
        every { app.getString(R.string.host_command_sos) } returns "SOS"
        every { app.getString(R.string.host_command_sos_gate_runner) } returns "SOS Gate Runner"
        every { pluginRepository.plugins } returns installedPlugins
        every { repo.getCallsign } returns flowOf("ALPHA")
        every { repo.getTeam } returns flowOf("Cyan")
        every { repo.getRole } returns flowOf("Member")
        every { repo.latestBatteryPercentage } returns MutableStateFlow(72)
        coordinator = PluginSettingsCoordinator(app)
        plugin = FakeWearTakPlugin(pluginId)
        plugin.pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
        schema("first")
        coordinator.registerPlugin(pluginId, plugin)
    }

    private fun schema(value: String) {
        plugin.setMainUiSchemaForTest(PluginMainUiSchemaParcel(cards = listOf(
            MainUiCardParcel("ACTION", "sync", "Synchronize",
                content = hostedActionContent("sync.action", "Sync", args = mapOf("batch" to value))),
        )))
    }

    private fun exposePlugin(packageName: String, title: String): Pair<FakeWearTakPlugin, PluginConnection> {
        val target = FakeWearTakPlugin(packageName).apply {
            pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
        }
        val connection = mockk<PluginConnection>()
        every { connection.isVerifiedReadyTarget(target) } returns true
        every { connection.isVerifiedReadyTarget(neq(target)) } returns false
        every { pluginManager.connectionFor(packageName) } returns connection
        installedPlugins.value += PluginUI(
            icon = null, title = title, desc = "", loadingStatus = PluginLoadingStatus.LOADED,
            pluginId = packageName, versionName = "1", packageName = packageName,
            compatibility = PluginCompatibilityStatus.COMPATIBLE, isLoaded = true, isEnabled = true,
        )
        coordinator.registerPlugin(packageName, target)
        return target to connection
    }

    private fun service(uid: Int = Process.myUid()) = HostVoiceCommandV1Impl(
        app, coordinator, uid, sessionActive = { active },
        confirmationsAvailable = { available },
        queueConfirmation = { _, _, details, execute -> confirmationDetails = details; pending = execute; true },
        cancelConfirmations = { pending = null },
        hasLegacyPending = { pending != null },
        confirmationContext = RuntimeEnvironment.getApplication(),
    )

    private fun allCommands(service: HostVoiceCommandV1Impl): VoiceCommandCatalogV1 {
        val first = service.getCatalog(null)
        val commands = first.commands.toMutableList()
        var cursor = first.nextCursor
        while (cursor != null) {
            val page = service.getCatalog(cursor)
            assertEquals(C.OK, page.code)
            assertEquals(first.revision, page.revision)
            commands += page.commands
            cursor = page.nextCursor
        }
        return first.copy(commands = commands, nextCursor = null)
    }

    @Test fun queriesCarryHostProvenanceAndRequestsAreIdempotent() {
        val service = service()
        val catalog = allCommands(service)
        assertEquals(C.OK, catalog.code)
        assertTrue(catalog.commands.any { it.commandId == "builtin.map.open" })
        assertTrue(catalog.commands.any { it.commandId == "builtin.marker.drop_friendly_at_location" })
        val request = VoiceCommandRequestV1("q1", catalog.revision!!, "builtin.query.callsign")
        val result = service.invoke(request)
        assertEquals(C.OK, result.code)
        assertEquals("ALPHA", result.values.single().stringValue)
        assertEquals("builtin.query.callsign", result.provenance.single().sourceId)
        assertEquals(result, service.invoke(request))
        assertEquals(C.INVALID_REQUEST, service.invoke(request.copy(commandId = "builtin.query.team")).code)
    }

    @Test fun localAndUtcTimeQueriesUseHomeClockInBothCommandModes() {
        listOf(false, true).forEach { inContext ->
            val service = service()
            try {
                if (inContext) assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
                val catalog = allCommands(service)
                listOf("time_local" to ZoneId.systemDefault(), "time_utc" to ZoneOffset.UTC).forEach { (key, zone) ->
                    val id = "builtin.query.$key"
                    val command = catalog.commands.single { it.commandId == id }
                    assertTrue(command.readOnly)
                    assertFalse(command.confirmationRequired)
                    assertTrue(command.arguments.isEmpty())
                    assertEquals(1, command.outputs.size)
                    if (inContext) assertEquals(Confirmation.RISK_ROUTINE,
                        service.confirmationControl.getPolicy(id, catalog.revision).riskFlags)

                    val request = VoiceCommandRequestV1("$key-$inContext", catalog.revision!!, id)
                    val before = Instant.now()
                    val result = service.invoke(request)
                    val after = Instant.now()
                    val possibleValues = generateSequence(before.truncatedTo(ChronoUnit.MINUTES)) { it.plusSeconds(60) }
                        .takeWhile { !it.isAfter(after) }
                        .map { formatHomeShortcutTime(it, zone) }.toSet()
                    assertEquals(C.OK, result.code)
                    assertTrue(result.values.single().stringValue in possibleValues)
                    assertEquals(id, result.provenance.single().sourceId)
                    assertEquals(result, service.invoke(request))
                    assertNull(pending)
                }
            } finally {
                service.close()
            }
        }
    }

    @Test fun routePointQueriesUseLiveActiveRouteAndRejectMissingOrCompletedSessions() {
        val bloodhounds = mockk<BloodhoundRepository>()
        val sessions = MutableStateFlow<RouteFollowSession?>(null)
        every { app.bhRepo } returns bloodhounds
        every { bloodhounds.routeFollow } returns sessions
        val points = listOf(
            TakRoutePoint(0.0, 0.0), TakRoutePoint(0.0, 0.01, isCheckpoint = false),
            TakRoutePoint(0.0, 0.02), TakRoutePoint(0.0, 0.03),
        )
        val route = TakRoute("route", "Route", points, "server")
        val navigation = RouteFollow.start(points, RouteFollow.StartMode.BEGINNING).atIndex(2)
        val session = RouteFollowSession(route, navigation, null)

        listOf(false, true).forEach { inContext ->
            sessions.value = null
            val service = service()
            try {
                if (inContext) assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
                val catalog = allCommands(service)
                val pointId = "builtin.query.route_point"
                val countId = "builtin.query.route_point_count"
                listOf(pointId, countId).forEach { id ->
                    val command = catalog.commands.single { it.commandId == id }
                    assertTrue(command.readOnly)
                    assertFalse(command.confirmationRequired)
                    assertTrue(command.arguments.isEmpty())
                    assertEquals(1, command.outputs.size)
                    if (inContext) assertEquals(Confirmation.RISK_ROUTINE,
                        service.confirmationControl.getPolicy(id, catalog.revision).riskFlags)
                    assertEquals(C.FAILED, service.invoke(
                        VoiceCommandRequestV1("missing-$inContext-$id", catalog.revision!!, id),
                    ).code)
                }

                sessions.value = session
                val pointRequest = VoiceCommandRequestV1("point-$inContext", catalog.revision!!, pointId)
                val point = service.invoke(pointRequest)
                val count = service.invoke(VoiceCommandRequestV1("count-$inContext", catalog.revision!!, countId))
                assertEquals(C.OK, point.code)
                assertEquals(3L, point.values.single().longValue)
                assertEquals(pointId, point.provenance.single().sourceId)
                assertEquals(C.OK, count.code)
                assertEquals(4L, count.values.single().longValue)
                assertEquals(countId, count.provenance.single().sourceId)

                sessions.value = session.copy(navigation = navigation.atIndex(3))
                assertEquals(point, service.invoke(pointRequest))
                assertEquals(4L, service.invoke(
                    VoiceCommandRequestV1("updated-$inContext", catalog.revision!!, pointId),
                ).values.single().longValue)
                sessions.value = session.copy(navigation = navigation.atIndex(3, completed = true))
                listOf(pointId, countId).forEach { id ->
                    assertEquals(C.FAILED, service.invoke(
                        VoiceCommandRequestV1("complete-$inContext-$id", catalog.revision!!, id),
                    ).code)
                }
                assertNull(pending)
            } finally {
                service.close()
            }
        }
    }

    @Test fun confirmationNeverDispatchesUntilHostApprovalAndRevalidates() = runBlocking {
        val service = service()
        val catalog = allCommands(service)
        val command = catalog.commands.single { it.sourcePluginId == pluginId }
        val request = VoiceCommandRequestV1("p1", catalog.revision!!, command.commandId)
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        assertTrue(plugin.mainUiActions.isEmpty())
        schema("changed")
        assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
        assertTrue(plugin.mainUiActions.isEmpty())
    }

    @Test fun approvalUsesPluginSuppliedArguments() = runBlocking {
        val service = service()
        val catalog = allCommands(service)
        val command = catalog.commands.single { it.sourcePluginId == pluginId }
        val request = VoiceCommandRequestV1("p2", catalog.revision!!, command.commandId)
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
        assertEquals("first", plugin.mainUiActions.single().second!!.getString("batch"))
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        assertEquals(1, plugin.mainUiActions.size)
    }

    @Test fun staleDisabledConfirmationAndUnauthorizedCallsFailClosed() {
        val service = service()
        val catalog = allCommands(service)
        schema("changed")
        assertEquals(C.STALE_CATALOG, service.invoke(
            VoiceCommandRequestV1("stale", catalog.revision!!, "builtin.map.open")
        ).code)
        available = false
        assertFalse(service.getCatalog(null).commands.any { it.confirmationRequired })
        val wrongUid = service(Process.myUid() + 1)
        assertEquals(C.UNAUTHORIZED, wrongUid.getCatalog(null).code)
        active = false
        assertEquals(C.INACTIVE, service.getCatalog(null).code)
    }

    @Test fun typedArgumentsAreValidatedBeforeQueueing() {
        val service = service()
        val catalog = allCommands(service)
        val request = VoiceCommandRequestV1("chat", catalog.revision!!, "builtin.chat.send",
            listOf(VoiceCommandArgumentV1("message", C.TYPE_STRING, stringValue = "hello")))
        assertEquals(C.INVALID_REQUEST, service.invoke(request).code)
        assertNull(pending)
    }

    @Test fun routineBuiltInsNeedNoConfirmationButAlertsDeletionsAndUnknownPluginsDo() {
        val commands = allCommands(service()).commands.associateBy { it.commandId }
        val routine = listOf(
            "marker.drop_at_location", "marker.drop_friendly_at_location", "marker.change_title",
            "marker.change_remark", "marker.change_type", "marker.target", "bloodhound.start_marker",
            "bloodhound.stop_marker", "chat.send", "chat.send_preset", "route.start", "route.stop",
            "settings.callsign", "settings.team", "settings.role", "map.pitch", "map.layer.set",
            "map.team.set", "map.role.set", "map.leo_role.set", "map.channel.set",
        )
        routine.forEach { assertFalse(it, commands.getValue("builtin.$it").confirmationRequired) }
        listOf("marker.clear_last", "marker.clear_by_title", "marker.delete", "map.clear", "alerts.sos", "alerts.cancel").forEach {
            assertTrue(it, commands.getValue("builtin.$it").confirmationRequired)
        }
        assertTrue(commands.values.single { it.sourcePluginId == pluginId }.confirmationRequired)
    }

    @Test fun optInStagesAlertsWithoutNotificationsAndExcludesUnknownPluginActions() {
        available = false
        val service = service()
        try {
            val before = allCommands(service)
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            assertEquals(C.STALE_CATALOG, service.invoke(
                VoiceCommandRequestV1("old", before.revision!!, "builtin.map.open"),
            ).code)
            val catalog = allCommands(service)
            assertFalse(catalog.commands.any { it.sourcePluginId == pluginId })
            val alert = catalog.commands.single { it.commandId == "builtin.alerts.sos" }
            val routine = catalog.commands.single { it.commandId == "builtin.marker.drop_friendly_at_location" }
            val deletion = catalog.commands.single { it.commandId == "builtin.marker.delete" }
            for ((command, expected) in listOf(
                alert to Confirmation.RISK_ALERT, routine to Confirmation.RISK_ROUTINE,
                deletion to Confirmation.RISK_DELETION,
            )) {
                val policy = service.confirmationControl.getPolicy(command.commandId, catalog.revision)
                assertEquals(expected, policy.riskFlags)
                assertTrue(VoiceCommandConfirmationValidatorV1.validatePolicy(
                    policy, command, catalog.revision!!,
                ) is ContractValidationResult.Ok)
            }
            val request = VoiceCommandRequestV1("alert", catalog.revision!!, alert.commandId)
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
            assertNull(pending)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            val launch = service.confirmationControl.getLaunch(request.requestId)
            assertEquals(Confirmation.OK, launch.code)
            assertEquals(launch, service.confirmationControl.getLaunch(request.requestId))
            val context = RuntimeEnvironment.getApplication()
            val pendingIntent = requireNotNull(launch.pendingIntent)
            shadowOf(pendingIntent).setCreatorPackage(context.packageName)
            shadowOf(pendingIntent).setCreatorUid(Process.myUid())
            val validation = VoiceCommandConfirmationValidatorV1.validateLaunch(
                launch, request, context.packageName, Process.myUid(), android.os.SystemClock.elapsedRealtime(),
            )
            assertTrue(validation.toString(), validation is ContractValidationResult.Ok)
            schema("changed")
            assertEquals(Confirmation.STALE_CATALOG,
                service.confirmationControl.getPolicy(routine.commandId, "old-revision").code)
        } finally {
            service.close()
        }
    }

    @Test fun contextualCatalogSkipsUnclassifiedPluginIpcButStillRevalidatesBuiltIns() {
        val capabilities = AtomicInteger()
        val schemas = AtomicInteger()
        val counted = object : FakeWearTakPlugin(pluginId) {
            override fun getCapabilities(): PluginCapabilitiesParcel {
                capabilities.incrementAndGet()
                return super.getCapabilities()
            }

            override fun getMainUiSchema(): PluginMainUiSchemaParcel {
                schemas.incrementAndGet()
                return super.getMainUiSchema()
            }
        }.apply {
            pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
            setMainUiSchemaForTest(PluginMainUiSchemaParcel(cards = listOf(
                MainUiCardParcel("ACTION", "sync", "Synchronize",
                    content = hostedActionContent("sync.action", "Sync")),
            )))
        }
        coordinator.registerPlugin(pluginId, counted)
        val service = service()
        try {
            capabilities.set(0)
            schemas.set(0)
            val legacy = allCommands(service)
            assertTrue(legacy.commands.any { it.sourcePluginId == pluginId })
            assertTrue(capabilities.get() > 1)
            assertEquals((legacy.commands.size + C.MAX_COMMANDS_PER_PAGE - 1) / C.MAX_COMMANDS_PER_PAGE,
                capabilities.get())
            assertEquals(capabilities.get(), schemas.get())
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            capabilities.set(0)
            schemas.set(0)
            val contextual = allCommands(service)
            assertFalse(contextual.commands.any { it.sourcePluginId == pluginId })
            val query = contextual.commands.single { it.commandId == "builtin.query.callsign" }
            assertEquals(Confirmation.RISK_ROUTINE,
                service.confirmationControl.getPolicy(query.commandId, contextual.revision).riskFlags)
            assertEquals(C.OK, service.invoke(
                VoiceCommandRequestV1("fast-query", contextual.revision!!, query.commandId),
            ).code)
            assertEquals(0, capabilities.get())
            assertEquals(0, schemas.get())

            savedAlerts.value = listOf("Test")
            assertEquals(C.STALE_CATALOG, service.invoke(
                VoiceCommandRequestV1("stale-query", contextual.revision!!, query.commandId),
            ).code)
            assertEquals(0, capabilities.get())
            assertEquals(0, schemas.get())
            val first = service.getCatalog(null)
            val cursor = requireNotNull(first.nextCursor)
            savedAlerts.value = listOf("Test", "Second")
            assertEquals(C.STALE_CATALOG, service.getCatalog(cursor).code)
            assertEquals(0, capabilities.get())
            assertEquals(0, schemas.get())
        } finally {
            service.close()
        }
    }

    @Test fun contextualPluginOpenEntriesUseConnectedPackagesAndKeepDuplicateTitles() {
        val names = listOf("Jumpmaster Dev", "LACE", "MOPP", "Sextant", "TAK CAD", "LACE")
        val packages = names.indices.map { "org.example.plugin$it" }
        packages.zip(names).forEach { (pkg, name) -> exposePlugin(pkg, name) }
        val service = service()
        try {
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val commands = catalog.commands.filter { it.commandId.startsWith("plugin.open.") }
            assertEquals(names.map { "Open $it" }, commands.map { it.label })
            assertEquals(packages, commands.map { it.sourcePluginId })
            assertEquals(packages.size, commands.map { it.commandId }.toSet().size)
            commands.forEach {
                assertEquals(76, it.commandId.length)
                assertTrue(it.arguments.isEmpty())
                assertFalse(it.confirmationRequired)
                assertEquals(Confirmation.RISK_ROUTINE,
                    service.confirmationControl.getPolicy(it.commandId, catalog.revision).riskFlags)
            }
            assertFalse(catalog.commands.any { it.commandId.startsWith("plugin.") && !it.commandId.startsWith("plugin.open.") })
        } finally {
            service.close()
        }
    }

    @Test fun contextualPluginOpenLaunchesHostedScreenWithoutInvokingActions() {
        val pkg = "org.example.sextant"
        val (target, _) = exposePlugin(pkg, "Sextant")
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.sourcePluginId == pkg }
            assertEquals(C.ACCEPTED, service.invoke(
                VoiceCommandRequestV1("open-plugin", catalog.revision!!, command.commandId),
            ).code)
            val intent = slot<Intent>()
            verify(exactly = 1) { app.startActivity(capture(intent)) }
            assertEquals(hostedPluginMainUiRoute(pkg), settingsShortcutRoute(intent.captured))
            assertTrue(target.mainUiActions.isEmpty())
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun invalidPluginTitleDoesNotBreakOtherCommands() {
        exposePlugin("org.example.invalid", "Invalid\nTitle")
        exposePlugin("org.example.long", "A".repeat(256))
        val service = service()
        try {
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            assertEquals(C.OK, catalog.code)
            assertTrue(catalog.commands.any { it.commandId == "builtin.map.open" })
            assertFalse(catalog.commands.any { it.sourcePluginId == "org.example.invalid" })
            val longTitle = catalog.commands.single { it.sourcePluginId == "org.example.long" }
            assertTrue(longTitle.label.toByteArray(Charsets.UTF_8).size <= C.MAX_LABEL_BYTES)
        } finally {
            service.close()
        }
    }

    @Test fun pluginOpenFailsClosedOnChangedConnectionOrTrust() = runBlocking {
        val pkg = "org.example.mopp"
        val (target, trust) = exposePlugin(pkg, "MOPP")
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.sourcePluginId == pkg }
            coordinator.registerPlugin(pkg, FakeWearTakPlugin(pkg))
            assertEquals(C.STALE_CATALOG, service.invoke(
                VoiceCommandRequestV1("open-stale", catalog.revision!!, command.commandId),
            ).code)
            coordinator.registerPlugin(pkg, target)
            val adapter = HostCommandCatalog(app, coordinator, HostCommandConfirmation { _, _, _ -> false })
            val local = adapter.catalog(includePluginActions = false).commands.single {
                it.id == HostCommandId.PluginOpen(pkg)
            }
            every { trust.isVerifiedReadyTarget(target) } returns false
            assertTrue(adapter.dispatchPluginOpen(local) is HostCommandResult.Unavailable)
            assertTrue(adapter.catalog(includePluginActions = false).commands.none { it.id == local.id })
            verify(exactly = 0) { app.startActivity(any()) }
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun pluginOpenRejectsInvalidLicense() {
        val pkg = "org.example.mopp"
        exposePlugin(pkg, "MOPP")
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns false
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.sourcePluginId == pkg }
            assertEquals(C.FAILED, service.invoke(
                VoiceCommandRequestV1("open-no-license", catalog.revision!!, command.commandId),
            ).code)
            verify(exactly = 0) { app.startActivity(any()) }
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun contextualOptInRejectsUnauthorizedAndLegacyPendingSessions() {
        val wrongUid = service(Process.myUid() + 1)
        assertEquals(Confirmation.UNAUTHORIZED, wrongUid.confirmationControl.enableInContext())
        val service = service()
        val catalog = allCommands(service)
        val action = catalog.commands.single { it.sourcePluginId == pluginId }
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(
            VoiceCommandRequestV1("legacy", catalog.revision!!, action.commandId),
        ).code)
        assertEquals(Confirmation.BUSY, service.confirmationControl.enableInContext())
        service.close()
        assertEquals(Confirmation.INACTIVE, service.confirmationControl.enableInContext())
    }

    @Test fun contextualAlertExecutesOnlyAfterHostDialogApproval() {
        available = false
        every { repo.isAdbAlertPipelineReady(false) } returns true
        every { repo.manualAlertList } returns MutableStateFlow(emptyList())
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val request = VoiceCommandRequestV1("dialog-alert", catalog.revision!!, "builtin.alerts.sos")
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
            val launch = service.confirmationControl.getLaunch(request.requestId)
            Robolectric.buildActivity(HostInContextConfirmationActivity::class.java,
                shadowOf(requireNotNull(launch.pendingIntent)).savedIntent).setup()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var dialog = ShadowAlertDialog.getLatestAlertDialog()
            while (dialog == null && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                dialog = ShadowAlertDialog.getLatestAlertDialog()
                if (dialog == null) Thread.sleep(10)
            }
            assertNotNull(dialog)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            requireNotNull(dialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            coVerify(timeout = 5000, exactly = 1) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, DESC_SOS_ALERT, any(), any())
            }
            assertEquals(Confirmation.CONSUMED, service.confirmationControl.getLaunch(request.requestId).code)
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun directChatRequiresExistingRoomAndReadyPipeline() {
        available = false
        val rooms = MutableStateFlow(listOf(ChatRoom("room", "Room", emptyList(), false, 0, 0)))
        every { repo.chatRoomsFlow } returns rooms
        every { repo.isVoiceChatPipelineReady() } returns true
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val service = service()
            val catalog = allCommands(service)
            fun request(id: String) = VoiceCommandRequestV1(id, catalog.revision!!, "builtin.chat.send", listOf(
                VoiceCommandArgumentV1("room_id", C.TYPE_STRING, stringValue = "room"),
                VoiceCommandArgumentV1("message", C.TYPE_STRING, stringValue = "Hello"),
            ))
            assertEquals(C.ACCEPTED, service.invoke(request("chat-send")).code)
            assertEquals(C.ACCEPTED, service.invoke(request("chat-send")).code)
            coVerify(exactly = 1) { repo.requestChatMessageSendFromUI("room", "Room", "Hello", any()) }
            rooms.value = emptyList()
            assertEquals(C.FAILED, service.invoke(request("missing-room")).code)
            rooms.value = listOf(ChatRoom("room", "Room", emptyList(), false, 0, 0))
            every { repo.isVoiceChatPipelineReady() } returns false
            assertEquals(C.FAILED, service.invoke(request("not-ready")).code)
            assertNull(pending)
            coVerify(exactly = 1) { repo.requestChatMessageSendFromUI(any(), any(), any(), any()) }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun manualAlertValidatesTypeAndWaitsForHostApproval() = runBlocking {
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            every { repo.isAdbAlertPipelineReady(false) } returns true
            every { repo.manualAlertList } returns MutableStateFlow(emptyList())
            val service = service()
            val catalog = allCommands(service)
            assertTrue(catalog.commands.any { it.commandId == "builtin.alerts.start_manual.gateru" &&
                it.label == "Start Alert Gate Runner" && it.confirmationRequired })
            assertTrue(catalog.commands.any { it.commandId == "builtin.alerts.sos" &&
                it.label == "SOS" && it.confirmationRequired })
            assertTrue(catalog.commands.any { it.commandId == "builtin.alerts.sos_gate_runner" &&
                it.label == "SOS Gate Runner" && it.confirmationRequired })
            fun request(id: String, type: String) = VoiceCommandRequestV1(
                id, catalog.revision!!, "builtin.alerts.start_manual",
                listOf(VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = type)))
            assertEquals(C.INVALID_REQUEST, service.invoke(request("invalid", "unknown")).code)
            assertNull(pending)
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("gate", "GATERU")).code)
            assertTrue(requireNotNull(confirmationDetails).contains("Gate Runner"))
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            coVerify(exactly = 1) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, "Gate Runner", any(), any())
            }
            val gate = VoiceCommandRequestV1("gate-alias", catalog.revision!!, "builtin.alerts.start_manual.gateru")
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(gate).code)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            coVerify(exactly = 2) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, "Gate Runner", any(), any())
            }
            val sos = VoiceCommandRequestV1("sos", catalog.revision!!, "builtin.alerts.sos")
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(sos).code)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            coVerify(exactly = 1) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, DESC_SOS_ALERT, any(), any())
            }
            val gateSos = VoiceCommandRequestV1("gate-sos", catalog.revision!!, "builtin.alerts.sos_gate_runner")
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(gateSos).code)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            coVerify(exactly = 3) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, "Gate Runner", any(), any())
            }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun savedAlertUsesContextualConfirmationBeforeDispatch() {
        available = false
        savedAlerts.value = listOf("Test")
        every { repo.isAdbAlertPipelineReady(false) } returns true
        every { repo.manualAlertList } returns MutableStateFlow(emptyList())
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.commandId == "builtin.alerts.start_manual" }
            assertTrue(command.confirmationRequired)
            val alias = catalog.commands.single { it.commandId.startsWith("builtin.alerts.start_saved.") }
            assertFalse(alias.commandId.contains("Test", ignoreCase = true))
            assertTrue(alias.confirmationRequired)
            assertEquals(Confirmation.RISK_ALERT,
                service.confirmationControl.getPolicy(alias.commandId, catalog.revision).riskFlags)
            val request = VoiceCommandRequestV1("saved-alert", catalog.revision!!, command.commandId,
                listOf(VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = "test")))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            val launch = service.confirmationControl.getLaunch(request.requestId)
            Robolectric.buildActivity(HostInContextConfirmationActivity::class.java,
                shadowOf(requireNotNull(launch.pendingIntent)).savedIntent).setup()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var dialog = ShadowAlertDialog.getLatestAlertDialog()
            while (dialog == null && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                dialog = ShadowAlertDialog.getLatestAlertDialog()
                if (dialog == null) Thread.sleep(10)
            }
            assertNotNull(dialog)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            requireNotNull(dialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            coVerify(timeout = 5000, exactly = 1) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, "Test", any(), any())
            }
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun savedAndProfileAlertsRejectAmbiguousAndStaleRequests() = runBlocking {
        savedAlerts.value = listOf("Test", "GATERU")
        val service = service()
        try {
            val catalog = allCommands(service)
            fun request(id: String, revision: String, type: String) = VoiceCommandRequestV1(
                id, revision, "builtin.alerts.start_manual",
                listOf(VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = type)))
            assertEquals(C.INVALID_REQUEST, service.invoke(request("unknown", catalog.revision!!, "missing")).code)
            assertEquals(C.INVALID_REQUEST, service.invoke(request("ambiguous", catalog.revision!!, "GATERU")).code)
            assertNull(pending)
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("saved", catalog.revision!!, "Test")).code)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
            savedAlerts.value = listOf("GATERU")
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(C.STALE_CATALOG, service.invoke(request("old", catalog.revision!!, "Gate Runner")).code)

            pending = null
            alertPreferences.value = alertPreferences.value.copy(
                profile = ManualAlertProfile.FIRE, fireCodes = setOf("FIRE", "GATERU"),
            )
            val fire = allCommands(service)
            assertTrue(fire.commands.any { it.commandId == "builtin.alerts.start_manual.fire" })
            assertTrue(fire.commands.any { it.commandId == "builtin.alerts.start_manual.gateru" })
            assertFalse(fire.commands.any { it.commandId == "builtin.alerts.start_manual.injury" })
            assertEquals(C.INVALID_REQUEST, service.invoke(request("unselected", fire.revision!!, "Injury")).code)
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("fire", fire.revision!!, "FIRE")).code)
            alertPreferences.value = alertPreferences.value.copy(profile = ManualAlertProfile.GENERAL)
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
        } finally {
            service.close()
        }
    }

    @Test fun markerDropsExecuteOnceWithoutNotificationsOrConfirmation() {
        available = false
        every { repo.bestKnownLocation() } returns Location("test").apply {
            latitude = 38.0
            longitude = -77.0
            time = System.currentTimeMillis() - 10_000
        }
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
                PackageManager.PERMISSION_GRANTED
            coEvery { repo.requestMarkerDrop(any(), any(), any(), any(), any(), any(), any(), any()) } returns true
            val service = service()
            val catalog = allCommands(service)
            val typed = catalog.commands.single { it.commandId == "builtin.marker.drop_at_location" }
            val friendly = catalog.commands.single { it.commandId == "builtin.marker.drop_friendly_at_location" }
            assertFalse(typed.confirmationRequired)
            assertFalse(friendly.confirmationRequired)
            assertFalse(catalog.commands.any { it.commandId in setOf(
                "builtin.marker.clear_last", "builtin.marker.delete", "builtin.alerts.sos",
            ) })
            val request = VoiceCommandRequestV1("typed", catalog.revision!!, typed.commandId, listOf(
                VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = "Friendly"),
                VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = "Pizza"),
            ))
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            assertEquals(C.ACCEPTED, service.invoke(
                VoiceCommandRequestV1("friendly", catalog.revision!!, friendly.commandId),
            ).code)
            assertNull(pending)
            coVerify(exactly = 1) {
                repo.requestMarkerDrop("Friendly", "Pizza", "", any(), null, null, any(), any())
            }
            coVerify(exactly = 1) {
                repo.requestMarkerDrop("Friendly", "", "", any(), null, null, any(), any())
            }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun directMarkerDropRejectsInvalidOrUnavailableRequests() {
        available = false
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
                PackageManager.PERMISSION_GRANTED
            coEvery { repo.requestMarkerDrop(any(), any(), any(), any(), any(), any(), any(), any()) } returns false
            val service = service()
            val catalog = allCommands(service)
            fun request(id: String, type: String, title: String) = VoiceCommandRequestV1(
                id, catalog.revision!!, "builtin.marker.drop_at_location", listOf(
                    VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = type),
                    VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = title),
                ),
            )
            assertEquals(C.INVALID_REQUEST, service.invoke(request("type", "2525D", "Pizza")).code)
            assertEquals(C.INVALID_REQUEST, service.invoke(request("title", "Friendly", " ")).code)
            every { LicenseManager.isLicenseValid() } returns false
            assertEquals(C.FAILED, service.invoke(request("license", "Friendly", "Pizza")).code)
            every { LicenseManager.isLicenseValid() } returns true
            every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
                PackageManager.PERMISSION_DENIED
            assertEquals(C.FAILED, service.invoke(request("permission", "Friendly", "Pizza")).code)
            every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
                PackageManager.PERMISSION_GRANTED
            coVerify(exactly = 0) { repo.requestMarkerDrop(any(), any(), any(), any(), any(), any(), any(), any()) }
            assertEquals(C.FAILED, service.invoke(request("rejected", "Friendly", "Pizza")).code)
            val logs = ShadowLog.getLogsForTag("HostVoiceCommand").map { it.msg }
            assertTrue(logs.contains("Marker command rejected: License unavailable"))
            assertTrue(logs.contains("Marker command rejected: Location permission unavailable"))
            assertTrue(logs.contains("Marker command rejected: Marker drop rejected"))
            available = true
            assertEquals(C.STALE_CATALOG, service.invoke(request("stale-catalog", "Friendly", "Pizza")).code)
            active = false
            assertEquals(C.INACTIVE, service.invoke(request("inactive", "Friendly", "Pizza")).code)
            coVerify(exactly = 1) { repo.requestMarkerDrop(any(), any(), any(), any(), any(), any(), any(), any()) }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun selfMarkerIsAcceptedWithoutCachedFixAndRetriedOnlyOnce() {
        every { repo.bestKnownLocation() } returns null
        every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
            PackageManager.PERMISSION_GRANTED
        coEvery { repo.requestMarkerDrop(any(), any(), any(), any(), any(), any(), any(), any()) } returns true
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val service = service()
            val catalog = allCommands(service)
            val request = VoiceCommandRequestV1("no-fix", catalog.revision!!, "builtin.marker.drop_friendly_at_location")
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            coVerify(exactly = 1) {
                repo.requestMarkerDrop("Friendly", "", "", any(), null, null, any(), any())
            }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun markerCatalogReadFailureHasNonSensitiveDiagnostic() {
        val service = service()
        val catalog = allCommands(service)
        plugin.setMainUiSchemaForTest(PluginMainUiSchemaParcel(cards = listOf(
            MainUiCardParcel("ACTION", "", "Invalid"),
        )))
        val request = VoiceCommandRequestV1("catalog", catalog.revision!!, "builtin.marker.drop_friendly_at_location")
        assertEquals(C.FAILED, service.invoke(request).code)
        assertTrue(ShadowLog.getLogsForTag("HostVoiceCommand").any {
            it.msg == "Marker command rejected: catalog unavailable"
        })
    }

    @Test fun voiceSelfMarkerUsesDurableJournalAndRequestsLocationRefresh() {
        MainActivity.device_uid = "voice-test-watch"
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("voice-marker-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val localRepo = DataRepository(context, markerJournalPreferences = prefs)
        every { app.repo } returns localRepo
        every { app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, any(), any()) } returns
            PackageManager.PERMISSION_GRANTED
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val service = service()
            val catalog = allCommands(service)
            val request = VoiceCommandRequestV1("journal", catalog.revision!!, "builtin.marker.drop_friendly_at_location")
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            assertEquals(C.ACCEPTED, service.invoke(request).code)
            val marker = localRepo.droppedMarkerList.value.single()
            assertNull(marker.location)
            assertTrue(marker.waitingForUpdatedLocation)
            assertTrue(localRepo.markerIntentJournal.read().intents.single().refreshSelf)
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun closedSessionCannotExecuteQueuedCommand() = runBlocking {
        val service = service()
        val catalog = allCommands(service)
        val request = VoiceCommandRequestV1("pending", catalog.revision!!, "builtin.alerts.sos")
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
        val queued = requireNotNull(pending)
        service.close()
        assertTrue(queued() is HostCommandResult.Unavailable)
        assertEquals(C.INACTIVE, service.getCatalog(null).code)
    }

    @Test fun markerTargetAndBloodhoundRejectUnavailableMarkerWithoutConfirmation() = runBlocking {
        val bloodhounds = mockk<BloodhoundRepository>(relaxed = true)
        val marker = DataRepository.DroppedMarker(
            DataRepository.MarkerCotType.EDIT, "pin", DataRepository.MarkerType.FRIENDLY, "Pin", "",
            100, DataRepository.LocationSnapshot(200, 38.0, -77.0, 0.0, null, null, null, null),
            false, false,
        )
        val markers = MutableStateFlow(listOf(marker))
        every { app.bhRepo } returns bloodhounds
        every { repo.droppedMarkerList } returns markers
        mockkObject(LicenseManager)
        val wasRunning = BloodhoundService.isRunning.getAndSet(true)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val service = service()
            val catalog = allCommands(service)
            for (id in listOf("builtin.marker.target", "builtin.bloodhound.start_marker", "builtin.bloodhound.stop_marker")) {
                val command = catalog.commands.single { it.commandId == id }
                assertFalse(command.confirmationRequired)
                assertEquals(listOf("marker_id"), command.arguments.map { it.name })
                val invalid = VoiceCommandRequestV1("invalid-$id", catalog.revision!!, id)
                assertEquals(C.INVALID_REQUEST, service.invoke(invalid).code)
                val request = VoiceCommandRequestV1("valid-$id", catalog.revision!!, id,
                    listOf(VoiceCommandArgumentV1("marker_id", C.TYPE_STRING, stringValue = "pin")))
                markers.value = emptyList()
                assertEquals(C.FAILED, service.invoke(request).code)
                markers.value = listOf(marker)
            }
            verify(exactly = 0) { bloodhounds.startLocalMarkerIfAvailable(any(), any()) }
            verify(exactly = 0) { bloodhounds.stopLocalMarkerIfActive(any(), any()) }
        } finally {
            BloodhoundService.isRunning.set(wasRunning)
            unmockkObject(LicenseManager)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun directMarkerCommandsFocusAndTrackTheSelectedLocalMarker() = runBlocking {
        val bloodhounds = BloodhoundRepository(mockk<Context>(relaxed = true))
        val marker = DataRepository.DroppedMarker(
            DataRepository.MarkerCotType.EDIT, "pin", DataRepository.MarkerType.FRIENDLY, "Pin", "",
            100, DataRepository.LocationSnapshot(200, 38.0, -77.0, 0.0, null, null, null, null),
            false, false,
        )
        val intent = slot<Intent>()
        every { app.bhRepo } returns bloodhounds
        every { repo.droppedMarkerList } returns MutableStateFlow(listOf(marker))
        every { app.startActivity(capture(intent)) } just Runs
        mockkObject(LicenseManager)
        mockkStatic(::requestBloodhoundComplicationUpdate)
        every { requestBloodhoundComplicationUpdate(any()) } just Runs
        every { LicenseManager.isLicenseValid() } returns true
        val wasRunning = BloodhoundService.isRunning.getAndSet(true)
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val service = service()
            val catalog = allCommands(service)
            fun command(id: String) = VoiceCommandRequestV1(id, catalog.revision!!, id,
                listOf(VoiceCommandArgumentV1("marker_id", C.TYPE_STRING, stringValue = "pin")))

            assertEquals(C.ACCEPTED, service.invoke(command("builtin.marker.target")).code)
            assertEquals(38.0, intent.captured.getDoubleExtra(MapActivity.EXTRA_FOCUS_LAT, 0.0), 0.0)
            assertEquals(-77.0, intent.captured.getDoubleExtra(MapActivity.EXTRA_FOCUS_LON, 0.0), 0.0)

            assertEquals(C.ACCEPTED, service.invoke(command("builtin.bloodhound.start_marker")).code)
            assertEquals("pin", bloodhounds.activeUid.value)

            assertEquals(C.ACCEPTED, service.invoke(command("builtin.bloodhound.stop_marker")).code)
            assertNull(bloodhounds.activeUid.value)
            assertNull(pending)
        } finally {
            Dispatchers.resetMain()
            BloodhoundService.isRunning.set(wasRunning)
            unmockkStatic(::requestBloodhoundComplicationUpdate)
            unmockkObject(LicenseManager)
        }
    }

    @Test fun clearLastPointConfirmsExactMarkerAndRejectsChangedSelection() = runBlocking {
        MainActivity.device_uid = "voice-test-watch"
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("voice-marker-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val localRepo = DataRepository(context, markerJournalPreferences = prefs)
        every { app.repo } returns localRepo
        every { app.getString(R.string.host_command_clear_last_point) } returns "Clear last point"
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val service = service()
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.commandId == "builtin.marker.clear_last" }
            assertEquals("Clear last point", command.label)
            assertTrue(command.confirmationRequired)
            assertTrue(command.arguments.isEmpty())
            fun request(id: String) = VoiceCommandRequestV1(id, catalog.revision!!, command.commandId)
            assertEquals(C.NOT_FOUND, service.invoke(request("empty")).code)
            assertNull(pending)

            assertTrue(localRepo.requestMarkerDrop("friendly", "Older", "", 100, 38.0, -77.0, "older"))
            assertTrue(localRepo.requestMarkerDrop("friendly", "Selected", "", 200, 39.0, -78.0, "selected"))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("newer")).code)
            assertTrue(confirmationDetails!!.contains("Selected"))
            assertTrue(confirmationDetails!!.contains("selected"))
            assertTrue(localRepo.requestMarkerDrop("friendly", "Newest", "", 300, 40.0, -79.0, "newest"))
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(setOf("older", "selected", "newest"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())

            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("edited")).code)
            assertTrue(localRepo.requestChangeMarkerTitle("newest", "Changed"))
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(3, localRepo.droppedMarkerList.value.size)

            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("clear")).code)
            assertEquals(3, localRepo.droppedMarkerList.value.size)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            assertEquals(setOf("older", "selected"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun clearNamedPointRejectsUnknownAmbiguousAndChangedTargets() = runBlocking {
        MainActivity.device_uid = "voice-test-watch"
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("voice-marker-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val localRepo = DataRepository(context, markerJournalPreferences = prefs)
        every { app.repo } returns localRepo
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.commandId == "builtin.marker.clear_by_title" }
            assertTrue(command.confirmationRequired)
            assertEquals(listOf("title"), command.arguments.map { it.name })
            fun request(id: String, title: String) = VoiceCommandRequestV1(
                id, catalog.revision!!, command.commandId,
                listOf(VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = title)),
            )
            assertEquals(C.NOT_FOUND, service.invoke(request("missing", "Pizza")).code)
            assertNull(pending)
            assertTrue(localRepo.requestMarkerDrop("friendly", "Pizza", "", 100, 38.0, -77.0, "pizza"))
            assertTrue(localRepo.requestMarkerDrop("friendly", "Other", "", 200, 39.0, -78.0, "other"))
            val adapter = HostCommandCatalog(app, coordinator, HostCommandConfirmation { _, _, _ -> true })
            val localCommand = adapter.catalog().commands.single { it.id == HostCommandId.BuiltIn("marker.clear_by_title") }
            val args = mapOf("title" to "pizza")
            val prepared = requireNotNull(adapter.prepareConfirmation(localCommand, args))
            assertTrue(adapter.confirmationTargetCurrent(prepared, args))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("edit", " pizza ")).code)
            assertTrue(requireNotNull(confirmationDetails).contains("Pizza"))
            assertTrue(requireNotNull(confirmationDetails).contains("pizza"))
            assertTrue(localRepo.requestChangeMarkerTitle("pizza", "Changed"))
            assertFalse(adapter.confirmationTargetCurrent(prepared, args))
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(setOf("pizza", "other"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())

            assertTrue(localRepo.requestChangeMarkerTitle("pizza", "Pizza"))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("duplicate-after-stage", "Pizza")).code)
            assertTrue(localRepo.requestMarkerDrop("friendly", "PIZZA", "", 300, 40.0, -79.0, "duplicate"))
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            pending = null
            assertEquals(C.NOT_FOUND, service.invoke(request("duplicate", "pizza")).code)
            assertNull(pending)
            assertEquals(setOf("pizza", "other", "duplicate"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())
            localRepo.removeMarkerByUid("duplicate")
            val marker = localRepo.droppedMarkerList.value.single { it.uid == "pizza" }
            localRepo.appendDroppedMarker(marker.copy(title = "Different"))
            assertEquals(C.NOT_FOUND, service.invoke(request("duplicate-uid", "Pizza")).code)
            assertEquals(3, localRepo.droppedMarkerList.value.size)
            localRepo.storeDroppedMarkerList(listOf(marker.copy(title = "Diverged")))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("diverged", "Diverged")).code)
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(listOf("pizza"), localRepo.droppedMarkerList.value.map { it.uid })
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun clearLastNeverSkipsNewerUnresolvedMarker() = runBlocking {
        MainActivity.device_uid = "voice-test-watch"
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("voice-marker-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val localRepo = DataRepository(context, markerJournalPreferences = prefs)
        every { app.repo } returns localRepo
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertTrue(localRepo.requestMarkerDrop("friendly", "Older", "", 100, 38.0, -77.0, "older"))
            val catalog = allCommands(service)
            fun request(id: String) = VoiceCommandRequestV1(id, catalog.revision!!, "builtin.marker.clear_last")
            val unresolved = DataRepository.DroppedMarker(
                DataRepository.MarkerCotType.DROP, "newer", DataRepository.MarkerType.FRIENDLY, "Newer", "",
                200, null, true, true,
            )
            localRepo.appendDroppedMarker(unresolved)
            assertEquals(C.NOT_FOUND, service.invoke(request("newer-pending")).code)
            assertNull(pending)
            assertEquals(setOf("older", "newer"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())
            localRepo.removeMarkerByUid("newer")
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("pending-after-stage")).code)
            localRepo.appendDroppedMarker(unresolved)
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(setOf("older", "newer"), localRepo.droppedMarkerList.value.map { it.uid }.toSet())
            localRepo.removeMarkerByUid("newer")
            localRepo.appendDroppedMarker(unresolved.copy(timeDropped = 100))
            assertEquals(C.NOT_FOUND, service.invoke(request("newest-tie")).code)
            localRepo.removeMarkerByUid("newer")
            val older = localRepo.droppedMarkerList.value.single()
            localRepo.appendDroppedMarker(older.copy(title = "Duplicate UID", timeDropped = 200))
            assertEquals(C.NOT_FOUND, service.invoke(request("duplicate-uid-last")).code)
            localRepo.storeDroppedMarkerList(listOf(older.copy(title = "Diverged")))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("diverged-last")).code)
            assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
            assertEquals(listOf("older"), localRepo.droppedMarkerList.value.map { it.uid })
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }

    @Test fun clearNamedPointUsesContextualConfirmationBeforeDeletingExactTarget() = runBlocking {
        MainActivity.device_uid = "voice-test-watch"
        available = false
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("voice-marker-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val localRepo = DataRepository(context, markerJournalPreferences = prefs)
        every { app.repo } returns localRepo
        mockkObject(LicenseManager)
        val service = service()
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertTrue(localRepo.requestMarkerDrop("friendly", "Pizza", "", 100, 38.0, -77.0, "pizza"))
            assertTrue(localRepo.requestMarkerDrop("friendly", "Newest", "", 200, 39.0, -78.0, "newest"))
            assertEquals(Confirmation.OK, service.confirmationControl.enableInContext())
            val catalog = allCommands(service)
            val command = catalog.commands.single { it.commandId == "builtin.marker.clear_by_title" }
            assertEquals(Confirmation.RISK_DELETION,
                service.confirmationControl.getPolicy(command.commandId, catalog.revision).riskFlags)
            val request = VoiceCommandRequestV1("context-pizza", catalog.revision!!, command.commandId,
                listOf(VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = "pizza")))
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
            assertEquals(2, localRepo.droppedMarkerList.value.size)
            val launch = service.confirmationControl.getLaunch(request.requestId)
            Robolectric.buildActivity(HostInContextConfirmationActivity::class.java,
                shadowOf(requireNotNull(launch.pendingIntent)).savedIntent).setup()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var dialog = ShadowAlertDialog.getLatestAlertDialog()
            while (dialog == null && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                dialog = ShadowAlertDialog.getLatestAlertDialog()
                if (dialog == null) Thread.sleep(10)
            }
            assertNotNull(dialog)
            assertEquals(2, localRepo.droppedMarkerList.value.size)
            requireNotNull(dialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            while (localRepo.droppedMarkerList.value.size != 1 && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertEquals(listOf("newest"), localRepo.droppedMarkerList.value.map { it.uid })
            assertEquals(Confirmation.CONSUMED, service.confirmationControl.getLaunch(request.requestId).code)
        } finally {
            service.close()
            unmockkObject(LicenseManager)
        }
    }
}
