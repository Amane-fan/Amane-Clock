package com.amane.clock

import android.app.*
import android.content.*
import android.os.*
import androidx.compose.runtime.*
import androidx.room.*
import androidx.datastore.preferences.preferencesDataStoreFile
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import java.util.concurrent.Executors

@androidx.room.Entity
data class Entry(@PrimaryKey val id: String, val data: String)

@Dao
interface Records {
    @Query("SELECT * FROM Entry WHERE id LIKE :prefix || '%'") fun matching(prefix: String): List<Entry>
    @Query("SELECT * FROM Entry WHERE id = :id") fun get(id: String): Entry?
    @Query("SELECT * FROM Entry WHERE id NOT LIKE '%:%'") fun tasks(): List<Entry>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Entry)
    @Query("DELETE FROM Entry WHERE id = :id") fun remove(id: String)
}

@Database(entities = [Entry::class], version = 1, exportSchema = false)
abstract class ClockDb : RoomDatabase() {
    abstract fun records(): Records
}

class Engine : Application() {
    var backupBusy by mutableStateOf(false)
    val worker = Executors.newSingleThreadExecutor()
    val db by lazy { Room.databaseBuilder(this, ClockDb::class.java, "clock").build() }
    val json by lazy { Gson() }
    val main = Handler(Looper.getMainLooper())
    val alarms by lazy { getSystemService(AlarmManager::class.java) }
    val notices by lazy { getSystemService(NotificationManager::class.java) }
    // 广播返回后系统会释放自己的唤醒锁，保护异步读取到服务接管之间的空档。
    private val bridge by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "Amane:Delivery"
        ).apply { setReferenceCounted(false) }
    }
    fun bridgeWakeup() = bridge.acquire(15000L)
    fun releaseBridge() {
        if (bridge.isHeld) bridge.release()
    }
    // 仅界面和主动操作消耗开屏机会，安装更新和定时刷新可能先于首次打开。
    private var coldStart = true
    fun consumeColdStart(): Boolean {
        val first = coldStart
        coldStart = false
        return first
    }

    val startupConfig = kotlinx.coroutines.CompletableDeferred<Config?>()
    var ringVisible = false
    var loaded by mutableStateOf(false)
    var tasks by mutableStateOf(emptyList<Task>())
    var mute: (() -> Unit)? = null
    private val preferenceWriter = Executors.newSingleThreadExecutor()
    private fun settings(initial: Config) = ConfigUpdates(initial,
        { work -> preferenceWriter.execute(work) }, { persistConfig(it) }) { error ->
        main.post { warning = "偏好保存失败，已恢复上次选择：${error.message}" }
    }
    private var updates by mutableStateOf(settings(Config()))
    val configRevision get() = updates.revision
    val config get() = updates.current
    fun configure(onFailure: (() -> Unit)? = null, onSaved: (() -> Unit)? = null, update: (Config) -> Config) =
        updates.change(onFailure, onSaved, update)
    var preview by mutableStateOf<Sound?>(null)
    val previewTimeout = Runnable { stopPreview() }
    var preparing by mutableStateOf<kotlinx.coroutines.Job?>(null)
    fun stopPreview() {
        preparing?.cancel()
        preparing = null
        main.removeCallbacks(previewTimeout)
        preview?.close()
        preview = null
    }
    var warning by mutableStateOf("")
    override fun onCreate() {
        super.onCreate()
        // 串行工作队列先读取开屏缓存，通知渠道建好后再恢复和发布任务。
        submit {
            val cached = cachedAppearance()
            if (cached != null) startupConfig.complete(cached)
            else if (!preferencesDataStoreFile(PREFERENCES_NAME).exists()) startupConfig.complete(Config())
        }
        submit {
            notices.createNotificationChannels(listOf(
                NotificationChannel("timers", "运行中的倒计时", NotificationManager.IMPORTANCE_LOW)
                    .apply { setSound(null, null) },
                NotificationChannel("due", "到期提醒", NotificationManager.IMPORTANCE_HIGH)
                    .apply { setSound(null, null); enableVibration(false) }
            ))
        }
        submit {
            try {
                val saved = kotlinx.coroutines.runBlocking { preferences.data.first()[configKey] }
                updates = settings(saved?.let { decodeConfig(it) } ?: Config())
                startupConfig.complete(config)
            } catch (error: Exception) {
                startupConfig.complete(null)
                throw error
            }
            val boot = android.provider.Settings.Global.getInt(contentResolver, "boot_count", -1)
            if (boot != config.boot) recover(true)
            configure { it.copy(boot = boot) }
            publish()
        }
    }

    fun submit(work: Engine.() -> Unit) = worker.execute {
        runCatching { work() }.onFailure { main.post { warning = "操作失败：${it.message}" } }
    }

    private val logLock = Mutex()
    private var cleaning: Job? = null
    @Volatile private var nextExpiry = 0L

    // 发布任务只触发到期清理，不构建记录页列表，也不占用调度线程。
    private fun cleanExpiredLogs() {
        if (cleaning?.isActive == true || System.currentTimeMillis() < nextExpiry) return
        cleaning = CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                logLock.withLock {
                    val now = System.currentTimeMillis()
                    var next = now + LOG_RETENTION_MS
                    db.records().matching("log:").forEach { row ->
                        val record = json.fromJson(row.data, RingRecord::class.java)
                        if (!record.visible(now)) db.records().remove(row.id)
                        else next = minOf(next, record.actual + LOG_RETENTION_MS + 1)
                    }
                    nextExpiry = next
                }
            }.onFailure { android.util.Log.w("Clock", "清理过期响铃记录失败", it) }
        }
    }

    fun record(t: Task, change: (RingRecord) -> RingRecord) {
        val key = "log:" + t.token
        val previous = db.records().get(key)?.let { json.fromJson(it.data, RingRecord::class.java) }
        val updated = change(previous ?: RingRecord(t.name, t.end, System.currentTimeMillis()))
        db.records().put(Entry(key, json.toJson(updated)))
    }
    suspend fun recentLogs(): List<RingRecord> = logLock.withLock {
        val now = System.currentTimeMillis()
        db.records().matching("log:").mapNotNull {
            val log = json.fromJson(it.data, RingRecord::class.java)
            log.takeIf { it.visible(now) }
        }.sortedByDescending { it.actual }
    }

    var templates by mutableStateOf(emptyList<Task>())
    fun saved(prefix: String) = db.records().matching(prefix)
        .map { json.fromJson(it.data, Task::class.java) }
    fun begin(source: Task): Task {
        val task = source.startCopy(SystemClock.elapsedRealtime(), System.currentTimeMillis())
        val rows = commitTasks { save(task) }
        configure { it.copy(lastSeconds = (source.duration / 1000).toInt().coerceIn(1, 86399)) }
        publish(rows)
        return task
    }
    fun read() = db.records().tasks().map { json.fromJson(it.data, Task::class.java) }
    // 回读也在事务内。若读取失败，回滚新记录，系统已接收的孤立令牌无法匹配。
    private fun commitTasks(change: () -> Unit): List<Task> =
        db.runInTransaction(java.util.concurrent.Callable {
            change()
            read()
        })

    fun publish(snapshot: List<Task> = read()) {
        val rows = snapshot.sortedWith(compareBy({ it.end }, { it.id }))
        main.post { tasks = rows; if (rows.any { it.ringing }) stopPreview(); loaded = true }
        runCatching { notifyTasks(rows) }.onFailure {
            main.post { warning = "任务已更新，通知刷新失败，请检查提醒权限" }
        }
        // 连续操作只刷新最后一次发布对应的日志、模板和小组件。
        val revision = ++publication
        submit { if (revision == publication) refreshExtras(rows) }
    }

    private var publication = 0L

    private fun refreshExtras(rows: List<Task>) {
        cleanExpiredLogs()
        val library = saved("template:")
        main.post { templates = library }
        runCatching { updateWidgets(rows, library) }.onFailure { main.post { warning = "桌面小组件更新失败" } }
    }

    fun action(t: Task, op: String) = PendingIntent.getBroadcast(this, 0,
        Intent(this, Events::class.java).setAction("$op/${t.id}/${t.token}"), PendingIntent.FLAG_IMMUTABLE)

    fun exact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    fun save(t: Task) {
        db.records().put(Entry(t.id, json.toJson(t)))
        scheduleWakeup(t)
    }

    private fun scheduleWakeup(t: Task) {
        val at = t.wakeAt(SystemClock.elapsedRealtime(), System.currentTimeMillis()) ?: return
        fun event(mode: String) = PendingIntent.getBroadcast(this, 0,
            Intent(this, Events::class.java).setAction("due/${t.id}/${t.token}").putExtra("mode", mode),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (exact()) {
            val show = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE)
            try {
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), event("系统闹钟"))
                return
            } catch (_: SecurityException) {
                // 权限可能在检查后撤销，保留下方非精确提醒。
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, event("非精确"))
        main.post { warning = "精确闹钟不可用，熄屏提醒可能延迟" }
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

    fun replaceAlarm(old: Task?, updated: Task?): Boolean {
        if (old != null && read().none { it.id == old.id && it.token == old.token }) {
            main.post { warning = "闹钟状态已变化，本次操作未生效，请核对后重试" }
            return false
        }
        val rows = commitTasks {
            if (updated != null) save(updated.schedule(java.time.ZonedDateTime.now(), SystemClock.elapsedRealtime()))
            else if (old != null) db.records().remove(old.id)
        }
        // 新任务落库与调度成功后再撤销旧事件，旧令牌已无法触发。
        if (old != null) cancelPrevious(old)
        publish(rows)
        return true
    }

    private fun cancelPrevious(task: Task) {
        runCatching { alarms.cancel(action(task, "due")) }
    }

    fun handle(command: String, received: Long? = null, mode: String? = null) {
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
        if (command == Intent.ACTION_MY_PACKAGE_REPLACED ||
            command == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            read().forEach { scheduleWakeup(it) }
            return
        }
        if (!command.contains("/")) {
            recover(false)
            publish()
            return
        }
        val (op, id, token) = command.split("/")
        val task = read().target(op, id, token) ?: return
        if (!task.ringing && op in listOf("pause", "resume", "plus", "cancel")) {
            db.runInTransaction {
                if (op == "cancel") db.records().remove(id)
                else save(task.adjust(op, SystemClock.elapsedRealtime(), System.currentTimeMillis()))
            }
            cancelPrevious(task)
        }
        val finish = mapOf("stop" to "关闭", "later" to "贪睡", "timeout" to "超时", "once" to "播放结束")[op]
        if (finish != null && task.ringing) record(task) { it.copy(finish = finish) }
        when (op) {
            "due" -> {
                val now = SystemClock.elapsedRealtime()
                if (task.deliver(token, now) == null) {
                    // 系统校时或毫秒级提前送达时，不能丢掉尚未到期的任务。
                    scheduleWakeup(task)
                    return
                }
                db.runInTransaction {
                    read().mapNotNull { it.deliver(it.token, now) }.forEach { t ->
                        record(t) { it.copy(received = received, mode = mode) }
                        save(t)
                    }
                }
            }
            "later" -> if (task.ringing) save(task.snooze(SystemClock.elapsedRealtime(), System.currentTimeMillis()))
            "stop", "timeout", "once" -> if (task.ringing) {
                if (task.hourMinute == null) db.records().remove(id)
                else { replaceAlarm(task, task.copy(enabled = task.days.isNotEmpty())); return }
            }
        }
        publish()
    }
}

class Events : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val received = System.currentTimeMillis()
        val command = intent.action ?: return
        val engine = context.applicationContext as Engine
        if (command.contains("/")) engine.consumeColdStart()
        if (command.startsWith("due/")) engine.bridgeWakeup()
        val pending = goAsync()
        engine.submit {
            try { handle(command, received, intent.getStringExtra("mode")) } finally { pending.finish() }
        }
    }
}
