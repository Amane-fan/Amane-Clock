package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

fun ClockModel.startTimer(source: Task) {
    val origin = page
    val draft = session.timer
    submission.submit(engine, { begin(source, rememberTone = origin == Page.TIMER) }) { started ->
        focusId = started.id
        if (session.timer === draft) newTimer(false)
        if (origin == Page.TEMPLATES && page == origin) open(Page.TIMER)
    }
}

fun ClockModel.saveTemplate() {
    val origin = page
    val input = editor
    val task = draft().let { it.copy(id = input.original?.id ?: it.id) }
    submission.submit(engine, {
        val library = db.runInTransaction(java.util.concurrent.Callable {
            db.records().put(Entry("template:" + task.id, json.toJson(task)))
            saved("template:")
        })
        main.post { templates = library }
        submit { updateWidgets(read(), library) }
    }) {
        if (page == origin && editor === input) open(Page.TEMPLATES)
    }
}

@Composable
fun Templates(model: ClockModel) {
    val engine = model.engine
    val ready = !model.submission.busy
    if (!ready) LinearProgressIndicator()
    Header("计时模板", model::back) {
        TextButton({ model.open(Page.TEMPLATE_EDIT) }, Modifier.pressFeedback()) { Text("＋ 新建") }
    }
    if (engine.templates.isEmpty()) Text("还没有模板，可在这里新建或保存当前计时配置。")
    engine.templates.forEach { task ->
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(task.name, style = MaterialTheme.typography.titleMedium)
                Text(durationText(task.duration) + if (task.privateOnly) " · 仅耳机响铃" else "")
                Row {
                    Button({ model.startTimer(task) }, Modifier.pressFeedback(ready), enabled = ready) { Text("启动") }
                    TextButton({ model.open(Page.TEMPLATE_EDIT, task) }, Modifier.pressFeedback()) { Text("编辑") }
                    TextButton({
                        engine.submit { db.records().remove("template:" + task.id); publish() }
                    }, Modifier.pressFeedback()) { Text("删除") }
                }
            }
        }
    }
}
