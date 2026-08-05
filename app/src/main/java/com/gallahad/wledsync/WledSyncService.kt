package com.gallahad.wledsync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.gallahad.wledsync.audio.AudioBands
import com.gallahad.wledsync.audio.VisualizerEffects
import com.gallahad.wledsync.audio.WledSrBandMapper
import com.gallahad.wledsync.data.FftScaleMode
import com.gallahad.wledsync.data.FrequencyBand
import com.gallahad.wledsync.data.PreferencesManager
import com.gallahad.wledsync.data.SyncMode
import com.gallahad.wledsync.data.VisualizerMode
import com.gallahad.wledsync.data.WledConfig
import com.gallahad.wledsync.net.WledSrPacket
import com.gallahad.wledsync.net.WledUdpSender
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt
import java.util.ArrayDeque
import android.util.Log
import androidx.media3.common.Player
import com.gallahad.wledsync.audio.Gradients
import com.gallahad.wledsync.audio.PortedEffects


class WledSyncService : LifecycleService() {

    companion object {
        const val CHANNEL_ID = "wled_sync_channel"
        const val NOTIF_ID = 42
        const val ACTION_START = "com.example.wledsync.START"
        const val ACTION_STOP = "com.example.wledsync.STOP"
        const val EXTRA_STREAM_URL = "extra_stream_url"
        const val ACTION_PLAY_PAUSE = "com.example.wledsync.PLAY_PAUSE"
        const val ACTION_SEEK = "com.example.wledsync.SEEK"
        const val EXTRA_SEEK_POSITION = "extra_seek_position"


        val isRunning = MutableStateFlow(false)
        val isConnectedToSource = MutableStateFlow(false)
        val latestBands = MutableStateFlow(AudioBands(0f, 0f, 0f, FloatArray(0)))
        val appLogs = MutableStateFlow("Waiting for activity...")
        val playbackPosition = MutableStateFlow(0L)
        val playbackDuration = MutableStateFlow(0L)
        val isPlaying = MutableStateFlow(false)
    }
    private lateinit var prefsManager: PreferencesManager
    private lateinit var udpSender: WledUdpSender
    private var exoPlayer: ExoPlayer? = null
    private var visualizer: Visualizer? = null

    private var currentConfig = WledConfig()

    private var wavePosition = 0f
    private var cometPosition = 0f
    private var hue = 0f
    private var packetCount = 0
    private var lastLogTime = 0L

    // Persistent state for the ported LEDFx-style effects (decaying overlays
    // need to survive across frames, same reasoning as wavePosition/hue above)
    private val powerState = PortedEffects.PowerState()
    private val strobeState = PortedEffects.StrobeState()

    // DSP chain: rolling buffers used to implement the configurable signal delay,
    // one for each path (local-effects AudioBands, WLED-SR 16-channel FftResult)
    private val delayQueue = ArrayDeque<AudioBands>()
    private val srDelayQueue = ArrayDeque<WledSrBandMapper.FftResult>()

