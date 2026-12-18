package com.amane.clock

import android.app.Service
import android.content.*
import android.media.*
import android.media.AudioDeviceInfo.*
import android.os.*

class RingService : Service() {
    private val engine get() = application as Engine
    private val waiting = mutableSetOf<String>()
    private val unlock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                showPendingPage()
                waiting.clear()
            }
        }
    }
    private fun showPendingPage() {
        if (!engine.tasks.needsReminderPage(waiting) || engine.ringVisible) return
        if (android.provider.Settings.canDrawOverlays(this)) {
            runCatching { startActivity(engine.reminderIntent()) }
                .onFailure { engine.warning = "系统限制后台跳转，请从提醒通知进入" }
        }
    }
    override fun onCreate() {
        super.onCreate()
        engine.consumeColdStart()
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlock, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(unlock, filter)
    }
    private val expiry = Handler(Looper.getMainLooper())
    private val guard by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Amane:Reminder")
            .apply { setReferenceCounted(false) }
    }
    private val muted = mutableSetOf<String>()
    private var audio: Sound? = null
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val rows = engine.tasks.filter { it.ringing }
        if (rows.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1, engine.alert(rows))
        // 保证纯振动时的限时结束也能在熄屏后执行。
        guard.acquire(61 * 60 * 1000L)
        engine.releaseBridge()
        val started = System.currentTimeMillis()
        engine.submit {
            rows.forEach { task -> record(task) { it.copy(serviceAt = it.serviceAt ?: started) } }
        }
        expiry.removeCallbacksAndMessages(null)
        waiting.retainAll(rows.map { it.token }.toSet())
        waiting.addAll(rows.lockedReminders(intent?.getBooleanExtra("locked", false) == true))
        // 先让系统全屏通知接管。仅在用户授权且仍未显示时补开页面。
        if (waiting.isNotEmpty()) expiry.postDelayed({ showPendingPage() }, 1200)
        rows.filter { it.limitMs() != Long.MAX_VALUE }.forEach { t ->
            expiry.postDelayed({ engine.submit { handle("timeout/${t.id}/${t.token}") } },
                (t.triggered + t.limitMs() - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
        muted.retainAll(rows.map { it.token }.toSet())
        engine.mute = {
            muted.addAll(rows.map { it.token })
            audio?.close()
            audio = null
        }
        val playing = rows.filterNot { it.token in muted }
        if (playing.isEmpty()) return START_STICKY
        val task = playing.merged().copy(privateOnly = rows.any { it.privateOnly })
        if (audio?.task != task) {
            audio?.close()
            audio = Sound(engine, task).apply { start() }
        }
        return START_STICKY
    }
    override fun onDestroy() {
        unregisterReceiver(unlock)
        expiry.removeCallbacksAndMessages(null)
        if (guard.isHeld) guard.release()
        engine.mute = null
        audio?.close()
        super.onDestroy()
    }
}

fun AudioDeviceInfo.headset(engine: Engine): Boolean {
    if (type != TYPE_BLUETOOTH_A2DP) return type in listOf(TYPE_WIRED_HEADSET,
        TYPE_WIRED_HEADPHONES, TYPE_USB_HEADSET, TYPE_BLE_HEADSET)
    return runCatching {
        val adapter = engine.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter
        val remote = adapter.getRemoteDevice(address)
        remote.bluetoothClass?.deviceClass in listOf(
            android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET)
    }.getOrDefault(false)
}

private fun AudioDeviceInfo.knownSpeaker(engine: Engine) = runCatching {
    val adapter = engine.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter
    adapter.getRemoteDevice(address).bluetoothClass?.deviceClass in listOf(
        android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
        android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO)
}.getOrDefault(false)

class Sound(val engine: Engine, val task: Task,
            private val previewSource: android.content.res.AssetFileDescriptor? = null) {
    private val manager = engine.getSystemService(AudioManager::class.java)
    private val vibrator = engine.getSystemService(Vibrator::class.java)
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var focus: AudioFocusRequest? = null
    private var retry = false
    private val failureWarning = "播放失败，已请求振动，请检查音量或重选铃声"
    private val vibration = ReminderVibration(task) { enabled ->
        if (enabled) buzz() else {
            vibrator.cancel()
            if (!closed) report("播放已恢复，停止临时振动")
        }
    }
    private var target = -1
    private var audible = false
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            silence()
            handler.postDelayed({ choose() }, 300)
        }
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) {
            if (removed.any { it.id == target }) { silence(); choose() }
        }
        override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) { choose() }
    }
    fun start() {
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) engine.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED)
        else engine.registerReceiver(noisy, filter)
        vibration.start()
        manager.registerAudioDeviceCallback(devices, handler)
        choose()
        handler.post(object : Runnable {
            override fun run() {
                if (volume() == 0 && player != null) fallback()
                else if (audible && player?.isPlaying != true) failed()
                handler.postDelayed(this, 300)
            }
        })
    }
    private fun volume() = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
    private fun report(message: String, playAt: Long? = null) {
        if (!task.ringing) return
        engine.submit {
            read().filter { it.ringing }.forEach { t ->
                record(t) { it.copy(result = (it.result ?: "未记录") + " → " + message, playAt = it.playAt ?: playAt) }
            }
        }
    }
    private fun buzz() {
        report("请求振动：" + when {
            volume() == 0 -> "媒体静音"
            task.vibration -> "常规振动"
            audible -> "有声播放意外中止"
            else -> "路由或播放不可用"
        })
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 600), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }
    private fun silence() {
        player?.release()
        player = null
        audible = false
        target = -1
    }
    private fun fallback() {
        engine.warning = if (volume() == 0) "媒体已静音，已请求振动" else failureWarning
        silence()
        vibration.unavailable()
        if (task.once && task.ringing) {
            handler.postDelayed({
                if (!closed && !audible) engine.submit { handle("timeout/${task.id}/${task.token}") }
            }, 60000)
        }
    }
    private fun choose() {
        if (closed) return
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val headphones = outputs.firstOrNull { it.headset(engine) }
        if (headphones == null && outputs.any { it.type == TYPE_BLUETOOTH_A2DP &&
                (task.privateOnly || !it.knownSpeaker(engine)) }) {
            return fallback()
        }
        val device = when (task.output(volume(), headphones != null)) {
            Output.VIBRATE -> null
            Output.HEADSET -> headphones
            Output.SPEAKER -> outputs.firstOrNull { it.type == TYPE_BUILTIN_SPEAKER }
        } ?: return fallback()
        if (target == device.id) return
        silence()
        target = device.id
        runCatching {
            val p = MediaPlayer()
            player = p
            p.setWakeMode(engine, PowerManager.PARTIAL_WAKE_LOCK)
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            p.setVolume(0f, 0f)
            if (previewSource != null) p.setDataSource(previewSource)
            else p.setDataSource(engine, if (task.tone.isEmpty()) android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI
                else android.net.Uri.parse(task.tone))
            // 静音探测期间循环，避免短铃声在确认输出前自然结束。
            p.isLooping = true
            p.setOnCompletionListener {
                if (player === p && task.once && audible) {
                    if (engine.preview === this) engine.stopPreview()
                    else engine.submit { handle("once/${task.id}/${task.token}") }
                }
            }
            p.setOnErrorListener { _, _, _ -> if (player === p) failed(); true }
            p.setOnPreparedListener {
                if (player === p) runCatching {
                    check(p.setPreferredDevice(device))
                    p.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener {
                        if (player === p && audible && p.routedDevice?.id != target) {
                            silence()
                            choose()
                        }
                    }, handler)
                    p.start()
                    val started = SystemClock.elapsedRealtime()
                    handler.postDelayed({ verifyRoute(p, device, started) }, 250)
                }.onFailure { failed() }
            }
            p.prepareAsync()
            handler.postDelayed({ if (player === p && !audible) failed() }, 5000)
        }.onFailure { failed() }
    }

    // 蓝牙输出可能晚于播放器启动。静音等待期间不请求焦点，也不把一次未就绪当作混音失败。
    private fun verifyRoute(p: MediaPlayer, device: AudioDeviceInfo, started: Long) {
        if (closed || player !== p || audible) return
        val elapsed = SystemClock.elapsedRealtime() - started
        runCatching {
            val volume = volume()
            val ready = p.routedDevice?.id == target && p.isPlaying
            when (checkRoute(elapsed, volume, ready)) {
                RouteCheck.WAIT -> handler.postDelayed({ verifyRoute(p, device, started) }, 75)
                RouteCheck.FALLBACK -> {
                    if (volume == 0) fallback() else failed("静音核验超时 ${elapsed} ms")
                }
                RouteCheck.PLAY -> {
                    if (task.once) {
                        p.seekTo(0)
                        p.isLooping = false
                    }
                    p.setVolume(1f, 1f)
                    audible = true
                    if (engine.warning == failureWarning) engine.warning = ""
                    report("路由 ${device.productName}，核验 ${elapsed} ms，已请求播放，听感未知", System.currentTimeMillis())
                    vibration.playing()
                }
            }
        }.onFailure { failed("播放器核验异常") }
    }

    private fun failed(reason: String = "播放或路由失败") {
        if (closed) return
        val audibleBeforeFailure = audible
        if (audibleBeforeFailure && volume() > 0) vibration.interrupted()
        fallback()
        report(reason)
        engine.warning = failureWarning
        if (!retry) {
            retry = true
            if (audibleBeforeFailure && task.ringing && volume() > 0) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setOnAudioFocusChangeListener { }.build()
                focus = request
                val granted = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                report("播放意外中止，混音情况未知，临时焦点回退授权=$granted")
            }
            handler.postDelayed({ choose() }, 400)
        }
    }
    fun close() {
        if (closed) return
        closed = true
        focus?.let { manager.abandonAudioFocusRequest(it) }
        manager.unregisterAudioDeviceCallback(devices)
        runCatching { engine.unregisterReceiver(noisy) }
        runCatching { previewSource?.close() }
        handler.removeCallbacksAndMessages(null)
        silence()
        vibration.close()
    }
}
