package com.amane.clock

import android.content.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.runBlocking

internal const val PREFERENCES_NAME = "preferences"
val Context.preferences by preferencesDataStore(PREFERENCES_NAME)
val configKey = stringPreferencesKey("config")


// 仅缓存开屏所需字段，冷启动无需先初始化整个 DataStore 和 JSON 解析器。
private val Engine.launchPrefs get() = getSharedPreferences("launch", Context.MODE_PRIVATE)

internal fun Engine.cachedAppearance(): Config? = with(launchPrefs) {
    if (!contains("splash")) return null
    Config(splash = getBoolean("splash", true), theme = getString("theme", "system") ?: "system",
        dynamic = getBoolean("dynamic", false), color = getString("color", "") ?: "")
}

fun Engine.configure(value: Config) {
    config = value
    submit {
        val cached = cachedAppearance()
        val changed = cached == null || cached.splash != value.splash || cached.theme != value.theme ||
            cached.dynamic != value.dynamic || cached.color != value.color
        // 写入期间进程若退出，下次从权威配置恢复，避免使用过期的开屏开关。
        if (changed && cached != null) launchPrefs.edit().clear().commit()
        runBlocking { preferences.edit { it[configKey] = json.toJson(value) } }
        if (changed) launchPrefs.edit().putBoolean("splash", value.splash)
            .putString("theme", value.theme).putBoolean("dynamic", value.dynamic)
            .putString("color", value.color).apply()
    }
}

@Composable
fun <T> Choices(title: String, choices: Map<T, String>, current: T, select: (T) -> Unit) {
    Text(title)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        choices.forEach { (key, label) -> FilterChip(current == key, { select(key) }, { Text(label) }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderCard(model: ClockModel, rememberPrivate: (Boolean) -> Unit) {
    val engine = model.engine
    var show by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("仅耳机响铃", Modifier.weight(1f))
            Switch(model.privateOnly, {
                model.privateOnly = it
                rememberPrivate(it)
            })
        }
        HorizontalDivider()
        TextButton({ show = true }, Modifier.fillMaxWidth()) {
            Text("提醒设置   ·   贪睡 ${model.snoozeMinutes} 分钟   ›")
        }
    }
    if (show) ModalBottomSheet(onDismissRequest = { show = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
            Tone(model)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("同时振动  ")
                Switch(model.vibration, { model.vibration = it })
            }
            Choices("响铃", mapOf(-1 to "默认", -2 to "一次", 0 to "持续", 1 to "1 分", 3 to "3 分", 5 to "5 分", 10 to "10 分"),
                model.minutes) { model.minutes = it }
            Choices("贪睡", (1..30).associateWith { "$it 分" }, model.snoozeMinutes) { model.snoozeMinutes = it }
            if (engine.warning.isNotBlank()) Text(engine.warning)
            Button({ show = false }, Modifier.fillMaxWidth()) { Text("完成") }
        }
    }
}

@Composable
private fun Tone(model: ClockModel) {
    val engine = model.engine
    val local = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runCatching {
            engine.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            model.selectedTone = uri.toString()
        }.onFailure { engine.warning = "无法保留访问权限，请重新选择" }
    }
    var choosing by remember { mutableStateOf(false) }
    if (choosing) TonePicker(model) { choosing = false }
    DisposableEffect(Unit) { onDispose { engine.stopPreview() } }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({ engine.stopPreview(); choosing = true }) { Text("系统铃声") }
        TextButton({ local.launch(arrayOf("audio/*")) }) { Text("本地音频") }
        TextButton({
            if (engine.preview != null) engine.stopPreview()
            else model.preview(model.selectedTone ?: engine.config.tone)
        }) { Text(if (engine.preview == null) "立即试听" else "停止试听") }
    }
}
