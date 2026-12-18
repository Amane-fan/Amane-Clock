package com.amane.clock

import android.content.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.*
import kotlinx.coroutines.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore

internal const val PREFERENCES_NAME = "preferences"
val Context.preferences by preferencesDataStore(PREFERENCES_NAME)
val configKey = stringPreferencesKey("config")


// 仅缓存开屏所需字段，冷启动无需先初始化整个 DataStore 和 JSON 解析器。
private val Engine.launchPrefs get() = getSharedPreferences("launch", Context.MODE_PRIVATE)

internal fun Engine.cachedAppearance(): Config? = with(launchPrefs) {
    if (!contains("splash")) return null
    Config(splash = getBoolean("splash", true), theme = getString("theme", "system") ?: "system",
        dynamic = getBoolean("dynamic", false), color = getString("color", "") ?: "")
}

internal fun Engine.persistConfig(value: Config) {
    val cached = cachedAppearance()
    val changed = cached == null || cached.splash != value.splash || cached.theme != value.theme ||
        cached.dynamic != value.dynamic || cached.color != value.color
    // 写入期间进程若退出，下次从权威配置恢复，避免使用过期的开屏开关。
    if (changed && cached != null) launchPrefs.edit().clear().commit()
    runBlocking { preferences.edit { it[configKey] = json.toJson(value) } }
    if (changed) launchPrefs.edit().putBoolean("splash", value.splash)
        .putString("theme", value.theme).putBoolean("dynamic", value.dynamic)
        .putString("color", value.color).apply()
}

private typealias UpdateReminder = ((Reminder) -> Reminder) -> Unit

private fun durationChoice(minutes: Int) = when (minutes) {
    -2 -> "播放一次" to "播放结束后停止"
    0 -> "持续响铃" to "不会自动超时"
    else -> "响铃 $minutes 分钟" to "指定时长"
}

private fun Reminder.durationLabel() = durationChoice(minutes).first

private const val protection = "不主动转到扬声器，无可用耳机时振动"

@Composable
fun ReminderCard(model: ClockModel) {
    val input = model.editor
    val engine = model.engine
    val value = input.reminder
    var show by remember(input) { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Setting("仅耳机响铃", protection, checked = value.privateOnly) {
            input.reminder = input.reminder.copy(privateOnly = !input.reminder.privateOnly)
        }
        HorizontalDivider()
        Setting("提醒设置", "${toneName(engine, value.tone)} · ${value.durationLabel()} · 贪睡 ${value.snoozeMinutes} 分钟",
            expand = true) { show = true }
    }
    val close = { engine.stopPreview(); show = false }
    Panel(show, close) {
        ReminderFields(engine, value, { show }, { input.reminder = it(input.reminder) }, close)
    }
}

@Composable
fun DefaultReminders(engine: Engine) {
    Text("只影响之后新建的任务。已打开的草稿、已有任务和模板保持原样。")
    var editing by remember { mutableStateOf<Boolean?>(null) }
    for (alarm in listOf(false, true)) key(alarm) {
        val value = if (alarm) engine.config.alarm else engine.config.timer
        val update: UpdateReminder = { change ->
            engine.configure { if (alarm) it.copy(alarm = change(it.alarm)) else it.copy(timer = change(it.timer)) }
        }
        Group(if (alarm) "闹钟" else "倒计时") {
            Setting("仅耳机响铃", protection, checked = value.privateOnly) {
                update { it.copy(privateOnly = !it.privateOnly) }
            }
            HorizontalDivider()
            Setting("提醒设置", "${toneName(engine, value.tone)} · ${if (value.vibration) "同时振动" else "不同时振动"} · " +
                "${value.durationLabel()} · 贪睡 ${value.snoozeMinutes} 分钟", expand = true) { editing = alarm }
        }
        val close = { engine.stopPreview(); editing = null }
        Panel(editing == alarm, close) { ReminderFields(engine, value, { editing == alarm }, update, close) }
    }
}

@Composable
private fun toneName(engine: Engine, tone: String): String {
    if (tone.isEmpty()) return "系统默认闹钟"
    val active = LocalPageActive.current
    return key(tone) {
        val name by produceState("读取铃声中…", tone, active) {
            if (!active || value != "读取铃声中…") return@produceState
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = android.net.Uri.parse(tone)
                    val resolver = engine.contentResolver
                    requireNotNull(resolver.openAssetFileDescriptor(uri, "r")).close()
                    val column = android.provider.OpenableColumns.DISPLAY_NAME
                    resolver.query(uri, arrayOf(column), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "已选铃声"
                }.getOrDefault("铃声不可用，请重新选择")
            }
        }
        name
    }
}

