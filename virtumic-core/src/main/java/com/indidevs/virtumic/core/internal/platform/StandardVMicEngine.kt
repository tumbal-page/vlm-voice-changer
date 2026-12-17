package com.indidevs.virtumic.core.internal.platform

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import com.indidevs.virtumic.core.AudioMission
import com.indidevs.virtumic.core.VMicEngine
import com.indidevs.virtumic.core.VMicHandle
import com.indidevs.virtumic.core.internal.platform.policy.StandardLoopbackPolicySession

internal class StandardVMicEngine(private val context: Context) : VMicEngine {
    override fun deployMic(mission: AudioMission): VMicHandle {
        val source = mission.format
        val pcm16Format = AudioFormat.Builder()
            .setSampleRate(source.sampleRate)
            .setChannelMask(source.channelMask)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        return StandardVMicHandle(context, mission.withFormat(pcm16Format))
    }
}

private class StandardVMicHandle(
    private val context: Context,
    override val mission: AudioMission,
) : VMicHandle {
    private val lock = Any()
    private var policySession: StandardLoopbackPolicySession? = null

    override fun createManualTrack(): AudioTrack? = synchronized(lock) {
        if (policySession == null) {
            policySession = StandardLoopbackPolicySession(context, mission)
        }
        policySession?.createTrack()
    }

    override fun close() = synchronized(lock) {
        policySession?.close()
        policySession = null
    }
}
