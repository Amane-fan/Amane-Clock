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
    val logFormat by lazy(LazyThreadSafetyMode.PUBLICATION) {
        java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
    }
    val detailFormat by lazy(LazyThreadSafetyMode.PUBLICATION) {
        java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.CHINA)
    }
    val next by lazy(LazyThreadSafetyMode.PUBLICATION) { alarms.nextAlarm() }
    val keyChoices by lazy(LazyThreadSafetyMode.PUBLICATION) { mapOf("volume" to "音量", "stop" to "关闭", "later" to "贪睡", "mute" to "停声") }
}

@Composable
internal fun preparePages(tasks: List<Task>, behindSplash: Boolean): PageData {
    val data = remember(tasks) { PageData(tasks) }
    LaunchedEffect(data, behindSplash) {
        if (behindSplash) return@LaunchedEffect
        awaitPageIdle()
        withContext(Dispatchers.Default) {
            data.next
            data.keyChoices
            data.logFormat
            data.detailFormat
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
