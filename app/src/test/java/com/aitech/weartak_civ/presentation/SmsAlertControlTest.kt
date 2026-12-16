package com.aitech.weartak_civ.presentation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.aitech.weartak_civ.data.DataRepository.SmsNumber
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.mockk.mockk

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmsAlertControlTest {
    private val compose = createComposeRule()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun splitChipShowsNumbersAndKeepsNavigationIndependentOfToggle() {
        var enabled by mutableStateOf(false)
        var numbers by mutableStateOf(emptyList<SmsNumber>())
        var opens = 0
        compose.setContent {
            WearTAKCIVTheme {
                SmsAlertControl(enabled, numbers, { enabled = it }, { opens++ })
            }
        }
        compose.onNodeWithText("None").assertDoesNotExist()
        compose.onNodeWithText("No numbers configured").assertDoesNotExist()
        compose.onNodeWithText("Alert over SMS").performClick()
        compose.runOnIdle { assertEquals(1, opens); assertFalse(enabled) }
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("None").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(enabled)
            assertEquals(1, opens)
            numbers = listOf(SmsNumber("+1 555-0100"), SmsNumber("555-0101"))
        }
        compose.onNodeWithText("+1 555-0100, 555-0101").assertExists()
        compose.onNode(isToggleable()).performClick().assertIsOff()
        compose.onNodeWithText("+1 555-0100, 555-0101").assertDoesNotExist()
        compose.onNodeWithText("ON/OFF").assertDoesNotExist()
    }

    @Test fun validatesSinglePhoneNumber() {
        assertTrue(isValidSmsNumber("+1 (555) 010-1234"))
        assertFalse(isValidSmsNumber(""))
        assertFalse(isValidSmsNumber("+--"))
        assertFalse(isValidSmsNumber("555,123"))
        assertFalse(isValidSmsNumber("555abc"))
    }

    @Test fun recipientsPageAddsEditsAndRemovesIndividually() {
        var numbers by mutableStateOf(listOf(SmsNumber("555-0100")))
        var adds = 0
        var edited = -1
        val navigation = mockk<NavController>(relaxed = true)
        compose.setContent {
            WearTAKCIVTheme {
                SmsRecipientsPage(numbers, navigation,
                    onRemove = { index -> numbers = numbers.toMutableList().apply { removeAt(index) } },
                    onEdit = { edited = it },
                    onAdd = { adds++ })
            }
        }
        compose.onNodeWithContentDescription("Add number").performClick()
        compose.onNodeWithText("555-0100").performClick()
        compose.runOnIdle { assertEquals(1, adds); assertEquals(0, edited) }
        compose.onNodeWithContentDescription("Remove 555-0100").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, edited); assertTrue(numbers.isEmpty()) }
        compose.onNodeWithText("No numbers configured").assertIsDisplayed()
    }

    @Test fun exampleNumberFitsOneLineOnSmallWatch() = verifyExampleNumber()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun exampleNumberFitsOneLineOnLargeWatch() = verifyExampleNumber()

    private fun verifyExampleNumber() {
        val number = "+1(217) 417-4173"
        compose.setContent {
            WearTAKCIVTheme {
                SmsRecipientsPage(listOf(SmsNumber(number)), mockk(relaxed = true), {}, {}, {})
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(number, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithContentDescription("Remove $number").assertExists()
    }

    @Test fun recipientButtonsFitAndRemoveOnlySelectedNumberOnSmallWatch() = verifyRecipientRows(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-round")
    fun recipientButtonsFitAndRemoveOnlySelectedNumberOnLargeWatch() = verifyRecipientRows(227)

    private fun verifyRecipientRows(width: Int) {
        var numbers by mutableStateOf(listOf("555-0100", "+1 555-010-1234"))
        var edits = 0
        compose.setContent {
            WearTAKCIVTheme {
                Column(Modifier.width(width.dp)) {
                    numbers.forEach { number ->
                        SmsRecipientRow(number, { edits++ }, { numbers = numbers - number })
                    }
                }
            }
        }
        val firstText = compose.onNodeWithText("555-0100").getUnclippedBoundsInRoot()
        val firstDelete = compose.onNodeWithContentDescription("Remove 555-0100").getUnclippedBoundsInRoot()
        assertTrue(firstText.right <= firstDelete.left)
        assertTrue(firstDelete.right - firstDelete.left >= 48.dp)
        compose.onNodeWithContentDescription("Remove +1 555-010-1234").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("555-0100"), numbers); assertEquals(0, edits) }
        compose.onNodeWithText("555-0100").performClick()
        compose.runOnIdle { assertEquals(1, edits) }
    }
}
