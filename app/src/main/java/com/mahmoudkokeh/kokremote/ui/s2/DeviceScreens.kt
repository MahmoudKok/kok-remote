package com.mahmoudkokeh.kokremote.ui.s2

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.*
import com.mahmoudkokeh.kokremote.ui.theme.*

data class DeviceActions(val permissions: () -> Unit, val enable: () -> Unit, val discoverable: () -> Unit,
    val settings: () -> Unit, val refresh: () -> Unit, val scan: () -> Unit, val stopDiscovery: () -> Unit,
    val pair: (String) -> Unit, val connect: (String) -> Unit, val disconnect: () -> Unit,
    val rename: (String, String) -> Unit, val remove: (String) -> Unit)

@Composable private fun T(id: Int) = stringResource(id)
@Composable private fun Txt(text: String, size: Int = 15, color: androidx.compose.ui.graphics.Color = KokTheme.colors.primaryText, weight: FontWeight = FontWeight.Normal, align: TextAlign? = null) {
    Text(kokText(text), textAlign = align, style = KokTypography.body.copy(fontSize = size.sp, lineHeight = (size + 6).sp, fontWeight = weight), color = color)
}
@Composable private fun Section(title: String) { Spacer(Modifier.height(24.dp)); Txt(title, 20, weight = FontWeight.Medium); Spacer(Modifier.height(12.dp)) }
@Composable private fun Btn(text: String, click: () -> Unit, outlined: Boolean = false, enabled: Boolean = true) {
    KokButton(text, click, Modifier.fillMaxWidth().heightIn(min = 48.dp), if (outlined) KokButtonStyle.Outlined else KokButtonStyle.Primary, enabled = enabled, shape = RoundedCornerShape(16.dp))
}
@Composable private fun Tile(icon: Int, size: Dp = 48.dp, iconSize: Dp = 24.dp, color: androidx.compose.ui.graphics.Color = KokTheme.colors.brand) {
    Box(Modifier.size(size).background(color.copy(alpha = .1f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { KokIcon(icon, null, size = iconSize, tint = color) }
}
@Composable private fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = KokTheme.colors.card) { Column(Modifier.padding(16.dp), content = content) }
}
@Composable private fun RowCard(icon: Int, name: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tile(icon, size = 44.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Txt(name, weight = FontWeight.SemiBold); Txt(subtitle, 13, KokTheme.colors.secondaryText) }
            KokIcon(R.drawable.ic_huge_arrow_right01, null, Modifier.rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 180f else 0f), tint = KokTheme.colors.secondaryText)
        }
    }
}

@Composable
internal fun DeviceActionsMenu(details: (() -> Unit)?, disconnect: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        KokIconButton(R.drawable.ic_huge_menu01, T(R.string.lan_device_actions), { expanded = true })
        DropdownMenu(expanded, { expanded = false }) {
            if (details != null) DropdownMenuItem({ Txt(T(R.string.s3_details)) }, { expanded = false; details() })
            if (disconnect != null) DropdownMenuItem({ Txt(T(R.string.s3_disconnect)) }, { expanded = false; disconnect() })
        }
    }
}

