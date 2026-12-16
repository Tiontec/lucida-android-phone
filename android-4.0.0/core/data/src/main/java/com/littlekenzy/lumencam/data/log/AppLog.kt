package com.littlekenzy.lumencam.data.log

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用内故障报错日志（对应澄影 iOS 的 AppLog）。
 * 设置页「故障报错日志」读取这里的数据；App 各处发生错误时调用 [e]/[w]/[i] 记录。
 * 内存环形缓冲 + DataStore 不落盘（重启即清），避免占用存储。
 */
object AppLog {

    enum class Level { ERROR, WARN, INFO }

    data class Entry(
        val timeMs: Long,
        val level: Level,
        val tag: String,
        val message: String,
    ) {
        fun formatTime(): String = fmt.format(Date(timeMs))
        fun levelLabel(): String = when (level) {
            Level.ERROR -> "错误"
            Level.WARN -> "警告"
            Level.INFO -> "信息"
        }

        private companion object {
            val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        }
    }

    private const val MAX_ENTRIES = 400
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    @Volatile
    var recording: Boolean = true
        set(value) {
            field = value
            _enabled.value = value
        }

    fun e(tag: String, message: String) = add(Level.ERROR, tag, message)
    fun w(tag: String, message: String) = add(Level.WARN, tag, message)
    fun i(tag: String, message: String) = add(Level.INFO, tag, message)

    fun clear() {
        _entries.value = emptyList()
    }

    private fun add(level: Level, tag: String, message: String) {
        if (!recording) return
        val list = _entries.value.toMutableList()
        list.add(Entry(System.currentTimeMillis(), level, tag, message))
        if (list.size > MAX_ENTRIES) {
            list.subList(0, list.size - MAX_ENTRIES).clear()
        }
        _entries.value = list
    }
}
