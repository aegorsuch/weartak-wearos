package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.aitech.weartak_civ.data.DataRepository.SitxGroupStatus
import com.aitech.weartak_civ.presentation.viewmodel.WearTAKSettingsViewModel
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SitxGroupNavigationTest {
    private val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun backWithoutSelectedGroupReturnsToSitxSettings() {
        val settings = mockk<WearTAKSettingsViewModel>()
        every { settings.findSitxGroupIndex(null, emptyList()) } returns -1
        compose.setContent {
            val nav = rememberNavController()
            NavHost(nav, startDestination = "sitx_tak_group_screen") {
                composable("sitx_tak_group_screen") {
                    WearTAKSitxGroupSetting(nav, emptyList(), null, SitxGroupStatus.DISCONNECTED, settings)
                }
                composable("sitx_tak_screen") { Text("Sit(x) settings") }
            }
        }
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithText("Sit(x) settings").assertIsDisplayed()
    }
}
