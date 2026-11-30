package com.mahmoudkokeh.kokremote.ui.s2

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.hid.MouseButtonMask
import com.mahmoudkokeh.kokremote.ui.theme.*
import com.mahmoudkokeh.kokremote.input.RemoteControlState
import com.mahmoudkokeh.kokremote.input.RemoteInput
import com.mahmoudkokeh.kokremote.lan.LanConnection
import com.mahmoudkokeh.kokremote.lan.LanController
import kotlinx.coroutines.delay

private val MinimumPadHeight = 220.dp
private val ButtonHeight = 64.dp
private val ShortcutHeight = 72.dp
private val SmallLabel = KokTypography.secondaryBody.copy(fontSize = 12.sp, lineHeight = 18.sp)

@Composable
internal fun PresentationTouchpadScreen(
    state: RemoteControlState,
    controller: RemoteInput,
    inputAllowed: Boolean,
    interruption: Int,
    preferences: MousePreferences,
    previousHost: Boolean,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val connected = state.mouse
    val enabled = connected && inputAllowed
    val mouse = remember(controller, state.session, interruption, enabled) {
        if (enabled) ComputerMouseInput(controller, state.session) else null
    }
    DisposableEffect(mouse) {
        onDispose { mouse?.dispose() }
    }
    fun leave(action: () -> Unit) {
        mouse?.dispose()
        action()
    }
    BackHandler { leave(onBack) }
    val connecting = state.connection == LinkState.CONNECTING
    Column(
        Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
            .padding(horizontal = KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ComputerTopBar(R.string.mouse_touchpad, { leave(onBack) }, settings = { leave(onSettings) }, titleSize = 26.sp)
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth()) {
            val padHeight = (maxHeight - 104.dp).coerceIn(112.dp, 460.dp)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
                verticalArrangement = Arrangement.spacedBy(KokSpacing.medium),
            ) {
                TouchSurface(mouse, connected, preferences, Modifier.fillMaxWidth().height(padHeight)) {
                    DisconnectedPad(connecting, previousHost, { leave(onConnect) }, state.wifi)
                }
                MouseButtons(mouse)
            }
        }
    }
}

@Composable
internal fun ComputerControlScreen(
    state: RemoteControlState,
    controller: RemoteInput,
    inputAllowed: Boolean,
    interruption: Int,
    preferences: MousePreferences,
    previousHost: String?,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onKeyboard: () -> Unit,
    onAirMouse: () -> Unit,
    onBack: () -> Unit,
    lan: LanController? = null,
    viewingConnection: LanConnection? = null,
    viewingForeground: Boolean = false,
) {
    val connected = state.connection == LinkState.CONNECTED && (!state.wifi || state.mouse)
    val enabled = state.mouse && inputAllowed
    val mouse = remember(controller, state.session, interruption, enabled) {
        ComputerMouseInput(controller, state.session)
    }
    DisposableEffect(mouse, enabled) {
        onDispose { if (enabled) mouse.dispose() }
    }
    val viewer = viewingConnection
    val viewerPin = viewer?.device?.peer?.pin
    var previewPin by rememberSaveable { mutableStateOf<String?>(null) }
    val preview = previewPin != null && (viewerPin == null || previewPin == viewerPin)
    LaunchedEffect(viewerPin) {
        if (viewerPin != null && previewPin != viewerPin) previewPin = null
    }
    val canView = viewer != null && viewer.grants.view && "cursor-preview" in viewer.device.peer.capabilities
    val togglePreview: (() -> Unit)? = if (viewer != null || preview) ({ previewPin = if (preview) null else viewerPin }) else null
    ComputerControlContent(state, connected, mouse.takeIf { enabled }, preferences, previousHost != null,
        onConnect, { mouse.dispose(); onSettings() }, { mouse.dispose(); onKeyboard() },
        { mouse.dispose(); onAirMouse() }, { mouse.dispose(); onBack() },
        togglePreview = togglePreview,
        preview = if (preview && lan != null) { maximum ->
            CursorPreviewPanel(lan, viewer, canView, viewingForeground, maximum) { previewPin = null }
        } else null)
}

