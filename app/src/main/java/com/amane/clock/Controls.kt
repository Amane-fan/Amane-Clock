package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
fun Wheels(seconds: Int, alarm: Boolean = false, change: (Int) -> Unit) {
    Row {
        listOf(3600, 60, 1).take(if (alarm) 2 else 3).forEachIndexed { i, unit ->
            val max = if (i == 0) 23 else 59
            val current = seconds / unit % (max + 1)
            val pager = rememberPagerState(initialPage = current) { max + 1 }
            val latestChange by rememberUpdatedState(change)
            val total by rememberUpdatedState(seconds)
            LaunchedEffect(current) {
                if (!pager.isScrollInProgress && current != pager.currentPage) pager.scrollToPage(current)
            }
            LaunchedEffect(pager) {
                snapshotFlow { pager.currentPage }.collect { page ->
                    val previous = total / unit % (max + 1)
                    if (page != previous) latestChange(total + (page - previous) * unit)
                }
            }
            VerticalPager(pager, Modifier.width(90.dp).height(132.dp),
                pageSize = PageSize.Fixed(44.dp), contentPadding = PaddingValues(vertical = 44.dp)) { page ->
                val selected = pager.currentPage == page
                val colors = MaterialTheme.colorScheme
                Box(Modifier.fillMaxSize().padding(horizontal = 2.dp)
                    .background(if (selected) colors.secondaryContainer else Color.Transparent,
                        RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text("%02d".format(page) + "时分秒"[i], fontSize = if (selected) 22.sp else 16.sp,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurface.copy(alpha = .6f))
                }
            }
        }
    }
}

@Composable
fun Controls(model: ClockModel, task: Task, now: Long) {
    Dial(task, now)
    Row {
        task.actions().forEach { (op, label) ->
            TextButton({ model.act(task, op) }) { Text(label) }
        }
    }
}
