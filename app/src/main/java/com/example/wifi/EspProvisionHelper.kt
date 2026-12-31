package com.example.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.espressif.provisioning.DeviceConnectionEvent
import com.espressif.provisioning.ESPConstants
import com.espressif.provisioning.ESPDevice
import com.espressif.provisioning.ESPProvisionManager
import com.espressif.provisioning.WiFiAccessPoint
import com.espressif.provisioning.listeners.BleScanListener
import com.espressif.provisioning.listeners.ResponseListener
import com.espressif.provisioning.listeners.WiFiScanListener
import com.espressif.provisioning.utils.MessengeHelper
import com.example.model.EspBleDeviceItem
import com.example.model.EspProtoVerInfo
import com.example.model.EspProtoVerParser
import com.example.model.EspProvisionCredentialsProvider
import com.example.model.EspProvisionPhase
import com.example.model.EspSecurityMode
import com.example.model.EspTransportMode
import com.example.model.EspWifiApItem
import com.example.model.IST_VENDOR_NAME
import com.example.model.TimeFormatter
import com.example.model.TimeZoneHelper
import com.example.nfc.NfcHelper
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.io.ByteArrayOutputStream

enum class EspConfigStatus(val code: Int) {
    Success(0),
    InvalidSecScheme(1),
    InvalidProto(2),
    TooManySessions(3),
    InvalidArgument(4),
    InternalError(5),
    CryptoError(6),
    InvalidSession(7),
    Unknown(-1);

    companion object {
        fun fromCode(code: Int): EspConfigStatus =
            entries.firstOrNull { it.code == code } ?: Unknown
    }
}

enum class EspWifiStaState(val code: Int) {
    Connected(0),
    Connecting(1),
    Disconnected(2),
    ConnectionFailed(3),
    Unknown(-1);

    companion object {
        fun fromCode(code: Int): EspWifiStaState =
            entries.firstOrNull { it.code == code } ?: Unknown
    }
}

enum class EspWifiFailReason(val code: Int) {
    AuthError(0),
    WifiNetworkNotFound(1),
    Unknown(-1);

    companion object {
        fun fromCode(code: Int): EspWifiFailReason =
            entries.firstOrNull { it.code == code } ?: Unknown
    }
}

/**
 * Pure Kotlin Protobuf3 wire-format encoder/decoder matching `network_config.proto` v2.0
 * so Sec2 encrypted `/prov-config` receives extended `CmdSetWifiConfig` (`uid=5`, `vendor=6`, `ts=7`)
 * and decodes `Resp*` messages without requiring `com.google.protobuf` on the compile classpath.
 */
object EspNetworkConfigCodec {

    const val PAYLOAD_FIELD_MSG = 1
    const val PAYLOAD_FIELD_RESP_GET_WIFI_STATUS = 11
    const val PAYLOAD_FIELD_CMD_SET_WIFI_CONFIG = 12
    const val PAYLOAD_FIELD_RESP_SET_WIFI_CONFIG = 13
    const val PAYLOAD_FIELD_RESP_APPLY_WIFI_CONFIG = 15

    const val MSG_TYPE_RESP_GET_WIFI_STATUS = 1
    const val MSG_TYPE_CMD_SET_WIFI_CONFIG = 2
    const val MSG_TYPE_RESP_SET_WIFI_CONFIG = 3
    const val MSG_TYPE_RESP_APPLY_WIFI_CONFIG = 5

    const val CMD_FIELD_SSID = 1
    const val CMD_FIELD_PASSPHRASE = 2
    const val CMD_FIELD_UID = 5
    const val CMD_FIELD_VENDOR = 6
    const val CMD_FIELD_TS = 7
    const val CMD_FIELD_TZ = 8

    private const val RESP_FIELD_STATUS = 1
    private const val RESP_STATUS_FIELD_WIFI_STA_STATE = 2
    private const val RESP_STATUS_FIELD_WIFI_FAIL_REASON = 10

    data class WireField(
        val fieldNumber: Int,
        val wireType: Int,
        val varintValue: Long = 0L,
        val bytesValue: ByteArray = ByteArray(0)
    )

    data class DecodedPayload(
        val msgType: Int? = null,
        val cmdSetWifiConfigBytes: ByteArray? = null,
        val respSetWifiConfigBytes: ByteArray? = null,
        val respApplyWifiConfigBytes: ByteArray? = null,
        val respGetWifiStatusBytes: ByteArray? = null
    )

    fun buildExtendedSetWifiConfigPayload(
        ssid: String,
        passphrase: String,
        uid: String,
        vendor: String,
        ts: String,
        tz: String = TimeZoneHelper.defaultTimeZoneId()
    ): ByteArray {
        val cmdBytes = encodeCmdSetWifiConfig(
            ssid = ssid,
            passphrase = passphrase,
            uid = uid,
            vendor = vendor,
            ts = ts,
            tz = tz
        )
        val out = ByteArrayOutputStream()
        writeVarintField(out, PAYLOAD_FIELD_MSG, MSG_TYPE_CMD_SET_WIFI_CONFIG)
        writeBytesField(out, PAYLOAD_FIELD_CMD_SET_WIFI_CONFIG, cmdBytes)
        return out.toByteArray()
    }

