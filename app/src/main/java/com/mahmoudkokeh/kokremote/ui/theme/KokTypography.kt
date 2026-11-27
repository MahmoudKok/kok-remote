package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R

object KokTypography {
    val english = FontFamily(
        Font(R.font.space_grotesk_regular, FontWeight.Normal),
        Font(R.font.space_grotesk_medium, FontWeight.Medium),
        Font(R.font.space_grotesk_semibold, FontWeight.SemiBold),
    )
    val arabic = FontFamily(
        Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
        Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
        Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    )
    val mono = FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    )

    private fun style(size: Int, line: Int, weight: FontWeight) = TextStyle(
        fontFamily = english,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = 0.sp,
        textDirection = TextDirection.Content,
    )

    val display = style(48, 64, FontWeight.Medium)
    val mainHeading = style(32, 48, FontWeight.SemiBold)
    val screenTitle = style(26, 40, FontWeight.SemiBold)
    val sectionTitle = style(20, 32, FontWeight.Medium)
    val buttonLabel = style(16, 26, FontWeight.SemiBold)
    val body = style(15, 26, FontWeight.Normal)
    val secondaryBody = style(13, 24, FontWeight.Normal)
    val technicalLabel = style(12, 22, FontWeight.Medium).copy(fontFamily = mono)
    val terminal = body.copy(fontFamily = mono)
    val log = secondaryBody.copy(fontFamily = mono)

    // Override every Material role so no component falls back to the starter type scale.
    val material = Typography(
        displayLarge = display, displayMedium = display, displaySmall = display,
        headlineLarge = mainHeading, headlineMedium = mainHeading, headlineSmall = screenTitle,
        titleLarge = screenTitle, titleMedium = sectionTitle, titleSmall = sectionTitle,
        bodyLarge = body, bodyMedium = body, bodySmall = secondaryBody,
        labelLarge = buttonLabel, labelMedium = buttonLabel, labelSmall = technicalLabel,
    )
}

/**
 * Use for user/device text, translations and mixed-language logs. Compose FontFamily does
 * not provide per-script fallback between bundled families. Arabic spans select IBM Plex
 * without replacing Latin Space Grotesk (or the surrounding technical monospace style).
 * Weight is inherited, so all three UI weights work on every supported API, including 26.
 * Keep bidi ordering/shaping with Android; never reverse strings or force a text direction.
 */
fun kokText(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    var start = -1
    var index = 0
    while (index < text.length) {
        val codePoint = Character.codePointAt(text, index)
        val type = Character.getType(codePoint)
        val arabic = Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.ARABIC ||
            codePoint in 0x0600..0x06FF // Includes common-script tatweel and Arabic punctuation.
        val mark = type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt()
        // Include inherited combining marks and join controls in an Arabic shaping run.
        val inRun = arabic || (start >= 0 && (mark || codePoint == 0x200C || codePoint == 0x200D))
        if (inRun && start < 0) start = index
        if (!inRun && start >= 0) {
            addStyle(SpanStyle(fontFamily = KokTypography.arabic), start, index)
            start = -1
        }
        index += Character.charCount(codePoint)
    }
    if (start >= 0) addStyle(SpanStyle(fontFamily = KokTypography.arabic), start, text.length)
}
