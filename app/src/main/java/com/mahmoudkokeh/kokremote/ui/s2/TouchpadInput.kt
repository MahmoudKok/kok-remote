package com.mahmoudkokeh.kokremote.ui.s2

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import com.mahmoudkokeh.kokremote.input.RemoteInput
import com.mahmoudkokeh.kokremote.hid.MouseButtonMask
import kotlin.math.sqrt

internal class ComputerMouseInput(
    private val controller: RemoteInput,
    private val session: Long,
) {
    private var physicalButtons = 0
    private var tapDrag = false
    private var disposed = false
    val physicalLeft get() = physicalButtons and MouseButtonMask.LEFT.mask != 0
    val directDoubleClick get() = controller.directDoubleClick

    fun button(button: MouseButtonMask, down: Boolean, cancelled: Boolean = false) {
        if (disposed) return
        physicalButtons = if (down) physicalButtons or button.mask else physicalButtons and button.mask.inv()
        sendButtons(discardMotion = cancelled)
    }

    fun drag(down: Boolean) {
        if (disposed || tapDrag == down) return
        tapDrag = down
        sendButtons()
    }

    private fun sendButtons(discardMotion: Boolean = false) {
        val dragMask = if (tapDrag) MouseButtonMask.LEFT.mask else 0
        controller.computerButtons(session, physicalButtons or dragMask, discardMotion)
    }

    fun click(button: MouseButtonMask) {
        if (!disposed) controller.computerClick(session, button)
    }

    fun doubleClick(button: MouseButtonMask) {
        if (!disposed) controller.computerDoubleClick(session, button)
    }

    fun beginMotion() {
        if (!disposed) controller.beginComputerMotion(session)
    }

    fun move(delta: Offset, settings: MousePreferences, pixelsPerDp: Float) {
        if (disposed) return
        val scale = settings.cursor / pixelsPerDp
        controller.computerMotion(session, delta.x * scale, delta.y * scale, 0f, 0f)
    }

    fun scroll(delta: Offset, settings: MousePreferences, pixelsPerDp: Float) {
        if (disposed) return
        // One wheel step per 16dp at 1×. HID wheel-up and pan-right have positive signs.
        val direction = if (settings.natural) -1f else 1f
        val scale = settings.scroll / (16f * pixelsPerDp) * direction
        controller.computerMotion(session, 0f, 0f, -delta.y * scale, delta.x * scale)
    }

    fun cancelTouchpad() {
        if (disposed) return
        tapDrag = false
        sendButtons(discardMotion = true)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        physicalButtons = 0
        tapDrag = false
        controller.cancelComputerMouse(session)
    }
}

private enum class Gesture { Tap, SecondTap, Move, Drag, PairTap, PairPending, Scroll, Suppressed }

private const val TapDuration = 250L
private const val SecondFingerWindow = 180L

