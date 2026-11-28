package com.example.controller

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.protocol.HidppProtocol
import com.example.protocol.HidppProtocol.toHexString
import com.example.usb.DetectedUsbDeviceInfo
import com.example.usb.HidTransportSession
import com.example.usb.HidppDeviceException
import com.example.usb.UsbDeviceState
import com.example.usb.UsbEndpointSummary
import com.example.usb.UsbManagerHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ConnectionStatus {
    DISCONNECTED,
    PERMISSION_REQUIRED,
    PERMISSION_DENIED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

enum class RgbLightState {
    UNKNOWN,
    ON,
    OFF,
}

data class ActiveDeviceSessionInfo(
    val usbInfo: DetectedUsbDeviceInfo,
    val endpointSummary: UsbEndpointSummary?,
    val deviceIndex: Byte,
    val protocolVersion: HidppProtocol.ProtocolVersion,
    val firmwareDeviceName: String?,
    val rgbFeature: HidppProtocol.RgbFeatureType,
    val rgbFeatureIndex: Byte,
    val zoneCount: Int,
)

data class G102UiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val detectedUsbInfo: DetectedUsbDeviceInfo? = null,
    val sessionInfo: ActiveDeviceSessionInfo? = null,
    val rgbState: RgbLightState = RgbLightState.UNKNOWN,
    val isCommandInFlight: Boolean = false,
    val statusTitle: String = "Mouse Disconnected",
    val statusDetail: String = "Connect your Logitech G102 LIGHTSYNC via a USB-C OTG adapter.",
    val lastCommandPacket: String? = null,
    val lastResponsePacket: String? = null,
    val lastCommandTimestamp: String? = null,
    val firmwareOffUnsupportedReason: String? = null,
) {
    val isConnected: Boolean get() = connectionStatus == ConnectionStatus.CONNECTED
    val canToggleRgb: Boolean get() = isConnected && !isCommandInFlight && sessionInfo != null
}

sealed class RgbCommandOutcome {
    data class Success(
        val newState: RgbLightState,
        val detail: String,
        val txSummary: String,
        val rxSummary: String,
        val restoredPreviousMode: Boolean = false,
        val capturedPreset: HidppProtocol.LightingPreset? = null,
    ) : RgbCommandOutcome()

    data class FirmwareRejectedOff(
        val errorCode: Int,
        val errorName: String,
        val explanation: String,
        val txSummary: String,
        val rxSummary: String,
    ) : RgbCommandOutcome()

    data class Failure(
        val message: String,
        val txSummary: String? = null,
        val isDisconnectLike: Boolean = false,
    ) : RgbCommandOutcome()
}

/**
 * Pure HID++ 2.0 G102 RGB command engine.
 * Separated from Android UsbManager so every command sequence and response verification
 * rule can be tested deterministically in JVM/Robolectric tests.
 */
class RgbControllerEngine {

    data class HandshakeResult(
        val sessionInfo: ActiveDeviceSessionInfo,
        val initialRgbState: RgbLightState,
        val capturedPreset: HidppProtocol.LightingPreset?,
        val txSummary: String,
        val rxSummary: String,
    )

