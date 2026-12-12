package com.aitech.weartak_civ.presentation

import android.app.Application
import android.icu.text.MeasureFormat
import android.icu.util.MeasureUnit
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavController
import com.aitech.weartak_civ.DEFAULT_EXERTION_ALERT_THRESHOLD_LENGTH_SECS
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w192dp-h192dp-round")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportingIntervalEntryPageTest {
    val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val composeRules = org.junit.rules.RuleChain.outerRule(registerComposeTestActivity()).around(compose)

    @Test fun conversionRejectsRoundingAndOverflow() {
        val seconds = ReportingIntervalUnit.SECONDS
        val minutes = ReportingIntervalUnit.MINUTES
        val hours = ReportingIntervalUnit.HOURS
        assertEquals(3600, reportingIntervalSeconds("1", hours))
        assertEquals("60", reportingIntervalValueInUnit("1", hours, minutes))
        assertEquals("", reportingIntervalValueInUnit("90", seconds, minutes))
        assertEquals(999600, reportingIntervalSeconds("16660", minutes))
        assertNull(reportingIntervalSeconds("16667", minutes))
        assertNull(reportingIntervalSeconds("0", seconds))
        assertNull(reportingIntervalSeconds("99999999999999999999", hours))
        assertNull(reportingIntervalSeconds("1.5", hours))
    }

    @Test fun formattedIntervalsRetainAllUnits() {
        val locale = java.util.Locale.US
        assertEquals("1 minute", formatReportingInterval(60, locale))
        assertEquals("1 day", formatReportingInterval(86400, locale))
        val mixed = formatReportingInterval(3661, locale)
        assertTrue(mixed.contains("1 hour"))
        assertTrue(mixed.contains("1 minute"))
        assertTrue(mixed.contains("1 second"))
        assertEquals("-1 second", formatReportingInterval(-1, locale))
    }

    @Test fun reportingSelectionDisablesAndReenablesPli() {
        val nav = mockk<NavController>(relaxed = true)
        val selections = mutableListOf<Boolean?>()
        val context = RuntimeEnvironment.getApplication()
        compose.setContent {
            WearTAKCIVTheme { ReportingStrategySelectionPage(nav, true, true, selections::add) }
        }
        val disabled = context.getString(com.aitech.weartak_civ.R.string.disabled)
        val constant = context.getString(com.aitech.weartak_civ.R.string.reporting_constant_short)
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasClickAction() and hasText(disabled))
        compose.onNode(hasClickAction() and hasText(disabled)).performClick()
        list.performScrollToNode(hasClickAction() and hasText(constant))
        compose.onNode(hasClickAction() and hasText(constant)).performClick()
        compose.runOnIdle { assertEquals(listOf(null, false), selections) }
        verify(exactly = 2) { nav.popBackStack() }
    }

    @Test fun alertDurationsPreserveStoragePrecisionAndLimits() {
        val seconds = ReportingIntervalUnit.SECONDS
        val minutes = ReportingIntervalUnit.MINUTES
        assertEquals(120, DEFAULT_EXERTION_ALERT_THRESHOLD_LENGTH_SECS)
        assertEquals(0, reportingIntervalSeconds("0", minutes, 0, 1201))
        assertEquals(1200, reportingIntervalSeconds("20", minutes, 0, 1201))
        assertNull(reportingIntervalSeconds("21", minutes, 0, 1201))
        assertEquals(120, reportingIntervalSeconds("120", seconds, 0, 18000, 60))
        assertNull(reportingIntervalSeconds("90", seconds, 0, 18000, 60))
    }

    @Test fun alertDurationSavesMinuteStorageWithoutRounding() {
        val nav = mockk<NavController>(relaxed = true)
        var saved: Int? = null
        compose.setContent {
            WearTAKCIVTheme {
                ReportingIntervalEntryPage(nav, 2, "Alert Length", minimumSeconds = 0,
                    maximumSeconds = 18000, stepSeconds = 60, storedUnitSeconds = 60) { saved = it }
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        assertEquals("2", compose.platformText())
        compose.onNodeWithTag("form_confirm").performClick()
        compose.runOnIdle { assertEquals(2, saved) }
        verify { nav.popBackStack() }
    }

    @Test fun preservesValueAcrossUnitSelectionAndScrolling() {
        val nav = mockk<NavController>(relaxed = true)
        var saved: Int? = null
        val formatter = MeasureFormat.getInstance(
            RuntimeEnvironment.getApplication().resources.configuration.locales[0],
            MeasureFormat.FormatWidth.WIDE,
        )
        val minutes = formatter.getUnitDisplayName(MeasureUnit.MINUTE)
        val seconds = formatter.getUnitDisplayName(MeasureUnit.SECOND)
        compose.setContent {
            WearTAKCIVTheme { ReportingIntervalEntryPage(nav, 3600, "Stationary Interval") { saved = it } }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(1)
        assertEquals("1", compose.platformText())
        list.performScrollToNode(hasClickAction() and hasText(minutes))
        compose.onNode(hasClickAction() and hasText(minutes)).performClick()
        list.performScrollToIndex(1)
        assertEquals("60", compose.platformText())
        compose.replacePlatformText("2")
        list.performScrollToNode(hasClickAction() and hasText(seconds))
        compose.onNode(hasClickAction() and hasText(seconds)).performClick()
        list.performScrollToIndex(1)
        assertEquals("120", compose.platformText())
        compose.onNodeWithTag("form_confirm").performClick()
        compose.runOnIdle { assertEquals(120, saved) }
        verify { nav.popBackStack() }
    }
}
