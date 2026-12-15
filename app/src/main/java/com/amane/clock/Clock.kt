package com.amane.clock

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
                val triggered: Long = 0, val privateOnly: Boolean = false, val tone: String = "") {
    fun snooze(now: Long, wall: Long) = copy(deadline = now + 300000, end = wall + 300000,
        token = unique(), ringing = false, triggered = 0, duration = 300000)
    fun deliver(event: String, now: Long) =
        if (token == event && !ringing && now >= deadline) tick(now).copy(triggered = now) else null
    fun left(now: Long) = (deadline - now).coerceAtLeast(0)
    fun tick(now: Long) = if (now >= deadline && !ringing) copy(ringing = true) else this
}

fun unique() = java.util.UUID.randomUUID().toString()

fun countdown(name: String, duration: Long, now: Long, wall: Long) =
    Task(name, duration, now + duration, wall + duration)
