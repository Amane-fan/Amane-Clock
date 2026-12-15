package com.amane.clock

import android.app.*
import android.content.*
import android.os.*
import androidx.compose.runtime.*
import androidx.room.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.first
import java.util.concurrent.Executors

@androidx.room.Entity
data class Entry(@PrimaryKey val id: String, val data: String)

@Dao
interface Records {
    @Query("SELECT * FROM Entry") fun all(): List<Entry>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Entry)
    @Query("DELETE FROM Entry WHERE id = :id") fun remove(id: String)
}

@Database(entities = [Entry::class], version = 1, exportSchema = false)
abstract class ClockDb : RoomDatabase() {
    abstract fun records(): Records
}

class Engine : Application() {
    val worker = Executors.newSingleThreadExecutor()
    val db by lazy { Room.databaseBuilder(this, ClockDb::class.java, "clock").build() }
    val json = Gson()
    val main = Handler(Looper.getMainLooper())
    val alarms by lazy { getSystemService(AlarmManager::class.java) }
    val notices by lazy { getSystemService(NotificationManager::class.java) }
    var tasks by mutableStateOf(emptyList<Task>())
    var mute: (() -> Unit)? = null
    var config by mutableStateOf(Config())
    var outputInfo by mutableStateOf("尚未确认输出")
    var preview by mutableStateOf<Sound?>(null)
    val previewTimeout = Runnable { stopPreview() }
    fun stopPreview() {
        main.removeCallbacks(previewTimeout)
        preview?.close()
        preview = null
    }
    var warning by mutableStateOf("")
    override fun onCreate() {
        super.onCreate()
        notices.createNotificationChannel(NotificationChannel("timers", "运行中的倒计时",
            NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        notices.createNotificationChannel(NotificationChannel("due", "到期提醒",
            NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        submit {
            val saved = kotlinx.coroutines.runBlocking { preferences.data.first()[configKey] }
            val previous = saved?.let { json.fromJson(it, Config::class.java) } ?: Config()
            val boot = android.provider.Settings.Global.getInt(contentResolver, "boot_count", -1)
            if (boot != previous.boot) recover(true)
            configure(previous.copy(boot = boot))
            publish()
        }
    }

    fun submit(work: Engine.() -> Unit) = worker.execute {
        runCatching { work() }.onFailure { main.post { warning = "操作失败：${it.message}" } }
    }

    var logs by mutableStateOf(emptyList<RingRecord>())
    fun record(t: Task, change: (RingRecord) -> RingRecord) {
        val key = "log:" + t.token
        val previous = db.records().all().find { it.id == key }?.let { json.fromJson(it.data, RingRecord::class.java) }
        val updated = change(previous ?: RingRecord(t.name, t.end, System.currentTimeMillis()))
        db.records().put(Entry(key, json.toJson(updated)))
    }
    fun refreshLogs() {
        val recent = db.records().all().filter { it.id.startsWith("log:") }.mapNotNull {
            val log = json.fromJson(it.data, RingRecord::class.java)
            if (log.visible(System.currentTimeMillis())) log else { db.records().remove(it.id); null }
        }.sortedByDescending { it.actual }
        main.post { logs = recent }
    }

    var templates by mutableStateOf(emptyList<Task>())
    var history by mutableStateOf(emptyList<Task>())
    fun saved(prefix: String) = db.records().all().filter { it.id.startsWith(prefix) }
        .map { json.fromJson(it.data, Task::class.java) }
    fun begin(source: Task) {
        val task = source.startCopy(SystemClock.elapsedRealtime(), System.currentTimeMillis())
        db.records().put(Entry("history:" + task.id, json.toJson(task)))
        save(task)
        publish()
    }
    fun read() = db.records().all().filterNot { ":" in it.id }.map { json.fromJson(it.data, Task::class.java) }
    fun publish() {
        refreshLogs()
        val library = saved("template:")
        val recent = saved("history:").sortedByDescending { it.end - it.duration }.take(20)
        main.post { templates = library; history = recent }
        val rows = read().sortedWith(compareBy({ it.end }, { it.id }))
        main.post { tasks = rows; if (rows.any { it.ringing }) stopPreview() }
        updateWidgets(rows, library)
        val timers = rows.timers()
        notices.activeNotifications.filter { it.id == 2 && timers.none { t -> t.id == it.tag } }
            .forEach { notices.cancel(it.tag, 2) }
        timers.forEach { t ->
            val n = Notification.Builder(this, "timers").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(t.name).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            if (t.paused != null) n.setContentText("已暂停 · " + durationText(t.paused))
            else n.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.end)
            t.actions().forEach { (op, label) -> n.addAction(0, label, action(t, op)) }
            notices.notify(t.id, 2, n.build())
        }
        val ringing = rows.filter { it.ringing }
        val service = Intent(this, RingService::class.java)
        if (ringing.isEmpty()) {
            stopService(service)
            notices.cancel(1)
        } else {
            notices.notify(1, alert(ringing))
            runCatching { startForegroundService(service) }.onFailure {
                main.post { warning = "后台播放受限，请检查权限" }
            }
        }
    }

    fun action(t: Task, op: String) = PendingIntent.getBroadcast(this, 0,
        Intent(this, Events::class.java).setAction("$op/${t.id}/${t.token}"), PendingIntent.FLAG_IMMUTABLE)

    fun alert(rows: List<Task>): Notification {
        val t = rows.first()
        val open = PendingIntent.getActivity(this, 0, Intent(this, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "due").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("时间到了 · ${t.name}").setContentText(rows.joinToString { it.name })
            .setFullScreenIntent(open, true).setOnlyAlertOnce(true)
            .addAction(0, "贪睡", action(t, "later"))
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_ALARM)
            .addAction(0, "关闭", action(t, "stop")).build()
    }

    fun exact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    fun save(t: Task) {
        db.records().put(Entry(t.id, json.toJson(t)))
        if (t.enabled && !t.ringing && t.paused == null) {
            val event = action(t, "due")
            val calendar = t.hourMinute != null && !t.snoozed
            val type = if (calendar) AlarmManager.RTC_WAKEUP else AlarmManager.ELAPSED_REALTIME_WAKEUP
            val at = if (calendar) t.end else t.deadline
            try {
                if (exact()) alarms.setExactAndAllowWhileIdle(type, at, event)
                else alarms.setAndAllowWhileIdle(type, at, event)
            } catch (_: SecurityException) {
                alarms.setAndAllowWhileIdle(type, at, event)
                main.post { warning = "缺少精确闹钟权限，提醒可能延迟" }
            }
        }
    }

    fun recover(reboot: Boolean) {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        read().forEach { task ->
            alarms.cancel(action(task, "due"))
            val updated = when {
                reboot -> task.restore(wall, elapsed)
                task.ringing || !task.enabled || task.paused != null -> task
                task.hourMinute != null && !task.snoozed -> task.schedule(java.time.ZonedDateTime.now(), elapsed)
                else -> task.copy(end = wall + task.left(elapsed))
            }
            if (updated == null) db.records().remove(task.id) else save(updated)
        }
    }

    fun replaceAlarm(old: Task?, updated: Task?) {
        if (old != null) {
            if (read().none { it.token == old.token }) return
            alarms.cancel(action(old, "due"))
            if (updated == null) db.records().remove(old.id)
        }
        if (updated != null) save(updated.schedule(java.time.ZonedDateTime.now(), SystemClock.elapsedRealtime()))
        publish()
    }

    fun handle(command: String) {
        if (command.startsWith("widget/")) {
            val (_, widget, selected) = command.split("/")
            db.records().put(Entry("widget:$widget", selected))
            publish()
            return
        }
        if (command.startsWith("launch/")) {
            saved("template:").find { it.id == command.substringAfter("/") }?.let { begin(it) }
            return
        }
        if (command == Intent.ACTION_BOOT_COMPLETED) return
        if (!command.contains("/")) {
            recover(false)
            publish()
            return
        }
        val (op, id, token) = command.split("/")
        val task = read().find { it.id == id && it.token == token } ?: return
        if (!task.ringing && op in listOf("pause", "resume", "plus", "cancel")) {
            alarms.cancel(action(task, "due"))
            if (op == "cancel") db.records().remove(id)
            else save(task.adjust(op, SystemClock.elapsedRealtime(), System.currentTimeMillis()))
        }
        val finish = mapOf("stop" to "关闭", "later" to "贪睡", "timeout" to "超时", "once" to "播放结束")[op]
        if (finish != null && task.ringing) record(task) { it.copy(finish = finish) }
        when (op) {
            "due" -> {
                val now = SystemClock.elapsedRealtime()
                if (task.deliver(token, now) == null) return
                db.runInTransaction {
                    read().mapNotNull { it.deliver(it.token, now) }.forEach { t ->
                        record(t) { it }
                        save(t)
                    }
                }
            }
            "later" -> if (task.ringing) save(task.snooze(SystemClock.elapsedRealtime(), System.currentTimeMillis()))
            "stop", "timeout", "once" -> if (task.ringing) {
                if (task.hourMinute == null) db.records().remove(id)
                else replaceAlarm(task, task.copy(enabled = task.days.isNotEmpty()))
            }
        }
        publish()
    }
}

class Events : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        (context.applicationContext as Engine).submit {
            try { handle(intent.action ?: return@submit) } finally { pending.finish() }
        }
    }
}
