package com.example.model

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val FM11NT083C_USER_EEPROM_BYTES = 888
const val NFC_PROVISION_MAX_TLV_BYTES = 512
const val IST_VENDOR_NAME = "IST"
const val MAX_TIMEZONE_ID_UTF8_BYTES = 63
const val FALLBACK_IANA_TIMEZONE = "Asia/Shanghai"

object TimeZoneHelper {
    val commonZones: List<String> = listOf(
        "Asia/Shanghai",
        "Asia/Hong_Kong",
        "Asia/Taipei",
        "Asia/Tokyo",
        "Asia/Seoul",
        "Asia/Singapore",
        "Europe/London",
        "Europe/Paris",
        "Europe/Berlin",
        "America/New_York",
        "America/Chicago",
        "America/Los_Angeles",
        "Australia/Sydney",
        "UTC"
    )

    private val numericOffsetRegex = Regex("^[+-]?\\d+$")
    private val literalOffsetRegex = Regex("^(GMT|UTC|UT)[+-]\\d{1,2}(:?\\d{2})?$", RegexOption.IGNORE_CASE)
    private val legacyEtcExact = setOf("UTC", "Etc/UTC", "GMT", "Etc/GMT", "Universal", "Zulu", "Greenwich")

    /**
     * Exact case-sensitive IANA timezone ID set derived from platform tzdata (zones + links/aliases),
     * excluding non-IANA numeric/colon offsets and legacy SystemV entries.
     */
    val validIanaIds: Set<String> by lazy {
        val raw = TimeZone.getAvailableIDs()
        raw.filterTo(linkedSetOf()) { id ->
            id.isNotBlank() &&
                !id.contains('\u0000') &&
                id.toByteArray(Charsets.UTF_8).size <= MAX_TIMEZONE_ID_UTF8_BYTES &&
                !id.startsWith("SystemV/") &&
                !numericOffsetRegex.matches(id) &&
                !literalOffsetRegex.matches(id) &&
                (id.contains('/') || id in legacyEtcExact)
        }
    }

    val sortedIanaIds: List<String> by lazy {
        val commonSet = commonZones.toSet()
        val commonValid = commonZones.filter { it in validIanaIds }
        val others = validIanaIds.filterNot { it in commonSet }.sorted()
        commonValid + others
    }

    fun defaultTimeZoneId(): String {
        val sysId = runCatching { TimeZone.getDefault().id }.getOrDefault("")
        return if (validate(sysId) == null) sysId else FALLBACK_IANA_TIMEZONE
    }

    /**
     * Returns null if valid per EP1_31I01 V1.1 spec, or a localized error message otherwise.
     * Matching is strictly case-sensitive and preserves the exact ID (including aliases/links).
     */
    fun validate(tz: String?): String? {
        if (tz.isNullOrEmpty()) {
            return "请选择设备所在地的 IANA 时区 ID（如 Asia/Shanghai）"
        }
        if (tz.contains('\u0000')) {
            return "时区 ID 不能包含空字符 (NUL)，请重新选择"
        }
        val utf8Bytes = tz.toByteArray(Charsets.UTF_8).size
        if (utf8Bytes !in 1..MAX_TIMEZONE_ID_UTF8_BYTES) {
            return "时区 ID 长度须为 1~$MAX_TIMEZONE_ID_UTF8_BYTES 字节，请重新选择"
        }
        if (numericOffsetRegex.matches(tz) || literalOffsetRegex.matches(tz)) {
            return "不支持偏移量格式（如「$tz」），请选择完整 IANA 时区 ID（如 Asia/Shanghai）"
        }
        if (tz !in validIanaIds) {
            return "未知或大小写不匹配的 IANA 时区 ID「$tz」，请重新选择"
        }
        return null
    }

    fun isValid(tz: String?): Boolean = validate(tz) == null

