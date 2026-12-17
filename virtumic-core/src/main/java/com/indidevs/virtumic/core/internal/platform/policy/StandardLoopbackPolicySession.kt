package com.indidevs.virtumic.core.internal.platform.policy

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiopolicy.AudioMix
import android.media.audiopolicy.AudioMixingRule
import android.media.audiopolicy.AudioPolicy
import android.os.Looper
import com.indidevs.virtumic.core.AudioMission

internal class StandardLoopbackPolicySession(
    context: Context,
    private val mission: AudioMission,
) : AutoCloseable {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val policy: AudioPolicy
    private val injectionMix: AudioMix

    init {
        val policyBuilder = AudioPolicy.Builder(context).setLooper(Looper.getMainLooper())
        val ruleBuilder = AudioMixingRule.Builder()
            .setTargetMixRole(AudioMixingRule.MIX_ROLE_INJECTOR)

        val excludedUid = mission.excludedUid
        if (excludedUid != null) {
            ruleBuilder.excludeMixRule(AudioMixingRule.RULE_MATCH_UID, excludedUid)
        } else {
            mission.presets.forEach { preset ->
                ruleBuilder.addMixRule(
                    AudioMixingRule.RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET,
                    AudioAttributes.Builder().setCapturePreset(preset).build(),
                )
            }
        }

        injectionMix = AudioMix.Builder(ruleBuilder.build())
            .setFormat(mission.format)
            .setRouteFlags(AudioMix.ROUTE_FLAG_LOOP_BACK)
            .build()
        policy = policyBuilder.addMix(injectionMix).build()
        val result = audioManager.registerAudioPolicy(policy)
        check(result == AudioManager.SUCCESS) { "AudioPolicy registration failed: $result" }
    }

    fun createTrack(): AudioTrack? = try {
        policy.createAudioTrackSource(injectionMix)
    } catch (_: Exception) {
        null
    }

    override fun close() {
        runCatching { audioManager.unregisterAudioPolicy(policy) }
    }
}
