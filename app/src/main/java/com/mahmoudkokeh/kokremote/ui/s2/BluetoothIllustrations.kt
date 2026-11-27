package com.mahmoudkokeh.kokremote.ui.s2

import android.animation.ValueAnimator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.ui.theme.KokTheme
import com.mahmoudkokeh.kokremote.ui.theme.KokTypography
import com.mahmoudkokeh.kokremote.ui.theme.kokText
import kotlin.math.sin

internal fun systemMotionEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

@Composable
private fun illustrationClock(active: Boolean, duration: Int): State<Float>? {
    if (!active || !systemMotionEnabled()) return null
    return rememberInfiniteTransition(label = "Bluetooth illustration").animateFloat(
        initialValue = 0f,
        targetValue = duration.toFloat(),
        animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)),
        label = "Illustration time"
    )
}

@Composable
internal fun DiscoveryIllustration(scanning: Boolean) {
    val clock = illustrationClock(scanning, 2400)
    val colors = KokTheme.colors
    val bluetooth = painterResource(R.drawable.ic_huge_bluetooth)
    val tint = remember(colors.brand) { ColorFilter.tint(colors.brand) }

    Canvas(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(320f / 180f)) {
        val viewportScale = size.width / 320f
        withTransform({ scale(viewportScale, viewportScale, Offset.Zero) }) {
            val center = Offset(154f, 90f)
            val time = clock?.value?.div(2400f) ?: 0f
            drawLine(colors.border, Offset(68f, 90f), Offset(231f, 90f), 1f)
            for (index in 0..1) {
                val phase = (time + index * .5f) % 1f
                val radius = if (clock == null) 29f + index * 9f else 25f + phase * 24f
                val opacity = if (clock == null) .13f else .25f * (1f - phase)
                drawCircle(colors.brand.copy(alpha = opacity), radius, center, style = Stroke(1f))
            }
            if (clock != null) {
                val opacity = sin(time * Math.PI).toFloat() * .8f
                drawCircle(colors.brand.copy(alpha = opacity), 2.5f, Offset(73f + time * 56f, 90f))
                drawCircle(colors.brand.copy(alpha = opacity), 2.5f, Offset(180f + time * 46f, 90f))
            }

            panel(colors.elevatedSurface, 24f, 51f, 45f, 78f, 8f)
            panel(colors.border, 24f, 51f, 45f, 78f, 8f, outline = true)
            panel(colors.background, 28f, 56f, 37f, 68f, 5f)
            panel(colors.border, 40f, 61f, 13f, 2f, 1f)
            panel(colors.brand.copy(alpha = .65f), 39f, 113f, 15f, 2f, 1f)

            panel(colors.elevatedSurface, 230f, 61f, 76f, 55f, 6f)
            panel(colors.border, 230f, 61f, 76f, 55f, 6f, outline = true)
            panel(colors.background, 235f, 66f, 66f, 45f, 3f)
            panel(colors.elevatedSurface, 223f, 115f, 90f, 6f, 3f)
            panel(colors.brand.copy(alpha = .65f), 261f, 115f, 14f, 2f, 1f)

            drawCircle(colors.accentSurface, 23f, center)
            drawCircle(colors.brand.copy(alpha = .45f), 23f, center, style = Stroke(1f))
            translate(center.x - 13f, center.y - 13f) {
                with(bluetooth) { draw(Size(26f, 26f), colorFilter = tint) }
            }
        }
    }
}