@Composable
internal fun DeviceList(
    state: HidLabState, methods: () -> Unit, scanQr: (() -> Unit)?, details: (String) -> Unit,
    disconnect: () -> Unit, activeLan: (@Composable () -> Unit)?, associatedBluetooth: String?,
    nearby: @Composable () -> Unit, trusted: @Composable () -> Unit, hasTrusted: Boolean,
) {
    val connected = state.connection == LinkState.CONNECTED
    val connecting = state.connection == LinkState.CONNECTING || state.pairingAddress != null
    val savedBluetooth = state.savedHosts.filter { host ->
        host.address != state.connectedAddress && host.address != associatedBluetooth &&
            !(connecting && host.address == state.targetAddress)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(T(R.string.devices), 26, weight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                KokIconButton(R.drawable.ic_huge_add01, T(R.string.s3_methods), methods)
            }
            if (scanQr != null) LanButton(R.string.lan_qr, scanQr, icon = R.drawable.ic_huge_scan_image)
        }
        if (activeLan != null || connected || connecting) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(kokText(T(R.string.s3_active)), style = KokTypography.sectionTitle)
                activeLan?.invoke()
                if (connecting || (connected && (associatedBluetooth == null || associatedBluetooth != state.connectedAddress))) {
                    Surface(Modifier.fillMaxWidth().heightIn(min = 100.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Tile(R.drawable.ic_huge_bluetooth, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                val host = state.savedHosts.firstOrNull { it.address == state.connectedAddress }
                                Txt(if (connected) host?.alias?.ifBlank { host.name } ?: state.connectedName ?: T(R.string.connected_device)
                                    else state.targetName ?: T(R.string.s3_connecting), weight = FontWeight.SemiBold)
                                Txt(T(if (connected) R.string.s3_connected else R.string.s3_connecting), 13,
                                    if (connected) KokTheme.colors.success.foreground else KokTheme.colors.secondaryText)
                            }
                            DeviceActionsMenu(state.connectedAddress?.let { { details(it) } }, disconnect)
                        }
                    }
                }
            }
        }
        nearby()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(kokText(T(R.string.s3_saved)), style = KokTypography.sectionTitle)
            trusted()
            if (savedBluetooth.isEmpty() && !hasTrusted) Txt(T(R.string.s3_empty), 13, KokTheme.colors.secondaryText)
            savedBluetooth.forEach { host ->
                val paired = state.devices.any { it.address == host.address && it.bonded }
                RowCard(deviceIcon(host.category), host.alias.ifBlank { host.name },
                    T(R.string.bluetooth) + " · " + T(if (paired) R.string.s3_pair_status else R.string.s3_unpaired)) {
                    details(host.address)
                }
            }
        }
    }
}

@Composable fun DeviceDestination(
    page: String, state: HidLabState, selected: String?, actions: DeviceActions, back: () -> Unit,
    openDiscovery: () -> Unit, select: (String) -> Unit, done: () -> Unit,
    useConnectedBluetooth: ((String) -> Unit)? = null,
) {
    val title = when (page) { "AddDevice" -> R.string.s3_add; "Discovery" -> R.string.bluetooth; "Details" -> R.string.s3_details; else -> R.string.s3_connection }
    val discovery = page == "Discovery"
    val canSearch = state.foreground && state.enabled == true && state.connectPermission &&
        state.scanPermission && state.pairingAddress == null &&
        state.connection in listOf(LinkState.IDLE, LinkState.DISCONNECTED)
    var autoSearchHandled by rememberSaveable(page) { mutableStateOf(false) }
    val search = {
        autoSearchHandled = true
        actions.scan()
    }
    val stopSearch = {
        autoSearchHandled = true
        actions.stopDiscovery()
    }
    if (discovery) {
        LaunchedEffect(Unit) { actions.refresh() }
        LaunchedEffect(canSearch, state.registered) {
            if (canSearch && state.registered && !autoSearchHandled) search()
        }
        DisposableEffect(Unit) { onDispose { actions.stopDiscovery() } }
    }
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { KokIcon(R.drawable.ic_huge_arrow_left01, T(R.string.back), Modifier.rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 180f else 0f), tint = KokTheme.colors.brand) }; Spacer(Modifier.width(8.dp)); Txt(T(title), 26, weight = FontWeight.SemiBold)
            if (discovery) {
                Spacer(Modifier.weight(1f))
                KokIconButton(KokIcons.refresh, T(R.string.s3_refresh), search,
                    enabled = canSearch && !state.scanning && !state.discoveryStarting, tint = KokTheme.colors.brand)
            }
        }
        when (page) {
            "AddDevice" -> AddContent(openDiscovery)
            "Discovery" -> DiscoveryContent(state, actions, select, done, canSearch, search, stopSearch)
            "Connection" -> ConnectionContent(state, selected, actions, select, done)
            "Details" -> DetailsContent(state, selected, actions, select, done, useConnectedBluetooth)
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable private fun AddContent(open: () -> Unit) {
    Spacer(Modifier.height(24.dp)); Txt(T(R.string.s3_intro), 32, weight = FontWeight.SemiBold); Spacer(Modifier.height(8.dp)); Txt(T(R.string.s3_choose), color = KokTheme.colors.secondaryText)
    Spacer(Modifier.height(24.dp)); CardBox {
        Tile(R.drawable.ic_huge_bluetooth, 56.dp, 32.dp); Spacer(Modifier.height(12.dp)); Txt(T(R.string.bluetooth), 20, weight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp)); Txt(T(R.string.s3_bt_desc), color = KokTheme.colors.secondaryText); Spacer(Modifier.height(8.dp)); Txt(T(R.string.s3_no_software), 13)
        Spacer(Modifier.height(16.dp)); Btn(T(R.string.s3_bt_action), open)
    }
}

