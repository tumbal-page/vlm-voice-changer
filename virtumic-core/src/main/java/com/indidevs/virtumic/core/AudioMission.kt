package com.indidevs.virtumic.core

import android.media.AudioFormat
import android.media.MediaRecorder

class AudioMission(
    val format: AudioFormat,
    val excludedUid: Int? = null,
    val targetUid: Int? = null,
    presets: IntArray? = null,
) {
    val presets: IntArray = if (presets != null && presets.isNotEmpty()) presets else DEFAULT_PRESETS

    fun withFormat(newFormat: AudioFormat): AudioMission =
        AudioMission(newFormat, excludedUid, targetUid, presets)

    companion object {
        val DEFAULT_PRESETS = intArrayOf(
            MediaRecorder.AudioSource.DEFAULT,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_PERFORMANCE,
        )
    }
}