@Composable
private fun ComputerControlContent(
    state: RemoteControlState,
    connected: Boolean,
    mouse: ComputerMouseInput?,
    preferences: MousePreferences,
    hasPreviousHost: Boolean,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onKeyboard: () -> Unit,
    onAirMouse: () -> Unit,
    onBack: () -> Unit,
    togglePreview: (() -> Unit)? = null,
    preview: (@Composable (Dp) -> Unit)? = null,
) {
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val close = {
        if (fullscreen) fullscreen = false else onBack()
    }
    BackHandler { close() }
    val connecting = state.connection == LinkState.CONNECTING
    val restrictShortcuts = state.wifi && state.connection == LinkState.CONNECTED
    val keyboardAction = onKeyboard.takeIf { !restrictShortcuts || state.keyboard }
    val airMouseAction = onAirMouse.takeIf { !restrictShortcuts || state.mouse }

    Column(
        Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
            .padding(start = KokSpacing.large, end = KokSpacing.large, bottom = KokSpacing.large),
    ) {
        ComputerTopBar(R.string.computer_control, close, fullscreen, settings = onSettings.takeUnless { fullscreen },
            preview = togglePreview.takeUnless { fullscreen })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale
            val availableHeight = maxHeight
            val sidePane = maxWidth >= 560.dp && availableHeight < 610.dp
            val extraFontScale = (fontScale - 1f).coerceAtLeast(0f)
            val compact = !sidePane && availableHeight < (524 + extraFontScale * 128).dp
            val previewOpen = !fullscreen && preview != null
            val overlayFullscreen = previewOpen || compact || sidePane && availableHeight < (280 + extraFontScale * 32).dp
            val extraControlsHeight = (availableHeight - MinimumPadHeight - ButtonHeight -
                KokSpacing.medium * 2 - (extraFontScale * 32).dp)
                .coerceIn(0.dp, 112.dp)
            val showCompactShortcuts = !sidePane && (previewOpen || compact && extraControlsHeight < 48.dp)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.large)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(KokSpacing.medium),
                ) {
                    if (!fullscreen && !sidePane && !compact && !previewOpen) {
                        ComputerDeviceSummary(state, connected)
                    }
                    if (!fullscreen && !overlayFullscreen) {
                        TouchpadHeading(connected) { fullscreen = true }
                    }
                    if (previewOpen && preview != null) {
                        val padHeight = if (sidePane) 144.dp else 160.dp
                        val reserved = padHeight + (if (sidePane) 0.dp else ButtonHeight) +
                            KokSpacing.medium * 2 + (extraFontScale * 32).dp
                        preview((availableHeight - reserved).coerceIn(0.dp, 360.dp))
                    }
                    // This surface and the buttons keep their keys when fullscreen changes.
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        TouchSurface(
                            mouse = mouse,
                            connected = connected,
                            preferences = preferences,
                            modifier = Modifier.fillMaxSize().heightIn(min = if (previewOpen) 144.dp else MinimumPadHeight),
                        ) {
                            DisconnectedPad(connecting, hasPreviousHost, onConnect, state.wifi, state.connection == LinkState.CONNECTED)
                        }
                        if (!fullscreen && overlayFullscreen && connected) {
                            Box(Modifier.align(Alignment.TopEnd)) {
                                KokIconButton(
                                    R.drawable.ic_huge_maximize_screen, stringResource(R.string.mouse_fullscreen),
                                    { fullscreen = true }, tint = KokTheme.colors.accent,
                                )
                            }
                        }
                        if (!fullscreen && showCompactShortcuts) {
                            Row(Modifier.align(Alignment.TopStart)) {
                                KokIconButton(R.drawable.ic_huge_keyboard, stringResource(R.string.mouse_keyboard),
                                    keyboardAction ?: {}, enabled = keyboardAction != null, tint = KokTheme.colors.accent)
                                KokIconButton(R.drawable.ic_huge_cursor_move01, stringResource(R.string.mouse_air),
                                    airMouseAction ?: {}, enabled = airMouseAction != null, tint = KokTheme.colors.accent)
                            }
                        }
                    }
                    if (!sidePane) {
                        Column(verticalArrangement = Arrangement.spacedBy(if (compact) KokSpacing.medium else KokSpacing.large)) {
                            MouseButtons(mouse)
                            if (!fullscreen && !previewOpen) {
                                if (!compact) {
                                    ShortcutTiles(keyboardAction, airMouseAction)
                                } else if (extraControlsHeight >= 48.dp) {
                                    Column(
                                        Modifier.fillMaxWidth().heightIn(max = extraControlsHeight)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                                    ) {
                                        ComputerDeviceSummary(state, connected)
                                        ShortcutTiles(keyboardAction, airMouseAction)
                                    }
                                }
                            }
                        }
                    }
                }
                if (sidePane) {
                    Column(
                        Modifier.width(if (fullscreen) 228.dp else 256.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                    ) {
                        if (!fullscreen) {
                            Column(
                                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                            ) {
                                ComputerDeviceSummary(state, connected)
                                ShortcutTiles(keyboardAction, airMouseAction)
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        MouseButtons(mouse)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComputerTopBar(
    title: Int, onBack: () -> Unit, fullscreen: Boolean = false, settings: (() -> Unit)? = null,
    settingsLabel: Int = R.string.mouse_settings, titleSize: TextUnit = 24.sp,
    preview: (() -> Unit)? = null,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val feedback = kokHapticFeedback()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onBack(); feedback() }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                KokIcon(
                    if (fullscreen) R.drawable.ic_huge_minimize_screen else R.drawable.ic_huge_arrow_left01,
                    stringResource(if (fullscreen) R.string.mouse_exit_fullscreen else R.string.back),
                    modifier = Modifier.rotate(if (!fullscreen && rtl) 180f else 0f),
                    tint = KokTheme.colors.accent,
                )
            }
        }
        Text(kokText(stringResource(title)), Modifier.weight(1f).padding(horizontal = KokSpacing.small),
            style = KokTypography.screenTitle.copy(fontSize = titleSize), color = KokTheme.colors.primaryText)
        if (preview != null) {
            KokIconButton(KokIcons.screenCapture, stringResource(R.string.lan_cursor_preview), preview,
                tint = KokTheme.colors.accent)
        }
        if (settings != null) {
            KokIconButton(KokIcons.settings, stringResource(settingsLabel), settings, tint = KokTheme.colors.accent)
        }
    }
}

@Composable
internal fun ComputerDeviceSummary(
    state: RemoteControlState,
    connected: Boolean,
    status: Int = if (connected) R.string.connected else R.string.disconnected,
) {
    val name = state.name ?: stringResource(if (connected) R.string.connected_device else R.string.no_device)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(KokTheme.colors.card, KokShapes.large)
            .padding(KokSpacing.medium),
        horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KokIcon(if (state.wifi) KokIcons.wifi else deviceIcon(state.category), null, tint = KokTheme.colors.accent)
        Column(Modifier.weight(1f)) {
            Text(kokText(name), style = KokTypography.body.copy(fontWeight = FontWeight.SemiBold),
                color = KokTheme.colors.primaryText)
            Text(
                kokText(stringResource(if (state.wifi && connected) R.string.lan_wifi_connected else status)),
                style = SmallLabel, color = if (connected) KokTheme.colors.success.foreground else KokTheme.colors.secondaryText,
            )
        }
    }
}

