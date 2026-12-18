package com.vlm.voicechanger.audio

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProfilingCsv(context: Context) {
    private val directory = context.getExternalFilesDir("profiling") ?: File(context.filesDir, "profiling")
    private val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    private val file = File(directory, "vlm-stage1-$timestamp.csv")
    private var writer: BufferedWriter? = null
    private var rows = 0

    val path: String get() = file.absolutePath

    init {
        check(directory.exists() || directory.mkdirs()) { "Cannot create profiling directory" }
        writer = file.bufferedWriter().apply {
            appendLine("elapsed_realtime_ns,chunk,feedback_mode,test_mode,pitch_semitones,input_gain_db,output_gain_db,gate_enabled,gate_threshold_db,gate_hold_ms,gate_release_ms,highpass_hz,clarity_gain_db,clarity_frequency_hz,read_ms,processing_ms,write_ms,chunk_ms,output_queue_ms,underruns,dropped_output_frames,is_client_silenced")
            flush()
        }
    }

    @Synchronized
    fun log(
        elapsedRealtimeNs: Long,
        chunk: Long,
        feedbackMode: FeedbackMode,
        testMode: TestMode,
        pitchSemiTones: Float,
        dspSettings: DspSettings,
        readMs: Double,
        processingMs: Double,
        writeMs: Double,
        chunkMs: Double,
        outputQueueMs: Double?,
        underruns: Int,
        droppedOutputFrames: Long,
        isClientSilenced: Boolean?,
    ) {
        val current = writer ?: return
        current.append(elapsedRealtimeNs.toString()).append(',')
        current.append(chunk.toString()).append(',')
        current.append(feedbackMode.name).append(',')
        current.append(testMode.name).append(',')
        current.append(pitchSemiTones.toString()).append(',')
        current.append(dspSettings.inputGainDb.toString()).append(',')
        current.append(dspSettings.outputGainDb.toString()).append(',')
        current.append(dspSettings.gateEnabled.toString()).append(',')
        current.append(dspSettings.gateThresholdDb.toString()).append(',')
        current.append(dspSettings.gateHoldMs.toString()).append(',')
        current.append(dspSettings.gateReleaseMs.toString()).append(',')
        current.append(dspSettings.highPassHz.toString()).append(',')
        current.append(dspSettings.clarityGainDb.toString()).append(',')
        current.append(dspSettings.clarityFrequencyHz.toString()).append(',')
        current.append(readMs.toString()).append(',')
        current.append(processingMs.toString()).append(',')
        current.append(writeMs.toString()).append(',')
        current.append(chunkMs.toString()).append(',')
        current.append(outputQueueMs?.toString() ?: "").append(',')
        current.append(underruns.toString()).append(',')
        current.append(droppedOutputFrames.toString()).append(',')
        current.appendLine(isClientSilenced?.toString() ?: "unknown")
        if (++rows % 50 == 0) current.flush()
    }

    @Synchronized
    fun close() {
        runCatching { writer?.flush() }
        runCatching { writer?.close() }
        writer = null
    }
}
