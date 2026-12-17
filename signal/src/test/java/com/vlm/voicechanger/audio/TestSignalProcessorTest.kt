package com.vlm.voicechanger.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestSignalProcessorTest {
    @Test
    fun normalGainMuteAndToneProduceExpectedSamples() {
        val source = shortArrayOf(1_000, -1_000, Short.MAX_VALUE, Short.MIN_VALUE)
        val processor = TestSignalProcessor()

        val normal = source.copyOf()
        processor.process(normal, normal.size, TestMode.NORMAL)
        assertArrayEquals(source, normal)

        val gained = source.copyOf()
        processor.process(gained, gained.size, TestMode.GAIN_HALF)
        assertArrayEquals(shortArrayOf(500, -500, 16_383, -16_384), gained)

        val muted = source.copyOf()
        processor.process(muted, muted.size, TestMode.MUTE)
        assertArrayEquals(ShortArray(source.size), muted)

        val tone = ShortArray(960)
        processor.process(tone, tone.size, TestMode.TONE_440)
        assertEquals(0, tone[0].toInt())
        assertTrue(tone.any { it > 11_000 })
        assertTrue(tone.any { it < -11_000 })
    }
}