    fun encodeCmdSetWifiConfig(
        ssid: String,
        passphrase: String,
        uid: String,
        vendor: String,
        ts: String,
        tz: String = TimeZoneHelper.defaultTimeZoneId()
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeBytesField(out, CMD_FIELD_SSID, ssid.toByteArray(Charsets.UTF_8))
        if (passphrase.isNotEmpty()) {
            writeBytesField(out, CMD_FIELD_PASSPHRASE, passphrase.toByteArray(Charsets.UTF_8))
        }
        val normalizedUid = EspProvisionCredentialsProvider.normalizeUid(uid)
        if (normalizedUid.isNotEmpty()) {
            writeBytesField(out, CMD_FIELD_UID, normalizedUid.toByteArray(Charsets.UTF_8))
        }
        val cleanVendor = vendor.trim()
        if (cleanVendor.isNotEmpty()) {
            writeBytesField(out, CMD_FIELD_VENDOR, cleanVendor.toByteArray(Charsets.UTF_8))
        }
        val cleanTs = ts.trim()
        if (cleanTs.isNotEmpty()) {
            writeBytesField(out, CMD_FIELD_TS, cleanTs.toByteArray(Charsets.UTF_8))
        }
        if (tz.isNotEmpty()) {
            writeBytesField(out, CMD_FIELD_TZ, tz.toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    fun decodePayload(data: ByteArray): DecodedPayload {
        var msgType: Int? = null
        var cmdSetBytes: ByteArray? = null
        var respSetBytes: ByteArray? = null
        var respApplyBytes: ByteArray? = null
        var respStatusBytes: ByteArray? = null

        for (field in readWireFields(data)) {
            when (field.fieldNumber) {
                PAYLOAD_FIELD_MSG -> if (field.wireType == 0) msgType = field.varintValue.toInt()
                PAYLOAD_FIELD_CMD_SET_WIFI_CONFIG -> if (field.wireType == 2) cmdSetBytes = field.bytesValue
                PAYLOAD_FIELD_RESP_SET_WIFI_CONFIG -> if (field.wireType == 2) respSetBytes = field.bytesValue
                PAYLOAD_FIELD_RESP_APPLY_WIFI_CONFIG -> if (field.wireType == 2) respApplyBytes = field.bytesValue
                PAYLOAD_FIELD_RESP_GET_WIFI_STATUS -> if (field.wireType == 2) respStatusBytes = field.bytesValue
            }
        }
        return DecodedPayload(
            msgType = msgType,
            cmdSetWifiConfigBytes = cmdSetBytes,
            respSetWifiConfigBytes = respSetBytes,
            respApplyWifiConfigBytes = respApplyBytes,
            respGetWifiStatusBytes = respStatusBytes
        )
    }

    fun decodeStringFields(submessageBytes: ByteArray): Map<Int, String> {
        val result = linkedMapOf<Int, String>()
        for (field in readWireFields(submessageBytes)) {
            if (field.wireType == 2) {
                result[field.fieldNumber] = field.bytesValue.toString(Charsets.UTF_8)
            }
        }
        return result
    }

    fun parseRespSetWifiStatus(data: ByteArray?): EspConfigStatus {
        if (data == null || data.isEmpty()) return EspConfigStatus.InvalidSession
        return runCatching {
            val payload = decodePayload(data)
            val respBytes = payload.respSetWifiConfigBytes ?: return@runCatching EspConfigStatus.InvalidProto
            val statusCode = readWireFields(respBytes)
                .firstOrNull { it.fieldNumber == RESP_FIELD_STATUS && it.wireType == 0 }
                ?.varintValue?.toInt() ?: 0
            EspConfigStatus.fromCode(statusCode)
        }.getOrDefault(EspConfigStatus.InvalidProto)
    }

    fun parseRespApplyWifiStatus(data: ByteArray?): EspConfigStatus {
        if (data == null || data.isEmpty()) return EspConfigStatus.InvalidSession
        return runCatching {
            val payload = decodePayload(data)
            val respBytes = payload.respApplyWifiConfigBytes ?: return@runCatching EspConfigStatus.InvalidProto
            val statusCode = readWireFields(respBytes)
                .firstOrNull { it.fieldNumber == RESP_FIELD_STATUS && it.wireType == 0 }
                ?.varintValue?.toInt() ?: 0
            EspConfigStatus.fromCode(statusCode)
        }.getOrDefault(EspConfigStatus.InvalidProto)
    }

    fun parseWifiStatusResponse(data: ByteArray?): Pair<EspWifiStaState, EspWifiFailReason> {
        if (data == null || data.isEmpty()) {
            return EspWifiStaState.Disconnected to EspWifiFailReason.Unknown
        }
        return runCatching {
            val payload = decodePayload(data)
            val respBytes = payload.respGetWifiStatusBytes
                ?: return@runCatching EspWifiStaState.Disconnected to EspWifiFailReason.Unknown
            var staStateCode = 0
            var failReasonCode: Int? = null
            for (field in readWireFields(respBytes)) {
                if (field.wireType == 0) {
                    when (field.fieldNumber) {
                        RESP_STATUS_FIELD_WIFI_STA_STATE -> staStateCode = field.varintValue.toInt()
                        RESP_STATUS_FIELD_WIFI_FAIL_REASON -> failReasonCode = field.varintValue.toInt()
                    }
                }
            }
            val staState = EspWifiStaState.fromCode(staStateCode)
            val failReason = failReasonCode?.let { EspWifiFailReason.fromCode(it) }
                ?: EspWifiFailReason.Unknown
            staState to failReason
        }.getOrDefault(EspWifiStaState.Disconnected to EspWifiFailReason.Unknown)
    }

    fun encodeRespSetWifiStatusForTest(statusCode: Int): ByteArray {
        val resp = ByteArrayOutputStream()
        if (statusCode != 0) writeVarintField(resp, RESP_FIELD_STATUS, statusCode)
        val payload = ByteArrayOutputStream()
        writeVarintField(payload, PAYLOAD_FIELD_MSG, MSG_TYPE_RESP_SET_WIFI_CONFIG)
        writeBytesField(payload, PAYLOAD_FIELD_RESP_SET_WIFI_CONFIG, resp.toByteArray())
        return payload.toByteArray()
    }

    fun encodeRespGetWifiStatusForTest(
        statusCode: Int = 0,
        staStateCode: Int,
        failReasonCode: Int? = null
    ): ByteArray {
        val resp = ByteArrayOutputStream()
        if (statusCode != 0) writeVarintField(resp, RESP_FIELD_STATUS, statusCode)
        if (staStateCode != 0) writeVarintField(resp, RESP_STATUS_FIELD_WIFI_STA_STATE, staStateCode)
        if (failReasonCode != null) writeVarintField(resp, RESP_STATUS_FIELD_WIFI_FAIL_REASON, failReasonCode)
        val payload = ByteArrayOutputStream()
        writeVarintField(payload, PAYLOAD_FIELD_MSG, MSG_TYPE_RESP_GET_WIFI_STATUS)
        writeBytesField(payload, PAYLOAD_FIELD_RESP_GET_WIFI_STATUS, resp.toByteArray())
        return payload.toByteArray()
    }

    private fun readWireFields(bytes: ByteArray): List<WireField> {
        val fields = mutableListOf<WireField>()
        var pos = 0
        while (pos < bytes.size) {
            val (tagLong, nextAfterTag) = readVarint(bytes, pos)
            pos = nextAfterTag
            val tag = tagLong.toInt()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            if (fieldNumber == 0) break

            when (wireType) {
                0 -> {
                    val (value, nextPos) = readVarint(bytes, pos)
                    pos = nextPos
                    fields += WireField(fieldNumber, wireType, varintValue = value)
                }
                1 -> {
                    require(pos + 8 <= bytes.size) { "Truncated 64-bit protobuf field" }
                    pos += 8
                    fields += WireField(fieldNumber, wireType)
                }
                2 -> {
                    val (lengthLong, nextAfterLen) = readVarint(bytes, pos)
                    val len = lengthLong.toInt()
                    require(len >= 0 && nextAfterLen + len <= bytes.size) {
                        "Invalid protobuf length-delimited field"
                    }
                    val slice = bytes.copyOfRange(nextAfterLen, nextAfterLen + len)
                    pos = nextAfterLen + len
                    fields += WireField(fieldNumber, wireType, bytesValue = slice)
                }
                5 -> {
                    require(pos + 4 <= bytes.size) { "Truncated 32-bit protobuf field" }
                    pos += 4
                    fields += WireField(fieldNumber, wireType)
                }
                else -> error("Unsupported protobuf wire type: $wireType")
            }
        }
        return fields
    }

    private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int> {
        var pos = start
        var result = 0L
        var shift = 0
        while (pos < bytes.size && shift < 64) {
            val b = bytes[pos].toInt() and 0xFF
            pos++
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) {
                return result to pos
            }
            shift += 7
        }
        error("Malformed protobuf varint")
    }

    private fun writeVarintField(out: ByteArrayOutputStream, fieldNumber: Int, value: Int) {
        val tag = (fieldNumber shl 3) or 0
        writeRawVarint(out, tag)
        writeRawVarint(out, value)
    }

    private fun writeBytesField(out: ByteArrayOutputStream, fieldNumber: Int, data: ByteArray) {
        val tag = (fieldNumber shl 3) or 2
        writeRawVarint(out, tag)
        writeRawVarint(out, data.size)
        out.write(data)
    }

    private fun writeRawVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) {
            if ((v and 0x7F.inv()) == 0) {
                out.write(v)
                return
            }
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
    }
}

object EspProvisionHelper {

