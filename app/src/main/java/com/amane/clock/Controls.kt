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
import android.graphics.Paint
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import android.os.SystemClock.elapsedRealtime
import androidx.compose.foundation.shape.RoundedCornerShape

private enum class Wheel(val unit: Int, val count: Int, val label: String) {
    HOUR(3600, 24, "时"), MINUTE(60, 60, "分"), SECOND(1, 60, "秒");

    fun value(page: Int) = wheelValue(page, count)
}

private val digits = List(60) { it.toString().padStart(2, '0') }

private fun wheelSize(distance: Float) =
    38f - 12f * distance.coerceAtMost(1f) - 6f * (distance - 1f).coerceIn(0f, 1f)

// 吞掉吸附后剩余的纵向速度，避免外层编辑页跟着甩动。
private object WheelScroll : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(0f, available.y)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
        Velocity(0f, available.y)
}

private fun DrawScope.drawWheelText(paint: Paint, text: String, color: Color, fontSize: Float, offset: Float) {
    val scale = minOf(size.height / 46f, size.width / 72f)
    paint.color = color.toArgb()
    paint.textSize = fontSize * scale
    val baseline = center.y - (paint.ascent() + paint.descent()) / 2
    drawContext.canvas.nativeCanvas.drawText(text, center.x + offset * scale, baseline, paint)
}

@Composable
private fun WheelColumn(column: Wheel, pager: PagerState, step: Dp, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val near = colors.onSurface.copy(alpha = .58f)
    val far = colors.onSurface.copy(alpha = .30f)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    Box(modifier.nestedScroll(WheelScroll), contentAlignment = Alignment.Center) {
        VerticalPager(pager, Modifier.fillMaxSize(),
            flingBehavior = PagerDefaults.flingBehavior(pager, PagerSnapDistance.atMost(12),
                snapAnimationSpec = spring(dampingRatio = 1f, stiffness = 450f),
                snapPositionalThreshold = .5f),
            pageSize = PageSize.Fixed(step), contentPadding = PaddingValues(vertical = step * 2)) { page ->
            val number = digits[column.value(page)]
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = number + column.label }
                .clickable { scope.launch { pager.animateScrollToPage(page, animationSpec = tween(210)) } }) {
                // 先做整数减法，避免大页码吞掉小数偏移。只在绘制阶段读取逐帧位置。
                val distance = abs((pager.currentPage - page) + pager.currentPageOffsetFraction)
                val color = if (distance < 1f) lerp(colors.primary, near, distance)
                    else lerp(near, far, (distance - 1f).coerceAtMost(1f))
                drawWheelText(paint, number, color, wheelSize(distance), -8f)
            }
        }
        // 单位固定在选中带，所有行共用同一条数字中轴。
        Canvas(Modifier.fillMaxWidth().height(step)) {
            drawWheelText(paint, column.label, colors.primary, 13f, 23f)
        }
    }
}

data class WheelSelection(val seconds: Int, val moving: Boolean)

@Composable
fun Wheels(initial: Int, alarm: Boolean, modifier: Modifier = Modifier): State<WheelSelection> {
    val columns = Wheel.entries.take(if (alarm) 2 else 3)
    val pages = columns.map { column ->
        rememberPagerState(120000 + column.value(initial / column.unit)) { 240000 }
    }
    val selection = remember(pages) {
        derivedStateOf {
            val seconds = columns.indices.sumOf { i ->
                columns[i].value(pages[i].currentPage) * columns[i].unit
            }
            WheelSelection(seconds, pages.any { it.isScrollInProgress || it.currentPageOffsetFraction != 0f })
        }
    }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 230.dp), contentAlignment = Alignment.Center) {
        val step = minHeight / 5
        Box(Modifier.fillMaxWidth().height(step).background(
            colors.primary.copy(alpha = .13f), RoundedCornerShape(16.dp)))
        Row {
            pages.forEachIndexed { i, pager ->
                WheelColumn(columns[i], pager, step, Modifier.weight(1f).height(step * 5))
            }
        }
    }
    return selection
}

@Composable
fun Focus(model: ClockModel, timers: List<Task>) {
    Header("倒计时") {
        TextButton({ model.open(Page.TEMPLATES) }, Modifier.pressFeedback()) { Text("模板") }
        FilledIconButton({ model.newTimer(true) }, Modifier.pressFeedback()) { Text("＋", fontSize = 22.sp) }
    }
    val pager = rememberPagerState(timers.indexOfFirst { it.id == model.focusId }.coerceAtLeast(0)) { timers.size }
    val latestTimers by rememberUpdatedState(timers)
    DisposableEffect(pager) {
        onDispose {
            if (model.focusId == null) model.focusId = latestTimers.getOrNull(pager.currentPage)?.id
        }
    }
    LaunchedEffect(model.focusId, timers) {
        val index = timers.indexOfFirst { it.id == model.focusId }
        if (index >= 0) pager.scrollToPage(index)
        model.focusId = null
    }
    val active = LocalPageActive.current
    val now by produceState(elapsedRealtime(), active) {
        if (active) value = elapsedRealtime()
        while (active) {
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
            if (op == "pause" || op == "resume") Button({ model.act(task, op) }, Modifier.pressFeedback()) {
                androidx.compose.animation.Crossfade(label, label = "计时状态") { Text(it) }
            } else TextButton({ model.act(task, op) }, Modifier.pressFeedback()) { Text(label) }
        }
    }
}
