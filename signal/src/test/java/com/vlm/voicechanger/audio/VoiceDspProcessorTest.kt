package com.vlm.voicechanger.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VoiceDspProcessorTest {
    @Test
    fun neutralProcessingPreservesSamples() {
        val processor = VoiceDspProcessor()
        val source = shortArrayOf(100, -100, 1_000, -1_000)
        val processed = source.copyOf()
        val settings = DspSettings(highPassHz = 0.0f)

        processor.preProcess(processed, processed.size, settings)
        processor.postProcess(processed, processed.size, settings)

        assertArrayEquals(source, processed)
    }

    @Test
    fun inputAndOutputGainUseDecibelRatio() {
        val processor = VoiceDspProcessor()
        val settings = DspSettings(
            inputGainDb = 6.0206f,
            outputGainDb = -6.0206f,
            highPassHz = 0.0f,
        )
        val processed = shortArrayOf(1_000, -1_000)

        processor.preProcess(processed, processed.size, settings)
        assertEquals(2_000.0, processed[0].toDouble(), 2.0)
        assertEquals(-2_000.0, processed[1].toDouble(), 2.0)

        processor.postProcess(processed, processed.size, settings)
        assertEquals(1_000.0, processed[0].toDouble(), 2.0)
        assertEquals(-1_000.0, processed[1].toDouble(), 2.0)
    }

    @Test
    fun gateAttenuatesQuietSignalAfterRelease() {
        val processor = VoiceDspProcessor()
        val settings = DspSettings(
            gateEnabled = true,
            gateThresholdDb = -40.0f,
            gateHoldMs = 0,
            gateReleaseMs = 20,
            highPassHz = 0.0f,
        )
        val loud = ShortArray(960) { 10_000 }
        processor.preProcess(loud, loud.size, settings)
        assertTrue(loud.max() > 9_000)

        val quiet = ShortArray(960) { 100 }
        repeat(12) {
            processor.preProcess(quiet, quiet.size, settings)
        }
        assertTrue(quiet.all { abs(it.toInt()) <= 1 })
    }

    @Test
    fun highPassRemovesDirectCurrent() {
        val processor = VoiceDspProcessor()
        val settings = DspSettings(highPassHz = 80.0f)
        val directCurrent = ShortArray(960) { 10_000 }

        repeat(100) {
            directCurrent.fill(10_000)
            processor.preProcess(directCurrent, directCurrent.size, settings)
        }

        assertTrue(directCurrent.all { abs(it.toInt()) < 10 })
    }

    @Test
    fun outputGainClipsInsteadOfWrapping() {
        val processor = VoiceDspProcessor()
        val processed = shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE)
        val settings = DspSettings(outputGainDb = 12.0f)

        processor.postProcess(processed, processed.size, settings)

        assertArrayEquals(shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE), processed)
    }
}
