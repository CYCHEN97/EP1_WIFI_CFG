package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ProvisioningRepository
import com.example.model.AppTab
import com.example.model.BindDialogState
import com.example.model.BoundDevice
import com.example.model.DeviceStatusFilter
import com.example.model.EspBleDeviceItem
import com.example.model.EspProtoVerInfo
import com.example.model.EspProvisionCredentialsProvider
import com.example.model.EspProvisionPhase
import com.example.model.EspQrConfig
import com.example.model.EspSecurityMode
import com.example.model.EspTransportMode
import com.example.model.EspWifiApItem
import com.example.model.IST_VENDOR_NAME
import com.example.model.NFC_PROVISION_MAX_TLV_BYTES
import com.example.model.TimeZoneHelper
import com.example.model.NdefPayloadFormat
import com.example.model.NfcAvailability
import com.example.model.NfcLogEntry
import com.example.model.NfcLogType
import com.example.model.PayloadBuilder
import com.example.model.ProvisionDialogState
import com.example.model.ProvisionStatus
import com.example.model.ProvisionStep
import com.example.model.QuickProvisionState
import com.example.model.QuickProvisionStep
import com.example.model.TagInspectorState
import com.example.model.WifiProvisionState
import com.example.model.WifiProvisionStep
import com.example.nfc.NfcClearResult
import com.example.nfc.NfcHelper
import com.example.nfc.NfcWriteResult
import com.example.nfc.TagReadOutcome
import com.example.wifi.EspProvisionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.util.UUID

data class DeviceStats(
    val total: Int = 0,
    val provisioned: Int = 0,
    val pending: Int = 0
)

