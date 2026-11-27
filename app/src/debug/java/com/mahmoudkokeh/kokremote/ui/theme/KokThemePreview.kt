package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** Isolated debug-only gallery. Open in Android Studio Design / Interactive Preview. */
@Preview(name = "Kok foundation · English", widthDp = 420, heightDp = 900, locale = "en")
@Preview(name = "Kok foundation · Arabic RTL · 150%", widthDp = 420, heightDp = 900,
    locale = "ar", fontScale = 1.5f)
@Composable
private fun KokThemePreview() {
    KokTheme {
        Surface {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Kok Remote", style = KokTypography.mainHeading)
                val colors = KokTheme.colors
                listOf(
                    "Background #101114" to colors.background,
                    "Surface #191B20" to colors.surface,
                    "Card #202228" to colors.card,
                    "ElevatedSurface #2B2E35" to colors.elevatedSurface,
                    "Border #363A43" to colors.border,
                    "PrimaryText #F4F5F6" to colors.primaryText,
                    "SecondaryText #A6ADB8" to colors.secondaryText,
                    "OnAccent #101114" to colors.onAccent,
                    "Brand #D3FB0D" to colors.brand,
                ).forEach { (name, color) ->
                    val onColor = if (color == colors.primaryText || color == colors.secondaryText ||
                        color == colors.brand) colors.onAccent else colors.primaryText
                    Surface(color = color, contentColor = onColor, modifier = Modifier.fillMaxWidth()) {
                        Text(name, Modifier.padding(12.dp))
                    }
                }
                listOf(
                    "Success · Connected / متصل" to colors.success,
                    "Warning · Check permissions / تحقق من الأذونات" to colors.warning,
                    "Error · Connection failed / فشل الاتصال" to colors.error,
                    "Info · Ready / جاهز" to colors.info,
                ).forEach { (label, semantic) ->
                    Surface(color = semantic.container, contentColor = semantic.onContainer) {
                        Column(Modifier.padding(12.dp)) {
                            Text(kokText(label), color = semantic.foreground)
                            Text("Foreground and container text")
                        }
                    }
                }
                listOf(
                    "48:00" to KokTypography.display,
                    "Main heading / العنوان الرئيسي" to KokTypography.mainHeading,
                    "Screen title / عنوان الشاشة" to KokTypography.screenTitle,
                    "Section title / عنوان القسم" to KokTypography.sectionTitle,
                    "Button label / اتصال" to KokTypography.buttonLabel,
                    "Body / تحكّم بالحاسوب بسهولة" to KokTypography.body,
                    "Secondary body / نص ثانوي" to KokTypography.secondaryBody,
                    "HID · API 37 / معلومات تقنية" to KokTypography.technicalLabel,
                ).forEach { (text, style) -> Text(kokText(text), style = style) }
                Text(kokText("مرحبًا بك في Kok Remote — الجهاز Windows 11 متصل (100%)."))
                Text(kokText("[INFO] host=Windows-11 status=متصل\n$ kok-remote --offline"),
                    style = KokTypography.terminal)
                KokMode.entries.forEach { mode ->
                    KokTheme(mode) {
                        Surface(color = KokTheme.colors.accentSurface) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(mode.name, color = MaterialTheme.colorScheme.primary,
                                    style = KokTypography.sectionTitle)
                                Card { Text("Neutral card surface", Modifier.padding(12.dp)) }
                                Button(onClick = {}) { Text("Connect") }
                                OutlinedButton(onClick = {}) { Text(kokText("اتصال / Connect")) }
                                OutlinedTextField(
                                    value = "Kok Remote · Windows 11", onValueChange = {}, readOnly = true,
                                    label = { Text("English") }, modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = "جهاز متصل", onValueChange = {}, readOnly = true,
                                    textStyle = KokTypography.body.copy(fontFamily = KokTypography.arabic),
                                    label = { Text(kokText("العربية")) }, modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