    fun formatOffsetLabel(tzId: String, nowMillis: Long = System.currentTimeMillis()): String {
        if (!isValid(tzId)) return ""
        val tz = TimeZone.getTimeZone(tzId)
        val offsetMs = tz.getOffset(nowMillis)
        val totalMinutes = offsetMs / 60_000
        val sign = if (totalMinutes >= 0) "+" else "-"
        val absMin = kotlin.math.abs(totalMinutes)
        val hours = absMin / 60
        val mins = absMin % 60
        return "UTC%s%02d:%02d".format(sign, hours, mins)
    }
}

enum class AppTab(val label: String) {
    DEVICES("设备列表"),
    QUICK_PROVISION("一键配网"),
    WIFI_PROVISION("WiFi配网"),
    READ_TAG("读卡调试"),
    LOGS("读写日志"),
    GUIDE("调试说明")
}

enum class ProvisionStatus(val label: String) {
    PENDING("待配网"),
    PROVISIONED("已配网")
}

enum class DeviceStatusFilter(val label: String) {
    ALL("全部"),
    PENDING("待配网"),
    PROVISIONED("已配网")
}

enum class NdefPayloadFormat(
    val id: String,
    val label: String,
    val description: String
) {
    JSON("JSON", "JSON 格式", "{\"ssid\":\"...\",\"password\":\"...\",\"uid\":\"04E28A...\",\"vendor\":\"IST\",\"ts\":\"yyyyMMddHHmmss\",\"tz\":\"Asia/Shanghai\"}"),
    KEY_VALUE("KEY_VALUE", "键值对", "SSID=...;PWD=...;VENDOR=IST;TS=...;TZ=Asia/Shanghai"),
    WIFI_URI("WIFI_URI", "WIFI URI", "WIFI:T:WPA;S:...;P:...;V:IST;;");

    companion object {
        fun fromId(id: String?): NdefPayloadFormat =
            entries.firstOrNull { it.id == id } ?: JSON
    }
}

enum class NfcLogType(val label: String) {
    READ_UID("读取 UID"),
    READ_TAG("读卡调试"),
    WRITE_WIFI("写入 Wi-Fi"),
    CLEAR_TAG("清空数据"),
    ERROR("读写异常")
}

enum class NfcAvailability {
    NOT_SUPPORTED,
    DISABLED,
    ENABLED
}

data class BoundDevice(
    val id: String,
    val uid: String,
    val name: String,
    val boundAt: Long,
    val status: ProvisionStatus,
    val wifiSsid: String? = null,
    val wifiPassword: String? = null,
    val provisionedAt: Long? = null
)

data class NfcLogEntry(
    val id: String,
    val timestamp: Long,
    val type: NfcLogType,
    val uid: String?,
    val deviceName: String?,
    val summary: String,
    val payload: String? = null,
    val byteCount: Int? = null,
    val isSuccess: Boolean,
    val hexData: String? = null,
    val asciiData: String? = null
)

data class NdefFootprint(
    val payloadUtf8Bytes: Int,
    val ndefMessageBytes: Int,
    val eepromUsedBytes: Int,
    val eepromTotalBytes: Int = FM11NT083C_USER_EEPROM_BYTES
) {
    val isWithinCapacity: Boolean
        get() = eepromUsedBytes <= eepromTotalBytes

    val usageFraction: Float
        get() = (eepromUsedBytes.toFloat() / eepromTotalBytes.toFloat()).coerceIn(0f, 1f)
}

