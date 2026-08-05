package com.gallahad.wledsync.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max

data class AudioBands(
    val bass: Float,
    val mid: Float,
    val treble: Float,
    val waveform: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as AudioBands
        if (bass != other.bass) return false
        if (mid != other.mid) return false
        if (treble != other.treble) return false
        if (!waveform.contentEquals(other.waveform)) return false
        return true
    }
    override fun hashCode(): Int {
        var result = bass.hashCode()
        result = 31 * result + mid.hashCode()
        result = 31 * result + treble.hashCode()
        result = 31 * result + waveform.contentHashCode()
        return result
    }
}

class AudioAnalyzer(
    private val context: Context,
    private val onBands: (AudioBands) -> Unit
) {
    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    private var captureThread: Thread? = null
    private var maxSeenMagnitude = 1f

    fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.e("AudioAnalyzer", "RECORD_AUDIO permission not granted.")
            return
        }

        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        val bufferSize = max(minBufferSize, 4096)

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e("AudioAnalyzer", "AudioRecord failed to initialize.")
                return
            }

            audioRecord?.startRecording()
            isRecording = true

            captureThread = Thread {
                val shortBuffer = ShortArray(1024)
                while (isRecording) {
                    val readSize = audioRecord?.read(shortBuffer, 0, shortBuffer.size) ?: 0
                    if (readSize > 0) {
                        val peak = shortBuffer.take(readSize).maxOfOrNull { abs(it.toInt()) } ?: 0
                        Log.d("AudioAnalyzerDebug", "Mic peak amplitude: $peak")

                        val bands = computeBandsFromPcm(shortBuffer, readSize)
                        onBands(bands)
                    }
                }
            }.apply { start() }

            Log.d("AudioAnalyzer", "Microphone audio analysis started successfully!")
        } catch (e: Exception) {
            Log.e("AudioAnalyzer", "Exception: ${e.message}")
            e.printStackTrace()
        }
    }

    fun stop() {
        isRecording = false
        try {
            captureThread?.join(500)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        captureThread = null

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        audioRecord = null
    }

    private fun computeBandsFromPcm(pcm: ShortArray, size: Int): AudioBands {
        val numBars = 32
        val rawMagnitudes = FloatArray(numBars)
        val step = max(1, size / numBars)

        for (k in 0 until numBars) {
            var sum = 0f
            for (j in 0 until 8) {
                val idx = (k * step + j) % size
                sum += abs(pcm[idx].toFloat())
            }
            val mag = sum / 8f
            rawMagnitudes[k] = mag
            if (mag > maxSeenMagnitude) {
                maxSeenMagnitude = mag
            }
        }

        maxSeenMagnitude = max(100f, maxSeenMagnitude * 0.99f)

        val normalizedBars = FloatArray(numBars) { i ->
            (rawMagnitudes[i] / maxSeenMagnitude).coerceIn(0.05f, 1f)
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
}