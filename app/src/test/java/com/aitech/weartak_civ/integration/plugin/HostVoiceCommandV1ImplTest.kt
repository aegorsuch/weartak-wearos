package com.aitech.weartak_civ.integration.plugin

import android.os.Process
import android.content.Context
import android.content.Intent
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.BloodhoundRepository
import com.aitech.weartak_civ.CAT_MANUAL_ALERT
import com.aitech.weartak_civ.DESC_SOS_ALERT
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.service.LicenseManager
import com.aitech.weartak_civ.service.BloodhoundService
import com.aitech.weartak_civ.presentation.MapActivity
import com.aitech.weartak_civ.presentation.requestBloodhoundComplicationUpdate
import com.weartak.plugin.sdk.commands.v1.VoiceCommandArgumentV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandCatalogV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as C
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1
import com.weartak.plugin.sdk.model.MainUiCardParcel
import com.weartak.plugin.sdk.model.PluginCapabilitiesParcel
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import io.mockk.every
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
import org.robolectric.RuntimeEnvironment
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class HostVoiceCommandV1ImplTest {
    private val app = mockk<WearTakApplication>(relaxed = true)
    private val repo = mockk<DataRepository>(relaxed = true)
    private val pluginRepository = mockk<HostPluginRepository>()
    private lateinit var coordinator: PluginSettingsCoordinator
    private lateinit var plugin: FakeWearTakPlugin
    private var active = true
    private var available = true
    private var pending: (suspend () -> HostCommandResult)? = null
    private var confirmationDetails: String? = null
    private val pluginId = "org.example.plugin"

    @Before fun setUp() {
        every { app.repo } returns repo
        every { app.pluginRepository } returns pluginRepository
        every { app.getString(any()) } returns "Command"
        every { app.getString(any(), any()) } returns "Command"
        every { app.getString(R.string.host_command_start_manual_type, any()) } answers {
            "Start Alert ${secondArg<Array<out Any>>()[0]}"
        }
        every { app.getString(R.string.host_command_sos) } returns "SOS"
        every { app.getString(R.string.host_command_sos_gate_runner) } returns "SOS Gate Runner"
        every { pluginRepository.plugins } returns MutableStateFlow(emptyList())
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

    private fun service(uid: Int = Process.myUid()) = HostVoiceCommandV1Impl(
        app, coordinator, uid, sessionActive = { active },
        confirmationsAvailable = { available },
        queueConfirmation = { _, _, details, execute -> confirmationDetails = details; pending = execute; true },
        cancelConfirmations = { pending = null },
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
            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request("gate", "Gate Runner")).code)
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

    @Test fun markerDropRejectsUnsupportedTypeBeforeConfirmation() {
        val service = service()
        val catalog = allCommands(service)
        val request = VoiceCommandRequestV1("marker", catalog.revision!!, "builtin.marker.drop_at_location",
            listOf(
                VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = "2525D"),
                VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = "Pizza"),
            ))
        assertEquals(C.INVALID_REQUEST, service.invoke(request).code)
        assertNull(pending)
        val valid = request.copy(requestId = "marker-valid", arguments = listOf(
            VoiceCommandArgumentV1("type", C.TYPE_STRING, stringValue = "Friendly"),
            VoiceCommandArgumentV1("title", C.TYPE_STRING, stringValue = "Pizza"),
        ))
        assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(valid).code)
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

    @Test fun markerTargetAndBloodhoundRequireConfirmationAndRejectStaleMarker() = runBlocking {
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
                assertTrue(command.confirmationRequired)
                assertEquals(listOf("marker_id"), command.arguments.map { it.name })
                val invalid = VoiceCommandRequestV1("invalid-$id", catalog.revision!!, id)
                assertEquals(C.INVALID_REQUEST, service.invoke(invalid).code)
                val request = VoiceCommandRequestV1("valid-$id", catalog.revision!!, id,
                    listOf(VoiceCommandArgumentV1("marker_id", C.TYPE_STRING, stringValue = "pin")))
                assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(request).code)
                verify(exactly = 0) { bloodhounds.startLocalMarkerIfAvailable(any(), any()) }
                markers.value = emptyList()
                assertTrue(requireNotNull(pending).invoke() is HostCommandResult.Unavailable)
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
    @Test fun approvedMarkerCommandsFocusAndTrackTheSelectedLocalMarker() = runBlocking {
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

            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(command("builtin.marker.target")).code)
            verify(exactly = 0) { app.startActivity(any()) }
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            assertEquals(38.0, intent.captured.getDoubleExtra(MapActivity.EXTRA_FOCUS_LAT, 0.0), 0.0)
            assertEquals(-77.0, intent.captured.getDoubleExtra(MapActivity.EXTRA_FOCUS_LON, 0.0), 0.0)

            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(command("builtin.bloodhound.start_marker")).code)
            assertNull(bloodhounds.activeUid.value)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            assertEquals("pin", bloodhounds.activeUid.value)

            assertEquals(C.CONFIRMATION_REQUIRED, service.invoke(command("builtin.bloodhound.stop_marker")).code)
            assertEquals("pin", bloodhounds.activeUid.value)
            assertEquals(HostCommandResult.Completed, requireNotNull(pending).invoke())
            assertNull(bloodhounds.activeUid.value)
        } finally {
            Dispatchers.resetMain()
            BloodhoundService.isRunning.set(wasRunning)
            unmockkStatic(::requestBloodhoundComplicationUpdate)
            unmockkObject(LicenseManager)
        }
    }

    @Test fun clearLastPointConfirmsExactMarkerAndRejectsChangedSelection() = runBlocking {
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
}
