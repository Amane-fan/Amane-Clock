package com.amane.clock

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.google.gson.JsonParser
import java.time.ZonedDateTime

@Composable
fun Migration(engine: Engine) {
    var pending by remember { mutableStateOf<Uri?>(null) }
    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) engine.submit {
            val backup = backupOf(read(), saved("template:"), config)
            requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                it.write(json.toJson(backup))
            }
            main.post { warning = "备份已导出" }
        }
    }
    val importFile = rememberLauncherForActivityResult(OpenDocument()) { pending = it }
    Row {
        TextButton({ export.launch("AmaneClock.json") }) { Text("导出 JSON") }
        TextButton({ importFile.launch(arrayOf("application/json", "text/plain")) }) { Text("导入备份") }
    }
    pending?.let { uri ->
        AlertDialog({ pending = null }, confirmButton = {
            TextButton({ pending = null; engine.submit { importBackup(uri) } }) { Text("确认恢复") }
        }, dismissButton = { TextButton({ pending = null }) { Text("取消") } },
            title = { Text("替换闹钟、模板和偏好？") },
            text = { Text("运行中的倒计时会保留。请先结束响铃和贪睡。") })
    }
}

fun Engine.importBackup(uri: Uri) {
    val raw = requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
    val tree = JsonParser.parseString(raw)
    val data = json.fromJson(tree, Backup::class.java)
    require(data.valid() && json.toJsonTree(data) == tree) { "无效备份或版本不支持" }
    val existing = read()
    val old = existing.filter { it.hourMinute != null }
    require(existing.none { it.ringing || it.snoozed } && data.alarms.none { a ->
        existing.timers().any { it.id == a.id }
    }) { "存在冲突任务，请稍后再试" }
    val invalid = (data.templates + data.alarms).map { it.tone }.plus(data.preferences.tone)
        .filter { it.isNotEmpty() }.distinct().any {
            runCatching { requireNotNull(contentResolver.openInputStream(Uri.parse(it))).close() }.isFailure
        }
    val now = ZonedDateTime.now()
    val alarmsToSave = data.alarms.map { it.schedule(now, SystemClock.elapsedRealtime()) }
    db.runInTransaction {
        old.forEach { db.records().remove(it.id) }
        saved("template:").forEach { db.records().remove("template:" + it.id) }
        data.templates.forEach { db.records().put(Entry("template:" + it.id, json.toJson(it))) }
        alarmsToSave.forEach { save(it) }
    }
    old.forEach { alarms.cancel(action(it, "due")) }
    configure(data.preferences.copy(boot = config.boot))
    publish()
    main.post { warning = if (invalid) "已恢复，有铃声失效，请重新选择" else "恢复完成" }
}
