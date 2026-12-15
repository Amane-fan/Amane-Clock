package com.amane.clock

import android.content.*
import androidx.compose.ui.Modifier
import android.media.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

val Context.preferences by preferencesDataStore("preferences")
val configKey = stringPreferencesKey("config")
data class Config(val tone: String = "", val quick: Long = 300000, val key: String = "volume", val boot: Int = -1)

fun Engine.configure(value: Config) {
    config = value
    submit { runBlocking { preferences.edit { it[configKey] = json.toJson(value) } } }
}

@Composable
fun <T> Choices(title: String, choices: Map<T, String>, current: T, select: (T) -> Unit) {
    Text(title)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        choices.forEach { (key, label) -> FilterChip(current == key, { select(key) }, { Text(label) }) }
    }
}

@Composable
fun Tone(model: ClockModel, now: Long) {
    val engine = model.engine
    var show by remember { mutableStateOf(false) }
    TextButton({ show = !show }) { Text("提醒设置 · 贪睡 ${model.snoozeMinutes} 分钟") }
    if (show) {
        Row { Text("同时振动"); Switch(model.vibration, { model.vibration = it }) }
        Choices("响铃", mapOf(-1 to "默认", -2 to "一次", 0 to "持续", 1 to "1 分", 3 to "3 分", 5 to "5 分", 10 to "10 分"),
            model.minutes) { model.minutes = it }
        Choices("贪睡", (1..30).associateWith { "$it 分" }, model.snoozeMinutes) { model.snoozeMinutes = it }
        Choices("音量键", mapOf("volume" to "音量", "stop" to "关闭", "later" to "贪睡", "mute" to "停声"),
            engine.config.key) { engine.configure(engine.config.copy(key = it)) }
    }
    val audio = engine.getSystemService(AudioManager::class.java)
    val devices = remember(now / 1000) { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
    val candidate = devices.firstOrNull { it.headset(engine) }
    val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    Text("候选 · ${candidate?.productName ?: "未确认耳机"}  /  媒体 $volume%")
    Text(engine.outputInfo)
    val local = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runCatching {
            engine.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            engine.configure(engine.config.copy(tone = uri.toString()))
        }.onFailure { engine.warning = "无法保留访问权限，请重新选择" }
    }
    val system = rememberLauncherForActivityResult(StartActivityForResult()) {
        it.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)?.let { uri ->
            engine.configure(engine.config.copy(tone = uri.toString()))
        }
    }
    DisposableEffect(Unit) { onDispose { engine.stopPreview() } }
    Row {
        TextButton({ system.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)) }) { Text("系统铃声") }
        TextButton({ local.launch(arrayOf("audio/*")) }) { Text("本地音频") }
        TextButton({
            if (engine.preview != null) engine.stopPreview()
            else if (engine.tasks.none { it.ringing }) {
                engine.preview = Sound(engine, model.draft()).also { it.start() }
                engine.main.postDelayed(engine.previewTimeout, 15000)
            }
        }) { Text(if (engine.preview == null) "立即试听" else "停止试听") }
    }
}
