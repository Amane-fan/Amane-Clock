package com.amane.clock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

private enum class Section(val title: String) {
    HOME("设置"), DEFAULTS("默认提醒设置"), PERMISSIONS("提醒权限"), THEME("外观与主题"),
    RECORDS("响铃记录"), BACKUP("备份与恢复"), ABOUT("关于天音时钟"),
    HELP("使用帮助"), CHANGES("更新日志"), LICENSE("开源许可")
}

@Composable
internal fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 8.dp, top = 10.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun Setting(title: String, summary: String = "", icon: ImageVector? = null,
                     checked: Boolean? = null, selected: Boolean? = null,
                     expand: Boolean = false, swatch: androidx.compose.ui.graphics.Color? = null, click: () -> Unit) {
    val touch = when {
        checked != null -> Modifier.toggleable(checked, role = Role.Switch) { click() }
        selected != null -> Modifier.semantics { this.selected = selected }.clickable(role = Role.RadioButton, onClick = click)
        else -> Modifier.clickable(role = Role.Button, onClick = click)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).pressFeedback().then(touch)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (swatch != null) Spacer(Modifier.size(24.dp).background(swatch, androidx.compose.foundation.shape.CircleShape))
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            checked != null -> Switch(checked, null)
            selected != null -> RadioButton(selected, null)
            expand -> Icon(Icons.Outlined.KeyboardArrowDown, null)
            else -> Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
}

@Composable
internal fun SettingsPage(engine: Engine) {
    var section by rememberSaveable { mutableStateOf(Section.HOME) }
    val states = rememberSaveableStateHolder()
    val active = LocalPageActive.current
    val parent = when (section) {
        Section.HELP, Section.CHANGES, Section.LICENSE -> Section.ABOUT
        else -> Section.HOME
    }
    val back = { section = parent }
    BackHandler(active && section != Section.HOME, back)
    states.SaveableStateProvider(section.name) {
        if (section == Section.RECORDS) {
            RecordsPage(engine, back)
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Header(section.title, if (section == Section.HOME) null else back)
                when (section) {
                    Section.HOME -> SettingsHome(engine) { section = it }
                    Section.DEFAULTS -> DefaultReminders(engine)
                    Section.PERMISSIONS -> Checks(engine)
                    Section.THEME -> Appearance(engine)
                    Section.BACKUP -> Migration(engine)
                    Section.ABOUT -> {
                        About(engine)
                        Setting("使用帮助") { section = Section.HELP }
                        Setting("更新日志") { section = Section.CHANGES }
                        Setting("开源许可") { section = Section.LICENSE }
                    }
                    Section.HELP -> Help()
                    Section.CHANGES -> Changes()
                    Section.LICENSE -> Licenses()
                    Section.RECORDS -> Unit
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

private val keyActions = mapOf(
    "volume" to ("调节音量" to "沿用系统音量键行为"),
    "stop" to ("关闭本次提醒" to "只关闭首个响铃任务，重复闹钟保留下次日程"),
    "later" to ("贪睡" to "只延后首个响铃任务"),
    "mute" to ("停止声音和振动" to "作用于当前全部响铃任务，保留提醒页面和原超时规则")
)

@Composable
private fun SettingsHome(engine: Engine, open: (Section) -> Unit) {
    val config = engine.config
    var keys by remember { mutableStateOf(false) }
    Group("提醒") {
        Setting("默认提醒设置", "分别设置倒计时和闹钟", Icons.Outlined.Notifications) { open(Section.DEFAULTS) }
        HorizontalDivider()
        Setting("提醒权限", permissionSummary(), Icons.Outlined.Lock) { open(Section.PERMISSIONS) }
        HorizontalDivider()
        Setting("响铃时按音量键", keyActions.getValue(config.key).first, Icons.Outlined.Settings,
            expand = true) { keys = true }
    }
    Group("个性化") {
        Setting("外观与主题", config.appearanceLabel(), Icons.Outlined.FavoriteBorder) { open(Section.THEME) }
        HorizontalDivider()
        Setting("开屏动画", "仅从桌面冷启动时播放", Icons.Outlined.PlayArrow, checked = config.splash) {
            engine.configure { it.copy(splash = !it.splash) }
        }
    }
    Group("数据") {
        Setting("响铃记录", "最近七天的提醒与输出详情", Icons.AutoMirrored.Outlined.List) { open(Section.RECORDS) }
        HorizontalDivider()
        Setting("备份与恢复", "导出或恢复本地文件", Icons.Outlined.Refresh) { open(Section.BACKUP) }
    }
    Group("其他") {
        Setting("关于天音时钟", BuildConfig.VERSION_NAME, Icons.Outlined.Info) { open(Section.ABOUT) }
    }
    Panel(keys, { keys = false }) {
        Text("仅在响铃界面获得焦点时生效")
        keyActions.forEach { (key, action) ->
            Setting(action.first, action.second, selected = key == config.key) {
                keys = false
                engine.configure { it.copy(key = key) }
            }
        }
        TextButton({ keys = false }, Modifier.pressFeedback()) { Text("取消") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Panel(show: Boolean, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    MotionPopup(show) { motion ->
        ModalBottomSheet(close, modifier = motion, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}
