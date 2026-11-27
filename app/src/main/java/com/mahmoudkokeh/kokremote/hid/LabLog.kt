package com.mahmoudkokeh.kokremote.hid

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LogLevel { INFO, WARNING, ERROR }

data class LogEntry(val id: Long, val time: String, val level: LogLevel, val component: String, val message: String) {
    fun line() = "[$time] [$level] [$component] $message"
}

/** Session-local, bounded, thread-safe logger. No device data is uploaded or persisted. */
class LabLog {
    private val buffer = ArrayDeque<LogEntry>()
    private val format = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private var nextId = 0L
    private val mutableEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries = mutableEntries.asStateFlow()

    @Synchronized
    fun write(component: String, message: String, level: LogLevel = LogLevel.INFO) {
        buffer.addLast(LogEntry(++nextId, LocalTime.now().format(format), level, component, message.take(1200)))
        while (buffer.size > 500) buffer.removeFirst()
        mutableEntries.value = buffer.toList()
    }

    @Synchronized
    fun clear() {
        buffer.clear()
        mutableEntries.value = emptyList()
    }

    @Synchronized
    fun export() = "Kok Remote Bluetooth HID Lab\nAPI submission is not proof of host input delivery.\n" +
        buffer.joinToString("\n") { it.line() }
}