    suspend fun handshake(
        transport: HidTransportSession,
        usbInfo: DetectedUsbDeviceInfo,
    ): Result<HandshakeResult> {
        var activeDeviceIndex = HidppProtocol.DEVICE_INDEX_WIRED
        var versionPacket: ByteArray? = null
        var lastError: Throwable? = null

        for (candidateIndex in listOf(
            HidppProtocol.DEVICE_INDEX_WIRED,
            HidppProtocol.DEVICE_INDEX_FALLBACK,
        )) {
            val req = HidppProtocol.buildGetProtocolVersion(candidateIndex)
            val res = transport.transact(
                request = req,
                expectedDeviceIndex = candidateIndex,
                expectedFeatureIndex = 0x00,
                expectedFunctionId = HidppProtocol.ROOT_FN_GET_PROTOCOL_VERSION,
                timeoutMs = 800,
            )
            if (res.isSuccess) {
                activeDeviceIndex = candidateIndex
                versionPacket = res.getOrThrow()
                break
            } else {
                lastError = res.exceptionOrNull()
            }
        }

        val verPkt = versionPacket
            ?: return Result.failure(
                lastError ?: IllegalStateException("No HID++ 2.0 response from mouse.")
            )

        val protocolVersion = HidppProtocol.parseProtocolVersion(verPkt)
        if (!protocolVersion.isHidpp20OrHigher) {
            return Result.failure(
                IllegalStateException(
                    "Device uses HID++ $protocolVersion; HID++ 2.0+ is required for G102 LIGHTSYNC."
                )
            )
        }

        // Resolve 0x8071 (RGB Effects - G102 LIGHTSYNC 2nd Gen)
        val req8071 = HidppProtocol.buildGetFeatureIndex(
            activeDeviceIndex,
            HidppProtocol.FEATURE_RGB_EFFECTS,
        )
        val res8071 = transport.transact(
            request = req8071,
            expectedDeviceIndex = activeDeviceIndex,
            expectedFeatureIndex = 0x00,
            expectedFunctionId = HidppProtocol.ROOT_FN_GET_FEATURE,
        ).getOrElse { return Result.failure(it) }

        val lookup8071 = HidppProtocol.parseFeatureLookup(res8071)

        // Resolve 0x8070 (Color LED Effects - fallback) if 0x8071 is absent
        val activeFeature: HidppProtocol.RgbFeatureType
        val activeFeatureIndex: Byte
        var lastTx = req8071
        var lastRx = res8071

        if (lookup8071.isSupported) {
            activeFeature = HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071
            activeFeatureIndex = lookup8071.featureIndex
        } else {
            val req8070 = HidppProtocol.buildGetFeatureIndex(
                activeDeviceIndex,
                HidppProtocol.FEATURE_COLOR_LED_EFFECTS,
            )
            val res8070 = transport.transact(
                request = req8070,
                expectedDeviceIndex = activeDeviceIndex,
                expectedFeatureIndex = 0x00,
                expectedFunctionId = HidppProtocol.ROOT_FN_GET_FEATURE,
            ).getOrElse { return Result.failure(it) }

            lastTx = req8070
            lastRx = res8070
            val lookup8070 = HidppProtocol.parseFeatureLookup(res8070)
            if (!lookup8070.isSupported) {
                return Result.failure(
                    IllegalStateException(
                        "Connected Logitech device (PID ${usbInfo.productIdHex}) does not expose " +
                            "HID++ 0x8071 or 0x8070 RGB features."
                    )
                )
            }
            activeFeature = HidppProtocol.RgbFeatureType.COLOR_LED_EFFECTS_8070
            activeFeatureIndex = lookup8070.featureIndex
        }

        // Optional firmware device name read via 0x0005
        val firmwareName = readFirmwareDeviceName(transport, activeDeviceIndex)

        var zoneCount = 1
        var initialRgbState = RgbLightState.UNKNOWN
        var capturedPreset: HidppProtocol.LightingPreset? = null

        if (activeFeature == HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071) {
            val infoReq = HidppProtocol.build8071GetInfo(activeDeviceIndex, activeFeatureIndex)
            val infoRes = transport.transact(
                request = infoReq,
                expectedDeviceIndex = activeDeviceIndex,
                expectedFeatureIndex = activeFeatureIndex,
                expectedFunctionId = HidppProtocol.RGB_8071_FN_GET_INFO,
            )
            if (infoRes.isSuccess) {
                val pkt = infoRes.getOrThrow()
                lastTx = infoReq
                lastRx = pkt
                val count = pkt[4].toInt() and 0xFF
                if (count in 1..8) zoneCount = count
            }
        } else {
            val infoReq = HidppProtocol.build8070GetInfo(activeDeviceIndex, activeFeatureIndex)
            val infoRes = transport.transact(
                request = infoReq,
                expectedDeviceIndex = activeDeviceIndex,
                expectedFeatureIndex = activeFeatureIndex,
                expectedFunctionId = HidppProtocol.LED_8070_FN_GET_INFO,
            )
            if (infoRes.isSuccess) {
                val pkt = infoRes.getOrThrow()
                lastTx = infoReq
                lastRx = pkt
                val count = pkt[4].toInt() and 0xFF
                if (count in 1..8) zoneCount = count
            }

            // Read current zone 0 lighting state if supported by 0x8070
            val curReq = HidppProtocol.build8070GetCurrentZoneEffect(
                activeDeviceIndex,
                activeFeatureIndex,
                zoneIndex = 0,
            )
            val curRes = transport.transact(
                request = curReq,
                expectedDeviceIndex = activeDeviceIndex,
                expectedFeatureIndex = activeFeatureIndex,
                expectedFunctionId = HidppProtocol.LED_8070_FN_GET_CURRENT_ZONE_EFFECT,
            )
            if (curRes.isSuccess) {
                val curPkt = curRes.getOrThrow()
                lastTx = curReq
                lastRx = curPkt
                val effectId = curPkt[5].toInt() and 0xFF
                if (effectId == HidppProtocol.EFFECT_OFF) {
                    initialRgbState = RgbLightState.OFF
                } else {
                    initialRgbState = RgbLightState.ON
                    capturedPreset = HidppProtocol.parse8070ZoneEffect(curPkt)
                }
            }
        }

        val sessionInfo = ActiveDeviceSessionInfo(
            usbInfo = usbInfo,
            endpointSummary = transport.endpointSummary,
            deviceIndex = activeDeviceIndex,
            protocolVersion = protocolVersion,
            firmwareDeviceName = firmwareName,
            rgbFeature = activeFeature,
            rgbFeatureIndex = activeFeatureIndex,
            zoneCount = zoneCount,
        )

        return Result.success(
            HandshakeResult(
                sessionInfo = sessionInfo,
                initialRgbState = initialRgbState,
                capturedPreset = capturedPreset,
                txSummary = lastTx.toHexString(),
                rxSummary = lastRx.toHexString(),
            )
        )
    }

