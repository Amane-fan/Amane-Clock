package com.amane.clock

import androidx.compose.runtime.*

// 只在主线程领取和归还提交资格，跨重组与切页保留。
class Submission {
    var busy by mutableStateOf(false)
        private set

    fun <T> run(enqueue: ((Result<T>) -> Unit) -> Unit, finish: (Result<T>) -> Unit) {
        if (busy) return
        busy = true
        enqueue { result ->
            busy = false
            finish(result)
        }
    }

    fun <T> submit(engine: Engine, work: Engine.() -> T, success: (T) -> Unit) {
        run<T>({ complete ->
            engine.submit {
                val result = runCatching { work() }
                main.post { complete(result) }
            }
        }) { result ->
            result.onSuccess(success).onFailure { engine.warning = "操作失败，请重试：${it.message}" }
        }
    }
}
