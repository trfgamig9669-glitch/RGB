package com.example.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.example.protocol.HidppProtocol
import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class UsbEndpointSummary(
    val interfaceId: Int,
    val interfaceProtocol: Int,
    val hasInterruptOutEndpoint: Boolean,
    val inEndpointAddress: Int,
    val outEndpointAddress: Int?,
)

interface HidTransportSession : Closeable {
    val endpointSummary: UsbEndpointSummary?

    suspend fun transact(
        request: ByteArray,
        expectedDeviceIndex: Byte,
        expectedFeatureIndex: Byte,
        expectedFunctionId: Int,
        timeoutMs: Int = 1000,
    ): Result<ByteArray>
}

/**
 * Low-level Android USB Host API transport for Logitech HID++ 2.0 reports.
 *
 * Selects the vendor/secondary HID interface (typically Interface 1 on G102 LIGHTSYNC,
 * preserving Interface 0 boot mouse input), claims it exclusively with kernel driver detach,
 * sends 20-byte HID++ Output Reports (Interrupt OUT if exposed, else USB HID SET_REPORT 0x21/0x09),
 * and reads verified replies from the Interrupt IN endpoint.
 */
class AndroidHidTransport(
    private val usbManager: UsbManager,
    private val device: UsbDevice,
) : HidTransportSession {

    private val ioMutex = Mutex()
    private var connection: UsbDeviceConnection? = null
    private var claimedInterface: UsbInterface? = null
    private var inEndpoint: UsbEndpoint? = null
    private var outEndpoint: UsbEndpoint? = null

    override var endpointSummary: UsbEndpointSummary? = null
        private set

    fun open(): Result<UsbEndpointSummary> {
        close()

        val selected = selectHidppInterface(device)
            ?: return Result.failure(
                IOException("No compatible HID++ USB interface with Interrupt IN endpoint found.")
            )

        val conn = usbManager.openDevice(device)
            ?: return Result.failure(
                IOException("UsbManager.openDevice() returned null. Check USB OTG permission.")
            )

        val claimed = conn.claimInterface(selected.usbInterface, true)
        if (!claimed) {
            conn.close()
            return Result.failure(
                IOException("Failed to claim USB HID interface #${selected.usbInterface.id}.")
            )
        }

        connection = conn
        claimedInterface = selected.usbInterface
        inEndpoint = selected.inEndpoint
        outEndpoint = selected.outEndpoint

        val summary = UsbEndpointSummary(
            interfaceId = selected.usbInterface.id,
            interfaceProtocol = selected.usbInterface.interfaceProtocol,
            hasInterruptOutEndpoint = selected.outEndpoint != null,
            inEndpointAddress = selected.inEndpoint.address,
            outEndpointAddress = selected.outEndpoint?.address,
        )
        endpointSummary = summary
        return Result.success(summary)
    }

    override suspend fun transact(
        request: ByteArray,
        expectedDeviceIndex: Byte,
        expectedFeatureIndex: Byte,
        expectedFunctionId: Int,
        timeoutMs: Int,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val conn = connection
                ?: return@withLock Result.failure(IOException("USB HID connection is closed."))
            val iface = claimedInterface
                ?: return@withLock Result.failure(IOException("USB HID interface is not claimed."))
            val epIn = inEndpoint
                ?: return@withLock Result.failure(IOException("Missing Interrupt IN endpoint."))

            // Drain any stale queued HID reports before sending the command
            drainStalePackets(conn, epIn)

            val sentBytes = sendOutputReport(conn, iface, outEndpoint, request, timeoutMs)
            if (sentBytes < 0) {
                return@withLock Result.failure(
                    IOException(
                        "USB write failed (code=$sentBytes). Mouse may have been unplugged."
                    )
                )
            }

            val readBufferSize = maxOf(epIn.maxPacketSize, HidppProtocol.LONG_REPORT_LENGTH)
            val rxBuf = ByteArray(readBufferSize)
            val deadline = SystemClock.uptimeMillis() + timeoutMs

            while (SystemClock.uptimeMillis() < deadline) {
                val remaining = (deadline - SystemClock.uptimeMillis()).toInt().coerceAtLeast(50)
                val readLen = conn.bulkTransfer(epIn, rxBuf, rxBuf.size, remaining)

                if (readLen < 0) {
                    // Timeout or disconnect; continue only if time remains and check later
                    continue
                }
                if (readLen == 0) continue

                val packet = rxBuf.copyOf(readLen)
                // Ignore unrelated non-HID++ reports (e.g., consumer media/DPI notifications)
                val reportId = packet[0]
                if (reportId != HidppProtocol.REPORT_ID_LONG &&
                    reportId != HidppProtocol.REPORT_ID_SHORT
                ) {
                    continue
                }

                when (
                    val parsed = HidppProtocol.parseResponse(
                        packet = packet,
                        expectedDeviceIndex = expectedDeviceIndex,
                        expectedFeatureIndex = expectedFeatureIndex,
                        expectedFunctionId = expectedFunctionId,
                    )
                ) {
                    is HidppProtocol.ParsedResponse.Success -> {
                        return@withLock Result.success(parsed.packet)
                    }

                    is HidppProtocol.ParsedResponse.HidppError -> {
                        // Only treat error frames matching our requested feature & function/swId as ours
                        val expectedFnSw = HidppProtocol.functionByte(expectedFunctionId)
                        if (parsed.featureIndex == expectedFeatureIndex &&
                            parsed.functionAndSwId == expectedFnSw
                        ) {
                            return@withLock Result.failure(
                                HidppDeviceException(
                                    errorCode = parsed.errorCode,
                                    errorName = parsed.errorName,
                                    rawPacket = parsed.rawPacket,
                                )
                            )
                        }
                    }

                    is HidppProtocol.ParsedResponse.InvalidPacket -> {
                        // Keep reading until deadline in case an asynchronous notification arrived first
                    }
                }
            }

            Result.failure(
                IOException("Timed out waiting for HID++ 2.0 response (${timeoutMs}ms).")
            )
        }
    }

    private fun drainStalePackets(conn: UsbDeviceConnection, epIn: UsbEndpoint) {
        val buf = ByteArray(maxOf(epIn.maxPacketSize, HidppProtocol.LONG_REPORT_LENGTH))
        repeat(4) {
            val n = conn.bulkTransfer(epIn, buf, buf.size, 15)
            if (n <= 0) return
        }
    }

    private fun sendOutputReport(
        conn: UsbDeviceConnection,
        iface: UsbInterface,
        epOut: UsbEndpoint?,
        packet: ByteArray,
        timeoutMs: Int,
    ): Int {
        if (epOut != null) {
            val written = conn.bulkTransfer(epOut, packet, packet.size, timeoutMs)
            if (written >= 0) return written
        }

        // Standard USB HID Class SET_REPORT:
        // bmRequestType = 0x21 (Host-to-Device | Class | Interface)
        // bRequest      = 0x09 (SET_REPORT)
        // wValue        = (ReportType Output=0x02 << 8) | ReportID
        // wIndex        = Interface ID
        val reportId = packet[0].toInt() and 0xFF
        val wValue = (0x02 shl 8) or reportId
        return conn.controlTransfer(
            0x21,
            0x09,
            wValue,
            iface.id,
            packet,
            packet.size,
            timeoutMs,
        )
    }

    override fun close() {
        val conn = connection
        val iface = claimedInterface
        connection = null
        claimedInterface = null
        inEndpoint = null
        outEndpoint = null
        endpointSummary = null

        if (conn != null) {
            if (iface != null) {
                runCatching { conn.releaseInterface(iface) }
            }
            runCatching { conn.close() }
        }
    }

    private data class InterfaceSelection(
        val usbInterface: UsbInterface,
        val inEndpoint: UsbEndpoint,
        val outEndpoint: UsbEndpoint?,
    )

    companion object {
        /**
         * Selects the HID++ interface on a composite Logitech mouse:
         * - Must have class USB_CLASS_HID (3) and an Interrupt IN endpoint
         * - Strongly prefers non-boot-mouse interface (interfaceProtocol != 2, typically Interface 1)
         */
        private fun selectHidppInterface(device: UsbDevice): InterfaceSelection? {
            val candidates = mutableListOf<InterfaceSelection>()
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass != UsbConstants.USB_CLASS_HID) continue

                var epIn: UsbEndpoint? = null
                var epOut: UsbEndpoint? = null
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_INT) {
                        if (ep.direction == UsbConstants.USB_DIR_IN && epIn == null) {
                            epIn = ep
                        } else if (ep.direction == UsbConstants.USB_DIR_OUT && epOut == null) {
                            epOut = ep
                        }
                    }
                }
                if (epIn != null) {
                    candidates += InterfaceSelection(iface, epIn, epOut)
                }
            }

            if (candidates.isEmpty()) return null

            // Prefer vendor/secondary HID interface (protocol != 2, or id > 0)
            return candidates.firstOrNull { it.usbInterface.interfaceProtocol != 2 }
                ?: candidates.firstOrNull { it.usbInterface.id > 0 }
                ?: candidates.first()
        }
    }
}

class HidppDeviceException(
    val errorCode: Int,
    val errorName: String,
    val rawPacket: ByteArray,
) : IOException("HID++ 2.0 device error: $errorName (0x%02X)".format(errorCode))
