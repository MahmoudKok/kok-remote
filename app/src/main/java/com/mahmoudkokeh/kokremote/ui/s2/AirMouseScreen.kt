package com.mahmoudkokeh.kokremote.ui.s2

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.input.RemoteInput
import com.mahmoudkokeh.kokremote.input.RemoteControlState
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun AirMouseScreen(
    state: RemoteControlState,
    controller: RemoteInput,
    inputAllowed: Boolean,
    interruption: Int,
    preferences: AirMousePreferences,
    onPreferences: (AirMousePreferences) -> Unit,
    previousHost: Boolean,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val connected = state.mouse
    val enabled = connected && inputAllowed
    var resetButtons by remember { mutableIntStateOf(0) }
    val mouse = remember(controller, state.session, interruption, enabled, resetButtons) {
        if (enabled) ComputerMouseInput(controller, state.session) else null
    }
    val currentMouse by rememberUpdatedState(mouse)
    val tracker = remember(view, controller, state.session, interruption, enabled) {
        AirMouseMotion(view, controller, state.session) {
            currentMouse?.dispose()
            resetButtons++
        }
    }
    SideEffect { tracker.updatePreferences(preferences) }
    DisposableEffect(tracker) { onDispose { tracker.pause() } }
    DisposableEffect(mouse) { onDispose { mouse?.dispose() } }

    fun leave(action: () -> Unit) {
        tracker.pause()
        mouse?.dispose()
        action()
    }

    val trackingState = tracker.state
    var calibration by remember(tracker) { mutableIntStateOf(0) }
    LaunchedEffect(calibration) {
        if (calibration > 0) {
            delay(2_000)
            calibration = 0
        }
    }
    BackHandler { leave(onBack) }
    AirMouseContent(
        state = state, connected = connected, inputEnabled = enabled, supported = tracker.supported,
        trackingState = trackingState, illustration = tracker.illustration,
        sensitivity = preferences.sensitivity, mouse = mouse, previousHost = previousHost,
        calibrationConfirmed = calibration > 0,
        onSensitivity = { onPreferences(preferences.copy(sensitivity = it)) },
        onToggle = {
            if (tracker.state == AirMouseTrackingState.Tracking || tracker.state == AirMouseTrackingState.Starting) {
                tracker.pause()
            } else if (enabled) {
                tracker.start()
            }
        },
        onRecalibrate = { tracker.recalibrate(); calibration++ },
        onConnect = { leave(onConnect) },
        onSettings = { leave(onSettings) },
        onBack = { leave(onBack) },
    )
}

@Composable
private fun AirMouseContent(
    state: RemoteControlState,
    connected: Boolean,
    inputEnabled: Boolean,
    supported: Boolean,
    trackingState: AirMouseTrackingState,
    illustration: State<Offset>,
    sensitivity: Float,
    mouse: ComputerMouseInput? = null,
    previousHost: Boolean = false,
    calibrationConfirmed: Boolean = false,
    onSensitivity: (Float) -> Unit = {},
    onToggle: () -> Unit = {},
    onRecalibrate: () -> Unit = {},
    onConnect: () -> Unit = {},
    onSettings: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val colors = KokTheme.colors
    val running = trackingState == AirMouseTrackingState.Tracking || trackingState == AirMouseTrackingState.Starting
    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(horizontal = KokSpacing.large),
    ) {
        ComputerTopBar(R.string.mouse_air, onBack, settings = onSettings, settingsLabel = R.string.air_settings, titleSize = 26.sp)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            ComputerDeviceSummary(state, connected,
                if (state.wifi && state.connection == LinkState.CONNECTED && !connected) R.string.lan_input_denied
                else if (connected) R.string.connected else R.string.disconnected)
            if (!connected) {
                KokButton(
                    stringResource(if (previousHost) R.string.mouse_reconnect else R.string.connect_device),
                    onConnect, Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Outlined,
                )
            }
            AirMouseMotionCard(trackingState, supported, illustration)
            KokButton(
                stringResource(if (running) R.string.air_pause else R.string.air_activate),
                onToggle, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = inputEnabled && supported,
                shape = KokShapes.large,
                icon = if (running) R.drawable.ic_huge_pause else R.drawable.ic_huge_play,
            )
            MouseButtons(mouse)
            Surface(Modifier.fillMaxWidth(), color = colors.card, shape = KokShapes.large) {
                Column(Modifier.padding(KokSpacing.medium)) {
                    AirMouseSensitivity(sensitivity, onSensitivity)
                }
            }
            if (supported) {
                Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
                    KokButton(stringResource(R.string.air_recalibrate), onRecalibrate,
                        Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Outlined,
                        icon = KokIcons.refresh)
                    if (calibrationConfirmed) {
                        Text(kokText(stringResource(R.string.air_recalibrated)),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = KokTypography.secondaryBody, color = colors.secondaryText)
                    }
                }
            } else {
                KokButton(stringResource(R.string.air_return_touchpad), onBack,
                    Modifier.fillMaxWidth().heightIn(min = 48.dp), style = KokButtonStyle.Outlined)
            }
        }
    }
}

@Composable
internal fun AirMouseSensitivity(sensitivity: Float, onChange: (Float) -> Unit) {
    val label = stringResource(R.string.air_sensitivity)
    Column {
        Text(kokText(stringResource(R.string.mouse_sensitivity_value, label, stringResource(R.string.air_multiplier, sensitivity))),
            style = KokTypography.body, color = KokTheme.colors.primaryText)
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
            KokSlider(sensitivity, AirMousePreferences.sensitivityRange, steps = 39, onValueChange = onChange)
        }
    }
}

@Composable
private fun AirMouseMotionCard(state: AirMouseTrackingState, supported: Boolean, illustration: State<Offset>) {
    val colors = KokTheme.colors
    val active = state == AirMouseTrackingState.Tracking
    val title = when {
        !supported -> R.string.air_unsupported_title
        active -> R.string.air_active_title
        else -> R.string.air_paused_title
    }
    val status = when {
        !supported -> R.string.air_unsupported
        active -> R.string.air_tracking
        state == AirMouseTrackingState.Starting -> R.string.air_starting
        state == AirMouseTrackingState.SensorError -> R.string.air_sensor_failure
        else -> R.string.air_paused
    }
    Surface(
        Modifier.fillMaxWidth(), color = colors.surface, shape = KokShapes.extraLarge,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) colors.accent.copy(alpha = .55f) else colors.border),
    ) {
        Column(
            Modifier.padding(KokSpacing.large), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KokSpacing.xs),
        ) {
            AirMouseIllustration(state, illustration, demonstrate = supported)
            Text(kokText(stringResource(title)),
                style = KokTypography.sectionTitle, color = colors.primaryText, textAlign = TextAlign.Center)
            if (supported) {
                Text(kokText(stringResource(if (active) R.string.air_active_hint else R.string.air_paused_hint)),
                    style = KokTypography.secondaryBody, color = colors.secondaryText, textAlign = TextAlign.Center)
            }
            Text(kokText(stringResource(status)), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = KokTypography.secondaryBody, textAlign = TextAlign.Center,
                color = if (active) colors.accent else colors.secondaryText)
        }
    }
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable
private fun AirMousePreview() = KokTheme(KokMode.ComputerControl) {
    AirMouseContent(
        RemoteControlState(connection = LinkState.CONNECTED, name = "Laptop"),
        connected = true, inputEnabled = true, supported = true, trackingState = AirMouseTrackingState.Paused,
        illustration = remember { mutableStateOf(Offset.Zero) }, sensitivity = 1f,
    )
}
