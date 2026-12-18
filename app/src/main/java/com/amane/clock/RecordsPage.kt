package com.amane.clock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
private fun Long?.time(zone: ZoneId) = this?.let { stamp.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "未记录"

internal fun RingRecord.diagnostic(zone: ZoneId) = buildString {
    appendLine(name)
    appendLine("计划 ${planned.time(zone)}")
    appendLine("收到 ${received.time(zone)} · ${mode ?: "未记录"}")
    appendLine("收到偏差 ${deliveryDelay?.let { "$it ms" } ?: "未记录"}")
    appendLine("触发 ${actual.time(zone)}")
    appendLine("服务 ${serviceAt.time(zone)}")
    appendLine("页面 ${screenAt.time(zone)}")
    appendLine("播放请求 ${playAt.time(zone)}（不代表实际出声）")
    appendLine("收到至播放请求 ${toPlayback?.let { "$it ms" } ?: "未记录"}")
    appendLine("输出 ${result ?: "未记录"}")
    append("结束 ${finish ?: "未记录"}")
}

@Composable
internal fun RecordsPage(engine: Engine, back: () -> Unit) {
    val active = LocalPageActive.current
    var retry by remember { mutableIntStateOf(0) }
    val zone = ZoneId.systemDefault()
    var groups by remember { mutableStateOf<Result<Map<LocalDate, List<RingRecord>>>?>(null) }
    var detail by remember { mutableStateOf<RingRecord?>(null) }
    val position = rememberLazyListState()
    LaunchedEffect(active, retry, zone) {
        if (!active) return@LaunchedEffect
        groups = withContext(Dispatchers.IO) {
            engine.logLock.withLock {
                runCatching {
                    engine.recentLogs().groupBy { Instant.ofEpochMilli(it.actual).atZone(zone).toLocalDate() }
                }
            }
        }
    }
    val record = detail
    BackHandler(active && record != null) { detail = null }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (record != null) {
            Header("记录详情", { detail = null })
            val text = remember(record, zone) { record.diagnostic(zone) }
            val clipboard = LocalClipboardManager.current
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(text)
                Button({
                    clipboard.setText(AnnotatedString(text))
                    engine.warning = "诊断信息已复制"
                }, Modifier.pressFeedback()) { Text("复制诊断信息") }
            }
        } else {
            Header("响铃记录", back)
            val days = groups?.getOrNull()
            when {
                groups == null -> Text("正在读取最近七天的记录…")
                days == null -> TextButton({ groups = null; retry++ }, Modifier.pressFeedback()) { Text("加载失败，点此重试") }
                days.isEmpty() -> Text("最近七天暂无响铃记录")
                else -> LazyColumn(state = position) {
                    days.forEach { (date, rows) ->
                        item { Text(date.toString(), Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium) }
                        items(rows) { row ->
                            Setting(row.name, buildString {
                                appendLine("计划 ${row.planned.time(zone)}")
                                append(row.finish ?: "未记录")
                                row.deliveryDelay?.let { append(" · 收到偏差 $it ms") }
                            }) { detail = row }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}
