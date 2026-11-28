package com.mahmoudkokeh.kokremote.ui.s2

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.HidKeyCode
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_ALT
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_CTRL
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_GUI
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_SHIFT
import com.mahmoudkokeh.kokremote.ui.theme.*

private val presentationModifiers = listOf(
    MODIFIER_LEFT_CTRL to R.string.pres_key_ctrl,
    MODIFIER_LEFT_SHIFT to R.string.pres_key_shift,
    MODIFIER_LEFT_ALT to R.string.pres_key_alt,
    MODIFIER_LEFT_GUI to R.string.pres_key_meta,
)

@Composable
internal fun PresentationSettingsScreen(
    preferences: PresentationPreferences,
    onChange: (PresentationPreferences) -> Unit,
    haptics: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<PresentationAction?>(null) }
    val settingsScroll = rememberScrollState()
    val action = editing
    if (action != null) {
        PresentationMappingEditor(action, preferences.stroke(action), onBack = { editing = null }) {
            onChange(preferences.withStroke(action, it))
            editing = null
        }
        return
    }

    var resetProfile by rememberSaveable { mutableStateOf(false) }
    var resetAll by rememberSaveable { mutableStateOf(false) }
    var customDuration by rememberSaveable { mutableStateOf(false) }
    val colors = KokTheme.colors
    val context = LocalContext.current
    val vibrationAvailable = remember(context) { presentationVibrator(context)?.hasVibrator() == true }
    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(horizontal = KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ComputerTopBar(R.string.pres_settings, onBack, titleSize = 26.sp)
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f).verticalScroll(settingsScroll)
                .padding(top = KokSpacing.medium, bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            KokCard(Modifier.fillMaxWidth()) {
                KokSectionHeader(stringResource(R.string.pres_software))
                PresentationSelection(
                    stringResource(R.string.pres_profile), stringResource(preferences.profile.label),
                    PresentationProfile.entries.map { profile ->
                        stringResource(profile.label) to { onChange(preferences.copy(profile = profile)) }
                    },
                )
                if (preferences.profile != PresentationProfile.PowerPoint) {
                    val hint = if (preferences.profile == PresentationProfile.Generic) R.string.pres_generic_hint
                        else R.string.pres_custom_profile_hint
                    PresentationSettingHint(hint)
                }
                KokDivider()
                for (entry in PresentationAction.entries) {
                    PresentationSettingRow(stringResource(entry.label), presentationStrokeLabel(preferences.stroke(entry))) {
                        editing = entry
                    }
                }
                KokButton(
                    stringResource(R.string.pres_reset_profile), { resetProfile = true },
                    Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined,
                )
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSectionHeader(stringResource(R.string.pres_timer))
                PresentationSelection(
                    stringResource(R.string.pres_timer_mode),
                    stringResource(if (preferences.countdown) R.string.pres_countdown else R.string.pres_stopwatch),
                    listOf(
                        stringResource(R.string.pres_stopwatch) to { onChange(preferences.copy(countdown = false)) },
                        stringResource(R.string.pres_countdown) to { onChange(preferences.copy(countdown = true)) },
                    ),
                )
                if (preferences.countdown) {
                    PresentationSelection(
                        stringResource(R.string.pres_duration),
                        stringResource(R.string.pres_minutes, preferences.durationMinutes),
                        PresentationDurationPresets.map { minutes ->
                            stringResource(R.string.pres_minutes, minutes) to { onChange(preferences.copy(durationMinutes = minutes)) }
                        } + (stringResource(R.string.pres_custom_duration) to { customDuration = true }),
                    )
                    KokDivider()
                    Text(kokText(stringResource(R.string.pres_reminders)), style = KokTypography.buttonLabel, color = colors.primaryText)
                    PresentationSettingHint(if (vibrationAvailable) R.string.pres_alert_scope else R.string.pres_vibration_unavailable)
                    if (vibrationAvailable) {
                        for (reminder in PresentationReminder.entries) {
                            if (reminder.timeAt(preferences.durationMinutes * 60_000L) > 0L) {
                                PresentationCheckbox(stringResource(reminder.label), preferences.reminders and reminder.flag != 0) { checked ->
                                    val mask = if (checked) preferences.reminders or reminder.flag
                                        else preferences.reminders and reminder.flag.inv()
                                    onChange(preferences.copy(reminders = mask))
                                }
                            }
                        }
                    }
                }
                KokDivider()
                KokSettingsRow(
                    stringResource(R.string.pres_start_with_show), stringResource(R.string.pres_start_with_show_hint),
                    preferences.startTimerWithShow,
                ) { onChange(preferences.copy(startTimerWithShow = it)) }
                PresentationSettingHint(R.string.pres_next_timer_hint)
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSectionHeader(stringResource(R.string.pres_hardware))
                KokSettingsRow(
                    stringResource(R.string.pres_volume_keys), stringResource(R.string.pres_volume_keys_hint), preferences.volumeKeys,
                ) { onChange(preferences.copy(volumeKeys = it)) }
                if (preferences.volumeKeys) {
                    KokDivider()
                    KokSettingsRow(
                        stringResource(R.string.pres_reverse_volume), stringResource(R.string.pres_reverse_volume_hint),
                        preferences.reverseVolume,
                    ) { onChange(preferences.copy(reverseVolume = it)) }
                }
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSectionHeader(stringResource(R.string.pres_display))
                KokSettingsRow(
                    stringResource(R.string.pres_keep_awake), stringResource(R.string.pres_keep_awake_hint), preferences.keepAwake,
                ) { onChange(preferences.copy(keepAwake = it)) }
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSectionHeader(stringResource(R.string.pres_feedback))
                KokSettingsRow(
                    stringResource(R.string.mouse_haptics), stringResource(R.string.pres_haptics_hint),
                    haptics, onHapticsChange,
                )
            }
            KokButton(
                stringResource(R.string.pres_reset_settings), { resetAll = true },
                Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined,
            )
        }
    }
    if (customDuration) {
        PresentationDurationDialog(preferences.durationMinutes, { customDuration = false }) {
            onChange(preferences.copy(durationMinutes = it))
            customDuration = false
        }
    }
    if (resetProfile) {
        PresentationConfirm(
            R.string.pres_reset_profile, R.string.pres_reset_profile_hint, R.string.pres_reset_action,
            onDismiss = { resetProfile = false },
            onConfirm = { onChange(preferences.resetProfile()); resetProfile = false },
        )
    }
    if (resetAll) {
        PresentationConfirm(
            R.string.pres_reset_settings, R.string.pres_reset_settings_hint, R.string.pres_reset_action,
            onDismiss = { resetAll = false },
            onConfirm = { onChange(PresentationPreferences()); resetAll = false },
        )
    }
}

