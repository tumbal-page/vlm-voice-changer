package com.indidevs.virtumic.core

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import com.indidevs.virtumic.core.internal.platform.StandardVMicEngine

fun VMicEngine(context: Context): VMicEngine = StandardVMicEngine(context)

interface VMicEngine {
    fun deployMic(mission: AudioMission): VMicHandle
}

interface VMicHandle : AutoCloseable {
    val mission: AudioMission
    val format: AudioFormat get() = mission.format

    fun createManualTrack(): AudioTrack?

    override fun close()
}
