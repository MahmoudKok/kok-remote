package com.mahmoudkokeh.kokremote.ui.s2

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.tooling.preview.Preview
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.HidLabController
import com.mahmoudkokeh.kokremote.hid.HidLabState
import com.mahmoudkokeh.kokremote.hid.HostCategory
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.input.BluetoothRemoteInput
import com.mahmoudkokeh.kokremote.input.remoteControl
import com.mahmoudkokeh.kokremote.lan.LanController
import com.mahmoudkokeh.kokremote.lan.LanPeer
import com.mahmoudkokeh.kokremote.lan.LanGrants
import com.mahmoudkokeh.kokremote.lan.LanState
import com.mahmoudkokeh.kokremote.ui.theme.*

private enum class Page {
    Home, Devices, Settings, AddDevice, Discovery, Connection, Details,
    Presentation, PresentationSettings, PresentationTouchpad, PresentationMouseSettings,
    PresentationAir, PresentationAirSettings,
    Computer, MouseSettings, Keyboard, KeyboardSettings, AirMouse, AirMouseSettings,
    Terminal, Capture, Lab, Gallery, LanManual, LanQr, LanPair, LanDetails, LanDiagnostics;

    val isPresentation get() = when (this) {
        Presentation, PresentationSettings, PresentationTouchpad, PresentationMouseSettings,
        PresentationAir, PresentationAirSettings -> true
        else -> false
    }
}
private data class Mode(val page: Page, val title: Int, val description: Int, val icon: Int, val mode: KokMode)
private val modes = listOf(
    Mode(Page.Presentation, R.string.presentation, R.string.presentation_desc, KokIcons.presentation, KokMode.Presentation),
    Mode(Page.Computer, R.string.computer_control, R.string.computer_desc, R.drawable.ic_huge_mouse01, KokMode.ComputerControl),
    Mode(Page.Terminal, R.string.terminal, R.string.terminal_desc, KokIcons.terminal, KokMode.Terminal),
    Mode(Page.Capture, R.string.lan_screen_preview, R.string.lan_screen_preview_desc, KokIcons.screenCapture, KokMode.ScreenCapture),
)

@Composable
internal fun S2App(
    state: HidLabState,
    actions: DeviceActions,
    mouseController: HidLabController,
    mouseInputAllowed: Boolean,
    mouseInterruption: Int,
    presentationForeground: Boolean,
    setPresentationVolumeKey: (((Boolean) -> Boolean)?) -> Unit,
    setPresentationAwake: (Boolean) -> Unit,
    lan: LanController,
    lanState: LanState,
    requestLanPermission: () -> Unit,
    lab: @Composable (() -> Unit, () -> Unit) -> Unit,
    gallery: @Composable (() -> Unit) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { context.getSharedPreferences("user_settings", Context.MODE_PRIVATE) }
    var mousePreferences by remember(settings) { mutableStateOf(MousePreferences.load(settings)) }
    var keyboardPreferences by remember(settings) { mutableStateOf(KeyboardPreferences.load(settings)) }
    var airMousePreferences by remember(settings) { mutableStateOf(AirMousePreferences.load(settings)) }
    var presentationPreferences by remember(settings) { mutableStateOf(PresentationPreferences.load(settings)) }
    KokHapticSettings(mousePreferences.haptics) {
        AppDestinations(state, actions, mouseController, mouseInputAllowed, mouseInterruption, mousePreferences,
            { mousePreferences = it; it.save(settings) }, keyboardPreferences,
            { keyboardPreferences = it; it.save(settings) }, airMousePreferences,
            { airMousePreferences = it; it.save(settings) }, presentationPreferences,
            { presentationPreferences = it; it.save(settings) },
            presentationForeground, setPresentationVolumeKey, setPresentationAwake, lan, lanState, requestLanPermission,
            lab, gallery)
    }
}

