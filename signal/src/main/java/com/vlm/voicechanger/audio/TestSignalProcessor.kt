package com.vlm.voicechanger.audio

import kotlin.math.roundToInt
import kotlin.math.sin

class TestSignalProcessor {
    private var tonePhase = 0.0

    fun process(buffer: ShortArray, sampleCount: Int, mode: TestMode) {
        when (mode) {
            TestMode.NORMAL -> Unit
            TestMode.GAIN_HALF -> {
                for (index in 0 until sampleCount) {
                    buffer[index] = (buffer[index] / 2).toShort()
                }
            }
            TestMode.MUTE -> java.util.Arrays.fill(buffer, 0, sampleCount, 0.toShort())
            TestMode.TONE_440 -> {
                val toneStep = 2.0 * Math.PI * 440.0 / 48_000.0
                for (index in 0 until sampleCount) {
                    buffer[index] = (sin(tonePhase) * 12_000.0).roundToInt().toShort()
                    tonePhase += toneStep
                    if (tonePhase >= 2.0 * Math.PI) tonePhase -= 2.0 * Math.PI
                }
            }
        }
    }
}
