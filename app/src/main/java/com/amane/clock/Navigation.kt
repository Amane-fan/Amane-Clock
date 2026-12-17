package com.amane.clock

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex

private const val PAGE_MS = 200

@Composable
fun PageTransition(target: Page, content: @Composable (Page) -> Unit) {
    AnimatedContent(target, transitionSpec = {
        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
        val enter = fadeIn(tween(PAGE_MS)) + slideInHorizontally(tween(PAGE_MS)) { direction * it / 14 }
        val exit = fadeOut(tween(PAGE_MS)) + slideOutHorizontally(tween(PAGE_MS)) { -direction * it / 14 }
        (enter togetherWith exit).using(null)
    }, label = "主页切换") { page ->
        val active = page == target
        val guard = Modifier.zIndex(if (active) 1f else 0f).blockInput(!active)
        Box(guard.fillMaxSize()) { content(page) }
    }
}

@Composable
fun ClockNavigation(pages: List<Page>, model: ClockModel) {
    val position by animateFloatAsState(pages.indexOf(model.page).toFloat(), tween(PAGE_MS), label = "选中位置")
    val colors = MaterialTheme.colorScheme
    NavigationBar {
        Box(Modifier.fillMaxWidth().selectableGroup(), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth(1f / pages.size)
                .graphicsLayer { translationX = position * size.width },
                contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(72.dp, 34.dp).background(colors.secondaryContainer, CircleShape))
            }
            Row {
                listOf("倒计时", "闹钟", "设置").forEachIndexed { index, label ->
                    val page = pages[index]
                    val selected = page == model.page
                    val color by animateColorAsState(
                        if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        tween(PAGE_MS), label = "导航文字")
                    Box(Modifier.weight(1f).height(64.dp).pressFeedback()
                        .selectable(selected, role = Role.Tab) { if (model.page != page) model.open(page) },
                        contentAlignment = Alignment.Center) { Text(label, color = color) }
                }
            }
        }
    }
}
