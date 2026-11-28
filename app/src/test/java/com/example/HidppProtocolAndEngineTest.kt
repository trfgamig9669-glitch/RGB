package com.example

import com.example.controller.RgbCommandOutcome
import com.example.controller.RgbControllerEngine
import com.example.controller.RgbLightState
import com.example.protocol.HidppProtocol
import com.example.usb.DetectedUsbDeviceInfo
import com.example.usb.HidTransportSession
import com.example.usb.HidppDeviceException
import com.example.usb.UsbEndpointSummary
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HidppProtocolAndEngineTest {

    @Test
    fun `buildGetFeatureIndex formats 20-byte HID++ 2_0 long report with software ID 0x0B`() {
        val packet = HidppProtocol.buildGetFeatureIndex(
            deviceIndex = HidppProtocol.DEVICE_INDEX_WIRED,
            featureId = HidppProtocol.FEATURE_RGB_EFFECTS,
        )
        assertEquals(20, packet.size)
        assertEquals(0x11.toByte(), packet[0])
        assertEquals(0xFF.toByte(), packet[1])
        assertEquals(0x00.toByte(), packet[2])
        assertEquals(0x0B.toByte(), packet[3])
        assertEquals(0x80.toByte(), packet[4])
        assertEquals(0x71.toByte(), packet[5])
    }

    @Test
    fun `parseResponse detects HID++ 2_0 error frame`() {
        val errorPacket = ByteArray(20).apply {
            this[0] = 0x11
            this[1] = 0xFF.toByte()
            this[2] = 0xFF.toByte()
            this[3] = 0x0E
            this[4] = 0x1B
            this[5] = 0x02 // InvalidArgument
        }
        val parsed = HidppProtocol.parseResponse(
            packet = errorPacket,
            expectedDeviceIndex = 0xFF.toByte(),
            expectedFeatureIndex = 0x0E,
            expectedFunctionId = 1,
        )
        assertTrue(parsed is HidppProtocol.ParsedResponse.HidppError)
        val err = parsed as HidppProtocol.ParsedResponse.HidppError
        assertEquals(0x02, err.errorCode)
        assertEquals("InvalidArgument", err.errorName)
    }

    @Test
    fun `engine handshake resolves 0x8071 and verifies OFF and ON commands`() = runTest {
        val fakeTransport = FakeHidTransport(
            supports8071 = true,
            reject8071Off = false,
        )
        val engine = RgbControllerEngine()
        val usbInfo = DetectedUsbDeviceInfo(
            deviceName = "/dev/bus/usb/001/002",
            vendorId = 0x046D,
            productId = 0xC092,
            productString = "G102 LIGHTSYNC Gaming Mouse",
            manufacturerString = "Logitech",
            interfaceCount = 2,
            isKnownLightsyncPid = true,
            isKnownProdigyPid = false,
        )

        val hs = engine.handshake(fakeTransport, usbInfo).getOrThrow()
        assertEquals(HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071, hs.sessionInfo.rgbFeature)
        assertEquals(0x0E.toByte(), hs.sessionInfo.rgbFeatureIndex)
        assertEquals("4.2", hs.sessionInfo.protocolVersion.toString())

        val offOutcome = engine.turnOff(fakeTransport, hs.sessionInfo)
        assertTrue(offOutcome is RgbCommandOutcome.Success)
        assertEquals(RgbLightState.OFF, (offOutcome as RgbCommandOutcome.Success).newState)

        val onOutcome = engine.turnOn(fakeTransport, hs.sessionInfo, previousPreset = null)
        assertTrue(onOutcome is RgbCommandOutcome.Success)
        assertEquals(RgbLightState.ON, (onOutcome as RgbCommandOutcome.Success).newState)
    }

    @Test
    fun `engine reports FirmwareRejectedOff when device returns HID++ error on OFF`() = runTest {
        val fakeTransport = FakeHidTransport(
            supports8071 = true,
            reject8071Off = true,
        )
        val engine = RgbControllerEngine()
        val usbInfo = DetectedUsbDeviceInfo(
            deviceName = "/dev/bus/usb/001/002",
            vendorId = 0x046D,
            productId = 0xC092,
            productString = "G102 LIGHTSYNC",
            manufacturerString = "Logitech",
            interfaceCount = 2,
            isKnownLightsyncPid = true,
            isKnownProdigyPid = false,
        )

        val hs = engine.handshake(fakeTransport, usbInfo).getOrThrow()
        val offOutcome = engine.turnOff(fakeTransport, hs.sessionInfo)
        assertTrue(offOutcome is RgbCommandOutcome.FirmwareRejectedOff)
        val rejected = offOutcome as RgbCommandOutcome.FirmwareRejectedOff
        assertEquals(0x02, rejected.errorCode)
        assertTrue(rejected.explanation.contains("InvalidArgument"))
    }

    @Test
    fun `engine falls back to 0x8070 and restores previous lighting preset`() = runTest {
        val fakeTransport = FakeHidTransport(
            supports8071 = false,
            supports8070 = true,
            reject8071Off = false,
        )
        val engine = RgbControllerEngine()
        val usbInfo = DetectedUsbDeviceInfo(
            deviceName = "/dev/bus/usb/001/003",
            vendorId = 0x046D,
            productId = 0xC084,
            productString = "G102 Prodigy",
            manufacturerString = "Logitech",
            interfaceCount = 2,
            isKnownLightsyncPid = false,
            isKnownProdigyPid = true,
        )

        val hs = engine.handshake(fakeTransport, usbInfo).getOrThrow()
        assertEquals(HidppProtocol.RgbFeatureType.COLOR_LED_EFFECTS_8070, hs.sessionInfo.rgbFeature)
        assertEquals(RgbLightState.ON, hs.initialRgbState)
        assertEquals(0xFF, hs.capturedPreset?.red)
        assertEquals(0x10, hs.capturedPreset?.green)
        assertEquals(0x80, hs.capturedPreset?.blue)

        val offOutcome = engine.turnOff(fakeTransport, hs.sessionInfo)
        assertTrue(offOutcome is RgbCommandOutcome.Success)

        val onOutcome = engine.turnOn(fakeTransport, hs.sessionInfo, hs.capturedPreset)
        assertTrue(onOutcome is RgbCommandOutcome.Success)
        assertTrue((onOutcome as RgbCommandOutcome.Success).restoredPreviousMode)
    }

    private class FakeHidTransport(
        private val supports8071: Boolean,
        private val supports8070: Boolean = false,
        private val reject8071Off: Boolean,
    ) : HidTransportSession {

        override val endpointSummary = UsbEndpointSummary(
            interfaceId = 1,
            interfaceProtocol = 0,
            hasInterruptOutEndpoint = false,
            inEndpointAddress = 0x82,
            outEndpointAddress = null,
        )

        override suspend fun transact(
            request: ByteArray,
            expectedDeviceIndex: Byte,
            expectedFeatureIndex: Byte,
            expectedFunctionId: Int,
            timeoutMs: Int,
        ): Result<ByteArray> {
            val reply = ByteArray(20)
            reply[0] = 0x11
            reply[1] = expectedDeviceIndex
            reply[2] = expectedFeatureIndex
            reply[3] = HidppProtocol.functionByte(expectedFunctionId)

            // IRoot (0x00)
            if (expectedFeatureIndex == 0x00.toByte()) {
                return when (expectedFunctionId) {
                    HidppProtocol.ROOT_FN_GET_PROTOCOL_VERSION -> {
                        reply[4] = 4
                        reply[5] = 2
                        Result.success(reply)
                    }

                    HidppProtocol.ROOT_FN_GET_FEATURE -> {
                        val featureId = ((request[4].toInt() and 0xFF) shl 8) or
                            (request[5].toInt() and 0xFF)
                        when (featureId) {
                            HidppProtocol.FEATURE_RGB_EFFECTS -> {
                                reply[4] = if (supports8071) 0x0E else 0x00
                                Result.success(reply)
                            }

                            HidppProtocol.FEATURE_COLOR_LED_EFFECTS -> {
                                reply[4] = if (supports8070) 0x0C else 0x00
                                Result.success(reply)
                            }

                            else -> {
                                reply[4] = 0x00
                                Result.success(reply)
                            }
                        }
                    }

                    else -> Result.success(reply)
                }
            }

            // 0x8071 RGB Effects (idx 0x0E)
            if (expectedFeatureIndex == 0x0E.toByte()) {
                return when (expectedFunctionId) {
                    HidppProtocol.RGB_8071_FN_GET_INFO -> {
                        reply[4] = 3
                        Result.success(reply)
                    }

                    HidppProtocol.RGB_8071_FN_SW_CONTROL -> Result.success(reply)

                    HidppProtocol.RGB_8071_FN_SET_EFFECT -> {
                        val effectId = request[5].toInt() and 0xFF
                        if (effectId == HidppProtocol.EFFECT_OFF && reject8071Off) {
                            val errPkt = ByteArray(20).apply {
                                this[0] = 0x11
                                this[1] = expectedDeviceIndex
                                this[2] = 0xFF.toByte()
                                this[3] = expectedFeatureIndex
                                this[4] = HidppProtocol.functionByte(expectedFunctionId)
                                this[5] = 0x02 // InvalidArgument
                            }
                            Result.failure(HidppDeviceException(0x02, "InvalidArgument", errPkt))
                        } else {
                            Result.success(reply)
                        }
                    }

                    else -> Result.success(reply)
                }
            }

            // 0x8070 Color LED Effects (idx 0x0C)
            if (expectedFeatureIndex == 0x0C.toByte()) {
                return when (expectedFunctionId) {
                    HidppProtocol.LED_8070_FN_GET_INFO -> {
                        reply[4] = 1
                        Result.success(reply)
                    }

                    HidppProtocol.LED_8070_FN_GET_CURRENT_ZONE_EFFECT -> {
                        reply[4] = 0x00
                        reply[5] = HidppProtocol.EFFECT_STATIC.toByte()
                        reply[6] = 0xFF.toByte()
                        reply[7] = 0x10
                        reply[8] = 0x80.toByte()
                        Result.success(reply)
                    }

                    HidppProtocol.LED_8070_FN_SET_ZONE_EFFECT -> Result.success(reply)
                    else -> Result.success(reply)
                }
            }

            return Result.success(reply)
        }

        override fun close() = Unit
    }
}
