package com.kumandan.tv.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val category: String,
    val message: String
) {
    fun formatLine(): String = "[$timestamp] [$category] $message"
}

class EventLogger(private val capacity: Int = 250) {
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(capacity + 1)
    private var nextId = 1L
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(category: String, message: String) {
        val snapshot: List<LogEntry>
        synchronized(lock) {
            val entry = LogEntry(
                id = nextId++,
                timestamp = formatter.format(Date()),
                category = category,
                message = message
            )
            if (buffer.size >= capacity) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            snapshot = buffer.toList()
        }
        _entries.value = snapshot
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
        _entries.value = emptyList()
    }

    fun dumpPlainText(): String {
        val snapshot = _entries.value
        if (snapshot.isEmpty()) return "(Henüz kayıt yok)"
        return snapshot.joinToString("\n") { it.formatLine() }
    }
}
