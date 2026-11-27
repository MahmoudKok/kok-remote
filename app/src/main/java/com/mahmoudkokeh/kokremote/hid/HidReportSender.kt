// Adapted from Linkpad HidReportSender / HidDescriptors.
// Copyright (c) 2026 Devdas Kumar. MIT License; see assets/LINKPAD_LICENSE.txt.
package com.mahmoudkokeh.kokremote.hid

import android.os.SystemClock
import kotlin.math.roundToInt

private const val RelativeLimit = 127
private const val MotionBacklogReports = 4
private const val MotionMaxAgeMs = 96L

data class LabKey(val label: String, val code: HidKeyCode)

val LAB_KEYS = listOf(
    LabKey("Left Arrow", HidKeyCode.LEFT_ARROW), LabKey("Right Arrow", HidKeyCode.RIGHT_ARROW),
    LabKey("Up Arrow", HidKeyCode.UP_ARROW), LabKey("Down Arrow", HidKeyCode.DOWN_ARROW),
    LabKey("F5", HidKeyCode.F5), LabKey("Escape", HidKeyCode.ESCAPE),
    LabKey("Enter", HidKeyCode.ENTER), LabKey("Space", HidKeyCode.SPACE),
    LabKey("Backspace", HidKeyCode.BACKSPACE), LabKey("Tab", HidKeyCode.TAB)
)

/** Encoding and report submission run on the controller's single Bluetooth worker. */
class HidReportSender(private val log: LabLog, private val submit: (Byte, ByteArray, Boolean) -> Boolean) {
    private data class Stroke(
        val key: HidKeyCode, val modifiers: Int, val owner: KeyboardInput? = null, val bulk: Boolean = false,
    )
    private class TextSubmission(val owner: KeyboardInput, val strokes: List<KeyboardStroke>) {
        var next = 0
    }
    private val keys = ArrayDeque<Stroke>()
    private var activeKey: Stroke? = null
    private var nextKeyTime = 0L
    private var textSubmission: TextSubmission? = null
    private var buttons = 0
    private var clickReleaseTime = 0L
    private var clickMask = 0
    private var computerOwnsButtons = false
    private val clicks = ArrayDeque<Int>()
    private var mouseDirty = false
    private var x = 0.0
    private var y = 0.0
    private var wheel = 0
    private val motionLock = Any()
    private var pendingX = 0.0
    private var pendingY = 0.0
    private val computerLock = Any()
    private var computerSession = 0L
    private var computerMotion = MouseMotion()
    private var computerEdges = 0
    @Volatile private var computerMotionEpoch = 0L
    var keyboardReport = ByteArray(8)
        private set
    var mouseReport = ByteArray(5)
        private set

    fun queueMove(dx: Float, dy: Float) = synchronized(motionLock) {
        // A finite backlog avoids a cursor continuing to move long after a fast swipe.
        pendingX = (pendingX + dx).coerceIn(-4096.0, 4096.0)
        pendingY = (pendingY + dy).coerceIn(-4096.0, 4096.0)
    }

    // Only staging is shared with the UI thread. Encoding and submission stay on the worker.
    private class MouseMotion {
        var x = 0f
        var y = 0f
        var wheel = 0f
        var pan = 0f
        var updatedAt = 0L

        fun add(dx: Float, dy: Float, vertical: Float, horizontal: Float) {
            val now = SystemClock.uptimeMillis()
            if (now - updatedAt > MotionMaxAgeMs) {
                x %= 1f; y %= 1f; wheel %= 1f; pan %= 1f
            }
            // Bound stale travel to four reports per axis, independent of event frequency.
            val limit = (MotionBacklogReports * RelativeLimit).toFloat()
            x = (x + dx).coerceIn(-limit, limit)
            y = (y + dy).coerceIn(-limit, limit)
            wheel = (wheel + vertical).coerceIn(-limit, limit)
            pan = (pan + horizontal).coerceIn(-limit, limit)
            updatedAt = now
        }

