package com.amane.clock

import android.media.AudioManager
import android.media.RingtoneManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import android.content.res.AssetFileDescriptor

private data class ToneChoice(val name: String, val uri: String)

internal val Engine.previewing get() = preview != null || preparing != null

internal fun Engine.togglePreview(scope: CoroutineScope, reminder: Reminder) {
    if (previewing) return stopPreview()
    if (tasks.any { it.ringing }) return
    main.postDelayed(previewTimeout, 15000)
    preparing = scope.launch {
        var source: AssetFileDescriptor? = null
        try {
            val headphones = withContext(Dispatchers.IO) {
                val connected = getSystemService(AudioManager::class.java)
                    .getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.headset(this@togglePreview) }
                val uri = if (reminder.tone.isEmpty()) android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI
                    else android.net.Uri.parse(reminder.tone)
                source = requireNotNull(contentResolver.openAssetFileDescriptor(uri, "r"))
                connected
            }
            if (tasks.none { it.ringing }) {
                val sample = countdown("试听", 15000, 0, 0).copy(privateOnly = reminder.privateOnly,
                    minutes = reminder.minutes, vibration = reminder.vibration).previewTone(reminder.tone, headphones)
                preview = Sound(this@togglePreview, sample, source)
                source = null
                preview?.start()

            }
        } catch (error: Exception) {
            if (isActive) {
                warning = "试听失败，请检查输出或重新选择铃声"
                stopPreview()
            }
        } finally {
            runCatching { source?.close() }
            if (preparing === coroutineContext[Job]) preparing = null
        }
    }
}

@Composable
fun TonePicker(engine: Engine, reminder: Reminder, motion: Modifier, select: (String) -> Unit, dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(reminder.tone) }
    val choices by produceState<List<ToneChoice>?>(null, engine) {
        value = withContext(Dispatchers.IO) {
            val manager = RingtoneManager(engine)
            manager.setType(RingtoneManager.TYPE_ALARM)
            val available = runCatching {
                manager.cursor.use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                            val uri = manager.getRingtoneUri(cursor.position) ?: continue
                            add(ToneChoice(title ?: "闹钟铃声", uri.toString()))
                        }
                    }
                }
            }.getOrDefault(emptyList())
            listOf(ToneChoice("系统默认闹钟", "")) + available
        }
    }
    DisposableEffect(engine) { onDispose { engine.stopPreview() } }
    val available = choices?.any { it.uri == chosen } == true
    AlertDialog(modifier = motion, onDismissRequest = dismiss, title = { Text("系统铃声") }, text = {
        Column {
            Text("点选不会播放，点击试听检查输出。")
            if (choices == null) LinearProgressIndicator()
            if (choices?.size == 1) Text("未读到其他系统铃声，可使用本地音频。")
            LazyColumn(Modifier.weight(1f, fill = false)) {
                val tones = choices.orEmpty()
                items(tones.size) { index ->
                    val tone = tones[index]
                    Surface(modifier = Modifier.pressFeedback(), onClick = {
                        engine.stopPreview()
                        chosen = tone.uri
                    }) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(chosen == tone.uri, null)
                            Text(tone.name, Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
            if (engine.warning.isNotBlank()) Text(engine.warning)
            FilledTonalButton({
                engine.togglePreview(scope, reminder.copy(tone = chosen))
            }, Modifier.pressFeedback(available).fillMaxWidth(), enabled = available) {
                Text(if (!engine.previewing) "试听" else "停止试听")
            }
        }
    }, confirmButton = {
        TextButton({ select(chosen); dismiss() },
            Modifier.pressFeedback(available), enabled = available) { Text("使用铃声") }
    }, dismissButton = { TextButton(dismiss, Modifier.pressFeedback()) { Text("取消") } })
}
