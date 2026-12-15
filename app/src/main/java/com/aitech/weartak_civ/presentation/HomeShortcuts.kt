/*
 * Copyright (C) 2026, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.aitech.weartak_civ.presentation

import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import androidx.core.graphics.drawable.toBitmap
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.Utils
import com.aitech.weartak_civ.data.TopDisplayMetric
import com.aitech.weartak_civ.integration.plugin.PluginActivityLauncher
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.integration.plugin.PluginViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal sealed interface HomeShortcut {
    val key: String

    data class BuiltIn(
        override val key: String,
        @StringRes val title: Int,
        @DrawableRes val icon: Int,
    ) : HomeShortcut

    data class InstalledPlugin(val plugin: PluginUI) : HomeShortcut {
        override val key = "$PLUGIN_SHORTCUT_PREFIX${plugin.packageName}"
        val title: String get() = PluginMenuEntry.Installed(plugin).title
    }

    companion object {
        val MAP = BuiltIn("map", R.string.home_open_map, R.drawable.maps)
        val CHAT = BuiltIn("chat", R.string.chat, R.drawable.chat_nomessage)
        val ALERTS = BuiltIn("alerts", R.string.home_shortcut_manual_alert, R.drawable.tak_alert_icon)
        val PLUGINS = BuiltIn("plugins", R.string.plugins, R.drawable.ic_market_download)
        val SETTINGS = BuiltIn("settings", R.string.home_shortcut_settings, R.drawable.settings)
        val MARKER = BuiltIn("marker", R.string.home_shortcut_marker, R.drawable.markerdrop)
        val BLOODHOUND = BuiltIn("bloodhound", R.string.home_shortcut_bloodhound, R.drawable.bloodhound)
        val STATUS = BuiltIn("status", R.string.home_shortcut_status, R.drawable.info_outline)
        val INDICATORS = BuiltIn("indicators", R.string.home_shortcut_indicators, R.drawable.battery_full)
        val CALLSIGN = BuiltIn("callsign", R.string.callsign, R.drawable.settings)
        val TIME_LOCAL = BuiltIn("time-local", R.string.home_shortcut_time_local, R.drawable.ic_time_local)
        val TIME_UTC = BuiltIn("time-utc", R.string.home_shortcut_time_utc, R.drawable.ic_time_utc)

        val entries = listOf(
            MAP, CHAT, ALERTS, PLUGINS, SETTINGS, MARKER, BLOODHOUND, STATUS, INDICATORS, CALLSIGN, TIME_LOCAL, TIME_UTC,
        )

        fun options(plugins: List<PluginUI>): List<HomeShortcut> =
            entries + plugins.filter {
                it.packageName.isNotBlank() && it.loadingStatus != PluginLoadingStatus.NOT_INSTALLED
            }.map(::InstalledPlugin)

        fun fromKey(key: String?, plugins: List<PluginUI> = emptyList()): HomeShortcut? {
            if (key == "sos") return ALERTS
            entries.firstOrNull { it.key == key }?.let { return it }
            val packageName = key?.takeIf { it.startsWith(PLUGIN_SHORTCUT_PREFIX) }
                ?.removePrefix(PLUGIN_SHORTCUT_PREFIX)
            return packageName?.let { installed ->
                plugins.firstOrNull { it.packageName == installed }?.let(::InstalledPlugin)
            }
        }
    }
}

internal const val INITIAL_HOME_SHORTCUT_COUNT = 1
private const val PLUGIN_SHORTCUT_PREFIX = "installed-plugin:"
internal const val HOME_SHORTCUT_PREFERENCES = "home_shortcuts"
private const val HOME_SHORTCUT_SLOT_COUNT = "slot_count"
private const val HOME_SHORTCUT_SLOT_LAYOUT = "slot_layout"
private fun shortcutKey(index: Int) = "slot_$index"

internal enum class HomeLayout(val key: String) {
    QUADRANTS("quadrants"),
    CLASSIC("classic");

    companion object {
        fun fromKey(key: String?): HomeLayout = entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

internal class HomeShortcutPreferences(private val preferences: SharedPreferences) {
    fun slotCount(): Int = preferences.getInt(HOME_SHORTCUT_SLOT_COUNT, INITIAL_HOME_SHORTCUT_COUNT)
        .coerceAtLeast(INITIAL_HOME_SHORTCUT_COUNT)

    fun readSlots(plugins: List<PluginUI> = emptyList()): List<HomeShortcut?> =
        List(slotCount()) {
            HomeShortcut.fromKey(preferences.getString(shortcutKey(it), null), plugins)
        }

    fun save(index: Int, shortcut: HomeShortcut?): Boolean {
        require(index in 0 until slotCount())
        if (shortcut != null && (0 until slotCount()).any { otherIndex ->
                otherIndex != index && preferences.getString(shortcutKey(otherIndex), null)
                    .let { it == shortcut.key || (shortcut == HomeShortcut.ALERTS && it == "sos") }
            }
        ) return false
        preferences.edit().putString(shortcutKey(index), shortcut?.key).apply()
        return true
    }

    fun alphabetize(context: Context, plugins: List<PluginUI>, devGrid: Boolean) {
        val positions = slotLayout(devGrid).readingOrder()
        val raw = positions.map { preferences.getString(shortcutKey(it), null) }
        val eligible = positions.indices.filter { raw[it] == null || HomeShortcut.fromKey(raw[it], plugins) != null }
        val collator = Collator.getInstance(context.resources.configuration.locales[0])
        val sorted = eligible.mapNotNull { raw[it] }.sortedWith { first, second ->
            collator.compare(
                homeShortcutTitle(context, requireNotNull(HomeShortcut.fromKey(first, plugins))),
                homeShortcutTitle(context, requireNotNull(HomeShortcut.fromKey(second, plugins))),
            )
        }
        val editor = preferences.edit()
        eligible.forEachIndexed { index, position ->
            val key = shortcutKey(positions[position])
            if (index < sorted.size) editor.putString(key, sorted[index]) else editor.remove(key)
        }
        editor.apply()
    }

    fun slotLayout(devGrid: Boolean): SlotLayout {
        val count = slotCount()
        val saved = preferences.getString(HOME_SHORTCUT_SLOT_LAYOUT, null)
        return slotLayout(saved, count, devGrid)
    }

    private fun slotLayout(saved: String?, count: Int, devGrid: Boolean, logDetails: Boolean = true): SlotLayout {
        if (saved != null) {
            try {
                return parseSlotLayout(saved, count)
            } catch (error: org.json.JSONException) {
                if (logDetails) Log.e("HomeShortcuts", "Invalid saved slot layout; using legacy layout", error)
                else Log.e("HomeShortcuts", "Invalid saved slot layout; using legacy layout")
            } catch (error: IllegalArgumentException) {
                if (logDetails) Log.e("HomeShortcuts", "Invalid saved slot layout; using legacy layout", error)
                else Log.e("HomeShortcuts", "Invalid saved slot layout; using legacy layout")
            }
        }
        val columns = when {
            count == 1 -> 1
            devGrid -> kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt()
            else -> 2
        }
        return legacySlotLayout(count, columns)
    }

    fun addSlot(index: Int, direction: SlotDirection, devGrid: Boolean): Int {
        val currentCount = slotCount()
        require(index in 0 until currentCount)
        val newCount = currentCount + 1
        preferences.edit().putInt(HOME_SHORTCUT_SLOT_COUNT, newCount)
            .putString(HOME_SHORTCUT_SLOT_LAYOUT, slotLayout(devGrid).split(index, direction, currentCount).serialize())
            .apply()
        return newCount
    }

    fun removeSlot(index: Int, devGrid: Boolean): Int {
        val currentCount = slotCount()
        require(index in 0 until currentCount)
        if (currentCount == INITIAL_HOME_SHORTCUT_COUNT) return currentCount

        val newLayout = requireNotNull(slotLayout(devGrid).remove(index))
        val editor = preferences.edit()
        for (destination in index until currentCount - 1) {
            val sourceKey = shortcutKey(destination + 1)
            val destinationKey = shortcutKey(destination)
            if (preferences.contains(sourceKey)) {
                editor.putString(destinationKey, preferences.getString(sourceKey, null))
            } else {
                editor.remove(destinationKey)
            }
        }
        editor.remove(shortcutKey(currentCount - 1))
            .putInt(HOME_SHORTCUT_SLOT_COUNT, currentCount - 1)
            .putString(HOME_SHORTCUT_SLOT_LAYOUT, newLayout.serialize())
            .apply()
        return currentCount - 1
    }

    fun layout(): HomeLayout = HomeLayout.fromKey(preferences.getString("layout", null))
    fun saveLayout(layout: HomeLayout) = preferences.edit().putString("layout", layout.key).apply()

    fun exportGrid(devGrid: Boolean): ByteArray {
        val snapshot = preferences.all
        val count = ((snapshot[HOME_SHORTCUT_SLOT_COUNT] as Int?) ?: INITIAL_HOME_SHORTCUT_COUNT)
            .coerceAtLeast(INITIAL_HOME_SHORTCUT_COUNT)
        require(count <= HomeGridTransfer.MAX_SLOTS)
        val layout = HomeLayout.fromKey(snapshot["layout"] as String?)
        val slotLayout = slotLayout(snapshot[HOME_SHORTCUT_SLOT_LAYOUT] as String?, count, devGrid, logDetails = false)
        val slots = List(count) { snapshot[shortcutKey(it)] as String? }
        return HomeGridTransfer.encode(layout, slotLayout, slots).toByteArray(Charsets.UTF_8)
    }

    fun importGrid(grid: HomeGridTransfer.Grid) {
        HomeGridTransfer.encode(grid.layout, grid.slotLayout, grid.slots)
        val editor = preferences.edit()
        preferences.all.keys.filter { it.matches(Regex("slot_[0-9]+")) }.forEach(editor::remove)
        editor.putInt(HOME_SHORTCUT_SLOT_COUNT, grid.slots.size)
            .putString("layout", grid.layout.key)
            .putString(HOME_SHORTCUT_SLOT_LAYOUT, grid.slotLayout.serialize())
        grid.slots.forEachIndexed { index, value ->
            if (value != null) editor.putString(shortcutKey(index), value)
        }
        check(editor.commit()) { "Unable to save home grid" }
    }

    fun importGridIfAvailable(grid: HomeGridTransfer.Grid, availablePackages: Set<String>): Int {
        val unresolved = HomeGridTransfer.unresolvedPlugins(grid, availablePackages)
        if (unresolved == 0) importGrid(grid)
        return unresolved
    }
}

@Composable
internal fun rememberHomeLayout(): Pair<HomeLayout, (HomeLayout) -> Unit> {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) {
        context.getSharedPreferences(HOME_SHORTCUT_PREFERENCES, Context.MODE_PRIVATE)
    }
    val store = remember(preferences) { HomeShortcutPreferences(preferences) }
    var layout by remember(store) { mutableStateOf(store.layout()) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> layout = store.layout() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return layout to store::saveLayout
}

@Composable
internal fun HomeShortcutLayoutToggle() {
    val (layout, setLayout) = rememberHomeLayout()
    WearTAKToggleChip(
        checkedLive = layout == HomeLayout.QUADRANTS,
        onCheckedChange = { enabled ->
            setLayout(if (enabled) HomeLayout.QUADRANTS else HomeLayout.CLASSIC)
        },
        title = stringResource(R.string.home_layout),
        description = stringResource(
            if (layout == HomeLayout.QUADRANTS) R.string.home_layout_grid else R.string.home_layout_dashboard
        ),
        testTag = "settings_shortcut_grid",
    )
}

private data class HomeShortcutActions(
    val setSlot: (Int, HomeShortcut?) -> Boolean,
    val addSlot: (Int, SlotDirection) -> Unit,
    val removeSlot: (Int) -> Unit,
    val alphabetize: () -> Unit,
)

@Composable
private fun rememberHomeShortcuts(
    plugins: List<PluginUI>,
    devGrid: Boolean,
): Triple<List<HomeShortcut?>, SlotLayout, HomeShortcutActions> {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) {
        context.getSharedPreferences(HOME_SHORTCUT_PREFERENCES, Context.MODE_PRIVATE)
    }
    val store = remember(preferences) { HomeShortcutPreferences(preferences) }
    var slots by remember(store, plugins) { mutableStateOf(store.readSlots(plugins)) }
    var slotLayout by remember(store, devGrid) { mutableStateOf(store.slotLayout(devGrid)) }
    DisposableEffect(preferences, plugins, devGrid) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            slots = store.readSlots(plugins)
            slotLayout = store.slotLayout(devGrid)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return Triple(slots, slotLayout, HomeShortcutActions(
        setSlot = store::save,
        addSlot = { index, direction -> store.addSlot(index, direction, devGrid); Unit },
        removeSlot = { index -> store.removeSlot(index, devGrid); Unit },
        alphabetize = { store.alphabetize(context, plugins, devGrid) },
    ))
}

@Composable
private fun HomeShortcutPicker(
    choices: List<HomeShortcut>,
    slots: List<HomeShortcut?>,
    slotLayout: SlotLayout,
    selected: HomeShortcut?,
    assignedElsewhere: Set<String>,
    onSelect: (HomeShortcut?) -> Unit,
    onAddRight: () -> Unit,
    onAddBelow: () -> Unit,
    canRemoveSlot: Boolean,
    onRemoveSlot: () -> Unit,
    onAlphabetize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales.toLanguageTags()
    val orderedChoices = remember(choices, locale) { sortHomeShortcuts(context, choices) }
    val canAlphabetize = remember(slots, slotLayout, locale) {
        val assigned = slotLayout.readingOrder().mapNotNull { slots[it] }
        assigned != sortHomeShortcuts(context, assigned)
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 24.dp)
                .testTag("home-shortcut-picker"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Text(stringResource(R.string.home_shortcut_edit), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    textAlign = TextAlign.Center)
            }
            item {
                Chip(
                    onClick = { adding = !adding },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    label = { Text(stringResource(R.string.home_shortcut_add_button)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (adding) {
                item {
                    Chip(onClick = onAddRight, label = { Text(stringResource(R.string.home_shortcut_add_right)) },
                        modifier = Modifier.fillMaxWidth())
                }
                item {
                    Chip(onClick = onAddBelow, label = { Text(stringResource(R.string.home_shortcut_add_below)) },
                        modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                Chip(
                    onClick = onAlphabetize,
                    enabled = canAlphabetize,
                    label = { Text(stringResource(R.string.home_shortcut_alphabetize)) },
                    modifier = Modifier.fillMaxWidth().testTag("home-shortcut-alphabetize"),
                )
            }
            item {
                Chip(
                    onClick = onRemoveSlot,
                    enabled = canRemoveSlot,
                    label = { Text(stringResource(R.string.home_shortcut_remove_slot)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Chip(onClick = { onSelect(null) }, label = { Text(stringResource(R.string.home_shortcut_unassigned)) },
                    modifier = Modifier.fillMaxWidth())
            }
            items(orderedChoices, key = { it.key }) { shortcut ->
                val alreadyAssigned = shortcut.key in assignedElsewhere
                val isSelected = shortcut.key == selected?.key
                val unavailable = alreadyAssigned || isSelected
                Chip(onClick = { if (!unavailable) onSelect(shortcut) },
                    enabled = !unavailable,
                    icon = { HomeShortcutIcon(shortcut, Modifier.size(24.dp)) },
                    label = { Text(homeShortcutTitle(shortcut)) },
                    secondaryLabel = when {
                        alreadyAssigned -> ({ Text(stringResource(R.string.home_shortcut_in_use)) })
                        isSelected -> ({ Text(stringResource(R.string.home_shortcut_selected)) })
                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth()
                        .alpha(if (unavailable) 0.45f else 1f)
                        .testTag("home-shortcut-option-${shortcut.key}"))
            }
        }
    }
}

internal fun openHomeShortcut(context: Context, shortcut: HomeShortcut) {
    val builtIn = shortcut as? HomeShortcut.BuiltIn ?: return
    val intent = when (builtIn.key) {
        HomeShortcut.MAP.key -> Intent(context, MapActivity::class.java)
        HomeShortcut.CHAT.key -> Intent(context, ChatActivity::class.java)
        HomeShortcut.ALERTS.key -> Intent(context, SosActivity::class.java)
        HomeShortcut.MARKER.key -> Intent(context, MarkerActivity::class.java)
        HomeShortcut.BLOODHOUND.key -> Intent(context, BloodhoundActivity::class.java)
        HomeShortcut.SETTINGS.key -> Intent(context, WearTAKSettingsActivity::class.java)
        HomeShortcut.CALLSIGN.key -> Intent(context, WearTAKSettingsActivity::class.java)
        HomeShortcut.PLUGINS.key -> settingsShortcutIntent(context, "plugins")
        HomeShortcut.STATUS.key -> error("Status is rendered on the home screen")
        HomeShortcut.INDICATORS.key -> error("Indicators are rendered on the home screen")
        HomeShortcut.TIME_LOCAL.key, HomeShortcut.TIME_UTC.key ->
            error("Time is rendered on the home screen")
        else -> error("Unsupported home shortcut: ${builtIn.key}")
    }
    context.startActivity(intent)
}

internal suspend fun openInstalledHomeShortcut(
    context: Context,
    plugin: PluginUI,
    pluginViewModel: PluginViewModel,
) {
    when {
        pluginViewModel.supportsHostedMainUi(plugin.pluginId) ->
            context.startActivity(settingsShortcutIntent(context, hostedPluginMainUiRoute(plugin.pluginId)))
        !PluginActivityLauncher.launch(context, plugin.packageName) ->
            Toast.makeText(context, R.string.home_shortcut_plugin_launch_unavailable, Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun homeShortcutTitle(shortcut: HomeShortcut): String =
    homeShortcutTitle(LocalContext.current, shortcut)

private fun homeShortcutTitle(context: Context, shortcut: HomeShortcut): String = when (shortcut) {
    is HomeShortcut.BuiltIn -> context.getString(
        if (shortcut == HomeShortcut.BLOODHOUND) R.string.compass else shortcut.title,
    )
    is HomeShortcut.InstalledPlugin -> shortcut.title
}

internal fun sortHomeShortcuts(context: Context, choices: List<HomeShortcut>): List<HomeShortcut> {
    val collator = Collator.getInstance(context.resources.configuration.locales[0])
    return choices.sortedWith { first, second ->
        collator.compare(homeShortcutTitle(context, first), homeShortcutTitle(context, second))
    }
}

@Composable
private fun HomeShortcutIcon(shortcut: HomeShortcut, modifier: Modifier, hasUnreadMessages: Boolean = false) {
    val pluginIcon = (shortcut as? HomeShortcut.InstalledPlugin)?.plugin?.icon
    if (pluginIcon != null) {
        val painter = remember(pluginIcon) {
            BitmapPainter(pluginIcon.toBitmap(64, 64).asImageBitmap())
        }
        Image(painter = painter, contentDescription = null, modifier = modifier)
    } else {
        Icon(
            painterResource(homeShortcutIconResource(shortcut, hasUnreadMessages)),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = modifier,
        )
    }
}

internal fun homeShortcutIconResource(shortcut: HomeShortcut, hasUnreadMessages: Boolean): Int =
    when (shortcut) {
        is HomeShortcut.InstalledPlugin -> R.drawable.ic_market_download
        is HomeShortcut.BuiltIn -> when (shortcut.key) {
            HomeShortcut.MAP.key -> R.drawable.maps
            HomeShortcut.CHAT.key -> if (hasUnreadMessages) R.drawable.chat_newmessage else R.drawable.chat_nomessage
            HomeShortcut.ALERTS.key -> R.drawable.tak_alert_icon
            HomeShortcut.PLUGINS.key -> R.drawable.ic_market_download
            HomeShortcut.SETTINGS.key -> R.drawable.settings
            HomeShortcut.MARKER.key -> R.drawable.markerdrop
            HomeShortcut.BLOODHOUND.key -> R.drawable.bloodhound
            HomeShortcut.STATUS.key -> R.drawable.info_outline
            HomeShortcut.INDICATORS.key -> R.drawable.battery_full
            HomeShortcut.CALLSIGN.key -> R.drawable.settings
            HomeShortcut.TIME_LOCAL.key -> R.drawable.ic_time_local
            HomeShortcut.TIME_UTC.key -> R.drawable.ic_time_utc
            else -> error("Unsupported home shortcut icon: ${shortcut.key}")
        }
    }

private val HOME_SHORTCUT_TIME_FORMAT = DateTimeFormatter.ofPattern("HHmm", Locale.ROOT)
private val HOME_SHORTCUT_ZONE_FORMAT = DateTimeFormatter.ofPattern("z", Locale.US)

internal fun formatHomeShortcutTime(instant: Instant, zoneId: ZoneId): String {
    val suffix = if (zoneId.normalized() == ZoneOffset.UTC) {
        "Z"
    } else {
        val canonicalZoneId = android.icu.util.TimeZone.getCanonicalID(zoneId.id) ?: zoneId.id
        TimeZoneNames.getInstance(ULocale.US).getDisplayName(
            canonicalZoneId, TimeZoneNames.NameType.SHORT_GENERIC, instant.toEpochMilli(),
        ) ?: HOME_SHORTCUT_ZONE_FORMAT.withZone(zoneId).format(instant).let { name ->
            if (name.startsWith("GMT+") || name.startsWith("GMT-") ||
                name.startsWith("UTC+") || name.startsWith("UTC-") ||
                name.startsWith("+") || name.startsWith("-")
            ) instant.atZone(zoneId).offset.id.replace(":", "") else name
        }
    }
    return HOME_SHORTCUT_TIME_FORMAT.withZone(zoneId).format(instant) + suffix
}

@Composable
private fun rememberHomeShortcutInstant(enabled: Boolean): Instant {
    var instant by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            val nowMillis = System.currentTimeMillis()
            instant = Instant.ofEpochMilli(nowMillis)
            val nextMinuteMillis = (nowMillis / 60_000L + 1) * 60_000L
            delay((nextMinuteMillis - nowMillis).coerceAtLeast(1L))
        }
    }
    return instant
}

@Composable
private fun SlotLayoutContent(
    layout: SlotLayout,
    modifier: Modifier,
    height: Dp,
    content: @Composable (Int) -> Unit,
) {
    when (layout) {
        is SlotLayout.Slot -> Box(modifier) { content(layout.index) }
        is SlotLayout.Split -> if (layout.direction == SlotDirection.RIGHT) {
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SlotLayoutContent(layout.first, Modifier.weight(layout.firstFraction).fillMaxSize(), height, content)
                SlotLayoutContent(layout.second, Modifier.weight(1f - layout.firstFraction).fillMaxSize(), height, content)
            }
        } else {
            val availableHeight = height - 4.dp
            val firstUnits = layout.first.rowUnits()
            val secondUnits = layout.second.rowUnits()
            val totalUnits = firstUnits + secondUnits
            val rowHeight = (height - 4.dp * (totalUnits - 1)) / totalUnits.toFloat()
            val firstHeight = (rowHeight * firstUnits + 4.dp * (firstUnits - 1)).coerceIn(
                layout.first.minimumHeight().dp,
                availableHeight - layout.second.minimumHeight().dp,
            )
            Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SlotLayoutContent(layout.first, Modifier.height(firstHeight).fillMaxWidth(), firstHeight, content)
                val secondHeight = availableHeight - firstHeight
                SlotLayoutContent(layout.second, Modifier.height(secondHeight).fillMaxWidth(), secondHeight, content)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeShortcutGrid(
    warnings: List<HomeStatusWarning>,
    onReviewWarnings: () -> Unit,
    metricTitle: String,
    metricValue: String,
    onStatusClick: () -> Unit,
    hasUnreadMessages: Boolean,
    isAlerting: Boolean,
    hasUnreadBloodhounds: Boolean,
    installedPlugins: List<PluginUI> = emptyList(),
    onOpenPlugin: ((PluginUI) -> Unit)? = null,
    devStatusBar: (@Composable BoxScope.() -> Unit)? = null,
    callsign: String = "",
    activeBloodhound: Utils.BloodhoundItem? = null,
    northBearing: Double? = null,
    @DrawableRes metricIcon: Int = R.drawable.exertion,
    metric: TopDisplayMetric? = null,
) {
    val context = LocalContext.current
    val (slots, slotLayout, actions) = rememberHomeShortcuts(installedPlugins, devStatusBar != null)
    val choices = remember(installedPlugins) { HomeShortcut.options(installedPlugins) }
    val hasTimeShortcut = slots.any { it == HomeShortcut.TIME_LOCAL || it == HomeShortcut.TIME_UTC }
    val currentInstant = rememberHomeShortcutInstant(hasTimeShortcut)
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val editHint = stringResource(R.string.home_shortcut_edit_hint)
    BoxWithConstraints(Modifier.fillMaxSize().clip(CircleShape)) {
        val outerPadding = minOf(maxWidth, maxHeight) * 0.08f
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val verticalPadding = outerPadding
                val gridHeight = maxOf(
                    maxHeight - verticalPadding * 2,
                    slotLayout.minimumHeight().dp,
                )
                val viewportWidth = maxWidth - outerPadding * 2
                val maxColumns = slotLayout.maxColumns()
                val columnWidth = ((viewportWidth - 8.dp) / 3f).coerceAtLeast(0.dp)
                val gridWidth = maxOf(
                    viewportWidth,
                    columnWidth * maxColumns.toFloat() + 4.dp * (maxColumns - 1).toFloat(),
                    slotLayout.minimumWidth().dp,
                )
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = outerPadding, vertical = verticalPadding),
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .testTag("home-shortcut-grid-scroll"),
                    ) {
                        SlotLayoutContent(
                            slotLayout,
                            Modifier.width(gridWidth).height(gridHeight),
                            gridHeight,
                        ) { index ->
                                BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val compactCells = maxHeight < 60.dp || maxWidth < 60.dp
                                    val detailIconSize = if (compactCells) 16.dp else 22.dp
                                    val iconSize = if (devStatusBar != null) {
                                        (minOf(maxWidth, maxHeight) - 8.dp).coerceAtLeast(0.dp) * 0.9f
                                    } else detailIconSize
                                    val labelSize = if (compactCells) 10.sp else 13.sp
                                    val shortcut = slots[index]
                                    val label = shortcut?.let { homeShortcutTitle(it) }
                                        ?: stringResource(R.string.home_shortcut_add_slot)
                                    val warning = if (shortcut == HomeShortcut.STATUS) {
                                        warnings.firstOrNull { it.chipState == Utils.AlertChipState.Emergency }
                                            ?: warnings.firstOrNull { it.chipState == Utils.AlertChipState.Warning }
                                    } else null
                                    Box(
                                        modifier = Modifier.fillMaxSize()
                                            .testTag("home-shortcut-$index")
                                            .then(if (devStatusBar != null || shortcut == HomeShortcut.STATUS) Modifier.semantics {
                                                contentDescription = if (shortcut == HomeShortcut.STATUS)
                                                    "$metricTitle: $metricValue" else label
                                            } else Modifier)
                                            .background(Color.DarkGray, RoundedCornerShape(18.dp))
                                            .then(if (warning != null) {
                                                Modifier.border(2.dp, alertChipColors(warning.chipState), RoundedCornerShape(18.dp))
                                                    .semantics { stateDescription = warning.label }
                                            } else Modifier)
                                            .combinedClickable(
                                                role = Role.Button,
                                                onClickLabel = label,
                                                onLongClickLabel = editHint,
                                                onLongClick = { editing = index },
                                                onClick = {
                                                    when (shortcut) {
                                                        null -> editing = index
                                                        HomeShortcut.STATUS -> if (warnings.isNotEmpty()) {
                                                            onReviewWarnings()
                                                        } else {
                                                            onStatusClick()
                                                        }
                                                        HomeShortcut.INDICATORS -> Unit
                                                        HomeShortcut.TIME_LOCAL, HomeShortcut.TIME_UTC -> Unit
                                                        is HomeShortcut.InstalledPlugin -> {
                                                            if (onOpenPlugin != null) onOpenPlugin(shortcut.plugin)
                                                            else if (!PluginActivityLauncher.launch(
                                                                    context,
                                                                    shortcut.plugin.packageName,
                                                                )
                                                            ) {
                                                                Toast.makeText(
                                                                    context,
                                                                    R.string.home_shortcut_plugin_launch_unavailable,
                                                                    Toast.LENGTH_SHORT,
                                                                ).show()
                                                            }
                                                        }
                                                        else -> openHomeShortcut(context, shortcut)
                                                    }
                                                },
                                            )
                                            .padding(4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        when (shortcut) {
                                            null -> Icon(
                                                Icons.Default.Add, contentDescription = label, tint = Color.White,
                                                modifier = Modifier.size(iconSize).testTag("home-shortcut-add-icon-$index"),
                                            )
                                            HomeShortcut.INDICATORS -> if (devStatusBar != null) {
                                                Box(Modifier.fillMaxSize().testTag("home-shortcut-indicators"), content = devStatusBar)
                                            } else {
                                                HomeShortcutIcon(shortcut, Modifier.size(iconSize))
                                            }
                                            HomeShortcut.STATUS -> {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    if (metric !in setOf(
                                                            TopDisplayMetric.EXERTION,
                                                            TopDisplayMetric.HEART_RATE,
                                                            TopDisplayMetric.SKIN_TEMP,
                                                        )
                                                    ) {
                                                        Text(
                                                            metricTitle,
                                                            fontSize = if (compactCells) 9.sp else 11.sp,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.Center,
                                                    ) {
                                                        Icon(
                                                            painterResource(metricIcon),
                                                            contentDescription = null,
                                                            modifier = Modifier.size(if (compactCells) 14.dp else 19.dp)
                                                                .testTag("home-shortcut-metric-icon"),
                                                            tint = if (warning != null) alertChipColors(warning.chipState)
                                                                else Color.White,
                                                        )
                                                        FittedTopMetricText(
                                                            metricValue,
                                                            modifier = Modifier.weight(1f, fill = false),
                                                            style = androidx.compose.ui.text.TextStyle(
                                                                fontSize = if (compactCells) 12.sp else 16.sp,
                                                                color = Color.White,
                                                                textAlign = TextAlign.Center,
                                                            ),
                                                            minFontSize = 8.sp,
                                                        )
                                                    }
                                                }
                                            }
                                            HomeShortcut.CALLSIGN -> Text(
                                                text = callsign.ifBlank { stringResource(R.string.callsign_loading) },
                                                modifier = Modifier.testTag("home-shortcut-callsign"),
                                                fontSize = labelSize,
                                                textAlign = TextAlign.Center,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            HomeShortcut.TIME_LOCAL, HomeShortcut.TIME_UTC -> {
                                                val isUtc = shortcut == HomeShortcut.TIME_UTC
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(
                                                        text = formatHomeShortcutTime(
                                                            currentInstant,
                                                            if (isUtc) ZoneOffset.UTC else ZoneId.systemDefault(),
                                                        ),
                                                        modifier = Modifier.testTag(
                                                            "home-shortcut-${if (isUtc) "time-utc" else "time-local"}",
                                                        ),
                                                        fontSize = if (compactCells) 12.sp else 16.sp,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 1,
                                                    )
                                                    Text(
                                                        text = stringResource(
                                                            if (isUtc) R.string.home_shortcut_time_utc_short
                                                            else R.string.home_shortcut_time_local_short,
                                                        ),
                                                        fontSize = if (compactCells) 8.sp else labelSize,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            HomeShortcut.BLOODHOUND -> if (devStatusBar != null) {
                                                BloodhoundButton(
                                                    activeBloodhound, northBearing, hasUnreadBloodhounds, {},
                                                    modifier = Modifier.fillMaxSize().testTag("home-shortcut-compass"),
                                                    compact = true,
                                                    interactive = false,
                                                    compactIconSize = if (activeBloodhound != null)
                                                        minOf(iconSize, 24.dp) else iconSize,
                                                )
                                            } else {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    HomeShortcutIcon(
                                                        shortcut,
                                                        Modifier.size(iconSize).testTag("home-shortcut-icon-${shortcut.key}"),
                                                        hasUnreadMessages,
                                                    )
                                                    Text(
                                                        label, fontSize = labelSize, textAlign = TextAlign.Center,
                                                        maxLines = if (compactCells) 1 else 2, overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (hasUnreadBloodhounds) {
                                                        Text(
                                                            stringResource(R.string.home_unread_bloodhound),
                                                            fontSize = if (compactCells) 8.sp else 10.sp,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = if (compactCells) 1 else 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                HomeShortcutIcon(
                                                    shortcut,
                                                    Modifier.size(iconSize).testTag("home-shortcut-icon-${shortcut.key}"),
                                                    hasUnreadMessages,
                                                )
                                                if (devStatusBar == null) {
                                                    Text(
                                                        label,
                                                        fontSize = labelSize,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = if (compactCells) 1 else 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                val state = when {
                                                    shortcut == HomeShortcut.CHAT && hasUnreadMessages ->
                                                        stringResource(R.string.home_shortcut_unread)
                                                    shortcut == HomeShortcut.ALERTS && isAlerting ->
                                                        stringResource(R.string.sos_active)
                                                    shortcut == HomeShortcut.BLOODHOUND && hasUnreadBloodhounds ->
                                                        stringResource(R.string.home_unread_bloodhound)
                                                    else -> null
                                                }
                                                if (state != null && devStatusBar != null) {
                                                    Box(
                                                        Modifier.size(8.dp).background(Color.Red, CircleShape)
                                                            .semantics { contentDescription = state },
                                                    )
                                                } else if (state != null) {
                                                    Text(
                                                        state,
                                                        fontSize = if (compactCells) 8.sp else 10.sp,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = if (compactCells) 1 else 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
    editing?.let { index ->
        HomeShortcutPicker(
            choices = choices,
            slots = slots,
            slotLayout = slotLayout,
            selected = slots[index],
            assignedElsewhere = slots.mapIndexedNotNull { slotIndex, shortcut ->
                shortcut?.key?.takeIf { slotIndex != index }
            }.toSet(),
            onSelect = { selected ->
                if (actions.setSlot(index, selected)) editing = null
            },
            onAddRight = { actions.addSlot(index, SlotDirection.RIGHT); editing = null },
            onAddBelow = { actions.addSlot(index, SlotDirection.BELOW); editing = null },
            canRemoveSlot = slots.size > 1,
            onRemoveSlot = { actions.removeSlot(index); editing = null },
            onAlphabetize = { actions.alphabetize(); editing = null },
            onDismiss = { editing = null },
        )
    }
}
@Composable
internal fun HomeShortcutSettingsPage(navController: androidx.navigation.NavController, plugins: List<PluginUI>) {
    val (slots, slotLayout, actions) = rememberHomeShortcuts(plugins, true)
    val choices = remember(plugins) { HomeShortcut.options(plugins) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    WearTAKPageWithBackArrow(
        stringResource(R.string.home_shortcuts),
        columnContent = {
            items(slots.size) { index ->
                Chip(
                    onClick = { editing = index },
                    label = { Text(stringResource(R.string.home_shortcut_slot, index + 1)) },
                    secondaryLabel = {
                        Text(slots[index]?.let { homeShortcutTitle(it) }
                            ?: stringResource(R.string.home_shortcut_unassigned))
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

        },
        navController = navController,
    )
    editing?.let { index ->
        HomeShortcutPicker(
            choices = choices,
            slots = slots,
            slotLayout = slotLayout,
            selected = slots[index],
            assignedElsewhere = slots.mapIndexedNotNull { slotIndex, shortcut ->
                shortcut?.key?.takeIf { slotIndex != index }
            }.toSet(),
            onSelect = { selected ->
                if (actions.setSlot(index, selected)) editing = null
            },
            onAddRight = { actions.addSlot(index, SlotDirection.RIGHT); editing = null },
            onAddBelow = { actions.addSlot(index, SlotDirection.BELOW); editing = null },
            canRemoveSlot = slots.size > 1,
            onRemoveSlot = { actions.removeSlot(index); editing = null },
            onAlphabetize = { actions.alphabetize(); editing = null },
            onDismiss = { editing = null },
        )
    }
}
