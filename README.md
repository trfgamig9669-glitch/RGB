# G102 RGB Controller (Android USB-C OTG HID++ 2.0)

Native Android Kotlin/Jetpack Compose controller for toggling **RGB lighting ON and OFF** on a **Logitech G102 LIGHTSYNC (2nd Gen)** wired gaming mouse over USB-C OTG.

## Implemented Architecture
- `protocol/HidppProtocol.kt`: HID++ 2.0 20-byte (`0x11`) packet builder, `IRoot` (`0x0000`) dynamic feature resolver (`0x8071` RGB Effects & `0x8070` Color LED Effects fallback), `0x0005` device name lookup, and strict error-frame (`0xFF`) parser.
- `usb/UsbManagerHelper.kt`: USB OTG device discovery (Logitech VID `0x046D`, runtime PID discovery), attach/detach `BroadcastReceiver`, and `PendingIntent.FLAG_MUTABLE` USB permission flow.
- `usb/HidTransport.kt`: Android USB Host `HidTransportSession` selecting the vendor HID++ interface (Interface 1, leaving Interface 0 cursor movement intact), sending Output Reports via Interrupt OUT or USB HID `SET_REPORT` (`0x21 / 0x09`), and reading verified replies from the Interrupt IN endpoint.
- `controller/RgbController.kt`: `RgbControllerEngine` & `RgbControllerViewModel` gating UI ON/OFF state strictly on confirmed HID++ responses, restoring captured lighting state (or documented default Static Neon Blue `#00D4FF`), and surfacing explicit explanations if firmware rejects `0x00` OFF.
- `ui/`: Dark black/navy gaming UI with neon blue/purple accents, green/red connection indicator, custom Canvas G102 visual, and adaptive layouts for Samsung Galaxy Z Fold4 cover and unfolded displays.

## Buildable APK Instructions
1. Open the project in **Android Studio** (or build via CLI in the project root):
   ```bash
   gradle :app:assembleDebug
   ```
   The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
2. For a release build, configure signing keys via Android Studio Build -> Generate Signed Bundle / APK.

## Samsung Galaxy Z Fold4 & USB-C OTG Setup
1. Install `app-debug.apk` on your **Samsung Galaxy Z Fold4** (Android 8.0 / API 26 or newer).
2. Connect a **USB-C OTG adapter** into the Z Fold4's USB-C port, then plug the **Logitech G102 LIGHTSYNC** mouse into the adapter.
3. Approve the Android system prompt **"Allow G102 RGB to access G102 LIGHTSYNC Gaming Mouse?"** (tap **OK**).
4. Once the status badge turns **green (`CONNECTED`)**, tap the prominent **RGB ON / RGB OFF** toggle.
5. Test on both the Z Fold4 **cover screen** (single-column portrait) and **unfolded main screen** (two-pane cockpit layout).

## Real Hardware Testing & Verification Scope
- **Verified in this environment:** Full Kotlin/Compose compilation (`assembleDebug`) and deterministic JVM/Robolectric unit tests (`HidppProtocolAndEngineTest`, `ExampleRobolectricTest`) using a fake `HidTransportSession`.
- **Untested on physical hardware here (no USB OTG / physical G102 mouse in cloud container):**
  - Actual `UsbManager.openDevice()` & `claimInterface(interface1, true)` behavior on Samsung Galaxy Z Fold4 One UI kernel `usbhid`.
  - Whether your specific G102 LIGHTSYNC firmware revision (`0xC092` or variant) accepts `0x8071` Function `1` `effectId = 0x00` for true hardware OFF, or returns a HID++ error frame (the app will report the exact firmware response honestly without faking OFF).
