package com.mahmoudkokeh.kokremote

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import com.mahmoudkokeh.kokremote.hid.HidLabController
import com.mahmoudkokeh.kokremote.hid.HidLabScreen
import com.mahmoudkokeh.kokremote.hid.LabActions
import com.mahmoudkokeh.kokremote.hid.LabLog
import com.mahmoudkokeh.kokremote.lan.LanController
import com.mahmoudkokeh.kokremote.ui.s2.S2App
import com.mahmoudkokeh.kokremote.ui.s2.DeviceActions
import com.mahmoudkokeh.kokremote.ui.theme.KokTheme
import com.mahmoudkokeh.kokremote.ui.theme.ThemeGalleryScreen

class MainActivity : ComponentActivity() {
    private data class Controllers(val hid: HidLabController, val lan: LanController)
    private lateinit var controller: HidLabController
    private lateinit var lan: LanController
    private val log get() = controller.log
    private var resumed by mutableStateOf(false)
    private var windowFocused by mutableStateOf(false)
    private var mouseInterruption by mutableIntStateOf(0)
    private var presentationVolumeKey: ((Boolean) -> Boolean)? = null
    private val capturedVolumeKeys = mutableSetOf<Pair<Int, Int>>()
    private val lanPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lan.setForeground(started)
        val permission = lan.missingLanPermission()
        if (started && !granted && permission != null && !shouldShowRequestPermissionRationale(permission)) {
            openAppPermissionSettings()
        }
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        log.write("Permission", "Runtime permission results: ${grants.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" }}")
        controller.permissionsChanged()
    }
    private val enableLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        log.write("Bluetooth", "Enable dialog returned resultCode=${result.resultCode}; adapter state checked independently")
        controller.permissionsChanged()
    }
    private val discoverLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        log.write("Pairing", "Discoverability dialog result=${result.resultCode} (positive=duration seconds, 0=cancelled)")
        controller.permissionsChanged()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_KokRemote)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val retained = lastCustomNonConfigurationInstance as? Controllers
        controller = retained?.hid
            ?: HidLabController(this, LabLog()).also {
                it.log.write("Application", "Kok Remote HID Lab initialized; Android API ${Build.VERSION.SDK_INT}; ${Build.MANUFACTURER} ${Build.MODEL}; build=${Build.DISPLAY}")
                it.log.write("Application", "Pairing fix v2; retained scan results + direct per-device pairing; HID connection deadline=30s. No auto reconnect. Report submission does not prove host delivery.")
            }
        val hid = controller
        lan = retained?.lan ?: LanController(applicationContext) {
            hid.setComputerWindowActive(false)
            hid.releaseInputs()
        }
        val actions = LabActions(
            reset = controller::reset,
            permissions = ::requestPermissions,
            enableBluetooth = { safely("Bluetooth") {
                log.write("Bluetooth", "Launching system enable request")
                enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } },
            discoverable = { safely("Pairing") {
                log.write("Pairing", "Launching system discoverability request for 300 seconds")
                discoverLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
                })
            } },
            settings = { safely("Pairing") {
                log.write("Pairing", "Opening system Bluetooth settings for bond management; Android may revoke HID registration. Use in-app scan/pair for new pairing.")
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            } },
            refresh = controller::refreshPaired,
            startDiscovery = controller::startDiscovery,
            stopDiscovery = controller::stopDiscovery,
            pair = controller::pair,
            connect = controller::connect,
            disconnect = controller::disconnect,
            key = controller::key,
            testText = controller::testText,
            move = controller::move,
            click = controller::click,
            scroll = controller::scroll,
            drag = controller::drag,
            release = controller::releaseInputs,
            copyLogs = { safely("Logs") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Kok Remote HID logs", log.export()))
                log.write("Logs", "Log snapshot copied to clipboard (all levels)")
            } },
            clearLogs = log::clear
        )
        setContent {
            val state by controller.state.collectAsState()
            val entries by log.entries.collectAsState()
            val lanState by lan.state.collectAsState()
            SideEffect {
                controller.setComputerWindowActive(resumed && windowFocused && !lan.state.value.wifiSelected)
                lan.observeBluetooth(state.connectedAddress.takeIf { state.connection == com.mahmoudkokeh.kokremote.hid.LinkState.CONNECTED })
            }
            S2App(state, DeviceActions(
                permissions = actions.permissions, enable = actions.enableBluetooth, discoverable = actions.discoverable,
                settings = actions.settings, refresh = actions.refresh, scan = actions.startDiscovery,
                stopDiscovery = actions.stopDiscovery, pair = actions.pair, connect = actions.connect,
                disconnect = actions.disconnect, rename = controller::renameSaved, remove = controller::removeSaved),
                mouseController = controller,
                mouseInputAllowed = resumed && windowFocused,
                mouseInterruption = mouseInterruption,
                presentationForeground = resumed,
                setPresentationVolumeKey = ::setPresentationVolumeKey,
                setPresentationAwake = ::setPresentationAwake,
                lan = lan,
                lanState = lanState,
                requestLanPermission = ::requestLanPermission,
                lab = { onBack, onGallery ->
                    KokTheme {
                        androidx.compose.foundation.layout.Column(Modifier.safeDrawingPadding()) {
                            com.mahmoudkokeh.kokremote.ui.theme.KokTopBar("Bluetooth HID Lab", onBack)
                            HidLabScreen(state, entries, actions, onOpenGallery = onGallery)
                        }
                    }
                },
                gallery = { onBack -> KokTheme { ThemeGalleryScreen(onBack = onBack) } },
            )
        }
    }

    private fun setPresentationVolumeKey(handler: ((Boolean) -> Boolean)?) {
        presentationVolumeKey = handler
    }

    private fun setPresentationAwake(enabled: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (enabled) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        val key = event.deviceId to event.keyCode
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    capturedVolumeKeys.remove(key)
                    if (resumed && windowFocused && presentationVolumeKey?.invoke(up) == true) {
                        capturedVolumeKeys.add(key)
                        return true
                    }
                } else if (key in capturedVolumeKeys) return true
            }
            KeyEvent.ACTION_UP -> if (capturedVolumeKeys.remove(key)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requestPermissions() = safely("Permission") {
        if (Build.VERSION.SDK_INT >= 31) {
            log.write("Permission", "Requesting CONNECT, SCAN (Classic discovery), and ADVERTISE (system discoverability)")
            permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE))
        } else {
            log.write("Permission", "Requesting legacy FINE_LOCATION permission for Classic discovery on Android 9–11")
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }

    private fun requestLanPermission() {
        val permission = lan.missingLanPermission()
        if (permission == null) {
            lan.setForeground(true)
            return
        }
        @Suppress("DEPRECATION")
        val declared = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        if (declared?.contains(permission) != true) {
            AlertDialog.Builder(this).setMessage(R.string.lan_permission_missing_from_build)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val preferences = getPreferences(MODE_PRIVATE)
        val requestKey = "requested_lan_$permission"
        val launch = {
            preferences.edit().putBoolean(requestKey, true).apply()
            lanPermissionLauncher.launch(permission)
        }
        when {
            shouldShowRequestPermissionRationale(permission) ->
                AlertDialog.Builder(this).setMessage(R.string.lan_permission_rationale)
                    .setPositiveButton(android.R.string.ok) { _, _ -> launch() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            preferences.getBoolean(requestKey, false) -> openAppPermissionSettings()
            else -> launch()
        }
    }

    private fun openAppPermissionSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun safely(component: String, action: () -> Unit) {
        try { action() } catch (error: Exception) {
            controller.systemError(component, error)
        }
    }

    override fun onStart() {
        super.onStart()
        controller.start()
        lan.setForeground(true)
    }

    override fun onStop() {
        if (!isChangingConfigurations) lan.setForeground(false)
        controller.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        lan.setForeground(true)
        updateInputWindow()
    }

    override fun onPause() {
        resumed = false
        interruptMouse()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowFocused = hasFocus
        if (!hasFocus) interruptMouse()
        else if (::controller.isInitialized) updateInputWindow()
    }

    private fun interruptMouse() {
        mouseInterruption++
        if (::controller.isInitialized) controller.setComputerWindowActive(false)
        if (::lan.isInitialized) lan.setWindow(false)
    }

    private fun updateInputWindow() {
        val active = resumed && windowFocused
        controller.setComputerWindowActive(active && !lan.state.value.wifiSelected)
        lan.setWindow(active)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onRetainCustomNonConfigurationInstance(): Any = Controllers(controller, lan)

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            lan.close()
            controller.close()
        }
        super.onDestroy()
    }
}
