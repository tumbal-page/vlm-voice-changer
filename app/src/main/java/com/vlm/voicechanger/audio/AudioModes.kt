package com.vlm.voicechanger.audio

enum class FeedbackMode {
    EXCLUDE_OWN_UID,
}

data class AudioMetrics(
    val running: Boolean = false,
    val status: String = "Stopped",
    val error: String? = null,
    val isClientSilenced: Boolean? = null,
    val minInputBytes: Int = 0,
    val minOutputBytes: Int = 0,
    val avgChunkMs: Double = 0.0,
    val avgProcessingMs: Double = 0.0,
    val estimatedOutputQueueMs: Double? = null,
    val underruns: Int = 0,
    val droppedOutputFrames: Long = 0,
    val chunks: Long = 0,
    val feedbackMode: FeedbackMode = FeedbackMode.EXCLUDE_OWN_UID,
    val testMode: TestMode = TestMode.NORMAL,
    val pitchSemiTones: Float = 4.0f,
    val preprocessingStatus: String = "AEC=false NS=false AGC=false",
    val profilingPath: String? = null,
)