@Composable
private fun PresentationSelection(label: String, value: String, options: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    val feedback = kokHapticFeedback()
    Box(Modifier.fillMaxWidth()) {
        PresentationSettingRow(label, value, R.drawable.ic_huge_arrow_down01) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((name, select) in options) {
                DropdownMenuItem(
                    text = { Text(kokText(name), color = KokTheme.colors.primaryText) },
                    onClick = {
                        expanded = false
                        select()
                        feedback()
                    },
                )
            }
        }
    }
}

@Composable
private fun PresentationSettingRow(
    title: String,
    value: String,
    icon: Int = R.drawable.ic_huge_keyboard,
    onClick: () -> Unit,
) {
    val colors = KokTheme.colors
    val feedback = kokHapticFeedback()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onClick(); feedback() }
            .padding(vertical = KokSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(kokText(title), style = KokTypography.body, color = colors.primaryText)
            Text(kokText(value), style = KokTypography.secondaryBody, color = colors.secondaryText)
        }
        KokIcon(icon, null, size = KokIconSize.small, tint = colors.accent)
    }
}

@Composable
private fun PresentationSettingHint(text: Int) {
    Text(kokText(stringResource(text)), style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText)
}

@Composable
private fun PresentationCheckbox(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val feedback = kokHapticFeedback()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onChange(it); feedback() }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(kokText(label), style = KokTypography.body, color = KokTheme.colors.primaryText)
    }
}

@Composable
private fun PresentationDurationDialog(initial: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val minutes = text.mapNotNull { it.digitToIntOrNull() }.joinToString("").toIntOrNull()
    val valid = minutes != null && minutes in PresentationDurationRange
    val colors = KokTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kokText(stringResource(R.string.pres_custom_duration)), color = colors.primaryText) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { character -> character.digitToIntOrNull() != null }.take(3) },
                label = { Text(kokText(stringResource(R.string.pres_custom_minutes))) },
                supportingText = { PresentationSettingHint(R.string.pres_custom_duration_hint) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true, isError = text.isNotEmpty() && !valid, shape = KokShapes.medium,
            )
        },
        confirmButton = {
            KokButton(stringResource(R.string.s3_save), { if (minutes != null) onSave(minutes) },
                Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text, enabled = valid)
        },
        dismissButton = {
            KokButton(stringResource(R.string.pres_cancel), onDismiss, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text)
        },
    )
}