object PayloadBuilder {
    fun buildPayload(
        format: NdefPayloadFormat,
        ssid: String,
        password: String,
        uid: String,
        vendor: String = IST_VENDOR_NAME,
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: String = TimeZoneHelper.defaultTimeZoneId()
    ): String {
        val ts = TimeFormatter.formatCompactTimestamp(timestampMillis)
        val normalizedUid = uid.replace(":", "").uppercase(Locale.US)
        return when (format) {
            NdefPayloadFormat.JSON -> {
                "{\"ssid\":\"${escapeJson(ssid)}\",\"password\":\"${escapeJson(password)}\",\"uid\":\"${escapeJson(normalizedUid)}\",\"vendor\":\"${escapeJson(vendor)}\",\"ts\":\"${escapeJson(ts)}\",\"tz\":\"${escapeJson(timeZone)}\"}"
            }
            NdefPayloadFormat.KEY_VALUE -> {
                "SSID=$ssid;PWD=$password;VENDOR=$vendor;TS=$ts;TZ=$timeZone"
            }
            NdefPayloadFormat.WIFI_URI -> {
                val authType = if (password.isEmpty()) "nopass" else "WPA"
                "WIFI:T:$authType;S:${escapeWifiUri(ssid)};P:${escapeWifiUri(password)};V:${escapeWifiUri(vendor)};;"
            }
        }
    }

