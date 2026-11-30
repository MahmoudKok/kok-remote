package com.mahmoudkokeh.kokremote.lan

import com.mahmoudkokeh.kokremote.hid.HidKeyCode
import com.mahmoudkokeh.kokremote.hid.HidKeyCode.*
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import org.json.JSONObject

internal data class WindowsKey(val scan: Int, val extended: Boolean = false) {
    fun event(down: Boolean) = JSONObject().put("type", "key").put("scan", scan)
        .put("action", if (down) "down" else "up").put("extended", extended)
}

private val modifiers = listOf(
    WindowsKey(0x1d), WindowsKey(0x2a), WindowsKey(0x38), WindowsKey(0x5b, true),
    WindowsKey(0x1d, true), WindowsKey(0x36), WindowsKey(0x38, true), WindowsKey(0x5c, true),
)

private val scanCodes = buildMap {
    fun row(start: Int, vararg keys: HidKeyCode) {
        keys.forEachIndexed { index, key -> put(key, WindowsKey(start + index)) }
    }
    fun extended(scan: Int, key: HidKeyCode) { put(key, WindowsKey(scan, true)) }

    row(0x01, ESCAPE, NUM_1, NUM_2, NUM_3, NUM_4, NUM_5, NUM_6, NUM_7, NUM_8, NUM_9, NUM_0, MINUS, EQUAL, BACKSPACE)
    row(0x0f, TAB, Q, W, E, R, T, Y, U, I, O, P, LEFT_BRACKET, RIGHT_BRACKET, ENTER)
    row(0x1e, A, S, D, F, G, H, J, K, L, SEMICOLON, QUOTE, GRAVE)
    row(0x2b, BACKSLASH, Z, X, C, V, B, N, M, COMMA, PERIOD, SLASH)
    row(0x39, SPACE, CAPS_LOCK, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10)
    row(0x46, SCROLL_LOCK)
    row(0x57, F11, F12)
    extended(0x37, PRINT_SCREEN)
    extended(0x47, HOME)
    extended(0x48, UP_ARROW)
    extended(0x49, PAGE_UP)
    extended(0x4b, LEFT_ARROW)
    extended(0x4d, RIGHT_ARROW)
    extended(0x4f, END)
    extended(0x50, DOWN_ARROW)
    extended(0x51, PAGE_DOWN)
    extended(0x52, INSERT)
    extended(0x53, DELETE)
}

internal fun supportsWindowsKey(key: HidKeyCode) = key in scanCodes

internal fun windowsStroke(stroke: KeyboardStroke): List<JSONObject>? {
    val physical = scanCodes[stroke.key] ?: return null
    val chord = modifiers.filterIndexed { bit, _ -> stroke.modifiers and (1 shl bit) != 0 } + physical
    return chord.map { it.event(true) } + chord.asReversed().map { it.event(false) }
}

internal fun supportsLanText(text: String): Boolean = text.isNotEmpty() &&
    text.none { it < ' ' && it !in "\b\t\n\r\u001b" } && Charsets.UTF_8.newEncoder().canEncode(text)

internal fun unicodeEvents(text: String): List<List<JSONObject>>? {
    if (!supportsLanText(text)) return null
    val events = mutableListOf<List<JSONObject>>()
    val chunk = StringBuilder()
    var bytes = 0
    fun flush() {
        if (chunk.isEmpty()) return
        events.add(listOf(JSONObject().put("type", "text").put("text", chunk.toString())))
        chunk.clear()
        bytes = 0
    }
    var offset = 0
    while (offset < text.length) {
        val point = text.codePointAt(offset)
        offset += Character.charCount(point)
        val control = when (point) {
            8 -> BACKSPACE
            9 -> TAB
            10, 13 -> ENTER
            27 -> ESCAPE
            127 -> DELETE
            else -> null
        }
        if (control != null) {
            flush()
            if (point == 13 && text.getOrNull(offset) == '\n') offset++
            events.add(requireNotNull(windowsStroke(KeyboardStroke(control))))
        } else {
            val size = when {
                point < 0x80 -> 1
                point < 0x800 -> 2
                point < 0x10000 -> 3
                else -> 4
            }
            if (bytes + size > 256) flush()
            chunk.appendCodePoint(point)
            bytes += size
        }
    }
    flush()
    return events
}
