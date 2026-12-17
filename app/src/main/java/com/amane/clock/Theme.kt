package com.amane.clock

import androidx.compose.ui.Modifier

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*

private object SilentControls : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) = Unit
}

@Composable
fun Sakura(config: Config, content: @Composable () -> Unit) {
    val colors = sakuraColors(LocalContext.current, config, isSystemInDarkTheme())
    CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides SilentControls) {
        MaterialTheme(colors, content = content)
    }
}

// 开屏与主页共用默认色值，展示首帧时无需先创建完整的 Material 主题。
internal object SakuraPalette {
    const val PINK = 0xffC5678B
    const val PAPER = 0xffFFF8FA
    const val INK = 0xff352F33
    const val NIGHT = 0xff1D161A
    const val BLUSH = 0xffF5C7D9
}

internal fun sakuraColors(context: android.content.Context, config: Config, systemDark: Boolean): ColorScheme {
    val dark = config.dark(systemDark)
    val pink = Color(SakuraPalette.PINK)
    val paper = Color(SakuraPalette.PAPER)
    val ink = Color(SakuraPalette.INK)
    val night = Color(SakuraPalette.NIGHT)
    val blush = Color(SakuraPalette.BLUSH)
    val base = when {
        config.dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = blush, secondaryContainer = Color(0xff583144),
            surface = night, background = night, onBackground = paper, onSurface = paper)
        else -> lightColorScheme(primary = pink, secondaryContainer = blush, onSecondaryContainer = ink,
            surface = paper, background = paper, onBackground = ink, onSurface = ink)
    }
    val accent = config.color.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
        ?.let { Color(android.graphics.Color.parseColor("#$it")) } ?: base.primary
    val bg = if (config.theme == "black") Color.Black else base.background
    val visible = when {
        dark && accent.luminance() < .28f -> lerp(accent, Color.White, .65f)
        !dark && accent.luminance() > .42f -> lerp(accent, Color.Black, .46f)
        else -> accent
    }
    return base.copy(primary = visible, background = bg, surface = bg,
        onPrimary = if (visible.luminance() > .18f) Color.Black else Color.White)
}

@Composable
fun Header(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back == null) Image(painterResource(R.drawable.amane_small), "天音", Modifier.size(40.dp))
        else IconButton(back, Modifier.pressFeedback()) { Text("‹", fontSize = 32.sp) }
        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        actions()
    }
}

@Composable
fun Appearance(engine: Engine) {
    val config = engine.config
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    TextButton({ open = !open }, Modifier.pressFeedback()) { Text("外观") }
    androidx.compose.animation.AnimatedVisibility(open) {
        Column {
            Choices("主题", mapOf("system" to "系统", "light" to "浅色", "dark" to "深色", "black" to "纯黑"),
                config.theme) { engine.configure { latest -> latest.copy(theme = it) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("开屏动画  ")
                Switch(config.splash, { engine.configure { latest -> latest.copy(splash = it) } })
            }
            if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("动态取色  ")
                Switch(config.dynamic, { engine.configure { latest -> latest.copy(dynamic = it, color = "") } })
            }
            var color by remember(config.color) { mutableStateOf(config.color) }
            OutlinedTextField(color, { color = it.take(6) }, label = { Text("自定义色 · RRGGBB") },
                trailingIcon = {
                    TextButton({ engine.configure { latest -> latest.copy(color = color, dynamic = false) } },
                        Modifier.pressFeedback(color.isEmpty() || color.matches(Regex("[0-9a-fA-F]{6}"))), enabled = color.isEmpty() || color.matches(Regex("[0-9a-fA-F]{6}"))) { Text("应用") }
                })
            TextButton({ engine.configure { latest -> latest.copy(dynamic = false, color = "") } }, Modifier.pressFeedback()) { Text("恢复樱花粉") }
        }
    }
}
