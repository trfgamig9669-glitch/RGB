package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.controller.ActiveDeviceSessionInfo
import com.example.controller.ConnectionStatus
import com.example.controller.G102UiState
import com.example.controller.RgbLightState
import com.example.protocol.HidppProtocol
import com.example.ui.RgbControlScreen
import com.example.ui.theme.G102RgbTheme
import com.example.usb.DetectedUsbDeviceInfo
import com.example.usb.UsbEndpointSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `app_name matches G102 RGB`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("G102 RGB", appName)
    }

    @Test
    fun `disconnected state disables rgb toggle and shows scan action`() {
        composeRule.setContent {
            G102RgbTheme {
                RgbControlScreen(
                    uiState = G102UiState(
                        connectionStatus = ConnectionStatus.DISCONNECTED,
                        statusTitle = "Mouse Disconnected",
                    ),
                    onToggleRgb = {},
                    onRequestPermission = {},
                    onScanUsb = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("connection_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("DISCONNECTED").assertIsDisplayed()
        composeRule.onNodeWithTag("rgb_toggle_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("scan_usb_button").assertIsDisplayed()
    }

    @Test
    fun `connected state enables rgb toggle and invokes callback`() {
        var toggledTo: Boolean? = null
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
        val session = ActiveDeviceSessionInfo(
            usbInfo = usbInfo,
            endpointSummary = UsbEndpointSummary(
                interfaceId = 1,
                interfaceProtocol = 0,
                hasInterruptOutEndpoint = false,
                inEndpointAddress = 0x82,
                outEndpointAddress = null,
            ),
            deviceIndex = HidppProtocol.DEVICE_INDEX_WIRED,
            protocolVersion = HidppProtocol.ProtocolVersion(4, 2),
            firmwareDeviceName = "G102 LIGHTSYNC Gaming Mouse",
            rgbFeature = HidppProtocol.RgbFeatureType.RGB_EFFECTS_8071,
            rgbFeatureIndex = 0x0E,
            zoneCount = 3,
        )

        composeRule.setContent {
            G102RgbTheme {
                RgbControlScreen(
                    uiState = G102UiState(
                        connectionStatus = ConnectionStatus.CONNECTED,
                        detectedUsbInfo = usbInfo,
                        sessionInfo = session,
                        rgbState = RgbLightState.ON,
                        statusTitle = "Connected • G102 LIGHTSYNC Gaming Mouse",
                        statusDetail = "Verified HID++ 4.2",
                    ),
                    onToggleRgb = { toggledTo = it },
                    onRequestPermission = {},
                    onScanUsb = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("CONNECTED").assertIsDisplayed()
        composeRule.onNodeWithText("RGB ON").assertIsDisplayed()
        composeRule.onNodeWithTag("rgb_toggle_button").assertIsEnabled().performClick()
        assertTrue(toggledTo == false)
    }
}
