package com.amane.clock

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*

private data class PermissionReport(
    val issues: List<Pair<String, String>>,
    val needsNotification: Boolean,
    val overlay: Boolean
)

private fun queryPermissions(engine: Engine): PermissionReport {
    val issues = buildList {
        if (!engine.exact()) add("无法准时调度，提醒可能延迟" to Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        val notifications = engine.notices.areNotificationsEnabled()
        if (!notifications)
            add("通知受限" to Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        if ((engine.notices.getNotificationChannel("due")?.importance ?: 0) < android.app.NotificationManager.IMPORTANCE_HIGH)
            add("到期通知需设为高重要性" to Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        if (Build.VERSION.SDK_INT >= 34 && !engine.notices.canUseFullScreenIntent())
            add("全屏受限" to Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        if (!engine.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(engine.packageName))
            add("检查电池限制" to Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    return PermissionReport(issues, Build.VERSION.SDK_INT >= 33 &&
        engine.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED, Settings.canDrawOverlays(engine))
}

private val LocalReport = compositionLocalOf<Result<PermissionReport>?> { null }

@Composable
fun PermissionProvider(engine: Engine, content: @Composable () -> Unit) {
    var report by remember { mutableStateOf<Result<PermissionReport>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                report = null
                refresh++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val request = refresh
    LaunchedEffect(request) {
        if (request == 0) return@LaunchedEffect
        val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { queryPermissions(engine) }
        }
        if (request == refresh) report = updated
    }
    CompositionLocalProvider(LocalReport provides report, LocalRefresh provides {
        report = null
        refresh++
    }, content = content)
}

private val LocalRefresh = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun Checks(engine: Engine, settings: Boolean = true) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val result = LocalReport.current
    val refresh = LocalRefresh.current
    val report = result?.getOrNull()
    if (report == null) {
        if (result == null) Text("正在检查提醒权限…")
        else TextButton(refresh, Modifier.pressFeedback()) { Text("提醒权限检查失败，点此重试") }
        return
    }
    if (settings && report.needsNotification) {
        val permission = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { refresh() }
        Button({ permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }, Modifier.pressFeedback()) { Text("允许提醒通知") }
    }
    val checks = if (settings) report.issues else report.issues.filterNot {
        it.second == Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS ||
            (it.second == Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS &&
                report.issues.any { issue -> issue.second == Settings.ACTION_APP_NOTIFICATION_SETTINGS })
    }
    if (!settings && checks.isEmpty()) return
    if (!settings) TextButton({ expanded = !expanded }, Modifier.pressFeedback()) {
        Text(if (checks.isEmpty()) "提醒权限" else "提醒权限 · ${checks.size} 项待检查")
    }
    if (settings) Text(if (checks.isEmpty()) "没有需要处理的项目" else "需要处理 · ${checks.size} 项")
    checks.forEach { (label, action) ->
        if (settings || expanded) {
            if (settings) Text(when (action) {
                Settings.ACTION_APP_NOTIFICATION_SETTINGS -> "通知被关闭，提醒可能不可见。"
                Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS -> "重要性不足可能无法弹出到期通知。"
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT -> "锁屏时可能无法打开响铃界面。"
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS -> "后台耗电限制可能延误提醒。"
                else -> "未允许精确闹钟，系统可能推迟调度。"
            })
            TextButton({
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                when (action) {
                    Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS -> intent
                        .putExtra(Settings.EXTRA_APP_PACKAGE, engine.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "due")
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS -> intent.putExtra(Settings.EXTRA_APP_PACKAGE, engine.packageName)
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS -> Unit
                    else -> intent.data = Uri.parse("package:${engine.packageName}")
                }
                runCatching { engine.startActivity(intent) }.onFailure { engine.warning = "请在系统设置 → 应用 → 天音时钟中检查 $label" }
            }, Modifier.pressFeedback()) { Text("$label · 去设置") }
        }
    }
    if (settings) {
        val normal = buildMap {
            if (Build.VERSION.SDK_INT >= 31) put(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "精确闹钟")
            put(Settings.ACTION_APP_NOTIFICATION_SETTINGS, "应用通知")
            put(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, "到期通知重要性")
            if (Build.VERSION.SDK_INT >= 34) put(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "全屏提醒")
            put(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, "不受电池优化限制")
        }.filterKeys { action -> checks.none { it.second == action } }
        if (normal.isNotEmpty()) Group("检查正常") {
            normal.values.forEach { Text("✓  $it", Modifier.padding(12.dp)) }
        }
    }
    if (settings || expanded) {
        Text("可选增强 · 允许显示在其他应用上层，仅尝试补开仍在响铃的页面。不会解除屏幕锁，系统仍可能拦截。")
        val allowed = report.overlay
        TextButton({
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${engine.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { engine.startActivity(intent) }.onFailure { engine.warning = "请在设置中搜索悬浮窗权限" }
        }, Modifier.pressFeedback()) { Text(if (allowed) "锁屏与解锁补开已授权 · 管理" else "可选 · 允许锁屏与解锁补开") }
        Text("vivo 设备指南 · 请在系统设置中搜索并手动核对自启动、后台耗电管理（允许后台高耗电）、后台弹出界面和锁屏通知。")
    }
}

@Composable
internal fun permissionSummary(): String {
    val result = LocalReport.current ?: return "检查中…"
    val report = result.getOrNull() ?: return "检查失败，进入重试"
    return if (report.issues.isEmpty()) "可检测项正常" else "${report.issues.size} 项待处理"
}
