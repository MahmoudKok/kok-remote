package com.mahmoudkokeh.kokremote.ui.s2

import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.KeyboardInput
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.ui.theme.*
import com.mahmoudkokeh.kokremote.input.RemoteControlState
import com.mahmoudkokeh.kokremote.input.RemoteInput
import kotlinx.coroutines.delay
import java.util.Locale

private const val PendingPresentationStrokes = 3

@Composable
internal fun PresentationScreen(
    state: RemoteControlState,
    controller: RemoteInput,
    inputAllowed: Boolean,
    interruption: Int,
    preferences: PresentationPreferences,
    timer: PresentationTimer,
    previousHost: Boolean,
    setVolumeKey: (((Boolean) -> Boolean)?) -> Unit,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onTouchpad: () -> Unit,
    onAirMouse: () -> Unit,
    onBack: () -> Unit,
) {
    val connected = state.keyboard
    var owner by remember(controller, state.session, connected, inputAllowed, interruption) {
        mutableStateOf<KeyboardInput?>(null)
    }
    DisposableEffect(controller, state.session, connected, inputAllowed, interruption) {
        val input = if (connected && inputAllowed) controller.openKeyboardInput(state.session) else null
        owner = input
        onDispose { input?.let { controller.cancelKeyboard(it, leaving = true) } }
    }

    val context = LocalContext.current
    val airMouseSupported = remember(context) {
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    }
    var leavePrompt by rememberSaveable { mutableStateOf(false) }
    var failedAttempts by remember(state.session) { mutableIntStateOf(0) }
    LaunchedEffect(failedAttempts) {
        if (failedAttempts > 0) {
            delay(2_000L)
            failedAttempts = 0
        }
    }
    val keyboard = owner
    val inputReady = connected && inputAllowed && keyboard != null && !keyboard.closed
    val mapped = remember(preferences, controller) {
        PresentationAction.entries.filter { action ->
            preferences.stroke(action)?.let { controller.supportsKey(it.key) } == true
        }.toSet()
    }
    fun send(action: PresentationAction): Boolean {
        val input = keyboard ?: return false
        val stroke = preferences.stroke(action) ?: return false
        val accepted = controller.submitKeyboard(input, listOf(stroke), pendingLimit = PendingPresentationStrokes)
        if (!accepted) {
            if (controller.isReady(input.connection)) {
                failedAttempts++
            }
        } else if (preferences.startTimerWithShow &&
            (action == PresentationAction.Start || action == PresentationAction.StartCurrent)
        ) {
            timer.start(preferences)
        }
        return accepted
    }

    val volumeStatus = when {
        !preferences.volumeKeys -> R.string.pres_volume_off
        !inputReady -> R.string.pres_volume_waiting
        PresentationAction.Next !in mapped || PresentationAction.Previous !in mapped -> R.string.pres_volume_unassigned
        preferences.reverseVolume -> R.string.pres_volume_reversed
        else -> R.string.pres_volume_active
    }
    val volumeEnabled = volumeStatus == R.string.pres_volume_active || volumeStatus == R.string.pres_volume_reversed
    val haptic = kokHapticFeedback()
    DisposableEffect(setVolumeKey) {
        onDispose { setVolumeKey(null) }
    }
    SideEffect {
        setVolumeKey(if (volumeEnabled && keyboard != null && !leavePrompt) {
            { up ->
                if (!controller.isReady(keyboard.connection) || keyboard.closed) {
                    false
                } else {
                    val action = if (up != preferences.reverseVolume) PresentationAction.Next else PresentationAction.Previous
                    if (send(action)) haptic()
                    true
                }
            }
        } else null)
    }

    fun leave(action: () -> Unit) {
        setVolumeKey(null)
        keyboard?.let { controller.cancelKeyboard(it, leaving = true) }
        action()
    }
    val requestBack: () -> Unit = {
        if (timer.session?.running == true) leavePrompt = true else leave(onBack)
    }
    BackHandler(onBack = requestBack)
    PresentationContent(
        state = state,
        connected = connected,
        previousHost = previousHost,
        airMouseSupported = airMouseSupported,
        inputReady = inputReady,
        pointerReady = state.mouse && inputAllowed,
        mapped = mapped,
        volumeStatus = volumeStatus,
        inputBusy = failedAttempts > 0,
        onAction = { send(it) },
        onSettings = { leave(onSettings) },
        onConnect = { leave(onConnect) },
        onTouchpad = { leave(onTouchpad) },
        onAirMouse = { leave(onAirMouse) },
        onBack = requestBack,
        timer = { PresentationTimerCard(timer, preferences) },
    )
    if (leavePrompt) {
        PresentationConfirm(
            R.string.pres_leave_title, R.string.pres_leave_message, R.string.pres_keep_timer,
            onDismiss = { leavePrompt = false },
            onConfirm = { leavePrompt = false; leave(onBack) },
            alternate = {
                KokButton(
                    stringResource(R.string.pres_end_timer), {
                        leavePrompt = false
                        timer.reset()
                        leave(onBack)
                    },
                    Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text,
                )
            },
        )
    }
}

