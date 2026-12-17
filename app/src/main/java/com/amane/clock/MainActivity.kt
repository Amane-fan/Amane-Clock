package com.amane.clock

import android.os.Bundle
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.content.Intent
import android.os.SystemClock.elapsedRealtime
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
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
    val session = EditorSession()
    val submission = Submission()
    val alarmChoices = mutableStateMapOf<String, Boolean>()
    val editor get() = session.editor
    val page get() = session.page
    val isAddingTimer get() = session.isAddingTimer
    var initialized by mutableStateOf(false)
    var focusId by mutableStateOf<String?>(null)
    fun act(t: Task, op: String) = engine.submit { handle("$op/${t.id}/${t.token}") }
    fun open(target: Page, source: Task? = null) = session.open(target, engine.config, source)
    fun newTimer(adding: Boolean) = session.newTimer(engine.config, adding)

    fun back() = open(when (page) {
        Page.ALARM_EDIT -> Page.ALARMS
        Page.TEMPLATE_EDIT -> Page.TEMPLATES
        else -> Page.TIMER
    })

    fun draft() = with(editor) {
        countdown(name.ifBlank { "倒计时" }, seconds * 1000L, elapsedRealtime(), System.currentTimeMillis())
            .copy(privateOnly = privateOnly, tone = selectedTone, minutes = minutes,
                snoozeMinutes = snoozeMinutes, vibration = vibration)
    }
}

class EditorDraft(config: Config, alarm: Boolean = false, source: Task? = null) {
    var original by mutableStateOf(source)
    var name by mutableStateOf(source?.name.orEmpty())
    var seconds by mutableIntStateOf(when {
        alarm -> (source?.hourMinute ?: 480) * 60
        source != null -> (source.duration / 1000).toInt()
        else -> config.lastSeconds
    })
    var days by mutableStateOf(source?.days.orEmpty())
    var privateOnly by mutableStateOf(source?.privateOnly ?: if (alarm) config.alarmPrivate else config.timerPrivate)
    var selectedTone by mutableStateOf(source?.tone ?: config.tone)
    var minutes by mutableIntStateOf(source?.minutes ?: -1)
    var snoozeMinutes by mutableIntStateOf(source?.snoozeMinutes ?: 5)
    var vibration by mutableStateOf(source?.vibration ?: false)
}

class EditorSession {
    var page by mutableStateOf(Page.TIMER)
        private set
    var isAddingTimer by mutableStateOf(false)
        private set
    var timer by mutableStateOf(EditorDraft(Config()))
        private set
    private var other by mutableStateOf<EditorDraft?>(null)
    val editor get() = other ?: timer

    fun newTimer(config: Config, adding: Boolean) {
        timer = EditorDraft(config)
        isAddingTimer = adding
    }

    fun open(target: Page, config: Config = Config(), source: Task? = null) {
        other = when (target) {
            Page.ALARM_EDIT, Page.TEMPLATE_EDIT -> EditorDraft(config, target == Page.ALARM_EDIT, source)
            else -> null
        }
        page = target
    }
}

enum class Page { TIMER, ALARMS, SETTINGS, TEMPLATES, TEMPLATE_EDIT, ALARM_EDIT }

class MainActivity : ReminderActivity() {
    private val model by viewModels<ClockModel>()
    private var opening by mutableStateOf(false)
    private var splash: BrandSplash? = null

    private fun skipSplash() {
        opening = false
        splash?.dismiss()
        splash = null
    }

    override fun onPause() {
        skipSplash()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        skipSplash()
    }

    override fun onStop() {
        model.engine.stopPreview()
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = application as Engine
        opening = engine.consumeColdStart() && savedInstanceState == null &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        val root = FrameLayout(this)
        setContentView(root)
        lifecycleScope.launch {
            val config = if (opening) engine.startupConfig.await() else null
            if (!opening || config?.splash != true || engine.tasks.any { it.ringing }) {
                opening = false
                attachHome(root)
                return@launch
            }
            val brand = BrandSplash(this@MainActivity, config) {
                opening = false
                splash = null
            }
            splash = brand
            root.addView(brand)
            // 先提交完整钟面，再在它下面创建主页，避免首帧等待整个编辑器。
            root.doOnPreDraw {
                if (opening) brand.start()
                root.post { if (!isDestroyed) attachHome(root) }
            }
        }
    }

