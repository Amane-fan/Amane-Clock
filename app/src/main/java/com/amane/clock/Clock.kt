package com.amane.clock

data class Config(val tone: String = "", val quick: Long = 300000, val key: String = "volume", val boot: Int = -1,
    val theme: String = "system", val color: String = "", val dynamic: Boolean = false,
    val timerPrivate: Boolean = false, val alarmPrivate: Boolean = false, val lastSeconds: Int = 1800,
    val splash: Boolean = true) {
    fun dark(system: Boolean) = theme == "dark" || theme == "black" || theme == "system" && system
}

fun Backup.encode(): String = com.google.gson.Gson().toJson(this)

fun decodeBackup(raw: String): Backup {
    val json = com.google.gson.Gson()
    val tree = com.google.gson.JsonParser.parseString(raw)
    // 旧版没有这组三个字段，仍严格检查其余字段及新格式完整性。
    val prefs = tree.asJsonObject.getAsJsonObject("preferences")
    if (listOf("timerPrivate", "alarmPrivate", "lastSeconds").none { prefs.has(it) }) {
        prefs.addProperty("timerPrivate", false)
        prefs.addProperty("alarmPrivate", false)
        prefs.addProperty("lastSeconds", 1800)
    }
    if (!prefs.has("splash")) prefs.addProperty("splash", true)
    val data = json.fromJson(tree, Backup::class.java)
    require(data.valid() && json.toJsonTree(data) == tree) { "无效备份或版本不支持" }
    return data
}

data class Backup(val version: Int, val alarms: List<Task>, val templates: List<Task>, val preferences: Config) {
    fun valid(): Boolean {
        val all = alarms + templates
        return version == 1 && preferences.lastSeconds in 1..86399 && preferences.quick in 1..86399000 &&
            preferences.theme in listOf("system", "light", "dark", "black") &&
            (preferences.color.isEmpty() || preferences.color.matches(Regex("[0-9a-fA-F]{6}"))) &&
            (preferences.tone.isEmpty() || preferences.tone.startsWith("content://")) &&
            preferences.key in listOf("volume", "stop", "later", "mute") &&
            alarms.all { it.hourMinute != null && it.hourMinute in 0..1439 } &&
            templates.all { it.hourMinute == null && it.duration in 1..86399000 } &&
            listOf(alarms, templates).all { rows -> rows.distinctBy { it.id }.size == rows.size } && all.all { t ->
                t.name.isNotBlank() && t.days.all { it in '1'..'7' } && t.minutes in -2..60 &&
                    t.snoozeMinutes in 1..30 && !t.ringing && t.paused == null &&
                    t.id.matches(Regex("[a-f0-9-]{36}")) && (t.tone.isEmpty() || t.tone.startsWith("content://"))
            }
    }
}

fun backupOf(tasks: List<Task>, templates: List<Task>, config: Config) = Backup(1,
    tasks.filter { it.hourMinute != null }.map { it.copy(ringing = false, triggered = 0,
        deadline = 0, end = 0, snoozed = false) }, templates, config.copy(boot = -1))

data class RingRecord(val name: String, val planned: Long, val actual: Long,
                      val result: String = "输出未确认", val finish: String = "未结束",
                      val received: Long? = null, val serviceAt: Long? = null,
                      val playAt: Long? = null, val screenAt: Long? = null, val mode: String? = null) {
    val deliveryDelay get() = received?.minus(planned)
    val toPlayback get() = received?.let { playAt?.minus(it) }
    fun visible(now: Long) = now - actual <= 604800000L
}

fun List<Task>.target(op: String, id: String, token: String) = firstOrNull {
    it.id == id && it.token == token && when (op) {
        "stop", "later", "timeout", "once" -> it.ringing
        "due" -> !it.ringing
        else -> !it.ringing && it.hourMinute == null && it.actions().any { action -> action.first == op }
    }
}

fun dismissedBySwipe(distance: Float, travel: Float) = travel > 0 && distance >= travel * .75f

fun List<Task>.lockedReminders(locked: Boolean) =
    filter { locked && it.ringing }.map { it.token }.toSet()

fun List<Task>.needsReminderPage(waiting: Set<String>) =
    any { it.ringing && it.token in waiting }

fun List<Task>.shouldClosePage(loaded: Boolean) = loaded && none { it.ringing }

fun List<Task>.nextAlarm() = filter { it.hourMinute != null && it.enabled && !it.ringing }.minByOrNull { it.end }

fun List<Task>.merged() = minWith(compareBy<Task>({ it.end }, { it.id }))
    .copy(privateOnly = any { it.privateOnly }, vibration = any { it.vibration })

fun List<Task>.timers() = filter { !it.ringing && it.hourMinute == null }

fun Task.actions() = listOf(if (paused == null) "pause" to "暂停" else "resume" to "继续",
    "plus" to "+1 分钟", "cancel" to "取消")

enum class Output { VIBRATE, HEADSET, SPEAKER }

enum class RouteCheck { WAIT, PLAY, FALLBACK }

fun checkRoute(waitedMs: Long, volume: Int, ready: Boolean) = when {
    volume == 0 -> RouteCheck.FALLBACK
    ready -> RouteCheck.PLAY
    waitedMs < 1000 -> RouteCheck.WAIT
    else -> RouteCheck.FALLBACK
}

class ReminderVibration(private val task: Task, private val setVibrating: (Boolean) -> Unit) {
    private var active = false

    private fun update(required: Boolean) {
        if (active == required) return
        setVibrating(required)
        active = required
    }

    private var keepVibrating = task.vibration
    fun start() = update(keepVibrating)
    fun unavailable() = update(true)
    fun interrupted() {
        keepVibrating = true
        update(true)
    }
    fun playing() = update(keepVibrating)
    fun close() = update(false)
}

// 有耳机时开始的试听，即使中途断开也不得自动转到扬声器。
fun Task.previewTone(uri: String, headphonesConnected: Boolean) =
    copy(tone = uri, privateOnly = privateOnly || headphonesConnected)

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
    val once get() = minutes == -2
    // 系统闹钟使用日历时间，倒计时和贪睡仍按经过时间计算剩余时长。
    fun wakeAt(elapsed: Long, wall: Long): Long? = when {
        !enabled || ringing || paused != null -> null
        hourMinute != null && !snoozed -> end
        else -> wall + left(elapsed)
    }

    fun limitMs() = when (minutes) {
        -1 -> if (hourMinute == null) 60000L else 300000L
        0, -2 -> Long.MAX_VALUE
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

fun wheelValue(index: Int, count: Int) = Math.floorMod(index, count)

fun endLabel(now: java.time.ZonedDateTime, seconds: Int): String {
    val end = now.plusSeconds(seconds.toLong())
    val prefix = if (end.toLocalDate() > now.toLocalDate()) "明天 " else ""
    return prefix + end.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}
