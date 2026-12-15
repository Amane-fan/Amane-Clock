package com.amane.clock

data class Task(val name: String, val duration: Long, val deadline: Long, val end: Long,
                val ringing: Boolean = false) {
    fun left(now: Long) = (deadline - now).coerceAtLeast(0)
    fun tick(now: Long) = if (now >= deadline && !ringing) copy(ringing = true) else this
}

fun countdown(name: String, duration: Long, now: Long, wall: Long) =
    Task(name, duration, now + duration, wall + duration)