@Composable
private fun AppDestinations(
    state: HidLabState,
    actions: DeviceActions,
    mouseController: HidLabController,
    mouseInputAllowed: Boolean,
    mouseInterruption: Int,
    mousePreferences: MousePreferences,
    updateMousePreferences: (MousePreferences) -> Unit,
    keyboardPreferences: KeyboardPreferences,
    updateKeyboardPreferences: (KeyboardPreferences) -> Unit,
    airMousePreferences: AirMousePreferences,
    updateAirMousePreferences: (AirMousePreferences) -> Unit,
    presentationPreferences: PresentationPreferences,
    updatePresentationPreferences: (PresentationPreferences) -> Unit,
    presentationForeground: Boolean,
    setPresentationVolumeKey: (((Boolean) -> Boolean)?) -> Unit,
    setPresentationAwake: (Boolean) -> Unit,
    lan: LanController,
    lanState: LanState,
    requestLanPermission: () -> Unit,
    lab: @Composable (() -> Unit, () -> Unit) -> Unit,
    gallery: @Composable (() -> Unit) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var deviceReturn by rememberSaveable { mutableStateOf(Page.Devices) }
    var lastComputerHost by rememberSaveable { mutableStateOf<String?>(null) }
    var keyboardReturn by rememberSaveable { mutableStateOf(Page.Computer) }
    var keyboardMode by rememberSaveable { mutableStateOf(keyboardPreferences.mode) }
    var lastPresentationHost by rememberSaveable { mutableStateOf<String?>(null) }
    var lanPin by rememberSaveable { mutableStateOf<String?>(null) }
    var pairingTarget by remember { mutableStateOf<String?>(null) }
    var retryPair by remember { mutableStateOf<(() -> Unit)?>(null) }
    var resumePairAfterPermission by remember { mutableStateOf(false) }
    var pasteInvitation by rememberSaveable { mutableStateOf(false) }
    var editedPhoneAlias by rememberSaveable { mutableStateOf<String?>(null) }
    var allowViewing by rememberSaveable { mutableStateOf(true) }
    var allowInput by rememberSaveable { mutableStateOf(true) }
    var methodSheet by remember { mutableStateOf(false) }
    var connectionOptions by remember { mutableStateOf(false) }
    val phoneAlias = editedPhoneAlias ?: stringResource(R.string.lan_default_alias)
    val requestedGrants = LanGrants(allowViewing, allowInput)
    var returnAfterLan by rememberSaveable { mutableStateOf(false) }
    val presentationTimer = rememberPresentationTimer()
    val destinationState = rememberSaveableStateHolder()
    val hidInput = remember(mouseController) { BluetoothRemoteInput(mouseController) }
    val input = if (lanState.wifiSelected) lan.input else hidInput
    val remote = if (lanState.wifiSelected) lanState.remoteControl() else state.remoteControl()
    val picker = page in setOf(Page.Devices, Page.LanDiagnostics, Page.LanManual, Page.LanQr, Page.LanPair, Page.LanDetails)
    val controlling = when (page) {
        Page.Computer, Page.AirMouse, Page.PresentationTouchpad, Page.PresentationAir -> remote.mouse
        Page.Keyboard, Page.Presentation -> remote.keyboard
        else -> false
    }
    DisposableEffect(lan) {
        onDispose { lan.setPicker(false) }
    }
    SideEffect { lan.setPicker(picker, reconnect = page == Page.Devices) }
    DisposableEffect(lan, controlling) {
        lan.setControls(controlling)
        onDispose { if (controlling) lan.setControls(false) }
    }
    val presentationActive = page.isPresentation || (deviceReturn.isPresentation &&
        page in setOf(Page.Devices, Page.AddDevice, Page.Discovery, Page.Connection,
            Page.LanManual, Page.LanQr, Page.LanPair, Page.LanDetails))
    PresentationTimerAlerts(presentationTimer, presentationActive && presentationForeground)
    val keepAwake = presentationForeground && presentationPreferences.keepAwake && when (page) {
        Page.Presentation, Page.PresentationTouchpad, Page.PresentationAir -> true
        else -> false
    }
    DisposableEffect(setPresentationAwake, keepAwake) {
        setPresentationAwake(keepAwake)
        onDispose { if (keepAwake) setPresentationAwake(false) }
    }
    LaunchedEffect(page, presentationActive, state.mouseSession, state.connectedAddress, lanState.wifiSelected) {
        if (!lanState.wifiSelected && (page == Page.Computer || page == Page.Keyboard || page == Page.AirMouse) && state.mouseSession != 0L) {
            lastComputerHost = state.connectedAddress
        }
        if (!lanState.wifiSelected && presentationActive && state.inputReady && state.mouseSession != 0L) {
            lastPresentationHost = state.connectedAddress
        }
    }
    val finishDeviceFlow = {
        page = deviceReturn
        deviceReturn = Page.Devices
    }
    LaunchedEffect(lanState.connection?.id, page, returnAfterLan) {
        if ((page == Page.LanPair || page == Page.LanDetails && returnAfterLan) &&
            lanState.connection?.device?.peer?.pin?.let { it == lanPin } == true) {
            returnAfterLan = false
            finishDeviceFlow()
        }
    }
    val canRetryPair = lanState.error in setOf("pair_no_route", "pair_connect_timeout",
        "pair_connect_failed", "pair_connection_interrupted", "pair_socket_setup",
        "pair_tls_interrupted", "pair_challenge_interrupted", "pair_socket_setup_denied", "pair_socket_permission", "pair_permission_required")
    LaunchedEffect(page, lanState.pairing?.code, lanState.error) {
        if (page != Page.LanPair || lanState.pairing?.code != null || (lanState.error != null && !canRetryPair)) {
            retryPair = null
            resumePairAfterPermission = false
        }
    }
    LaunchedEffect(page, resumePairAfterPermission, lanState.permission, lanState.reachable) {
        if (page == Page.LanPair && resumePairAfterPermission && lanState.permission && lanState.reachable) {
            resumePairAfterPermission = false
            retryPair?.invoke()
        }
    }
    fun startLanPair(peer: LanPeer, invitation: String? = null) {
        lan.clearError()
        lanPin = peer.pin
        pairingTarget = peer.name
        retryPair = { lan.pair(peer, phoneAlias, requestedGrants, invitation) }
        lan.pair(peer, phoneAlias, requestedGrants, invitation)
        page = Page.LanPair
    }
    fun openQr(paste: Boolean) {
        lan.clearError()
        pasteInvitation = paste
        page = Page.LanQr
    }
    val selectDevice: (String) -> Unit = { address ->
        lan.selectBluetooth(address)
        selected = address
        actions.stopDiscovery()
        if (state.devices.firstOrNull { it.address == address }?.bonded == true) actions.connect(address) else actions.pair(address)
        page = Page.Connection
    }
    val previousHost = lastComputerHost?.takeIf { address -> state.savedHosts.any { it.address == address } }
    val presentationHost = lastPresentationHost?.takeIf { address -> state.savedHosts.any { it.address == address } }
    fun openControlConnection(returnTo: Page, knownHost: String? = previousHost) {
        deviceReturn = returnTo
        if (lanState.wifiSelected) {
            page = Page.Devices
            return
        }
        val pending = state.pairingAddress ?: state.targetAddress
        when {
            pending != null && (state.connection == LinkState.CONNECTING || state.pairingAddress != null) -> {
                selected = pending
                page = Page.Connection
            }
            knownHost != null && state.registered && state.connectPermission &&
                state.devices.any { it.address == knownHost && it.bonded } &&
                (state.connection == LinkState.IDLE || state.connection == LinkState.DISCONNECTED) ->
                selectDevice(knownHost)
            else -> page = Page.Devices
        }
    }
    val back: () -> Unit = {
        when (page) {
            Page.Lab, Page.Gallery, Page.LanDiagnostics -> page = Page.Settings
            Page.AddDevice, Page.Details -> finishDeviceFlow()
            Page.Discovery -> { actions.stopDiscovery(); page = Page.AddDevice }
            Page.Connection -> {
                if (state.connection == LinkState.CONNECTING || state.pairingAddress != null) actions.disconnect()
                finishDeviceFlow()
            }
            Page.MouseSettings -> page = Page.Computer
            Page.KeyboardSettings -> page = Page.Keyboard
            Page.AirMouseSettings -> page = Page.AirMouse
            Page.AirMouse -> page = Page.Computer
            Page.PresentationSettings -> page = Page.Presentation
            Page.PresentationMouseSettings -> page = Page.PresentationTouchpad
            Page.PresentationAirSettings -> page = Page.PresentationAir
            Page.LanManual, Page.LanQr, Page.LanDetails -> {
                returnAfterLan = false
                page = Page.Devices
            }
            Page.LanPair -> {
                lan.cancelPair()
                retryPair = null
                resumePairAfterPermission = false
                pairingTarget = null
                returnAfterLan = false
                page = Page.Devices
            }
            Page.Devices -> {
                finishDeviceFlow()
                if (page == Page.Devices) page = Page.Home
            }
            else -> page = Page.Home
        }
    }
    BackHandler(page !in setOf(Page.Home, Page.Computer, Page.Keyboard, Page.AirMouse,
        Page.Presentation, Page.PresentationTouchpad, Page.PresentationAir, Page.Capture)) { back() }
    val connectionNotice = lanState.error.takeIf { lanState.wifiSelected &&
        (page.isPresentation || page in setOf(Page.Computer, Page.Keyboard, Page.AirMouse, Page.Capture)) }
    val notices = remember { SnackbarHostState() }
    val noticeText = connectionNotice?.let { stringResource(lanError(it)) }
    val devicesLabel = stringResource(R.string.devices)
    LaunchedEffect(noticeText, page) {
        if (noticeText != null && notices.showSnackbar(noticeText, devicesLabel, withDismissAction = true) ==
            SnackbarResult.ActionPerformed) {
            deviceReturn = page
            page = Page.Devices
        }
    }
    Box(Modifier.fillMaxSize()) {
        when (page) {
            Page.Lab -> lab({ page = Page.Settings }, { page = Page.Gallery })
            Page.Gallery -> gallery { page = Page.Settings }
            Page.Home, Page.Devices, Page.Settings -> KokTheme {
                Shell(page, { page = it; deviceReturn = Page.Devices }) {
                    when (page) {
                        Page.Home -> Home(state, {
                            if (!lanState.wifiSelected && (state.connection == LinkState.CONNECTING || state.pairingAddress != null)) {
                                selected = state.targetAddress
                                page = Page.Connection
                            } else page = Page.Devices
                        }, { page = it }, lanState)
                        Page.Devices -> {
                            val openDetails: (String) -> Unit = {
                                lanPin = it
                                returnAfterLan = false
                                page = Page.LanDetails
                            }
                            DeviceList(
                                state, { methodSheet = true; connectionOptions = false },
                                scanQr = if (lanState.tlsSupported) ({ openQr(false) }) else null,
                                details = { selected = it; page = Page.Details },
                                disconnect = actions.disconnect,
                                activeLan = if (lanState.connection != null || lanState.connecting != null) {
                                    { LanActiveCard(lanState, !lanState.wifiSelected, openDetails, lan::disconnect) }
                                } else null,
                                associatedBluetooth = lanState.connection?.device?.bluetoothAddress.takeIf { !lanState.wifiSelected },
                                nearby = {
                                    LanNearby(lanState, requestLanPermission, lan::refreshDiscovery) { startLanPair(it) }
                                    lanState.error?.let {
                                        Spacer(Modifier.height(12.dp))
                                        LanText(stringResource(lanError(it)), true, KokTheme.colors.error.foreground)
                                    }
                                },
                                trusted = {
                                    LanTrustedRows(lanState, select = { pin ->
                                        if (lanState.permission) {
                                            lanPin = pin
                                            lan.connect(pin)
                                            if (deviceReturn != Page.Devices) {
                                                pairingTarget = lanState.trusted.firstOrNull { it.peer.pin == pin }?.name
                                                page = Page.LanPair
                                            }
                                        } else requestLanPermission()
                                    }, details = openDetails)
                                },
                                hasTrusted = lanState.trusted.any { it.peer.pin != (lanState.connection?.device?.peer?.pin ?: lanState.connectingPin) },
                            )
                            if (methodSheet) {
                                ConnectionMethodsSheet(
                                    supportsLan = lanState.tlsSupported,
                                    options = connectionOptions,
                                    alias = phoneAlias,
                                    grants = requestedGrants,
                                    save = { alias, grants ->
                                        editedPhoneAlias = alias
                                        allowViewing = grants.view
                                        allowInput = grants.input
                                    },
                                    editOptions = { connectionOptions = true },
                                    dismiss = { methodSheet = false },
                                    bluetooth = { methodSheet = false; page = Page.AddDevice },
                                    manual = { methodSheet = false; lan.clearError(); page = Page.LanManual },
                                    paste = { methodSheet = false; openQr(true) },
                                )
                            }
                        }
                        else -> SettingsScreen({ page = Page.Gallery }, {
                            lan.selectBluetooth(null)
                            page = Page.Lab
                        }, { page = Page.LanDiagnostics })
                    }
                }
            }
            Page.LanManual -> KokTheme {
                LanManualScreen(lanState.error, back) { startLanPair(it) }
            }
            Page.LanQr -> KokTheme {
                val fallbackName = stringResource(R.string.lan_invited_computer)
                LanQrScreen(lanState, pasteInvitation, back, requestLanPermission) { invitation ->
                    val peer = lanState.nearby.firstOrNull { it.pin == invitation.pin }
                    val target = peer?.copy(addresses = listOf(invitation.address))
                        ?: LanPeer(invitation.pin, fallbackName, listOf(invitation.address))
                    startLanPair(target, invitation.token)
                }
            }
            Page.LanPair -> KokTheme {
                LanPairingScreen(lanState.pairing, lanState.error, lan::confirmComparison, back,
                    connecting = lanState.connecting != null,
                    targetName = pairingTarget,
                    retry = retryPair.takeIf {
                        canRetryPair && lanState.permission && lanState.pairing == null && lanState.connecting == null
                    },
                    allowNetwork = if (!lanState.permission && lanState.error == "pair_permission_required") {
                        {
                            resumePairAfterPermission = true
                            requestLanPermission()
                        }
                    } else null,
                )
            }
            Page.LanDetails -> KokTheme {
                val desktop = lanState.trusted.firstOrNull { it.peer.pin == lanPin }
                if (desktop != null) {
                    val pin = desktop.peer.pin
                    LanDetailsScreen(desktop, lanState.connection?.device?.peer?.pin == pin, lanState.connecting != null,
                        lan.canShareWithBluetooth(pin), state.savedHosts, lanState.error, back,
                        connect = { wifi ->
                            if (lanState.permission) {
                                returnAfterLan = deviceReturn != Page.Devices
                                lan.connect(pin, wifi)
                            } else requestLanPermission()
                        },
                        disconnect = lan::disconnect, associate = { lan.associate(pin, it) },
                        rename = { lan.rename(pin, it) }, forget = { lan.forget(pin); back() })
                } else {
                    val failure = lanState.error
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(KokSpacing.large)) {
                        KokTopBar(stringResource(R.string.s3_details), back)
                        LanText(stringResource(lanError(failure)))
                        LanButton(R.string.devices, back)
                    }
                }
            }
            Page.LanDiagnostics -> KokTheme { LanDiagnostics(lanState, lan, back) }
            Page.AddDevice, Page.Discovery, Page.Connection, Page.Details -> KokTheme {
                DeviceDestination(page.name, state, selected, actions, back,
                    openDiscovery = { page = Page.Discovery },
                    select = selectDevice,
                    done = finishDeviceFlow,
                    useConnectedBluetooth = if (lanState.wifiSelected) lan::selectBluetooth else null)
            }
            Page.Presentation -> KokTheme(KokMode.Presentation) {
                destinationState.SaveableStateProvider(Page.Presentation.name) {
                    PresentationScreen(
                        remote, input, mouseInputAllowed, mouseInterruption,
                        presentationPreferences, presentationTimer, presentationHost != null, setPresentationVolumeKey,
                        onConnect = { openControlConnection(Page.Presentation, presentationHost) },
                        onSettings = { page = Page.PresentationSettings },
                        onTouchpad = { page = Page.PresentationTouchpad },
                        onAirMouse = { page = Page.PresentationAir },
                        onBack = { page = Page.Home })
                }
            }
            Page.PresentationSettings -> KokTheme(KokMode.Presentation) {
                PresentationSettingsScreen(
                    presentationPreferences, updatePresentationPreferences, mousePreferences.haptics,
                    { updateMousePreferences(mousePreferences.copy(haptics = it)) }, back,
                )
            }
            Page.PresentationTouchpad -> KokTheme(KokMode.Presentation) {
                PresentationTouchpadScreen(remote, input, mouseInputAllowed, mouseInterruption, mousePreferences,
                    presentationHost != null, onConnect = { openControlConnection(Page.PresentationTouchpad, presentationHost) },
                    onSettings = { page = Page.PresentationMouseSettings }, onBack = { page = Page.Presentation })
            }
            Page.PresentationMouseSettings -> KokTheme(KokMode.Presentation) {
                MouseSettingsScreen(mousePreferences, updateMousePreferences, back)
            }
            Page.PresentationAir -> KokTheme(KokMode.Presentation) {
                AirMouseScreen(remote, input, mouseInputAllowed, mouseInterruption, airMousePreferences,
                    updateAirMousePreferences, presentationHost != null,
                    onConnect = { openControlConnection(Page.PresentationAir, presentationHost) },
                    onSettings = { page = Page.PresentationAirSettings }, onBack = { page = Page.Presentation })
            }
            Page.PresentationAirSettings -> KokTheme(KokMode.Presentation) {
                AirMouseSettingsScreen(airMousePreferences, updateAirMousePreferences, mousePreferences.haptics,
                    { updateMousePreferences(mousePreferences.copy(haptics = it)) }, back)
            }
            Page.Computer -> KokTheme(KokMode.ComputerControl) {
                destinationState.SaveableStateProvider(Page.Computer.name) {
                    ComputerControlScreen(remote, input, mouseInputAllowed, mouseInterruption, mousePreferences,
                        previousHost,
                        onConnect = { openControlConnection(Page.Computer) },
                        onSettings = { page = Page.MouseSettings },
                        onKeyboard = {
                            keyboardReturn = Page.Computer
                            keyboardMode = keyboardPreferences.mode
                            page = Page.Keyboard
                        },
                        onAirMouse = { page = Page.AirMouse },
                        onBack = { page = Page.Home },
                        lan = lan,
                        viewingConnection = lanState.connection,
                        viewingForeground = presentationForeground,
                    )
                }
            }
            Page.MouseSettings -> KokTheme(KokMode.ComputerControl) {
                MouseSettingsScreen(mousePreferences, updateMousePreferences, back)
            }
            Page.Keyboard -> KokTheme(KokMode.ComputerControl) {
                destinationState.SaveableStateProvider(Page.Keyboard.name) {
                    KeyboardScreen(remote, input, mouseInputAllowed, mouseInterruption, keyboardMode,
                        { keyboardMode = it }, keyboardPreferences.layout, previousHost != null,
                        onConnect = { openControlConnection(Page.Keyboard) },
                        onSettings = { page = Page.KeyboardSettings },
                        onBack = { page = keyboardReturn })
                }
            }
            Page.KeyboardSettings -> KokTheme(KokMode.ComputerControl) {
                KeyboardSettingsScreen(keyboardPreferences, updateKeyboardPreferences, mousePreferences.haptics,
                    { updateMousePreferences(mousePreferences.copy(haptics = it)) }, back)
            }
            Page.AirMouse -> KokTheme(KokMode.ComputerControl) {
                AirMouseScreen(remote, input, mouseInputAllowed, mouseInterruption, airMousePreferences,
                    updateAirMousePreferences, previousHost != null,
                    onConnect = { openControlConnection(Page.AirMouse) },
                    onSettings = { page = Page.AirMouseSettings },
                    onBack = back,
                )
            }
            Page.AirMouseSettings -> KokTheme(KokMode.ComputerControl) {
                AirMouseSettingsScreen(airMousePreferences, updateAirMousePreferences, mousePreferences.haptics,
                    { updateMousePreferences(mousePreferences.copy(haptics = it)) }, back)
            }
            Page.Capture -> KokTheme(KokMode.ScreenCapture) {
                destinationState.SaveableStateProvider(Page.Capture.name) {
                    ScreenPreviewScreen(lan, lanState.connection, presentationForeground, remote.mouse, remote.keyboard,
                        back = { page = Page.Home },
                        devices = { deviceReturn = Page.Capture; page = Page.Devices },
                        touchpad = { page = Page.Computer },
                        keyboard = {
                            keyboardReturn = Page.Capture
                            keyboardMode = keyboardPreferences.mode
                            page = Page.Keyboard
                        })
                }
            }
            else -> { val mode = modes.first { it.page == page }; KokTheme(mode.mode) { Feature(mode) { page = Page.Home } } }
        }
        KokTheme { SnackbarHost(notices, Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionMethodsSheet(
    supportsLan: Boolean, options: Boolean, alias: String, grants: LanGrants,
    save: (String, LanGrants) -> Unit, editOptions: () -> Unit, dismiss: () -> Unit,
    bluetooth: () -> Unit, manual: () -> Unit, paste: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = KokTheme.colors.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (options) {
                LanConnectionOptions(alias, grants, save, dismiss)
            } else {
                Text(kokText(stringResource(R.string.s3_methods)), style = KokTypography.sectionTitle)
                LanButton(R.string.bluetooth, bluetooth, KokButtonStyle.Outlined)
                if (supportsLan) {
                    LanButton(R.string.lan_paste_link, paste, KokButtonStyle.Outlined)
                    LanButton(R.string.lan_manual, manual, KokButtonStyle.Outlined)
                    LanButton(R.string.lan_connection_options, editOptions, KokButtonStyle.Text)
                }
            }
        }
    }
}

@Composable
private fun Shell(page: Page, navigate: (Page) -> Unit, content: @Composable () -> Unit) {
    if (page == Page.Devices) {
        Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())) { content() }
            BottomBar(page, navigate, Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 568.dp))
        }
        return
    }
    var navHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = with(density) { navHeight.toDp() } + 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = 600.dp).fillMaxWidth()) { content() }
        }
        BottomBar(page, navigate, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 16.dp).widthIn(max = 568.dp).onSizeChanged { navHeight = it.height })
    }
}

