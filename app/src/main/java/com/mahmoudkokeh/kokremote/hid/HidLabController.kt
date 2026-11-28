// HID profile / callback flow and QoS adapted from Linkpad.
// Copyright (c) 2026 Devdas Kumar. MIT License; see assets/LINKPAD_LICENSE.txt.
package com.mahmoudkokeh.kokremote.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HostCategory { Desktop, Laptop, Phone, Tablet, Headphones, Speaker, Unknown }

// Classic Bluetooth Class of Device; never infer a category from a device name.
private fun hostCategory(device: BluetoothDevice): HostCategory = try {
    when (device.bluetoothClass?.deviceClass) {
        BluetoothClass.Device.COMPUTER_DESKTOP -> HostCategory.Desktop
        BluetoothClass.Device.COMPUTER_LAPTOP -> HostCategory.Laptop
        BluetoothClass.Device.PHONE_CELLULAR, BluetoothClass.Device.PHONE_SMART -> HostCategory.Phone
        0x011C -> HostCategory.Tablet // Bluetooth assigned minor class: tablet computer.
        BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
        BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
        BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES -> HostCategory.Headphones
        BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER -> HostCategory.Speaker
        else -> HostCategory.Unknown
    }
} catch (_: SecurityException) { HostCategory.Unknown }

data class PairedHost(val address: String, val name: String,
    val bondState: Int = BluetoothDevice.BOND_BONDED, val rssi: Int? = null,
    val seenThisScan: Boolean = false, val category: HostCategory = HostCategory.Unknown) {
    val bonded get() = bondState == BluetoothDevice.BOND_BONDED
}
enum class LinkState { IDLE, CONNECTING, CONNECTED, DISCONNECTING, DISCONNECTED }

data class SavedHost(val address: String, val name: String, val alias: String = "", val category: HostCategory = HostCategory.Unknown)

data class HidLabState(
    val hardware: Boolean? = null,
    val enabled: Boolean? = null,
    val connectPermission: Boolean = false,
    val advertisePermission: Boolean = false,
    val scanPermission: Boolean = false,
    val scanning: Boolean = false,
    val discoveryStarting: Boolean = false,
    val discoverability: String = "Not observed",
    val pairing: String = "No pairing in progress",
    val pairingAddress: String? = null,
    val connectionDiagnostic: String = "No attempt yet",
    val foreground: Boolean = false,
    val profile: String = "Not requested",
    val registered: Boolean = false,
    val connection: LinkState = LinkState.IDLE,
    val connectedName: String? = null,
    val connectedAddress: String? = null,
    val mouseSession: Long = 0,
    val targetName: String? = null,
    val targetAddress: String? = null,
    val attemptAddress: String? = null,
    val savedHosts: List<SavedHost> = emptyList(),
    val devices: List<PairedHost> = emptyList(),
    val message: String = "Grant Bluetooth permission to initialize the lab."
) {
    val inputReady get() = foreground && registered && connection == LinkState.CONNECTED
}

/**
 * Activity-owned foreground experiment. No service, reconnect loop, boot receiver, or persistent
 * connection. One worker serializes HID IPC, callbacks, encoding, timeouts, and cleanup.
 * start/stop track activity visibility. onStop releases input but does not unregister HID:
 * system permission/discoverability/pairing dialogs can stop the activity. Android may still
 * revoke registration; recovery is bounded and only attempted when the activity is visible.
 * Configuration changes retain the controller. Final activity destruction drains cleanup
 * and terminates the worker.
 */
@SuppressLint("MissingPermission")
class HidLabController(context: Context, val log: LabLog) {
    private val context = context.applicationContext
    private val preferences = context.applicationContext.getSharedPreferences("saved_hosts", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(HidLabState(savedHosts = loadSaved()))
    val state = mutableState.asStateFlow()
    private val worker = ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
        setContinueExistingPeriodicTasksAfterShutdownPolicy(false)
    }
    private var adapter: BluetoothAdapter? = null
    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var target: BluetoothDevice? = null
    private var active = false
    private var receiverRegistered = false
    private var profileRequested = false
    private var registrationRequested = false
    private var generation = 0L
    private var connectionRequest = 0L
    private var registrationPending = false
    private var registrationEpoch = 0L
    private var recoveryScheduled = false
    private var recoveryAttempts = 0
    private val seen = linkedMapOf<String, BluetoothDevice>()
    private val foundThisScan = mutableSetOf<String>()
    private val rssi = mutableMapOf<String, Int>()
    private val aclPeers = mutableSetOf<String>()
    private var pendingBond: BluetoothDevice? = null
    private var bondIssued = false
    private var bondOperation = 0L
    private var discoveryRequest = 0L
    private var rejectConnections = false
    private var inputFault = false
    private var cleaning = false
    private var keyboardLeds = byteArrayOf(0)
    private var quietSuccess = 0
    private var quietFailure = 0
    private var lastReportSummary = SystemClock.uptimeMillis()
    private var ticker: ScheduledFuture<*>? = null
    private val sender = HidReportSender(log, ::submitReport)
    private var nextMouseSession = 0L
    @Volatile private var computerWindow: Any? = null
    // Only the foreground screen and its main-looper sensor callbacks use this identity.
    internal class AirMouseStream(val session: Long)
    private var airMouseStream: AirMouseStream? = null
    @Volatile private var closed = false