@Composable
private fun DiscoveryContent(
    state: HidLabState,
    actions: DeviceActions,
    select: (String) -> Unit,
    done: () -> Unit,
    canSearch: Boolean,
    search: () -> Unit,
    stopSearch: () -> Unit,
) {
    var showOther by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(24.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        DiscoveryIllustration(state.scanning)
        Spacer(Modifier.height(16.dp))
        Txt(T(if (state.scanning) R.string.s3_searching else R.string.s3_search_ready),
            20, weight = FontWeight.Medium, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(T(R.string.s31_discovery_instruction), color = KokTheme.colors.secondaryText, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        when {
            state.hardware == false -> Txt(T(R.string.s3_unavailable))
            state.scanning || state.discoveryStarting -> DiscoveryAction(T(R.string.s3_stop), stopSearch)
            !state.connectPermission -> DiscoveryAction(T(R.string.s3_permission), actions.permissions)
            state.enabled == false -> DiscoveryAction(T(R.string.s3_enable), actions.enable)
            !state.scanPermission -> DiscoveryAction(T(R.string.s3_permission), actions.permissions)
            else -> DiscoveryAction(T(R.string.s3_search), search, enabled = canSearch)
        }
    }

    val savedAddresses = state.savedHosts.mapTo(hashSetOf()) { it.address }
    val devices = state.devices.distinctBy { it.address }
    val computers = devices.filter {
        it.address == state.connectedAddress || it.address in savedAddresses ||
            it.category == HostCategory.Desktop || it.category == HostCategory.Laptop
    }.sortedBy {
        when {
            it.address == state.connectedAddress -> 0
            it.bonded -> 1
            state.scanning && it.seenThisScan -> 2
            else -> 3
        }
    }
    val others = devices - computers.toSet()

    Section(T(R.string.s31_available_computers))
    if (computers.isEmpty()) {
        val emptyMessage = when {
            state.scanning -> R.string.s31_empty_searching
            others.isNotEmpty() -> R.string.s31_empty_check_other
            else -> R.string.s31_empty_computers
        }
        Txt(T(emptyMessage), 13, KokTheme.colors.secondaryText)
    }
    computers.forEach { DiscoveryRow(it, state, select, done) }
    Spacer(Modifier.height(12.dp))
    DiscoveryAction(T(R.string.s3_other), { showOther = !showOther }, expanded = showOther)
    if (showOther) {
        if (others.isEmpty()) Txt(T(R.string.s3_none), 13, KokTheme.colors.secondaryText)
        others.forEach { DiscoveryRow(it, state, select, done) }
    }
    DiscoveryAction(T(R.string.s3_trouble), { showHelp = !showHelp }, expanded = showHelp)
    if (showHelp) {
        CardBox {
            Txt(T(R.string.s31_discovery_help), 13, KokTheme.colors.secondaryText)
            Spacer(Modifier.height(8.dp))
            Txt(T(R.string.s3_trouble_text), 13, KokTheme.colors.secondaryText)
            Spacer(Modifier.height(8.dp))
            if (!state.advertisePermission) {
                DiscoveryAction(T(R.string.s3_permission), actions.permissions)
            }
            DiscoveryAction(T(R.string.s3_discoverable), {
                stopSearch()
                actions.discoverable()
            }, enabled = state.enabled == true && state.advertisePermission && state.registered)
            DiscoveryAction(T(R.string.s3_system_settings), actions.settings)
        }
    }
}

@Composable
private fun DiscoveryAction(label: String, click: () -> Unit, enabled: Boolean = true, expanded: Boolean? = null) {
    val text = if (expanded == null) label else stringResource(
        if (expanded) R.string.s31_hide_section else R.string.s31_show_section, label
    )
    KokButton(text, click, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text, enabled = enabled)
}

@Composable
private fun DiscoveryRow(host: PairedHost, state: HidLabState, select: (String) -> Unit, done: () -> Unit) {
    val connected = state.connection == LinkState.CONNECTED && state.connectedAddress == host.address
    val status = when {
        connected -> R.string.connected
        state.enabled == true && state.connectPermission && host.bonded -> R.string.s3_pair_status
        state.scanning && host.seenThisScan -> R.string.s31_ready_to_pair
        else -> R.string.s3_previous
    }
    val saved = state.savedHosts.firstOrNull { it.address == host.address }
    RowCard(deviceIcon(host.category), saved?.alias?.ifBlank { host.name } ?: host.name, T(status)) {
        if (connected) done() else select(host.address)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable private fun ConnectionContent(state: HidLabState, address: String?, actions: DeviceActions, select: (String) -> Unit, done: () -> Unit) {
    val connected = state.connection == LinkState.CONNECTED && state.connectedAddress == address
    val connectingToTarget = state.connection == LinkState.CONNECTING && state.targetAddress == address
    if (address != null && state.pairingAddress == address && !connectingToTarget && !connected) {
        PairingContent(state, address) {
            actions.disconnect()
            done()
        }
        return
    }
    val connecting = connectingToTarget || (address != null && state.attemptAddress != address && !connected)
    val failed = !connected && !connecting
    val color = if (connected) KokTheme.colors.success.foreground else if (failed) KokTheme.colors.error.foreground else KokTheme.colors.brand
    val icon = if (connected) R.drawable.ic_huge_tick01 else if (failed) R.drawable.ic_huge_alert02 else R.drawable.ic_huge_bluetooth
    val title = when { connected -> R.string.s3_connected_title; connecting -> R.string.s3_connecting; else -> R.string.s3_failed }
    val subtitle = when { connected -> R.string.s3_ready; connecting -> R.string.s3_instructions; else -> when { !state.connectPermission -> R.string.s3_permission_failure; state.enabled != true -> R.string.s3_enable_failure; !state.registered -> R.string.s3_registration_failure; else -> R.string.s3_failed_help } }
    Spacer(Modifier.height(24.dp)); Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).background(color.copy(alpha = .12f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) { KokIcon(icon, null, size = 40.dp, tint = color) }
        if (connectingToTarget && systemMotionEnabled()) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(Modifier.size(24.dp), color = color, strokeWidth = 2.dp) }; Spacer(Modifier.height(16.dp)); Txt(T(title), 26, weight = FontWeight.SemiBold); Spacer(Modifier.height(8.dp)); Txt(T(subtitle), color = KokTheme.colors.secondaryText)
    }
    Spacer(Modifier.height(32.dp)); CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) { Tile(R.drawable.ic_huge_laptop); Spacer(Modifier.width(12.dp)); Txt(state.savedHosts.firstOrNull { it.address == address }?.let { it.alias.ifBlank { it.name } } ?: state.devices.firstOrNull { it.address == address }?.name ?: state.targetName ?: T(R.string.s3_unknown), weight = FontWeight.SemiBold) }
    }
    Spacer(Modifier.height(24.dp))
    when { connected -> Btn(T(R.string.s3_done), done)
        failed -> { Btn(T(R.string.s3_retry), { address?.let(select) }); Spacer(Modifier.height(12.dp)); var show by remember { mutableStateOf(false) }; Btn(T(R.string.s3_trouble), { show = true }, outlined = true)
            if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(T(R.string.s3_trouble)) }, text = { Text(T(R.string.s3_trouble_text)) }, confirmButton = { TextButton(onClick = { show = false; actions.settings() }) { Text(T(R.string.s3_system_settings)) } }, dismissButton = { TextButton(onClick = { show = false }) { Text(T(R.string.s3_done)) } })
        }
        else -> Btn(T(R.string.s3_cancel), { actions.disconnect(); done() }, outlined = true)
    }
}

