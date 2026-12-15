package com.amane.clock

fun List<Task>.timers() = filter { !it.ringing }

fun Task.actions() = listOf(if (paused == null) "pause" to "暂停" else "resume" to "继续",
    "plus" to "+1 分钟", "cancel" to "取消")

enum class Output { VIBRATE, HEADSET, SPEAKER }

fun Task.output(volume: Int, headset: Boolean) = when {
    volume == 0 -> Output.VIBRATE
    headset -> Output.HEADSET
    privateOnly -> Output.VIBRATE
    else -> Output.SPEAKER
}

data class Task(val name: String, val duration: Long, val deadline: Long, val end: Long,
                val ringing: Boolean = false,
                val id: String = unique(), val token: String = unique(),
                val triggered: Long = 0, val privateOnly: Boolean = false, val tone: String = "", val paused: Long? = null) {
    fun snooze(now: Long, wall: Long) = copy(deadline = now + 300000, end = wall + 300000,
        token = unique(), ringing = false, triggered = 0, duration = 300000)
    fun deliver(event: String, now: Long) =
        if (paused == null && token == event && !ringing && now >= deadline) tick(now).copy(triggered = now) else null
    fun adjust(op: String, now: Long, wall: Long): Task {
        val extra = if (op == "plus") 60000L else 0L
        val remaining = left(now) + extra
        val freeze = op == "pause" || (paused != null && op != "resume")
        return copy(duration = duration + extra, token = unique(), deadline = now + remaining,
            end = wall + remaining, paused = if (freeze) remaining else null)
    }
    fun left(now: Long) = paused ?: (deadline - now).coerceAtLeast(0)
    fun tick(now: Long) = if (now >= deadline && !ringing) copy(ringing = true) else this
}

fun unique() = java.util.UUID.randomUUID().toString()

fun countdown(name: String, duration: Long, now: Long, wall: Long) =
    Task(name, duration, now + duration, wall + duration)
