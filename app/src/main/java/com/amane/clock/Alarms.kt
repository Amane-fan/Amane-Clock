package com.amane.clock

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun Alarms(model: ClockModel, now: Long) {
    val engine = model.engine
    var editing by remember { mutableStateOf<Task?>(null) }
    var minutes by remember { mutableIntStateOf(480) }
    var days by remember { mutableStateOf("") }
    var keyboard by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("08:00") }
    var name by remember { mutableStateOf("") }
    var privateOnly by remember { mutableStateOf(false) }
    fun formatted(m: Int) = "%02d:%02d".format(m / 60, m % 60)
    val parsed = runCatching { LocalTime.parse(input, DateTimeFormatter.ISO_LOCAL_TIME).toSecondOfDay() / 60 }.getOrNull()
    if (keyboard) OutlinedTextField(input, { input = it }, label = { Text("时间 HH:mm") }, isError = parsed == null)
    else Wheels(minutes * 60, true) { minutes = it / 60 }
    TextButton({
        if (keyboard) minutes = parsed ?: minutes else input = formatted(minutes)
        keyboard = !keyboard
    }) { Text(if (keyboard) "使用滚轮" else "键盘输入") }
    OutlinedTextField(name, { name = it.take(32) }, label = { Text("闹钟名称") })
    Row(androidx.compose.ui.Modifier.horizontalScroll(rememberScrollState())) {
        mapOf("单次" to "", "每天" to "1234567", "工作日" to "12345", "周末" to "67").forEach { (label, value) ->
            FilterChip(days.toSet() == value.toSet(), { days = value }, { Text(label) })
        }
    }
    Row(androidx.compose.ui.Modifier.horizontalScroll(rememberScrollState())) {
        "一二三四五六日".forEachIndexed { i, c ->
            val day = (i + 1).toString()
            FilterChip(day in days, { days = if (day in days) days.replace(day, "") else days + day },
                { Text(c.toString()) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("仅耳机响铃")
        Switch(privateOnly, { privateOnly = it; model.privateOnly = it })
    }
    Tone(model, now)
    Button({
        val old = editing
        val t = model.draft().copy(id = old?.id ?: unique(), name = name.ifBlank { "闹钟" },
            privateOnly = privateOnly, hourMinute = if (keyboard) parsed else minutes, days = days)
        engine.submit { replaceAlarm(old, t) }
        editing = null
    }, enabled = !keyboard || parsed != null) { Text(if (editing == null) "添加闹钟" else "保存修改") }
    engine.tasks.filter { it.hourMinute != null }.forEach { t ->
        Text("${t.name} · ${formatted(t.hourMinute!!)} · ${t.days.ifEmpty { "单次" }}")
        Row {
            Switch(t.enabled, { engine.submit { replaceAlarm(t, t.copy(enabled = it)) } })
            TextButton({
                editing = t
                minutes = t.hourMinute!!
                input = formatted(minutes)
                name = t.name
                privateOnly = t.privateOnly
                model.privateOnly = privateOnly
                days = t.days
                model.minutes = t.minutes
                model.snoozeMinutes = t.snoozeMinutes
                model.vibration = t.vibration
                engine.configure(engine.config.copy(tone = t.tone))
            }) { Text("编辑") }
            TextButton({ engine.submit { replaceAlarm(t, null) }; editing = null }) { Text("删除") }
        }
    }
}
