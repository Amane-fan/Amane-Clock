package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import android.os.SystemClock.elapsedRealtime
import androidx.compose.foundation.shape.RoundedCornerShape

private enum class Wheel(val unit: Int, val count: Int, val label: String) {
    HOUR(3600, 24, "时"), MINUTE(60, 60, "分"), SECOND(1, 60, "秒");

    fun value(page: Int) = wheelValue(page, count)
}

@Composable
fun Wheels(initial: Int, alarm: Boolean): Pair<Int, Boolean> {
    val columns = Wheel.entries.take(if (alarm) 2 else 3)
    val pages = columns.map { column ->
        rememberPagerState(120000 + column.value(initial / column.unit)) { 240000 }
    }
    val scope = rememberCoroutineScope()
    val seconds = columns.indices.sumOf { i ->
        columns[i].value(pages[i].currentPage) * columns[i].unit
    }
    val moving = pages.any { it.isScrollInProgress }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val step = 46.dp
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(step).background(
            colors.primary.copy(alpha = .13f), RoundedCornerShape(16.dp)))
        Row {
            pages.forEachIndexed { i, pager ->
                VerticalPager(pager, Modifier.weight(1f).height(step * 5),
                    flingBehavior = PagerDefaults.flingBehavior(pager, PagerSnapDistance.atMost(12)),
                    pageSize = PageSize.Fixed(step), contentPadding = PaddingValues(vertical = step * 2)) { page ->
                    val distance = kotlin.math.abs(pager.currentPage - page)
                    val value = columns[i].value(page)
                    Row(Modifier.fillMaxSize().clickable { scope.launch { pager.animateScrollToPage(page) } },
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text("%02d".format(value), fontSize = when (distance) { 0 -> 38; 1 -> 26; else -> 20 }.div(scale).sp,
                            lineHeight = (42 / scale).sp, color = when (distance) {
                                0 -> colors.primary
                                1 -> colors.onSurface.copy(alpha = .58f)
                                else -> colors.onSurface.copy(alpha = .3f)
                            })
                        if (distance == 0) Text(columns[i].label, fontSize = (13 / scale).sp, color = colors.primary)
                    }
                }
            }
        }
    }
    return seconds to moving
}

@Composable
fun Focus(model: ClockModel, timers: List<Task>) {
    Header("倒计时") {
        TextButton({ model.open(Page.TEMPLATES) }) { Text("模板") }
        FilledIconButton({ model.open(Page.TIMER); model.isAddingTimer = true }) { Text("＋", fontSize = 22.sp) }
    }
    val pager = rememberPagerState(timers.indexOfFirst { it.id == model.focusId }.coerceAtLeast(0)) { timers.size }
    LaunchedEffect(model.focusId, timers) {
        val index = timers.indexOfFirst { it.id == model.focusId }
        if (index >= 0) {
            pager.scrollToPage(index)
            model.focusId = null
        }
    }
    val now by produceState(elapsedRealtime()) {
        while (true) {
            delay(200)
            value = elapsedRealtime()
        }
    }
    Spacer(Modifier.height(24.dp))
    HorizontalPager(pager, key = { timers[it].id }) { i ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Dial(timers[i], now)
            Controls(model, timers[i])
        }
    }
    Text("✿   ${pager.currentPage + 1} / ${timers.size}   ✿", color = MaterialTheme.colorScheme.primary)
}

@Composable
fun Controls(model: ClockModel, task: Task) {
    Row {
        task.actions().forEach { (op, label) ->
            if (op == "pause" || op == "resume") Button({ model.act(task, op) }) {
                androidx.compose.animation.Crossfade(label, label = "计时状态") { Text(it) }
            } else TextButton({ model.act(task, op) }) { Text(label) }
        }
    }
}
