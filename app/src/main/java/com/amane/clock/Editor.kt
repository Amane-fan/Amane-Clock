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
    val active = LocalPageActive.current
    val time by produceState(ZonedDateTime.now(), active) {
        if (active) value = ZonedDateTime.now()
        while (active) {
            delay(1000)
            value = ZonedDateTime.now()
        }
    }
    return time
}

@Composable
private fun Name(model: ClockModel, fallback: String) {
    var input by remember { mutableStateOf<String?>(null) }
    TextButton({ input = model.editor.name }, Modifier.pressFeedback()) { Text(model.editor.name.ifBlank { "${fallback}名称（可选）" } + "  ✎") }
    PopupValue(input) { value, motion ->
        AlertDialog({ input = null }, modifier = motion, title = { Text("名称") }, text = {
            OutlinedTextField(value, { input = it.take(32) }, singleLine = true, placeholder = { Text(fallback) })
        }, confirmButton = {
            TextButton({ model.editor.name = value; input = null }, Modifier.pressFeedback()) { Text("确定") }
        }, dismissButton = { TextButton({ input = null }, Modifier.pressFeedback()) { Text("取消") } })
    }
}

private object TimerWheelSlot

@Composable
fun TimerEditor(model: ClockModel, modifier: Modifier) {
    Layout(modifier = modifier.padding(bottom = 8.dp), content = {
        Checks(model.engine, false)
        // 滚轮从当前草稿恢复整格值，避免复用上一次提交或甩动中的位置。
        CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
            Editor(model, Page.TIMER, Modifier.layoutId(TimerWheelSlot))
        }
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
    val input = model.editor
    val old = input.original
    val alarm = page == Page.ALARM_EDIT
    val timer = page == Page.TIMER
    val back = { if (timer) model.newTimer(false) else model.back() }
    val saving = model.submission.busy
    if (alarm && old != null && !saving) {
        val current = engine.tasks.firstOrNull { it.id == old.id }
        MotionPopup(current?.token != old.token) { motion ->
            AlertDialog(back, modifier = motion, title = { Text("闹钟状态已变化") },
                text = { Text("原日程已更新。继续编辑会保留草稿，保存时替换当前日程。") },
                confirmButton = {
                    if (current != null) TextButton({ input.original = current }, Modifier.pressFeedback()) { Text("继续编辑") }
                }, dismissButton = { TextButton(back, Modifier.pressFeedback()) { Text("返回列表") } })
        }
    }
    val title = when {
        timer -> "倒计时"
        alarm -> if (old == null) "新建闹钟" else "编辑闹钟"
        else -> if (old == null) "新建模板" else "编辑模板"
    }
    Header(title, if (timer && !model.isAddingTimer) null else back) {
        if (timer) TextButton({ model.open(Page.TEMPLATES) }, Modifier.pressFeedback()) { Text("模板") }
        if (alarm && old != null) DeleteAlarm(engine, old, back)
    }
    Name(model, if (alarm) "闹钟" else "倒计时")
    val selection = key(input) { Wheels(input.seconds, alarm, wheelModifier) }
    val (seconds, moving) = selection.value
    SideEffect { input.seconds = seconds }
    val now = wallClock()
    if (alarm) {
        val next = remember(seconds, input.days, now.toEpochSecond() / 60, now.zone) {
            model.draft().copy(hourMinute = seconds / 60, days = input.days).next(now)
        }
        Text(untilAlarm(now, next), color = MaterialTheme.colorScheme.primary)
        RepeatPicker(model)
    } else {
        Text("预计 ${endLabel(now, seconds)} 结束", color = MaterialTheme.colorScheme.primary)
    }
    val useDefault = old == null && (timer || alarm)
    if (useDefault) {
        val privateOnly = if (alarm) engine.config.alarmPrivate else engine.config.timerPrivate
        LaunchedEffect(input, privateOnly) { input.privateOnly = privateOnly }
    }
    ReminderCard(model) { enabled ->
        if (useDefault) engine.configure {
            if (alarm) it.copy(alarmPrivate = enabled) else it.copy(timerPrivate = enabled)
        }
    }
    val ready = !saving && !moving && (alarm || seconds > 0)
    // 点击与重组可能相隔一帧，提交前再核对所有列和草稿。
    fun canSubmit() = ready && model.page == page && model.editor === input &&
        selection.value == WheelSelection(seconds, false) && input.seconds == seconds
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (timer) OutlinedButton({ if (canSubmit()) { model.saveTemplate() } },
            Modifier.pressFeedback(ready).heightIn(min = 52.dp), enabled = ready) { Text("保存为模板") }
        Button({
            if (!canSubmit()) return@Button
            val task = model.draft()
            when {
                timer -> model.startTimer(task)
                alarm -> {
                    val updated = task.copy(id = old?.id ?: task.id, name = input.name.ifBlank { "闹钟" },
                        hourMinute = seconds / 60, days = input.days, enabled = old?.enabled ?: true)
                    model.submission.submit(engine, { replaceAlarm(old, updated) }) { saved ->
                        if (saved && model.page == page && model.editor === input) back()
                    }
                }
                else -> model.saveTemplate()
            }
        }, Modifier.pressFeedback(ready).weight(1f).heightIn(min = 52.dp), enabled = ready) {
            Text(if (saving) "处理中…" else if (timer) "开始计时" else "保存")
        }
    }
}
