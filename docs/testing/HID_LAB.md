# S0 — Pairing and connection fix: manual check

Code changes only. The user explicitly cancelled APK building. No build, app
execution, automated tests, or physical-device tests were performed for this
revision. Any existing APK is an older artifact until you rebuild it yourself.
Gradle, dependencies, HID descriptors, and keyboard/mouse encoding are unchanged.

## Clean pairing on Xiaomi HyperOS 3 and Windows 11

1. On Windows, remove the phone under Settings → Bluetooth & devices.
2. On the phone, forget/unpair the Windows computer in system Bluetooth settings.
   Do not pair again from that settings page. Public Android APIs used by this
   app do not remove old bonds; removal stays in the system UI.
3. Open Kok Remote. Tap **Grant Bluetooth permissions** and allow Nearby devices.
   CONNECT, SCAN, and ADVERTISE are used on Android 12+. Older Android versions
   require location permission (and may require Location enabled) for discovery.
4. Enable Bluetooth and wait for **HID registration: Confirmed by callback**.
   If it does not appear, tap Reset Session once and wait. Registration request
   acceptance alone is not confirmation.
5. On Windows, keep its Bluetooth settings / Add device → Bluetooth window open
   so the computer can be discovered. Keep Kok Remote visible on the phone.
6. Tap **Scan for computers** in Kok Remote. Under **Discovered devices — pair
   directly**, tap **Pair & Connect — [computer name]** next to the Windows PC.
   You do not need to select AirPods or use the drop-down first. Previously found
   computers remain visible across later scans; an **Earlier result** label means
   current reachability is unconfirmed, not that the device is currently nearby.
   Discovery is cancelled before `createBond()` is called. If the PC is absent,
   confirm Windows Bluetooth is on and its discovery/settings window remains open,
   then stop and scan again.
7. Confirm matching passkeys on both devices using the system prompts. Expect
   `BOND_NONE → BOND_BONDING → BOND_BONDED` in the log. Bonding gets a separate
   60-second wait. Do not launch full-screen Android settings to pair.
8. After bonding, Kok Remote continues that explicit Pair & Connect operation
   only after HID registration is confirmed. Initial HID connection gets 30
   seconds, with actual platform state snapshots about every five seconds.
   Expect **CONNECTED**, the computer name, and enabled input controls.
9. Focus Notepad on Windows and send the existing test text once. Observe the
   text on Windows: report submission success alone cannot confirm delivery.
10. Copy Logs after success/failure, before Reset Session. A new launch logs
    **Pairing fix v2** to identify this revision. Review names/addresses before
    sharing logs. If it fails, include phone/HyperOS build and Windows version.

## Computer-initiated alternative

While the lab is open and registration is confirmed, tap **Make phone
discoverable (300 seconds)** and approve the official system request. Add the
phone from Windows and confirm both passkeys. Kok Remote accepts incoming HID
callbacks for a single host. Generic Windows Bluetooth pairing/connection is
not itself proof of an HID connection. Explicit Disconnect cancels acceptance
of late connections until a new Connect, Pair & Connect, or Reset Session.

## What changed

- Classic discovery (`startDiscovery`, discovery broadcasts, `cancelDiscovery`)
  now fills the existing selector with paired and unpaired devices.
- Rescanning retains prior results and the selected device. The app no longer
  automatically selects a paired accessory as the pairing target. Each unpaired
  result has a direct Pair & Connect action. Disabled scan/pair actions explain
  their prerequisites. Discovery can run before HID registration; the actual
  `createBond()` call still waits for confirmation. Pair requests are logged
  before controller guards so rejected actions have an observable reason.
- `createBond()` is gated on a confirmed HID registration; actual bond broadcasts
  drive progress. Pair & Connect continues only the user's selected initial
  operation. There is no connection retry loop or automatic reconnect.
- Activity `onStop` pauses input and releases held reports but no longer
  unregisters HID, closes the profile, discards bonding, or drops callbacks.
  This avoids app-triggered teardown when system dialogs stop the activity.
- Android/OEMs can still revoke HID registration. Such callbacks are logged even
  while a dialog obscures the activity. The lab attempts at most two registration
  recoveries per foreground visit, while visible and with a usable proxy. An
  outstanding registration request must finish or time out before another one
  is attempted. Pending bonding can continue after registration is confirmed.
- Established sessions are never automatically reconnected after registration
  loss. Input is cleared and a fresh manual connection is required. Actual
  background operation is not promised; destruction/reset performs full cleanup.
- Logs include discovery, actual discoverability, named bond states, registration
  throughout pairing, ACL events (separate from HID), connection direction,
  remote cached UUIDs, and queried/callback HID states. Missing cached UUIDs do
  not establish incompatibility. Repeated CONNECTING callbacks do not restart
  the 30-second deadline. No state is promoted to CONNECTED based on time alone.

## If bonding succeeds but HID still times out

The referenced projects describe stale Windows service discovery as a possible
cause, and KeyboardKu specifically documents phone-initiated pairing for some
HyperOS builds. These are troubleshooting leads, not proof of the cause on your
phone. See [Kontroller's Windows pairing notes](https://github.com/Kunelab/kontroller#pairing-with-a-windows-host)
and [KeyboardKu's Bluetooth setup](https://github.com/yoelkh/keyboardku#2a-connect-over-bluetooth).

Remove both old pairing records and repeat the phone-initiated sequence while
registration is confirmed. You can inspect Windows devices with this read-only
PowerShell command; it is provided for you and was not executed by the agent:

```powershell
Get-PnpDevice -PresentOnly |
    Where-Object InstanceId -like '*BTHENUM*' |
    Select-Object Status,Class,FriendlyName,InstanceId |
    Format-Table -AutoSize
```

Look for the phone's HID service (`00001124-0000-1000-8000-00805F9B34FB`) and
associated HIDClass devices. Other paired peripherals may also produce HID
rows, so correlate the phone's address/device properties. No matching phone HID
entry is a useful clue; it is not a reason to change report bytes blindly.

No foreground service, hidden API, reflection, dependency, descriptor changes,
or additional input features were added. Runtime success on this phone/PC remains
unverified until you build and test the revision.
