package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import java.time.ZonedDateTime
import kotlinx.coroutines.delay

@Composable
fun wallClock(): ZonedDateTime {
    val time by produceState(ZonedDateTime.now()) {
        while (true) {
            delay(1000)
            value = ZonedDateTime.now()
        }
    }
    return time
}

@Composable
private fun Name(model: ClockModel, fallback: String) {
    var input by remember { mutableStateOf<String?>(null) }
    TextButton({ input = model.name }) { Text(model.name.ifBlank { "${fallback}名称（可选）" } + "  ✎") }
    input?.let { value ->
        AlertDialog({ input = null }, title = { Text("名称") }, text = {
            OutlinedTextField(value, { input = it.take(32) }, singleLine = true, placeholder = { Text(fallback) })
        }, confirmButton = {
            TextButton({ model.name = value; input = null }) { Text("确定") }
        }, dismissButton = { TextButton({ input = null }) { Text("取消") } })
    }
}

private object TimerWheelSlot

@Composable
fun TimerEditor(model: ClockModel, modifier: Modifier, warning: String) {
    Layout(modifier = modifier.padding(bottom = 8.dp), content = {
        if (warning.isNotBlank()) Text(warning)
        Checks(model.engine, false)
        Editor(model, Page.TIMER, Modifier.layoutId(TimerWheelSlot))
    }) { children, constraints ->
        // 滚动容器把视口高度作为最小高度，先量其余控件，再将余量分给五行。
        val gap = 8.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val wheel = children.indexOfFirst { it.layoutId === TimerWheelSlot }
        val measured = children.mapIndexed { i, child -> if (i == wheel) null else child.measure(loose) }
        val fixed = measured.sumOf { it?.height ?: 0 } + gap * (children.size - 1)
        val height = maxOf(230.dp.roundToPx(), constraints.minHeight - fixed)
        val picker = children[wheel].measure(loose.copy(minHeight = height, maxHeight = height))
        layout(constraints.maxWidth, fixed + height) {
            var y = 0
            measured.forEach { item ->
                val row = item ?: picker
                row.placeRelative((constraints.maxWidth - row.width) / 2, y)
                y += row.height + gap
            }
        }
    }
}

@Composable
fun Editor(model: ClockModel, page: Page, wheelModifier: Modifier = Modifier) {
    val engine = model.engine
    val old = model.original
    val alarm = page == Page.ALARM_EDIT
    val timer = page == Page.TIMER
    val back = { model.back(); model.isAddingTimer = false }
    var saving by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { visible = false } }
    if (alarm && old != null && !saving) {
        val current = engine.tasks.firstOrNull { it.id == old.id }
        if (current?.token != old.token) {
            AlertDialog(back, title = { Text("闹钟状态已变化") },
                text = { Text("原日程已更新。继续编辑会保留草稿，保存时替换当前日程。") },
                confirmButton = {
                    if (current != null) TextButton({ model.original = current }) { Text("继续编辑") }
                }, dismissButton = { TextButton(back) { Text("返回列表") } })
        }
    }
    val title = when {
        timer -> "倒计时"
        alarm -> if (old == null) "新建闹钟" else "编辑闹钟"
        else -> if (old == null) "新建模板" else "编辑模板"
    }
    Header(title, if (timer && !model.isAddingTimer) null else back) {
        if (timer) TextButton({ model.open(Page.TEMPLATES) }) { Text("模板") }
        if (alarm && old != null) DeleteAlarm(engine, old, back)
    }
    Name(model, if (alarm) "闹钟" else "倒计时")
    // 重新进入空闲页时，小组件可能已经启动过另一份模板。
    val initial = if (timer && !model.isAddingTimer) engine.config.lastSeconds else model.seconds
    val selection = Wheels(initial, alarm, wheelModifier)
    val (seconds, moving) = selection.value
    SideEffect { model.seconds = seconds }
    val now = wallClock()
    if (alarm) {
        val next = remember(seconds, model.days, now.toEpochSecond() / 60, now.zone) {
            model.draft().copy(hourMinute = seconds / 60, days = model.days).next(now)
        }
        Text(untilAlarm(now, next), color = MaterialTheme.colorScheme.primary)
        RepeatPicker(model)
    } else {
        Text("预计 ${endLabel(now, seconds)} 结束", color = MaterialTheme.colorScheme.primary)
    }
    ReminderCard(model) { enabled ->
        if (old == null && (timer || alarm)) {
            val config = engine.config
            engine.configure(if (alarm) config.copy(alarmPrivate = enabled) else config.copy(timerPrivate = enabled))
        }
    }
    val ready = !saving && !moving && (alarm || seconds > 0)
    // 点击与重组可能相隔一帧，提交前再核对所有列和草稿。
    fun canSubmit() = ready && !saving && selection.value == WheelSelection(seconds, false) && model.seconds == seconds
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (timer) OutlinedButton({ if (canSubmit()) { model.saveTemplate(); model.open(Page.TEMPLATES) } },
            Modifier.heightIn(min = 52.dp), enabled = ready) { Text("保存为模板") }
        Button({
            if (!canSubmit()) return@Button
            val task = model.draft()
            when {
                timer -> {
                    engine.configure(engine.config.copy(tone = task.tone))
                    model.startTimer(task)
                }
                alarm -> {
                    val updated = task.copy(id = old?.id ?: task.id, name = model.name.ifBlank { "闹钟" },
                        hourMinute = seconds / 60, days = model.days, enabled = old?.enabled ?: true)
                    saving = true
                    engine.submit {
                        var saved = false
                        try {
                            saved = replaceAlarm(old, updated)
                        } finally {
                            main.post {
                                saving = false
                                if (saved && visible && model.page == page && model.original == old) back()
                            }
                        }
                    }
                }
                else -> { model.saveTemplate(); model.back() }
            }
        }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = ready) {
            Text(if (timer) "开始计时" else "保存")
        }
    }
}
