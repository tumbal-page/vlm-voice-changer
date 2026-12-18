package com.vlm.voicechanger.audio

class SoundTouch(sampleRate: Int, private val channels: Int) : AutoCloseable {
    private var handle = nativeNew()

    init {
        require(sampleRate in 8_000..192_000)
        require(channels == 1 || channels == 2)
        try {
            nativeSetSampleRate(handle, sampleRate)
            nativeSetChannels(handle, channels)
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    fun setPitchSemiTones(semiTones: Float) {
        require(semiTones in -12f..12f)
        nativeSetPitchSemiTones(checkedHandle(), semiTones)
    }

    fun putSamples(samples: ShortArray, frames: Int) {
        require(frames >= 0 && frames * channels <= samples.size)
        nativePutSamples(checkedHandle(), samples, frames)
    }

    fun receiveSamples(output: ShortArray): Int =
        nativeReceiveSamples(checkedHandle(), output, output.size / channels)

    override fun close() {
        if (handle != 0L) {
            nativeDelete(handle)
            handle = 0L
        }
    }

    private fun checkedHandle(): Long {
        check(handle != 0L) { "SoundTouch is closed" }
        return handle
    }

    companion object {
        init {
            System.loadLibrary("soundtouch")
        }

        @JvmStatic private external fun nativeNew(): Long
        @JvmStatic private external fun nativeDelete(handle: Long)
        @JvmStatic private external fun nativeSetSampleRate(handle: Long, sampleRate: Int)
        @JvmStatic private external fun nativeSetChannels(handle: Long, channels: Int)
        @JvmStatic private external fun nativeSetPitchSemiTones(handle: Long, semiTones: Float)
        @JvmStatic private external fun nativePutSamples(handle: Long, samples: ShortArray, frames: Int)
        @JvmStatic private external fun nativeReceiveSamples(handle: Long, output: ShortArray, maxFrames: Int): Int
    }
}
