package com.mahmoudkokeh.kokremote.hid

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mahmoudkokeh.kokremote.ui.theme.KokTheme
import com.mahmoudkokeh.kokremote.ui.theme.KokTypography
import com.mahmoudkokeh.kokremote.ui.theme.kokText
import kotlin.math.abs

data class LabActions(
    val reset: () -> Unit,
    val permissions: () -> Unit,
    val enableBluetooth: () -> Unit,
    val discoverable: () -> Unit,
    val settings: () -> Unit,
    val refresh: () -> Unit,
    val startDiscovery: () -> Unit,
    val stopDiscovery: () -> Unit,
    val pair: (String) -> Unit,
    val connect: (String) -> Unit,
    val disconnect: () -> Unit,
    val key: (HidKeyCode) -> Unit,
    val testText: () -> Unit,
    val move: (Float, Float) -> Unit,
    val click: (Int) -> Unit,
    val scroll: (Int) -> Unit,
    val drag: (Boolean) -> Unit,
    val release: () -> Unit,
    val copyLogs: () -> Unit,
    val clearLogs: () -> Unit
)

/** Plain screen: callers supply current state and actions; UI mechanics stay in composition. */
@Composable
fun HidLabScreen(state: HidLabState, entries: List<LogEntry>, actions: LabActions, onOpenGallery: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var sensitivity by rememberSaveable { mutableStateOf(1.5f) }
    var autoScroll by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf("All") }
    var filterMenu by remember { mutableStateOf(false) }
    val logs = remember(entries, filter) { entries.filter { filter == "All" || it.level.name.equals(filter, true) } }
    val logList = rememberLazyListState()
    val selectedHost = state.devices.firstOrNull { it.address == selected }
    val pairingBlocked = when {
        !state.foreground -> "Return to this screen to pair."
        !state.connectPermission -> "Grant Bluetooth CONNECT permission."
        state.enabled != true -> "Enable Bluetooth first."
        state.pairingAddress != null -> "A pairing operation is already pending. Confirm or dismiss its system prompt; Reset Session cancels the app's pending action."
        state.connection !in listOf(LinkState.IDLE, LinkState.DISCONNECTED) -> "Disconnect the current connection before pairing another device."
        else -> null
    }
    val discoveryBlocked = pairingBlocked ?: if (!state.scanPermission) "Grant SCAN permission to search for computers." else null

    LaunchedEffect(state.devices) {
        // Never silently choose AirPods (or another bonded peripheral) as the pairing target.
        if (state.devices.none { it.address == selected }) selected = null
    }
    LaunchedEffect(autoScroll, logs.lastOrNull()?.id, filter) {
        if (autoScroll && logs.isNotEmpty()) logList.scrollToItem(logs.lastIndex)
    }

    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Kok Remote", style = MaterialTheme.typography.headlineMedium)
            Text("Bluetooth HID Lab", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onOpenGallery) { Text("Open Design System Gallery") }
            OutlinedButton(onClick = actions.reset) { Text("Reset Session") }
            Text("Foreground experiment • Keep this screen visible while testing.")
            Text(kokText(state.message), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)

            Section("Bluetooth Status") {
                Status("Hardware", state.hardware?.let { if (it) "Available" else "Unavailable" } ?: "Checking")
                Status("Android HID API", "Requires Android 9+")
                Status("Bluetooth", state.enabled?.let { if (it) "Enabled" else "Disabled" } ?: "CONNECT permission required")
                Status("CONNECT permission", if (state.connectPermission) "Granted" else "Missing")
                Status("Discoverability permission", if (state.advertisePermission) "Granted / not required before Android 12" else "Missing (needed for discoverability)")
                Status("Classic discovery permission", if (state.scanPermission) "Granted" else "Missing")
                Status("Discoverability", state.discoverability)
                Status("HID profile", state.profile)
                Status("HID registration", if (state.registered) "Confirmed by callback" else "Not confirmed")
                Status("Connection", state.connection.name)
                Status("Last platform snapshot", state.connectionDiagnostic)
                Status("Pairing", state.pairing)
                Status("Connected host", state.connectedName ?: "None")
                Status("Foreground", state.foreground.toString())
                Button(onClick = actions.permissions) { Text("Grant Bluetooth permissions") }
                OutlinedButton(onClick = actions.enableBluetooth, enabled = state.hardware == true && state.connectPermission) {
                    Text("Enable Bluetooth")
                }
            }

            Section("Device Management") {
                Text("Recommended on HyperOS: keep Windows Bluetooth settings / Add device open. " +
                    "Wait for HID registration above, scan from Kok Remote, select the unpaired computer, " +
                    "then tap Pair & Connect. Confirm matching codes on both devices. Keep this app open.")
                Text("For a clean retry, remove the phone from Windows and forget the computer on Android first. " +
                    "Return here and wait for HID registration before pairing again; old Windows service records may lack HID.")
                OutlinedButton(onClick = actions.discoverable,
                    enabled = state.connectPermission && state.advertisePermission && state.enabled == true && state.registered) {
                    Text("Make phone discoverable (300 seconds)")
                }
                OutlinedButton(onClick = actions.settings) { Text("System Bluetooth settings (forget old pairing)") }
                Text("System screens can cause Android to revoke HID registration. This app no longer unregisters in onStop; " +
                    "it observes registration loss and attempts bounded recovery after you return. Pair inside Kok Remote.")
                Button(onClick = actions.refresh, enabled = state.connectPermission) { Text("Refresh paired devices") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = actions.startDiscovery, enabled = discoveryBlocked == null && !state.scanning) {
                        Text("Scan for computers")
                    }
                    OutlinedButton(onClick = actions.stopDiscovery, enabled = state.scanning) { Text("Stop scan") }
                }
                if (discoveryBlocked != null) Text("Scan unavailable: $discoveryBlocked")
                if (state.scanning) Text("Classic discovery in progress… select the computer when it appears.")
                val unpairedDevices = state.devices.filter { !it.bonded }
                if (unpairedDevices.isNotEmpty()) {
                    Text("Discovered devices — pair directly", style = MaterialTheme.typography.titleMedium)
                    unpairedDevices.forEach { device ->
                        Text(kokText("${device.name}\n${device.address} • ${if (device.seenThisScan) "Seen this scan" else "Earlier result; availability unconfirmed"}"))
                        Button(onClick = {
                            selected = device.address
                            actions.pair(device.address)
                        }, enabled = pairingBlocked == null, modifier = Modifier.fillMaxWidth()) {
                            Text(kokText("Pair & Connect — ${device.name}"))
                        }
                    }
                } else if (!state.scanning) {
                    Text("No unpaired computer found yet. Keep Windows Bluetooth settings open and scan. Paired accessories below are not selected automatically.")
                }
                if (pairingBlocked != null) Text("Pairing unavailable: $pairingBlocked")
                else if (!state.registered) Text("Pair & Connect will wait for confirmed HID registration before calling the system pairing API.")
                Box {
                    OutlinedButton(onClick = { menuOpen = true }, enabled = state.devices.isNotEmpty()) {
                        Text(kokText(selectedHost?.let { "${it.name} — ${if (it.bonded) "Paired" else "Not paired"}\n${it.address}" }
                            ?: if (state.devices.isEmpty()) "No devices — scan for computers" else "Choose a device (${state.devices.size})"))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        state.devices.forEach { host ->
                            DropdownMenuItem(text = { Text(kokText("${host.name} — ${if (host.bonded) "Paired" else "Not paired"}\n${host.address}")) },
                                onClick = { selected = host.address; menuOpen = false })
                        }
                    }
                }
                Button(onClick = { selected?.let(actions.pair) }, enabled = selectedHost != null && !selectedHost.bonded &&
                    pairingBlocked == null) {
                    Text("Pair & Connect (from phone)")
                }
                if (selectedHost == null) Text("Choose a device above, or use Pair & Connect directly beside a discovered computer.")
                else if (selectedHost.bonded) Text(kokText("${selectedHost.name} is already paired; use Connect below. To pair again, forget it on both devices first."))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { selected?.let(actions.connect) },
                        enabled = selectedHost?.bonded == true && state.registered && state.pairingAddress == null && state.connection in listOf(LinkState.IDLE, LinkState.DISCONNECTED)) {
                        Text("Connect")
                    }
                    OutlinedButton(onClick = actions.disconnect,
                        enabled = state.connection == LinkState.CONNECTED || state.connection == LinkState.CONNECTING) { Text("Disconnect") }
                }
            }

            Section("Keyboard Test") {
                Text("Focus Notepad or PowerPoint on Windows first. Each button sends one down/up pair.")
                LAB_KEYS.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { key ->
                            OutlinedButton(modifier = Modifier.weight(1f), onClick = { actions.key(key.code) }, enabled = state.inputReady) {
                                Text(key.label)
                            }
                        }
                    }
                }
                Button(onClick = actions.testText, enabled = state.inputReady) { Text("Send: Hello from Kok Remote") }
            }

            Section("Mouse Test") {
                Text("One finger: move • Tap: left click • Double tap: two clicks • Two fingers: vertical scroll • " +
                    "Hold still, then move: drag; lift to drop.")
                Text("Sensitivity: ${"%.1f".format(sensitivity)}×")
                Slider(value = sensitivity, onValueChange = { sensitivity = it }, valueRange = 0.5f..4f,
                    modifier = Modifier.semantics { contentDescription = "Mouse sensitivity" })
                Touchpad(enabled = state.inputReady, sensitivity = sensitivity, onMove = actions.move,
                    onClick = { actions.click(MouseButtonMask.LEFT.mask) }, onScroll = actions.scroll, onDrag = actions.drag)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Left" to MouseButtonMask.LEFT, "Middle" to MouseButtonMask.MIDDLE, "Right" to MouseButtonMask.RIGHT).forEach { (name, mask) ->
                        OutlinedButton(modifier = Modifier.weight(1f), onClick = { actions.click(mask.mask) }, enabled = state.inputReady) { Text(name) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { actions.scroll(3) }, enabled = state.inputReady) { Text("Scroll up") }
                    OutlinedButton(onClick = { actions.scroll(-3) }, enabled = state.inputReady) { Text("Scroll down") }
                }
                OutlinedButton(onClick = actions.release, enabled = state.inputReady) { Text("Release all keys & buttons") }
                Text("API report submission cannot confirm that Windows received or applied input.")
            }

            Section("Debug Logs") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = autoScroll, onCheckedChange = { autoScroll = it })
                    Text("Auto-scroll (${if (autoScroll) "on" else "paused"})")
                }
                Box {
                    OutlinedButton(onClick = { filterMenu = true }) { Text("Level: $filter") }
                    DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                        listOf("All", "Info", "Warning", "Error").forEach { level ->
                            DropdownMenuItem(text = { Text(level) }, onClick = { filter = level; filterMenu = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = actions.copyLogs) { Text("Copy Logs") }
                    OutlinedButton(onClick = actions.clearLogs) { Text("Clear Logs") }
                }
                Text("${entries.size}/500 entries • Copy includes all levels. Device names/addresses can appear in logs.")
                LazyColumn(state = logList, modifier = Modifier.fillMaxWidth().height(320.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (logs.isEmpty()) item { Text("No entries for this filter.", style = KokTypography.log) }
                    items(logs, key = { it.id }) { entry ->
                        SelectionContainer {
                            Text(kokText(entry.line()), style = KokTypography.log,
                                color = when (entry.level) {
                                    LogLevel.ERROR -> MaterialTheme.colorScheme.error
                                    LogLevel.WARNING -> KokTheme.colors.warning.foreground
                                    LogLevel.INFO -> KokTheme.colors.info.foreground
                                })
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun Status(label: String, value: String) {
    Text(kokText("$label: $value"), style = KokTypography.technicalLabel)
}

@Composable
private fun Touchpad(enabled: Boolean, sensitivity: Float, onMove: (Float, Float) -> Unit,
    onClick: () -> Unit, onScroll: (Int) -> Unit, onDrag: (Boolean) -> Unit) {
    val currentSensitivity by rememberUpdatedState(sensitivity)
    val currentMove by rememberUpdatedState(onMove)
    val currentClick by rememberUpdatedState(onClick)
    val currentScroll by rememberUpdatedState(onScroll)
    val currentDrag by rememberUpdatedState(onDrag)
    var dragging by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(300.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .border(2.dp, if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        .semantics { contentDescription = "Touchpad. Move one finger, tap or double tap, scroll with two fingers, or long press and drag." }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume() // The touchpad owns this gesture, so the outer page does not scroll.
                var moved = false
                var multiTouch = false
                var cancelled = false
                var elapsed = 0L
                var distance = Offset.Zero
                var scrollPixels = 0f
                val longPress = viewConfiguration.longPressTimeoutMillis
                try {
                    while (true) {
                        val event = if (!moved && !dragging && !multiTouch) {
                            withTimeoutOrNull((longPress - elapsed).coerceAtLeast(1)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (event == null) {
                            dragging = true
                            currentDrag(true)
                            continue
                        }
                        elapsed = event.changes.maxOf { it.uptimeMillis } - down.uptimeMillis
                        if (event.changes.any { it.isConsumed }) { cancelled = true; break }
                        val pressed = event.changes.filter { it.pressed }
                        val continuous = event.changes.filter { it.pressed && it.previousPressed }
                        if (pressed.isEmpty()) {
                            event.changes.forEach { it.consume() }
                            break
                        }
                        if (pressed.size >= 2) {
                            multiTouch = true
                            if (dragging) { currentDrag(false); dragging = false }
                            if (continuous.size >= 2) {
                                scrollPixels += continuous.map { it.positionChange().y }.average().toFloat()
                                val steps = (scrollPixels / 32f).toInt()
                                if (steps != 0) { currentScroll(-steps); scrollPixels -= steps * 32f }
                            }
                        } else if (!multiTouch) {
                            val delta = continuous.firstOrNull()?.positionChange() ?: Offset.Zero
                            distance += delta
                            if (dragging || moved || distance.getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                if (abs(delta.x) + abs(delta.y) > 0) currentMove(delta.x * currentSensitivity, delta.y * currentSensitivity)
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    // Each tap queues a down/up pair; two quick taps produce two ordered clicks.
                    if (!cancelled && !moved && !multiTouch && !dragging) currentClick()
                } finally {
                    if (dragging) { currentDrag(false); dragging = false }
                }
            }
        }, contentAlignment = Alignment.Center) {
        Text(if (!enabled) "Connect a host to enable touchpad" else if (dragging) "Dragging — lift to drop" else "Touchpad • 300 dp",
            Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
    }
}
