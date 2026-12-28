package com.aitech.weartak_civ.presentation

import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.integration.plugin.PluginLogShareSessions
import com.aitech.weartak_civ.integration.plugin.PluginLogShareStaging
import com.aitech.weartak_civ.integration.plugin.PluginTakServer
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.service.DiagnosticsPackage
import com.aitech.weartak_civ.service.TAKConnectService
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object PluginLogShareReviewRegistry {
    data class Entry(val staging: PluginLogShareStaging, val requestId: String)
    private val entries = ConcurrentHashMap<String, Entry>()

    fun put(token: String, entry: Entry) { entries[token] = entry }
    fun remove(token: String) { entries.remove(token) }
    fun claim(token: String): Entry? {
        val entry = entries.remove(token) ?: return null
        if (!entry.staging.isAuthorized() || !entry.staging.sessions.startReview(entry.requestId)) return null
        return entry
    }
}

class PluginLogShareActivity : ComponentActivity() {
    private var entry: PluginLogShareReviewRegistry.Entry? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val token = intent.data?.lastPathSegment ?: return finish()
        val claimed = PluginLogShareReviewRegistry.claim(token) ?: return finish()
        entry = claimed
        setContent {
            WearTAKCIVTheme {
                PluginLogSharePage(claimed, (application as WearTakApplication).repo, ::finish)
            }
        }
    }

    override fun onStop() {
        entry?.let { it.staging.cancel(it.requestId) }
        super.onStop()
        finish()
    }
}

private val deliveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun sendPluginLog(entry: PluginLogShareReviewRegistry.Entry, serverId: String?, recipientUid: String) {
    if (!entry.staging.isAuthorized()) {
        entry.staging.cancel(entry.requestId)
        return
    }
    val log = entry.staging.sessions.beginSend(entry.requestId) ?: return
    deliveryScope.launch {
        var networkStarted = false
        var packageBytes: ByteArray? = null
        try {
            packageBytes = DiagnosticsPackage.pluginLogBytes(log)
            log.fill(0)
            if (!entry.staging.isAuthorized()) {
                entry.staging.sessions.finish(entry.requestId, PluginLogShareSessions.State.FAILED)
                return@launch
            }
            networkStarted = true
            val result = if (serverId == null) {
                TAKConnectService.sendLocalDiagnosticsPackage(recipientUid, packageBytes) {}
            } else {
                TAKConnectService.sendDiagnosticsPackage(serverId, recipientUid, packageBytes) {}
            }
            val state = when (result) {
                TAKConnectService.DiagnosticsDeliveryResult.RECEIVED -> PluginLogShareSessions.State.RECEIVED
                TAKConnectService.DiagnosticsDeliveryResult.REJECTED -> PluginLogShareSessions.State.REJECTED
                TAKConnectService.DiagnosticsDeliveryResult.UNCONFIRMED -> PluginLogShareSessions.State.UNCONFIRMED
            }
            entry.staging.sessions.finish(entry.requestId, state)
        } catch (error: IOException) {
            Log.w("PluginLogShare", "Plugin log delivery failed", error)
            entry.staging.sessions.finish(entry.requestId, if (networkStarted)
                PluginLogShareSessions.State.UNCONFIRMED else PluginLogShareSessions.State.FAILED)
        } catch (error: IllegalArgumentException) {
            Log.w("PluginLogShare", "Plugin log delivery rejected", error)
            entry.staging.sessions.finish(entry.requestId, if (networkStarted)
                PluginLogShareSessions.State.UNCONFIRMED else PluginLogShareSessions.State.FAILED)
        } catch (error: SecurityException) {
            Log.w("PluginLogShare", "Plugin log delivery denied", error)
            entry.staging.sessions.finish(entry.requestId, if (networkStarted)
                PluginLogShareSessions.State.UNCONFIRMED else PluginLogShareSessions.State.FAILED)
        } catch (error: IllegalStateException) {
            Log.w("PluginLogShare", "Plugin log delivery unavailable", error)
            entry.staging.sessions.finish(entry.requestId, if (networkStarted)
                PluginLogShareSessions.State.UNCONFIRMED else PluginLogShareSessions.State.FAILED)
        } finally {
            log.fill(0)
            packageBytes?.fill(0)
        }
    }
}