    suspend fun turnOff(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
    ): RgbCommandOutcome {
        return when (session.rgbFeature) {
            HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071 -> turnOff8071(transport, session)
            HidppProtocol.RgbFeatureType.COLOR_LED_EFFECTS_8070 -> turnOff8070(transport, session)
        }
    }

    suspend fun turnOn(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
        previousPreset: HidppProtocol.LightingPreset?,
    ): RgbCommandOutcome {
        val preset = previousPreset ?: HidppProtocol.LightingPreset.DOCUMENTED_DEFAULT
        val restored = previousPreset != null
        return when (session.rgbFeature) {
            HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071 ->
                turnOn8071(transport, session, preset, restored)

            HidppProtocol.RgbFeatureType.COLOR_LED_EFFECTS_8070 ->
                turnOn8070(transport, session, preset, restored)
        }
    }

    private suspend fun turnOff8071(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
    ): RgbCommandOutcome {
        val swReq = HidppProtocol.build8071AcquireSoftwareControl(
            session.deviceIndex,
            session.rgbFeatureIndex,
        )
        val swRes = transport.transact(
            request = swReq,
            expectedDeviceIndex = session.deviceIndex,
            expectedFeatureIndex = session.rgbFeatureIndex,
            expectedFunctionId = HidppProtocol.RGB_8071_FN_SW_CONTROL,
        )
        if (swRes.isFailure) {
            val err = swRes.exceptionOrNull()
            return if (err is HidppDeviceException) {
                RgbCommandOutcome.FirmwareRejectedOff(
                    errorCode = err.errorCode,
                    errorName = err.errorName,
                    explanation = "Mouse firmware rejected 0x8071 software control takeover " +
                        "(${err.errorName} 0x%02X). RGB state was not altered.".format(err.errorCode),
                    txSummary = swReq.toHexString(),
                    rxSummary = err.rawPacket.toHexString(),
                )
            } else {
                RgbCommandOutcome.Failure(
                    message = err?.message ?: "Failed to claim 0x8071 software control.",
                    txSummary = swReq.toHexString(),
                    isDisconnectLike = true,
                )
            }
        }

        val offReq = HidppProtocol.build8071SetOff(
            deviceIndex = session.deviceIndex,
            featureIndex = session.rgbFeatureIndex,
        )
        val offRes = transport.transact(
            request = offReq,
            expectedDeviceIndex = session.deviceIndex,
            expectedFeatureIndex = session.rgbFeatureIndex,
            expectedFunctionId = HidppProtocol.RGB_8071_FN_SET_EFFECT,
        )
        if (offRes.isFailure) {
            val err = offRes.exceptionOrNull()
            return if (err is HidppDeviceException) {
                RgbCommandOutcome.FirmwareRejectedOff(
                    errorCode = err.errorCode,
                    errorName = err.errorName,
                    explanation = "This G102 firmware rejected the 0x8071 OFF effect (0x00) " +
                        "with ${err.errorName} (0x%02X). The firmware may not support true " +
                        "hardware OFF via effect 0x00 without an onboard memory profile."
                            .format(err.errorCode),
                    txSummary = offReq.toHexString(),
                    rxSummary = err.rawPacket.toHexString(),
                )
            } else {
                RgbCommandOutcome.Failure(
                    message = err?.message ?: "No verified response to RGB OFF command.",
                    txSummary = offReq.toHexString(),
                    isDisconnectLike = true,
                )
            }
        }

        val offPkt = offRes.getOrThrow()
        return RgbCommandOutcome.Success(
            newState = RgbLightState.OFF,
            detail = "Confirmed RGB OFF via HID++ 0x8071 (effect=0x00).",
            txSummary = offReq.toHexString(),
            rxSummary = offPkt.toHexString(),
        )
    }

