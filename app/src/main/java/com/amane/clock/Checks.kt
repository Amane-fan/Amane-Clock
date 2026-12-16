package com.amane.clock

import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun Checks(engine: Engine, settings: Boolean = true) {
    if (settings && Build.VERSION.SDK_INT >= 33 && engine.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED) {
        val permission = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        Button({ permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("允许提醒通知") }
    }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var expanded by remember { mutableStateOf(false) }
    val checks = remember(refresh) { buildList {
        if (!engine.exact()) add("无法准时调度，提醒可能延迟" to Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        if (!engine.notices.areNotificationsEnabled())
            add("通知受限" to Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        else if (engine.notices.getNotificationChannel("due").importance < android.app.NotificationManager.IMPORTANCE_HIGH)
            add("到期通知需设为高重要性" to Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        if (Build.VERSION.SDK_INT >= 34 && !engine.notices.canUseFullScreenIntent())
            add("全屏受限" to Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        if (settings && !engine.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(engine.packageName))
            add("检查电池限制" to Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    } }
    if (!settings && checks.isEmpty()) return
    TextButton({ expanded = !expanded }) {
        Text(if (checks.isEmpty()) "提醒权限" else "提醒权限 · ${checks.size} 项待检查")
    }
    checks.forEach { (label, action) ->
        if (expanded) {
            TextButton({
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                when (action) {
                    Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS -> intent
                        .putExtra(Settings.EXTRA_APP_PACKAGE, engine.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "due")
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS -> intent.putExtra(Settings.EXTRA_APP_PACKAGE, engine.packageName)
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS -> Unit
                    else -> intent.data = Uri.parse("package:${engine.packageName}")
                }
                runCatching { engine.startActivity(intent) }.onFailure { engine.warning = "请在系统设置中搜索 $label" }
            }) { Text("$label · 去设置") }
        }
    }
    if (expanded) Text("vivo 待核对 · 请在设置搜索自启动、后台耗电管理，允许天音自启动和后台高耗电。")

    if (expanded) {
        Text("若熄屏只亮屏，可选授予「显示在其他应用上层」，用于补开仍在响铃的页面。不会解除屏幕锁。vivo 还需核对后台弹出界面和锁屏通知权限。")
        val allowed = remember(refresh) { Settings.canDrawOverlays(engine) }
        TextButton({
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${engine.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { engine.startActivity(intent) }.onFailure { engine.warning = "请在设置中搜索悬浮窗权限" }
        }) { Text(if (allowed) "锁屏与解锁补开已授权 · 管理" else "可选 · 允许锁屏与解锁补开") }
    }
}

@Composable
fun SettingsPage(engine: Engine) {
    Header("设置")
    Appearance(engine)
    Choices("提醒偏好 · 音量键", mapOf("volume" to "音量", "stop" to "关闭", "later" to "贪睡", "mute" to "停声"),
        engine.config.key) { engine.configure(engine.config.copy(key = it)) }
    Checks(engine)
    Text("数据管理")
    Migration(engine)
    var history by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Column {
        TextButton({ history = !history; engine.submit { refreshLogs() } }) { Text("七天响铃记录") }
        if (history) engine.logs.forEach {
            val format = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
            val detail = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.CHINA)
            fun stamp(time: Long?) = time?.let { value -> detail.format(value) } ?: "未记录"
            Text(buildString {
                appendLine("${it.name} · 计划 ${format.format(it.planned)}")
                if (it.received != null) {
                    appendLine("${it.mode ?: "提醒"} · 收到 ${stamp(it.received)}（偏差 ${it.deliveryDelay} ms）")
                    appendLine("服务 ${stamp(it.serviceAt)} · 页面 ${stamp(it.screenAt)}")
                    append("播放请求 ${stamp(it.playAt)}")
                    it.toPlayback?.let { delay -> append("（收到后 $delay ms）") }
                    appendLine()
                }
                appendLine("触发 ${stamp(it.actual)} · ${it.finish}")
                append(it.result)
            })
            HorizontalDivider()
        }
    }
    var about by remember { mutableStateOf(false) }
    TextButton({ about = !about }) { Text("关于天音时钟") }
    if (about) Text("天音时钟 · ${engine.packageManager.getPackageInfo(engine.packageName, 0).versionName} · 本地离线运行")
}
