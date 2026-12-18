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
    @Volatile var revision = 0L
        private set
    private var saved = initial
    private var pending = false
    private var rejection: (() -> Unit)? = null
    private var completion: (() -> Unit)? = null

    @Synchronized
    fun change(onFailure: (() -> Unit)? = null, onSaved: (() -> Unit)? = null, update: (Config) -> Config) {
        val next = update(current)
        if (next == current && !pending) {
            onSaved?.invoke()
            return
        }
        if (onSaved != null) {
            completion = onSaved
            rejection = onFailure
        }
        if (current != next) revision++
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
                    val done = completion
                    val reject = rejection
                    rejection = null
                    completion = null
                    if (result.isSuccess) done?.invoke()
                    else result.exceptionOrNull()?.let {
                        revision++
                        current = saved
                        failed(it)
                        reject?.invoke()
                    }
                    return
                }
            }
        }
    }
}
