package com.amane.clock

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

@Composable
fun Alerts(model: ClockModel, rows: List<Task>) {
    LaunchedEffect(rows.map { it.token }) {
        val opened = System.currentTimeMillis()
        model.engine.submit {
            rows.forEach { t -> record(t) { it.copy(screenAt = it.screenAt ?: opened) } }
            refreshLogs()
        }
    }
    val colors = MaterialTheme.colorScheme
    val current = wallClock().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val single = rows.size == 1
            val compact = maxHeight < 500.dp
            val artSize = if (single) (maxHeight * .23f).coerceIn(92.dp, 192.dp) else 76.dp
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                if (!single) item {
                    Text("时间到了 · ${rows.size} 项提醒", style = MaterialTheme.typography.headlineSmall)
                }
                items(rows.size, key = { rows[it].token }) { i ->
                    val task = rows[i]
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly) {
                        if (single || i == 0) {
                            Image(painterResource(R.drawable.amane), null, Modifier.size(artSize))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 12.dp)) {
                            Text(task.name, fontSize = if (single) 30.sp else 23.sp,
                                textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                            Text(current, fontSize = if (single && !compact) 72.sp else 40.sp,
                                fontWeight = FontWeight.Medium)
                            Text(if (task.hourMinute == null) "倒计时结束" else "闹钟响铃中",
                                style = MaterialTheme.typography.titleMedium)
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Button({ model.act(task, "later") },
                                Modifier.pressFeedback().fillMaxWidth().heightIn(min = if (single) 80.dp else 68.dp),
                                shape = RoundedCornerShape(28.dp)) {
                                Text("贪睡  ${task.snoozeMinutes} 分钟", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            }
                            SwipeToStop(task.name) { model.act(task, "stop") }
                        }
                        if (!single) HorizontalDivider(Modifier.padding(top = 20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeToStop(name: String, stop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var distance by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(92.dp)
        .background(colors.secondaryContainer, RoundedCornerShape(32.dp))
        .semantics {
            contentDescription = "向右滑动关闭$name"
            customActions = listOf(CustomAccessibilityAction("关闭$name") { stop(); true })
        }) {
        val travel = with(LocalDensity.current) { (maxWidth - 84.dp).toPx().coerceAtLeast(1f) }
        Box(Modifier.fillMaxSize().draggable(
            state = rememberDraggableState { delta -> distance = (distance + delta).coerceIn(0f, travel) },
            orientation = Orientation.Horizontal,
            onDragStopped = {
                if (dismissedBySwipe(distance, travel)) stop()
                distance = 0f
            }
        ), contentAlignment = Alignment.CenterStart) {
            Text("向右滑动关闭", Modifier.fillMaxWidth().padding(start = 68.dp, end = 12.dp),
                color = colors.onSecondaryContainer, textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Box(Modifier.offset { IntOffset(distance.roundToInt(), 0) }.padding(start = 8.dp)
                .size(76.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("→", color = colors.onPrimary, fontSize = 36.sp)
            }
        }
    }
}
