package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProvisioningRepository
import com.example.model.EspBleDeviceItem
import com.example.model.EspProtoVerParser
import com.example.model.EspProvisionCredentialsProvider
import com.example.model.EspProvisionPhase
import com.example.model.EspQrPayloadParser
import com.example.model.EspSecurityMode
import com.example.model.EspTransportMode
import com.example.model.EspWifiApItem
import com.example.model.NdefPayloadFormat
import com.example.model.NfcLogType
import com.example.model.ParsedProvisionQr
import com.example.model.ProvisionQrParser
import com.example.model.ProvisionStatus
import com.example.model.ProvisionStep
import com.example.model.QuickProvisionStep
import com.example.model.ScannedWifiNetwork
import com.example.model.WifiProvisionStep
import com.example.nfc.NfcWriteResult
import com.example.viewmodel.ProvisionerViewModel
import com.example.wifi.EspConfigStatus
import com.example.wifi.EspNetworkConfigCodec
import com.example.wifi.EspProvisionRetryCoordinator
import com.example.wifi.EspWifiFailReason
import com.example.wifi.EspWifiStaState
import com.example.wifi.WifiScannerHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches IST provisioner`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("富创通 IST 配网助手", appName)
    }

    @Test
    fun `initial repository state is completely empty`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProvisioningRepository(context)
        assertTrue(repo.loadDevices().isEmpty())
        assertTrue(repo.loadLogs().isEmpty())
        assertEquals(NdefPayloadFormat.JSON, repo.loadPreferredFormat())
    }

    @Test
    fun `bind provision rename persist across simulated app restart`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = ProvisioningRepository(context)
        val vm1 = ProvisionerViewModel(repo1)

        // 1. Bind a new device via scanned UID
        vm1.openBindDialog()
        vm1.onTagScannedForBind("04:E2:8A:19:4C:72:01", 7)
        vm1.updateBindDeviceName("前台迎宾屏")
        vm1.confirmBindDevice()

        assertEquals(1, vm1.devices.value.size)
        assertEquals(ProvisionStatus.PENDING, vm1.devices.value.first().status)
        assertEquals(1, vm1.logs.value.size)
        assertEquals(NfcLogType.READ_UID, vm1.logs.value.first().type)

        // 2. Duplicate UID must be blocked
        vm1.openBindDialog()
        vm1.onTagScannedForBind("04:E2:8A:19:4C:72:01", 7)
        assertEquals("前台迎宾屏", vm1.bindDialog.value.duplicateDeviceName)
        vm1.closeBindDialog()

        // 3. Provision Wi-Fi (including validation checks)
        val device = vm1.devices.value.first()
        vm1.openProvisionDialog(device)
        vm1.updateProvisionSsid("IST_Office_5G")
        vm1.updateProvisionPassword("1234567") // too short (< 8)
        vm1.startWaitingForWriteTap()
        assertNotNull(vm1.provisionDialog.value.passwordError)
        assertEquals(ProvisionStep.FORM, vm1.provisionDialog.value.step)

        vm1.updateProvisionPassword("ist123456")
        vm1.updateProvisionFormat(NdefPayloadFormat.KEY_VALUE)
        vm1.startWaitingForWriteTap()
        assertEquals(ProvisionStep.WAITING_TAP, vm1.provisionDialog.value.step)

        val payload = vm1.currentWritePayload()!!
        vm1.onWriteResult(
            NfcWriteResult.Success(
                uid = device.uid,
                payload = payload,
                ndefMessageBytes = 34
            )
        )
        assertEquals(ProvisionStep.SUCCESS, vm1.provisionDialog.value.step)
        vm1.closeProvisionDialog()

        // 4. Simulate app kill & cold restart with a brand new Repository & ViewModel
        val repo2 = ProvisioningRepository(context)
        val vm2 = ProvisionerViewModel(repo2)

        assertEquals(1, vm2.devices.value.size)
        val restored = vm2.devices.value.first()
        assertEquals("04:E2:8A:19:4C:72:01", restored.uid)
        assertEquals("前台迎宾屏", restored.name)
        assertEquals(ProvisionStatus.PROVISIONED, restored.status)
        assertEquals("IST_Office_5G", restored.wifiSsid)
        assertEquals("ist123456", restored.wifiPassword)
        assertEquals(NdefPayloadFormat.KEY_VALUE, vm2.preferredFormat.value)
        assertEquals(2, vm2.logs.value.size)
        assertEquals(NfcLogType.WRITE_WIFI, vm2.logs.value.first().type)

        // 5. Rename & delete persist across restart
        assertTrue(vm2.renameDevice(restored.id, "展厅主屏"))
        val vm3 = ProvisionerViewModel(ProvisioningRepository(context))
        assertEquals("展厅主屏", vm3.devices.value.first().name)

        vm3.deleteDevice(restored.id)
        vm3.clearLogs()
        val vm4 = ProvisionerViewModel(ProvisioningRepository(context))
        assertTrue(vm4.devices.value.isEmpty())
        assertTrue(vm4.logs.value.isEmpty())
        assertNull(vm4.provisionDialog.value.device)
    }

    @Test
    fun `decodeNdefRecord populates both payloadHex and payloadAscii`() {
        val payloadText = "{\"ssid\":\"IST_Display\",\"password\":\"12345678\"}"
        val record = android.nfc.NdefRecord.createTextRecord("en", payloadText)
        val parsed = com.example.nfc.NfcHelper.decodeNdefRecord(1, record)

        assertEquals(payloadText, parsed.decodedText)
        assertEquals("en", parsed.languageCode)
        assertTrue(parsed.payloadHex.startsWith("02 65 6E "))
        assertEquals(".en$payloadText", parsed.payloadAscii)
    }

    @Test
    fun `saved logs persist detailed hexData and asciiData across restart`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm1 = ProvisionerViewModel(ProvisioningRepository(context))

        vm1.openBindDialog()
        vm1.onTagScannedForBind("1D:8F:EA:48:00:00:12", 7)
        vm1.updateBindDeviceName("测试商显屏")
        vm1.confirmBindDevice()

        val device = vm1.devices.value.first()
        vm1.openProvisionDialog(device)
        vm1.updateProvisionSsid("ist-network")
        vm1.updateProvisionPassword("12344321")
        vm1.startWaitingForWriteTap()
        val payload = vm1.currentWritePayload()!!
        assertTrue(payload.contains("\"uid\":\"1D8FEA48000012\""))
        assertTrue(payload.contains("\"vendor\":\"IST\""))
        assertTrue(payload.contains("\"ts\":\""))
        assertTrue(payload.contains("\"tz\":\""))
        val ndefBytes = android.nfc.NdefMessage(
            arrayOf(android.nfc.NdefRecord.createTextRecord("en", payload))
        ).toByteArray()

        vm1.onWriteResult(
            NfcWriteResult.Success(
                uid = device.uid,
                payload = payload,
                ndefMessageBytes = ndefBytes.size,
                rawNdefBytes = ndefBytes
            )
        )

        val vm2 = ProvisionerViewModel(ProvisioningRepository(context))
        val writeLog = vm2.logs.value.first { it.type == NfcLogType.WRITE_WIFI }
        assertNotNull(writeLog.hexData)
        assertNotNull(writeLog.asciiData)
        assertTrue(writeLog.hexData!!.contains("03 "))
        assertTrue(writeLog.asciiData!!.contains("1D8FEA48000012"))
        assertTrue(writeLog.asciiData.contains("IST"))
        assertTrue(writeLog.asciiData.contains("\"ts\":\""))
        assertTrue(writeLog.asciiData.contains("\"tz\":\""))
        assertTrue(writeLog.asciiData.contains("ist-network"))
        assertTrue(writeLog.asciiData.contains("12344321"))

        val bindLog = vm2.logs.value.first { it.type == NfcLogType.READ_UID }
        assertTrue(bindLog.hexData!!.contains("1D 8F EA 48 00 00 12"))
        assertTrue(bindLog.asciiData!!.contains("UID=1D:8F:EA:48:00:00:12"))
    }

    @Test
    fun `clearing NFC data resets provisioned device to pending and logs CLEAR_TAG`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm1 = ProvisionerViewModel(ProvisioningRepository(context))

        // Bind & provision
        vm1.openBindDialog()
        vm1.onTagScannedForBind("1D:8F:EA:48:00:00:12", 7)
        vm1.updateBindDeviceName("会议室门牌")
        vm1.confirmBindDevice()

        val device = vm1.devices.value.first()
        vm1.openProvisionDialog(device)
        vm1.updateProvisionSsid("IST_Guest")
        vm1.updateProvisionPassword("12345678")
        vm1.startWaitingForWriteTap()
        vm1.onWriteResult(
            NfcWriteResult.Success(
                uid = device.uid,
                payload = vm1.currentWritePayload()!!,
                ndefMessageBytes = 40
            )
        )
        assertEquals(ProvisionStatus.PROVISIONED, vm1.devices.value.first().status)

        // Clear via ProvisionDialog
        vm1.openProvisionDialog(vm1.devices.value.first())
        vm1.startWaitingForClearTap()
        assertEquals(ProvisionStep.WAITING_CLEAR_TAP, vm1.provisionDialog.value.step)
        val clearedBytes = byteArrayOf(0x03, 0x00, 0xFE.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00)
        vm1.onClearResult(
            com.example.nfc.NfcClearResult.Success(
                uid = device.uid,
                clearedPageCount = 2,
                writtenBytes = clearedBytes,
                methodDescription = "已擦除 2 页用户区 EEPROM，并重置为空 NDEF (03 00 FE 00)"
            )
        )
        assertEquals(ProvisionStep.CLEAR_SUCCESS, vm1.provisionDialog.value.step)
        assertEquals(ProvisionStatus.PENDING, vm1.devices.value.first().status)
        assertNull(vm1.devices.value.first().wifiSsid)
        assertNull(vm1.devices.value.first().wifiPassword)
        vm1.closeProvisionDialog()

        // Verify persistence after restart
        val vm2 = ProvisionerViewModel(ProvisioningRepository(context))
        assertEquals(ProvisionStatus.PENDING, vm2.devices.value.first().status)
        val clearLog = vm2.logs.value.first { it.type == NfcLogType.CLEAR_TAG }
        assertTrue(clearLog.hexData!!.contains("03 00 FE 00"))
        assertTrue(clearLog.asciiData!!.contains("........"))

        // Also test clearing from TagInspector in erase mode
        vm2.setTagInspectorEraseMode(true)
        assertTrue(vm2.tagInspector.value.isEraseMode)
        vm2.onTagClearedInInspector(
            com.example.nfc.NfcClearResult.Success(
                uid = "04:AA:BB:CC:DD:EE:01",
                clearedPageCount = 4,
                writtenBytes = clearedBytes,
                methodDescription = "已擦除 4 页用户区 EEPROM"
            )
        )
        assertTrue(!vm2.tagInspector.value.isEraseMode)
        assertNotNull(vm2.tagInspector.value.lastClearMessage)
    }

    @Test
    fun `quick provision validates inputs, handles duplicate policy, persists device and logs, and supports batch next`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm1 = ProvisionerViewModel(ProvisioningRepository(context))

        // 1. Validation checks
        vm1.updateQuickProvisionName(" ")
        vm1.updateQuickProvisionSsid("")
        vm1.updateQuickProvisionPassword("1234")
        vm1.startQuickProvisionTap()

        assertNotNull(vm1.quickProvision.value.nameError)
        assertNotNull(vm1.quickProvision.value.ssidError)
        assertNotNull(vm1.quickProvision.value.passwordError)
        assertEquals(QuickProvisionStep.FORM, vm1.quickProvision.value.step)

        // 2. Valid one-shot bind & provision
        val uid1 = "1D:55:7A:D1:03:00:10"
        vm1.updateQuickProvisionName("展厅迎宾屏")
        vm1.updateQuickProvisionSsid("ist-network")
        vm1.updateQuickProvisionPassword("12344321")
        vm1.updateQuickProvisionFormat(NdefPayloadFormat.JSON)
        vm1.startQuickProvisionTap()
        assertEquals(QuickProvisionStep.WAITING_TAP, vm1.quickProvision.value.step)

        val payload1 = com.example.model.PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.JSON,
            ssid = "ist-network",
            password = "12344321",
            uid = uid1
        )
        val ndefBytes1 = android.nfc.NdefMessage(
            arrayOf(android.nfc.NdefRecord.createTextRecord("en", payload1))
        ).toByteArray()

        vm1.onQuickProvisionWriteResult(
            NfcWriteResult.Success(
                uid = uid1,
                payload = payload1,
                ndefMessageBytes = ndefBytes1.size,
                rawNdefBytes = ndefBytes1
            )
        )

        assertEquals(QuickProvisionStep.SUCCESS, vm1.quickProvision.value.step)
        assertEquals(1, vm1.devices.value.size)
        val device1 = vm1.devices.value.first()
        assertEquals("展厅迎宾屏", device1.name)
        assertEquals(uid1, device1.uid)
        assertEquals(ProvisionStatus.PROVISIONED, device1.status)
        assertEquals("ist-network", device1.wifiSsid)
        assertEquals("12344321", device1.wifiPassword)
        assertTrue(!vm1.quickProvision.value.isExistingUpdated)

        // Verify both READ_UID and WRITE_WIFI logs recorded
        assertTrue(vm1.logs.value.any { it.type == NfcLogType.READ_UID && it.uid == uid1 })
        assertTrue(vm1.logs.value.any { it.type == NfcLogType.WRITE_WIFI && it.uid == uid1 })

        // 3. Batch continue preserves Wi-Fi & clears device name
        vm1.continueNextQuickProvision()
        assertEquals(QuickProvisionStep.FORM, vm1.quickProvision.value.step)
        assertEquals("", vm1.quickProvision.value.deviceName)
        assertEquals("ist-network", vm1.quickProvision.value.ssid)
        assertEquals("12344321", vm1.quickProvision.value.password)

        // 4. Duplicate UID blocked when overwriteExisting is false
        vm1.updateQuickProvisionName("二号屏幕")
        vm1.updateQuickProvisionOverwrite(false)
        vm1.startQuickProvisionTap()
        vm1.onQuickProvisionDuplicateBlocked(uid1, "展厅迎宾屏")
        assertNotNull(vm1.quickProvision.value.writeError)
        assertEquals(QuickProvisionStep.WAITING_TAP, vm1.quickProvision.value.step)

        // 5. Overwrite existing UID succeeds when overwriteExisting is true
        vm1.backToQuickProvisionForm()
        vm1.updateQuickProvisionOverwrite(true)
        vm1.updateQuickProvisionSsid("IST_5G")
        vm1.updateQuickProvisionPassword("87654321")
        vm1.startQuickProvisionTap()
        val payload2 = com.example.model.PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.JSON,
            ssid = "IST_5G",
            password = "87654321",
            uid = uid1
        )
        vm1.onQuickProvisionWriteResult(
            NfcWriteResult.Success(
                uid = uid1,
                payload = payload2,
                ndefMessageBytes = 80
            )
        )
        assertEquals(QuickProvisionStep.SUCCESS, vm1.quickProvision.value.step)
        assertTrue(vm1.quickProvision.value.isExistingUpdated)
        assertEquals(1, vm1.devices.value.size)

        // 6. Verify cold restart persistence
        val vm2 = ProvisionerViewModel(ProvisioningRepository(context))
        assertEquals(1, vm2.devices.value.size)
        assertEquals("二号屏幕", vm2.devices.value.first().name)
        assertEquals("IST_5G", vm2.devices.value.first().wifiSsid)
        assertEquals(ProvisionStatus.PROVISIONED, vm2.devices.value.first().status)
    }

    @Test
    fun `esp qr parser defaults omitted security to SEC_2 and validates EP1 naming`() {
        val devSoftApQr = """{"ver":"v1","name":"EP1_A1B2C3","username":"wifiprov","pop":"abcd1234","transport":"softap"}"""
        val devRes = EspQrPayloadParser.parse(devSoftApQr).getOrThrow()
        assertEquals("EP1_A1B2C3", devRes.deviceName)
        assertEquals(EspTransportMode.SOFTAP, devRes.transport)
        assertEquals(EspSecurityMode.SEC_2, devRes.security)
        assertEquals("wifiprov", devRes.username)
        assertEquals("abcd1234", devRes.pop)
        assertEquals("", devRes.softApPassword)
        assertTrue(devRes.validationWarnings.isEmpty())

        val bleNoSecQr = """{"ver":"v1","name":"EP1_8812AB","pop":"abcd1234","transport":"ble"}"""
        val bleRes = EspQrPayloadParser.parse(bleNoSecQr).getOrThrow()
        assertEquals("EP1_8812AB", bleRes.deviceName)
        assertEquals(EspTransportMode.BLE, bleRes.transport)
        assertEquals(EspSecurityMode.SEC_2, bleRes.security)

        val explicitSec1Qr = """{"ver":"v1","name":"CUSTOM_AP","pop":"pop1","transport":"softap","password":"ap_pwd_123","security":1}"""
        val sec1Res = EspQrPayloadParser.parse(explicitSec1Qr).getOrThrow()
        assertEquals(EspSecurityMode.SEC_1, sec1Res.security)
        assertEquals("ap_pwd_123", sec1Res.softApPassword)
        assertTrue(sec1Res.validationWarnings.any { it.contains("EP1_") })

        assertTrue(EspQrPayloadParser.parse("{}").isFailure)
        assertTrue(EspQrPayloadParser.parse("invalid").isFailure)
    }

    @Test
    fun `wireless BLE and SoftAP provisioning flow updates state, logs, and persists device`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm1 = ProvisionerViewModel(ProvisioningRepository(context))

        // 1. Apply QR config & test Security 2 validation
        assertEquals("EP1_", vm1.wifiProvision.value.blePrefix)
        val qrCfg = EspQrPayloadParser.parse(
            """{"ver":"v1","name":"EP1_998877","pop":"ist2026","transport":"ble","security":2,"username":" "}"""
        ).getOrThrow()
        vm1.applyEspQrConfig(qrCfg)
        vm1.updateEspUsername(" ")
        assertTrue(!vm1.proceedEspToConnectStep())
        assertNotNull(vm1.wifiProvision.value.errorMessage)

        vm1.updateEspUsername("wifiprov")
        vm1.updateEspDeviceAlias("三楼会议室屏")
        assertTrue(vm1.proceedEspToConnectStep())
        assertEquals(WifiProvisionStep.SCAN_AND_CONNECT, vm1.wifiProvision.value.step)

        // 2. Discover BLE peripheral & connect
        val bleItem = EspBleDeviceItem(
            name = "EP1_998877",
            macAddress = "AA:BB:CC:DD:EE:01",
            primaryServiceUuid = "021aff51-0382-4aea-bff4-6b3f1c5adfb4",
            rssi = -48
        )
        vm1.onEspBleDeviceFound(bleItem)
        assertEquals(1, vm1.wifiProvision.value.bleDevices.size)

        vm1.setEspConnecting(bleItem.name, bleItem.macAddress)
        vm1.onEspDeviceConnected()
        assertEquals(WifiProvisionStep.WIFI_CONFIG, vm1.wifiProvision.value.step)

        // 3. Receive ESP device Wi-Fi list & validate target credentials
        vm1.onEspWifiListReceived(
            listOf(
                EspWifiApItem("IST_Office_24G", -52, 3, "WPA2", true),
                EspWifiApItem("Guest_Open", -70, 0, "开放", false)
            )
        )
        assertEquals(2, vm1.wifiProvision.value.espWifiList.size)

        vm1.updateEspTargetSsid("IST_Office_24G")
        vm1.updateEspTargetPassword("short")
        assertTrue(!vm1.prepareEspWifiProvision())
        assertNotNull(vm1.wifiProvision.value.passwordError)

        vm1.updateEspTargetPassword("ist12345678")
        assertTrue(vm1.prepareEspWifiProvision())
        assertEquals(EspProvisionPhase.HANDSHAKING_SEC2, vm1.wifiProvision.value.provisionPhase)

        vm1.onEspProvisionProgress(EspProvisionPhase.APPLYING_CONFIG)
        assertEquals(EspProvisionPhase.APPLYING_CONFIG, vm1.wifiProvision.value.provisionPhase)

        vm1.onEspProvisionSuccess()
        assertEquals(WifiProvisionStep.SUCCESS, vm1.wifiProvision.value.step)
        assertEquals(EspProvisionPhase.COMPLETED, vm1.wifiProvision.value.provisionPhase)

        // 4. Verify persistence in devices list & logs across simulated cold restart
        val vm2 = ProvisionerViewModel(ProvisioningRepository(context))
        assertEquals(1, vm2.devices.value.size)
        val restored = vm2.devices.value.first()
        assertEquals("AA:BB:CC:DD:EE:01", restored.uid)
        assertEquals("三楼会议室屏", restored.name)
        assertEquals(ProvisionStatus.PROVISIONED, restored.status)
        assertEquals("IST_Office_24G", restored.wifiSsid)
        assertEquals("ist12345678", restored.wifiPassword)

        val log = vm2.logs.value.first { it.type == NfcLogType.WRITE_WIFI }
        assertTrue(log.summary.contains("BLE"))
        assertTrue(log.summary.contains("IST_Office_24G"))
        assertNotNull(log.hexData)
        assertNotNull(log.asciiData)

        // 5. Reset flow keeps preferences and returns to SETUP
        vm1.resetEspProvisionFlow()
        assertEquals(WifiProvisionStep.SETUP, vm1.wifiProvision.value.step)
        assertEquals("IST_Office_24G", vm1.wifiProvision.value.targetSsid)
    }

    @Test
    fun `softAp prioritization puts device hotspots first and updates state on selection`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = ProvisionerViewModel(ProvisioningRepository(context))

        val scanned = listOf(
            ScannedWifiNetwork("ChinaNet-5G", -42, 5180, true, "WPA2"),
            ScannedWifiNetwork("EP1_8812AB", -65, 2412, false, "开放"),
            ScannedWifiNetwork("Office_WiFi", -48, 2437, true, "WPA2"),
            ScannedWifiNetwork("IST_Display_01", -55, 2462, true, "WPA2")
        )
        val sorted = WifiScannerHelper.prioritizeSoftApNetworks(scanned)

        assertEquals(listOf("EP1_8812AB", "IST_Display_01", "ChinaNet-5G", "Office_WiFi"), sorted.map { it.ssid })

        val suffixed = WifiScannerHelper.prioritizeSoftApNetworks(
            listOf(
                ScannedWifiNetwork("EP1_111111", -45, 2412, false, "开放"),
                ScannedWifiNetwork("EP1_A1B2C3", -65, 2412, false, "开放")
            ),
            suffixFilter = "a1b2c3"
        )
        assertEquals("EP1_A1B2C3", suffixed.first().ssid)

        vm.selectEspTransport(EspTransportMode.SOFTAP)
        val picked = sorted[0]
        vm.updateEspSoftApSsid(picked.ssid)
        if (!picked.isSecured) vm.updateEspSoftApPassword("")

        assertEquals("EP1_8812AB", vm.wifiProvision.value.softApSsid)
        assertEquals("", vm.wifiProvision.value.softApPassword)
    }

    @Test
    fun `ProvisionQrParser decodes ESP BLE, SoftAP, standard WIFI, IST JSON, and key-value QR payloads`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = ProvisionerViewModel(ProvisioningRepository(context))

        // 1. Standard WIFI: QR with escaped semicolon and backslash
        val stdWifi = ProvisionQrParser.parseWifiCredentials("""WIFI:T:WPA;S:IST\;Lab\\24G;P:pass\:word\;1;;""").getOrThrow()
        assertEquals("IST;Lab\\24G", stdWifi.ssid)
        assertEquals("pass:word;1", stdWifi.password)

        // 2. Open network WIFI: QR
        val openWifi = ProvisionQrParser.parseWifiCredentials("WIFI:T:nopass;S:Guest_AP;;").getOrThrow()
        assertEquals("Guest_AP", openWifi.ssid)
        assertEquals("", openWifi.password)

        // 3. IST JSON QR
        val istJson = ProvisionQrParser.parseAny(
            """{"ssid":"IST_Office_5G","password":"ist12345678","vendor":"IST","deviceName":"大厅屏"}"""
        ).getOrThrow() as ParsedProvisionQr.WifiCredentials
        assertEquals("IST_Office_5G", istJson.ssid)
        assertEquals("ist12345678", istJson.password)
        assertEquals("大厅屏", istJson.deviceName)

        // 4. ESP BLE QR rejected cleanly when scanning exclusively for router Wi-Fi credentials
        val bleQrText = """{"ver":"v1","name":"EP1_BLE_01","pop":"abcd1234","transport":"ble"}"""
        val bleParsed = ProvisionQrParser.parseAny(bleQrText).getOrThrow() as ParsedProvisionQr.EspProvisioning
        assertEquals(EspTransportMode.BLE, bleParsed.config.transport)
        assertEquals("EP1_BLE_01", bleParsed.config.deviceName)
        assertTrue(ProvisionQrParser.parseWifiCredentials(bleQrText).isFailure)

        // 5. ESP SoftAP QR with target Wi-Fi prefill
        val softApQr = ProvisionQrParser.parseAny(
            """{"ver":"v1","name":"EP1_AP_99","pop":"9999","transport":"softap","password":"ap123456","targetSsid":"Router24G"}"""
        ).getOrThrow() as ParsedProvisionQr.EspProvisioning
        vm.applyEspQrConfig(softApQr.config)
        assertEquals(EspTransportMode.SOFTAP, vm.wifiProvision.value.transport)
        assertEquals("EP1_AP_99", vm.wifiProvision.value.softApSsid)
        assertEquals("ap123456", vm.wifiProvision.value.softApPassword)
        assertEquals("Router24G", vm.wifiProvision.value.targetSsid)

        // 6. QuickProvision & ProvisionDialog QR import helpers
        vm.applyScannedWifiToQuickProvision(istJson.ssid, istJson.password, istJson.deviceName)
        assertEquals("IST_Office_5G", vm.quickProvision.value.ssid)
        assertEquals("ist12345678", vm.quickProvision.value.password)
        assertEquals("大厅屏", vm.quickProvision.value.deviceName)
    }

    @Test
    fun `extended CmdSetWifiConfig protobuf encodes ssid, passphrase, uid(5), vendor(6), ts(7), and tz(8) cleanly`() {
        val payloadBytes = EspNetworkConfigCodec.buildExtendedSetWifiConfigPayload(
            ssid = "IST_Lab_24G",
            passphrase = "ist_password_123",
            uid = "1D:55:7A:D1:03:00:10",
            vendor = "IST",
            ts = "20261207103000",
            tz = "Asia/Shanghai"
        )

        val decodedPayload = EspNetworkConfigCodec.decodePayload(payloadBytes)
        assertEquals(EspNetworkConfigCodec.MSG_TYPE_CMD_SET_WIFI_CONFIG, decodedPayload.msgType)
        assertNotNull(decodedPayload.cmdSetWifiConfigBytes)

        val wireFields = EspNetworkConfigCodec.decodeStringFields(decodedPayload.cmdSetWifiConfigBytes!!)
        assertEquals("IST_Lab_24G", wireFields[1])
        assertEquals("ist_password_123", wireFields[2])
        assertEquals("1D557AD1030010", wireFields[5])
        assertEquals("IST", wireFields[6])
        assertEquals("20261207103000", wireFields[7])
        assertEquals("Asia/Shanghai", wireFields[8])

        // Verify RespSetWifiConfig InternalError (5) & RespGetWifiStatus AUTH_FAILED / NETWORK_NOT_FOUND / Connected
        assertEquals(
            EspConfigStatus.InternalError,
            EspNetworkConfigCodec.parseRespSetWifiStatus(EspNetworkConfigCodec.encodeRespSetWifiStatusForTest(5))
        )
        assertEquals(
            EspWifiStaState.ConnectionFailed to EspWifiFailReason.AuthError,
            EspNetworkConfigCodec.parseWifiStatusResponse(
                EspNetworkConfigCodec.encodeRespGetWifiStatusForTest(staStateCode = 3, failReasonCode = 0)
            )
        )
        assertEquals(
            EspWifiStaState.ConnectionFailed to EspWifiFailReason.WifiNetworkNotFound,
            EspNetworkConfigCodec.parseWifiStatusResponse(
                EspNetworkConfigCodec.encodeRespGetWifiStatusForTest(staStateCode = 3, failReasonCode = 1)
            )
        )
        assertEquals(
            EspWifiStaState.Connected to EspWifiFailReason.Unknown,
            EspNetworkConfigCodec.parseWifiStatusResponse(
                EspNetworkConfigCodec.encodeRespGetWifiStatusForTest(staStateCode = 0)
            )
        )
    }

    @Test
    fun `proto-ver parser extracts ist cap UID and vendor from device and never logs Sec2 secrets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = ProvisionerViewModel(ProvisioningRepository(context))

        // Verify SoftAP + Sec2 DEV_MODE defaults
        assertEquals(EspTransportMode.SOFTAP, vm.wifiProvision.value.transport)
        assertEquals(EspSecurityMode.SEC_2, vm.wifiProvision.value.security)
        assertEquals(EspProvisionCredentialsProvider.DEV_USERNAME, vm.wifiProvision.value.username)
        assertEquals(EspProvisionCredentialsProvider.DEV_POP, vm.wifiProvision.value.pop)

        val protoJson = """{"prov":{"ver":"v1.1","sec_ver":2,"sec_patch_ver":1,"cap":["wifi_scan"]},"ist":{"cap":["1D557AD1030010","IST"]}}"""
        val protoInfo = EspProtoVerParser.parse(protoJson)
        assertEquals("v1.1", protoInfo.provVer)
        assertEquals(2, protoInfo.secVer)
        assertEquals(1, protoInfo.secPatchVer)
        assertEquals("1D557AD1030010", protoInfo.istUid)
        assertEquals("IST", protoInfo.istVendor)

        // UID and vendor are acquired directly from ESP32S31 /proto-ver upon connection (no user UID input)
        vm.proceedEspToConnectStep()
        vm.setEspConnecting("EP1_A1B2C3", "SOFTAP:EP1_A1B2C3")
        vm.onEspDeviceConnected(protoInfo)
        assertEquals("1D557AD1030010", vm.wifiProvision.value.connectedUid)
        assertEquals("IST", vm.wifiProvision.value.connectedVendor)

        vm.updateEspTargetSsid("IST_Guest")
        vm.updateEspTargetPassword("87654321")
        assertTrue(vm.prepareEspWifiProvision())
        vm.onEspProvisionSuccess()

        val log = vm.logs.value.first { it.type == NfcLogType.WRITE_WIFI }
        val payload = log.payload.orEmpty()
        val ascii = log.asciiData.orEmpty()
        assertTrue(payload.contains("UID=1D557AD1030010"))
        assertTrue(payload.contains("VENDOR=IST"))
        assertTrue(payload.contains("TZ="))
        // Checklist §6 security rule: NEVER log Sec2 username or PoP
        assertTrue(!log.summary.contains("wifiprov"))
        assertTrue(!log.summary.contains("abcd1234"))
        assertTrue(!payload.contains("wifiprov"))
        assertTrue(!payload.contains("abcd1234"))
        assertTrue(!ascii.contains("wifiprov"))
        assertTrue(!ascii.contains("abcd1234"))
    }

    @Test
    fun `EspProvisionRetryCoordinator coordinates session reuse and prov-ctrl state reset across retries`() {
        val coordinator = EspProvisionRetryCoordinator()

        // Fresh connection: needs Sec2 initSession, does NOT need prov-ctrl reset
        assertTrue(coordinator.needsSessionInit())
        assertFalse(coordinator.shouldResetWifiBeforeRetry())

        // Entering WIFI_CONFIG runs scanNetworks(), which establishes Sec2 Session internally
        coordinator.markSessionEstablished()
        assertFalse(coordinator.needsSessionInit())
        assertFalse(coordinator.shouldResetWifiBeforeRetry())

        // First provisioning attempt starts -> device enters provisioning state machine
        coordinator.markProvisionAttemptStarted()
        assertFalse(coordinator.needsSessionInit())
        assertTrue(coordinator.shouldResetWifiBeforeRetry())

        // Silent or explicit CmdCtrlWifiReset succeeds -> ready for clean retry without re-handshake
        coordinator.markWifiStateResetCompleted()
        assertFalse(coordinator.needsSessionInit())
        assertFalse(coordinator.shouldResetWifiBeforeRetry())

        // If connection/session dropped ("Session is not established"), force Sec2 re-handshake
        coordinator.markProvisionAttemptStarted()
        coordinator.markSessionResetNeeded()
        assertTrue(coordinator.needsSessionInit())
        assertTrue(coordinator.shouldResetWifiBeforeRetry())

        // Disconnecting/releasing clears all tracking flags back to initial state
        coordinator.clearAll()
        assertTrue(coordinator.needsSessionInit())
        assertFalse(coordinator.shouldResetWifiBeforeRetry())
    }

    @Test
    fun `SoftAP provisioning failure then immediate retry resets state, succeeds, and records both logs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = ProvisionerViewModel(ProvisioningRepository(context))

        val protoInfo = EspProtoVerParser.parse(
            """{"prov":{"ver":"v1.1","sec_ver":2,"sec_patch_ver":1,"cap":["wifi_scan"]},"ist":{"cap":["1D557AD1030010","IST"]}}"""
        )
        vm.selectEspTransport(EspTransportMode.SOFTAP)
        vm.updateEspSoftApSsid("EP1_A1B2C3")
        vm.updateEspDeviceAlias("大厅前台屏")
        assertTrue(vm.proceedEspToConnectStep())
        vm.setEspConnecting("EP1_A1B2C3", "SOFTAP:EP1_A1B2C3")
        vm.onEspDeviceConnected(protoInfo)
        assertEquals(WifiProvisionStep.WIFI_CONFIG, vm.wifiProvision.value.step)

        // First attempt fails (e.g., wrong password or InternalError)
        vm.updateEspTargetSsid("IST_Office_24G")
        vm.updateEspTargetPassword("wrongpass1")
        assertTrue(vm.prepareEspWifiProvision())
        vm.onEspProvisionProgress(EspProvisionPhase.SENDING_CONFIG)
        vm.onEspProvisionProgress(EspProvisionPhase.APPLYING_CONFIG)
        vm.onEspProvisionFailed("Wi-Fi 密码认证失败 (AUTH_FAILED)，请核对路由器密码后重试")

        assertFalse(vm.wifiProvision.value.isProvisioning)
        assertEquals(WifiProvisionStep.WIFI_CONFIG, vm.wifiProvision.value.step)
        assertEquals(EspProvisionPhase.IDLE, vm.wifiProvision.value.provisionPhase)
        assertNotNull(vm.wifiProvision.value.errorMessage)
        assertEquals(1, vm.logs.value.count { it.type == NfcLogType.ERROR })

        // Immediate retry without disconnecting: resets state -> sends -> applies -> verifies -> completes
        vm.updateEspTargetPassword("ist12345678")
        assertTrue(vm.prepareEspWifiProvision())
        assertNull(vm.wifiProvision.value.errorMessage)

        vm.onEspProvisionProgress(EspProvisionPhase.RESETTING_STATE)
        assertEquals(EspProvisionPhase.RESETTING_STATE, vm.wifiProvision.value.provisionPhase)

        vm.onEspProvisionProgress(EspProvisionPhase.SENDING_CONFIG)
        vm.onEspProvisionProgress(EspProvisionPhase.APPLYING_CONFIG)
        vm.onEspProvisionProgress(EspProvisionPhase.VERIFYING_STATUS)
        vm.onEspProvisionSuccess()

        assertEquals(WifiProvisionStep.SUCCESS, vm.wifiProvision.value.step)
        assertEquals(EspProvisionPhase.COMPLETED, vm.wifiProvision.value.provisionPhase)
        assertFalse(vm.wifiProvision.value.isProvisioning)
        assertNull(vm.wifiProvision.value.errorMessage)
        // SoftAP provisioning defers device binding until external network returns
        assertTrue(vm.devices.value.isEmpty())
        assertTrue(vm.wifiProvision.value.isWaitingForNetworkRestore)
        assertFalse(vm.wifiProvision.value.showSoftApBindDialog)
        assertEquals(1, vm.logs.value.count { it.type == NfcLogType.WRITE_WIFI })
        assertEquals(1, vm.logs.value.count { it.type == NfcLogType.ERROR })

        // Once phone exits SoftAP and external network is restored, Bind dialog auto-pops
        vm.onSoftApNetworkRestored("Wi-Fi（IST_Office_24G）")
        assertTrue(vm.wifiProvision.value.isNetworkRestored)
        assertTrue(vm.wifiProvision.value.showSoftApBindDialog)
        assertTrue(vm.confirmSoftApBindDevice())

        assertFalse(vm.wifiProvision.value.showSoftApBindDialog)
        assertEquals(1, vm.devices.value.size)
        assertEquals("大厅前台屏", vm.devices.value.first().name)
        assertEquals("ist12345678", vm.devices.value.first().wifiPassword)
        assertEquals(1, vm.logs.value.count { it.type == NfcLogType.READ_UID })
    }

    @Test
    fun `SoftAP blocks device binding while offline, pops bind dialog when network returns, and persists across restart`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm1 = ProvisionerViewModel(ProvisioningRepository(context))

        val protoInfo = EspProtoVerParser.parse(
            """{"prov":{"ver":"v1.1","sec_ver":2,"sec_patch_ver":1,"cap":["wifi_scan"]},"ist":{"cap":["1D557AD1030010","IST"]}}"""
        )
        vm1.selectEspTransport(EspTransportMode.SOFTAP)
        vm1.updateEspSoftApSsid("EP1_8812AB")
        assertTrue(vm1.proceedEspToConnectStep())
        vm1.setEspConnecting("EP1_8812AB", "SOFTAP:EP1_8812AB")
        vm1.onEspDeviceConnected(protoInfo)
        vm1.updateEspTargetSsid("IST_Lobby")
        vm1.updateEspTargetPassword("12345678")
        assertTrue(vm1.prepareEspWifiProvision())
        vm1.onEspProvisionSuccess()

        // 1. While still waiting or after network-restore timeout (offline), bind dialog must NOT open and confirm must fail
        assertFalse(vm1.wifiProvision.value.showSoftApBindDialog)
        assertFalse(vm1.wifiProvision.value.isNetworkRestored)
        vm1.openSoftApBindDialog()
        assertFalse(vm1.wifiProvision.value.showSoftApBindDialog)
        assertFalse(vm1.confirmSoftApBindDevice())
        assertTrue(vm1.devices.value.isEmpty())

        vm1.onSoftApNetworkRestoreTimeout()
        assertFalse(vm1.wifiProvision.value.isWaitingForNetworkRestore)
        assertTrue(vm1.wifiProvision.value.networkCheckTimedOut)
        assertFalse(vm1.wifiProvision.value.showSoftApBindDialog)

        // 2. Retry network check -> external network restored -> bind dialog pops up automatically
        vm1.retrySoftApNetworkCheck()
        assertTrue(vm1.wifiProvision.value.isWaitingForNetworkRestore)
        vm1.onSoftApNetworkRestored("移动数据网络")
        assertTrue(vm1.wifiProvision.value.isNetworkRestored)
        assertTrue(vm1.wifiProvision.value.showSoftApBindDialog)

        // 3. Dismiss & reopen manually, validate empty name, then confirm bind
        vm1.dismissSoftApBindDialog()
        assertFalse(vm1.wifiProvision.value.showSoftApBindDialog)
        vm1.openSoftApBindDialog()
        assertTrue(vm1.wifiProvision.value.showSoftApBindDialog)

        vm1.updateSoftApBindDeviceName("   ")
        assertFalse(vm1.confirmSoftApBindDevice())
        assertNotNull(vm1.wifiProvision.value.softApBindNameError)

        vm1.updateSoftApBindDeviceName("大堂电子水牌")
        assertTrue(vm1.confirmSoftApBindDevice())
        assertFalse(vm1.wifiProvision.value.showSoftApBindDialog)
        assertEquals(1, vm1.devices.value.size)

        // 4. Verify persistence across simulated app restart
        val vm2 = ProvisionerViewModel(ProvisioningRepository(context))
        assertEquals(1, vm2.devices.value.size)
        val restored = vm2.devices.value.first()
        assertEquals("大堂电子水牌", restored.name)
        assertEquals("IST_Lobby", restored.wifiSsid)
        assertEquals(ProvisionStatus.PROVISIONED, restored.status)
    }

    @Test
    fun `timezone validation blocks invalid tz in NFC and SoftAP provisioning`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = ProvisionerViewModel(ProvisioningRepository(context))

        // 1. Bind a device for ProvisionDialog testing
        vm.openBindDialog()
        vm.onTagScannedForBind("04:11:22:33:44:55:66", 7)
        vm.updateBindDeviceName("时区测试屏")
        vm.confirmBindDevice()
        val device = vm.devices.value.first()

        // ProvisionDialog rejects invalid tz values
        vm.openProvisionDialog(device)
        vm.updateProvisionSsid("IST_Test")
        vm.updateProvisionPassword("12345678")
        for (badTz in listOf("", "+08:00", "asia/shanghai")) {
            vm.updateProvisionTimeZone(badTz)
            vm.startWaitingForWriteTap()
            assertNotNull(vm.provisionDialog.value.timeZoneError)
            assertEquals(ProvisionStep.FORM, vm.provisionDialog.value.step)
        }
        vm.updateProvisionTimeZone("Asia/Shanghai")
        vm.startWaitingForWriteTap()
        assertNull(vm.provisionDialog.value.timeZoneError)
        assertEquals(ProvisionStep.WAITING_TAP, vm.provisionDialog.value.step)
        vm.closeProvisionDialog()

        // 2. QuickProvision rejects invalid tz values
        vm.updateQuickProvisionName("一键测试屏")
        vm.updateQuickProvisionSsid("IST_Test")
        vm.updateQuickProvisionPassword("12345678")
        for (badTz in listOf("", "+08:00", "asia/shanghai")) {
            vm.updateQuickProvisionTimeZone(badTz)
            vm.startQuickProvisionTap()
            assertNotNull(vm.quickProvision.value.timeZoneError)
            assertEquals(QuickProvisionStep.FORM, vm.quickProvision.value.step)
        }
        vm.updateQuickProvisionTimeZone("Asia/Shanghai")
        vm.startQuickProvisionTap()
        assertNull(vm.quickProvision.value.timeZoneError)
        assertEquals(QuickProvisionStep.WAITING_TAP, vm.quickProvision.value.step)

        // 3. SoftAP prepareEspWifiProvision rejects invalid tz values
        val protoInfo = EspProtoVerParser.parse(
            """{"prov":{"ver":"v1.1","sec_ver":2,"sec_patch_ver":1,"cap":["wifi_scan"]},"ist":{"cap":["04112233445566","IST"]}}"""
        )
        vm.selectEspTransport(EspTransportMode.SOFTAP)
        vm.updateEspSoftApSsid("EP1_TZ01")
        assertTrue(vm.proceedEspToConnectStep())
        vm.setEspConnecting("EP1_TZ01", "SOFTAP:EP1_TZ01")
        vm.onEspDeviceConnected(protoInfo)
        vm.updateEspTargetSsid("IST_Test")
        vm.updateEspTargetPassword("12345678")
        for (badTz in listOf("", "+08:00", "asia/shanghai")) {
            vm.updateEspTargetTimeZone(badTz)
            assertFalse(vm.prepareEspWifiProvision())
            assertNotNull(vm.wifiProvision.value.timeZoneError)
        }
        vm.updateEspTargetTimeZone("Asia/Shanghai")
        assertTrue(vm.prepareEspWifiProvision())
        assertNull(vm.wifiProvision.value.timeZoneError)
    }
}
