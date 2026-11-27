package com.mahmoudkokeh.kokremote.ui.s2

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.tooling.preview.Preview
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.HidLabState
import com.mahmoudkokeh.kokremote.hid.HostCategory
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.ui.theme.*

private enum class Page { Home, Devices, Settings, Presentation, Computer, Terminal, Capture, Lab, Gallery }
private data class Mode(val page: Page, val title: Int, val description: Int, val icon: Int, val mode: KokMode)
private val modes = listOf(
    Mode(Page.Presentation, R.string.presentation, R.string.presentation_desc, KokIcons.presentation, KokMode.Presentation),
    Mode(Page.Computer, R.string.computer_control, R.string.computer_desc, R.drawable.ic_huge_mouse01, KokMode.ComputerControl),
    Mode(Page.Terminal, R.string.terminal, R.string.terminal_desc, KokIcons.terminal, KokMode.Terminal),
    Mode(Page.Capture, R.string.screen_capture, R.string.capture_desc, KokIcons.screenCapture, KokMode.ScreenCapture),
)

@Composable
fun S2App(state: HidLabState, lab: @Composable (() -> Unit, () -> Unit) -> Unit, gallery: @Composable (() -> Unit) -> Unit) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    BackHandler(page != Page.Home) { page = when (page) { Page.Lab -> Page.Devices; Page.Gallery -> Page.Settings; else -> Page.Home } }
    when (page) {
        Page.Lab -> lab({ page = Page.Devices }, { page = Page.Gallery })
        Page.Gallery -> gallery { page = Page.Settings }
        Page.Home, Page.Devices, Page.Settings -> KokTheme {
            Shell(page, { page = it }) {
                when (page) {
                    Page.Home -> Home(state, { page = Page.Devices }, { page = it })
                    Page.Devices -> Devices(state) { page = Page.Lab }
                    else -> SettingsScreen({ page = Page.Gallery }, { page = Page.Lab })
                }
            }
        }
        else -> { val mode = modes.first { it.page == page }; KokTheme(mode.mode) { Feature(mode) { page = Page.Home } } }
    }
}

@Composable
private fun Shell(page: Page, navigate: (Page) -> Unit, content: @Composable () -> Unit) {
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
private fun Home(state: HidLabState, onConnect: () -> Unit, onMode: (Page) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.kok_app_icon), null, Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp)); Label(stringResource(R.string.app_name), 26, 32, FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = KokTheme.colors.card, modifier = Modifier.fillMaxWidth().heightIn(min = 144.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(R.drawable.ic_huge_laptop, KokTheme.colors.brand, 48.dp, 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Label(if (state.connection == LinkState.CONNECTED) state.connectedName ?: stringResource(R.string.connected_device) else stringResource(R.string.no_device), 15, 20, FontWeight.SemiBold)
                        Label(stringResource(when (state.connection) { LinkState.CONNECTED -> R.string.connected; LinkState.CONNECTING -> R.string.connecting; LinkState.DISCONNECTING -> R.string.disconnecting; else -> R.string.connect_to_computer }), 13, 18, color = KokTheme.colors.secondaryText)
                    }
                }
                Spacer(Modifier.height(16.dp))
                KokButton(stringResource(R.string.connect_device), onConnect, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp))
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
    val haptic = LocalHapticFeedback.current
    Surface(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }, modifier = modifier.heightIn(min = 148.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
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
    val haptic = LocalHapticFeedback.current
    Surface(modifier.fillMaxWidth().heightIn(min = 64.dp), shape = RoundedCornerShape(24.dp), color = KokTheme.colors.surface, border = BorderStroke(1.dp, KokTheme.colors.border)) {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { (destination, label, icon) ->
                val selected = page == destination; val color = if (selected) KokTheme.colors.brand else KokTheme.colors.secondaryText
                Column(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); navigate(destination) }), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(56.dp, 30.dp).background(if (selected) KokTheme.colors.brand.copy(alpha = .12f) else Color.Transparent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { KokIcon(icon, null, tint = color) }
                    Label(stringResource(label), 12, 16, color = color)
                }
            }
        }
    }
}

@Composable
private fun Devices(state: HidLabState, openLab: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Header(stringResource(R.string.devices)); Spacer(Modifier.height(16.dp))
        Surface(onClick = openLab, shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(R.drawable.ic_huge_bluetooth, KokTheme.colors.brand, 48.dp, 16.dp); Spacer(Modifier.width(12.dp))
                Column { Label(stringResource(R.string.bluetooth), 15, 20, FontWeight.SemiBold); Label(stringResource(R.string.manage_connection), 13, 18, color = KokTheme.colors.secondaryText) }
            }
        }
        Spacer(Modifier.height(24.dp)); Label(stringResource(R.string.known_devices), 20, 24, FontWeight.Medium); Spacer(Modifier.height(12.dp))
        val devices = state.devices.filter { it.bonded }
        if (devices.isEmpty()) Label(stringResource(R.string.no_known_devices), 13, 18, color = KokTheme.colors.secondaryText)
        devices.forEach { device ->
            Surface(onClick = openLab, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), color = KokTheme.colors.card, shape = RoundedCornerShape(20.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    KokIcon(deviceIcon(device.category), null, tint = KokTheme.colors.secondaryText); Spacer(Modifier.width(12.dp))
                    Column { Label(device.name, 15, 20, FontWeight.SemiBold); Label(device.address, 13, 18, color = KokTheme.colors.secondaryText) }
                }
            }; Spacer(Modifier.height(12.dp))
        }
    }
}

private fun deviceIcon(category: HostCategory): Int = when (category) {
    HostCategory.Desktop -> R.drawable.ic_huge_computer
    HostCategory.Laptop -> R.drawable.ic_huge_laptop
    HostCategory.Phone -> R.drawable.ic_huge_smart_phone01
    HostCategory.Tablet -> KokIcons.tablet
    HostCategory.Headphones -> KokIcons.headphones
    HostCategory.Speaker -> KokIcons.speaker
    HostCategory.Unknown -> R.drawable.ic_huge_bluetooth
}

@Composable
private fun SettingsScreen(openGallery: () -> Unit, openLab: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Header(stringResource(R.string.settings)); Spacer(Modifier.height(24.dp)); Label(stringResource(R.string.tools), 20, 24, FontWeight.Medium); Spacer(Modifier.height(12.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = KokTheme.colors.card) {
            Column {
                SettingsLink(R.drawable.ic_huge_bluetooth, stringResource(R.string.bluetooth_lab), openLab)
                HorizontalDivider(Modifier.padding(start = 52.dp), thickness = 1.dp, color = KokTheme.colors.border)
                SettingsLink(KokIcons.palette, stringResource(R.string.design_gallery), openGallery)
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
@Composable private fun DevicesPreview() { KokTheme { Shell(Page.Devices, {}) { Devices(HidLabState(), {}) } } }
@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable private fun SettingsPreview() { KokTheme { Shell(Page.Settings, {}) { SettingsScreen({}, {}) } } }