    fun calculateFootprint(payload: String): NdefFootprint {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8).size
        // NdefRecord.createTextRecord("en", payload):
        // Payload = 1 byte status (0x02) + 2 bytes language ("en") + payloadBytes
        val textRecordPayloadSize = 3 + payloadBytes
        // NDEF Record header: SR=1 (4 bytes) if <= 255 else Normal (7 bytes)
        val recordHeaderSize = if (textRecordPayloadSize <= 255) 4 else 7
        val ndefMessageBytes = recordHeaderSize + textRecordPayloadSize
        // Type 2 Tag NDEF TLV: Tag (0x03) + Length (1 byte if <255, else 3 bytes) + message + Terminator (0xFE)
        val tlvLengthBytes = if (ndefMessageBytes < 255) 1 else 3
        val eepromUsedBytes = 1 + tlvLengthBytes + ndefMessageBytes + 1
        return NdefFootprint(
            payloadUtf8Bytes = payloadBytes,
            ndefMessageBytes = ndefMessageBytes,
            eepromUsedBytes = eepromUsedBytes
        )
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun escapeWifiUri(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\', ';', ',', ':', '"' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

object TimeFormatter {
    fun formatDateTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    fun formatShortDateTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    fun formatCompactTimestamp(timestamp: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }
}

data class BindDialogState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = true,
    val scannedUid: String? = null,
    val uidByteCount: Int = 0,
    val duplicateDeviceName: String? = null,
    val deviceNameInput: String = "",
    val nameError: String? = null,
    val scanError: String? = null
)

enum class ProvisionStep {
    FORM,
    WAITING_TAP,
    SUCCESS,
    WAITING_CLEAR_TAP,
    CLEAR_SUCCESS
}

data class ProvisionDialogState(
    val device: BoundDevice? = null,
    val step: ProvisionStep = ProvisionStep.FORM,
    val ssid: String = "",
    val password: String = "",
    val timeZone: String = TimeZoneHelper.defaultTimeZoneId(),
    val format: NdefPayloadFormat = NdefPayloadFormat.JSON,
    val ssidError: String? = null,
    val passwordError: String? = null,
    val timeZoneError: String? = null,
    val writeError: String? = null,
    val writtenPayload: String = "",
    val writtenByteCount: Int = 0,
    val clearedPageCount: Int = 0,
    val clearMethodSummary: String = ""
) {
    val isOpen: Boolean get() = device != null
}

enum class QuickProvisionStep {
    FORM,
    WAITING_TAP,
    SUCCESS
}

data class QuickProvisionState(
    val deviceName: String = "",
    val ssid: String = "",
    val password: String = "",
    val timeZone: String = TimeZoneHelper.defaultTimeZoneId(),
    val format: NdefPayloadFormat = NdefPayloadFormat.JSON,
    val overwriteExisting: Boolean = false,
    val step: QuickProvisionStep = QuickProvisionStep.FORM,
    val nameError: String? = null,
    val ssidError: String? = null,
    val passwordError: String? = null,
    val timeZoneError: String? = null,
    val writeError: String? = null,
    val lastBoundDevice: BoundDevice? = null,
    val writtenPayload: String = "",
    val writtenByteCount: Int = 0,
    val isExistingUpdated: Boolean = false
)

data class ScannedWifiNetwork(
    val ssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    val isSecured: Boolean,
    val securityLabel: String
) {
    val bandLabel: String
        get() = when {
            frequencyMhz >= 5925 -> "6 GHz"
            frequencyMhz >= 4900 -> "5 GHz"
            else -> "2.4 GHz"
        }

    val signalLevel: Int
        get() = when {
            rssi >= -55 -> 4
            rssi >= -67 -> 3
            rssi >= -78 -> 2
            else -> 1
        }
}

enum class WifiScanStatus {
    IDLE,
    PERMISSION_REQUIRED,
    WIFI_DISABLED,
    LOCATION_DISABLED,
    SCANNING,
    READY
}

data class WifiScanState(
    val status: WifiScanStatus = WifiScanStatus.IDLE,
    val networks: List<ScannedWifiNetwork> = emptyList(),
    val isThrottled: Boolean = false,
    val errorMessage: String? = null
)

data class ParsedNdefRecord(
    val index: Int,
    val tnfLabel: String,
    val typeLabel: String,
    val languageCode: String?,
    val decodedText: String,
    val payloadHex: String,
    val payloadAscii: String,
    val payloadBytes: Int
)

data class RawPageEntry(
    val pageIndex: Int,
    val dataHex: String,
    val asciiPreview: String,
    val note: String
)

data class TagInspectResult(
    val readAt: Long,
    val uid: String,
    val uidRawHex: String,
    val uidByteCount: Int,
    val techList: List<String>,
    val atqaHex: String?,
    val sakHex: String?,
    val isNdefFormatted: Boolean,
    val isNdefFormatable: Boolean,
    val ndefType: String?,
    val isWritable: Boolean?,
    val canMakeReadOnly: Boolean?,
    val ndefMaxBytes: Int?,
    val ndefUsedBytes: Int,
    val records: List<ParsedNdefRecord>,
    val rawPages: List<RawPageEntry>,
    val rawEepromAscii: String = "",
    val userAreaAscii: String = "",
    val note: String? = null
)

data class TagInspectorState(
    val isListening: Boolean = true,
    val isEraseMode: Boolean = false,
    val lastResult: TagInspectResult? = null,
    val lastClearMessage: String? = null,
    val lastError: String? = null
)

// --- Espressif Wi-Fi / BLE Provisioning Models (Reference: espressif/esp-idf-provisioning-android) ---

enum class EspTransportMode(val label: String, val shortLabel: String) {
    BLE("BLE 蓝牙配网", "BLE"),
    SOFTAP("SoftAP 热点配网", "SoftAP")
}

enum class EspSecurityMode(val label: String, val description: String) {
    SEC_0("Security 0", "无加密通道（调试用途）"),
    SEC_1("Security 1", "Curve25519 + AES-CTR + PoP 校验"),
    SEC_2("Security 2", "SRP6a + AES-256-GCM + 用户名/PoP 校验（当前固件默认）")
}

enum class WifiProvisionStep {
    SETUP,
    SCAN_AND_CONNECT,
    WIFI_CONFIG,
    SUCCESS
}

enum class EspProvisionPhase(val label: String, val progressFraction: Float) {
    IDLE("待下发", 0f),
    CONNECTING_SOFTAP("正在连接设备热点并绑定进程网络...", 0.16f),
    READING_PROTO_VER("正在读取设备 /proto-ver 版本与 IST 身份信息...", 0.30f),
    RESETTING_STATE("正在重置设备配网状态（清理上次失败状态）...", 0.38f),
    HANDSHAKING_SEC2("正在执行 Sec2 (SRP6a + AES-256-GCM) 安全握手...", 0.48f),
    SENDING_CONFIG("正在下发 Wi-Fi 凭证与 UID/Vendor/TS/TZ 校验字段...", 0.66f),
    APPLYING_CONFIG("设备已通过身份校验，正在应用配置并连接路由器...", 0.80f),
    VERIFYING_STATUS("正在轮询设备入网状态（屏幕稍后自动刷新）...", 0.90f),
    RESTORING_NETWORK("配网已确认成功，正在断开热点并恢复手机网络...", 0.96f),
    COMPLETED("配网成功", 1f)
}

object EspProvisionCredentialsProvider {
    const val DEV_USERNAME = "wifiprov"
    const val DEV_POP = "abcd1234"
    const val DEV_DEFAULT_UID = "1D557AD1030010"

