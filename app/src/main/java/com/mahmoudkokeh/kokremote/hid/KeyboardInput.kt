package com.mahmoudkokeh.kokremote.hid

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val MAX_KEYBOARD_TEXT = 2048

internal data class KeyboardStroke(val key: HidKeyCode, val modifiers: Int = 0)

internal enum class KeyboardSubmission { Idle, Sending, Submitted, Cancelled, Failed }

/** One keyboard destination, bound to one confirmed HID connection and window. */
internal class KeyboardInput(val connection: Long, val window: Any) {
    private val pending = AtomicInteger()
    private val mutableSubmission = MutableStateFlow(KeyboardSubmission.Idle)
    val submission = mutableSubmission.asStateFlow()
    @Volatile var closed = false
        private set
    @Volatile var cancelRequested = false
        private set

    fun reserve(count: Int, repeat: Boolean): Boolean {
        val limit = if (repeat) 1 else 32
        while (!closed) {
            val queued = pending.get()
            if (queued < 0 || count > limit - queued) return false
            if (pending.compareAndSet(queued, queued + count)) return true
        }
        return false
    }

    fun beginSubmission(): Boolean {
        if (closed || !pending.compareAndSet(0, -1)) return false
        cancelRequested = false
        mutableSubmission.value = KeyboardSubmission.Sending
        return true
    }

    fun completeKeys(count: Int) {
        pending.addAndGet(-count)
    }

    fun finishSubmission(result: KeyboardSubmission) {
        if (pending.get() != -1) return
        mutableSubmission.value = result
        pending.set(0)
    }

    fun close(): Boolean {
        if (closed) return false
        closed = true
        return true
    }

    fun requestCancel() {
        cancelRequested = true
    }
}
