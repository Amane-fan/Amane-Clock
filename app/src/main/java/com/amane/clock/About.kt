package com.amane.clock

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun About(engine: Engine) {
    Image(painterResource(R.drawable.amane_small), "天音", Modifier.size(96.dp))
    Text("天音时钟 · Amane Clock", style = MaterialTheme.typography.titleLarge)
    Text("版本 ${BuildConfig.VERSION_NAME} · 本地离线运行")
    val context = LocalContext.current
    var opening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedButton({
        if (!opening) {
            opening = true
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Amane-fan/Amane-Clock")))
            }.onFailure { engine.warning = "无法打开项目主页，请检查浏览器" }
            scope.launch { delay(800); opening = false }
        }
    }, Modifier.pressFeedback(!opening), enabled = !opening) { Text("↗  ${if (opening) "正在打开…" else "项目主页（外部链接）"}") }
}

@Composable
fun Help() {
    Text("默认与单次提醒", style = MaterialTheme.typography.titleMedium)
    Text("设置 → 默认提醒设置可分别配置倒计时和闹钟。只影响之后新建的任务。创建页的改动只用于当前草稿，已保存模板有自己的提醒参数。")
    Text("耳机与振动", style = MaterialTheme.typography.titleMedium)
    Text("仅耳机响铃不会主动转到扬声器。无可用耳机、输出未知、媒体静音或播放失败时会用振动提醒，即使关闭了同时振动。请先在安全环境中试听，确认音量与蓝牙输出。")
    Text("权限与锁屏", style = MaterialTheme.typography.titleMedium)
    Text("提醒延迟时查看提醒权限和响铃记录，核对精确闹钟、通知、全屏提醒及电池限制。上层显示权限只能尝试补开仍在响铃的页面，无法解除屏幕锁或绕过厂商限制。")
}

@Composable
fun Changes() {
    Text("本次改版 · 分组设置与独立默认提醒，新增主题预览、取色器和响铃记录详情。")
    Text("1.3.1 · 复用三个主页，改进复访切页和导航胶囊按压反馈。")
    Text("1.3.0 · 后台检查权限，改进按钮反馈与连续偏好写入。")
    Text("1.2.5 · 调整开屏动效。")
}

@Composable
fun Licenses() {
    Text("Kotlin、Kotlin 协程、AndroidX（Compose、Material 3、Activity、Room、DataStore）和 Gson 使用 Apache License 2.0。")
    val context = LocalContext.current
    val license by produceState("正在读取许可…") {
        value = withContext(Dispatchers.IO) {
            context.resources.openRawResource(R.raw.apache_license).bufferedReader().use { it.readText() }
        }
    }
    Text(license)
}