    /**
     * Single entry point for Sec2 / Sec1 device credentials.
     * In DEV_MODE, empty credentials fall back to fixed聯调 defaults (wifiprov / abcd1234).
     * In production (per-device QR), scanned credentials override dev defaults directly.
     */
    fun resolveCredentials(
        securityMode: EspSecurityMode,
        inputUsername: String,
        inputPop: String
    ): Pair<String, String> {
        return when (securityMode) {
            EspSecurityMode.SEC_0 -> "" to ""
            EspSecurityMode.SEC_1 -> "" to inputPop.ifBlank { DEV_POP }
            EspSecurityMode.SEC_2 -> {
                val user = inputUsername.trim().ifEmpty { DEV_USERNAME }
                val pop = inputPop.ifEmpty { DEV_POP }
                user to pop
            }
        }
    }

    fun normalizeUid(rawUid: String?): String {
        return rawUid.orEmpty()
            .trim()
            .replace(":", "")
            .replace("-", "")
            .uppercase()
    }
}

data class EspProtoVerInfo(
    val rawJson: String = "",
    val provVer: String = "",
    val secVer: Int? = null,
    val secPatchVer: Int? = null,
    val capabilities: List<String> = emptyList(),
    val istUid: String = "",
    val istVendor: String = ""
)

object EspProtoVerParser {
    fun parse(rawJson: String?): EspProtoVerInfo {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
            return EspProtoVerInfo(rawJson = trimmed)
        }
        return runCatching {
            val root = JSONObject(trimmed)
            val provObj = root.optJSONObject("prov")
            val provVer = provObj?.optString("ver", "").orEmpty().trim()
            val secVer = if (provObj != null && provObj.has("sec_ver")) provObj.optInt("sec_ver") else null
            val secPatchVer = if (provObj != null && provObj.has("sec_patch_ver")) provObj.optInt("sec_patch_ver") else null
            val capList = buildList {
                val capArray = provObj?.optJSONArray("cap")
                if (capArray != null) {
                    for (i in 0 until capArray.length()) {
                        val item = capArray.optString(i, "").trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }

            val istObj = root.optJSONObject("ist")
            val istCapArray = istObj?.optJSONArray("cap")
            val istUidRaw = istCapArray?.optString(0, "").orEmpty()
                .ifBlank { istObj?.optString("uid", "").orEmpty() }
            val istVendorRaw = istCapArray?.optString(1, "").orEmpty().trim()
                .ifBlank { istObj?.optString("vendor", "").orEmpty().trim() }

            EspProtoVerInfo(
                rawJson = trimmed,
                provVer = provVer,
                secVer = secVer,
                secPatchVer = secPatchVer,
                capabilities = capList,
                istUid = EspProvisionCredentialsProvider.normalizeUid(istUidRaw),
                istVendor = istVendorRaw
            )
        }.getOrElse {
            EspProtoVerInfo(rawJson = trimmed)
        }
    }
}

data class EspBleDeviceItem(
    val name: String,
    val macAddress: String,
    val primaryServiceUuid: String,
    val rssi: Int? = null
)

data class EspWifiApItem(
    val ssid: String,
    val rssi: Int,
    val securityCode: Int,
    val securityLabel: String,
    val isSecured: Boolean
)

data class EspQrConfig(
    val deviceName: String,
    val pop: String,
    val transport: EspTransportMode,
    val softApPassword: String = "",
    val security: EspSecurityMode? = null,
    val username: String = "",
    val deviceAlias: String = "",
    val targetSsid: String = "",
    val targetPassword: String = "",
    val uid: String = "",
    val vendor: String = "",
    val validationWarnings: List<String> = emptyList()
)

sealed interface ParsedProvisionQr {
    data class EspProvisioning(val config: EspQrConfig) : ParsedProvisionQr
    data class WifiCredentials(
        val ssid: String,
        val password: String,
        val authType: String = "WPA",
        val vendor: String? = null,
        val deviceName: String? = null
    ) : ParsedProvisionQr
}

object EspQrPayloadParser {
    val STANDARD_PROV_SSID_REGEX = Regex("^EP1_[0-9A-F]{6}$")

