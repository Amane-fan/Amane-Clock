package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

fun ClockModel.startTimer(source: Task) {
    engine.submit {
        val started = begin(source)
        main.post {
            focusId = started.id
            isAddingTimer = false
            open(Page.TIMER)
        }
    }
}

fun ClockModel.saveTemplate() {
    val task = draft().let { it.copy(id = original?.id ?: it.id) }
    engine.submit {
        db.records().put(Entry("template:" + task.id, json.toJson(task)))
        publish()
    }
}

@Composable
fun Templates(model: ClockModel) {
    val engine = model.engine
    Header("计时模板", model::back) {
        TextButton({ model.open(Page.TEMPLATE_EDIT) }) { Text("＋ 新建") }
    }
    if (engine.templates.isEmpty()) Text("还没有模板，可在这里新建或保存当前计时配置。")
    engine.templates.forEach { task ->
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(task.name, style = MaterialTheme.typography.titleMedium)
                Text(durationText(task.duration) + if (task.privateOnly) " · 仅耳机响铃" else "")
                Row {
                    Button({ model.startTimer(task) }) { Text("启动") }
                    TextButton({ model.open(Page.TEMPLATE_EDIT, task) }) { Text("编辑") }
                    TextButton({
                        engine.submit { db.records().remove("template:" + task.id); publish() }
                    }) { Text("删除") }
                }
            }
        }
    }
}
