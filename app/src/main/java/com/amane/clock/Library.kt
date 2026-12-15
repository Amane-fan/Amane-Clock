package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun Library(model: ClockModel) {
    val engine = model.engine
    var editing by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(false) }
    TextButton({
        val t = model.draft().let { it.copy(id = editing ?: it.id) }
        engine.submit {
            db.records().put(Entry("template:" + t.id, json.toJson(t)))
            publish()
        }
        editing = null
    }, enabled = model.seconds > 0) { Text(if (editing == null) "保存为模板" else "更新模板") }
    engine.templates.forEach { t ->
        Text(t.name + " · " + durationText(t.duration))
        Row {
            TextButton({ engine.submit { begin(t) } }) { Text("启动") }
            TextButton({
                editing = t.id
                model.name = t.name
                model.seconds = (t.duration / 1000).toInt()
                model.privateOnly = t.privateOnly
                model.minutes = t.minutes
                model.vibration = t.vibration
                model.snoozeMinutes = t.snoozeMinutes
                engine.configure(engine.config.copy(tone = t.tone))
            }) { Text("编辑") }
            TextButton({
                editing = null
                engine.submit { db.records().remove("template:" + t.id); publish() }
            }) { Text("删除") }
        }
    }
    TextButton({ history = !history }) { Text("计时历史") }
    if (history) engine.history.forEach { t ->
        TextButton({ engine.submit { begin(t) } }) { Text("再次开始 · ${t.name} ${durationText(t.duration)}") }
    }
}