    fun isStandardProvName(name: String): Boolean {
        return STANDARD_PROV_SSID_REGEX.matches(name.trim())
    }

    fun parse(rawJson: String): Result<EspQrConfig> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入 ESP 配网二维码内容"))
        }
        return runCatching {
            val obj = JSONObject(trimmed)
            val name = listOf("name", "deviceName", "ble_name")
                .firstNotNullOfOrNull { key -> obj.optString(key, "").trim().takeIf { it.isNotEmpty() } }
                ?: throw IllegalArgumentException("二维码 JSON 缺少设备名称字段 name")

            val transportRaw = obj.optString("transport", "softap").trim().lowercase()
            val transport = when (transportRaw) {
                "ble", "bluetooth" -> EspTransportMode.BLE
                "softap", "wifi", "ap" -> EspTransportMode.SOFTAP
                else -> EspTransportMode.SOFTAP
            }
            val pop = obj.optString("pop", "")
            val softApPassword = obj.optString("password", "")
            val username = obj.optString("username", "")
            val alias = obj.optString("alias", "").trim().ifEmpty {
                obj.optString("deviceAlias", "").trim()
            }
            val targetSsid = obj.optString("targetSsid", "").trim().ifEmpty {
                obj.optString("ssid", "").trim()
            }
            val targetPassword = obj.optString("targetPassword", "").ifEmpty {
                obj.optString("wifiPassword", "")
            }
            val uid = EspProvisionCredentialsProvider.normalizeUid(obj.optString("uid", ""))
            val vendor = obj.optString("vendor", "").trim()

            // Per official Android SDK & firmware spec (§1 / §2.1): missing `security` defaults to SECURITY_2
            val security = if (obj.has("security")) {
                val rawSec = obj.opt("security")?.toString()?.trim()?.lowercase()
                when (rawSec) {
                    "0", "sec0", "sec_0" -> EspSecurityMode.SEC_0
                    "1", "sec1", "sec_1" -> EspSecurityMode.SEC_1
                    else -> EspSecurityMode.SEC_2
                }
            } else {
                EspSecurityMode.SEC_2
            }

            val warnings = buildList {
                if (transportRaw != "softap" && transportRaw != "ble") {
                    add("transport 字段「$transportRaw」非标准值，已按 ${transport.shortLabel} 处理")
                }
                if (!isStandardProvName(name)) {
                    add("设备名称「$name」不符合标准命名格式 ^EP1_[0-9A-F]{6}$")
                }
                if (security == EspSecurityMode.SEC_2 && username.isBlank()) {
                    add("二维码未提供 Sec2 username，将回退默认联调凭据「${EspProvisionCredentialsProvider.DEV_USERNAME}」")
                }
                if (security != EspSecurityMode.SEC_0 && pop.isBlank()) {
                    add("二维码未提供 PoP 校验码，将回退默认联调凭据")
                }
            }

            EspQrConfig(
                deviceName = name,
                pop = pop,
                transport = transport,
                softApPassword = softApPassword,
                security = security,
                username = username,
                deviceAlias = alias,
                targetSsid = targetSsid,
                targetPassword = targetPassword,
                uid = uid,
                vendor = vendor,
                validationWarnings = warnings
            )
        }
    }
}

