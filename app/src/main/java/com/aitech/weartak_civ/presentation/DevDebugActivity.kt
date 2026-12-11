/*
 * Copyright (C) 2025, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ.presentation

import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.aitech.weartak_civ.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.service.LocationDiagnosticSample
import com.aitech.weartak_civ.service.AppDiagnostics
import com.aitech.weartak_civ.service.DiagnosticsPackage
import com.aitech.weartak_civ.service.TAKConnectService
import com.aitech.weartak_civ.integration.plugin.PluginTakServer
import com.aitech.weartak_civ.manager.NetworkManager
import com.aitech.weartak_civ.presentation.MainActivity.Constants.dataRepository
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.IOException
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DEBUG_SERVER_PORT = 8000

internal data class DebugDisplayInfo(
    val buildType: String,
    val gitBranch: String,
    val gitCommit: String,
    val transport: String,
    val ssid: String,
    val ipAddress: String,
    val port: Int
) {
    val debugUrl: String
        get() = "http://$ipAddress:$port/debug"

    val canShowQrCode: Boolean
        get() = ipAddress.isNotBlank() &&
                ipAddress != "N/A" &&
                ipAddress != "Unavailable"
}

private data class DebugRow(
    val label: String,
    val value: String
)

internal enum class DeveloperEntryId {
    ADB, CHARGING, DIAGNOSTICS, NETWORK_CHECKLIST, QR, SCREEN_AWAKE,
    STAY_AWAKE, STAY_CONNECTED_OFF_WRIST
}

internal data class DeveloperEntry(val id: DeveloperEntryId, val label: String)

internal fun debugTransportLabel(transport: NetworkManager.NetworkTransport, wifiLabel: String): String =
    if (transport == NetworkManager.NetworkTransport.WIFI) wifiLabel else transport.name

internal fun sortedDeveloperEntries(entries: List<DeveloperEntry>, locale: Locale): List<DeveloperEntry> {
    val collator = Collator.getInstance(locale)
    return entries.sortedWith { left, right -> collator.compare(left.label, right.label) }
}

@Composable
fun DebugScreen(
    navController: NavController
) {
    DebugScreen(
        dataRepository = dataRepository,
        onExit = {
            navController.navigate("settings_screen") {
                popUpTo("debug_tools") {
                    inclusive = true
                }

                launchSingleTop = true
            }
        }
    )
}

@Composable
internal fun LoggingScreen(navController: NavController) {
    DebugScreen(
        dataRepository = dataRepository,
        onExit = { navController.popBackStack() },
        loggingOnly = true,
    )
}

@Composable
private fun DebugScreen(
    dataRepository: DataRepository,
    onExit: () -> Unit,
    loggingOnly: Boolean = false,
) {
    val developerEnabled by dataRepository.getEnableWearTakDevMode.collectAsState(initial = true)
    if (!loggingOnly && !developerEnabled) {
        LaunchedEffect(Unit) { onExit() }
        return
    }
    var showQrCode by remember {
        mutableStateOf(false)
    }
    var showLocationDiagnostics by remember { mutableStateOf(false) }
    var showAppDiagnostics by remember { mutableStateOf(loggingOnly) }
    var showConnectionPriority by remember { mutableStateOf(false) }
    var showPackageUpload by remember { mutableStateOf(false) }
    var uploadServers by remember { mutableStateOf(emptyList<PluginTakServer>()) }
    var uploadingPackage by remember { mutableStateOf(false) }
    var selectedUploadServer by remember { mutableStateOf<PluginTakServer?>(null) }
    var selectedLocalUpload by remember { mutableStateOf(false) }
    var localUploadAvailable by remember { mutableStateOf(false) }
    var deliveryStatus by remember { mutableStateOf<Int?>(null) }
    val receivedUsers by dataRepository.receivedUserList.collectAsStateWithLifecycle()
    val receivedUserCopies by dataRepository.receivedUserCopies.collectAsStateWithLifecycle()
    val outboundRoutes by dataRepository.outboundReadyRoutes.collectAsStateWithLifecycle()
    var exportStatus by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appDiagnostics = (context.applicationContext as WearTakApplication).diagnostics
    val appDiagnosticsEnabled by appDiagnostics.enabled.collectAsStateWithLifecycle()
    val appDiagnosticsFailed by appDiagnostics.storageFailed.collectAsStateWithLifecycle()
    val positionLog = (context.applicationContext as WearTakApplication).positionLog
    val positionLogEnabled by positionLog.enabled.collectAsStateWithLifecycle()
    val positionLogFailed by positionLog.storageFailed.collectAsStateWithLifecycle()
    val diagnostics = (context.applicationContext as WearTakApplication).locationDiagnostics
    var changingLogging by remember { mutableStateOf(false) }
    var exportingPackage by remember { mutableStateOf(false) }
    val packageExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null && !exportingPackage) {
            exportingPackage = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            DiagnosticsPackage.write(it, positionLog, appDiagnostics, diagnostics)
                        } ?: throw IOException("Cannot open diagnostics package destination")
                    }
                    Toast.makeText(context, if (positionLog.storageFailed.value)
                        R.string.position_log_exported_incomplete else R.string.app_diagnostics_exported,
                        Toast.LENGTH_LONG).show()
                } catch (error: IOException) {
                    android.util.Log.e("DevDebugActivity", "Could not export diagnostics package", error)
                    Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
                } catch (error: SecurityException) {
                    android.util.Log.e("DevDebugActivity", "Could not export diagnostics package", error)
                    Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
                } finally {
                    exportingPackage = false
                }
            }
        }
    }
    fun exportPackage() {
        if (exportingPackage) return
        try {
            packageExportLauncher.launch("wear-tak-diagnostics.zip")
        } catch (error: android.content.ActivityNotFoundException) {
            Toast.makeText(context, R.string.app_diagnostics_no_picker, Toast.LENGTH_LONG).show()
        } catch (error: SecurityException) {
            android.util.Log.e("DevDebugActivity", "Could not launch diagnostics package export", error)
            Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
        }
    }
    var exportingPositions by remember { mutableStateOf(false) }
    val positionsExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null && !exportingPositions) {
            exportingPositions = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                            positionLog.export(it)
                        } ?: throw IOException("Cannot open position log destination")
                    }
                    Toast.makeText(context, if (positionLog.storageFailed.value)
                        R.string.position_log_exported_incomplete else R.string.app_diagnostics_exported,
                        Toast.LENGTH_LONG).show()
                } catch (error: IOException) {
                    android.util.Log.e("DevDebugActivity", "Could not export position log", error)
                    Toast.makeText(context, R.string.position_log_failed, Toast.LENGTH_LONG).show()
                } catch (error: SecurityException) {
                    android.util.Log.e("DevDebugActivity", "Could not export position log", error)
                    Toast.makeText(context, R.string.position_log_failed, Toast.LENGTH_LONG).show()
                } finally {
                    exportingPositions = false
                }
            }
        }
    }
    fun exportPositions() {
        if (exportingPositions) return
        try {
            positionsExportLauncher.launch("wear-tak-positions.csv")
        } catch (error: android.content.ActivityNotFoundException) {
            Toast.makeText(context, R.string.app_diagnostics_no_picker, Toast.LENGTH_LONG).show()
        } catch (error: SecurityException) {
            android.util.Log.e("DevDebugActivity", "Could not launch position export", error)
            Toast.makeText(context, R.string.position_log_failed, Toast.LENGTH_LONG).show()
        }
    }
    var exportingLogs by remember { mutableStateOf(false) }
    val logsExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && !exportingLogs) {
            exportingLogs = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val json = appDiagnostics.exportJson()
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(json.toByteArray(Charsets.UTF_8))
                        } ?: throw IOException("Cannot open diagnostics destination")
                    }
                    Toast.makeText(context, R.string.app_diagnostics_exported, Toast.LENGTH_LONG).show()
                } catch (error: IOException) {
                    android.util.Log.e("DevDebugActivity", "Could not export diagnostics", error)
                    Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
                } catch (error: SecurityException) {
                    android.util.Log.e("DevDebugActivity", "Could not export diagnostics", error)
                    Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
                } finally {
                    exportingLogs = false
                }
            }
        }
    }
    fun exportLogs() {
        if (exportingLogs) return
        try {
            logsExportLauncher.launch("wear-tak-diagnostics.json")
        } catch (error: android.content.ActivityNotFoundException) {
            Toast.makeText(context, R.string.app_diagnostics_no_picker, Toast.LENGTH_LONG).show()
        } catch (error: SecurityException) {
            android.util.Log.e("DevDebugActivity", "Could not launch diagnostics export", error)
            Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
        }
    }
    val stayConnectedOffWrist by dataRepository.stayConnectedOffWrist.collectAsStateWithLifecycle(initialValue = false)
    val connectionPriority by dataRepository.connectionStatusPreferences.priority
        .collectAsStateWithLifecycle(initialValue = com.aitech.weartak_civ.data.defaultConnectionPriority)
    val app = context.applicationContext as WearTakApplication
    val plugins by app.pluginRepository.plugins.collectAsStateWithLifecycle()
    val pluginRouteStatuses by app.pluginManager.settingsCoordinator.connectionStatuses.collectAsStateWithLifecycle()
    fun saveConnectionPriority(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (error: IOException) {
                android.util.Log.e("DevDebugActivity", "Could not save icon priority", error)
                Toast.makeText(context, R.string.connection_status_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(appDiagnosticsFailed) {
        if (appDiagnosticsFailed)
            Toast.makeText(context, R.string.app_diagnostics_failed, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(positionLogFailed) {
        if (positionLogFailed)
            Toast.makeText(context, R.string.position_log_failed, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(showPackageUpload, outboundRoutes) {
        if (showPackageUpload) {
            uploadServers = TAKConnectService.pluginRestServers()
            localUploadAvailable = TAKConnectService.localDiagnosticsAvailable()
        }
    }
    val diagnosticsEnabled by dataRepository.getBondedLocationDiagnosticsEnabled.collectAsState(initial = false)
    val watchSample by diagnostics.watch.collectAsState()
    val phoneSample by diagnostics.phone.collectAsState()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(diagnostics.exportJson().toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Unable to open the selected export destination")
            exportStatus = "Export complete"
        } catch (error: IOException) {
            exportStatus = "Export failed: ${error.message ?: "storage error"}"
            Toast.makeText(context, exportStatus, Toast.LENGTH_LONG).show()
        }
    }

//    val networkSnapshot by dataRepository
//        .networkSnapshot
//        .collectAsState()
    val networkSnapshot by NetworkManager
        .getInstance()
        .networkSnapshot
        .collectAsState()

    val wearTakInfo = dataRepository.wearTakInfo

    val debugInfo = DebugDisplayInfo(
        buildType = wearTakInfo.buildType,
        gitBranch = wearTakInfo.gitBranch,
        gitCommit = wearTakInfo.gitCommit,
        transport = debugTransportLabel(networkSnapshot.type, stringResource(R.string.debug_transport_wifi)),
        ssid = networkSnapshot.ssid ?: "N/A",
        ipAddress = networkSnapshot.ip ?: "N/A",
        port = DEBUG_SERVER_PORT
    )

    fun navigateBack() {
        if (showPackageUpload) {
            if ((selectedUploadServer != null || selectedLocalUpload) && !uploadingPackage) {
                selectedUploadServer = null
                selectedLocalUpload = false
            }
            else showPackageUpload = false
        } else if (showConnectionPriority) {
            showConnectionPriority = false
        } else if (showLocationDiagnostics) {
            showLocationDiagnostics = false
        } else if (showAppDiagnostics) {
            if (loggingOnly) onExit() else showAppDiagnostics = false
        } else if (showQrCode) {
            showQrCode = false
        } else {
            onExit()
        }
    }

    BackHandler {
        navigateBack()
    }

    Scaffold {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            if (showPackageUpload) {
                val selected = selectedUploadServer
                if (selected != null || selectedLocalUpload) {
                    val localRecipientUids = if (selectedLocalUpload) TAKConnectService.localDiagnosticsRecipients()
                        else emptySet()
                    DiagnosticsRecipientsPage(
                        server = selected ?: PluginTakServer("", stringResource(R.string.tak_sa_multicast)),
                        people = (if (selectedLocalUpload) receivedUsers else receivedUserCopies.values.toList()).filter {
                            (if (selectedLocalUpload) it.uid in localRecipientUids else it.sourceServerId == selected?.id) &&
                                it.uid != MainActivity.device_uid &&
                                it.staleTime > System.currentTimeMillis() && !it.chatEndpoint.isNullOrBlank()
                        }.sortedBy { it.title.lowercase() },
                        busy = uploadingPackage,
                        status = deliveryStatus,
                        local = selectedLocalUpload,
                        onBack = {
                            if (!uploadingPackage) {
                                selectedUploadServer = null
                                selectedLocalUpload = false
                            } else showPackageUpload = false
                        },
                        onSend = { recipient ->
                            if (!uploadingPackage) {
                                uploadingPackage = true
                                deliveryStatus = R.string.diagnostics_delivery_uploading
                                scope.launch {
                                    try {
                                        val bytes = withContext(Dispatchers.IO) {
                                            DiagnosticsPackage.bytes(positionLog, appDiagnostics, diagnostics)
                                        }
                                        val result = if (selectedLocalUpload) {
                                            TAKConnectService.sendLocalDiagnosticsPackage(recipient.uid, bytes) {
                                                deliveryStatus = R.string.diagnostics_delivery_waiting
                                            }
                                        } else {
                                            TAKConnectService.sendDiagnosticsPackage(requireNotNull(selected).id, recipient.uid, bytes) {
                                                deliveryStatus = R.string.diagnostics_delivery_waiting
                                            }
                                        }
                                        deliveryStatus = when (result) {
                                            TAKConnectService.DiagnosticsDeliveryResult.RECEIVED -> R.string.diagnostics_delivery_received
                                            TAKConnectService.DiagnosticsDeliveryResult.REJECTED -> R.string.diagnostics_delivery_rejected
                                            TAKConnectService.DiagnosticsDeliveryResult.UNCONFIRMED -> R.string.diagnostics_delivery_unconfirmed
                                        }
                                    } catch (error: IOException) {
                                        android.util.Log.e("DevDebugActivity", "Diagnostics delivery failed", error)
                                        deliveryStatus = R.string.diagnostics_delivery_failed
                                    } catch (error: SecurityException) {
                                        android.util.Log.e("DevDebugActivity", "Diagnostics delivery failed", error)
                                        deliveryStatus = R.string.diagnostics_delivery_failed
                                    } catch (error: IllegalArgumentException) {
                                        android.util.Log.e("DevDebugActivity", "Diagnostics delivery rejected", error)
                                        deliveryStatus = R.string.diagnostics_delivery_failed
                                    } finally {
                                        uploadingPackage = false
                                    }
                                }
                            }
                        }
                    )
                } else {
                DiagnosticsUploadPage(
                    servers = uploadServers,
                    uploading = uploadingPackage,
                    incomplete = positionLogFailed,
                    onBack = { showPackageUpload = false },
                    onUpload = { serverId ->
                        selectedUploadServer = uploadServers.firstOrNull { it.id == serverId }
                        deliveryStatus = null
                    },
                    localAvailable = localUploadAvailable,
                    onLocal = { selectedLocalUpload = true; deliveryStatus = null }
                )
                }
            } else if (showConnectionPriority) {
                ConnectionStatusPriorityPage(
                    priority = connectionPriority,
                    pluginRoutes = plugins.filter { it.isLoaded }.flatMap { plugin ->
                        pluginRouteStatuses[plugin.packageName].orEmpty().values.map { route ->
                            pluginRoutePriorityKey(plugin.packageName, route.routeId) to "${plugin.title}: ${route.label}"
                        }
                    }.toMap(),
                    onMove = { available, key, offset ->
                        saveConnectionPriority { dataRepository.connectionStatusPreferences.move(available, key, offset) }
                    },
                    onReset = { saveConnectionPriority { dataRepository.connectionStatusPreferences.reset() } },
                    onBack = { showConnectionPriority = false }
                )
            } else if (showAppDiagnostics && !showLocationDiagnostics) {
                AppDiagnosticsPage(
                    diagnostics = appDiagnostics,
                    onExportLogs = ::exportLogs,
                    exportingLogs = exportingLogs,
                    onExportPackage = ::exportPackage,
                    exportingPackage = exportingPackage,
                    onExportPositions = ::exportPositions,
                    exportingPositions = exportingPositions,
                    onShowLocationDiagnostics = { showLocationDiagnostics = true },
                    onShowPackageUpload = {
                        uploadServers = TAKConnectService.pluginRestServers()
                        localUploadAvailable = TAKConnectService.localDiagnosticsAvailable()
                        if (!uploadingPackage) {
                            selectedUploadServer = null
                            selectedLocalUpload = false
                            deliveryStatus = null
                        }
                        showPackageUpload = true
                    },
                    onBack = { navigateBack() }
                )
            } else if (showLocationDiagnostics) {
                DebugLocationDiagnosticsPage(
                    watch = watchSample,
                    phone = phoneSample,
                    enabled = diagnosticsEnabled,
                    exportStatus = exportStatus,
                    onExport = { exportLauncher.launch("wear-tak-location-diagnostics.json") },
                    onClear = {
                        diagnostics.clear()
                        exportStatus = "Diagnostics cleared"
                    },
                    onMarkEntry = { diagnostics.eventMarker("entry") },
                    onMarkExit = { diagnostics.eventMarker("exit") },
                    onBack = { showLocationDiagnostics = false }
                )
            } else if (showQrCode) {
                DebugQrPage(
                    debugInfo = debugInfo,
                    onBack = {
                        showQrCode = false
                    }
                )
            } else {
                DebugInformationPage(
                    debugInfo = debugInfo,
                    onBack = { navigateBack() },
                    onShowQrCode = {
                        showQrCode = true
                    },
                    onShowLocationDiagnostics = { showLocationDiagnostics = true },
                    onShowDiagnostics = { showAppDiagnostics = true },
                    positionLogEnabled = positionLogEnabled,
                    positionLogFailed = positionLogFailed,
                    bondedDiagnosticsEnabled = diagnosticsEnabled,
                    onShowConnectionPriority = { showConnectionPriority = true },
                    diagnosticsEnabled = appDiagnosticsEnabled,
                    changingLogging = changingLogging,
                    stayConnectedOffWrist = stayConnectedOffWrist,
                    onStayConnectedOffWristChange = { enabled ->
                        scope.launch {
                            try {
                                dataRepository.storeStayConnectedOffWrist(enabled)
                            } catch (error: IOException) {
                                android.util.Log.e("DevDebugActivity", "Could not save off-wrist connection preference", error)
                                Toast.makeText(context, R.string.debug_stay_connected_off_wrist_save_failed, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onDiagnosticsEnabledChange = { value ->
                        changingLogging = true
                        scope.launch {
                            try {
                                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                                    setCombinedLogging(value, positionLog::setEnabled, appDiagnostics::setEnabled,
                                        dataRepository::storeBondedLocationDiagnosticsEnabled)
                                }
                            } catch (error: IOException) {
                                android.util.Log.e("DevDebugActivity", "Could not update logging", error)
                                Toast.makeText(context, R.string.logging_update_failed, Toast.LENGTH_LONG).show()
                            } finally {
                                changingLogging = false
                            }
                        }
                    }
                )
            }
        }
    }
}

internal suspend fun setCombinedLogging(
    enabled: Boolean,
    setPosition: suspend (Boolean) -> Unit,
    setDiagnostics: suspend (Boolean) -> Unit,
    setBondedDiagnostics: suspend (Boolean) -> Unit,
) {
    suspend fun attempt(action: suspend (Boolean) -> Unit): Exception? = try {
        action(enabled)
        null
    } catch (error: IOException) {
        error
    } catch (error: SecurityException) {
        error
    }

    val actions = if (enabled) listOf(setDiagnostics, setPosition, setBondedDiagnostics)
        else listOf(setBondedDiagnostics, setPosition, setDiagnostics)
    val failures = actions.mapNotNull { attempt(it) }
    if (failures.isNotEmpty()) {
        failures.drop(1).forEach(failures.first()::addSuppressed)
        throw IOException("Could not update logging", failures.first())
    }
}

@Composable
internal fun NetworkChecklistDeveloperSetting(
    onShowConnectionPriority: () -> Unit,
) {
    androidx.wear.compose.material.Chip(
        onClick = onShowConnectionPriority,
        label = { DeveloperMenuTitle(stringResource(R.string.connection_status_priority)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun LoggingDeveloperSetting(
    diagnosticsEnabled: Boolean,
    positionEnabled: Boolean,
    bondedEnabled: Boolean,
    positionFailed: Boolean,
    changing: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onShowDetails: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        WearTAKSplitToggleChip(
            title = stringResource(R.string.app_diagnostics),
            compactTitle = true,
            label = null,
            checked = diagnosticsEnabled || positionEnabled || bondedEnabled,
            enabled = !changing,
            onCheckedChange = onEnabledChange,
            onClick = onShowDetails,
        )
        if (positionFailed) Text(stringResource(R.string.position_log_failed),
            textAlign = TextAlign.Center, fontSize = 10.sp)
    }
}

@Composable
internal fun ReportingLoggingSetting(onShowDetails: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as WearTakApplication
    val diagnosticsEnabled by app.diagnostics.enabled.collectAsStateWithLifecycle()
    val positionEnabled by app.positionLog.enabled.collectAsStateWithLifecycle()
    val positionFailed by app.positionLog.storageFailed.collectAsStateWithLifecycle()
    val bondedEnabled by dataRepository.getBondedLocationDiagnosticsEnabled.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }
    LoggingDeveloperSetting(
        diagnosticsEnabled = diagnosticsEnabled,
        positionEnabled = positionEnabled,
        bondedEnabled = bondedEnabled,
        positionFailed = positionFailed,
        changing = changing,
        onShowDetails = onShowDetails,
        onEnabledChange = { enabled ->
            changing = true
            scope.launch {
                try {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        setCombinedLogging(enabled, app.positionLog::setEnabled, app.diagnostics::setEnabled,
                            dataRepository::storeBondedLocationDiagnosticsEnabled)
                    }
                } catch (error: IOException) {
                    android.util.Log.e("DevDebugActivity", "Could not update logging", error)
                    Toast.makeText(context, R.string.logging_update_failed, Toast.LENGTH_LONG).show()
                } finally {
                    changing = false
                }
            }
        },
    )
}

@Composable
internal fun DebugInformationPage(
    debugInfo: DebugDisplayInfo,
    onBack: () -> Unit,
    onShowQrCode: () -> Unit,
    onShowLocationDiagnostics: () -> Unit,
    onShowDiagnostics: () -> Unit = {},
    positionLogEnabled: Boolean = false,
    positionLogFailed: Boolean = false,
    bondedDiagnosticsEnabled: Boolean = false,
    diagnosticsEnabled: Boolean = false,
    changingLogging: Boolean = false,
    onDiagnosticsEnabledChange: (Boolean) -> Unit = {},
    onShowConnectionPriority: () -> Unit = {},
    stayConnectedOffWrist: Boolean = false,
    onStayConnectedOffWristChange: (Boolean) -> Unit = {}
) {
    val locale = LocalLocale.current.platformLocale
    val entries = sortedDeveloperEntries(
        listOf(
            DeveloperEntry(DeveloperEntryId.ADB, stringResource(R.string.adb_test_controls)),
            DeveloperEntry(DeveloperEntryId.CHARGING, stringResource(R.string.debug_while_charging)),
            DeveloperEntry(DeveloperEntryId.DIAGNOSTICS, stringResource(R.string.app_diagnostics)),
            DeveloperEntry(DeveloperEntryId.NETWORK_CHECKLIST, stringResource(R.string.connection_status_priority)),
            DeveloperEntry(DeveloperEntryId.QR, stringResource(if (debugInfo.canShowQrCode) R.string.debug_show_qr else R.string.debug_no_ip)),
            DeveloperEntry(DeveloperEntryId.SCREEN_AWAKE, stringResource(R.string.debug_stay_awake_screen)),
            DeveloperEntry(DeveloperEntryId.STAY_AWAKE, stringResource(R.string.debug_stay_awake)),
            DeveloperEntry(DeveloperEntryId.STAY_CONNECTED_OFF_WRIST, stringResource(R.string.debug_stay_connected_off_wrist)),
        ), locale
    )
    val collator = Collator.getInstance(locale)
    val infoRows = listOf(
        DebugRow(stringResource(R.string.debug_build), debugInfo.buildType),
        DebugRow(stringResource(R.string.debug_git), "${debugInfo.gitBranch}@${debugInfo.gitCommit}"),
        DebugRow(stringResource(R.string.debug_transport), debugInfo.transport),
        DebugRow(stringResource(R.string.debug_ip), debugInfo.ipAddress),
        DebugRow(stringResource(R.string.debug_ssid), debugInfo.ssid),
        DebugRow(stringResource(R.string.debug_port), debugInfo.port.toString()),
    ).sortedWith { left, right -> collator.compare(left.label, right.label) }
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 40.dp,
            bottom = 26.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item {
            FittedTopMetricText(
                stringResource(R.string.main_dev_prefs),
                style = MaterialTheme.typography.body1.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colors.primary,
                ),
                minFontSize = 8.sp,
            )
        }

        items(entries, key = { it.id.name }) { entry ->
            when (entry.id) {
                DeveloperEntryId.ADB -> AdbTestControlsSetting()
                DeveloperEntryId.CHARGING -> ChargingDeveloperSetting()
                DeveloperEntryId.SCREEN_AWAKE -> DebugStayAwakeScreenSetting()
                DeveloperEntryId.STAY_AWAKE -> DebugStayAwakeSetting()
                DeveloperEntryId.STAY_CONNECTED_OFF_WRIST -> WearTAKToggleChip(
                    title = stringResource(R.string.debug_stay_connected_off_wrist),
                    singleLineTitle = true,
                    checkedLive = stayConnectedOffWrist,
                    onCheckedChange = onStayConnectedOffWristChange
                )
                DeveloperEntryId.NETWORK_CHECKLIST -> NetworkChecklistDeveloperSetting(
                    onShowConnectionPriority = onShowConnectionPriority,
                )
                DeveloperEntryId.QR -> Button(
                    onClick = onShowQrCode,
                    enabled = debugInfo.canShowQrCode,
                    modifier = Modifier.size(width = 148.dp, height = 48.dp)
                ) {
                    Text(
                        stringResource(if (debugInfo.canShowQrCode) R.string.debug_show_qr else R.string.debug_no_ip),
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp
                    )
                }
                DeveloperEntryId.DIAGNOSTICS -> LoggingDeveloperSetting(
                    diagnosticsEnabled = diagnosticsEnabled,
                    positionEnabled = positionLogEnabled,
                    bondedEnabled = bondedDiagnosticsEnabled,
                    positionFailed = positionLogFailed,
                    changing = changingLogging,
                    onEnabledChange = onDiagnosticsEnabledChange,
                    onShowDetails = onShowDiagnostics,
                )
            }
        }

        items(infoRows) { DebugInformationRow(it) }

        item {
            WearTAKBackButton(onClick = onBack)
        }
    }
}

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
internal fun DiagnosticsUploadPage(
    servers: List<PluginTakServer>,
    uploading: Boolean,
    incomplete: Boolean,
    onBack: () -> Unit,
    onUpload: (String) -> Unit,
    localAvailable: Boolean = false,
    onLocal: () -> Unit = {},
) {
    val destinations = sortedDiagnosticsDestinations(
        servers, stringResource(R.string.tak_sa_multicast).takeIf { localAvailable },
        LocalLocale.current.platformLocale
    )
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 40.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item {
            Text(stringResource(R.string.diagnostics_package_upload), fontSize = 15.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        if (incomplete) item { Text(stringResource(R.string.position_log_failed), fontSize = 11.sp,
            textAlign = TextAlign.Center) }
        if (destinations.isEmpty()) item { Text(stringResource(R.string.diagnostics_package_no_server),
            fontSize = 11.sp, textAlign = TextAlign.Center) }
        items(destinations, key = { if (it.serverId == null) "local" else "server:${it.serverId}" }) { destination ->
            val label = if (destination.serverId == null) destination.name
                else stringResource(R.string.diagnostics_package_upload_server, destination.name)
            Button(onClick = {
                if (destination.serverId == null) onLocal() else onUpload(destination.serverId)
            }, enabled = !uploading,
                modifier = Modifier.size(width = 148.dp, height = 48.dp)
                    .semantics { contentDescription = label }) {
                DeveloperMenuTitle(destination.name, modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.body1.copy(textAlign = TextAlign.Center))
            }
        }
        if (uploading) item { Text(stringResource(R.string.diagnostics_package_uploading), fontSize = 11.sp) }
        item { WearTAKBackButton(onClick = onBack) }
    }
}

@Composable
internal fun DiagnosticsRecipientsPage(
    server: PluginTakServer,
    people: List<DataRepository.ReceivedUser>,
    busy: Boolean,
    status: Int?,
    onBack: () -> Unit,
    onSend: (DataRepository.ReceivedUser) -> Unit,
    local: Boolean = false,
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
                else R.string.diagnostics_delivery_no_recipient), fontSize = 11.sp,
                textAlign = TextAlign.Center)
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

internal enum class LoggingAction { CLEAR, UPLOAD, EXPORT_LOGS, EXPORT_PACKAGE, EXPORT_POSITIONS, COMPANION }

internal fun sortedLoggingActions(
    clearLabel: String, uploadLabel: String, locale: Locale,
    extraLabels: Map<LoggingAction, String> = emptyMap(),
): List<LoggingAction> {
    val collator = Collator.getInstance(locale)
    return (listOf(LoggingAction.CLEAR to clearLabel, LoggingAction.UPLOAD to uploadLabel) + extraLabels.toList())
        .sortedWith { left, right -> collator.compare(left.second, right.second) }
        .map { it.first }
}

@Composable
internal fun AppDiagnosticsPage(
    diagnostics: AppDiagnostics,
    onShowPackageUpload: () -> Unit,
    onBack: () -> Unit,
    onExportLogs: (() -> Unit)? = null,
    exportingLogs: Boolean = false,
    onExportPackage: (() -> Unit)? = null,
    exportingPackage: Boolean = false,
    onExportPositions: (() -> Unit)? = null,
    exportingPositions: Boolean = false,
    onShowLocationDiagnostics: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed by diagnostics.storageFailed.collectAsState()
    var statusResource by remember { mutableStateOf<Int?>(null) }
    val status = statusResource?.let { stringResource(it) }.orEmpty()
    val failedMessage = stringResource(R.string.app_diagnostics_failed)
    val clearLabel = stringResource(R.string.app_diagnostics_clear)
    val uploadLabel = stringResource(R.string.diagnostics_package_upload)
    val exportLogsLabel = stringResource(R.string.app_diagnostics_export)
    val exportPackageLabel = stringResource(R.string.diagnostics_package_export)
    val exportPositionsLabel = stringResource(R.string.position_log_export)
    val companionLabel = stringResource(R.string.companion_location_diagnostics)
    val extraLabels = buildMap {
        if (onExportLogs != null) put(LoggingAction.EXPORT_LOGS, exportLogsLabel)
        if (onExportPackage != null) put(LoggingAction.EXPORT_PACKAGE, exportPackageLabel)
        if (onExportPositions != null) put(LoggingAction.EXPORT_POSITIONS, exportPositionsLabel)
        if (onShowLocationDiagnostics != null) put(LoggingAction.COMPANION, companionLabel)
    }
    val actions = sortedLoggingActions(clearLabel, uploadLabel, LocalLocale.current.platformLocale, extraLabels)
    var busy by remember { mutableStateOf(false) }
    fun action(success: Int, exclusive: Boolean = true, block: suspend () -> Unit) {
        if (exclusive && busy) return
        if (exclusive) busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                statusResource = success
            } catch (error: IOException) {
                statusResource = R.string.app_diagnostics_failed
                Toast.makeText(context, failedMessage, Toast.LENGTH_LONG).show()
            } catch (error: SecurityException) {
                statusResource = R.string.app_diagnostics_failed
                Toast.makeText(context, failedMessage, Toast.LENGTH_LONG).show()
            } finally {
                if (exclusive) busy = false
            }
        }
    }
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 40.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item {
            Text(stringResource(R.string.app_diagnostics), fontSize = 15.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        if (failed || status.isNotEmpty()) item {
            Text(if (failed) stringResource(R.string.app_diagnostics_failed) else status,
                fontSize = 11.sp, textAlign = TextAlign.Center)
        }
        items(actions, key = { it.name }) { entry ->
            when (entry) {
                LoggingAction.CLEAR -> Button(
                    onClick = { action(R.string.app_diagnostics_cleared) { diagnostics.clear() } },
                    enabled = !busy,
                    modifier = Modifier.size(width = 148.dp, height = 48.dp),
                ) {
                    Text(clearLabel, textAlign = TextAlign.Center, fontSize = 11.sp)
                }
                LoggingAction.UPLOAD -> Button(
                    onClick = onShowPackageUpload,
                    modifier = Modifier.size(width = 148.dp, height = 48.dp),
                ) {
                    Text(uploadLabel, textAlign = TextAlign.Center, fontSize = 11.sp)
                }
                LoggingAction.EXPORT_LOGS, LoggingAction.EXPORT_PACKAGE,
                LoggingAction.EXPORT_POSITIONS, LoggingAction.COMPANION -> {
                    val callback = when (entry) {
                        LoggingAction.EXPORT_LOGS -> onExportLogs
                        LoggingAction.EXPORT_PACKAGE -> onExportPackage
                        LoggingAction.EXPORT_POSITIONS -> onExportPositions
                        LoggingAction.COMPANION -> onShowLocationDiagnostics
                        else -> null
                    }
                    val exporting = when (entry) {
                        LoggingAction.EXPORT_LOGS -> exportingLogs
                        LoggingAction.EXPORT_PACKAGE -> exportingPackage
                        LoggingAction.EXPORT_POSITIONS -> exportingPositions
                        else -> false
                    }
                    Button(
                        onClick = { requireNotNull(callback).invoke() },
                        enabled = !exporting,
                        modifier = Modifier.size(width = 148.dp, height = 48.dp),
                    ) {
                        Text(requireNotNull(extraLabels[entry]), textAlign = TextAlign.Center, fontSize = 11.sp)
                    }
                }
            }
        }
        item { WearTAKBackButton(onClick = onBack) }
    }
}

@Composable
private fun DebugLocationDiagnosticsPage(
    watch: LocationDiagnosticSample,
    phone: LocationDiagnosticSample,
    enabled: Boolean,
    exportStatus: String,
    onExport: () -> Unit,
    onClear: () -> Unit,
    onMarkEntry: () -> Unit,
    onMarkExit: () -> Unit,
    onBack: () -> Unit
) {
    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 40.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item {
            Text(
                stringResource(R.string.companion_location_diagnostics),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.primary
            )
        }
        item { DiagnosticSummary("Watch", watch) }
        item { DiagnosticSummary("Phone", phone) }
        item {
            Text(
                stringResource(
                    if (enabled) R.string.companion_location_diagnostics_enabled_hint
                    else R.string.companion_location_diagnostics_disabled_hint
                ),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.onSurface
            )
        }
        item {
            Button(onClick = onMarkEntry, modifier = Modifier.size(width = 112.dp, height = 40.dp)) {
                Text("Mark Entry", fontSize = 11.sp)
            }
        }
        item {
            Button(onClick = onMarkExit, modifier = Modifier.size(width = 112.dp, height = 40.dp)) {
                Text("Mark Exit", fontSize = 11.sp)
            }
        }
        item {
            Button(onClick = onExport, modifier = Modifier.size(width = 112.dp, height = 40.dp)) {
                Text("Export", fontSize = 11.sp)
            }
        }
        item {
            Button(onClick = onClear, modifier = Modifier.size(width = 112.dp, height = 40.dp)) {
                Text("Clear", fontSize = 11.sp)
            }
        }
        if (exportStatus.isNotBlank()) item {
            Text(exportStatus, fontSize = 10.sp, textAlign = TextAlign.Center)
        }
        item { WearTAKBackButton(onClick = onBack) }
    }
}

@Composable
internal fun DiagnosticSummary(label: String, sample: LocationDiagnosticSample) {
    val ageText = sample.ageMillis?.let { "${it / 1000}s" } ?: "unknown"
    val accuracyText = sample.horizontalAccuracyMeters?.let { "%.1f m".format(it) } ?: "unknown"
    val satellitesText = if (sample.satelliteStatusSupported == true) {
        "${sample.usedSatelliteCount ?: 0}/${sample.satelliteCount ?: 0} used"
    } else "unknown"
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "$label: ${sample.quality()}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colors.primary
        )
        sample.source?.let {
            Text("Source: $it", fontSize = 10.sp, textAlign = TextAlign.Center)
        }
        Text(
            "Age $ageText; accuracy $accuracyText; $satellitesText",
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colors.onSurface
        )
        Text(sample.reason(), fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DebugInformationRow(
    row: DebugRow
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Text(
            text = row.label,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.65f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = row.value,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DebugQrPage(
    debugInfo: DebugDisplayInfo,
    onBack: () -> Unit
) {
    val qrBitmap = remember(debugInfo.debugUrl) {
        generateQrCode(
            content = debugInfo.debugUrl,
            sizePx = 500
        )
    }

    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 44.dp,
            bottom = 30.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        item {
            Text(
                text = "Scan to open",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }

        item {
            Box(
                modifier = Modifier
                    .size(172.dp)
                    .background(
                        color = Color.White,
                        shape = CircleShape
                    )
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "WearTAK debug server QR code",
                    modifier = Modifier.size(156.dp)
                )
            }
        }

        item {
            Text(
                text = "${debugInfo.ipAddress}:${debugInfo.port}",
                fontSize = 9.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.onSurface.copy(
                    alpha = 0.75f
                )
            )
        }

        item {
            WearTAKBackButton(onClick = onBack)
        }
    }
}

private fun generateQrCode(
    content: String,
    sizePx: Int
): Bitmap {
    require(content.isNotBlank()) {
        "QR code content cannot be blank"
    }

    val matrix = QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        sizePx,
        sizePx,
        mapOf(
            EncodeHintType.MARGIN to 1
        )
    )

    val pixels = IntArray(
        matrix.width * matrix.height
    )

    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            pixels[y * matrix.width + x] =
                if (matrix[x, y]) {
                    AndroidColor.BLACK
                } else {
                    AndroidColor.WHITE
                }
        }
    }

    return Bitmap.createBitmap(
        pixels,
        matrix.width,
        matrix.height,
        Bitmap.Config.ARGB_8888
    )
}

@Preview(
    device = Devices.WEAR_OS_SMALL_ROUND,
    showBackground = true
)

@Composable
private fun PreviewDebugInformationPage() {
    WearTAKCIVTheme {
        DebugInformationPage(
            debugInfo = DebugDisplayInfo(
                buildType = "release",
                gitBranch = "develop",
                gitCommit = "abc1234",
                transport = "Wi-Fi",
                ssid = "Ascent-Lab",
                ipAddress = "192.168.1.84",
                port = DEBUG_SERVER_PORT
            ),
            onBack = {},
            onShowQrCode = {},
            onShowLocationDiagnostics = {}
        )
    }
}