@Composable
private fun Home(state: HidLabState, onConnect: () -> Unit, onMode: (Page) -> Unit, lan: LanState? = null) {
    val wifi = lan?.connection
    val wifiConnecting = lan?.connecting
    val useBluetooth = lan?.wifiSelected != true
    val connected = wifi != null || useBluetooth && state.connection == LinkState.CONNECTED
    val connecting = wifiConnecting != null || useBluetooth && (state.connection == LinkState.CONNECTING || state.pairingAddress != null)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.kok_app_icon), null, Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp)); Label(stringResource(R.string.app_name), 26, 32, FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = KokTheme.colors.card, modifier = Modifier.fillMaxWidth().heightIn(min = 144.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(if (wifi != null || wifiConnecting != null) KokIcons.wifi else R.drawable.ic_huge_laptop, KokTheme.colors.brand, 48.dp, 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Label(wifi?.device?.name ?: wifiConnecting ?: if (useBluetooth && state.connection == LinkState.CONNECTED) state.savedHosts.firstOrNull { it.address == state.connectedAddress }?.alias?.takeIf { it.isNotBlank() } ?: state.connectedName ?: stringResource(R.string.connected_device) else if (connecting) state.targetName ?: stringResource(R.string.connected_device) else stringResource(R.string.no_device), 15, 20, FontWeight.SemiBold)
                        Label(stringResource(if (wifi != null) R.string.lan_wifi_connected else if (wifiConnecting != null || useBluetooth && state.pairingAddress != null) R.string.s3_connecting else if (!useBluetooth) R.string.connect_to_computer else when (state.connection) { LinkState.CONNECTED -> R.string.s3_connected; LinkState.CONNECTING -> R.string.connecting; LinkState.DISCONNECTING -> R.string.disconnecting; else -> R.string.connect_to_computer }), 13, 18, color = if (connected) KokTheme.colors.success.foreground else KokTheme.colors.secondaryText)
                    }
                    if (connecting) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = KokTheme.colors.brand)
                }
                Spacer(Modifier.height(16.dp))
                KokButton(stringResource(if (connected) R.string.manage_connection else R.string.connect_device), onConnect, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp))
            }
        }
        Spacer(Modifier.height(24.dp)); Label(stringResource(R.string.remote_modes), 20, 24, FontWeight.Medium); Spacer(Modifier.height(16.dp))
        BoxWithConstraints {
            val columns = if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                modes.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { mode -> ModeCard(mode, Modifier.weight(1f).fillMaxHeight()) { onMode(mode.page) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCard(mode: Mode, modifier: Modifier, onClick: () -> Unit) {
    val haptic = kokHapticFeedback()
    Surface(onClick = { haptic(); onClick() }, modifier = modifier.heightIn(min = 148.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                IconTile(mode.icon, mode.mode.accent, 40.dp, 12.dp)
                KokIcon(KokIcons.arrowUpRight, null, Modifier.scale(scaleX = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f), 18.dp, mode.mode.accent)
            }
            Spacer(Modifier.height(12.dp)); Label(stringResource(mode.title), 15, 20, FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp)); Label(stringResource(mode.description), 13, 18, color = KokTheme.colors.secondaryText)
        }
    }
}

@Composable private fun IconTile(icon: Int, color: Color, size: Dp, radius: Dp) { Box(Modifier.size(size).background(color.copy(alpha = .10f), RoundedCornerShape(radius)), contentAlignment = Alignment.Center) { KokIcon(icon, null, tint = color) } }
@Composable private fun Label(value: String, size: Int, line: Int, weight: FontWeight = FontWeight.Normal, color: Color = KokTheme.colors.primaryText) { Text(kokText(value), style = KokTypography.body.copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight), color = color) }

