package com.amane.clock

import androidx.compose.ui.Modifier

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import kotlinx.coroutines.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.time.ZonedDateTime

@Composable
fun Migration(engine: Engine) {
    var pending by remember { mutableStateOf<Uri?>(null) }
    var picking by remember { mutableStateOf(false) }
    val enabled = !engine.backupBusy && !picking && pending == null
    fun pick(launch: () -> Unit) {
        if (picking || engine.backupBusy || pending != null) return
        picking = true
        runCatching(launch).onFailure {
            picking = false
            engine.warning = "无法打开文件选择器，请检查系统文件应用"
        }
    }
    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        picking = false
        if (uri != null) engine.backupFile(uri, restore = false)
    }
    val importFile = rememberLauncherForActivityResult(OpenDocument()) {
        picking = false
        pending = it
    }
    Text("本地 JSON 备份包含闹钟、模板和应用偏好，包括两组默认提醒。")
    Text("不包含音频文件、计时历史、运行中的倒计时或响铃记录。换机后可能需要重新选择铃声。")
    Button({ pick { export.launch("AmaneClock.json") } }, Modifier.pressFeedback(enabled), enabled = enabled) {
        Text("导出备份")
    }
    OutlinedButton({ pick { importFile.launch(arrayOf("application/json", "text/plain")) } },
        Modifier.pressFeedback(enabled), enabled = enabled) { Text("从备份恢复") }
    if (!enabled && pending == null) Text(if (picking) "等待文件选择…" else "正在处理，请稍候…")
    PopupValue(pending) { uri, motion ->
        AlertDialog({ pending = null }, modifier = motion, confirmButton = {
            TextButton({ if (pending != null) { pending = null; engine.backupFile(uri, restore = true) } }, Modifier.pressFeedback()) { Text("确认恢复") }
        }, dismissButton = { TextButton({ pending = null }, Modifier.pressFeedback()) { Text("取消") } },
            title = { Text("替换闹钟、模板和偏好？") },
            text = { Text("运行中的倒计时会保留。请先结束响铃和贪睡。") })
    }
}

// 文件提供方可能长时间无响应。只把最终冲突检查和替换交给串行任务队列。
private fun Engine.backupFile(uri: Uri, restore: Boolean) {
    if (backupBusy) return
    val confirmed = configRevision
    backupBusy = true
    fun finish(message: String) {
        main.post {
            backupBusy = false
            warning = message
        }
    }
    CoroutineScope(Dispatchers.IO).launch {
        try {
            if (!restore) {
                val backup = backupOf(read(), saved("template:"), config)
                requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                    it.write(backup.encode())
                }
                finish("备份已导出")
                return@launch
            }
            val raw = requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            val data = runCatching { decodeBackup(raw) }.getOrElse {
                finish("备份损坏或版本不支持，未恢复")
                return@launch
            }
            val invalid = (data.templates + data.alarms).map { it.tone }
                .plus(listOf(data.preferences.timer.tone, data.preferences.alarm.tone))
                .filter { it.isNotEmpty() }.distinct().any {
                    runCatching { requireNotNull(contentResolver.openInputStream(Uri.parse(it))).close() }.isFailure
                }
            submit {
                runCatching { restoreBackup(data, invalid, confirmed, ::finish) }
                    .onFailure { finish("恢复失败：${it.message}") }
            }
        } catch (error: Exception) {
            finish("文件读写失败，请检查访问权限或存储空间")
        }
    }
}

private fun Engine.restoreBackup(data: Backup, invalid: Boolean, confirmed: Long, finish: (String) -> Unit) {
    val existing = read()
    val old = existing.filter { it.hourMinute != null }
    require(existing.none { it.ringing }) { "请先关闭正在响铃的提醒" }
    require(existing.none { it.snoozed }) { "请先结束贪睡" }
    val ids = existing.timers().map { it.id }.toSet()
    require(data.alarms.none { it.id in ids }) { "备份闹钟与运行中的倒计时标识冲突" }
    val now = ZonedDateTime.now()
    val alarmsToSave = data.alarms.map { it.schedule(now, SystemClock.elapsedRealtime()) }
    check(configRevision == confirmed) { "确认后偏好已变更，请重新确认恢复" }
    db.runInTransaction {
        old.forEach { db.records().remove(it.id) }
        saved("template:").forEach { db.records().remove("template:" + it.id) }
        data.templates.forEach { db.records().put(Entry("template:" + it.id, json.toJson(it))) }
        alarmsToSave.forEach { save(it) }
    }
    old.forEach { alarms.cancel(action(it, "due")) }
    publish()
    var changed = false
    configure(onFailure = { finish("闹钟与模板已替换，偏好保存失败，请重试") }, onSaved = {
        finish(when {
            changed -> "闹钟与模板已替换，偏好有新改动，已保留当前偏好"
            invalid -> "已恢复，有铃声失效，请重新选择"
            else -> "恢复完成"
        })
    }) {
        // 在偏好合并锁内再次核对，保留替换闹钟期间发生的新选择。
        changed = configRevision != confirmed
        if (changed) it else data.preferences.copy(boot = it.boot)
    }
}
