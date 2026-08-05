package com.gallahad.wledsync.audio

import kotlin.math.abs
import kotlin.math.roundToInt

object VisualizerEffects {

    // 1. Equalizer Spectrum
    fun renderEqualizer(colors: IntArray, ledCount: Int, bands: AudioBands, brightness: Float) {
        val numBars = bands.waveform.size
        if (numBars == 0) return

        for (i in 0 until ledCount) {
            val bandIndex = ((i.toFloat() / ledCount) * numBars)
                .toInt()
                .coerceIn(0, numBars - 1)

            val level = bands.waveform[bandIndex] * brightness

            val r = (level * 255f).roundToInt().coerceIn(0, 255)
            val g = ((1f - level) * 150f * brightness).roundToInt().coerceIn(0, 255)
            val b = (bands.treble * 255f * brightness).roundToInt().coerceIn(0, 255)

            val idx = i * 3
            colors[idx] = r
            colors[idx + 1] = g
            colors[idx + 2] = b
        }
    }

    // 2. Rainbow Flow
    fun renderWavelength(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        currentHue: Float
    ): Float {
        val newHue = (currentHue + 1.5f + bands.treble * 8f) % 360f
        val energyScale = (0.4f + bands.bass * 0.6f) * brightness

        for (i in 0 until ledCount) {
            val h = (newHue + i * (360f / ledCount)) % 360f
            val (r, g, b) = hsvToRgb(h, 1f, energyScale)

            val idx = i * 3
            colors[idx] = r
            colors[idx + 1] = g
            colors[idx + 2] = b
        }
        return newHue
    }

    // 3. Strobe
    fun renderStrobe(colors: IntArray, ledCount: Int, bands: AudioBands, brightness: Float) {
        val isBeat = bands.bass > 0.45f
        val value = if (isBeat) (255 * brightness).roundToInt() else 0

        for (i in 0 until ledCount) {
            val idx = i * 3
            colors[idx] = value
            colors[idx + 1] = value
            colors[idx + 2] = value
        }
    }

    // 4. Center-Out Pulse
    fun renderCenterOut(colors: IntArray, ledCount: Int, bands: AudioBands, brightness: Float) {
        colors.fill(0)

        val center = ledCount / 2
        val radius = (bands.bass * center).toInt()

        val level = (bands.bass * brightness).coerceIn(0f, 1f)
        val baseR = (255 * level).roundToInt()
        val baseG = (50 * level).roundToInt()
        val baseB = (255 * level).roundToInt()

        for (i in 0..radius) {
            val fade = 1f - (i.toFloat() / (radius + 1).coerceAtLeast(1))
            val r = (baseR * fade).roundToInt()
            val g = (baseG * fade).roundToInt()
            val b = (baseB * fade).roundToInt()

            val left = center - i
            val right = center + i

            if (left in 0 until ledCount) {
                val idx = left * 3
                colors[idx] = r
                colors[idx + 1] = g
                colors[idx + 2] = b
            }

            if (right in 0 until ledCount) {
                val idx = right * 3
                colors[idx] = r
                colors[idx + 1] = g
                colors[idx + 2] = b
            }
        }
    }

    // 5. VU Meter
    fun renderVuMeter(colors: IntArray, ledCount: Int, bands: AudioBands, brightness: Float) {
        colors.fill(0)

        val active = (bands.bass * ledCount).toInt()

        for (i in 0 until active.coerceIn(0, ledCount)) {
            val ratio = i.toFloat() / ledCount

            val r = when {
                ratio < 0.7f -> 0
                else -> 255
            }

            val g = when {
                ratio < 0.7f -> 255
                ratio < 0.9f -> 180
                else -> 0
            }

            val idx = i * 3
            colors[idx] = (r * brightness).roundToInt()
            colors[idx + 1] = (g * brightness).roundToInt()
            colors[idx + 2] = 0
        }
    }

    // 6. Dual VU Meter
    fun renderDualVu(colors: IntArray, ledCount: Int, bands: AudioBands, brightness: Float) {
        colors.fill(0)

        val center = ledCount / 2
        val active = (bands.bass * center).toInt()

        for (i in 0 until active.coerceAtMost(center)) {
            val ratio = i.toFloat() / center
            val r = (255 * ratio * brightness).roundToInt()
            val g = (255 * (1f - ratio) * brightness).roundToInt()

            val left = center - i
            val right = center + i

            if (left in 0 until ledCount) {
                val idx = left * 3
                colors[idx] = r
                colors[idx + 1] = g
                colors[idx + 2] = 0
            }

            if (right in 0 until ledCount) {
                val idx = right * 3
                colors[idx] = r
                colors[idx + 1] = g
                colors[idx + 2] = 0
            }
        }
    }

    // 7. Energy Wave
    fun renderEnergyWave(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        position: Float
    ): Float {
        colors.fill(0)

        val speed = 0.5f + bands.mid * 3f
        var newPos = position + speed

        if (newPos >= ledCount) newPos = 0f

        val radius = (2 + bands.bass * 10f).toInt()
        val center = newPos.toInt()

        for (i in -radius..radius) {
            val led = center + i
            if (led !in 0 until ledCount) continue

            val dist = abs(i).toFloat()
            val fade = 1f - dist / radius.coerceAtLeast(1)

            val r = (255 * fade * brightness).roundToInt()
            val g = (120 * fade * brightness).roundToInt()
            val b = (255 * fade * brightness).roundToInt()

            val idx = led * 3
            colors[idx] = r
            colors[idx + 1] = g
            colors[idx + 2] = b
        }

        return newPos
    }

    // 8. Comet Trail
    fun renderComet(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        position: Float
    ): Float {
        // Fade existing frame
        for (i in colors.indices) {
            colors[i] = (colors[i] * 0.82f).roundToInt()
        }

        var newPos = position + 1f + bands.mid * 2f
        if (newPos >= ledCount) newPos = 0f

        val head = newPos.toInt()
        val idx = head * 3

        colors[idx] = (255 * brightness).roundToInt()
        colors[idx + 1] = (180 * brightness).roundToInt()
        colors[idx + 2] = (255 * brightness).roundToInt()

        return newPos
    }

    // HSV helper
    private fun hsvToRgb(h: Float, s: Float, v: Float): Triple<Int, Int, Int> {
        val c = v * s
        val x = c * (1 - abs((h / 60f) % 2 - 1))
        val m = v - c

        val (r1, g1, b1) = when {
            h < 60 -> Triple(c, x, 0f)
            h < 120 -> Triple(x, c, 0f)
            h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c)
            h < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return Triple(
            ((r1 + m) * 255).roundToInt().coerceIn(0, 255),
            ((g1 + m) * 255).roundToInt().coerceIn(0, 255),
            ((b1 + m) * 255).roundToInt().coerceIn(0, 255)
        )
    }
}