package com.aitech.weartak_civ.presentation

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.cot.ManualAlertTypes
import com.aitech.weartak_civ.data.SavedCustomAlerts
import com.aitech.weartak_civ.data.ManualAlertPreferences
import com.aitech.weartak_civ.data.ManualAlertProfile
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

internal data class PresetRow(val text: String, val custom: Boolean) {
    val key: String get() = "$custom-$text"
}

private val presetRowOrder = compareBy<PresetRow, String>(String.CASE_INSENSITIVE_ORDER) { it.text }

internal fun sortedPresetRows(builtIns: List<String>, saved: List<String>): List<PresetRow> =
    (builtIns.filterNot { builtIn ->
        saved.any { (SavedCustomAlerts.normalize(it) ?: it).equals(builtIn, ignoreCase = true) }
    }
        .map { PresetRow(it, false) } + saved.map { PresetRow(it, true) })
        .sortedWith(presetRowOrder)

internal fun visibleBuiltInAlerts(builtIns: List<String>, selectedCodes: Set<String>): List<String> =
    builtIns.filter { text ->
        ManualAlertTypes.options.any { it.displayName == text && it.shortCode in selectedCodes }
    }

internal fun firePresetRows(builtIns: List<String>, saved: List<String>, codes: Set<String>): List<PresetRow> =
    (ManualAlertTypes.fireOptions
        .filter { it.shortCode in codes }
        .map { PresetRow(it.displayName, false) } +
        sortedPresetRows(visibleBuiltInAlerts(builtIns, codes), saved))
        .sortedWith(presetRowOrder)

private enum class ManualAlertScreenMode {
    LIST,
    ADD,
    DELETE,
    PROFILES,
    EDIT_PROFILE,
}

