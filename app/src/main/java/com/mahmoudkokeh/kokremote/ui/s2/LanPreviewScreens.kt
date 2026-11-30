package com.mahmoudkokeh.kokremote.ui.s2

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.lan.*
import com.mahmoudkokeh.kokremote.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val profiles = listOf(LanProfile(1280, 720, 80), LanProfile(960, 540, 65), LanProfile(1920, 1080, 90))

@Composable
internal fun CursorPreviewPanel(
    controller: LanController,
    connection: LanConnection?,
    canView: Boolean,
    foreground: Boolean,
    maximum: Dp,
    close: () -> Unit,
) {
    val inlinePreview = maximum >= 176.dp
    var expanded by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val frames = remember(connection?.id, canView, foreground, retry) { LanFrames() }
    var error by remember(frames) { mutableStateOf<String?>(null) }
    LaunchedEffect(frames) {
        if (connection == null || !canView || !foreground) return@LaunchedEffect
        try {
            controller.frames(connection.id, frames, null, profiles.first())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = frames.status.value.error ?: code(failure)
        }
    }
    val state = when {
        connection == null || !foreground -> R.string.disconnected
        !connection.grants.view -> R.string.lan_view_denied
        !canView -> R.string.lan_stream_unavailable
        error != null -> lanError(error)
        else -> R.string.lan_loading_stream
    }
    if (expanded || !inlinePreview) {
        val collapse = { if (inlinePreview) expanded = false else close() }
        Dialog(onDismissRequest = collapse, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
                .padding(horizontal = KokSpacing.large)) {
                ComputerTopBar(R.string.lan_cursor_preview, collapse, fullscreen = true)
                FrameViewport(frames, state, Modifier.weight(1f).fillMaxWidth(), zoomable = true)
            }
        }
    }
    if (!inlinePreview) return
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                LanText(stringResource(R.string.lan_cursor_preview))
                FrameLabel(frames, state)
            }
            if (error != null) KokIconButton(KokIcons.refresh, stringResource(R.string.lan_retry), { retry++ })
            KokIconButton(KokIcons.expandScreen, stringResource(R.string.lan_expand), { expanded = true })
            KokIconButton(KokIcons.close, stringResource(R.string.lan_hide_preview), close)
        }
        if (!expanded) CursorFrameViewport(frames, state, maximum - 48.dp)
    }
}

@Composable
private fun CursorFrameViewport(frames: LanFrames, message: Int, maximum: Dp) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val height = minOf(maximum, maxWidth * .75f)
        FrameViewport(frames, message, Modifier.fillMaxWidth().height(height), zoomable = true)
    }
}

