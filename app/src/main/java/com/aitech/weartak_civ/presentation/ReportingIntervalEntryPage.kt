package com.aitech.weartak_civ.presentation

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.widget.Toast
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.navigation.NavController
import com.aitech.weartak_civ.R
import java.util.Locale

internal fun formatReportingInterval(seconds: Int, locale: Locale): String {
    val formatter = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE)
    if (seconds < 0) return formatter.formatMeasures(Measure(seconds, MeasureUnit.SECOND))
    var remaining = seconds
    val measures = mutableListOf<Measure>()
    for ((size, unit) in listOf(
        86400 to MeasureUnit.DAY,
        3600 to MeasureUnit.HOUR,
        60 to MeasureUnit.MINUTE,
        1 to MeasureUnit.SECOND,
    )) {
        val value = remaining / size
        remaining %= size
        if (value > 0 || (size == 1 && measures.isEmpty())) measures.add(Measure(value, unit))
    }
    return formatter.formatMeasures(*measures.toTypedArray())
}

internal enum class ReportingIntervalUnit(val seconds: Int, val measureUnit: MeasureUnit) {
    SECONDS(1, MeasureUnit.SECOND),
    MINUTES(60, MeasureUnit.MINUTE),
    HOURS(3600, MeasureUnit.HOUR),
}

internal fun reportingIntervalSeconds(
    value: String,
    unit: ReportingIntervalUnit,
    minimum: Int = 1,
    maximum: Int = 1_000_000,
    step: Int = 1,
): Int? {
    if (value.isEmpty() || value.any { it !in '0'..'9' }) return null
    val amount = value.toLongOrNull() ?: return null
    if (amount > maximum.toLong() / unit.seconds) return null
    val seconds = (amount * unit.seconds).toInt()
    return seconds.takeIf { it >= minimum && it % step == 0 }
}

internal fun reportingIntervalValueInUnit(value: String, from: ReportingIntervalUnit, to: ReportingIntervalUnit): String {
    val seconds = reportingIntervalSeconds(value, from, minimum = 0, maximum = Int.MAX_VALUE) ?: return ""
    return if (seconds % to.seconds == 0) (seconds / to.seconds).toString() else ""
}

@Composable
internal fun ReportingIntervalEntryPage(
    navController: NavController,
    item: Int,
    label: String,
    minimumSeconds: Int = 1,
    maximumSeconds: Int = 1_000_000,
    stepSeconds: Int = 1,
    storedUnitSeconds: Int = 1,
    confirmFunction: (Int) -> Unit,
) {
    val itemSeconds = (item.toLong() * storedUnitSeconds).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    val initialUnit = when {
        itemSeconds > 0 && itemSeconds % 3600 == 0 -> ReportingIntervalUnit.HOURS
        itemSeconds > 0 && itemSeconds % 60 == 0 -> ReportingIntervalUnit.MINUTES
        else -> ReportingIntervalUnit.SECONDS
    }
    var unit by rememberSaveable { mutableStateOf(initialUnit) }
    var value by rememberSaveable { mutableStateOf((itemSeconds / initialUnit.seconds).toString()) }
    val context = LocalContext.current
    val formatter = MeasureFormat.getInstance(LocalConfiguration.current.locales[0], MeasureFormat.FormatWidth.WIDE)
    val units = ReportingIntervalUnit.entries
    val labels = units.map { requireNotNull(formatter.getUnitDisplayName(it.measureUnit)) }
    val invalidMessage = if (stepSeconds == 1 && minimumSeconds == 1) {
        stringResource(R.string.reporting_interval_invalid, maximumSeconds / unit.seconds)
    } else {
        stringResource(
            R.string.duration_invalid,
            formatReportingInterval(minimumSeconds, LocalConfiguration.current.locales[0]),
            formatReportingInterval(maximumSeconds, LocalConfiguration.current.locales[0]),
            formatReportingInterval(stepSeconds, LocalConfiguration.current.locales[0]),
        )
    }

    WearTAKPageWithConfirmCancel(
        title = label,
        navController = navController,
        onClickConfirm = {
            val seconds = reportingIntervalSeconds(value, unit, minimumSeconds, maximumSeconds, stepSeconds)
            if (seconds == null) {
                Toast.makeText(context, invalidMessage, Toast.LENGTH_LONG).show()
            } else {
                confirmFunction(seconds / storedUnitSeconds)
                navController.popBackStack()
            }
        },
        columnContent = {
            item {
                key(unit) {
                    PlatformTextField(
                        string = value,
                        label = labels[units.indexOf(unit)],
                        keyboardType = KeyboardType.Number,
                        keyboardActions = KeyboardActions.Default,
                        saveState = false,
                        onTextChanged = { value = it },
                    )
                }
            }
            units.forEachIndexed { index, candidate ->
                item {
                    WearTAKSelectableChip(
                        selected = unit == candidate,
                        onClick = {
                            if (unit != candidate) {
                                value = reportingIntervalValueInUnit(value, unit, candidate)
                                unit = candidate
                            }
                        },
                        title = labels[index],
                        list = labels,
                    )
                }
            }
        },
    )
}
