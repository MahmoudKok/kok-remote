package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

private val LocalKokHaptics = staticCompositionLocalOf { true }
object KokMotion {
    const val pressedScale = 0.96f
    const val springDamping = 0.85f
    const val springStiffness = 700f
}
@Composable fun KokHapticSettings(enabled: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalKokHaptics provides enabled, content = content)
}
@Composable internal fun kokHapticFeedback(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val enabled = LocalKokHaptics.current
    return { if (enabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
}
@Composable private fun hapticAction(action: () -> Unit): () -> Unit {
    val feedback = kokHapticFeedback()
    return { feedback(); action() }
}

@Composable fun KokIcon(icon: Int, description: String?, modifier: Modifier = Modifier, size: Dp = KokIconSize.standard, tint: Color = LocalContentColor.current) {
    Icon(painterResource(icon), contentDescription = description, modifier = modifier.size(size), tint = tint)
}

enum class KokButtonStyle { Primary, Tonal, Outlined, Text }
@Composable fun KokButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: KokButtonStyle = KokButtonStyle.Primary, enabled: Boolean = true, loading: Boolean = false, shape: androidx.compose.ui.graphics.Shape = KokShapes.medium, icon: Int? = null) {
    val click = hapticAction(onClick)
    val content: @Composable RowScope.() -> Unit = {
        if (loading) {
            CircularProgressIndicator(Modifier.size(KokIconSize.small), strokeWidth = 2.dp)
            Spacer(Modifier.width(KokSpacing.small))
        } else if (icon != null) {
            KokIcon(icon, null)
            Spacer(Modifier.width(KokSpacing.small))
        }
        Text(kokText(label), style = KokTypography.buttonLabel)
    }
    when (style) {
        KokButtonStyle.Primary -> Button(click, modifier, enabled = enabled && !loading, shape = shape, content = content)
        KokButtonStyle.Tonal -> FilledTonalButton(click, modifier, enabled = enabled && !loading, shape = shape, content = content)
        KokButtonStyle.Outlined -> OutlinedButton(click, modifier, enabled = enabled && !loading, shape = shape, content = content)
        KokButtonStyle.Text -> TextButton(click, modifier, enabled = enabled && !loading, content = content)
    }
}

@Composable fun KokIconButton(icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true, size: Dp = KokIconSize.standard, tint: Color = Color.Unspecified) {
    IconButton(onClick = hapticAction(onClick), enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
        KokIcon(icon, description, size = size, tint = if (enabled && tint != Color.Unspecified) tint else LocalContentColor.current)
    }
}

/** Click callbacks run immediately; animation and feedback never gate the action. */
@Composable fun KokRemoteButton(icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) KokMotion.pressedScale else 1f, spring(dampingRatio = KokMotion.springDamping, stiffness = KokMotion.springStiffness), label = "remote press")
    val target = if (selected) KokTheme.colors.accent else KokTheme.colors.elevatedSurface
    val color by animateColorAsState(target, label = "remote selection")
    Surface(onClick = hapticAction(onClick), modifier = modifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp).scale(scale),
        enabled = enabled, shape = KokShapes.large, color = color,
        contentColor = if (selected) KokTheme.colors.onAccent else KokTheme.colors.primaryText,
        interactionSource = interaction) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(KokSpacing.medium)) { KokIcon(icon, description) }
    }
}

