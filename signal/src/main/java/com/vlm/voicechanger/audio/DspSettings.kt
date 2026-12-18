package com.vlm.voicechanger.audio

data class DspSettings(
    val inputGainDb: Float = 0.0f,
    val outputGainDb: Float = 0.0f,
    val gateEnabled: Boolean = false,
    val gateThresholdDb: Float = -55.0f,
    val gateHoldMs: Int = 100,
    val gateReleaseMs: Int = 150,
    val highPassHz: Float = 80.0f,
    val clarityGainDb: Float = 0.0f,
    val clarityFrequencyHz: Float = 3_000.0f,
)
