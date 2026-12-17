package com.amane.clock

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.layout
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
import kotlinx.coroutines.flow.first

private const val PAGE_MS = 150
internal val mainPages = listOf(Page.TIMER, Page.ALARMS, Page.SETTINGS)
internal val LocalPageActive = compositionLocalOf { true }

@Composable
fun PageTransition(target: Page, behindSplash: Boolean, content: @Composable (Page) -> Unit) {
    val transition = updateTransition(target, label = "主页切换")
    val prepared = remember { mutableStateListOf(target) }
    SideEffect { if (target !in prepared) prepared.add(target) }
    LaunchedEffect(target, behindSplash) {
        if (behindSplash) return@LaunchedEffect
        snapshotFlow { transition.currentState == target && !transition.isRunning }.first { it }
        // 每次空闲只准备一页。手动改选直接显示，离开主页或响铃时取消准备。
        for (page in mainPages) {
            if (page == target || page in prepared) continue
            awaitPageIdle()
            if (page !in prepared) prepared.add(page)
        }
    }

    for (page in mainPages) key(page) {
        // 在首次访问前也保留动画起点，跨页时中间页始终透明。
        val opacity by transition.animateFloat({ tween(PAGE_MS, easing = LinearOutSlowInEasing) },
            label = "页面透明度") { if (it == page) 1f else 0f }
        val offset by transition.animateFloat({ tween(PAGE_MS, easing = LinearOutSlowInEasing) },
            label = "页面位移") { page.ordinal.compareTo(it.ordinal).toFloat() }
        val active = page == target
        if (active || page in prepared) {
            val visible by remember { derivedStateOf { opacity > 0f } }
            Box(Modifier.fillMaxSize().zIndex(if (active) 1f else 0f).blockInput(!active)
                .layout { measurable, constraints ->
                    val child = measurable.measure(constraints)
                    layout(child.width, child.height) {
                        if (active || visible) child.placeWithLayer(0, 0) {
                            alpha = opacity
                            translationX = offset * size.width / 18f
                        }
                    }
                }) {
                CompositionLocalProvider(LocalPageActive provides active) { content(page) }
            }
        }
    }
}

@Composable
fun ClockNavigation(model: ClockModel) {
    val position by animateFloatAsState(mainPages.indexOf(model.page).toFloat(),
        tween(PAGE_MS, easing = LinearOutSlowInEasing), label = "选中位置")
    val colors = MaterialTheme.colorScheme
    NavigationBar {
        Box(Modifier.fillMaxWidth().selectableGroup(), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth(1f / mainPages.size)
                .graphicsLayer { translationX = position * size.width },
                contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(72.dp, 34.dp).background(colors.secondaryContainer, CircleShape))
            }
            Row {
                listOf("倒计时", "闹钟", "设置").forEachIndexed { index, label ->
                    val page = mainPages[index]
                    val selected = page == model.page
                    val color by animateColorAsState(
                        if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        tween(PAGE_MS), label = "导航文字")
                    val touches = remember { MutableInteractionSource() }
                    val pressed by touches.collectIsPressedAsState()
                    val amount by animateFloatAsState(if (pressed) 1f else 0f,
                        tween(if (pressed) 55 else 100), label = "导航按压")
                    Box(Modifier.weight(1f).height(64.dp)
                        .selectable(selected, interactionSource = touches, indication = null, role = Role.Tab) {
                            if (model.page != page) model.open(page)
                        }, contentAlignment = Alignment.Center) {
                        // 整格可点击，但只有与选中背景同尺寸的胶囊着色。
                        Box(Modifier.size(72.dp, 34.dp).graphicsLayer {
                            scaleX = 1f - .03f * amount
                            scaleY = scaleX
                        }, contentAlignment = Alignment.Center) {
                            Spacer(Modifier.matchParentSize().graphicsLayer { alpha = amount }
                                .background(colors.primary.copy(alpha = .17f), CircleShape))
                            Text(label, color = color)
                        }
                    }
                }
            }
        }
    }
}
