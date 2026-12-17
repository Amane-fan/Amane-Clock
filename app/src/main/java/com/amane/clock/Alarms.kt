package com.amane.clock

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import java.time.*

private val rules = mapOf("" to "仅一次", "1234567" to "每天", "12345" to "工作日", "67" to "周末")
private const val week = "一二三四五六日"

private fun String.normalizedDays() = toSortedSet().joinToString("")

private fun rule(days: String): String {
    val sorted = days.normalizedDays()
    return rules[sorted] ?: "周" + sorted.map { week[it - '1'] }.joinToString("、")
}

fun untilAlarm(now: ZonedDateTime, next: ZonedDateTime): String {
    val minutes = Duration.between(now, next).toMinutes()
    val left = if (minutes < 1) "不到 1 分钟" else "${minutes / 60} 小时 ${minutes % 60} 分钟"
    return "周${week[next.dayOfWeek.value - 1]} %02d:%02d · ${left}后响铃".format(next.hour, next.minute)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlarmList(model: ClockModel, data: PageData) {
    val engine = model.engine
    val alarms = data.alarms
    val add = { model.open(Page.ALARM_EDIT) }
    var deleting by remember { mutableStateOf<Task?>(null) }
    Header("闹钟") { FilledIconButton(add, Modifier.pressFeedback()) { Text("＋", fontSize = 22.sp) } }
    if (alarms.isEmpty()) {
        Spacer(Modifier.height(56.dp))
        Image(painterResource(R.drawable.amane_small), "天音", Modifier.size(160.dp))
        Text("还没有闹钟")
        Button(add, Modifier.pressFeedback()) { Text("添加闹钟") }
        return
    }
    AlarmSummary(data.next)
    alarms.forEach { task ->
        val minutes = requireNotNull(task.hourMinute)
        ElevatedCard(Modifier.fillMaxWidth().alpha(if (task.enabled) 1f else .58f)) {
            Row(Modifier.fillMaxWidth().combinedClickable(
                onLongClick = { deleting = task },
                onClick = { model.open(Page.ALARM_EDIT, task) }).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("%02d:%02d".format(minutes / 60, minutes % 60), fontSize = 36.sp)
                    Text(task.name + " · " + rule(task.days))
                }
                Switch(model.alarmChoices[task.id] ?: task.enabled, { model.toggleAlarm(task, it) })
            }
        }
    }
    PopupValue(deleting) { task, motion -> ConfirmDelete(engine, task, motion, { deleting = null }) }
}

@Composable
private fun AlarmSummary(next: Task?) {
    val now = wallClock()
    Text(if (next == null) "暂无开启的闹钟" else untilAlarm(now, Instant.ofEpochMilli(next.end).atZone(now.zone)),
        color = MaterialTheme.colorScheme.primary)
}

@Composable
fun DeleteAlarm(engine: Engine, task: Task, back: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    TextButton({ confirm = true }, Modifier.pressFeedback()) { Text("删除") }
    MotionPopup(confirm) { motion -> ConfirmDelete(engine, task, motion, { confirm = false }, back) }
}

@Composable
private fun ConfirmDelete(engine: Engine, task: Task, motion: Modifier, close: () -> Unit, done: () -> Unit = {}) {
    AlertDialog(close, modifier = motion, title = { Text("删除「${task.name}」？") }, confirmButton = {
        TextButton({ engine.submit { replaceAlarm(task, null) }; close(); done() }, Modifier.pressFeedback()) { Text("删除") }
    }, dismissButton = { TextButton(close, Modifier.pressFeedback()) { Text("取消") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatPicker(model: ClockModel) {
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }, Modifier.pressFeedback().fillMaxWidth()) { Text("重复   ·   ${rule(model.editor.days)}   ›") }
    MotionPopup(show) { motion ->
        var days by remember { mutableStateOf(model.editor.days.normalizedDays()) }
        var custom by remember { mutableStateOf(days !in rules) }
        ModalBottomSheet(modifier = motion, onDismissRequest = { show = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                rules.forEach { (value, label) ->
                    TextButton({ days = value; custom = false }, Modifier.pressFeedback().fillMaxWidth()) {
                        Text(if (!custom && value == days) "✓  $label" else label)
                    }
                }
                TextButton({ custom = true }, Modifier.pressFeedback().fillMaxWidth()) { Text(if (custom) "✓  自定义" else "自定义") }
                if (custom) Row {
                    week.forEachIndexed { i, label ->
                        val day = '1' + i
                        val selected = day in days
                        Surface(onClick = { days = if (selected) days.replace(day.toString(), "") else days + day },
                            modifier = Modifier.pressFeedback().weight(1f), shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) { Text(label.toString()) }
                        }
                    }
                }
                val valid = !custom || days.isNotEmpty()
                Button({ model.editor.days = days.normalizedDays(); show = false },
                    Modifier.pressFeedback(valid).fillMaxWidth(), enabled = valid) { Text("确定") }
            }
        }
    }
}

// 同一闹钟仅保留最新意图，下一次改选必须沿用上次成功发布的新令牌。
fun ClockModel.toggleAlarm(task: Task, enabled: Boolean) {
    if (alarmChoices.put(task.id, enabled) != null) return
    engine.submit {
        var saved = false
        try {
            saved = replaceAlarm(task, task.copy(enabled = enabled))
        } finally {
            main.post {
                val latest = alarmChoices.remove(task.id)
                val current = tasks.find { it.id == task.id }
                if (saved && current != null && !current.ringing && latest != null && latest != current.enabled) {
                    toggleAlarm(current, latest)
                }
            }
        }
    }
}
