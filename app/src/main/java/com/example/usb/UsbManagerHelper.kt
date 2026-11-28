package com.example.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.protocol.HidppProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DetectedUsbDeviceInfo(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val productString: String?,
    val manufacturerString: String?,
    val interfaceCount: Int,
    val isKnownLightsyncPid: Boolean,
    val isKnownProdigyPid: Boolean,
) {
    val vendorIdHex: String get() = "0x%04X".format(vendorId)
    val productIdHex: String get() = "0x%04X".format(productId)
}

sealed class UsbDeviceState {
    data object NoDevice : UsbDeviceState()
    data class PermissionRequired(val device: UsbDevice, val info: DetectedUsbDeviceInfo) :
        UsbDeviceState()

    data class PermissionDenied(val device: UsbDevice, val info: DetectedUsbDeviceInfo) :
        UsbDeviceState()

    data class Ready(val device: UsbDevice, val info: DetectedUsbDeviceInfo) : UsbDeviceState()
}

/**
 * Manages USB OTG device discovery, attach/detach broadcasts, and Android USB Host permission
 * requests for Logitech HID mice (Vendor ID 0x046D, Product ID discovered at runtime).
 */
class UsbManagerHelper(context: Context) {

    private val appContext = context.applicationContext
    private val usbManager: UsbManager? =
        appContext.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _usbState = MutableStateFlow<UsbDeviceState>(UsbDeviceState.NoDevice)
    val usbState: StateFlow<UsbDeviceState> = _usbState.asStateFlow()

    private var isRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = extractUsbDevice(intent)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (device != null && isLogitechHidMouse(device)) {
                        val info = device.toDetectedInfo()
                        _usbState.value = if (granted) {
                            UsbDeviceState.Ready(device, info)
                        } else {
                            UsbDeviceState.PermissionDenied(device, info)
                        }
                    } else {
                        scanConnectedDevices()
                    }
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = extractUsbDevice(intent)
                    if (device != null && isLogitechHidMouse(device)) {
                        evaluateDevice(device, autoRequestPermission = true)
                    } else {
                        scanConnectedDevices()
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = extractUsbDevice(intent)
                    val current = _usbState.value
                    val currentDevice = when (current) {
                        is UsbDeviceState.Ready -> current.device
                        is UsbDeviceState.PermissionRequired -> current.device
                        is UsbDeviceState.PermissionDenied -> current.device
                        UsbDeviceState.NoDevice -> null
                    }
                    if (detached == null || currentDevice?.deviceName == detached.deviceName) {
                        scanConnectedDevices()
                    }
                }
            }
        }
    }

    fun startMonitoring() {
        if (!isRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(
                appContext,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            isRegistered = true
        }
        scanConnectedDevices()
    }

    fun stopMonitoring() {
        if (isRegistered) {
            runCatching { appContext.unregisterReceiver(usbReceiver) }
            isRegistered = false
        }
    }

    fun handleAttachIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = extractUsbDevice(intent)
            if (device != null && isLogitechHidMouse(device)) {
                evaluateDevice(device, autoRequestPermission = true)
                return
            }
        }
        scanConnectedDevices()
    }

    fun scanConnectedDevices() {
        val manager = usbManager
        if (manager == null) {
            _usbState.value = UsbDeviceState.NoDevice
            return
        }

        val matchingDevices = manager.deviceList.values.filter { isLogitechHidMouse(it) }
        if (matchingDevices.isEmpty()) {
            _usbState.value = UsbDeviceState.NoDevice
            return
        }

        // Prefer known LIGHTSYNC PIDs if multiple Logitech HID devices are attached via USB hub
        val selected = matchingDevices.firstOrNull {
            it.productId in HidppProtocol.KNOWN_LIGHTSYNC_PIDS
        } ?: matchingDevices.firstOrNull {
            it.productName?.contains("G102", ignoreCase = true) == true ||
                it.productName?.contains("G203", ignoreCase = true) == true
        } ?: matchingDevices.first()

        evaluateDevice(selected, autoRequestPermission = false)
    }

    fun requestPermissionForCurrentDevice() {
        val manager = usbManager ?: return
        val device = when (val state = _usbState.value) {
            is UsbDeviceState.PermissionRequired -> state.device
            is UsbDeviceState.PermissionDenied -> state.device
            is UsbDeviceState.Ready -> state.device
            UsbDeviceState.NoDevice -> {
                scanConnectedDevices()
                return
            }
        }
        requestPermission(manager, device)
    }

    fun openTransport(device: UsbDevice): AndroidHidTransport? {
        val manager = usbManager ?: return null
        if (!manager.hasPermission(device)) return null
        return AndroidHidTransport(manager, device)
    }

    private fun evaluateDevice(device: UsbDevice, autoRequestPermission: Boolean) {
        val manager = usbManager ?: return
        val info = device.toDetectedInfo()
        if (manager.hasPermission(device)) {
            _usbState.value = UsbDeviceState.Ready(device, info)
        } else {
            _usbState.value = UsbDeviceState.PermissionRequired(device, info)
            if (autoRequestPermission) {
                requestPermission(manager, device)
            }
        }
    }

    private fun requestPermission(manager: UsbManager, device: UsbDevice) {
        val permissionIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(appContext.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(appContext, 0, permissionIntent, flags)
        manager.requestPermission(device, pendingIntent)
    }

    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    private fun isLogitechHidMouse(device: UsbDevice): Boolean {
        if (device.vendorId != HidppProtocol.LOGITECH_VENDOR_ID) return false
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_HID) {
                return true
            }
        }
        return false
    }

    private fun UsbDevice.toDetectedInfo(): DetectedUsbDeviceInfo {
        return DetectedUsbDeviceInfo(
            deviceName = deviceName,
            vendorId = vendorId,
            productId = productId,
            productString = productName,
            manufacturerString = manufacturerName,
            interfaceCount = interfaceCount,
            isKnownLightsyncPid = productId in HidppProtocol.KNOWN_LIGHTSYNC_PIDS,
            isKnownProdigyPid = productId in HidppProtocol.KNOWN_PRODIGY_PIDS,
        )
    }

    companion object {
        const val ACTION_USB_PERMISSION = "com.aistudio.g102rgb.USB_PERMISSION"
    }
}
