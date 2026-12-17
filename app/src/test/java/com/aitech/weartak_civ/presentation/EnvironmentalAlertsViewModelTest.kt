package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.cep.di.CepProvider
import com.aitech.weartak_civ.cep.engine.CepEngine
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.ManualAlertPreferencesStore
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.presentation.viewmodel.WearTAKSettingsViewModel
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w227dp-h300dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnvironmentalAlertsViewModelTest {
    val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)
    private lateinit var repo: DataRepository
    private val engine = mockk<CepEngine>(relaxed = true)

    @Before fun setup(): Unit = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = RuntimeEnvironment.getApplication()
        MainActivity.device_uid = "test-watch"
        WearTakApplication.AppCtx.init(mockk<WearTakApplication> {
            every { applicationContext } returns app
            every { manualAlertPreferences } returns ManualAlertPreferencesStore(app)
        })
        MainActivity.mainActivity = mockk<MainActivity>(relaxed = true).also {
            every { it.applicationContext } returns app
        }
        MainActivity.sitxRepo = mockk {
            every { baseUrl } returns flowOf("")
            every { refreshToken } returns flowOf(null)
            every { refreshTokenExpiresAtEpochSec } returns flowOf(0L)
        }
        repo = DataRepository(app)
        MainActivity.dataRepository = repo
        repo.storeEnableEnvironmentalAlerts(true)
        mockkObject(CepProvider)
        coEvery { CepProvider.getOrCreateEngine(any()) } returns engine
    }

    @After fun cleanup() {
        Dispatchers.resetMain()
        unmockkObject(CepProvider)
    }

    @Test fun independentScreenViewModelsSharePersistedToggleAndRefreshPressureRuntime() {
        val picker = WearTAKSettingsViewModel()
        val settings = WearTAKSettingsViewModel()
        compose.setContent {
            val pickerEnabled by picker.savedEnableEnvironmentalAlerts.collectAsState()
            val settingsEnabled by settings.savedEnableEnvironmentalAlerts.collectAsState()
            WearTAKCIVTheme {
                Column {
                    MetricSettingsControl("Picker", pickerEnabled,
                        picker::storeEnableEnvironmentalAlerts, {})
                    WearTAKToggleChip(settingsEnabled, settings::storeEnableEnvironmentalAlerts,
                        title = "Settings")
                }
            }
        }
        compose.waitUntil {
            picker.savedEnableEnvironmentalAlerts.value && settings.savedEnableEnvironmentalAlerts.value
        }
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.waitUntil {
            !picker.savedEnableEnvironmentalAlerts.value && !settings.savedEnableEnvironmentalAlerts.value
        }
        compose.onAllNodes(isToggleable())[0].assertIsOff()
        compose.onNodeWithText("Settings").assertIsOff()
        assertFalse(runBlocking { DataRepository(RuntimeEnvironment.getApplication())
            .getEnableEnvironmentalAlerts.first() })
        compose.onNodeWithText("Settings").performClick()
        compose.waitUntil {
            picker.savedEnableEnvironmentalAlerts.value && settings.savedEnableEnvironmentalAlerts.value
        }
        compose.onAllNodes(isToggleable())[0].assertIsOn()
        compose.onNodeWithText("Settings").assertIsOn()
        verify(timeout = 5000, exactly = 2) { engine.updatePressureProfile() }
    }

    @Test fun pressureControlsRemainIndependentAndThresholdsOpenWhenDisabled() {
        var parent by mutableStateOf(true)
        var low by mutableStateOf(false)
        var high by mutableStateOf(true)
        var opened = ""
        compose.setContent {
            WearTAKCIVTheme {
                Column {
                    PressureAlertSettingsChip("low", "Low Pressure Alert", "950 hPa",
                        parent && low, parent, { low = it }, { opened = "low" })
                    PressureAlertSettingsChip("high", "High Pressure Alert", "2000 hPa",
                        parent && high, parent, { high = it }, { opened = "high" })
                }
            }
        }
        compose.onNodeWithTag("low").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("high").assertIsOn().performClick().assertIsOff()
        assertTrue(low)
        assertFalse(high)
        compose.onNodeWithTag("high_threshold").performClick()
        assertEquals("high", opened)
        compose.runOnIdle { parent = false; opened = "" }
        compose.onNodeWithTag("low").assertIsOff().assertIsNotEnabled()
        compose.onNodeWithTag("high").assertIsOff().assertIsNotEnabled()
        compose.onNodeWithTag("low_threshold").assertIsEnabled().performClick()
        assertEquals("low", opened)
        assertTrue(low)
    }

    @Test fun batteryThresholdEditsUpdatePersistedAndLiveAlertValues() {
        val previousWarning = MainActivity.battWarnPercent
        val previousAlert = MainActivity.battAlertPercent
        runBlocking {
            repo.storeBatteryWarnPercentage(50)
            repo.storeBatteryAlertPercentage(25)
        }
        MainActivity.battWarnPercent = 50
        MainActivity.battAlertPercent = 25
        try {
            val settings = WearTAKSettingsViewModel()
            settings.storeBatteryThreshold(warning = true, percent = 60)
            compose.waitUntil(5000) { MainActivity.battWarnPercent == 60 }
            settings.storeBatteryThreshold(warning = false, percent = 20)
            compose.waitUntil(5000) { MainActivity.battAlertPercent == 20 }
            assertEquals(60, runBlocking { DataRepository(RuntimeEnvironment.getApplication()).getBatteryWarnPercentage.first() })
            assertEquals(20, runBlocking { DataRepository(RuntimeEnvironment.getApplication()).getBatteryAlertPercentage.first() })
        } finally {
            runBlocking {
                repo.storeBatteryWarnPercentage(previousWarning)
                repo.storeBatteryAlertPercentage(previousAlert)
            }
            MainActivity.battWarnPercent = previousWarning
            MainActivity.battAlertPercent = previousAlert
        }
    }
}
