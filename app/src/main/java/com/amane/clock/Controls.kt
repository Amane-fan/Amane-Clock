package com.amane.clock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun Wheels(seconds: Int, alarm: Boolean = false, change: (Int) -> Unit) {
    Row {
        listOf(3600, 60, 1).take(if (alarm) 2 else 3).forEachIndexed { i, unit ->
            val max = if (i == 0) 23 else 59
            val current = seconds / unit % (max + 1)
            AndroidView(factory = { context ->
                android.widget.NumberPicker(context).apply {
                    minValue = 0
                    maxValue = max
                    isHapticFeedbackEnabled = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setFormatter { "%02d".format(it) + "时分秒"[i] }
                }
            }, modifier = Modifier.width(90.dp).height(128.dp), update = { picker ->
                picker.value = current
                picker.setOnValueChangedListener { _, _, new -> change(seconds + (new - current) * unit) }
            })
        }
    }
}

fun Task.actions() = listOf(if (paused == null) "pause" to "暂停" else "resume" to "继续",
    "plus" to "+1 分钟", "cancel" to "取消")

@Composable
fun Controls(model: ClockModel, task: Task, now: Long) {
    Dial(task, now)
    Row {
        task.actions().forEach { (op, label) ->
            TextButton({ model.act(task, op) }) { Text(label) }
        }
    }
}
