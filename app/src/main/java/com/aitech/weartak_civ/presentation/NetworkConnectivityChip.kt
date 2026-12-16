package com.aitech.weartak_civ.presentation

import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChipDefaults
import com.aitech.weartak_civ.R
import androidx.navigation.NavController

@Composable
internal fun MulticastNetworkPreference(
    enabled: Boolean,
    phoneManagedSettings: Boolean,
    networkPreferencesLocked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    navController: NavController,
    showPhoneManagedNotice: () -> Unit
) {
    val title = stringResource(R.string.tak_sa_multicast)
    NetworkConnectivityChip(
        row = NetworkConnectivityRow("multicast", title, "", enabled, onCheckedChange),
        networkPreferencesLocked = networkPreferencesLocked,
        phoneManagedSettings = phoneManagedSettings,
        navigate = { navController.navigate(it) },
        showPhoneManagedNotice = showPhoneManagedNotice,
        showNetworkLockedNotice = {},
    )
}

@Composable
internal fun MulticastNetworkToggle(
    enabled: Boolean,
    phoneManagedSettings: Boolean,
    networkPreferencesLocked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    WearTAKToggleChip(
        testTag = "settings_multicast",
        checkedLive = enabled,
        onCheckedChange = onCheckedChange,
        title = stringResource(R.string.tak_sa_multicast),
        description = networkControlSubtitle(stringResource(R.string.service_on_off), phoneManagedSettings),
        enabled = !networkPreferencesLocked && !phoneManagedSettings
    )
}

@Composable
internal fun networkControlSubtitle(subtitle: String, phoneManagedSettings: Boolean): String =
    if (phoneManagedSettings) stringResource(R.string.network_control_bonded) else subtitle

@Composable
internal fun FittedOrWrappedSettingsText(
    text: String,
    style: TextStyle,
    minFontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    var width by remember { mutableIntStateOf(0) }
    val measuredModifier = modifier.fillMaxWidth().onSizeChanged { width = it.width }
    val measurer = rememberTextMeasurer()
    val canFit = LocalDensity.current.fontScale < 1.3f && width > 0
    val measureStyle = style.copy(fontSize = minFontSize, lineHeight = TextUnit.Unspecified)
    val singleLineFits = canFit && !measurer.measure(
        text, style = measureStyle, constraints = Constraints(maxWidth = width),
        maxLines = 1, softWrap = false
    ).hasVisualOverflow
    val twoLinesFit = canFit && !singleLineFits && !measurer.measure(
        text, style = measureStyle, constraints = Constraints(maxWidth = width),
        maxLines = 2, softWrap = true
    ).hasVisualOverflow
    if (singleLineFits || twoLinesFit) {
        FittedTopMetricText(text, modifier = measuredModifier, style = style,
            minFontSize = minFontSize, maxLines = if (singleLineFits) 1 else 2)
    } else {
        Text(text, modifier = measuredModifier, style = style)
    }
}

