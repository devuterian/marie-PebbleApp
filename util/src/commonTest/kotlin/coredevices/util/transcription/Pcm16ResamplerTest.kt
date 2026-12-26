package coredevices.util.transcription

import kotlin.test.Test
import kotlin.test.assertContentEquals

class Pcm16ResamplerTest {
    @Test
    fun upsamplingOneSampleRepeatsBothBytes() {
        val sample = byteArrayOf(0x34, 0x80.toByte())
        assertContentEquals(sample + sample, resamplePcm16(sample, 8_000, 16_000))
    }

    @Test
    fun noOutputSamplesProduceAnEmptyBuffer() {
        assertContentEquals(byteArrayOf(), resamplePcm16(byteArrayOf(), 8_000, 16_000))
        assertContentEquals(byteArrayOf(), resamplePcm16(byteArrayOf(1, 2), 48_000, 16_000))
    }

    @Test
    fun multipleSamplesStillInterpolateBetweenEndpoints() {
        assertContentEquals(
            byteArrayOf(0, 0, 1, 0, 2, 0, 3, 0),
            resamplePcm16(byteArrayOf(0, 0, 3, 0), 8_000, 16_000),
        )
    }
}
