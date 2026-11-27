package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mahmoudkokeh.kokremote.R
import kotlinx.coroutines.launch

@Composable
fun DesignSystemGallery(mode: KokMode, onModeChange: (KokMode) -> Unit) {
    var haptics by rememberSaveable { mutableStateOf(true) }
    KokHapticSettings(haptics) {
        KokTheme(mode) {
            Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.xl)) {
                KokSectionHeader("Design system", "Interactive samples are local to this gallery.")
                KokSettingsRow("Haptic feedback", "Soft system feedback for actions", haptics) { haptics = it }
                KokSegmentedControl(listOf("Home", "Present", "Computer"), when (mode) {
                    KokMode.Home -> 0; KokMode.Presentation -> 1; KokMode.ComputerControl -> 2; else -> -1
                }) { onModeChange(listOf(KokMode.Home, KokMode.Presentation, KokMode.ComputerControl)[it]) }
                KokSegmentedControl(listOf("Terminal", "Capture"), when (mode) {
                    KokMode.Terminal -> 0; KokMode.ScreenCapture -> 1; else -> -1
                }) { onModeChange(listOf(KokMode.Terminal, KokMode.ScreenCapture)[it]) }
                IconGallery()
                ButtonGallery()
                CardGallery()
                InputGallery()
                NavigationGallery()
                FeedbackGallery()
                RemoteGallery()
            }
        }
    }
}

@Composable private fun IconGallery() {
    var sizeIndex by rememberSaveable { mutableIntStateOf(1) }
    var tintIndex by rememberSaveable { mutableIntStateOf(0) }
    var enabled by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf(false) }
    val sizes = listOf(KokIconSize.small, KokIconSize.standard, KokIconSize.large, KokIconSize.feature, KokIconSize.hero)
    val colors = KokTheme.colors
    val tint = when (tintIndex) { 0 -> colors.accent; 1 -> colors.primaryText; else -> colors.secondaryText }
    val displayTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        KokSectionHeader("Hugeicons", "Stroke Rounded · tap a tile to select")
        KokSegmentedControl(listOf("16", "24", "32", "40", "48"), sizeIndex) { sizeIndex = it }
        KokSegmentedControl(listOf("Accent", "Primary", "Secondary"), tintIndex) { tintIndex = it }
        KokSettingsRow("Enabled", "Show disabled appearance", enabled) { enabled = it }
        KokSettingsRow("Selected", "Highlight icon tiles", selected) { selected = it }
        KokIcons.all.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                row.forEach { (name, icon) ->
                    Surface(onClick = { selected = !selected }, enabled = enabled, modifier = Modifier.weight(1f),
                        shape = KokShapes.medium, color = if (selected) colors.accentSurface else colors.card) {
                        Column(Modifier.padding(KokSpacing.small), verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                            KokIcon(icon, name, size = sizes[sizeIndex], tint = displayTint)
                            Text(name, style = KokTypography.secondaryBody, color = displayTint, maxLines = 2)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable private fun ButtonGallery() {
    var selected by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
        KokSectionHeader("Buttons", "Press, select, and explore states")
        KokButton("Primary action", {})
        KokButton("Secondary tonal", {}, style = KokButtonStyle.Tonal)
        KokButton("Outlined action", {}, style = KokButtonStyle.Outlined)
        KokButton("Text action", {}, style = KokButtonStyle.Text)
        KokButton("Disabled", {}, enabled = false)
        KokButton("Loading", {}, loading = true)
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KokIconButton(R.drawable.ic_huge_copy01, "Copy", {})
            KokRemoteButton(R.drawable.ic_huge_play, "Select play", { selected = !selected }, selected = selected)
            KokRemoteButton(R.drawable.ic_huge_pause, "Disabled pause", {}, enabled = false)
        }
    }
}

@Composable private fun CardGallery() {
    var count by rememberSaveable { mutableIntStateOf(0) }
    var connected by rememberSaveable { mutableStateOf(true) }
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        KokSectionHeader("Cards and connection states")
        KokCard(Modifier.fillMaxWidth()) { Text("Standard card", style = KokTypography.buttonLabel); Text("Neutral surface hierarchy", style = KokTypography.body) }
        KokInteractiveCard({ count++ }, Modifier.fillMaxWidth()) { Text("Interactive card · $count taps") }
        KokDeviceCard("Studio laptop · حاسوب", if (connected) "Connected" else "Disconnected") { connected = !connected }
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) { KokConnectionStatus(connected); KokStatusIndicator("Searching", KokTheme.colors.info) }
        KokDivider()
    }
}