@Composable
internal fun NetworkConnectivityChip(
    row: NetworkConnectivityRow,
    networkPreferencesLocked: Boolean,
    phoneManagedSettings: Boolean,
    navigate: (String) -> Unit,
    showPhoneManagedNotice: () -> Unit,
    showNetworkLockedNotice: () -> Unit,
    appIcon: @Composable () -> Unit = { NetworkConnectivityIcon(row) }
) {
    val bondLocked = phoneManagedSettings && row.key != "companion"
    val toggleEnabled = !networkPreferencesLocked && !bondLocked
    val subtitle = if (row.key == "tak" && !row.checked) "" else networkControlSubtitle(row.subtitle, bondLocked)
    val statusDescription = networkControlSubtitle(row.statusDescription, bondLocked)
    val route = row.settingsRoute
    if (!row.toggleAvailable) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { stateDescription = row.statusDescription },
            verticalAlignment = Alignment.CenterVertically) {
            appIcon()
            Column(Modifier.weight(1f)) {
                Text(row.title, style = MaterialTheme.typography.button)
                Text(row.subtitle, style = MaterialTheme.typography.caption2)
            }
        }
        return
    }
    if (route == null) {
        WearTAKToggleChip(
            testTag = "network_${row.key}_toggle",
            checkedLive = row.checked,
            onCheckedChange = row.toggle,
            title = row.title,
            description = subtitle,
            statusDescription = statusDescription,
            appIcon = appIcon,
            enabled = toggleEnabled
        )
        return
    }

    val openSettings = stringResource(R.string.open_transport_settings, row.title)
    val state = stringResource(if (row.checked) R.string.toggle_state_on else R.string.toggle_state_off)
    val colors = ToggleChipDefaults.splitToggleChipColors()
    // Wear Compose 1.4 SplitToggleChip has one enabled flag for both actions.
    // Keep the same split pattern, but disable only the switch when settings are locked.
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.large)
            .background(colors.backgroundColor(enabled = true).value),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                .testTag("network_${row.key}_settings")
                .clickable(role = Role.Button, onClickLabel = openSettings) {
                    when {
                        row.key in setOf("tak", "multicast") && phoneManagedSettings -> showPhoneManagedNotice()
                        row.key == "tak" && networkPreferencesLocked -> showNetworkLockedNotice()
                        else -> navigate(route)
                    }
                }
                .padding(horizontal = if (row.key == "tak") 6.dp else 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (row.key == "tak") {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        appIcon()
                        Text(row.title, style = MaterialTheme.typography.button,
                            color = colors.contentColor(enabled = true).value,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (subtitle.isNotEmpty()) {
                        FittedOrWrappedSettingsText(subtitle,
                            style = MaterialTheme.typography.caption2.copy(
                                color = colors.secondaryContentColor(enabled = true).value),
                            minFontSize = 8.sp)
                    }
                }
            } else {
                appIcon()
                Column(Modifier.weight(1f)) {
                    var titleWidth by remember { mutableIntStateOf(0) }
                    val titleModifier = Modifier.fillMaxWidth().onSizeChanged { titleWidth = it.width }
                    val titleStyle = MaterialTheme.typography.button.copy(
                        color = colors.contentColor(enabled = true).value
                    )
                    val titleMeasurer = rememberTextMeasurer()
                    val fitsSingleLine = row.key == "companion" && LocalDensity.current.fontScale < 1.3f &&
                        titleWidth > 0 && !titleMeasurer.measure(
                            row.title,
                            style = titleStyle.copy(fontSize = 8.sp, lineHeight = TextUnit.Unspecified),
                            constraints = Constraints(maxWidth = titleWidth),
                            maxLines = 1,
                            softWrap = false
                        ).hasVisualOverflow
                    if (fitsSingleLine) {
                        FittedTopMetricText(
                            row.title,
                            modifier = titleModifier,
                            style = titleStyle,
                            minFontSize = 8.sp,
                        )
                    } else {
                        Text(row.title, modifier = titleModifier, style = MaterialTheme.typography.button,
                            color = colors.contentColor(enabled = true).value,
                            fontSize = if (row.key == "multicast" && LocalDensity.current.fontScale < 1.3f) 10.sp
                                else TextUnit.Unspecified,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = MaterialTheme.typography.caption2,
                            color = colors.secondaryContentColor(enabled = true).value,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Box(
            modifier = Modifier.width(if (row.key == "tak") 48.dp else 52.dp).fillMaxHeight().heightIn(min = 48.dp)
                .testTag("network_${row.key}_toggle")
                .background(colors.splitBackgroundOverlay(toggleEnabled, row.checked).value)
                .semantics {
                    contentDescription = row.title
                    stateDescription = if (statusDescription.isEmpty()) state else "$state, $statusDescription"
                }
                .toggleable(value = row.checked, enabled = toggleEnabled, role = Role.Switch,
                    onValueChange = row.toggle),
            contentAlignment = Alignment.Center
        ) {
            Switch(checked = row.checked, onCheckedChange = null, enabled = toggleEnabled,
                modifier = Modifier.size(25.dp))
        }
    }
}

@Composable
internal fun NetworkConnectivityIcon(row: NetworkConnectivityRow) {
    val modifier = Modifier.padding(end = 6.dp).size(20.dp)
    val pluginIcon = row.pluginIcon
    if (pluginIcon != null) {
        AndroidView(
            modifier = modifier,
            factory = { context -> ImageView(context) },
            update = {
                it.setImageDrawable(pluginIcon)
                it.contentDescription = row.title
            }
        )
    } else {
        row.iconRes?.let { resource ->
            if (resource == R.drawable.ic_connection_sitx_logo) {
                SitxBrandIcon(row.title, Modifier.padding(end = 6.dp))
            } else {
                val suppressed = row.checked && row.suppressed
                val suppressedLabel = stringResource(row.suppressionLabel)
                Box(modifier) {
                    Image(painterResource(resource), contentDescription = row.title,
                        colorFilter = if (suppressed) ColorFilter.tint(Color.Gray) else null,
                        modifier = Modifier.fillMaxSize().semantics {
                            if (suppressed) stateDescription = suppressedLabel
                        })
                    if (suppressed) Canvas(Modifier.align(Alignment.BottomEnd).size(6.dp)) {
                        drawCircle(Color.Black)
                        drawLine(Color.Gray, Offset(0f, size.height), Offset(size.width, 0f), 1.dp.toPx())
                    }
                }
            }
        }
    }
}

@Composable
internal fun SitxBrandIcon(contentDescription: String?, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_connection_sitx_logo),
        contentDescription = contentDescription,
        modifier = modifier.size(width = 32.dp, height = 20.dp)
    )
}
