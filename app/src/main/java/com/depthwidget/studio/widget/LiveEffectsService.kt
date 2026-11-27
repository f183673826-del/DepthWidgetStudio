package com.depthwidget.studio.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.IBinder
import android.widget.RemoteViews
import com.depthwidget.studio.R
import com.depthwidget.studio.data.WidgetRepository
import com.depthwidget.studio.render.WidgetLayerRenderer
import kotlin.math.abs

/**
 * Сервис живых эффектов для виджетов:
 * - 3D-параллакс переднего слоя по гироскопу / датчику вращения
 * - Пульсация неоновой обводки в такт музыке (Visualizer API)
 * Автоматически уходит в сон при выключении экрана (ACTION_SCREEN_OFF),
 * чтобы соответствовать строгим лимитам энергосбережения Android 17.
 */
class LiveEffectsService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var audioManager: AudioManager
    private lateinit var repo: WidgetRepository

    private var visualizer: Visualizer? = null
    private var isScreenOn = true
    private var lastUpdateMs = 0L
    private var lastPulseFactor = 1f

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    stopSensorsAndAudio()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    startSensorsAndAudio()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        appWidgetManager = AppWidgetManager.getInstance(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        repo = WidgetRepository(this)

        startForegroundNotification()
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        )
        startSensorsAndAudio()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isScreenOn) startSensorsAndAudio()
        return START_STICKY
    }

    override fun onDestroy() {
        stopSensorsAndAudio()
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        val channelId = "depth_widget_live_effects"
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId,
            "Живые эффекты виджетов (3D и музыка)",
            NotificationManager.IMPORTANCE_MIN
        )
        nm.createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Depth Widget Studio")
            .setContentText("Активен 3D-параллакс / пульсация обводки")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()

        startForeground(101, notification)
    }

    private fun startSensorsAndAudio() {
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        }

        // Подключаем Visualizer к системному аудиомиксу (требует RECORD_AUDIO)
        if (visualizer == null) {
            runCatching {
                val vis = Visualizer(0).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[0]
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) {
                            if (!isScreenOn || !audioManager.isMusicActive || waveform == null) return
                            var energy = 0f
                            for (b in waveform) {
                                energy += abs((b.toInt() and 0xFF) - 128)
                            }
                            val avg = energy / waveform.size
                            val pulse = (0.85f + (avg / 64f)).coerceIn(0.85f, 1.55f)
                            if (abs(pulse - lastPulseFactor) > 0.08f) {
                                lastPulseFactor = pulse
                                pushPulseUpdate(pulse)
                            }
                        }

                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) = Unit
                    }, Visualizer.getMaxCaptureRate() / 4, true, false)
                    enabled = true
                }
                visualizer = vis
            }
        }
    }

    private fun stopSensorsAndAudio() {
        sensorManager.unregisterListener(this)
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
        visualizer = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isScreenOn || event == null) return
        val now = System.currentTimeMillis()
        if (now - lastUpdateMs < 110L) return // Лимит ~9 FPS для защиты Binder IPC
        lastUpdateMs = now

        val tiltX = (event.values.getOrNull(1) ?: 0f).coerceIn(-0.5f, 0.5f)
        val tiltY = (event.values.getOrNull(0) ?: 0f).coerceIn(-0.5f, 0.5f)

        val shiftX = (tiltX * 36f).toInt()
        val shiftY = (tiltY * 36f).toInt()

        repo.getAllWidgetIds().forEach { id ->
            val cfg = repo.loadConfig(id)
            if (cfg.parallaxEnabled) {
                val partial = RemoteViews(packageName, R.layout.widget_depth)
                partial.setViewPadding(
                    R.id.widget_fg_cutout,
                    (18 + shiftX).coerceAtLeast(0),
                    (18 + shiftY).coerceAtLeast(0),
                    (18 - shiftX).coerceAtLeast(0),
                    (18 - shiftY).coerceAtLeast(0)
                )
                appWidgetManager.partiallyUpdateAppWidget(id, partial)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun pushPulseUpdate(pulseFactor: Float) {
        val now = System.currentTimeMillis()
        if (now - lastUpdateMs < 120L) return
        lastUpdateMs = now

        repo.getAllWidgetIds().forEach { id ->
            val cfg = repo.loadConfig(id)
            if (cfg.musicPulseEnabled) {
                val borderBmp = WidgetLayerRenderer.renderBorderWithNeon(360, 360, cfg, pulseFactor)
                val partial = RemoteViews(packageName, R.layout.widget_depth)
                partial.setImageViewBitmap(R.id.widget_border_overlay, borderBmp)
                appWidgetManager.partiallyUpdateAppWidget(id, partial)
            }
        }
    }
}
