package com.vlm.voicechanger.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.indidevs.virtumic.core.AudioMission
import com.indidevs.virtumic.core.VMicEngine
import com.indidevs.virtumic.core.VMicHandle
import com.vlm.voicechanger.MainActivity
import com.vlm.voicechanger.R
import com.vlm.voicechanger.VlmApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class PassThroughService : Service() {
    companion object {
        const val ACTION_START = "com.vlm.voicechanger.action.START"
        const val ACTION_STOP = "com.vlm.voicechanger.action.STOP"

        private const val SAMPLE_RATE = 48_000
        private const val CHUNK_FRAMES = SAMPLE_RATE / 50
        private const val CHUNK_BYTES = CHUNK_FRAMES * 2
        private const val NOTIFICATION_ID = 41
        private const val CHANNEL_ID = "vlm_audio"

        private val _metrics = MutableStateFlow(AudioMetrics())
        val metrics: StateFlow<AudioMetrics> = _metrics.asStateFlow()
        val testModeFlow = MutableStateFlow(TestMode.NORMAL)
        val pitchSemiTonesFlow = MutableStateFlow(4.0f)
        val dspSettingsFlow = MutableStateFlow(DspSettings())
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lifecycleLock = Any()

    @Volatile
    private var stopRequested = false

    @Volatile
    private var clientSilenced: Boolean? = null

    private var worker: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var micHandle: VMicHandle? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null
    private var profilingCsv: ProfilingCsv? = null
    private var outputWriter: Thread? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var automaticGainControl: AutomaticGainControl? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("Starting microphone pipeline"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopPipeline()
                stopSelf()
            }
            ACTION_START -> startPipeline(FeedbackMode.EXCLUDE_OWN_UID)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopPipeline()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startPipeline(mode: FeedbackMode) {
        synchronized(lifecycleLock) {
            if (worker != null) return
            val app = application as VlmApplication
            if (!app.isElevated) {
                _metrics.value = _metrics.value.copy(
                    running = false,
                    status = "Error",
                    error = "Acquire ADB elevation before starting audio.",
                )
                stopSelf()
                return
            }
            stopRequested = false
            clientSilenced = null
            _metrics.value = AudioMetrics(
                status = "Starting",
                feedbackMode = mode,
                testMode = testModeFlow.value,
            )
            worker = thread(name = "VlmPassThrough") { runPipeline(mode) }
        }
    }

    private fun stopPipeline() {
        stopRequested = true
        val currentWorker = synchronized(lifecycleLock) { worker }
        runCatching { audioRecord?.stop() }
        runCatching { audioTrack?.stop() }
        if (currentWorker != null && currentWorker !== Thread.currentThread()) {
            currentWorker.join(2_000)
        }
    }

    private fun runPipeline(mode: FeedbackMode) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var failure: String? = null
        var pitchProcessor: SoundTouch? = null
        val framesWritten = AtomicLong()
        val queuedFrames = AtomicLong()
        val droppedOutputFrames = AtomicLong()
        try {
            val inputFormat = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val outputFormat = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val minInput = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val minOutput = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            check(minInput > 0 && minOutput > 0) { "Unsupported PCM configuration: in=$minInput out=$minOutput" }

            val mission = AudioMission(
                format = outputFormat,
                excludedUid = Process.myUid(),
            )
            val handle = VMicEngine(application).deployMic(mission)
            micHandle = handle
            val output = handle.createManualTrack()
                ?: throw IllegalStateException("Cannot create VirtuMic manual AudioTrack")
            audioTrack = output
            check(output.state == AudioTrack.STATE_INITIALIZED) { "Injection AudioTrack is not initialized" }

            val input = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(inputFormat)
                .setBufferSizeInBytes(maxOf(minInput, CHUNK_BYTES * 2))
                .build()
            audioRecord = input
            check(input.state == AudioRecord.STATE_INITIALIZED) {
                "Physical AudioRecord is not initialized for AudioSource.MIC"
            }

            echoCanceler = runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()
            noiseSuppressor = runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()
            automaticGainControl = runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    AutomaticGainControl.create(input.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()
            val preprocessingStatus = "AEC=${echoCanceler?.enabled == true} " +
                "NS=${noiseSuppressor?.enabled == true} AGC=${automaticGainControl?.enabled == true}"

            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                    val matching = configs.filter { it.clientAudioSessionId == input.audioSessionId }
                    if (matching.isNotEmpty()) {
                        clientSilenced = matching.any { it.isClientSilenced }
                    }
                }
            }
            recordingCallback = callback
            input.registerAudioRecordingCallback(
                Executor { command -> mainHandler.post(command) },
                callback,
            )

            val profiler = ProfilingCsv(this)
            profilingCsv = profiler
            pitchProcessor = SoundTouch(SAMPLE_RATE, 1).apply {
                setPitchSemiTones(pitchSemiTonesFlow.value)
            }

            val outputQueue = ArrayBlockingQueue<ShortArray>(4)
            output.play()
            outputWriter = thread(name = "VlmInjectionWriter") {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                try {
                    while (!stopRequested) {
                        val samples = outputQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                        queuedFrames.addAndGet(-samples.size.toLong())
                        var offset = 0
                        while (offset < samples.size && !stopRequested) {
                            val written = output.write(samples, offset, samples.size - offset)
                            if (written < 0) throw IllegalStateException("AudioTrack.write failed: $written")
                            if (written == 0) {
                                Thread.yield()
                            } else {
                                offset += written
                                framesWritten.addAndGet(written.toLong())
                            }
                        }
                    }
                } catch (error: Throwable) {
                    if (!stopRequested) {
                        failure = error.message ?: error.javaClass.simpleName
                        stopRequested = true
                        runCatching { audioRecord?.stop() }
                    }
                }
            }
            input.startRecording()
            _metrics.value = AudioMetrics(
                running = true,
                status = "Running",
                isClientSilenced = clientSilenced,
                minInputBytes = minInput,
                minOutputBytes = minOutput,
                feedbackMode = mode,
                testMode = testModeFlow.value,
                pitchSemiTones = pitchSemiTonesFlow.value,
                preprocessingStatus = preprocessingStatus,
                profilingPath = profiler.path,
            )
            updateNotification("Running • $mode")

            val buffer = ShortArray(CHUNK_FRAMES)
            val processedBuffer = ShortArray(CHUNK_FRAMES * 4)
            val signalProcessor = TestSignalProcessor()
            val voiceDsp = VoiceDspProcessor()
            val processor = checkNotNull(pitchProcessor)
            var lastPitch = pitchSemiTonesFlow.value
            var chunks = 0L
            var totalChunkNs = 0L
            var totalProcessingNs = 0L
            var estimatedQueueMs: Double? = null

            while (!stopRequested) {
                val chunkStartNs = SystemClock.elapsedRealtimeNanos()
                val read = input.read(buffer, 0, buffer.size)
                val readEndNs = SystemClock.elapsedRealtimeNanos()
                if (read < 0) {
                    if (!stopRequested) throw IllegalStateException("AudioRecord.read failed: $read")
                    break
                }
                if (read == 0) continue

                val currentPitch = pitchSemiTonesFlow.value
                val dspSettings = dspSettingsFlow.value
                signalProcessor.process(buffer, read, testModeFlow.value)
                voiceDsp.preProcess(buffer, read, dspSettings)
                if (currentPitch != lastPitch) {
                    processor.setPitchSemiTones(currentPitch)
                    lastPitch = currentPitch
                }
                processor.putSamples(buffer, read)
                var processingNs = SystemClock.elapsedRealtimeNanos() - readEndNs
                var writeNs = 0L

                while (!stopRequested) {
                    val receiveStartNs = SystemClock.elapsedRealtimeNanos()
                    val produced = processor.receiveSamples(processedBuffer)
                    processingNs += SystemClock.elapsedRealtimeNanos() - receiveStartNs
                    if (produced == 0) break

                    voiceDsp.postProcess(processedBuffer, produced, dspSettings)
                    val writeStartNs = SystemClock.elapsedRealtimeNanos()
                    val packet = processedBuffer.copyOf(produced)
                    if (!outputQueue.offer(packet)) {
                        outputQueue.poll()?.let { dropped ->
                            queuedFrames.addAndGet(-dropped.size.toLong())
                            droppedOutputFrames.addAndGet(dropped.size.toLong())
                        }
                        check(outputQueue.offer(packet)) { "Cannot enqueue injection audio" }
                    }
                    queuedFrames.addAndGet(produced.toLong())
                    writeNs += SystemClock.elapsedRealtimeNanos() - writeStartNs
                }
                val chunkEndNs = SystemClock.elapsedRealtimeNanos()
                if (stopRequested) break

                chunks++
                totalChunkNs += chunkEndNs - chunkStartNs
                totalProcessingNs += processingNs
                if (chunks % 10L == 0L) {
                    estimatedQueueMs = estimateOutputQueueMs(
                        output,
                        framesWritten.get() + queuedFrames.get(),
                    )
                }
                val underruns = output.underrunCount
                val testMode = testModeFlow.value
                profiler.log(
                    elapsedRealtimeNs = chunkEndNs,
                    chunk = chunks,
                    feedbackMode = mode,
                    testMode = testMode,
                    pitchSemiTones = currentPitch,
                    dspSettings = dspSettings,
                    readMs = (readEndNs - chunkStartNs) / 1_000_000.0,
                    processingMs = processingNs / 1_000_000.0,
                    writeMs = writeNs / 1_000_000.0,
                    chunkMs = (chunkEndNs - chunkStartNs) / 1_000_000.0,
                    outputQueueMs = estimatedQueueMs,
                    underruns = underruns,
                    droppedOutputFrames = droppedOutputFrames.get(),
                    isClientSilenced = clientSilenced,
                )

                if (chunks % 20L == 0L) {
                    _metrics.value = _metrics.value.copy(
                        running = true,
                        status = "Running",
                        isClientSilenced = clientSilenced,
                        avgChunkMs = totalChunkNs.toDouble() / chunks / 1_000_000.0,
                        avgProcessingMs = totalProcessingNs.toDouble() / chunks / 1_000_000.0,
                        estimatedOutputQueueMs = estimatedQueueMs,
                        underruns = underruns,
                        droppedOutputFrames = droppedOutputFrames.get(),
                        chunks = chunks,
                        testMode = testMode,
                        pitchSemiTones = currentPitch,
                    )
                }
                if (chunks % 50L == 0L) {
                    updateNotification("Running • $mode • underruns=$underruns")
                }
            }
        } catch (error: Throwable) {
            if (!stopRequested) {
                failure = error.message ?: error.javaClass.simpleName
            }
        } finally {
            val input = audioRecord
            val output = audioTrack
            recordingCallback?.let { callback ->
                runCatching { input?.unregisterAudioRecordingCallback(callback) }
            }
            recordingCallback = null
            runCatching { echoCanceler?.release() }
            runCatching { noiseSuppressor?.release() }
            runCatching { automaticGainControl?.release() }
            runCatching { input?.stop() }
            runCatching { output?.stop() }
            if (outputWriter !== Thread.currentThread()) outputWriter?.join(2_000)
            runCatching { input?.release() }
            runCatching { output?.release() }
            runCatching { pitchProcessor?.close() }
            runCatching { micHandle?.close() }
            runCatching { profilingCsv?.close() }
            audioRecord = null
            audioTrack = null
            micHandle = null
            profilingCsv = null
            outputWriter = null
            echoCanceler = null
            noiseSuppressor = null
            automaticGainControl = null
            synchronized(lifecycleLock) { worker = null }
            _metrics.value = _metrics.value.copy(
                running = false,
                status = if (failure == null) "Stopped" else "Error",
                error = failure,
                isClientSilenced = clientSilenced,
            )
            if (failure != null) {
                mainHandler.post { stopSelf() }
            }
        }
    }

    private fun estimateOutputQueueMs(track: AudioTrack, framesWritten: Long): Double? {
        val timestamp = AudioTimestamp()
        if (!track.getTimestamp(timestamp)) return null
        val pendingFrames = framesWritten - timestamp.framePosition
        return if (pendingFrames >= 0) pendingFrames * 1_000.0 / SAMPLE_RATE else null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.audio_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.audio_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, PassThroughService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }
}
