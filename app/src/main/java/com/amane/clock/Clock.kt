package com.amane.clock

data class RingRecord(val name: String, val planned: Long, val actual: Long,
                      val result: String = "输出未确认", val finish: String = "未结束") {
    fun visible(now: Long) = now - actual <= 604800000L
}

fun List<Task>.nextAlarm() = filter { it.hourMinute != null && it.enabled && !it.ringing }.minByOrNull { it.end }

fun List<Task>.merged() = minWith(compareBy<Task>({ it.end }, { it.id }))
    .copy(privateOnly = any { it.privateOnly }, vibration = any { it.vibration })

fun List<Task>.timers() = filter { !it.ringing && it.hourMinute == null }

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
                val triggered: Long = 0, val privateOnly: Boolean = false, val tone: String = "", val paused: Long? = null,
                val hourMinute: Int? = null, val days: String = "", val enabled: Boolean = true,
                val snoozed: Boolean = false, val vibration: Boolean = false,
                val minutes: Int = -1, val snoozeMinutes: Int = 5) {
    fun limitMs() = when (minutes) {
        -1 -> if (hourMinute == null) 60000L else 300000L
        0 -> Long.MAX_VALUE
        -2 -> 60000L
        else -> minutes * 60000L
    }
    fun startCopy(now: Long, wall: Long) = copy(id = unique(), token = unique(),
        deadline = now + duration, end = wall + duration)

    fun restore(wall: Long, elapsed: Long): Task? {
        if (paused != null || !enabled) return this
        if (end > wall && !ringing) return copy(deadline = elapsed + end - wall, token = unique())
        if (hourMinute == null) return null
        if (days.isEmpty()) return copy(enabled = false, ringing = false, token = unique())
        return schedule(java.time.Instant.ofEpochMilli(wall).atZone(java.time.ZoneId.systemDefault()), elapsed)
    }
    fun next(now: java.time.ZonedDateTime): java.time.ZonedDateTime {
        val minutes = requireNotNull(hourMinute)
        return (0L..7L).map { now.toLocalDate().plusDays(it)
            .atTime(minutes / 60, minutes % 60).atZone(now.zone) }
            .first { it > now && (days.isEmpty() || it.dayOfWeek.value.toString() in days) }
    }

    fun schedule(now: java.time.ZonedDateTime, elapsed: Long): Task {
        val stamp = next(now).toInstant().toEpochMilli()
        return copy(end = stamp, deadline = elapsed + stamp - now.toInstant().toEpochMilli(),
            ringing = false, token = unique(), triggered = 0, snoozed = false)
    }
    fun snooze(now: Long, wall: Long) = copy(snoozed = true, deadline = now + snoozeMinutes * 60000L, end = wall + snoozeMinutes * 60000L,
        token = unique(), ringing = false, triggered = 0, duration = snoozeMinutes * 60000L)
    fun deliver(event: String, now: Long) =
        if (enabled && paused == null && token == event && !ringing && now >= deadline) tick(now).copy(triggered = now) else null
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
