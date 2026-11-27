package com.mahmoudkokeh.kokremote.ui.s2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.ui.theme.*

@Composable
internal fun KeyboardModeSelector(mode: TypingMode, onChange: (TypingMode) -> Unit) {
    KokSegmentedControl(
        listOf(stringResource(R.string.keyboard_live), stringResource(R.string.keyboard_manual)),
        mode.ordinal,
    ) { onChange(TypingMode.entries[it]) }
}

@Composable
internal fun hostLayoutLabel(layout: HostKeyboardLayout): String =
    stringResource(if (layout == HostKeyboardLayout.Us) R.string.keyboard_layout_us else R.string.keyboard_layout_arabic)

@Composable
internal fun KeyboardSettingsScreen(
    preferences: KeyboardPreferences, onChange: (KeyboardPreferences) -> Unit,
    haptics: Boolean, onHaptics: (Boolean) -> Unit, onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding().padding(horizontal = KokSpacing.large)) {
        ComputerTopBar(R.string.keyboard_settings, onBack, titleSize = 26.sp)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = KokSpacing.medium, bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            KokCard(Modifier.fillMaxWidth()) {
                KeyboardLabel(R.string.keyboard_default_mode)
                KeyboardModeSelector(preferences.mode) { onChange(preferences.copy(mode = it)) }
            }
            KokCard(Modifier.fillMaxWidth()) {
                KeyboardLabel(R.string.keyboard_host_layout)
                KokSegmentedControl(
                    HostKeyboardLayout.entries.map { hostLayoutLabel(it) }, preferences.layout.ordinal,
                ) { onChange(preferences.copy(layout = HostKeyboardLayout.entries[it])) }
                Text(kokText(stringResource(R.string.keyboard_layout_help)), style = KokTypography.secondaryBody,
                    color = KokTheme.colors.secondaryText)
                Text(kokText(stringResource(R.string.keyboard_layout_limits)), style = KokTypography.secondaryBody,
                    color = KokTheme.colors.secondaryText)
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSettingsRow(stringResource(R.string.mouse_haptics), stringResource(R.string.mouse_haptics_description),
                    haptics, onHaptics)
            }
            KokButton(stringResource(R.string.mouse_reset), {
                onChange(KeyboardPreferences())
                onHaptics(true)
            }, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined)
        }
    }
}
