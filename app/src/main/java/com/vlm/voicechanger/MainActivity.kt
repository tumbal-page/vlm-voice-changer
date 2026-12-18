package com.vlm.voicechanger

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.vlm.voicechanger.audio.AudioMetrics
import com.vlm.voicechanger.audio.FeedbackMode
import com.vlm.voicechanger.audio.PassThroughService
import com.vlm.voicechanger.audio.TestMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : Activity() {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var selectedMode = FeedbackMode.EXCLUDE_OWN_UID
    private var pendingStart = false

    private lateinit var adbText: TextView
    private lateinit var metricsText: TextView
    private lateinit var adbButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var feedbackGroup: RadioGroup
    private lateinit var testGroup: RadioGroup
    private lateinit var modeA: RadioButton
    private lateinit var modeB: RadioButton
    private lateinit var modeC: RadioButton
    private val testButtons = linkedMapOf<TestMode, RadioButton>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createContentView())
        val app = application as VlmApplication

        adbButton.setOnClickListener {
            adbButton.isEnabled = false
            mainScope.launch {
                app.acquireAdb()
                adbButton.isEnabled = true
            }
        }
        startButton.setOnClickListener { requestStart() }
        stopButton.setOnClickListener {
            startService(Intent(this, PassThroughService::class.java).setAction(PassThroughService.ACTION_STOP))
        }

        mainScope.launch {
            app.adbStatus.collect { status ->
                adbText.text = status
                adbButton.isEnabled = !app.isElevated
            }
        }
        mainScope.launch {
            PassThroughService.metrics.collect { metrics -> renderMetrics(metrics) }
        }
        mainScope.launch {
            PassThroughService.testModeFlow.collect { mode ->
                testButtons[mode]?.let { button ->
                    if (!button.isChecked) button.isChecked = true
                }
            }
        }

        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), PERMISSION_REQUEST)
    }

    override fun onDestroy() {
        mainScope.cancel()
        super.onDestroy()
    }

    private fun createContentView(): View {
        val padding = dp(20)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }

        content.addView(TextView(this).apply {
            text = "VLM Stage 1 — Physical Mic → VirtuMic"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
        })
        content.addView(TextView(this).apply {
            text = "48 kHz • mono • PCM16 • 20 ms chunks • no DSP"
            setPadding(0, dp(4), 0, dp(16))
        })

        adbText = TextView(this).apply { text = "ADB: not elevated" }
        content.addView(adbText)
        adbButton = Button(this).apply { text = "1. Acquire standalone ADB elevation" }
        content.addView(adbButton)

        content.addView(TextView(this).apply {
            text = "Feedback prevention (restart audio to apply)"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        feedbackGroup = RadioGroup(this)
        modeA = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Mode A — exclude own UID (default)"
        }
        modeB = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Mode B — presets + UNPROCESSED input"
        }
        modeC = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Mode C — inject target Perekam (UID)"
        }
        feedbackGroup.addView(modeA)
        feedbackGroup.addView(modeB)
        feedbackGroup.addView(modeC)
        feedbackGroup.check(modeA.id)
        feedbackGroup.setOnCheckedChangeListener { _, checkedId ->
            selectedMode = when (checkedId) {
                modeB.id -> FeedbackMode.UNPROCESSED_FALLBACK
                modeC.id -> FeedbackMode.TARGET_SOUND_RECORDER
                else -> FeedbackMode.EXCLUDE_OWN_UID
            }
        }
        content.addView(feedbackGroup)

        content.addView(TextView(this).apply {
            text = "Test source (live, no rebuild)"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        testGroup = RadioGroup(this)
        val testLabels = linkedMapOf(
            TestMode.NORMAL to "Normal (1.0x)",
            TestMode.GAIN_HALF to "Gain 0.5x",
            TestMode.MUTE to "Mute",
            TestMode.TONE_440 to "Test Tone (440 Hz)",
        )
        testLabels.forEach { (mode, label) ->
            val button = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                setOnClickListener { PassThroughService.testModeFlow.value = mode }
            }
            testButtons[mode] = button
            testGroup.addView(button)
        }
        testButtons.getValue(TestMode.NORMAL).isChecked = true
        content.addView(testGroup)

        startButton = Button(this).apply { text = "2. Start pass-through" }
        content.addView(startButton)
        stopButton = Button(this).apply {
            text = "Stop"
            isEnabled = false
        }
        content.addView(stopButton)

        metricsText = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setPadding(0, dp(16), 0, dp(8))
        }
        content.addView(metricsText)
        content.addView(TextView(this).apply {
            text = "Export CSV with scripts/export-profiling.sh. Install APK manually; this app never installs packages."
            textSize = 12f
        })

        return ScrollView(this).apply {
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
    }

    private fun requestStart() {
        val app = application as VlmApplication
        if (!app.isElevated) {
            metricsText.text = "Acquire ADB elevation first."
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = true
            requestPermissions(requiredPermissions(), PERMISSION_REQUEST)
            return
        }
        startAudio()
    }

    private fun startAudio() {
        val intent = Intent(this, PassThroughService::class.java)
            .setAction(PassThroughService.ACTION_START)
            .putExtra(PassThroughService.EXTRA_FEEDBACK_MODE, selectedMode.name)
        startForegroundService(intent)
    }

    private fun renderMetrics(metrics: AudioMetrics) {
        val queue = metrics.estimatedOutputQueueMs?.let { "%.3f ms".format(Locale.US, it) } ?: "n/a"
        metricsText.text = buildString {
            appendLine("Status: ${metrics.status}")
            appendLine("Mode: ${metrics.feedbackMode}")
            appendLine("Source: ${metrics.testMode}")
            appendLine("isClientSilenced: ${metrics.isClientSilenced?.toString() ?: "unknown"}")
            appendLine("minBufferSize in/out: ${metrics.minInputBytes} / ${metrics.minOutputBytes} bytes")
            appendLine("Avg chunk (read+process+write): ${"%.3f".format(Locale.US, metrics.avgChunkMs)} ms")
            appendLine("Avg processing only: ${"%.3f".format(Locale.US, metrics.avgProcessingMs)} ms")
            appendLine("Estimated output queue: $queue")
            appendLine("Underruns: ${metrics.underruns}")
            appendLine("Chunks: ${metrics.chunks}")
            metrics.profilingPath?.let { appendLine("CSV: $it") }
            metrics.error?.let { appendLine("Error: $it") }
        }
        startButton.isEnabled = !metrics.running
        stopButton.isEnabled = metrics.running
        modeA.isEnabled = !metrics.running
        modeB.isEnabled = !metrics.running
        modeC.isEnabled = !metrics.running
        if (metrics.running) {
            selectedMode = metrics.feedbackMode
            feedbackGroup.check(
                when (selectedMode) {
                    FeedbackMode.EXCLUDE_OWN_UID -> modeA.id
                    FeedbackMode.UNPROCESSED_FALLBACK -> modeB.id
                    FeedbackMode.TARGET_SOUND_RECORDER -> modeC.id
                }
            )
        }
    }

    private fun requiredPermissions() = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSION_REQUEST) return
        if (pendingStart) {
            pendingStart = false
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startAudio()
            } else {
                metricsText.text = "Microphone permission is required."
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PERMISSION_REQUEST = 100
    }
}
