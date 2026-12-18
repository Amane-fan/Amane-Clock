package com.amane.clock

import android.os.Looper
import android.os.MessageQueue
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal class PageData(private val tasks: List<Task>) {
    val alarms by lazy(LazyThreadSafetyMode.PUBLICATION) { tasks.filter { it.hourMinute != null }.sortedBy { it.hourMinute } }
    val next by lazy(LazyThreadSafetyMode.PUBLICATION) { alarms.nextAlarm() }
}

@Composable
internal fun preparePages(tasks: List<Task>, behindSplash: Boolean): PageData {
    val data = remember(tasks) { PageData(tasks) }
    LaunchedEffect(data, behindSplash) {
        if (behindSplash) return@LaunchedEffect
        awaitPageIdle()
        withContext(Dispatchers.Default) {
            data.next
        }
    }
    return data
}

internal suspend fun awaitPageIdle() {
    withFrameNanos { }
    val queue = Looper.myQueue()
    suspendCancellableCoroutine<Unit> { pending ->
        val idle = MessageQueue.IdleHandler {
            pending.resume(Unit)
            false
        }
        queue.addIdleHandler(idle)
        pending.invokeOnCancellation { queue.removeIdleHandler(idle) }
    }
}