@Composable
private fun PresentationContent(
    state: RemoteControlState,
    connected: Boolean,
    previousHost: Boolean,
    airMouseSupported: Boolean,
    inputReady: Boolean,
    pointerReady: Boolean = inputReady,
    mapped: Set<PresentationAction>,
    volumeStatus: Int,
    inputBusy: Boolean,
    onAction: (PresentationAction) -> Unit,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
    onTouchpad: () -> Unit,
    onAirMouse: () -> Unit,
    onBack: () -> Unit,
    timer: @Composable () -> Unit,
) {
    val colors = KokTheme.colors
    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()
            .padding(horizontal = KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.widthIn(max = 920.dp).fillMaxWidth()) {
            ComputerTopBar(R.string.presentation, onBack, settings = onSettings,
                settingsLabel = R.string.pres_settings, titleSize = 26.sp)
        }
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 920.dp).fillMaxWidth()) {
            val fontGrowth = (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
            val compact = maxHeight < (630 + fontGrowth * 150).dp
            val twoColumns = maxWidth >= 580.dp && maxHeight < (560 + fontGrowth * 150).dp
            val slides: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
                    SlideButton(PresentationAction.Next, inputReady && PresentationAction.Next in mapped,
                        if (compact) 112.dp else 152.dp, onAction)
                    SlideButton(PresentationAction.Previous, inputReady && PresentationAction.Previous in mapped,
                        96.dp, onAction)
                }
            }
            val device: @Composable () -> Unit = {
                val status = when {
                    connected -> R.string.connected
                    state.wifi && state.connection == LinkState.CONNECTED -> R.string.lan_input_denied
                    state.connection == LinkState.DISCONNECTING -> R.string.pres_disconnecting
                    state.pairing -> R.string.pres_pairing
                    state.connection == LinkState.CONNECTING -> R.string.s3_connecting
                    previousHost -> R.string.pres_connection_lost
                    else -> R.string.disconnected
                }
                Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        ComputerDeviceSummary(state, connected, status)
                    }
                    if (!connected && state.connection != LinkState.DISCONNECTING) {
                        KokButton(
                            stringResource(when {
                                state.connection == LinkState.CONNECTING -> R.string.s3_connection
                                previousHost -> R.string.mouse_reconnect
                                else -> R.string.connect_device
                            }), onConnect, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            style = KokButtonStyle.Outlined, shape = KokShapes.large,
                        )
                    }
                }
            }
            val otherControls: @Composable () -> Unit = {
                PresentationSecondaryControls(
                    connected, inputReady, pointerReady, state.session, mapped, airMouseSupported, onAction, onTouchpad, onAirMouse,
                )
                PresentationHardwareStatus(volumeStatus, inputBusy)
            }
            if (twoColumns) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.large)) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
                        verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                    ) {
                        slides()
                        otherControls()
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
                        verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                    ) {
                        device()
                        timer()
                    }
                }
            } else {
                Column(
                    Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
                    verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
                ) {
                    if (compact) slides()
                    device()
                    timer()
                    if (!compact) slides()
                    otherControls()
                }
            }
        }
    }
}