    private const val SOFTAP_CONNECT_TIMEOUT_MS = 25_000L
    private const val STATUS_POLL_INTERVAL_MS = 2_000L
    private const val MAX_STATUS_POLL_ATTEMPTS = 15
    private const val NETWORK_RESTORE_SETTLE_MS = 350L
    private const val NETWORK_RESTORE_FALLBACK_MS = 2_500L
    private const val NETWORK_RESTORE_TIMEOUT_MS = 12_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val discoveredBluetoothDevices = linkedMapOf<String, BluetoothDevice>()

    private var activeDevice: ESPDevice? = null
    private var connectionCallbacks: ConnectionCallbacks? = null
    private var isEventBusRegistered = false
    private var sessionToken: Int = 0
    internal val retryCoordinator = EspProvisionRetryCoordinator()

    private var softApConnectivityManager: ConnectivityManager? = null
    private var softApNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var softApTimeoutRunnable: Runnable? = null
    private var statusPollRunnable: Runnable? = null

    private var restoreNetworkCm: ConnectivityManager? = null
    private var restoreNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var restoreFallbackRunnable: Runnable? = null
    private var restoreTimeoutRunnable: Runnable? = null
    private var restoreMonitorToken: Int = 0

    data class ExternalNetworkStatus(
        val isAvailable: Boolean,
        val isValidated: Boolean,
        val transportLabel: String
    )

    private data class ConnectionCallbacks(
        val onConnected: (EspProtoVerInfo) -> Unit,
        val onFailed: (String) -> Unit,
        val onDisconnected: () -> Unit
    )

    fun requiredBlePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    fun hasBlePermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isBluetoothSupported(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter != null
    }

    fun isBluetoothEnabled(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        return adapter?.isEnabled == true
    }