@Composable
private fun PluginLogSharePage(
    entry: PluginLogShareReviewRegistry.Entry,
    repo: DataRepository,
    onExit: () -> Unit,
) {
    var selectedServer by remember { mutableStateOf<PluginTakServer?>(null) }
    var local by remember { mutableStateOf(false) }
    var recipient by remember { mutableStateOf<DataRepository.ReceivedUser?>(null) }
    var state by remember { mutableStateOf(entry.staging.sessions.status(entry.requestId)) }
    val users by repo.receivedUserList.collectAsStateWithLifecycle()
    val userCopies by repo.receivedUserCopies.collectAsStateWithLifecycle()
    val routes by repo.outboundReadyRoutes.collectAsStateWithLifecycle()
    var servers by remember { mutableStateOf(emptyList<PluginTakServer>()) }
    var localAvailable by remember { mutableStateOf(false) }

    LaunchedEffect(routes) {
        servers = TAKConnectService.pluginRestServers()
        localAvailable = TAKConnectService.localDiagnosticsAvailable()
    }
    LaunchedEffect(entry) {
        while (true) {
            state = entry.staging.sessions.status(entry.requestId)
            delay(500)
        }
    }
    fun back() {
        when {
            state != PluginLogShareSessions.State.REVIEWING -> onExit()
            recipient != null -> recipient = null
            local || selectedServer != null -> { local = false; selectedServer = null }
            else -> onExit()
        }
    }
    BackHandler { back() }
    if (state != PluginLogShareSessions.State.REVIEWING) {
        val message = when (state) {
            PluginLogShareSessions.State.SENDING -> R.string.diagnostics_delivery_waiting
            PluginLogShareSessions.State.RECEIVED -> R.string.diagnostics_delivery_received
            PluginLogShareSessions.State.REJECTED -> R.string.diagnostics_delivery_rejected
            PluginLogShareSessions.State.UNCONFIRMED -> R.string.diagnostics_delivery_unconfirmed
            else -> R.string.diagnostics_delivery_failed
        }
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(24.dp)) {
            item { Text(stringResource(message), textAlign = TextAlign.Center) }
            item { WearTAKBackButton(onClick = onExit) }
        }
    } else if (recipient != null) {
        val selected = requireNotNull(recipient)
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(24.dp)) {
            item { Text(stringResource(R.string.plugin_log_delivery_confirm, selected.title.ifBlank { selected.uid }),
                textAlign = TextAlign.Center) }
            item { Text(stringResource(R.string.plugin_log_delivery_privacy), textAlign = TextAlign.Center) }
            item {
                Button(onClick = { sendPluginLog(entry, selectedServer?.id, selected.uid) },
                    modifier = Modifier.size(width = 148.dp, height = 48.dp)) {
                    Text(stringResource(R.string.plugin_log_delivery_send))
                }
            }
            item { WearTAKBackButton(onClick = ::back) }
        }
    } else if (local || selectedServer != null) {
        val localUids = if (local) TAKConnectService.localDiagnosticsRecipients() else emptySet()
        val currentServer = selectedServer
        DiagnosticsDeliveryRecipientsPage(
            server = currentServer ?: PluginTakServer("", stringResource(R.string.tak_sa_multicast)),
            people = (if (local) users else userCopies.values.toList()).filter {
                (if (local) it.uid in localUids else it.sourceServerId == currentServer?.id) &&
                    it.uid != MainActivity.device_uid && it.staleTime > System.currentTimeMillis() &&
                    !it.chatEndpoint.isNullOrBlank()
            }.sortedBy { it.title.lowercase() },
            busy = false, status = null, local = local, onBack = ::back, onSend = { recipient = it },
        )
    } else {
        DiagnosticsDeliveryDestinationsPage(
            servers = servers, uploading = false, incomplete = false, localAvailable = localAvailable,
            privacyText = R.string.plugin_log_delivery_privacy, onBack = ::back,
            onServer = { id -> selectedServer = servers.firstOrNull { it.id == id } },
            onLocal = { local = true },
        )
    }
}