@Composable
private fun SlideButton(
    action: PresentationAction,
    enabled: Boolean,
    minHeight: Dp,
    onAction: (PresentationAction) -> Unit,
) {
    val colors = KokTheme.colors
    val isNext = action == PresentationAction.Next
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && systemMotionEnabled()) KokMotion.pressedScale else 1f,
        spring(dampingRatio = KokMotion.springDamping, stiffness = KokMotion.springStiffness),
        label = "slide button press",
    )
    val feedback = kokHapticFeedback()
    val textColor = when {
        !enabled -> colors.secondaryText
        isNext -> colors.onAccent
        else -> colors.primaryText
    }
    val iconColor = if (enabled && !isNext) colors.accent else textColor
    Surface(
        onClick = { onAction(action); feedback() },
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight).scale(scale),
        enabled = enabled,
        shape = KokShapes.extraLarge,
        color = when {
            !enabled -> colors.card
            isNext -> colors.accent
            pressed -> colors.accentSurface
            else -> colors.card
        },
        contentColor = textColor,
        border = if (isNext && enabled) null else BorderStroke(1.dp, colors.border),
        interactionSource = interactions,
    ) {
        Column(
            Modifier.padding(KokSpacing.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KokSpacing.xs, Alignment.CenterVertically),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                KokIcon(
                    if (isNext) R.drawable.ic_huge_arrow_right01 else R.drawable.ic_huge_arrow_left01,
                    null, size = if (isNext) KokIconSize.feature else KokIconSize.large, tint = iconColor,
                )
            }
            Text(
                kokText(stringResource(action.label)),
                style = KokTypography.buttonLabel.copy(
                    fontSize = if (isNext) 20.sp else 18.sp,
                    fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = textColor, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PresentationSecondaryControls(
    connected: Boolean,
    inputReady: Boolean,
    pointerReady: Boolean,
    connection: Long,
    mapped: Set<PresentationAction>,
    airMouseSupported: Boolean,
    onAction: (PresentationAction) -> Unit,
    onTouchpad: () -> Unit,
    onAirMouse: () -> Unit,
) {
    var showStartOptions by remember(connection, inputReady, mapped) { mutableStateOf(false) }
    var confirmEnd by remember(connection, inputReady, mapped) { mutableStateOf(false) }
    BackHandler(showStartOptions || confirmEnd) {
        showStartOptions = false
        confirmEnd = false
    }
    val colors = KokTheme.colors
    val start = PresentationAction.Start in mapped
    val startCurrent = PresentationAction.StartCurrent in mapped
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            PointerTile(R.string.pres_black, R.drawable.ic_huge_monitor_off,
                inputReady && PresentationAction.BlackScreen in mapped, Modifier.weight(1f)) {
                onAction(PresentationAction.BlackScreen)
            }
            PointerTile(
                R.string.mouse_air, R.drawable.ic_huge_cursor_move01, pointerReady && airMouseSupported,
                Modifier.weight(1f),
                subtitle = if (airMouseSupported) null else R.string.pres_unavailable,
                onClick = onAirMouse,
            )
            PointerTile(R.string.mouse_touchpad, R.drawable.ic_huge_touch01, pointerReady, Modifier.weight(1f), onClick = onTouchpad)
        }
        if (showStartOptions || confirmEnd) {
            // Keep confirmation in the activity window so its action retains the HID input owner.
            Surface(Modifier.fillMaxWidth(), shape = KokShapes.large, color = colors.card, contentColor = colors.primaryText) {
                Column(Modifier.padding(KokSpacing.medium), verticalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
                    if (showStartOptions) {
                        KokButton(stringResource(R.string.pres_start_beginning), {
                            showStartOptions = false
                            onAction(PresentationAction.Start)
                        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Tonal, enabled = inputReady)
                        KokButton(stringResource(R.string.pres_start_current), {
                            showStartOptions = false
                            onAction(PresentationAction.StartCurrent)
                        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Tonal, enabled = inputReady)
                    } else {
                        Text(kokText(stringResource(R.string.pres_end_confirm)), style = KokTypography.body)
                        KokButton(stringResource(R.string.pres_send_end), {
                            confirmEnd = false
                            onAction(PresentationAction.End)
                        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Tonal, enabled = inputReady)
                    }
                    KokButton(stringResource(R.string.pres_cancel), {
                        showStartOptions = false
                        confirmEnd = false
                    }, Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Text)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                val button = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                KokButton(
                    stringResource(if (!start && startCurrent) R.string.pres_start_current else R.string.pres_start), {
                        when {
                            start && startCurrent -> showStartOptions = true
                            start -> onAction(PresentationAction.Start)
                            else -> onAction(PresentationAction.StartCurrent)
                        }
                    },
                    button, enabled = inputReady && (start || startCurrent), shape = KokShapes.large,
                )
                val feedback = kokHapticFeedback()
                val endEnabled = inputReady && PresentationAction.End in mapped
                Surface(
                    onClick = { confirmEnd = true; feedback() },
                    modifier = button,
                    enabled = endEnabled,
                    color = if (endEnabled) colors.error.container else colors.card,
                    contentColor = if (endEnabled) colors.error.foreground else colors.secondaryText,
                    shape = KokShapes.large,
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Box(Modifier.padding(horizontal = KokSpacing.small, vertical = KokSpacing.xs), contentAlignment = Alignment.Center) {
                        Text(kokText(stringResource(R.string.pres_end)), style = KokTypography.buttonLabel, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        val coreActions = listOf(PresentationAction.Next, PresentationAction.Previous, PresentationAction.BlackScreen, PresentationAction.End)
        if (connected && (!(start || startCurrent) || !mapped.containsAll(coreActions))) {
            Text(kokText(stringResource(R.string.pres_disabled_mapping)), style = KokTypography.secondaryBody, color = colors.secondaryText)
        }
    }
}

@Composable
private fun PointerTile(
    label: Int,
    icon: Int,
    enabled: Boolean,
    modifier: Modifier,
    subtitle: Int? = null,
    onClick: () -> Unit,
) {
    val colors = KokTheme.colors
    val feedback = kokHapticFeedback()
    Surface(
        onClick = { onClick(); feedback() },
        modifier = modifier.fillMaxHeight().heightIn(min = 64.dp),
        shape = KokShapes.large,
        color = colors.card,
        contentColor = if (enabled) colors.primaryText else colors.secondaryText,
        border = BorderStroke(1.dp, colors.border),
        enabled = enabled,
    ) {
        Column(
            Modifier.padding(horizontal = KokSpacing.xs, vertical = KokSpacing.small),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KokSpacing.xs, Alignment.CenterVertically),
        ) {
            KokIcon(icon, null, tint = if (enabled) colors.accent else colors.secondaryText)
            val style = KokTypography.secondaryBody.copy(fontSize = 12.sp, lineHeight = 15.sp)
            Text(kokText(stringResource(label)), style = style, textAlign = TextAlign.Center)
            if (subtitle != null) Text(kokText(stringResource(subtitle)), style = style, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PresentationHardwareStatus(status: Int, inputBusy: Boolean) {
    val colors = KokTheme.colors
    val style = KokTypography.secondaryBody.copy(lineHeight = 18.sp)
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small), verticalAlignment = Alignment.CenterVertically) {
            KokIcon(R.drawable.ic_huge_volume_high, null, size = 16.dp, tint = colors.secondaryText)
            Text(kokText(stringResource(status)), style = style, color = colors.secondaryText)
        }
        if (inputBusy) {
            Text(kokText(stringResource(R.string.pres_busy)), style = style, color = colors.warning.foreground)
        }
    }
}

@Composable
private fun PresentationTimerCard(timer: PresentationTimer, preferences: PresentationPreferences) {
    val session = timer.session
    val elapsed = presentationTimerElapsed(session)
    val durationMinutes = session?.durationMinutes ?: if (preferences.countdown) preferences.durationMinutes else 0
    PresentationTimerContent(
        durationMinutes = durationMinutes,
        elapsed = elapsed,
        started = session != null,
        running = session?.running == true,
        onToggle = { timer.toggle(preferences) },
        onReset = timer::reset,
    )
}

@Composable
private fun presentationTimerElapsed(session: PresentationTimerSession?): Long {
    var elapsed by remember(session) { mutableLongStateOf(session?.elapsed() ?: 0L) }
    LaunchedEffect(session) {
        if (session?.running == true) {
            while (true) {
                val now = session.elapsed()
                elapsed = now
                delay(1_000L - now % 1_000L)
            }
        }
    }
    return elapsed
}

@Composable
private fun PresentationTimerContent(
    durationMinutes: Int,
    elapsed: Long,
    started: Boolean,
    running: Boolean,
    onToggle: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = KokTheme.colors
    val remaining = durationMinutes * 60_000L - elapsed
    val overtime = durationMinutes > 0 && remaining <= 0
    val mode = stringResource(if (durationMinutes > 0) R.string.pres_countdown else R.string.pres_stopwatch)
    val label = when {
        overtime && !running -> stringResource(R.string.pres_timer_paused, stringResource(R.string.pres_overtime))
        overtime -> stringResource(R.string.pres_overtime)
        started && !running -> stringResource(R.string.pres_timer_paused, mode)
        else -> mode
    }
    val seconds = when {
        durationMinutes == 0 -> elapsed / 1_000L
        overtime -> -remaining / 1_000L
        else -> (remaining + 999L) / 1_000L
    }
    val time = if (seconds < 3600L) String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L)
        else String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600L, seconds / 60L % 60L, seconds % 60L)
    Surface(Modifier.fillMaxWidth(), shape = KokShapes.extraLarge, color = colors.card, contentColor = colors.primaryText) {
        Column(Modifier.padding(KokSpacing.large), verticalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
            Text(
                kokText(label), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = KokTypography.secondaryBody.copy(lineHeight = 18.sp),
                color = if (overtime) colors.warning.foreground else colors.secondaryText,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val value = if (overtime) "+$time" else time
                val fontScale = LocalDensity.current.fontScale
                val digitSize = minOf(38f, maxWidth.value / (value.length * 0.64f * fontScale))
                val inputLabel = when {
                    running -> R.string.pres_pause
                    started -> R.string.pres_resume_timer
                    else -> R.string.pres_start_timer
                }
                val digits: @Composable () -> Unit = {
                    Text(
                        value,
                        style = KokTypography.display.copy(fontSize = digitSize.sp, lineHeight = (digitSize * 1.21f).sp,
                            fontFamily = KokTypography.mono, textDirection = TextDirection.Ltr),
                        color = if (overtime) colors.warning.foreground else colors.primaryText,
                        softWrap = false,
                    )
                }
                val controls: @Composable () -> Unit = {
                    Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
                        KokIconButton(if (running) R.drawable.ic_huge_pause else R.drawable.ic_huge_play,
                            stringResource(inputLabel), onToggle, tint = colors.accent)
                        KokIconButton(KokIcons.refresh, stringResource(R.string.pres_reset), onReset,
                            enabled = started, tint = colors.secondaryText)
                    }
                }
                if (maxWidth >= (104 + value.length * 24 * fontScale).dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        digits()
                        controls()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
                        digits()
                        controls()
                    }
                }
            }
        }
    }
}

@Composable
internal fun PresentationConfirm(
    title: Int,
    message: Int,
    confirm: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    alternate: @Composable (() -> Unit)? = null,
) {
    val colors = KokTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(kokText(stringResource(title)), color = colors.primaryText) },
        text = {
            Column {
                Text(kokText(stringResource(message)), color = colors.secondaryText)
                alternate?.invoke()
            }
        },
        confirmButton = {
            KokButton(stringResource(confirm), onConfirm, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text)
        },
        dismissButton = {
            KokButton(stringResource(R.string.pres_cancel), onDismiss, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text)
        },
    )
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable
private fun PresentationPreview() {
    KokTheme(KokMode.Presentation) {
        PresentationContent(
            RemoteControlState(connection = LinkState.CONNECTED, name = "Laptop"),
            connected = true, previousHost = true, airMouseSupported = true, inputReady = true,
            mapped = PresentationAction.entries.toSet(), volumeStatus = R.string.pres_volume_active, inputBusy = false,
            onAction = {}, onSettings = {}, onConnect = {}, onTouchpad = {}, onAirMouse = {}, onBack = {},
            timer = { PresentationTimerContent(15, 95_000L, true, true, {}, {}) },
        )
    }
}
