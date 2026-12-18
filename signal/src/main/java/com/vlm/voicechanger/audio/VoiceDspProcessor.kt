package com.vlm.voicechanger.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class VoiceDspProcessor(private val sampleRate: Int = 48_000) {
    private val highPass = Biquad()
    private val clarity = Biquad()
    private var configured: DspSettings? = null
    private var inputGain = 1.0
    private var gateGain = 1.0
    private var gateOpen = true
    private var holdSamplesRemaining = 0
    private var releaseCoefficient = 0.0
    private val attackCoefficient = exp(-1.0 / (0.005 * sampleRate))

    fun preProcess(buffer: ShortArray, sampleCount: Int, settings: DspSettings) {
        configure(settings)
        var sumSquares = 0.0
        for (index in 0 until sampleCount) {
            var sample = buffer[index].toDouble() * inputGain
            if (settings.highPassHz > 0.0f) sample = highPass.process(sample)
            if (settings.clarityGainDb != 0.0f) sample = clarity.process(sample)
            sumSquares += sample * sample
            buffer[index] = clamp(sample)
        }

        if (!settings.gateEnabled) {
            gateGain = 1.0
            gateOpen = true
            holdSamplesRemaining = 0
            return
        }

        val rms = sqrt(sumSquares / sampleCount) / 32_768.0
        val levelDb = 20.0 * log10(rms.coerceAtLeast(1e-9))
        if (levelDb >= settings.gateThresholdDb) {
            gateOpen = true
            holdSamplesRemaining = settings.gateHoldMs * sampleRate / 1_000
        } else if (holdSamplesRemaining > 0) {
            holdSamplesRemaining = (holdSamplesRemaining - sampleCount).coerceAtLeast(0)
        } else {
            gateOpen = false
        }

        val target = if (gateOpen) 1.0 else 0.0
        for (index in 0 until sampleCount) {
            val coefficient = if (target > gateGain) attackCoefficient else releaseCoefficient
            gateGain = target + (gateGain - target) * coefficient
            buffer[index] = clamp(buffer[index] * gateGain)
        }
    }

    fun postProcess(buffer: ShortArray, sampleCount: Int, settings: DspSettings) {
        val gain = dbToGain(settings.outputGainDb)
        if (gain == 1.0) return
        for (index in 0 until sampleCount) {
            buffer[index] = clamp(buffer[index] * gain)
        }
    }

    private fun configure(settings: DspSettings) {
        if (configured == settings) return
        inputGain = dbToGain(settings.inputGainDb)
        releaseCoefficient = exp(-1.0 / (settings.gateReleaseMs.coerceAtLeast(1) * sampleRate / 1_000.0))
        if (settings.highPassHz > 0.0f) {
            highPass.setHighPass(sampleRate, settings.highPassHz.toDouble(), 0.7071)
            highPass.resetState()
        }
        clarity.setPeaking(
            sampleRate,
            settings.clarityFrequencyHz.toDouble(),
            0.9,
            settings.clarityGainDb.toDouble(),
        )
        clarity.resetState()
        configured = settings
    }

    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun setHighPass(sampleRate: Int, frequency: Double, q: Double) {
            val omega = 2.0 * PI * frequency / sampleRate
            val cosine = cos(omega)
            val alpha = sin(omega) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (1.0 + cosine) / 2.0 / a0
            b1 = -(1.0 + cosine) / a0
            b2 = b0
            a1 = -2.0 * cosine / a0
            a2 = (1.0 - alpha) / a0
        }

        fun setPeaking(sampleRate: Int, frequency: Double, q: Double, gainDb: Double) {
            val amplitude = 10.0.pow(gainDb / 40.0)
            val omega = 2.0 * PI * frequency / sampleRate
            val cosine = cos(omega)
            val alpha = sin(omega) / (2.0 * q)
            val a0 = 1.0 + alpha / amplitude
            b0 = (1.0 + alpha * amplitude) / a0
            b1 = -2.0 * cosine / a0
            b2 = (1.0 - alpha * amplitude) / a0
            a1 = -2.0 * cosine / a0
            a2 = (1.0 - alpha / amplitude) / a0
        }

        fun process(input: Double): Double {
            val output = b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = input
            y2 = y1
            y1 = output
            return output
        }

        fun resetState() {
            x1 = 0.0
            x2 = 0.0
            y1 = 0.0
            y2 = 0.0
        }
    }

    companion object {
        private fun dbToGain(decibels: Float): Double = 10.0.pow(decibels / 20.0)

        private fun clamp(sample: Number): Short =
            sample.toDouble().roundToInt().coerceIn(-32_768, 32_767).toShort()
    }
}
