package com.gallahad.wledsync.audio

/**
 * Minimal stand-in for LEDFx's GradientEffect.get_gradient_color(). Maps a
 * 0f..1f value to an RGB color along a fixed multi-stop gradient. Swap the
 * STOPS list for your own palette, or wire it up to a user-configurable
 * gradient later if you want full LEDFx-style gradient editing.
 */
object Gradients {
    // (position 0..1, R, G, B)
    private val STOPS = listOf(
        0.0f to Triple(10, 10, 40),      // deep indigo at silence
        0.35f to Triple(90, 30, 200),    // purple
        0.65f to Triple(255, 40, 130),   // pink
        1.0f to Triple(255, 210, 60)     // gold at full intensity
    )

    fun defaultGradient(value: Float): Triple<Int, Int, Int> {
        val v = value.coerceIn(0f, 1f)
        for (i in 0 until STOPS.size - 1) {
            val (pos0, c0) = STOPS[i]
            val (pos1, c1) = STOPS[i + 1]
            if (v in pos0..pos1) {
                val t = if (pos1 > pos0) (v - pos0) / (pos1 - pos0) else 0f
                val r = lerp(c0.first, c1.first, t)
                val g = lerp(c0.second, c1.second, t)
                val b = lerp(c0.third, c1.third, t)
                return Triple(r, g, b)
            }
        }
        return STOPS.last().second
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).toInt().coerceIn(0, 255)
}