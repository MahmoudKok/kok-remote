# D4 Android LAN integration

## Layout contract

Let W and H be the safe content width and height in dp. At the 360 × 760 dp reference, full-width cards have 328 dp after the two 16 dp outer gutters.

| Destination | Layout and sizing |
| --- | --- |
| Devices | Use a 16 dp horizontal gutter and keep the navigation bar below the scrolling content. Scan QR is a primary action. The add action opens the connection methods sheet. Section gaps are 24 dp, row gaps 12 dp. The active card has a 100 dp minimum height, 20 dp radius and a 44 dp icon container. Device rows have a 72–76 dp minimum height and a 20 dp radius. |
| Pairing | Safe app bar and scrollable column with 16 dp gutters. Stack the 44 dp device icon, desktop name, requested access, comparison card, state and actions with 12 dp gaps. The code card uses a 20 dp radius, 16 dp padding and 16 sp JetBrains Mono. The eight four-character groups flow at available width in left-to-right order. |
| Computer Control | Keep the touchpad, mouse row and feature shortcuts. Place the 48 dp preview disclosure above the touchpad while viewing is available. The preview is capped at the lesser of 220 dp and the height left after reserving the touchpad and existing controls. The 16 dp frame preserves the decoded aspect ratio and can be collapsed. |
| Screen Preview | Use the Screen Capture accent. The 56 dp app bar, 48 dp monitor selector and bottom actions surround the weighted frame viewport. A 16 dp radius clips the normal viewport. Fullscreen uses the available landscape window and graphite letterboxing. Viewport transforms stay local. |

Use the existing Kok typography, palette, icon registration and haptics. All new actions have at least a 48 dp target and visible copy is localized in English and Arabic.

## Setup

Start the LAN service in Kok Remote Desktop and put both devices on the same private IPv4 subnet. Grant local network access on Android 17 when Devices requests it. Wi-Fi and Ethernet can carry the LAN protocol. LAN in this implementation requires Android 10 or newer for platform TLS 1.3. Android 8 and 9 can still use Bluetooth. [Android TLS support](https://developer.android.com/privacy-and-security/security-ssl) · [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)

Resolve the declared dependencies through the existing Maven Central and Google Maven repositories when building. The local caches inspected during D4.1 contained CameraX camera2 and lifecycle 1.6.1 but did not contain the selected 1.6.2 artifacts. CameraX 1.6.2 includes a newer-JDK annotation fix relevant to the project’s JDK 25 toolchain. The bundled ML Kit decoder needs no model download at runtime.

| Dependency | Purpose |
| --- | --- |
| `com.squareup.okhttp3:okhttp:5.5.0` | HTTPS with a network-bound socket, per-desktop TLS configuration, cancellable requests and a separate HTTP/1.1 stream pool. |
| `org.bouncycastle:bcprov-jdk18on:1.85` | Ed25519 when direct Android Keystore signing is unavailable and DER SPKI extraction. The fallback seed is encrypted with a Keystore AES-GCM key and stored outside backup. |
| `com.google.mlkit:barcode-scanning:17.3.0` | Bundled QR recognition for live frames and imported images. Invitation-link paste is also supported. [ML Kit barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android) |
| `androidx.camera:camera-camera2:1.6.2`, `androidx.camera:camera-lifecycle:1.6.2`, `androidx.camera:camera-view:1.6.2`, `androidx.camera:camera-mlkit-vision:1.6.2` | Lifecycle-aware camera preview, continuous QR analysis and torch control. Grant the Camera permission when opening Scan QR. |

## Desktop contract details

- The desktop exposes session deletion and handles persistent trust revocation in its own UI. Android **Forget on this phone** removes the local pin and requests session deletion if connected. To pair the same phone again after a local forget, remove its existing trust in the companion first. Cancelling an outstanding pair on Android stops local polling. The desktop request can remain until rejected or expired.
- Viewer-slot and duplicate-view errors can arrive as plain text. The client uses HTTP 429 and 409 for those cases and distinguishes the JSON `monitor_profile_in_use` error. Desktop grant changes can invalidate the entire session. A fresh session fetches the current grants.
- Discovery listens for announcements on 239.255.77.77:45631 and sends queries from a network-bound ephemeral source port that also receives the desktop’s unicast responses. Wi-Fi and Ethernet interfaces can be searched independently. Discovery remains advisory. The client only shares LAN viewing with Bluetooth input after the user associates the saved Bluetooth address with that verified desktop. Each control feature uses one input transport.
- Screen Preview requests landscape fullscreen where the Android window permits rotation. Switching monitors or profiles preserves aspect ratio. Zoom and pan are local. Windows Set 1 E1 keys such as Pause are unavailable over v1. Unicode delivery depends on the receiving Windows application.

## Android socket access

Grant local network access from Devices or Secure Pairing on Android 17. Android 16 ordinarily allows LAN traffic, but a device with the opt-in local network protections enabled uses the Nearby Wi-Fi Devices permission. Kok Remote offers that permission on Android 16 after a socket access denial. Secure Pairing can resume from the same invitation after permission is granted and the LAN route returns. If the permission is already granted, a socket denial is reported separately because network policy can still block access. [Android local network permissions](https://developer.android.com/privacy-and-security/local-network-permission)

## Desktop discovery diagnosis

If Android reports that discovery is listening and still finds zero computers, check the desktop’s Discovery status. An inactive status with TLS running can come from the Windows discovery worker returning after failing to join 239.255.77.77:45631, configure the receive buffer, or open its interface-specific UDP writer. Those paths return without surfacing the socket error. If the worker is active, check whether UDP 45631 reaches the desktop and whether the unicast reply reaches the phone. Guest-network isolation, multicast filtering and the Windows firewall can affect those paths. A QR connection on the same subnet isolates the HTTPS path from multicast.

## Owner validation

1. Open Devices and pair by selecting a nearby computer, then pair by live QR, gallery import, pasted invitation and manual address and pin. Check all eight code groups and require both confirmation and approval. Decline a request, try an expired invitation and try an incorrect pin.
2. Check view-only and control-only grants. Revoke trust or change grants on the desktop, switch Wi-Fi networks, background the app, and reconnect. Confirm that held keys and buttons release and queued input never arrives on the next host.
3. Check touchpad speed and both scroll axes, drag, the three mouse buttons, chords, Arabic and emoji text, Air Mouse, and Presentation Mode. Verify Bluetooth pairing and controls, then explicitly associate the same computer and check the combined viewing mode.
4. Enable cursor preview, expand and collapse it, and use the touchpad alongside it. Open Screen Preview and check pause, profile and monitor changes, topology changes, landscape, fit, pinch and pan, and contention with an existing viewer.
