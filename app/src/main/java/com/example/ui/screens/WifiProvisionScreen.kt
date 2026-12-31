package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.EspBleDeviceItem
import com.example.model.EspProtoVerInfo
import com.example.model.EspProvisionCredentialsProvider
import com.example.model.EspProvisionPhase
import com.example.model.EspQrConfig
import com.example.model.EspSecurityMode
import com.example.model.EspTransportMode
import com.example.model.EspWifiApItem
import com.example.model.IST_VENDOR_NAME
import com.example.model.ParsedProvisionQr
import com.example.model.ProvisionQrParser
import com.example.model.WifiProvisionState
import com.example.model.WifiProvisionStep
import com.example.model.WifiScanState
import com.example.ui.components.DetailRow
import com.example.ui.components.ErrorBanner
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.TimeZoneFieldSection
import com.example.ui.components.WifiAutoScanSection
import com.example.ui.components.WifiPickerDialog
import com.example.ui.theme.InkBlack
import com.example.ui.theme.MonoTextStyle
import com.example.ui.theme.MutedInk
import com.example.ui.theme.PendingAmber
import com.example.ui.theme.PendingAmberBg
import com.example.ui.theme.PendingAmberBorder
import com.example.ui.theme.ProvisionedGreen
import com.example.ui.theme.ProvisionedGreenBg
import com.example.ui.theme.ProvisionedGreenBorder
import com.example.ui.theme.PureWhiteSurface
import com.example.ui.theme.SoftSurfaceVariant
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TechBlue
import com.example.ui.theme.TechBlueBorder
import com.example.ui.theme.TechBlueContainer
import com.example.wifi.EspProvisionHelper
import com.example.wifi.WifiScannerHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WifiProvisionScreen(
    state: WifiProvisionState,
    onSelectTransport: (EspTransportMode) -> Unit,
    onSelectSecurity: (EspSecurityMode) -> Unit,
    onDeviceAliasChange: (String) -> Unit,
    onBlePrefixChange: (String) -> Unit,
    onSoftApSsidChange: (String) -> Unit,
    onSoftApPasswordChange: (String) -> Unit,
    onSoftApSuffixFilterChange: (String) -> Unit = {},
    onUsernameChange: (String) -> Unit,
    onPopChange: (String) -> Unit,
    onApplyQrConfig: (EspQrConfig) -> Unit,
    onApplyScannedSoftApWifi: (ssid: String, password: String) -> Unit,
    onApplyScannedTargetWifi: (ssid: String, password: String, customMessage: String?) -> Unit,
    onProceedToConnect: () -> Boolean,
    onBackToSetup: () -> Unit,
    onBackToConnect: () -> Unit,
    onSetBleScanning: (Boolean) -> Unit,
    onBleDeviceFound: (EspBleDeviceItem) -> Unit,
    onSetConnecting: (deviceName: String, deviceId: String) -> Unit,
    onConnectingStageChange: (String) -> Unit = {},
    onDeviceConnected: (EspProtoVerInfo) -> Unit,
    onConnectionFailed: (String) -> Unit,
    onDeviceDisconnected: () -> Unit,
    onSetDeviceWifiScanning: (Boolean) -> Unit,
    onDeviceWifiReceived: (List<EspWifiApItem>) -> Unit,
    onDeviceWifiFailed: (String) -> Unit,
    onTargetSsidChange: (String) -> Unit,
    onTargetPasswordChange: (String) -> Unit,
    onTargetTimeZoneChange: (String) -> Unit = {},
    onPrepareProvision: () -> Boolean,
    onProvisionProgress: (EspProvisionPhase) -> Unit,
    onProvisionSuccess: () -> Unit,
    onProvisionFailed: (String) -> Unit,
    onSoftApNetworkRestored: (String) -> Unit = {},
    onSoftApNetworkRestoreTimeout: () -> Unit = {},
    onRetrySoftApNetworkCheck: () -> Unit = {},
    onOpenSoftApBindDialog: () -> Unit = {},
    onDismissSoftApBindDialog: () -> Unit = {},
    onSoftApBindDeviceNameChange: (String) -> Unit = {},
    onConfirmSoftApBind: (Boolean) -> Boolean = { true },
    onResetFlow: () -> Unit,
    onGoToDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var popVisible by remember { mutableStateOf(false) }
    var softApPwdVisible by remember { mutableStateOf(false) }
    var targetPwdVisible by remember { mutableStateOf(false) }
    var showSetupQrScanner by remember { mutableStateOf(false) }
    var showTargetWifiQrScanner by remember { mutableStateOf(false) }
    var pendingSoftApOrTargetWifiQr by remember { mutableStateOf<ParsedProvisionQr.WifiCredentials?>(null) }

    var hasBlePerm by remember { mutableStateOf(EspProvisionHelper.hasBlePermissions(context)) }
    var isBtEnabled by remember { mutableStateOf(EspProvisionHelper.isBluetoothEnabled(context)) }
    var bleScanTrigger by remember { mutableIntStateOf(0) }

    // Local phone Wi-Fi scanner (used both for SoftAP hotspot discovery on SETUP/SCAN_AND_CONNECT & fallback on WIFI_CONFIG)
    var phoneWifiScanState by remember { mutableStateOf(WifiScanState()) }
    var phoneWifiScanTrigger by remember { mutableIntStateOf(0) }
    var showAllSoftApPicker by remember { mutableStateOf(false) }
    var showAllPhoneWifiPicker by remember { mutableStateOf(false) }

    val isPhoneWifiScanActive =
        (state.step == WifiProvisionStep.SETUP && state.transport == EspTransportMode.SOFTAP) ||
            (state.step == WifiProvisionStep.SCAN_AND_CONNECT && state.transport == EspTransportMode.SOFTAP) ||
            state.step == WifiProvisionStep.WIFI_CONFIG

    val softApScanState = remember(phoneWifiScanState, state.softApSuffixFilter) {
        val filteredNetworks = if (state.softApSuffixFilter.isNotBlank()) {
            val matching = phoneWifiScanState.networks.filter {
                it.ssid.trim().uppercase().contains(state.softApSuffixFilter.trim().uppercase())
            }
            if (matching.isNotEmpty()) matching else phoneWifiScanState.networks
        } else {
            phoneWifiScanState.networks
        }
        phoneWifiScanState.copy(
            networks = WifiScannerHelper.prioritizeSoftApNetworks(
                entries = filteredNetworks,
                suffixFilter = state.softApSuffixFilter
            )
        )
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasBlePerm = EspProvisionHelper.hasBlePermissions(context)
        if (hasBlePerm) {
            bleScanTrigger++
        }
    }

    val phoneWifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        phoneWifiScanTrigger++
    }

    BackHandler(enabled = state.step != WifiProvisionStep.SETUP && !state.isProvisioning) {
        when (state.step) {
            WifiProvisionStep.SCAN_AND_CONNECT -> {
                EspProvisionHelper.stopBleScan(context)
                EspProvisionHelper.disconnectAndRelease()
                onBackToSetup()
            }
            WifiProvisionStep.WIFI_CONFIG -> {
                EspProvisionHelper.disconnectAndRelease()
                onBackToConnect()
            }
            WifiProvisionStep.SUCCESS -> {
                EspProvisionHelper.stopNetworkRestoreMonitor()
                EspProvisionHelper.disconnectAndRelease()
                onResetFlow()
            }
            WifiProvisionStep.SETUP -> Unit
        }
    }

    // Refresh Bluetooth state, permissions, active Wi-Fi scan & SoftAP network restoration on resume
    DisposableEffect(
        lifecycleOwner,
        context,
        isPhoneWifiScanActive,
        state.step,
        state.transport,
        state.pendingBindAfterSoftAp,
        state.isNetworkRestored,
        state.isWaitingForNetworkRestore,
        state.softApSsid
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasBlePerm = EspProvisionHelper.hasBlePermissions(context)
                isBtEnabled = EspProvisionHelper.isBluetoothEnabled(context)
                if (isPhoneWifiScanActive) {
                    phoneWifiScanTrigger++
                }
                if (state.step == WifiProvisionStep.SUCCESS &&
                    state.transport == EspTransportMode.SOFTAP &&
                    state.pendingBindAfterSoftAp &&
                    !state.isNetworkRestored
                ) {
                    val status = EspProvisionHelper.checkExternalNetworkStatus(context, state.softApSsid)
                    if (status.isAvailable) {
                        onSoftApNetworkRestored(status.transportLabel)
                    } else if (!state.isWaitingForNetworkRestore) {
                        onRetrySoftApNetworkCheck()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Monitor external internet restoration after SoftAP provisioning before popping up device bind dialog
    val shouldMonitorSoftApRestore = state.step == WifiProvisionStep.SUCCESS &&
        state.transport == EspTransportMode.SOFTAP &&
        state.isWaitingForNetworkRestore &&
        !state.isNetworkRestored

    DisposableEffect(shouldMonitorSoftApRestore, state.softApSsid) {
        if (shouldMonitorSoftApRestore) {
            EspProvisionHelper.startNetworkRestoreMonitor(
                context = context,
                softApSsid = state.softApSsid,
                onRestored = onSoftApNetworkRestored,
                onTimeout = onSoftApNetworkRestoreTimeout
            )
            onDispose {
                EspProvisionHelper.stopNetworkRestoreMonitor()
            }
        } else {
            onDispose { }
        }
    }

    // Release Espressif SDK resources when leaving this tab
    DisposableEffect(Unit) {
        onDispose {
            EspProvisionHelper.stopNetworkRestoreMonitor()
            EspProvisionHelper.stopBleScan(context)
            EspProvisionHelper.disconnectAndRelease()
        }
    }

    val triggerBleScan: () -> Unit = {
        hasBlePerm = EspProvisionHelper.hasBlePermissions(context)
        isBtEnabled = EspProvisionHelper.isBluetoothEnabled(context)
        if (hasBlePerm && isBtEnabled) {
            onSetBleScanning(true)
            EspProvisionHelper.startBleScan(
                context = context,
                prefix = state.blePrefix,
                onDeviceFound = onBleDeviceFound,
                onScanCompleted = { onSetBleScanning(false) },
                onFailure = { msg ->
                    onSetBleScanning(false)
                    onConnectionFailed(msg)
                }
            )
        }
    }

    // Auto-start BLE scan on entering SCAN_AND_CONNECT in BLE mode
    LaunchedEffect(state.step, state.transport, bleScanTrigger) {
        if (state.step == WifiProvisionStep.SCAN_AND_CONNECT && state.transport == EspTransportMode.BLE) {
            triggerBleScan()
        }
    }

    val triggerEspWifiScan: () -> Unit = {
        onSetDeviceWifiScanning(true)
        EspProvisionHelper.scanDeviceWifiNetworks(
            onSuccess = onDeviceWifiReceived,
            onFailed = onDeviceWifiFailed
        )
    }

    // Auto-scan Wi-Fi APs from connected ESP device on WIFI_CONFIG step
    LaunchedEffect(state.step, state.connectedDeviceId) {
        if (state.step == WifiProvisionStep.WIFI_CONFIG) {
            triggerEspWifiScan()
        }
    }

    // Auto-scan local Wi-Fi hotspots when SoftAP setup or WIFI_CONFIG is active
    DisposableEffect(isPhoneWifiScanActive, phoneWifiScanTrigger, lifecycleOwner, context) {
        if (isPhoneWifiScanActive) {
            var cleanup: (() -> Unit)? = null
            val runPhoneScan: () -> Unit = {
                cleanup?.invoke()
                cleanup = WifiScannerHelper.startAutoScan(context) { updated ->
                    phoneWifiScanState = updated
                }
            }
            runPhoneScan()
            onDispose {
                cleanup?.invoke()
            }
        } else {
            onDispose { }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Card
            item {
                Surface(
                    color = PureWhiteSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .background(TechBlueContainer, RoundedCornerShape(10.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WifiTethering,
                                    contentDescription = null,
                                    tint = TechBlue,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ESP 无线配网（无 NFC 专用）",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkBlack
                                )
                                Text(
                                    text = "基于 ESP-IDF Unified Provisioning，支持 BLE 蓝牙 / SoftAP 热点配网",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedInk
                                )
                            }
                            if (state.step == WifiProvisionStep.SETUP) {
                                OutlinedButton(
                                    onClick = { showSetupQrScanner = true },
                                    border = BorderStroke(1.dp, TechBlueBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = TechBlueContainer,
                                        contentColor = TechBlue
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("wifi_prov_qr_import_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("扫码导入", style = MaterialTheme.typography.labelMedium)
                                }
                            } else if (state.step == WifiProvisionStep.WIFI_CONFIG && !state.isProvisioning) {
                                OutlinedButton(
                                    onClick = { showTargetWifiQrScanner = true },
                                    border = BorderStroke(1.dp, TechBlueBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = TechBlueContainer,
                                        contentColor = TechBlue
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("wifi_prov_target_qr_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("扫码填WiFi", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        EspStepIndicator(currentStep = state.step)

                        // Explicit guidance for e-paper / screenless devices (§2.4)
                        Surface(
                            color = PendingAmberBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, PendingAmberBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wifi_prov_no_screen_notice")
                        ) {
                            Text(
                                text = "无屏设备提示：电子纸屏幕在配网期间不会显示二维码或进度，请以 App 本页状态为准；建议扫描串口/机身标签二维码，或点选 EP1_XXXXXX 开放热点直接配网。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkBlack,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            when (state.step) {
                WifiProvisionStep.SETUP -> {
                    // 1. Transport Selection
                    item {
                        Surface(
                            color = PureWhiteSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "1. 选择配网传输通道",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkBlack
                                    )
                                    TextButton(
                                        onClick = { showSetupQrScanner = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("wifi_prov_transport_qr_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCodeScanner,
                                            contentDescription = null,
                                            tint = TechBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "扫码自动配置",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TechBlue
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EspTransportMode.entries.forEach { mode ->
                                        val selected = state.transport == mode
                                        val icon = if (mode == EspTransportMode.BLE) {
                                            Icons.Filled.Bluetooth
                                        } else {
                                            Icons.Filled.Router
                                        }
                                        Surface(
                                            onClick = { onSelectTransport(mode) },
                                            color = if (selected) TechBlueContainer else SoftSurfaceVariant,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, if (selected) TechBlue else SubtleBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(52.dp)
                                                .testTag("wifi_prov_transport_${mode.name}")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = if (selected) TechBlue else MutedInk,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = mode.label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (selected) TechBlue else InkBlack,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.transport == EspTransportMode.BLE) {
                                    OutlinedTextField(
                                        value = state.blePrefix,
                                        onValueChange = onBlePrefixChange,
                                        label = { Text("BLE 广播名称前缀过滤（留空显示全部）") },
                                        placeholder = { Text("默认 EP1_") },
                                        singleLine = true,
                                        trailingIcon = {
                                            if (state.blePrefix.isNotEmpty()) {
                                                IconButton(onClick = { onBlePrefixChange("") }) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Clear,
                                                        contentDescription = "清除前缀",
                                                        tint = MutedInk
                                                    )
                                                }
                                            }
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_ble_prefix_input")
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("EP1_" to "EP1_", "IST_" to "IST_", "" to "全部蓝牙设备").forEach { (prefix, label) ->
                                            val active = state.blePrefix == prefix
                                            Surface(
                                                onClick = { onBlePrefixChange(prefix) },
                                                color = if (active) TechBlueContainer else SoftSurfaceVariant,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, if (active) TechBlue else SubtleBorder),
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 10.dp)
                                                ) {
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (active) TechBlue else InkBlack
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = state.softApSuffixFilter,
                                        onValueChange = onSoftApSuffixFilterChange,
                                        label = { Text("多设备热点后缀快速筛选（可选）") },
                                        placeholder = { Text("例如输入标签后6位 A1B2C3，快速区分多台 EP1_ 设备") },
                                        singleLine = true,
                                        trailingIcon = {
                                            if (state.softApSuffixFilter.isNotEmpty()) {
                                                IconButton(onClick = { onSoftApSuffixFilterChange("") }) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Clear,
                                                        contentDescription = "清除后缀过滤",
                                                        tint = MutedInk
                                                    )
                                                }
                                            }
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_softap_suffix_input")
                                    )
                                    WifiAutoScanSection(
                                        scanState = softApScanState,
                                        selectedSsid = state.softApSsid.trim(),
                                        onSelectNetwork = { network ->
                                            onSoftApSsidChange(network.ssid)
                                            if (!network.isSecured) {
                                                onSoftApPasswordChange("")
                                            }
                                        },
                                        onShowAllClick = { showAllSoftApPicker = true },
                                        onRescanClick = { phoneWifiScanTrigger++ },
                                        onRequestPermission = {
                                            phoneWifiPermissionLauncher.launch(WifiScannerHelper.REQUIRED_PERMISSIONS)
                                        },
                                        onOpenWifiSettings = { WifiScannerHelper.openWifiSettings(context) },
                                        onOpenLocationSettings = { WifiScannerHelper.openLocationSettings(context) },
                                        scanningTitle = "正在自动扫描 EP1_XXXXXX 热点...",
                                        readyTitlePrefix = "点击填入热点（EP1_ 优先）",
                                        idleTitle = "自动扫描 SoftAP 热点",
                                        emptyIdleMessage = "暂未发现周边热点，可点击刷新或手动输入 EP1_XXXXXX",
                                        sectionTag = "softap_auto_scan_section"
                                    )
                                    OutlinedTextField(
                                        value = state.softApSsid,
                                        onValueChange = onSoftApSsidChange,
                                        label = { Text("设备 SoftAP 热点名称（留空则使用当前已连热点）") },
                                        placeholder = { Text("点击上方 EP1_XXXXXX 热点自动填入") },
                                        singleLine = true,
                                        trailingIcon = {
                                            if (state.softApSsid.isNotEmpty()) {
                                                IconButton(onClick = { onSoftApSsidChange("") }) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Clear,
                                                        contentDescription = "清除热点名称",
                                                        tint = MutedInk
                                                    )
                                                }
                                            }
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_softap_ssid_input")
                                    )
                                    OutlinedTextField(
                                        value = state.softApPassword,
                                        onValueChange = onSoftApPasswordChange,
                                        label = {
                                            Text(
                                                if (state.softApPassword.isEmpty()) {
                                                    "SoftAP 热点密码（开放热点免密 · 当前留空）"
                                                } else {
                                                    "SoftAP 热点密码（开放热点可留空）"
                                                }
                                            )
                                        },
                                        placeholder = { Text("当前 Sec2 联调固件为开放热点，保持留空即可") },
                                        singleLine = true,
                                        visualTransformation = if (softApPwdVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { softApPwdVisible = !softApPwdVisible }) {
                                                Icon(
                                                    imageVector = if (softApPwdVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                    contentDescription = "切换密码可见性",
                                                    tint = MutedInk
                                                )
                                            }
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_softap_password_input")
                                    )
                                }
                            }
                        }
                    }

                    // 2. Security & Proof of Possession
                    item {
                        Surface(
                            color = PureWhiteSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Security,
                                        contentDescription = null,
                                        tint = TechBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "2. 会话安全协议 (Protocomm)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkBlack
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EspSecurityMode.entries.forEach { sec ->
                                        val selected = state.security == sec
                                        Surface(
                                            onClick = { onSelectSecurity(sec) },
                                            color = if (selected) TechBlueContainer else SoftSurfaceVariant,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, if (selected) TechBlue else SubtleBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(42.dp)
                                                .testTag("wifi_prov_security_${sec.name}")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = sec.label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (selected) TechBlue else InkBlack
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = state.security.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedInk
                                )

                                if (state.security == EspSecurityMode.SEC_2) {
                                    OutlinedTextField(
                                        value = state.username,
                                        onValueChange = onUsernameChange,
                                        label = { Text("Security 2 用户名 *") },
                                        placeholder = { Text("默认 wifiprov") },
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_username_input")
                                    )
                                }

                                if (state.security != EspSecurityMode.SEC_0) {
                                    OutlinedTextField(
                                        value = state.pop,
                                        onValueChange = onPopChange,
                                        label = { Text("Proof of Possession (PoP 校验码)") },
                                        placeholder = { Text("例如：abcd1234，若固件无 PoP 可留空") },
                                        singleLine = true,
                                        visualTransformation = if (popVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { popVisible = !popVisible }) {
                                                Icon(
                                                    imageVector = if (popVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                    contentDescription = "显示/隐藏 PoP",
                                                    tint = MutedInk
                                                )
                                            }
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = TechBlue,
                                            unfocusedBorderColor = SubtleBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wifi_prov_pop_input")
                                    )
                                }

                                Surface(
                                    color = SoftSurfaceVariant,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (state.transport == EspTransportMode.SOFTAP) {
                                            "设备 UID 与厂商由 App 向 ESP32S31 自动读取（/proto-ver）。SoftAP 热点期间无外网，待配网完成并恢复手机网络后，将自动弹出「绑定设备」操作。"
                                        } else {
                                            "设备 UID 与厂商标识无需手工输入：连接后 App 将自动向 ESP32S31 读取（/proto-ver）。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedInk,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }

                                OutlinedTextField(
                                    value = state.deviceAlias,
                                    onValueChange = onDeviceAliasChange,
                                    label = {
                                        Text(
                                            if (state.transport == EspTransportMode.SOFTAP) {
                                                "设备预填名称（可选，恢复网络后在绑定弹窗确认）"
                                            } else {
                                                "设备备注名称（可选，配网后同步保存到设备列表）"
                                            }
                                        )
                                    },
                                    placeholder = { Text("例如：大厅 1 号广告机（留空将使用设备广播名）") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = TechBlue,
                                        unfocusedBorderColor = SubtleBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("wifi_prov_alias_input")
                                )

                                if (state.qrWarnings.isNotEmpty()) {
                                    Surface(
                                        color = PendingAmberBg,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, PendingAmberBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "二维码字段提示：",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PendingAmber
                                            )
                                            state.qrWarnings.forEach { warn ->
                                                Text(
                                                    text = "• $warn",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkBlack
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.errorMessage != null) {
                        item {
                            ErrorBanner(message = state.errorMessage)
                        }
                    }

                    item {
                        Button(
                            onClick = { onProceedToConnect() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TechBlue,
                                contentColor = PureWhiteSurface
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("wifi_prov_next_connect_button")
                        ) {
                            Icon(
                                imageVector = if (state.transport == EspTransportMode.BLE) {
                                    Icons.Filled.BluetoothSearching
                                } else {
                                    Icons.Filled.Router
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (state.transport == EspTransportMode.BLE) {
                                    "下一步：扫描蓝牙设备"
                                } else {
                                    "下一步：连接设备热点"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                WifiProvisionStep.SCAN_AND_CONNECT -> {
                    item {
                        Surface(
                            color = PureWhiteSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (state.transport == EspTransportMode.BLE) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "选择待配网 BLE 设备",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = InkBlack
                                            )
                                            Text(
                                                text = if (state.blePrefix.isBlank()) {
                                                    "显示全部附近 BLE 设备"
                                                } else {
                                                    "过滤前缀：${state.blePrefix}"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MutedInk
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                if (state.isScanningBle) {
                                                    EspProvisionHelper.stopBleScan(context)
                                                    onSetBleScanning(false)
                                                } else {
                                                    triggerBleScan()
                                                }
                                            },
                                            modifier = Modifier.testTag("wifi_prov_ble_rescan_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = null,
                                                tint = TechBlue,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (state.isScanningBle) "停止扫描" else "重新扫描",
                                                color = TechBlue
                                            )
                                        }
                                    }

                                    if (!hasBlePerm) {
                                        Surface(
                                            color = PendingAmberBg,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, PendingAmberBorder)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "需要蓝牙扫描与连接权限才能发现附近 ESP 设备",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkBlack,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                OutlinedButton(
                                                    onClick = {
                                                        blePermissionLauncher.launch(
                                                            EspProvisionHelper.requiredBlePermissions()
                                                        )
                                                    },
                                                    border = BorderStroke(1.dp, PendingAmber),
                                                    modifier = Modifier.height(38.dp)
                                                ) {
                                                    Text("立即授权", color = PendingAmber)
                                                }
                                            }
                                        }
                                    } else if (!isBtEnabled) {
                                        Surface(
                                            color = PendingAmberBg,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, PendingAmberBorder)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "手机蓝牙未开启，请先打开蓝牙",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkBlack,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                OutlinedButton(
                                                    onClick = { EspProvisionHelper.openBluetoothSettings(context) },
                                                    border = BorderStroke(1.dp, PendingAmber),
                                                    modifier = Modifier.height(38.dp)
                                                ) {
                                                    Text("开启蓝牙", color = PendingAmber)
                                                }
                                            }
                                        }
                                    }

                                    if (state.isScanningBle || state.isConnecting) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(TechBlueContainer)
                                                .padding(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = TechBlue
                                            )
                                            Text(
                                                text = if (state.isConnecting) {
                                                    "正在建立 BLE GATT 配网会话 (${state.connectedDeviceName})..."
                                                } else {
                                                    "正在扫描广播中的 ESP-IDF 蓝牙设备..."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TechBlue
                                            )
                                        }
                                    }

                                    if (state.bleDevices.isEmpty() && !state.isScanningBle && hasBlePerm && isBtEnabled) {
                                        Surface(
                                            color = SoftSurfaceVariant,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, SubtleBorder)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(16.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.BluetoothSearching,
                                                    contentDescription = null,
                                                    tint = MutedInk,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                                Text(
                                                    text = "暂未扫描到匹配的 BLE 配网设备",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = InkBlack
                                                )
                                                Text(
                                                    text = "请确认商显设备已开启 BLE 配网广播，或返回清空名称前缀后重试",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MutedInk
                                                )
                                            }
                                        }
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            state.bleDevices.forEach { dev ->
                                                Surface(
                                                    onClick = {
                                                        if (!state.isConnecting) {
                                                            onSetConnecting(dev.name, dev.macAddress)
                                                            EspProvisionHelper.connectBleDevice(
                                                                context = context,
                                                                deviceItem = dev,
                                                                securityMode = state.security,
                                                                username = state.username,
                                                                pop = state.pop,
                                                                onConnected = onDeviceConnected,
                                                                onFailed = onConnectionFailed,
                                                                onDisconnected = onDeviceDisconnected
                                                            )
                                                        }
                                                    },
                                                    color = PureWhiteSurface,
                                                    shape = RoundedCornerShape(10.dp),
                                                    border = BorderStroke(1.dp, SubtleBorder),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("wifi_prov_ble_item_${dev.macAddress}")
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(12.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier
                                                                .size(36.dp)
                                                                .background(TechBlueContainer, CircleShape)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Bluetooth,
                                                                contentDescription = null,
                                                                tint = TechBlue,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = dev.name,
                                                                style = MaterialTheme.typography.titleSmall,
                                                                color = InkBlack
                                                            )
                                                            Text(
                                                                text = buildString {
                                                                    append(dev.macAddress)
                                                                    if (dev.rssi != null) append(" · ${dev.rssi} dBm")
                                                                },
                                                                style = MonoTextStyle.copy(color = MutedInk)
                                                            )
                                                        }
                                                        Text(
                                                            text = "连接",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = TechBlue
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    // SoftAP Mode Connection Card
                                    Text(
                                        text = "SoftAP 开放热点连接与身份探测",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkBlack
                                    )
                                    Surface(
                                        color = SoftSurfaceVariant,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, SubtleBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            DetailRow(
                                                "目标热点 SSID",
                                                state.softApSsid.ifBlank { "使用系统当前已连接的设备热点" }
                                            )
                                            DetailRow(
                                                "热点接入方式",
                                                if (state.softApPassword.isEmpty()) "开放热点（无密码免密接入 · 绑定进程网络）" else "WPA2 加密热点"
                                            )
                                            DetailRow("安全协议", state.security.label)
                                            DetailRow("厂商校验标识", IST_VENDOR_NAME)
                                            Text(
                                                text = if (state.softApSsid.isBlank()) {
                                                    "当前未指定热点，可直接从下方扫描选择 EP1_XXXXXX 或在「系统 Wi-Fi 设置」手动连入后点连接。"
                                                } else {
                                                    "点击「连接 SoftAP 设备」后将自动连入开放热点「${state.softApSsid.trim()}」，绑定进程网络并访问 192.168.4.1/proto-ver 校验协议与设备 UID。"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MutedInk
                                            )
                                        }
                                    }

                                    if (state.softApSsid.isBlank()) {
                                        WifiAutoScanSection(
                                            scanState = softApScanState,
                                            selectedSsid = state.softApSsid.trim(),
                                            onSelectNetwork = { network ->
                                                onSoftApSsidChange(network.ssid)
                                                if (!network.isSecured) onSoftApPasswordChange("")
                                            },
                                            onShowAllClick = { showAllSoftApPicker = true },
                                            onRescanClick = { phoneWifiScanTrigger++ },
                                            onRequestPermission = {
                                                phoneWifiPermissionLauncher.launch(WifiScannerHelper.REQUIRED_PERMISSIONS)
                                            },
                                            onOpenWifiSettings = { WifiScannerHelper.openWifiSettings(context) },
                                            onOpenLocationSettings = { WifiScannerHelper.openLocationSettings(context) },
                                            scanningTitle = "正在扫描设备 EP1_ 热点...",
                                            readyTitlePrefix = "快速选择待配网热点",
                                            idleTitle = "附近 SoftAP 热点",
                                            emptyIdleMessage = "暂未扫描到热点，可点击刷新或使用系统设置连接",
                                            sectionTag = "softap_step2_scan_section"
                                        )
                                    }

                                    if (state.isConnecting) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(TechBlueContainer)
                                                .padding(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = TechBlue
                                            )
                                            Text(
                                                text = state.connectingStageMessage.ifBlank {
                                                    "正在连接设备热点并探测 /proto-ver ..."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TechBlue
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { WifiScannerHelper.openWifiSettings(context) },
                                            border = BorderStroke(1.dp, SubtleBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Text("系统 Wi-Fi 设置", color = InkBlack)
                                        }
                                        Button(
                                            onClick = {
                                                val displayName = state.softApSsid.trim().ifBlank { "SoftAP 设备" }
                                                onSetConnecting(displayName, "SOFTAP:$displayName")
                                                EspProvisionHelper.connectSoftApDevice(
                                                    context = context,
                                                    softApSsid = state.softApSsid,
                                                    softApPassword = state.softApPassword,
                                                    securityMode = state.security,
                                                    username = state.username,
                                                    pop = state.pop,
                                                    onStageChange = onConnectingStageChange,
                                                    onConnected = onDeviceConnected,
                                                    onFailed = onConnectionFailed,
                                                    onDisconnected = onDeviceDisconnected
                                                )
                                            },
                                            enabled = !state.isConnecting,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = TechBlue,
                                                contentColor = PureWhiteSurface
                                            ),
                                            modifier = Modifier
                                                .weight(1.3f)
                                                .height(48.dp)
                                                .testTag("wifi_prov_softap_connect_button")
                                        ) {
                                            if (state.isConnecting) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = PureWhiteSurface
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text("连接探测中...")
                                            } else {
                                                Text("连接 SoftAP 设备")
                                            }
                                        }
                                    }
                                }

                                if (state.errorMessage != null) {
                                    ErrorBanner(message = state.errorMessage)
                                }

                                OutlinedButton(
                                    onClick = {
                                        EspProvisionHelper.stopBleScan(context)
                                        EspProvisionHelper.disconnectAndRelease()
                                        onBackToSetup()
                                    },
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("wifi_prov_back_setup_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = null,
                                        tint = InkBlack,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("上一步：修改传输/安全参数", color = InkBlack)
                                }
                            }
                        }
                    }
                }

                WifiProvisionStep.WIFI_CONFIG -> {
                    item {
                        Surface(
                            color = ProvisionedGreenBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ProvisionedGreenBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = ProvisionedGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "已连接：${state.connectedDeviceName}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = ProvisionedGreen
                                        )
                                        val proto = state.protoVerInfo
                                        val protoSummary = buildString {
                                            append("${state.transport.label} · ${state.security.label}")
                                            if (proto?.provVer?.isNotBlank() == true) {
                                                append(" · /proto-ver ${proto.provVer}")
                                            }
                                            if (proto?.secVer != null) {
                                                append(" (sec_ver=${proto.secVer})")
                                            }
                                        }
                                        Text(
                                            text = protoSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkBlack
                                        )
                                    }
                                }
                                DetailRow(
                                    "设备 UID (ist.cap[0])",
                                    state.connectedUid.ifBlank { EspProvisionCredentialsProvider.DEV_DEFAULT_UID + " (未返回，回退默认)" },
                                    mono = true
                                )
                                DetailRow(
                                    "设备厂商 (ist.cap[1])",
                                    state.connectedVendor.ifBlank { IST_VENDOR_NAME }
                                )
                            }
                        }
                    }

                    // ESP Device Wi-Fi Scan Card
                    item {
                        Surface(
                            color = PureWhiteSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "ESP 设备周边 Wi-Fi (${state.espWifiList.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkBlack
                                    )
                                    TextButton(
                                        onClick = triggerEspWifiScan,
                                        enabled = !state.isScanningDeviceWifi && !state.isProvisioning,
                                        modifier = Modifier.testTag("wifi_prov_esp_rescan_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            tint = TechBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("重新扫描", color = TechBlue)
                                    }
                                }

                                if (state.isScanningDeviceWifi) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(TechBlueContainer)
                                            .padding(10.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = TechBlue
                                        )
                                        Text(
                                            text = "正在指令 ESP 芯片扫描周围 2.4GHz Wi-Fi...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TechBlue
                                        )
                                    }
                                } else if (state.espWifiList.isEmpty()) {
                                    Text(
                                        text = "暂未获取到设备端 Wi-Fi 列表，您可直接点击下方手机本地列表或手动输入 SSID",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedInk
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        state.espWifiList.take(8).forEach { ap ->
                                            val selected = state.targetSsid.trim() == ap.ssid
                                            Surface(
                                                onClick = {
                                                    if (!state.isProvisioning) {
                                                        onTargetSsidChange(ap.ssid)
                                                        if (!ap.isSecured) onTargetPasswordChange("")
                                                    }
                                                },
                                                color = if (selected) TechBlueContainer else SoftSurfaceVariant,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, if (selected) TechBlue else SubtleBorder),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("wifi_prov_esp_ap_${ap.ssid}")
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Wifi,
                                                        contentDescription = null,
                                                        tint = if (selected) TechBlue else MutedInk,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Text(
                                                        text = ap.ssid,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                        ),
                                                        color = if (selected) TechBlue else InkBlack,
                                                        modifier = Modifier.weight(1f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Icon(
                                                        imageVector = if (ap.isSecured) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                                        contentDescription = null,
                                                        tint = MutedInk,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Text(
                                                        text = "${ap.securityLabel} · ${ap.rssi} dBm",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MutedInk
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = SubtleBorder, thickness = 1.dp)

                                WifiAutoScanSection(
                                    scanState = phoneWifiScanState,
                                    selectedSsid = state.targetSsid.trim(),
                                    onSelectNetwork = { network ->
                                        if (!state.isProvisioning) {
                                            onTargetSsidChange(network.ssid)
                                            if (!network.isSecured) onTargetPasswordChange("")
                                        }
                                    },
                                    onShowAllClick = { showAllPhoneWifiPicker = true },
                                    onRescanClick = { phoneWifiScanTrigger++ },
                                    onRequestPermission = {
                                        phoneWifiPermissionLauncher.launch(WifiScannerHelper.REQUIRED_PERMISSIONS)
                                    },
                                    onOpenWifiSettings = { WifiScannerHelper.openWifiSettings(context) },
                                    onOpenLocationSettings = { WifiScannerHelper.openLocationSettings(context) }
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "目标路由器 Wi-Fi 凭证",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = InkBlack
                                    )
                                    TextButton(
                                        onClick = { showTargetWifiQrScanner = true },
                                        enabled = !state.isProvisioning,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("wifi_prov_config_scan_qr_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCodeScanner,
                                            contentDescription = null,
                                            tint = TechBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "扫码导入 Wi-Fi",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TechBlue
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = state.targetSsid,
                                    onValueChange = onTargetSsidChange,
                                    enabled = !state.isProvisioning,
                                    label = { Text("目标 Wi-Fi 名称 (SSID) *") },
                                    placeholder = { Text("从上方选择、扫码导入或手动输入") },
                                    singleLine = true,
                                    isError = state.ssidError != null,
                                    supportingText = state.ssidError?.let { err -> { Text(err) } },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = TechBlue,
                                        unfocusedBorderColor = SubtleBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("wifi_prov_target_ssid_input")
                                )

                                OutlinedTextField(
                                    value = state.targetPassword,
                                    onValueChange = onTargetPasswordChange,
                                    enabled = !state.isProvisioning,
                                    label = { Text("Wi-Fi 密码（至少 8 位，开放网络可留空）") },
                                    placeholder = { Text("请输入路由器 Wi-Fi 密码") },
                                    singleLine = true,
                                    isError = state.passwordError != null,
                                    supportingText = state.passwordError?.let { err -> { Text(err) } },
                                    visualTransformation = if (targetPwdVisible) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(onClick = { targetPwdVisible = !targetPwdVisible }) {
                                            Icon(
                                                imageVector = if (targetPwdVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                contentDescription = "显示/隐藏密码",
                                                tint = MutedInk
                                            )
                                        }
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = TechBlue,
                                        unfocusedBorderColor = SubtleBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("wifi_prov_target_password_input")
                                )

                                TimeZoneFieldSection(
                                    timeZone = state.targetTimeZone,
                                    errorMessage = state.timeZoneError,
                                    enabled = !state.isProvisioning,
                                    testTagPrefix = "wifi_prov_tz",
                                    onTimeZoneChange = onTargetTimeZoneChange
                                )

                                if (state.isProvisioning) {
                                    Surface(
                                        color = TechBlueContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, TechBlueBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = state.provisionPhase.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TechBlue
                                            )
                                            LinearProgressIndicator(
                                                progress = { state.provisionPhase.progressFraction.coerceIn(0.1f, 1f) },
                                                color = TechBlue,
                                                trackColor = SubtleBorder,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                            )
                                            Text(
                                                text = "正在通过 Sec2 加密会话发送 SetConfig(uid/vendor/ts/tz) -> Apply -> 状态轮询，电子纸屏幕将保持静止直到配网完成。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MutedInk
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.errorMessage != null) {
                        item {
                            ErrorBanner(message = state.errorMessage)
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    if (onPrepareProvision()) {
                                        val effectiveUid = state.connectedUid.ifBlank {
                                            EspProvisionCredentialsProvider.DEV_DEFAULT_UID
                                        }
                                        val effectiveVendor = state.connectedVendor.ifBlank { IST_VENDOR_NAME }
                                        EspProvisionHelper.provisionWifi(
                                            ssid = state.targetSsid.trim(),
                                            password = state.targetPassword,
                                            uid = effectiveUid,
                                            vendor = effectiveVendor,
                                            timeZone = state.targetTimeZone,
                                            onProgress = onProvisionProgress,
                                            onSuccess = {
                                                EspProvisionHelper.disconnectAndRelease()
                                                onProvisionSuccess()
                                            },
                                            onFailed = onProvisionFailed
                                        )
                                    }
                                },
                                enabled = !state.isProvisioning,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TechBlue,
                                    contentColor = PureWhiteSurface
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("wifi_prov_submit_button")
                            ) {
                                Text(
                                    text = if (state.isProvisioning) "正在执行 Sec2 配网与校验..." else "下发 Wi-Fi 配网信息",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    EspProvisionHelper.disconnectAndRelease()
                                    onBackToConnect()
                                },
                                enabled = !state.isProvisioning,
                                border = BorderStroke(1.dp, SubtleBorder),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text("断开并重选设备", color = InkBlack)
                            }
                        }
                    }
                }

                WifiProvisionStep.SUCCESS -> {
                    item {
                        Surface(
                            color = ProvisionedGreenBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ProvisionedGreenBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wifi_prov_success_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = ProvisionedGreen,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column {
                                    Text(
                                        text = "ESP 无线配网成功",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ProvisionedGreen
                                    )
                                    Text(
                                        text = when {
                                            state.transport == EspTransportMode.SOFTAP && state.savedDevice != null ->
                                                "设备已连入目标 Wi-Fi 并完成绑定；手机已恢复外网，电子纸屏幕将在稍后自动刷新。"
                                            state.transport == EspTransportMode.SOFTAP && state.isNetworkRestored ->
                                                "设备已连入 Wi-Fi，手机外网已恢复（${state.restoredNetworkSummary}），请确认绑定设备。"
                                            state.transport == EspTransportMode.SOFTAP ->
                                                "设备已收到 Wi-Fi 配置并退出 SoftAP 热点；正在等待手机恢复外网连接后再弹出绑定设备。"
                                            else ->
                                                "设备已通过 Sec2 与 UID/Vendor 校验并连入 Wi-Fi，设备信息已同步绑定到设备列表。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkBlack
                                    )
                                }
                            }
                        }
                    }

                    if (state.transport == EspTransportMode.SOFTAP) {
                        item {
                            when {
                                state.savedDevice != null -> {
                                    Surface(
                                        color = ProvisionedGreenBg,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, ProvisionedGreenBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("softap_bind_done_card")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CloudDone,
                                                contentDescription = null,
                                                tint = ProvisionedGreen,
                                                modifier = Modifier.size(24.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "已完成设备绑定：${state.savedDevice.name}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = ProvisionedGreen
                                                )
                                                Text(
                                                    text = "通过${state.restoredNetworkSummary.ifBlank { "外部网络" }}完成绑定，可在设备列表中查看。",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkBlack
                                                )
                                            }
                                        }
                                    }
                                }

                                state.isWaitingForNetworkRestore -> {
                                    Surface(
                                        color = TechBlueContainer,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, TechBlueBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("softap_waiting_network_card")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    strokeWidth = 2.5.dp,
                                                    color = TechBlue
                                                )
                                                Text(
                                                    text = "正在等待恢复外网连接，再弹出绑定设备...",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = TechBlue
                                                )
                                            }
                                            Text(
                                                text = "连接设备 SoftAP 热点期间手机无法与外部服务器通信。App 正在退出热点并等待系统恢复 Wi-Fi / 移动数据，有网络后将自动弹出「绑定设备」窗口。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = InkBlack
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { WifiScannerHelper.openWifiSettings(context) },
                                                    border = BorderStroke(1.dp, TechBlueBorder),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp)
                                                ) {
                                                    Text("系统 Wi-Fi 设置", color = TechBlue)
                                                }
                                                Button(
                                                    onClick = {
                                                        val status = EspProvisionHelper.checkExternalNetworkStatus(
                                                            context,
                                                            state.softApSsid
                                                        )
                                                        if (status.isAvailable) {
                                                            onSoftApNetworkRestored(status.transportLabel)
                                                        } else {
                                                            onRetrySoftApNetworkCheck()
                                                        }
                                                    },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = TechBlue,
                                                        contentColor = PureWhiteSurface
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp)
                                                        .testTag("softap_check_network_now_button")
                                                ) {
                                                    Text("立即检测网络")
                                                }
                                            }
                                        }
                                    }
                                }

                                !state.isNetworkRestored -> {
                                    Surface(
                                        color = PendingAmberBg,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, PendingAmberBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("softap_network_offline_card")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.WarningAmber,
                                                    contentDescription = null,
                                                    tint = PendingAmber,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Text(
                                                    text = "暂未检测到外部网络，无法绑定设备",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = InkBlack
                                                )
                                            }
                                            Text(
                                                text = "请确认手机已退出「${state.softApSsid.ifBlank { "EP1_XXXXXX" }}」设备热点，并已连接到可访问外网的 Wi-Fi 或开启移动数据，随后点击「重新检测网络」。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = InkBlack
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { WifiScannerHelper.openWifiSettings(context) },
                                                    border = BorderStroke(1.dp, PendingAmber),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                ) {
                                                    Text("打开 Wi-Fi 设置", color = PendingAmber)
                                                }
                                                Button(
                                                    onClick = {
                                                        val status = EspProvisionHelper.checkExternalNetworkStatus(
                                                            context,
                                                            state.softApSsid
                                                        )
                                                        if (status.isAvailable) {
                                                            onSoftApNetworkRestored(status.transportLabel)
                                                        } else {
                                                            onRetrySoftApNetworkCheck()
                                                        }
                                                    },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = TechBlue,
                                                        contentColor = PureWhiteSurface
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("softap_retry_network_button")
                                                ) {
                                                    Text("重新检测网络")
                                                }
                                            }
                                        }
                                    }
                                }

                                else -> {
                                    Surface(
                                        color = TechBlueContainer,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, TechBlueBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("softap_network_ready_bind_card")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CloudDone,
                                                    contentDescription = null,
                                                    tint = TechBlue,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Text(
                                                    text = "外网已恢复（${state.restoredNetworkSummary}）· 可绑定设备",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = TechBlue
                                                )
                                            }
                                            Text(
                                                text = "手机已恢复外部网络通信，点击下方按钮立即确认并绑定该设备到系统。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = InkBlack
                                            )
                                            Button(
                                                onClick = onOpenSoftApBindDialog,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = TechBlue,
                                                    contentColor = PureWhiteSurface
                                                ),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp)
                                                    .testTag("wifi_prov_open_softap_bind_button")
                                            ) {
                                                Text("绑定设备")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        val saved = state.savedDevice
                        Surface(
                            color = PureWhiteSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DetailRow("厂商信息", "${state.connectedVendor.ifBlank { IST_VENDOR_NAME }} (富创通)")
                                DetailRow(
                                    "设备名称",
                                    saved?.name ?: state.softApBindDeviceName.ifBlank { state.connectedDeviceName }
                                )
                                DetailRow(
                                    "设备 UID",
                                    state.connectedUid.ifBlank { saved?.uid ?: state.connectedDeviceId },
                                    mono = true
                                )
                                DetailRow("配网通道", state.transport.label)
                                DetailRow("安全等级", state.security.label)
                                DetailRow("已配网 Wi-Fi", state.targetSsid.trim())
                                if (state.transport == EspTransportMode.SOFTAP) {
                                    DetailRow(
                                        "绑定状态",
                                        when {
                                            saved != null -> "已绑定"
                                            state.isNetworkRestored -> "待确认绑定（网络已就绪）"
                                            else -> "等待外网恢复后绑定"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    EspProvisionHelper.stopNetworkRestoreMonitor()
                                    onResetFlow()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TechBlue,
                                    contentColor = PureWhiteSurface
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wifi_prov_continue_button")
                            ) {
                                Text("继续配网下一台设备")
                            }

                            OutlinedButton(
                                onClick = onGoToDevices,
                                border = BorderStroke(1.dp, SubtleBorder),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wifi_prov_view_devices_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Devices,
                                    contentDescription = null,
                                    tint = InkBlack,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("去设备列表查看", color = InkBlack)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showSetupQrScanner) {
        QrScannerDialog(
            title = "扫码导入配网参数",
            subtitle = "支持串口输出 / 机身标签 ESP SoftAP (Sec2) / BLE 二维码及标准 WIFI: 码",
            manualPlaceholder = "{\"ver\":\"v1\",\"name\":\"EP1_A1B2C3\",\"username\":\"wifiprov\",\"pop\":\"abcd1234\",\"transport\":\"softap\"}",
            onValidateAndConsume = { raw ->
                val parsedResult = ProvisionQrParser.parseAny(raw)
                parsedResult.fold(
                    onSuccess = { parsed ->
                        when (parsed) {
                            is ParsedProvisionQr.EspProvisioning -> {
                                onApplyQrConfig(parsed.config)
                            }
                            is ParsedProvisionQr.WifiCredentials -> {
                                if (state.transport == EspTransportMode.SOFTAP) {
                                    if (WifiScannerHelper.isLikelySoftApSsid(parsed.ssid)) {
                                        onApplyScannedSoftApWifi(parsed.ssid, parsed.password)
                                    } else {
                                        pendingSoftApOrTargetWifiQr = parsed
                                    }
                                } else {
                                    onApplyScannedTargetWifi(
                                        parsed.ssid,
                                        parsed.password,
                                        "已扫码预填目标 Wi-Fi「${parsed.ssid}」，连接蓝牙设备后将自动带入"
                                    )
                                }
                            }
                        }
                        null
                    },
                    onFailure = { err ->
                        err.localizedMessage ?: "二维码格式无效"
                    }
                )
            },
            onDismiss = { showSetupQrScanner = false }
        )
    }

    if (showTargetWifiQrScanner) {
        QrScannerDialog(
            title = "扫码导入目标 Wi-Fi",
            subtitle = "支持路由器分享码 WIFI:T:WPA;S:... 或 JSON Wi-Fi 二维码",
            manualPlaceholder = "WIFI:T:WPA;S:IST_Office;P:12345678;;",
            onValidateAndConsume = { raw ->
                ProvisionQrParser.parseWifiCredentials(raw).fold(
                    onSuccess = { wifi ->
                        onApplyScannedTargetWifi(wifi.ssid, wifi.password, null)
                        null
                    },
                    onFailure = { err ->
                        err.localizedMessage ?: "未识别为有效的 Wi-Fi 二维码"
                    }
                )
            },
            onDismiss = { showTargetWifiQrScanner = false }
        )
    }

    pendingSoftApOrTargetWifiQr?.let { wifi ->
        AlertDialog(
            onDismissRequest = { pendingSoftApOrTargetWifiQr = null },
            containerColor = PureWhiteSurface,
            title = {
                Text(
                    text = "识别到 Wi-Fi 二维码",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkBlack
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "已解析网络名称「${wifi.ssid}」，请选择要填入的位置：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedInk
                    )
                    Button(
                        onClick = {
                            onApplyScannedSoftApWifi(wifi.ssid, wifi.password)
                            pendingSoftApOrTargetWifiQr = null
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TechBlue,
                            contentColor = PureWhiteSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("作为设备 SoftAP 热点名称与密码")
                    }
                    OutlinedButton(
                        onClick = {
                            onApplyScannedTargetWifi(
                                wifi.ssid,
                                wifi.password,
                                "已预填目标路由器 Wi-Fi「${wifi.ssid}」，连上设备后将自动带入"
                            )
                            pendingSoftApOrTargetWifiQr = null
                        },
                        border = BorderStroke(1.dp, TechBlueBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("预填为目标路由器 Wi-Fi（第3步使用）", color = TechBlue)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingSoftApOrTargetWifiQr = null }) {
                    Text("取消", color = MutedInk)
                }
            }
        )
    }

    if (showAllSoftApPicker && state.step == WifiProvisionStep.SETUP && state.transport == EspTransportMode.SOFTAP) {
        WifiPickerDialog(
            scanState = softApScanState,
            selectedSsid = state.softApSsid.trim(),
            onSelectNetwork = { network ->
                onSoftApSsidChange(network.ssid)
                if (!network.isSecured) onSoftApPasswordChange("")
                showAllSoftApPicker = false
            },
            onRescanClick = { phoneWifiScanTrigger++ },
            onDismiss = { showAllSoftApPicker = false },
            titlePrefix = "选择 SoftAP 设备热点"
        )
    }

    if (showAllPhoneWifiPicker && state.step == WifiProvisionStep.WIFI_CONFIG) {
        WifiPickerDialog(
            scanState = phoneWifiScanState,
            selectedSsid = state.targetSsid.trim(),
            onSelectNetwork = { network ->
                onTargetSsidChange(network.ssid)
                if (!network.isSecured) onTargetPasswordChange("")
                showAllPhoneWifiPicker = false
            },
            onRescanClick = { phoneWifiScanTrigger++ },
            onDismiss = { showAllPhoneWifiPicker = false }
        )
    }

    if (state.showSoftApBindDialog && state.step == WifiProvisionStep.SUCCESS && state.isNetworkRestored) {
        SoftApBindDeviceDialog(
            state = state,
            onNameChange = onSoftApBindDeviceNameChange,
            onConfirmBind = onConfirmSoftApBind,
            onDismiss = onDismissSoftApBindDialog
        )
    }
}

@Composable
private fun SoftApBindDeviceDialog(
    state: WifiProvisionState,
    onNameChange: (String) -> Unit,
    onConfirmBind: (overwriteExisting: Boolean) -> Boolean,
    onDismiss: () -> Unit
) {
    val isDuplicate = !state.softApBindDuplicateDeviceName.isNullOrBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhiteSurface,
        icon = {
            Icon(
                imageVector = Icons.Filled.CloudDone,
                contentDescription = null,
                tint = ProvisionedGreen,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "外网已恢复 · 绑定设备",
                style = MaterialTheme.typography.titleMedium,
                color = InkBlack
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = ProvisionedGreenBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ProvisionedGreenBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "当前网络：${state.restoredNetworkSummary.ifBlank { "外网已连接" }}（可正常通信绑定）",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = ProvisionedGreen,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }

                Surface(
                    color = SoftSurfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DetailRow(
                            "设备 UID",
                            state.connectedUid.ifBlank { EspProvisionCredentialsProvider.DEV_DEFAULT_UID },
                            mono = true
                        )
                        DetailRow("厂商信息", state.connectedVendor.ifBlank { IST_VENDOR_NAME })
                        DetailRow("已配 Wi-Fi", state.targetSsid.trim())
                    }
                }

                OutlinedTextField(
                    value = state.softApBindDeviceName,
                    onValueChange = onNameChange,
                    label = { Text("设备名称 *") },
                    placeholder = { Text("例如：大厅 1 号广告机") },
                    singleLine = true,
                    isError = state.softApBindNameError != null,
                    supportingText = state.softApBindNameError?.let { err -> { Text(err) } },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TechBlue,
                        unfocusedBorderColor = SubtleBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("softap_bind_name_input")
                )

                if (isDuplicate) {
                    Surface(
                        color = PendingAmberBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, PendingAmberBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "该 UID 已绑定设备「${state.softApBindDuplicateDeviceName}」，确认绑定将更新其名称与 Wi-Fi 配网记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkBlack,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmBind(isDuplicate) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TechBlue,
                    contentColor = PureWhiteSurface
                ),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("softap_bind_confirm_button")
            ) {
                Text(if (isDuplicate) "覆盖并绑定" else "确认绑定设备")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(44.dp)
                    .testTag("softap_bind_later_button")
            ) {
                Text("暂不绑定", color = MutedInk)
            }
        }
    )
}

@Composable
private fun EspStepIndicator(currentStep: WifiProvisionStep) {
    val steps = listOf(
        WifiProvisionStep.SETUP to "1.通道",
        WifiProvisionStep.SCAN_AND_CONNECT to "2.连接",
        WifiProvisionStep.WIFI_CONFIG to "3.配网",
        WifiProvisionStep.SUCCESS to "4.完成"
    )
    val currentIdx = steps.indexOfFirst { it.first == currentStep }.coerceAtLeast(0)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        steps.forEachIndexed { index, (_, label) ->
            val reached = index <= currentIdx
            val active = index == currentIdx
            Surface(
                color = when {
                    active -> TechBlue
                    reached -> ProvisionedGreenBg
                    else -> SoftSurfaceVariant
                },
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        active -> TechBlue
                        reached -> ProvisionedGreenBorder
                        else -> SubtleBorder
                    }
                ),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = when {
                            active -> PureWhiteSurface
                            reached -> ProvisionedGreen
                            else -> MutedInk
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
