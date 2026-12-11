package com.aitech.weartak_civ.presentation

import android.content.pm.PackageManager
import android.content.res.Resources
import android.util.Log
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.integration.plugin.HostedPluginMainUiCard
import com.aitech.weartak_civ.integration.plugin.MAP_PREVIEW_DESTINATION
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun HostedMapPreviewOverlay(
    pluginId: String,
    actions: List<HostedPluginMainUiCard>?,
    selecting: Boolean,
    onSelectDestination: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val status = when {
            actions == null -> R.string.plugin_map_preview_loading
            actions.isEmpty() -> R.string.plugin_map_preview_unavailable
            selecting -> R.string.plugin_map_preview_tap
            else -> null
        }
        if (status != null) {
            Text(
                text = stringResource(status),
                color = Color.White,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
                    .background(Color.Black).padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        val cards = actions.orEmpty()
        val radius = (minOf(maxWidth.value, maxHeight.value) / 2f - 18f).coerceAtLeast(0f)
        cards.forEachIndexed { index, card ->
            val angle = Math.toRadians(if (cards.size == 1) -90.0 else -145.0 + 110.0 * index / (cards.size - 1))
            val x = maxWidth / 2 + (radius * cos(angle).toFloat()).dp - 16.dp
            val y = maxHeight / 2 + (radius * sin(angle).toFloat()).dp - 16.dp
            val destination = card.action?.actionId == MAP_PREVIEW_DESTINATION
            val description = if (destination) {
                stringResource(R.string.plugin_map_preview_destination, card.title)
            } else {
                stringResource(R.string.plugin_map_preview_disabled, card.title)
            }
            val drawable = remember(pluginId, card.cardId) {
                try {
                    val resources = context.packageManager.getResourcesForApplication(pluginId)
                    val id = resources.getIdentifier("weartak_map_preview_${card.cardId}", "drawable", pluginId)
                    if (id == 0) {
                        Log.w("HostedMapPreview", "Plugin preview icon not found")
                        null
                    } else resources.getDrawable(id, null)
                } catch (error: PackageManager.NameNotFoundException) {
                    Log.w("HostedMapPreview", "Plugin preview resources unavailable", error)
                    null
                } catch (error: Resources.NotFoundException) {
                    Log.w("HostedMapPreview", "Plugin preview icon unavailable", error)
                    null
                }
            }
            Box(
                modifier = Modifier.offset(x = x, y = y).size(32.dp)
                    .background(Color.Black, CircleShape)
                    .clickable(enabled = destination, onClick = onSelectDestination)
                    .semantics {
                        contentDescription = description
                        if (!destination) disabled()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (drawable == null) {
                    Text(card.title.take(1), color = Color.White, fontSize = 14.sp)
                } else {
                    AndroidView(
                        modifier = Modifier.size(25.dp).alpha(if (destination) 1f else 0.6f),
                        factory = { ImageView(it) },
                        update = { it.setImageDrawable(drawable) },
                    )
                }
            }
        }
    }
}
