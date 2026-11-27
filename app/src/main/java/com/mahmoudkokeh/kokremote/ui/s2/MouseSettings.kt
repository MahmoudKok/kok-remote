package com.mahmoudkokeh.kokremote.ui.s2

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.ui.theme.*

internal data class MousePreferences(
    val cursor: Float = 1f,
    val scroll: Float = 1f,
    val tapToClick: Boolean = true,
    val natural: Boolean = true,
    val haptics: Boolean = true,
) {
    fun save(store: SharedPreferences) {
        store.edit()
            .putFloat("mouse_cursor", cursor)
            .putFloat("mouse_scroll", scroll)
            .putBoolean("mouse_tap", tapToClick)
            .putBoolean("mouse_natural_scroll", natural)
            .putBoolean("haptics_enabled", haptics)
            .apply()
    }

    companion object {
        val cursorRange = 0.5f..2.5f
        val scrollRange = 0.5f..3f

        fun load(store: SharedPreferences): MousePreferences {
            val defaults = MousePreferences()
            return MousePreferences(
                cursor = store.getFloat("mouse_cursor", defaults.cursor).coerceIn(cursorRange),
                scroll = store.getFloat("mouse_scroll", defaults.scroll).coerceIn(scrollRange),
                tapToClick = store.getBoolean("mouse_tap", defaults.tapToClick),
                natural = store.getBoolean("mouse_natural_scroll", defaults.natural),
                haptics = store.getBoolean("haptics_enabled", defaults.haptics),
            )
        }
    }
}

@Composable
internal fun MouseSettingsScreen(preferences: MousePreferences, onChange: (MousePreferences) -> Unit, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
            .padding(horizontal = KokSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ComputerTopBar(R.string.mouse_settings, onBack)
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = KokSpacing.medium, bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            KokCard(Modifier.fillMaxWidth()) {
                MouseSensitivity(R.string.mouse_cursor_sensitivity, preferences.cursor, MousePreferences.cursorRange, 19) {
                    onChange(preferences.copy(cursor = it))
                }
                KokDivider()
                MouseSensitivity(R.string.mouse_scroll_sensitivity, preferences.scroll, MousePreferences.scrollRange, 24) {
                    onChange(preferences.copy(scroll = it))
                }
            }
            KokCard(Modifier.fillMaxWidth()) {
                KokSettingsRow(stringResource(R.string.mouse_tap), stringResource(R.string.mouse_tap_description), preferences.tapToClick) {
                    onChange(preferences.copy(tapToClick = it))
                }
                KokDivider()
                KokSettingsRow(stringResource(R.string.mouse_natural), stringResource(R.string.mouse_natural_description), preferences.natural) {
                    onChange(preferences.copy(natural = it))
                }
                KokDivider()
                KokSettingsRow(stringResource(R.string.mouse_haptics), stringResource(R.string.mouse_haptics_description), preferences.haptics) {
                    onChange(preferences.copy(haptics = it))
                }
            }
            KokButton(
                stringResource(R.string.mouse_reset), { onChange(MousePreferences()) },
                Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined,
            )
        }
    }
}

@Composable
private fun MouseSensitivity(title: Int, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, change: (Float) -> Unit) {
    val label = stringResource(title)
    val display = stringResource(R.string.mouse_multiplier, value)
    Column {
        Text(kokText(stringResource(R.string.mouse_sensitivity_value, label, display)), style = KokTypography.body)
        // Merge the accessible label with the slider's own range and adjustment semantics.
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
            KokSlider(value, range, steps, change)
        }
    }
}
