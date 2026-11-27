package com.mahmoudkokeh.kokremote.ui.s2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.*
import com.mahmoudkokeh.kokremote.ui.theme.*
import kotlinx.coroutines.delay

private data class RemoteKey(
    val key: HidKeyCode, val label: Int, val repeats: Boolean = false, val icon: Int? = null, val symbol: String? = null,
)

private val quickKeys = listOf(
    RemoteKey(HidKeyCode.ESCAPE, R.string.keyboard_escape),
    RemoteKey(HidKeyCode.TAB, R.string.keyboard_tab),
    RemoteKey(HidKeyCode.ENTER, R.string.keyboard_enter),
    RemoteKey(HidKeyCode.BACKSPACE, R.string.keyboard_backspace, repeats = true, symbol = "⌫"),
    RemoteKey(HidKeyCode.HOME, R.string.keyboard_home, repeats = true),
    RemoteKey(HidKeyCode.END, R.string.keyboard_end, repeats = true),
    RemoteKey(HidKeyCode.PAGE_UP, R.string.keyboard_page_up, repeats = true),
    RemoteKey(HidKeyCode.PAGE_DOWN, R.string.keyboard_page_down, repeats = true),
    RemoteKey(HidKeyCode.INSERT, R.string.keyboard_insert),
    RemoteKey(HidKeyCode.DELETE, R.string.keyboard_delete, repeats = true),
    RemoteKey(HidKeyCode.SPACE, R.string.keyboard_space),
    RemoteKey(HidKeyCode.CAPS_LOCK, R.string.keyboard_caps_lock),
)

private val functionKeys = listOf(
    HidKeyCode.F1, HidKeyCode.F2, HidKeyCode.F3, HidKeyCode.F4,
    HidKeyCode.F5, HidKeyCode.F6, HidKeyCode.F7, HidKeyCode.F8,
    HidKeyCode.F9, HidKeyCode.F10, HidKeyCode.F11, HidKeyCode.F12,
)

private val arrows = listOf(
    RemoteKey(HidKeyCode.UP_ARROW, R.string.keyboard_up, true, R.drawable.ic_huge_arrow_up01),
    RemoteKey(HidKeyCode.LEFT_ARROW, R.string.keyboard_left, true, R.drawable.ic_huge_arrow_left01),
    RemoteKey(HidKeyCode.DOWN_ARROW, R.string.keyboard_down, true, R.drawable.ic_huge_arrow_down01),
    RemoteKey(HidKeyCode.RIGHT_ARROW, R.string.keyboard_right, true, R.drawable.ic_huge_arrow_right01),
)