@Composable
internal fun ScreenPreviewScreen(
    controller: LanController,
    connection: LanConnection?,
    foreground: Boolean,
    controlMouse: Boolean,
    controlKeyboard: Boolean,
    back: () -> Unit,
    devices: () -> Unit,
    touchpad: () -> Unit,
    keyboard: () -> Unit,
) {
    var paused by rememberSaveable(connection?.id) { mutableStateOf(true) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable(connection?.id) { mutableStateOf<String?>(null) }
    var profileIndex by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var fit by remember { mutableIntStateOf(0) }
    val id = connection?.id
    val supportsPreview = connection != null && "monitor-preview" in connection.device.peer.capabilities
    val canView = foreground && supportsPreview && connection?.grants?.view == true
    var monitors by remember(id, canView) { mutableStateOf<List<LanMonitor>>(emptyList()) }
    var monitorError by remember(id, canView) { mutableStateOf<String?>(null) }
    var listed by remember(id, canView) { mutableStateOf(false) }
    val monitor = monitors.firstOrNull { it.id == selected }
    val profile = profiles[profileIndex]
    val frames = remember(id, monitor, profile, paused, refresh, canView) { LanFrames() }
    var streamError by remember(frames) { mutableStateOf<String?>(null) }

    LaunchedEffect(id, canView, refresh) {
        if (id == null || !canView) return@LaunchedEffect
        while (true) {
            try {
                val current = controller.monitors(id)
                if (selected != null && current.none { it.id == selected }) paused = true
                monitors = current
                selected = current.firstOrNull { it.id == selected }?.id ?: current.firstOrNull()?.id
                monitorError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                monitorError = code(error)
            }
            listed = true
            delay(12_000)
        }
    }
    LaunchedEffect(frames) {
        if (id == null || !canView || paused || monitor == null) return@LaunchedEffect
        try {
            controller.frames(id, frames, monitor, profile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failure = frames.status.value.error ?: code(error)
            streamError = failure
            if (failure in setOf("stream_ended", "unknown_monitor", "stream_interrupted")) {
                // The desktop closes the stream on topology change. Re-open only for a changed descriptor.
                try {
                    val current = controller.monitors(id)
                    val sameId = current.firstOrNull { it.id == selected }
                    if (sameId != monitor || current != monitors) {
                        if (sameId == null) paused = true
                        monitors = current
                        selected = sameId?.id ?: current.firstOrNull()?.id
                        if (sameId == monitor && !paused) refresh++
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    monitorError = "monitors_unavailable"
                }
            }
        }
    }

    val activity = LocalContext.current as? Activity
    DisposableEffect(activity, fullscreen) {
        if (activity != null && fullscreen) {
            val window = activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (activity != null && fullscreen && !activity.isChangingConfigurations) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val close = { if (fullscreen) fullscreen = false else back() }
    BackHandler { close() }
    val message = when {
        connection == null -> R.string.disconnected
        !connection.grants.view -> R.string.lan_view_denied
        !supportsPreview || !foreground -> R.string.lan_stream_unavailable
        monitorError != null -> lanError(monitorError)
        streamError != null -> lanError(streamError)
        !listed -> R.string.lan_listing_monitors
        monitor == null && monitors.isEmpty() -> R.string.lan_no_monitors
        paused -> R.string.lan_paused
        else -> R.string.lan_loading_stream
    }
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
        .padding(horizontal = if (fullscreen) 0.dp else KokSpacing.large),
        verticalArrangement = Arrangement.spacedBy(if (fullscreen) 0.dp else KokSpacing.medium)) {
        if (!fullscreen) {
            ComputerTopBar(R.string.lan_screen_preview, close)
            if (canView) MonitorSelector(monitors, monitor, { selected = it.id }, { refresh++ })
        }
        key(fit, monitor?.id) {
            FrameViewport(frames, message, Modifier.weight(1f).fillMaxWidth(), zoomable = true, rounded = !fullscreen)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = if (fullscreen) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { FrameLabel(frames, message) }
            if (!fullscreen && canView && monitor != null) ProfileSelector(profileIndex) { profileIndex = it }
            KokIconButton(KokIcons.fitScreen, stringResource(R.string.lan_fit), { fit++ }, enabled = canView)
            KokIconButton(if (paused || streamError != null) KokIcons.play else KokIcons.pause,
                stringResource(if (paused || streamError != null) R.string.lan_resume else R.string.lan_pause),
                {
                    if (streamError != null) refresh++
                    else paused = !paused
                }, enabled = canView && monitor != null)
            KokIconButton(if (fullscreen) KokIcons.close else KokIcons.expandScreen,
                stringResource(if (fullscreen) R.string.mouse_exit_fullscreen else R.string.lan_expand),
                { fullscreen = !fullscreen }, enabled = fullscreen || canView)
        }
        if (!fullscreen) {
            Row(Modifier.fillMaxWidth().padding(bottom = KokSpacing.medium),
                horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                if (controlMouse) KokButton(stringResource(R.string.mouse_touchpad), touchpad,
                    Modifier.weight(1f).heightIn(min = 48.dp), KokButtonStyle.Outlined)
                if (controlKeyboard) KokButton(stringResource(R.string.mouse_keyboard), keyboard,
                    Modifier.weight(1f).heightIn(min = 48.dp), KokButtonStyle.Outlined)
                if ((!controlMouse && !controlKeyboard) || connection == null || !connection.grants.view) KokButton(stringResource(R.string.devices), devices,
                    Modifier.weight(1f).heightIn(min = 48.dp), KokButtonStyle.Outlined)
            }
        }
    }
}

@Composable
private fun MonitorSelector(monitors: List<LanMonitor>, current: LanMonitor?, select: (LanMonitor) -> Unit, refresh: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
        Box(Modifier.weight(1f)) {
            KokButton(current?.let { monitorLabel(it, monitors) } ?: stringResource(R.string.lan_monitor),
                { open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                KokButtonStyle.Outlined, enabled = monitors.isNotEmpty())
            DropdownMenu(open, { open = false }) {
                monitors.forEach { monitor ->
                    DropdownMenuItem({ LanText(monitorLabel(monitor, monitors)) }, {
                        select(monitor)
                        open = false
                    })
                }
            }
        }
        KokIconButton(KokIcons.refresh, stringResource(R.string.lan_refresh_monitors), refresh)
    }
}

@Composable
private fun monitorLabel(monitor: LanMonitor, monitors: List<LanMonitor>): String =
    stringResource(R.string.lan_monitor_label, monitors.indexOf(monitor) + 1, monitor.width, monitor.height)

@Composable
private fun ProfileSelector(selected: Int, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        KokIconButton(KokIcons.settings, stringResource(R.string.lan_quality), { open = true })
        DropdownMenu(open, { open = false }) {
            profiles.forEachIndexed { index, item ->
                DropdownMenuItem({
                    LanText(stringResource(R.string.lan_quality_label, item.width, item.height, item.quality) +
                        if (index == selected) " ✓" else "")
                }, {
                    select(index)
                    open = false
                })
            }
        }
    }
}

@Composable
private fun FrameLabel(frames: LanFrames, fallback: Int) {
    val arrived by produceState(false, frames) {
        frames.frame.map { it != null }.distinctUntilChanged().collect { value = it }
    }
    LanText(stringResource(if (arrived) R.string.lan_live else fallback), supporting = true,
        color = if (arrived) KokTheme.colors.success.foreground else KokTheme.colors.secondaryText)
}

@Composable
private fun FrameViewport(
    frames: LanFrames, fallback: Int, modifier: Modifier, zoomable: Boolean = false, rounded: Boolean = true,
) {
    val frame by frames.frame.collectAsState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val gestures = if (!zoomable) Modifier else Modifier.pointerInput(frames) {
        detectTransformGestures { _, pan, zoom, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            val limit = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
            val moved = offset + pan
            offset = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
        }
    }
    Box(modifier.then(if (rounded) Modifier.clip(KokShapes.large) else Modifier.clipToBounds())
        .background(Color.Black).then(gestures), contentAlignment = Alignment.Center) {
        val bitmap = frame
        if (bitmap == null) {
            Text(kokText(stringResource(fallback)), Modifier.padding(KokSpacing.large), color = KokTheme.colors.secondaryText,
                style = KokTypography.secondaryBody, textAlign = TextAlign.Center)
        } else {
            Image(bitmap.asImageBitmap(), stringResource(R.string.lan_screen_image), Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }, contentScale = ContentScale.Fit)
        }
    }
}
