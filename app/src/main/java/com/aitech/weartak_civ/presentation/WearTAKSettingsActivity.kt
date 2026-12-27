package com.aitech.weartak_civ.presentation

import kotlin.math.roundToInt
import com.aitech.weartak_civ.ui.formatter.UnitFormatter
import com.aitech.weartak_civ.ui.formatter.UnitPrefs
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateListOf
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import com.aitech.weartak_civ.command.PendingServerEnrollment
import com.aitech.weartak_civ.command.ServerEnrollment
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat.getString
import androidx.core.text.isDigitsOnly
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.RevealState
import androidx.wear.compose.foundation.RevealValue
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberRevealState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.ExperimentalWearMaterialApi
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.LocalTextStyle
import androidx.wear.compose.material.MaterialTheme.colors
import androidx.wear.compose.material.Picker
import androidx.wear.compose.material.PickerState
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.SelectableChip
import androidx.wear.compose.material.SplitToggleChip
import androidx.wear.compose.material.SwipeToDismissBox
import androidx.wear.compose.material.SwipeToRevealChip
import androidx.wear.compose.material.SwipeToRevealDefaults
import androidx.wear.compose.material.SwipeToRevealPrimaryAction
import androidx.wear.compose.material.SwipeToRevealSecondaryAction
import androidx.wear.compose.material.SwipeToRevealUndoAction
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.rememberPickerState
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.aitech.weartak_civ.BLOODHOUND_PROXIMITY_INTENSITY_BASIC
import com.aitech.weartak_civ.BLOODHOUND_PROXIMITY_INTENSITY_ESCALATED
import com.aitech.weartak_civ.BLOODHOUND_PROXIMITY_INTENSITY_PERSISTENT
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.Utils.setAirplaneMode
import com.aitech.weartak_civ.data.takserver.SideloadedClientCert
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.DataRepository.SitxGroupStatus
import com.aitech.weartak_civ.events.MessageEvent
import com.aitech.weartak_civ.data.takgov.TakGovDeviceAuthorizationRepository
import com.aitech.weartak_civ.data.takgov.TakGovAccessLevel
import com.aitech.weartak_civ.data.takserver.TakServerRegistration
import com.aitech.weartak_civ.events.MessageEvent.Companion.SERVER_REMOVED
import com.aitech.weartak_civ.events.MessageEvent.Companion.SERVER_TOGGLED
import com.aitech.weartak_civ.integration.plugin.PluginCompatibilityStatus
import com.aitech.weartak_civ.integration.plugin.PluginActivityLauncher
import com.aitech.weartak_civ.integration.plugin.DittoPdlMode
import com.aitech.weartak_civ.integration.plugin.TrustedCommunityPlugin
import com.aitech.weartak_civ.integration.plugin.PluginDetectionEventBridge
import com.aitech.weartak_civ.integration.plugin.AudioDetectorPluginPolicy
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginRepositoryOutcome
import com.aitech.weartak_civ.integration.plugin.PluginUninstallRequest
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.integration.plugin.PluginViewModel
import com.aitech.weartak_civ.manager.NetworkManager
import com.aitech.weartak_civ.presentation.MainActivity.Constants.EVENT_SEND_DELAY_MS
import com.aitech.weartak_civ.presentation.MainActivity.Constants.callsign
import com.aitech.weartak_civ.presentation.MainActivity.Constants.categoryRolesEntryLists
import com.aitech.weartak_civ.presentation.MainActivity.Constants.dataRepository
import com.aitech.weartak_civ.presentation.MainActivity.Constants.device_uid
import com.aitech.weartak_civ.presentation.MainActivity.Constants.mainActivity
import com.aitech.weartak_civ.presentation.MainActivity.Constants.sitxRepo
import com.aitech.weartak_civ.presentation.MainActivity.Constants.sitxTakGroup
import com.aitech.weartak_civ.presentation.MainActivity.Constants.teamEntriesValuesList
import com.aitech.weartak_civ.presentation.MainActivity.Constants.versionNumber
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.TAG
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.allergiesOptionsList
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.bloodTypeOptionsList
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.bloodhoundIntensityOptions
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.bloodhoundIntensityOptionsDataRepo
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.outputProtocolList
import com.aitech.weartak_civ.presentation.WearTAKSettingsActivity.Constants.sexOptionsList
import com.aitech.weartak_civ.data.ProfileUnit
import com.aitech.weartak_civ.presentation.theme.WearTAKCIVTheme
import com.aitech.weartak_civ.presentation.viewmodel.SitxViewModel
import com.aitech.weartak_civ.presentation.viewmodel.TakGovLinkPhase
import com.aitech.weartak_civ.presentation.viewmodel.TakGovLinkUiState
import com.aitech.weartak_civ.presentation.viewmodel.WearTAKSettingsViewModel
import com.aitech.weartak_civ.service.SitxTakService
import com.aitech.weartak_civ.service.TAKConnectService
import com.aitech.weartak_civ.service.TAKConnectService.Companion.TAK_SERVER_CONNECTED_STRING
import com.aitech.weartak_civ.service.TAKConnectService.Companion.TAK_SERVER_CONNECTING_STRING
import com.aitech.weartak_civ.service.TAKConnectService.Companion.TAK_SERVER_DISCONNECTED_STRING
import com.aitech.weartak_civ.service.sitx.SitxServiceCommand
import com.aitech.weartak_civ.service.sitx.SitxServiceCommandBus
import com.aitech.weartak_civ.service.sitx.SitxServiceEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.compose
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus
import java.time.Year
import kotlin.Int
import kotlin.String

class WearTAKSettingsActivity : ComponentActivity() {
    companion object Constants {
        const val EXTRA_OPEN_NETWORK_PREFERENCES = "extra_open_network_preferences"
        const val EXTRA_OPEN_SETTINGS_PAGE = "extra_open_settings_page"
        const val EXTRA_ENROLLMENT_TOKEN = "extra_enrollment_token"
        val TAG = "WearTAK-" + WearTAKSettingsActivity::class.java.simpleName
        val callsignState = MutableLiveData<String>("")
        val licenseState = MutableLiveData<String>("")
        val sexOptionsList : List<Int> = listOf(
            (R.string.n_a),
            (R.string.male),
            (R.string.female)
        )
        val bloodTypeOptionsList : List<Int> = listOf(
            (R.string.n_a),
            (R.string.a),
            (R.string.a_negative),
            (R.string.b),
            (R.string.b_negative),
            (R.string.ab),
            (R.string.ab_negative),
            (R.string.o),
            (R.string.o_negative))
        val allergiesOptionsList : List<Int> = listOf(
            (R.string.n_a),
            (R.string.antibiotics),
            (R.string.anti_inflammatory_ibuprofen),
            (R.string.antiseizure),
            (R.string.aspirin),
            (R.string.insulin),
            (R.string.muscle_relaxers),
            (R.string.sulfa_drugs))
        val bloodhoundIntensityOptions: List<Int> = listOf(
            (R.string.bloodhound_proximity_intensity_basic),
            (R.string.bloodhound_proximity_intensity_escalated),
            (R.string.bloodhound_proximity_intensity_persistent)
        )
        val bloodhoundIntensityOptionsDataRepo: List<String> = listOf(
            BLOODHOUND_PROXIMITY_INTENSITY_BASIC,
            BLOODHOUND_PROXIMITY_INTENSITY_ESCALATED,
            BLOODHOUND_PROXIMITY_INTENSITY_PERSISTENT
        )
        val outputProtocolList = listOf(
            (R.string.udp))

    }
    private var enrollmentToken by mutableStateOf<String?>(null)
    private var shortcutRoute by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        enrollmentToken = intent.getStringExtra(EXTRA_ENROLLMENT_TOKEN)
        shortcutRoute = settingsShortcutRoute(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.aitech.weartak_civ.integration.plugin.DittoMeshPermissions.observe(
            this, (application as com.aitech.weartak_civ.WearTakApplication).pluginManager
        )
        Log.i(TAG, "WearTAKSettingsActivity onCreate()")
        enrollmentToken = intent.getStringExtra(EXTRA_ENROLLMENT_TOKEN)
        shortcutRoute = settingsShortcutRoute(intent)
//        WearTAKSettingsActivity.Constants.settingsActivity = this
        enableEdgeToEdge()
        setContent {
            val sitxVm: SitxViewModel = viewModel()
            val settingsVm: WearTAKSettingsViewModel = viewModel ()
            val pluginVm: PluginViewModel = viewModel ()
            WearTAKCIVTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    WearTAKSettingsNav(
                        settingsVm = settingsVm,
                        sitxVm = sitxVm,
                        pluginVm = pluginVm,
                        openNetworkPreferences = intent.getBooleanExtra(
                            EXTRA_OPEN_NETWORK_PREFERENCES,
                            false
                        ),
                        enrollmentToken = enrollmentToken,
                        openSettingsPage = shortcutRoute,
                        onEnrollmentHandled = { enrollmentToken = null },
                        onExit = { finish() }
                    )
                }
            }
        }
    }
}

