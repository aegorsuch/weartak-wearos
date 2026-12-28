package com.aitech.weartak_civ.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.integration.plugin.PluginTakServer
import java.text.Collator
import java.util.Locale

internal data class DiagnosticsDestination(val name: String, val serverId: String?)

internal fun sortedDiagnosticsDestinations(
    servers: List<PluginTakServer>, localName: String?, locale: Locale
): List<DiagnosticsDestination> {
    val collator = Collator.getInstance(locale)
    return (servers.map { DiagnosticsDestination(it.name, it.id) } +
        listOfNotNull(localName?.let { DiagnosticsDestination(it, null) }))
        .sortedWith { left, right -> collator.compare(left.name, right.name) }
}

@Composable
internal fun DiagnosticsDeliveryDestinationsPage(
    servers: List<PluginTakServer>,
    uploading: Boolean,
    incomplete: Boolean,
    localAvailable: Boolean,
    privacyText: Int = R.string.diagnostics_delivery_privacy,
    onBack: () -> Unit,
    onServer: (String) -> Unit,
    onLocal: () -> Unit,
) {
    val destinations = sortedDiagnosticsDestinations(
        servers, stringResource(R.string.tak_sa_multicast).takeIf { localAvailable },
        LocalConfiguration.current.locales[0]
    )
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 40.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item { Text(stringResource(R.string.logging_send), fontSize = 15.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
        item { Text(stringResource(privacyText), fontSize = 11.sp,
            textAlign = TextAlign.Center) }
        if (incomplete) item { Text(stringResource(R.string.position_log_failed), fontSize = 11.sp,
            textAlign = TextAlign.Center) }
        if (destinations.isEmpty()) item { Text(stringResource(R.string.diagnostics_package_no_server),
            fontSize = 11.sp, textAlign = TextAlign.Center) }
        items(destinations, key = { if (it.serverId == null) "local" else "server:${it.serverId}" }) { destination ->
            val label = if (destination.serverId == null) destination.name
                else stringResource(R.string.diagnostics_package_upload_server, destination.name)
            Button(
                onClick = { if (destination.serverId == null) onLocal() else onServer(destination.serverId) },
                enabled = !uploading,
                modifier = Modifier.size(width = 148.dp, height = 48.dp)
                    .semantics { contentDescription = label }
            ) {
                DeveloperMenuTitle(destination.name, modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.body1.copy(textAlign = TextAlign.Center))
            }
        }
        item { WearTAKBackButton(onClick = onBack) }
    }
}

@Composable
internal fun DiagnosticsDeliveryRecipientsPage(
    server: PluginTakServer,
    people: List<DataRepository.ReceivedUser>,
    busy: Boolean,
    status: Int?,
    local: Boolean,
    onBack: () -> Unit,
    onSend: (DataRepository.ReceivedUser) -> Unit,
) {
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 40.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item { Text(stringResource(R.string.diagnostics_delivery_select), fontSize = 15.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
        item { DeveloperMenuTitle(server.name, textStyle = MaterialTheme.typography.body1.copy(textAlign = TextAlign.Center)) }
        if (people.isEmpty() && !busy) item {
            Text(stringResource(if (local) R.string.diagnostics_delivery_no_local_recipient
                else R.string.diagnostics_delivery_no_recipient), fontSize = 11.sp, textAlign = TextAlign.Center)
        }
        if (status != null) item { Text(stringResource(status), fontSize = 11.sp, textAlign = TextAlign.Center) }
        items(people, key = { it.uid }) { person ->
            Button(onClick = { onSend(person) }, enabled = !busy,
                modifier = Modifier.size(width = 148.dp, height = 48.dp)) {
                DeveloperMenuTitle(person.title.ifBlank { person.uid },
                    textStyle = MaterialTheme.typography.body1.copy(textAlign = TextAlign.Center))
            }
        }
        item { WearTAKBackButton(onClick = onBack) }
    }
}
