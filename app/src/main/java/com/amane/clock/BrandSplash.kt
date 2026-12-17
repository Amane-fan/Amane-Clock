package com.amane.clock

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*

@Composable
fun BrandSplash(finish: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1000, easing = LinearEasing))
        finish()
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().graphicsLayer {
        alpha = ((1f - progress.value) / .22f).coerceIn(0f, 1f)
    }.background(colors.background).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.amane), "天音", Modifier.size(110.dp).graphicsLayer {
                alpha = (progress.value / .32f).coerceAtMost(1f)
            })
            Canvas(Modifier.fillMaxSize()) {
                val reveal = FastOutSlowInEasing.transform(((progress.value - .08f) / .62f).coerceIn(0f, 1f))
                val radius = size.minDimension / 2
                repeat(12) { tick ->
                    rotate(tick * 30f) {
                        val length = if (tick % 3 == 0) 10.dp else 5.dp
                        drawLine(colors.primary, Offset(center.x, 3.dp.toPx()),
                            Offset(center.x, (3.dp + length).toPx()), 2.dp.toPx(), StrokeCap.Round,
                            alpha = (reveal * 12 - tick).coerceIn(0f, 1f))
                    }
                }
                // 指针沿头像外圈滑动，避开面部。
                rotate(-32f + 74f * reveal) {
                    drawLine(colors.primary, Offset(center.x, radius * .22f),
                        Offset(center.x, radius * .35f), 3.dp.toPx(), StrokeCap.Round, alpha = reveal)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("Amane Clock", Modifier.graphicsLayer {
            alpha = ((progress.value - .18f) / .28f).coerceIn(0f, 1f)
        }, color = colors.onBackground, style = MaterialTheme.typography.headlineSmall,
            letterSpacing = 1.sp)
    }
}
