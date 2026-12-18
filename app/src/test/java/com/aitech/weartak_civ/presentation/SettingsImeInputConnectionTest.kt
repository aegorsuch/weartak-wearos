package com.aitech.weartak_civ.presentation

import android.app.Application
import android.os.Build
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import kotlinx.coroutines.awaitCancellation
import androidx.compose.ui.text.input.TextFieldValue
import com.aitech.weartak_civ.BuildConfig
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsImeInputConnectionTest {
    val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)
    private lateinit var connection: InputConnection
    private val editor = EditorInfo()
    private var value = TextFieldValue()
    private var recomposition by mutableStateOf(0)
    private var doneCount = 0

    private fun showField(
        initial: String = "",
        keyboardType: KeyboardType = KeyboardType.Unspecified,
        actions: KeyboardActions = KeyboardActions.Default
    ) {
        compose.setContent {
            recomposition
            value = WearTAKOutlinedTextField(initial, "Callsign", keyboardType, actions)
        }
        val field = compose.platformField()
        compose.runOnUiThread {
            field.requestFocus()
            connection = requireNotNull(field.onCreateInputConnection(editor))
        }
    }

    private fun assertText(expected: String) {
        compose.waitForIdle()
        assertEquals(expected, compose.platformText())
        compose.runOnIdle {
            assertEquals(expected, value.text)
            val extracted = connection.getExtractedText(ExtractedTextRequest(), 0)
            assertEquals(expected, extracted.text.toString())
            assertEquals(expected.length, extracted.selectionEnd)
        }
    }

    @Test fun everyImeKeystrokeReachesFieldExtractedTextAndReturnedValue() {
        showField()
        assertEquals(InputType.TYPE_CLASS_TEXT, editor.inputType and InputType.TYPE_MASK_CLASS)
        assertEquals(EditorInfo.IME_ACTION_DONE, editor.imeOptions and EditorInfo.IME_MASK_ACTION)
        val typed = StringBuilder()
        for (ch in "ODINX") {
            typed.append(ch)
            compose.runOnUiThread { assertTrue(connection.setComposingText(typed, 1)) }
            assertText(typed.toString())
        }
        compose.runOnUiThread { assertTrue(connection.commitText("ODIN-ATAK", 1)) }
        assertText("ODIN-ATAK")
    }

    @Test fun batchedTypingDeletionAndRecompositionPreserveInput() {
        showField()
        compose.runOnUiThread {
            connection.beginBatchEdit()
            connection.commitText("ODIN", 1)
            connection.commitText("-ATAK", 1)
            connection.endBatchEdit()
        }
        assertText("ODIN-ATAK")
        compose.runOnIdle { recomposition++ }
        assertText("ODIN-ATAK")
        compose.runOnUiThread { assertTrue(connection.deleteSurroundingText(5, 0)) }
        assertText("ODIN")
    }

    @Test fun prefilledValueStartsWithCursorAtEndAndAcceptsReplacement() {
        showField("ODIN-ATAK")
        assertText("ODIN-ATAK")
        compose.runOnUiThread {
            connection.setSelection(0, 9)
            connection.setComposingText("ODIN-TAKX", 1)
            connection.finishComposingText()
        }
        assertText("ODIN-TAKX")
    }

    @Test fun keyboardDoneRunsSuppliedActionAndNumberFieldsUseNumericKeyboard() {
        showField("5", KeyboardType.Number, KeyboardActions(onDone = { doneCount++ }))
        assertEquals(InputType.TYPE_CLASS_NUMBER, editor.inputType and InputType.TYPE_MASK_CLASS)
        compose.pressPlatformImeDone()
        assertEquals(1, doneCount)
        assertEquals("5", compose.platformText())
    }

    @Test fun integerEditorRejectsOverflowAndAcceptsValidReplacement() {
        var saved: Int? = null
        compose.setContent {
            WearTAKIntEntryPage(
                navController = rememberNavController(),
                item = 50,
                label = "Battery Warning Threshold",
                maximum = 100,
                minimum = 0,
                context = LocalContext.current,
                confirmFunction = { saved = it }
            )
        }
        val field = compose.platformField()
        compose.runOnUiThread {
            field.requestFocus()
            connection = requireNotNull(field.onCreateInputConnection(editor))
            connection.setSelection(0, 2)
            connection.commitText("99999999999999999999999", 1)
        }
        compose.waitForIdle()
        compose.pressPlatformImeDone()
        compose.onNodeWithTag("form_confirm").performClick()
        compose.runOnIdle { assertNull(saved) }
        compose.runOnUiThread {
            connection.setSelection(0, 23)
            connection.commitText("75", 1)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("form_confirm").performClick()
        compose.runOnIdle { assertEquals(75, saved) }
    }

    @Test
    @Config(qualifiers = "w192dp-h192dp-round-keysexposed-qwerty")
    fun devEmulatorWithHostKeyboardDoesNotOpenSoftKeyboard() {
        val originalHardware = Build.HARDWARE
        ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", "ranchu")
        try {
            showField()
            val field = compose.platformField()
            compose.runOnIdle {
                assertEquals(!BuildConfig.DEBUG, field.showSoftInputOnFocus)
            }
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", originalHardware)
        }
    }

    @Test
    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    @Config(qualifiers = "w192dp-h192dp-round-keysexposed-qwerty")
    fun previewComposeEditorReceivesHardwareKeysWithoutStartingPlatformInput() {
        val originalHardware = Build.HARDWARE
        val draft = mutableStateOf("")
        val usePreview = mutableStateOf(true)
        var platformRequests = 0
        try {
            ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", "ranchu")
            compose.setContent {
                InterceptPlatformTextInput(interceptor = { _, _ ->
                    platformRequests++
                    awaitCancellation()
                }) {
                    if (usePreview.value) {
                        PreviewHardwareKeyboardEditor {
                            BasicTextField(draft.value, { draft.value = it }, Modifier.testTag("draft"))
                        }
                    } else {
                        PreviewHardwareKeyboardEditor {
                            BasicTextField(draft.value, { draft.value = it }, Modifier.testTag("watch_draft"))
                        }
                    }
                }
            }
            val editor = compose.onNodeWithTag("draft")
            editor.performTouchInput { click() }
            editor.performKeyInput { pressKey(Key.A) }
            editor.assertTextEquals("a")
            compose.runOnIdle {
                assertEquals(if (BuildConfig.DEBUG) 0 else 1, platformRequests)
                platformRequests = 0
                ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", "watch")
                usePreview.value = false
            }
            compose.onNodeWithTag("watch_draft").performTouchInput { click() }
            compose.runOnIdle { assertEquals(1, platformRequests) }
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "HARDWARE", originalHardware)
        }
    }

    @Test fun transientReviewPasswordIsMaskedAndNotRestored() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            value = WearTAKOutlinedTextField("", "Password", KeyboardType.Password, saveState = false)
        }
        val field = compose.platformField()
        compose.runOnUiThread {
            field.requestFocus()
            connection = requireNotNull(field.onCreateInputConnection(editor))
            connection.commitText("synthetic-transient-password", 1)
        }
        assertText("synthetic-transient-password")
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, editor.inputType and InputType.TYPE_MASK_VARIATION)
        assertFalse(field.isSaveEnabled)
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("", compose.platformText())
        compose.runOnIdle { assertEquals("", value.text) }
    }
}
