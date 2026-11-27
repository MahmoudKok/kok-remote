package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

object KokPalette {
    val Background = Color(0xFF101114)
    val Surface = Color(0xFF191B20)
    val Card = Color(0xFF202228)
    val ElevatedSurface = Color(0xFF2B2E35)
    val Border = Color(0xFF363A43)
    val PrimaryText = Color(0xFFF4F5F6)
    val SecondaryText = Color(0xFFA6ADB8)
    val OnAccent = Background
    val Brand = Color(0xFFD3FB0D)
    val Presentation = Color(0xFFD5FF3F)
    val ComputerControl = Color(0xFF00E5FF)
    val Terminal = Color(0xFF5EF5BE)
    val ScreenCapture = Color(0xFFFF70B7)
    val Success = Color(0xFF5EF5BE)
    val Warning = Color(0xFFFFB454)
    val Error = Color(0xFFFF697E)
    val Info = Color(0xFF8ED9E6)
}

enum class KokMode(val accent: Color) {
    Home(KokPalette.Brand),
    Presentation(KokPalette.Presentation),
    ComputerControl(KokPalette.ComputerControl),
    Terminal(KokPalette.Terminal),
    ScreenCapture(KokPalette.ScreenCapture),
}

@Immutable
data class KokSemanticColor(val foreground: Color, val container: Color, val onContainer: Color)

private fun semantic(color: Color) = KokSemanticColor(
    foreground = color,
    container = lerp(KokPalette.Surface, color, 0.12f),
    onContainer = KokPalette.PrimaryText,
)

@Immutable
class KokColors(mode: KokMode) {
    val background = KokPalette.Background
    val surface = KokPalette.Surface
    val card = KokPalette.Card
    val elevatedSurface = KokPalette.ElevatedSurface
    val border = KokPalette.Border
    val primaryText = KokPalette.PrimaryText
    val secondaryText = KokPalette.SecondaryText
    val onAccent = KokPalette.OnAccent
    val brand = KokPalette.Brand
    val accent = mode.accent
    val accentSurface = lerp(surface, accent, 0.10f)
    val onAccentSurface = primaryText
    val success = semantic(KokPalette.Success)
    val warning = semantic(KokPalette.Warning)
    val error = semantic(KokPalette.Error)
    val info = semantic(KokPalette.Info)

    internal fun material() = darkColorScheme(
        primary = accent, onPrimary = onAccent,
        primaryContainer = accentSurface, onPrimaryContainer = onAccentSurface,
        inversePrimary = accentSurface,
        secondary = accent, onSecondary = onAccent,
        secondaryContainer = accentSurface, onSecondaryContainer = onAccentSurface,
        tertiary = accent, onTertiary = onAccent,
        tertiaryContainer = accentSurface, onTertiaryContainer = onAccentSurface,
        background = background, onBackground = primaryText,
        surface = surface, onSurface = primaryText,
        surfaceVariant = card, onSurfaceVariant = secondaryText,
        surfaceTint = Color.Transparent,
        surfaceDim = background, surfaceBright = elevatedSurface,
        surfaceContainerLowest = background, surfaceContainerLow = surface,
        surfaceContainer = card, surfaceContainerHigh = elevatedSurface,
        surfaceContainerHighest = elevatedSurface,
        inverseSurface = primaryText, inverseOnSurface = background,
        outline = secondaryText, outlineVariant = border,
        error = error.foreground, onError = onAccent,
        errorContainer = error.container, onErrorContainer = error.onContainer,
        scrim = Color.Black,
    )
}
