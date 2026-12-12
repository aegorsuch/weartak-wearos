package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkerRadialActionsTest {
    val compose = createComposeRule()
    @get:Rule val rules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun backAndDeleteWorkAndSwitchRemainsDisabled() {
        var opened = 0
        var backed = 0
        compose.setContent { WearTAKCIVTheme { MarkerRadialActions({ opened++ }, { backed++ }, true) } }
        val back = compose.onNodeWithContentDescription("Back").assertIsEnabled()
        val delete = compose.onNodeWithContentDescription("Delete").assertIsEnabled()
        compose.onNodeWithContentDescription("Switch").assertIsNotEnabled()
        back.performSemanticsAction(SemanticsActions.OnClick)
        delete.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1, backed); assertEquals(1, opened) }
    }

    @Test fun radialBackExitsAtRootAndPopsOnlyWhenPreviousScreenExists() {
        var exits = 0
        lateinit var nav: androidx.navigation.NavHostController
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = "root") {
                composable("root") { MarkerRadialActions({}, { exitMarkerRadial(nav) { exits++ } }, true) }
                composable("other") { MarkerRadialActions({}, { exitMarkerRadial(nav) { exits++ } }, true) }
            }
        }
        compose.onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, exits)
            assertEquals("root", nav.currentDestination?.route)
            nav.navigate("other")
        }
        compose.onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, exits)
            assertEquals("root", nav.currentDestination?.route)
        }
    }

    @Test fun accessibilityTargetsHaveDistinctBounds() {
        compose.setContent { WearTAKCIVTheme { MarkerRadialActions({}, {}, true) } }
        val back = compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot()
        val delete = compose.onNodeWithContentDescription("Delete").getUnclippedBoundsInRoot()
        val switch = compose.onNodeWithContentDescription("Switch").getUnclippedBoundsInRoot()
        compose.onAllNodes(hasClickAction()).assertCountEquals(2)
        assertEquals(back.bottom, delete.top)
        assertEquals(back.bottom, switch.top)
        assertEquals(delete.right, switch.left)
    }

    @Test fun touchTargetsSelectTheCorrectThird() {
        var backs = 0
        var deletes = 0
        compose.setContent { WearTAKCIVTheme { MarkerRadialActions({ deletes++ }, { backs++ }, true) } }
        compose.onNodeWithContentDescription("Back").performTouchInput {
            click(Offset(center.x, center.y - height * 0.25f))
        }
        compose.onNodeWithContentDescription("Delete").performTouchInput {
            click(Offset(center.x - width * 0.22f, center.y + height * 0.125f))
        }
        compose.onNodeWithContentDescription("Switch").performTouchInput {
            click(Offset(center.x + width * 0.22f, center.y + height * 0.125f))
        }
        compose.runOnIdle { assertEquals(1, backs); assertEquals(1, deletes) }
    }

    @Test fun deleteTracksDroppedMarkerAvailability() {
        val hasMarkers = mutableStateOf(false)
        var deletes = 0
        compose.setContent {
            WearTAKCIVTheme { MarkerRadialActions({ deletes++ }, {}, hasMarkers.value) }
        }
        val delete = compose.onNodeWithContentDescription("Delete").assertIsNotEnabled()
        delete.performTouchInput {
            click(Offset(center.x - width * 0.22f, center.y + height * 0.125f))
        }
        compose.runOnIdle { assertEquals(0, deletes); hasMarkers.value = true }
        delete.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1, deletes); hasMarkers.value = false }
        delete.assertIsNotEnabled()
    }

    @Test fun clearedMarkersDoNotEnableDelete() {
        val cleared = DataRepository.DroppedMarker(
            DataRepository.MarkerCotType.CLEAR, "uid", DataRepository.MarkerType.FRIENDLY,
            "", "", 0L, null, false, false,
        )
        assertFalse(hasActiveDroppedMarkers(emptyList()))
        assertFalse(hasActiveDroppedMarkers(listOf(cleared)))
        assertTrue(hasActiveDroppedMarkers(listOf(cleared, cleared.copy(cotType = DataRepository.MarkerCotType.DROP))))
    }

    @Test fun outerMarkerArcRemainsTouchable() {
        var friendly = 0
        compose.setContent {
            val nav = rememberNavController()
            RadialSelectionScreen(
                exitActivity = {},
                shouldShowDialog = remember { mutableStateOf(false) },
                onClickRightButton = { friendly++ },
                onClickBottomButton = {},
                onClickLeftButton = {},
                onClickTopButton = {},
                longPressBoolean = true,
                hasDroppedMarkers = false,
                navController = nav,
            )
        }
        compose.onRoot().performTouchInput { click(Offset(center.x + width * 0.38f, center.y)) }
        compose.runOnIdle { assertEquals(1, friendly) }
    }
}