    private suspend fun turnOn8071(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
        preset: HidppProtocol.LightingPreset,
        restored: Boolean,
    ): RgbCommandOutcome {
        val swReq = HidppProtocol.build8071AcquireSoftwareControl(
            session.deviceIndex,
            session.rgbFeatureIndex,
        )
        val swRes = transport.transact(
            request = swReq,
            expectedDeviceIndex = session.deviceIndex,
            expectedFeatureIndex = session.rgbFeatureIndex,
            expectedFunctionId = HidppProtocol.RGB_8071_FN_SW_CONTROL,
        )
        if (swRes.isFailure) {
            val err = swRes.exceptionOrNull()
            return RgbCommandOutcome.Failure(
                message = err?.message ?: "Failed to acquire 0x8071 software control.",
                txSummary = swReq.toHexString(),
                isDisconnectLike = err !is HidppDeviceException,
            )
        }

        val onReq = HidppProtocol.build8071SetPreset(
            deviceIndex = session.deviceIndex,
            featureIndex = session.rgbFeatureIndex,
            preset = preset,
        )
        val onRes = transport.transact(
            request = onReq,
            expectedDeviceIndex = session.deviceIndex,
            expectedFeatureIndex = session.rgbFeatureIndex,
            expectedFunctionId = HidppProtocol.RGB_8071_FN_SET_EFFECT,
        )
        if (onRes.isFailure) {
            val err = onRes.exceptionOrNull()
            return RgbCommandOutcome.Failure(
                message = err?.message ?: "No verified response to RGB ON command.",
                txSummary = onReq.toHexString(),
                isDisconnectLike = err !is HidppDeviceException,
            )
        }

        val onPkt = onRes.getOrThrow()
        val modeDesc = if (restored) {
            "Restored ${preset.description} via 0x8071."
        } else {
            "Confirmed RGB ON with documented default ${preset.description} via 0x8071."
        }
        return RgbCommandOutcome.Success(
            newState = RgbLightState.ON,
            detail = modeDesc,
            txSummary = onReq.toHexString(),
            rxSummary = onPkt.toHexString(),
            restoredPreviousMode = restored,
        )
    }

