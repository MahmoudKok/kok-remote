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
internal fun AirMouseSettingsScreen(
    settings: AirMousePreferences,
    onChange: (AirMousePreferences) -> Unit,
    haptics: Boolean,
    onHaptics: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding().padding(horizontal = KokSpacing.large)) {
        ComputerTopBar(R.string.air_settings, onBack, titleSize = 26.sp)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            KokCard(Modifier.fillMaxWidth()) {
                AirMouseSensitivity(settings.sensitivity) { onChange(settings.copy(sensitivity = it)) }
                KokDivider()
                AirSettingLabel(R.string.air_smoothing)
                KokSegmentedControl(
                    listOf(stringResource(R.string.air_smoothing_low), stringResource(R.string.air_smoothing_balanced),
                        stringResource(R.string.air_smoothing_high)), settings.smoothing.ordinal,
                ) { onChange(settings.copy(smoothing = AirMouseSmoothing.entries[it])) }
                AirSettingHint(when (settings.smoothing) {
                    AirMouseSmoothing.Low -> R.string.air_smoothing_low_hint
                    AirMouseSmoothing.Balanced -> R.string.air_smoothing_balanced_hint
                    AirMouseSmoothing.High -> R.string.air_smoothing_high_hint
                })
                KokDivider()
                AirSettingLabel(R.string.air_dead_zone)
                KokSegmentedControl(
                    listOf(stringResource(R.string.air_zone_small), stringResource(R.string.air_zone_medium),
                        stringResource(R.string.air_zone_large)), settings.deadZone.ordinal,
                ) { onChange(settings.copy(deadZone = AirMouseDeadZone.entries[it])) }
                AirSettingHint(R.string.air_dead_zone_hint)
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSettingsRow(stringResource(R.string.air_invert_horizontal), stringResource(R.string.air_invert_horizontal_hint),
                    settings.invertHorizontal) { onChange(settings.copy(invertHorizontal = it)) }
                KokDivider()
                KokSettingsRow(stringResource(R.string.air_invert_vertical), stringResource(R.string.air_invert_vertical_hint),
                    settings.invertVertical) { onChange(settings.copy(invertVertical = it)) }
                KokDivider()
                KokSettingsRow(stringResource(R.string.mouse_haptics), stringResource(R.string.mouse_haptics_description),
                    haptics, onHaptics)
            }
            KokButton(stringResource(R.string.mouse_reset), { onChange(AirMousePreferences()) },
                Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined)
        }
    }
}

@Composable
private fun AirSettingLabel(label: Int) {
    Text(kokText(stringResource(label)), style = KokTypography.body, color = KokTheme.colors.primaryText)
}

@Composable
private fun AirSettingHint(label: Int) {
    Text(kokText(stringResource(label)), style = KokTypography.secondaryBody, color = KokTheme.colors.secondaryText)
}