    override fun onCreate() {
        super.onCreate()
        prefsManager = PreferencesManager(applicationContext)
        udpSender = WledUdpSender()

        lifecycleScope.launch {
            prefsManager.configFlow.collect { currentConfig = it }
        }

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        Log.d("WLEDSERVICE", "onStartCommand action=${intent?.action}")

        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        when (intent?.action) {

            ACTION_PLAY_PAUSE -> {
                togglePlayPause()
            }

            ACTION_SEEK -> {
                val pos = intent.getLongExtra(EXTRA_SEEK_POSITION, 0L)
                exoPlayer?.seekTo(pos)
            }

            ACTION_STOP -> {
                stopSync()
            }

            ACTION_START -> {
                val streamUrl = intent.getStringExtra(EXTRA_STREAM_URL)
                if (!streamUrl.isNullOrEmpty()) {
                    startPlaybackAndSync(streamUrl)
                }
            }
        }

        return START_STICKY
    }
    private fun attachVisualizer(sessionId: Int) {
        if (sessionId == 0) {
            appLogs.value = "Invalid audio session ID"
            return
        }

        try {
            visualizer?.release()

            visualizer = Visualizer(sessionId).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]

                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {

                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (waveform != null) {
                                appLogs.value = "Waveform callback: ${waveform.size} bytes"

                                var bands = computeBandsFromWaveform(waveform)
                                bands = applyFrequencySelection(bands)
                                bands = applyDelay(bands)

                                latestBands.value = bands

                                if (currentConfig.syncMode == SyncMode.LOCAL_EFFECTS) {
                                    lifecycleScope.launch {
                                        pushFrame(bands)
                                    }
                                }
                            }
                        }

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft != null && currentConfig.syncMode == SyncMode.WLED_SR_SERVER) {
                                lifecycleScope.launch {
                                    pushSrPacket(fft, samplingRate)
                                }
                            }
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    true,
                    true
                )

                enabled = true
            }

            isConnectedToSource.value = true
            appLogs.value = when (currentConfig.syncMode) {
                SyncMode.LOCAL_EFFECTS ->
                    "Visualizer attached (session $sessionId). Sending frames to ${currentConfig.ipAddress}:${currentConfig.port}"
                SyncMode.WLED_SR_SERVER ->
                    "Visualizer attached (session $sessionId). Sending SR audio sync to ${currentConfig.ipAddress}:${currentConfig.srPort}"
            }

        } catch (e: Exception) {
            appLogs.value = "Visualizer error: ${e.message}"
            Log.e("WLEDSERVICE", "Visualizer attach failed", e)
        }
    }
    private fun startPlaybackAndSync(streamUrl: String) {
        udpSender.open()
        isRunning.value = true
        appLogs.value = "Initializing ExoPlayer stream..."

        exoPlayer?.release()

        exoPlayer = ExoPlayer.Builder(applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(streamUrl))
            prepare()
            play()

            addListener(object : Player.Listener {

                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {

                        Player.STATE_BUFFERING -> {
                            appLogs.value = "Buffering audio..."
                        }

                        Player.STATE_READY -> {
                            playbackDuration.value =
                                if (this@apply.duration > 0) this@apply.duration else 0L

                            WledSyncService.isPlaying.value = this@apply.isPlaying
                            isRunning.value = true

                            appLogs.value = "Playing audio stream"

                            if (visualizer == null) {
                                attachVisualizer(this@apply.audioSessionId)
                            }
                        }

                        Player.STATE_ENDED -> {
                            WledSyncService.isPlaying.value = false
                            appLogs.value = "Playback ended"
                        }
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    WledSyncService.isPlaying.value = playing
                }
            })
        }

        // Update seekbar continuously
        lifecycleScope.launch {
            while (isRunning.value) {
                exoPlayer?.let { player ->
                    playbackPosition.value = player.currentPosition
                    playbackDuration.value =
                        if (player.duration > 0) player.duration else 0L
                    isPlaying.value = player.isPlaying
                }
                kotlinx.coroutines.delay(500)
            }
        }
    }
    private fun stopSync() {
        isRunning.value = false
        isConnectedToSource.value = false

        visualizer?.enabled = false
        visualizer?.release()
        visualizer = null

        exoPlayer?.stop()
        exoPlayer?.release()
        exoPlayer = null

        udpSender.close()
        delayQueue.clear()
        srDelayQueue.clear()
        appLogs.value = "Sync stopped."
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------------------------------------------------------------
    // DSP chain: waveform -> raw magnitudes -> sensitivity -> scale mode
    // ---------------------------------------------------------------------

    private fun applyScale(x: Float, mode: FftScaleMode): Float {
        val v = x.coerceIn(0f, 1f)
        return when (mode) {
            FftScaleMode.LINEAR -> v

            FftScaleMode.LOGARITHMIC -> {
                val k = 9f
                ln(1f + k * v) / ln(1f + k)
            }

            FftScaleMode.SQRT -> sqrt(v)
        }
    }

    private fun computeBandsFromWaveform(waveform: ByteArray): AudioBands {
        val numBars = 32
        val rawMagnitudes = FloatArray(numBars)
        val step = maxOf(1, waveform.size / numBars)

        for (k in 0 until numBars) {
            var sum = 0f
            for (j in 0 until 4) {
                val idx = (k * step + j) % waveform.size
                val sample = waveform[idx].toInt() and 0xFF
                sum += abs(sample - 128)
            }
            rawMagnitudes[k] = sum / 4f
        }

        val maxVal = rawMagnitudes.maxOrNull()?.takeIf { it > 0f } ?: 1f

        val sensitivity = currentConfig.sensitivity
        val scaleMode = currentConfig.fftScale

        val normalizedBars = FloatArray(numBars) { i ->
            val linear = ((rawMagnitudes[i] / maxVal) * sensitivity)
                .coerceIn(0f, 1f)

            applyScale(linear, scaleMode)
                .coerceIn(0.02f, 1f)
        }

        val bass = normalizedBars.take(4).average().toFloat()
        val mid = normalizedBars.drop(4).take(12).average().toFloat()
        val treble = normalizedBars.drop(16).average().toFloat()

        return AudioBands(
            bass = bass,
            mid = mid,
            treble = treble,
            waveform = normalizedBars
        )
    }

    // Frequency selector: zero out the bands the user didn't ask to drive the LEDs.
    // Note this only affects bass/mid/treble (used by pushFrame's effects engine);
    // the raw waveform array is left intact so the on-screen preview still shows
    // full-spectrum activity even when, say, "Low" is selected for the LEDs.
    private fun applyFrequencySelection(bands: AudioBands): AudioBands {
        return when (currentConfig.frequencyBand) {
            FrequencyBand.FULL -> bands

            FrequencyBand.LOW -> bands.copy(
                mid = 0f,
                treble = 0f
            )

            FrequencyBand.MID -> bands.copy(
                bass = 0f,
                treble = 0f
            )

            FrequencyBand.HIGH -> bands.copy(
                bass = 0f,
                mid = 0f
            )
        }
    }

    // Signal delay: holds frames in a small FIFO queue so the LED response lags
    // real playback by ~delayMs, useful for matching a Bluetooth speaker's own
    // latency. frameTimeMs is an estimate of the Visualizer callback cadence.
    private fun applyDelay(bands: AudioBands): AudioBands {
        val delayMs = currentConfig.delayMs

        if (delayMs <= 0) {
            delayQueue.clear()
            return bands
        }

        val frameTimeMs = 20
        val targetFrames = (delayMs / frameTimeMs).coerceIn(1, 250)

        delayQueue.addLast(bands)

        return if (delayQueue.size > targetFrames) {
            delayQueue.removeFirst()
        } else {
            bands
        }
    }

    // Same delay behavior as applyDelay, applied to the WLED-SR 16-channel result
    // instead of AudioBands, so both paths lag playback by the same amount.
    private fun applySrDelay(result: WledSrBandMapper.FftResult): WledSrBandMapper.FftResult {
        val delayMs = currentConfig.delayMs

        if (delayMs <= 0) {
            srDelayQueue.clear()
            return result
        }

        val frameTimeMs = 20
        val targetFrames = (delayMs / frameTimeMs).coerceIn(1, 250)

        srDelayQueue.addLast(result)

        return if (srDelayQueue.size > targetFrames) {
            srDelayQueue.removeFirst()
        } else {
            result
        }
    }

    private suspend fun pushFrame(bands: AudioBands) {
        if (!isRunning.value) return

        val config = currentConfig
        val ledCount = config.ledCount.coerceIn(1, 600)
        val colors = IntArray(ledCount * 3)

        when (config.mode) {
            VisualizerMode.BASS_PULSE ->
                VisualizerEffects.renderEqualizer(colors, ledCount, bands, config.brightness)

            VisualizerMode.CENTER_OUT ->
                VisualizerEffects.renderCenterOut(colors, ledCount, bands, config.brightness)

            VisualizerMode.VU_METER ->
                VisualizerEffects.renderVuMeter(colors, ledCount, bands, config.brightness)

            VisualizerMode.DUAL_VU ->
                VisualizerEffects.renderDualVu(colors, ledCount, bands, config.brightness)

            VisualizerMode.ENERGY_WAVE -> {
                wavePosition = VisualizerEffects.renderEnergyWave(
                    colors, ledCount, bands, config.brightness, wavePosition
                )
            }

            VisualizerMode.COMET -> {
                cometPosition = VisualizerEffects.renderComet(
                    colors, ledCount, bands, config.brightness, cometPosition
                )
            }

            VisualizerMode.RAINBOW_FLOW -> {
                hue = VisualizerEffects.renderWavelength(
                    colors, ledCount, bands, config.brightness, hue
                )
            }

            VisualizerMode.SOLID_STROBE ->
                VisualizerEffects.renderStrobe(colors, ledCount, bands, config.brightness)

            VisualizerMode.MAGNITUDE ->
                PortedEffects.renderMagnitude(
                    colors, ledCount, bands, config.brightness,
                    config.frequencyBand, Gradients::defaultGradient
                )

            VisualizerMode.POWER ->
                PortedEffects.renderPower(
                    colors, ledCount, bands, config.brightness, powerState,
                    gradient = Gradients::defaultGradient
                )

            VisualizerMode.DECAY_STROBE ->
                PortedEffects.renderDecayStrobe(colors, ledCount, bands, config.brightness, strobeState)
        }

        udpSender.sendFrame(config.ipAddress, config.port, colors, timeoutSeconds = 2)

        packetCount++

        val now = System.currentTimeMillis()
        if (now - lastLogTime > 1000) {
            appLogs.value = "Packets sent: $packetCount | Bass=${bands.bass}"
            lastLogTime = now
        }
    }

    // Mode B: build and send a WLED-SR "audiosync" v2 packet so the ESP32's own
    // WLED-SR firmware renders effects, instead of the phone computing LED frames.
    private suspend fun pushSrPacket(fft: ByteArray, samplingRate: Int) {
        if (!isRunning.value) return

        val config = currentConfig
        var result = WledSrBandMapper.map(
            fft = fft,
            samplingRate = samplingRate,
            sensitivity = config.sensitivity,
            scaleMode = config.fftScale,
            frequencyBand = config.frequencyBand
        )
        result = applySrDelay(result)

        // Reuse the waveform-derived bands for overall volume/beat detection —
        // captured on the same Visualizer session, just a different callback.
        val bands = latestBands.value
        val sampleRaw = (bands.bass.coerceIn(0f, 1f) * 255f)
        val sampleSmth = sampleRaw // no separate smoothing pass yet; tune if effects feel jumpy
        val samplePeak = bands.bass > 0.45f

        val packet = WledSrPacket.buildV2(
            sampleRaw = sampleRaw,
            sampleSmth = sampleSmth,
            samplePeak = samplePeak,
            fftResult = result.bands,
            fftMagnitude = result.majorPeakMagnitude,
            fftMajorPeak = result.majorPeakHz
        )

        udpSender.sendRawBytes(config.ipAddress, config.srPort, packet)

        packetCount++

        val now = System.currentTimeMillis()
        if (now - lastLogTime > 1000) {
            appLogs.value = "SR packets sent: $packetCount | Peak=${result.majorPeakHz.toInt()}Hz"
            lastLogTime = now
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("WLED Sync Active")
            .setContentText("Streaming audio to ESP32")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "WLED Sync Notifications",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopSync()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }
    private fun togglePlayPause() {
        exoPlayer?.let { player ->
            if (player.isPlaying) player.pause() else player.play()
            isPlaying.value = player.isPlaying
        }
    }

}