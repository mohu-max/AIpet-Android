package com.aipet.android.monitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

enum class LogLevel(val tag: String) {
    INFO("INFO"),
    CHAT("CHAT"),
    VLM("VLM"),
    TTS("TTS"),
    WARN("WARN"),
    ERROR("ERROR")
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val message: String
) {
    fun formatLine(): String = "[$timestamp] [${level.tag}] $message"
}

/**
 * 内存级线程安全实时日志收集器，最多保留最近 1500 条结构化日志。
 */
object AppLogger {

    const val MAX_ENTRIES = 1500

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val idCounter = AtomicLong(1L)
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES + 16)

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    fun log(level: LogLevel, message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val entry = LogEntry(
            id = idCounter.getAndIncrement(),
            timestamp = LocalTime.now().format(timeFormatter),
            level = level,
            message = clean
        )
        val snapshot = synchronized(lock) {
            buffer.addLast(entry)
            while (buffer.size > MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.toList()
        }
        _logs.value = snapshot
    }

    fun i(message: String) = log(LogLevel.INFO, message)
    fun chat(message: String) = log(LogLevel.CHAT, message)
    fun vlm(message: String) = log(LogLevel.VLM, message)
    fun tts(message: String) = log(LogLevel.TTS, message)
    fun w(message: String) = log(LogLevel.WARN, message)
    fun e(message: String) = log(LogLevel.ERROR, message)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
        _logs.value = emptyList()
    }

    fun exportText(onlyWarnError: Boolean = false): String {
        val list = _logs.value
        val target = if (onlyWarnError) {
            list.filter { it.level == LogLevel.WARN || it.level == LogLevel.ERROR }
        } else {
            list
        }
        return target.joinToString("\n") { it.formatLine() }
    }
}