@Composable
private fun PairingContent(state: HidLabState, address: String, cancel: () -> Unit) {
    val device = state.devices.firstOrNull { it.address == address }
    val saved = state.savedHosts.firstOrNull { it.address == address }
    val name = saved?.alias?.takeIf { it.isNotBlank() } ?: device?.name ?: state.targetName ?: T(R.string.s3_unknown)
    val category = device?.category ?: saved?.category ?: HostCategory.Unknown

    Spacer(Modifier.height(24.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PairingIllustration()
        Spacer(Modifier.height(16.dp))
        Txt(T(R.string.s31_pair_heading), 26, weight = FontWeight.SemiBold, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(T(R.string.s31_pair_message), color = KokTheme.colors.secondaryText, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(T(R.string.s31_pair_instruction), weight = FontWeight.Medium, align = TextAlign.Center)
    }
    Spacer(Modifier.height(24.dp))
    CardBox {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Tile(deviceIcon(category))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(name, weight = FontWeight.SemiBold)
                Txt(T(R.string.s31_pair_waiting), 13, KokTheme.colors.secondaryText)
            }
            Spacer(Modifier.width(12.dp))
            if (systemMotionEnabled()) {
                CircularProgressIndicator(Modifier.size(20.dp), color = KokTheme.colors.brand, strokeWidth = 2.dp)
            } else {
                KokIcon(R.drawable.ic_huge_timer01, null, size = 20.dp, tint = KokTheme.colors.brand)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    CardBox { Txt(T(R.string.s31_pair_pin), color = KokTheme.colors.secondaryText) }
    Spacer(Modifier.height(24.dp))
    Btn(T(R.string.s31_cancel_pairing), cancel, outlined = true)
}

@Composable private fun DetailsContent(
    state: HidLabState, address: String?, actions: DeviceActions, select: (String) -> Unit, done: () -> Unit,
    useConnectedBluetooth: ((String) -> Unit)?,
) {
    val host = state.savedHosts.firstOrNull { it.address == address }
    if (host == null) { Spacer(Modifier.height(24.dp)); Txt(T(R.string.s3_unknown)); return }
    val current = state.devices.firstOrNull { it.address == address }
    val connected = state.connectedAddress == address && state.connection == LinkState.CONNECTED
    var rename by rememberSaveable { mutableStateOf(false) }; var remove by rememberSaveable { mutableStateOf(false) }
    var alias by rememberSaveable(address) { mutableStateOf(host.alias.ifBlank { host.name }) }
    Spacer(Modifier.height(24.dp)); Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Tile(deviceIcon(host.category), 88.dp, 40.dp); Spacer(Modifier.height(8.dp)); Txt(host.alias.ifBlank { host.name }, 26, weight = FontWeight.SemiBold)
    }
    Section(T(R.string.s3_details)); CardBox {
        val type = when (host.category) { HostCategory.Desktop -> R.string.s3_desktop; HostCategory.Laptop -> R.string.s3_laptop; HostCategory.Phone -> R.string.s3_phone; HostCategory.Tablet -> R.string.s3_tablet; HostCategory.Headphones, HostCategory.Speaker -> R.string.s3_audio; else -> R.string.s3_unknown }
        Info(T(R.string.s3_type), T(type)); Info(T(R.string.s3_status), T(if (connected) R.string.s3_connected else R.string.s3_disconnected)); Info(T(R.string.s3_method), T(R.string.bluetooth)); Info(T(R.string.s3_pairing), T(if (!state.connectPermission || state.enabled != true) R.string.s3_unknown else if (current?.bonded == true) R.string.s3_pair_status else R.string.s3_unpaired)); Info(T(R.string.s3_address), host.address)
    }
    Spacer(Modifier.height(24.dp))
    if (connected && useConnectedBluetooth != null) {
        Btn(T(R.string.lan_use_bluetooth_input), { useConnectedBluetooth(host.address); done() })
        Spacer(Modifier.height(12.dp))
    }
    Btn(T(if (connected) R.string.s3_disconnect else R.string.s3_connect), { if (connected) actions.disconnect() else select(host.address) })
    Spacer(Modifier.height(12.dp)); Btn(T(R.string.s3_rename), { rename = true }, outlined = true)
    Spacer(Modifier.height(12.dp)); Btn(T(R.string.s3_remove), { remove = true }, outlined = true)
    Spacer(Modifier.height(12.dp)); Btn(T(R.string.s3_system_settings), actions.settings, outlined = true)
    if (rename) AlertDialog(onDismissRequest = { rename = false }, title = { Text(T(R.string.s3_rename)) }, text = { OutlinedTextField(alias, { alias = it }, label = { Text(T(R.string.s3_name)) }, singleLine = true) }, confirmButton = { TextButton(onClick = { actions.rename(host.address, alias); rename = false }) { Text(T(R.string.s3_save)) } }, dismissButton = { TextButton(onClick = { rename = false }) { Text(T(R.string.s3_cancel)) } })
    if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text(T(R.string.s3_remove)) }, text = { Text(T(R.string.s3_remove_help)) }, confirmButton = { TextButton(onClick = { actions.remove(host.address); remove = false; done() }) { Text(T(R.string.s3_remove)) } }, dismissButton = { TextButton(onClick = { remove = false }) { Text(T(R.string.s3_cancel)) } })
}
@Composable private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Txt(label, 13, KokTheme.colors.secondaryText); Spacer(Modifier.width(12.dp)); Txt(value, 13) }
    HorizontalDivider(color = KokTheme.colors.border)
}
