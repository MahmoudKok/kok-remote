package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import com.mahmoudkokeh.kokremote.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun ThemeGalleryScreen(onBack: () -> Unit) {
    var modeName by rememberSaveable { mutableStateOf(KokMode.Presentation.name) }
    ThemeGalleryContent(KokMode.valueOf(modeName), { modeName = it.name }, onBack)
}

@Composable
private fun ThemeGalleryContent(mode: KokMode, onModeChange: (KokMode) -> Unit, onBack: () -> Unit) {
    val colors = KokTheme.colors
    Scaffold(containerColor = colors.background) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text("←  Bluetooth Lab") }
                Text("DESIGN FOUNDATION", style = KokTypography.technicalLabel, color = colors.brand)
                Text("Design System Gallery", style = KokTypography.mainHeading)
                Text("A closer look at the colors and type behind Kok Remote.",
                    style = KokTypography.body, color = colors.secondaryText)
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GalleryHeading("01", "Core palette", "A layered graphite foundation")
                val neutrals = listOf(
                    "Background" to colors.background, "Surface" to colors.surface,
                    "Card" to colors.card, "Elevated surface" to colors.elevatedSurface,
                    "Border" to colors.border, "Primary text" to colors.primaryText,
                    "Secondary text" to colors.secondaryText, "On accent" to colors.onAccent,
                )
                neutrals.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (name, color) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.fillMaxWidth().height(76.dp).background(color, RoundedCornerShape(16.dp))
                                    .border(1.dp, colors.border, RoundedCornerShape(16.dp)))
                                Text(name, style = KokTypography.secondaryBody)
                                Text(color.hex(), style = KokTypography.technicalLabel, color = colors.secondaryText)
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GalleryHeading("02", "Brand color", "The signature accent")
                Surface(color = colors.card, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.fillMaxWidth().height(100.dp).background(colors.brand, RoundedCornerShape(16.dp)))
                        Text("Kok Lime", style = KokTypography.sectionTitle, color = colors.brand)
                        Text(colors.brand.hex(), style = KokTypography.technicalLabel, color = colors.secondaryText)
                        Text("Clear, confident, and ready to connect.", style = KokTypography.body)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GalleryHeading("03", "Adaptive modes", "Choose a mode to see its accent")
                val modes = listOf(KokMode.Presentation, KokMode.ComputerControl, KokMode.Terminal, KokMode.ScreenCapture)
                modes.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            FilterChip(selected = mode == item, onClick = { onModeChange(item) },
                                label = { Text(modeLabel(item), style = KokTypography.secondaryBody) },
                                modifier = Modifier.weight(1f))
                        }
                    }
                }
                KokTheme(mode) {
                    val active = KokTheme.colors
                    Surface(color = active.accentSurface, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(modeColorName(mode).uppercase(Locale.ROOT), style = KokTypography.technicalLabel, color = active.accent)
                            Text(modeLabel(mode), style = KokTypography.screenTitle)
                            Text(active.accent.hex(), style = KokTypography.technicalLabel, color = active.accent)
                            Text("Your controls, in focus.", style = KokTypography.body, color = active.secondaryText)
                            Button(onClick = { onModeChange(mode) }) { Text("Active mode") }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GalleryHeading("04", "Semantic colors", "Meaning that stays consistent")
                listOf(
                    Triple("Success", colors.success, "Connected and ready"),
                    Triple("Warning", colors.warning, "Check your permissions"),
                    Triple("Error", colors.error, "Connection could not be completed"),
                    Triple("Info", colors.info, "Your device is available"),
                ).forEach { (name, semantic, message) ->
                    Surface(color = semantic.container, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(name, style = KokTypography.buttonLabel, color = semantic.foreground)
                                Text(semantic.foreground.hex(), style = KokTypography.technicalLabel, color = semantic.foreground)
                            }
                            Text(message, style = KokTypography.body, color = semantic.onContainer)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GalleryHeading("05", "Typography", "Designed for clarity, in every language")
                Surface(color = colors.card, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TIMER · SPACE GROTESK", style = KokTypography.technicalLabel, color = colors.secondaryText)
                        Text("08:24:36", style = KokTypography.display, color = colors.brand, maxLines = 1)
                    }
                }
                val styles = listOf(
                    "Display / Timer" to KokTypography.display, "Main heading" to KokTypography.mainHeading,
                    "Screen title" to KokTypography.screenTitle, "Section title" to KokTypography.sectionTitle,
                    "Button label" to KokTypography.buttonLabel, "Body" to KokTypography.body,
                    "Secondary body" to KokTypography.secondaryBody, "Technical label" to KokTypography.technicalLabel,
                    "Terminal" to KokTypography.terminal, "Log" to KokTypography.log,
                )
                styles.forEach { (label, style) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$label · ${style.fontSize.value.toInt()}sp · ${style.fontWeight?.weight}",
                            style = KokTypography.technicalLabel, color = colors.secondaryText)
                        Text(if (label == "Technical label" || label == "Terminal" || label == "Log") "HID / 192.168.1.24" else "The quick brown fox",
                            style = style)
                    }
                }
                HorizontalDivider(color = colors.border)
                Text("IBM PLEX SANS ARABIC", style = KokTypography.technicalLabel, color = colors.secondaryText)
                Text(kokText("تحكم بجهازك بكل سهولة"), style = KokTypography.screenTitle)
                Text(kokText("مرحبًا بك في Kok Remote — الجهاز Windows متصل."), style = KokTypography.body)
                Text("JETBRAINS MONO", style = KokTypography.technicalLabel, color = colors.secondaryText)
                Text(kokText("[INFO] device=Windows · الحالة: متصل"), style = KokTypography.terminal)
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GalleryHeading("06", "Branding", "Kok Remote launcher assets")
                Text("Kok Remote", style = KokTypography.sectionTitle)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Launcher", style = KokTypography.secondaryBody)
                        Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
                            Image(painterResource(R.mipmap.ic_launcher_background), null, Modifier.fillMaxSize())
                            Image(painterResource(R.mipmap.ic_launcher_foreground), "Kok Remote launcher foreground", Modifier.fillMaxSize())
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Monochrome", style = KokTypography.secondaryBody)
                        Surface(color = colors.elevatedSurface, shape = KokShapes.large) {
                            Image(painterResource(R.mipmap.ic_launcher_monochrome), "Kok Remote monochrome launcher layer", Modifier.size(108.dp))
                        }
                    }
                }
            }
            DesignSystemGallery(mode, onModeChange)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GalleryHeading(number: String, title: String, subtitle: String) {
    val colors = KokTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(number, style = KokTypography.technicalLabel, color = colors.brand)
        Text(title, style = KokTypography.screenTitle)
        Text(subtitle, style = KokTypography.body, color = colors.secondaryText)
    }
}

private fun Color.hex(): String = String.format(Locale.ROOT, "#%06X", toArgb() and 0xFFFFFF)
private fun modeLabel(mode: KokMode): String = when (mode) {
    KokMode.Home -> "Home"
    KokMode.Presentation -> "Presentation"
    KokMode.ComputerControl -> "Computer Control"
    KokMode.Terminal -> "Terminal"
    KokMode.ScreenCapture -> "Screen Capture"
}
private fun modeColorName(mode: KokMode): String = when (mode) {
    KokMode.Home -> "Kok Lime"
    KokMode.Presentation -> "Acid Lime"
    KokMode.ComputerControl -> "Electric Cyan"
    KokMode.Terminal -> "Cyber Mint"
    KokMode.ScreenCapture -> "Digital Rose"
}