@Composable
private fun TouchpadHeading(connected: Boolean, fullscreen: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(kokText(stringResource(R.string.mouse_touchpad)), Modifier.weight(1f),
            style = KokTypography.body.copy(fontWeight = FontWeight.Medium), color = KokTheme.colors.secondaryText)
        KokIconButton(R.drawable.ic_huge_maximize_screen, stringResource(R.string.mouse_fullscreen), fullscreen,
            enabled = connected, tint = KokTheme.colors.accent)
    }
}

@Composable
private fun TouchSurface(
    mouse: ComputerMouseInput?,
    connected: Boolean,
    preferences: MousePreferences,
    modifier: Modifier,
    disconnected: @Composable () -> Unit,
) {
    var interacting by remember(mouse) { mutableStateOf(false) }
    var hintVisible by remember(mouse) { mutableStateOf(true) }
    val currentSettings by rememberUpdatedState(preferences)
    val feedback by rememberUpdatedState(kokHapticFeedback())

    LaunchedEffect(interacting, mouse) {
        if (!interacting && !hintVisible) {
            delay(1_800)
            hintVisible = true
        }
    }
    val gesture = if (mouse == null) Modifier else Modifier.pointerInput(mouse) {
        trackTouchpad(mouse, { currentSettings }, { active ->
            if (active) hintVisible = false
            interacting = active
        }, { feedback() })
    }
    val colors = KokTheme.colors
    val touchpadLabel = stringResource(R.string.mouse_touchpad)
    Box(
        modifier.clip(KokShapes.extraLarge)
            .background(colors.surface)
            .border(1.dp, colors.border, KokShapes.extraLarge)
            .drawWithCache {
                val gap = KokSpacing.large.toPx()
                val radius = 0.75.dp.toPx()
                val dots = colors.secondaryText.copy(alpha = 0.11f)
                val firstX = (size.width % gap + gap) / 2f
                val firstY = (size.height % gap + gap) / 2f
                onDrawBehind {
                    var y = firstY
                    while (y < size.height) {
                        var x = firstX
                        while (x < size.width) {
                            drawCircle(dots, radius, Offset(x, y))
                            x += gap
                        }
                        y += gap
                    }
                }
            }
            .then(gesture)
            .semantics { if (connected) contentDescription = touchpadLabel },
        contentAlignment = Alignment.Center,
    ) {
        if (!connected) {
            disconnected()
        } else if (systemMotionEnabled()) {
            val fade = remember {
                spring<Float>(dampingRatio = KokMotion.springDamping, stiffness = KokMotion.springStiffness)
            }
            AnimatedVisibility(hintVisible, enter = fadeIn(fade), exit = fadeOut(fade)) {
                TouchpadHint(preferences.tapToClick)
            }
        } else if (hintVisible) {
            TouchpadHint(preferences.tapToClick)
        }
    }
}