@Composable
fun WearTAKSettingsNav(
    settingsVm: WearTAKSettingsViewModel,
    sitxVm: SitxViewModel,
    pluginVm: PluginViewModel,
    openNetworkPreferences: Boolean = false,
    openSettingsPage: String? = null,
    enrollmentToken: String? = null,
    onEnrollmentHandled: () -> Unit = {},
    onExit: () -> Unit
) {
    val navController = rememberSwipeDismissableNavController()
    val context = LocalContext.current
    var handledShortcut by rememberSaveable { mutableStateOf<String?>(null) }
//    var selectedCategoryAndRoleIndex by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // collect license from data repo so we can see if it changes.
    val licenseKey by dataRepository.getLicense.collectAsState(initial = "License")
    val savedCallsign by settingsVm.savedCallsign.collectAsState()
    val savedTeam by settingsVm.savedTeam.collectAsState()
    val savedRole by settingsVm.savedRole.collectAsState()
    val takGovLinkState by settingsVm.takGovLinkState.collectAsState()
    val phoneManagedSettings by settingsVm.savedPhoneManagedSettings.collectAsState()
    val selectedLocationInput by dataRepository.getLocationInput.collectAsState(initial = null)
    val locationInputStatus by dataRepository.locationInputStatus.collectAsState()

    val savedBirthYear by settingsVm.savedBirthYear.collectAsState()
    val savedHeightFeet by settingsVm.savedHeightFeet.collectAsState()
    val savedHeightInches by settingsVm.savedHeightInches.collectAsState()
    val savedWeight by settingsVm.savedWeight.collectAsState()
    val savedSex by settingsVm.savedSex.collectAsState()
    val savedBloodType by settingsVm.savedBloodType.collectAsState()
    val savedAllergies by settingsVm.savedAllergies.collectAsState()
    val savedUserType by settingsVm.savedUserType.collectAsState()

    val savedUniformWaistSize by settingsVm.savedUniformWaistSize.collectAsState()
    val savedStrideLength by settingsVm.savedStrideLength.collectAsState()
    val savedUniformPantsLength by settingsVm.savedUniformPantsLength.collectAsState()
    val savedLoadoutWeight by settingsVm.savedLoadoutWeight.collectAsState()

    val enableDynamicReporting by settingsVm.savedEnableDynamicReporting.collectAsState()
    val selfPliReportingEnabled by settingsVm.savedSelfPliReportingEnabled.collectAsState()
    val constantReportingInterval by settingsVm.savedConstantReportingInterval.collectAsState()
    val stationaryReportingInterval by settingsVm.savedStationaryReportingInterval.collectAsState()
    val onFootReportingInterval by settingsVm.savedOnFootReportingInterval.collectAsState()
    val vehicleReportingInterval by settingsVm.savedVehicleReportingInterval.collectAsState()
    val whileAlertingReportingInterval by settingsVm.savedWhileAlertingReportingInterval.collectAsState()

    val enableWifi by settingsVm.savedEnableWifiBatteryOptimization.collectAsState()
    val enableAllWifi by settingsVm.savedEnableAllWifiBatteryOptimization.collectAsState()
    var displaySecondaryText = when {
        enableWifi && enableAllWifi -> getString(context, R.string.all_wifi_connections)
        enableWifi && !enableAllWifi -> getString(context, R.string.some_wifi_connections)
        else -> getString(context, R.string.no_wifi_connections)
    }
    val wifiSsidList by settingsVm.savedWifiSsidList.collectAsState()

    val enablePhysiologicalServices by settingsVm.savedEnablePhysiologicalServices.collectAsState()
    val takServerList by settingsVm.savedTakServerList.collectAsState()

    val enableMulticast by settingsVm.savedEnableMulticast.collectAsState()
    val enableTakEndpoint by settingsVm.savedEnableTakEndpoint.collectAsState()
    val multicastAddress by settingsVm.savedMulticastAddress.collectAsState()
    val multicastProtocol by settingsVm.savedMulticastProtocol.collectAsState()
    val multicastPort by settingsVm.savedMulticastPort.collectAsState()

    val enableSitx by settingsVm.savedEnableSitx.collectAsState()
    val sitxUrl by settingsVm.savedSitxTakUrl.collectAsState()
    val sitxGroup by settingsVm.savedSitxGroup.collectAsState()
    val sitxGroupsList by settingsVm.savedSitxGroupList.collectAsState()
    val sitxGroupStatus by settingsVm.sitxGroupStatus.collectAsState()
    val sitxEvent by settingsVm.lastSitxEvent.collectAsState()

    val enableCompanionAppService by settingsVm.savedEnableCompanionAppService.collectAsState()
    val enableChatCommands by settingsVm.savedEnableChatCommands.collectAsState()
    val enableSensorManager by settingsVm.savedEnableSensorManager.collectAsState()
    var enrollPrefill by remember { mutableStateOf<ServerEnrollment?>(null) }
    LaunchedEffect(enrollmentToken) {
        if (enrollmentToken != null) {
            PendingServerEnrollment.take(enrollmentToken)?.let {
                enrollPrefill = it
                navController.navigate("new_server_screen") { launchSingleTop = true }
            }
            onEnrollmentHandled()
        }
    }
    val enableSmsAlerts by settingsVm.savedEnableSmsForAlerts.collectAsState()
    val smsNumberList by settingsVm.savedSmsNumbersList.collectAsState()

    val enableBatteryAlerts by settingsVm.savedEnableBatteryAlerts.collectAsState()
    val batteryWarning by settingsVm.savedBatteryWarning.collectAsState()
    val batteryAlert by settingsVm.savedBatteryAlert.collectAsState()
    val enablePhysioAlerts by settingsVm.savedEnablePhysiologicalAlerts.collectAsState()
    val enablePassivityAlert by settingsVm.savedEnablePassivityAlert.collectAsState()
    val passivityTimeouts by settingsVm.savedPassivityTimeouts.collectAsState()
    val enableEnvironmentalAlerts by settingsVm.savedEnableEnvironmentalAlerts.collectAsState()
    val highHrThreshold by settingsVm.savedRestingHrHighAlertBpmThreshold.collectAsState()
    val highHrWarningLength by settingsVm.savedHighRestingHrWarningThresholdLength.collectAsState()
    val highHrAlertLength by settingsVm.savedHighRestingHrAlertThresholdLength.collectAsState()
    val lowHrThreshold by settingsVm.savedRestingHrLowAlertBpmThreshold.collectAsState()
    val lowHrWarningLength by settingsVm.savedLowRestingHrWarningThresholdLength.collectAsState()
    val lowHrAlertLength by settingsVm.savedLowRestingHrAlertThresholdLength.collectAsState()
    val exertionWarningThreshold by settingsVm.savedExertionThresholdWarning.collectAsState()
    val exertionWarningLength by settingsVm.savedExertionWarningThresholdLength.collectAsState()
    val exertionAlertThreshold by settingsVm.savedExertionThresholdAlert.collectAsState()
    val exertionAlertLength by settingsVm.savedExertionAlertThresholdLength.collectAsState()

    val isDevMode by settingsVm.savedEnableWearTakDevMode.collectAsState()
    val networkPreferencesLocked by settingsVm.savedNetworkPreferencesLocked.collectAsState()
    val phoneManagedNotice = stringResource(R.string.phone_managed_by_paired_phone)
    val networkLockedNotice = stringResource(R.string.network_settings_locked)
    val showPhoneManagedNotice = {
        Toast.makeText(
            context,
            phoneManagedNotice,
            Toast.LENGTH_SHORT
        ).show()
    }
    val enableImmersionAlerts by settingsVm.savedEnableImmersionAlerts.collectAsState()
    val enableLowAtmPressureAlert by settingsVm.savedEnableLowAtmPressureAlert.collectAsState()
    val lowAtmPressureAlertThreshold by settingsVm.savedLowAtmPressureAlertThreshold.collectAsState()
    val enableHighAtmPressureAlert by settingsVm.savedEnableHighAtmPressureAlert.collectAsState()
    val vibrateIncomingAlerts by settingsVm.savedVibrateIncomingAlerts.collectAsState()
    val highAtmPressureAlertThreshold by settingsVm.savedHighAtmPressureAlertThreshold.collectAsState()

    val enableBloodhoundProximityVibration by settingsVm.savedEnableBloodhoundProximityVibration.collectAsState()
    val bloodhoundProximityRadius by settingsVm.savedBloodhoundProximityRadiusMeters.collectAsState()
    val bloodhoundProximityIntensity by settingsVm.savedBloodhoundProximityIntensity.collectAsState()

    val pluginList by pluginVm.plugins.collectAsState()
    val dittoConnection by (context.applicationContext as com.aitech.weartak_civ.WearTakApplication)
        .pluginManager.dittoReadyConnection.collectAsStateWithLifecycle()
    val dittoModeFlow = remember(dittoConnection) {
        dittoConnection?.dittoPdlMode ?: kotlinx.coroutines.flow.MutableStateFlow<DittoPdlMode?>(null)
    }
    val dittoMode by dittoModeFlow.collectAsStateWithLifecycle()
    val dittoMeshFlow = remember(dittoConnection) {
        dittoConnection?.dittoMeshStatus ?: kotlinx.coroutines.flow.MutableStateFlow<
            com.aitech.weartak_civ.integration.plugin.DittoMeshStatus?
        >(null)
    }
    val dittoMeshStatus by dittoMeshFlow.collectAsStateWithLifecycle()
    val dittoPermissionAttempted by com.aitech.weartak_civ.integration.plugin.DittoMeshPermissions
        .attempted.collectAsStateWithLifecycle()
    val dittoPermissionRecovery = dittoMeshStatus?.let {
        it.needsRecovery || (it.canPrompt && dittoPermissionAttempted)
    } == true
    val dittoSubtitle = when (dittoMode) {
        DittoPdlMode.COMMUNITY -> stringResource(R.string.community_pdl)
        DittoPdlMode.PRIVATE -> stringResource(R.string.ditto_private_pdl)
        DittoPdlMode.NOT_CONFIGURED -> stringResource(R.string.ditto_pdl_not_configured)
        null -> null
    }
    val settingsLifecycle = LocalLifecycleOwner.current
    DisposableEffect(settingsLifecycle, dittoConnection) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) dittoConnection?.refreshDittoPdlMode()
        }
        settingsLifecycle.lifecycle.addObserver(observer)
        dittoConnection?.refreshDittoPdlMode()
        onDispose { settingsLifecycle.lifecycle.removeObserver(observer) }
    }

    val enableGunshotDetection by settingsVm.savedEnableOnnxGunshotService.collectAsState()
    val gunshotTriggerThreshold by settingsVm.savedOnnxGunshotTriggerThresholdPercent.collectAsState()
    val enableUasDetection by settingsVm.savedEnableOnnxUasService.collectAsState()
    val uasTriggerThreshold by settingsVm.savedOnnxUasTriggerThresholdPercent.collectAsState()
    val wearTakInfo by settingsVm.wearTakInfo.collectAsState()

    LaunchedEffect(phoneManagedSettings, networkPreferencesLocked) {
        val route = navController.currentDestination?.route.orEmpty()
        val identityOrReportingRoute = route in setOf(
            "my_callsign",
            "my_team",
            "my_role",
            "role_category_screen/{index}",
            "reporting_strategy",
            "reporting_strategy_select",
            "constant_reporting_interval_screen",
            "stationary_reporting_interval_screen",
            "on_foot_reporting_interval_screen",
            "vehicle_reporting_interval_screen",
            "while_alerting_reporting_interval_screen"
        )
        val serverRoute = route in setOf(
            "tak_servers",
            "new_server_screen",
            "edit_server_screen/{index}"
        )
        if (phoneManagedSettings && identityOrReportingRoute) {
            navController.navigate("callsign_and_device_preferences") {
                popUpTo("settings_screen") { inclusive = false }
                launchSingleTop = true
            }
        } else if (serverRoute && (phoneManagedSettings || networkPreferencesLocked)) {
            val destination = if (networkPreferencesLocked) "settings_screen" else "network_preferences"
            navController.navigate(destination) {
                popUpTo("settings_screen") { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(openNetworkPreferences, openSettingsPage) {
        val route = openSettingsPage ?: "network_preferences".takeIf { openNetworkPreferences }
        if (route != null && route != handledShortcut) {
            handledShortcut = route
            navController.navigate(route)
        }
    }

    SwipeDismissableNavHost(
        modifier = Modifier.automationRoot("settings"),
        navController = navController,
        startDestination = "settings_screen"
    ) {
        composable("settings_screen") {
            val entries = mainPreferenceEntries(context)
            val rootSwipeState = rememberSwipeToDismissBoxState()
            LaunchedEffect(rootSwipeState.currentValue) {
                if (rootSwipeState.currentValue == SwipeToDismissValue.Dismissed) {
                    onExit()
                }
            }

            SwipeToDismissBox(state = rootSwipeState) { isBackground ->
                if (!isBackground) {
                    WearTAKPageWithBackArrow(
                        stringResource(R.string.main_prefs_title),
                        {
                            itemsIndexed(entries) { _, (route, title) ->
                                if (route == "network_preferences" && networkPreferencesLocked) {
                                    WearTAKLockedTitleChip(
                                        title = title,
                                        lockedState = stringResource(R.string.locked),
                                        onClick = {
                                            Toast.makeText(
                                                context,
                                                networkLockedNotice,
                                                Toast.LENGTH_SHORT
                                            ).apply {
                                                setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, 50)
                                            }.show()
                                        }
                                    )
                                } else {
                                    WearTAKTitleChip(
                                        title = title,
                                        route = route,
                                        fitTitle = route == "callsign_and_device_preferences",
                                        enabled = if (route == "admin_preferences" || route == "debug_tools") isDevMode else true,
                                        navController = navController
                                    )
                                }
                            }
                            item {
                                WearTAKDebugVersionText(
                                    wearTakInfo = wearTakInfo,
                                    devModeEnabled = isDevMode,
                                    settingsVm = settingsVm
                                )
                            }
                        },
                        navController,
                        true,
                        onExit
                    )
                }
            }
        }
        //Callsign and Device Settings vvv
        composable("callsign_and_device_preferences") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.main_callsign_device_prefs),
                singleLineTitle = true,
                columnContent = {
                    item {
                        if (phoneManagedSettings) {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.my_callsign),
                                lockedState = "${savedCallsign} • ${stringResource(R.string.phone_managed)}",
                                onClick = showPhoneManagedNotice
                            )
                        } else {
                            WearTAKTitleChipWithState(
                                route = "my_callsign",
                                title = stringResource(R.string.my_callsign),
                                state = savedCallsign,
                                navController = navController
                            )
                        }
                    }
                    item {
                        if (phoneManagedSettings) {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.my_role),
                                lockedState = "${savedRole} • ${stringResource(R.string.phone_managed)}",
                                onClick = showPhoneManagedNotice
                            )
                        } else {
                            WearTAKTitleChipWithState(
                                route = "my_role",
                                title = stringResource(R.string.my_role),
                                state = savedRole,
                                navController = navController
                            )
                        }
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "my_takgov_link",
                            title = stringResource(R.string.my_takgov_link),
                            state = takGovLinkState.linked,
                            formatState = { linked ->
                                val statusString = when {
                                    linked == true &&
                                        takGovLinkState.accessLevel == TakGovAccessLevel.MIL ->
                                        R.string.takgov_linked_mil
                                    linked == true &&
                                        takGovLinkState.accessLevel == TakGovAccessLevel.CIV ->
                                        R.string.takgov_linked_civ
                                    linked == true -> R.string.takgov_linked
                                    linked == false -> R.string.takgov_unlinked
                                    else -> R.string.takgov_link_checking
                                }
                                stringResource(statusString)
                            },
                            navController = navController
                        )
                    }
                    item {
                        if (phoneManagedSettings) {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.my_team),
                                lockedState = "${savedTeam} • ${stringResource(R.string.phone_managed)}",
                                onClick = showPhoneManagedNotice
                            )
                        } else {
                            WearTAKTitleChipWithState(
                                route = "my_team",
                                title = stringResource(R.string.my_team),
                                state = savedTeam,
                                navController = navController
                            )
                        }
                    }
                    item {
                    WearTAKTitleChip(
                        route = "my_user_metrics",
                        title = stringResource(R.string.my_user_metrics),
                        navController = navController
                    )}
                    item {
                        HomeShortcutLayoutToggle()
                    }
                    item {
                        WearTAKToggleChip(
                            testTag = "settings_physiological_services",
                            checkedLive = enablePhysiologicalServices,
                            onCheckedChange = { settingsVm.storeEnablePhysiologicalServices(it) },
                            title = stringResource(R.string.physiological_monitoring),
                            singleLineTitle = true,
                        )
                    }
                    item {
                        if (phoneManagedSettings) {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.reporting_strategy),
                                lockedState = "${constantReportingInterval}s • ${stringResource(R.string.phone_managed)}",
                                onClick = showPhoneManagedNotice
                            )
                        } else {
                            WearTAKTitleChip(
                                route = "reporting_strategy",
                                title = stringResource(R.string.reporting_strategy),
                                navController = navController
                            )
                        }
                    }
                    if (phoneManagedSettings) {
                        item {
                            WearTAKTitleChipWithState(
                                route = "save_batt_on_wifi",
                                title = stringResource(R.string.wifi_interval_label),
                                navController = navController,
                                state = displaySecondaryText,
                            )
                        }
                    }
                },
                navController = navController,
            )
        }
        composable("my_callsign") {
            if (phoneManagedSettings) {
                WearTAKPageWithBackArrow(
                    stringResource(R.string.my_callsign),
                    columnContent = {
                        item {
                            WearTAKLockedTitleChip(
                                title = savedCallsign,
                                lockedState = stringResource(R.string.phone_managed),
                                onClick = showPhoneManagedNotice
                            )
                        }
                    },
                    navController = navController
                )
            } else {
                WearTAKStringEntryPage(
                    navController = navController,
                    label = stringResource(R.string.callsign),
                    item = savedCallsign,
                    confirmFunction = {
                        settingsVm.storeCallsign(it)
                    },
                )
            }
        }
        composable("my_team") {
            if (phoneManagedSettings) {
                WearTAKPageWithBackArrow(
                    stringResource(R.string.my_team),
                    columnContent = {
                        item {
                            WearTAKLockedTitleChip(
                                title = savedTeam,
                                lockedState = stringResource(R.string.phone_managed),
                                onClick = showPhoneManagedNotice
                            )
                        }
                    },
                    navController = navController
                )
            } else {
                WearTAKSelectionPage(
                    settingsVm.findTeamIndex(savedTeam),
                    stringResource(R.string.my_team),
                    navController,
                    teamEntriesValuesList.ltEntries,
                    { settingsVm.storeTeam(it) }
                )
            }
        }
        composable("my_role") {
            if (phoneManagedSettings) {
                WearTAKPageWithBackArrow(
                    stringResource(R.string.my_role),
                    columnContent = {
                        item {
                            WearTAKLockedTitleChip(
                                title = savedRole,
                                lockedState = stringResource(R.string.phone_managed),
                                onClick = showPhoneManagedNotice
                            )
                        }
                    },
                    navController = navController
                )
            } else {
                WearTAKPageWithBackArrow(
                    stringResource(R.string.my_role),
                    {
                        itemsIndexed(categoryRolesEntryLists) { index, lrCategory ->
                            run {
                                WearTAKTitleChip(
                                    title = lrCategory.category,
                                    route = "role_category_screen/$index",
                                    navController = navController
                                )
                            }
                        }
                    },
                    navController,
                )
            }
        }
        composable("my_takgov_link") {
            TakGovLinkPage(
                navController = navController,
                state = takGovLinkState,
                onStartLinking = settingsVm::beginTakGovLink,
                onCancelLinking = settingsVm::cancelTakGovLink,
                onRemoveLink = settingsVm::removeTakGovLink,
            )
        }
        composable(
            "role_category_screen/{index}",
            arguments = listOf(navArgument("index") { type = NavType.IntType })
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: -1
            var selectedCategoryAndRoleIndex by remember {
                mutableStateOf(settingsVm.findRoleSelectionFromString(savedRole))
            }
            val categoryRoleListSetting = categoryRolesEntryLists.getOrNull(index)
            val roleList = categoryRoleListSetting?.roles.orEmpty()
            if (phoneManagedSettings) {
                WearTAKPageWithBackArrow(
                    stringResource(R.string.my_role),
                    columnContent = {
                        item {
                            WearTAKLockedTitleChip(
                                title = savedRole,
                                lockedState = stringResource(R.string.phone_managed),
                                onClick = showPhoneManagedNotice
                            )
                        }
                    },
                    navController = navController
                )
            } else {
                WearTAKDoubleSelectionPage(
                    navController = navController,
                    categoryIndex = index,
                    selectedCategoryAndRoleIndex = selectedCategoryAndRoleIndex,
                    onRoleSelected =  { selectedCategoryAndRoleIndex = it },
                    title = stringResource(R.string.role) + "-" + categoryRoleListSetting?.category,
                    list = roleList,
                    confirmFunctionCategory = { selection ->
                        val entry = categoryRolesEntryLists[selection.first]

                        selectedCategoryAndRoleIndex = selection

                        settingsVm.storeRoleCategory(entry.category)
                        settingsVm.storeRole(entry.roles[selection.second])
                    }
                )
            }
        }
        composable("my_user_metrics") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.my_user_metrics),
                columnContent = {
                    userMetricsEntries(context).forEach { (route, title) ->
                        item { WearTAKTitleChip(route = route, title = title, navController = navController) }
                    }
                },
                navController,
            )
        }
        composable("medical_profile_batdok") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.medical_profile_batdok),
                columnContent = {
                    medicalProfileEntries(context).forEach { (route, title) ->
                        item {
                            when (route) {
                                "birth_year" -> WearTAKTitleChipWithState(
                                    route, title, savedBirthYear, navController = navController)
                                "height" -> WearTAKTitleChipWithState(
                                    route, title, savedHeightFeet, navController = navController,
                                    formatState = { "${savedHeightFeet ?: 0}'" + savedHeightInches + "''" })
                                "weight" -> WearTAKTitleChipWithState(
                                    route, title, savedWeight, navController = navController,
                                    formatState = { value -> "${value ?: 0} lbs" })
                                "sex" -> WearTAKTitleChipWithState(
                                    route, title, savedSex, navController = navController)
                                "blood_type" -> WearTAKTitleChipWithState(
                                    route, title, savedBloodType, navController = navController)
                                "allergies" -> WearTAKTitleChipWithState(
                                    route, title, savedAllergies, navController = navController,
                                    formatState = { value ->
                                        value.takeIf { it!!.isNotEmpty() }?.joinToString(", ") { it }
                                            ?: "None"
                                    })
                                "user_type" -> WearTAKTitleChipWithState(
                                    route, title,
                                    ProfileUnit.fromStored(savedUserType)?.let { stringResource(it.labelRes) }
                                        ?: stringResource(R.string.unit_legacy_value, savedUserType),
                                    navController = navController)
                                else -> error("Unknown medical profile route: $route")
                            }
                        }
                    }
                },
                navController,
            )
        }
        composable("birth_year") {
            WearTAKIntEntryPage(
                navController,
                savedBirthYear,
                stringResource(R.string.birth_year),
                Year.now().value,
                1900,
                context,
                { settingsVm.storeYearOfBirth(it) }
            )
        }
        composable("height") {
            WearTAKPicker(
                title = stringResource(R.string.height),
                navController = navController,
                columnOneState = savedHeightFeet,
                columnTwoState = savedHeightInches,
                columnOneAmount = 8,
                columnTwoAmount = 12,
                columnOneText = "'",
                columnTwoText = "''",
                onClickConfirmOne = {
                   val columnOneIndex = settingsVm.findPickerIndex(dataName = savedHeightFeet, picker = it)
                    settingsVm.storePhysiologicalMetricHeightFeet(columnOneIndex+1)
                },
                onClickConfirmTwo = {
                    val columnTwoIndex = settingsVm.findPickerIndex(dataName = savedHeightFeet, picker = it)
                    settingsVm.storePhysiologicalMetricHeightInches(columnTwoIndex)
                }
            )
        }
        composable("weight") {
            WearTAKIntEntryPage(
                navController,
                savedWeight,
                stringResource(R.string.weight),
                1000,
                0,
                context,
                { settingsVm.storeWeight(it) }
            )
        }
        composable("sex") {
            val sexList = sexOptionsList.map { stringResource(id = it) }

            WearTAKSelectionPage(
                settingsVm.findRadioIndex(savedSex, sexList),
                stringResource(R.string.sex),
                navController,
                sexList,
                { settingsVm.storeSex(it) }
            )
        }
        composable("blood_type") {
            val bloodTypeList = bloodTypeOptionsList.map { stringResource(id = it) }

            WearTAKSelectionPage(
                settingsVm.findRadioIndex(savedBloodType, bloodTypeList),
                stringResource(R.string.blood_type),
                navController,
                bloodTypeList,
                { settingsVm.storeBloodType(it) }
            )
        }
        composable("allergies") {
            val allergiesList = allergiesOptionsList.map { stringResource(id = it) }

            WearTAKMultipleSelectionPage(
                stringResource(R.string.allergies),
                navController,
                savedAllergies,
                allergiesList,
                { settingsVm.storeAllergies(it) },
            )
        }
        composable("user_type") {
            WearTAKUnitSelectionPage(savedUserType, navController) {
                settingsVm.storeUserType(it.storageValue)
            }
        }
        composable("gait_tracking") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.gait_tracking),
                columnContent = {
                    gaitTrackingEntries(context).forEach { (route, title) ->
                        val value = when (route) {
                            "uniform_waist_size" -> savedUniformWaistSize
                            "stride_length" -> savedStrideLength
                            "uniform_pants_length" -> savedUniformPantsLength
                            "loadout_weight" -> savedLoadoutWeight
                            else -> error("Unknown gait tracking route: $route")
                        }
                        item {
                            WearTAKTitleChipWithState(
                                route = route, title = title, state = value, navController = navController,
                                formatState = { number ->
                                    if (route == "loadout_weight") "${number ?: 0} lbs" else "${number ?: 0}''"
                                },
                            )
                        }
                    }
                },
                navController,
            )
        }
        composable("uniform_waist_size") {
            WearTAKIntEntryPage(
                navController,
                savedUniformWaistSize,
                stringResource(R.string.uniform_waist_size),
                1000,
                0,
                context,
                { settingsVm.storeUniformWaistSize(it) }
            )
        }
        composable("stride_length") {
            WearTAKIntEntryPage(
                navController,
                savedStrideLength,
                stringResource(R.string.stride_length),
                1000,
                0,
                context,
                { settingsVm.storeStrideLength(it) }
            )
        }
        composable("uniform_pants_length") {
            WearTAKIntEntryPage(
                navController,
                savedUniformPantsLength,
                stringResource(R.string.uniform_pants_length),
                1000,
                0,
                context,
                { settingsVm.storeUniformPantsLength(it) }
            )
        }
        composable("loadout_weight") {
            WearTAKIntEntryPage(
                navController,
                savedLoadoutWeight,
                stringResource(R.string.loadout_weight),
                1000,
                0,
                context,
                { settingsVm.storeLoadoutWeight(it) }
            )
        }

        composable("reporting_strategy") {
            val reportingLocale = LocalConfiguration.current.locales[0]
            WearTAKPageWithBackArrow(
                stringResource(R.string.reporting_strategy),
                columnContent = {
                    item {
                        if (phoneManagedSettings) {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.location_input),
                                lockedState = stringResource(R.string.phone_managed),
                                onClick = showPhoneManagedNotice
                            )
                        } else {
                            WearTAKTitleChipWithState(
                                route = "location_input",
                                title = stringResource(R.string.location_input),
                                navController = navController,
                                state = selectedLocationInput,
                                formatState = {
                                    selectedLocationInput?.let { stringResource(it.label) }
                                        ?: stringResource(R.string.location_input_unavailable)
                                }
                            )
                        }
                    }
                    item { ReportingLoggingSetting(onShowDetails = { navController.navigate("reporting_logging") }) }
                    if (phoneManagedSettings) {
                        item {
                            WearTAKLockedTitleChip(
                                title = stringResource(R.string.reporting_strategy_choice),
                                lockedState = "${if (selfPliReportingEnabled) formatReportingInterval(constantReportingInterval, reportingLocale) else stringResource(R.string.disabled)} • ${stringResource(R.string.phone_managed)}",
                                onClick = showPhoneManagedNotice
                            )
                        }
                    } else {
                        item {
                            WearTAKTitleChipWithState(
                                route = "reporting_strategy_select",
                                title = stringResource(R.string.reporting_strategy_choice),
                                navController = navController,
                                state = selfPliReportingEnabled,
                                formatState = {
                                    if (!selfPliReportingEnabled) {
                                        stringResource(R.string.disabled)
                                    } else if (enableDynamicReporting) {
                                        stringResource(R.string.reporting_dynamic_short)
                                    } else {
                                        stringResource(R.string.reporting_constant_short)
                                    }
                                }
                            )
                        }
                        item {
                            Spacer(Modifier.height(5.dp))
                        }
                        if (selfPliReportingEnabled && enableDynamicReporting) {
                            reportingIntervalEntries(context).forEach { (route, title) ->
                                val interval = when (route) {
                                    "while_alerting_reporting_interval_screen" -> whileAlertingReportingInterval
                                    "on_foot_reporting_interval_screen" -> onFootReportingInterval
                                    "stationary_reporting_interval_screen" -> stationaryReportingInterval
                                    "vehicle_reporting_interval_screen" -> vehicleReportingInterval
                                    else -> error("Unknown reporting interval route: $route")
                                }
                                item { WearTAKTitleChipWithState(
                                    route = route, title = title, state = interval, navController = navController,
                                    secondaryMaxLines = 4,
                                    formatState = { formatReportingInterval(it ?: 0, reportingLocale) },
                                ) }
                            }
                        } else if (selfPliReportingEnabled) {
                            item { WearTAKTitleChipWithState(
                                route = "constant_reporting_interval_screen",
                                title = stringResource(R.string.constant_reporting_interval),
                                state = constantReportingInterval, navController = navController,
                                secondaryMaxLines = 4,
                                formatState = { formatReportingInterval(it ?: 0, reportingLocale) },
                            ) }
                        }
                    }
                    item {
                        WifiBatteryOptimizationChip(
                            enabled = enableWifi,
                            allNetworks = enableAllWifi,
                            networkNames = wifiSsidList.map { it.name },
                            onCheckedChange = settingsVm::storeEnableWifiBatteryOptimization,
                            onClick = { navController.navigate("save_batt_on_wifi") },
                        )
                    }
                },
                navController,
            )
        }
        composable("reporting_logging") {
            LoggingScreen(navController)
        }
        composable("location_input") {
            if (phoneManagedSettings) {
                WearTAKPageWithBackArrow(stringResource(R.string.location_input), columnContent = {
                    item { WearTAKLockedTitleChip(
                        title = stringResource(R.string.location_input),
                        lockedState = stringResource(R.string.phone_managed),
                        onClick = showPhoneManagedNotice
                    ) }
                }, navController)
            } else {
                LocationInputSettingsPage(selectedLocationInput, locationInputStatus,
                    navController) { dataRepository.storeLocationInput(it) }
            }
        }
        composable("reporting_strategy_select") {
            ReportingStrategySelectionPage(navController, selfPliReportingEnabled, enableDynamicReporting,
                settingsVm::storeReportingStrategy)
        }
        composable(
            "constant_reporting_interval_screen") {
            ReportingIntervalEntryPage(
                navController,
                constantReportingInterval,
                stringResource(R.string.constant_reporting_interval),
                confirmFunction = { settingsVm.storeConstantReportingInterval(it) }
            )
        }
        composable(
            "stationary_reporting_interval_screen") {
            ReportingIntervalEntryPage(
                navController,
                stationaryReportingInterval,
                stringResource(R.string.stationary_reporting_interval),
                confirmFunction = { settingsVm.storeStationaryReportingInterval(it) }
            )
        }
        composable(
            "on_foot_reporting_interval_screen") {
            ReportingIntervalEntryPage(
                navController,
                onFootReportingInterval,
                stringResource(R.string.on_foot_reporting_interval),
                confirmFunction = { settingsVm.storeOnFootReportingInterval(it) }
            )
        }
        composable(
            "vehicle_reporting_interval_screen") {
            ReportingIntervalEntryPage(
                navController,
                vehicleReportingInterval,
                stringResource(R.string.vehicle_reporting_interval),
                confirmFunction = { settingsVm.storeVehicleReportingInterval(it) }
            )
        }
        composable(
            "while_alerting_reporting_interval_screen") {
            ReportingIntervalEntryPage(
                navController,
                whileAlertingReportingInterval,
                stringResource(R.string.while_alerting_reporting_interval),
                confirmFunction = { settingsVm.storeWhileAlertingReportingInterval(it) }
            )
        }
        composable(
            "save_batt_on_wifi"
        ){
            val radioOptions = listOf(stringResource(R.string.all_wifi_connections), stringResource(R.string.no_wifi_connections), stringResource(R.string.some_wifi_connections))
            val index =  settingsVm.findRadioIndex(displaySecondaryText, radioOptions)
            var selectedRadioIndex by remember { mutableStateOf(index) }
            val scrollState = rememberScalingLazyListState()
            val scope = rememberCoroutineScope()

            WearTAKPageWithBackArrow(
                title = stringResource(R.string.wifi_interval_label),
                columnContent = {
                    item {
                        Text(
                            text = stringResource(R.string.slows_update_rate_on_enabled_wifi_networks),
                            textAlign = TextAlign.Center,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier
                                .padding(bottom = 16.dp)
                                .padding(horizontal = 10.dp)
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.optimize_on),
                            textAlign = TextAlign.Left,
                            modifier = Modifier
                                .padding(bottom = 3.dp)
                                .padding(horizontal = 10.dp)
                        )
                    }
                    itemsIndexed(radioOptions){index, ltItem ->
                        run {
                            WearTAKSelectableChip(
                                selected = index == selectedRadioIndex,
                                onClick = { selectedRadioIndex = index;
                                    if (selectedRadioIndex == 2 /* Some wifi connections */) {
                                        settingsVm.storeEnableWifiBatteryOptimization(true)
                                        settingsVm.storeEnableAllWifiBatteryOptimization(false)
                                        scope.launch {it.animateScrollToItem(radioOptions.size + 2) }
                                    } else if (selectedRadioIndex == 0 /* all wifi connections */) {
                                        settingsVm.storeEnableWifiBatteryOptimization(true)
                                        settingsVm.storeEnableAllWifiBatteryOptimization(true)
                                    } else {
                                        settingsVm.storeEnableWifiBatteryOptimization(false)
                                        settingsVm.storeEnableAllWifiBatteryOptimization(false)
                                    }
                                    displaySecondaryText = radioOptions[selectedRadioIndex]

                                },
                                title = ltItem,
                                list = radioOptions
                            )
                        }
                    }
                    if (selectedRadioIndex == 2 /* some wifi connections */) {
                        item {
                        Spacer(Modifier.height(5.dp))
                            }
                        item {
                            WearTAKTitleChip(
                                title = stringResource(R.string.edit_optimized_wifi_connections),
                                route = "wifi_ssid_screen",
                                navController = navController
                            )
                        }
                    }
                },
                navController = navController,
            )
        }
        composable(
            "wifi_ssid_screen"
        ) {
            WearTAKPageWithBackArrow(
                title = stringResource(R.string.enabled_wifi_connections),
                titleAction = {
                    WearTAKTitleAddButton(
                        contentDescription = stringResource(R.string.add_network),
                        modifier = Modifier.testTag("wifi_network_add"),
                        onClick = { navController.navigate("new_wifi_ssid_setting_screen") { launchSingleTop = true } },
                    )
                },
                columnContent = {
                    item {
                        LazyColumn(
                            modifier = Modifier
                                .height(100.dp)
                        ) {
                            Log.d(TAG, "SSID List = $wifiSsidList")
                            itemsIndexed(wifiSsidList) { index, wifiSsidItem ->
                                WearTAKSwipeToRevealChip(
                                    onPrimaryActionClick = {
                                        Log.d(TAG, "Remove wifiSsidItem ($wifiSsidItem)")
                                        val mutableWifiSsidList = wifiSsidList.toMutableList()
                                        mutableWifiSsidList.removeAt(index)
                                        settingsVm.storeWifiSsidList(mutableWifiSsidList.toList())
                                    },
                                    onSecondaryActionClick = {
                                        navController.navigate("edit_wifi_ssid_setting_screen/$index")
                                    },
                                    chipType = {
                                        WearTAKTitleChip(
                                            title = wifiSsidItem.name,
                                            route = "edit_wifi_ssid_setting_screen/$index",
                                            onClick = {
                                                it.first.launch { it.second.animateTo(targetValue = RevealValue.RightRevealing) }
                                            },
                                            navController = navController
                                        )
                                    },
                                )
                            }


                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                },
                navController = navController,
            )
        }
        composable(
            "new_wifi_ssid_setting_screen") {
            val newSsidString by remember{ mutableStateOf("")}

            WearTAKStringEntryPage(
                navController = navController,
                item = newSsidString,
                label = stringResource(R.string.wifi_ssid),
                confirmFunction = {
                    val mutableWifiSsidList = wifiSsidList.toMutableList()
                    mutableWifiSsidList.add(DataRepository.WifiSsidItem(it))
                    settingsVm.storeWifiSsidList(mutableWifiSsidList.toList())
                    Log.d(TAG, "storing wifiSsidList: $wifiSsidList")
                }
            )
        }
        composable(
            "edit_wifi_ssid_setting_screen/{index}",
            arguments = listOf(navArgument("index") { type = NavType.IntType })
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: -1
            Log.d(TAG, "edit_wifi_ssid_setting_screen index: $index")
            WearTAKStringEntryPage(
                navController = navController,
                item = wifiSsidList.getOrNull(index)?.name.orEmpty(),
                label = stringResource(R.string.wifi_ssid),
                confirmFunction = {
                    val mutableWifiSsidList = wifiSsidList.toMutableList()
                    mutableWifiSsidList[index] = DataRepository.WifiSsidItem(it)
                    settingsVm.storeWifiSsidList(mutableWifiSsidList.toList())
                }
            )
        }
        //Callsign and Device Settings ^^^

        //Network Settings vvv
        composable("network_preferences") {
            val runtimeDetails by settingsVm.takServerRuntimeDetails.collectAsStateWithLifecycle()
            val offBodyWaiting by TAKConnectService.offBodyTakWaiting.collectAsStateWithLifecycle()
            val statuses = runtimeDetails.associate { detail ->
                val status by detail.connectionStatusLiveData.observeAsState(TAK_SERVER_DISCONNECTED_STRING)
                detail.serverId to status
            }
            val takSummary = takServerCountSummary(context, takServerCounts(
                enableTakEndpoint,
                takServerList.map { it.isEnabled to (statuses[it.serverId] ?: TAK_SERVER_DISCONNECTED_STRING) },
                offBodyWaiting,
            ), enableTakEndpoint)
            val pluginToggles by pluginVm.connectivityToggles.collectAsStateWithLifecycle()
            val dittoNetworkEnabled by pluginVm.dittoNetworkEnabled.collectAsStateWithLifecycle()
            val dittoPolicyLoaded by pluginVm.dittoNetworkPolicyLoaded.collectAsStateWithLifecycle()
            val dittoPolicyMigrationFailed by pluginVm.dittoNetworkPolicyMigrationFailed.collectAsStateWithLifecycle()
            val pluginRouteStatuses by pluginVm.connectionStatuses.collectAsStateWithLifecycle()
            val companionStatus = companionPluginStatus(enableCompanionAppService)
            val enabledLabel = stringResource(R.string.enabled)
            val disabledLabel = stringResource(R.string.disabled)
            val takIndicator = TakServerIndicator.resolve(
                hasServer = takServerList.isNotEmpty(),
                masterEnabled = enableTakEndpoint,
                anyConnected = takServerList.any {
                    it.isEnabled && statuses[it.serverId] == TAK_SERVER_CONNECTED_STRING
                },
            )
            val pluginRows = pluginList.mapNotNull { plugin ->
               val isDitto = plugin.packageName == TrustedCommunityPlugin.PACKAGE
               if (!plugin.isLoaded && !(isDitto && plugin.isEnabled)) return@mapNotNull null
                val toggle = pluginToggles[plugin.packageName]
                val routes = pluginRouteStatuses[plugin.packageName].orEmpty().values
               if (isDitto) {
                    val subtitle = when {
                        !dittoPolicyLoaded -> stringResource(R.string.ditto_network_policy_pending)
                        !dittoNetworkEnabled -> stringResource(R.string.ditto_network_off_unconfirmed)
                        else -> pluginNetworkSubtitle(true, disabledLabel, enabledLabel, dittoSubtitle,
                            if (routes.isNotEmpty()) pluginRouteSummary(routes) else null)
                    }
                   return@mapNotNull NetworkConnectivityRow(
                        "plugin:${plugin.packageName}", plugin.title, subtitle,
                        dittoPolicyLoaded && dittoNetworkEnabled,
                       pluginVm::setDittoNetworkEnabled,
                       statusDescription = subtitle,
                       pluginIcon = plugin.icon,
                        toggleAvailable = dittoPolicyLoaded || dittoPolicyMigrationFailed,
                   )
               }
                if (toggle == null && routes.isEmpty()) return@mapNotNull null
                val enabled = toggle?.enabled != false
                NetworkConnectivityRow("plugin:${plugin.packageName}", plugin.title,
                    pluginNetworkSubtitle(
                        enabled, disabledLabel, enabledLabel,
                        dittoSubtitle.takeIf { plugin.packageName == TrustedCommunityPlugin.PACKAGE },
                        if (routes.isNotEmpty()) pluginRouteSummary(routes) else null,
                    ), enabled,
                    { if (toggle != null) pluginVm.setConnectivityEnabled(plugin.packageName, toggle, it) },
                    pluginIcon = plugin.icon, toggleAvailable = toggle != null)
            }
            val entries = (listOf(
                NetworkConnectivityRow("tak", stringResource(takServerSettingsTitle(takServerList.size)), takSummary,
                    enableTakEndpoint, settingsVm::storeEnableTakEndpoint, iconRes = takIndicator.drawable),
                NetworkConnectivityRow("multicast", stringResource(R.string.tak_sa_multicast), "", enableMulticast, {}),
                NetworkConnectivityRow("sitx", stringResource(R.string.sitx_tak),
                    sitxMainNetworkStatus(enableSitx)?.let { stringResource(it) }.orEmpty(),
                    enableSitx, settingsVm::storeEnableSitx),
                NetworkConnectivityRow("companion", stringResource(R.string.companion_app), "",
                    enableCompanionAppService, settingsVm::storeEnableCompanionAppService,
                    statusDescription = companionStatus),
            ) + pluginRows).alphabetizedConnections(LocalConfiguration.current.locales[0])
            WearTAKPageWithBackArrow(
                stringResource(R.string.main_network_prefs),
                columnContent = {
                    entries.forEach { row ->
                        item(key = row.key) {
                            when (row.key) {
                                "multicast" -> MulticastNetworkPreference(
                                    enabled = enableMulticast,
                                    phoneManagedSettings = phoneManagedSettings,
                                    networkPreferencesLocked = networkPreferencesLocked,
                                    onCheckedChange = settingsVm::storeEnableMulticast,
                                    navController = navController,
                                    showPhoneManagedNotice = showPhoneManagedNotice
                                )
                                else -> NetworkConnectivityChip(
                                    row = row,
                                    networkPreferencesLocked = networkPreferencesLocked,
                                    phoneManagedSettings = phoneManagedSettings,
                                    navigate = { navController.navigate(it) },
                                    showPhoneManagedNotice = showPhoneManagedNotice,
                                    showNetworkLockedNotice = {
                                        Toast.makeText(context, networkLockedNotice, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                },
                navController,
            )
        }
        composable("tak_servers") {
            val runtimeDetails by settingsVm.takServerRuntimeDetails.collectAsStateWithLifecycle()
            val offBodyWaiting by TAKConnectService.offBodyTakWaiting.collectAsStateWithLifecycle()
            val disconnectedStatus = remember { androidx.lifecycle.MutableLiveData(TAK_SERVER_DISCONNECTED_STRING) }
            WearTAKPageWithBackArrow(
                stringResource(takServerSettingsTitle(takServerList.size)),
                {
                    itemsIndexed(
                        takServerList.alphabetizedServerEntries { it.name },
                        key = { _, entry -> entry.value.serverId ?: entry.index }
                    ) { _, (index, takServerItem) ->
                        val serverTag = "tak_server_${com.aitech.weartak_civ.data.takserver.TakServerId.normalizeOrNull(takServerItem.serverId) ?: index}"
                        var takServerChecked by remember(takServerItem.serverId, takServerItem.isEnabled) {
                            mutableStateOf(takServerItem.isEnabled)
                        }
                        val takServerStatus by (runtimeDetails
                            .firstOrNull { it.serverId == takServerItem.serverId }
                            ?.connectionStatusLiveData ?: disconnectedStatus)
                            .observeAsState(initial = TAK_SERVER_DISCONNECTED_STRING)
                        val runtimeDetail = runtimeDetails.firstOrNull { it.serverId == takServerItem.serverId }
                        val noFailure = remember {
                            androidx.lifecycle.MutableLiveData<com.aitech.weartak_civ.data.takserver.TakConnectionFailure?>(null)
                        }
                        val failure by (runtimeDetail?.connectionFailureLiveData ?: noFailure).observeAsState()
                        Log.d(TAG, "index($index): takServerChecked($takServerChecked)")
                        Column {
                        WearTAKSwipeToRevealChip(
                            testTag = serverTag,
                            onPrimaryActionClick = {
                                Log.d(
                                    TAG,
                                    "Remove TAK server serverId=${takServerItem.serverId} " +
                                        "address=${takServerItem.address}:${takServerItem.port}"
                                )
                                val mutableTakServerList = takServerList.toMutableList()
                                mutableTakServerList.removeAt(index)
                                settingsVm.storeTakServerList(mutableTakServerList.toList())
                                Log.d(TAG, "onPrimaryActionClick index($index): REMOVE")
                                settingsVm.removeTakServerItem(takServerItem)
                                Handler(Looper.getMainLooper()).postDelayed({
                                    EventBus.getDefault().post(
                                        MessageEvent(SERVER_REMOVED, index)
                                    )
                                }, EVENT_SEND_DELAY_MS)
                            },
                            onSecondaryActionClick = {
                                navController.navigate("edit_server_screen/$index")
                            },
                            chipType = {
                                WearTAKSplitToggleChip(
                                    appIcon = {
                                        Image(
                                            painter = if (takServerStatus == TAK_SERVER_CONNECTED_STRING) painterResource(
                                                R.drawable.tak_server_connected
                                            ) else if (takServerStatus == TAK_SERVER_CONNECTING_STRING) painterResource(
                                                R.drawable.tak_server_connecting
                                            ) else painterResource(R.drawable.tak_server_disconnected),
                                            contentDescription = takServerRowIconDescription(
                                                takServerChecked, enableTakEndpoint, takServerStatus, offBodyWaiting
                                            )?.let { stringResource(it) },
                                            modifier = Modifier
                                                .size(16.dp)
                                                .padding(end = 2.dp),
                                        )
                                    },
                                    title = takServerItem.name,
                                    fitOrWrapTitle = true,
                                    minTitleFontSize = 7.sp,
                                    label = takServerRowStatusLabel(
                                        takServerChecked, enableTakEndpoint, takServerStatus, offBodyWaiting
                                    )?.let { stringResource(it) },
                                    checked = takServerChecked,
                                    modifier = Modifier.testTag("${serverTag}_toggle"),
                                    onCheckedChange = {
                                        Log.d(TAG, "onCheckedChange index($index): $it")
                                        takServerChecked = it
                                        Log.d(
                                            TAG,
                                            "index($index): takServerChecked($takServerChecked)"
                                        )
                                        takServerList[index].isEnabled = it
                                        val mutableTakServerList =
                                            takServerList.toMutableList()
                                        mutableTakServerList.get(index).isEnabled = it
                                        settingsVm.updateTakServerItem(index, takServerItem)
                                        Handler(Looper.getMainLooper()).postDelayed({
                                            EventBus.getDefault().post(
                                                MessageEvent(SERVER_TOGGLED, index)
                                            )
                                        }, EVENT_SEND_DELAY_MS)
                                    },
                                    onClick = { navController.navigate("edit_server_screen/$index") },
                                )
                            },
                        )
                        if (enableTakEndpoint && takServerChecked &&
                            takServerStatus == TAKConnectService.TAK_SERVER_CONNECTION_FAILED_STRING &&
                            failure?.untrustedServerCa == true) {
                            Text(stringResource(R.string.ca_trust_untrusted))
                            ServerCaImportAction(!phoneManagedSettings && !networkPreferencesLocked) {
                                navController.navigate("edit_server_screen/$index?importCa=true")
                            }
                        }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                },
                navController,
                screenTag = "tak_servers",
                titleAction = {
                    WearTAKTitleAddButton(
                        modifier = Modifier.testTag("tak_server_add"),
                        contentDescription = stringResource(R.string.add_tak_server),
                        onClick = {
                            navController.navigate("new_server_screen") { launchSingleTop = true }
                        }
                    )
                },
            )
        }

        composable("new_server_screen"){
            val isNetworkConnected = remember { mutableStateOf(false) }
            val prefill = remember { enrollPrefill }
            DisposableEffect(Unit) { onDispose { enrollPrefill = null } }
            var name by remember { mutableStateOf(prefill?.name.orEmpty()) }
            var address by remember { mutableStateOf(prefill?.address.orEmpty()) }
            var port by remember { mutableStateOf(prefill?.port?.toString() ?: "8089") }
            var username by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var validationAttempted by remember { mutableStateOf(false) }
            val validationError = stringResource(R.string.please_enter_valid_values_for_all_fields)
            var isP12Cert = false
            val serverSettingsChanged = remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val certStatus = rememberSideloadedCertStatus(address)
            val credentialsOptional = certStatus is SideloadedClientCert.Status.Found
            var caCertificate by remember(address, port) { mutableStateOf<String?>(null) }

            WearTAKPageWithConfirmCancel(
                screenTag = "tak_server_add_form",
                title = stringResource(R.string.new_server),
                columnContent = {
                    item {
                        name = WearTAKOutlinedTextField(
                            string = name,
                            fieldId = R.id.tak_server_name,
                            accessibilityError = validationError.takeIf { validationAttempted && name.isBlank() },
                            label = stringResource(R.string.connection_name),
                            keyboardType = KeyboardType.Text
                        ).text
                    }
                    item {
                        address = WearTAKOutlinedTextField(
                            string = address,
                            fieldId = R.id.tak_server_address,
                            accessibilityError = validationError.takeIf { validationAttempted && address.isBlank() },
                            label = stringResource(R.string.address_url),
                            keyboardType = KeyboardType.Text
                        ).text
                    }
                    item {
                        port = WearTAKOutlinedTextField(
                            string = port,
                            fieldId = R.id.tak_server_port,
                            accessibilityError = validationError.takeIf { validationAttempted && port.toIntOrNull() !in 1..65535 },
                            label = stringResource(R.string.port),
                            keyboardType = KeyboardType.Number,
                        ).text
                    }
                    if (certStatus != SideloadedClientCert.Status.None) {
                        item { SideloadedCertNotice(certStatus) }
                    }
                    item {
                        username = WearTAKOutlinedTextField(
                            string = username,
                            fieldId = R.id.tak_server_username,
                            accessibilityError = validationError.takeIf { validationAttempted && !credentialsOptional && username.isBlank() },
                            label = stringResource(
                                if (credentialsOptional) R.string.username_optional else R.string.username
                            ),
                            keyboardType = KeyboardType.Text
                        ).text
                    }
                    item {
                        password = WearTAKOutlinedTextField(
                            string = password,
                            fieldId = R.id.tak_server_password,
                            accessibilityError = validationError.takeIf { validationAttempted && !credentialsOptional && password.isBlank() },
                            label = stringResource(
                                if (credentialsOptional) R.string.password_optional else R.string.password
                            ),
                            keyboardType = KeyboardType.Text
                        ).text
                    }
                    item {
                        ServerCaTrustSettings(address, port, caCertificate,
                            enabled = !phoneManagedSettings && !networkPreferencesLocked,
                            onChange = { caCertificate = it })
                    }
                    item { Spacer(modifier = Modifier.height(10.dp)) }
                },
                navController = navController,
                onClickCancel = {},
                onClickConfirm = {
                    validationAttempted = true
                    if (serverFormIsValid(name, address, port, username, password, credentialsOptional)) {
                        val takServerItem = DataRepository.TakServerItem(true, name, address.trim(), port.toInt(),
                            isP12Cert, username, password, "", "")
                        settingsVm.saveAndRegisterTakServer(takServerItem,
                            caTrust = WearTAKSettingsViewModel.CaTrustChange(caCertificate))
                        serverSettingsChanged.value = true
                    } else {
                        Toast.makeText(
                            mainActivity,
                            mainActivity.getString(R.string.please_enter_valid_values_for_all_fields), Toast.LENGTH_LONG).show()
                    }
                },
                loadingDialogBehavior = {
                    if (serverSettingsChanged.value) {
                        val registration by settingsVm.serverRegistrationState.collectAsStateWithLifecycle()
                        WearTAKRegistrationDialogs(registration, serverSettingsChanged, navController,
                            takServerList, !phoneManagedSettings && !networkPreferencesLocked)
                    }
                }
            )
        }
        composable(
            "edit_server_screen/{index}?importCa={importCa}",
            arguments = listOf(
                navArgument("index") { type = NavType.IntType },
                navArgument("importCa") { type = NavType.BoolType; defaultValue = false },
            )
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: -1
            Log.d(TAG, "edit_server_screen index: $index")
            Log.d(TAG, "Edited TAK server list size=${takServerList.size}")
            var editProposal by remember(index) {
                mutableStateOf<com.aitech.weartak_civ.service.AdbServerEditProposal.Proposal?>(null)
            }
            var stagedIdentityMigration by rememberSaveable(index) { mutableStateOf(false) }
            var proposalResolved by remember(index) { mutableStateOf(false) }
            LaunchedEffect(index) {
                editProposal = takServerList.getOrNull(index)?.let {
                    com.aitech.weartak_civ.service.AdbServerEditProposal.take(context, it)
                }
                if (editProposal != null) stagedIdentityMigration = true
                proposalResolved = true
            }
            if (!proposalResolved) return@composable
            var name by remember { mutableStateOf(takServerList.getOrNull(index)?.name.orEmpty()) }
            var address by remember { mutableStateOf(editProposal?.address ?: takServerList.getOrNull(index)?.address.orEmpty()) }
            var port by remember { mutableStateOf(editProposal?.port?.toString() ?: takServerList.getOrNull(index)?.port.toString().orEmpty()) }
            var username by remember { mutableStateOf(takServerList.getOrNull(index)?.username.orEmpty()) }
            var password by remember { mutableStateOf(takServerList.getOrNull(index)?.password.orEmpty()) }
            var validationAttempted by remember { mutableStateOf(false) }
            val validationError = stringResource(R.string.please_enter_valid_values_for_all_fields)
            var isP12Cert by remember { mutableStateOf(takServerList.get(index)?.isP12Cert ?: false) }
            val serverConnSettingsChanged = remember { mutableStateOf(false) }
            val runtimeDetails by settingsVm.takServerRuntimeDetails.collectAsStateWithLifecycle()
            val offBodyWaiting by TAKConnectService.offBodyTakWaiting.collectAsStateWithLifecycle()
            val disconnectedStatus = remember { androidx.lifecycle.MutableLiveData(TAK_SERVER_DISCONNECTED_STRING) }
            val savedServer = remember(index) { takServerList.getOrNull(index)?.copy() }
            val endpointChanged = savedServer != null && port.toIntOrNull()?.let {
                com.aitech.weartak_civ.data.takserver.TakServerEndpointMigration.changed(savedServer, address, it)
            } == true
            var migrateIdentity by remember(savedServer?.serverId, address, port) { mutableStateOf(false) }
            val savedMigrationError by settingsVm.endpointMigrationError.collectAsStateWithLifecycle()
            val migrationError = savedMigrationError?.takeIf {
                it.serverId == savedServer?.serverId && it.address == address.trim() && it.port == port.toIntOrNull()
            }?.message
            val runtimeDetail = runtimeDetails.firstOrNull { it.serverId == savedServer?.serverId }
            val noFailure = remember {
                androidx.lifecycle.MutableLiveData<com.aitech.weartak_civ.data.takserver.TakConnectionFailure?>(null)
            }
            val connectionFailure by (runtimeDetail?.connectionFailureLiveData ?: noFailure).observeAsState()
            val connectionStatus by (runtimeDetails
                .firstOrNull { it.serverId == savedServer?.serverId }
                ?.connectionStatusLiveData ?: disconnectedStatus)
                .observeAsState(TAK_SERVER_DISCONNECTED_STRING)
            val certStatus = rememberSideloadedCertStatus(address)
            val credentialsOptional = migrateIdentity || certStatus is SideloadedClientCert.Status.Found
            var caCertificate by remember(address, port) { mutableStateOf<String?>(null) }
            var originalCa by remember(address, port) { mutableStateOf<String?>(null) }
            var caLoaded by remember(address, port) { mutableStateOf(false) }
            var caLoadFailed by remember(address, port) { mutableStateOf(false) }
            LaunchedEffect(savedServer?.serverId, address, port) {
                try {
                    val id = savedServer?.serverId ?: return@LaunchedEffect
                    val validPort = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return@LaunchedEffect
                    val ca = dataRepository.getApprovedServerCa(id, address, validPort)
                    originalCa = ca
                    caCertificate = ca
                    caLoaded = true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Unable to load approved server CA", e)
                    caLoadFailed = true
                }
            }
            Log.d(TAG, "serverSettingsChanged=${serverConnSettingsChanged.value}")

            val importCa = backStackEntry.arguments?.getBoolean("importCa") == true
            val caTrustSettings: @Composable () -> Unit = {
                if (caLoadFailed) Text(stringResource(R.string.ca_trust_load_error))
                ServerCaTrustSettings(address, port, caCertificate,
                    enabled = caLoaded && !phoneManagedSettings && !networkPreferencesLocked,
                    failure = connectionFailure.takeIf {
                        address == savedServer?.address && port == savedServer?.port?.toString()
                    },
                    importOnOpen = importCa,
                    onChange = { caCertificate = it })
            }
            WearTAKPageWithConfirmCancel(
                screenTag = "tak_server_edit_form",
                title = stringResource(R.string.edit_server),
                titleAction = {
                    if (savedServer != null) {
                        TakServerDeleteAction(
                            serverName = savedServer.name,
                            enabled = !phoneManagedSettings && !networkPreferencesLocked,
                            onDelete = {
                                val currentIndex = takServerList.indexOfFirst {
                                    if (savedServer.serverId != null) it.serverId == savedServer.serverId
                                    else it == savedServer
                                }
                                if (currentIndex >= 0 && !phoneManagedSettings && !networkPreferencesLocked) {
                                    settingsVm.removeTakServerItem(takServerList[currentIndex]) {
                                        EventBus.getDefault().post(MessageEvent(SERVER_REMOVED, currentIndex))
                                    }
                                    navController.popBackStack()
                                }
                            },
                        )
                    }
                },
                columnContent = {
                    // Compose recovery before offscreen form fields so its review opens immediately.
                    if (importCa) item { caTrustSettings() }
                    if (stagedIdentityMigration) {
                        item { Text(stringResource(R.string.endpoint_migration_adb_proposal)) }
                    }
                    item {
                        Text(
                            stringResource(takServerStatusLabel(
                                enableTakEndpoint && savedServer?.isEnabled == true,
                                connectionStatus, offBodyWaiting)),
                            style = MaterialTheme.typography.caption2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(5.dp),
                        )
                    }
                    item {
                        name = WearTAKOutlinedTextField(
                            string = name,
                            fieldId = R.id.tak_server_name,
                            accessibilityError = validationError.takeIf { validationAttempted && name.isBlank() },
                            label = stringResource(R.string.connection_name),
                            keyboardType = KeyboardType.Text
                        ).text
                    }
                    if (endpointChanged) {
                        item {
                            WearTAKToggleChip(
                                checkedLive = migrateIdentity,
                                onCheckedChange = { migrateIdentity = it },
                                title = stringResource(R.string.endpoint_migration_title),
                                enabled = !phoneManagedSettings && !networkPreferencesLocked,
                            )
                        }
                        item { Text(stringResource(R.string.endpoint_migration_hint)) }
                        if (migrateIdentity && validationAttempted && caCertificate == null) {
                            item { Text(stringResource(R.string.endpoint_migration_ca_required)) }
                        }
                        if (migrateIdentity) {
                            migrationError?.let { error -> item { Text(stringResource(error)) } }
                        }
                    }
                    if (isP12Cert) {
                        item {
                            address = WearTAKOutlinedTextField(
                                string = address,
                                fieldId = R.id.tak_server_address,
                                accessibilityError = validationError.takeIf { validationAttempted && address.isBlank() },
                                label = stringResource(R.string.address_url),
                                keyboardType = KeyboardType.Text
                            ).text
                        }
                        item {
                            port = WearTAKOutlinedTextField(
                                string = port,
                                fieldId = R.id.tak_server_port,
                                accessibilityError = validationError.takeIf { validationAttempted && port.toIntOrNull() !in 1..65535 },
                                label = stringResource(R.string.port),
                                keyboardType = KeyboardType.Number
                            ).text
                        }
                    } else {
                        item {
                            address = WearTAKOutlinedTextField(
                                string = address,
                                fieldId = R.id.tak_server_address,
                                accessibilityError = validationError.takeIf { validationAttempted && address.isBlank() },
                                label = stringResource(R.string.address_url),
                                keyboardType = KeyboardType.Text
                            ).text
                        }
                        item {
                            port = WearTAKOutlinedTextField(
                                string = port,
                                fieldId = R.id.tak_server_port,
                                accessibilityError = validationError.takeIf { validationAttempted && port.toIntOrNull() !in 1..65535 },
                                label = stringResource(R.string.port),
                                keyboardType = KeyboardType.Number
                            ).text
                        }
                        if (certStatus != SideloadedClientCert.Status.None) {
                            item { SideloadedCertNotice(certStatus) }
                        }
                        if (!migrateIdentity) item {
                            username = WearTAKOutlinedTextField(
                                string = username,
                                fieldId = R.id.tak_server_username,
                                accessibilityError = validationError.takeIf { validationAttempted && !credentialsOptional && username.isBlank() },
                                label = stringResource(
                                    if (credentialsOptional) R.string.username_optional else R.string.username
                                ),
                                keyboardType = KeyboardType.Text
                            ).text
                        }
                        if (!migrateIdentity) item {
                            password = WearTAKOutlinedTextField(
                                string = password,
                                fieldId = R.id.tak_server_password,
                                accessibilityError = validationError.takeIf { validationAttempted && !credentialsOptional && password.isBlank() },
                                label = stringResource(
                                    if (credentialsOptional) R.string.password_optional else R.string.password
                                ),
                                keyboardType = KeyboardType.Text
                            ).text
                        }
                    }
                    if (isP12Cert) {
                        item {
                            Text(
                                text = stringResource(R.string.using_client_certificate),
                                textAlign = TextAlign.Center,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(5.dp)
                            )
                        }
                    }
                    if (!importCa) item { caTrustSettings() }
                    item {Spacer(modifier = Modifier.height(10.dp))}
                },
                navController = navController,
                onClickCancel = { Log.d(TAG, "EditServerPage Settings NOT saved")
                   },
                onClickConfirm = confirm@{
                    if (migrateIdentity && serverConnSettingsChanged.value) return@confirm
                    validationAttempted = true
                    if (requiresExplicitEndpointMigration(endpointChanged, migrateIdentity, isP12Cert,
                            username, password, stagedIdentityMigration = stagedIdentityMigration)) {
                        Toast.makeText(mainActivity, mainActivity.getString(R.string.endpoint_migration_required),
                            Toast.LENGTH_LONG).show()
                        return@confirm
                    }
                    if (caLoaded && serverFormIsValid(name, address, port, username, password, isP12Cert || credentialsOptional)) {
                        if (migrateIdentity && endpointChanged) {
                            if (caCertificate == null) {
                                Toast.makeText(mainActivity, mainActivity.getString(R.string.endpoint_migration_ca_required),
                                    Toast.LENGTH_LONG).show()
                            } else {
                                settingsVm.migrateTakServerEndpoint(requireNotNull(savedServer),
                                    name, address.trim(), port.toInt(), caCertificate)
                                serverConnSettingsChanged.value = true
                            }
                            return@confirm
                        }
                        val takServerDetails = takServerList.get(index)
                        Log.d(TAG, "EditServerPage: onClickConfirm all settings good")
                        Log.d(
                            TAG,
                            "TAK server edit serverId=${takServerDetails.serverId} " +
                                "name=$name address=$address:$port isP12=$isP12Cert"
                        )
                        if (name != takServerDetails.name || address != takServerDetails.address || port != takServerDetails.port.toString() ||
                            username != takServerDetails.username || password != takServerDetails.password ||
                            isP12Cert != takServerDetails.isP12Cert || caCertificate != originalCa) {
                            if (name == takServerDetails.name) {
                                // Name is same, so something else in address, port, username, or password has changed
                                serverConnSettingsChanged.value = true
                                Log.d(TAG, "serverConnSettingsChanged set to true")
                            } else { // Name is different
                                if (address != takServerDetails.address || port.toInt() != takServerDetails.port ||
                                    username != takServerDetails.username || password != takServerDetails.password ||
                                    isP12Cert != takServerDetails.isP12Cert || caCertificate != originalCa) {
                                    // Apart from name, something else is different
                                    serverConnSettingsChanged.value = true
                                    Log.d(TAG, "serverConnSettingsChanged set to true with name being different")
                                }
                            }
                            val changedTakServerDetail: DataRepository.TakServerItem =
                                if (isP12Cert == true) {
                                    takServerDetails.copy(name = name, address = address.trim(), port = port.toInt(), isP12Cert = isP12Cert)
                                } else {
                                    takServerDetails.copy(name = name, address = address.trim(), port = port.toInt(), isP12Cert = isP12Cert,
                                        username = username, password = password, p12Cert = "", p12CertPassword = "")
                                }

                            if (serverConnSettingsChanged.value) {
                                settingsVm.saveAndRegisterTakServer(changedTakServerDetail, index,
                                    WearTAKSettingsViewModel.CaTrustChange(caCertificate))
                            } else {
                                settingsVm.updateTakServerItem(index, changedTakServerDetail)
                                navController.navigate("tak_servers") {
                                    popUpTo(("tak_servers")) {
                                        inclusive = true
                                    }
                                }
                            }
                        } else {
                            Log.d(TAG, "EditServerPage onClickConfirm: nothing has changed")
                            serverConnSettingsChanged.value = false
                            navController.navigate("tak_servers") {
                                popUpTo(("tak_servers")) {
                                    inclusive = true
                                }
                            }
                        }
                    } else {
                        Toast.makeText(mainActivity, mainActivity.getString(R.string.please_enter_valid_values_for_all_fields), Toast.LENGTH_LONG).show()
                    }
                },
                loadingDialogBehavior = {
                    if (serverConnSettingsChanged.value) {
                        if (migrateIdentity && migrationError != null) {
                            LaunchedEffect(migrationError) { serverConnSettingsChanged.value = false }
                        } else {
                            val registration by settingsVm.serverRegistrationState.collectAsStateWithLifecycle()
                            WearTAKRegistrationDialogs(registration, serverConnSettingsChanged, navController,
                                takServerList, !phoneManagedSettings && !networkPreferencesLocked)
                        }
                    }
                }
            )
        }
        composable("tak_sa_multicast"){
            WearTAKPageWithBackArrow(
                title = stringResource(R.string.tak_sa_multicast),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "multicast_address",
                            title = stringResource(R.string.address),
                            state = multicastAddress,
                            navController = navController
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "multicast_port",
                            title =  stringResource(R.string.port),
                            state = multicastPort,
                            navController = navController
                        )
                    }
                },
                navController = navController,
            )
        }
        composable("multicast_address"){
            WearTAKStringEntryPage(
                navController = navController,
                item = multicastAddress,
                label =  stringResource(R.string.address),
                confirmFunction = { settingsVm.storeMulticastAddress(it) }
            ) 
        }
        composable("multicast_protocol"){
            val outputProtocol = outputProtocolList.map { stringResource(id = it) }

            WearTAKSelectionPage(
                settingsVm.findRadioIndex(multicastProtocol, outputProtocol),
                stringResource(R.string.output_protocol),
                navController,
                outputProtocol,
                { settingsVm.storeMulticastProtocol(it) }
            )
        }
        composable("multicast_port"){
            WearTAKIntEntryPage(
                navController = navController,
                item = multicastPort,
                label =  stringResource(R.string.port),
                maximum = 1000000000,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeMulticastPort(it)}
            )
        }

        composable("sitx_tak_screen") {
//            val nameSecondary = if (enableSitxService) sitxStatusText(sitxEvent) else "Service not enabled"
            val showRemoveConfigurationDialog = remember { mutableStateOf(false) }

            WearTAKPageWithBackArrow(
                title = stringResource(R.string.sitx_tak),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "sitx_tak_url_screen",
                            title = stringResource(R.string.address),
                            state = "$sitxUrl.sitx.io",
                            navController = navController
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "sitx_tak_group_screen",
                            title =  stringResource(R.string.group),
                            state = sitxGroup?.name ?: "No Group Selected",
                            navController = navController
                        )
                    }
                    //TODO: Add conditional and reauth button
                    item {
                        WearTAKTitleChipWithState(
                            route = "sitx_status_authorization_screen",
                            title =  "Sit(x) State",
                            state = settingsVm.sitxStatusText(sitxEvent),
                            navController = navController
                        )
                    }
                    item{
                        Button(
                            onClick = {
                                runBlocking {
                                    SitxServiceCommandBus.trySend(SitxServiceCommand.BeginAuth(
                                        baseUrl = sitxRepo.baseUrl.first(),
                                        clientId = sitxRepo.clientId.first() ?: "",
                                        callsign = callsign,
                                        deviceName = device_uid,
                                        deviceId = device_uid
                                    )
                                    )
                                }
                            },
                            contentPadding = PaddingValues(10.dp),
                            colors = ButtonDefaults.buttonColors(colors.primary),
                        ) {
                            Text(
                                text = "Re-Auth",
                                color = Color.Black
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = { showRemoveConfigurationDialog.value = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Red,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.remove),
                                color = Color.White
                            )
                        }
                    }
                },
                navController = navController,
            )

            WearTAKAlertDialog(
                shouldShowDialog = showRemoveConfigurationDialog,
                modifier = Modifier.wrapContentHeight(),
                icon = {
                    Icon(
                        Icons.Default.Warning,
                        modifier = Modifier.size(25.dp),
                        contentDescription = null,
                        tint = Color.LightGray
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.remove_sitx_configuration_confirmation),
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showRemoveConfigurationDialog.value = false
                            settingsVm.removeSitxConfiguration()
                        },
                        modifier = Modifier.fillMaxWidth(0.45f),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Red)
                    ) {
                        Text(
                            text = stringResource(R.string.remove),
                            color = Color.White
                        )
                    }
                },
                dismissButton = {
                    Button(
                        onClick = { showRemoveConfigurationDialog.value = false },
                        modifier = Modifier.fillMaxWidth(0.45f),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Gray)
                    ) {
                        Text(text = stringResource(R.string.dismiss))
                    }
                }
            )
        }
        composable("sitx_tak_url_screen") {
            WearTAKStringEntryPage(
                navController = navController,
                item = sitxUrl,
                label =  stringResource(R.string.address),
                confirmFunction = { settingsVm.storeSitxTakUrl(it) }
            )
        }

        composable("sitx_tak_group_screen"){
            WearTAKSitxGroupSetting(
                navController,
                sitxGroupsList,
                sitxGroup,
                sitxGroupStatus,
                settingsVm
            )
        }

        composable("sitx_status_authorization_screen") {
            WearTAKSitxStatusAuthorizationScreen(navController, sitxEvent)
        }

        composable("chat_commands") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.chat_commands),
                columnContent = {
                    item {
                        Text(stringResource(R.string.chat_commands_security_warning), modifier = Modifier.padding(8.dp))
                    }
                    item {
                        WearTAKTitleChip(
                            route = "chat_command_profiles",
                            title = stringResource(R.string.command_profiles),
                            navController = navController
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.chat_command_examples),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    itemsIndexed(
                        listOf(
                            R.string.chat_command_example_callsign,
                            R.string.chat_command_example_location_fused,
                            R.string.chat_command_example_location_gnss,
                            R.string.chat_command_example_role,
                            R.string.chat_command_example_team,
                        )
                    ) { _, example ->
                        Text(
                            text = stringResource(example),
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            softWrap = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                },
                navController,
            )
        }

        composable("chat_command_profiles") {
            CommandProfilesPage(navController)
        }
        composable("chat_command_profile/{name}") { entry ->
            CommandProfilesPage(navController, entry.arguments?.getString("name"))
        }

        composable("sensor_manager") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.sensor_manager),
                columnContent = {
                    item {
                        Text(stringResource(R.string.unfunded_request), modifier = Modifier.padding(8.dp))
                    }
                    item {
                        Text(stringResource(R.string.sensor_manager_preview), modifier = Modifier.padding(8.dp))
                    }
                    item {
                        Chip(
                            onClick = {},
                            label = { Text(stringResource(R.string.scan_sensor)) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ChipDefaults.chipColors(backgroundColor = Color.DarkGray, contentColor = Color.White)
                        )
                    }
                },
                navController,
            )
        }

        composable("sms_number_list") {
            SmsRecipientsPage(
                numbers = smsNumberList,
                navController = navController,
                onRemove = { index ->
                    settingsVm.replaceSmsNumbersIfUnchanged(
                        smsNumberList,
                        smsNumberList.toMutableList().apply { removeAt(index) },
                    ) { error -> Toast.makeText(context, error, Toast.LENGTH_LONG).show() }
                },
                onEdit = { index -> navController.navigate("edit_sms_number/$index") },
                onAdd = { navController.navigate("new_sms_number") { launchSingleTop = true } },
            )
        }
        composable("new_sms_number") {
            val invalidNumber = stringResource(R.string.sms_invalid_number)
            WearTAKStringEntryPage(
                navController = navController,
                item = "",
                label = stringResource(R.string.sms_phone_number),
                keyboardType = KeyboardType.Phone,
                validate = { if (isValidSmsNumber(it)) null else invalidNumber },
                confirmFunction = {
                    settingsVm.replaceSmsNumbersIfUnchanged(
                        smsNumberList, smsNumberList + DataRepository.SmsNumber(it.trim())
                    ) { error -> Toast.makeText(context, error, Toast.LENGTH_LONG).show() }
                }
            )
        }
        composable(
            "edit_sms_number/{index}",
            arguments = listOf(navArgument("index") { type = NavType.IntType })
        ) { entry ->
            val index = entry.arguments?.getInt("index") ?: -1
            val number = remember(entry) { smsNumberList.getOrNull(index) }
            val numberChanged = stringResource(R.string.sms_number_changed)
            val invalidNumber = stringResource(R.string.sms_invalid_number)
            WearTAKStringEntryPage(
                navController = navController,
                item = number?.telephoneNumber.orEmpty(),
                label = stringResource(R.string.sms_phone_number),
                keyboardType = KeyboardType.Phone,
                validate = {
                    when {
                        number == null || smsNumberList.getOrNull(index) != number -> numberChanged
                        !isValidSmsNumber(it) -> invalidNumber
                        else -> null
                    }
                },
                confirmFunction = { value ->
                    settingsVm.replaceSmsNumbersIfUnchanged(
                        smsNumberList,
                        smsNumberList.toMutableList().apply { this[index] = DataRepository.SmsNumber(value.trim()) }
                    ) { error -> Toast.makeText(context, error, Toast.LENGTH_LONG).show() }
                }
            )
        }
        //Network Settings ^^^

        //Alerting Settings vvv
        composable("alerting_preferences") {
            val entries = alertPreferenceEntries(context, "alerting_preferences")
            val store = remember(context.applicationContext) {
                (context.applicationContext as com.aitech.weartak_civ.WearTakApplication).manualAlertPreferences
            }
            val preferences by produceState<AlertPreferencesState>(AlertPreferencesState.Loading, store) {
                try {
                    store.preferences.collect { value = AlertPreferencesState.Ready(it) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("WearTAKSettings", "Failed to load alert preferences", e)
                    value = AlertPreferencesState.Error
                }
            }
            WearTAKPageWithBackArrow(
                stringResource(R.string.main_alerting_prefs),
                columnContent = {
                    items(entries.size) { index ->
                        val (route, label) = entries[index]
                        if (route == "manual_alert_profiles") {
                            val status = when (val current = preferences) {
                                AlertPreferencesState.Loading -> stringResource(R.string.loading)
                                AlertPreferencesState.Error -> stringResource(R.string.manual_alert_load_error)
                                is AlertPreferencesState.Ready -> stringResource(
                                    if (current.preferences.profile == com.aitech.weartak_civ.data.ManualAlertProfile.FIRE)
                                        R.string.manual_alert_profile_fire else R.string.manual_alert_profile_general
                                )
                            }
                            WearTAKTitleChipWithState(route = route, title = label, state = status, navController = navController)
                        } else if (route == "sms_alerts") {
                            SmsAlertControl(
                                enabled = enableSmsAlerts,
                                numbers = smsNumberList,
                                onToggle = settingsVm::storeEnableSmsForAlerts,
                                onClick = { navController.navigate("sms_number_list") }
                            )
                        } else if (route == "battery_alerts") {
                            BatteryAlertControl(
                                enabled = enableBatteryAlerts,
                                warning = batteryWarning,
                                alert = batteryAlert,
                                onToggle = { settingsVm.storeEnableBatteryAlerts(it) },
                                onClick = { navController.navigate("battery_alerts") },
                            )
                        } else if (route == "incoming_alert_vibration") {
                            WearTAKToggleChip(
                                testTag = "settings_incoming_alert_vibration",
                                checkedLive = vibrateIncomingAlerts,
                                onCheckedChange = settingsVm::storeVibrateIncomingAlerts,
                                title = label,
                                singleLineTitle = true,
                            )
                        } else if (route == "environmental_alerts") {
                            SettingsGroupControl(
                                title = label,
                                route = route,
                                enabled = enableEnvironmentalAlerts,
                                onToggle = settingsVm::storeEnableEnvironmentalAlerts,
                                onClick = { navController.navigate(route) },
                            )
                        } else if (route == "physiological_alerts") {
                            SettingsGroupControl(
                                title = label,
                                route = route,
                                enabled = enablePhysioAlerts,
                                onToggle = settingsVm::storeEnablePhysiologicalAlerts,
                                onClick = { navController.navigate(route) },
                            )
                        } else {
                            WearTAKTitleChip(route = route, title = label, navController = navController)
                        }
                    }
                },
                navController,
            )
        }
        composable("battery_alerts") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.battery_alerts),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "battery_warning_threshold",
                            title = stringResource(R.string.battery_warning_threshold),
                            state = batteryWarning,
                            navController = navController,
                            formatState = { value -> "$value%" }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "battery_alert_threshold",
                            title = stringResource(R.string.battery_alert_threshold),
                            state = batteryAlert,
                            navController = navController,
                            formatState = { value -> "$value%" }
                        )
                    }
                },
                navController = navController,
            )
        }
        composable("battery_warning_threshold") {
            WearTAKIntEntryPage(
                navController = navController,
                item = batteryWarning,
                label = stringResource(R.string.battery_warning_threshold),
                maximum = 100,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeBatteryThreshold(warning = true, percent = it) }
            )
        }
        composable("battery_alert_threshold") {
            WearTAKIntEntryPage(
                navController = navController,
                item = batteryAlert,
                label = stringResource(R.string.battery_alert_threshold),
                maximum = 100,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeBatteryThreshold(warning = false, percent = it) }
            )
        }
        composable("manual_alert_profiles") {
            val store = remember(context.applicationContext) {
                (context.applicationContext as com.aitech.weartak_civ.WearTakApplication).manualAlertPreferences
            }
            var retry by remember { mutableStateOf(0) }
            val preferences by produceState<AlertPreferencesState>(AlertPreferencesState.Loading, store, retry) {
                value = AlertPreferencesState.Loading
                try {
                    store.preferences.collect { value = AlertPreferencesState.Ready(it) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("WearTAKSettings", "Failed to load alert preferences", e)
                    value = AlertPreferencesState.Error
                }
            }
            when (val current = preferences) {
                is AlertPreferencesState.Ready -> ManualAlertListScreen(
                    builtInAlerts = emptyList(),
                    savedAlerts = emptyList(),
                    onAlertSelected = {},
                    onAddAlert = { false },
                    onDeleteAlert = {},
                    onCancel = { navController.popBackStack() },
                    profilePreferences = current.preferences,
                    onSelectProfile = store::selectProfile,
                    onSaveProfile = store::saveProfile,
                    profilesOnly = true,
                )
                else -> AlertPreferencesStatus(
                    error = current is AlertPreferencesState.Error,
                    onRetry = { retry++ },
                    onBack = { navController.popBackStack() },
                )
            }
        }
        composable("physiological_alerts") {
            AlertGroupDetailsPage(
                "physiological_alerts", navController, enableEnvironmentalAlerts,
                enableImmersionAlerts, settingsVm::storeEnableImmersionAlerts,
                enablePassivityAlert, settingsVm::storeEnablePassivityAlert,
            )
        }

        composable("passivity_alert") {
            val durationLocale = LocalConfiguration.current.locales[0]
            WearTAKPageWithBackArrow(
                title = stringResource(R.string.passivity_alert),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "passivity_warning_time",
                            title = stringResource(R.string.passivity_warning_time),
                            state = passivityTimeouts.warningMinutes,
                            navController = navController,
                            formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "passivity_alert_time",
                            title = stringResource(R.string.passivity_alert_time),
                            state = passivityTimeouts.alertMinutes,
                            navController = navController,
                            formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                        )
                    }
                },
                navController = navController,
            )
        }
        composable("passivity_warning_time") {
            WearTAKIntEntryPage(
                navController = navController,
                item = passivityTimeouts.warningMinutes,
                label = stringResource(R.string.passivity_warning_minutes),
                minimum = 1,
                maximum = 1439,
                context = context,
                confirmFunction = { settingsVm.storePassivityTimeout(warning = true, minutes = it) }
            )
        }
        composable("passivity_alert_time") {
            WearTAKIntEntryPage(
                navController = navController,
                item = passivityTimeouts.alertMinutes,
                label = stringResource(R.string.passivity_alert_minutes),
                minimum = 2,
                maximum = 1440,
                context = context,
                confirmFunction = { settingsVm.storePassivityTimeout(warning = false, minutes = it) }
            )
        }

        composable("heart_rate_alerts") {
            val durationLocale = LocalConfiguration.current.locales[0]
            WearTAKPageWithBackArrow(
                stringResource(R.string.heart_rate_alerts),
                columnContent = {
                    //TODO: Do we want to add resting hr?
//                    WearTAKTitleChipWithState(
//                        route = "resting_hr",
//                        title = "Resting Heart Rate ",
//                        state =
//                        navController = navController
//                    )
                    item {
                        WearTAKTitleChipWithState(
                            route = "high_resting_hr_threshold",
                            title = stringResource(R.string.high_hr_threshold),
                            state = highHrThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0}" + " " + stringResource(R.string.bpm) }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "high_resting_hr_warning_length",
                            title = stringResource(R.string.high_hr_warning_length),
                            state = highHrWarningLength,
                            navController = navController,
                            formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "high_resting_hr_alert_length",
                            title = stringResource(R.string.high_hr_alert_length),
                            state = highHrAlertLength,
                            navController = navController,
                            formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                        )
                    }
                    item {
                        Spacer(Modifier.height(10.dp))
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "low_resting_hr_threshold",
                            title = stringResource(R.string.low_hr_threshold),
                            state = lowHrThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0} bpm" }
                        )
                    }
                    item {
                    WearTAKTitleChipWithState(
                        route = "low_resting_hr_warning_length",
                        title = stringResource(R.string.low_hr_warning_length),
                        state = lowHrWarningLength,
                            navController = navController,
                        formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                    )}
                    item {
                        WearTAKTitleChipWithState(
                            route = "low_resting_hr_alert_length",
                            title = stringResource(R.string.low_hr_alert_length),
                            state = lowHrAlertLength,
                            navController = navController,
                            formatState = { value -> formatReportingInterval((value ?: 0) * 60, durationLocale) }
                        )
                    }
                },
                navController,
            )
        }
        composable("high_resting_hr_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = highHrThreshold,
                label = stringResource(R.string.high_hr_threshold),
                maximum = 300,
                minimum = 0,
                context = context,
                confirmFunction = {settingsVm.storeRestingHrHighAlertBpmThreshold(it)}
            )
        }
        composable("high_resting_hr_warning_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = highHrWarningLength,
                label = stringResource(R.string.high_hr_warning_length),
                maximumSeconds = 18000,
                minimumSeconds = 0,
                stepSeconds = 60,
                storedUnitSeconds = 60,
                confirmFunction = {settingsVm.storeHighRestingHrWarningThresholdLength(it)}
            )
        }
        composable("high_resting_hr_alert_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = highHrAlertLength,
                label = stringResource(R.string.high_hr_alert_length),
                maximumSeconds = 18000,
                minimumSeconds = 0,
                stepSeconds = 60,
                storedUnitSeconds = 60,
                confirmFunction = {settingsVm.storeHighRestingHrAlertThresholdLength(it)}
            )
        }
        composable("low_resting_hr_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = lowHrThreshold,
                label = stringResource(R.string.low_hr_threshold),
                maximum = 300,
                minimum = 0,
                context = context,
                confirmFunction = {settingsVm.storeRestingHrLowAlertBpmThreshold(it)}
            )
        }
        composable("low_resting_hr_warning_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = lowHrWarningLength,
                label = stringResource(R.string.low_hr_warning_length),
                maximumSeconds = 18000,
                minimumSeconds = 0,
                stepSeconds = 60,
                storedUnitSeconds = 60,
                confirmFunction = {settingsVm.storeLowRestingHrWarningThresholdLength(it)}
            )
        }
        composable("low_resting_hr_alert_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = lowHrAlertLength,
                label = stringResource(R.string.low_hr_alert_length),
                maximumSeconds = 18000,
                minimumSeconds = 0,
                stepSeconds = 60,
                storedUnitSeconds = 60,
                confirmFunction = {settingsVm.storeLowRestingHrAlertThresholdLength(it)}
            )
        }
        composable("exertion_alerts") {
            val durationLocale = LocalConfiguration.current.locales[0]
            WearTAKPageWithBackArrow(
                stringResource(R.string.exertion_alerts),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "exertion_warning_threshold",
                            title = stringResource(R.string.exertion_warning_threshold),
                            state = exertionWarningThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0}%" }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "exertion_warning_length",
                            title = stringResource(R.string.exertion_warning_length),
                            state = exertionWarningLength,
                            navController = navController,
                            formatState = { value -> formatReportingInterval(value ?: 0, durationLocale) }
                        )
                    }
                    item {
                    Spacer(Modifier.height(10.dp))}
                    item {
                        WearTAKTitleChipWithState(
                            route = "exertion_alert_threshold",
                            title = stringResource(R.string.exertion_alert_threshold),
                            state = exertionAlertThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0}%" }
                        )
                    }
                    item {
                        WearTAKTitleChipWithState(
                            route = "exertion_alert_length",
                            title = stringResource(R.string.exertion_alert_length),
                            state = exertionAlertLength,
                            navController = navController,
                            formatState = { value -> formatReportingInterval(value ?: 0, durationLocale) }
                        )
                    }
                },
                navController,
            )
        }
        composable("exertion_warning_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = exertionWarningThreshold,
                label = stringResource(R.string.exertion_warning_threshold),
                maximum = 201,
                minimum = 0,
                context = context,
                confirmFunction = {settingsVm.storeExertionThresholdWarning(it)}
            )
        }
        composable("exertion_warning_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = exertionWarningLength,
                label = stringResource(R.string.exertion_warning_length),
                maximumSeconds = 1201,
                minimumSeconds = 0,
                confirmFunction = {settingsVm.storeExertionWarningThresholdLength(it)}
            )
        }
        composable("exertion_alert_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = exertionAlertThreshold,
                label = stringResource(R.string.exertion_alert_threshold),
                maximum = 1201,
                minimum = 0,
                context = context,
                confirmFunction = {settingsVm.storeExertionThresholdAlert(it)}
            )
        }
        composable("exertion_alert_length"){
            ReportingIntervalEntryPage(
                navController = navController,
                item = exertionAlertLength,
                label = stringResource(R.string.exertion_alert_length),
                maximumSeconds = 1201,
                minimumSeconds = 0,
                confirmFunction = {settingsVm.storeExertionAlertThresholdLength(it)}
            )
        }
        composable("environmental_alerts") {
            val entries = alertPreferenceEntries(context, "environmental_alerts")
            WearTAKPageWithBackArrow(
                title = stringResource(R.string.environment_alerts_short),
                columnContent = {
                    items(entries.size) { index ->
                        val (route, label) = entries[index]
                        when (route) {
                            "high_pressure_threshold" -> PressureAlertSettingsChip(
                                testTag = "settings_high_pressure_alerts",
                                title = label,
                                threshold = "$highAtmPressureAlertThreshold hPa",
                                checked = enableEnvironmentalAlerts && enableHighAtmPressureAlert,
                                toggleEnabled = enableEnvironmentalAlerts,
                                onCheckedChange = settingsVm::storeEnableHighAtmPressureAlert,
                                onClick = { navController.navigate(route) },
                            )
                            "low_pressure_threshold" -> PressureAlertSettingsChip(
                                testTag = "settings_low_pressure_alerts",
                                title = label,
                                threshold = "$lowAtmPressureAlertThreshold hPa",
                                checked = enableEnvironmentalAlerts && enableLowAtmPressureAlert,
                                toggleEnabled = enableEnvironmentalAlerts,
                                onCheckedChange = settingsVm::storeEnableLowAtmPressureAlert,
                                onClick = { navController.navigate(route) },
                            )
                            else -> EnvironmentalAlertEntry(
                                route, label, navController, enableEnvironmentalAlerts,
                                enableImmersionAlerts, settingsVm::storeEnableImmersionAlerts,
                            )
                        }
                    }
                },
                navController = navController,
            )
        }
        composable("immersion_alerts") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.immersion_alerts),
                columnContent = {
                    item {
                        WearTAKToggleChip(
                            testTag = "settings_immersion_alerts",
                            checkedLive = enableEnvironmentalAlerts && enableImmersionAlerts,
                            enabled = enableEnvironmentalAlerts,
                            onCheckedChange = { settingsVm.storeEnableImmersionAlerts(it) },
                            title = stringResource(R.string.immersion_alerts),
                            description = stringResource(R.string.service_on_off)
                        )
                    }
                },
                navController,
            )
        }
        composable("atm_pressure_alerts") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.atm_pressure_alerts),
                columnContent = {
                    item {
                        PressureAlertSettingsChip(
                            testTag = "settings_low_pressure_alerts",
                            checked = enableEnvironmentalAlerts && enableLowAtmPressureAlert,
                            toggleEnabled = enableEnvironmentalAlerts,
                            onCheckedChange = { settingsVm.storeEnableLowAtmPressureAlert(it) },
                            title = stringResource(R.string.low_atm_pressure_alert),
                            threshold = "${lowAtmPressureAlertThreshold ?: 0} hPa",
                            onClick = { navController.navigate("low_pressure_threshold") }
                        )
                    }
                    item {
                    Spacer(Modifier.height(10.dp))}
                    item {
                        PressureAlertSettingsChip(
                            testTag = "settings_high_pressure_alerts",
                            checked = enableEnvironmentalAlerts && enableHighAtmPressureAlert,
                            toggleEnabled = enableEnvironmentalAlerts,
                            onCheckedChange = { settingsVm.storeEnableHighAtmPressureAlert(it) },
                            title = stringResource(R.string.high_atm_pressure_alert),
                            threshold = "${highAtmPressureAlertThreshold ?: 0} hPa",
                            onClick = { navController.navigate("high_pressure_threshold") }
                        )
                    }
                },
                navController,
            )
        }
        composable("low_pressure_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = lowAtmPressureAlertThreshold,
                label = stringResource(R.string.low_atm_pressure_threshold),
                maximum = 100000,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeLowAtmPressureAlertThreshold(it)}
            )
        }
        composable("high_pressure_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = highAtmPressureAlertThreshold,
                label = stringResource(R.string.high_atm_pressure_threshold),
                maximum = 100000,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeHighAtmPressureAlertThreshold(it)}
            )
        }
        //Alerting Settings ^^^

        //Tool Settings vvv
        composable("tool_preferences") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.main_tool_prefs),
                columnContent = {
                    item {
                        SettingsGroupControl(
                            route = "bloodhound_compass",
                            title = stringResource(R.string.bloodhound_vibration),
                            enabled = enableBloodhoundProximityVibration,
                            onToggle = settingsVm::storeEnableBloodhoundProximityVibration,
                            onClick = { navController.navigate("bloodhound_compass") },
                            toggleDescription = stringResource(R.string.bloodhound_proximity_vibration),
                        )
                    }
                    item {
                        WearTAKTitleChip(
                            route = "display_preferences",
                            title = stringResource(R.string.display_preferences),
                            navController = navController
                        )
                    }
                    item {
                        WearTAKTitleChip(
                            route = "plugins",
                            title = stringResource(R.string.plugins),
                            navController = navController
                        )
                    }
                },
                navController,
            )
        }
        composable("display_preferences") {
            val unitPrefs = currentUnitPrefs()
            WearTAKPageWithBackArrow(
                stringResource(R.string.display_preferences),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "display_units",
                            title = stringResource(R.string.units),
                            state = unitPrefs.isImperial,
                            formatState = { imperial ->
                                stringResource(if (imperial == true) R.string.units_imperial else R.string.units_metric)
                            },
                            navController = navController
                        )
                    }
                },
                navController,
            )
        }
        composable("home_shortcuts") {
            HomeShortcutSettingsPage(navController, pluginList)
        }
        composable("display_units") {
            val unitPrefs = currentUnitPrefs()
            val options = listOf(
                Triple(UnitPrefs.RANGE_IMPERIAL, R.string.units_imperial, R.string.units_imperial_desc),
                Triple(UnitPrefs.RANGE_METRIC, R.string.units_metric, R.string.units_metric_desc),
            )
            val titles = options.map { stringResource(it.second) }
            WearTAKPageWithBackArrow(
                stringResource(R.string.units),
                {
                    itemsIndexed(options) { index, option ->
                        WearTAKSelectableChip(
                            selected = unitPrefs.rangeUnits == option.first,
                            onClick = { settingsVm.storeRangeUnits(option.first) },
                            title = titles[index],
                            secondaryTitle = stringResource(option.third),
                            combined = true,
                            list = titles
                        )
                    }
                },
                navController,
            )
        }
        composable("bloodhound_compass") {
            val entries = bloodhoundPreferenceEntries(context)
            WearTAKPageWithBackArrow(
                stringResource(R.string.bloodhound_compass),
                columnContent = {
                    items(entries.size) { index ->
                        val (route, label) = entries[index]
                        when (route) {
                            "bloodhound_proximity_radius" -> WearTAKTitleChipWithState(
                                route = route, title = label, state = bloodhoundProximityRadius,
                                formatState = { value ->
                                    UnitFormatter.shortDistance((value ?: 0).toDouble(), currentUnitPrefs())
                                },
                                navController = navController,
                            )
                            "bloodhound_proximity_intensity" -> WearTAKTitleChipWithState(
                                route = route, title = label, state = bloodhoundProximityIntensity,
                                formatState = { when (bloodhoundProximityIntensity) {
                                    BLOODHOUND_PROXIMITY_INTENSITY_BASIC -> stringResource(R.string.bloodhound_proximity_intensity_basic)
                                    BLOODHOUND_PROXIMITY_INTENSITY_ESCALATED -> stringResource(R.string.bloodhound_proximity_intensity_escalated)
                                    BLOODHOUND_PROXIMITY_INTENSITY_PERSISTENT -> stringResource(R.string.bloodhound_proximity_intensity_persistent)
                                    else -> stringResource(R.string.error)
                                } },
                                navController = navController,
                            )
                            else -> error("Unknown Bloodhound preference route: $route")
                        }
                    }
                },
                navController,
            )
        }
        composable("bloodhound_proximity_radius"){
            // Stored in meters; imperial users enter feet.
            val imperial = currentUnitPrefs().isImperial
            WearTAKIntEntryPage(
                navController = navController,
                item = if (imperial) (bloodhoundProximityRadius / UnitFormatter.METERS_PER_FOOT).roundToInt() else bloodhoundProximityRadius,
                label = stringResource(R.string.bloodhound_proximity_radius) + if (imperial) " (ft)" else " (m)",
                maximum = if (imperial) (100 / UnitFormatter.METERS_PER_FOOT).toInt() else 100,
                minimum = 0,
                context = context,
                confirmFunction = {
                    settingsVm.storeBloodhoundProximityRadiusMeters(
                        if (imperial) (it * UnitFormatter.METERS_PER_FOOT).roundToInt().coerceIn(0, 100) else it
                    )
                }
            )
        }
        composable("bloodhound_proximity_intensity"){
            val bloodhoundList = bloodhoundIntensityOptions.map { stringResource(id = it) }

            val index = settingsVm.findRadioIndex(bloodhoundProximityIntensity, bloodhoundIntensityOptionsDataRepo)
            var selectedRadioIndex by remember { mutableStateOf(index) }

            WearTAKPageWithBackArrow(
                stringResource(R.string.bloodhound_proximity_intensity),
                {
                    itemsIndexed(bloodhoundList) { index, ltItem ->
                        run {
                            WearTAKSelectableChip(
                                selected = index == selectedRadioIndex,
                                onClick = {
                                    selectedRadioIndex = index;
                                    settingsVm.storeBloodhoundProximityIntensity(
                                        when (selectedRadioIndex) {
                                            0 -> BLOODHOUND_PROXIMITY_INTENSITY_BASIC
                                            1 -> BLOODHOUND_PROXIMITY_INTENSITY_ESCALATED
                                            2 -> BLOODHOUND_PROXIMITY_INTENSITY_PERSISTENT
                                            else -> BLOODHOUND_PROXIMITY_INTENSITY_BASIC
                                        }
                                    )
                                },
                                title = ltItem,
                                secondaryTitle = when (index){
                                    0 -> stringResource(R.string.bloodhound_proximity_intensity_basic_desc)
                                    1 -> stringResource(R.string.bloodhound_proximity_intensity_escalated_desc)
                                    2 -> stringResource(R.string.bloodhound_proximity_intensity_persistent_desc)
                                    else -> stringResource(R.string.error)
                                },
                                combined = true,
                                list = bloodhoundList
                            )
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(15.dp))
                    }
                },
                navController,
            )

        }
        composable(COMPANION_DETAILS_ROUTE) {
            val diagnosticsEnabled by settingsVm.savedBondedLocationDiagnosticsEnabled.collectAsState()
            CompanionDetailsPage(
                companionPluginStatus(enableCompanionAppService),
                navController,
                diagnosticsEnabled,
                settingsVm::storeBondedLocationDiagnosticsEnabled
            )
        }

        composable("plugins") {
            val pluginToggles by pluginVm.connectivityToggles.collectAsStateWithLifecycle()
            val crmSettings by pluginVm.crmSettings.collectAsStateWithLifecycle()
            val crmOperationPending by pluginVm.crmOperationPending.collectAsStateWithLifecycle()
            val moppStatus by dataRepository.getMoppStatus.collectAsStateWithLifecycle(initialValue = null)
            val companionStatus = companionPluginStatus(enableCompanionAppService)
            val enableDataSync by settingsVm.savedEnableDataSync.collectAsState()
            val serverMissions by dataRepository.takMissions.collectAsStateWithLifecycle()
            val pluginMenuScope = rememberCoroutineScope()
            val menuPlugins = pluginList.forPluginMenu(context.packageName)
            val menuEntries = (
                listOf(
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.COMMANDS, builtInMenuTitle(stringResource(R.string.chat_commands), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.COMPANION, builtInMenuTitle(stringResource(R.string.companion_app), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.DART, builtInMenuTitle(stringResource(R.string.gunshot_detection), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.DATA_SYNC, builtInMenuTitle(stringResource(R.string.data_sync), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.EVERYWHERE_COMMS, stringResource(R.string.everywhere_comms)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.FALCON, builtInMenuTitle(stringResource(R.string.uas_detection), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.OPENVPN, builtInMenuTitle(stringResource(R.string.openvpn), context.packageName)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.SENSOR_MANAGER, stringResource(R.string.sensor_manager)),
                    PluginMenuEntry.BuiltIn(BuiltInPlugin.SOMEWEAR_LABS, stringResource(R.string.somewear_labs)),
                    PluginMenuEntry.Market(builtInMenuTitle(stringResource(R.string.takwerx_market_title), context.packageName)),
                ) + menuPlugins.installedPluginMenuEntries(context.packageName)
            ).withoutSomewearPlaceholder()
                .withoutUninstalledPlaceholders(menuPlugins, context.packageName)
                .alphabetizedPluginEntries()
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        pluginVm.refreshBindings()
                        pluginVm.refresh()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }
            var showPopup = remember { mutableStateOf(false) }
            val shouldShowDialog = remember { mutableStateOf(false) }
            val isConfirmed = remember { mutableStateOf(false) }
            val successBoolean = remember { mutableStateOf(true) }

            var pluginitem =  remember { mutableStateOf(PluginUI(
                icon = null,
                title = "",
                desc = "",
                loadingStatus = PluginLoadingStatus.NOT_LOADED,
                pluginId = "",
                versionName = "",
                packageName = ""
            )) }
            WearTAKPageWithBackArrow(
                stringResource(R.string.plugins),
                columnContent = {
                    itemsIndexed(items = menuEntries, key = { _, entry -> entry.key }) { _, entry ->
                        when (entry) {
                            is PluginMenuEntry.Market -> WearTAKTitleChip(
                                icon = {
                                    Image(
                                        painter = painterResource(R.drawable.takwerx_market),
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                title = entry.title,
                                route = "takwerx_market",
                                navController = navController,
                                fitTitle = true,
                            )
                            is PluginMenuEntry.BuiltIn -> when (entry.kind) {
                                BuiltInPlugin.COMPANION -> {
                                    CompanionPluginChip(
                                        title = entry.title,
                                        enabled = enableCompanionAppService,
                                        status = companionStatus,
                                        onToggle = { settingsVm.storeEnableCompanionAppService(it) },
                                        onDetails = { navController.navigate(COMPANION_DETAILS_ROUTE) }
                                    )
                                }
                                BuiltInPlugin.DATA_SYNC -> {
                                    DataSyncPluginChip(
                                        title = entry.title,
                                        servers = serverMissions,
                                        configuredServerIds = takServerList.map { it.serverId }.toSet(),
                                        phoneManagedSettings = phoneManagedSettings,
                                        enabled = enableDataSync,
                                        onCheckedChange = settingsVm::storeEnableDataSync,
                                        onClick = { navController.navigate("data_sync") }
                                    )
                                }
                                BuiltInPlugin.COMMANDS -> {
                                    BuiltInPluginToggleChip(
                                        kind = entry.kind,
                                        phoneManagedSettings = phoneManagedSettings,
                                        title = entry.title,
                                        label = null,
                                        checked = enableChatCommands,
                                        onCheckedChange = { settingsVm.storeEnableChatCommands(it) },
                                        onClick = { navController.navigate("chat_commands") }
                                    )
                                }
                                BuiltInPlugin.DITTO -> Unit
                                BuiltInPlugin.OPENVPN -> WearTAKTitleChip(
                                    title = entry.title,
                                    route = "openvpn_plugin",
                                    navController = navController,
                                    fitTitle = true,
                                )
                                BuiltInPlugin.SENSOR_MANAGER -> {
                                    BuiltInPluginToggleChip(
                                        kind = entry.kind,
                                        phoneManagedSettings = phoneManagedSettings,
                                        title = entry.title,
                                        label = stringResource(R.string.unfunded_request),
                                        checked = enableSensorManager,
                                        onCheckedChange = { settingsVm.storeEnableSensorManager(it) },
                                        onClick = { navController.navigate("sensor_manager") }
                                    )
                                }
                                BuiltInPlugin.DART, BuiltInPlugin.FALCON -> {
                                    val isDart = entry.kind == BuiltInPlugin.DART
                                    val releasePackage = if (isDart) PluginDetectionEventBridge.DART_PACKAGE
                                        else PluginDetectionEventBridge.FALCON_PACKAGE
                                    val packageName = AudioDetectorPluginPolicy.selectedPackage(
                                        context.packageName, releasePackage,
                                    )
                                    val detector = menuPlugins.firstOrNull {
                                        it.packageName == packageName
                                    }
                                    AudioDetectorPluginChip(
                                        kind = entry.kind,
                                        phoneManagedSettings = phoneManagedSettings,
                                        title = entry.title,
                                        checked = if (isDart) enableGunshotDetection else enableUasDetection,
                                        installed = detector != null,
                                        onCheckedChange = { enabled ->
                                            if (isDart) settingsVm.storeEnableOnnxGunshotService(enabled)
                                            else settingsVm.storeEnableOnnxUasService(enabled)
                                            if (enabled && detector != null && !detector.isEnabled) {
                                                pluginVm.loadPlugin(detector.pluginId)
                                                val result = pluginVm.operationOutcome.value
                                                if (result is PluginRepositoryOutcome.Failure) {
                                                    Log.e(TAG, "Failed to load $packageName: ${result.reason}")
                                                }
                                            }
                                        },
                                        onDetails = {
                                            navController.navigate(if (isDart) "gunshot_detection" else "uav_detection")
                                        },
                                        onUninstall = {
                                            if (detector != null) {
                                                pluginitem.value = detector
                                                shouldShowDialog.value = true
                                            }
                                        },
                                        onInfo = {
                                            if (detector != null) {
                                                pluginitem.value = detector
                                                showPopup.value = true
                                            }
                                        },
                                    )
                                }
                                BuiltInPlugin.EVERYWHERE_COMMS, BuiltInPlugin.SOMEWEAR_LABS -> {
                                    BuiltInPluginToggleChip(
                                        kind = entry.kind,
                                        phoneManagedSettings = phoneManagedSettings,
                                        title = entry.title,
                                        label = stringResource(R.string.unfunded_request),
                                        checked = false,
                                        onCheckedChange = {},
                                        onClick = {},
                                    )
                                }
                            }
                            is PluginMenuEntry.Installed -> {
                                val item = entry.plugin
                                val needsDittoPermission = item.packageName == TrustedCommunityPlugin.PACKAGE &&
                                    item.isLoaded && dittoPermissionRecovery
                                val isCrm = item.packageName ==
                                    com.aitech.weartak_civ.integration.plugin.CrmPluginPolicy.selectedPackage(context.packageName)
                                val menuLabel = if (isCrm) {
                                    stringResource(R.string.unfunded_request)
                                } else if (needsDittoPermission) {
                                    stringResource(R.string.companion_status_permission)
                                } else item.dittoMenuLabel(
                                    dittoSubtitle, item.menuLabel(moppStatus, stringResource(R.string.mopp_none)))
                                WearTAKSwipeToRevealChip(
                                    onPrimaryActionClick = {
                                        pluginitem.value = item
                                        shouldShowDialog.value = true
                                    },
                                    onSecondaryActionClick = {
                                        pluginitem.value = item
                                        showPopup.value = true
                                    },
                                    chipType = { reveal ->
                                        WearTAKSplitToggleChip(
                                            appIcon = {
                                                if (isCrm) {
                                                    Image(
                                                        painter = painterResource(R.drawable.ic_plugin_gauge),
                                                        contentDescription = null,
                                                        modifier = Modifier.padding(end = 4.dp).size(24.dp),
                                                    )
                                                } else item.icon.let {
                                                    AndroidView(
                                                        modifier = Modifier
                                                            .size(25.dp)
                                                            .padding(end = 3.dp),
                                                        factory = { context ->
                                                            ImageView(context).apply {
                                                                setImageDrawable(it)
                                                            }
                                                        }
                                                    )
                                                }
                                            },
                                            title = entry.title,
                                            fitOrWrapTitle = true,
                                            label = menuLabel,
                                            modifier = Modifier.semantics {
                                                if (menuLabel == null && item.desc.isNotBlank()) {
                                                    contentDescription = item.desc
                                                }
                                            },
                                            checked = if (isCrm) crmSettings?.enabled == true else item.isEnabled,
                                            onCheckedChange = {
                                                if (isCrm) {
                                                    pluginVm.setCrmEnabled(item.pluginId, item.isEnabled, it)
                                                } else {
                                                    when (it) {
                                                        true -> pluginVm.loadPlugin(item.pluginId)
                                                        false -> pluginVm.unloadPlugin(item.pluginId)
                                                    }
                                                }
                                            },
                                            enabled = !isCrm || !crmOperationPending,
                                            onClick = {
                                                if (isCrm) {
                                                    pluginVm.openCrmThresholds()
                                                } else pluginMenuScope.launch {
                                                    if (needsDittoPermission) {
                                                        if (!PluginActivityLauncher.launch(context, item.packageName)) {
                                                            reveal.first.launch {
                                                                reveal.second.animateTo(targetValue = RevealValue.RightRevealing)
                                                            }
                                                        }
                                                    } else if (pluginVm.supportsNativeMapOverlay(item.pluginId)) {
                                                        context.startActivity(Intent(context, MapActivity::class.java).apply {
                                                            putExtra(MapActivity.EXTRA_PLUGIN_MAP_PREVIEW, item.pluginId)
                                                        })
                                                    } else if (pluginVm.supportsHostedMainUi(item.pluginId)) {
                                                        navController.navigate(hostedPluginMainUiRoute(item.pluginId))
                                                    } else if (!PluginActivityLauncher.launch(context, item.packageName)) {
                                                        reveal.first.launch {
                                                            reveal.second.animateTo(targetValue = RevealValue.RightRevealing)
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                        pluginToggles[item.packageName]?.takeIf { item.isLoaded }?.let { toggle ->
                                            NetworkConnectivityChip(
                                                row = NetworkConnectivityRow(
                                                    key = "plugin:${item.packageName}",
                                                    title = item.title,
                                                    subtitle = stringResource(R.string.network_plugin_forwarding),
                                                    checked = toggle.enabled,
                                                    toggle = { pluginVm.setConnectivityEnabled(item.packageName, toggle, it) },
                                                    pluginIcon = item.icon
                                                ),
                                                networkPreferencesLocked = networkPreferencesLocked,
                                                phoneManagedSettings = phoneManagedSettings,
                                                navigate = {}, showPhoneManagedNotice = showPhoneManagedNotice,
                                                showNetworkLockedNotice = {}
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
                navController,
            )

            WearTAKPluginPopupBox(
                showPopup = showPopup,
                titleText = pluginitem.value.title,
                description = pluginitem.value.desc,
                versionNumber = pluginitem.value.versionName,
                compatibility = pluginitem.value.compatibility,
                loadingStatus = pluginitem.value.loadingStatus,
                errorMessage = pluginitem.value.errorMessage,
                onUninstallClick = {
                    when (val request = pluginVm.uninstallPlugin(pluginitem.value.pluginId)) {
                        is PluginUninstallRequest.Ready -> {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_DELETE,
                                    Uri.parse("package:${request.packageName}"),
                                ),
                            )
                        }

                        is PluginUninstallRequest.Failure -> {
                            Toast.makeText(
                                context,
                                request.reason,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                    showPopup.value = false
                },
            )

            WearTAKAlertDialog(
                shouldShowDialog = shouldShowDialog,
                modifier = Modifier.fillMaxSize(),
                icon = {
                    Icon(
                        Icons.Default.Warning,
                        modifier = Modifier.size(25.dp),
                        contentDescription = null,
                        tint = Color.LightGray
                    )
                },
                text = {
                    Text(
                        "Uninstall ${pluginitem.value.title}?",
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            shouldShowDialog.value = false
                            isConfirmed.value = true
                        },
                        modifier = Modifier.fillMaxWidth(0.45f),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Green,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.confirm),
                            color = Color.Black
                        )
                    }
                },
                dismissButton = {
                    Button(
                        onClick = {
                            shouldShowDialog.value = false
                            isConfirmed.value = false
                        },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.fillMaxWidth(0.45f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Gray,
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.dismiss),
                        )
                    }
                }
            )

            if (isConfirmed.value) {
                    Log.d(TAG, "plugin uninstall confirmed")
                    LaunchedEffect(Unit) {
                        delay(1000) // Delay for 5 seconds
                        isConfirmed.value = false // Dismiss the dialog
                        successBoolean.value = false // Dismiss the dialog
                        Log.d(TAG, "plugin uninstall requested")
                        when (val request = pluginVm.uninstallPlugin(pluginitem.value.pluginId)) {
                            is PluginUninstallRequest.Ready -> {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_DELETE,
                                        Uri.parse("package:${request.packageName}"),
                                    ),
                                )
                            }

                            is PluginUninstallRequest.Failure -> {
                                Toast.makeText(
                                    context,
                                    request.reason,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                //TODO: Commenting this out until successboolean is acgtually connected
//                WearTAKSuccessFailDialog(
//                    isConfirmed,
//                    successBoolean
//                )
            }
        }
        composable(
            route = HOSTED_PLUGIN_MAIN_UI_ROUTE_PATTERN,
            arguments = listOf(navArgument("pluginId") { type = NavType.StringType }),
        ) { entry ->
            val pluginId = entry.arguments?.getString("pluginId").orEmpty()
            HostedPluginMainUiPage(
                pluginId = pluginId,
                plugins = pluginList,
                pluginVm = pluginVm,
                navController = navController,
            )
        }
        composable("openvpn_plugin") { OpenVpnPluginLaunchPage(navController) }
        composable("data_sync") {
            val serverMissions by dataRepository.takMissions.collectAsState()
            val enableDataSync by settingsVm.savedEnableDataSync.collectAsState()
            LaunchedEffect(Unit) {
                TAKConnectService.refreshMissionListsOnScreenEntry()
            }

            WearTAKPageWithBackArrow(
                stringResource(R.string.data_sync),
                columnContent = {
                    if (!enableDataSync) {
                        item { Text(stringResource(R.string.data_sync_paused)) }
                    }
                    if (serverMissions.isEmpty()) {
                        item {
                            Text("No TAK Server missions available")
                        }
                    }

                    serverMissions.forEach { server ->
                        item {
                            Text(
                                text = dataSyncServerHeading(server),
                                modifier = Modifier.padding(8.dp)
                            )
                        }

                        if (server.missions.isEmpty()) {
                            item {
                                Text(
                                    text = "No missions found",
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        itemsIndexed(
                            items = server.missions,
                            key = { _, missionState -> "${server.serverId}:${missionState.mission.name}" }
                        ) { _, missionState ->
                            MissionSubscriptionChip(
                                title = missionState.mission.name,
                                checked = missionState.subscribed,
                                enabled = enableDataSync,
                                onCheckedChange = { subscribed ->
                                    if (subscribed) {
                                        TAKConnectService.subscribeToTakMission(
                                            serverId = server.serverId,
                                            missionName = missionState.mission.name
                                        )
                                    } else {
                                        TAKConnectService.unsubscribeFromTakMission(
                                            serverId = server.serverId,
                                            missionName = missionState.mission.name
                                        )
                                    }
                                },
                            )
                        }
                    }
                },
                navController
            )
        }
        //Tool Settings ^^^

        //Admin Preferences vvv
        composable("admin_preferences") {
            if (!isDevMode) {
                LaunchedEffect(Unit) { navController.popBackStack() }
            } else {
                val marketMonitor = remember(context.applicationContext) {
                    (context.applicationContext as com.aitech.weartak_civ.WearTakApplication).marketUpdateMonitor
                }
                val marketLocked by marketMonitor.marketLock.locked.collectAsStateWithLifecycle()
                val marketScope = rememberCoroutineScope()
                var marketSaving by remember { mutableStateOf(false) }
                WearTAKPageWithBackArrow(
                    stringResource(R.string.main_admin_prefs),
                    columnContent = {
                        item {
                            AdminLockToggle(
                                testTag = "settings_network_lock",
                                checked = networkPreferencesLocked,
                                onCheckedChange = { settingsVm.storeNetworkPreferencesLocked(it) },
                                title = stringResource(R.string.admin_network_lock_short),
                            )
                        }
                        item {
                            AdminLockToggle(
                                testTag = "settings_market_lock",
                                checked = marketLocked,
                                enabled = !marketSaving,
                                onCheckedChange = { locked ->
                                    marketSaving = true
                                    marketScope.launch {
                                        val saved = withContext(Dispatchers.IO) {
                                            marketMonitor.setMarketLocked(locked)
                                        }
                                        marketSaving = false
                                        if (!saved) {
                                            Toast.makeText(context, R.string.market_lock_save_error, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                title = stringResource(R.string.admin_update_lock_short),
                            )
                        }
                    },
                    navController,
                )
            }
        }
        composable("takwerx_market") {
            TakwerxMarketPage(
                navController = navController,
                pluginViewModel = pluginVm,
            )
        }
        //Admin Preferences ^^^
        composable("gunshot_detection") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.gunshot_detection),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "gunshot_trigger_threshold",
                            title = stringResource(R.string.gunshot_trigger_threshold),
                            state = gunshotTriggerThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0}%" }
                        )
                    }
                },
                navController,
            )
        }
        composable("gunshot_trigger_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = gunshotTriggerThreshold,
                label = stringResource(R.string.gunshot_trigger_threshold),
                maximum = 100,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeOnnxGunshotTriggerThresholdPercent(it)}
            )
        }
        composable("uav_detection") {
            WearTAKPageWithBackArrow(
                stringResource(R.string.uas_detection),
                columnContent = {
                    item {
                        WearTAKTitleChipWithState(
                            route = "uav_trigger_threshold",
                            title = stringResource(R.string.uas_trigger_threshold),
                            state = uasTriggerThreshold,
                            navController = navController,
                            formatState = { value -> "${value ?: 0}%" }
                        )
                    }
                },
                navController,
            )
        }
        composable("uav_trigger_threshold"){
            WearTAKIntEntryPage(
                navController = navController,
                item = uasTriggerThreshold,
                label = stringResource(R.string.uas_trigger_threshold),
                maximum = 100,
                minimum = 0,
                context = context,
                confirmFunction = { settingsVm.storeOnnxUasTriggerThresholdPercent(it)}
            )
        }

        composable("debug_tools") {
            DebugScreen(navController)
        }
    }
}

@Composable
fun bloodhoundIntensityText1(intensity: String?): String {
    return when (intensity) {
        BLOODHOUND_PROXIMITY_INTENSITY_ESCALATED -> stringResource(R.string.bloodhound_proximity_intensity_escalated)
        BLOODHOUND_PROXIMITY_INTENSITY_PERSISTENT -> stringResource(R.string.bloodhound_proximity_intensity_persistent)
        else -> stringResource(R.string.bloodhound_proximity_intensity_basic)
    }
}

@Composable
fun WearTAKAlertDialog(
    shouldShowDialog: MutableState<Boolean>,
    shouldShowLoadingDialog: MutableState<Boolean> = mutableStateOf(false),
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit = {},
    title: @Composable () -> Unit = {},
    text: @Composable () -> Unit = {},
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    ){
    if (shouldShowDialog.value) {
        shouldShowLoadingDialog.value = false
        AlertDialog(
            containerColor = colors.background,
            modifier = modifier.automationRoot("settings_dialog"),
            onDismissRequest = {
                shouldShowDialog.value = false
            },
            icon = { icon() },
            title = { title() },
            text = { text() },
            confirmButton = { confirmButton() },
            dismissButton = { dismissButton() }
        )
    }
}

@Composable
fun WearTAKSuccessFailDialog(
    shouldShowSuccessDialog: MutableState<Boolean>,
    successBoolean : MutableState<Boolean>
) {
    Dialog(onDismissRequest = { shouldShowSuccessDialog.value = false }) {
        Card(
            modifier = Modifier
                .fillMaxSize()
                .height(200.dp),
            colors = CardDefaults.cardColors(containerColor = colors.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (successBoolean.value) {
//                    successImage()
                    Icon(
                        Icons.Filled.Check,
                        modifier = Modifier.size(25.dp),
                        contentDescription = null,
                        tint = Color.Green
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    androidx.compose.material3.Text(
                        text = stringResource(R.string.success),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
//                    additionalText()
                } else {
                    Icon(
                        Icons.Rounded.Clear,
                        modifier = Modifier.size(25.dp),
                        contentDescription = null,
                        tint = Color.Red
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Failed",
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun WearTAKLoadingDialog(
    shouldShowDialog: MutableState<Boolean>,
    secondaryText: String
) {
    if (shouldShowDialog.value) {
        Dialog(
            onDismissRequest = { shouldShowDialog.value = false },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {

            Card(
                modifier = Modifier.automationRoot("settings_loading"),
                colors = CardDefaults.cardColors(containerColor = Color.DarkGray)
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {

                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = secondaryText,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PassivityAlertToggle(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    WearTAKSplitToggleChip(
        checked = enabled,
        onCheckedChange = onEnabledChange,
        title = stringResource(R.string.passivity_alert),
        label = null,
        onClick = onClick,
        modifier = Modifier.testTag("settings_passivity_toggle"),
        singleLineTitle = true,
        fitSingleLineTitle = true,
    )
}

// Used for higher-level settings that direct you somewhere else, typically somewhere with multiple settings options
@Composable
fun WearTAKTitleChip(
    icon: @Composable () -> Unit = {}, // Optional icon
    title: String, // Text on the chip
    route: String, //where chip will direct to in navhost
    onClick: () -> Unit = {}, // Optional additional behavior when clicked
    navController: NavController, //Navcontroller passed from navhost
    enabled: Boolean = true, // When false the chip is shown greyed out and cannot be opened
    fitTitle: Boolean = false,
    singleLineLabel: Boolean = false,
){
    Chip(
        onClick = {
            onClick()
            navController.navigate(route)
        },
        enabled = enabled,
        label = {
            if (singleLineLabel) {
                FittedTopMetricText(title, style = LocalTextStyle.current, minFontSize = 12.sp)
            } else if (fitTitle) {
                FittedOrWrappedSettingsText(title,
                    style = MaterialTheme.typography.button.copy(fontSize = 14.sp),
                    minFontSize = 8.sp)
            } else {
                Text(text = title)
            }
        },
        colors = ChipDefaults.chipColors(
            backgroundColor = Color.DarkGray,
            contentColor = Color.White,
            secondaryContentColor = Color.LightGray
        ),
        icon = { icon() },
        modifier = Modifier
            .testTag("settings_open_$route")
            .fillMaxWidth()
//            .padding(bottom = 7.dp)
    )
}

@Composable
fun WearTAKLockedTitleChip(
    title: String,
    lockedState: String,
    onClick: () -> Unit
) {
    Chip(
        onClick = onClick,
        enabled = true,
        label = {
            Text(
                text = title,
                color = Color.Gray
            )
        },
        secondaryLabel = {
            Text(
                text = lockedState,
                color = Color.Gray
            )
        },
        colors = ChipDefaults.chipColors(
            backgroundColor = Color.DarkGray.copy(alpha = 0.6f),
            contentColor = Color.Gray,
            secondaryContentColor = Color.Gray
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

// Used for directing to a settings page, usually with a directly editable value inside. State used directly reflects this value
@Composable
fun <T> WearTAKTitleChipWithState(
    route: String, //where chip will direct to in navhost
    title: String, // Upper text on the chip
    state: (T), // Lower text on the chip, can be any value
    icon: @Composable () -> Unit = {}, //Optional icon
    onClick: () -> Unit = {}, // Optional additional behavior when clicked
    navController: NavController, //Navcontroller passed from navhost
    secondaryMaxLines: Int = 1,
    formatState: @Composable (T?) -> String = { it?.toString() ?: "" } //Optional formatting of state text, necessary for non-string state values
) {

    Chip(
        onClick = {
            onClick()
            navController.navigate(route) },
        enabled = true,
        label = { Text(text = title) },
        secondaryLabel = {
            Text(
                text = formatState(state),
                maxLines = secondaryMaxLines,
                overflow = TextOverflow.Ellipsis
            )
        },
        icon = { icon() },
        colors = ChipDefaults.chipColors(
            backgroundColor = Color.DarkGray,
            contentColor = Color.White,
            secondaryContentColor = Color.LightGray
        ),
        modifier = Modifier
            .fillMaxWidth()
//            .padding(bottom = 7.dp)
    )
}

@Composable
internal fun BuiltInPluginBrandIcon(plugin: BuiltInPlugin) {
    plugin.brandIconRes?.let { resource ->
        Image(
            painter = painterResource(resource),
            contentDescription = null,
            modifier = Modifier.padding(end = 4.dp).size(24.dp),
        )
    }
}

//Used for services and settings with a boolean state of ON/OFF
@Composable
fun WearTAKToggleChip(
    checkedLive: Boolean?, //Boolean state UI should reference to show enabled/disabled
    onCheckedChange: (Boolean) -> Unit, //What function/behavior should be called when toggle changes
    appIcon: @Composable () -> Unit = {}, //Optional icon
    title: String, //Upper text of chip
    description: String = "", //Lower text of chip; omitted when empty
    enabled: Boolean = true,
    statusDescription: String = "", //Accessibility-only status; announced after On/Off when it adds information beyond the visible description
    testTag: String? = null,
    singleLineTitle: Boolean = true,
    compactSwitch: Boolean = true,
) {
    val onLabel = stringResource(R.string.toggle_state_on)
    val offLabel = stringResource(R.string.toggle_state_off)
    val announced = toggleStateAnnouncement(checkedLive == true, onLabel, offLabel, statusDescription, description)
    ToggleChip(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(
                if (announced != null) Modifier.semantics { stateDescription = announced } else Modifier
            ),
//            .padding(bottom = 7.dp),
        label = {
            if (singleLineTitle && LocalDensity.current.fontScale < 1.3f) {
                FittedTopMetricText(title, style = MaterialTheme.typography.body1.copy(fontSize = 14.sp), minFontSize = 8.sp)
            } else {
                Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        },
        secondaryLabel = if (description.isNotEmpty()) {
            { Text(description, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        } else null,
        appIcon = {appIcon()},
        checked = checkedLive == true,
        colors =
            ToggleChipDefaults.toggleChipColors(
                uncheckedToggleControlColor = ToggleChipDefaults.SwitchUncheckedIconColor
            ),
        toggleControl = {
            Switch(
                checked = checkedLive == true,
                onCheckedChange = null,
                enabled = enabled,
                modifier = (if (compactSwitch) Modifier.size(24.dp) else Modifier)
                    .then(if (testTag != null) Modifier.testTag("${testTag}_switch") else Modifier),
            )
        },
        onCheckedChange = onCheckedChange,
        enabled = enabled,
    )
}

//Radio button chip, typically rendered within a list that references a state change to know which chip to have selected.  Can display either as separate chips or one block of radio chips
@Composable
fun <T> WearTAKSelectableChip(
    selected: Boolean, //Is this chip currently selected
    onClick: () -> Unit, //What function/behavior happens when chip is selected
    title: String, //Text on chip
    secondaryTitle: String = "",
    combined: Boolean = false, //When true, chips will combine to look like one long list rather than seperate chips
    list: List<T> //What list the chip should reference, specifically for when chips are combined,
){
    SelectableChip(
        modifier = Modifier
            .fillMaxWidth(),
        selected = selected,
        onClick = { onClick() },
        label = {
            // The primary label should have a maximum 3 lines of text
            Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        secondaryLabel = {
            // The primary label should have a maximum 3 lines of text
            if (secondaryTitle.isNotEmpty()) Text(secondaryTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        enabled = true,
        shape =
            if (combined)
                when (title) {
                    list.first() -> RoundedCornerShape(20.dp, 20.dp, 0.dp, 0.dp)
                    list.last() -> RoundedCornerShape(0.dp, 0.dp, 20.dp, 20.dp)
                    else -> RoundedCornerShape(0.dp)
                } else MaterialTheme.shapes.large
    )
}
@Composable
internal fun PressureAlertSettingsChip(
    testTag: String,
    title: String,
    threshold: String,
    checked: Boolean,
    toggleEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val colors = ToggleChipDefaults.splitToggleChipColors()
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.large)
            .background(colors.backgroundColor(enabled = true).value),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                .testTag("${testTag}_threshold")
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            FittedOrWrappedSettingsText(title,
                style = MaterialTheme.typography.button.copy(
                    color = colors.contentColor(enabled = true).value),
                minFontSize = 8.sp)
            Text(threshold, style = MaterialTheme.typography.caption2,
                color = colors.secondaryContentColor(enabled = true).value)
        }
        Box(
            Modifier.width(52.dp).fillMaxHeight().heightIn(min = 48.dp)
                .testTag(testTag)
                .background(colors.splitBackgroundOverlay(toggleEnabled, checked).value)
                .semantics { contentDescription = title }
                .toggleable(value = checked, enabled = toggleEnabled, role = Role.Switch,
                    onValueChange = onCheckedChange),
            contentAlignment = Alignment.Center
        ) {
            Switch(checked = checked, onCheckedChange = null, enabled = toggleEnabled,
                modifier = Modifier.size(25.dp))
        }
    }
}
// Used for items that combine an enable toggle with a separate configuration action.
@Composable
internal fun MissionSubscriptionChip(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    WearTAKSplitToggleChip(
        title = title,
        label = null,
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
        onClick = {},
        fitOrWrapTitle = true,
        minTitleFontSize = 7.sp,
    )
}

@Composable
fun WearTAKSplitToggleChip(
    appIcon: @Composable () -> Unit = {}, //Optional icon
    title: String, //Upper text of chip
    label: String?, //Lower text of chip
    checked: Boolean, //Whether toggle is enabled or not
    onCheckedChange: (Boolean) -> Unit, //What function/behavior happens when chip is toggled
    onClick: () -> Unit, //What happens when selectable side of chip is clicked
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    singleLineTitle: Boolean = false,
    fitSingleLineTitle: Boolean = false,
    fitOrWrapTitle: Boolean = false,
    minTitleFontSize: TextUnit = 8.sp,
    secondaryMaxLines: Int = 1,
    toggleDescription: String? = null,
    ){
    SplitToggleChip(
        label = {
            appIcon()
            if (fitOrWrapTitle) {
                FittedOrWrappedSettingsText(title,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.body1.copy(fontSize = 14.sp),
                    minFontSize = minTitleFontSize)
            } else if (fitSingleLineTitle && LocalDensity.current.fontScale < 1.3f) {
                FittedTopMetricText(
                    title, modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.body1.copy(fontSize = 14.sp),
                    minFontSize = minTitleFontSize,
                )
            } else {
                Text(title, fontSize = 14.sp, maxLines = if (singleLineTitle) 1 else 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterVertically))
            }
        },
        secondaryLabel = label?.let { label -> @Composable {
            Text(label, maxLines = secondaryMaxLines, overflow = TextOverflow.Ellipsis)
        } },
        checked = checked,
        toggleControl = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.size(24.dp).then(if (toggleDescription != null) Modifier.semantics {
                        contentDescription = toggleDescription
                    } else Modifier)
            )
        },
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        onClick = { onClick() } ,
        modifier = modifier
            .fillMaxWidth()
//            .padding(bottom = 3.dp)
    )
}
//Used when an item in a list needs to be individually edited.
// Typically the primary option is to delete it, and secondary is to edit the item. The chip that expands can be any chip type (toggle, radio, etc)
@OptIn(ExperimentalWearMaterialApi::class)
@Composable
fun WearTAKSwipeToRevealChip (
    onPrimaryActionClick: () -> Unit, //What happens when 3 dots are selected
    onSecondaryActionClick: () -> Unit, //What happens when trash can is selected
    chipType: @Composable (Pair<CoroutineScope, RevealState>) -> Unit = {}, //What kind of chip displays (also requires its own chip composable values)
    revealState: RevealState = rememberRevealState(), //Used for revealing the chip
    scope: CoroutineScope = rememberCoroutineScope(), //Used for revealing the chip
    testTag: String? = null,
){
    val deleteLabel = stringResource(R.string.delete)
    val editLabel = stringResource(R.string.accessibility_edit)
    SwipeToRevealChip(
        revealState = revealState,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .semantics {
                // Use custom actions to make the primary and secondary actions accessible
                customActions =
                    listOf(
                        CustomAccessibilityAction(deleteLabel) {
                            onPrimaryActionClick()
                            true
                        },
                        CustomAccessibilityAction(editLabel) {
                            onSecondaryActionClick()
                            true
                        }
                    )
            },
        primaryAction = {
            SwipeToRevealPrimaryAction(
                modifier = if (testTag != null) Modifier.testTag("${testTag}_delete") else Modifier,
                revealState = revealState,
                icon = { Icon(SwipeToRevealDefaults.Delete, stringResource(R.string.delete)) },
                label = { Text(stringResource(R.string.delete)) },
                onClick = { onPrimaryActionClick(); scope.launch {revealState.animateTo(targetValue = RevealValue.RightRevealed)}}
            )
        },
        secondaryAction = {
            SwipeToRevealSecondaryAction(
                modifier = if (testTag != null) Modifier.testTag("${testTag}_edit") else Modifier,
                revealState = revealState,
                onClick = { onSecondaryActionClick() }
            ) {
                Icon(SwipeToRevealDefaults.MoreOptions, editLabel)
            }
        },
        undoPrimaryAction = {
            SwipeToRevealUndoAction(
                revealState = revealState,
                label = { Text(stringResource(R.string.undo)) },
                onClick = { /* Add the undo handler for primary action */ }
            )
        },
        undoSecondaryAction = {
            SwipeToRevealUndoAction(
                revealState = revealState,
                label = { Text(stringResource(R.string.undo)) },
                onClick = { /* Add the undo handler for secondary action */ }
            )
        },
        onFullSwipe = {onPrimaryActionClick() }
    ) {
        chipType(scope to revealState)
    }
}
// Used when multiple items in a list can be selected at the same time.  Currently only used for allergy selection
@Composable
fun <T> WearTAKMultipleChoiceCheckboxChip(
    selectedIndices: SnapshotStateList<Int>, //Tells chip if it is a part of the selected chips
    index: Int, //Which multi-select chip is being selected in group
    dataItem: String, //Text that displays in chip
    checked: Boolean, //Whether this chip is selected
    list: List<T>, //What list the chip should reference, specifically for when chips are combined
    onClick: () -> Unit //Optional function/behavior that triggers when selected
){
    ToggleChip(
        modifier = Modifier.fillMaxWidth(),
        checked = checked,
        onCheckedChange = { checked ->
            if (checked) selectedIndices += index
            else selectedIndices -= index
            onClick()
        },
        toggleControl = { Checkbox(checked = checked, enabled = true,  onCheckedChange = null) },
        label = {
            // The primary label should have a maximum 3 lines of text
            Text(dataItem, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        enabled = true,
        shape =
            if (dataItem == list.first())
                RoundedCornerShape(20.dp, 20.dp, 0.dp, 0.dp)
            else if (dataItem == list.last())
                RoundedCornerShape(0.dp, 0.dp, 20.dp, 20.dp)
            else
                RoundedCornerShape(0.dp)
    )
}

//Used for any textfield used in the app
@Composable
fun WearTAKOutlinedTextField(
    string: String, //Textfield text
    label: String, //What the textfield title is
    keyboardType: KeyboardType = KeyboardType.Unspecified, //Optional keyboard type, necessary for non-string text
    keyboardActions: KeyboardActions = KeyboardActions.Default, //Optional action when textfield is confirmed, for example if you'd like to run a Toast
    autoFocus: Boolean = false,
    @androidx.annotation.IdRes fieldId: Int = android.view.View.NO_ID,
    accessibilityError: String? = null,
    saveState: Boolean = true,
): TextFieldValue = PlatformTextField(string, label, keyboardType, keyboardActions, autoFocus, fieldId, accessibilityError, saveState)

//Used when the user should have the ability to cancel whatever they entered
@Composable
fun WearTAKConfirmCancelButtons(
    onClickCancel: () -> Unit, //Action that happens when clicking X button
    onClickConfirm: () -> Unit //Action that happens when clicking check button
) {
    Box(
        contentAlignment = Alignment.Center,
    ) {
        Row(modifier = Modifier.align(Alignment.BottomCenter)) {
            IconButton(
                onClick = onClickCancel,
                modifier = Modifier
                    .testTag("form_cancel")
                    .size(50.dp)
                    .border(1.dp, color = Color.Black, shape = CircleShape),
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = Color.Red,
                    containerColor = Color.DarkGray,
                ),
            ) {
                Icon(imageVector = Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))

            }
            Spacer(modifier = Modifier.width(20.dp))
            IconButton(
                onClick = onClickConfirm,
                modifier = Modifier
                    .testTag("form_confirm")
                    .size(50.dp)
                    .border(1.dp, color = Color.Black, shape = CircleShape),
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = Color.Black,
                    containerColor = colors.primary
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.confirm),
                    tint = Color.Black
                )

            }
        }
    }
}

//Used to return to previous page
@Composable
fun WearTAKBackButton(
    onClick: () -> Unit,
    compact: Boolean = false
) {
    Button(
        onClick = { onClick() },
        modifier = Modifier.testTag("settings_back").size(height = 48.dp, width = if (compact) 48.dp else 80.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Gray,
            contentColor = Color.Red
        ),
        // Default 24dp horizontal padding would leave no room for the arrow in a 48dp circle.
        contentPadding = if (compact) PaddingValues(0.dp) else ButtonDefaults.ContentPadding,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.route_back),
            modifier = Modifier.size(24.dp),
        )
    }
}
//Used wherever a string value needs to be edited
@Composable
fun WearTAKStringEntryPage(
    navController: NavController, //Navcontroller passed from navhost
    item: String, //What value is being edited by textfield
    label: String, //Title of the textfield
    confirmFunction: (String) -> Unit, //What happens when string is confirmed,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    validate: (String) -> String? = { null },
    confirmOnImeDone: Boolean = false,
    autoFocus: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(bottom = 16.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        var textField = TextFieldValue()

        fun confirm() {
            focusManager.clearFocus()
            val error = validate(textField.text)
            if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                return
            }
            confirmFunction(textField.text)
            navController.popBackStack()
        }

        textField = WearTAKOutlinedTextField(
            item,
            label,
            keyboardType = keyboardType,
            keyboardActions = if (confirmOnImeDone) KeyboardActions(onDone = { confirm() }) else keyboardActions,
            autoFocus = autoFocus
        )
        Row(modifier = Modifier.align(Alignment.BottomCenter)) {
            WearTAKConfirmCancelButtons(
                onClickCancel = {
                    Log.d(TAG, "$label Settings NOT saved")
                    navController.popBackStack()
                },
                onClickConfirm = { confirm() })
        }
    }
}

//Used wherever an int value needs to be edited
@Composable
fun WearTAKIntEntryPage(
    navController: NavController, //Navcontroller passed from navhost
    item: Int, //What value is being edited by textfield
    label: String, //Title of the textfield
    maximum: Int = 0, //Maximum value a user can enter, toast appears when exceeded
    minimum: Int = 0, //Minimum value a user can enter, toast appears when under
    context: Context, //Passed context for toasts
    confirmFunction: (Int) -> Unit //What happens when string is confirmed
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(bottom = 16.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        var textField = TextFieldValue()
        val focusManager = LocalFocusManager.current

        fun validValue(): Int? {
            val text = textField.text
            val value = text.toIntOrNull()
            val error = when {
                text.isEmpty() -> context.getString(R.string.please_enter_a_value)
                value == null || !text.isDigitsOnly() -> context.getString(R.string.invalid_number)
                value > maximum -> context.getString(R.string.value_exceeds_maximum_please_re_enter)
                value < minimum -> context.getString(R.string.value_below_minimum)
                else -> null
            }
            if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                return null
            }
            return value
        }
        textField = WearTAKOutlinedTextField(
            item.toString(),
            label,
                KeyboardType.Number ,
                KeyboardActions(
                    onDone = {
                        if (validValue() != null) focusManager.clearFocus()
                    }
                )
        )
        Row(modifier = Modifier.align(Alignment.BottomCenter)) {
            WearTAKConfirmCancelButtons(
                onClickCancel = {
                    Log.d(TAG, "$label Settings NOT saved")
                    navController.popBackStack()
                },
                onClickConfirm = {
                    validValue()?.let { value ->
                        confirmFunction(value)
                        navController.popBackStack()
                    }
                })
        }
    }
}

@Composable
fun WearTAKPicker(
    title: String,
    navController: NavController,
    columnOneState: Int?,
    columnTwoState: Int?,
    columnOneAmount: Int,
    columnTwoAmount: Int,
    columnOneText: String = "",
    columnTwoText: String = "",
    onClickConfirmOne: (PickerState) -> Unit,
    onClickConfirmTwo: (PickerState) -> Unit,
){
    var selectedColumn by remember { mutableStateOf(0) }
    val textStyle = MaterialTheme.typography.display1

    val firstColumnState =
        rememberPickerState(initialNumberOfOptions = columnOneAmount, initiallySelectedOption = columnOneState!!.toInt()-1)
    val firstColumnContentDescription by remember {
        derivedStateOf { "${firstColumnState.selectedOption + 1} first column" }
    }
    val secondColumnState =
        rememberPickerState(initialNumberOfOptions = columnTwoAmount, initiallySelectedOption = columnTwoState!!.toInt())
    val secondColumnContentDescription by remember {
        derivedStateOf { "${secondColumnState.selectedOption} second column" }
    }
    @Composable
    fun Option(column: Int, text: String) =
        Box(modifier = Modifier.fillMaxSize()) {
            Text(
                text = text,
                style = textStyle,
                color =
                    if (selectedColumn == column) colors.secondary
                    else colors.onBackground,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .wrapContentSize()
                        .pointerInteropFilter {
                            if (it.action == MotionEvent.ACTION_DOWN) selectedColumn =
                                column
                            true
                        },
            )
        }
    WearTAKPageWithConfirmCancel(
        title = title,
        columnContent = {
            item{
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Picker(
                        readOnly = selectedColumn != 0,
                        state = firstColumnState,
                        modifier = Modifier.size(64.dp, 100.dp),
                        contentDescription = firstColumnContentDescription,
                        option = { columnOne: Int -> Option(0, "%2d".format(columnOne + 1)) },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(text = columnOneText, style = textStyle, color = colors.onBackground)
                    Spacer(Modifier.width(8.dp))
                    Picker(
                        readOnly = selectedColumn != 1,
                        state = secondColumnState,
                        modifier = Modifier.size(64.dp, 100.dp),
                        contentDescription = secondColumnContentDescription,
                        option = { columnTwo: Int -> Option(1, "%02d".format(columnTwo)) },
                    )
                    Text(text = columnTwoText, style = textStyle, color = colors.onBackground)
                }
            }
        },
        navController = navController,
        onClickConfirm = {
            onClickConfirmOne(firstColumnState)
            onClickConfirmTwo(secondColumnState)
            navController.popBackStack()
        },
        onClickCancel = {
            navController.popBackStack()
        },
    )
}
@Composable
fun WearTakScreenDimensions(
    columnContent: ScalingLazyListScope.(ScalingLazyListState) -> Unit,
    rowContent: @Composable () -> Unit,
    text: String,
    titleAction: (@Composable () -> Unit)? = null,
    reserveBottomSpace: Boolean = true,
    titleActionAtEnd: Boolean = false,
    screenTag: String = "settings_page",
    titleActionCompact: Boolean = false,
    singleLineTitle: Boolean = false,
) {
    WearTAKCIVTheme {
        val listState = rememberScalingLazyListState()
        Scaffold(
            positionIndicator = {
                PositionIndicator(scalingLazyListState = listState)
            }
        ) {
            Box(
                modifier = Modifier
                    .automationRoot(screenTag)
                    .fillMaxSize()
                    .background(colors.background)
//                    .padding(bottom = 16.dp),
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                ScalingLazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = if (reserveBottomSpace) 60.dp else 0.dp)
//                        .fillMaxHeight(.7f)
                        .align(Alignment.TopCenter),

                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    item {
                        if (titleAction == null && singleLineTitle && LocalDensity.current.fontScale < 1.3f) {
                            FittedTopMetricText(
                                value = text,
                                modifier = Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp),
                                style = MaterialTheme.typography.body1.copy(
                                    fontSize = 17.sp,
                                    textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                minFontSize = 8.sp,
                            )
                        } else if (titleAction == null) {
                            Text(
                                text = text,
                                fontSize = if (text.length!! < 20) 17.sp else 15.sp,
                                textAlign = TextAlign.Center,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .padding(bottom = 8.dp)
                            )
                        } else {
                            // Title and action share one line; the title ellipsizes rather than wrapping.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .then(if (titleActionAtEnd) Modifier.fillMaxWidth() else Modifier)
                                    .padding(horizontal = if (titleActionCompact) 0.dp else 10.dp)
                                    .padding(bottom = 8.dp)
                            ) {
                                if (titleActionCompact) {
                                    DeveloperMenuTitle(
                                        text,
                                        modifier = Modifier.weight(1f, fill = titleActionAtEnd),
                                        textStyle = MaterialTheme.typography.body1.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                } else {
                                    Text(
                                        text = text,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = titleActionAtEnd)
                                    )
                                }
                                Spacer(modifier = Modifier.width(if (titleActionCompact) 2.dp else 8.dp))
                                titleAction()
                            }
                        }
                    }
                   columnContent(listState)
                }
                Row(modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)) {
                    rowContent()
                }
            }
        }
    }
}

// Watches certs/<address>.p12 (as side-loaded over adb) while the user types the address.
@Composable
fun rememberSideloadedCertStatus(address: String): SideloadedClientCert.Status {
    val context = LocalContext.current
    val status by produceState<SideloadedClientCert.Status>(SideloadedClientCert.Status.None, address) {
        value = withContext(Dispatchers.IO) {
            SideloadedClientCert.detect(
                context.getExternalFilesDir(null)?.let { java.io.File(it, "certs") },
                address,
                diagnostic = { Log.i("SideloadedClientCert", it) }
            )
        }
    }
    return status
}

@Composable
fun SideloadedCertNotice(status: SideloadedClientCert.Status) {
    val text = when (status) {
        is SideloadedClientCert.Status.Found ->
            stringResource(R.string.cert_on_watch, status.commonName)
        SideloadedClientCert.Status.Unreadable -> stringResource(R.string.cert_on_watch_unreadable)
        SideloadedClientCert.Status.None -> return
    }
    Text(
        text = text,
        textAlign = TextAlign.Center,
        fontSize = 12.sp,
        color = if (status is SideloadedClientCert.Status.Unreadable) colors.error else colors.onSurface,
        modifier = Modifier.padding(5.dp)
    )
}

//Used for any page that needs a title and back button, used for most screens
@Composable
fun WearTAKPageWithBackArrow(
    title: String, //Screen title
    columnContent: ScalingLazyListScope.(ScalingLazyListState) -> Unit, //Screen contents
    navController: NavController, //Navcontroller passed from navhost,
    exitActivity: Boolean = false,
    exitFunction: () -> Unit = {},
    titleAction: (@Composable () -> Unit)? = null,
    screenTag: String = "settings_page",
    singleLineTitle: Boolean = false,
) {
    WearTakScreenDimensions(
        columnContent = { columnContent(it) },
        rowContent = {
            WearTAKBackButton(
                onClick = {
                    if (exitActivity) {
                        exitFunction()
                    } else {
                        navController.popBackStack()
                    }
                },
            )
        },
        title,
        titleAction,
        screenTag = screenTag,
        singleLineTitle = singleLineTitle,
    )
}

// Compact circular "+" used beside a page title, e.g. to add a TAK server.
@Composable
fun WearTAKTitleAddButton(contentDescription: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(colors.primary)
            .clickable(onClickLabel = contentDescription, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = null,
            tint = colors.onPrimary,
            modifier = Modifier.size(20.dp)
        )
    }
}

//Used for any page that needs a title and back button, used for most screens
@Composable
fun WearTAKPageWithConfirmCancel(
    title: String, //Screen title
    columnContent: ScalingLazyListScope.() -> Unit, //Screen contents
    navController: NavController, //Navcontroller passed from navhost
    onClickConfirm: () -> Unit, //Behavior when user confirms entry
    onClickCancel: () -> Unit = {}, //Optional Behavior when user cancels entry
    loadingDialogBehavior: @Composable () -> Unit = {},
    screenTag: String = "settings_form",
    titleAction: (@Composable () -> Unit)? = null,
) {
    WearTakScreenDimensions(
        columnContent = { columnContent() },
        rowContent = {
            WearTAKConfirmCancelButtons(
                onClickCancel = {
                    onClickCancel()
                    navController.popBackStack()
                },
                onClickConfirm = { onClickConfirm()}
            )
            loadingDialogBehavior()
        },
        title,
        titleAction = titleAction,
        titleActionAtEnd = titleAction != null,
        screenTag = screenTag,
    )
}

@Composable
internal fun TakServerDeleteAction(serverName: String, enabled: Boolean, onDelete: () -> Unit) {
    val showConfirmation = remember { mutableStateOf(false) }
    val description = stringResource(R.string.preset_delete, serverName)
    IconButton(
        onClick = { showConfirmation.value = true },
        enabled = enabled,
        modifier = Modifier.size(40.dp).testTag("tak_server_delete"),
    ) {
        Icon(Icons.Outlined.Delete, contentDescription = description, modifier = Modifier.size(22.dp))
    }
    WearTAKAlertDialog(
        shouldShowDialog = showConfirmation,
        text = { Text(description, textAlign = TextAlign.Center) },
        confirmButton = {
            Button(onClick = {
                showConfirmation.value = false
                onDelete()
            }, enabled = enabled, modifier = Modifier.testTag("tak_server_delete_confirm")) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = {
            Button(onClick = { showConfirmation.value = false },
                modifier = Modifier.testTag("tak_server_delete_cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

//Used for (single) selection screens
@Composable
fun WearTAKUnitSelectionPage(
    storedValue: String,
    navController: NavController,
    onSelected: (ProfileUnit) -> Unit
) {
    val units = ProfileUnit.entries
    val labels = units.map { stringResource(it.labelRes) }
    val selectedUnit = ProfileUnit.fromStored(storedValue)
    // Re-key when DataStore loads or managed configuration changes the selection.
    androidx.compose.runtime.key(storedValue) {
        WearTAKSelectionPage(
            units.indexOf(selectedUnit),
            stringResource(R.string.user_type),
            navController,
            labels,
            { onSelected(units[labels.indexOf(it)]) },
            supportingText = if (selectedUnit == null)
                stringResource(R.string.unit_legacy_value, storedValue) else null
        )
    }
}

@Composable
internal fun ReportingStrategySelectionPage(
    navController: NavController,
    enabled: Boolean,
    dynamic: Boolean,
    onSelected: (Boolean?) -> Unit,
) {
    val collator = java.text.Collator.getInstance(LocalConfiguration.current.locales[0])
    val dynamicLabel = stringResource(R.string.reporting_dynamic_short)
    val constantLabel = stringResource(R.string.reporting_constant_short)
    val disabledLabel = stringResource(R.string.disabled)
    val options = listOf(constantLabel, disabledLabel, dynamicLabel)
        .sortedWith { left, right -> collator.compare(left, right) }
    val selected = if (!enabled) disabledLabel else if (dynamic) dynamicLabel else constantLabel
    WearTAKSelectionPage(
        options.indexOf(selected),
        stringResource(R.string.reporting_strategy_choice),
        navController,
        options,
        {
            onSelected(if (it == disabledLabel) null else it == dynamicLabel)
            navController.popBackStack()
        }
    )
}

@Composable
fun <T> WearTAKSelectionPage(
    index: Int, //Which chip should be selected
    title: String, //Title of screen
    navController: NavController, //Navcontroller passed from navhost
    list: List<T>, //List used for populating selection chips
    confirmFunction: (T) -> Unit, //What happens when a chip is selected
    supportingText: String? = null,
){
    var selectedRadioIndex by remember { mutableStateOf(index) }

    WearTAKPageWithBackArrow(
        title,
        {
            if (supportingText != null) {
                item { Text(supportingText) }
            }
            itemsIndexed(list){ index, ltItem ->
                run {
                    WearTAKSelectableChip(
                        selected = index == selectedRadioIndex,
                        onClick = { selectedRadioIndex = index;
                            confirmFunction(list[selectedRadioIndex]) },
                        title = ltItem.toString(),
                        combined = true,
                        list = list
                    )
                }
            }
            item {
                Spacer(modifier = Modifier.height(15.dp))
            }
        },
    navController,
    )
}

@Composable
fun WearTAKDoubleSelectionPage(
    navController: NavController,
    categoryIndex: Int,
    selectedCategoryAndRoleIndex: Pair<Int, Int>?,
    onRoleSelected: (Pair<Int, Int>) -> Unit,
    title: String,
    list: List<String>,
    confirmFunctionCategory: (Pair<Int, Int>) -> Unit,
) {
    WearTakScreenDimensions(
        columnContent = {
            itemsIndexed(list) { index, item ->
                val isSelected =
                    selectedCategoryAndRoleIndex?.first == categoryIndex &&
                            selectedCategoryAndRoleIndex.second == index

                WearTAKSelectableChip(
                    selected = isSelected,
                    onClick = {
                        onRoleSelected(categoryIndex to index)
                    },
                    title = item,
                    combined = true,
                    list = list
                )
            }

            item {
                Spacer(modifier = Modifier.height(15.dp))
            }
        },
        rowContent = {
            WearTAKConfirmCancelButtons(
                onClickCancel = { navController.popBackStack() },
                onClickConfirm = {
                    selectedCategoryAndRoleIndex?.let { selection ->
                        confirmFunctionCategory(selection)

                        navController.popBackStack()
                    }
                }
            )
        },
        text = title
    )
}

//Used for multi-selection pages, currently only works for string lists
@Composable
fun WearTAKMultipleSelectionPage(
    title: String, //Screen title
    navController: NavController, //Navcontroller passed from navhost
    repoList: List<String>, //List of stored selected values from data repo
    nameList: List<String>, //List of what selection chips should be named
    confirmFunction: (List<String>) -> Unit, //What happens when a chip is selected
){

    val initialIndices = remember(repoList) {
        repoList.mapNotNull { item ->
            nameList.indexOf(item)
                .takeIf { it >= 0 }
        }
    }

    val selectedIndices = remember {
        // start with whatever LiveData says
        mutableStateListOf<Int>().apply { addAll(initialIndices) }
    }

    LaunchedEffect(repoList) {
        selectedIndices.clear()
        selectedIndices.addAll(initialIndices)
    }
    WearTAKPageWithBackArrow(
        title,
        {
            itemsIndexed(nameList) { index, dataItem ->
                run {
                    var checked = index in selectedIndices
                    WearTAKMultipleChoiceCheckboxChip(
                        selectedIndices,
                        index,
                        dataItem,
                        checked,
                        nameList,
                        {
                            val selectedItems = selectedIndices.map { idx -> nameList[idx] }
                            confirmFunction(selectedItems.toList())
                            Log.d("DataStoreDebug", "${selectedItems.toList()}")
                        })
                }
            }
           item { Spacer(modifier = Modifier.height(15.dp)) }
        },
        navController,
    )
}

//For personal weartak use, not plugin architecture
@Composable
fun WearTAKDebugVersionText(
    wearTakInfo: DataRepository.WearTakInfo,
    devModeEnabled: Boolean,
    onDebugToggled: ((Boolean) -> Unit)? = null, // optional hook if you want to do extra stuff
    settingsVm: WearTAKSettingsViewModel
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colors = colors

    var versionTapCount by remember { mutableStateOf(0) }
    var lastVersionTapTime by remember { mutableStateOf(0L) }
    var currentToast by remember { mutableStateOf<Toast?>(null) }

    val tapsRequired = 8
    val timeoutMs = 1500L   // max gap between taps

    fun showTopToast(message: String) {
        // Cancel any old toast so they don't queue up
        currentToast?.cancel()

        val toast = Toast.makeText(context, message, Toast.LENGTH_SHORT)
        toast.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, 50)
        toast.show()
        currentToast = toast
    }

    Column(
        modifier = Modifier.padding(top = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            modifier = Modifier.clickable {
                val now = System.currentTimeMillis()

                if (now - lastVersionTapTime > timeoutMs) {
                    versionTapCount = 0
                }

                versionTapCount++
                lastVersionTapTime = now

                if (versionTapCount in 5 until tapsRequired) {
                    val remaining = tapsRequired - versionTapCount
                    val msg = if (remaining == 1) {
                        "1 more tap to toggle debug"
                    } else {
                        "$remaining more taps to toggle debug"
                    }
                    showTopToast(msg)
                }

                if (versionTapCount >= tapsRequired) {
                    versionTapCount = 0

                    coroutineScope.launch {
                        val newValue = !devModeEnabled

                        settingsVm.storeEnableWearTakDevMode(newValue)

                        Log.d(TAG, "~~~ DEBUG MODE ${if (newValue) "ENABLED" else "DISABLED"} ~~~")

                        withContext(Dispatchers.Main) {
                            val toastText = if (newValue) {
                                "Debug tools enabled"
                            } else {
                                "Debug tools disabled"
                            }
                            showTopToast(toastText)
                        }

                        onDebugToggled?.invoke(newValue)
                    }
                }
            },
            text = stringResource(
                R.string.version,
                wearTakInfo.versionNumber
            ),
            fontSize = 11.sp,
            color = if (devModeEnabled) Color.Red else colors.primary,
        )

        if (devModeEnabled) {
            Text(
                text = "Code ${wearTakInfo.versionCode}",
                fontSize = 9.sp,
                color = Color.Red,
            )

            Text(
                text = "${wearTakInfo.gitBranch}@${wearTakInfo.gitCommit}",
                fontSize = 9.sp,
                color = Color.Red,
                maxLines = 1,
            )

            Text(
                text = wearTakInfo.buildType,
                fontSize = 9.sp,
                color = Color.Red,
            )
        }
    }
}


// Custom Screens
@Composable
private fun WearTAKRegistrationDialogs(
    registration: TakServerRegistration.State,
    serverDetailsChanged: MutableState<Boolean>,
    navController: NavController,
    servers: List<DataRepository.TakServerItem>,
    allowCaImport: Boolean,
) {
    val shouldShowLoadingDialog = remember(registration) { mutableStateOf(registration.isLoading) }
    val shouldShowConfirmDialog = remember(registration) { mutableStateOf(!registration.isLoading) }
    val isServerConnected = remember(registration) {
        mutableStateOf(registration.status == TakServerRegistration.Status.CONNECTED)
    }
    val isDuplicate = remember(registration) {
        mutableStateOf(registration.status == TakServerRegistration.Status.DUPLICATE)
    }
    val isNetworkConnected = remember(NetworkManager.isNetworkConnected) {
        mutableStateOf(NetworkManager.isNetworkConnected)
    }
    WearTAKLoadingDialog(shouldShowLoadingDialog, stringResource(R.string.registering_device_with_tak_server))
    WearTAKServerDialog(
        shouldShowDialog = shouldShowConfirmDialog,
        shouldShowLoadingDialog = shouldShowLoadingDialog,
        isNetworkConnected = isNetworkConnected,
        navController = navController,
        isServerConnected = isServerConnected,
        serverDetailsChanged = serverDetailsChanged,
        failure = registration.failure,
        onRetry = { TAKConnectService.retryServerRegistration() },
        isDuplicate = isDuplicate,
        onImportCa = if (allowCaImport && servers.any { it.serverId == registration.serverId }) {
            {
                val index = servers.indexOfFirst { it.serverId == registration.serverId }
                shouldShowConfirmDialog.value = false
                serverDetailsChanged.value = false
                navController.navigate("edit_server_screen/$index?importCa=true") {
                    popUpTo("tak_servers")
                }
            }
        } else null,
    )
}

@Composable
fun WearTAKServerDialog(
    shouldShowDialog: MutableState<Boolean>,
    shouldShowLoadingDialog: MutableState<Boolean>,
    isNetworkConnected: MutableState<Boolean>,
    navController: NavController,
    isServerConnected: MutableState<Boolean>,
    serverDetailsChanged: MutableState<Boolean>,
    isDuplicate: MutableState<Boolean>,
    failure: com.aitech.weartak_civ.data.takserver.TakConnectionFailure? = null,
    onImportCa: (() -> Unit)? = null,
    onRetry: () -> Unit
    ){
    WearTAKAlertDialog(
        shouldShowDialog = shouldShowDialog,
        shouldShowLoadingDialog = shouldShowLoadingDialog,
        modifier = Modifier.wrapContentHeight(),
        title ={
            if (isDuplicate.value) {
                Text(stringResource(R.string.duplicate_tak_server), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            } else if (isServerConnected.value) {
                Text(stringResource(R.string.registration_complete), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            } else {
                Text(stringResource(R.string.registration_failed), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 15.dp))
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!isDuplicate.value) {
                    if (isServerConnected.value) {
                        Text(stringResource(R.string.tak_server_registration_succeeded), textAlign = TextAlign.Center)
                    } else {
                        Text(failure?.displayMessage(LocalContext.current) ?: stringResource(
                            if (isNetworkConnected.value) R.string.registration_failed
                            else R.string.network_disconnected_try_later),
                            textAlign = TextAlign.Center, fontSize = 13.sp)
                        if (failure?.untrustedServerCa == true && onImportCa != null) {
                            ServerCaImportAction(onClick = onImportCa)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Log.d(TAG, "ServerRegistrationDialog confirmButton: isNetworkConnected=${isNetworkConnected.value}, isServerConnected=${isServerConnected.value}, shouldShowDialog=${shouldShowDialog.value}")
            if (!isDuplicate.value && isNetworkConnected.value && !isServerConnected.value) {
                // Create retry button only if network is connected && server is NOT connected
                Log.d(TAG, "ServerRegistrationDialog confirmButton: RetryButton is shown")
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(0.45f),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.LightGray,
                    ),
                ) {
                    Text(text = stringResource(R.string.retry), fontSize = if(stringResource(R.string.retry).length!!<9) 15.sp else 13.sp, color = Color.Black)
                }
            } else {
                Log.d(TAG, "ServerRegistrationDialog confirmButton: RetryButton is NOT shown")
            }
        },
        dismissButton = {
            Button(
                onClick = {
                    shouldShowDialog.value = false
                    serverDetailsChanged.value = false
                    isDuplicate.value = false
                    navController.navigate("tak_servers") {
                        popUpTo(("tak_servers")) {
                            inclusive = true
                        }
                    }
                },
                contentPadding = PaddingValues(0.dp),
                modifier = if (isServerConnected.value) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(0.45f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Gray,
                )
            ) {
                if (isServerConnected.value) {
                    Text(text = stringResource(R.string.okay))
                } else {
                    Text(text = stringResource(R.string.cancel))
                }
            }
        }
    )
}

@Composable
fun WearTAKSitxGroupSetting (
    navController: NavController,
    dataList: List<SitxTakService.TakServerItem>,
    sitxGroup: SitxTakService.TakServerItem?,
    sitxGroupStatus: SitxGroupStatus,
    settingsVm: WearTAKSettingsViewModel
) {
    val groupChanged = remember { mutableStateOf(false) }
    val initialIndex = settingsVm.findSitxGroupIndex(sitxGroup, dataList)
    var selectedRadioIndex by remember(initialIndex) { mutableStateOf(initialIndex) }
    WearTAKPageWithBackArrow(
        "Sit(x) Group",
        {
            if (dataList.isNullOrEmpty()) {
                item {
                    CircularProgressIndicator()
                    Text(
                        text = "Loading Sit(x) Groups",
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(vertical = 10.dp, horizontal = 20.dp)
//                                .align(Alignment.CenterHorizontally)
                    )
                }
            }
            itemsIndexed(dataList){ index, ltItem ->
                run {
                    WearTAKSelectableChip(
                        selected = index == selectedRadioIndex,
                        onClick = { selectedRadioIndex = index },
                        title = ltItem.name,
                        combined = true,
                        list = dataList
                    )
                }
            }
            item {
                Spacer(modifier = Modifier.height(15.dp))
            }
        },
        navController,
        exitActivity = true,
        exitFunction = {
            if (selectedRadioIndex != -1) {
                if (sitxGroup?.flowTag != dataList[selectedRadioIndex].flowTag) {
                    groupChanged.value = true
                    sitxTakGroup = dataList[selectedRadioIndex]
                    Log.d(TAG, "sitxGroupSelected = $sitxTakGroup")
                    runBlocking {
                        SitxServiceCommandBus.trySend(
                            SitxServiceCommand.SwitchGroup(sitxTakGroup?.flowTag ?: "")
                        )
                    }
                    Log.d(
                        TAG,
                        "RadioChoiceSetting Settings saved (Sit(x) Group): ${sitxTakGroup}"
                    )
                } else {
                    navController.navigate("sitx_tak_screen") {
                        popUpTo(("sitx_tak_screen")) {
                            inclusive = true
                        }
                    }
                }
            } else {
                Toast.makeText(mainActivity, "Please select a group", Toast.LENGTH_LONG).show()
            }
        }
    )
    if (groupChanged.value) {
        Log.d(TAG, "loadingDialog: $sitxGroupStatus")
        val shouldShowLoadingDialog = remember { mutableStateOf(false) }
        val shouldShowConfirmDialog = remember { mutableStateOf(false) }
        val isGroupConnected = remember { mutableStateOf(false) }

        settingsVm.displaySitxGroupDialog(sitxGroupStatus, shouldShowLoadingDialog, shouldShowConfirmDialog, isGroupConnected)
        WearTAKLoadingDialog(shouldShowLoadingDialog, "Selecting Group")
        WearTAKAlertDialog(
            shouldShowDialog = shouldShowConfirmDialog,
            shouldShowLoadingDialog = shouldShowLoadingDialog,
            modifier = Modifier.wrapContentHeight(),
            text = {
                if (isGroupConnected.value) {
                    Text("Group Connected", textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
                } else {
                    Text("Group Connection Failed", textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 15.dp))
                }
            },
            confirmButton = {
                if (!isGroupConnected.value) {
                    Button(
                        onClick = { shouldShowConfirmDialog.value = false
                            groupChanged.value = false
                        },
                        modifier = Modifier.fillMaxWidth(0.45f),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.LightGray,
                        ),
                    ) {
                        Text(text = stringResource(R.string.retry), fontSize = 15.sp, color = Color.Black)
                    }
                } else {
                    Log.d(TAG, "SitxGroupRegistrationDialog confirmButton: RetryButton is NOT shown")
                }
            },
            dismissButton = {
                Button(
                    onClick = {
                        shouldShowConfirmDialog.value = false
                        groupChanged.value = false
                        navController.navigate("sitx_tak_screen") {
                            popUpTo(("sitx_tak_screen")) {
                                inclusive = true
                            }
                        }
                    },
                    contentPadding = PaddingValues(0.dp),
                    modifier = if (isGroupConnected.value) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(0.45f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Gray,
                    )
                ) {
                    if (isGroupConnected.value) {
                        Text(text = stringResource(R.string.okay))
                    } else {
                        Text(text = stringResource(R.string.cancel))
                    }
                }
            }
        )
        if (sitxGroupStatus == SitxGroupStatus.CONNECTED){
            settingsVm.setSelectedSitxGroup(sitxTakGroup)
            Log.d(TAG, "$sitxGroup")
        }
    }
}

@Composable
fun WearTAKSitxStatusAuthorizationScreen(navController: NavController, sitxEvent: SitxServiceEvent?) {
    var title = ""
    var secondaryText = ""
    var userCode = ""

    when (val e = sitxEvent) {
        is SitxServiceEvent.NeedsUserAction -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Needs User Action: (${e.userCode}) and (${e.verificationUriComplete})")
            title = "Authorize Device"
            userCode = e.userCode
            secondaryText = "Authorize device at: ${e.verificationUriComplete} and then press Authorize below"
        }
        is SitxServiceEvent.Pending -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Pending:(${e.userCode}) and (${e.verificationUriComplete}) with (${e.message})")
            title = "Pending Auth"
            userCode = e.userCode
            secondaryText = "Device authorization pending: ${e.message}"
        }
        is SitxServiceEvent.Error -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Error: ${e.message}")
            title = "Error"
            secondaryText = "Error: ${e.message}"
        }
        is SitxServiceEvent.Info -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Info: ${e.message}")
            title = "Info"
            secondaryText = "Info: ${e.message}"
        }
        is SitxServiceEvent.Authorized -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Authorized: ${e.message}")
            title = "Device Authorized"
            secondaryText = "Device Authorized: ${e.message}"
        }
        is SitxServiceEvent.SocketsConnected -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) SocketsConnected(${e.count}): ${e.message}")
            title = "Sit(x) Connected"
            secondaryText = "Connected to Sit(x): ${e.message}"
        }
        is SitxServiceEvent.SocketStatus -> {
            title = "Socket Status"
            Log.d(TAG, "SitxStatusAuthorizationScreen Sit(x) SocketStatus(flowTag=${e.flowTag}, status=${e.status}): ${e.message}")
            secondaryText = "Connected to Sit(x) w/ ${e.status}: ${e.message}"
        }
        is SitxServiceEvent.Disconnected -> {
            Log.i(TAG, "SitxStatusAuthorizationScreen Sit(x) Disconnected")
            title = "Sit(x) Disconnected"
            secondaryText = "Disconnected from Sit(x)"
        }
        else -> Unit
    }

    WearTAKCIVTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(vertical = 10.dp, horizontal = 20.dp)
                    .align(Alignment.CenterHorizontally)
            )
            if (sitxEvent is SitxServiceEvent.NeedsUserAction) {
                Text(
                    text = userCode,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 25.sp,
                    modifier = Modifier
                        .padding(vertical = 7.dp)
                        .align(Alignment.CenterHorizontally)
                )
            }
            Text(
                text = secondaryText,
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                lineHeight = 14.sp,
            )
            Spacer(modifier = Modifier.size(5.dp))
            Row(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.Center) {
                Button(
                    onClick = {
                        navController.navigate("sitx_tak_screen") {
                            popUpTo("sitx_tak_screen") { inclusive = true }
                        }
                    },
                    contentPadding = PaddingValues(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Gray,
                    )
                ) {
                    Text(
                        text = stringResource(R.string.dismiss),
                    )
                }

                if (sitxEvent is SitxServiceEvent.NeedsUserAction) {
                    Spacer(modifier = Modifier.size(10.dp))

                    Button(
                        onClick = {
                            SitxServiceCommandBus.trySend(SitxServiceCommand.PollDeviceToken)
                            //TODO: Might be a better method of this but it works for now
                            navController.navigate("sitx_tak_group_screen") {
                                popUpTo(("sitx_tak_group_screen")) {
                                    inclusive = true
                                }
                            }
                        },
                        contentPadding = PaddingValues(10.dp),
                        colors = ButtonDefaults.buttonColors(colors.primary),
                    ) {
                        Text(
                            text = "Authorize",
                            color = Color.Black
                        )
                    }
                } else if (sitxEvent is SitxServiceEvent.Error) {
                    Spacer(modifier = Modifier.size(10.dp))

                    Button(
                        onClick = {
                            runBlocking {
                                SitxServiceCommandBus.trySend(SitxServiceCommand.BeginAuth(
                                    baseUrl = sitxRepo.baseUrl.first(),
                                    clientId = sitxRepo.clientId.first() ?: "",
                                    callsign = callsign,
                                    deviceName = device_uid,
                                    deviceId = device_uid
                                )
                                )
                            }
                        },
                        contentPadding = PaddingValues(10.dp),
                        colors = ButtonDefaults.buttonColors(colors.primary),
                    ) {
                        Text(
                            text = "Re-Auth",
                            color = Color.Black
                        )
                    }
                }
            }
        }
        // Render the dialog ONCE, using the remembered state (no inline mutableStateOf(true))
    }
}

@Composable
fun WearTAKPluginPopupBox(
    showPopup: MutableState<Boolean>,
    titleText: String,
    description: String,
    versionNumber: String,
    compatibility: PluginCompatibilityStatus,
    loadingStatus: PluginLoadingStatus,
    errorMessage: String,
    onUninstallClick: () -> Unit = {},
) {
    if (showPopup.value) {
        Dialog(
            onDismissRequest = { showPopup.value = false },
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.DarkGray),
                shape = RectangleShape,
                modifier = Modifier
                    .fillMaxHeight(.6f)
                    .fillMaxWidth(.8f)
            ) {
                Column(
                    modifier = Modifier
                        .padding(10.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        text = titleText,
                        maxLines = 1,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = description,
                        maxLines = 2,
                        fontSize = 11.sp,
                        lineHeight = 11.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (loadingStatus == PluginLoadingStatus.ERROR){
                        Column(
                            Modifier
                                .background(Color.Red.copy(alpha = 0.5f))
                                .padding(5.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = "ERROR: $errorMessage",
                                color = Color.White,
                                maxLines = 4,
                                fontSize = 12.sp,
                                lineHeight = 11.sp
                            )
                        }
                    } else {
                        Column(
                            Modifier
                                .background(Color.Green)
                                .padding(5.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = "Version: $versionNumber",
                                color = Color.Black,
                                maxLines = 3,
                                fontSize = 10.sp,
                                lineHeight = 11.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Is $compatibility with WearTAK ${MainActivity.Constants.versionNumber} and is $loadingStatus",
                                color = Color.Black,
                                maxLines = 2,
                                fontSize = 10.sp,
                                lineHeight = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onUninstallClick,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Red,
                            contentColor = Color.Black,
                        ),
                    ) {
                        Text(
                            text = "Uninstall",
                            color = Color.Black,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                }
            }
        }
    }
}
//TODO: WEAR-450 see if you can use the other version of this
@Composable
fun GenericOutlinedTextField(
    liveDataState: MutableLiveData<String>,
    label: String,
    placeholder: String
): TextFieldValue {
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(liveDataState.value ?: "null"))
    }
    OutlinedTextField(
        value = textFieldValue,
        onValueChange = {
            textFieldValue = it
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        label = { Text(text = label, color = colors.primary) },
        placeholder = { Text(text = placeholder, color = colors.primary) },
        textStyle = TextStyle(color = colors.primary)
    )
    return textFieldValue
}

@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKTitleChipPreview() {
    WearTAKTitleChip(
        icon = { Icon(painterResource(R.drawable.bloodhound), "Bloodhound") },
        title = "Title Chip",
        route = "",
        onClick = {  },
        navController = rememberNavController()
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKTitleChipWithStatePreview() {
    WearTAKTitleChipWithState(
        icon = { Icon(painterResource(R.drawable.bloodhound), "Bloodhound") },
        title = "Title Chip",
        route = "",
        onClick = {  },
        state = "State",
        navController = rememberNavController()
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKToggleChipPreview() {
    WearTAKToggleChip(
        checkedLive = true,
        onCheckedChange = { },
        title = "Toggle Chip",
        description = stringResource(R.string.on_off)
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKSelectableChipPreview() {
    WearTAKSelectableChip(
        selected = true,
        onClick = { },
        title = "Selectable Chip",
        combined = false,
        list = listOf(""),
    )
}

@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKSplitToggleChipPreview() {
    WearTAKSplitToggleChip(
        title = "Split Toggle Chip",
        label = "Secondary Label",
        checked = true,
        onCheckedChange = {},
        onClick = { }
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKSwipeToRevealChipPreview() {
    WearTAKSwipeToRevealChip(
        onPrimaryActionClick = {  },
        onSecondaryActionClick = { },
        chipType = { WearTAKTitleChip(
            title = "Title Chip",
            route = "",
            onClick = {  },
            navController = rememberNavController()
        )},
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKMultipleChoiceCheckboxChipPreview() {
    val selectedIndices = remember {
        // start with whatever LiveData says
        mutableStateListOf<Int>().apply {  }
    }
    WearTAKMultipleChoiceCheckboxChip(
        selectedIndices = selectedIndices,
        index = 0,
        dataItem = "Multi Select Chip",
        checked = true,
        list = listOf(""),
        onClick = {}
    )
}
@Preview(widthDp = 192, heightDp = 70, showBackground = false)
@Composable
fun WearTAKOutlinedTextFieldPreview() {
    WearTAKOutlinedTextField(
        string = "Textfield",
        label = "Textfield",
    )
}
@Preview(widthDp = 192, heightDp = 50, showBackground = false)
@Composable
fun WearTAKConfirmCancelButtonsPreview() {
    WearTAKConfirmCancelButtons(
        onClickCancel = {  },
        onClickConfirm = {  }
    )
}
@Preview(widthDp = 100, heightDp = 50, showBackground = false)
@Composable
fun WearTAKBackButtonPreview() {
    WearTAKBackButton(
        onClick = {  }
    )
}
@Preview(widthDp = 192, heightDp = 192, showBackground = true)
@Composable
fun WearTAKStringEntryPagePreview() {
    WearTAKStringEntryPage(
        navController = rememberNavController(),
        item = "String Entry",
        label = "String Entry Page",
        confirmFunction = {  }
    )
}
@Preview(widthDp = 192, heightDp = 192, showBackground = true)
@Composable
fun WearTAKIntEntryPagePreview() {
    WearTAKIntEntryPage(
        navController = rememberNavController(),
        item = 1,
        label = "Int Entry Page",
        maximum = 2,
        minimum = 0,
        context = LocalContext.current,
        confirmFunction = {}
    )
}
@Preview(widthDp = 192, heightDp = 192, showBackground = true)
@Composable
fun WearTAKPickerPreview() {
    WearTAKPicker(
        title = stringResource(R.string.height),
        navController = rememberNavController(),
        columnOneState = 0,
        columnTwoState = 0,
        columnOneAmount = 8,
        columnTwoAmount = 12,
        columnOneText = "",
        columnTwoText = "",
        onClickConfirmOne = {},
        onClickConfirmTwo = {}
    )
}
@Preview(widthDp = 192, heightDp = 192, showBackground = true)
@Composable
fun WearTAKPageWithBackArrowPreview() {
    WearTAKPageWithBackArrow(
        title = "Page with Back Arrow",
        columnContent = {},
        navController = rememberNavController(),
    )
}
@Preview(widthDp = 192, heightDp = 192, showBackground = true)
@Composable
fun WearTAKPageWithConfirmCancelPreview() {
    WearTAKPageWithConfirmCancel(
        title = "Page with Confirm Cancel Buttons",
        columnContent = {},
        navController = rememberNavController(),
        {},
        {}
    )
}
@Preview(widthDp = 192, heightDp = 300, showBackground = true)
@Composable
fun WearTAKSelectionPagePreview() {
    WearTAKSelectionPage(
        index = 1,
        title = "Selection Page",
        navController = rememberNavController(),
        list = listOf("Item 1", "Item 2", "Item 3"),
        confirmFunction = {}
    )
}
@Preview(widthDp = 192, heightDp = 300, showBackground = true)
@Composable
fun WearTAKDoubleSelectionPagePreview() {
    var pair = (0 to 1)
    WearTAKDoubleSelectionPage(
        navController = rememberNavController(),
        categoryIndex = 0,
        selectedCategoryAndRoleIndex = pair,
        onRoleSelected =  { pair = it },
        title = "Double Selection Screen",
        list = listOf("Item 1", "Item 2", "Item 3"),
        confirmFunctionCategory = { }
    )
}
@Preview(widthDp = 192, heightDp = 300, showBackground = true)
@Composable
fun WearTAKMultipleSelectionPagePreview() {
    WearTAKMultipleSelectionPage(
        title = "Multiple Selection Page",
        navController = rememberNavController(),
        repoList = listOf("Item 1", "Item 2", "Item 3"),
        nameList = listOf("Item 1", "Item 2", "Item 3"),
        confirmFunction = {  }
    )
}

@Composable
internal fun TakGovLinkPage(
    navController: NavController,
    state: TakGovLinkUiState,
    onStartLinking: () -> Unit,
    onCancelLinking: () -> Unit,
    onRemoveLink: () -> Unit,
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.takgov_link_remove_title)) },
            text = { Text(stringResource(R.string.takgov_link_remove_message)) },
            confirmButton = {
                Button(onClick = {
                    confirmRemove = false
                    onRemoveLink()
                }) {
                    Text(stringResource(R.string.takgov_link_remove_confirm))
                }
            },
            dismissButton = {
                Button(onClick = { confirmRemove = false }) {
                    Text(stringResource(R.string.takgov_link_cancel))
                }
            },
        )
    }

    WearTAKPageWithBackArrow(
        title = stringResource(R.string.my_takgov_link),
        navController = navController,
        columnContent = {
            if (state.linked == true) {
                item {
                    Text(
                        text = stringResource(
                            when (state.accessLevel) {
                                TakGovAccessLevel.MIL -> R.string.takgov_linked_mil
                                TakGovAccessLevel.CIV -> R.string.takgov_linked_civ
                                null -> R.string.takgov_linked
                            }
                        ),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    )
                }
                item {
                    TakGovActionChip(
                        title = stringResource(R.string.takgov_link_remove),
                        onClick = { confirmRemove = true },
                    )
                }
            } else if (state.linked == false) {
                if (state.storageError) {
                    item {
                        TakGovActionChip(
                            title = stringResource(R.string.takgov_link_remove),
                            onClick = { confirmRemove = true },
                        )
                    }
                }
                state.userCode?.let { code ->
                    item {
                        Text(
                            text = code,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .testTag("takgov_user_code"),
                        )
                    }
                    item {
                        Text(
                            text = TakGovDeviceAuthorizationRepository.REGISTER_DEVICE_URL,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("takgov_registration_url"),
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.takgov_link_waiting),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                        )
                    }
                    item {
                        TakGovActionChip(
                            title = stringResource(R.string.takgov_link_cancel),
                            onClick = onCancelLinking,
                        )
                    }
                } ?: item {
                    TakGovActionChip(
                        title = stringResource(R.string.takgov_link_start),
                        onClick = onStartLinking,
                        enabled = !state.isBusy && !state.storageError,
                    )
                }
                if (state.isBusy && state.userCode == null) {
                    item {
                        Text(
                            text = stringResource(R.string.takgov_link_requesting),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                        )
                    }
                }
                val statusMessage = when {
                    state.storageError -> R.string.takgov_link_storage_error
                    state.actionError -> R.string.takgov_link_error
                    state.phase == TakGovLinkPhase.DENIED -> R.string.takgov_link_denied
                    state.phase == TakGovLinkPhase.EXPIRED -> R.string.takgov_link_expired
                    else -> null
                }
                statusMessage?.let { message ->
                    item {
                        Text(
                            text = stringResource(message),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colors.error,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                        )
                    }
                }
            } else {
                if (state.storageError) {
                    item {
                        TakGovActionChip(
                            title = stringResource(R.string.takgov_link_remove),
                            onClick = { confirmRemove = true },
                        )
                    }
                }
                item {
                    Text(
                        text = stringResource(
                            if (state.storageError) {
                                R.string.takgov_link_storage_error
                            } else {
                                R.string.takgov_link_checking
                            }
                        ),
                        textAlign = TextAlign.Center,
                        color = if (state.storageError) MaterialTheme.colors.error else MaterialTheme.colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    )
                }
            }
        },
    )
}

@Composable
private fun TakGovActionChip(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Chip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(title) },
        colors = ChipDefaults.chipColors(
            backgroundColor = Color.DarkGray,
            contentColor = Color.White,
            secondaryContentColor = Color.LightGray,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
