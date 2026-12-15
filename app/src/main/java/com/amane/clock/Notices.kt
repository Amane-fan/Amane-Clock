package com.amane.clock

import android.app.*
import android.content.Intent

fun Engine.notifyTasks(rows: List<Task>) {
    val ringing = rows.filter { it.ringing }
    val service = Intent(this, RingService::class.java)
    if (ringing.isEmpty()) {
        stopService(service)
        notices.cancel(1)
    } else {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(android.os.PowerManager::class.java).isInteractive
        service.putExtra("locked", locked)
        notices.notify(1, alert(ringing))
        runCatching { startForegroundService(service) }.onFailure {
            main.post { warning = "后台播放受限，请检查权限" }
        }
    }
    val timers = rows.timers()
    notices.activeNotifications.filter { it.id == 2 && timers.none { t -> t.id == it.tag } }
        .forEach { notices.cancel(it.tag, 2) }
    timers.forEach { t ->
        val n = Notification.Builder(this, "timers").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(t.name).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (t.paused != null) n.setContentText("已暂停 · " + durationText(t.paused))
        else n.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.end)
        t.actions().forEach { (op, label) -> n.addAction(0, label, action(t, op)) }
        notices.notify(t.id, 2, n.build())
    }
}

fun Engine.reminderIntent() = Intent(this, RingActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

fun Engine.alert(rows: List<Task>): Notification {
    val t = rows.first()
    val open = PendingIntent.getActivity(this, 0, reminderIntent(), PendingIntent.FLAG_IMMUTABLE)
    return Notification.Builder(this, "due").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle("时间到了 · ${t.name}").setContentText(rows.joinToString { it.name })
        .setFullScreenIntent(open, true).setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setPublicVersion(Notification.Builder(this, "due").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("天音时钟 · 时间到了").setContentIntent(open).build())
        .addAction(0, "贪睡", action(t, "later"))
        .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_ALARM)
        .addAction(0, "关闭", action(t, "stop")).build()
}