@Composable
private fun TouchpadHint(tapToClick: Boolean) {
    BoxWithConstraints(Modifier.padding(KokSpacing.large), contentAlignment = Alignment.Center) {
        val showIcon = maxHeight >= 100.dp
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KokSpacing.small),
        ) {
            if (showIcon) {
                KokIcon(R.drawable.ic_huge_touch01, null, size = KokIconSize.feature, tint = KokTheme.colors.accent)
            }
            CenteredMouseLabel(R.string.mouse_swipe, KokTypography.body)
            CenteredMouseLabel(if (tapToClick) R.string.mouse_tap_scroll else R.string.mouse_scroll_hint,
                SmallLabel, KokTheme.colors.secondaryText)
        }
    }
}

@Composable
private fun DisconnectedPad(connecting: Boolean, previousHost: Boolean, connect: () -> Unit, wifi: Boolean, unavailable: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KokSpacing.medium),
    ) {
        KokIcon(if (wifi) KokIcons.wifi else R.drawable.ic_huge_bluetooth, null, tint = KokTheme.colors.accent, size = KokIconSize.large)
        CenteredMouseLabel(
            when {
                connecting -> R.string.s3_connecting
                unavailable -> R.string.lan_input_denied
                previousHost -> R.string.mouse_connection_lost
                else -> R.string.mouse_connect_prompt
            }, KokTypography.body,
        )
        KokButton(
            stringResource(when {
                connecting -> R.string.s3_connection
                previousHost -> R.string.mouse_reconnect
                else -> R.string.connect_device
            }),
            connect, Modifier.heightIn(min = 48.dp),
        )
    }
}

@Composable
internal fun MouseButtons(mouse: ComputerMouseInput?) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val middleWeight = if (maxWidth < 204.dp) 1f else .7f
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                MouseButton(MouseButtonMask.LEFT, R.string.mouse_left, mouse, Modifier.weight(1f))
                MouseButton(MouseButtonMask.MIDDLE, R.string.mouse_middle, mouse, Modifier.weight(middleWeight))
                MouseButton(MouseButtonMask.RIGHT, R.string.mouse_right, mouse, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MouseButton(button: MouseButtonMask, text: Int, mouse: ComputerMouseInput?, modifier: Modifier) {
    var pressed by remember(mouse) { mutableStateOf(false) }
    val label = stringResource(text)
    val doubleClickLabel = stringResource(R.string.lan_double_click)
    val feedback by rememberUpdatedState(kokHapticFeedback())
    val click = {
        if (mouse == null) false else {
            mouse.click(button)
            feedback()
            true
        }
    }
    val pointer = if (mouse == null) Modifier else Modifier.pointerInput(mouse, button) {
        trackMouseButton(onPressed = {
            mouse.button(button, it)
            pressed = it
            if (it) feedback()
        }, onCancel = {
            pressed = false
            mouse.button(button, down = false, cancelled = true)
        })
    }
    val colors = KokTheme.colors
    val tint = when {
        mouse == null -> colors.secondaryText
        pressed -> colors.onAccent
        else -> colors.primaryText
    }
    Column(
        modifier.heightIn(min = ButtonHeight).fillMaxHeight().clip(KokShapes.large)
            .background(if (pressed) colors.accent else colors.elevatedSurface)
            .then(pointer)
            .onKeyEvent { event ->
                if (event.key != Key.Enter && event.key != Key.Spacebar) false
                else if (event.type == KeyEventType.KeyUp) click() else mouse != null
            }
            .focusable(mouse != null)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = label
                if (mouse == null) disabled() else {
                    onClick(action = click)
                    if (mouse.directDoubleClick) customActions = listOf(CustomAccessibilityAction(doubleClickLabel) {
                        mouse.doubleClick(button)
                        feedback()
                        true
                    })
                }
            }
            .padding(horizontal = KokSpacing.xs, vertical = KokSpacing.small),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KokSpacing.xs, Alignment.CenterVertically),
    ) {
        MouseButtonIllustration(button, tint, if (pressed) colors.onAccent else colors.accent.copy(alpha = if (mouse == null) .5f else 1f))
        CenteredMouseLabel(text, SmallLabel, tint)
    }
}