class ProvisionerViewModel(
    private val repository: ProvisioningRepository
) : ViewModel() {

    private val _devices = MutableStateFlow(repository.loadDevices())
    val devices: StateFlow<List<BoundDevice>> = _devices.asStateFlow()

    private val _logs = MutableStateFlow(repository.loadLogs())
    val logs: StateFlow<List<NfcLogEntry>> = _logs.asStateFlow()

    private val _preferredFormat = MutableStateFlow(repository.loadPreferredFormat())
    val preferredFormat: StateFlow<NdefPayloadFormat> = _preferredFormat.asStateFlow()

    private val _activeTab = MutableStateFlow(AppTab.DEVICES)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _statusFilter = MutableStateFlow(DeviceStatusFilter.ALL)
    val statusFilter: StateFlow<DeviceStatusFilter> = _statusFilter.asStateFlow()

    private val _nfcAvailability = MutableStateFlow(NfcAvailability.DISABLED)
    val nfcAvailability: StateFlow<NfcAvailability> = _nfcAvailability.asStateFlow()

    private val _bindDialog = MutableStateFlow(BindDialogState())
    val bindDialog: StateFlow<BindDialogState> = _bindDialog.asStateFlow()

    private val _provisionDialog = MutableStateFlow(ProvisionDialogState())
    val provisionDialog: StateFlow<ProvisionDialogState> = _provisionDialog.asStateFlow()

    private val _tagInspector = MutableStateFlow(TagInspectorState())
    val tagInspector: StateFlow<TagInspectorState> = _tagInspector.asStateFlow()

    private val _quickProvision = MutableStateFlow(
        QuickProvisionState(format = _preferredFormat.value)
    )
    val quickProvision: StateFlow<QuickProvisionState> = _quickProvision.asStateFlow()

    private val _wifiProvision = MutableStateFlow(WifiProvisionState())
    val wifiProvision: StateFlow<WifiProvisionState> = _wifiProvision.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    val deviceStats: StateFlow<DeviceStats> = _devices
        .combine(_searchQuery) { list, _ ->
            val provisioned = list.count { it.status == ProvisionStatus.PROVISIONED }
            DeviceStats(
                total = list.size,
                provisioned = provisioned,
                pending = list.size - provisioned
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeviceStats())

    val filteredDevices: StateFlow<List<BoundDevice>> = combine(
        _devices,
        _searchQuery,
        _statusFilter
    ) { list, query, filter ->
        val trimmed = query.trim().lowercase()
        list.filter { device ->
            val matchesFilter = when (filter) {
                DeviceStatusFilter.ALL -> true
                DeviceStatusFilter.PENDING -> device.status == ProvisionStatus.PENDING
                DeviceStatusFilter.PROVISIONED -> device.status == ProvisionStatus.PROVISIONED
            }
            val matchesQuery = if (trimmed.isEmpty()) {
                true
            } else {
                device.name.lowercase().contains(trimmed) ||
                    device.uid.lowercase().contains(trimmed) ||
                    (device.wifiSsid?.lowercase()?.contains(trimmed) == true)
            }
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _devices.value)

    fun updateNfcAvailability(availability: NfcAvailability) {
        _nfcAvailability.value = availability
    }

    fun selectTab(tab: AppTab) {
        _activeTab.value = tab
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateStatusFilter(filter: DeviceStatusFilter) {
        _statusFilter.value = filter
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun clearMessage() {
        _snackbarMessage.value = null
    }

    // --- Bind Dialog Flow ---

    fun openBindDialog() {
        _bindDialog.value = BindDialogState(
            isOpen = true,
            isScanning = true
        )
    }

    fun closeBindDialog() {
        _bindDialog.value = BindDialogState(isOpen = false)
    }

    fun resetBindScan() {
        _bindDialog.value = BindDialogState(
            isOpen = true,
            isScanning = true
        )
    }

    fun onTagScannedForBind(uid: String, byteCount: Int) {
        if (!_bindDialog.value.isOpen) return
        if (uid.isBlank()) {
            appendLog(
                NfcLogEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    type = NfcLogType.ERROR,
                    uid = null,
                    deviceName = null,
                    summary = "读取 NFC 卡片 UID 失败：未能获取到有效字节序列",
                    isSuccess = false
                )
            )
            _bindDialog.update {
                it.copy(
                    isScanning = false,
                    scannedUid = null,
                    scanError = "未能读取到芯片 UID，请点击「重刷」重试"
                )
            }
            return
        }

        val existing = _devices.value.firstOrNull { it.uid.equals(uid, ignoreCase = true) }
        _bindDialog.update {
            it.copy(
                isScanning = false,
                scannedUid = uid,
                uidByteCount = byteCount,
                duplicateDeviceName = existing?.name,
                scanError = null,
                nameError = null
            )
        }
    }

    fun onBindScanError(errorMessage: String) {
        if (!_bindDialog.value.isOpen) return
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                type = NfcLogType.ERROR,
                uid = null,
                deviceName = null,
                summary = errorMessage,
                isSuccess = false
            )
        )
        _bindDialog.update {
            it.copy(
                isScanning = false,
                scanError = errorMessage
            )
        }
    }

    fun updateBindDeviceName(name: String) {
        _bindDialog.update {
            it.copy(
                deviceNameInput = name,
                nameError = null
            )
        }
    }

    fun confirmBindDevice() {
        val state = _bindDialog.value
        val uid = state.scannedUid ?: return
        if (state.duplicateDeviceName != null) {
            return
        }
        val trimmedName = state.deviceNameInput.trim()
        if (trimmedName.isEmpty()) {
            _bindDialog.update { it.copy(nameError = "请输入设备名称") }
            return
        }

        val existingAgain = _devices.value.firstOrNull { it.uid.equals(uid, ignoreCase = true) }
        if (existingAgain != null) {
            _bindDialog.update { it.copy(duplicateDeviceName = existingAgain.name) }
            return
        }

        val now = System.currentTimeMillis()
        val newDevice = BoundDevice(
            id = UUID.randomUUID().toString(),
            uid = uid,
            name = trimmedName,
            boundAt = now,
            status = ProvisionStatus.PENDING
        )
        val updatedDevices = listOf(newDevice) + _devices.value
        _devices.value = updatedDevices
        repository.saveDevices(updatedDevices)

        val (bindHex, bindAscii) = NfcHelper.buildBindLogHexAndAscii(uid, state.uidByteCount)
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = NfcLogType.READ_UID,
                uid = uid,
                deviceName = trimmedName,
                summary = "读取 FM11NT083C UID (${state.uidByteCount} B) 并绑定设备「$trimmedName」",
                payload = "UID=$uid",
                byteCount = state.uidByteCount,
                isSuccess = true,
                hexData = bindHex,
                asciiData = bindAscii
            )
        )

        _bindDialog.value = BindDialogState(isOpen = false)
        _snackbarMessage.value = "已绑定设备「$trimmedName」"
    }

    // --- Device Management ---

    fun renameDevice(deviceId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val updated = _devices.value.map { device ->
            if (device.id == deviceId) device.copy(name = trimmed) else device
        }
        _devices.value = updated
        repository.saveDevices(updated)
        _snackbarMessage.value = "已重命名为「$trimmed」"
        return true
    }

    fun deleteDevice(deviceId: String) {
        val target = _devices.value.firstOrNull { it.id == deviceId }
        val updated = _devices.value.filterNot { it.id == deviceId }
        _devices.value = updated
        repository.saveDevices(updated)
        if (target != null) {
            _snackbarMessage.value = "已解绑设备「${target.name}」"
        }
    }

    // --- Provisioning Dialog Flow ---

    fun openProvisionDialog(device: BoundDevice) {
        _provisionDialog.value = ProvisionDialogState(
            device = device,
            step = ProvisionStep.FORM,
            ssid = device.wifiSsid.orEmpty(),
            password = device.wifiPassword.orEmpty(),
            format = _preferredFormat.value
        )
    }

    fun closeProvisionDialog() {
        _provisionDialog.value = ProvisionDialogState()
    }

    fun updateProvisionSsid(ssid: String) {
        _provisionDialog.update {
            it.copy(ssid = ssid, ssidError = null, writeError = null)
        }
    }

    fun updateProvisionPassword(password: String) {
        _provisionDialog.update {
            it.copy(password = password, passwordError = null, writeError = null)
        }
    }

    fun updateProvisionTimeZone(timeZone: String) {
        _provisionDialog.update {
            it.copy(timeZone = timeZone, timeZoneError = null, writeError = null)
        }
    }

    fun applyScannedWifiToProvisionDialog(ssid: String, password: String) {
        _provisionDialog.update {
            it.copy(
                ssid = ssid.trim(),
                password = password,
                ssidError = null,
                passwordError = null,
                writeError = null
            )
        }
        _snackbarMessage.value = "已扫码填入 Wi-Fi「${ssid.trim()}」"
    }

    fun updateProvisionFormat(format: NdefPayloadFormat) {
        _preferredFormat.value = format
        repository.savePreferredFormat(format)
        _provisionDialog.update {
            it.copy(format = format, writeError = null)
        }
        _quickProvision.update {
            if (it.step == QuickProvisionStep.FORM) it.copy(format = format, writeError = null) else it
        }
    }

    fun startWaitingForWriteTap() {
        val state = _provisionDialog.value
        val device = state.device ?: return
        val trimmedSsid = state.ssid.trim()
        var ssidErr: String? = null
        var pwdErr: String? = null
        val tzErr = TimeZoneHelper.validate(state.timeZone)

        if (trimmedSsid.isEmpty()) {
            ssidErr = "请输入 Wi-Fi 名称 (SSID)"
        }
        if (state.password.isNotEmpty() && state.password.length < 8) {
            pwdErr = "Wi-Fi 密码至少需要 8 位字符（无密码开放网络可留空）"
        }

        if (ssidErr != null || pwdErr != null || tzErr != null) {
            _provisionDialog.update {
                it.copy(ssidError = ssidErr, passwordError = pwdErr, timeZoneError = tzErr)
            }
            return
        }

        val payload = PayloadBuilder.buildPayload(
            format = state.format,
            ssid = trimmedSsid,
            password = state.password,
            uid = device.uid,
            timeZone = state.timeZone
        )
        val footprint = PayloadBuilder.calculateFootprint(payload)
        if (footprint.eepromUsedBytes > NFC_PROVISION_MAX_TLV_BYTES || !footprint.isWithinCapacity) {
            _provisionDialog.update {
                it.copy(
                    writeError = "报文含 TLV 封装 (${footprint.eepromUsedBytes} B) 超出 $NFC_PROVISION_MAX_TLV_BYTES Bytes 协议上限，请缩短输入或切换格式"
                )
            }
            return
        }

        _provisionDialog.update {
            it.copy(
                ssid = trimmedSsid,
                step = ProvisionStep.WAITING_TAP,
                ssidError = null,
                passwordError = null,
                timeZoneError = null,
                writeError = null
            )
        }
    }

    fun backToProvisionForm() {
        _provisionDialog.update {
            it.copy(
                step = ProvisionStep.FORM,
                writeError = null
            )
        }
    }

    fun currentWritePayload(): String? {
        val state = _provisionDialog.value
        val device = state.device ?: return null
        return PayloadBuilder.buildPayload(
            format = state.format,
            ssid = state.ssid.trim(),
            password = state.password,
            uid = device.uid,
            timeZone = state.timeZone
        )
    }

    fun onWriteResult(result: NfcWriteResult) {
        val state = _provisionDialog.value
        val device = state.device ?: return
        if (state.step != ProvisionStep.WAITING_TAP) return

        val now = System.currentTimeMillis()
        when (result) {
            is NfcWriteResult.Success -> {
                val updatedDevices = _devices.value.map { item ->
                    if (item.id == device.id) {
                        item.copy(
                            status = ProvisionStatus.PROVISIONED,
                            wifiSsid = state.ssid.trim(),
                            wifiPassword = state.password,
                            provisionedAt = now
                        )
                    } else {
                        item
                    }
                }
                _devices.value = updatedDevices
                repository.saveDevices(updatedDevices)

                val (writeHex, writeAscii) = NfcHelper.buildWriteLogHexAndAscii(
                    uid = device.uid,
                    payload = result.payload,
                    ndefMessageBytes = result.rawNdefBytes
                )
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.WRITE_WIFI,
                        uid = device.uid,
                        deviceName = device.name,
                        summary = buildString {
                            append("写入 Wi-Fi「${state.ssid.trim()}」成功 (${state.format.label})")
                            result.diagnostics?.takeIf { it.isNotBlank() }?.let { append(" $it") }
                        },
                        payload = result.payload,
                        byteCount = result.ndefMessageBytes,
                        isSuccess = true,
                        hexData = writeHex,
                        asciiData = writeAscii
                    )
                )

                val refreshedDevice = updatedDevices.firstOrNull { it.id == device.id } ?: device
                _provisionDialog.update {
                    it.copy(
                        device = refreshedDevice,
                        step = ProvisionStep.SUCCESS,
                        writeError = null,
                        writtenPayload = result.payload,
                        writtenByteCount = result.ndefMessageBytes
                    )
                }
            }

            is NfcWriteResult.Failure -> {
                val attemptedPayload = currentWritePayload()
                val errUid = result.scannedUid ?: device.uid
                val (errHex, errAscii) = if (!attemptedPayload.isNullOrBlank()) {
                    NfcHelper.buildWriteLogHexAndAscii(uid = errUid, payload = attemptedPayload)
                } else {
                    null to null
                }
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.ERROR,
                        uid = errUid,
                        deviceName = device.name,
                        summary = result.message,
                        payload = attemptedPayload,
                        isSuccess = false,
                        hexData = errHex,
                        asciiData = errAscii
                    )
                )
                _provisionDialog.update {
                    it.copy(writeError = result.message)
                }
            }
        }
    }

    fun startWaitingForClearTap() {
        val state = _provisionDialog.value
        if (state.device == null) return
        _provisionDialog.update {
            it.copy(
                step = ProvisionStep.WAITING_CLEAR_TAP,
                ssidError = null,
                passwordError = null,
                writeError = null
            )
        }
    }

    fun onClearResult(result: NfcClearResult) {
        val state = _provisionDialog.value
        val device = state.device ?: return
        if (state.step != ProvisionStep.WAITING_CLEAR_TAP) return

        val now = System.currentTimeMillis()
        when (result) {
            is NfcClearResult.Success -> {
                val updatedDevices = _devices.value.map { item ->
                    if (item.id == device.id) {
                        item.copy(
                            status = ProvisionStatus.PENDING,
                            wifiSsid = null,
                            wifiPassword = null,
                            provisionedAt = null
                        )
                    } else {
                        item
                    }
                }
                _devices.value = updatedDevices
                repository.saveDevices(updatedDevices)

                val (clearHex, clearAscii) = NfcHelper.buildClearLogHexAndAscii(
                    uid = device.uid,
                    clearedPageCount = result.clearedPageCount,
                    writtenBytes = result.writtenBytes
                )
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.CLEAR_TAG,
                        uid = device.uid,
                        deviceName = device.name,
                        summary = "清空设备「${device.name}」NFC 写入数据（${result.methodDescription}）",
                        payload = if (result.clearedPageCount > 0) {
                            "EMPTY_NDEF (03 00 FE 00), 已擦除 ${result.clearedPageCount} 页"
                        } else {
                            "EMPTY_NDEF"
                        },
                        byteCount = result.writtenBytes.size,
                        isSuccess = true,
                        hexData = clearHex,
                        asciiData = clearAscii
                    )
                )

                val refreshedDevice = updatedDevices.firstOrNull { it.id == device.id } ?: device
                _provisionDialog.update {
                    it.copy(
                        device = refreshedDevice,
                        step = ProvisionStep.CLEAR_SUCCESS,
                        ssid = "",
                        password = "",
                        writeError = null,
                        clearedPageCount = result.clearedPageCount,
                        clearMethodSummary = result.methodDescription
                    )
                }
            }

            is NfcClearResult.Failure -> {
                val errUid = result.scannedUid ?: device.uid
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.ERROR,
                        uid = errUid,
                        deviceName = device.name,
                        summary = "清空芯片数据失败：${result.message}",
                        isSuccess = false
                    )
                )
                _provisionDialog.update {
                    it.copy(writeError = result.message)
                }
            }
        }
    }

    // --- Tag Inspector (Debug Read & Clear) ---

    fun setTagInspectorListening(listening: Boolean) {
        _tagInspector.update {
            it.copy(
                isListening = listening,
                isEraseMode = if (listening) it.isEraseMode else false
            )
        }
    }

    fun setTagInspectorEraseMode(eraseMode: Boolean) {
        _tagInspector.update {
            it.copy(
                isEraseMode = eraseMode,
                isListening = if (eraseMode) true else it.isListening,
                lastError = null,
                lastClearMessage = if (eraseMode) null else it.lastClearMessage
            )
        }
    }

    fun clearTagInspectorResult() {
        _tagInspector.update {
            it.copy(lastResult = null, lastClearMessage = null, lastError = null)
        }
    }

    fun onTagClearedInInspector(
        clearResult: NfcClearResult,
        refreshedOutcome: TagReadOutcome? = null
    ) {
        val now = System.currentTimeMillis()
        when (clearResult) {
            is NfcClearResult.Success -> {
                val matchedDevice = _devices.value.firstOrNull {
                    it.uid.equals(clearResult.uid, ignoreCase = true)
                }
                if (matchedDevice != null) {
                    val updatedDevices = _devices.value.map { item ->
                        if (item.id == matchedDevice.id) {
                            item.copy(
                                status = ProvisionStatus.PENDING,
                                wifiSsid = null,
                                wifiPassword = null,
                                provisionedAt = null
                            )
                        } else {
                            item
                        }
                    }
                    _devices.value = updatedDevices
                    repository.saveDevices(updatedDevices)
                }

                val (clearHex, clearAscii) = NfcHelper.buildClearLogHexAndAscii(
                    uid = clearResult.uid,
                    clearedPageCount = clearResult.clearedPageCount,
                    writtenBytes = clearResult.writtenBytes
                )
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.CLEAR_TAG,
                        uid = clearResult.uid,
                        deviceName = matchedDevice?.name,
                        summary = "读卡调试清空芯片数据：${clearResult.methodDescription}",
                        payload = if (clearResult.clearedPageCount > 0) {
                            "EMPTY_NDEF (03 00 FE 00), 已擦除 ${clearResult.clearedPageCount} 页"
                        } else {
                            "EMPTY_NDEF"
                        },
                        byteCount = clearResult.writtenBytes.size,
                        isSuccess = true,
                        hexData = clearHex,
                        asciiData = clearAscii
                    )
                )

                val refreshedResult = (refreshedOutcome as? TagReadOutcome.Success)?.result
                val syncNote = if (matchedDevice != null) {
                    "（已同步将「${matchedDevice.name}」重置为待配网）"
                } else {
                    ""
                }
                val clearMsg = "${clearResult.methodDescription}$syncNote"
                _tagInspector.update {
                    it.copy(
                        isEraseMode = false,
                        lastResult = refreshedResult ?: it.lastResult,
                        lastClearMessage = clearMsg,
                        lastError = null
                    )
                }
                _snackbarMessage.value = "已清空 NFC 卡片写入数据"
            }

            is NfcClearResult.Failure -> {
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.ERROR,
                        uid = clearResult.scannedUid,
                        deviceName = null,
                        summary = "清空芯片数据异常：${clearResult.message}",
                        isSuccess = false
                    )
                )
                _tagInspector.update {
                    it.copy(
                        lastError = clearResult.message,
                        lastClearMessage = null
                    )
                }
            }
        }
    }

    fun onTagInspected(outcome: TagReadOutcome) {
        val now = System.currentTimeMillis()
        when (outcome) {
            is TagReadOutcome.Success -> {
                val res = outcome.result
                val matchedDevice = _devices.value.firstOrNull { it.uid.equals(res.uid, ignoreCase = true) }
                val firstText = res.records.firstOrNull()?.decodedText
                _tagInspector.update {
                    it.copy(
                        lastResult = res,
                        lastClearMessage = null,
                        lastError = null
                    )
                }
                val (inspectHex, inspectAscii) = NfcHelper.buildInspectLogHexAndAscii(res)
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.READ_TAG,
                        uid = res.uid,
                        deviceName = matchedDevice?.name,
                        summary = if (res.records.isNotEmpty()) {
                            "读卡调试：读取到 ${res.records.size} 条 NDEF 记录 (${res.ndefUsedBytes} B)"
                        } else {
                            "读卡调试：读取到芯片 UID 与底层页信息（无 NDEF 数据）"
                        },
                        payload = firstText,
                        byteCount = res.ndefUsedBytes.takeIf { it > 0 } ?: res.uidByteCount,
                        isSuccess = true,
                        hexData = inspectHex,
                        asciiData = inspectAscii
                    )
                )
            }

            is TagReadOutcome.Failure -> {
                _tagInspector.update {
                    it.copy(lastError = outcome.message)
                }
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.ERROR,
                        uid = outcome.scannedUid,
                        deviceName = null,
                        summary = "读卡调试异常：${outcome.message}",
                        isSuccess = false
                    )
                )
            }
        }
    }

    fun openBindWithScannedUid(uid: String, byteCount: Int) {
        val existing = _devices.value.firstOrNull { it.uid.equals(uid, ignoreCase = true) }
        _bindDialog.value = BindDialogState(
            isOpen = true,
            isScanning = false,
            scannedUid = uid,
            uidByteCount = byteCount,
            duplicateDeviceName = existing?.name
        )
    }

    // --- One-Shot Quick Bind & Provision Flow ---

    fun updateQuickProvisionName(name: String) {
        _quickProvision.update {
            it.copy(deviceName = name, nameError = null, writeError = null)
        }
    }

    fun updateQuickProvisionSsid(ssid: String) {
        _quickProvision.update {
            it.copy(ssid = ssid, ssidError = null, writeError = null)
        }
    }

    fun updateQuickProvisionPassword(password: String) {
        _quickProvision.update {
            it.copy(password = password, passwordError = null, writeError = null)
        }
    }

    fun applyScannedWifiToQuickProvision(ssid: String, password: String, deviceName: String? = null) {
        _quickProvision.update { state ->
            state.copy(
                deviceName = if (state.deviceName.isBlank() && !deviceName.isNullOrBlank()) {
                    deviceName.trim()
                } else {
                    state.deviceName
                },
                ssid = ssid.trim(),
                password = password,
                nameError = null,
                ssidError = null,
                passwordError = null,
                writeError = null
            )
        }
        _snackbarMessage.value = "已扫码填入 Wi-Fi「${ssid.trim()}」"
    }

    fun updateQuickProvisionTimeZone(timeZone: String) {
        _quickProvision.update {
            it.copy(timeZone = timeZone, timeZoneError = null, writeError = null)
        }
    }

    fun updateQuickProvisionFormat(format: NdefPayloadFormat) {
        _preferredFormat.value = format
        repository.savePreferredFormat(format)
        _quickProvision.update {
            it.copy(format = format, writeError = null)
        }
    }

    fun updateQuickProvisionOverwrite(overwrite: Boolean) {
        _quickProvision.update {
            it.copy(overwriteExisting = overwrite, writeError = null)
        }
    }

    fun startQuickProvisionTap() {
        val state = _quickProvision.value
        val trimmedName = state.deviceName.trim()
        val trimmedSsid = state.ssid.trim()
        var nameErr: String? = null
        var ssidErr: String? = null
        var pwdErr: String? = null
        val tzErr = TimeZoneHelper.validate(state.timeZone)

        if (trimmedName.isEmpty()) {
            nameErr = "请输入设备名称"
        }
        if (trimmedSsid.isEmpty()) {
            ssidErr = "请输入 Wi-Fi 名称 (SSID)"
        }
        if (state.password.isNotEmpty() && state.password.length < 8) {
            pwdErr = "Wi-Fi 密码至少需要 8 位字符（无密码开放网络可留空）"
        }

        if (nameErr != null || ssidErr != null || pwdErr != null || tzErr != null) {
            _quickProvision.update {
                it.copy(
                    nameError = nameErr,
                    ssidError = ssidErr,
                    passwordError = pwdErr,
                    timeZoneError = tzErr
                )
            }
            return
        }

        val samplePayload = PayloadBuilder.buildPayload(
            format = state.format,
            ssid = trimmedSsid,
            password = state.password,
            uid = "04:E2:8A:19:4C:72:01",
            timeZone = state.timeZone
        )
        val footprint = PayloadBuilder.calculateFootprint(samplePayload)
        if (footprint.eepromUsedBytes > NFC_PROVISION_MAX_TLV_BYTES || !footprint.isWithinCapacity) {
            _quickProvision.update {
                it.copy(
                    writeError = "报文含 TLV 封装 (${footprint.eepromUsedBytes} B) 超出 $NFC_PROVISION_MAX_TLV_BYTES Bytes 协议上限，请缩短输入或切换格式"
                )
            }
            return
        }

        _quickProvision.update {
            it.copy(
                deviceName = trimmedName,
                ssid = trimmedSsid,
                step = QuickProvisionStep.WAITING_TAP,
                nameError = null,
                ssidError = null,
                passwordError = null,
                timeZoneError = null,
                writeError = null
            )
        }
    }

    fun backToQuickProvisionForm() {
        _quickProvision.update {
            it.copy(
                step = QuickProvisionStep.FORM,
                writeError = null
            )
        }
    }

    fun continueNextQuickProvision() {
        _quickProvision.update { state ->
            QuickProvisionState(
                deviceName = "",
                ssid = state.ssid,
                password = state.password,
                timeZone = state.timeZone,
                format = state.format,
                overwriteExisting = state.overwriteExisting,
                step = QuickProvisionStep.FORM
            )
        }
    }

    fun findDuplicateDeviceByUid(uid: String): BoundDevice? {
        if (uid.isBlank()) return null
        return _devices.value.firstOrNull { it.uid.equals(uid, ignoreCase = true) }
    }

    fun onQuickProvisionDuplicateBlocked(scannedUid: String, existingDeviceName: String) {
        val state = _quickProvision.value
        if (state.step != QuickProvisionStep.WAITING_TAP) return
        val now = System.currentTimeMillis()
        val msg = "该 NFC 芯片 ($scannedUid) 已绑定设备「$existingDeviceName」。如需覆盖重配，请返回开启「已绑定 UID 直接覆盖重配」"
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = NfcLogType.ERROR,
                uid = scannedUid,
                deviceName = existingDeviceName,
                summary = "一键配网拦截：UID $scannedUid 已绑定「$existingDeviceName」",
                isSuccess = false
            )
        )
        _quickProvision.update {
            it.copy(writeError = msg)
        }
    }

    fun onQuickProvisionWriteResult(result: NfcWriteResult) {
        val state = _quickProvision.value
        if (state.step != QuickProvisionStep.WAITING_TAP) return

        val now = System.currentTimeMillis()
        val targetName = state.deviceName.trim()
        val targetSsid = state.ssid.trim()

        when (result) {
            is NfcWriteResult.Success -> {
                val existing = _devices.value.firstOrNull {
                    it.uid.equals(result.uid, ignoreCase = true)
                }
                if (existing != null && !state.overwriteExisting) {
                    onQuickProvisionDuplicateBlocked(result.uid, existing.name)
                    return
                }

                val isExistingUpdated = existing != null
                val savedDevice: BoundDevice
                val updatedDevices: List<BoundDevice>

                if (existing != null) {
                    savedDevice = existing.copy(
                        name = targetName.ifEmpty { existing.name },
                        status = ProvisionStatus.PROVISIONED,
                        wifiSsid = targetSsid,
                        wifiPassword = state.password,
                        provisionedAt = now
                    )
                    updatedDevices = _devices.value.map { item ->
                        if (item.id == existing.id) savedDevice else item
                    }
                } else {
                    savedDevice = BoundDevice(
                        id = UUID.randomUUID().toString(),
                        uid = result.uid,
                        name = targetName,
                        boundAt = now,
                        status = ProvisionStatus.PROVISIONED,
                        wifiSsid = targetSsid,
                        wifiPassword = state.password,
                        provisionedAt = now
                    )
                    updatedDevices = listOf(savedDevice) + _devices.value
                }

                _devices.value = updatedDevices
                repository.saveDevices(updatedDevices)

                if (!isExistingUpdated) {
                    val uidByteCount = result.uid.split(":").count { it.isNotBlank() }
                    val (bindHex, bindAscii) = NfcHelper.buildBindLogHexAndAscii(result.uid, uidByteCount)
                    appendLog(
                        NfcLogEntry(
                            id = UUID.randomUUID().toString(),
                            timestamp = now,
                            type = NfcLogType.READ_UID,
                            uid = result.uid,
                            deviceName = savedDevice.name,
                            summary = "一键配网读取 UID ($uidByteCount B) 并绑定设备「${savedDevice.name}」",
                            payload = "UID=${result.uid}",
                            byteCount = uidByteCount,
                            isSuccess = true,
                            hexData = bindHex,
                            asciiData = bindAscii
                        )
                    )
                }

                val (writeHex, writeAscii) = NfcHelper.buildWriteLogHexAndAscii(
                    uid = result.uid,
                    payload = result.payload,
                    ndefMessageBytes = result.rawNdefBytes
                )
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.WRITE_WIFI,
                        uid = result.uid,
                        deviceName = savedDevice.name,
                        summary = buildString {
                            if (isExistingUpdated) {
                                append("一键覆盖更新「${savedDevice.name}」并写入 Wi-Fi「$targetSsid」(${state.format.label})")
                            } else {
                                append("一键绑定并写入 Wi-Fi「$targetSsid」成功 (${state.format.label})")
                            }
                            result.diagnostics?.takeIf { it.isNotBlank() }?.let { append(" $it") }
                        },
                        payload = result.payload,
                        byteCount = result.ndefMessageBytes,
                        isSuccess = true,
                        hexData = writeHex,
                        asciiData = writeAscii
                    )
                )

                _quickProvision.update {
                    it.copy(
                        step = QuickProvisionStep.SUCCESS,
                        writeError = null,
                        lastBoundDevice = savedDevice,
                        writtenPayload = result.payload,
                        writtenByteCount = result.ndefMessageBytes,
                        isExistingUpdated = isExistingUpdated
                    )
                }
                _snackbarMessage.value = if (isExistingUpdated) {
                    "已覆盖更新并配网「${savedDevice.name}」"
                } else {
                    "已一键绑定并配网「${savedDevice.name}」"
                }
            }

            is NfcWriteResult.Failure -> {
                val errUid = result.scannedUid
                val attemptedPayload = if (!errUid.isNullOrBlank()) {
                    PayloadBuilder.buildPayload(
                        format = state.format,
                        ssid = targetSsid,
                        password = state.password,
                        uid = errUid,
                        timeZone = state.timeZone
                    )
                } else {
                    null
                }
                val (errHex, errAscii) = if (!errUid.isNullOrBlank() && !attemptedPayload.isNullOrBlank()) {
                    NfcHelper.buildWriteLogHexAndAscii(uid = errUid, payload = attemptedPayload)
                } else {
                    null to null
                }
                appendLog(
                    NfcLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        type = NfcLogType.ERROR,
                        uid = errUid,
                        deviceName = targetName.ifEmpty { null },
                        summary = "一键配网失败：${result.message}",
                        payload = attemptedPayload,
                        isSuccess = false,
                        hexData = errHex,
                        asciiData = errAscii
                    )
                )
                _quickProvision.update {
                    it.copy(writeError = result.message)
                }
            }
        }
    }

    // --- Wireless (BLE / SoftAP) Provisioning Flow (Non-NFC Phones) ---

    fun selectEspTransport(transport: EspTransportMode) {
        _wifiProvision.update {
            it.copy(transport = transport, errorMessage = null)
        }
    }

    fun selectEspSecurity(security: EspSecurityMode) {
        _wifiProvision.update {
            it.copy(security = security, errorMessage = null)
        }
    }

    fun updateEspDeviceAlias(alias: String) {
        _wifiProvision.update {
            it.copy(deviceAlias = alias, errorMessage = null)
        }
    }

    fun updateEspBlePrefix(prefix: String) {
        _wifiProvision.update {
            it.copy(blePrefix = prefix, errorMessage = null)
        }
    }

    fun updateEspSoftApSsid(ssid: String) {
        _wifiProvision.update {
            it.copy(softApSsid = ssid, errorMessage = null)
        }
    }

    fun updateEspSoftApPassword(password: String) {
        _wifiProvision.update {
            it.copy(softApPassword = password, errorMessage = null)
        }
    }

    fun updateEspSoftApSuffixFilter(suffix: String) {
        _wifiProvision.update {
            it.copy(softApSuffixFilter = suffix.trim().uppercase(), errorMessage = null)
        }
    }

    fun updateEspUsername(username: String) {
        _wifiProvision.update {
            it.copy(username = username, errorMessage = null)
        }
    }

    fun updateEspPop(pop: String) {
        _wifiProvision.update {
            it.copy(pop = pop, errorMessage = null)
        }
    }

    fun applyEspQrConfig(config: EspQrConfig) {
        _wifiProvision.update { state ->
            val resolvedSecurity = config.security ?: EspSecurityMode.SEC_2
            val (resolvedUser, resolvedPop) = EspProvisionCredentialsProvider.resolveCredentials(
                securityMode = resolvedSecurity,
                inputUsername = config.username.ifBlank { state.username },
                inputPop = config.pop.ifBlank { state.pop }
            )
            state.copy(
                transport = config.transport,
                security = resolvedSecurity,
                pop = if (resolvedSecurity == EspSecurityMode.SEC_0) "" else resolvedPop,
                username = if (resolvedSecurity == EspSecurityMode.SEC_2) resolvedUser else state.username,
                blePrefix = if (config.transport == EspTransportMode.BLE) config.deviceName else state.blePrefix,
                softApSsid = if (config.transport == EspTransportMode.SOFTAP) config.deviceName else state.softApSsid,
                softApPassword = if (config.transport == EspTransportMode.SOFTAP) config.softApPassword else state.softApPassword,
                deviceAlias = config.deviceAlias.ifBlank { state.deviceAlias.ifBlank { config.deviceName } },
                targetSsid = config.targetSsid.ifBlank { state.targetSsid },
                targetPassword = if (config.targetSsid.isNotBlank()) config.targetPassword else state.targetPassword,
                qrWarnings = config.validationWarnings,
                errorMessage = null
            )
        }
        _snackbarMessage.value = "已导入 ESP ${config.transport.shortLabel} 配网参数：${config.deviceName}"
    }

    fun applyScannedWifiToSoftAp(ssid: String, password: String) {
        val trimmedSsid = ssid.trim()
        _wifiProvision.update {
            it.copy(
                transport = EspTransportMode.SOFTAP,
                softApSsid = trimmedSsid,
                softApPassword = password,
                errorMessage = null
            )
        }
        _snackbarMessage.value = "已扫码填入 SoftAP 热点「$trimmedSsid」"
    }

    fun applyScannedWifiToEspTarget(ssid: String, password: String, customMessage: String? = null) {
        val trimmedSsid = ssid.trim()
        _wifiProvision.update {
            it.copy(
                targetSsid = trimmedSsid,
                targetPassword = password,
                ssidError = null,
                passwordError = null,
                errorMessage = null
            )
        }
        _snackbarMessage.value = customMessage ?: "已扫码填入目标 Wi-Fi「$trimmedSsid」"
    }

    fun proceedEspToConnectStep(): Boolean {
        val state = _wifiProvision.value
        if (state.security == EspSecurityMode.SEC_2 && state.username.trim().isEmpty()) {
            _wifiProvision.update {
                it.copy(errorMessage = "Security 2 模式必须填写用户名（默认 ${EspProvisionCredentialsProvider.DEV_USERNAME}）")
            }
            return false
        }
        if (state.security == EspSecurityMode.SEC_2 && state.pop.isEmpty()) {
            _wifiProvision.update {
                it.copy(errorMessage = "Security 2 模式必须填写 PoP 校验码（默认 ${EspProvisionCredentialsProvider.DEV_POP}）")
            }
            return false
        }
        _wifiProvision.update {
            it.copy(
                step = WifiProvisionStep.SCAN_AND_CONNECT,
                bleDevices = emptyList(),
                espWifiList = emptyList(),
                isScanningBle = false,
                isConnecting = false,
                connectingStageMessage = "",
                errorMessage = null
            )
        }
        return true
    }

    fun backToEspSetup() {
        _wifiProvision.update {
            it.copy(
                step = WifiProvisionStep.SETUP,
                isScanningBle = false,
                isConnecting = false,
                connectingStageMessage = "",
                errorMessage = null
            )
        }
    }

    fun backToEspConnect() {
        _wifiProvision.update {
            it.copy(
                step = WifiProvisionStep.SCAN_AND_CONNECT,
                isConnecting = false,
                connectingStageMessage = "",
                isScanningDeviceWifi = false,
                isProvisioning = false,
                provisionPhase = EspProvisionPhase.IDLE,
                pendingBindAfterSoftAp = false,
                isWaitingForNetworkRestore = false,
                isNetworkRestored = false,
                networkCheckTimedOut = false,
                restoredNetworkSummary = "",
                showSoftApBindDialog = false,
                softApBindDeviceName = "",
                softApBindNameError = null,
                softApBindDuplicateDeviceName = null,
                errorMessage = null
            )
        }
    }

    fun setEspBleScanning(scanning: Boolean) {
        _wifiProvision.update {
            it.copy(
                isScanningBle = scanning,
                bleDevices = if (scanning) emptyList() else it.bleDevices,
                errorMessage = if (scanning) null else it.errorMessage
            )
        }
    }

    fun onEspBleDeviceFound(item: EspBleDeviceItem) {
        _wifiProvision.update { state ->
            val filtered = state.bleDevices.filterNot { it.macAddress == item.macAddress }
            val updated = (filtered + item).sortedWith(
                compareByDescending<EspBleDeviceItem> { it.rssi ?: Int.MIN_VALUE }
                    .thenBy { it.name.lowercase() }
            )
            state.copy(bleDevices = updated)
        }
    }

    fun setEspConnecting(deviceName: String, deviceId: String) {
        _wifiProvision.update {
            it.copy(
                isScanningBle = false,
                isConnecting = true,
                connectingStageMessage = "正在初始化设备连接...",
                connectedDeviceName = deviceName,
                connectedDeviceId = deviceId,
                errorMessage = null
            )
        }
    }

    fun updateEspConnectingStage(stage: String) {
        _wifiProvision.update {
            it.copy(connectingStageMessage = stage)
        }
    }

    fun onEspDeviceConnected(protoInfo: EspProtoVerInfo = EspProtoVerInfo()) {
        _wifiProvision.update { state ->
            val resolvedUid = protoInfo.istUid
            val resolvedVendor = protoInfo.istVendor.ifBlank { IST_VENDOR_NAME }
            state.copy(
                isConnecting = false,
                isScanningBle = false,
                connectingStageMessage = "",
                step = WifiProvisionStep.WIFI_CONFIG,
                espWifiList = emptyList(),
                protoVerInfo = protoInfo,
                connectedUid = resolvedUid,
                connectedVendor = resolvedVendor,
                errorMessage = null
            )
        }
    }

    fun onEspConnectionFailed(message: String) {
        _wifiProvision.update {
            it.copy(
                isScanningBle = false,
                isConnecting = false,
                connectingStageMessage = "",
                errorMessage = message
            )
        }
    }

    fun onEspDeviceDisconnected() {
        _wifiProvision.update { state ->
            if (state.step == WifiProvisionStep.WIFI_CONFIG && !state.isProvisioning) {
                state.copy(
                    isScanningDeviceWifi = false,
                    errorMessage = "与 ESP 设备连接已断开，请返回上一步重新连接"
                )
            } else {
                state.copy(
                    isConnecting = false,
                    connectingStageMessage = "",
                    isScanningDeviceWifi = false
                )
            }
        }
    }

    fun setEspDeviceWifiScanning(scanning: Boolean) {
        _wifiProvision.update {
            it.copy(
                isScanningDeviceWifi = scanning,
                errorMessage = if (scanning) null else it.errorMessage
            )
        }
    }

    fun onEspWifiListReceived(networks: List<EspWifiApItem>) {
        _wifiProvision.update {
            it.copy(
                isScanningDeviceWifi = false,
                espWifiList = networks
            )
        }
    }

    fun onEspWifiScanFailed(message: String) {
        _wifiProvision.update {
            it.copy(
                isScanningDeviceWifi = false,
                errorMessage = message
            )
        }
    }

    fun updateEspTargetSsid(ssid: String) {
        _wifiProvision.update {
            it.copy(targetSsid = ssid, ssidError = null, errorMessage = null)
        }
    }

    fun updateEspTargetPassword(password: String) {
        _wifiProvision.update {
            it.copy(targetPassword = password, passwordError = null, errorMessage = null)
        }
    }

    fun updateEspTargetTimeZone(timeZone: String) {
        _wifiProvision.update {
            it.copy(targetTimeZone = timeZone, timeZoneError = null, errorMessage = null)
        }
    }

    fun prepareEspWifiProvision(): Boolean {
        val state = _wifiProvision.value
        val trimmedSsid = state.targetSsid.trim()
        var ssidErr: String? = null
        var pwdErr: String? = null
        val tzErr = TimeZoneHelper.validate(state.targetTimeZone)

        if (trimmedSsid.isEmpty()) {
            ssidErr = "请选择或输入目标 Wi-Fi 名称 (SSID)"
        }
        if (state.targetPassword.isNotEmpty() && state.targetPassword.length < 8) {
            pwdErr = "Wi-Fi 密码至少需要 8 位字符（无密码开放网络可留空）"
        }

        if (ssidErr != null || pwdErr != null || tzErr != null) {
            _wifiProvision.update {
                it.copy(ssidError = ssidErr, passwordError = pwdErr, timeZoneError = tzErr)
            }
            return false
        }

        _wifiProvision.update {
            it.copy(
                targetSsid = trimmedSsid,
                ssidError = null,
                passwordError = null,
                timeZoneError = null,
                isProvisioning = true,
                provisionPhase = EspProvisionPhase.HANDSHAKING_SEC2,
                errorMessage = null
            )
        }
        return true
    }

    fun onEspProvisionProgress(phase: EspProvisionPhase) {
        _wifiProvision.update {
            it.copy(provisionPhase = phase)
        }
    }

    fun onEspProvisionSuccess() {
        val state = _wifiProvision.value
        if (state.step != WifiProvisionStep.WIFI_CONFIG) return

        val now = System.currentTimeMillis()
        val trimmedSsid = state.targetSsid.trim()
        val rawName = state.connectedDeviceName.ifBlank {
            state.softApSsid.ifBlank { "ESP32 设备" }
        }
        val finalDeviceName = state.deviceAlias.trim().ifEmpty { rawName }
        val effectiveUid = state.connectedUid
        val deviceUidKey = state.connectedDeviceId.ifBlank {
            effectiveUid.ifBlank { "ESP:$rawName" }
        }
        val logUid = effectiveUid.ifBlank { deviceUidKey }
        val vendorName = state.connectedVendor.ifBlank { IST_VENDOR_NAME }
        val effectiveTz = state.targetTimeZone.ifBlank { TimeZoneHelper.defaultTimeZoneId() }

        // Note: Logs strictly exclude Sec2 username, PoP, and session keys
        val (logHex, logAscii) = EspProvisionHelper.buildLogHexAndAscii(
            transport = state.transport,
            security = state.security,
            deviceId = deviceUidKey,
            ssid = trimmedSsid,
            password = state.targetPassword,
            uid = logUid,
            vendor = vendorName,
            tz = effectiveTz
        )
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = NfcLogType.WRITE_WIFI,
                uid = logUid,
                deviceName = finalDeviceName,
                summary = "[${state.transport.shortLabel}] 无线配网写入 Wi-Fi「$trimmedSsid」成功 (${state.security.label} · TZ=$effectiveTz)",
                payload = "ESP_${state.transport.shortLabel} | SSID=$trimmedSsid | UID=$logUid | VENDOR=$vendorName | TZ=$effectiveTz",
                byteCount = trimmedSsid.toByteArray().size + state.targetPassword.toByteArray().size,
                isSuccess = true,
                hexData = logHex,
                asciiData = logAscii
            )
        )

        val existing = findMatchingEspDevice(deviceUidKey, effectiveUid)

        if (state.transport == EspTransportMode.SOFTAP) {
            // SoftAP hotspot has no upstream internet; defer device binding until phone regains external network
            _wifiProvision.update {
                it.copy(
                    step = WifiProvisionStep.SUCCESS,
                    isProvisioning = false,
                    provisionPhase = EspProvisionPhase.COMPLETED,
                    savedDevice = null,
                    pendingBindAfterSoftAp = true,
                    isWaitingForNetworkRestore = true,
                    isNetworkRestored = false,
                    networkCheckTimedOut = false,
                    restoredNetworkSummary = "",
                    showSoftApBindDialog = false,
                    softApBindDeviceName = finalDeviceName,
                    softApBindNameError = null,
                    softApBindDuplicateDeviceName = existing?.name,
                    errorMessage = null
                )
            }
            _snackbarMessage.value = "Wi-Fi 配网成功，等待手机恢复外网后弹出绑定设备"
        } else {
            val savedDevice = upsertEspBoundDevice(
                existing = existing,
                deviceUidKey = deviceUidKey,
                deviceName = finalDeviceName,
                ssid = trimmedSsid,
                password = state.targetPassword,
                timestamp = now
            )
            _wifiProvision.update {
                it.copy(
                    step = WifiProvisionStep.SUCCESS,
                    isProvisioning = false,
                    provisionPhase = EspProvisionPhase.COMPLETED,
                    savedDevice = savedDevice,
                    pendingBindAfterSoftAp = false,
                    isWaitingForNetworkRestore = false,
                    isNetworkRestored = true,
                    networkCheckTimedOut = false,
                    restoredNetworkSummary = "BLE 通道（未中断外网）",
                    showSoftApBindDialog = false,
                    errorMessage = null
                )
            }
            _snackbarMessage.value = "已完成 ${state.transport.shortLabel} 无线配网「$finalDeviceName」"
        }
    }

    fun onSoftApNetworkRestored(networkSummary: String) {
        val state = _wifiProvision.value
        if (state.step != WifiProvisionStep.SUCCESS || state.transport != EspTransportMode.SOFTAP) return

        val effectiveUid = state.connectedUid
        val rawName = state.connectedDeviceName.ifBlank { state.softApSsid.ifBlank { "ESP32 设备" } }
        val deviceUidKey = state.connectedDeviceId.ifBlank { effectiveUid.ifBlank { "ESP:$rawName" } }
        val existing = findMatchingEspDevice(deviceUidKey, effectiveUid)

        val shouldAutoPopup = state.pendingBindAfterSoftAp && state.savedDevice == null
        _wifiProvision.update {
            it.copy(
                isWaitingForNetworkRestore = false,
                isNetworkRestored = true,
                networkCheckTimedOut = false,
                restoredNetworkSummary = networkSummary.ifBlank { "外网已连接" },
                softApBindDuplicateDeviceName = existing?.name,
                showSoftApBindDialog = if (shouldAutoPopup) true else it.showSoftApBindDialog
            )
        }
    }

    fun onSoftApNetworkRestoreTimeout() {
        _wifiProvision.update { state ->
            if (state.step == WifiProvisionStep.SUCCESS && state.transport == EspTransportMode.SOFTAP && !state.isNetworkRestored) {
                state.copy(
                    isWaitingForNetworkRestore = false,
                    isNetworkRestored = false,
                    networkCheckTimedOut = true,
                    showSoftApBindDialog = false
                )
            } else {
                state
            }
        }
    }

    fun retrySoftApNetworkCheck() {
        _wifiProvision.update { state ->
            if (state.step == WifiProvisionStep.SUCCESS && state.transport == EspTransportMode.SOFTAP && state.savedDevice == null) {
                state.copy(
                    isWaitingForNetworkRestore = true,
                    networkCheckTimedOut = false
                )
            } else {
                state
            }
        }
    }

    fun openSoftApBindDialog() {
        val state = _wifiProvision.value
        if (state.step != WifiProvisionStep.SUCCESS) return
        if (!state.isNetworkRestored) {
            _snackbarMessage.value = "请先恢复外部网络连接后，再进行设备绑定"
            retrySoftApNetworkCheck()
            return
        }
        val effectiveUid = state.connectedUid
        val rawName = state.connectedDeviceName.ifBlank { state.softApSsid.ifBlank { "ESP32 设备" } }
        val deviceUidKey = state.connectedDeviceId.ifBlank { effectiveUid.ifBlank { "ESP:$rawName" } }
        val existing = findMatchingEspDevice(deviceUidKey, effectiveUid)
        _wifiProvision.update {
            it.copy(
                showSoftApBindDialog = true,
                softApBindNameError = null,
                softApBindDuplicateDeviceName = existing?.name
            )
        }
    }

    fun dismissSoftApBindDialog() {
        _wifiProvision.update {
            it.copy(showSoftApBindDialog = false, softApBindNameError = null)
        }
    }

    fun updateSoftApBindDeviceName(name: String) {
        _wifiProvision.update {
            it.copy(softApBindDeviceName = name, softApBindNameError = null)
        }
    }

    fun confirmSoftApBindDevice(overwriteExisting: Boolean = false): Boolean {
        val state = _wifiProvision.value
        if (state.step != WifiProvisionStep.SUCCESS) return false
        if (!state.isNetworkRestored) {
            _snackbarMessage.value = "当前尚无外部网络，请先恢复网络后再绑定设备"
            return false
        }

        val finalName = state.softApBindDeviceName.trim()
        if (finalName.isEmpty()) {
            _wifiProvision.update { it.copy(softApBindNameError = "请输入设备名称") }
            return false
        }

        val rawName = state.connectedDeviceName.ifBlank { state.softApSsid.ifBlank { "ESP32 设备" } }
        val effectiveUid = state.connectedUid
        val deviceUidKey = state.connectedDeviceId.ifBlank { effectiveUid.ifBlank { "ESP:$rawName" } }
        val existing = findMatchingEspDevice(deviceUidKey, effectiveUid)

        if (existing != null && !overwriteExisting) {
            _wifiProvision.update { it.copy(softApBindDuplicateDeviceName = existing.name) }
            return false
        }

        val now = System.currentTimeMillis()
        val trimmedSsid = state.targetSsid.trim()
        val savedDevice = upsertEspBoundDevice(
            existing = existing,
            deviceUidKey = deviceUidKey,
            deviceName = finalName,
            ssid = trimmedSsid,
            password = state.targetPassword,
            timestamp = now
        )

        val logUid = effectiveUid.ifBlank { deviceUidKey }
        val vendorName = state.connectedVendor.ifBlank { IST_VENDOR_NAME }
        val uidClean = logUid.replace(":", "")
        val uidByteCount = (uidClean.length / 2).coerceAtLeast(1)
        val (bindHex, bindAscii) = NfcHelper.buildBindLogHexAndAscii(logUid, uidByteCount)
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = NfcLogType.READ_UID,
                uid = logUid,
                deviceName = finalName,
                summary = "[SoftAP] 外网恢复后绑定设备「$finalName」(${state.restoredNetworkSummary.ifBlank { "外网已连接" }})",
                payload = "UID=$logUid | VENDOR=$vendorName | SSID=$trimmedSsid",
                byteCount = uidByteCount,
                isSuccess = true,
                hexData = bindHex,
                asciiData = bindAscii
            )
        )

        _wifiProvision.update {
            it.copy(
                savedDevice = savedDevice,
                deviceAlias = finalName,
                pendingBindAfterSoftAp = false,
                showSoftApBindDialog = false,
                softApBindNameError = null,
                softApBindDuplicateDeviceName = null
            )
        }
        _snackbarMessage.value = "已完成设备绑定「$finalName」"
        return true
    }

    private fun findMatchingEspDevice(deviceUidKey: String, effectiveUid: String): BoundDevice? {
        return _devices.value.firstOrNull {
            it.uid.equals(deviceUidKey, ignoreCase = true) ||
                (effectiveUid.isNotEmpty() && it.uid.replace(":", "").equals(effectiveUid, ignoreCase = true))
        }
    }

    private fun upsertEspBoundDevice(
        existing: BoundDevice?,
        deviceUidKey: String,
        deviceName: String,
        ssid: String,
        password: String,
        timestamp: Long
    ): BoundDevice {
        val savedDevice: BoundDevice
        val updatedDevices: List<BoundDevice>
        if (existing != null) {
            savedDevice = existing.copy(
                name = deviceName,
                status = ProvisionStatus.PROVISIONED,
                wifiSsid = ssid,
                wifiPassword = password,
                provisionedAt = timestamp
            )
            updatedDevices = _devices.value.map { item ->
                if (item.id == existing.id) savedDevice else item
            }
        } else {
            savedDevice = BoundDevice(
                id = UUID.randomUUID().toString(),
                uid = deviceUidKey,
                name = deviceName,
                boundAt = timestamp,
                status = ProvisionStatus.PROVISIONED,
                wifiSsid = ssid,
                wifiPassword = password,
                provisionedAt = timestamp
            )
            updatedDevices = listOf(savedDevice) + _devices.value
        }
        _devices.value = updatedDevices
        repository.saveDevices(updatedDevices)
        return savedDevice
    }

    fun onEspProvisionFailed(message: String) {
        val state = _wifiProvision.value
        val now = System.currentTimeMillis()
        val effectiveUid = state.connectedUid
        val deviceUidKey = effectiveUid.ifBlank {
            state.connectedDeviceId.ifBlank { state.connectedDeviceName.ifBlank { null } }
        }
        val vendorName = state.connectedVendor.ifBlank { IST_VENDOR_NAME }
        // Note: Logs strictly exclude Sec2 username, PoP, and session keys
        val (errHex, errAscii) = EspProvisionHelper.buildLogHexAndAscii(
            transport = state.transport,
            security = state.security,
            deviceId = deviceUidKey ?: "UNKNOWN",
            ssid = state.targetSsid.trim(),
            password = state.targetPassword,
            uid = deviceUidKey.orEmpty(),
            vendor = vendorName
        )
        appendLog(
            NfcLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = NfcLogType.ERROR,
                uid = deviceUidKey,
                deviceName = state.deviceAlias.trim().ifEmpty { state.connectedDeviceName.ifBlank { null } },
                summary = "[${state.transport.shortLabel}] 无线配网失败：$message",
                payload = "SSID=${state.targetSsid.trim()} | VENDOR=$vendorName",
                isSuccess = false,
                hexData = errHex,
                asciiData = errAscii
            )
        )
        _wifiProvision.update {
            it.copy(
                isProvisioning = false,
                provisionPhase = EspProvisionPhase.IDLE,
                errorMessage = message
            )
        }
    }

    fun clearEspError() {
        _wifiProvision.update { it.copy(errorMessage = null) }
    }

    fun resetEspProvisionFlow() {
        _wifiProvision.update { state ->
            WifiProvisionState(
                transport = state.transport,
                security = state.security,
                blePrefix = state.blePrefix,
                username = state.username,
                pop = state.pop,
                targetSsid = state.targetSsid,
                targetPassword = state.targetPassword,
                step = WifiProvisionStep.SETUP
            )
        }
    }

    // --- Logs ---

    fun clearLogs() {
        _logs.value = emptyList()
        repository.saveLogs(emptyList())
        _snackbarMessage.value = "已清空读写日志"
    }

    private fun appendLog(entry: NfcLogEntry) {
        val updated = listOf(entry) + _logs.value
        _logs.value = updated
        repository.saveLogs(updated)
    }

    class Factory(
        private val repository: ProvisioningRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProvisionerViewModel(repository) as T
        }
    }
}
