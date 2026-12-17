package com.amane.clock

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*

// 只观察触摸，点击确认、拖出取消与无障碍操作仍交给原控件。
fun Modifier.pressFeedback(enabled: Boolean = true): Modifier = composed {
    var down by remember(enabled) { mutableStateOf(false) }
    val amount by animateFloatAsState(if (down) 1f else 0f,
        tween(if (down) 70 else 120), label = "按压")
    val observer = if (!enabled) Modifier else Modifier.pointerInput(enabled) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            awaitPointerEvent(PointerEventPass.Main)
            down = true
            try {
                waitForUpOrCancellation()
            } finally {
                down = false
            }
        }
    }
    this.then(observer).drawWithContent {
        val factor = 1f - .03f * amount
        scale(factor) {
            this@drawWithContent.drawContent()
            drawRoundRect(Color.Black.copy(alpha = .10f * amount),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension / 2))
        }
    }
}

@Composable
fun MotionPopup(visible: Boolean, content: @Composable (Modifier) -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    val transition = rememberTransition(state, label = "弹窗")
    val fraction by transition.animateFloat({ tween(180) }, label = "淡入缩放") { if (it) 1f else 0f }
    if (visible || !state.isIdle || state.currentState) {
        content(Modifier.blockInput(!visible).graphicsLayer {
            alpha = fraction
            scaleX = .96f + .04f * fraction
            scaleY = scaleX
        })
    }
}

fun Modifier.blockInput(blocked: Boolean): Modifier = if (!blocked) this else
    clearAndSetSemantics { }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@Composable
fun <T : Any> PopupValue(value: T?, content: @Composable (T, Modifier) -> Unit) {
    var previous by remember { mutableStateOf(value) }
    if (value != null) SideEffect { previous = value }
    MotionPopup(value != null) { modifier ->
        (value ?: previous)?.let { content(it, modifier) }
    }
}
