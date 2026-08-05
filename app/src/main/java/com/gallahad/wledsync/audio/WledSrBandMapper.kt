package com.gallahad.wledsync.audio

import com.gallahad.wledsync.data.FftScaleMode
import com.gallahad.wledsync.data.FrequencyBand
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Converts the raw FFT bytes from android.media.audiofx.Visualizer.onFftDataCapture
 * into WLED-SR's 16-channel GEQ layout, using the same frequency-band boundaries as
 * WLED-SR's "new" FFT mode (see WLEDAudioSync Chataigne module FREQTABLE).
 *
 * Android's Visualizer FFT format (see docs for Visualizer.getFft):
 *   fft[0]              = DC component (real, 8-bit signed)
 *   fft[1]              = Nyquist component (real, 8-bit signed)
 *   fft[2k], fft[2k+1]  = real, imaginary parts of the k-th frequency bin, for
 *                         k in 1 until captureSize/2
 *
 * The app-level DSP chain (sensitivity / FFT scale / frequency-band selector) is
 * applied here too, on the normalized 0..1 representation of each of the 16
 * channels, before re-quantizing back to 0..255 for the wire format — so both
 * the local-effects path (AudioBands, via computeBandsFromWaveform in
 * WledSyncService) and the WLED-SR server path (this class) react identically
 * to those settings. Delay is intentionally NOT applied here — it's handled by
 * the caller via a small FIFO of FftResult, same pattern as AudioBands.
 */
object WledSrBandMapper {
    // Upper bound (Hz) of each of the 16 GEQ channels — WLED-SR "new" frequency table
    private val BAND_UPPER_HZ = intArrayOf(
        86, 129, 216, 301, 430, 560, 818, 1120,
        1421, 1895, 2412, 3015, 3704, 4479, 7106, 9259
    )

    // Index ranges used by the frequency-band selector, chosen to roughly match
    // the bass/mid/treble split used for the local-effects AudioBands: bass ~
    // up to ~300Hz, mid up to ~3kHz, treble above.
    private val LOW_RANGE = 0..3
    private val MID_RANGE = 4..11
    private val HIGH_RANGE = 12..15

    private var maxSeenMagnitude = 1f

    data class FftResult(
        val bands: IntArray,       // 16 channels, 0-255
        val majorPeakHz: Float,
        val majorPeakMagnitude: Float
    )

    fun map(
        fft: ByteArray,
        samplingRate: Int,
        sensitivity: Float = 1f,
        scaleMode: FftScaleMode = FftScaleMode.LOGARITHMIC,
        frequencyBand: FrequencyBand = FrequencyBand.FULL
    ): FftResult {
        val captureSize = fft.size
        val numBins = captureSize / 2
        if (numBins < 2) {
            return FftResult(IntArray(16), 0f, 0f)
        }
        val hzPerBin = samplingRate / 2f / numBins
        val magnitudes = FloatArray(numBins)
        // bin 0 = DC (real only), bin numBins-1... Android packs Nyquist into fft[1]
        magnitudes[0] = abs(fft[0].toInt()).toFloat()
        for (k in 1 until numBins) {
            val re = fft[2 * k].toInt()
            val im = if (2 * k + 1 < fft.size) fft[2 * k + 1].toInt() else 0
            magnitudes[k] = sqrt((re * re + im * im).toFloat())
        }

        val bands = IntArray(16)
        var lowHz = 0f
        var localMax = 1f
        for (i in 0 until 16) {
            val highHz = BAND_UPPER_HZ[i].toFloat()
            val loBin = (lowHz / hzPerBin).toInt().coerceIn(0, numBins - 1)
            val hiBin = (highHz / hzPerBin).toInt().coerceIn(loBin, numBins - 1)
            var sum = 0f
            var count = 0
            for (k in loBin..hiBin) {
                sum += magnitudes[k]
                count++
            }
            val avg = if (count > 0) sum / count else 0f
            bands[i] = avg.toInt()
            if (avg > localMax) localMax = avg
            lowHz = highHz
        }

        // Adaptive normalization so quiet passages don't read as silence forever,
        // and loud transients don't clip everything to 255.
        if (localMax > maxSeenMagnitude) maxSeenMagnitude = localMax
        maxSeenMagnitude = (maxSeenMagnitude * 0.98f).coerceAtLeast(20f)

        for (i in 0 until 16) {
            val normalized = (bands[i] / maxSeenMagnitude).coerceIn(0f, 1f)

            // Sensitivity + FFT scale, same shape as the local-effects DSP chain.
            val boosted = (normalized * sensitivity).coerceIn(0f, 1f)
            val scaled = applyScale(boosted, scaleMode)

            // Frequency-band selector: zero out channels outside the selected band.
            val gated = if (isChannelSelected(i, frequencyBand)) scaled else 0f

            bands[i] = (gated * 255f).toInt().coerceIn(0, 255)
        }

        // Dominant frequency = bin with highest raw magnitude (excluding DC)
        var peakBin = 1
        var peakMag = 0f
        for (k in 1 until numBins) {
            if (magnitudes[k] > peakMag) {
                peakMag = magnitudes[k]
                peakBin = k
            }
        }
        val peakHz = peakBin * hzPerBin
        return FftResult(bands, peakHz, peakMag)
    }

    private fun isChannelSelected(index: Int, band: FrequencyBand): Boolean = when (band) {
        FrequencyBand.FULL -> true
        FrequencyBand.LOW -> index in LOW_RANGE
        FrequencyBand.MID -> index in MID_RANGE
        FrequencyBand.HIGH -> index in HIGH_RANGE
    }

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

    private fun abs(v: Int) = if (v < 0) -v else v
}