@Composable
internal fun PairingIllustration() {
    val clock = illustrationClock(active = true, duration = 5000)
    val colors = KokTheme.colors
    val measurer = rememberTextMeasurer()
    val direction = LocalLayoutDirection.current
    val baseStyle = KokTypography.body
    val windowTitle = kokText(stringResource(R.string.s31_dialog_title))
    val heading = kokText(stringResource(R.string.s31_dialog_heading))
    val detail = kokText(stringResource(R.string.s31_dialog_pin))
    val yes = kokText(stringResource(R.string.s31_dialog_yes))
    val cancel = kokText(stringResource(R.string.s3_cancel))
    val labels = remember(measurer, direction, baseStyle, windowTitle, heading, detail, yes, cancel) {
        fun label(text: AnnotatedString, size: Int, weight: FontWeight = FontWeight.Normal): TextLayoutResult =
            measurer.measure(
                text,
                TextStyle(fontFamily = baseStyle.fontFamily, fontSize = size.sp, fontWeight = weight),
                layoutDirection = direction,
                density = Density(1f)
            )

        PairingLabels(label(windowTitle, 9), label(heading, 15, FontWeight.SemiBold),
            label(detail, 9), label(yes, 10, FontWeight.SemiBold), label(cancel, 10))
    }
    val rtl = direction == LayoutDirection.Rtl
    val cursor = remember {
        Path().apply {
            moveTo(0f, 0f)
            lineTo(5f, 20f)
            lineTo(9f, 14f)
            lineTo(14f, 20f)
            lineTo(17f, 17f)
            lineTo(12f, 11f)
            lineTo(19f, 10f)
            close()
        }
    }

    Canvas(Modifier.widthIn(max = 328.dp).fillMaxWidth().aspectRatio(328f / 232f)) {
        val time = clock?.value ?: 3400f
        val laptopIn = ramp(time, 0f, 600f)
        val reset = ramp(time, 4200f, 5000f)
        val laptopAlpha = laptopIn * (1f - reset)
        val dialogAlpha = ramp(time, 600f, 1200f) * (1f - reset)
        val dialogScale = .94f + .06f * ramp(time, 600f, 1200f) - .04f * reset
        val cursorMove = ramp(time, 1200f, 2200f)
        val cursorAlpha = ramp(time, 1200f, 1450f) * (1f - reset)
        val highlight = ramp(time, 2200f, 2800f) * (1f - reset)
        val pulse = if (clock == null) 0f else sin(ramp(time, 2800f, 4200f) * Math.PI).toFloat()
        val viewportScale = size.width / 328f
        val yesX = if (rtl) 100f else 174f
        val cancelX = if (rtl) 174f else 100f
        val startX = if (rtl) 245f else 61f
        val endX = yesX + 39f
        withTransform({ scale(viewportScale, viewportScale, Offset.Zero) }) {
            val y = 9f * (1f - laptopIn)
            translate(0f, y) {
                panel(colors.elevatedSurface.copy(alpha = laptopAlpha), 22f, 17f, 284f, 182f, 12f)
                panel(colors.border.copy(alpha = laptopAlpha), 22f, 17f, 284f, 182f, 12f, outline = true)
                panel(colors.background.copy(alpha = laptopAlpha), 31f, 27f, 266f, 158f, 7f)
                panel(colors.border.copy(alpha = laptopAlpha), 6f, 197f, 316f, 13f, 6f)
                panel(colors.secondaryText.copy(alpha = .45f * laptopAlpha), 142f, 197f, 44f, 3f, 1.5f)
            }
            if (dialogAlpha > 0f) {
                withTransform({ scale(dialogScale, dialogScale, Offset(164f, 106f)) }) {
                    panel(colors.card.copy(alpha = dialogAlpha), 70f, 39f, 188f, 134f, 8f)
                    panel(colors.border.copy(alpha = dialogAlpha), 70f, 39f, 188f, 134f, 8f, outline = true)
                    drawLine(colors.border.copy(alpha = dialogAlpha), Offset(71f, 62f), Offset(257f, 62f), 1f)
                    val text = colors.primaryText.copy(alpha = dialogAlpha)
                    val muted = colors.secondaryText.copy(alpha = dialogAlpha)
                    fun startX(label: TextLayoutResult) = if (rtl) 245f - label.size.width else 83f
                    drawText(labels.windowTitle, muted, Offset(startX(labels.windowTitle), 45f))
                    drawText(labels.heading, text, Offset(startX(labels.heading), 70f))
                    drawText(labels.detail, muted, Offset(startX(labels.detail), 94f))
                    for (index in 0..5) {
                        val x = if (rtl) 243f - index * 8f else 85f + index * 8f
                        drawCircle(muted, 2f, Offset(x, 119f))
                    }
                    panel(colors.elevatedSurface.copy(alpha = dialogAlpha), cancelX, 136f, 62f, 24f, 5f)
                    panel(colors.accentSurface.copy(alpha = dialogAlpha), yesX, 136f, 62f, 24f, 5f)
                    if (highlight > 0f) {
                        panel(colors.brand.copy(alpha = highlight * (.65f + .25f * pulse)),
                            yesX, 136f, 62f, 24f, 5f, outline = true)
                    }
                    drawText(labels.cancel, text, Offset(cancelX + (62f - labels.cancel.size.width) / 2, 141f))
                    drawText(labels.yes, text, Offset(yesX + (62f - labels.yes.size.width) / 2, 141f))
                }
            }
            if (cursorAlpha > 0f) {
                translate(startX + (endX - startX) * cursorMove, 182f - 28f * cursorMove) {
                    drawPath(cursor, colors.primaryText.copy(alpha = cursorAlpha))
                    drawPath(cursor, colors.background.copy(alpha = cursorAlpha), style = Stroke(1.3f))
                }
            }
        }
    }
}

private data class PairingLabels(
    val windowTitle: TextLayoutResult,
    val heading: TextLayoutResult,
    val detail: TextLayoutResult,
    val yes: TextLayoutResult,
    val cancel: TextLayoutResult,
)

private fun ramp(time: Float, start: Float, end: Float): Float =
    FastOutSlowInEasing.transform(((time - start) / (end - start)).coerceIn(0f, 1f))

private fun DrawScope.panel(color: Color, x: Float, y: Float, width: Float, height: Float,
    radius: Float, outline: Boolean = false) {
    drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius),
        style = if (outline) Stroke(1f) else Fill)
}