    private fun attachHome(root: FrameLayout) {
        val engine = model.engine
        val content = ComposeView(this)
        root.addView(content, 0)
        content.setContent {
            if (!engine.loaded) {
                if (engine.warning.isNotBlank()) {
                    SideEffect { skipSplash() }
                    Surface(Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) { Text(engine.warning) }
                    }
                }
                return@setContent
            }
            Sakura(engine.config) {
                val alerts = engine.tasks.filter { it.ringing }
                Surface(Modifier.fillMaxSize()) {
                    if (alerts.isNotEmpty()) {
                        SideEffect { skipSplash() }
                        Alerts(model, alerts)
                    } else {
                        PermissionProvider(engine) { Home(model, opening) }
                        if (opening && model.initialized) SideEffect { splash?.homeReady(content) }
                        if (!opening) BluetoothPermission()
                    }
                }
            }
        }
    }
}

@Composable
private fun BluetoothPermission() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bluetooth = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(context) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }) bluetooth.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
    }
}

@Composable
fun Home(model: ClockModel, behindSplash: Boolean) {
    val engine = model.engine
    if (!model.initialized) {
        LaunchedEffect(Unit) { model.newTimer(false); model.initialized = true }
        return
    }
    val data = preparePages(engine.tasks, behindSplash)
    val timers = remember(engine.tasks) { engine.tasks.timers() }
    val mainPages = listOf(Page.TIMER, Page.ALARMS, Page.SETTINGS)
    BackHandler(model.page !in mainPages || (model.page == Page.TIMER && model.isAddingTimer)) {
        if (model.page == Page.TIMER) model.newTimer(false) else model.back()
    }
    val warning = engine.warning
    LaunchedEffect(warning) {
        if (warning.isNotEmpty()) {
            delay(5000)
            if (engine.warning == warning) engine.warning = ""
        }
    }
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Scaffold(bottomBar = {
        if (model.page in mainPages) ClockNavigation(mainPages, model)
    }) { padding ->
        Box(Modifier.padding(padding).imePadding().fillMaxSize()) {
            val target = model.page
            if (target in mainPages) {
                PageTransition(target) { page ->
                    if (page == Page.TIMER) PageContent(model, page, timers, warning, data)
                    else saved.SaveableStateProvider(page.name) { PageContent(model, page, timers, warning, data) }
                }
            } else key(target) { PageContent(model, target, timers, warning, data) }
        }
    }
}

@Composable
private fun PageContent(model: ClockModel, page: Page, timers: List<Task>, warning: String, data: PageData) {
    val focus = page == Page.TIMER && timers.isNotEmpty() && !model.isAddingTimer
    key(focus) {
        val content = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
        if (page == Page.TIMER && !focus) {
            TimerEditor(model, content, warning)
        } else Column(content, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (warning.isNotBlank()) Text(warning)
            if (page == Page.TIMER || page == Page.ALARMS) Checks(model.engine, false)
            when (page) {
                Page.SETTINGS -> SettingsPage(model.engine, data)
                Page.ALARMS -> AlarmList(model, data)
                Page.TEMPLATES -> Templates(model)
                Page.TIMER -> Focus(model, timers)
                else -> Editor(model, page)
            }
            Spacer(Modifier.height(8.dp))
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
    override fun onResume() {
        super.onResume()
        (application as Engine).ringVisible = true
    }
    override fun onPause() {
        (application as Engine).ringVisible = false
        super.onPause()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as Engine).consumeColdStart()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val model = ClockModel(application as Engine)
        setContent {
            val rows = model.engine.tasks.filter { it.ringing }
            val loaded = model.engine.loaded
            LaunchedEffect(rows, loaded) { if (rows.shouldClosePage(loaded)) finish() }
            Sakura(model.engine.config) {
                if (rows.isNotEmpty()) Alerts(model, rows)
            }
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
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.size(268.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(progress = { (left.toFloat() / task.duration).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(), strokeWidth = 9.dp,
            trackColor = MaterialTheme.colorScheme.secondaryContainer)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(task.name, Modifier.widthIn(max = 176.dp), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(durationText(left), fontSize = (38 / scale).sp)
            Text(if (task.paused != null) "已暂停" else "预计 " + timeText(task.end) + " 结束", fontSize = (16 / scale).sp)
        }
    }
}