    private suspend fun turnOff8070(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
    ): RgbCommandOutcome {
        // Capture current active lighting mode before disabling so RGB ON can restore it
        var captured: HidppProtocol.LightingPreset? = null
        val curReq = HidppProtocol.build8070GetCurrentZoneEffect(
            session.deviceIndex,
            session.rgbFeatureIndex,
            zoneIndex = 0,
        )
        val curRes = transport.transact(
            request = curReq,
            expectedDeviceIndex = session.deviceIndex,
            expectedFeatureIndex = session.rgbFeatureIndex,
            expectedFunctionId = HidppProtocol.LED_8070_FN_GET_CURRENT_ZONE_EFFECT,
        )
        if (curRes.isSuccess) {
            captured = HidppProtocol.parse8070ZoneEffect(curRes.getOrThrow())
        }

        var lastTx = ByteArray(0)
        var lastRx = ByteArray(0)
        val zones = session.zoneCount.coerceIn(1, 4)

        for (zoneIdx in 0 until zones) {
            val offReq = HidppProtocol.build8070SetZoneOff(
                deviceIndex = session.deviceIndex,
                featureIndex = session.rgbFeatureIndex,
                zoneIndex = zoneIdx,
            )
            val offRes = transport.transact(
                request = offReq,
                expectedDeviceIndex = session.deviceIndex,
                expectedFeatureIndex = session.rgbFeatureIndex,
                expectedFunctionId = HidppProtocol.LED_8070_FN_SET_ZONE_EFFECT,
            )
            if (offRes.isFailure) {
                val err = offRes.exceptionOrNull()
                return if (err is HidppDeviceException) {
                    RgbCommandOutcome.FirmwareRejectedOff(
                        errorCode = err.errorCode,
                        errorName = err.errorName,
                        explanation = "Firmware rejected 0x8070 zone $zoneIdx OFF command " +
                            "(${err.errorName} 0x%02X).".format(err.errorCode),
                        txSummary = offReq.toHexString(),
                        rxSummary = err.rawPacket.toHexString(),
                    )
                } else {
                    RgbCommandOutcome.Failure(
                        message = err?.message ?: "Zone $zoneIdx RGB OFF transfer failed.",
                        txSummary = offReq.toHexString(),
                        isDisconnectLike = true,
                    )
                }
            }
            lastTx = offReq
            lastRx = offRes.getOrThrow()
        }

        return RgbCommandOutcome.Success(
            newState = RgbLightState.OFF,
            detail = "Confirmed RGB OFF across $zones zone(s) via HID++ 0x8070.",
            txSummary = lastTx.toHexString(),
            rxSummary = lastRx.toHexString(),
            capturedPreset = captured,
        )
    }