@Composable
private fun PresentationMappingEditor(
    action: PresentationAction,
    initial: KeyboardStroke?,
    onBack: () -> Unit,
    onSave: (KeyboardStroke?) -> Unit,
) {
    BackHandler(onBack = onBack)
    val colors = KokTheme.colors
    val feedback = kokHapticFeedback()
    var selected by rememberSaveable(action) { mutableStateOf(initial?.key ?: HidKeyCode.NONE) }
    var modifiers by rememberSaveable(action) { mutableIntStateOf(initial?.modifiers ?: 0) }
    var search by rememberSaveable(action) { mutableStateOf("") }
    val keys = HidKeyCode.entries.map { it to presentationKeyLabel(it) }
    val query = search.trim()
    val filtered = if (query.isEmpty()) keys else keys.filter { (key, label) ->
        label.contains(query, ignoreCase = true) || key.name.replace('_', ' ').contains(query, ignoreCase = true)
    }
    val stroke = if (selected == HidKeyCode.NONE) null else KeyboardStroke(selected, modifiers)

    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()
            .padding(horizontal = KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ComputerTopBar(action.label, onBack)
        LazyColumn(
            Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.xs),
        ) {
            item {
                Text(kokText(stringResource(R.string.pres_modifiers)), style = KokTypography.buttonLabel, color = colors.primaryText)
            }
            items(presentationModifiers, key = { it.first }) { (mask, title) ->
                PresentationCheckbox(stringResource(title), modifiers and mask != 0) { checked ->
                    modifiers = if (checked) modifiers or mask else modifiers and mask.inv()
                }
            }
            item {
                KokDivider()
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    label = { Text(kokText(stringResource(R.string.pres_find_key))) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = KokSpacing.small),
                    singleLine = true, shape = KokShapes.medium,
                )
            }
            if (filtered.isEmpty()) {
                item { PresentationSettingHint(R.string.pres_no_keys) }
            }
            items(filtered, key = { it.first.name }) { (key, label) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected == key, role = Role.RadioButton, onClick = { selected = key; feedback() }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium),
                ) {
                    RadioButton(selected = selected == key, onClick = null)
                    Text(kokText(label), style = KokTypography.body, color = colors.primaryText)
                }
            }
        }
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(vertical = KokSpacing.small),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.xs),
        ) {
            KokDivider()
            Text(kokText(presentationStrokeLabel(stroke)), style = KokTypography.body, color = colors.primaryText)
            KokButton(stringResource(R.string.s3_save), { onSave(stroke) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = KokShapes.large)
        }
    }
}

@Composable
private fun presentationStrokeLabel(stroke: KeyboardStroke?): String {
    if (stroke == null) return stringResource(R.string.pres_unassigned)
    val names = mutableListOf<String>()
    for ((bit, label) in presentationModifiers) {
        if (stroke.modifiers and bit != 0) names.add(stringResource(label))
    }
    names.add(presentationKeyLabel(stroke.key))
    // Isolate the physical chord as a left-to-right sequence in Arabic text.
    return "\u2066" + names.joinToString(" + ") + "\u2069"
}

@Composable
private fun presentationKeyLabel(key: HidKeyCode): String {
    val label = when (key) {
        HidKeyCode.NONE -> R.string.pres_unassigned
        HidKeyCode.RIGHT_ARROW -> R.string.pres_key_right
        HidKeyCode.LEFT_ARROW -> R.string.pres_key_left
        HidKeyCode.UP_ARROW -> R.string.pres_key_up
        HidKeyCode.DOWN_ARROW -> R.string.pres_key_down
        HidKeyCode.PAGE_UP -> R.string.pres_key_pageup
        HidKeyCode.PAGE_DOWN -> R.string.pres_key_pagedown
        HidKeyCode.HOME -> R.string.pres_key_home
        HidKeyCode.END -> R.string.pres_key_end
        HidKeyCode.ESCAPE -> R.string.pres_key_escape
        HidKeyCode.ENTER -> R.string.pres_key_enter
        HidKeyCode.SPACE -> R.string.pres_key_space
        HidKeyCode.TAB -> R.string.pres_key_tab
        HidKeyCode.BACKSPACE -> R.string.pres_key_backspace
        HidKeyCode.DELETE -> R.string.pres_key_delete
        HidKeyCode.INSERT -> R.string.pres_key_insert
        HidKeyCode.CAPS_LOCK -> R.string.pres_key_caps
        HidKeyCode.PRINT_SCREEN -> R.string.pres_key_print
        HidKeyCode.SCROLL_LOCK -> R.string.pres_key_scroll
        HidKeyCode.PAUSE -> R.string.pres_key_pause
        else -> null
    }
    if (label != null) return stringResource(label)
    return when (key) {
        HidKeyCode.MINUS -> "-"
        HidKeyCode.EQUAL -> "="
        HidKeyCode.LEFT_BRACKET -> "["
        HidKeyCode.RIGHT_BRACKET -> "]"
        HidKeyCode.BACKSLASH -> "\\"
        HidKeyCode.SEMICOLON -> ";"
        HidKeyCode.QUOTE -> "'"
        HidKeyCode.GRAVE -> "`"
        HidKeyCode.COMMA -> ","
        HidKeyCode.PERIOD -> "."
        HidKeyCode.SLASH -> "/"
        else -> key.name.removePrefix("NUM_")
    }
}