@Composable
private fun BottomBar(page: Page, navigate: (Page) -> Unit, modifier: Modifier = Modifier) {
    val items = listOf(Triple(Page.Home, R.string.home, R.drawable.ic_huge_home01), Triple(Page.Devices, R.string.devices, R.drawable.ic_huge_laptop), Triple(Page.Settings, R.string.settings, KokIcons.settings))
    val haptic = kokHapticFeedback()
    Surface(modifier.fillMaxWidth().heightIn(min = 64.dp), shape = RoundedCornerShape(24.dp), color = KokTheme.colors.surface, border = BorderStroke(1.dp, KokTheme.colors.border)) {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { (destination, label, icon) ->
                val selected = page == destination; val color = if (selected) KokTheme.colors.brand else KokTheme.colors.secondaryText
                Column(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = { haptic(); navigate(destination) }), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(56.dp, 30.dp).background(if (selected) KokTheme.colors.brand.copy(alpha = .12f) else Color.Transparent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { KokIcon(icon, null, tint = color) }
                    Label(stringResource(label), 12, 16, color = color)
                }
            }
        }
    }
}

internal fun deviceIcon(category: HostCategory): Int = when (category) {
    HostCategory.Desktop -> R.drawable.ic_huge_computer
    HostCategory.Laptop -> R.drawable.ic_huge_laptop
    HostCategory.Phone -> R.drawable.ic_huge_smart_phone01
    HostCategory.Tablet -> KokIcons.tablet
    HostCategory.Headphones -> KokIcons.headphones
    HostCategory.Speaker -> KokIcons.speaker
    HostCategory.Unknown -> R.drawable.ic_huge_bluetooth
}