@Composable
private fun MouseButtonIllustration(button: MouseButtonMask, outline: Color, highlight: Color) {
    Canvas(Modifier.size(KokIconSize.standard)) {
        val unit = size.width / 24f
        val stroke = 1.5f * unit
        drawRoundRect(outline, Offset(4.5f * unit, 2f * unit), Size(15f * unit, 20f * unit),
            CornerRadius(7.5f * unit, 7.5f * unit), style = Stroke(stroke))
        drawLine(outline, Offset(4.8f * unit, 10f * unit), Offset(19.2f * unit, 10f * unit), stroke)
        drawLine(outline, Offset(12f * unit, 2.5f * unit), Offset(12f * unit, 10f * unit), stroke)
        when (button) {
            MouseButtonMask.LEFT -> drawRoundRect(highlight, Offset(6f * unit, 5f * unit), Size(4f * unit, 3.5f * unit), CornerRadius(unit))
            MouseButtonMask.RIGHT -> drawRoundRect(highlight, Offset(14f * unit, 5f * unit), Size(4f * unit, 3.5f * unit), CornerRadius(unit))
            else -> drawLine(highlight, Offset(12f * unit, 4.5f * unit), Offset(12f * unit, 8f * unit), 2.5f * unit, StrokeCap.Round)
        }
    }
}

@Composable
private fun ShortcutTiles(onKeyboard: (() -> Unit)?, onAirMouse: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
        ShortcutTile(R.drawable.ic_huge_keyboard, R.string.mouse_keyboard, Modifier.weight(1f), onKeyboard)
        ShortcutTile(R.drawable.ic_huge_cursor_move01, R.string.mouse_air, Modifier.weight(1f), onAirMouse)
        ShortcutTile(R.drawable.ic_huge_playlist01, R.string.mouse_media, Modifier.weight(1f))
        ShortcutTile(R.drawable.ic_huge_dashboard_square01, R.string.mouse_shortcuts, Modifier.weight(1f))
    }
}

@Composable
private fun ShortcutTile(icon: Int, text: Int, modifier: Modifier, action: (() -> Unit)? = null) {
    val label = stringResource(text)
    val status = stringResource(R.string.coming_soon)
    val colors = KokTheme.colors
    val feedback = kokHapticFeedback()
    val behavior = if (action == null) {
        Modifier.clearAndSetSemantics { contentDescription = label; stateDescription = status; disabled() }
    } else {
        Modifier.clickable(role = Role.Button) { action(); feedback() }
    }
    Column(
        modifier.heightIn(min = ShortcutHeight).clip(KokShapes.large)
            .background(if (action == null) colors.surface else colors.accentSurface)
            .then(behavior)
            .padding(horizontal = KokSpacing.xs, vertical = KokSpacing.small),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KokSpacing.xs, Alignment.CenterVertically),
    ) {
        KokIcon(icon, null, tint = if (action == null) colors.secondaryText.copy(alpha = 0.65f) else colors.accent)
        CenteredMouseLabel(text, SmallLabel, if (action == null) colors.secondaryText.copy(alpha = 0.80f) else colors.primaryText)
    }
}

@Composable
private fun CenteredMouseLabel(text: Int, style: TextStyle, color: Color = KokTheme.colors.primaryText) {
    Text(kokText(stringResource(text)), style = style, color = color, textAlign = TextAlign.Center)
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable
private fun ComputerControlPreview() {
    KokTheme(KokMode.ComputerControl) {
        ComputerControlContent(
            RemoteControlState(connection = LinkState.CONNECTED, name = "Laptop"),
            connected = true, mouse = null, preferences = MousePreferences(),
            hasPreviousHost = false, onConnect = {}, onSettings = {}, onKeyboard = {}, onAirMouse = {}, onBack = {},
        )
    }
}