object ProvisionQrParser {
    fun parseAny(rawText: String): Result<ParsedProvisionQr> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("二维码内容为空"))
        }

        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            return parseStandardWifiQr(trimmed)
        }

        if (trimmed.startsWith("{")) {
            return runCatching {
                val obj = JSONObject(trimmed)
                val hasEspName = obj.optString("name", "").trim().isNotEmpty() ||
                    obj.optString("ble_name", "").trim().isNotEmpty()
                val hasEspSignal = obj.has("transport") ||
                    obj.has("pop") ||
                    obj.has("ver") ||
                    obj.has("security") ||
                    hasEspName
                val ssid = obj.optString("ssid", "").trim()

                if (hasEspName || (hasEspSignal && ssid.isEmpty())) {
                    ParsedProvisionQr.EspProvisioning(EspQrPayloadParser.parse(trimmed).getOrThrow())
                } else if (ssid.isNotEmpty()) {
                    val password = obj.optString("password", "").ifEmpty {
                        obj.optString("pwd", "").ifEmpty {
                            obj.optString("pass", "").ifEmpty {
                                obj.optString("wifiPassword", "")
                            }
                        }
                    }
                    val vendor = obj.optString("vendor", "").trim().ifEmpty { null }
                    val deviceName = obj.optString("deviceName", "").trim().ifEmpty {
                        obj.optString("alias", "").trim().ifEmpty { null }
                    }
                    ParsedProvisionQr.WifiCredentials(
                        ssid = ssid,
                        password = password,
                        authType = if (password.isEmpty()) "nopass" else "WPA",
                        vendor = vendor,
                        deviceName = deviceName
                    )
                } else {
                    throw IllegalArgumentException("JSON 中未包含可识别的 name 或 ssid 配网字段")
                }
            }
        }

        if (trimmed.contains("SSID=", ignoreCase = true)) {
            return parseKeyValueWifi(trimmed)
        }

        return Result.failure(
            IllegalArgumentException("未识别的二维码格式（支持 ESP-IDF JSON、WIFI: 标准码及 SSID 键值码）")
        )
    }

    fun parseWifiCredentials(rawText: String): Result<ParsedProvisionQr.WifiCredentials> {
        return parseAny(rawText).mapCatching { parsed ->
            when (parsed) {
                is ParsedProvisionQr.WifiCredentials -> parsed
                is ParsedProvisionQr.EspProvisioning -> {
                    if (parsed.config.targetSsid.isNotEmpty()) {
                        ParsedProvisionQr.WifiCredentials(
                            ssid = parsed.config.targetSsid,
                            password = parsed.config.targetPassword,
                            deviceName = parsed.config.deviceAlias.ifBlank { parsed.config.deviceName }
                        )
                    } else if (parsed.config.transport == EspTransportMode.SOFTAP) {
                        ParsedProvisionQr.WifiCredentials(
                            ssid = parsed.config.deviceName,
                            password = parsed.config.softApPassword,
                            deviceName = parsed.config.deviceAlias.ifBlank { parsed.config.deviceName }
                        )
                    } else {
                        throw IllegalArgumentException(
                            "该二维码为 ESP 蓝牙设备码「${parsed.config.deviceName}」，不含目标路由器 Wi-Fi 信息"
                        )
                    }
                }
            }
        }
    }

    private fun parseStandardWifiQr(raw: String): Result<ParsedProvisionQr.WifiCredentials> = runCatching {
        val body = raw.substring(5) // strip "WIFI:"
        val tokens = splitEscaped(body, ';')
        var ssid = ""
        var password = ""
        var authType = "WPA"
        var vendor: String? = null

        for (token in tokens) {
            if (token.isEmpty()) continue
            val colonIdx = token.indexOf(':')
            if (colonIdx <= 0) continue
            val key = token.substring(0, colonIdx).trim().uppercase()
            val rawVal = token.substring(colonIdx + 1)
            val value = unescapeWifiQrValue(rawVal)
            when (key) {
                "S" -> ssid = value
                "P" -> password = value
                "T" -> authType = value.ifBlank { "WPA" }
                "V" -> vendor = value.ifBlank { null }
            }
        }

        if (ssid.isBlank()) {
            throw IllegalArgumentException("WIFI 二维码缺少网络名称 S 字段")
        }
        val normalizedPwd = if (authType.equals("nopass", ignoreCase = true)) "" else password
        ParsedProvisionQr.WifiCredentials(
            ssid = ssid,
            password = normalizedPwd,
            authType = authType,
            vendor = vendor
        )
    }

    private fun parseKeyValueWifi(raw: String): Result<ParsedProvisionQr.WifiCredentials> = runCatching {
        val parts = raw.split(';', '\n')
        var ssid = ""
        var password = ""
        var vendor: String? = null
        var deviceName: String? = null

        for (part in parts) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx).trim().uppercase()
            val value = part.substring(idx + 1).trim()
            when (key) {
                "SSID", "S" -> ssid = value
                "PWD", "PASS", "PASSWORD", "P" -> password = value
                "VENDOR", "V" -> vendor = value.ifEmpty { null }
                "NAME", "DEVICE", "DEVICENAME" -> deviceName = value.ifEmpty { null }
            }
        }
        if (ssid.isBlank()) {
            throw IllegalArgumentException("键值二维码缺少 SSID= 字段")
        }
        ParsedProvisionQr.WifiCredentials(
            ssid = ssid,
            password = password,
            authType = if (password.isEmpty()) "nopass" else "WPA",
            vendor = vendor,
            deviceName = deviceName
        )
    }

    private fun splitEscaped(input: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var escaping = false
        for (ch in input) {
            if (escaping) {
                current.append('\\').append(ch)
                escaping = false
            } else if (ch == '\\') {
                escaping = true
            } else if (ch == delimiter) {
                out.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (escaping) current.append('\\')
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    private fun unescapeWifiQrValue(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                sb.append(value[i + 1])
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}

data class WifiProvisionState(
    val transport: EspTransportMode = EspTransportMode.SOFTAP,
    val security: EspSecurityMode = EspSecurityMode.SEC_2,
    val deviceAlias: String = "",
    val blePrefix: String = "EP1_",
    val softApSsid: String = "",
    val softApPassword: String = "",
    val softApSuffixFilter: String = "",
    val username: String = EspProvisionCredentialsProvider.DEV_USERNAME,
    val pop: String = EspProvisionCredentialsProvider.DEV_POP,
    val qrWarnings: List<String> = emptyList(),
    val step: WifiProvisionStep = WifiProvisionStep.SETUP,
    val isScanningBle: Boolean = false,
    val bleDevices: List<EspBleDeviceItem> = emptyList(),
    val isConnecting: Boolean = false,
    val connectingStageMessage: String = "",
    val connectedDeviceName: String = "",
    val connectedDeviceId: String = "",
    val connectedUid: String = "",
    val connectedVendor: String = IST_VENDOR_NAME,
    val protoVerInfo: EspProtoVerInfo? = null,
    val isScanningDeviceWifi: Boolean = false,
    val espWifiList: List<EspWifiApItem> = emptyList(),
    val targetSsid: String = "",
    val targetPassword: String = "",
    val targetTimeZone: String = TimeZoneHelper.defaultTimeZoneId(),
    val ssidError: String? = null,
    val passwordError: String? = null,
    val timeZoneError: String? = null,
    val isProvisioning: Boolean = false,
    val provisionPhase: EspProvisionPhase = EspProvisionPhase.IDLE,
    val errorMessage: String? = null,
    val savedDevice: BoundDevice? = null,
    val pendingBindAfterSoftAp: Boolean = false,
    val isWaitingForNetworkRestore: Boolean = false,
    val isNetworkRestored: Boolean = false,
    val networkCheckTimedOut: Boolean = false,
    val restoredNetworkSummary: String = "",
    val showSoftApBindDialog: Boolean = false,
    val softApBindDeviceName: String = "",
    val softApBindNameError: String? = null,
    val softApBindDuplicateDeviceName: String? = null
)
