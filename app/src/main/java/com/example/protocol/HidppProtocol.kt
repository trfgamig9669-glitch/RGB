package com.example.protocol

/**
 * Logitech HID++ 2.0 protocol codec and packet verifier for Logitech G102 / G203 LIGHTSYNC.
 *
 * Verified against open-source HID++ 2.0 drivers (ste4ik/g102-lightsync-control, libratbag, OpenRGB):
 * - Report ID 0x11: 20-byte HID++ 2.0 long report
 * - Byte 0: Report ID (0x11)
 * - Byte 1: Device Index (0xFF for directly connected wired USB device; 0x01 fallback)
 * - Byte 2: Feature Index (dynamically resolved via IRoot 0x0000; never hardcoded)
 * - Byte 3: ((functionId & 0x0F) << 4) | SOFTWARE_ID (0x0B)
 * - Bytes 4..19: 16-byte command payload (zero-padded)
 */
object HidppProtocol {

    const val LOGITECH_VENDOR_ID = 0x046D

    /**
     * Known Logitech G102 / G203 USB Product IDs.
     * Discovery does NOT hardcode a single PID — any Logitech 0x046D HID mouse is probed at runtime.
     */
    val KNOWN_LIGHTSYNC_PIDS: Set<Int> = setOf(
        0xC092, // G102 / G203 LIGHTSYNC (2nd Gen)
        0xC093, // G102 / G203 LIGHTSYNC variant
        0xC09D, // G203 LIGHTSYNC revision
    )

    val KNOWN_PRODIGY_PIDS: Set<Int> = setOf(
        0xC084, // G102 / G203 Prodigy (1st Gen)
    )

    const val REPORT_ID_SHORT: Byte = 0x10
    const val REPORT_ID_LONG: Byte = 0x11
    const val LONG_REPORT_LENGTH = 20
    const val SHORT_REPORT_LENGTH = 7

    const val DEVICE_INDEX_WIRED: Byte = 0xFF.toByte()
    const val DEVICE_INDEX_FALLBACK: Byte = 0x01

    const val SOFTWARE_ID: Int = 0x0B
    const val ERROR_SUB_ID: Byte = 0xFF.toByte()

    // Standard HID++ 2.0 Feature IDs (resolved dynamically via IRoot 0x0000)
    const val FEATURE_IROOT = 0x0000
    const val FEATURE_DEVICE_NAME = 0x0005
    const val FEATURE_COLOR_LED_EFFECTS = 0x8070
    const val FEATURE_RGB_EFFECTS = 0x8071

    // IRoot (0x0000) function indices
    const val ROOT_FN_GET_FEATURE = 0
    const val ROOT_FN_GET_PROTOCOL_VERSION = 1

    // DeviceName (0x0005) function indices
    const val NAME_FN_GET_COUNT = 0
    const val NAME_FN_GET_NAME = 1

    // Feature 0x8071 (RGB Effects - G102 LIGHTSYNC 2nd Gen) function indices
    const val RGB_8071_FN_GET_INFO = 0
    const val RGB_8071_FN_SET_EFFECT = 1
    const val RGB_8071_FN_SW_CONTROL = 5

    // Feature 0x8070 (Color LED Effects - fallback) function indices
    const val LED_8070_FN_GET_INFO = 0
    const val LED_8070_FN_SET_ZONE_EFFECT = 3
    const val LED_8070_FN_GET_CURRENT_ZONE_EFFECT = 14

    // Effect IDs
    const val EFFECT_OFF = 0x00
    const val EFFECT_STATIC = 0x01
    const val EFFECT_BREATHING = 0x02
    const val EFFECT_COLOR_CYCLE = 0x03

    enum class RgbFeatureType(val featureId: Int, val label: String) {
        RGB_EFFECTS_8071(FEATURE_RGB_EFFECTS, "0x8071 RGB Effects"),
        COLOR_LED_EFFECTS_8070(FEATURE_COLOR_LED_EFFECTS, "0x8070 Color LED Effects"),
    }

    /**
     * Saved lighting mode so switching RGB back ON restores the previous state
     * when readable or previously applied in-session, or falls back to a documented default.
     */
    data class LightingPreset(
        val effectId: Int,
        val red: Int,
        val green: Int,
        val blue: Int,
        val periodMs: Int = 10_000,
        val brightness: Int = 100,
        val description: String,
    ) {
        companion object {
            /**
             * Documented supported default lighting mode (Static Neon Blue #00D4FF)
             * when prior hardware RAM state cannot be read back from firmware.
             */
            val DOCUMENTED_DEFAULT = LightingPreset(
                effectId = EFFECT_STATIC,
                red = 0x00,
                green = 0xD4,
                blue = 0xFF,
                periodMs = 0,
                brightness = 100,
                description = "Static Neon Blue (#00D4FF)",
            )
        }
    }

