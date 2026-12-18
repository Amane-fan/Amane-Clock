package com.amane.clock

import androidx.compose.ui.semantics.*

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
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val colors = remember(context, systemDark, config.theme, config.dynamic, config.color) {
        sakuraColors(context, config, systemDark)
    }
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
        secondaryContainer = if (config.color.isEmpty()) base.secondaryContainer else lerp(bg, visible, .24f),
        onSecondaryContainer = if (config.color.isEmpty()) base.onSecondaryContainer else base.onSurface,
        onPrimary = if (visible.luminance() > .18f) Color.Black else Color.White)
}

@Composable
fun Header(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back == null) Image(painterResource(R.drawable.amane_small), "天音", Modifier.size(40.dp))
        else IconButton(back, Modifier.pressFeedback().semantics { contentDescription = "返回" }) { Text("‹", fontSize = 32.sp) }
        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        actions()
    }
}

internal val presets = mapOf("" to "樱花粉", "A78BCA" to "薰衣紫", "78ACDD" to "晴空蓝",
    "74B9A3" to "薄荷绿", "EAA17C" to "蜜桃橙", "9299AA" to "月光灰")
private val modes = mapOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色", "black" to "纯黑")

internal fun Config.appearanceLabel(): String {
    val source = when {
        dynamic -> if (Build.VERSION.SDK_INT >= 31) "动态取色" else "动态取色不可用，使用樱花粉"
        preset || color.isEmpty() -> presets[color]
        else -> "自定义 #$color"
    }
    return "${modes[theme]} · $source"
}

@Composable
private fun Preview(config: Config) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val colors = remember(context, systemDark, config.theme, config.dynamic, config.color) {
        sakuraColors(context, config, systemDark)
    }
    Surface(Modifier.fillMaxWidth(), color = colors.background, shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, colors.primary), contentColor = colors.onSurface) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("07:30", style = MaterialTheme.typography.displayMedium, color = colors.primary)
            Surface(color = colors.primary, contentColor = colors.onPrimary,
                shape = MaterialTheme.shapes.medium) {
                Text("工作日闹钟", Modifier.padding(10.dp))
            }
        }
    }
}

@Composable
fun Appearance(engine: Engine) {
    val config = engine.config
    var custom by remember { mutableStateOf(false) }
    Preview(config)
    Text(config.appearanceLabel())
    Group("显示模式") {
        modes.forEach { (mode, title) ->
            Setting(title, selected = config.theme == mode) { engine.configure { it.copy(theme = mode) } }
        }
    }
    Group("配色") {
        if (Build.VERSION.SDK_INT >= 31) Setting("动态取色", "使用系统配色", selected = config.dynamic) {
            engine.configure { it.copy(dynamic = true, color = "", preset = false) }
        }
        presets.forEach { (hex, name) ->
            val sample = Color(android.graphics.Color.parseColor("#" + hex.ifEmpty { "C5678B" }))
            Setting(name, selected = !config.dynamic && (config.preset || hex.isEmpty()) && config.color == hex,
                swatch = sample) {
                engine.configure { it.copy(color = hex, dynamic = false, preset = hex.isNotEmpty()) }
            }
        }
        Setting("自定义颜色", if (!config.preset && config.color.isNotEmpty()) "当前 #${config.color}" else "调色或输入六位色值",
            expand = true) { custom = true }
    }
    TextButton({ engine.configure { it.copy(dynamic = false, color = "", preset = false) } },
        Modifier.pressFeedback()) { Text("恢复樱花粉") }
    Panel(custom, { custom = false }) {
        ColorPicker(config, { custom = false }) { hex ->
            if (custom) {
                custom = false
                engine.configure { it.copy(color = hex, dynamic = false, preset = false) }
            }
        }
    }
}

@Composable
private fun ColorPicker(config: Config, cancel: () -> Unit, apply: (String) -> Unit) {
    var hex by remember { mutableStateOf(config.color.ifEmpty { "C5678B" }) }
    var rgb by remember { mutableIntStateOf(hex.toInt(16)) }
    val valid = hex.matches(Regex("[0-9a-fA-F]{6}"))
    val preview = rgb.toString(16).padStart(6, '0').uppercase()
    Preview(config.copy(color = preview, dynamic = false, preset = false))
    OutlinedTextField(hex, {
        hex = it
        if (it.matches(Regex("[0-9a-fA-F]{6}"))) rgb = it.toInt(16)
    }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("颜色 · RRGGBB") }, isError = !valid)
    if (!valid) Text("请输入六位 0–9 或 A–F，不含 #。预览保留上次有效颜色。")
    listOf("红", "绿", "蓝").forEachIndexed { index, name ->
        val shift = 16 - index * 8
        val channel = (rgb shr shift) and 255
        val mask = (255 shl shift).inv()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$name $channel", Modifier.widthIn(min = 64.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val low = rgb and mask
                Spacer(Modifier.fillMaxWidth().height(16.dp).background(Brush.horizontalGradient(
                    listOf(Color(low or 0xff000000.toInt()), Color(low or mask.inv() or 0xff000000.toInt())))))
                Slider(channel.toFloat(), {
                    rgb = (rgb and mask) or (it.toInt() shl shift)
                    hex = rgb.toString(16).padStart(6, '0').uppercase()
                }, Modifier.semantics { contentDescription = name }, valueRange = 0f..255f)
            }
        }
    }
    Row {
        TextButton(cancel, Modifier.pressFeedback()) { Text("取消") }
        Button({ if (valid) apply(preview) }, Modifier.pressFeedback(valid), enabled = valid) { Text("应用颜色") }
    }
}
