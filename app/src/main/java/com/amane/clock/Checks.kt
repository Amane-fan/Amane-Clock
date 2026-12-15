package com.amane.clock

import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun Checks(engine: Engine) {
    if (Build.VERSION.SDK_INT >= 33 && engine.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED) {
        val permission = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        Button({ permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("允许提醒通知") }
    }
    var expanded by remember { mutableStateOf(false) }
    val checks = buildList {
        if (!engine.exact()) add("无法准时调度，提醒可能延迟" to Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        if (!engine.notices.areNotificationsEnabled() || engine.notices.getNotificationChannel("due").importance == 0)
            add("通知受限" to Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        if (Build.VERSION.SDK_INT >= 34 && !engine.notices.canUseFullScreenIntent())
            add("全屏受限" to Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        if (!engine.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(engine.packageName))
            add("检查电池限制" to Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    TextButton({ expanded = !expanded }) { Text("提醒权限 · ${checks.size} 项待检查") }
    checks.forEach { (label, action) ->
        if (expanded || label.startsWith("无法") || label.startsWith("通知")) {
            TextButton({
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                when (action) {
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS -> intent.putExtra(Settings.EXTRA_APP_PACKAGE, engine.packageName)
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS -> Unit
                    else -> intent.data = Uri.parse("package:${engine.packageName}")
                }
                runCatching { engine.startActivity(intent) }.onFailure { engine.warning = "请在系统设置中搜索 $label" }
            }) { Text("$label · 去设置") }
        }
    }
    if (expanded) Text("vivo 待核对 · 请在设置搜索自启动、后台耗电管理，允许天音自启动和后台高耗电。")
    var history by remember { mutableStateOf(false) }
    if (expanded) {
        Migration(engine)
        TextButton({ history = !history; engine.submit { refreshLogs() } }) { Text("七天响铃记录") }
        if (history) engine.logs.forEach {
            val format = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
            Text("${it.name} · 计划 ${format.format(it.planned)} · 触发 ${format.format(it.actual)}\n${it.result} · ${it.finish}")
        }
    }
    if (engine.warning.isNotEmpty()) Text(engine.warning)
}