@Composable fun KokCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier, shape = KokShapes.large, color = KokTheme.colors.card) {
        Column(Modifier.padding(KokSpacing.large), verticalArrangement = Arrangement.spacedBy(KokSpacing.small), content = content)
    }
}
@Composable fun KokInteractiveCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(onClick = hapticAction(onClick), modifier = modifier, shape = KokShapes.large, color = KokTheme.colors.card) {
        Column(Modifier.padding(KokSpacing.large), verticalArrangement = Arrangement.spacedBy(KokSpacing.small), content = content)
    }
}
@Composable fun KokDeviceCard(name: String, status: String, onClick: () -> Unit) {
    KokInteractiveCard(onClick, Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            KokIcon(com.mahmoudkokeh.kokremote.R.drawable.ic_huge_laptop, null, tint = KokTheme.colors.accent)
            Column { Text(kokText(name), style = KokTypography.buttonLabel); Text(kokText(status), style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText) }
        }
    }
}
@Composable fun KokSectionHeader(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
        Text(kokText(title), style = KokTypography.sectionTitle)
        if (subtitle != null) Text(kokText(subtitle), style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText)
    }
}
@Composable fun KokDivider() { HorizontalDivider(color = KokTheme.colors.border) }
@Composable fun KokStatusIndicator(label: String, color: KokSemanticColor) {
    Surface(shape = KokShapes.pill, color = color.container) {
        Text(kokText(label), Modifier.padding(horizontal = KokSpacing.medium, vertical = KokSpacing.small), color = color.foreground, style = KokTypography.secondaryBody)
    }
}
@Composable fun KokConnectionStatus(connected: Boolean) {
    KokStatusIndicator(if (connected) "Connected" else "Disconnected", if (connected) KokTheme.colors.success else KokTheme.colors.error)
}
@Composable fun KokTextField(value: String, onValueChange: (String) -> Unit, label: String, error: Boolean = false) {
    OutlinedTextField(value, onValueChange, modifier = Modifier.fillMaxWidth(), label = { Text(kokText(label)) }, isError = error, shape = KokShapes.medium, textStyle = KokTypography.body)
}
@Composable fun KokSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Switch(checked, onCheckedChange, modifier)
}
@Composable fun KokCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) { Checkbox(checked, onCheckedChange) }
@Composable fun KokSlider(value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onValueChange: (Float) -> Unit) {
    Slider(value, onValueChange, valueRange = range, steps = steps)
}
@Composable fun KokSegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.xs)) {
        options.forEachIndexed { index, label ->
            FilterChip(selected = selected == index, onClick = hapticAction { onSelect(index) }, label = { Text(kokText(label), maxLines = 2, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.weight(1f))
        }
    }
}
@Composable fun KokSettingsRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
        Column(Modifier.weight(1f)) { Text(kokText(title), style = KokTypography.body); Text(kokText(subtitle), style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText) }
        KokSwitch(checked, onChange, Modifier.semantics { contentDescription = title })
    }
}
@Composable fun KokDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(kokText(title)) }, text = { Text(kokText(message)) },
        confirmButton = { KokButton("Confirm", onConfirm, style = KokButtonStyle.Text) }, dismissButton = { KokButton("Cancel", onDismiss, style = KokButtonStyle.Text) })
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun KokBottomSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = KokTheme.colors.surface, content = content)
}
@Composable fun KokLoadingIndicator() { CircularProgressIndicator(color = KokTheme.colors.accent) }
@Composable fun KokEmptyState(title: String, message: String, icon: Int, action: @Composable (() -> Unit)? = null) {
    KokCard(Modifier.fillMaxWidth()) {
        KokIcon(icon, null, size = KokIconSize.large, tint = KokTheme.colors.accent)
        Text(kokText(title), style = KokTypography.sectionTitle)
        Text(kokText(message), style = KokTypography.body, color = KokTheme.colors.secondaryText)
        action?.invoke()
    }
}
@Composable fun KokErrorState(message: String, onRetry: () -> Unit) {
    KokEmptyState("Something went wrong", message, com.mahmoudkokeh.kokremote.R.drawable.ic_huge_alert02) { KokButton("Retry", onRetry, style = KokButtonStyle.Outlined) }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun KokTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(title = { Text(kokText(title)) }, navigationIcon = { KokBackButton(onBack) })
}
@Composable fun KokBackButton(onBack: () -> Unit) { KokIconButton(com.mahmoudkokeh.kokremote.R.drawable.ic_huge_arrow_left01, "Back", onBack) }
@Composable fun KokBottomNavigation(items: List<Pair<String, Int>>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(shape = KokShapes.extraLarge, color = KokTheme.colors.elevatedSurface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(KokSpacing.small), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEachIndexed { index, (label, icon) ->
                Column(Modifier.weight(1f).selectable(selected == index, onClick = hapticAction { onSelect(index) }, role = Role.Tab).padding(KokSpacing.small), horizontalAlignment = Alignment.CenterHorizontally) {
                    KokIcon(icon, null, tint = if (selected == index) KokTheme.colors.accent else KokTheme.colors.secondaryText)
                    Text(kokText(label), style = KokTypography.secondaryBody, maxLines = 1)
                }
            }
        }
    }
}
@Composable fun KokTimerDisplay(time: String) { Text(time, style = KokTypography.display, color = KokTheme.colors.accent, maxLines = 1) }
@Composable fun KokShortcutButton(label: String, onClick: () -> Unit, enabled: Boolean = true) { KokButton(label, onClick, style = KokButtonStyle.Outlined, enabled = enabled) }
@Composable fun KokDirectionalButton(icon: Int, direction: String, onClick: () -> Unit, enabled: Boolean = true) {
    KokRemoteButton(icon, direction, onClick, enabled = enabled)
}
@Composable fun KokMediaButton(icon: Int, action: String, onClick: () -> Unit, selected: Boolean = false, enabled: Boolean = true) {
    KokRemoteButton(icon, action, onClick, selected = selected, enabled = enabled)
}
@Composable fun KokMouseClickButton(button: String, onClick: () -> Unit, enabled: Boolean = true) {
    KokButton(button, onClick, style = KokButtonStyle.Outlined, enabled = enabled)
}
/** Reports relative drag deltas only; the caller owns transport and release policy. */
@Composable fun KokTouchpad(onMove: (Float, Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, onRelease: () -> Unit = {}) {
    val currentMove by rememberUpdatedState(onMove)
    val currentRelease by rememberUpdatedState(onRelease)
    Box(modifier.fillMaxWidth().heightIn(min = 180.dp).background(KokTheme.colors.card, KokShapes.large)
        .border(1.dp, KokTheme.colors.border, KokShapes.large)
        .semantics { contentDescription = "Touchpad. Drag to move pointer." }
        .pointerInput(enabled) { if (enabled) detectDragGestures(onDragEnd = { currentRelease() }, onDragCancel = { currentRelease() }) { change, amount -> change.consume(); currentMove(amount.x, amount.y) } }, contentAlignment = Alignment.Center) {
        Text("Touchpad · drag to move", style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText)
    }
}
