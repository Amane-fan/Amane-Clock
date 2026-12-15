package com.amane.clock

import android.content.*
import android.media.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

val Context.preferences by preferencesDataStore("preferences")
val configKey = stringPreferencesKey("config")
data class Config(val tone: String = "", val quick: Long = 300000)

fun Engine.configure(value: Config) {
    config = value
    submit { runBlocking { preferences.edit { it[configKey] = json.toJson(value) } } }
}

@Composable
fun Tone(model: ClockModel, now: Long) {
    val engine = model.engine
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
