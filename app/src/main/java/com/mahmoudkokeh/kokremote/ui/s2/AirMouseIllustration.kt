package com.mahmoudkokeh.kokremote.ui.s2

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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.ui.theme.KokTheme
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun AirMouseIllustration(tracking: AirMouseTrackingState, liveMotion: State<Offset>, demonstrate: Boolean) {
    val colors = KokTheme.colors
    val cursor = painterResource(R.drawable.ic_huge_cursor01)
    val cursorTint = remember(colors.accent) { ColorFilter.tint(colors.accent) }
    val motionEnabled = systemMotionEnabled()
    val phase = if (motionEnabled && demonstrate && tracking == AirMouseTrackingState.Paused) {
        rememberInfiniteTransition(label = "Air Mouse demonstration").animateFloat(
            initialValue = 0f, targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 3_600, easing = LinearEasing)),
            label = "Phone rotation",
        )
    } else null
    val active = tracking == AirMouseTrackingState.Tracking
    Canvas(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(320f / 250f)) {
        val viewportScale = size.width / 320f
        withTransform({ scale(viewportScale, viewportScale, Offset.Zero) }) {
            val center = Offset(160f, 125f)
            val motion = when {
                !motionEnabled -> Offset.Zero
                active -> liveMotion.value
                phase != null -> {
                    val angle = phase.value
                    Offset(sin(angle) * .72f, sin(angle * 2f) * .28f)
                }
                else -> Offset.Zero
            }
            drawCircle(colors.border.copy(alpha = .85f), 56f, center, style = Stroke(1f))
            drawCircle(colors.border.copy(alpha = .65f), 80f, center, style = Stroke(1f))
            drawCircle(colors.border.copy(alpha = .45f), 103f, center, style = Stroke(1f))
            val arrowColor = colors.secondaryText.copy(alpha = .58f)
            motionArrow(center, Offset(1f, 0f), 99f, arrowColor)
            motionArrow(center, Offset(-1f, 0f), 99f, arrowColor)
            motionArrow(center, Offset(0f, 1f), 96f, arrowColor)
            motionArrow(center, Offset(0f, -1f), 96f, arrowColor)
            drawCircle(colors.accent.copy(alpha = .22f + abs(motion.x) * .48f), 2.5f,
                center + Offset(78f + motion.x * 12f, 0f))
            drawCircle(colors.accent.copy(alpha = .22f + abs(motion.y) * .48f), 2.5f,
                center + Offset(-78f, motion.y * 12f))

            val phone = center + Offset(motion.x * 9f, motion.y * 7f)
            rotate(motion.x * 13f, pivot = phone) {
                val topLeft = phone - Offset(37f, 70f)
                val phoneSize = Size(74f, 140f)
                drawRoundRect(colors.elevatedSurface, topLeft, phoneSize, CornerRadius(15f))
                drawRoundRect(if (active) colors.accent.copy(alpha = .64f) else colors.secondaryText,
                    topLeft, phoneSize, CornerRadius(15f), style = Stroke(1.5f))
                drawRoundRect(colors.background, topLeft + Offset(5f, 5f), Size(64f, 130f), CornerRadius(11f))
                drawRoundRect(colors.border, phone + Offset(-10f, -62f), Size(20f, 3f), CornerRadius(1.5f))
                drawRoundRect(colors.border, phone + Offset(-12f, 58f), Size(24f, 2f), CornerRadius(1f))
                drawCircle(colors.accentSurface, 19f, phone)
                val pointer = phone + Offset(motion.x * 5f, motion.y * 5f)
                translate(pointer.x - 13f, pointer.y - 13f) {
                    with(cursor) { draw(Size(26f, 26f), colorFilter = cursorTint) }
                }
            }
        }
    }
}

private fun DrawScope.motionArrow(center: Offset, direction: Offset, radius: Float, color: Color) {
    val end = center + direction * radius
    val back = end - direction * 5f
    val perpendicular = Offset(-direction.y, direction.x) * 4f
    drawLine(color, end - direction * 12f, end, strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(color, back + perpendicular, end, strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(color, back - perpendicular, end, strokeWidth = 1.4f, cap = StrokeCap.Round)
}
