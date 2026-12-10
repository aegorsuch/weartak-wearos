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

internal fun reportingIntervalSeconds(value: String, unit: ReportingIntervalUnit): Int? {
    if (value.isEmpty() || value.any { it !in '0'..'9' }) return null
    val amount = value.toLongOrNull() ?: return null
    if (amount < 1 || amount > 1_000_000L / unit.seconds) return null
    return (amount * unit.seconds).toInt()
}

internal fun reportingIntervalValueInUnit(value: String, from: ReportingIntervalUnit, to: ReportingIntervalUnit): String {
    val seconds = reportingIntervalSeconds(value, from) ?: return ""
    return if (seconds % to.seconds == 0) (seconds / to.seconds).toString() else ""
}

@Composable
internal fun ReportingIntervalEntryPage(
    navController: NavController,
    item: Int,
    label: String,
    confirmFunction: (Int) -> Unit,
) {
    val initialUnit = when {
        item > 0 && item % 3600 == 0 -> ReportingIntervalUnit.HOURS
        item > 0 && item % 60 == 0 -> ReportingIntervalUnit.MINUTES
        else -> ReportingIntervalUnit.SECONDS
    }
    var unit by rememberSaveable { mutableStateOf(initialUnit) }
    var value by rememberSaveable { mutableStateOf((item / initialUnit.seconds).toString()) }
    val context = LocalContext.current
    val formatter = MeasureFormat.getInstance(LocalConfiguration.current.locales[0], MeasureFormat.FormatWidth.WIDE)
    val units = ReportingIntervalUnit.entries
    val labels = units.map { requireNotNull(formatter.getUnitDisplayName(it.measureUnit)) }
    val invalidMessage = stringResource(R.string.reporting_interval_invalid, 1_000_000 / unit.seconds)

    WearTAKPageWithConfirmCancel(
        title = label,
        navController = navController,
        onClickConfirm = {
            val seconds = reportingIntervalSeconds(value, unit)
            if (seconds == null) {
                Toast.makeText(context, invalidMessage, Toast.LENGTH_LONG).show()
            } else {
                confirmFunction(seconds)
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