        fun take(): Int {
            if (SystemClock.uptimeMillis() - updatedAt > MotionMaxAgeMs) return 0
            val dx = x.toInt().coerceIn(-RelativeLimit, RelativeLimit)
            val dy = y.toInt().coerceIn(-RelativeLimit, RelativeLimit)
            val v = wheel.toInt().coerceIn(-RelativeLimit, RelativeLimit)
            val h = pan.toInt().coerceIn(-RelativeLimit, RelativeLimit)
            x -= dx; y -= dy; wheel -= v; pan -= h
            return (dx and 255) or ((dy and 255) shl 8) or ((v and 255) shl 16) or (h shl 24)
        }
    }

    fun setComputerSession(session: Long) {
        synchronized(computerLock) {
            computerSession = session
            computerMotion = MouseMotion()
            computerEdges = 0
            computerMotionEpoch++
        }
    }

    fun discardComputerMotion(session: Long) {
        synchronized(computerLock) {
            if (session == 0L || session != computerSession) return
            computerMotion = MouseMotion()
            // Button edges still run, but their sealed motion batches are no longer current.
            computerMotionEpoch++
        }
    }

    fun queueComputerMotion(session: Long, dx: Float, dy: Float, wheel: Float, pan: Float) {
        synchronized(computerLock) {
            if (session != 0L && session == computerSession) computerMotion.add(dx, dy, wheel, pan)
        }
    }

    fun stageComputerEdge(
        session: Long,
        discardMotion: Boolean,
        schedule: (() -> Unit) -> Unit,
        ready: () -> Boolean,
        action: () -> Unit,
    ) {
        synchronized(computerLock) {
            if (session == 0L || session != computerSession) return
            val before = computerMotion
            val motionEpoch = computerMotionEpoch
            computerMotion = MouseMotion()
            if (!discardMotion) {
                computerMotion.x = before.x % 1f
                computerMotion.y = before.y % 1f
                computerMotion.wheel = before.wheel % 1f
                computerMotion.pan = before.pan % 1f
                computerMotion.updatedAt = before.updatedAt
            }
            computerEdges++
            // Enqueue under the same lock to preserve producer order. The task runs off-thread.
            schedule {
                if (synchronized(computerLock) { session == computerSession }) {
                    try {
                        if (ready()) {
                            if (!discardMotion) {
                                for (index in 0 until MotionBacklogReports) {
                                    if (!ready() || computerMotionEpoch != motionEpoch) break
                                    val report = before.take()
                                    if (report == 0 || computerMotionEpoch != motionEpoch) break
                                    sendDeltas(report)
                                }
                            }
                            if (ready()) action()
                        }
                    } finally {
                        synchronized(computerLock) {
                            if (session == computerSession) computerEdges--
                        }
                    }
                }
            }
        }
    }

    fun key(key: HidKeyCode, modifier: Int = 0) {
        if (keys.size >= 128) {
            log.write("Keyboard", "Command queue full; command ignored", LogLevel.WARNING)
            return
        }
        keys.addLast(Stroke(key, modifier))
    }

    internal fun computerKeys(owner: KeyboardInput, strokes: List<KeyboardStroke>, bulk: Boolean) {
        if (bulk) {
            if (textSubmission == null) textSubmission = TextSubmission(owner, strokes)
            else owner.finishSubmission(KeyboardSubmission.Failed)
        } else {
            strokes.forEach { keys.addLast(Stroke(it.key, it.modifiers, owner)) }
        }
    }

