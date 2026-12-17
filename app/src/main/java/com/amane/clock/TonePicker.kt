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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ToneChoice(val name: String, val uri: String)

fun ClockModel.preview(uri: String) {
    if (engine.tasks.any { it.ringing }) return
    engine.stopPreview()
    val outputs = engine.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val sample = draft().previewTone(uri, outputs.any { it.headset(engine) })
    engine.preview = Sound(engine, sample).also { it.start() }
    engine.main.postDelayed(engine.previewTimeout, 15000)
}

@Composable
fun TonePicker(model: ClockModel, motion: Modifier, dismiss: () -> Unit) {
    val engine = model.engine
    var chosen by remember { mutableStateOf(model.editor.selectedTone) }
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
                if (engine.preview != null) engine.stopPreview() else model.preview(chosen)
            }, Modifier.pressFeedback(choices?.any { it.uri == chosen } == true).fillMaxWidth(), enabled = choices?.any { it.uri == chosen } == true) {
                Text(if (engine.preview == null) "试听" else "停止试听")
            }
        }
    }, confirmButton = {
        TextButton({ model.editor.selectedTone = chosen; dismiss() },
            Modifier.pressFeedback(choices?.any { it.uri == chosen } == true), enabled = choices?.any { it.uri == chosen } == true) { Text("使用铃声") }
    }, dismissButton = { TextButton(dismiss, Modifier.pressFeedback()) { Text("取消") } })
}