@Composable
private fun SettingsScreen(openGallery: () -> Unit, openLab: () -> Unit, openLan: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Header(stringResource(R.string.settings)); Spacer(Modifier.height(24.dp)); Label(stringResource(R.string.tools), 20, 24, FontWeight.Medium); Spacer(Modifier.height(12.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = KokTheme.colors.card) {
            Column {
                SettingsLink(R.drawable.ic_huge_bluetooth, stringResource(R.string.bluetooth_lab), openLab)
                HorizontalDivider(Modifier.padding(start = 52.dp), thickness = 1.dp, color = KokTheme.colors.border)
                SettingsLink(KokIcons.palette, stringResource(R.string.design_gallery), openGallery)
                if (openLan != null) {
                    HorizontalDivider(Modifier.padding(start = 52.dp), thickness = 1.dp, color = KokTheme.colors.border)
                    SettingsLink(KokIcons.wifi, stringResource(R.string.lan_diagnostics), openLan)
                }
            }
        }
    }
}
@Composable private fun SettingsLink(icon: Int, label: String, action: () -> Unit) {
    Surface(onClick = action, color = Color.Transparent, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { KokIcon(icon, null, tint = KokTheme.colors.secondaryText); Spacer(Modifier.width(12.dp)); Label(label, 15, 20) }
    }
}
@Composable private fun Header(title: String) { Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) { Label(title, 26, 32, FontWeight.SemiBold) } }
@Composable private fun Feature(mode: Mode, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { KokIcon(R.drawable.ic_huge_arrow_left01, stringResource(R.string.back), Modifier.rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 180f else 0f), tint = KokTheme.colors.accent) }; Spacer(Modifier.width(8.dp)); Label(stringResource(mode.title), 26, 32, FontWeight.SemiBold, KokTheme.colors.accent)
        }
        Box(Modifier.padding(16.dp)) { Label(stringResource(R.string.coming_soon), 15, 20, color = KokTheme.colors.secondaryText) }
    }
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable private fun Home360Preview() { KokTheme { Shell(Page.Home, {}) { Home(HidLabState(), {}, {}) } } }
@Preview(widthDp = 393, heightDp = 760, showBackground = true)
@Composable private fun Home393Preview() { KokTheme { Shell(Page.Home, {}) { Home(HidLabState(connection = LinkState.CONNECTED, connectedName = "Laptop"), {}, {}) } } }
@Preview(widthDp = 360, heightDp = 760, locale = "ar", showBackground = true)
@Composable private fun HomeArabicPreview() { KokTheme { Shell(Page.Home, {}) { Home(HidLabState(), {}, {}) } } }
@Preview(widthDp = 360, heightDp = 760, fontScale = 1.5f, showBackground = true)
@Composable private fun HomeLargeTextPreview() { KokTheme { Shell(Page.Home, {}) { Home(HidLabState(), {}, {}) } } }
@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable private fun SettingsPreview() { KokTheme { Shell(Page.Settings, {}) { SettingsScreen({}, {}) } } }
