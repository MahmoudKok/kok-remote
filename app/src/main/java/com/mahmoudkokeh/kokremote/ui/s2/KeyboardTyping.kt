package com.mahmoudkokeh.kokremote.ui.s2

import android.content.SharedPreferences
import androidx.compose.ui.text.input.TextFieldValue
import com.mahmoudkokeh.kokremote.lan.supportsLanText
import com.mahmoudkokeh.kokremote.hid.HidKeyCode
import com.mahmoudkokeh.kokremote.hid.HidKeyCode.*
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_SHIFT

internal enum class TypingMode { Live, Manual }
internal enum class HostKeyboardLayout { Us, Arabic101 }

internal data class KeyboardPreferences(
    val mode: TypingMode = TypingMode.Live,
    val layout: HostKeyboardLayout = HostKeyboardLayout.Us,
) {
    fun save(store: SharedPreferences) {
        store.edit().putString("keyboard_mode", mode.name).putString("keyboard_layout", layout.name).apply()
    }

    companion object {
        fun load(store: SharedPreferences) = KeyboardPreferences(
            TypingMode.entries.firstOrNull { it.name == store.getString("keyboard_mode", null) } ?: TypingMode.Live,
            HostKeyboardLayout.entries.firstOrNull { it.name == store.getString("keyboard_layout", null) } ?: HostKeyboardLayout.Us,
        )
    }
}

// Windows Arabic (101), KLID 00000401, base and Shift positions.
// https://learn.microsoft.com/en-us/globalization/keyboards/kbda1.html
private val arabic101 = buildMap<Char, KeyboardStroke> {
    fun row(positions: List<HidKeyCode>, characters: String, shift: Boolean = false) {
        positions.zip(characters.asIterable()).forEach { (usage, character) ->
            // A null placeholder represents a key whose output is a two-letter ligature.
            if (character != '\u0000') put(character, KeyboardStroke(usage, if (shift) MODIFIER_LEFT_SHIFT else 0))
        }
    }
    val numbers = listOf(GRAVE, NUM_1, NUM_2, NUM_3, NUM_4, NUM_5, NUM_6, NUM_7, NUM_8, NUM_9, NUM_0, MINUS, EQUAL)
    val upper = listOf(Q, W, E, R, T, Y, U, I, O, P, LEFT_BRACKET, RIGHT_BRACKET, BACKSLASH)
    val middle = listOf(A, S, D, F, G, H, J, K, L, SEMICOLON, QUOTE)
    val lower = listOf(Z, X, C, V, B, N, M, COMMA, PERIOD, SLASH)
    row(numbers, "ذ1234567890-=")
    row(upper, "ضصثقفغعهخحجد\\")
    row(middle, "شسيبلاتنمكط")
    row(lower, "ئءؤر\u0000ىةوزظ")
    row(numbers, "ّ!@#\$%^&*)(_+", shift = true)
    row(upper, "ًٌَُ\u0000إ‘÷×؛<>|", shift = true)
    row(middle, "ٍِ][\u0000أـ،/:\"", shift = true)
    row(lower, "~ْ}{\u0000آ’,.؟", shift = true)
}

internal fun HostKeyboardLayout.encode(text: String): List<KeyboardStroke>? {
    val strokes = ArrayList<KeyboardStroke>(text.length)
    var index = 0
    while (index < text.length) {
        val character = text[index++]
        val stroke = when (character) {
            '\r' -> {
                if (index < text.length && text[index] == '\n') index++
                KeyboardStroke(ENTER)
            }
            '\n' -> KeyboardStroke(ENTER)
            '\t' -> KeyboardStroke(TAB)
            ' ' -> KeyboardStroke(SPACE)
            else -> when (this) {
                HostKeyboardLayout.Us -> if (character in '!'..'~') {
                    HidKeyCode.fromChar(character)?.let { (key, modifier) -> KeyboardStroke(key, modifier) }
                } else null
                HostKeyboardLayout.Arabic101 -> arabic101[character]
            }
        } ?: return null
        strokes.add(stroke)
    }
    return strokes
}

internal sealed interface LiveKeyboardEdit {
    data object Local : LiveKeyboardEdit
    data class Send(val committed: String, val strokes: List<KeyboardStroke>, val unicode: String? = null) : LiveKeyboardEdit
    data class Manual(val text: String, val reason: Reason) : LiveKeyboardEdit {
        enum class Reason { Edit, Unsupported }
    }
}

internal fun liveKeyboardEdit(
    committed: String, previous: TextFieldValue, next: TextFieldValue, layout: HostKeyboardLayout,
    unicode: Boolean = false,
): LiveKeyboardEdit {
    val composing = next.composition
    // A composing tail can change repeatedly. Only its preceding committed prefix is eligible.
    if (composing != null && composing.max != next.text.length) return LiveKeyboardEdit.Local
    val confirmed = if (composing == null) next.text else next.text.substring(0, composing.min)
    if (confirmed == committed) return LiveKeyboardEdit.Local
    val oldCaretAtEnd = previous.selection.collapsed && previous.selection.end == previous.text.length
    val oldTailComposition = previous.composition?.takeIf {
        it.min >= committed.length && it.max == previous.text.length
    }?.let { previous.text.substring(it.min, it.max) }
    val newCaretAtEnd = next.selection.collapsed && next.selection.end == next.text.length
    if (confirmed.startsWith(committed) && newCaretAtEnd && (oldCaretAtEnd || oldTailComposition != null)) {
        val insertion = confirmed.substring(committed.length)
        // A block commit can also come from an IME clipboard. Require a deliberate
        // send unless it finalizes the visible composition, with an optional separator.
        val completedComposition = oldTailComposition != null &&
            (insertion == oldTailComposition || insertion == "$oldTailComposition " ||
                insertion == "$oldTailComposition\n")
        if ((if (unicode) insertion.codePointCount(0, insertion.length) else insertion.length) > 1 && !completedComposition) {
            return LiveKeyboardEdit.Manual(insertion, LiveKeyboardEdit.Manual.Reason.Edit)
        }
        if (unicode) {
            return if (supportsLanText(insertion)) LiveKeyboardEdit.Send(confirmed, emptyList(), insertion)
            else LiveKeyboardEdit.Manual(insertion, LiveKeyboardEdit.Manual.Reason.Unsupported)
        }
        val strokes = layout.encode(insertion)
            ?: return LiveKeyboardEdit.Manual(insertion, LiveKeyboardEdit.Manual.Reason.Unsupported)
        return LiveKeyboardEdit.Send(confirmed, strokes)
    }
    if (composing != null) return LiveKeyboardEdit.Local
    if (previous.composition == null && oldCaretAtEnd && newCaretAtEnd &&
        committed.startsWith(confirmed) && (if (unicode) {
            committed.codePointCount(confirmed.length, committed.length) == 1
        } else committed.length - confirmed.length == 1 && committed.last().let { it in ' '..'~' || it in 'ء'..'ي' }) &&
        confirmed.lastOrNull()?.let { Character.isSurrogate(it) } != true
    ) {
        return LiveKeyboardEdit.Send(confirmed, listOf(KeyboardStroke(BACKSPACE)))
    }
    return LiveKeyboardEdit.Manual(confirmed, LiveKeyboardEdit.Manual.Reason.Edit)
}