    private suspend fun turnOn8070(
        transport: HidTransportSession,
        session: ActiveDeviceSessionInfo,
        preset: HidppProtocol.LightingPreset,
        restored: Boolean,
    ): RgbCommandOutcome {
        var lastTx = ByteArray(0)
        var lastRx = ByteArray(0)
        val zones = session.zoneCount.coerceIn(1, 4)

        for (zoneIdx in 0 until zones) {
            val onReq = HidppProtocol.build8070SetZonePreset(
                deviceIndex = session.deviceIndex,
                featureIndex = session.rgbFeatureIndex,
                zoneIndex = zoneIdx,
                preset = preset,
            )
            val onRes = transport.transact(
                request = onReq,
                expectedDeviceIndex = session.deviceIndex,
                expectedFeatureIndex = session.rgbFeatureIndex,
                expectedFunctionId = HidppProtocol.LED_8070_FN_SET_ZONE_EFFECT,
            )
            if (onRes.isFailure) {
                val err = onRes.exceptionOrNull()
                return RgbCommandOutcome.Failure(
                    message = err?.message ?: "Zone $zoneIdx RGB ON transfer failed.",
                    txSummary = onReq.toHexString(),
                    isDisconnectLike = err !is HidppDeviceException,
                )
            }
            lastTx = onReq
            lastRx = onRes.getOrThrow()
        }

        val modeDesc = if (restored) {
            "Restored ${preset.description} across $zones zone(s) via 0x8070."
        } else {
            "Confirmed RGB ON with documented default ${preset.description} across $zones zone(s)."
        }

        return RgbCommandOutcome.Success(
            newState = RgbLightState.ON,
            detail = modeDesc,
            txSummary = lastTx.toHexString(),
            rxSummary = lastRx.toHexString(),
            restoredPreviousMode = restored,
        )
    }

    private suspend fun readFirmwareDeviceName(
        transport: HidTransportSession,
        deviceIndex: Byte,
    ): String? {
        val lookupReq = HidppProtocol.buildGetFeatureIndex(
            deviceIndex,
            HidppProtocol.FEATURE_DEVICE_NAME,
        )
        val lookupRes = transport.transact(
            request = lookupReq,
            expectedDeviceIndex = deviceIndex,
            expectedFeatureIndex = 0x00,
            expectedFunctionId = HidppProtocol.ROOT_FN_GET_FEATURE,
            timeoutMs = 500,
        ).getOrNull() ?: return null

        val lookup = HidppProtocol.parseFeatureLookup(lookupRes)
        if (!lookup.isSupported) return null

        val countReq = HidppProtocol.buildGetDeviceNameCount(deviceIndex, lookup.featureIndex)
        val countRes = transport.transact(
            request = countReq,
            expectedDeviceIndex = deviceIndex,
            expectedFeatureIndex = lookup.featureIndex,
            expectedFunctionId = HidppProtocol.NAME_FN_GET_COUNT,
            timeoutMs = 500,
        ).getOrNull() ?: return null

        val length = (countRes[4].toInt() and 0xFF).coerceIn(0, 48)
        if (length == 0) return null

        val builder = StringBuilder(length)
        var offset = 0
        while (offset < length) {
            val chunkReq = HidppProtocol.buildGetDeviceNameChunk(
                deviceIndex,
                lookup.featureIndex,
                offset,
            )
            val chunkRes = transport.transact(
                request = chunkReq,
                expectedDeviceIndex = deviceIndex,
                expectedFeatureIndex = lookup.featureIndex,
                expectedFunctionId = HidppProtocol.NAME_FN_GET_NAME,
                timeoutMs = 500,
            ).getOrNull() ?: break

            val chunkLen = minOf(16, length - offset)
            for (i in 0 until chunkLen) {
                val ch = chunkRes[4 + i].toInt() and 0xFF
                if (ch in 32..126) builder.append(ch.toChar())
            }
            offset += 16
        }
        return builder.toString().trim().takeIf { it.isNotEmpty() }
    }
}

class RgbControllerViewModel(application: Application) : AndroidViewModel(application) {

    private val usbHelper = UsbManagerHelper(application)
    private val engine = RgbControllerEngine()

    private val _uiState = MutableStateFlow(G102UiState())
    val uiState: StateFlow<G102UiState> = _uiState.asStateFlow()

    private var activeTransport: HidTransportSession? = null
    private var savedLightingPreset: HidppProtocol.LightingPreset? = null

    init {
        usbHelper.startMonitoring()
        viewModelScope.launch {
            usbHelper.usbState.collect { usbState ->
                handleUsbStateChange(usbState)
            }
        }
    }

    fun onNewIntent(intent: Intent?) {
        usbHelper.handleAttachIntent(intent)
    }

