// Adapted from Linkpad HidReportSender / HidDescriptors.
// Copyright (c) 2026 Devdas Kumar. MIT License; see assets/LINKPAD_LICENSE.txt.
package com.mahmoudkokeh.kokremote.hid

import android.os.SystemClock
import kotlin.math.roundToInt

data class LabKey(val label: String, val code: HidKeyCode)

val LAB_KEYS = listOf(
    LabKey("Left Arrow", HidKeyCode.LEFT_ARROW), LabKey("Right Arrow", HidKeyCode.RIGHT_ARROW),
    LabKey("Up Arrow", HidKeyCode.UP_ARROW), LabKey("Down Arrow", HidKeyCode.DOWN_ARROW),
    LabKey("F5", HidKeyCode.F5), LabKey("Escape", HidKeyCode.ESCAPE),
    LabKey("Enter", HidKeyCode.ENTER), LabKey("Space", HidKeyCode.SPACE),
    LabKey("Backspace", HidKeyCode.BACKSPACE), LabKey("Tab", HidKeyCode.TAB)
)

/** All methods except queueMove run on the controller's single Bluetooth worker. */
class HidReportSender(private val log: LabLog, private val submit: (Byte, ByteArray, Boolean) -> Boolean) {
    private data class Stroke(val key: HidKeyCode, val modifiers: Int)
    private val keys = ArrayDeque<Stroke>()
    private var activeKey: Stroke? = null
    private var nextKeyTime = 0L
    private var buttons = 0
    private var clickReleaseTime = 0L
    private var clickMask = 0
    private val clicks = ArrayDeque<Int>()
    private var mouseDirty = false
    private var x = 0.0
    private var y = 0.0
    private var wheel = 0
    private val motionLock = Any()
    private var pendingX = 0.0
    private var pendingY = 0.0
    private var lastMouseReport = 0L
    var keyboardReport = ByteArray(8)
        private set
    var mouseReport = ByteArray(5)
        private set

    fun queueMove(dx: Float, dy: Float) = synchronized(motionLock) {
        // A finite backlog avoids a cursor continuing to move long after a fast swipe.
        pendingX = (pendingX + dx).coerceIn(-4096.0, 4096.0)
        pendingY = (pendingY + dy).coerceIn(-4096.0, 4096.0)
    }

    fun key(key: HidKeyCode, modifier: Int = 0) {
        if (keys.size >= 128) {
            log.write("Keyboard", "Command queue full; command ignored", LogLevel.WARNING)
            return
        }
        keys.addLast(Stroke(key, modifier))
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
        buttons = mask and 0x1F
        clickMask = buttons
        clickReleaseTime = SystemClock.uptimeMillis() + 50
        log.write("Mouse", "Click down mask=$buttons")
        sendMouse(0, 0, 0, false)
    }

    fun drag(down: Boolean) {
        clicks.clear()
        clickMask = 0
        clickReleaseTime = 0
        buttons = if (down) MouseButtonMask.LEFT.mask else 0
        log.write("Mouse", if (down) "Drag LEFT_DOWN" else "Drag LEFT_UP")
        sendMouse(0, 0, 0, false)
    }

    /** Called at ~125Hz; HID IPC and encoding never occur on the main thread. */
    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now >= nextKeyTime) {
            val held = activeKey
            if (held != null) {
                keyboardReport = ByteArray(8)
                submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, false)
                log.write("Keyboard", "${held.key.name}_UP; release report attempted")
                activeKey = null
                nextKeyTime = now + 30
            } else if (keys.isNotEmpty()) {
                val stroke = keys.removeFirst()
                keyboardReport = ByteArray(8).also {
                    it[0] = stroke.modifiers.toByte()
                    it[2] = stroke.key.code
                }
                activeKey = stroke // Set before submission, so failure cleanup can release it.
                nextKeyTime = now + 30
                log.write("Keyboard", "${stroke.key.name}_DOWN modifiers=${stroke.modifiers}")
                submit(HidDescriptors.REPORT_ID_KEYBOARD, keyboardReport, false)
            }
        }
        if (clickMask != 0 && now >= clickReleaseTime) {
            log.write("Mouse", "Click up mask=$clickMask")
            buttons = buttons and clickMask.inv()
            clickMask = 0
            sendMouse(0, 0, 0, false)
            clickReleaseTime = now + 60
        } else if (clickMask == 0 && clicks.isNotEmpty() && now >= clickReleaseTime) {
            click(clicks.removeFirst())
        }
        synchronized(motionLock) {
            x += pendingX; y += pendingY
            pendingX = 0.0; pendingY = 0.0
        }
        val dx = x.roundToInt().coerceIn(-127, 127)
        val dy = y.roundToInt().coerceIn(-127, 127)
        if (dx != 0 || dy != 0 || wheel != 0 || mouseDirty || now - lastMouseReport >= 200) {
            x -= dx; y -= dy
            val scroll = wheel
            wheel = 0
            mouseDirty = false
            sendMouse(dx, dy, scroll, true)
        }
    }

    private fun sendMouse(dx: Int, dy: Int, scroll: Int, quiet: Boolean) {
        mouseReport = byteArrayOf((buttons and 0x1F).toByte(), dx.coerceIn(-127, 127).toByte(),
            dy.coerceIn(-127, 127).toByte(), scroll.coerceIn(-127, 127).toByte(), 0)
        submit(HidDescriptors.REPORT_ID_MOUSE, mouseReport, quiet)
        lastMouseReport = SystemClock.uptimeMillis()
    }

    fun clear() {
        keys.clear(); activeKey = null; nextKeyTime = 0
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