    internal fun cancelKeyboard(owner: KeyboardInput, result: KeyboardSubmission, release: Boolean) {
        keys.removeAll { stroke ->
            if (stroke.owner !== owner) false else {
                owner.completeKeys(1)
                true
            }
        }
        val active = activeKey
        if (active != null && active.owner === owner) {
            activeKey = null
            keyboardReport = ByteArray(8)
            if (!active.bulk) owner.completeKeys(1)
            if (release) submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, false)
        }
        if (textSubmission?.owner === owner) {
            textSubmission = null
            owner.finishSubmission(result)
        }
    }

    internal fun cancelUnfocusedKeyboard(connection: Long, ready: (KeyboardInput) -> Boolean) {
        val owners = keys.mapNotNull { it.owner }.toMutableSet()
        activeKey?.owner?.let(owners::add)
        textSubmission?.owner?.let(owners::add)
        owners.filterNot(ready).forEach {
            cancelKeyboard(it, KeyboardSubmission.Cancelled, release = it.connection == connection)
        }
    }

    private fun nextStroke(): Stroke? {
        if (keys.isNotEmpty()) return keys.removeFirst()
        val batch = textSubmission ?: return null
        val stroke = batch.strokes[batch.next++]
        return Stroke(stroke.key, stroke.modifiers, batch.owner, bulk = true)
    }

    fun text(text: String) {
        log.write("Keyboard", "Queue test text: $text")
        text.forEach { c ->
            HidKeyCode.fromChar(c)?.let { (code, modifier) -> key(code, modifier) }
                ?: log.write("Keyboard", "Unsupported character U+${c.code.toString(16)}", LogLevel.WARNING)
        }
    }

    fun scroll(delta: Int) {
        log.write("Mouse", "Vertical scroll command: $delta")
        wheel = (wheel + delta).coerceIn(-127, 127)
        mouseDirty = true
    }

    fun click(mask: Int) {
        if (buttons != 0 && clickMask == 0) {
            log.write("Mouse", "Click ignored while dragging", LogLevel.WARNING)
            return
        }
        if (clickMask != 0) {
            if (clicks.size < 8) clicks.addLast(mask)
            else log.write("Mouse", "Click queue full; click ignored", LogLevel.WARNING)
            return
        }
        computerOwnsButtons = false
        startClick(mask)
    }

    private fun startClick(mask: Int) {
        clickMask = mask and 0x1F
        clickReleaseTime = SystemClock.uptimeMillis() + 50
        log.write("Mouse", "Click down mask=$clickMask")
        sendMouse(0, 0, 0, false)
    }

    fun computerTap(button: MouseButtonMask) {
        if (buttons and button.mask != 0) return
        computerOwnsButtons = true
        endTapBeforeMotion()
        startClick(button.mask)
    }

    fun endTapBeforeMotion() {
        if (clickMask != 0) finishClick()
    }

    fun drag(down: Boolean) {
        computerOwnsButtons = false
        clicks.clear()
        clickMask = 0
        clickReleaseTime = 0
        buttons = if (down) MouseButtonMask.LEFT.mask else 0
        log.write("Mouse", if (down) "Drag LEFT_DOWN" else "Drag LEFT_UP")
        sendMouse(0, 0, 0, false)
    }

    fun setMouseButtons(mask: Int) {
        val next = mask and 0x1F
        if (next == buttons) return
        computerOwnsButtons = true
        if (clickMask and next != 0) {
            // A held drag can begin during the first tap's pulse. Preserve both edges.
            finishClick()
        }
        buttons = next
        sendMouse(0, 0, 0, false)
    }

    fun cancelComputerMouse() {
        if (!computerOwnsButtons) return
        computerOwnsButtons = false
        clicks.clear()
        if (buttons == 0 && clickMask == 0) return
        buttons = 0
        clickMask = 0
        clickReleaseTime = 0
        sendMouse(0, 0, 0, false)
    }

    private fun finishClick() {
        log.write("Mouse", "Click up mask=$clickMask")
        clickMask = 0
        sendMouse(0, 0, 0, false)
        clickReleaseTime = SystemClock.uptimeMillis() + 60
    }

    /** Called at ~125Hz; HID IPC and encoding never occur on the main thread. */
    internal fun tick(keyboardReady: (KeyboardInput) -> Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now >= nextKeyTime) {
            val held = activeKey
            if (held != null) {
                keyboardReport = ByteArray(8)
                val accepted = submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, held.owner != null)
                activeKey = null
                nextKeyTime = now + 30
                val batch = textSubmission
                val owner = held.owner
                if (owner == null) {
                    log.write("Keyboard", "${held.key.name}_UP; release report attempted")
                } else if (!held.bulk) {
                    owner.completeKeys(1)
                } else if (batch != null && (!accepted || batch.next == batch.strokes.size)) {
                    textSubmission = null
                    owner.finishSubmission(when {
                        !accepted -> KeyboardSubmission.Failed
                        owner.cancelRequested || !keyboardReady(owner) -> KeyboardSubmission.Cancelled
                        else -> KeyboardSubmission.Submitted
                    })
                }
            } else {
                val stroke = nextStroke()
                if (stroke != null) {
                    val owner = stroke.owner
                    if (owner != null && (!keyboardReady(owner) || stroke.bulk && owner.cancelRequested)) {
                        if (!stroke.bulk) owner.completeKeys(1)
                        cancelKeyboard(owner, KeyboardSubmission.Cancelled, release = false)
                    } else {
                        keyboardReport = ByteArray(8).also {
                            it[0] = stroke.modifiers.toByte()
                            it[2] = stroke.key.code
                        }
                        activeKey = stroke
                        nextKeyTime = now + 30
                        if (owner == null) log.write("Keyboard", "${stroke.key.name}_DOWN modifiers=${stroke.modifiers}")
                        submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, owner != null)
                    }
                }
            }
        }
        if (clickMask != 0 && now >= clickReleaseTime) {
            finishClick()
        } else if (clickMask == 0 && clicks.isNotEmpty() && now >= clickReleaseTime) {
            click(clicks.removeFirst())
        }
        synchronized(motionLock) {
            x += pendingX; y += pendingY
            pendingX = 0.0; pendingY = 0.0
        }
        val dx = x.roundToInt().coerceIn(-127, 127)
        val dy = y.roundToInt().coerceIn(-127, 127)
        if (dx != 0 || dy != 0 || wheel != 0 || mouseDirty) {
            x -= dx; y -= dy
            val scroll = wheel
            wheel = 0
            mouseDirty = false
            sendMouse(dx, dy, scroll, true)
        }
        val motionEpoch = computerMotionEpoch
        val report = synchronized(computerLock) {
            if (computerEdges == 0 && motionEpoch == computerMotionEpoch) computerMotion.take() else 0
        }
        if (report != 0 && motionEpoch == computerMotionEpoch) sendDeltas(report)
    }

    private fun sendDeltas(report: Int) = sendMouse(
        report.toByte().toInt(), (report shr 8).toByte().toInt(),
        (report shr 16).toByte().toInt(), true, (report shr 24).toByte().toInt(),
    )

    private fun sendMouse(dx: Int, dy: Int, scroll: Int, quiet: Boolean, pan: Int = 0) {
        mouseReport = byteArrayOf((buttons or clickMask).toByte(), dx.coerceIn(-RelativeLimit, RelativeLimit).toByte(),
            dy.coerceIn(-RelativeLimit, RelativeLimit).toByte(), scroll.coerceIn(-RelativeLimit, RelativeLimit).toByte(),
            pan.coerceIn(-RelativeLimit, RelativeLimit).toByte())
        submit(HidDescriptors.REPORT_ID_MOUSE, mouseReport, quiet)
    }

    fun clear() {
        keys.forEach { it.owner?.completeKeys(1) }
        activeKey?.takeUnless { it.bulk }?.owner?.completeKeys(1)
        textSubmission?.owner?.finishSubmission(KeyboardSubmission.Failed)
        textSubmission = null
        keys.clear(); activeKey = null; nextKeyTime = 0
        computerOwnsButtons = false
        buttons = 0; clickMask = 0; clickReleaseTime = 0; clicks.clear()
        x = 0.0; y = 0.0; wheel = 0; mouseDirty = false
        synchronized(motionLock) { pendingX = 0.0; pendingY = 0.0 }
        keyboardReport = ByteArray(8); mouseReport = ByteArray(5)
    }

    /** Best effort; return value is logged by transport, never treated as host acknowledgement. */
    fun releaseAll() {
        clear()
        submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, false)
        submit(HidDescriptors.REPORT_ID_MOUSE, mouseReport, false)
    }
}