    fun openBluetoothSettings(context: Context) {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan(
        context: Context,
        prefix: String,
        onDeviceFound: (EspBleDeviceItem) -> Unit,
        onScanCompleted: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        if (!isBluetoothSupported(appContext)) {
            onFailure("当前设备不支持蓝牙硬件，请切换为 SoftAP 热点配网")
            return
        }
        if (!isBluetoothEnabled(appContext)) {
            onFailure("手机蓝牙未开启，请开启蓝牙后重试")
            return
        }
        if (!hasBlePermissions(appContext)) {
            onFailure("缺少蓝牙扫描/连接权限，请先完成授权")
            return
        }

        discoveredBluetoothDevices.clear()
        val manager = ESPProvisionManager.getInstance(appContext)
        runCatching { manager.stopBleScan() }

        try {
            manager.searchBleEspDevices(
                prefix.trim(),
                object : BleScanListener {
                    override fun scanStartFailed() {
                        mainHandler.post {
                            onFailure("无法启动 BLE 扫描，请确认蓝牙和位置开关已开启")
                        }
                    }

                    override fun onPeripheralFound(device: BluetoothDevice?, scanResult: ScanResult?) {
                        if (device == null) return
                        val mac = runCatching { device.address }.getOrNull().orEmpty()
                        if (mac.isEmpty()) return

                        val deviceName = runCatching {
                            scanResult?.scanRecord?.deviceName ?: device.name
                        }.getOrNull().orEmpty().ifBlank { "ESP-BLE-${mac.takeLast(5)}" }

                        val serviceUuid = runCatching {
                            scanResult?.scanRecord?.serviceUuids?.firstOrNull()?.uuid?.toString()
                        }.getOrNull().orEmpty()

                        discoveredBluetoothDevices[mac] = device
                        val item = EspBleDeviceItem(
                            name = deviceName,
                            macAddress = mac,
                            primaryServiceUuid = serviceUuid,
                            rssi = scanResult?.rssi
                        )
                        mainHandler.post {
                            onDeviceFound(item)
                        }
                    }

                    override fun scanCompleted() {
                        mainHandler.post {
                            onScanCompleted()
                        }
                    }

                    override fun onFailure(e: Exception?) {
                        mainHandler.post {
                            onFailure("BLE 扫描异常：${e?.localizedMessage ?: "未知错误"}")
                        }
                    }
                }
            )
        } catch (se: SecurityException) {
            onFailure("蓝牙权限不足：${se.localizedMessage ?: "请在系统设置中授予定位与附近设备权限"}")
        } catch (e: Exception) {
            onFailure("启动 BLE 扫描失败：${e?.localizedMessage ?: "未知错误"}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan(context: Context) {
        runCatching {
            ESPProvisionManager.getInstance(context.applicationContext).stopBleScan()
        }
    }

    @SuppressLint("MissingPermission")
    fun connectBleDevice(
        context: Context,
        deviceItem: EspBleDeviceItem,
        securityMode: EspSecurityMode,
        username: String,
        pop: String,
        onConnected: (EspProtoVerInfo) -> Unit,
        onFailed: (String) -> Unit,
        onDisconnected: () -> Unit
    ) {
        val appContext = context.applicationContext
        val bluetoothDevice = discoveredBluetoothDevices[deviceItem.macAddress]
        if (bluetoothDevice == null) {
            onFailed("未找到蓝牙设备缓存，请重新扫描后再连接")
            return
        }
        if (deviceItem.primaryServiceUuid.isBlank()) {
            onFailed("该 BLE 设备未广播 Espressif 配网主服务 UUID，请确认设备已进入 ESP-IDF 配网模式")
            return
        }

        stopBleScan(appContext)
        disconnectAndRelease()

        val manager = ESPProvisionManager.getInstance(appContext)
        val espDevice = manager.createESPDevice(
            ESPConstants.TransportType.TRANSPORT_BLE,
            toSdkSecurity(securityMode)
        )
        applySecurityCredentials(espDevice, securityMode, username, pop)
        activeDevice = espDevice

        registerConnectionListener(
            ConnectionCallbacks(
                onConnected = onConnected,
                onFailed = onFailed,
                onDisconnected = onDisconnected
            )
        )

        try {
            espDevice.connectBLEDevice(bluetoothDevice, deviceItem.primaryServiceUuid)
        } catch (e: Exception) {
            unregisterConnectionListener()
            onFailed("发起 BLE 连接失败：${e?.localizedMessage ?: "未知错误"}")
        }
    }

    /**
     * SoftAP connection (Scheme A from SDK adaptation spec §2.2):
     * Official SDK's `connectWiFiDevice(ssid, password)` unconditionally calls `setWpa2Passphrase(password)`,
     * which fails on Android 10+ (API 29+) when connecting to open SoftAP hotspots (`password == ""`).
     * Instead, we use `WifiNetworkSpecifier.Builder().setSsid(ssid)` (calling `setWpa2Passphrase` ONLY
     * when `softApPassword.isNotEmpty()`), bind process network on `onAvailable`, and then call
     * `espDevice.connectWiFiDevice()` to probe `/proto-ver` and establish the transport.
     */
    fun connectSoftApDevice(
        context: Context,
        softApSsid: String,
        softApPassword: String,
        securityMode: EspSecurityMode,
        username: String,
        pop: String,
        onStageChange: (String) -> Unit = {},
        onConnected: (EspProtoVerInfo) -> Unit,
        onFailed: (String) -> Unit,
        onDisconnected: () -> Unit
    ) {
        val appContext = context.applicationContext
        stopBleScan(appContext)
        disconnectAndRelease()
        val currentToken = sessionToken

        val manager = ESPProvisionManager.getInstance(appContext)
        val espDevice = manager.createESPDevice(
            ESPConstants.TransportType.TRANSPORT_SOFTAP,
            toSdkSecurity(securityMode)
        )
        applySecurityCredentials(espDevice, securityMode, username, pop)
        activeDevice = espDevice

        registerConnectionListener(
            ConnectionCallbacks(
                onConnected = onConnected,
                onFailed = onFailed,
                onDisconnected = onDisconnected
            )
        )

        val trimmedSsid = softApSsid.trim()
        if (trimmedSsid.isEmpty()) {
            onStageChange("正在检测已连接的设备热点并探测 /proto-ver...")
            try {
                espDevice.connectWiFiDevice()
            } catch (e: Exception) {
                unregisterConnectionListener()
                onFailed("探测 SoftAP 设备失败：${e.localizedMessage ?: "请确认手机已连接设备热点"}")
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (connectivityManager == null) {
                unregisterConnectionListener()
                onFailed("系统 ConnectivityManager 不可用，请在系统 Wi-Fi 中手动连接后重试")
                return
            }

            onStageChange(
                if (softApPassword.isEmpty()) {
                    "正在请求连接开放热点「$trimmedSsid」（无密码）..."
                } else {
                    "正在请求连接加密热点「$trimmedSsid」..."
                }
            )

            try {
                val specifierBuilder = WifiNetworkSpecifier.Builder()
                    .setSsid(trimmedSsid)
                if (softApPassword.isNotEmpty()) {
                    specifierBuilder.setWpa2Passphrase(softApPassword)
                }

                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifierBuilder.build())
                    .build()

                val timeoutTask = Runnable {
                    if (sessionToken == currentToken) {
                        releaseSoftApNetworkBinding()
                        unregisterConnectionListener()
                        activeDevice = null
                        onFailed("连接热点「$trimmedSsid」超时，请确认设备已通电进入配网模式或手动连接热点后重试")
                    }
                }
                softApTimeoutRunnable = timeoutTask
                mainHandler.postDelayed(timeoutTask, SOFTAP_CONNECT_TIMEOUT_MS)

                val callback = object : ConnectivityManager.NetworkCallback() {
                    private var probed = false

                    override fun onAvailable(network: Network) {
                        mainHandler.post {
                            if (sessionToken != currentToken || probed) return@post
                            probed = true
                            softApTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                            softApTimeoutRunnable = null

                            connectivityManager.bindProcessToNetwork(network)
                            onStageChange("热点已连入并绑定进程网络，正在读取 /proto-ver ...")
                            try {
                                espDevice.connectWiFiDevice()
                            } catch (e: Exception) {
                                releaseSoftApNetworkBinding()
                                unregisterConnectionListener()
                                activeDevice = null
                                onFailed("读取设备 /proto-ver 失败：${e.localizedMessage ?: "请重试"}")
                            }
                        }
                    }

                    override fun onUnavailable() {
                        mainHandler.post {
                            if (sessionToken != currentToken) return@post
                            softApTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                            softApTimeoutRunnable = null
                            releaseSoftApNetworkBinding()
                            unregisterConnectionListener()
                            activeDevice = null
                            onFailed("未能连接到开放热点「$trimmedSsid」（用户取消或热点信号不可用）")
                        }
                    }

                    override fun onLost(network: Network) {
                        mainHandler.post {
                            if (sessionToken != currentToken) return@post
                            val cb = connectionCallbacks
                            releaseSoftApNetworkBinding()
                            unregisterConnectionListener()
                            activeDevice = null
                            cb?.onDisconnected()
                        }
                    }
                }

                softApConnectivityManager = connectivityManager
                softApNetworkCallback = callback
                connectivityManager.requestNetwork(request, callback)
            } catch (e: Exception) {
                softApTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                softApTimeoutRunnable = null
                releaseSoftApNetworkBinding()
                unregisterConnectionListener()
                activeDevice = null
                onFailed("发起 SoftAP 热点连接失败：${e.localizedMessage ?: "请检查系统 Wi-Fi 开关"}")
            }
        } else {
            onStageChange("正在连接设备热点「$trimmedSsid」...")
            try {
                if (softApPassword.isNotEmpty()) {
                    espDevice.connectWiFiDevice(trimmedSsid, softApPassword)
                } else {
                    // Older Android (< API 29): connectWiFiDevice(ssid, "") uses KeyMgmt.NONE
                    espDevice.connectWiFiDevice(trimmedSsid, "")
                }
            } catch (e: Exception) {
                unregisterConnectionListener()
                onFailed("连接 SoftAP 设备失败：${e.localizedMessage ?: "请确认已连接设备热点"}")
            }
        }
    }

    fun scanDeviceWifiNetworks(
        onSuccess: (List<EspWifiApItem>) -> Unit,
        onFailed: (String) -> Unit
    ) {
        val device = activeDevice
        if (device == null) {
            onFailed("尚未连接到 ESP 设备")
            return
        }

        try {
            device.scanNetworks(object : WiFiScanListener {
                override fun onWifiListReceived(wifiList: ArrayList<WiFiAccessPoint>?) {
                    val parsed = (wifiList ?: emptyList())
                        .filter { !it.wifiName.isNullOrBlank() }
                        .map { ap ->
                            val sec = ap.security
                            EspWifiApItem(
                                ssid = ap.wifiName.trim(),
                                rssi = ap.rssi,
                                securityCode = sec,
                                securityLabel = mapSecurityLabel(sec),
                                isSecured = sec != ESPConstants.WIFI_OPEN.toInt()
                            )
                        }
                        .distinctBy { it.ssid }
                        .sortedByDescending { it.rssi }

                    // scanNetworks() internally calls initSession() when needed
                    retryCoordinator.markSessionEstablished()
                    mainHandler.post {
                        onSuccess(parsed)
                    }
                }

                override fun onWiFiScanFailed(e: Exception?) {
                    mainHandler.post {
                        onFailed("ESP 设备扫描周边 Wi-Fi 失败：${e?.localizedMessage ?: "请手动输入 SSID"}")
                    }
                }
            })
        } catch (e: Exception) {
            onFailed("请求设备扫描 Wi-Fi 失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    /**
     * Executes full Security 2 provisioning using official SDK SRP6a + AES-256-GCM session
     * while sending the extended `CmdSetWifiConfig` (fields `uid=5`, `vendor=6`, `ts=7`)
     * required by IST v2.1 firmware, followed by `ApplyWiFiConfig` and `GetWifiStatus` polling.
     *
     * Handles retry safety cleanly:
     * 1) Does NOT re-run `initSession()` if a Sec2 session is already established on `activeDevice`
     *    (avoids resetting client-side SRP6a / AES-GCM counter mid-connection).
     * 2) Calls `device.resetWifiStatus()` (`prov-ctrl` -> `CmdCtrlWifiReset`) whenever a previous
     *    attempt failed so ESP-IDF `wifi_prov_mgr` exits `WIFI_PROV_STATE_FAIL` back to `IDLE`
     *    instead of returning `InternalError` on `CmdApplyWifiConfig`.
     */
    fun provisionWifi(
        ssid: String,
        password: String,
        uid: String,
        vendor: String,
        timestamp: String = TimeFormatter.formatCompactTimestamp(),
        timeZone: String = TimeZoneHelper.defaultTimeZoneId(),
        onProgress: (EspProvisionPhase) -> Unit,
        onSuccess: () -> Unit,
        onFailed: (String) -> Unit
    ) {
        val device = activeDevice
        if (device == null) {
            onFailed("设备连接已失效，请重新连接 ESP 设备")
            return
        }

        val tzError = TimeZoneHelper.validate(timeZone)
        if (tzError != null) {
            onFailed(tzError)
            return
        }

        cancelStatusPolling()
        val currentToken = sessionToken
        val resolvedUid = EspProvisionCredentialsProvider.normalizeUid(uid)
            .ifEmpty { EspProvisionCredentialsProvider.DEV_DEFAULT_UID }
        val resolvedVendor = vendor.trim().ifEmpty { IST_VENDOR_NAME }
        val resolvedTs = timestamp.trim().ifEmpty { TimeFormatter.formatCompactTimestamp() }
        val cleanSsid = ssid.trim()

        val sendExtendedSetConfig: () -> Unit = {
            if (sessionToken == currentToken) {
                retryCoordinator.markProvisionAttemptStarted()
                mainHandler.post { onProgress(EspProvisionPhase.SENDING_CONFIG) }
                val setConfigBytes = EspNetworkConfigCodec.buildExtendedSetWifiConfigPayload(
                    ssid = cleanSsid,
                    passphrase = password,
                    uid = resolvedUid,
                    vendor = resolvedVendor,
                    ts = resolvedTs,
                    tz = timeZone
                )

                device.sendDataToCustomEndPoint(
                    "prov-config",
                    setConfigBytes,
                    object : ResponseListener {
                        override fun onSuccess(returnData: ByteArray?) {
                            if (sessionToken != currentToken) return
                            val status = EspNetworkConfigCodec.parseRespSetWifiStatus(returnData)
                            when (status) {
                                EspConfigStatus.Success -> {
                                    applyWifiConfig(
                                        device = device,
                                        token = currentToken,
                                        onProgress = onProgress,
                                        onSuccess = onSuccess,
                                        onFailed = onFailed
                                    )
                                }
                                EspConfigStatus.InternalError -> {
                                    tryResetWifiStateSilently(device, currentToken)
                                    mainHandler.post {
                                        onFailed(
                                            "设备拒绝写入配置 (InternalError)：UID「$resolvedUid」或厂商「$resolvedVendor」未通过固件校验"
                                        )
                                    }
                                }
                                else -> {
                                    tryResetWifiStateSilently(device, currentToken)
                                    mainHandler.post {
                                        onFailed("下发 Wi-Fi 配置被拒绝 (${status.name})，请确认固件协议版本与字段完整性")
                                    }
                                }
                            }
                        }

                        override fun onFailure(e: Exception?) {
                            if (sessionToken != currentToken) return
                            tryResetWifiStateSilently(device, currentToken)
                            mainHandler.post {
                                onFailed("下发 Wi-Fi 与身份校验配置失败：${e?.localizedMessage ?: "传输中断"}")
                            }
                        }
                    }
                )
            }
        }

        val resetThenSendIfNeeded: () -> Unit = {
            if (sessionToken == currentToken) {
                if (retryCoordinator.shouldResetWifiBeforeRetry()) {
                    mainHandler.post { onProgress(EspProvisionPhase.RESETTING_STATE) }
                    resetDeviceWifiState(
                        device = device,
                        token = currentToken,
                        onReady = sendExtendedSetConfig,
                        onSessionLost = {
                            if (sessionToken != currentToken) return@resetDeviceWifiState
                            retryCoordinator.markSessionResetNeeded()
                            ensureSessionThenRun(
                                device = device,
                                token = currentToken,
                                onProgress = onProgress,
                                onSessionReady = {
                                    resetDeviceWifiState(
                                        device = device,
                                        token = currentToken,
                                        onReady = sendExtendedSetConfig,
                                        onSessionLost = sendExtendedSetConfig
                                    )
                                },
                                onFailed = onFailed
                            )
                        }
                    )
                } else {
                    sendExtendedSetConfig()
                }
            }
        }

        ensureSessionThenRun(
            device = device,
            token = currentToken,
            onProgress = onProgress,
            onSessionReady = resetThenSendIfNeeded,
            onFailed = onFailed
        )
    }

    private fun ensureSessionThenRun(
        device: ESPDevice,
        token: Int,
        onProgress: (EspProvisionPhase) -> Unit,
        onSessionReady: () -> Unit,
        onFailed: (String) -> Unit
    ) {
        if (!retryCoordinator.needsSessionInit()) {
            onSessionReady()
            return
        }

        mainHandler.post {
            onProgress(EspProvisionPhase.HANDSHAKING_SEC2)
        }
        try {
            device.initSession(object : ResponseListener {
                override fun onSuccess(returnData: ByteArray?) {
                    if (sessionToken != token) return
                    retryCoordinator.markSessionEstablished()
                    onSessionReady()
                }

                override fun onFailure(e: Exception?) {
                    if (sessionToken != token) return
                    retryCoordinator.markSessionResetNeeded()
                    mainHandler.post {
                        onFailed("建立安全会话失败：${e?.localizedMessage ?: "请核对 Sec2 用户名与 PoP 校验码"}")
                    }
                }
            })
        } catch (e: Exception) {
            retryCoordinator.markSessionResetNeeded()
            onFailed("启动安全握手失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    private fun resetDeviceWifiState(
        device: ESPDevice,
        token: Int,
        onReady: () -> Unit,
        onSessionLost: () -> Unit
    ) {
        try {
            device.resetWifiStatus(object : ResponseListener {
                override fun onSuccess(returnData: ByteArray?) {
                    if (sessionToken != token) return
                    retryCoordinator.markWifiStateResetCompleted()
                    onReady()
                }

                override fun onFailure(e: Exception?) {
                    if (sessionToken != token) return
                    val msg = e?.localizedMessage.orEmpty()
                    if (msg.contains("Session is not established", ignoreCase = true)) {
                        onSessionLost()
                    } else {
                        // Firmware may not implement prov-ctrl or already auto-reset; clear flag & proceed cleanly
                        retryCoordinator.markWifiStateResetCompleted()
                        onReady()
                    }
                }
            })
        } catch (_: Exception) {
            retryCoordinator.markWifiStateResetCompleted()
            onReady()
        }
    }

    private fun tryResetWifiStateSilently(device: ESPDevice, token: Int) {
        if (sessionToken != token) return
        runCatching {
            device.resetWifiStatus(object : ResponseListener {
                override fun onSuccess(returnData: ByteArray?) {
                    if (sessionToken == token) {
                        retryCoordinator.markWifiStateResetCompleted()
                    }
                }

                override fun onFailure(e: Exception?) {
                    if (sessionToken == token &&
                        e?.localizedMessage?.contains("Session is not established", ignoreCase = true) == true
                    ) {
                        retryCoordinator.markSessionResetNeeded()
                    }
                    // Keep needsWifiStateReset = true so next retry handles reset/re-handshake
                }
            })
        }
    }

    private fun applyWifiConfig(
        device: ESPDevice,
        token: Int,
        onProgress: (EspProvisionPhase) -> Unit,
        onSuccess: () -> Unit,
        onFailed: (String) -> Unit
    ) {
        mainHandler.post { onProgress(EspProvisionPhase.APPLYING_CONFIG) }
        val applyBytes = MessengeHelper.prepareApplyWiFiConfigMsg()
        device.sendDataToCustomEndPoint(
            "prov-config",
            applyBytes,
            object : ResponseListener {
                override fun onSuccess(returnData: ByteArray?) {
                    if (sessionToken != token) return
                    val status = EspNetworkConfigCodec.parseRespApplyWifiStatus(returnData)
                    if (status == EspConfigStatus.Success) {
                        mainHandler.post { onProgress(EspProvisionPhase.VERIFYING_STATUS) }
                        scheduleStatusPoll(
                            device = device,
                            token = token,
                            attempt = 1,
                            onProgress = onProgress,
                            onSuccess = onSuccess,
                            onFailed = onFailed
                        )
                    } else {
                        tryResetWifiStateSilently(device, token)
                        val detailMsg = if (status == EspConfigStatus.InternalError) {
                            "设备应用 Wi-Fi 配置失败 (InternalError)：设备配网状态未就绪，已请求重置状态，请重试或「断开并重选设备」后重连"
                        } else {
                            "设备应用 Wi-Fi 配置失败 (${status.name})，请重试"
                        }
                        mainHandler.post {
                            onFailed(detailMsg)
                        }
                    }
                }

                override fun onFailure(e: Exception?) {
                    if (sessionToken != token) return
                    tryResetWifiStateSilently(device, token)
                    mainHandler.post {
                        onFailed("请求设备应用 Wi-Fi 配置失败：${e?.localizedMessage ?: "通信超时"}")
                    }
                }
            }
        )
    }

    private fun scheduleStatusPoll(
        device: ESPDevice,
        token: Int,
        attempt: Int,
        onProgress: (EspProvisionPhase) -> Unit,
        onSuccess: () -> Unit,
        onFailed: (String) -> Unit
    ) {
        cancelStatusPolling()
        val pollTask = Runnable {
            if (sessionToken != token) return@Runnable
            val statusCmd = MessengeHelper.prepareGetWiFiConfigStatusMsg()
            device.sendDataToCustomEndPoint(
                "prov-config",
                statusCmd,
                object : ResponseListener {
                    override fun onSuccess(returnData: ByteArray?) {
                        if (sessionToken != token) return
                        val (stationState, failReason) = EspNetworkConfigCodec.parseWifiStatusResponse(returnData)
                        when (stationState) {
                            EspWifiStaState.Connected -> {
                                mainHandler.post {
                                    onProgress(EspProvisionPhase.RESTORING_NETWORK)
                                    disconnectAndRelease()
                                    onProgress(EspProvisionPhase.COMPLETED)
                                    onSuccess()
                                }
                            }
                            EspWifiStaState.Connecting -> {
                                if (attempt >= MAX_STATUS_POLL_ATTEMPTS) {
                                    tryResetWifiStateSilently(device, token)
                                    mainHandler.post {
                                        onFailed("等待设备联网确认超时（约 30 秒），请检查路由器信号与密码")
                                    }
                                } else {
                                    scheduleStatusPoll(
                                        device = device,
                                        token = token,
                                        attempt = attempt + 1,
                                        onProgress = onProgress,
                                        onSuccess = onSuccess,
                                        onFailed = onFailed
                                    )
                                }
                            }
                            EspWifiStaState.ConnectionFailed -> {
                                tryResetWifiStateSilently(device, token)
                                val reasonMsg = when (failReason) {
                                    EspWifiFailReason.AuthError ->
                                        "Wi-Fi 密码认证失败 (AUTH_FAILED)，请核对路由器密码后重试"
                                    EspWifiFailReason.WifiNetworkNotFound ->
                                        "设备未搜索到目标 Wi-Fi (NETWORK_NOT_FOUND)，请确认路由器为 2.4GHz 频段"
                                    EspWifiFailReason.Unknown ->
                                        "设备连接路由器失败 (${failReason.name})"
                                }
                                mainHandler.post { onFailed(reasonMsg) }
                            }
                            EspWifiStaState.Disconnected -> {
                                tryResetWifiStateSilently(device, token)
                                mainHandler.post {
                                    onFailed("设备在联网校验过程中断开连接 (DEVICE_DISCONNECTED)")
                                }
                            }
                            EspWifiStaState.Unknown -> {
                                tryResetWifiStateSilently(device, token)
                                mainHandler.post {
                                    onFailed("设备返回未知联网状态 (${stationState.name})")
                                }
                            }
                        }
                    }

                    override fun onFailure(e: Exception?) {
                        if (sessionToken != token) return
                        tryResetWifiStateSilently(device, token)
                        mainHandler.post {
                            onFailed("轮询设备入网状态失败：${e?.localizedMessage ?: "连接已断开"}")
                        }
                    }
                }
            )
        }
        statusPollRunnable = pollTask
        mainHandler.postDelayed(pollTask, STATUS_POLL_INTERVAL_MS)
    }

    fun disconnectAndRelease() {
        sessionToken++
        retryCoordinator.clearAll()
        cancelStatusPolling()
        softApTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        softApTimeoutRunnable = null
        unregisterConnectionListener()
        releaseSoftApNetworkBinding()
        runCatching { activeDevice?.disconnectDevice() }
        activeDevice = null
    }

    @Suppress("DEPRECATION")
    fun checkExternalNetworkStatus(
        context: Context,
        softApSsid: String = ""
    ): ExternalNetworkStatus {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return ExternalNetworkStatus(false, false, "网络服务不可用")

        val activeNet = cm.activeNetwork
            ?: return ExternalNetworkStatus(false, false, "正在退出热点并切换网络")
        val caps = cm.getNetworkCapabilities(activeNet)
            ?: return ExternalNetworkStatus(false, false, "正在等待网络能力就绪")

        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val hasExternalTransport = isWifi || isCellular || isEthernet

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val notSuspended = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        } else {
            true
        }
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val currentWifiSsid = if (isWifi) {
            runCatching {
                val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.connectionInfo?.ssid
                    ?.trim()
                    ?.removePrefix("\"")
                    ?.removeSuffix("\"")
                    ?.takeIf { it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true) }
            }.getOrNull().orEmpty()
        } else {
            ""
        }

        val targetSoftAp = softApSsid.trim()
        val isStillOnSoftAp = isWifi && (
            (targetSoftAp.isNotEmpty() && currentWifiSsid.equals(targetSoftAp, ignoreCase = true)) ||
                ((currentWifiSsid.startsWith("EP1_", ignoreCase = true) ||
                    currentWifiSsid.startsWith("PROV_", ignoreCase = true)) && !isValidated)
            )
        if (isStillOnSoftAp) {
            return ExternalNetworkStatus(
                isAvailable = false,
                isValidated = false,
                transportLabel = "仍处于设备热点「${currentWifiSsid.ifBlank { targetSoftAp }}」"
            )
        }

        if (!hasInternet || !notSuspended || !hasExternalTransport) {
            return ExternalNetworkStatus(false, false, "等待切回可上网网络")
        }

        val label = when {
            isWifi && currentWifiSsid.isNotBlank() -> "Wi-Fi（$currentWifiSsid）"
            isWifi -> "Wi-Fi 外网"
            isCellular -> "移动数据网络"
            isEthernet -> "有线网络"
            else -> "外部网络"
        }
        return ExternalNetworkStatus(
            isAvailable = true,
            isValidated = isValidated,
            transportLabel = label
        )
    }

    fun startNetworkRestoreMonitor(
        context: Context,
        softApSsid: String = "",
        onRestored: (String) -> Unit,
        onTimeout: () -> Unit
    ) {
        stopNetworkRestoreMonitor()
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            mainHandler.post { onTimeout() }
            return
        }

        val token = ++restoreMonitorToken
        val completeIfValidToken: (String) -> Unit = { label ->
            if (restoreMonitorToken == token) {
                stopNetworkRestoreMonitor()
                onRestored(label)
            }
        }

        val initial = checkExternalNetworkStatus(appContext, softApSsid)
        if (initial.isAvailable && initial.isValidated) {
            val settled = Runnable { completeIfValidToken(initial.transportLabel) }
            restoreFallbackRunnable = settled
            mainHandler.postDelayed(settled, NETWORK_RESTORE_SETTLE_MS)
            return
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post {
                    if (restoreMonitorToken != token) return@post
                    val status = checkExternalNetworkStatus(appContext, softApSsid)
                    if (status.isAvailable && status.isValidated) {
                        completeIfValidToken(status.transportLabel)
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                mainHandler.post {
                    if (restoreMonitorToken != token) return@post
                    val status = checkExternalNetworkStatus(appContext, softApSsid)
                    if (status.isAvailable && status.isValidated) {
                        completeIfValidToken(status.transportLabel)
                    }
                }
            }
        }

        restoreNetworkCm = cm
        restoreNetworkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }

        val fallback = Runnable {
            if (restoreMonitorToken != token) return@Runnable
            val status = checkExternalNetworkStatus(appContext, softApSsid)
            if (status.isAvailable) {
                completeIfValidToken(status.transportLabel)
            }
        }
        restoreFallbackRunnable = fallback
        mainHandler.postDelayed(fallback, NETWORK_RESTORE_FALLBACK_MS)

        val timeoutTask = Runnable {
            if (restoreMonitorToken != token) return@Runnable
            val status = checkExternalNetworkStatus(appContext, softApSsid)
            if (status.isAvailable) {
                completeIfValidToken(status.transportLabel)
            } else {
                stopNetworkRestoreMonitor()
                onTimeout()
            }
        }
        restoreTimeoutRunnable = timeoutTask
        mainHandler.postDelayed(timeoutTask, NETWORK_RESTORE_TIMEOUT_MS)
    }

    fun stopNetworkRestoreMonitor() {
        restoreMonitorToken++
        restoreFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        restoreFallbackRunnable = null
        restoreTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        restoreTimeoutRunnable = null
        val cm = restoreNetworkCm
        val cb = restoreNetworkCallback
        restoreNetworkCallback = null
        restoreNetworkCm = null
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }

    private fun cancelStatusPolling() {
        statusPollRunnable?.let { mainHandler.removeCallbacks(it) }
        statusPollRunnable = null
    }

    private fun releaseSoftApNetworkBinding() {
        val cm = softApConnectivityManager
        val cb = softApNetworkCallback
        softApNetworkCallback = null
        softApConnectivityManager = null
        if (cm != null) {
            runCatching { cm.bindProcessToNetwork(null) }
            if (cb != null) {
                runCatching { cm.unregisterNetworkCallback(cb) }
            }
        }
    }

    private fun registerConnectionListener(callbacks: ConnectionCallbacks) {
        connectionCallbacks = callbacks
        if (!isEventBusRegistered) {
            runCatching {
                EventBus.getDefault().register(this)
                isEventBusRegistered = true
            }
        }
    }

    private fun unregisterConnectionListener() {
        connectionCallbacks = null
        if (isEventBusRegistered) {
            runCatching {
                EventBus.getDefault().unregister(this)
            }
            isEventBusRegistered = false
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onDeviceConnectionEvent(event: DeviceConnectionEvent) {
        val cb = connectionCallbacks ?: return
        when (event.eventType) {
            ESPConstants.EVENT_DEVICE_CONNECTED -> {
                val protoInfo = EspProtoVerParser.parse(activeDevice?.versionInfo)
                cb.onConnected(protoInfo)
            }
            ESPConstants.EVENT_DEVICE_CONNECTION_FAILED -> {
                unregisterConnectionListener()
                releaseSoftApNetworkBinding()
                cb.onFailed("连接 ESP 设备失败，请确认设备处于配网状态并核对安全等级/凭据")
            }
            ESPConstants.EVENT_DEVICE_DISCONNECTED -> {
                unregisterConnectionListener()
                releaseSoftApNetworkBinding()
                cb.onDisconnected()
            }
        }
    }

    private fun toSdkSecurity(mode: EspSecurityMode): ESPConstants.SecurityType {
        return when (mode) {
            EspSecurityMode.SEC_0 -> ESPConstants.SecurityType.SECURITY_0
            EspSecurityMode.SEC_1 -> ESPConstants.SecurityType.SECURITY_1
            EspSecurityMode.SEC_2 -> ESPConstants.SecurityType.SECURITY_2
        }
    }

    private fun applySecurityCredentials(
        espDevice: ESPDevice,
        securityMode: EspSecurityMode,
        username: String,
        pop: String
    ) {
        val (resolvedUser, resolvedPop) = EspProvisionCredentialsProvider.resolveCredentials(
            securityMode = securityMode,
            inputUsername = username,
            inputPop = pop
        )
        when (securityMode) {
            EspSecurityMode.SEC_0 -> Unit
            EspSecurityMode.SEC_1 -> {
                espDevice.proofOfPossession = resolvedPop
            }
            EspSecurityMode.SEC_2 -> {
                espDevice.userName = resolvedUser
                espDevice.proofOfPossession = resolvedPop
            }
        }
    }

    private fun mapSecurityLabel(securityCode: Int): String {
        return when (securityCode.toShort()) {
            ESPConstants.WIFI_OPEN -> "开放"
            ESPConstants.WIFI_WEP -> "WEP"
            ESPConstants.WIFI_WPA_PSK -> "WPA"
            ESPConstants.WIFI_WPA2_PSK -> "WPA2"
            ESPConstants.WIFI_WPA_WPA2_PSK -> "WPA/WPA2"
            ESPConstants.WIFI_WPA2_ENTERPRISE -> "WPA2 企业"
            ESPConstants.WIFI_WPA3_PSK -> "WPA3"
            ESPConstants.WIFI_WPA2_WPA3_PSK -> "WPA2/WPA3"
            else -> "加密"
        }
    }

    /**
     * Builds log HEX/ASCII preview. Security rule (Checklist §6): NEVER log Sec2 username,
     * PoP, or session keys in logs.
     */
    fun buildLogHexAndAscii(
        transport: EspTransportMode,
        security: EspSecurityMode,
        deviceId: String,
        ssid: String,
        password: String,
        uid: String = "",
        vendor: String = IST_VENDOR_NAME,
        ts: String = TimeFormatter.formatCompactTimestamp(),
        tz: String = TimeZoneHelper.defaultTimeZoneId()
    ): Pair<String, String> {
        val cleanUid = EspProvisionCredentialsProvider.normalizeUid(uid).ifEmpty { deviceId }
        val summaryPayload = "{\"transport\":\"${transport.shortLabel}\",\"security\":\"${security.name}\",\"uid\":\"$cleanUid\",\"vendor\":\"$vendor\",\"ssid\":\"$ssid\",\"password\":\"$password\",\"ts\":\"$ts\",\"tz\":\"$tz\"}"
        val bytes = summaryPayload.toByteArray(Charsets.UTF_8)
        val hex = NfcHelper.formatHexDump(bytes, 8)
        val ascii = NfcHelper.formatAsciiPreview(bytes)
        return hex to ascii
    }
}

class EspProvisionRetryCoordinator {
    @Volatile
    private var sessionEstablished: Boolean = false

    @Volatile
    private var needsWifiStateReset: Boolean = false

    fun needsSessionInit(): Boolean = !sessionEstablished

    fun shouldResetWifiBeforeRetry(): Boolean = needsWifiStateReset

    fun markSessionEstablished() {
        sessionEstablished = true
    }

    fun markSessionResetNeeded() {
        sessionEstablished = false
    }

    fun markProvisionAttemptStarted() {
        needsWifiStateReset = true
    }

    fun markWifiStateResetCompleted() {
        needsWifiStateReset = false
    }

    fun clearAll() {
        sessionEstablished = false
        needsWifiStateReset = false
    }
}