@Composable
fun ManualAlertListScreen(
    builtInAlerts: List<String>,
    savedAlerts: List<String>,
    onAlertSelected: (String) -> Unit,
    onAddAlert: suspend (String) -> Boolean,
    onDeleteAlert: suspend (String) -> Unit,
    onCancel: () -> Unit,
    profilePreferences: ManualAlertPreferences? = null,
    onSelectProfile: suspend (ManualAlertProfile) -> Unit = {},
    onSaveProfile: suspend (ManualAlertProfile, Set<String>) -> Unit = { _, _ -> },
    profilesOnly: Boolean = false,
    onOpenAlertPreferences: (() -> Unit)? = null,
) {
    var mode by rememberSaveable { mutableStateOf(if (profilesOnly) ManualAlertScreenMode.PROFILES else ManualAlertScreenMode.LIST) }
    var draft by rememberSaveable { mutableStateOf("") }
    var alertToDelete by rememberSaveable { mutableStateOf("") }
    var showSaveError by remember { mutableStateOf(false) }
    var showProfileError by remember { mutableStateOf(false) }
    var editingProfile by rememberSaveable { mutableStateOf(ManualAlertProfile.GENERAL) }
    var draftCodes by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState()
    LaunchedEffect(mode) { listState.scrollToItem(0) }
    val validationError = stringResource(R.string.manual_alert_validation_error)
    val saveProfile: (suspend () -> Unit) -> Unit = { operation ->
        scope.launch {
            try {
                operation()
                showProfileError = false
                if (profilesOnly) onCancel() else mode = ManualAlertScreenMode.LIST
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ManualAlertList", "Could not save alert profile", e)
                showProfileError = true
            }
        }
    }
    BackHandler(enabled = mode != ManualAlertScreenMode.LIST) {
        if (mode == ManualAlertScreenMode.EDIT_PROFILE) mode = ManualAlertScreenMode.PROFILES
        else if (profilesOnly) onCancel()
        else mode = ManualAlertScreenMode.LIST
    }

    val submitAlert: () -> Unit = {
        scope.launch {
            if (onAddAlert(draft)) {
                draft = ""
                showSaveError = false
                mode = ManualAlertScreenMode.LIST
            } else {
                showSaveError = true
            }
        }
        Unit
    }

    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize().automationRoot(when (mode) {
            ManualAlertScreenMode.LIST -> "manual_alert_list"
            ManualAlertScreenMode.ADD -> "manual_alert_add_form"
            ManualAlertScreenMode.DELETE -> "manual_alert_delete_confirmation"
            ManualAlertScreenMode.PROFILES -> "manual_alert_profiles"
            ManualAlertScreenMode.EDIT_PROFILE -> "manual_alert_edit_profile"
        }),
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (mode) {
            ManualAlertScreenMode.LIST -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (profilePreferences?.profile == ManualAlertProfile.FIRE) {
                                stringResource(
                                    R.string.manual_alert_title_with_profile,
                                    stringResource(R.string.manual_alert_title),
                                    stringResource(R.string.manual_alert_profile_fire),
                                )
                            } else stringResource(R.string.manual_alert_title),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                        if (profilePreferences != null && onOpenAlertPreferences != null) {
                            IconButton(
                                onClick = onOpenAlertPreferences,
                                modifier = Modifier.size(48.dp).testTag("manual_alert_profiles"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.settings),
                                    contentDescription = stringResource(R.string.alerting_preferences),
                                    modifier = Modifier.size(24.dp),
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.route_back),
                        testTag = "manual_alert_back",
                        onClick = onCancel,
                    )
                }
                val visibleBuiltIns = if (profilePreferences == null) builtInAlerts else {
                    visibleBuiltInAlerts(builtInAlerts, profilePreferences.selectedCodes)
                }
                val isFire = profilePreferences?.profile == ManualAlertProfile.FIRE
                val rows = if (isFire && profilePreferences != null) {
                    firePresetRows(builtInAlerts, savedAlerts, profilePreferences.selectedCodes)
                } else sortedPresetRows(visibleBuiltIns, savedAlerts)
                rows.forEach { entry ->
                    val alert = entry.text
                    item(key = entry.key) {
                        ManualAlertActionRow(
                            text = alert,
                            testTag = if (entry.custom) "manual_alert_saved_${savedAlerts.indexOf(alert)}"
                                else if (isFire && ManualAlertTypes.fireOptions.any { it.displayName == alert })
                                    "manual_alert_fire_$alert"
                                else "manual_alert_builtin_${builtInAlerts.indexOf(alert)}",
                            onClick = { onAlertSelected(alert) },
                            onDelete = if (entry.custom) ({
                                alertToDelete = alert
                                mode = ManualAlertScreenMode.DELETE
                            }) else null,
                            allowLongLabel = entry.custom,
                            allowWrap = (!entry.custom && alert == "Visual CBRN Exposure") || (isFire && ' ' in alert),
                        )
                    }
                }
                if (rows.isEmpty()) {
                    item { Text(stringResource(R.string.manual_alert_empty), textAlign = TextAlign.Center) }
                }
                item {
                    ManualAlertActionRow(
                        text = "+",
                        testTag = "manual_alert_add",
                        contentDescription = stringResource(R.string.manual_alert_add_hint),
                        onClick = {
                            showSaveError = false
                            mode = ManualAlertScreenMode.ADD
                        },
                    )
                }
            }

            ManualAlertScreenMode.PROFILES -> {
                item { Text(stringResource(R.string.manual_alert_profiles), textAlign = TextAlign.Center) }
                ManualAlertProfile.entries.forEach { profile ->
                    item {
                        val name = stringResource(if (profile == ManualAlertProfile.GENERAL) R.string.manual_alert_profile_general else R.string.manual_alert_profile_fire)
                        ManualAlertActionRow(
                            text = if (profile == profilePreferences?.profile) stringResource(R.string.manual_alert_profile_selected, name) else name,
                            allowWrap = true,
                            onClick = {
                                if (profile == ManualAlertProfile.FIRE && profilePreferences?.fireCodes == null) {
                                    editingProfile = profile
                                    draftCodes = profile.defaultOptions.map { it.shortCode }
                                    mode = ManualAlertScreenMode.EDIT_PROFILE
                                } else {
                                    saveProfile { onSelectProfile(profile) }
                                }
                            },
                        )
                    }
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.manual_alert_edit_presets),
                        allowWrap = true,
                        onClick = {
                            editingProfile = profilePreferences?.profile ?: ManualAlertProfile.GENERAL
                            draftCodes = profilePreferences?.selectedCodes.orEmpty().toList()
                            mode = ManualAlertScreenMode.EDIT_PROFILE
                        },
                    )
                }
                item {
                    if (showProfileError) Text(stringResource(R.string.manual_alert_profile_error), textAlign = TextAlign.Center)
                }
                item {
                    ManualAlertActionRow(text = stringResource(R.string.route_back), onClick = {
                        if (profilesOnly) onCancel() else mode = ManualAlertScreenMode.LIST
                    })
                }
            }

            ManualAlertScreenMode.EDIT_PROFILE -> {
                item {
                    val name = stringResource(if (editingProfile == ManualAlertProfile.GENERAL) R.string.manual_alert_profile_general else R.string.manual_alert_profile_fire)
                    Text(stringResource(R.string.manual_alert_choose_presets, name), textAlign = TextAlign.Center)
                }
                editingProfile.editableOptions.forEach { option ->
                    item(key = option.shortCode) {
                        val enabled = option.shortCode in draftCodes
                        ManualAlertActionRow(
                            text = stringResource(if (enabled) R.string.manual_alert_preset_on else R.string.manual_alert_preset_off, option.displayName),
                            allowWrap = true,
                            onClick = {
                                draftCodes = if (enabled) draftCodes - option.shortCode else draftCodes + option.shortCode
                            },
                        )
                    }
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.manual_alert_reset_presets),
                        allowWrap = true,
                        onClick = {
                            draftCodes = editingProfile.defaultOptions.map { it.shortCode }
                        },
                    )
                }
                item {
                    if (showProfileError) Text(stringResource(R.string.manual_alert_profile_error), textAlign = TextAlign.Center)
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.manual_alert_save_profile),
                        onClick = { saveProfile { onSaveProfile(editingProfile, draftCodes.toSet()) } },
                    )
                }
                item {
                    ManualAlertActionRow(text = stringResource(R.string.route_back), onClick = { mode = ManualAlertScreenMode.PROFILES })
                }
            }

            ManualAlertScreenMode.ADD -> {
                item {
                    Text(
                        text = "Add Custom Alert",
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    )
                }
                item {
                    PreviewHardwareKeyboardEditor {
                        TextField(
                            value = draft,
                            onValueChange = {
                                draft = it
                                showSaveError = false
                            },
                            placeholder = { Text(stringResource(R.string.manual_alert_add_hint), maxLines = 1) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                                .testTag("manual_alert_draft")
                                .semantics {
                                    if (showSaveError) error(validationError)
                                },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions.Default,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.DarkGray,
                                unfocusedContainerColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                            ),
                        )
                    }
                }
                if (showSaveError) {
                    item {
                        Text(
                            text = validationError,
                            color = Color.Red,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                item {
                    ManualAlertActionRow(text = "Save alert", testTag = "manual_alert_save", onClick = submitAlert)
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.route_back),
                        testTag = "manual_alert_add_cancel",
                        onClick = { mode = ManualAlertScreenMode.LIST },
                    )
                }
            }

            ManualAlertScreenMode.DELETE -> {
                item {
                    Text(
                        text = "Delete saved alert?",
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
                item {
                    Text(
                        text = alertToDelete,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
                item {
                    ManualAlertActionRow(
                        text = "Delete",
                        testTag = "manual_alert_delete_confirm",
                        onClick = {
                            scope.launch {
                                onDeleteAlert(alertToDelete)
                                alertToDelete = ""
                                mode = ManualAlertScreenMode.LIST
                            }
                        },
                    )
                }
                item {
                    ManualAlertActionRow(
                        text = stringResource(R.string.route_back),
                        testTag = "manual_alert_delete_cancel",
                        onClick = {
                            alertToDelete = ""
                            mode = ManualAlertScreenMode.LIST
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ManualAlertActionRow(
    text: String,
    onClick: () -> Unit,
    contentDescription: String? = null,
    onDelete: (() -> Unit)? = null,
    allowLongLabel: Boolean = false,
    allowWrap: Boolean = false,
    testTag: String? = null,
) {
    val rowContentDescription = contentDescription
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.DarkGray)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(
            modifier = Modifier.weight(1f)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .semantics { rowContentDescription?.let { this.contentDescription = it } }
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            val density = LocalDensity.current
            val availableWidthPx = with(density) { maxWidth.roundToPx() }
            val fontSize = remember(text, availableWidthPx, density) {
                chooseAlertFontSize(text, availableWidthPx) { candidate ->
                    measurer.measure(
                        text = text,
                        style = TextStyle(fontSize = candidate.sp, fontWeight = FontWeight.SemiBold),
                        constraints = Constraints(maxWidth = availableWidthPx),
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
                }
            }
            Text(
                text = text,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = (if (allowWrap) 14 else fontSize).sp,
                maxLines = if (allowWrap) 2 else 1,
                softWrap = allowWrap,
                overflow = if (allowLongLabel || allowWrap) TextOverflow.Ellipsis else TextOverflow.Clip,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)
                .then(if (testTag != null) Modifier.testTag("${testTag}_delete") else Modifier)) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.preset_delete, text),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

internal fun chooseAlertFontSize(
    text: String,
    availableWidthPx: Int,
    measureText: (fontSizeSp: Int) -> Int,
): Int {
    for (fontSize in 16 downTo 8) {
        if (measureText(fontSize) <= availableWidthPx) return fontSize
    }
    return 8
}

@Preview(widthDp = 192, heightDp = 192, fontScale = 1.3f, showBackground = true)
@Composable
private fun ManualAlertList192Preview() {
    WearTAKCIVTheme {
        ManualAlertListScreen(
            builtInAlerts = ManualAlertTypes.options.map { it.displayName },
            savedAlerts = listOf("Check north perimeter"),
            onAlertSelected = {},
            onAddAlert = { true },
            onDeleteAlert = {},
            onCancel = {},
        )
    }
}

@Preview(widthDp = 227, heightDp = 227, fontScale = 1.3f, showBackground = true)
@Composable
private fun ManualAlertList227Preview() {
    WearTAKCIVTheme {
        ManualAlertListScreen(
            builtInAlerts = ManualAlertTypes.options.map { it.displayName },
            savedAlerts = listOf("Check north perimeter"),
            onAlertSelected = {},
            onAddAlert = { true },
            onDeleteAlert = {},
            onCancel = {},
        )
    }
}