@Composable private fun InputGallery() {
    var text by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf(false) }
    var slider by rememberSaveable { mutableFloatStateOf(0.5f) }
    var segment by rememberSaveable { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
        KokSectionHeader("Inputs and settings")
        KokTextField(text, { text = it }, "Device name / اسم الجهاز", error = text.length > 30)
        if (text.length > 30) Text("Keep the name under 31 characters.", color = KokTheme.colors.error.foreground)
        KokSettingsRow("Notifications", "Show connection updates", checked) { checked = it }
        Row { KokCheckbox(checked) { checked = it }; Text("Remember this choice", modifier = Modifier.padding(top = KokSpacing.medium)) }
        Text("Sensitivity · ${(slider * 100).toInt()}%", style = KokTypography.body)
        KokSlider(slider) { slider = it }
        KokSegmentedControl(listOf("Low", "Medium", "High"), segment) { segment = it }
    }
}

@Composable private fun NavigationGallery() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        KokSectionHeader("Navigation")
        KokTopBar("Sample screen", {})
        KokBottomNavigation(listOf("Home" to R.drawable.ic_huge_home01, "Devices" to R.drawable.ic_huge_laptop, "More" to R.drawable.ic_huge_menu01), selected) { selected = it }
        Text("Selected: ${listOf("Home", "Devices", "More")[selected]}", style = KokTypography.secondaryBody)
    }
}

@Composable private fun FeedbackGallery() {
    var dialog by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        KokSectionHeader("Feedback and overlays")
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KokButton("Dialog", { dialog = true }, style = KokButtonStyle.Outlined)
            KokButton("Sheet", { sheet = true }, style = KokButtonStyle.Outlined)
        }
        KokButton("Show snackbar", { scope.launch { snackbar.showSnackbar("Sample action completed") } }, style = KokButtonStyle.Tonal)
        SnackbarHost(snackbar)
        KokLoadingIndicator()
        KokEmptyState("No devices yet", "Nearby devices will appear here.", R.drawable.ic_huge_search01)
        KokErrorState("The sample connection failed.") { scope.launch { snackbar.showSnackbar("Retry requested") } }
    }
    if (dialog) KokDialog("Disconnect device?", "This is a gallery demonstration.", { dialog = false }, { dialog = false })
    if (sheet) KokBottomSheet(onDismiss = { sheet = false }) {
        Column(Modifier.fillMaxWidth().padding(KokSpacing.xl), verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            Text("Sample bottom sheet", style = KokTypography.sectionTitle)
            Text("A temporary surface for contextual actions.", style = KokTypography.body)
            KokButton("Done", { sheet = false })
        }
    }
}

@Composable private fun RemoteGallery() {
    var lastAction by rememberSaveable { mutableStateOf("None") }
    var playing by rememberSaveable { mutableStateOf(false) }
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var x by remember { mutableFloatStateOf(0f) }
    var y by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        while (playing) { kotlinx.coroutines.delay(1000); seconds++ }
    }
    val time = "%02d:%02d:%02d".format(seconds / 3600, (seconds / 60) % 60, seconds % 60)
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        KokSectionHeader("Remote controls", "Actions stay inside this gallery")
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KokDirectionalButton(R.drawable.ic_huge_arrow_up01, "Up", { lastAction = "Up" })
            KokDirectionalButton(R.drawable.ic_huge_arrow_down01, "Down", { lastAction = "Down" })
            KokDirectionalButton(R.drawable.ic_huge_arrow_left01, "Left", { lastAction = "Left" })
            KokDirectionalButton(R.drawable.ic_huge_arrow_right01, "Right", { lastAction = "Right" })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KokRemoteButton(R.drawable.ic_huge_arrow_left01, "Previous", { lastAction = "Previous" })
            KokMediaButton(if (playing) R.drawable.ic_huge_pause else R.drawable.ic_huge_play, if (playing) "Pause timer" else "Start timer", { playing = !playing }, selected = playing)
            KokRemoteButton(R.drawable.ic_huge_stop, "Stop and reset timer", { playing = false; seconds = 0; lastAction = "Stop" })
            KokRemoteButton(R.drawable.ic_huge_volume_high, "Volume up", { lastAction = "Volume up" })
        }
        KokTimerDisplay(time)
        KokShortcutButton("Ctrl + C", { lastAction = "Ctrl + C" })
        Row(horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KokMouseClickButton("Left click", { lastAction = "Left click" })
            KokMouseClickButton("Right click", { lastAction = "Right click" })
        }
        Text("Last action: $lastAction", style = KokTypography.secondaryBody)
        KokSectionHeader("Touchpad", "Drag to update the local position; no command is sent.")
        KokTouchpad(onMove = { dx, dy -> x += dx; y += dy })
        Text("Δ ${x.toInt()}, ${y.toInt()}", style = KokTypography.technicalLabel)
        KokSectionHeader("Motion and haptics", "Press controls above to feel the interaction. Haptics follow the toggle at the top.")
    }
}
