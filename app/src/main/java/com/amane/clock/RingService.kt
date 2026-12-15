package com.amane.clock

import android.app.Service
import android.content.*
import android.media.*
import android.media.AudioDeviceInfo.*
import android.os.*

class RingService : Service() {
    private val engine get() = application as Engine
    private val expiry = Handler(Looper.getMainLooper())
    private var audio: Sound? = null
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val rows = engine.tasks.filter { it.ringing }
        if (rows.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1, engine.alert(rows))
        expiry.removeCallbacksAndMessages(null)
        rows.filter { it.minutes != 0 }.forEach { t ->
            expiry.postDelayed({ engine.submit { handle("timeout/${t.id}/${t.token}") } },
                (t.triggered + t.limitMs() - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
        engine.mute = { audio?.close(); audio = null }
        val task = rows.merged()
        if (audio?.task != task) {
            audio?.close()
            audio = Sound(engine, task).apply { start() }
        }
        return START_STICKY
    }
    override fun onDestroy() {
        expiry.removeCallbacksAndMessages(null)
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

class Sound(val engine: Engine, val task: Task) {
    private val manager = engine.getSystemService(AudioManager::class.java)
    private val vibrator = engine.getSystemService(Vibrator::class.java)
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var retry = false
    private var buzzing = false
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
        engine.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        if (task.vibration) buzz()
        manager.registerAudioDeviceCallback(devices, handler)
        choose()
        handler.post(object : Runnable {
            override fun run() {
                if (volume() == 0) fallback()
                handler.postDelayed(this, 300)
            }
        })
    }
    private fun volume() = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
    private fun report(message: String) {
        if (!task.ringing) return
        engine.submit {
            read().filter { it.ringing }.forEach { t ->
                record(t) { it.copy(result = it.result + " → " + message) }
            }
            refreshLogs()
        }
    }
    private fun buzz() {
        if (!buzzing) {
            buzzing = true
            report("请求振动：" + when {
                volume() == 0 -> "媒体静音"
                task.vibration -> "常规振动"
                else -> "路由或播放不可用"
            })
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 600), 0))
        }
    }
    private fun silence() {
        player?.release()
        player = null
        engine.outputInfo = "尚未确认输出"
        audible = false
        target = -1
    }
    private fun fallback() {
        silence()
        buzz()
    }
    private fun choose() {
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val headphones = outputs.firstOrNull { it.headset(engine) }
        if (headphones == null && outputs.any { it.type == TYPE_BLUETOOTH_A2DP }) {
            engine.warning = "蓝牙类别不明或是音箱，请授权附近设备并核对耳机。当前仅振动"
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
            p.setDataSource(engine, if (task.tone.isEmpty()) android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI
                else android.net.Uri.parse(task.tone))
            p.isLooping = task.minutes != -2
            p.setOnCompletionListener {
                if (player === p && task.minutes == -2) {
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
                    handler.postDelayed({
                        if (player === p) {
                            if (p.routedDevice?.id == target && volume() > 0 && p.isPlaying) {
                                p.seekTo(0)
                                p.setVolume(1f, 1f)
                                engine.outputInfo = "已确认路由 · ${device.productName}"
                                report("路由 ${device.productName}，已请求播放，听感未知")
                                audible = true
                            } else failed()
                        }
                    }, 250)
                }.onFailure { failed() }
            }
            p.prepareAsync()
        }.onFailure { failed() }
    }

    private fun failed() {
        fallback()
        report("播放或路由失败")
        engine.warning = "播放或路由失败，已请求振动，请检查耳机或重选铃声"
        if (!retry) {
            retry = true
            handler.postDelayed({ choose() }, 400)
        }
    }
    fun close() {
        manager.unregisterAudioDeviceCallback(devices)
        engine.unregisterReceiver(noisy)
        handler.removeCallbacksAndMessages(null)
        silence()
        if (buzzing) vibrator.cancel()
    }
}
