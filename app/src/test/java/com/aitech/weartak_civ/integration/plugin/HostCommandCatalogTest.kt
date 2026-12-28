package com.aitech.weartak_civ.integration.plugin

import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.data.ManualAlertPreferences
import com.aitech.weartak_civ.data.ManualAlertPreferencesStore
import com.aitech.weartak_civ.data.ManualAlertProfile
import com.aitech.weartak_civ.data.SavedCustomAlertsStore
import com.aitech.weartak_civ.service.LicenseManager
import com.aitech.weartak_civ.CAT_MANUAL_ALERT
import com.weartak.plugin.sdk.model.MainUiCardParcel
import com.weartak.plugin.sdk.model.PluginCapabilitiesParcel
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import io.mockk.every
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HostCommandCatalogTest {
    private val app = mockk<WearTakApplication>(relaxed = true)
    private val repo = mockk<DataRepository>(relaxed = true)
    private val pluginRepository = mockk<HostPluginRepository>()
    private lateinit var coordinator: PluginSettingsCoordinator
    private lateinit var plugin: FakeWearTakPlugin
    private val pluginId = "org.example.plugin"
    private val commandId = HostCommandId.PluginAction(pluginId, "sync")
    private val savedAlerts = MutableStateFlow<List<String>>(emptyList())

    @Before fun setUp() {
        every { app.repo } returns repo
        val preferences = mockk<ManualAlertPreferencesStore>()
        val saved = mockk<SavedCustomAlertsStore>()
        every { app.manualAlertPreferences } returns preferences
        every { app.savedCustomAlerts } returns saved
        every { preferences.preferences } returns flowOf(ManualAlertPreferences(
            ManualAlertProfile.GENERAL, ManualAlertTypes.options.map { it.shortCode }.toSet(), null, true,
        ))
        every { saved.alerts } returns savedAlerts
        every { app.pluginRepository } returns pluginRepository
        every { app.getString(any()) } returns "Command"
        every { app.getString(any(), any()) } returns "Command"
        every { pluginRepository.plugins } returns MutableStateFlow(emptyList())
        every { repo.getCallsign } returns flowOf("ALPHA")
        every { repo.getTeam } returns flowOf("Cyan")
        every { repo.getRole } returns flowOf("Member")
        every { repo.latestBatteryPercentage } returns MutableStateFlow(72)
        coordinator = PluginSettingsCoordinator(app)
        plugin = FakeWearTakPlugin(pluginId)
        plugin.pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
        schema()
        coordinator.registerPlugin(pluginId, plugin)
    }

    private fun schema(enabled: Boolean = true, argument: String = "original") {
        plugin.setMainUiSchemaForTest(PluginMainUiSchemaParcel(cards = listOf(
            MainUiCardParcel("ACTION", "sync", "Synchronize",
                content = hostedActionContent("sync.action", "Sync", enabled, mapOf("batch" to argument))),
        )))
    }

    private fun catalog(confirm: suspend (String, String, String) -> Boolean = { _, _, _ -> true }) =
        HostCommandCatalog(app, coordinator, HostCommandConfirmation { name, title, action ->
            confirm(name, title, action)
        })

    @Test fun catalogIncludesOnlyValidatedActionsAndReportsDisabled() = runBlocking {
        schema(enabled = false)
        val result = catalog().catalog()
        val command = result.commands.single { it.id == commandId }
        assertFalse(command.enabled)
        assertTrue(command.confirmationRequired)
        assertFalse(command.readOnly)
        assertTrue(result.commands.any { it.id == HostCommandId.BuiltIn("query.battery") && it.readOnly })
        assertTrue(result.unavailablePlugins.isEmpty())
    }

    @Test fun confirmedActionUsesOriginalPluginArguments() = runBlocking {
        assertEquals(HostCommandResult.Completed, catalog().dispatch(commandId))
        assertEquals("sync.action", plugin.mainUiActions.single().first)
        assertEquals("original", plugin.mainUiActions.single().second!!.getString("batch"))
    }

    @Test fun cancelledDisabledOrChangedActionsNeverDispatch() = runBlocking {
        assertEquals(HostCommandResult.Cancelled, catalog { _, _, _ -> false }.dispatch(commandId))
        assertTrue(plugin.mainUiActions.isEmpty())
        schema(enabled = false)
        assertTrue(catalog().dispatch(commandId) is HostCommandResult.Unavailable)
        schema()
        val result = catalog { _, _, _ -> schema(argument = "changed"); true }.dispatch(commandId)
        assertTrue(result is HostCommandResult.Unavailable)
        assertTrue(plugin.mainUiActions.isEmpty())
    }

    @Test fun replacedConnectionCannotReceivePreviouslyConfirmedAction() = runBlocking {
        val replacement = FakeWearTakPlugin(pluginId)
        replacement.pluginCapabilities = PluginCapabilitiesParcel(hostedMainUi = true)
        val result = catalog { _, _, _ ->
            coordinator.unregisterPlugin(pluginId)
            coordinator.registerPlugin(pluginId, replacement)
            true
        }.dispatch(commandId)
        assertTrue(result is HostCommandResult.Unavailable)
        assertTrue(plugin.mainUiActions.isEmpty())
        assertTrue(replacement.mainUiActions.isEmpty())
    }

    @Test fun liveQueriesRejectUnknownAndUnavailableValues() = runBlocking {
        val commands = catalog()
        assertEquals(HostCommandResult.TextValue("ALPHA"),
            commands.dispatch(HostCommandId.BuiltIn("query.callsign")))
        assertEquals(HostCommandResult.IntegerValue(72),
            commands.dispatch(HostCommandId.BuiltIn("query.battery")))
        every { repo.latestBatteryPercentage } returns MutableStateFlow(null)
        assertTrue(commands.dispatch(HostCommandId.BuiltIn("query.battery")) is HostCommandResult.Unavailable)
        assertTrue(commands.dispatch(HostCommandId.BuiltIn("query.medication_safety")) is HostCommandResult.Unavailable)
    }

    @Test fun approvedAlertRereadsSavedLabelsImmediatelyBeforeDispatch() = runBlocking {
        savedAlerts.value = listOf("Test")
        val commands = catalog()
        val command = commands.catalog().commands.single { it.id == HostCommandId.BuiltIn("alerts.start_manual") }
        savedAlerts.value = emptyList()
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertTrue(commands.dispatchApproved(command, mapOf("type" to "Test")) is HostCommandResult.Unavailable)
            coVerify(exactly = 0) { repo.addManualAlertRequest(any(), any(), any(), any(), any()) }
        } finally {
            unmockkObject(LicenseManager)
        }
    }

    @Test fun approvedSavedAliasDispatchesCanonicalLabel() = runBlocking {
        savedAlerts.value = listOf("Test")
        val commands = catalog()
        val alias = commands.catalog().commands.single {
            (it.id as? HostCommandId.BuiltIn)?.key?.startsWith("alerts.start_saved.") == true
        }
        every { repo.isAdbAlertPipelineReady(false) } returns true
        every { repo.manualAlertList } returns MutableStateFlow(emptyList())
        mockkObject(LicenseManager)
        try {
            every { LicenseManager.isLicenseValid() } returns true
            assertEquals(HostCommandResult.Completed, commands.dispatchApproved(alias))
            coVerify(exactly = 1) {
                repo.addManualAlertRequest(DataRepository.AlertState.ALERT, CAT_MANUAL_ALERT, "Test", any(), any())
            }
        } finally {
            unmockkObject(LicenseManager)
        }
    }
}