    private fun loadSaved(): List<SavedHost> {
        val json = try { org.json.JSONArray(preferences.getString("devices", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        return (0 until json.length()).mapNotNull { i ->
            try {
                val item = json.getJSONObject(i)
                SavedHost(item.getString("address"), item.getString("name"), item.optString("alias"),
                    HostCategory.entries.firstOrNull { it.name == item.optString("category") } ?: HostCategory.Unknown)
            } catch (_: Exception) { null }
        }
    }

    private fun saveHosts(hosts: List<SavedHost>) {
        val json = org.json.JSONArray()
        hosts.forEach { json.put(org.json.JSONObject().put("address", it.address).put("name", it.name).put("alias", it.alias).put("category", it.category.name)) }
        preferences.edit().putString("devices", json.toString()).apply()
        mutableState.value = state.value.copy(savedHosts = hosts)
    }

    fun renameSaved(address: String, alias: String) = enqueue("Saved devices") {
        saveHosts(state.value.savedHosts.map { if (it.address == address) it.copy(alias = alias.trim()) else it })
    }

    fun removeSaved(address: String) = enqueue("Saved devices") {
        saveHosts(state.value.savedHosts.filterNot { it.address == address })
    }

    private fun enqueue(label: String, action: () -> Unit) {
        if (closed) return
        try {
            worker.execute { guarded(label, action) }
        } catch (_: RejectedExecutionException) { /* Activity already destroyed. */ }
    }

    private fun guarded(label: String, action: () -> Unit) {
        try { action() } catch (error: Exception) {
            log.write(label, "${error.javaClass.simpleName}: ${error.message}", LogLevel.ERROR)
            cleanup("$label failed: ${error.message ?: error.javaClass.simpleName}")
            if (error is SecurityException) {
                mutableState.value = state.value.copy(connectPermission = granted(Manifest.permission.BLUETOOTH_CONNECT),
                    advertisePermission = granted(Manifest.permission.BLUETOOTH_ADVERTISE), scanPermission = canScan(), enabled = null, devices = emptyList())
            }
        }
    }

    private fun later(delay: Long, label: String, action: () -> Unit) {
        if (!worker.isShutdown) worker.schedule({ guarded(label, action) }, delay, TimeUnit.MILLISECONDS)
    }

    private fun granted(permission: String) = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun canScan() = if (Build.VERSION.SDK_INT >= 31) granted(Manifest.permission.BLUETOOTH_SCAN)
        else ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun refreshEnvironment() {
        adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val connect = granted(Manifest.permission.BLUETOOTH_CONNECT)
        val enabled = if (connect) adapter?.isEnabled == true else null
        mutableState.value = mutableState.value.copy(hardware = adapter != null, enabled = enabled,
            connectPermission = connect, advertisePermission = granted(Manifest.permission.BLUETOOTH_ADVERTISE), scanPermission = canScan())
        log.write("Bluetooth", "Adapter available=${adapter != null}; enabled=${enabled ?: "permission required"}; CONNECT=$connect")
    }

    fun start() = enqueue("Lifecycle") {
        val returning = !active
        active = true
        if (returning) recoveryAttempts = 0
        startClock()
        var session = state.value.mouseSession
        val previousHost = host
        if (returning && previousHost != null && state.value.registered &&
            state.value.connection == LinkState.CONNECTED && !inputFault
        ) {
            val observed = hid?.getConnectionState(previousHost)
            if (observed == BluetoothProfile.STATE_CONNECTED) session = openMouseSession()
            else if (observed != null) observeConnectionState(previousHost, observed, "getConnectionState query on foreground")
        }
        mutableState.value = mutableState.value.copy(foreground = true, mouseSession = session)
        log.write("Lifecycle", "Lab foreground; initializing session")
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
                addAction(BluetoothDevice.ACTION_UUID)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
        refreshEnvironment()
        refreshDiscoverability()
        initialize()
    }

    fun permissionsChanged() = enqueue("Permission") {
        refreshEnvironment()
        refreshDiscoverability()
        if (!state.value.connectPermission) cleanup("Bluetooth permission denied")
        if (active) initialize()
    }

    fun systemError(component: String, error: Exception) = enqueue(component) {
        val message = "${error.javaClass.simpleName}: ${error.message}"
        log.write(component, message, LogLevel.ERROR)
        mutableState.value = state.value.copy(message = "$component failed: $message")
    }

    private fun initialize() {
        if (!active) return
        if (Build.VERSION.SDK_INT < 28) {
            mutableState.value = state.value.copy(profile = "Unsupported: Android 9+ required", message = "HID Device API requires Android 9 or newer.")
            return
        }
        if (!state.value.connectPermission || state.value.hardware != true || state.value.enabled != true) {
            mutableState.value = state.value.copy(message = when {
                state.value.hardware != true -> "Bluetooth hardware is unavailable."
                !state.value.connectPermission -> "Grant Bluetooth CONNECT permission."
                else -> "Enable Bluetooth, then initialize the HID profile."
            })
            return
        }
        refreshPairedInternal()
        if (hid != null) {
            if (!state.value.registered && !registrationPending) recoverRegistration()
            else if (state.value.registered) continueBond()
            return
        }
        if (profileRequested) return
        profileRequested = true
        val session = ++generation
        mutableState.value = state.value.copy(profile = "Acquiring", message = "Requesting HID Device profile...")
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile != BluetoothProfile.HID_DEVICE) return
                if (closed) {
                    try { adapter?.closeProfileProxy(profile, proxy) } catch (_: Exception) { }
                    return
                }
                enqueue("HID") {
                    if (session != generation) {
                        adapter?.closeProfileProxy(profile, proxy)
                        return@enqueue
                    }
                    hid = proxy as? BluetoothHidDevice
                    if (hid == null) {
                        fail("HID", "Unexpected HID proxy type")
                        return@enqueue
                    }
                    log.write("HID", "Profile acquired through onServiceConnected; visible=$active; registration waits until visible")
                    mutableState.value = state.value.copy(profile = "Available (callback confirmed)")
                    register(session)
                }
            }

            override fun onServiceDisconnected(profile: Int) = enqueue("HID") {
                if (profile == BluetoothProfile.HID_DEVICE && session == generation) {
                    log.write("HID", "Profile service disconnected", LogLevel.WARNING)
                    cleanup("HID profile service lost. Reset Session to retry.")
                }
            }
        }
        val accepted = adapter!!.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE)
        log.write("HID", "getProfileProxy request accepted=$accepted (not profile confirmation)")
        if (!accepted) {
            cleanup("HID Device profile unavailable or request rejected. Reset Session to retry.")
            mutableState.value = state.value.copy(profile = "Unavailable / request rejected")
            return
        }
        later(8000, "HID") {
            if (generation == session && hid == null) {
                cleanup("HID profile acquisition timed out. Reset Session to retry.")
                mutableState.value = state.value.copy(profile = "Acquisition timed out")
            }
        }
    }

    private fun register(session: Long) {
        val proxy = hid ?: return
        if (!active || registrationPending || state.value.registered) return
        val qos = BluetoothHidDeviceAppQosSettings(BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            6000, 1024, 10000, 11250, 11250)
        val sdp = BluetoothHidDeviceAppSdpSettings(HidDescriptors.SDP_NAME, HidDescriptors.SDP_DESCRIPTION,
            HidDescriptors.SDP_PROVIDER, HidDescriptors.SUBCLASS, HidDescriptors.COMBINED_DESCRIPTOR)
        val epoch = ++registrationEpoch
        val callbackExecutor = Executor { task -> enqueue("HID callback") {
            // Keep observing callbacks while system dialogs obscure the activity.
            if (generation == session && registrationEpoch == epoch) task.run()
        } }
        registrationRequested = true
        registrationPending = true
        val accepted = proxy.registerApp(sdp, qos, qos, callbackExecutor, callback())
        log.write("HID", "registerApp request accepted=$accepted; waiting for onAppStatusChanged")
        mutableState.value = state.value.copy(message = "HID registration requested; waiting for callback.")
        if (!accepted) {
            registrationPending = false
            log.write("HID", "Registration request rejected; bounded foreground recovery will be attempted", LogLevel.WARNING)
            recoverRegistration()
            return
        }
        later(8000, "HID") {
            if (generation == session && registrationEpoch == epoch && registrationPending) {
                // Do not overlap an unconfirmed registration with another request.
                fail("HID", "Registration callback timed out. Reset Session to retry.")
            }
        }
    }

    private fun recoverRegistration() {
        if (!active || hid == null || state.value.registered || registrationPending || recoveryScheduled) return
        if (recoveryAttempts >= 2) {
            mutableState.value = state.value.copy(message = "HID registration recovery failed. Keep app visible, close other HID apps, then Reset Session.")
            log.write("HID", "Foreground registration recovery exhausted (2 attempts); no background guarantee", LogLevel.ERROR)
            return
        }
        recoveryScheduled = true
        val session = generation
        later(750, "HID recovery") {
            if (session != generation) return@later
            recoveryScheduled = false
            if (active && !state.value.registered && !registrationPending && state.value.connectPermission && state.value.enabled == true) {
                recoveryAttempts++
                log.write("HID", "Foreground registration recovery attempt $recoveryAttempts/2; pending bond=${pendingBond?.address}")
                register(session)
            }
        }
    }

    fun refreshPaired() = enqueue("Bluetooth") {
        refreshEnvironment()
        refreshDiscoverability()
        if (active) initialize() else refreshPairedInternal()
    }

    private fun refreshPairedInternal() {
        if (!state.value.connectPermission) return
        val bonded = adapter?.bondedDevices.orEmpty()
        bonded.forEach { seen[it.address] = it }
        val devices = seen.values.map {
            PairedHost(it.address, it.name ?: "Unnamed device", it.bondState, rssi[it.address], it.address in foundThisScan, hostCategory(it))
        }.sortedWith(compareByDescending<PairedHost> { it.bonded }.thenBy { it.name.lowercase() })
        mutableState.value = state.value.copy(devices = devices)
        log.write("Bluetooth", "Device list: bonded=${devices.count { it.bonded }}, unpaired=${devices.count { !it.bonded }}")
    }

    private fun refreshDiscoverability() {
        if (adapter == null || !canScan() || !state.value.connectPermission) return
        val mode = adapter!!.scanMode
        val label = when (mode) {
            BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE -> "Discoverable (platform confirmed)"
            BluetoothAdapter.SCAN_MODE_CONNECTABLE -> "Connectable, not discoverable"
            BluetoothAdapter.SCAN_MODE_NONE -> "Not connectable/discoverable"
            else -> "Unknown scan mode $mode"
        }
        if (label != state.value.discoverability) log.write("Discoverability", label)
        mutableState.value = state.value.copy(discoverability = label)
    }

    fun startDiscovery() = enqueue("Discovery") {
        refreshEnvironment()
        if (!active || !canScan() || !state.value.connectPermission || state.value.enabled != true) {
            fail("Discovery", "Keep the lab visible, grant CONNECT/SCAN permissions, and enable Bluetooth before scanning.", false)
            return@enqueue
        }
        if (pendingBond != null || state.value.connection in listOf(LinkState.CONNECTING, LinkState.CONNECTED, LinkState.DISCONNECTING)) {
            fail("Discovery", "Finish/disconnect the current pairing or connection before scanning.", false)
            return@enqueue
        }
        if (state.value.discoveryStarting) return@enqueue
        if (adapter!!.isDiscovering) {
            log.write("Discovery", "Classic discovery already active")
            mutableState.value = state.value.copy(scanning = true)
            return@enqueue
        }
        // Retain previously found hosts: a later scan may not rediscover the same computer.
        // Rows identify cached results, so retaining them does not claim current reachability.
        foundThisScan.clear()
        log.write("Discovery", "Starting scan; retaining ${seen.size} known devices; prior unpaired results remain selectable")
        refreshPairedInternal()
        val accepted = adapter!!.startDiscovery()
        val discovering = accepted && adapter!!.isDiscovering
        val scanRequest = ++discoveryRequest
        log.write("Discovery", "startDiscovery request accepted=$accepted; waiting for discovery broadcasts; HID registered=${state.value.registered}")
        mutableState.value = state.value.copy(scanning = discovering, discoveryStarting = accepted && !discovering,
            message = if (accepted) "Searching for Classic Bluetooth computers. Keep Windows Bluetooth settings open."
                else "Classic discovery request rejected. Check scan permission; Android 9–11 may require Location enabled.")
        val session = generation
        later(20000, "Discovery") {
            if (session == generation && scanRequest == discoveryRequest &&
                (state.value.scanning || state.value.discoveryStarting)) stopDiscoveryInternal()
        }
    }

    fun stopDiscovery() = enqueue("Discovery") { stopDiscoveryInternal() }

    private fun stopDiscoveryInternal() {
        ++discoveryRequest
        if (canScan() && (state.value.discoveryStarting || adapter?.isDiscovering == true))
            log.write("Discovery", "cancelDiscovery request accepted=${adapter?.cancelDiscovery()}")
        mutableState.value = state.value.copy(scanning = false, discoveryStarting = false)
    }

    fun pair(address: String) = enqueue("Pairing") {
        mutableState.value = state.value.copy(attemptAddress = address)
        log.write("Pairing", "Pair & Connect action received for $address; visible=$active; " +
            "registered=${state.value.registered}; connection=${state.value.connection}; pending=${pendingBond?.address ?: "none"}")
        if (!state.value.connectPermission || state.value.enabled != true) {
            fail("Pairing", "Grant Bluetooth CONNECT permission and enable Bluetooth before pairing.", false)
            return@enqueue
        }
        if (!active || state.value.connection in listOf(LinkState.CONNECTING, LinkState.CONNECTED, LinkState.DISCONNECTING) || pendingBond != null) {
            fail("Pairing", "Finish the current operation before starting another pairing.", false)
            return@enqueue
        }
        val device = adapter?.getRemoteDevice(address) ?: run {
            fail("Pairing", "Bluetooth adapter is unavailable; no pairing request was sent.", false)
            return@enqueue
        }
        pendingBond = device
        bondIssued = false
        val operation = ++bondOperation
        rejectConnections = false
        mutableState.value = state.value.copy(pairingAddress = address, targetAddress = address, targetName = device.name ?: "Unnamed device", pairing = bondName(device.bondState),
            message = "Phone-initiated pairing requested; waiting for confirmed HID registration.")
        log.write("Pairing", "Selected ${device.name ?: address}; ${bondName(device.bondState)}; HID registered=${state.value.registered}")
        if (state.value.registered) continueBond() else initialize()
        later(60000, "Pairing") {
            if (operation == bondOperation && pendingBond?.address == address) {
                log.write("Pairing", "Pairing/registration wait timed out; actual bond=${bondName(device.bondState)}; HID registered=${state.value.registered}", LogLevel.ERROR)
                pendingBond = null; bondIssued = false
                mutableState.value = state.value.copy(pairingAddress = null, pairing = bondName(device.bondState),
                    message = "Pairing wait timed out. Check/dismiss system pairing prompts and confirm the codes on Windows. No hidden bond cancellation was used.")
            }
        }
    }

    private fun continueBond() {
        val device = pendingBond ?: return
        if (!active || !state.value.registered || registrationPending) {
            log.write("Pairing", "Waiting: visible=$active, HID registered=${state.value.registered}; no bonding/connect API called")
            return
        }
        when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> {
                pendingBond = null; bondIssued = false; ++bondOperation
                mutableState.value = state.value.copy(pairingAddress = null, pairing = "BOND_BONDED — ${device.name ?: device.address}")
                requestConnection(device) // Continuation of the user's Pair & Connect, not reconnect.
            }
            BluetoothDevice.BOND_BONDING -> {
                mutableState.value = state.value.copy(pairing = "BOND_BONDING — confirm codes on both devices")
                log.write("Pairing", "Already BOND_BONDING; waiting for actual bond callback; HID registered=true")
            }
            BluetoothDevice.BOND_NONE -> {
                if (bondIssued) return
                stopDiscoveryInternal()
                bondIssued = true
                log.write("Pairing", "Calling public createBond(); HID registration confirmed=true; host=${device.name ?: device.address}")
                val accepted = device.createBond()
                log.write("Pairing", "createBond request accepted=$accepted; not a confirmed bond")
                if (!accepted) {
                    pendingBond = null; bondIssued = false; ++bondOperation
                    mutableState.value = state.value.copy(pairingAddress = null, message = "System rejected the pairing request. Remove stale pairing records on both sides and retry.")
                } else mutableState.value = state.value.copy(pairing = "Bond requested; awaiting BOND_BONDING/BOND_BONDED callback",
                    message = "Confirm the matching pairing codes on the phone and Windows. Keep Kok Remote open.")
            }
        }
    }

    private fun bondName(value: Int) = when (value) {
        BluetoothDevice.BOND_NONE -> "BOND_NONE"
        BluetoothDevice.BOND_BONDING -> "BOND_BONDING"
        BluetoothDevice.BOND_BONDED -> "BOND_BONDED"
        else -> "UNKNOWN_BOND($value)"
    }

    private fun logUuids(device: BluetoothDevice) {
        try {
            log.write("SDP", "Remote cached UUIDs for ${device.name ?: device.address}: ${device.uuids?.joinToString() ?: "not available"}; absence is not proof of unsupported HID")
        } catch (error: Exception) {
            log.write("SDP", "Remote UUID cache unavailable: ${error.javaClass.simpleName}: ${error.message}", LogLevel.WARNING)
        }
    }

    fun connect(address: String) = enqueue("Connection") {
        mutableState.value = state.value.copy(attemptAddress = address)
        if (pendingBond != null) {
            fail("Connection", "Wait for the current Pair & Connect operation to complete.", false)
            return@enqueue
        }
        val device = adapter?.getRemoteDevice(address) ?: return@enqueue
        requestConnection(device)
    }

    private fun requestConnection(device: BluetoothDevice) {
        if (!active || !state.value.registered || hid == null) {
            fail("Connection", "HID registration is not ready. Grant permission / enable Bluetooth / Reset Session.", false)
            return
        }
        if (state.value.connection in listOf(LinkState.CONNECTING, LinkState.CONNECTED, LinkState.DISCONNECTING)) {
            log.write("Connection", "Connect ignored: session already has a host or pending operation", LogLevel.WARNING)
            return
        }
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            fail("Pairing", "Select the unpaired computer and use Pair & Connect inside Kok Remote.", false)
            return
        }
        stopDiscoveryInternal() // Classic discovery must not contend with a bond/HID connection.
        rejectConnections = false
        inputFault = false
        target = device
        val request = ++connectionRequest
        val session = generation
        val started = SystemClock.uptimeMillis()
        mutableState.value = state.value.copy(connection = LinkState.CONNECTING, targetAddress = device.address, targetName = device.name ?: "Unnamed device",
            message = "Outgoing HID connection to ${device.name ?: device.address}; waiting up to 30 seconds.")
        logUuids(device)
        val observed = connectionSnapshot(device, started)
        if (observed == BluetoothProfile.STATE_CONNECTED) {
            observeConnectionState(device, observed, "getConnectionState query")
            return
        }
        if (observed == BluetoothProfile.STATE_CONNECTING) {
            log.write("Connection", "Platform already CONNECTING; observing without a duplicate outgoing connect request")
            watchConnection(device, session, request, started)
            return
        }
        val accepted = hid!!.connect(device)
        log.write("Connection", "connect(${device.name ?: device.address}) request accepted=$accepted; not a confirmed connection")
        if (!accepted) {
            // A host can initiate HID while the outgoing request is rejected. Observe the
            // same intended host until the normal deadline before declaring failure.
            log.write("Connection", "Outgoing request rejected; observing possible host-initiated connection", LogLevel.WARNING)
        }
        watchConnection(device, session, request, started)
    }

    private fun connectionSnapshot(device: BluetoothDevice, started: Long): Int? {
        val observed = hid?.getConnectionState(device)
        val elapsed = (SystemClock.uptimeMillis() - started) / 1000
        val snapshot = "${elapsed}s/30s; HID=${observed?.let(::stateName) ?: "proxy unavailable"}; " +
            "${bondName(device.bondState)}; ACL=${if (device.address in aclPeers) "connected broadcast observed" else "not observed"}; " +
            "registered=${state.value.registered}; visible=$active"
        mutableState.value = state.value.copy(connectionDiagnostic = snapshot)
        log.write("Connection snapshot", snapshot)
        return observed
    }

    private fun watchConnection(device: BluetoothDevice, session: Long, request: Long, started: Long) {
        later(5000, "Connection watchdog") {
            if (session != generation || request != connectionRequest ||
                target?.address != device.address || state.value.connection != LinkState.CONNECTING) return@later
            val observed = connectionSnapshot(device, started)
            if (observed == BluetoothProfile.STATE_CONNECTED && state.value.registered) {
                observeConnectionState(device, observed, "getConnectionState query")
            } else if (SystemClock.uptimeMillis() - started >= 30_000L) {
                log.write("Connection", "HID connection timed out after 30s. ${state.value.connectionDiagnostic}. " +
                    "Windows may have a stale HID service record; this is a possibility, not a confirmed cause.", LogLevel.ERROR)
                // Retain registration while requesting disconnection, allowing another explicit attempt.
                disconnectInternal()
                mutableState.value = state.value.copy(message = "HID connection timed out after 30 seconds. Copy Logs; remove stale bonds on both devices and pair from the phone with HID registered.")
            } else watchConnection(device, session, request, started)
        }
    }

    private fun observeConnectionState(device: BluetoothDevice, newState: Int, evidence: String) {
        val incoming = target?.address != device.address && host?.address != device.address
        log.write("Connection", "$evidence ${device.name ?: device.address}: ${stateName(newState)}; " +
            "direction=${if (incoming) "incoming/host initiated" else "outgoing/current host"}; HID registered=${state.value.registered}")
        val current = host ?: target ?: pendingBond
        if (newState != BluetoothProfile.STATE_DISCONNECTED &&
            (rejectConnections || !state.value.registered || (current != null && current.address != device.address) ||
                (current == null && state.value.savedHosts.none { it.address == device.address }))) {
            log.write("Connection", "Rejecting cancelled/unregistered/second-host connection; disconnect accepted=${hid?.disconnect(device)}", LogLevel.WARNING)
            return
        }
        if (current != null && current.address != device.address) return
        when (newState) {
            BluetoothProfile.STATE_CONNECTING -> {
                invalidateMouseSession()
                val alreadyWatching = target?.address == device.address && state.value.connection == LinkState.CONNECTING
                target = device
                mutableState.value = state.value.copy(connection = LinkState.CONNECTING, targetAddress = device.address, targetName = device.name ?: "Unnamed device",
                    message = "Platform reports CONNECTING; waiting up to 30 seconds. Keep the lab open.")
                if (!alreadyWatching) {
                    val started = SystemClock.uptimeMillis()
                    val request = ++connectionRequest
                    connectionSnapshot(device, started)
                    watchConnection(device, generation, request, started)
                }
            }
            BluetoothProfile.STATE_CONNECTED -> {
                if (host?.address == device.address && state.value.connection == LinkState.CONNECTED) return
                ++connectionRequest; ++bondOperation
                pendingBond = null; bondIssued = false
                host = device; target = null; inputFault = false
                val existing = state.value.savedHosts.firstOrNull { it.address == device.address }
                val saved = SavedHost(device.address, device.name ?: "Unnamed device", existing?.alias ?: "", hostCategory(device))
                saveHosts(state.value.savedHosts.filterNot { it.address == device.address } + saved)
                sender.clear()
                if (active) sender.releaseAll()
                val session = if (active && !inputFault) openMouseSession() else 0L
                mutableState.value = state.value.copy(connection = LinkState.CONNECTED, connectedName = device.name ?: "Unnamed device", connectedAddress = device.address, targetName = device.name ?: "Unnamed device",
                    mouseSession = session,
                    pairingAddress = null, connectionDiagnostic = "STATE_CONNECTED confirmed by $evidence",
                    message = "Connection confirmed by $evidence. Test host input to confirm delivery.")
            }
            BluetoothProfile.STATE_DISCONNECTING -> {
                val alreadyDisconnecting = state.value.connection == LinkState.DISCONNECTING
                invalidateMouseSession()
                sender.clear()
                mutableState.value = state.value.copy(connection = LinkState.DISCONNECTING, message = "Platform reports DISCONNECTING.")
                if (!alreadyDisconnecting) watchDisconnection(device, generation, ++connectionRequest)
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                // During an attempt this can be the outgoing leg failing while the host
                // is starting its own connection; the watchdog reconciles the final state.
                if (target?.address == device.address && state.value.connection == LinkState.CONNECTING) {
                    log.write("Connection", "Disconnected callback during attempt; observing until deadline", LogLevel.WARNING)
                } else disconnected("Platform confirms DISCONNECTED. Reconnect manually or allow the computer to initiate HID.")
            }
        }
    }

    fun disconnect() = enqueue("Connection") { disconnectInternal() }

    private fun disconnectInternal() {
        invalidateMouseSession()
        rejectConnections = true
        pendingBond = null; bondIssued = false; ++bondOperation
        mutableState.value = state.value.copy(pairingAddress = null)
        val request = ++connectionRequest
        val device = host ?: target
        if (device == null || hid == null) {
            sender.clear()
            mutableState.value = state.value.copy(connection = LinkState.DISCONNECTED, targetName = null, targetAddress = null)
            log.write("Connection", "No current host to disconnect")
            return
        }
        sender.releaseAll()
        mutableState.value = state.value.copy(connection = LinkState.DISCONNECTING,
            message = "Disconnect requested; awaiting platform callback.")
        val accepted = hid!!.disconnect(device)
        log.write("Connection", "disconnect request accepted=$accepted; not a confirmed disconnection")
        if (!accepted) {
            fail("Connection", "Disconnect request rejected. Session resources released; check host state.")
            return
        }
        watchDisconnection(device, generation, request)
    }

    private fun watchDisconnection(device: BluetoothDevice, session: Long, request: Long) {
        later(5000, "Connection") {
            if (session == generation && request == connectionRequest && state.value.connection == LinkState.DISCONNECTING) {
                val observed = hid?.getConnectionState(device)
                log.write("Connection", "Disconnect verification query: ${observed?.let(::stateName) ?: "proxy unavailable"}")
                if (observed == BluetoothProfile.STATE_DISCONNECTED)
                    observeConnectionState(device, observed, "getConnectionState query")
                else fail("Connection", "Disconnect was not confirmed. Session released; verify Windows state.")
            }
        }
    }

    fun key(key: HidKeyCode) = input("Keyboard") { sender.key(key) }
    fun testText() = input("Keyboard") { sender.text("Hello from Kok Remote") }
    fun click(mask: Int) = input("Mouse") { sender.click(mask) }
    fun scroll(delta: Int) = input("Mouse") { sender.scroll(delta) }
    fun drag(down: Boolean) = input("Mouse") { sender.drag(down) }
    fun releaseInputs() = enqueue("Input") {
        if (host != null && state.value.registered) sender.releaseAll() else sender.clear()
    }

    fun move(dx: Float, dy: Float) {
        if (state.value.inputReady && !closed && dx.isFinite() && dy.isFinite()) sender.queueMove(dx, dy)
    }

    private fun openMouseSession(): Long = (++nextMouseSession).also(sender::setComputerSession)

    private fun invalidateMouseSession() {
        sender.setComputerSession(0)
        mutableState.value = state.value.copy(mouseSession = 0)
    }

    fun computerMotion(session: Long, dx: Float, dy: Float, wheel: Float, pan: Float) {
        if (!closed && computerWindow != null) sender.queueComputerMotion(session, dx, dy, wheel, pan)
    }

    fun setComputerWindowActive(active: Boolean) {
        if (active == (computerWindow != null)) return
        computerWindow = if (active) Any() else null
        if (!active) {
            airMouseStream?.let(::stopAirMouseMotion)
            cancelComputerMouse(state.value.mouseSession)
            enqueue("Keyboard") {
                val connection = if (state.value.inputReady && !inputFault) state.value.mouseSession else 0L
                sender.cancelUnfocusedKeyboard(connection, ::keyboardReady)
            }
        }
    }

    internal fun startAirMouseMotion(session: Long): AirMouseStream? {
        if (!airMouseReady(session)) return null
        sender.discardComputerMotion(session)
        return AirMouseStream(session).also { airMouseStream = it }
    }

    internal fun queueAirMouseMotion(stream: AirMouseStream, dx: Float, dy: Float): Boolean {
        if (stream !== airMouseStream || !airMouseReady(stream.session)) return false
        if (dx != 0f || dy != 0f) sender.queueComputerMotion(stream.session, dx, dy, 0f, 0f)
        return true
    }

    internal fun resetAirMouseMotion(stream: AirMouseStream) {
        if (stream === airMouseStream) sender.discardComputerMotion(stream.session)
    }

    internal fun stopAirMouseMotion(stream: AirMouseStream) {
        if (stream !== airMouseStream) return
        airMouseStream = null
        sender.discardComputerMotion(stream.session)
    }

    private fun airMouseReady(session: Long): Boolean {
        val current = state.value
        return !closed && session != 0L && computerWindow != null &&
            current.inputReady && current.mouseSession == session
    }

    internal fun openKeyboardInput(connection: Long): KeyboardInput? {
        val window = computerWindow ?: return null
        val current = state.value
        if (closed || connection == 0L || current.mouseSession != connection || !current.inputReady) return null
        return KeyboardInput(connection, window)
    }

    internal fun submitKeyboard(
        owner: KeyboardInput, strokes: List<KeyboardStroke>, bulk: Boolean = false, repeat: Boolean = false,
        pendingLimit: Int = if (repeat) 1 else 32,
    ): Boolean {
        val current = state.value
        if (closed || owner.closed || owner.window !== computerWindow || owner.connection != current.mouseSession ||
            !current.inputReady || strokes.isEmpty() || strokes.size > MAX_KEYBOARD_TEXT
        ) return false
        val accepted = if (bulk) owner.beginSubmission() else owner.reserve(strokes.size, pendingLimit)
        if (!accepted) return false
        enqueue("Keyboard") {
            if (keyboardReady(owner) && (!bulk || !owner.cancelRequested)) {
                sender.computerKeys(owner, strokes, bulk)
            } else if (bulk) {
                owner.finishSubmission(KeyboardSubmission.Cancelled)
            } else {
                owner.completeKeys(strokes.size)
            }
        }
        return true
    }

    internal fun cancelKeyboard(owner: KeyboardInput, leaving: Boolean = false) {
        if (leaving) {
            if (!owner.close()) return
        } else owner.requestCancel()
        enqueue("Keyboard") {
            sender.cancelKeyboard(owner, KeyboardSubmission.Cancelled,
                release = owner.connection == state.value.mouseSession && state.value.inputReady && !inputFault)
        }
    }

    private fun keyboardReady(owner: KeyboardInput): Boolean =
        !owner.closed && owner.window === computerWindow && owner.connection == state.value.mouseSession &&
            state.value.inputReady && !inputFault

    fun computerClick(session: Long, button: MouseButtonMask) =
        computerEdge(session) { sender.computerTap(button) }

    fun computerButtons(session: Long, mask: Int, discardMotion: Boolean = false) =
        computerEdge(session, discardMotion) { sender.setMouseButtons(mask) }

    // Keep movement ordered at gesture boundaries and end any previous synthetic click.
    fun beginComputerMotion(session: Long) = computerEdge(session) { sender.endTapBeforeMotion() }

    fun cancelComputerMouse(session: Long) =
        computerEdge(session, discardMotion = true, allowUnfocused = true) { sender.cancelComputerMouse() }

    private fun computerEdge(
        session: Long,
        discardMotion: Boolean = false,
        allowUnfocused: Boolean = false,
        action: () -> Unit,
    ) {
        val window = computerWindow
        if (!allowUnfocused && window == null) return
        sender.stageComputerEdge(session, discardMotion, { enqueue("Mouse", it) },
            { (allowUnfocused || window === computerWindow) &&
                state.value.mouseSession == session && state.value.inputReady && !inputFault },
            action)
    }

    private fun input(category: String, action: () -> Unit) = enqueue(category) {
        if (state.value.inputReady && !inputFault) action()
        else log.write(category, "Input ignored: no registered, foreground, connected host", LogLevel.WARNING)
    }

    private fun submitReport(id: Byte, bytes: ByteArray, quiet: Boolean): Boolean {
        if (inputFault && !cleaning) return false
        val proxy = hid ?: return false
        val device = host ?: return false
        val result = try {
            proxy.sendReport(device, id.toInt(), bytes)
        } catch (error: Exception) {
            log.write("Report", "sendReport id=$id: ${error.javaClass.simpleName}: ${error.message}", LogLevel.ERROR)
            false
        }
        if (quiet) {
            if (result) quietSuccess++ else quietFailure++
        } else log.write("Report", "sendReport id=$id bytes=${bytes.size} submitted=$result; host delivery unconfirmed",
            if (result) LogLevel.INFO else LogLevel.ERROR)
        if (!result && !inputFault && !cleaning) {
            inputFault = true
            invalidateMouseSession()
            enqueue("Report") {
                if (inputFault && host != null) fail("Report", "HID report submission failed. Input stopped; reset and reconnect manually.")
            }
        }
        return result
    }

    private fun callback() = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            registrationPending = false
            log.write("HID", "onAppStatusChanged registered=$registered; plugged=${pluggedDevice?.address ?: "none"}; " +
                "visible=$active; pendingBond=${pendingBond?.address ?: "none"}; pairing=${state.value.pairing}",
                if (registered) LogLevel.INFO else LogLevel.WARNING)
            mutableState.value = state.value.copy(registered = registered,
                message = if (registered) "HID registration confirmed. Pair or select a host, then Connect."
                    else "HID registration lost. Keep app visible; close other HID apps and Reset Session.")
            if (!registered) {
                invalidateMouseSession()
                ++connectionRequest
                sender.clear(); host = null; target = null
                mutableState.value = state.value.copy(connection = LinkState.DISCONNECTED, connectedName = null, connectedAddress = null,
                    message = "Platform revoked HID registration. Pairing is paused until registration is confirmed again; return to Kok Remote.")
                recoverRegistration()
            } else {
                continueBond()
                if (pluggedDevice != null && hid?.getConnectionState(pluggedDevice) == BluetoothProfile.STATE_CONNECTED)
                    observeConnectionState(pluggedDevice, BluetoothProfile.STATE_CONNECTED, "getConnectionState query after registration")
            }
            // Only a pending user-selected Pair & Connect may continue; no reconnect is initiated.
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, newState: Int) {
            if (device == null) return
            observeConnectionState(device, newState, "onConnectionStateChanged callback")
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice?) {
            if (device?.address != host?.address && device?.address != target?.address) return
            log.write("Connection", "onVirtualCableUnplug", LogLevel.WARNING)
            disconnected("Host unplugged the HID connection. Reconnect manually.")
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            if (device == null) return
            val payload = when {
                type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == HidDescriptors.REPORT_ID_KEYBOARD -> sender.keyboardReport.copyOf()
                type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == HidDescriptors.REPORT_ID_MOUSE -> sender.mouseReport.copyOf().also {
                    // Relative motion must not be replayed when the host polls current state.
                    for (i in 1..4) it[i] = 0
                }
                type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == HidDescriptors.REPORT_ID_CONSUMER -> ByteArray(2)
                type == BluetoothHidDevice.REPORT_TYPE_OUTPUT && id == HidDescriptors.REPORT_ID_KEYBOARD -> keyboardLeds
                else -> null
            }
            if (payload == null) {
                log.write("HID", "GET_REPORT unsupported type=$type id=$id; error submitted=${hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)}", LogLevel.WARNING)
            } else log.write("HID", "GET_REPORT type=$type id=$id buffer=$bufferSize bytes=${payload.size}; reply submitted=${hid?.replyReport(device, type, id, payload)}")
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            if (device == null) return
            val valid = type == BluetoothHidDevice.REPORT_TYPE_OUTPUT && id == HidDescriptors.REPORT_ID_KEYBOARD && data?.size == 1
            if (valid) keyboardLeds = data!!.copyOf()
            val response = if (valid) BluetoothHidDevice.ERROR_RSP_SUCCESS else BluetoothHidDevice.ERROR_RSP_INVALID_PARAM
            log.write("HID", "SET_REPORT type=$type id=$id valid=$valid; handshake submitted=${hid?.reportError(device, response)}")
        }

        override fun onInterruptData(device: BluetoothDevice?, reportId: Byte, data: ByteArray?) {
            if (reportId == HidDescriptors.REPORT_ID_KEYBOARD && data?.size == 1) keyboardLeds = data.copyOf()
            log.write("HID", "Interrupt output id=$reportId bytes=${data?.size ?: 0}")
        }

        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
            log.write("HID", "onSetProtocol mode=$protocol")
            if (protocol != BluetoothHidDevice.PROTOCOL_REPORT_MODE)
                fail("HID", "Host requested boot protocol; this lab supports report protocol only.")
        }
    }

    private fun disconnected(message: String) {
        ++connectionRequest
        invalidateMouseSession()
        // Incoming HID is allowed unless the user explicitly cancelled/disconnected it.
        sender.clear(); host = null; target = null
        mutableState.value = state.value.copy(connection = LinkState.DISCONNECTED, connectedName = null, connectedAddress = null, message = message)
    }

    private fun fail(component: String, message: String, stopSession: Boolean = true) {
        log.write(component, message, LogLevel.ERROR)
        if (stopSession) cleanup(message)
        mutableState.value = state.value.copy(message = message)
    }

    private fun cleanup(reason: String) {
        cleaning = true
        invalidateMouseSession()
        ++generation; ++connectionRequest
        ++registrationEpoch; ++bondOperation
        pendingBond = null; bondIssued = false
        recoveryScheduled = false; registrationPending = false
        log.write("Lifecycle", "Releasing session resources: $reason")
        try {
            cleanupCall("stopDiscovery") { stopDiscoveryInternal() }
            if (Build.VERSION.SDK_INT >= 28) {
                // Release before disconnect/unregister, with limited retries if submission fails.
                repeat(if (inputFault) 3 else 1) { sender.releaseAll() }
                val proxy = hid
                val device = host ?: target
                cleanupCall("disconnect") { if (device != null && proxy != null) log.write("Connection", "Cleanup disconnect request accepted=${proxy.disconnect(device)}") }
                cleanupCall("unregisterApp") { if (registrationRequested && proxy != null) log.write("HID", "Cleanup unregister request accepted=${proxy.unregisterApp()}") }
                cleanupCall("closeProfileProxy") { if (proxy != null) adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy) }
            }
        } finally {
            sender.clear(); host = null; target = null; hid = null
            profileRequested = false; registrationRequested = false; rejectConnections = false
            inputFault = false; keyboardLeds = byteArrayOf(0)
            aclPeers.clear()
            mutableState.value = state.value.copy(profile = "Session closed", registered = false,
                connection = LinkState.IDLE, connectedName = null, connectedAddress = null, pairingAddress = null, message = reason)
            cleaning = false
            log.write("Lifecycle", "Local HID resources released; host-side disconnect requires callback/host observation")
        }
    }

    private fun cleanupCall(label: String, action: () -> Unit) {
        try { action() } catch (error: Exception) {
            log.write("Cleanup", "$label: ${error.javaClass.simpleName}: ${error.message}", LogLevel.WARNING)
        }
    }

    fun reset() = enqueue("Lifecycle") {
        cleanup("Session reset; all pending input discarded.")
        recoveryAttempts = 0
        refreshEnvironment()
        if (active) initialize()
    }

    fun stop() = enqueue("Lifecycle") {
        active = false
        invalidateMouseSession()
        ticker?.cancel(false); ticker = null
        mutableState.value = state.value.copy(foreground = false)
        cleanupCall("stopDiscovery") { stopDiscoveryInternal() }
        // Do not tear down HID or discard pending bonding just because a system dialog
        // triggered onStop. Registration callbacks remain observable while obscured.
        if (host != null && state.value.registered) sender.releaseAll() else sender.clear()
        log.write("Lifecycle", "Activity stopped; input paused, HID registration retained locally=${state.value.registered}; " +
            "awaiting platform callbacks. Registration is not guaranteed in background; pending bond=${pendingBond?.address}")
    }

    fun close() {
        if (closed) return
        // stop() has already been queued by onStop. Drain it before final cleanup/shutdown.
        enqueue("Lifecycle") {
            active = false
            ticker?.cancel(false); ticker = null
            cleanup("Activity destroyed")
            if (receiverRegistered) cleanupCall("unregisterReceiver") { context.unregisterReceiver(receiver) }
            receiverRegistered = false
            log.write("Lifecycle", "Bluetooth worker shut down")
        }
        closed = true
        worker.shutdown()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
            val previousBond = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
            val signal = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
            enqueue("Bluetooth") {
                when (action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        log.write("Bluetooth", "Adapter state broadcast=$btState")
                        refreshEnvironment()
                        if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF)
                            cleanup("Bluetooth turned off. Enable Bluetooth and reconnect manually.")
                        else if (btState == BluetoothAdapter.STATE_ON && active) initialize()
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        log.write("Pairing", "${device?.address ?: "unknown"}: ${bondName(previousBond)} -> ${bondName(bondState)}; " +
                            "HID registered=${state.value.registered}; visible=$active")
                        mutableState.value = state.value.copy(pairing = "${bondName(bondState)} — ${device?.name ?: device?.address ?: "unknown"}")
                        if (device != null) seen[device.address] = device
                        if (device != null && pendingBond?.address == device.address) {
                            when (bondState) {
                                BluetoothDevice.BOND_BONDED -> {
                                    logUuids(device)
                                    // Registration must be re-confirmed before post-bond connect.
                                    if (active && !state.value.registered) initialize()
                                    continueBond()
                                }
                                BluetoothDevice.BOND_NONE -> if (previousBond == BluetoothDevice.BOND_BONDING) {
                                    pendingBond = null; bondIssued = false; ++bondOperation
                                    mutableState.value = state.value.copy(pairingAddress = null,
                                        message = "System pairing failed or was cancelled. Remove stale bonds on both sides and retry from Kok Remote.")
                                    log.write("Pairing", "Bond failed/cancelled; no HID connect was issued", LogLevel.WARNING)
                                }
                            }
                        }
                        refreshPairedInternal()
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                        if (canScan() && (state.value.discoveryStarting || state.value.scanning) &&
                            adapter?.isDiscovering == true) {
                            mutableState.value = state.value.copy(scanning = true, discoveryStarting = false)
                        }
                        log.write("Discovery", "ACTION_DISCOVERY_STARTED; HID registered=${state.value.registered}")
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        // A delayed finish from a cancelled scan must not clear a newer request.
                        if (state.value.discoveryStarting || (canScan() && adapter?.isDiscovering == true)) return@enqueue
                        mutableState.value = state.value.copy(scanning = false, discoveryStarting = false)
                        log.write("Discovery", "ACTION_DISCOVERY_FINISHED; seen this scan=${foundThisScan.size}; retained devices=${state.value.devices.size}")
                        if (pendingBond == null && target == null && host == null)
                            mutableState.value = state.value.copy(message = "Scan finished: ${foundThisScan.size} devices seen this scan. " +
                                "Earlier results are retained; use the Pair & Connect button beside the computer. Cached devices may be out of range.")
                    }
                    BluetoothDevice.ACTION_FOUND -> if (device != null && state.value.connectPermission && state.value.scanning) {
                        val first = foundThisScan.add(device.address)
                        seen[device.address] = device
                        if (signal != Short.MIN_VALUE.toInt()) rssi[device.address] = signal
                        if (first) log.write("Discovery", "Found ${device.name ?: "unnamed"} ${device.address}; ${bondName(device.bondState)}; RSSI=$signal")
                        refreshPairedInternal()
                    }
                    BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> refreshDiscoverability()
                    BluetoothDevice.ACTION_UUID -> if (device != null) logUuids(device)
                    BluetoothDevice.ACTION_ACL_CONNECTED -> if (device != null) {
                        aclPeers.add(device.address)
                        log.write("Connection", "ACL link connected: ${device.name ?: device.address}; this does not confirm HID; registered=${state.value.registered}")
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        if (device != null) aclPeers.remove(device.address)
                        if (device != null && (device.address == host?.address || device.address == target?.address)) {
                            log.write("Connection", "ACL disconnected for active host", LogLevel.WARNING)
                            if (state.value.connection != LinkState.CONNECTING)
                                disconnected("Bluetooth link disconnected unexpectedly. Reconnect manually.")
                        }
                    }
                }
            }
        }
    }

    private fun startClock() {
        if (ticker != null) return
        ticker = worker.scheduleWithFixedDelay({ guarded("Input worker") {
            if (state.value.inputReady && !inputFault) sender.tick(::keyboardReady)
            val now = SystemClock.uptimeMillis()
            if (now - lastReportSummary >= 1000) {
                if (quietSuccess + quietFailure > 0) log.write("Report",
                    "HID input submissions over interval: accepted=$quietSuccess failed=$quietFailure; host delivery unconfirmed",
                    if (quietFailure == 0) LogLevel.INFO else LogLevel.ERROR)
                quietSuccess = 0; quietFailure = 0; lastReportSummary = now
            }
        } }, 8, 8, TimeUnit.MILLISECONDS)
    }

    private fun stateName(value: Int) = when (value) {
        BluetoothProfile.STATE_CONNECTED -> "STATE_CONNECTED"
        BluetoothProfile.STATE_CONNECTING -> "STATE_CONNECTING"
        BluetoothProfile.STATE_DISCONNECTING -> "STATE_DISCONNECTING"
        BluetoothProfile.STATE_DISCONNECTED -> "STATE_DISCONNECTED"
        else -> "UNKNOWN($value)"
    }
}
