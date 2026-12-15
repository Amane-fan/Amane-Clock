package com.amane.clock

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

@Composable
fun Sakura(config: Config, content: @Composable () -> Unit) {
    val dark = config.dark(isSystemInDarkTheme())
    val context = LocalContext.current
    val pink = Color(0xffC5678B)
    val paper = Color(0xffFFF8FA)
    val ink = Color(0xff352F33)
    val night = Color(0xff1D161A)
    val blush = Color(0xffF5C7D9)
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
    MaterialTheme(base.copy(primary = visible, background = bg, surface = bg,
        onPrimary = if (visible.luminance() > .18f) Color.Black else Color.White), content = content)
}

@Composable
fun Branding(engine: Engine, showArt: Boolean) {
    var open by remember { mutableStateOf(false) }
    val config = engine.config
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showArt) Image(painterResource(R.drawable.amane), "戴耳机的天音", Modifier.size(76.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("天音时钟", style = MaterialTheme.typography.headlineSmall)
            Text("AMANE  CLOCK", fontSize = 11.sp, letterSpacing = 2.sp)
        }
        FilledTonalButton({ open = !open }) { Text("外观") }
    }
    androidx.compose.animation.AnimatedVisibility(open) {
        Column {
            Choices("主题", mapOf("system" to "系统", "light" to "浅色", "dark" to "深色", "black" to "纯黑"),
                config.theme) { engine.configure(config.copy(theme = it)) }
            if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("动态取色  ")
                Switch(config.dynamic, { engine.configure(config.copy(dynamic = it, color = "")) })
            }
            var color by remember(config.color) { mutableStateOf(config.color) }
            OutlinedTextField(color, { color = it.take(6) }, label = { Text("自定义色 · RRGGBB") },
                trailingIcon = {
                    TextButton({ engine.configure(config.copy(color = color, dynamic = false)) },
                        enabled = color.isEmpty() || color.matches(Regex("[0-9a-fA-F]{6}"))) { Text("应用") }
                })
            TextButton({ engine.configure(config.copy(dynamic = false, color = "")) }) { Text("恢复樱花粉") }
        }
    }
}