@Composable
internal fun KeyboardKeys(
    enabled: Boolean,
    modifiers: Int,
    onModifier: (Int) -> Unit,
    onRelease: () -> Unit,
    onKey: (HidKeyCode, Int?) -> Int?,
) {
    var functionsOpen by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.large)) {
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            KeyboardLabel(R.string.keyboard_modifiers)
            KeyGrid(4) { index, tile ->
                val (mask, label) = when (index) {
                    0 -> MODIFIER_LEFT_CTRL to R.string.keyboard_ctrl
                    1 -> MODIFIER_LEFT_ALT to R.string.keyboard_alt
                    2 -> MODIFIER_LEFT_SHIFT to R.string.keyboard_shift
                    else -> MODIFIER_LEFT_GUI to R.string.keyboard_super
                }
                val name = stringResource(label)
                KeyboardKeyTile(name, name, tile, enabled, selected = modifiers and mask != 0, modifierLabel = true) {
                    onModifier(mask)
                    null
                }
            }
            if (modifiers != 0) KokButton(stringResource(R.string.keyboard_release_modifiers), onRelease,
                Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text)
        }
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            KeyboardLabel(R.string.keyboard_quick_keys)
            KeyGrid(quickKeys.size) { index, tile -> RemoteKeyTile(quickKeys[index], tile, enabled, onKey) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            KokButton(
                stringResource(if (functionsOpen) R.string.keyboard_hide_functions else R.string.keyboard_show_functions),
                { functionsOpen = !functionsOpen }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                style = KokButtonStyle.Outlined,
            )
            if (functionsOpen) KeyGrid(functionKeys.size) { index, tile ->
                val code = functionKeys[index]
                KeyboardKeyTile(code.name, code.name, tile, enabled) { modifiers -> onKey(code, modifiers) }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            KeyboardLabel(R.string.keyboard_direction_keys)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.widthIn(max = 240.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                        Spacer(Modifier.weight(1f))
                        RemoteKeyTile(arrows.first(), Modifier.weight(1f), enabled, onKey)
                        Spacer(Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                        for (index in 1..3) RemoteKeyTile(arrows[index], Modifier.weight(1f), enabled, onKey)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyGrid(count: Int, content: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 216.dp -> 4
            maxWidth >= 160.dp -> 3
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
            for (start in 0 until count step columns) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                    for (index in start until start + columns) {
                        if (index < count) content(index, Modifier.weight(1f).fillMaxHeight())
                        else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteKeyTile(key: RemoteKey, modifier: Modifier, enabled: Boolean, onKey: (HidKeyCode, Int?) -> Int?) {
    val label = stringResource(key.label)
    KeyboardKeyTile(key.symbol ?: label, label, modifier, enabled, icon = key.icon, repeat = key.repeats) {
        onKey(key.key, it)
    }
}

@Composable
private fun KeyboardKeyTile(
    label: String, description: String, modifier: Modifier, enabled: Boolean,
    selected: Boolean = false, modifierLabel: Boolean = false, icon: Int? = null, repeat: Boolean = false,
    onKey: (Int?) -> Int?,
) {
    val colors = KokTheme.colors
    val feedback = kokHapticFeedback()
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val action by rememberUpdatedState(onKey)
    var repeatMask by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pressed, repeatMask, enabled) {
        val mask = repeatMask
        if (!pressed || !enabled) {
            repeatMask = null
        } else if (mask != null) {
            while (true) {
                delay(105)
                if (!pressed) break
                action(mask)
            }
        }
    }
    val reducedMotion = !systemMotionEnabled()
    val scale by animateFloatAsState(
        if (pressed && !reducedMotion) KokMotion.pressedScale else 1f,
        spring(dampingRatio = KokMotion.springDamping, stiffness = KokMotion.springStiffness),
        label = "keyboard key press",
    )
    val startRepeat: (() -> Unit)? = if (repeat) ({
        repeatMask = action(null)
        if (repeatMask != null) feedback()
    }) else null
    Box(
        modifier.heightIn(min = 48.dp).clip(KokShapes.medium)
            .combinedClickable(
                enabled = enabled, role = Role.Button, interactionSource = interactions, indication = null,
                onLongClick = startRepeat,
                onLongClickLabel = if (repeat) stringResource(R.string.keyboard_repeat) else null,
                hapticFeedbackEnabled = false,
                onClick = { action(null); feedback() },
            )
            .semantics {
                contentDescription = description
                if (modifierLabel) this.selected = selected
            }
            .scale(scale)
            .background(if (selected || pressed && enabled) colors.accentSurface else colors.elevatedSurface, KokShapes.medium)
            .then(if (selected) Modifier.border(1.dp, colors.accent, KokShapes.medium) else Modifier)
            .padding(horizontal = KokSpacing.xs, vertical = KokSpacing.small),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            KokIcon(icon, null, tint = if (enabled) colors.accent else colors.secondaryText)
        } else {
            Text(kokText(label), style = KokTypography.body.copy(
                fontSize = if (modifierLabel) 14.sp else 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
            ), color = if (enabled) colors.primaryText else colors.secondaryText, textAlign = TextAlign.Center)
        }
    }
}