    data class FeatureLookupResult(
        val featureIndex: Byte,
        val featureTypeFlags: Byte,
    ) {
        val isSupported: Boolean get() = featureIndex.toInt() != 0
    }

    data class ProtocolVersion(
        val major: Int,
        val minor: Int,
    ) {
        val isHidpp20OrHigher: Boolean get() = major >= 2
        override fun toString(): String = "$major.$minor"
    }

    sealed class ParsedResponse {
        data class Success(val packet: ByteArray) : ParsedResponse() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is Success) return false
                return packet.contentEquals(other.packet)
            }

            override fun hashCode(): Int = packet.contentHashCode()
        }

        data class HidppError(
            val featureIndex: Byte,
            val functionAndSwId: Byte,
            val errorCode: Int,
            val errorName: String,
            val rawPacket: ByteArray,
        ) : ParsedResponse() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is HidppError) return false
                return featureIndex == other.featureIndex &&
                    functionAndSwId == other.functionAndSwId &&
                    errorCode == other.errorCode &&
                    rawPacket.contentEquals(other.rawPacket)
            }

            override fun hashCode(): Int = rawPacket.contentHashCode()
        }

        data class InvalidPacket(val reason: String, val rawPacket: ByteArray) : ParsedResponse() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is InvalidPacket) return false
                return reason == other.reason && rawPacket.contentEquals(other.rawPacket)
            }

            override fun hashCode(): Int = rawPacket.contentHashCode()
        }
    }

    fun functionByte(functionId: Int, softwareId: Int = SOFTWARE_ID): Byte {
        return (((functionId and 0x0F) shl 4) or (softwareId and 0x0F)).toByte()
    }

    fun buildLongReport(
        deviceIndex: Byte,
        featureIndex: Byte,
        functionId: Int,
        vararg params: Int,
    ): ByteArray {
        val packet = ByteArray(LONG_REPORT_LENGTH)
        packet[0] = REPORT_ID_LONG
        packet[1] = deviceIndex
        packet[2] = featureIndex
        packet[3] = functionByte(functionId)
        val count = minOf(params.size, LONG_REPORT_LENGTH - 4)
        for (i in 0 until count) {
            packet[4 + i] = (params[i] and 0xFF).toByte()
        }
        return packet
    }

    fun buildGetProtocolVersion(deviceIndex: Byte): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = 0x00,
            functionId = ROOT_FN_GET_PROTOCOL_VERSION,
        )
    }

    fun buildGetFeatureIndex(deviceIndex: Byte, featureId: Int): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = 0x00,
            functionId = ROOT_FN_GET_FEATURE,
            (featureId shr 8) and 0xFF,
            featureId and 0xFF,
            0x00,
        )
    }

    fun buildGetDeviceNameCount(deviceIndex: Byte, nameFeatureIndex: Byte): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = nameFeatureIndex,
            functionId = NAME_FN_GET_COUNT,
        )
    }

    fun buildGetDeviceNameChunk(
        deviceIndex: Byte,
        nameFeatureIndex: Byte,
        charIndex: Int,
    ): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = nameFeatureIndex,
            functionId = NAME_FN_GET_NAME,
            charIndex and 0xFF,
        )
    }

    // --- Feature 0x8071 (RGB Effects) ---

    fun build8071GetInfo(deviceIndex: Byte, featureIndex: Byte): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = RGB_8071_FN_GET_INFO,
        )
    }

    /**
     * Claims software lighting control on 0x8071 (Function 5, params 0x01, 0x03, 0x05)
     * as documented in ste4ik/g102-lightsync-control.
     */
    fun build8071AcquireSoftwareControl(deviceIndex: Byte, featureIndex: Byte): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = RGB_8071_FN_SW_CONTROL,
            0x01,
            0x03,
            0x05,
        )
    }

    /**
     * Sends RGB OFF command on 0x8071 (Function 1, effectId = 0x00 Off).
     */
    fun build8071SetOff(
        deviceIndex: Byte,
        featureIndex: Byte,
        clusterIndex: Int = 0x00,
    ): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = RGB_8071_FN_SET_EFFECT,
            clusterIndex and 0xFF,
            EFFECT_OFF,
            0x00,
            0x00,
            0x00,
        )
    }

    /**
     * Applies an RGB ON preset on 0x8071 (Function 1).
     */
    fun build8071SetPreset(
        deviceIndex: Byte,
        featureIndex: Byte,
        preset: LightingPreset,
        clusterIndex: Int = 0x00,
    ): ByteArray {
        return when (preset.effectId) {
            EFFECT_COLOR_CYCLE -> {
                val period = preset.periodMs.coerceIn(1000, 65_535)
                val brightness = preset.brightness.coerceIn(1, 100)
                buildLongReport(
                    deviceIndex = deviceIndex,
                    featureIndex = featureIndex,
                    functionId = RGB_8071_FN_SET_EFFECT,
                    clusterIndex and 0xFF,
                    EFFECT_COLOR_CYCLE,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    (period shr 8) and 0xFF,
                    period and 0xFF,
                    brightness,
                    0x00,
                    0x00,
                    0x01,
                )
            }

            EFFECT_BREATHING -> {
                val period = preset.periodMs.coerceIn(1000, 65_535)
                val brightness = preset.brightness.coerceIn(1, 100)
                buildLongReport(
                    deviceIndex = deviceIndex,
                    featureIndex = featureIndex,
                    functionId = RGB_8071_FN_SET_EFFECT,
                    clusterIndex and 0xFF,
                    EFFECT_BREATHING,
                    preset.red and 0xFF,
                    preset.green and 0xFF,
                    preset.blue and 0xFF,
                    (period shr 8) and 0xFF,
                    period and 0xFF,
                    0x00,
                    brightness,
                    0x00,
                    0x00,
                    0x00,
                    0x01,
                )
            }

            else -> {
                // Static / Fixed color (0x01)
                buildLongReport(
                    deviceIndex = deviceIndex,
                    featureIndex = featureIndex,
                    functionId = RGB_8071_FN_SET_EFFECT,
                    clusterIndex and 0xFF,
                    EFFECT_STATIC,
                    preset.red and 0xFF,
                    preset.green and 0xFF,
                    preset.blue and 0xFF,
                    0x02,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    0x01,
                )
            }
        }
    }

    // --- Feature 0x8070 (Color LED Effects - fallback) ---

    fun build8070GetInfo(deviceIndex: Byte, featureIndex: Byte): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = LED_8070_FN_GET_INFO,
        )
    }

    fun build8070GetCurrentZoneEffect(
        deviceIndex: Byte,
        featureIndex: Byte,
        zoneIndex: Int,
    ): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = LED_8070_FN_GET_CURRENT_ZONE_EFFECT,
            zoneIndex and 0xFF,
        )
    }

    fun build8070SetZoneOff(
        deviceIndex: Byte,
        featureIndex: Byte,
        zoneIndex: Int,
    ): ByteArray {
        return buildLongReport(
            deviceIndex = deviceIndex,
            featureIndex = featureIndex,
            functionId = LED_8070_FN_SET_ZONE_EFFECT,
            zoneIndex and 0xFF,
            EFFECT_OFF,
            0x00,
            0x00,
            0x00,
        )
    }

    fun build8070SetZonePreset(
        deviceIndex: Byte,
        featureIndex: Byte,
        zoneIndex: Int,
        preset: LightingPreset,
    ): ByteArray {
        return when (preset.effectId) {
            EFFECT_COLOR_CYCLE -> {
                val period = preset.periodMs.coerceIn(1000, 65_535)
                val brightness = preset.brightness.coerceIn(1, 100)
                buildLongReport(
                    deviceIndex = deviceIndex,
                    featureIndex = featureIndex,
                    functionId = LED_8070_FN_SET_ZONE_EFFECT,
                    zoneIndex and 0xFF,
                    EFFECT_COLOR_CYCLE,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    0x00,
                    (period shr 8) and 0xFF,
                    period and 0xFF,
                    brightness,
                )
            }

            else -> {
                buildLongReport(
                    deviceIndex = deviceIndex,
                    featureIndex = featureIndex,
                    functionId = LED_8070_FN_SET_ZONE_EFFECT,
                    zoneIndex and 0xFF,
                    EFFECT_STATIC,
                    preset.red and 0xFF,
                    preset.green and 0xFF,
                    preset.blue and 0xFF,
                    0x02,
                )
            }
        }
    }

    fun parse8070ZoneEffect(packet: ByteArray): LightingPreset? {
        if (packet.size < 9) return null
        val effectId = packet[5].toInt() and 0xFF
        if (effectId == EFFECT_OFF) return null
        val r = packet[6].toInt() and 0xFF
        val g = packet[7].toInt() and 0xFF
        val b = packet[8].toInt() and 0xFF
        return when (effectId) {
            EFFECT_COLOR_CYCLE -> {
                val period = if (packet.size >= 13) {
                    ((packet[11].toInt() and 0xFF) shl 8) or (packet[12].toInt() and 0xFF)
                } else {
                    10_000
                }
                val brightness = if (packet.size >= 14) {
                    (packet[13].toInt() and 0xFF).coerceIn(1, 100)
                } else {
                    100
                }
                LightingPreset(
                    effectId = EFFECT_COLOR_CYCLE,
                    red = 0,
                    green = 0,
                    blue = 0,
                    periodMs = period.coerceAtLeast(1000),
                    brightness = brightness,
                    description = "Previous Color Cycle (${brightness}%)",
                )
            }

            EFFECT_STATIC -> {
                if (r == 0 && g == 0 && b == 0) return null
                LightingPreset(
                    effectId = EFFECT_STATIC,
                    red = r,
                    green = g,
                    blue = b,
                    description = "Previous Static (#%02X%02X%02X)".format(r, g, b),
                )
            }

            else -> null
        }
    }

    fun parseFeatureLookup(packet: ByteArray): FeatureLookupResult {
        val index = if (packet.size > 4) packet[4] else 0x00
        val type = if (packet.size > 5) packet[5] else 0x00
        return FeatureLookupResult(featureIndex = index, featureTypeFlags = type)
    }

    fun parseProtocolVersion(packet: ByteArray): ProtocolVersion {
        val major = if (packet.size > 4) packet[4].toInt() and 0xFF else 0
        val minor = if (packet.size > 5) packet[5].toInt() and 0xFF else 0
        return ProtocolVersion(major = major, minor = minor)
    }

    fun parseResponse(
        packet: ByteArray,
        expectedDeviceIndex: Byte,
        expectedFeatureIndex: Byte,
        expectedFunctionId: Int,
    ): ParsedResponse {
        if (packet.size < SHORT_REPORT_LENGTH) {
            return ParsedResponse.InvalidPacket(
                reason = "Short/truncated packet (${packet.size} bytes)",
                rawPacket = packet,
            )
        }
        val reportId = packet[0]
        if (reportId != REPORT_ID_LONG && reportId != REPORT_ID_SHORT) {
            return ParsedResponse.InvalidPacket(
                reason = "Unexpected HID report ID 0x%02X".format(reportId),
                rawPacket = packet,
            )
        }
        if (packet[1] != expectedDeviceIndex) {
            return ParsedResponse.InvalidPacket(
                reason = "Device index mismatch (got 0x%02X, expected 0x%02X)".format(
                    packet[1],
                    expectedDeviceIndex,
                ),
                rawPacket = packet,
            )
        }

        // Check for HID++ 2.0 Error frame: [reportId, devIdx, 0xFF, featureIdx, fn|swId, errorCode, ...]
        if (packet[2] == ERROR_SUB_ID) {
            val errFeature = packet[3]
            val errFnSw = packet[4]
            val errCode = packet[5].toInt() and 0xFF
            return ParsedResponse.HidppError(
                featureIndex = errFeature,
                functionAndSwId = errFnSw,
                errorCode = errCode,
                errorName = errorCodeName(errCode),
                rawPacket = packet,
            )
        }

        val expectedFnSw = functionByte(expectedFunctionId)
        if (packet[2] != expectedFeatureIndex || packet[3] != expectedFnSw) {
            return ParsedResponse.InvalidPacket(
                reason = "Unmatched reply (subId=0x%02X fnSw=0x%02X, expected 0x%02X/0x%02X)".format(
                    packet[2],
                    packet[3],
                    expectedFeatureIndex,
                    expectedFnSw,
                ),
                rawPacket = packet,
            )
        }

        return ParsedResponse.Success(packet)
    }

    fun errorCodeName(errorCode: Int): String = when (errorCode) {
        0x00 -> "NoError"
        0x01 -> "Unknown"
        0x02 -> "InvalidArgument"
        0x03 -> "OutOfRange"
        0x04 -> "HardwareError"
        0x05 -> "LogitechInternal"
        0x06 -> "InvalidFeatureIndex"
        0x07 -> "InvalidFunctionId"
        0x08 -> "Busy"
        0x09 -> "Unsupported"
        else -> "Error(0x%02X)".format(errorCode)
    }

    fun ByteArray.toHexString(maxBytes: Int = 12): String {
        val limit = minOf(size, maxBytes)
        val hex = (0 until limit).joinToString(" ") { "%02X".format(this[it]) }
        return if (size > maxBytes) "$hex …" else hex
    }
}