    fun scanDevices() {
        usbHelper.scanConnectedDevices()
    }

    fun requestUsbPermission() {
        usbHelper.requestPermissionForCurrentDevice()
    }

    fun setRgbEnabled(enabled: Boolean) {
        val current = _uiState.value
        val session = current.sessionInfo
        val transport = activeTransport

        if (!current.isConnected || session == null || transport == null) {
            _uiState.update {
                it.copy(
                    statusTitle = "Not Connected",
                    statusDetail = "Connect a Logitech G102 LIGHTSYNC mouse and grant USB permission first.",
                )
            }
            return
        }
        if (current.isCommandInFlight) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCommandInFlight = true,
                    firmwareOffUnsupportedReason = null,
                    statusTitle = if (enabled) "Enabling RGB…" else "Disabling RGB…",
                    statusDetail = "Transmitting verified HID++ 2.0 command and waiting for hardware ACK.",
                )
            }

            val outcome = if (enabled) {
                engine.turnOn(transport, session, savedLightingPreset)
            } else {
                engine.turnOff(transport, session)
            }

            val timestamp = formatTimestamp()
            when (outcome) {
                is RgbCommandOutcome.Success -> {
                    if (outcome.capturedPreset != null) {
                        savedLightingPreset = outcome.capturedPreset
                    }
                    _uiState.update {
                        it.copy(
                            rgbState = outcome.newState,
                            isCommandInFlight = false,
                            statusTitle = if (outcome.newState == RgbLightState.ON) {
                                "RGB Lighting ON"
                            } else {
                                "RGB Lighting OFF"
                            },
                            statusDetail = outcome.detail,
                            lastCommandPacket = outcome.txSummary,
                            lastResponsePacket = outcome.rxSummary,
                            lastCommandTimestamp = timestamp,
                            firmwareOffUnsupportedReason = null,
                        )
                    }
                }

                is RgbCommandOutcome.FirmwareRejectedOff -> {
                    _uiState.update {
                        it.copy(
                            isCommandInFlight = false,
                            statusTitle = "Firmware Rejected RGB OFF",
                            statusDetail = outcome.explanation,
                            lastCommandPacket = outcome.txSummary,
                            lastResponsePacket = outcome.rxSummary,
                            lastCommandTimestamp = timestamp,
                            firmwareOffUnsupportedReason = outcome.explanation,
                        )
                    }
                }

                is RgbCommandOutcome.Failure -> {
                    if (outcome.isDisconnectLike) {
                        closeTransport()
                        usbHelper.scanConnectedDevices()
                    }
                    _uiState.update {
                        it.copy(
                            connectionStatus = if (outcome.isDisconnectLike) {
                                ConnectionStatus.ERROR
                            } else {
                                it.connectionStatus
                            },
                            isCommandInFlight = false,
                            statusTitle = "HID++ Command Failed",
                            statusDetail = outcome.message,
                            lastCommandPacket = outcome.txSummary ?: it.lastCommandPacket,
                            lastCommandTimestamp = timestamp,
                        )
                    }
                }
            }
        }
    }

    private fun handleUsbStateChange(usbState: UsbDeviceState) {
        when (usbState) {
            UsbDeviceState.NoDevice -> {
                closeTransport()
                savedLightingPreset = null
                _uiState.value = G102UiState(
                    connectionStatus = ConnectionStatus.DISCONNECTED,
                    statusTitle = "Mouse Disconnected",
                    statusDetail = "Plug your Logitech G102 LIGHTSYNC into your Galaxy Z Fold4 via USB-C OTG.",
                )
            }

            is UsbDeviceState.PermissionRequired -> {
                closeTransport()
                _uiState.value = G102UiState(
                    connectionStatus = ConnectionStatus.PERMISSION_REQUIRED,
                    detectedUsbInfo = usbState.info,
                    statusTitle = "USB Permission Required",
                    statusDetail = "Detected Logitech device (${usbState.info.vendorIdHex}:${usbState.info.productIdHex}). Tap Grant USB Access to open HID++ control.",
                )
            }

            is UsbDeviceState.PermissionDenied -> {
                closeTransport()
                _uiState.value = G102UiState(
                    connectionStatus = ConnectionStatus.PERMISSION_DENIED,
                    detectedUsbInfo = usbState.info,
                    statusTitle = "USB Permission Denied",
                    statusDetail = "Android denied USB OTG access for ${usbState.info.productIdHex}. Tap Grant USB Access and approve the system dialog.",
                )
            }

            is UsbDeviceState.Ready -> {
                openAndHandshake(usbState)
            }
        }
    }

    private fun openAndHandshake(readyState: UsbDeviceState.Ready) {
        val existing = _uiState.value.sessionInfo
        if (_uiState.value.isConnected &&
            existing?.usbInfo?.deviceName == readyState.info.deviceName &&
            activeTransport != null
        ) {
            return
        }

        closeTransport()
        val transport = usbHelper.openTransport(readyState.device)
        if (transport == null) {
            _uiState.value = G102UiState(
                connectionStatus = ConnectionStatus.ERROR,
                detectedUsbInfo = readyState.info,
                statusTitle = "USB Open Failed",
                statusDetail = "Could not open USB connection to ${readyState.info.productIdHex}.",
            )
            return
        }

        _uiState.value = G102UiState(
            connectionStatus = ConnectionStatus.CONNECTING,
            detectedUsbInfo = readyState.info,
            statusTitle = "Handshaking HID++ 2.0…",
            statusDetail = "Claiming HID interface and querying IRoot (0x0000) for RGB features.",
        )

        viewModelScope.launch {
            val openResult = transport.open()
            if (openResult.isFailure) {
                transport.close()
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.ERROR,
                        statusTitle = "Interface Claim Failed",
                        statusDetail = openResult.exceptionOrNull()?.message
                            ?: "Unable to claim USB HID++ interface.",
                    )
                }
                return@launch
            }

            val handshakeResult = engine.handshake(transport, readyState.info)
            val timestamp = formatTimestamp()
            if (handshakeResult.isFailure) {
                transport.close()
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.ERROR,
                        statusTitle = "Unsupported or Unresponsive Mouse",
                        statusDetail = handshakeResult.exceptionOrNull()?.message
                            ?: "HID++ 2.0 handshake failed.",
                        lastCommandTimestamp = timestamp,
                    )
                }
                return@launch
            }

            val hs = handshakeResult.getOrThrow()
            activeTransport = transport
            if (hs.capturedPreset != null) {
                savedLightingPreset = hs.capturedPreset
            }

            val modelLabel = hs.sessionInfo.firmwareDeviceName
                ?: readyState.info.productString
                ?: "Logitech Mouse (${readyState.info.productIdHex})"

            _uiState.update {
                it.copy(
                    connectionStatus = ConnectionStatus.CONNECTED,
                    detectedUsbInfo = readyState.info,
                    sessionInfo = hs.sessionInfo,
                    rgbState = hs.initialRgbState,
                    isCommandInFlight = false,
                    statusTitle = "Connected • $modelLabel",
                    statusDetail = "Verified HID++ ${hs.sessionInfo.protocolVersion} • ${hs.sessionInfo.rgbFeature.label} @ idx 0x%02X."
                        .format(hs.sessionInfo.rgbFeatureIndex),
                    lastCommandPacket = hs.txSummary,
                    lastResponsePacket = hs.rxSummary,
                    lastCommandTimestamp = timestamp,
                    firmwareOffUnsupportedReason = null,
                )
            }
        }
    }

    private fun closeTransport() {
        runCatching { activeTransport?.close() }
        activeTransport = null
    }

    private fun formatTimestamp(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    }

    override fun onCleared() {
        closeTransport()
        usbHelper.stopMonitoring()
        super.onCleared()
    }
}
