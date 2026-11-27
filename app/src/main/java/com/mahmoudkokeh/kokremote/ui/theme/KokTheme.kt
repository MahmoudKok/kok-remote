package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalKokColors = staticCompositionLocalOf { KokColors(KokMode.Home) }

object KokTheme {
    val colors: KokColors
        @Composable @ReadOnlyComposable get() = LocalKokColors.current
    val typography = KokTypography
}

/** Dark product theme. All mode accents share neutral surfaces; dynamic colors are disabled. */
@Composable
fun KokTheme(mode: KokMode = KokMode.Home, content: @Composable () -> Unit) {
    val colors = remember(mode) { KokColors(mode) }
    val scheme = remember(colors) { colors.material() }
    CompositionLocalProvider(LocalKokColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = KokTypography.material) {
            CompositionLocalProvider(LocalContentColor provides colors.primaryText, content = content)
        }
    }
}
