package com.gallahad.wledsync.audio

import com.gallahad.wledsync.data.FrequencyBand
import kotlin.math.pow
import kotlin.random.Random

/**
 * Ports of a few LEDFx effects onto this app's AudioBands (bass/mid/treble +
 * 32-bar waveform) instead of LEDFx's full melbank/onset pipeline. Each
 * function fills the same flat [r0,g0,b0, r1,g1,b1, ...] IntArray your other
 * VisualizerEffects functions use, so they drop into the same `when (mode)`
 * switch in WledSyncService.
 *
 * Two of these effects are stateful across frames (decaying overlays), so
 * they take a small state holder instead of being pure functions — instantiate
 * one instance per mode in WledSyncService and reuse it across calls, the same
 * way wavePosition/cometPosition are reused today.
 */
object PortedEffects {

    // -----------------------------------------------------------------
    // Magnitude — ledfx.effects.magnitude.MagnitudeAudioEffect
    // Whole strip is one solid color, brightness = power of the selected
    // frequency range. LEDFx's "frequency_range" dropdown maps to your
    // existing FrequencyBand selector.
    // -----------------------------------------------------------------
    fun renderMagnitude(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        band: FrequencyBand,
        gradient: (Float) -> Triple<Int, Int, Int>
    ) {
        val magnitude = when (band) {
            FrequencyBand.FULL -> (bands.bass + bands.mid + bands.treble) / 3f
            FrequencyBand.LOW -> bands.bass
            FrequencyBand.MID -> bands.mid
            FrequencyBand.HIGH -> bands.treble
        }.coerceIn(0f, 1f)

        val (r, g, b) = gradient(magnitude)
        for (i in 0 until ledCount) {
            colors[i * 3] = scale(r, brightness)
            colors[i * 3 + 1] = scale(g, brightness)
            colors[i * 3 + 2] = scale(b, brightness)
        }
    }

    // -----------------------------------------------------------------
    // Power — ledfx.effects.power.PowerAudioEffect
    // Background = gradient painted across the strip from the 32-bar waveform
    // ("melbank"). A bass bar fills in from one end, decaying each frame.
    // White "sparks" flash on percussive onsets and fade out.
    // -----------------------------------------------------------------
    class PowerState {
        var bassLevel = 0f
        var sparks = FloatArray(0) // per-LED brightness 0..1, sized on first use
        private var prevEnergy = 0f
        private var onsetCooldownFrames = 0

        /** Simple energy-spike onset detector (LEDFx's data.onset() equivalent). */
        fun detectOnset(bands: AudioBands): Boolean {
            val energy = (bands.bass * 1.5f + bands.mid + bands.treble) / 3.5f
            val spike = energy - prevEnergy
            prevEnergy = prevEnergy + (energy - prevEnergy) * 0.3f // slow-tracking average

            if (onsetCooldownFrames > 0) {
                onsetCooldownFrames--
                return false
            }
            val triggered = spike > 0.18f && energy > 0.35f
            if (triggered) onsetCooldownFrames = 4 // debounce so one hit != many onsets
            return triggered
        }
    }

    fun renderPower(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        state: PowerState,
        sparksColor: Triple<Int, Int, Int> = Triple(255, 255, 255),
        bassDecayRate: Float = 0.90f,   // higher = slower decay (kept per-frame, not per-sec)
        sparksDecayRate: Float = 0.80f,
        gradient: (Float) -> Triple<Int, Int, Int>
    ) {
        if (state.sparks.size != ledCount) state.sparks = FloatArray(ledCount)

        // Bass fill, decaying like LEDFx's create_filter(alpha_decay/alpha_rise).
        val targetBass = bands.bass.coerceIn(0f, 1f)
        state.bassLevel = if (targetBass > state.bassLevel) {
            state.bassLevel + (targetBass - state.bassLevel) * 0.8f // fast rise
        } else {
            state.bassLevel * bassDecayRate // slow decay
        }
        val bassIdx = (state.bassLevel * ledCount).toInt().coerceIn(0, ledCount)

        // Onset -> spawn sparks on ~5% of pixels at random positions.
        if (state.detectOnset(bands)) {
            val sparkCount = (ledCount / 20).coerceAtLeast(1)
            repeat(sparkCount) {
                state.sparks[Random.nextInt(ledCount)] = 1f
            }
        }
        for (i in state.sparks.indices) state.sparks[i] *= sparksDecayRate

        // Background: paint the 32-bar waveform across the strip via the gradient.
        val waveform = bands.waveform
        for (i in 0 until ledCount) {
            val waveIdx = if (waveform.isNotEmpty()) {
                (i * waveform.size / ledCount).coerceIn(0, waveform.size - 1)
            } else -1
            val level = if (waveIdx >= 0) waveform[waveIdx] else 0f
            val (gr, gg, gb) = gradient(level)

            var r = gr
            var g = gg
            var b = gb

            // Bass overlay fill.
            if (i < bassIdx) {
                val (br, bg, bb) = gradient(state.bassLevel)
                r = br; g = bg; b = bb
            }

            // Spark overlay on top (additive, clamped).
            val sparkAlpha = state.sparks[i]
            if (sparkAlpha > 0.01f) {
                r = (r + sparksColor.first * sparkAlpha).toInt().coerceAtMost(255)
                g = (g + sparksColor.second * sparkAlpha).toInt().coerceAtMost(255)
                b = (b + sparksColor.third * sparkAlpha).toInt().coerceAtMost(255)
            }

            colors[i * 3] = scale(r, brightness)
            colors[i * 3 + 1] = scale(g, brightness)
            colors[i * 3 + 2] = scale(b, brightness)
        }
    }

    // -----------------------------------------------------------------
    // Strobe (decay-based, NOT BPM-locked) — inspired by ledfx.effects.strobe.Strobe
    // LEDFx's version fires on a beat-oscillator phase (1/1, 1/2, 1/4 of a
    // detected BPM grid). This app has no tempo tracker, so instead it fires
    // a strobe pulse whenever bass crosses a threshold, then decays with the
    // same exponent-based falloff curve LEDFx uses per hit. If you add real
    // BPM/beat-phase detection later, swap the trigger condition below for a
    // beat-oscillator check and this render loop stays the same.
    // -----------------------------------------------------------------
    class StrobeState {
        var strobeBrightness = 0f
    }

    fun renderDecayStrobe(
        colors: IntArray,
        ledCount: Int,
        bands: AudioBands,
        brightness: Float,
        state: StrobeState,
        strobeDecay: Float = 1.5f,   // higher = faster fade of a single hit
        triggerThreshold: Float = 0.5f,
        color: Triple<Int, Int, Int> = Triple(255, 255, 255)
    ) {
        if (bands.bass > triggerThreshold) {
            state.strobeBrightness = 1f
        } else {
            // LEDFx-style non-linear decay: fast at first, tapering off.
            state.strobeBrightness = (state.strobeBrightness.coerceIn(0f, 1f))
                .pow(strobeDecay) * 0.85f
        }

        val (r, g, b) = color
        val level = state.strobeBrightness.coerceIn(0f, 1f)
        for (i in 0 until ledCount) {
            colors[i * 3] = scale((r * level).toInt(), brightness)
            colors[i * 3 + 1] = scale((g * level).toInt(), brightness)
            colors[i * 3 + 2] = scale((b * level).toInt(), brightness)
        }
    }

    private fun scale(channel: Int, brightness: Float): Int =
        (channel * brightness).toInt().coerceIn(0, 255)
}