internal suspend fun PointerInputScope.trackTouchpad(
    mouse: ComputerMouseInput,
    settings: () -> MousePreferences,
    interaction: (Boolean) -> Unit,
    feedback: () -> Unit,
) {
    val slop = viewConfiguration.touchSlop
    val slopSquared = slop * slop
    val pixelsPerDp = density
    val doubleTapSlop = 32f * pixelsPerDp
    val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
    var lastTapAt = Long.MIN_VALUE
    var lastTapPosition = Offset.Zero

    awaitEachGesture {
        val first = awaitFirstDown()
        val tapEnabled = settings().tapToClick
        val secondTap = tapEnabled && lastTapAt != Long.MIN_VALUE &&
            first.uptimeMillis - lastTapAt <= doubleTapTimeout &&
            (first.position - lastTapPosition).getDistanceSquared() <= doubleTapSlop * doubleTapSlop
        lastTapAt = Long.MIN_VALUE
        var gesture = when {
            mouse.physicalLeft -> Gesture.Move
            secondTap -> Gesture.SecondTap
            else -> Gesture.Tap
        }
        var secondId: PointerId? = null
        var primaryTravel = Offset.Zero
        var secondaryTravel = Offset.Zero
        var pairTravel = Offset.Zero
        var pairLifted = false
        var cursorStarted = false
        var physicalLeftSeen = mouse.physicalLeft
        var completed = false
        var initialEvent = true
        interaction(true)
        try {
            while (true) {
                val event = if (initialEvent) currentEvent else awaitPointerEvent()
                val changes = event.changes
                var primary: PointerInputChange? = null
                var secondary: PointerInputChange? = null
                var newcomer: PointerInputChange? = null
                var pressedCount = 0
                var cancelled = false
                for (index in changes.indices) {
                    val change = changes[index]
                    if (change.isConsumed) cancelled = true
                    if (change.pressed) pressedCount++
                    when (change.id) {
                        first.id -> primary = change
                        secondId -> secondary = change
                        else -> if (change.pressed && (initialEvent || !change.previousPressed)) newcomer = change
                    }
                }
                if (cancelled) break
                initialEvent = false
                physicalLeftSeen = physicalLeftSeen || mouse.physicalLeft
                val current = settings()
                val primaryDelta = primary?.relativeDelta() ?: Offset.Zero
                primaryTravel += primaryDelta

                if (pressedCount > 2 || (secondId != null && newcomer != null)) {
                    if (gesture == Gesture.Drag) mouse.drag(false)
                    gesture = Gesture.Suppressed
                } else if (secondId == null && newcomer != null && gesture != Gesture.Suppressed) {
                    if (primary?.pressed == true && gesture != Gesture.Drag) {
                        secondId = newcomer.id
                        gesture = if (!physicalLeftSeen && gesture == Gesture.Tap &&
                            newcomer.uptimeMillis - first.uptimeMillis <= SecondFingerWindow &&
                            primaryTravel.getDistanceSquared() <= slopSquared
                        ) Gesture.PairTap else Gesture.PairPending
                        primaryTravel = Offset.Zero
                        // Establish a new centroid using the same two IDs on the next event.
                    } else if (gesture != Gesture.Drag) {
                        gesture = Gesture.Suppressed
                    } else if (primary?.pressed == false) {
                        mouse.drag(false)
                        gesture = Gesture.Suppressed
                    }
                } else when (gesture) {
                    Gesture.Tap, Gesture.SecondTap, Gesture.Move, Gesture.Drag -> if (primary != null) {
                        if (gesture == Gesture.Tap || gesture == Gesture.SecondTap) {
                            if (mouse.physicalLeft || primaryTravel.getDistanceSquared() > slopSquared) {
                                val drag = gesture == Gesture.SecondTap && current.tapToClick && !physicalLeftSeen
                                gesture = if (drag) Gesture.Drag else Gesture.Move
                                if (drag) {
                                    mouse.drag(true)
                                    feedback()
                                } else {
                                    mouse.beginMotion()
                                }
                                cursorStarted = true
                                val movement = if (mouse.physicalLeft) primaryDelta else primaryTravel.beyond(slop)
                                if (movement != Offset.Zero) mouse.move(movement, current, pixelsPerDp)
                            } else if (!primary.pressed && !physicalLeftSeen && tapEnabled && current.tapToClick &&
                                primary.uptimeMillis - first.uptimeMillis <= TapDuration
                            ) {
                                mouse.click(MouseButtonMask.LEFT)
                                feedback()
                                if (gesture == Gesture.Tap) {
                                    lastTapAt = primary.uptimeMillis
                                    lastTapPosition = primary.position
                                }
                            }
                        } else if (primaryDelta != Offset.Zero) {
                            if (!cursorStarted) {
                                mouse.beginMotion()
                                cursorStarted = true
                            }
                            mouse.move(primaryDelta, current, pixelsPerDp)
                        }
                        if (!primary.pressed && gesture == Gesture.Drag) {
                            mouse.drag(false)
                            gesture = Gesture.Suppressed
                        }
                    }
                    Gesture.PairTap, Gesture.PairPending, Gesture.Scroll -> {
                        val secondaryDelta = secondary?.relativeDelta() ?: Offset.Zero
                        secondaryTravel += secondaryDelta
                        val primaryMoved = primaryTravel.getDistanceSquared() > slopSquared
                        val secondaryMoved = secondaryTravel.getDistanceSquared() > slopSquared
                        if (gesture == Gesture.PairTap && (primaryMoved || secondaryMoved || physicalLeftSeen)) {
                            gesture = Gesture.PairPending
                        }
                        if (!pairLifted && primary?.previousPressed == true && secondary?.previousPressed == true) {
                            val delta = (primaryDelta + secondaryDelta) * 0.5f
                            if (gesture == Gesture.Scroll) {
                                if (delta != Offset.Zero) mouse.scroll(delta, current, pixelsPerDp)
                            } else {
                                pairTravel += delta
                                if (pairTravel.getDistanceSquared() > slopSquared) {
                                    gesture = Gesture.Scroll
                                    mouse.beginMotion()
                                    mouse.scroll(pairTravel.beyond(slop), current, pixelsPerDp)
                                }
                            }
                        }
                        if (primary?.pressed != true || secondary?.pressed != true) {
                            pairLifted = true
                            if (gesture != Gesture.PairTap) gesture = Gesture.Suppressed
                        }
                        if (gesture == Gesture.PairTap && pressedCount == 0 && tapEnabled && current.tapToClick &&
                            (primary?.uptimeMillis ?: secondary?.uptimeMillis ?: Long.MAX_VALUE) -
                            first.uptimeMillis <= TapDuration
                        ) {
                            mouse.click(MouseButtonMask.RIGHT)
                            feedback()
                        }
                    }
                    Gesture.Suppressed -> Unit
                }
                for (index in changes.indices) changes[index].consume()
                if (pressedCount == 0) {
                    completed = true
                    break
                }
            }
        } finally {
            if (!completed) {
                lastTapAt = Long.MIN_VALUE
                mouse.cancelTouchpad()
            }
            interaction(false)
        }
    }
}

private fun PointerInputChange.relativeDelta(): Offset =
    if (previousPressed) position - previousPosition else Offset.Zero

private fun Offset.beyond(slop: Float): Offset {
    val distance = sqrt(getDistanceSquared())
    return this * (1f - slop / distance)
}

internal suspend fun PointerInputScope.trackMouseButton(
    onPressed: (Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    awaitEachGesture {
        val first = awaitFirstDown()
        first.consume()
        onPressed(true)
        var completed = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                if (change.isConsumed) break
                change.consume()
                if (!change.pressed) {
                    completed = true
                    break
                }
            }
        } finally {
            if (completed) onPressed(false) else onCancel()
        }
    }
}
