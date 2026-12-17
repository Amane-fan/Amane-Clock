package com.amane.clock

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.view.View
import android.widget.RemoteViews

open class ClockWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as Engine).consumeColdStart()
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        (context.applicationContext as Engine).submit {
            try { updateWidgets(read(), saved("template:")) } finally { pending.finish() }
        }
    }
}
class AlarmWidget : ClockWidget()
class TimerWidget : ClockWidget()
class QuickWidget : ClockWidget()

fun Engine.updateWidgets(rows: List<Task>, library: List<Task>) {
    val manager = AppWidgetManager.getInstance(this)
    val selected = db.records().all().associate { it.id to it.data }
    for (provider in listOf(AlarmWidget::class.java, TimerWidget::class.java, QuickWidget::class.java)) {
        for (id in manager.getAppWidgetIds(ComponentName(this, provider))) {
            val view = RemoteViews(packageName, R.layout.widget)
            val alarm = provider == AlarmWidget::class.java
            val quick = provider == QuickWidget::class.java
            val options = when {
                alarm -> listOfNotNull(rows.nextAlarm())
                quick -> library
                else -> rows.timers()
            }
            val savedId = selected["widget:$id"]
            val index = options.indexOfFirst { it.id == savedId }
            val missing = quick && savedId != null && index < 0
            val t = if (missing) null else options.getOrNull(index.coerceAtLeast(0))
            val label = when {
                t == null -> if (quick) "请选择或创建模板" else if (alarm) "暂无闹钟" else "暂无计时"
                alarm -> t.name + " " + timeText(t.end)
                quick -> t.name + " " + durationText(t.duration)
                t.paused != null -> t.name + " 暂停 " + durationText(t.paused)
                else -> t.name
            }
            view.setTextViewText(R.id.title, label)
            view.setOnClickPendingIntent(R.id.title, PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            val buttons = listOf(R.id.first, R.id.second, R.id.third, R.id.next)
            (buttons + R.id.time).forEach { view.setViewVisibility(it, View.GONE) }
            fun bind(button: Int, text: String, command: String) {
                view.setViewVisibility(button, View.VISIBLE)
                view.setTextViewText(button, text)
                view.setOnClickPendingIntent(button, PendingIntent.getBroadcast(this, id,
                    Intent(this, Events::class.java).setAction(command), PendingIntent.FLAG_IMMUTABLE))
            }
            if (!alarm && t != null) {
                if (quick) bind(R.id.first, "开始", "launch/${t.id}")
                else {
                    if (t.paused == null) {
                        view.setViewVisibility(R.id.time, View.VISIBLE)
                        view.setChronometerCountDown(R.id.time, true)
                        view.setChronometer(R.id.time, t.deadline, null, true)
                    }
                    t.actions().forEachIndexed { i, (op, title) -> bind(buttons[i], title, "$op/${t.id}/${t.token}") }
                }
            }
            if (options.size > 1 || missing && options.isNotEmpty()) {
                val next = options[if (missing) 0 else (index.coerceAtLeast(0) + 1) % options.size]
                bind(R.id.next, "切换", "widget/$id/${next.id}")
            }
            manager.updateAppWidget(id, view)
        }
    }
}
