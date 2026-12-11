package com.aitech.weartak_civ.presentation

import android.app.Application
import android.Manifest
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.BatteryManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aitech.weartak_civ.data.DataRepository
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.aitech.weartak_civ.BuildConfig
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.integration.plugin.PluginTakServer
import com.aitech.weartak_civ.service.AppDiagnostics
import com.aitech.weartak_civ.service.DebugStayAwakePreferences
import com.aitech.weartak_civ.service.DebugStayAwakeService
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round",
    shadows = [com.aitech.weartak_civ.service.DebugStayAwakeServiceTest.StayAwakeWifiShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DebugStayAwakeSettingTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun resetPreference() {
        app.getSharedPreferences("debug_stay_awake", Application.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app.getSystemService(WifiManager::class.java)).setWifiState(WifiManager.WIFI_STATE_ENABLED)
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB))
    }

    @Test fun smallRoundHasTopTogglesAndPendingStatus() = verifyTopSplitChip()

    @Test fun chargingToggleDefaultsOffAndPersistsIndependently() {
        compose.setContent { ChargingDeveloperSetting() }
        compose.onNodeWithText("Charging Debug").assertIsOff().performClick()
        compose.waitUntil { DebugStayAwakePreferences(app).chargingEnabled }
        compose.onNodeWithText("Charging Debug").assertIsOn()
        compose.runOnIdle {
            assertFalse(DebugStayAwakePreferences(app).enabled)
            assertNull(shadowOf(app).nextStartedService)
        }

        compose.onNodeWithText("Charging Debug").performClick()
        compose.waitUntil { !DebugStayAwakePreferences(app).chargingEnabled }
        compose.onNodeWithText("Charging Debug").assertIsOff()
    }

    @Test fun missingPermissionPreservesEnabledChoiceAndShowsGrantSubtitle() {
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        DebugStayAwakePreferences(app).setChargingEnabled(true)
        compose.setContent { ChargingDeveloperSetting() }
        compose.onNodeWithText("Charging Debug").assertIsOn().assertIsEnabled()
        compose.onNodeWithText("Wireless debugging needs adb grant").assertExists()
        compose.onNodeWithText(
            "adb shell pm grant ${BuildConfig.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS",
            substring = true
        ).assertExists()
        compose.runOnIdle { assertTrue(DebugStayAwakePreferences(app).chargingEnabled) }
        compose.onNodeWithText("Charging Debug").performClick()
        compose.waitUntil { !DebugStayAwakePreferences(app).chargingEnabled }
        compose.onNodeWithText("Charging Debug").assertIsOff().performClick()
        compose.waitUntil { DebugStayAwakePreferences(app).chargingEnabled }
        compose.onNodeWithText("Charging Debug").assertIsOn()
    }

    @Test fun wirelessGrantedDefaultsOffAndPersistsIndependently() {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        compose.setContent { ChargingDeveloperSetting() }
        compose.onNodeWithText("Charging Debug").assertIsOff().assertIsEnabled().performClick()
        compose.waitUntil { DebugStayAwakePreferences(app).chargingEnabled }
        compose.onNodeWithText("Charging Debug").assertIsOn()
        compose.onNodeWithText("Wi-Fi Awake and wireless debugging").assertDoesNotExist()
        compose.runOnIdle {
            assertFalse(DebugStayAwakePreferences(app).enabled)
            assertTrue(DebugStayAwakePreferences(app).chargingEnabled)
        }
    }

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun largerRoundHasTopTogglesAndPendingStatus() = verifyTopSplitChip()

    @Test fun loggingLabelsResolveInEverySupportedTranslation() {
        val labels = mapOf(
            "en" to ("Logging" to "Logs"),
            "ar" to ("التسجيل" to "السجلات"),
            "de" to ("Protokollierung" to "Protokolle"),
            "es" to ("Registro" to "Registros"),
            "fr" to ("Journalisation" to "Journaux"),
            "ja" to ("ログ記録" to "ログ"),
            "ko" to ("로깅" to "로그"),
            "tr" to ("Günlük kaydı" to "Günlükler"),
            "vi" to ("Ghi nhật ký" to "Nhật ký"),
            "zh" to ("日志记录" to "日志")
        )
        labels.forEach { (language, expected) ->
            val configuration = android.content.res.Configuration(app.resources.configuration)
            configuration.setLocale(java.util.Locale.forLanguageTag(language))
            val context = app.createConfigurationContext(configuration)
            assertEquals(language, expected.first, context.getString(com.aitech.weartak_civ.R.string.app_diagnostics))
            assertEquals(language, expected.second, context.getString(com.aitech.weartak_civ.R.string.app_diagnostics_logs))
        }
    }

    @Test fun diagnosticsToggleAndLogActionsRemainDistinctFromStayAwake() {
        var enabled by mutableStateOf(false)
        var changes = 0
        var openedLogs = 0
        compose.setContent {
            LoggingDeveloperSetting(
                diagnosticsEnabled = enabled,
                positionEnabled = enabled,
                bondedEnabled = enabled,
                positionFailed = false,
                changing = false,
                onShowDetails = { openedLogs++ },
                onEnabledChange = { enabled = it; changes++ }
            )
        }
        compose.onNodeWithText("Logging").performClick()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle {
            assertTrue(enabled)
            assertEquals(1, changes)
            assertFalse(DebugStayAwakePreferences(app).enabled)
        }
        compose.onNodeWithText(app.getString(com.aitech.weartak_civ.R.string.app_diagnostics_description))
            .assertDoesNotExist()
        compose.onNodeWithText(app.getString(com.aitech.weartak_civ.R.string.position_log_description))
            .assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, openedLogs)
            assertEquals(1, changes)
        }
    }

    @Test fun mixedLoggingDoesNotShowPartialWarning() {
            var diagnostics by mutableStateOf(true)
            var positions by mutableStateOf(false)
            var bonded by mutableStateOf(false)
            compose.setContent {
                LoggingDeveloperSetting(diagnostics, positions, bonded, false, false,
                    onEnabledChange = { diagnostics = it; positions = it; bonded = it },
                    onShowDetails = {})
            }
            val warning = "Logging is partially enabled. Turn it off, then on to enable all diagnostics."
            compose.onNode(isToggleable()).assertIsOn()
            compose.onNodeWithText(warning).assertDoesNotExist()
            compose.onNode(isToggleable()).performClick().assertIsOff()
            compose.onNodeWithText(warning).assertDoesNotExist()
            compose.onNode(isToggleable()).performClick().assertIsOn()
            compose.runOnIdle { assertTrue(diagnostics && positions && bonded) }
        }

    @Test fun loggingDetailsExposesClearAndUploadActions() {
            val diagnostics = AppDiagnostics(app)
            val actions = mutableListOf<String>()
            try {
                compose.setContent {
                    AppDiagnosticsPage(
                        diagnostics = diagnostics,
                        onShowPackageUpload = { actions.add("upload") },
                        onBack = {}
                    )
                }
                compose.onNodeWithText("Logging").assertExists()
                compose.onNodeWithText("Logs").assertDoesNotExist()
                listOf("Send Logs")
                    .forEach { label ->
                        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label))
                        compose.onNodeWithText(label).assertIsDisplayed().performClick()
                    }
                compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Clear Logs"))
                compose.onNodeWithText("Clear Logs").assertIsDisplayed().assertIsEnabled()
                compose.onNodeWithText("Export positions").assertDoesNotExist()
                compose.onNodeWithText("Export log package").assertDoesNotExist()
                compose.onNodeWithText("Export logs").assertDoesNotExist()
                compose.runOnIdle { assertEquals(listOf("upload"), actions) }
            } finally {
                diagnostics.close()
            }
        }

    @Test fun loggingDetailsRetainsExportAndCompanionActions() {
        val diagnostics = AppDiagnostics(app)
        val actions = mutableListOf<String>()
        try {
            compose.setContent {
                AppDiagnosticsPage(
                    diagnostics = diagnostics,
                    onShowPackageUpload = {},
                    onBack = {},
                    onExportLogs = { actions.add("logs") },
                    onExportPackage = { actions.add("package") },
                    onExportPositions = { actions.add("positions") },
                    onShowLocationDiagnostics = { actions.add("companion") },
                )
            }
            listOf(
                R.string.app_diagnostics_export to "logs",
                R.string.diagnostics_package_export to "package",
                R.string.position_log_export to "positions",
                R.string.companion_location_diagnostics to "companion",
            ).forEach { (label, _) ->
                val text = app.getString(label)
                compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
                compose.onNodeWithText(text).assertIsDisplayed().performClick()
            }
            compose.runOnIdle { assertEquals(listOf("logs", "package", "positions", "companion"), actions) }
        } finally {
            diagnostics.close()
        }
    }

    @Test fun uploadPageOmitsPrivacyHelper() {
            compose.setContent {
                DiagnosticsUploadPage(emptyList(), false, false, {}, {})
            }
            compose.onNodeWithText(app.getString(R.string.diagnostics_package_upload_warning)).assertDoesNotExist()
            compose.onNodeWithText(app.getString(R.string.diagnostics_package_no_server)).assertExists()
    }

    @Test fun uploadPageOffersMulticastWithoutAServer() {
        var selected = false
        compose.setContent {
            DiagnosticsUploadPage(emptyList(), false, false, {}, {},
                localAvailable = true, onLocal = { selected = true })
        }
        compose.onNodeWithText(app.getString(R.string.diagnostics_package_no_server)).assertDoesNotExist()
        compose.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText(app.getString(R.string.tak_sa_multicast)))
        compose.onNodeWithText(app.getString(R.string.tak_sa_multicast)).performClick()
        compose.runOnIdle { assertTrue(selected) }
    }

    @Test fun localRecipientPageExplainsWhenNoPeersAreAvailable() {
        compose.setContent {
            DiagnosticsRecipientsPage(PluginTakServer("", "Multicast"), emptyList(),
                false, null, {}, {}, local = true)
        }
        compose.onNodeWithText(app.getString(R.string.diagnostics_delivery_no_local_recipient)).assertExists()
        compose.onNodeWithText(app.getString(R.string.diagnostics_delivery_no_recipient)).assertDoesNotExist()
    }

    @Test fun uploadDestinationsAreAlphabeticalAcrossServersAndMulticast() {
        val servers = listOf(
            PluginTakServer("z", "Zulu"),
            PluginTakServer("o", "ODIN-TAKX-SERVER"),
            PluginTakServer("a", "Alpha")
        )
        val result = sortedDiagnosticsDestinations(servers, "Multicast", java.util.Locale.US)
        assertEquals(listOf("Alpha", "Multicast", "ODIN-TAKX-SERVER", "Zulu"), result.map { it.name })
        assertEquals(listOf("a", null, "o", "z"), result.map { it.serverId })
        assertEquals(listOf("Alpha", "ODIN-TAKX-SERVER", "Zulu"),
            sortedDiagnosticsDestinations(servers, null, java.util.Locale.US).map { it.name })
    }

    @Test fun uploadServerNameFitsOnOneLineAndSelectsServer() {
        var selected: String? = null
        compose.setContent {
            DiagnosticsUploadPage(listOf(PluginTakServer("server-id", "ODIN-TAKX-SERVER")),
                false, false, {}, { selected = it })
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val name = compose.onNodeWithText("ODIN-TAKX-SERVER", useUnmergedTree = true)
        val node = name.fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithContentDescription("Send via ODIN-TAKX-SERVER").performClick()
        compose.runOnIdle { assertEquals("server-id", selected) }
    }

    @Test fun choosingContactSendsAndBusyStatePreventsDuplicateSend() {
        var sends = 0
        val person = DataRepository.ReceivedUser(
            uid = "recipient", type = "a-f-G", team = "", title = "ODIN-ATAK", role = "",
            timeReceived = 1, staleTime = Long.MAX_VALUE, location = null, source = "server",
            sourceServerId = "server-id", chatEndpoint = "*:-1:stcp",
        )
        var busy by mutableStateOf(false)
        compose.setContent {
            DiagnosticsRecipientsPage(PluginTakServer("server-id", "Server"), listOf(person),
                busy, null, {}, { sends++; busy = true })
        }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("ODIN-ATAK"))
        compose.onNodeWithText("ODIN-ATAK").performClick()
        compose.runOnIdle { assertEquals(1, sends) }
        compose.onNodeWithText("ODIN-ATAK").assertIsNotEnabled()
    }

    private fun verifyTopSplitChip() {
        compose.setContent {
            DebugInformationPage(
                DebugDisplayInfo("debug", "test", "test", "WIFI", "test", "N/A", 8000),
                onBack = {}, onShowQrCode = {}, onShowLocationDiagnostics = {}
            )
        }
        compose.onNodeWithText("Developer Prefs").assertExists()
        compose.onNodeWithText("Bonded Location Diagnostics").assertDoesNotExist()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Wi-Fi Awake"))
        compose.onNodeWithText("Wi-Fi Awake").assertIsDisplayed()
        val stayAwake = compose.onNodeWithText("Wi-Fi Awake")
        stayAwake.assertIsOff()
        compose.onNodeWithText("Resume after update").assertDoesNotExist()
        stayAwake.performClick()
        compose.waitUntil { DebugStayAwakePreferences(app).enabled }
        stayAwake.assertIsOn()
        compose.onNodeWithText("Enabled, not running").assertExists()
        val start = shadowOf(app).nextStartedService
        assertEquals(DebugStayAwakeService::class.java.name, start?.component?.className)
        assertEquals(DebugStayAwakeService.ACTION_RESTORE, start?.action)
        assertNull(shadowOf(app).nextStartedService)
        stayAwake.performClick()
        compose.waitUntil { !DebugStayAwakePreferences(app).enabled }
        stayAwake.assertIsOff()
        val stopped = shadowOf(app).nextStoppedService
        assertEquals(DebugStayAwakeService::class.java.name, stopped?.component?.className)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Charging Debug"))
        compose.onNodeWithText("Charging Debug").assertIsDisplayed().assertIsOff()
        compose.onNodeWithText("Stay awake when charging").assertDoesNotExist()
        compose.onNodeWithText("Wireless debugging when charging").assertDoesNotExist()
    }

    @Test fun savedOnIsNotShownAsOffWhenAndroidHasNotStartedService() {
        DebugStayAwakePreferences(app).recordSession(true)
        compose.setContent { DebugStayAwakeSetting() }
        compose.onNode(isToggleable()).assertIsOn()
        compose.onNodeWithText("Enabled, not running").assertExists()
        compose.onNodeWithText(
            "Keeps screen, CPU and Wi-Fi awake when Android allows. Your choice survives updates and restart until you turn it off. Cannot unlock the watch or keep it awake while powered off."
        ).assertDoesNotExist()
        compose.runOnIdle { assertTrue(DebugStayAwakePreferences(app).enabled) }
        compose.onNodeWithText("Extra battery use. May heat watch.").assertDoesNotExist()
    }

    @Test fun externalStopUpdatesSwitchWithoutReopeningPage() {
        DebugStayAwakePreferences(app).recordSession(true)
        compose.setContent { DebugStayAwakeSetting() }
        compose.onNode(isToggleable()).assertIsOn()
        compose.runOnIdle { DebugStayAwakeService.stop(app) }
        compose.waitForIdle()
        compose.onNode(isToggleable()).assertIsOff()
        compose.onNodeWithText("Off").assertDoesNotExist()
    }

    @Test fun refusedEnableKeepsSwitchOffAndExplainsWhy() {
        shadowOf(app.getSystemService(WifiManager::class.java)).setWifiState(WifiManager.WIFI_STATE_DISABLED)
        compose.setContent { DebugStayAwakeSetting() }
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.waitForIdle()
        compose.onNode(isToggleable()).assertIsOff()
        compose.runOnIdle {
            assertFalse(DebugStayAwakePreferences(app).enabled)
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(app.getString(com.aitech.weartak_civ.R.string.debug_stay_awake_wifi_enable_failed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        }
    }

    @Test fun unpluggedEnableTurnsSwitchOnAndRequestsService() {
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_PLUGGED, 0))
        compose.setContent { DebugStayAwakeSetting() }
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.waitForIdle()
        compose.onNode(isToggleable()).assertIsOn()
        compose.runOnIdle {
            assertTrue(DebugStayAwakePreferences(app).enabled)
            assertEquals(DebugStayAwakeService::class.java.name,
                shadowOf(app).nextStartedService?.component?.className)
        }
    }

    @Test fun radioEnablingShowsPendingStatusUntilReadyAndUnplugKeepsSwitchOn() {
        shadowOf(app.getSystemService(WifiManager::class.java)).setWifiState(WifiManager.WIFI_STATE_ENABLING)
        val controller = org.robolectric.Robolectric.buildService(DebugStayAwakeService::class.java).create()
        try {
            compose.setContent { DebugStayAwakeSetting() }
            compose.onNode(isToggleable()).performClick()
            compose.runOnIdle {
                controller.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
                assertFalse(DebugStayAwakeService.active.value)
            }
            compose.onNodeWithText("Enabled, not running").assertExists()
            compose.runOnIdle {
                shadowOf(app.getSystemService(WifiManager::class.java)).setWifiState(WifiManager.WIFI_STATE_ENABLED)
                app.sendBroadcast(Intent(WifiManager.WIFI_STATE_CHANGED_ACTION)
                    .putExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_ENABLED))
            }
            compose.waitForIdle()
            compose.onNode(isToggleable()).assertIsOn()
            compose.onNodeWithText("Enabled, not running").assertDoesNotExist()
            compose.runOnIdle { app.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED)) }
            compose.waitForIdle()
            compose.onNode(isToggleable()).assertIsOn()
            compose.runOnIdle { assertTrue(DebugStayAwakeService.active.value) }
        } finally {
            controller.destroy()
        }
    }

    @Test fun autoDisableUpdatesVisibleSwitchWithoutReopeningPage() {
        DebugStayAwakePreferences(app).recordSession(true)
        val controller = org.robolectric.Robolectric.buildService(DebugStayAwakeService::class.java).create()
        try {
            compose.runOnIdle { controller.get().onStartCommand(null, 0, 1) }
            compose.setContent { DebugStayAwakeSetting() }
            compose.onNode(isToggleable()).assertIsOn()
            compose.runOnIdle {
                app.sendBroadcast(Intent(WifiManager.WIFI_STATE_CHANGED_ACTION)
                    .putExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_DISABLED))
            }
            compose.waitForIdle()
            compose.onNode(isToggleable()).assertIsOff()
            compose.runOnIdle {
                assertFalse(DebugStayAwakePreferences(app).enabled)
                assertFalse(DebugStayAwakeService.active.value)
            }
        } finally {
            controller.destroy()
        }
    }

    @Test fun screenAwakeToggleDefaultsOnAndPersistsIndependently() {
        compose.setContent { DebugStayAwakeScreenSetting() }
        compose.onNodeWithText("Screen Awake").assertIsOn().performClick()
        compose.waitUntil { !DebugStayAwakePreferences(app).screenAwake }
        compose.onNodeWithText("Screen Awake").assertIsOff()

        compose.onNodeWithText("Screen Awake").performClick()
        compose.waitUntil { DebugStayAwakePreferences(app).screenAwake }
        compose.onNodeWithText("Screen Awake").assertIsOn()
        compose.onNodeWithText("Works with Wi-Fi Awake or Charging Debug").assertDoesNotExist()
    }
}
