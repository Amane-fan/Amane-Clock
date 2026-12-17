package com.amane.clock

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.*

@Composable
fun BrandSplash(finish: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        progress.animateTo(1f, tween(1000, easing = LinearEasing))
        finish()
    }
    val colors = MaterialTheme.colorScheme
    val glow = lerp(colors.background, colors.primary, .22f)
    val context = LocalContext.current
    val logo = remember(context) { requireNotNull(context.getDrawable(R.mipmap.launcher)) }
    Box(Modifier.fillMaxSize().graphicsLayer {
        alpha = ((1f - progress.value) / .22f).coerceIn(0f, 1f)
    }.background(Brush.radialGradient(listOf(glow, colors.background))).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }, contentAlignment = Alignment.Center) {
        // 首帧显示完整钟面，动画只增强刻度和指针。
        Canvas(Modifier.size(144.dp), contentDescription = "天音时钟") {
            logo.setBounds(0, 0, size.width.toInt(), size.height.toInt())
            logo.draw(drawContext.canvas.nativeCanvas)
        }
        Canvas(Modifier.size(212.dp)) {
            val reveal = FastOutSlowInEasing.transform(((progress.value - .08f) / .62f).coerceIn(0f, 1f))
            val radius = size.minDimension / 2
            drawCircle(colors.primary.copy(alpha = .28f), radius - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
            repeat(12) { tick ->
                rotate(tick * 30f) {
                    val length = if (tick % 3 == 0) 10.dp else 5.dp
                    drawLine(colors.primary, Offset(center.x, 3.dp.toPx()),
                        Offset(center.x, (3.dp + length).toPx()), 2.dp.toPx(), StrokeCap.Round,
                        alpha = .6f + .4f * (reveal * 12 - tick).coerceIn(0f, 1f))
                }
            }
            // 指针沿头像外圈滑动，避开面部。
            rotate(-32f + 74f * reveal) {
                drawLine(colors.primary, Offset(center.x, radius * .15f),
                    Offset(center.x, radius * .29f), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        Text("Amane Clock", Modifier.offset(y = 134.dp).graphicsLayer {
            alpha = .8f + .2f * (progress.value / .28f).coerceAtMost(1f)
        }, color = colors.onBackground, style = MaterialTheme.typography.headlineSmall,
            letterSpacing = 1.sp)
    }
}
