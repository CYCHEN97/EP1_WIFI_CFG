package com.example

import com.example.model.FM11NT083C_USER_EEPROM_BYTES
import com.example.model.NFC_PROVISION_MAX_TLV_BYTES
import com.example.model.NdefPayloadFormat
import com.example.model.PayloadBuilder
import com.example.model.ScannedWifiNetwork
import com.example.model.TimeZoneHelper
import com.example.nfc.NfcHelper
import com.example.wifi.WifiScannerHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvisioningUnitTest {

    @Test
    fun `formatUid formats 7-byte FM11NT083C UID to uppercase colon-separated hex`() {
        val raw = byteArrayOf(
            0x04,
            0xE2.toByte(),
            0x8A.toByte(),
            0x19,
            0x4C,
            0x72,
            0x01
        )
        assertEquals("04:E2:8A:19:4C:72:01", NfcHelper.formatUid(raw))
    }

    @Test
    fun `buildPayload formats JSON, KEY_VALUE, and WIFI_URI accurately`() {
        val uid = "1D:55:7A:D1:03:00:10"
        val sampleMillis = 1795345046000L
        val expectedTs = com.example.model.TimeFormatter.formatCompactTimestamp(sampleMillis)
        assertEquals(14, expectedTs.length)
        assertTrue(expectedTs.all { it.isDigit() })

        val json = PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.JSON,
            ssid = "123",
            password = "1234567890",
            uid = uid,
            timestampMillis = sampleMillis,
            timeZone = "Asia/Shanghai"
        )
        assertEquals(
            "{\"ssid\":\"123\",\"password\":\"1234567890\",\"uid\":\"1D557AD1030010\",\"vendor\":\"IST\",\"ts\":\"$expectedTs\",\"tz\":\"Asia/Shanghai\"}",
            json
        )

        val kv = PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.KEY_VALUE,
            ssid = "IST_Display",
            password = "pass12345",
            uid = uid,
            timestampMillis = sampleMillis,
            timeZone = "Asia/Shanghai"
        )
        assertEquals("SSID=IST_Display;PWD=pass12345;VENDOR=IST;TS=$expectedTs;TZ=Asia/Shanghai", kv)

        val uri = PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.WIFI_URI,
            ssid = "IST_Display",
            password = "pass12345",
            uid = uid,
            timestampMillis = sampleMillis,
            timeZone = "Asia/Shanghai"
        )
        assertEquals("WIFI:T:WPA;S:IST_Display;P:pass12345;V:IST;;", uri)

        val openUri = PayloadBuilder.buildPayload(
            format = NdefPayloadFormat.WIFI_URI,
            ssid = "IST_Guest",
            password = "",
            uid = uid,
            timestampMillis = sampleMillis,
            timeZone = "Asia/Shanghai"
        )
        assertEquals("WIFI:T:nopass;S:IST_Guest;P:;V:IST;;", openUri)
    }

    @Test
    fun `TimeZoneHelper validates IANA IDs strictly and rejects invalid formats`() {
        assertEquals(512, NFC_PROVISION_MAX_TLV_BYTES)
        assertTrue(TimeZoneHelper.isValid(TimeZoneHelper.defaultTimeZoneId()))

        // Valid IANA IDs and aliases
        assertTrue(TimeZoneHelper.isValid("Asia/Shanghai"))
        assertTrue(TimeZoneHelper.isValid("Asia/Chongqing"))
        assertTrue(TimeZoneHelper.isValid("America/New_York"))
        assertTrue(TimeZoneHelper.isValid("UTC"))

        // Invalid formats must be rejected
        assertFalse(TimeZoneHelper.isValid(""))
        assertFalse(TimeZoneHelper.isValid("   "))
        assertFalse(TimeZoneHelper.isValid("480"))
        assertFalse(TimeZoneHelper.isValid("+08:00"))
        assertFalse(TimeZoneHelper.isValid("GMT+08:00"))
        assertFalse(TimeZoneHelper.isValid("asia/shanghai"))
        assertFalse(TimeZoneHelper.isValid("Unknown/City"))
        assertFalse(TimeZoneHelper.isValid("Asia/Shanghai\u0000"))
        assertFalse(TimeZoneHelper.isValid("A".repeat(64)))
    }

    @Test
    fun `calculateFootprint validates FM11NT083C 888 byte limit`() {
        val small = PayloadBuilder.calculateFootprint("SSID=IST;PWD=12345678")
        assertTrue(small.isWithinCapacity)
        assertTrue(small.eepromUsedBytes < FM11NT083C_USER_EEPROM_BYTES)

        val oversizedPayload = "A".repeat(900)
        val oversized = PayloadBuilder.calculateFootprint(oversizedPayload)
        assertFalse(oversized.isWithinCapacity)
    }

    @Test
    fun `deduplicateAndSort keeps strongest AP per SSID and sorts by RSSI descending`() {
        val entries = listOf(
            ScannedWifiNetwork("IST_Office", -75, 2437, true, "WPA2"),
            ScannedWifiNetwork("IST_Guest", -60, 5180, false, "开放"),
            ScannedWifiNetwork("IST_Office", -48, 2412, true, "WPA2"),
            ScannedWifiNetwork("IST_Lab", -52, 2462, true, "WPA3")
        )
        val sorted = WifiScannerHelper.deduplicateAndSort(entries)
        assertEquals(3, sorted.size)
        assertEquals("IST_Office", sorted[0].ssid)
        assertEquals(-48, sorted[0].rssi)
        assertEquals("2.4 GHz", sorted[0].bandLabel)
        assertEquals("IST_Lab", sorted[1].ssid)
        assertEquals("IST_Guest", sorted[2].ssid)
        assertEquals("5 GHz", sorted[2].bandLabel)
    }

    @Test
    fun `parseSecurity identifies WPA3, WPA2, WPA, WEP, and open networks`() {
        assertEquals(true to "WPA3", WifiScannerHelper.parseSecurity("[WPA2-PSK-CCMP][RSN-SAE-CCMP][ESS]"))
        assertEquals(true to "WPA2", WifiScannerHelper.parseSecurity("[WPA2-PSK-CCMP][ESS]"))
        assertEquals(true to "WPA", WifiScannerHelper.parseSecurity("[WPA-PSK-TKIP][ESS]"))
        assertEquals(true to "WEP", WifiScannerHelper.parseSecurity("[WEP][ESS]"))
        assertEquals(false to "开放", WifiScannerHelper.parseSecurity("[ESS]"))
    }

    @Test
    fun `decodeTextRecordPayload decodes UTF-8 NDEF Text record with language code`() {
        val text = "{\"ssid\":\"IST_Demo\",\"password\":\"12345678\",\"uid\":\"04:E2:8A:19:4C:72:01\"}"
        val langBytes = "en".toByteArray(Charsets.US_ASCII)
        val textBytes = text.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + langBytes.size + textBytes.size)
        payload[0] = langBytes.size.toByte()
        System.arraycopy(langBytes, 0, payload, 1, langBytes.size)
        System.arraycopy(textBytes, 0, payload, 1 + langBytes.size, textBytes.size)

        val (lang, decoded) = NfcHelper.decodeTextRecordPayload(payload)
        assertEquals("en", lang)
        assertEquals(text, decoded)
    }

    @Test
    fun `formatAsciiPreview masks non-printable bytes with dots`() {
        val sample = byteArrayOf(0x03, 0x10, 'I'.code.toByte(), 'S'.code.toByte(), 'T'.code.toByte(), 0xFE.toByte())
        assertEquals("..IST.", NfcHelper.formatAsciiPreview(sample))
    }

    @Test
    fun `formatAsciiPreview extracts readable continuous ASCII from NDEF TLV sequence`() {
        val text = "{\"ssid\":\"IST\"}"
        val header = byteArrayOf(0x03, 0x14, 0xD1.toByte(), 0x01, 0x10, 0x54, 0x02, 'e'.code.toByte(), 'n'.code.toByte())
        val terminator = byteArrayOf(0xFE.toByte(), 0x00, 0x00)
        val fullTlv = header + text.toByteArray(Charsets.UTF_8) + terminator
        assertEquals(".....T.en{\"ssid\":\"IST\"}...", NfcHelper.formatAsciiPreview(fullTlv))
    }

    @Test
    fun `formatHexDump and parseColonHexUid format bytes cleanly`() {
        val uidBytes = NfcHelper.parseColonHexUid("04:E2:8A:19:4C:72:01")!!
        assertEquals(7, uidBytes.size)
        assertEquals("0000: 04 E2 8A 19 4C 72 01", NfcHelper.formatHexDump(uidBytes, 8))

        val tlv = NfcHelper.buildType2TlvFrame(byteArrayOf(0xD1.toByte(), 0x01, 0x02))
        assertEquals("0000: 03 03 D1 01 02 FE", NfcHelper.formatHexDump(tlv, 8))
    }

    @Test
    fun `resolveLogHexAndAscii derives HEX and ASCII for legacy logs missing saved fields`() {
        val legacy = com.example.model.NfcLogEntry(
            id = "legacy-1",
            timestamp = 1700000000000L,
            type = com.example.model.NfcLogType.READ_TAG,
            uid = "1D:8F:EA:48:00:00:12",
            deviceName = null,
            summary = "旧版本读卡记录",
            payload = "SSID=IST;PWD=12345678",
            byteCount = 21,
            isSuccess = true
        )
        val (hex, ascii) = NfcHelper.resolveLogHexAndAscii(legacy)
        assertTrue(hex.contains("1D 8F EA 48 00 00 12"))
        assertTrue(hex.contains("53 53 49 44 3D 49 53 54")) // "SSID=IST"
        assertTrue(ascii.contains("SSID=IST;PWD=12345678"))
    }

    @Test
    fun `buildClearLogHexAndAscii formats empty NDEF TLV and zeroed pages`() {
        val cleared = byteArrayOf(0x03, 0x00, 0xFE.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00)
        val (hex, ascii) = NfcHelper.buildClearLogHexAndAscii(
            uid = "1D:8F:EA:48:00:00:12",
            clearedPageCount = 2,
            writtenBytes = cleared
        )
        assertTrue(hex.contains("1D 8F EA 48 00 00 12"))
        assertTrue(hex.contains("0000: 03 00 FE 00 00 00 00 00"))
        assertTrue(ascii.contains("........"))
    }

    @Test
    fun `isLikelyType2Tag accepts NfcA SAK 0x00 and MifareUltralight, rejects ISO-DEP and Classic`() {
        assertTrue(NfcHelper.isLikelyType2Tag(0x00, arrayOf("android.nfc.tech.NfcA", "android.nfc.tech.Ndef")))
        assertTrue(NfcHelper.isLikelyType2Tag(0x00, arrayOf("android.nfc.tech.MifareUltralight")))
        assertFalse(NfcHelper.isLikelyType2Tag(0x20, arrayOf("android.nfc.tech.NfcA", "android.nfc.tech.IsoDep")))
        assertFalse(NfcHelper.isLikelyType2Tag(0x08, arrayOf("android.nfc.tech.NfcA", "android.nfc.tech.MifareClassic")))
    }

    @Test
    fun `parseType2Header decodes FM11NT083C CC, capacity, writability, and ignores CC-only lock bit`() {
        // Unlocked FM11NT083C header: CC = E1 10 6F 00 (888 bytes user area, RW), static lock bit 3 (CC lock) set
        val header = ByteArray(16)
        header[10] = 0x08 // CC lock only, pages 4..15 unlocked
        header[11] = 0x00
        header[12] = 0xE1.toByte()
        header[13] = 0x10
        header[14] = 0x6F
        header[15] = 0x00

        val info = NfcHelper.parseType2Header(header)!!
        assertTrue(info.isCcInitialized)
        assertTrue(info.isWritable)
        assertFalse(info.userAreaStaticLocked)
        assertEquals(888, info.userMemoryBytes)

        // Read-only via CC3=0x0F
        val readOnlyCc = header.copyOf()
        readOnlyCc[15] = 0x0F
        assertFalse(NfcHelper.parseType2Header(readOnlyCc)!!.isWritable)

        // User-area static lock on page 4..7
        val staticLocked = header.copyOf()
        staticLocked[10] = 0x10
        val lockedInfo = NfcHelper.parseType2Header(staticLocked)!!
        assertTrue(lockedInfo.userAreaStaticLocked)
        assertFalse(lockedInfo.isWritable)

        // Unformatted blank CC
        val blank = ByteArray(16)
        assertFalse(NfcHelper.parseType2Header(blank)!!.isCcInitialized)
    }

    @Test
    fun `buildType2WritePages pads to 4-byte pages and buildType2CommitOrder writes Page 0x04 last`() {
        val frame = byteArrayOf(0x03, 0x05, 0xD1.toByte(), 0x01, 0x02, 0xFE.toByte())
        val pages = NfcHelper.buildType2WritePages(frame, startPage = 4)
        assertEquals(2, pages.size)
        assertEquals(4, pages[0].first)
        assertTrue(pages[0].second.contentEquals(byteArrayOf(0x03, 0x05, 0xD1.toByte(), 0x01)))
        assertEquals(5, pages[1].first)
        assertTrue(pages[1].second.contentEquals(byteArrayOf(0x02, 0xFE.toByte(), 0x00, 0x00)))

        val commitOrder = NfcHelper.buildType2CommitOrder(pages)
        assertEquals(listOf(5, 4), commitOrder.map { it.first })
    }

    @Test
    fun `isType2WriteAck accepts empty or 0x0A ACK and rejects NACK`() {
        assertTrue(NfcHelper.isType2WriteAck(null))
        assertTrue(NfcHelper.isType2WriteAck(ByteArray(0)))
        assertTrue(NfcHelper.isType2WriteAck(byteArrayOf(0x0A)))
        assertFalse(NfcHelper.isType2WriteAck(byteArrayOf(0x00)))
        assertFalse(NfcHelper.isType2WriteAck(byteArrayOf(0x04)))
    }

    @Test
    fun `selectChangedType2Pages skips unchanged pages and commits Page 0x04 last`() {
        val p4Old = byteArrayOf(0x03, 0x05, 0xD1.toByte(), 0x01)
        val p4New = byteArrayOf(0x03, 0x06, 0xD1.toByte(), 0x01)
        val p5Same = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        val p6New = byteArrayOf(0x11, 0x22, 0xFE.toByte(), 0x00)
        val p6Old = byteArrayOf(0x11, 0x22, 0x33, 0x00)

        val target = listOf(4 to p4New, 5 to p5Same, 6 to p6New)
        val existing = mapOf(4 to p4Old, 5 to p5Same, 6 to p6Old)

        val changed = NfcHelper.selectChangedType2Pages(target, existing)
        assertEquals(listOf(6, 4), changed.map { it.first })

        // When nothing changed, 0 pages are written
        val identical = NfcHelper.selectChangedType2Pages(
            target,
            mapOf(4 to p4New, 5 to p5Same, 6 to p6New)
        )
        assertTrue(identical.isEmpty())

        // When Page 0x04 is unchanged, only changed payload pages are written
        val onlyPayload = NfcHelper.selectChangedType2Pages(
            target,
            mapOf(4 to p4New, 5 to p5Same, 6 to p6Old)
        )
        assertEquals(listOf(6), onlyPayload.map { it.first })
    }
}
