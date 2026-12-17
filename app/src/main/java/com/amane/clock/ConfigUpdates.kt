package com.amane.clock

import androidx.compose.runtime.*

// UI 和计时工作线程都可提交改动。锁内只合并选择，磁盘写入在独立队列执行。
class ConfigUpdates(
    initial: Config,
    private val enqueue: (() -> Unit) -> Unit,
    private val persist: (Config) -> Unit,
    private val failed: (Throwable) -> Unit
) {
    var current by mutableStateOf(initial)
        private set
    private var saved = initial
    private var pending = false

    @Synchronized
    fun change(update: (Config) -> Config) {
        val next = update(current)
        if (next == current) return
        current = next
        if (!pending) {
            pending = true
            enqueue(::flush)
        }
    }

    private fun flush() {
        while (true) {
            val value = synchronized(this) { current }
            val result = runCatching { if (value != saved) persist(value) }
            synchronized(this) {
                if (result.isSuccess) saved = value
                if (value == current) {
                    pending = false
                    result.exceptionOrNull()?.let {
                        current = saved
                        failed(it)
                    }
                    return
                }
            }
        }
    }
}
