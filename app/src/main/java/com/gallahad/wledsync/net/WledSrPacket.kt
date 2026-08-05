package com.gallahad.wledsync.net

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Builds the WLED Sound-Reactive audioSync v2 UDP packet.
 *
 * Exact wire layout (44 bytes total):
 *
 * offset  size  field
 * 0       6     header[6] = "00002\0"
 * 6       2     padding
 * 8       4     sampleRaw
 * 12      4     sampleSmth
 * 16      1     samplePeak
 * 17      1     reserved1
 * 18      16    fftResult[16]
 * 34      2     padding
 * 36      4     fftMagnitude
 * 40      4     fftMajorPeak
 * total   44
 *
 * WLED expects little-endian floats and the exact padded layout above.
 */
object WledSrPacket {

    private val HEADER_V2 = byteArrayOf(
        '0'.code.toByte(),
        '0'.code.toByte(),
        '0'.code.toByte(),
        '0'.code.toByte(),
        '2'.code.toByte(),
        0
    )

    fun buildV2(
        sampleRaw: Float,
        sampleSmth: Float,
        samplePeak: Boolean,
        fftResult: IntArray, // size 16, values 0..255
        fftMagnitude: Float,
        fftMajorPeak: Float
    ): ByteArray {

        require(fftResult.size == 16) {
            "fftResult must have exactly 16 channels"
        }

        val buffer = ByteBuffer
            .allocate(44)
            .order(ByteOrder.LITTLE_ENDIAN)

        // header[6]
        buffer.put(HEADER_V2)

        // padding to align sampleRaw at offset 8
        buffer.put(0)
        buffer.put(0)

        // sampleRaw (offset 8)
        buffer.putFloat(sampleRaw)

        // sampleSmth (offset 12)
        buffer.putFloat(sampleSmth)

        // samplePeak (offset 16)
        buffer.put(if (samplePeak) 1 else 0)

        // reserved1 (offset 17)
        buffer.put(0)

        // fftResult[16] (offset 18)
        for (i in 0 until 16) {
            buffer.put(fftResult[i].coerceIn(0, 255).toByte())
        }

        // padding to align fftMagnitude at offset 36
        buffer.put(0)
        buffer.put(0)

        // fftMagnitude (offset 36)
        buffer.putFloat(fftMagnitude)

        // fftMajorPeak (offset 40)
        buffer.putFloat(fftMajorPeak)

        return buffer.array() // exactly 44 bytes
    }
}