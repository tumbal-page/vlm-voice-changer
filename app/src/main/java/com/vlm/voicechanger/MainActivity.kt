package com.vlm.voicechanger

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.vlm.voicechanger.audio.AudioMetrics
import com.vlm.voicechanger.audio.DspSettings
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
    private var pendingStart = false

    private lateinit var adbText: TextView
    private lateinit var metricsText: TextView
    private lateinit var adbButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private val testButtons = linkedMapOf<TestMode, RadioButton>()
    private val dspFields = linkedMapOf<String, EditText>()
    private lateinit var gateEnabledBox: CheckBox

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
            text = "VLM — Global Mic + Pitch"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
        })
        content.addView(TextView(this).apply {
            text = "48 kHz • mono • PCM16 • 20 ms input • SoundTouch"
            setPadding(0, dp(4), 0, dp(16))
        })

        adbText = TextView(this).apply { text = "ADB: not elevated" }
        content.addView(adbText)
        adbButton = Button(this).apply { text = "1. Acquire standalone ADB elevation" }
        content.addView(adbButton)

        content.addView(TextView(this).apply {
            text = "Global injection: all apps except VLM. Own UID exclusion prevents mic/injection loopback."
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8))
        })

        val pitchLabel = TextView(this)
        val initialPitch = PassThroughService.pitchSemiTonesFlow.value.toInt()
        pitchLabel.text = pitchText(initialPitch)
        content.addView(pitchLabel)
        content.addView(android.widget.SeekBar(this).apply {
            max = 24
            progress = initialPitch + 12
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar, progress: Int, fromUser: Boolean) {
                    val pitch = progress - 12
                    PassThroughService.pitchSemiTonesFlow.value = pitch.toFloat()
                    pitchLabel.text = pitchText(pitch)
                }

                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar) = Unit
            })
        })

        content.addView(TextView(this).apply {
            text = "Manual DSP (live; gains 0 dB = neutral)"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        val dsp = PassThroughService.dspSettingsFlow.value
        gateEnabledBox = CheckBox(this).apply {
            text = "Enable noise gate / leakage gate"
            isChecked = dsp.gateEnabled
        }
        content.addView(gateEnabledBox)
        addDspField(content, "Input gain (dB)", "input", dsp.inputGainDb.toString())
        addDspField(content, "Output gain (dB)", "output", dsp.outputGainDb.toString())
        addDspField(content, "Gate threshold (dBFS)", "threshold", dsp.gateThresholdDb.toString())
        addDspField(content, "Gate hold (ms)", "hold", dsp.gateHoldMs.toString())
        addDspField(content, "Gate release (ms)", "release", dsp.gateReleaseMs.toString())
        addDspField(content, "High-pass cutoff (Hz; 0=off)", "highPass", dsp.highPassHz.toString())
        addDspField(content, "Clarity gain (dB)", "clarityGain", dsp.clarityGainDb.toString())
        addDspField(content, "Clarity frequency (Hz)", "clarityFrequency", dsp.clarityFrequencyHz.toString())
        content.addView(Button(this).apply {
            text = "Apply manual DSP values"
            setOnClickListener { applyDspSettings() }
        })

        content.addView(TextView(this).apply {
            text = "Test source (live, no rebuild)"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        val testGroup = android.widget.RadioGroup(this)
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

        startButton = Button(this).apply { text = "2. Start global pitch pipeline" }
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
        startForegroundService(intent)
    }

    private fun renderMetrics(metrics: AudioMetrics) {
        val queue = metrics.estimatedOutputQueueMs?.let { "%.3f ms".format(Locale.US, it) } ?: "n/a"
        metricsText.text = buildString {
            appendLine("Status: ${metrics.status}")
            appendLine("Mode: ${metrics.feedbackMode}")
            appendLine("Source: ${metrics.testMode}")
            appendLine("Pitch: ${pitchText(metrics.pitchSemiTones.toInt())}")
            appendLine("isClientSilenced: ${metrics.isClientSilenced?.toString() ?: "unknown"}")
            appendLine("Mic preprocessing: ${metrics.preprocessingStatus}")
            appendLine("minBufferSize in/out: ${metrics.minInputBytes} / ${metrics.minOutputBytes} bytes")
            appendLine("Avg chunk (read+process+write): ${"%.3f".format(Locale.US, metrics.avgChunkMs)} ms")
            appendLine("Avg processing only: ${"%.3f".format(Locale.US, metrics.avgProcessingMs)} ms")
            appendLine("Estimated output queue: $queue")
            appendLine("Underruns: ${metrics.underruns}")
            appendLine("Dropped output frames: ${metrics.droppedOutputFrames}")
            appendLine("Chunks: ${metrics.chunks}")
            metrics.profilingPath?.let { appendLine("CSV: $it") }
            metrics.error?.let { appendLine("Error: $it") }
        }
        startButton.isEnabled = !metrics.running
        stopButton.isEnabled = metrics.running
    }

    private fun addDspField(parent: LinearLayout, label: String, key: String, initialValue: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(TextView(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f)
        })
        val input = EditText(this).apply {
            setText(initialValue)
            setSingleLine()
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            layoutParams = LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dspFields[key] = input
        row.addView(input)
        parent.addView(row)
    }

    private fun applyDspSettings() {
        try {
            val updated = DspSettings(
                inputGainDb = floatField("input", -24.0f..24.0f),
                outputGainDb = floatField("output", -24.0f..12.0f),
                gateEnabled = gateEnabledBox.isChecked,
                gateThresholdDb = floatField("threshold", -80.0f..-20.0f),
                gateHoldMs = intField("hold", 0..1_000),
                gateReleaseMs = intField("release", 10..2_000),
                highPassHz = floatField("highPass", 0.0f..300.0f),
                clarityGainDb = floatField("clarityGain", -12.0f..12.0f),
                clarityFrequencyHz = floatField("clarityFrequency", 1_000.0f..6_000.0f),
            )
            PassThroughService.dspSettingsFlow.value = updated
            Toast.makeText(this, "Manual DSP applied", Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(this, error.message ?: "Invalid DSP values", Toast.LENGTH_LONG).show()
        }
    }

    private fun floatField(key: String, range: ClosedFloatingPointRange<Float>): Float {
        val value = dspFields.getValue(key).text.toString().toFloatOrNull()
        require(value != null && value in range) { "$key must be between ${range.start} and ${range.endInclusive}" }
        return value
    }

    private fun intField(key: String, range: IntRange): Int {
        val value = dspFields.getValue(key).text.toString().toIntOrNull()
        require(value != null && value in range) { "$key must be between ${range.first} and ${range.last}" }
        return value
    }

    private fun pitchText(pitch: Int): String =
        "Pitch: ${if (pitch >= 0) "+" else ""}$pitch semitones (live)"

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