@Composable
private fun ReminderFields(engine: Engine, value: Reminder, visible: () -> Boolean,
                           update: UpdateReminder, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf<Job?>(null) }
    fun cancelCheck() {
        checking?.cancel()
        checking = null
    }
    val local = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        cancelCheck()
        if (uri != null && visible()) checking = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    engine.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    requireNotNull(engine.contentResolver.openAssetFileDescriptor(uri, "r")).close()
                }
                if (visible()) update { it.copy(tone = uri.toString()) }
            } catch (error: Exception) {
                if (isActive && visible()) engine.warning = "无法访问音频，请重新选择"
            } finally {
                if (checking === coroutineContext[Job]) checking = null
            }
        }
    }
    var choosing by remember { mutableStateOf(false) }
    MotionPopup(choosing) { motion ->
        TonePicker(engine, value, motion, { tone -> update { it.copy(tone = tone) } }) {
            engine.stopPreview()
            choosing = false
        }
    }
    DisposableEffect(engine) { onDispose { engine.stopPreview() } }
    if (checking != null) Text("正在检查音频，返回或重新选择会取消本次检查。")
    Text(toneName(engine, value.tone), style = MaterialTheme.typography.titleMedium)
    Row {
        TextButton({ cancelCheck(); engine.stopPreview(); choosing = true }, Modifier.pressFeedback().weight(1f)) { Text("系统铃声") }
        TextButton({
            cancelCheck()
            engine.stopPreview()
            runCatching { local.launch(arrayOf("audio/*")) }.onFailure { engine.warning = "无法打开文件选择器" }
        }, Modifier.pressFeedback().weight(1f)) { Text("本地音频") }
    }
    FilledTonalButton({ engine.togglePreview(scope, value) }, Modifier.fillMaxWidth().pressFeedback()) {
        Text(if (engine.previewing) "停止试听" else "试听 · 最长 15 秒")
    }
    Setting("同时振动", "仅控制正常发声时的振动。媒体静音、输出未知或播放失败时仍会振动。",
        checked = value.vibration) { update { it.copy(vibration = !it.vibration) } }
    var duration by remember { mutableStateOf(false) }
    Setting("响铃时长", value.durationLabel(), expand = true) { duration = true }
    MotionPopup(duration) { motion ->
        AlertDialog({ duration = false }, modifier = motion, title = { Text("响铃时长") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val times = (listOf(1, 3, 5, 10) + value.minutes).filter { it > 0 }.distinct().sorted()
                for (minutes in listOf(-2) + times + 0) {
                    val (label, description) = durationChoice(minutes)
                    Setting(label, description, selected = value.minutes == minutes) {
                        update { it.copy(minutes = minutes) }
                        duration = false
                    }
                }
            }
        }, confirmButton = { TextButton({ duration = false }, Modifier.pressFeedback()) { Text("取消") } })
    }
    var snooze by remember { mutableStateOf(false) }
    Setting("贪睡时长", "${value.snoozeMinutes} 分钟", expand = true) { snooze = true }
    MotionPopup(snooze) { motion ->
        val pager = rememberPagerState(value.snoozeMinutes - 1) { 30 }
        fun settled() = !pager.isScrollInProgress && pager.currentPageOffsetFraction == 0f
        AlertDialog({ snooze = false }, modifier = motion, title = { Text("贪睡时长") }, text = {
            VerticalPager(pager, Modifier.height(168.dp), pageSize = PageSize.Fixed(56.dp),
                contentPadding = PaddingValues(vertical = 56.dp)) { page ->
                val current = pager.currentPage == page
                Surface(Modifier.fillMaxSize().clickable { scope.launch { pager.animateScrollToPage(page) } },
                    color = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                    Box(contentAlignment = Alignment.Center) { Text("${page + 1} 分钟") }
                }
            }
        }, confirmButton = {
            TextButton({
                if (settled()) {
                    update { it.copy(snoozeMinutes = pager.currentPage + 1) }
                    snooze = false
                }
            }, Modifier.pressFeedback(settled()), enabled = settled()) { Text("确认") }
        }, dismissButton = { TextButton({ snooze = false }, Modifier.pressFeedback()) { Text("取消") } })
    }
    if (engine.warning.isNotBlank()) Text(engine.warning)
    Button({ if (checking == null) close() }, Modifier.pressFeedback(checking == null).fillMaxWidth(),
        enabled = checking == null) { Text(if (checking == null) "完成" else "等待音频检查…") }
}
