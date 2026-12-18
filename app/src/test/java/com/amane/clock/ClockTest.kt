package com.amane.clock

import org.junit.Assert.*
import org.junit.Test

class ClockTest {
    @Test fun slowRestoreRejectsEvenWhenUserChangedASettingBack() {
        val queue = mutableListOf<() -> Unit>()
        val prefs = ConfigUpdates(Config(), { queue.add(it) }, {}, { throw it })
        val confirmed = prefs.revision
        prefs.change { it.copy(splash = false) }
        prefs.change { it.copy(splash = true) }
        assertNotEquals(confirmed, prefs.revision)
        assertEquals(1, queue.size)
    }

    @Test fun appearanceSourceSurvivesBackupEvenWhenCustomHexMatchesPreset() {
        val saved = Config(theme = "black", color = "A78BCA", preset = true, splash = false)
        val custom = saved.copy(preset = false)
        for (value in listOf(saved, custom, custom.copy(color = "000000"), custom.copy(color = "ffffff"))) {
            val restored = decodeBackup(backupOf(emptyList(), emptyList(), value).encode()).preferences
            assertEquals(value, restored)
            assertEquals(value, decodeConfig(com.google.gson.Gson().toJson(value)))
        }
        assertEquals("纯黑 · 薰衣紫", saved.appearanceLabel())
        assertEquals("纯黑 · 自定义 #A78BCA", custom.appearanceLabel())
        for (hex in listOf("fff", "#ffeecc", "abcdeg", "1234567")) {
            assertFalse(backupOf(emptyList(), emptyList(), custom.copy(color = hex)).valid())
        }
    }

