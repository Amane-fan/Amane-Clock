package com.amane.clock

import android.os.Bundle
import android.os.SystemClock.elapsedRealtime
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class ClockModel(application: android.app.Application) : androidx.lifecycle.AndroidViewModel(application) {
    val engine = application as Engine
    var selectedTone by mutableStateOf<String?>(null)
    fun loadReminder(t: Task) {
        privateOnly = t.privateOnly
        minutes = t.minutes
        snoozeMinutes = t.snoozeMinutes
        vibration = t.vibration
        selectedTone = t.tone
    }
    var name by mutableStateOf("")
    fun act(t: Task, op: String) = engine.submit { handle("$op/${t.id}/${t.token}") }
    var privateOnly by mutableStateOf(false)
    var minutes by mutableIntStateOf(-1)
    var snoozeMinutes by mutableIntStateOf(5)
    var vibration by mutableStateOf(false)
    var seconds by mutableIntStateOf(10)
    fun draft() = countdown(name.ifBlank { "倒计时" }, seconds * 1000L, elapsedRealtime(), System.currentTimeMillis())
        .copy(privateOnly = privateOnly, tone = selectedTone ?: engine.config.tone, minutes = minutes, snoozeMinutes = snoozeMinutes, vibration = vibration)
    fun start(ms: Long = seconds * 1000L) {
        if (ms <= 0) return
        val t = draft().copy(duration = ms, deadline = elapsedRealtime() + ms, end = System.currentTimeMillis() + ms)
        engine.configure(engine.config.copy(tone = t.tone))
        engine.submit { begin(t) }
    }
}

class MainActivity : ReminderActivity() {
    private val model by viewModels<ClockModel>()
    override fun onStop() {
        model.engine.stopPreview()
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Sakura(model.engine.config) {
                Home(model)
            }
        }
    }
}

@Composable
fun Home(model: ClockModel) {
    val bluetooth = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    if (android.os.Build.VERSION.SDK_INT >= 31 && model.engine.checkSelfPermission(
        android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        LaunchedEffect(Unit) { bluetooth.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }
    }
    var tab by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = elapsedRealtime()

            delay(200)
        }
    }
    val alerts = model.engine.tasks.filter { it.ringing }
    if (alerts.isNotEmpty()) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().padding(24.dp)) {
                Text("时间到了", fontSize = 32.sp)
                Alerts(model, alerts)
            }
        }
        return
    }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf("倒计时", "闹钟").forEachIndexed { i, label ->
                NavigationBarItem(tab == i, { tab = i }, { Text(label) })
            }
        }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Branding(model.engine, model.engine.tasks.timers().isEmpty()) }
            item { Checks(model.engine) }
            if (tab == 0) item {
                val timers = model.engine.tasks.timers()
                if (timers.isNotEmpty()) {
                    val pages = rememberPagerState { timers.size }
                    Text("${pages.currentPage + 1} / ${timers.size} · 左右切换")
                    HorizontalPager(pages, key = { timers[it].id }) { i ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Controls(model, timers[i], now)
                        }
                    }
                }
                OutlinedTextField(model.name, { model.name = it.take(32) },
                    label = { Text("计时名称") }, singleLine = true)
                Wheels(model.seconds) { model.seconds = it }
                Row {
                    val quick = model.engine.config.quick
                    TextButton({ model.start(quick) }) { Text("快捷 " + durationText(quick)) }
                    TextButton({ model.engine.configure(model.engine.config.copy(quick = model.seconds * 1000L)) },
                        enabled = model.seconds > 0) { Text("设为快捷") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("仅耳机响铃  ")
                    Switch(model.privateOnly, {
                        model.privateOnly = it
                        if (it && android.os.Build.VERSION.SDK_INT >= 31)
                            bluetooth.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                    })
                }
                Button({ model.start() }, Modifier.fillMaxWidth().height(52.dp), enabled = model.seconds > 0) {
                    Text("开始计时  ·  " + durationText(model.seconds * 1000L))
                }
                Tone(model, now)
                Library(model)
            } else item { Alarms(remember { ClockModel(model.engine) }, now) }
        }
    }

}

abstract class ReminderActivity : ComponentActivity() {
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val engine = application as Engine
        val t = engine.tasks.firstOrNull { it.ringing }
        val op = engine.config.key
        if (keyCode !in listOf(24, 25) || t == null || op == "volume") return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            if (op == "mute") engine.mute?.invoke()
            else engine.submit { handle("$op/${t.id}/${t.token}") }
        }
        return true
    }
}

class RingActivity : ReminderActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ClockModel(application as Engine)
        setContent {
            val rows = model.engine.tasks.filter { it.ringing }
            LaunchedEffect(rows) { if (rows.isEmpty()) finish() }
            Sakura(model.engine.config) { Surface(Modifier.fillMaxSize()) {
                Column(Modifier.systemBarsPadding().padding(24.dp)) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.amane), null, Modifier.size(104.dp))
                    Text("时间到了", fontSize = 32.sp)
                    Alerts(model, rows)
                }
                }
            }
        }
    }
}

@Composable
fun Alerts(model: ClockModel, rows: List<Task>) {
    LazyColumn(Modifier.heightIn(max = 540.dp)) {
        items(rows.size, key = { rows[it].token }) { i ->
            val t = rows[i]
            var slide by remember { mutableFloatStateOf(0f) }
            Text(t.name, style = MaterialTheme.typography.titleLarge)
            Button({ model.act(t, "later") }) { Text("贪睡 ${t.snoozeMinutes} 分钟") }
            Text("向右滑动关闭")
            Slider(slide, { slide = it }, onValueChangeFinished = {
                if (slide > 0.86f) model.act(t, "stop")
                slide = 0f
            })
        }
    }
}

fun timeText(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("HH:mm:ss"))

fun durationText(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}

@Composable
fun Dial(task: Task, now: Long) {
    val left = task.left(now)
    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(progress = { (left.toFloat() / task.duration).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(), strokeWidth = 9.dp,
            trackColor = MaterialTheme.colorScheme.secondaryContainer)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(task.name, maxLines = 1)
            Text(durationText(left), fontSize = 38.sp)
            Text(if (task.paused != null) "已暂停" else "预计 " + timeText(task.end) + " 结束")
        }
    }
}