    @Test fun diagnosticsSeparateReceiptAndPlaybackAcrossMidnight() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val record = RingRecord("午休", 57599990, 57600020, received = 57600010, playAt = 57600090)
        val text = record.diagnostic(zone)
        assertTrue(text.contains("1970-01-01 23:59:59.990"))
        assertTrue(text.contains("1970-01-02 00:00:00.010"))
        assertTrue(text.contains("收到偏差 20 ms"))
        assertTrue(text.contains("收到至播放请求 80 ms"))
        val legacy = com.google.gson.Gson().fromJson(
            """{"name":"旧记录","actual":10,"planned":1}""", RingRecord::class.java)
        assertTrue(legacy.diagnostic(zone).contains("结束 未记录"))
    }

    @Test fun savingDuringAnotherWriteKeepsLatestDefaultsAndSeparateDrafts() {
        val queue = mutableListOf<() -> Unit>()
        lateinit var settings: ConfigUpdates
        val writes = mutableListOf<Config>()
        settings = ConfigUpdates(Config(), { queue.add(it) }, { value ->
            writes.add(value)
            if (writes.size == 1) {
                settings.change { it.copy(alarm = it.alarm.copy(minutes = 0, vibration = true)) }
                settings.change { it.copy(timer = it.timer.copy(snoozeMinutes = 30)) }
            }
        }, { throw it })
        val session = EditorSession()
        session.newTimer(settings.current, true)
        session.editor.reminder = Reminder(minutes = -2)
        settings.change { it.copy(timer = Reminder("content://tones/7", true, 3, 1)) }
        queue.removeAt(0)()
        assertTrue(queue.isEmpty())
        assertEquals(2, writes.size)
        val config = decodeBackup(backupOf(emptyList(), emptyList(), writes.last()).encode()).preferences
        assertEquals(-2, session.editor.reminder.minutes)
        session.newTimer(config, false)
        assertEquals(Reminder("content://tones/7", true, 3, 30), session.editor.reminder)
        assertEquals(Reminder(minutes = 0, vibration = true), EditorDraft(config, true).reminder)
        val template = countdown("茶", 60000, 0, 0).copy(minutes = 7)
        assertEquals(Reminder(minutes = 7), EditorDraft(config, source = template).reminder)
    }

    @Test fun malformedJsonCannotReplaceSettings() {
        val raw = backupOf(emptyList(), emptyList(), Config()).encode()
        assertThrows(Exception::class.java) { decodeBackup(raw.replace("\"preferences\"", "preferences")) }
    }

    @Test fun migratedReminderBackupRequiresBothCompleteGroups() {
        val old = """{"version":1,"alarms":[],"templates":[],"preferences":{"tone":"content://alarm/8","quick":90000,"key":"volume","boot":-1,"theme":"system","color":"","dynamic":false,"timerPrivate":true,"alarmPrivate":false,"lastSeconds":60,"splash":false}}"""
        val migrated = decodeBackup(old).preferences
        val raw = backupOf(emptyList(), emptyList(), migrated).encode()
        assertEquals(2, decodeBackup(raw).version)
        assertEquals("content://alarm/8", EditorDraft(migrated, true).reminder.tone)
        assertTrue(EditorDraft(migrated).reminder.privateOnly)
        assertFalse(EditorDraft(migrated, true).reminder.privateOnly)
        assertThrows(Exception::class.java) { decodeBackup(raw.replaceFirst("\"snoozeMinutes\":5", "\"snoozeMinutes\":31")) }
        assertThrows(Exception::class.java) { decodeBackup(raw.replaceFirst("\"snoozeMinutes\":5,", "")) }
        assertThrows(Exception::class.java) { decodeBackup(raw.replace("\"version\":2", "\"version\":3")) }
    }

    @Test fun restoreReportsSuccessOnlyAfterPreferencesPersist() {
        val queue = mutableListOf<() -> Unit>()
        var rejected = 0
        var completed = 0
        var fail = true
        val settings = ConfigUpdates(Config(), { queue.add(it) }, { check(!fail) }, {})
        fun restore() = settings.change(onFailure = { rejected++ }, onSaved = { completed++ }) { it.copy(theme = "black") }
        restore()
        assertEquals(0, completed)
        queue.removeAt(0)()
        assertEquals(0, completed)
        fail = false
        restore()
        queue.removeAt(0)()
        assertEquals(1, completed)
        restore()
        assertEquals(2, completed)
        assertEquals(1, rejected)
    }

    @Test fun quickPreferenceChangesMergeAndFailureRestoresLastSavedSelection() {
        val queue = mutableListOf<() -> Unit>()
        val saved = mutableListOf<Config>()
        var fail = false
        var errors = 0
        val settings = ConfigUpdates(Config(), { queue.add(it) }, {
            if (fail) error("磁盘已满")
            saved.add(it)
        }, { errors++ })
        settings.change { it.copy(theme = "black") }
        settings.change { it.copy(theme = "dark") }
        settings.change { it.copy(lastSeconds = 85) }
        queue.removeAt(0)()
        assertEquals("dark", saved.single().theme)
        assertEquals(85, saved.single().lastSeconds)
        fail = true
        settings.change { it.copy(splash = false) }
        queue.removeAt(0)()
        assertTrue(settings.current.splash)
        assertEquals(1, errors)
        fail = false
        settings.change { it.copy(splash = false) }
        queue.removeAt(0)()
        assertFalse(saved.last().splash)
    }

    @Test fun duplicateTimerSubmissionIsIgnoredUntilCompletionAndFailureCanRetry() {
        val submission = Submission()
        val completions = mutableListOf<(Result<String>) -> Unit>()
        val results = mutableListOf<String>()
        fun start() = submission.run<String>({ completions.add(it) }) {
            results.add(it.getOrDefault("失败"))
        }
        start()
        start()
        assertEquals(1, completions.size)
        completions.single()(Result.failure(IllegalStateException()))
        assertFalse(submission.busy)
        start()
        completions.last()(Result.success("新倒计时"))
        assertEquals(listOf("失败", "新倒计时"), results)
        assertFalse(submission.busy)
    }

    @Test fun addingTimerSurvivesNavigationAndAlarmEditing() {
        val session = EditorSession()
        val config = Config(lastSeconds = 60)
        session.newTimer(config, adding = true)
        session.editor.name = "茶"
        session.editor.seconds = 85
        session.open(Page.ALARMS)
        session.open(Page.ALARM_EDIT, config, countdown("起床", 0, 0, 0).copy(hourMinute = 480))
        assertEquals(28800, session.editor.seconds)
        session.editor.name = "早班"
        session.open(Page.SETTINGS)
        session.open(Page.TIMER)
        assertTrue(session.isAddingTimer)
        assertEquals("茶", session.editor.name)
        assertEquals(85, session.editor.seconds)
        session.newTimer(config, adding = false)
        assertFalse(session.isAddingTimer)
        assertEquals("", session.editor.name)
        assertEquals(60, session.editor.seconds)
    }

    @Test fun midnightPreviewAndScheduledInstantMatchOnSunday() {
        val now = java.time.ZonedDateTime.parse("2026-12-20T00:00:00+08:00")
        val alarm = countdown("周日", 0, 0, 0).copy(hourMinute = 0, days = "7")
        assertEquals("2026-12-27T00:00+08:00", alarm.next(now).toString())
        assertEquals(alarm.next(now).toInstant().toEpochMilli(), alarm.schedule(now, 500).end)
        assertEquals("2026-12-21T00:00+08:00", alarm.copy(days = "1234567").next(now).toString())
    }
    @Test fun countdownPreviewCrossesMidnight() {
        val now = java.time.ZonedDateTime.parse("2026-12-18T23:50:00+08:00")
        assertEquals("明天 00:20", endLabel(now, 1800))
    }
    @Test fun oldQuickIsNotLastStartAndDefaultsStayIndependent() {
        val old = """{"version":1,"alarms":[],"templates":[],"preferences":{"tone":"","quick":90000,"key":"volume","boot":-1,"theme":"system","color":"","dynamic":false}}"""
        val defaults = decodeBackup(old).preferences
        assertEquals(1, EditorDraft(defaults).reminder.minutes)
        assertEquals(5, EditorDraft(defaults, alarm = true).reminder.minutes)
        assertTrue(defaults.splash)
        assertEquals(1800, defaults.lastSeconds)
        val changed = defaults.copy(timer = defaults.timer.copy(privateOnly = true))
        val restored = decodeBackup(backupOf(emptyList(), emptyList(), changed).encode()).preferences
        assertTrue(restored.timer.privateOnly)
        assertFalse(restored.alarm.privateOnly)
    }
    @Test fun disablingSplashPreservesThemeAndReminders() {
        val raw = """{"version":1,"alarms":[],"templates":[],"preferences":{"tone":"","quick":90000,"key":"volume","boot":-1,"theme":"black","color":"","dynamic":false,"timerPrivate":true,"alarmPrivate":false,"lastSeconds":60,"splash":false}}"""
        val backup = decodeBackup(raw)
        assertFalse(decodeBackup(backup.encode()).preferences.splash)
        assertTrue(backup.preferences.dark(false))
        assertTrue(backup.preferences.timer.privateOnly)
        assertFalse(backup.preferences.alarm.privateOnly)
    }
    @Test fun wheelsWrapWithoutCarrying() {
        assertEquals(59, wheelValue(-1, 60))
        assertEquals(0, wheelValue(24, 24))
    }
    @Test fun shortCountdownEndsOnce() {
        val timer = countdown("午休", 10000, 500, 100000)
        assertEquals(1000L, timer.left(9500))
        assertEquals(110000L, timer.end)
        val result = timer.tick(10500)
        assertTrue(result.ringing)
        assertEquals(result, result.tick(11000))
    }
    @Test fun duplicateDeliveryIsIgnored() {
        val task = countdown("午休", 1000, 0, 500)
        val alert = task.deliver(task.token, 1000)!!
        assertNull(alert.deliver(task.token, 1001))
    }
    @Test fun silentMediaForcesVibration() {
        assertEquals(Output.VIBRATE, countdown("午休", 1000, 0, 0).output(0, true))
    }
    @Test fun privateTimerNeverChoosesSpeaker() {
        val t = countdown("午休", 1000, 0, 0).copy(privateOnly = true)
        assertEquals(Output.VIBRATE, t.output(5, false))
        assertEquals(Output.HEADSET, t.output(5, true))
    }
    @Test fun selectionSurvivesDelivery() {
        val task = countdown("午休", 1, 0, 1).copy(tone = "content://music/1")
        assertEquals("content://music/1", task.deliver(task.token, 1)!!.tone)
    }
    @Test fun snoozeRejectsOldDismissal() {
        val t = countdown("午休", 1000, 0, 0).tick(1000)
        val later = t.snooze(1200, 1500)
        assertEquals(300000L, later.left(1200))
        val ringingAgain = later.tick(301200)
        assertNull(listOf(ringingAgain).target("stop", t.id, t.token))
        assertTrue(ringingAgain.ringing)
        assertFalse(later.ringing)
    }
    @Test fun pauseAndExtendInvalidateOriginalEnd() {
        val t = countdown("学习", 10000, 0, 0)
        val paused = t.adjust("pause", 2500, 2500)
        assertEquals(7500L, paused.left(15000))
        val resumed = paused.adjust("resume", 15000, 15000).adjust("plus", 16000, 16000)
        assertNull(resumed.deliver(t.token, 83000))
        assertEquals(82500L, resumed.end)
    }
    @Test fun notificationHasResumeOnlyWhenPaused() {
        val t = countdown("午休", 10000, 0, 0).adjust("pause", 300, 300)
        assertEquals(listOf("继续", "+1 分钟", "取消"), t.actions().map { it.second })
    }
    @Test fun sameNameTimersHaveIndependentControls() {
        val a = countdown("学习", 5000, 0, 0)
        val b = countdown("学习", 5000, 0, 0)
        assertEquals(listOf(b), listOf(a.tick(5000), b).timers())
        val selected = listOf(a, b).target("pause", b.id, b.token)!!
        assertEquals(4000L, selected.adjust("pause", 1000, 1000).left(4000))
        assertEquals(1000L, a.left(4000))
    }
    @Test fun weekdayAlarmSkipsWeekend() {
        val friday = java.time.ZonedDateTime.parse("2026-12-11T09:00:00+08:00")
        val alarm = countdown("上班", 1, 0, 0).copy(hourMinute = 480, days = "12345")
        assertEquals("2026-12-14T08:00+08:00", alarm.next(friday).toString())
    }
    @Test fun independentReminderLimits() {
        val a = countdown("课", 1000, 0, 0)
        assertEquals(60000L, a.limitMs())
        assertEquals(300000L, a.copy(hourMinute = 500).limitMs())
        assertEquals(120000L, a.copy(snoozeMinutes = 2).snooze(0, 0).end)
    }
    @Test fun mixedBatchRequiresHeadphones() {
        val a = countdown("A", 10, 0, 0).copy(id = "a", tone = "a").tick(10)
        val b = a.copy(id = "b", privateOnly = true, tone = "b")
        val lead = listOf(b, a).merged()
        assertEquals("a", lead.tone)
        assertEquals(Output.VIBRATE, lead.output(5, false))
    }
    @Test fun bootSkipsMissedAndRebasesFuture() {
        val task = countdown("学习", 10000, 1000, 10000)
        assertNull(task.restore(21000, 500))
        assertEquals(5000L, task.restore(15000, 500)!!.left(500))
        assertEquals(9000L, task.adjust("pause", 2000, 11000).restore(30000, 1)!!.left(2))
    }
    @Test fun templateStartsIndependentCopy() {
        val template = countdown("午休", 9000, 0, 0).copy(privateOnly = true)
        val started = template.startCopy(5000, 7000)
        assertEquals(16000L, started.end)
        assertEquals(9000L, template.end)
        assertTrue(started.privateOnly)
    }
    @Test fun widgetSkipsDisabledAlarm() {
        val t = countdown("早", 1000, 0, 0).copy(hourMinute = 300)
        assertEquals("晚", listOf(t.copy(enabled = false), t.copy(name = "晚", end = 4000)).nextAlarm()?.name)
    }
    @Test fun recordRetentionEndsAfterSevenDays() {
        val record = RingRecord("午休", 900, 1000)
        assertTrue(record.visible(604801000))
        assertFalse(record.visible(604801001))
    }
    @Test fun backupExcludesLiveTimerAndRejectsUnknownVersion() {
        val t = countdown("学习", 5000, 0, 0)
        val backup = backupOf(listOf(t, t.copy(hourMinute = 10)), listOf(t), Config())
        assertEquals(1, backup.alarms.size)
        assertFalse(backup.copy(version = 99).valid())
        assertTrue(backup.valid())
    }
    @Test fun blackThemeOverridesSystemLight() {
        assertTrue(Config(theme = "black").dark(false))
        assertFalse(Config(theme = "light").dark(true))
        assertTrue(Config().dark(true))
    }
    @Test fun oneShotEndsOnCompletionNotMinuteBoundary() {
        val once = countdown("长音频", 10, 0, 0).copy(minutes = -2)
        assertEquals(Long.MAX_VALUE, once.limitMs())
    }
    @Test fun backupRoundTripPreservesHeadsetPolicy() {
        val alarm = countdown("起床", 1, 0, 0).copy(hourMinute = 420, privateOnly = true)
        val raw = backupOf(listOf(alarm), emptyList(), Config()).encode()
        val restored = decodeBackup(raw).alarms.single()
        assertEquals(Output.VIBRATE, restored.output(6, false))
        assertEquals(420, restored.hourMinute)
        assertTrue(runCatching { decodeBackup(raw.dropLast(1)) }.isFailure)
    }
    @Test fun headphonePreviewCannotSwitchToSpeakerOnDisconnect() {
        val normal = countdown("午休", 1000, 0, 0)
        val preview = normal.previewTone("content://alarm/3", headphonesConnected = true)
        assertEquals("content://alarm/3", preview.tone)
        assertEquals(Output.HEADSET, preview.output(6, true))
        assertEquals(Output.VIBRATE, preview.output(6, false))
        assertEquals(Output.SPEAKER, normal.output(6, false))
    }
    @Test fun ringPageWaitsForRestoredTasks() {
        val ringing = countdown("午休", 10, 0, 0).tick(10)
        assertFalse(emptyList<Task>().shouldClosePage(loaded = false))
        assertFalse(listOf(ringing).shouldClosePage(loaded = true))
        assertTrue(listOf(ringing.snooze(20, 20)).shouldClosePage(loaded = true))
    }
    @Test fun unlockOnlyOpensStillRingingLockedReminder() {
        val alert = countdown("午休", 10, 0, 0).tick(10)
        val waiting = listOf(alert).lockedReminders(true)
        assertTrue(listOf(alert).needsReminderPage(waiting))
        assertFalse(listOf(alert.snooze(12, 12)).needsReminderPage(waiting))
        assertFalse(listOf(alert).needsReminderPage(listOf(alert).lockedReminders(false)))
        assertFalse(emptyList<Task>().needsReminderPage(waiting))
    }
    @Test fun largeDismissControlRequiresDeliberateSwipe() {
        assertFalse(dismissedBySwipe(0f, 300f))
        assertFalse(dismissedBySwipe(70f, 300f))
        assertTrue(dismissedBySwipe(245f, 300f))
    }
    @Test fun shortTimersKeepIndependentWakeupsDuringSleep() {
        val first = countdown("一", 10000, 0, 100000)
        val second = countdown("二", 72000, 0, 100000)
        assertEquals(110000L, first.wakeAt(0, 100000))
        assertEquals(172000L, second.wakeAt(10000, 110000))
        assertNull(first.adjust("pause", 500, 100500).wakeAt(500, 100500))
        assertNull(first.tick(10000).wakeAt(10000, 110000))
    }
    @Test fun lateBroadcastIsDistinguishedFromSlowPlayback() {
        val log = RingRecord("午休", 100000, 133500, received = 133000, serviceAt = 133600, playAt = 133900)
        assertEquals(33000L, log.deliveryDelay)
        assertEquals(900L, log.toPlayback)
        assertNull(RingRecord("旧记录", 0, 10).deliveryDelay)
    }
    @Test fun recoveredHeadphonesStopOnlyTemporaryVibration() {
        var vibrating = false
        val alert = countdown("午休", 70000, 0, 0).tick(70000)
        val output = ReminderVibration(alert) { vibrating = it }
        output.unavailable()
        assertTrue(vibrating)
        output.playing()
        assertFalse(vibrating)
        output.unavailable()
        assertTrue(vibrating)
        output.close()
        assertFalse(vibrating)
    }
    @Test fun explicitVibrationAndPlaybackInterruptionStayProtected() {
        val timer = countdown("午休", 70000, 0, 0).tick(70000)
        var vibrating = false
        val requested = ReminderVibration(timer.copy(vibration = true)) { vibrating = it }
        requested.start()
        assertTrue(vibrating)
        requested.playing()
        assertTrue(vibrating)
        requested.close()
        assertFalse(vibrating)
        val interrupted = ReminderVibration(timer) { vibrating = it }
        interrupted.playing()
        interrupted.interrupted()
        interrupted.playing()
        assertTrue(vibrating)
        interrupted.close()
        assertFalse(vibrating)
    }
    @Test fun slowBluetoothRouteWaitsSilentlyButHasABoundedFallback() {
        val task = countdown("午休", 70000, 0, 0).tick(70000)
        var vibrating = false
        val output = ReminderVibration(task) { vibrating = it }
        assertEquals(RouteCheck.WAIT, checkRoute(250, 5, false))
        assertEquals(RouteCheck.PLAY, checkRoute(750, 5, true))
        output.playing()
        assertFalse(vibrating)
        assertEquals(RouteCheck.FALLBACK, checkRoute(1000, 5, false))
        assertEquals(RouteCheck.FALLBACK, checkRoute(250, 0, true))
    }
}
